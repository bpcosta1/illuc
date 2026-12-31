package app.illuc.backend.trips

import app.illuc.backend.auth.AuthService
import app.illuc.backend.auth.InstanceRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.db.Database
import app.illuc.backend.http.BadRequestException
import app.illuc.backend.http.ConflictException
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.GoneException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.PatchValue
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.ItineraryValidator
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.ReorderDayStopsRequest
import app.illuc.backend.itinerary.StopBookingChanges
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.TravelPreferenceValidator
import app.illuc.backend.itinerary.TripEventValidator
import app.illuc.backend.itinerary.UpdateStopRequest
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.itinerary.ValidatedMoment
import app.illuc.backend.itinerary.WriteDayRequest
import app.illuc.backend.itinerary.WriteTravelLegPreferenceRequest
import app.illuc.backend.maps.AddSavedPlaceToItineraryRequest
import app.illuc.backend.maps.SavedMapRepository
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

internal class TripStopService(
    private val database: Database,
    private val repository: TripRepository,
    private val clock: Clock,
    private val bookingService: TripBookingService,
) {
    fun createStop(tripId: UUID, userId: UUID, request: CreateStopRequest): StopMutationResponse {
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            insertStop(conn, tripId, userId, request, now) {
                repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            }
        }
    }

    fun addSavedPlaceToItinerary(
        tripId: UUID,
        userId: UUID,
        placeId: UUID,
        request: AddSavedPlaceToItineraryRequest,
    ): StopMutationResponse {
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            val errors = mutableListOf<FieldError>()
            Validation.validateExpectedRevision(request.expectedRevision, errors)
            if (errors.isNotEmpty()) throw ValidationException(errors)
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val place = SavedMapRepository.places.get(conn, tripId, placeId)
            val stop = CreateStopRequest(
                expectedRevision = request.expectedRevision,
                dayDate = request.dayDate,
                position = request.position,
                category = request.category,
                title = place.location.name,
                location = place.location,
                notes = if (request.copyNotes) place.notes else null,
                savedPlaceId = place.id,
            )
            insertStop(conn, tripId, userId, stop, now) {}
        }
    }

    private fun insertStop(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        request: CreateStopRequest,
        now: Instant,
        lockTrip: () -> Unit,
    ): StopMutationResponse {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val dayDate = Validation.parseLocalDate(request.dayDate, "dayDate", errors)
        if (request.position != null && request.position < 0) {
            errors.add(FieldError("position", "Must be >= 0."))
        }
        val title = Validation.validateRequiredText(request.title, "title", 200, errors)
        val start = ItineraryValidator.validateMoment(request.start, "start", errors)
        val end = ItineraryValidator.validateMoment(request.end, "end", errors)
        ItineraryValidator.validateMomentOrder(start, end, errors)
        val durationMinutes = TravelPreferenceValidator.validateVisitDuration(request.durationMinutes, errors)
        val location = ItineraryValidator.validateLocation(request.location, "location", errors)
        val arrivalLocation = ItineraryValidator.validateLocation(request.arrivalLocation, "arrivalLocation", errors)
        val notes = Validation.normalizeOptionalText(request.notes, "notes", 10_000, errors)
        val bookings = ItineraryValidator.validateBookings(request.bookings, errors)
        val savedPlaceId = Validation.parseOptionalUuid(request.savedPlaceId, "savedPlaceId", errors)

        if (errors.isNotEmpty() || dayDate == null) {
            throw ValidationException(errors)
        }

        lockTrip()
        if (savedPlaceId != null && savedPlaceId !in repository.findExistingSavedPlaceIds(conn, tripId, listOf(savedPlaceId))) {
            throw ValidationException(
                listOf(FieldError("savedPlaceId", "Saved place '$savedPlaceId' was not found in this trip.")),
            )
        }
        val stopId = UUID.randomUUID()
        val dayStops = repository.listStopRecordsForDay(conn, tripId, dayDate)
        val dayIds = dayStops.mapTo(mutableListOf()) { it.id }
        val targetIndex = request.position
            ?: if (start != null) chronologicalInsertIndex(dayStops, start) else dayIds.size
        if (targetIndex > dayIds.size) {
            throw ValidationException(
                listOf(FieldError("position", "Must be between 0 and ${dayIds.size} for day $dayDate.")),
            )
        }

        val normalizedCategory = request.category.normalizeForVisit()
        repository.insertStop(
            conn = conn,
            id = stopId,
            tripId = tripId,
            dayDate = dayDate,
            position = targetIndex,
            category = normalizedCategory,
            title = title,
            start = start,
            end = end,
            durationMinutes = durationMinutes,
            location = location,
            arrivalLocation = arrivalLocation,
            notes = notes,
            savedPlaceId = savedPlaceId,
            now = now,
        )
        dayIds.add(targetIndex, stopId)
        repository.reindexDayStops(conn, tripId, dayDate, dayIds, now)
        if (bookings.isNotEmpty()) {
            repository.syncLegacyStopBookings(conn, tripId, stopId, title, normalizedCategory, bookings, now)
        }
        bookingService.applyBookingChanges(
            conn, tripId, stopId, request.bookingChanges, bookings.isNotEmpty(), title, normalizedCategory, start, end, now,
        )
        repository.bumpTripRevision(conn, tripId, now)

        val snapshot = repository.loadTripSnapshot(conn, tripId, userId, now)
        val createdStop = findStopInSnapshot(snapshot, stopId)
        return StopMutationResponse(stop = createdStop, snapshot = snapshot)
    }

    fun updateStop(tripId: UUID, userId: UUID, stopId: UUID, request: UpdateStopRequest): StopMutationResponse {
        val preErrors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, preErrors)
        if (request.dayDate is PatchValue.Null) preErrors.add(FieldError("dayDate", "Must not be null."))
        if (request.position is PatchValue.Null) preErrors.add(FieldError("position", "Must not be null."))
        if (request.category is PatchValue.Null) preErrors.add(FieldError("category", "Must not be null."))
        if (request.title is PatchValue.Null) preErrors.add(FieldError("title", "Must not be null."))
        if (request.bookings is PatchValue.Null) preErrors.add(FieldError("bookings", "Must be an array, not null."))
        if (preErrors.isNotEmpty()) {
            throw ValidationException(preErrors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val existing = repository.findStop(conn, tripId, stopId)
                ?: throw NotFoundException("Stop '$stopId' was not found in trip '$tripId'.")

            val errors = mutableListOf<FieldError>()
            val targetDayDate: LocalDate = when (val patch = request.dayDate) {
                PatchValue.Unset -> existing.dayDate
                PatchValue.Null -> existing.dayDate
                is PatchValue.Present -> Validation.parseLocalDate(patch.value, "dayDate", errors) ?: existing.dayDate
            }
            val requestedPosition: Int? = when (val patch = request.position) {
                PatchValue.Unset -> null

                PatchValue.Null -> null

                is PatchValue.Present -> {
                    if (patch.value < 0) {
                        errors.add(FieldError("position", "Must be >= 0."))
                    }
                    patch.value
                }
            }
            val category = when (val patch = request.category) {
                PatchValue.Unset -> existing.category.normalizeForVisit()
                PatchValue.Null -> existing.category.normalizeForVisit()
                is PatchValue.Present -> patch.value.normalizeForVisit()
            }
            val title = when (val patch = request.title) {
                PatchValue.Unset -> existing.title
                PatchValue.Null -> existing.title
                is PatchValue.Present -> Validation.validateRequiredText(patch.value, "title", 200, errors)
            }
            // Editing just the calendar day must preserve the same offsets as the Move action.
            val delta = ChronoUnit.DAYS.between(existing.dayDate, targetDayDate)
            fun patchedMoment(
                patch: PatchValue<LocalMoment>,
                previous: ValidatedMoment?,
                field: String,
            ): ValidatedMoment? = when (patch) {
                PatchValue.Unset -> if (delta == 0L) {
                    previous
                } else {
                    ItineraryValidator.shiftMoment(previous, delta).also {
                        ItineraryValidator.validateDstGap(it, field, errors)
                    }
                }

                PatchValue.Null -> null

                is PatchValue.Present -> ItineraryValidator.validateMoment(patch.value, field, errors)
            }
            val start = patchedMoment(request.start, existing.start, "start")
            val end = patchedMoment(request.end, existing.end, "end")
            ItineraryValidator.validateMomentOrder(start, end, errors)
            val durationMinutes = when (val patch = request.durationMinutes) {
                PatchValue.Unset -> existing.durationMinutes
                PatchValue.Null -> null
                is PatchValue.Present -> TravelPreferenceValidator.validateVisitDuration(patch.value, errors)
            }

            val location = when (val patch = request.location) {
                PatchValue.Unset -> existing.location

                PatchValue.Null -> null

                is PatchValue.Present -> ItineraryValidator.validateLocation(patch.value, "location", errors)
                    ?.withExistingMetadata(existing.location)
            }
            val arrivalLocation = when (val patch = request.arrivalLocation) {
                PatchValue.Unset -> existing.arrivalLocation

                PatchValue.Null -> null

                is PatchValue.Present -> ItineraryValidator.validateLocation(patch.value, "arrivalLocation", errors)
                    ?.withExistingMetadata(existing.arrivalLocation)
            }
            val notes = when (val patch = request.notes) {
                PatchValue.Unset -> existing.notes
                PatchValue.Null -> null
                is PatchValue.Present -> Validation.normalizeOptionalText(patch.value, "notes", 10_000, errors)
            }
            val validatedBookings = when (val patch = request.bookings) {
                PatchValue.Unset -> null
                PatchValue.Null -> null
                is PatchValue.Present -> ItineraryValidator.validateBookings(patch.value, errors)
            }
            val explicitSavedPlaceId = when (val patch = request.savedPlaceId) {
                PatchValue.Unset -> null
                PatchValue.Null -> null
                is PatchValue.Present -> Validation.parseOptionalUuid(patch.value, "savedPlaceId", errors)
            }

            if (errors.isNotEmpty()) {
                throw ValidationException(errors)
            }

            val savedPlaceId: UUID? = when (request.savedPlaceId) {
                is PatchValue.Present -> {
                    val targetPlaceId = requireNotNull(explicitSavedPlaceId)
                    if (targetPlaceId !in repository.findExistingSavedPlaceIds(conn, tripId, listOf(targetPlaceId))) {
                        throw ValidationException(
                            listOf(FieldError("savedPlaceId", "Saved place '$targetPlaceId' was not found in this trip.")),
                        )
                    }
                    targetPlaceId
                }

                PatchValue.Null -> null

                PatchValue.Unset -> when (request.location) {
                    PatchValue.Unset -> existing.savedPlaceId

                    PatchValue.Null -> null

                    is PatchValue.Present -> {
                        if (location != null && ItineraryValidator.isSameVenue(location, existing.location)) {
                            existing.savedPlaceId
                        } else {
                            null
                        }
                    }
                }
            }

            repository.updateStopDetails(
                conn = conn,
                stopId = stopId,
                tripId = tripId,
                category = category,
                title = title,
                start = start,
                end = end,
                durationMinutes = durationMinutes,
                location = location,
                arrivalLocation = arrivalLocation,
                notes = notes,
                savedPlaceId = savedPlaceId,
                now = now,
            )

            if (validatedBookings != null) {
                repository.syncLegacyStopBookings(conn, tripId, stopId, title, category, validatedBookings, now)
            }
            bookingService.applyBookingChanges(
                conn, tripId, stopId, request.bookingChanges, validatedBookings != null, title, category, start, end, now,
            )

            // A departure override belongs to the old schedule. Preserve it for
            // unrelated edits such as changing the title or notes.
            if (existing.departureTime != null && (start != existing.start || end != existing.end || durationMinutes != existing.durationMinutes)) {
                repository.clearDelay(conn, tripId, stopId)
            }
            val startChanged = start != existing.start
            val effectiveTargetPosition: Int? = when {
                requestedPosition != null -> requestedPosition

                start != null && (targetDayDate != existing.dayDate || startChanged) -> {
                    val targetStops = repository.listStopRecordsForDay(conn, tripId, targetDayDate)
                        .filterNot { it.id == stopId }
                    chronologicalInsertIndex(targetStops, start)
                }

                else -> null
            }

            if (targetDayDate != existing.dayDate || (effectiveTargetPosition != null && effectiveTargetPosition != existing.position)) {
                relocateStop(
                    conn = conn,
                    tripId = tripId,
                    stopId = stopId,
                    sourceDayDate = existing.dayDate,
                    targetDayDate = targetDayDate,
                    targetPosition = effectiveTargetPosition,
                    positionFieldName = "position",
                    now = now,
                )
            }

            repository.bumpTripRevision(conn, tripId, now)
            val snapshot = repository.loadTripSnapshot(conn, tripId, userId, now)
            val updatedStop = findStopInSnapshot(snapshot, stopId)
            StopMutationResponse(stop = updatedStop, snapshot = snapshot)
        }
    }

    fun moveStop(tripId: UUID, userId: UUID, stopId: UUID, request: MoveStopRequest): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val targetDayDate = Validation.parseLocalDate(request.targetDayDate, "targetDayDate", errors)
        if (request.targetPosition != null && request.targetPosition < 0) {
            errors.add(FieldError("targetPosition", "Must be >= 0."))
        }
        if (errors.isNotEmpty() || targetDayDate == null) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val existing = repository.findStop(conn, tripId, stopId)
                ?: throw NotFoundException("Stop '$stopId' was not found in trip '$tripId'.")

            val (newStart, newEnd) = if (request.clearTimes) {
                null to null
            } else if (targetDayDate != existing.dayDate) {
                val deltaDays = ChronoUnit.DAYS.between(existing.dayDate, targetDayDate)
                val shiftedStart = ItineraryValidator.shiftMoment(existing.start, deltaDays)
                val shiftedEnd = ItineraryValidator.shiftMoment(existing.end, deltaDays)
                val shiftErrors = mutableListOf<FieldError>()
                ItineraryValidator.validateDstGap(shiftedStart, "start", shiftErrors)
                ItineraryValidator.validateDstGap(shiftedEnd, "end", shiftErrors)
                ItineraryValidator.validateMomentOrder(shiftedStart, shiftedEnd, shiftErrors)
                if (shiftErrors.isNotEmpty()) {
                    throw ValidationException(
                        shiftErrors,
                        "Shifted stop times are invalid for day $targetDayDate; adjust times or pass clearTimes=true.",
                    )
                }
                shiftedStart to shiftedEnd
            } else {
                existing.start to existing.end
            }

            val effectiveMovePosition = request.targetPosition ?: if (newStart != null && targetDayDate != existing.dayDate) {
                val targetStops = repository.listStopRecordsForDay(conn, tripId, targetDayDate)
                    .filterNot { it.id == stopId }
                chronologicalInsertIndex(targetStops, newStart)
            } else {
                null
            }

            relocateStop(
                conn = conn,
                tripId = tripId,
                stopId = stopId,
                sourceDayDate = existing.dayDate,
                targetDayDate = targetDayDate,
                targetPosition = effectiveMovePosition,
                positionFieldName = "targetPosition",
                now = now,
            )
            if (newStart != existing.start || newEnd != existing.end) {
                repository.updateStopSchedule(conn, stopId, tripId, newStart, newEnd, now)
                if (existing.departureTime != null) repository.clearDelay(conn, tripId, stopId)
            }
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun reorderDayStops(tripId: UUID, userId: UUID, request: ReorderDayStopsRequest): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val dayDate = Validation.parseLocalDate(request.dayDate, "dayDate", errors)
        val parsedIds = mutableListOf<UUID>()
        val seenIds = mutableSetOf<UUID>()
        request.stopIds.forEachIndexed { index, rawId ->
            val parsed = try {
                UUID.fromString(rawId.trim())
            } catch (_: IllegalArgumentException) {
                errors.add(FieldError("stopIds[$index]", "Must be a valid UUID."))
                null
            }
            if (parsed != null) {
                if (!seenIds.add(parsed)) {
                    errors.add(FieldError("stopIds[$index]", "Duplicate stop id '$parsed'."))
                } else {
                    parsedIds.add(parsed)
                }
            }
        }
        if (errors.isNotEmpty() || dayDate == null) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val existingIds = repository.listStopIdsForDay(conn, tripId, dayDate)
            if (parsedIds.size != existingIds.size || parsedIds.toSet() != existingIds.toSet()) {
                throw ValidationException(
                    listOf(
                        FieldError(
                            "stopIds",
                            "Must contain every stop currently on day $dayDate exactly once.",
                        ),
                    ),
                )
            }
            repository.reindexDayStops(conn, tripId, dayDate, parsedIds, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun deleteStop(tripId: UUID, userId: UUID, stopId: UUID, expectedRevision: Long): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole = TripRole.EDITOR)
            val existing = repository.findStop(conn, tripId, stopId)
                ?: throw NotFoundException("Stop '$stopId' was not found in trip '$tripId'.")

            repository.deleteStop(conn, tripId, stopId)
            val remaining = repository.listStopIdsForDay(conn, tripId, existing.dayDate)
            repository.reindexDayStops(conn, tripId, existing.dayDate, remaining, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    private fun chronologicalInsertIndex(
        existingStops: List<StopRecord>,
        start: ValidatedMoment,
    ): Int {
        val index = existingStops.indexOfFirst { other ->
            val otherStart = other.start ?: return@indexOfFirst false
            compareValidatedMoments(otherStart, start) > 0
        }
        return if (index >= 0) index else existingStops.size
    }

    private fun compareValidatedMoments(a: ValidatedMoment, b: ValidatedMoment): Int {
        val zoneA = a.timeZone
        val zoneB = b.timeZone
        if (zoneA != null && zoneB != null) {
            val instantA = ZonedDateTime.of(a.date, a.time, ZoneId.of(zoneA)).toInstant()
            val instantB = ZonedDateTime.of(b.date, b.time, ZoneId.of(zoneB)).toInstant()
            val cmp = instantA.compareTo(instantB)
            if (cmp != 0) return cmp
        }
        val dateCmp = a.date.compareTo(b.date)
        if (dateCmp != 0) return dateCmp
        return a.time.compareTo(b.time)
    }

    private fun ValidatedLocation.withExistingMetadata(previous: ValidatedLocation?): ValidatedLocation {
        if (metadata != null || previous?.metadata == null) return this
        val samePin = latitude != null && latitude == previous.latitude && longitude == previous.longitude
        val sameLabel = latitude == null && previous.latitude == null && name == previous.name && address == previous.address
        return if (samePin || sameLabel) copy(metadata = previous.metadata) else this
    }

    private fun relocateStop(
        conn: Connection,
        tripId: UUID,
        stopId: UUID,
        sourceDayDate: LocalDate,
        targetDayDate: LocalDate,
        targetPosition: Int?,
        positionFieldName: String,
        now: Instant,
    ) {
        if (sourceDayDate == targetDayDate) {
            val dayIds = repository.listStopIdsForDay(conn, tripId, sourceDayDate)
            dayIds.remove(stopId)
            val insertAt = targetPosition ?: dayIds.size
            if (insertAt > dayIds.size) {
                throw ValidationException(
                    listOf(FieldError(positionFieldName, "Must be between 0 and ${dayIds.size} for day $targetDayDate.")),
                )
            }
            dayIds.add(insertAt, stopId)
            repository.reindexDayStops(conn, tripId, sourceDayDate, dayIds, now)
        } else {
            val sourceIds = repository.listStopIdsForDay(conn, tripId, sourceDayDate)
            sourceIds.remove(stopId)
            val targetIds = repository.listStopIdsForDay(conn, tripId, targetDayDate)
            val insertAt = targetPosition ?: targetIds.size
            if (insertAt > targetIds.size) {
                throw ValidationException(
                    listOf(FieldError(positionFieldName, "Must be between 0 and ${targetIds.size} for day $targetDayDate.")),
                )
            }
            targetIds.add(insertAt, stopId)
            repository.reindexDayStops(conn, tripId, sourceDayDate, sourceIds, now)
            repository.reindexDayStops(conn, tripId, targetDayDate, targetIds, now)
        }
    }

    private fun findStopInSnapshot(snapshot: TripSnapshot, stopId: UUID) = snapshot.days
        .asSequence()
        .flatMap { it.stops.asSequence() }
        .firstOrNull { it.id == stopId.toString() }
        ?: throw IllegalStateException("Stop '$stopId' missing from freshly loaded snapshot.")
}
