package app.illuc.backend.trips

import app.illuc.backend.auth.AuthService
import app.illuc.backend.auth.InstanceRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.db.Database
import app.illuc.backend.http.BadRequestException
import app.illuc.backend.http.ConflictException
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.PatchValue
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.ItineraryValidator
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.ReorderDayStopsRequest
import app.illuc.backend.itinerary.UpdateStopRequest
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.maps.AddSavedPlaceToItineraryRequest
import app.illuc.backend.maps.SavedMapRepository
import java.sql.Connection
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class TripService(
    private val database: Database,
    private val authService: AuthService? = null,
    private val repository: TripRepository = TripRepository(),
    private val clock: Clock = Clock.systemUTC(),
) {
    fun listTrips(userId: UUID): TripListResponse =
        database.inTransaction(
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

    internal fun getRoutingContext(tripId: UUID, userId: UUID, includeStops: Boolean): TripRoutingContext =
        database.inTransaction(isolation = Connection.TRANSACTION_REPEATABLE_READ, readOnly = true) { conn ->
            val trip = repository.requireTripAccess(conn, tripId, userId, minRole = TripRole.VIEWER)
            val stops = if (includeStops) repository.loadTripStops(conn, tripId) else emptyList()
            TripRoutingContext(trip.revision, stops)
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
                snapshotVersion = 1,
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
        userInstanceRole: InstanceRole,
    ): TripMembersResponse {
        val now = Instant.now(clock)
        return database.inTransaction(
            isolation = Connection.TRANSACTION_REPEATABLE_READ,
            readOnly = true,
        ) { conn ->
            val trip = repository.requireTripAccess(conn, tripId, userId, minRole = TripRole.VIEWER)
            val members = repository.listTripMembers(conn, trip)
            val pendingInvites = if (trip.role.isOwner && userInstanceRole == InstanceRole.ADMIN && authService != null) {
                authService.listPendingTripInvitationsForOwner(conn, userId, tripId, now)
            } else {
                emptyList()
            }
            TripMembersResponse(
                tripId = tripId.toString(),
                myRole = trip.role,
                members = members,
                pendingInvitations = pendingInvites,
            )
        }
    }

    fun addMember(tripId: UUID, actingUserId: UUID, request: AddTripMemberRequest): TripMember {
        val normalizedUsername = request.username.trim().lowercase()
        if (normalizedUsername.isEmpty()) {
            throw ValidationException(listOf(FieldError("username", "Must not be blank.")))
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            val trip = repository.requireTripAccess(conn, tripId, actingUserId, minRole = TripRole.OWNER, forUpdate = true)
            val target = repository.findActiveUserByUsername(conn, normalizedUsername)
                ?: throw NotFoundException("Active user '$normalizedUsername' was not found.", code = "user_not_found")
            val targetId = UUID.fromString(target.id)

            if (targetId == trip.ownerId || repository.isTripCollaborator(conn, tripId, targetId)) {
                throw ConflictException(
                    code = "already_member",
                    message = "User '@${target.username}' is already a member of this trip.",
                )
            }

            repository.insertTripMember(conn, tripId, targetId, request.role, actingUserId, now)
            repository.bumpTripRevision(conn, tripId, now)
            TripMember(
                user = target,
                role = request.role.toTripRole(),
                joinedAt = now.toString(),
            )
        }
    }

    fun updateMemberRole(
        tripId: UUID,
        actingUserId: UUID,
        targetUserId: UUID,
        request: UpdateTripMemberRequest,
    ): TripMember {
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            val trip = repository.requireTripAccess(conn, tripId, actingUserId, minRole = TripRole.OWNER, forUpdate = true)
            if (targetUserId == trip.ownerId) {
                throw BadRequestException(
                    code = "cannot_change_owner_role",
                    message = "Cannot change the trip owner's role. Transfer ownership instead.",
                )
            }
            val joinedAt = repository.updateTripMemberRole(conn, tripId, targetUserId, request.role, now)
                ?: throw NotFoundException("Trip member was not found.")
            val user = repository.findUserSummary(conn, targetUserId)
                ?: throw NotFoundException("Trip member was not found.")
            repository.bumpTripRevision(conn, tripId, now)
            TripMember(
                user = user,
                role = request.role.toTripRole(),
                joinedAt = joinedAt.toString(),
            )
        }
    }

    fun removeMember(tripId: UUID, actingUserId: UUID, targetUserId: UUID) {
        val now = Instant.now(clock)
        database.inTransaction { conn ->
            val trip = repository.requireTripAccess(conn, tripId, actingUserId, minRole = TripRole.OWNER, forUpdate = true)
            if (targetUserId == trip.ownerId) {
                throw BadRequestException(
                    code = "owner_cannot_be_removed",
                    message = "The trip owner cannot be removed. Transfer ownership or delete the trip instead.",
                )
            }
            val removed = repository.deleteTripMember(conn, tripId, targetUserId)
            if (!removed) {
                throw NotFoundException("Trip member was not found.")
            }
            repository.bumpTripRevision(conn, tripId, now)
        }
    }

    fun transferOwnership(
        tripId: UUID,
        actingUserId: UUID,
        request: TransferTripOwnershipRequest,
    ): TripMembersResponse {
        val newOwnerId = try {
            UUID.fromString(request.newOwnerUserId.trim())
        } catch (_: IllegalArgumentException) {
            throw ValidationException(listOf(FieldError("newOwnerUserId", "Must be a valid UUID.")))
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            val trip = repository.requireTripAccess(conn, tripId, actingUserId, minRole = TripRole.OWNER, forUpdate = true)
            if (newOwnerId == trip.ownerId) {
                throw BadRequestException(
                    code = "already_owner",
                    message = "That user already owns this trip.",
                )
            }
            repository.findActiveUserById(conn, newOwnerId)
                ?: throw NotFoundException("Target user was not found or is disabled.", code = "user_not_found")

            repository.transferTripOwnership(conn, tripId, actingUserId, newOwnerId, now)
            val updatedTrip = repository.requireTripAccess(conn, tripId, actingUserId, minRole = TripRole.VIEWER)
            TripMembersResponse(
                tripId = tripId.toString(),
                myRole = updatedTrip.role,
                members = repository.listTripMembers(conn, updatedTrip),
                pendingInvitations = emptyList(),
            )
        }
    }

    fun leaveTrip(tripId: UUID, userId: UUID) {
        val now = Instant.now(clock)
        database.inTransaction { conn ->
            val trip = repository.requireTripAccess(conn, tripId, userId, minRole = TripRole.VIEWER, forUpdate = true)
            if (trip.role.isOwner) {
                throw ConflictException(
                    code = "owner_cannot_leave",
                    message = "Transfer ownership to another member before leaving this trip.",
                )
            }
            repository.deleteTripMember(conn, tripId, userId)
            repository.bumpTripRevision(conn, tripId, now)
        }
    }

    // --- Stops ---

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
                notes = place.notes,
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
        val location = ItineraryValidator.validateLocation(request.location, "location", errors)
        val arrivalLocation = ItineraryValidator.validateLocation(request.arrivalLocation, "arrivalLocation", errors)
        val notes = Validation.normalizeOptionalText(request.notes, "notes", 10_000, errors)
        val bookings = ItineraryValidator.validateBookings(request.bookings, errors)

        if (errors.isNotEmpty() || dayDate == null) {
            throw ValidationException(errors)
        }

        lockTrip()
        val stopId = UUID.randomUUID()
        val dayIds = repository.listStopIdsForDay(conn, tripId, dayDate)
        val targetIndex = request.position ?: dayIds.size
        if (targetIndex > dayIds.size) {
            throw ValidationException(
                listOf(FieldError("position", "Must be between 0 and ${dayIds.size} for day $dayDate.")),
            )
        }

        repository.insertStop(
            conn = conn,
            id = stopId,
            tripId = tripId,
            dayDate = dayDate,
            position = targetIndex,
            category = request.category,
            title = title,
            start = start,
            end = end,
            location = location,
            arrivalLocation = arrivalLocation,
            notes = notes,
            now = now,
        )
        dayIds.add(targetIndex, stopId)
        repository.reindexDayStops(conn, tripId, dayDate, dayIds, now)
        repository.replaceStopBookings(conn, stopId, bookings, now)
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
                PatchValue.Unset -> existing.category
                PatchValue.Null -> existing.category
                is PatchValue.Present -> patch.value
            }
            val title = when (val patch = request.title) {
                PatchValue.Unset -> existing.title
                PatchValue.Null -> existing.title
                is PatchValue.Present -> Validation.validateRequiredText(patch.value, "title", 200, errors)
            }
            val start = when (val patch = request.start) {
                PatchValue.Unset -> existing.start
                PatchValue.Null -> null
                is PatchValue.Present -> ItineraryValidator.validateMoment(patch.value, "start", errors)
            }
            val end = when (val patch = request.end) {
                PatchValue.Unset -> existing.end
                PatchValue.Null -> null
                is PatchValue.Present -> ItineraryValidator.validateMoment(patch.value, "end", errors)
            }
            ItineraryValidator.validateMomentOrder(start, end, errors)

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

            if (errors.isNotEmpty()) {
                throw ValidationException(errors)
            }

            repository.updateStopDetails(
                conn = conn,
                stopId = stopId,
                tripId = tripId,
                category = category,
                title = title,
                start = start,
                end = end,
                location = location,
                arrivalLocation = arrivalLocation,
                notes = notes,
                now = now,
            )

            if (validatedBookings != null) {
                repository.replaceStopBookings(conn, stopId, validatedBookings, now)
            }

            if (targetDayDate != existing.dayDate || (requestedPosition != null && requestedPosition != existing.position)) {
                relocateStop(
                    conn = conn,
                    tripId = tripId,
                    stopId = stopId,
                    sourceDayDate = existing.dayDate,
                    targetDayDate = targetDayDate,
                    targetPosition = requestedPosition,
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

            relocateStop(
                conn = conn,
                tripId = tripId,
                stopId = stopId,
                sourceDayDate = existing.dayDate,
                targetDayDate = targetDayDate,
                targetPosition = request.targetPosition,
                positionFieldName = "targetPosition",
                now = now,
            )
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

    private fun findStopInSnapshot(snapshot: TripSnapshot, stopId: UUID) =
        snapshot.days
            .asSequence()
            .flatMap { it.stops.asSequence() }
            .firstOrNull { it.id == stopId.toString() }
            ?: throw IllegalStateException("Stop '$stopId' missing from freshly loaded snapshot.")
}

internal data class TripRoutingContext(val revision: Long, val stops: List<ItineraryStop>)
