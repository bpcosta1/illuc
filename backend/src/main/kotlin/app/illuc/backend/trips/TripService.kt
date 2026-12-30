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

class TripService(
    private val database: Database,
    private val authService: AuthService? = null,
    private val repository: TripRepository = TripRepository(),
    private val eventRepository: TripEventRepository = TripEventRepository(),
    private val clock: Clock = Clock.systemUTC(),
) {
    private val tripMembershipService = TripMembershipService(database, repository, clock)
    private val tripBookingService = TripBookingService(database, repository, eventRepository, clock)
    private val tripPlanningService = TripPlanningService(database, repository, eventRepository, clock, tripBookingService)
    private val tripStopService = TripStopService(database, repository, clock, tripBookingService)

    fun listTrips(userId: UUID): TripListResponse = database.inTransaction(
        isolation = Connection.TRANSACTION_READ_COMMITTED,
        readOnly = true,
    ) { conn ->
        TripListResponse(trips = repository.listTripSummaries(conn, userId))
    }

    fun getTripSnapshot(tripId: UUID, userId: UUID): TripSnapshot {
        val now = Instant.now(clock)
        return database.inTransaction(
            isolation = Connection.TRANSACTION_REPEATABLE_READ,
            readOnly = true,
        ) { conn ->
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun getAllTripsSnapshot(userId: UUID): AllTripsSnapshotResponse {
        val now = Instant.now(clock)
        return database.inTransaction(
            isolation = Connection.TRANSACTION_REPEATABLE_READ,
            readOnly = true,
        ) { conn ->
            repository.loadAllTripSnapshots(conn, userId, now)
        }
    }

    internal fun getRoutingContext(tripId: UUID, userId: UUID, includeStops: Boolean): TripRoutingContext = database.inTransaction(isolation = Connection.TRANSACTION_REPEATABLE_READ, readOnly = true) { conn ->
        val trip = repository.requireTripAccess(conn, tripId, userId, minRole = TripRole.VIEWER)
        val stops = if (includeStops) repository.loadTripStops(conn, tripId) else emptyList()
        val bookedStopIds = if (includeStops) {
            repository.listBookedStopIds(conn, tripId).mapTo(hashSetOf()) { it.toString() }
        } else {
            emptySet()
        }
        TripRoutingContext(trip.revision, stops, bookedStopIds)
    }

    fun createTrip(userId: UUID, request: CreateTripRequest): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        val title = Validation.validateRequiredText(request.title, "title", 200, errors)
        val description = Validation.normalizeOptionalText(request.description, "description", 4000, errors)
        val startDate = request.startDate?.let { Validation.parseLocalDate(it, "startDate", errors) }
        val endDate = request.endDate?.let { Validation.parseLocalDate(it, "endDate", errors) }
        val homeTimeZone = Validation.validateTimeZone(request.homeTimeZone, "homeTimeZone", errors)
        val destination = validateDestination(request.destination, errors)

        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            errors.add(FieldError("endDate", "Must not be earlier than startDate."))
        }
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        val id = UUID.randomUUID()
        return database.inTransaction { conn ->
            val trip = repository.insertTrip(
                conn = conn,
                id = id,
                ownerId = userId,
                title = title,
                description = description,
                startDate = startDate,
                endDate = endDate,
                homeTimeZone = homeTimeZone,
                destination = destination,
                now = now,
            )
            TripSnapshot(
                trip = trip.toDto(),
                days = emptyList(),
                snapshotVersion = 2,
                generatedAt = now.toString(),
            )
        }
    }

    fun updateTrip(tripId: UUID, userId: UUID, request: UpdateTripRequest): TripSnapshot {
        val preErrors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, preErrors)
        if (request.title is PatchValue.Null) {
            preErrors.add(FieldError("title", "Must not be null."))
        }
        if (preErrors.isNotEmpty()) {
            throw ValidationException(preErrors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            val existing = repository.lockTripForUpdate(
                conn,
                tripId,
                userId,
                request.expectedRevision,
                minRole = TripRole.EDITOR,
            )
            val errors = mutableListOf<FieldError>()

            val title = when (val patch = request.title) {
                PatchValue.Unset -> existing.title
                PatchValue.Null -> existing.title
                is PatchValue.Present -> Validation.validateRequiredText(patch.value, "title", 200, errors)
            }
            val description = when (val patch = request.description) {
                PatchValue.Unset -> existing.description
                PatchValue.Null -> null
                is PatchValue.Present -> Validation.normalizeOptionalText(patch.value, "description", 4000, errors)
            }
            val startDate = when (val patch = request.startDate) {
                PatchValue.Unset -> existing.startDate
                PatchValue.Null -> null
                is PatchValue.Present -> Validation.parseLocalDate(patch.value, "startDate", errors)
            }
            val endDate = when (val patch = request.endDate) {
                PatchValue.Unset -> existing.endDate
                PatchValue.Null -> null
                is PatchValue.Present -> Validation.parseLocalDate(patch.value, "endDate", errors)
            }
            val homeTimeZone = when (val patch = request.homeTimeZone) {
                PatchValue.Unset -> existing.homeTimeZone
                PatchValue.Null -> null
                is PatchValue.Present -> Validation.validateTimeZone(patch.value, "homeTimeZone", errors)
            }

            val destination = when (val patch = request.destination) {
                PatchValue.Unset -> existing.destination
                PatchValue.Null -> null
                is PatchValue.Present -> validateDestination(patch.value, errors)
            }

            if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
                errors.add(FieldError("endDate", "Must not be earlier than startDate."))
            }
            if (errors.isNotEmpty()) {
                throw ValidationException(errors)
            }

            if (request.shiftFlexibleDays && existing.startDate != null && startDate != null && startDate != existing.startDate) {
                val deltaDays = ChronoUnit.DAYS.between(existing.startDate, startDate)
                shiftFlexiblePlan(conn, tripId, deltaDays, now)
            }

            repository.updateTripFields(
                conn = conn,
                tripId = tripId,
                title = title,
                description = description,
                startDate = startDate,
                endDate = endDate,
                homeTimeZone = homeTimeZone,
                destination = destination,
                now = now,
            )
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    private fun shiftFlexiblePlan(
        conn: Connection,
        tripId: UUID,
        deltaDays: Long,
        now: Instant,
    ) {
        val allStops = repository.listStopRecordsForTrip(conn, tripId)
        val bookedStopIds = repository.listBookedStopIds(conn, tripId)

        val (fixedStops, flexibleStops) = allStops.partition { stop ->
            stop.category in FIXED_SHIFT_CATEGORIES || stop.id in bookedStopIds
        }

        val shiftErrors = mutableListOf<FieldError>()
        val shiftedScheduleByStop = mutableMapOf<UUID, Pair<ValidatedMoment?, ValidatedMoment?>>()
        flexibleStops.forEach { stop ->
            val shiftedStart = ItineraryValidator.shiftMoment(stop.start, deltaDays)
            val shiftedEnd = ItineraryValidator.shiftMoment(stop.end, deltaDays)
            ItineraryValidator.validateDstGap(shiftedStart, "stops.${stop.id}.start", shiftErrors)
            ItineraryValidator.validateDstGap(shiftedEnd, "stops.${stop.id}.end", shiftErrors)
            ItineraryValidator.validateMomentOrder(
                shiftedStart,
                shiftedEnd,
                shiftErrors,
                endFieldName = "stops.${stop.id}.end",
            )
            shiftedScheduleByStop[stop.id] = shiftedStart to shiftedEnd
        }
        if (shiftErrors.isNotEmpty()) {
            throw ValidationException(
                shiftErrors,
                "Could not shift flexible stops because one or more shifted times are invalid across a daylight-saving transition.",
            )
        }

        if (flexibleStops.isNotEmpty()) {
            val fixedByDay = fixedStops.groupBy { it.dayDate }
            val incomingFlexibleByDay = flexibleStops.groupBy { it.dayDate.plusDays(deltaDays) }
            val affectedDates = (allStops.map { it.dayDate } + incomingFlexibleByDay.keys).toSortedSet()

            val updates = mutableListOf<StopShiftUpdate>()
            affectedDates.forEach { day ->
                val orderedForDay = buildList {
                    fixedByDay[day].orEmpty()
                        .sortedWith(compareBy<StopRecord> { it.position }.thenBy { it.id.toString() })
                        .forEach { stop ->
                            add(Triple(stop, stop.start, stop.end))
                        }
                    incomingFlexibleByDay[day].orEmpty()
                        .sortedWith(compareBy<StopRecord> { it.position }.thenBy { it.id.toString() })
                        .forEach { stop ->
                            val (shiftedStart, shiftedEnd) = shiftedScheduleByStop.getValue(stop.id)
                            add(Triple(stop, shiftedStart, shiftedEnd))
                        }
                }
                orderedForDay.forEachIndexed { newPosition, (stop, newStart, newEnd) ->
                    if (stop.dayDate != day || stop.position != newPosition || stop.start != newStart || stop.end != newEnd) {
                        updates.add(
                            StopShiftUpdate(
                                stopId = stop.id,
                                dayDate = day,
                                position = newPosition,
                                start = newStart,
                                end = newEnd,
                            ),
                        )
                    }
                }
            }
            repository.batchUpdateStopSchedulesAndPositions(conn, tripId, updates, now)
        }

        val existingDays = repository.loadTripDaysForTrips(conn, listOf(tripId))[tripId].orEmpty()
        if (existingDays.isNotEmpty()) {
            val fixedDayDates = fixedStops.mapTo(hashSetOf()) { it.dayDate }
            val occupiedDates = existingDays
                .filter { it.dayDate in fixedDayDates }
                .mapTo(hashSetOf()) { it.dayDate }
            val flexibleDays = existingDays.filter { it.dayDate !in fixedDayDates }
            val stayingFlexible = mutableSetOf<LocalDate>()

            var changed = true
            while (changed) {
                changed = false
                for (day in flexibleDays) {
                    if (day.dayDate in stayingFlexible) continue
                    val targetDate = day.dayDate.plusDays(deltaDays)
                    if (targetDate in occupiedDates) {
                        stayingFlexible.add(day.dayDate)
                        occupiedDates.add(day.dayDate)
                        changed = true
                    }
                }
            }

            val movingDays = flexibleDays.filter { it.dayDate !in stayingFlexible }
            if (movingDays.isNotEmpty()) {
                repository.replaceShiftedTripDays(
                    conn = conn,
                    tripId = tripId,
                    datesToDelete = movingDays.map { it.dayDate },
                    rowsToInsert = movingDays.map { it.copy(dayDate = it.dayDate.plusDays(deltaDays)) },
                    now = now,
                )
            }
        }
    }

    private fun validateDestination(destination: Location?, errors: MutableList<FieldError>): Location? {
        val location = ItineraryValidator.validateLocation(destination, "destination", errors) ?: return null
        if (location.latitude == null && location.longitude == null) {
            errors.add(FieldError("destination", "Provide latitude and longitude."))
        }
        return location.toDto()
    }

    fun deleteTrip(tripId: UUID, userId: UUID, expectedRevision: Long) {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole = TripRole.OWNER)
            repository.deleteTrip(conn, tripId)
        }
    }

    // --- Trip membership & ownership ---

    fun listMembers(
        tripId: UUID,
        userId: UUID,
        @Suppress("UNUSED_PARAMETER") userInstanceRole: InstanceRole,
    ): TripMembersResponse = tripMembershipService.listMembers(tripId, userId, userInstanceRole)

    fun listTripInvitations(tripId: UUID, actingUserId: UUID): TripInvitationListResponse = tripMembershipService.listTripInvitations(tripId, actingUserId)

    fun createTripInvitation(
        tripId: UUID,
        actingUserId: UUID,
        request: CreateTripInvitationRequest,
    ): CreatedTripInvitationResponse = tripMembershipService.createTripInvitation(tripId, actingUserId, request)

    fun revokeTripInvitation(
        tripId: UUID,
        actingUserId: UUID,
        invitationId: UUID,
    ) = tripMembershipService.revokeTripInvitation(tripId, actingUserId, invitationId)

    fun previewTripInvitation(token: String, userId: UUID): TripInvitationPreview = tripMembershipService.previewTripInvitation(token, userId)

    fun acceptTripInvitation(token: String, userId: UUID): AcceptTripInvitationResponse = tripMembershipService.acceptTripInvitation(token, userId)

    fun updateMemberRole(
        tripId: UUID,
        actingUserId: UUID,
        targetUserId: UUID,
        request: UpdateTripMemberRequest,
    ): TripMember = tripMembershipService.updateMemberRole(tripId, actingUserId, targetUserId, request)

    fun removeMember(tripId: UUID, actingUserId: UUID, targetUserId: UUID, revokeInvitations: Boolean = false) = tripMembershipService.removeMember(tripId, actingUserId, targetUserId, revokeInvitations)

    fun transferOwnership(
        tripId: UUID,
        actingUserId: UUID,
        request: TransferTripOwnershipRequest,
    ): TripMembersResponse = tripMembershipService.transferOwnership(tripId, actingUserId, request)

    fun leaveTrip(tripId: UUID, userId: UUID) = tripMembershipService.leaveTrip(tripId, userId)

    fun updateDay(
        tripId: UUID,
        userId: UUID,
        dayDate: LocalDate,
        request: WriteDayRequest,
    ): TripSnapshot = tripPlanningService.updateDay(tripId, userId, dayDate, request)

    fun upsertTravelLegPreference(
        tripId: UUID,
        userId: UUID,
        request: WriteTravelLegPreferenceRequest,
    ): TripSnapshot = tripPlanningService.upsertTravelLegPreference(tripId, userId, request)

    fun deleteTravelLegPreference(
        tripId: UUID,
        userId: UUID,
        fromEndpoint: String?,
        toEndpoint: String?,
        expectedRevision: Long,
    ): TripSnapshot = tripPlanningService.deleteTravelLegPreference(tripId, userId, fromEndpoint, toEndpoint, expectedRevision)

    fun createCollection(
        tripId: UUID,
        userId: UUID,
        request: WriteCollectionRequest,
    ): TripSnapshot = tripPlanningService.createCollection(tripId, userId, request)

    fun updateCollection(
        tripId: UUID,
        userId: UUID,
        collectionId: UUID,
        request: WriteCollectionRequest,
    ): TripSnapshot = tripPlanningService.updateCollection(tripId, userId, collectionId, request)

    fun deleteCollection(
        tripId: UUID,
        userId: UUID,
        collectionId: UUID,
        expectedRevision: Long,
    ): TripSnapshot = tripPlanningService.deleteCollection(tripId, userId, collectionId, expectedRevision)

    fun createBooking(
        tripId: UUID,
        userId: UUID,
        request: WriteBookingRequest,
    ): TripSnapshot = tripBookingService.createBooking(tripId, userId, request)

    fun updateBooking(
        tripId: UUID,
        userId: UUID,
        bookingId: UUID,
        request: WriteBookingRequest,
    ): TripSnapshot = tripBookingService.updateBooking(tripId, userId, bookingId, request)

    fun deleteBooking(
        tripId: UUID,
        userId: UUID,
        bookingId: UUID,
        expectedRevision: Long,
    ): TripSnapshot = tripBookingService.deleteBooking(tripId, userId, bookingId, expectedRevision)

    fun createStop(tripId: UUID, userId: UUID, request: CreateStopRequest): StopMutationResponse = tripStopService.createStop(tripId, userId, request)

    fun addSavedPlaceToItinerary(
        tripId: UUID,
        userId: UUID,
        placeId: UUID,
        request: AddSavedPlaceToItineraryRequest,
    ): StopMutationResponse = tripStopService.addSavedPlaceToItinerary(tripId, userId, placeId, request)

    fun updateStop(tripId: UUID, userId: UUID, stopId: UUID, request: UpdateStopRequest): StopMutationResponse = tripStopService.updateStop(tripId, userId, stopId, request)

    fun moveStop(tripId: UUID, userId: UUID, stopId: UUID, request: MoveStopRequest): TripSnapshot = tripStopService.moveStop(tripId, userId, stopId, request)

    fun reorderDayStops(tripId: UUID, userId: UUID, request: ReorderDayStopsRequest): TripSnapshot = tripStopService.reorderDayStops(tripId, userId, request)

    fun deleteStop(tripId: UUID, userId: UUID, stopId: UUID, expectedRevision: Long): TripSnapshot = tripStopService.deleteStop(tripId, userId, stopId, expectedRevision)

    companion object {
        private val FIXED_SHIFT_CATEGORIES = setOf(
            StopCategory.FLIGHT,
            StopCategory.TRANSIT,
            StopCategory.LODGING,
        )
    }
}

internal data class TripRoutingContext(
    val revision: Long,
    val stops: List<ItineraryStop>,
    val bookedStopIds: Set<String> = emptySet(),
)
