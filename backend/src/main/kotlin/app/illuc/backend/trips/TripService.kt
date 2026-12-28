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
    ): TripMembersResponse {
        val now = Instant.now(clock)
        return database.inTransaction(
            isolation = Connection.TRANSACTION_REPEATABLE_READ,
            readOnly = true,
        ) { conn ->
            val trip = repository.requireTripAccess(conn, tripId, userId, minRole = TripRole.VIEWER)
            val members = repository.listTripMembers(conn, trip)
            val tripInvites = if (trip.role.isOwner) {
                repository.listActiveTripInvitations(conn, tripId, now)
            } else {
                emptyList()
            }
            TripMembersResponse(
                tripId = tripId.toString(),
                myRole = trip.role,
                members = members,
                pendingInvitations = emptyList(),
                tripInvitations = tripInvites,
            )
        }
    }

    fun listTripInvitations(tripId: UUID, actingUserId: UUID): TripInvitationListResponse {
        val now = Instant.now(clock)
        return database.inTransaction(
            isolation = Connection.TRANSACTION_REPEATABLE_READ,
            readOnly = true,
        ) { conn ->
            repository.requireTripAccess(conn, tripId, actingUserId, minRole = TripRole.OWNER)
            TripInvitationListResponse(
                invitations = repository.listActiveTripInvitations(conn, tripId, now),
            )
        }
    }

    fun createTripInvitation(
        tripId: UUID,
        actingUserId: UUID,
        request: CreateTripInvitationRequest,
    ): CreatedTripInvitationResponse {
        val errors = mutableListOf<FieldError>()
        val expiresInDays = request.expiresInDays ?: DEFAULT_TRIP_INVITE_EXPIRY_DAYS
        if (expiresInDays !in 1..MAX_TRIP_INVITE_EXPIRY_DAYS) {
            errors.add(FieldError("expiresInDays", "Must be between 1 and $MAX_TRIP_INVITE_EXPIRY_DAYS days."))
        }
        val note = Validation.normalizeOptionalText(request.note, "note", 200, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        val expiresAt = now.plus(expiresInDays.toLong(), ChronoUnit.DAYS)
        val invitationId = UUID.randomUUID()
        val token = generateTripInviteToken()
        val tokenHash = sha256Hex(token)

        val info = database.inTransaction { conn ->
            repository.requireTripAccess(conn, tripId, actingUserId, minRole = TripRole.OWNER, forUpdate = true)
            val creator = repository.findUserSummary(conn, actingUserId)
                ?: throw NotFoundException("User was not found.")
            repository.insertTripInvitation(
                conn = conn,
                id = invitationId,
                tripId = tripId,
                tokenHash = tokenHash,
                createdByUserId = actingUserId,
                role = request.role,
                note = note,
                expiresAt = expiresAt,
                now = now,
            )
            TripInvitationInfo(
                id = invitationId.toString(),
                role = request.role,
                note = note,
                expiresAt = expiresAt.toString(),
                revokedAt = null,
                usesCount = 0,
                lastUsedAt = null,
                createdAt = now.toString(),
                createdBy = creator,
            )
        }

        return CreatedTripInvitationResponse(
            invitation = info,
            token = token,
            invitePath = "/join/$token",
        )
    }

    fun revokeTripInvitation(
        tripId: UUID,
        actingUserId: UUID,
        invitationId: UUID,
    ) {
        val now = Instant.now(clock)
        database.inTransaction { conn ->
            repository.requireTripAccess(conn, tripId, actingUserId, minRole = TripRole.OWNER, forUpdate = true)
            val state = repository.findTripInvitationState(conn, tripId, invitationId)
                ?: throw NotFoundException("Trip invitation '$invitationId' was not found.")
            if (state.second) {
                throw ConflictException(
                    code = "trip_invitation_already_revoked",
                    message = "This trip invite link has already been revoked.",
                )
            }
            repository.revokeTripInvitation(conn, tripId, invitationId, now)
        }
    }

    fun previewTripInvitation(token: String, userId: UUID): TripInvitationPreview {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            throw NotFoundException("Trip invitation was not found.", code = "trip_invitation_not_found")
        }
        val tokenHash = sha256Hex(trimmed)
        val now = Instant.now(clock)
        return database.inTransaction(
            isolation = Connection.TRANSACTION_REPEATABLE_READ,
            readOnly = true,
        ) { conn ->
            val record = repository.findTripInvitationByHash(conn, tokenHash, forUpdate = false)
                ?: throw NotFoundException("Trip invitation was not found.", code = "trip_invitation_not_found")
            ensureTripInvitationUsable(record, now)
            val existingRole = when {
                record.tripOwnerId == userId -> TripRole.OWNER
                else -> repository.findTripCollaboratorRole(conn, record.tripId, userId)
            }
            TripInvitationPreview(
                valid = true,
                tripId = record.tripId.toString(),
                tripTitle = record.tripTitle,
                startDate = record.tripStartDate?.toString(),
                endDate = record.tripEndDate?.toString(),
                role = record.role,
                invitedBy = record.createdBy,
                expiresAt = record.expiresAt.toString(),
                alreadyMember = existingRole != null,
                currentRole = existingRole,
            )
        }
    }

    fun acceptTripInvitation(token: String, userId: UUID): AcceptTripInvitationResponse {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            throw NotFoundException("Trip invitation was not found.", code = "trip_invitation_not_found")
        }
        val tokenHash = sha256Hex(trimmed)
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            val invitation = repository.findTripInvitationByHash(conn, tokenHash, forUpdate = false)
                ?: throw NotFoundException("Trip invitation was not found.", code = "trip_invitation_not_found")
            if (!repository.lockTripForInvitation(conn, invitation.tripId)) {
                throw NotFoundException("Trip invitation was not found.", code = "trip_invitation_not_found")
            }
            val record = repository.findTripInvitationByHash(conn, tokenHash, forUpdate = true)
                ?: throw NotFoundException("Trip invitation was not found.", code = "trip_invitation_not_found")
            ensureTripInvitationUsable(record, now)
            val existingRole = when {
                record.tripOwnerId == userId -> TripRole.OWNER
                else -> repository.findTripCollaboratorRole(conn, record.tripId, userId)
            }
            if (existingRole != null) {
                return@inTransaction AcceptTripInvitationResponse(
                    tripId = record.tripId.toString(),
                    role = existingRole,
                    alreadyMember = true,
                )
            }
            repository.insertTripMember(
                conn = conn,
                tripId = record.tripId,
                userId = userId,
                role = record.role,
                addedByUserId = UUID.fromString(record.createdBy.id),
                now = now,
            )
            repository.incrementTripInvitationUse(conn, record.id, now)
            repository.bumpTripRevision(conn, record.tripId, now)
            AcceptTripInvitationResponse(
                tripId = record.tripId.toString(),
                role = record.role.toTripRole(),
                alreadyMember = false,
            )
        }
    }

    private fun ensureTripInvitationUsable(record: TripRepository.TripInvitationRecord, now: Instant) {
        if (record.revokedAt != null) {
            throw GoneException(
                code = "trip_invitation_revoked",
                message = "This trip invite link has been revoked.",
            )
        }
        if (!record.expiresAt.isAfter(now)) {
            throw GoneException(
                code = "trip_invitation_expired",
                message = "This trip invite link has expired.",
            )
        }
    }

    private fun generateTripInviteToken(): String {
        val bytes = ByteArray(24)
        tripInviteRandom.nextBytes(bytes)
        return "illuc_trip_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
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

    fun removeMember(tripId: UUID, actingUserId: UUID, targetUserId: UUID, revokeInvitations: Boolean = false) {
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
            if (revokeInvitations) repository.revokeAllTripInvitations(conn, tripId, now)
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

    // --- Days, collections & independent bookings ---

    fun updateDay(
        tripId: UUID,
        userId: UUID,
        dayDate: LocalDate,
        request: WriteDayRequest,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val title = Validation.normalizeOptionalText(request.title, "title", 200, errors)
        val notes = Validation.normalizeOptionalText(request.notes, "notes", 10_000, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val existingDay = eventRepository.findTripDay(conn, tripId, dayDate)
            val existingOrigin = existingDay?.origin?.let {
                TripEventValidator.validateDayOrigin(it, "origin", mutableListOf())
            }
            eventRepository.upsertTripDayOrigin(conn, tripId, dayDate, title, notes, existingOrigin, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun upsertTravelLegPreference(
        tripId: UUID,
        userId: UUID,
        request: WriteTravelLegPreferenceRequest,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val validated = TravelPreferenceValidator.validateWriteRequest(request, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val alreadyExists = repository.travelPreferences.exists(conn, tripId, validated.fromEndpoint, validated.toEndpoint)
            if (!alreadyExists && repository.travelPreferences.countForTrip(conn, tripId) >= TravelPreferenceValidator.MAX_PREFERENCES_PER_TRIP) {
                throw ValidationException(
                    listOf(
                        FieldError(
                            "fromEndpoint",
                            "At most ${TravelPreferenceValidator.MAX_PREFERENCES_PER_TRIP} travel leg preferences are allowed per trip.",
                        ),
                    ),
                )
            }
            repository.travelPreferences.upsert(conn, tripId, validated, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun deleteTravelLegPreference(
        tripId: UUID,
        userId: UUID,
        fromEndpoint: String?,
        toEndpoint: String?,
        expectedRevision: Long,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, errors)
        val from = TravelPreferenceValidator.validateEndpoint(fromEndpoint, "fromEndpoint", errors)
        val to = TravelPreferenceValidator.validateEndpoint(toEndpoint, "toEndpoint", errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole = TripRole.EDITOR)
            if (repository.travelPreferences.delete(conn, tripId, from, to)) {
                repository.bumpTripRevision(conn, tripId, now)
            }
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun createCollection(
        tripId: UUID,
        userId: UUID,
        request: WriteCollectionRequest,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val name = Validation.validateRequiredText(request.name, "name", 200, errors)
        val placeIds = Validation.parseUuidList(request.placeIds, "placeIds", MAX_COLLECTION_PLACES, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            validateSavedPlacesBelongToTrip(conn, tripId, placeIds, "placeIds")
            repository.insertCollection(conn, UUID.randomUUID(), tripId, name, placeIds, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun updateCollection(
        tripId: UUID,
        userId: UUID,
        collectionId: UUID,
        request: WriteCollectionRequest,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val name = Validation.validateRequiredText(request.name, "name", 200, errors)
        val placeIds = Validation.parseUuidList(request.placeIds, "placeIds", MAX_COLLECTION_PLACES, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            if (!repository.collectionExists(conn, tripId, collectionId)) {
                throw NotFoundException("Collection '$collectionId' was not found in trip '$tripId'.")
            }
            validateSavedPlacesBelongToTrip(conn, tripId, placeIds, "placeIds")
            repository.updateCollection(conn, tripId, collectionId, name, placeIds, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun deleteCollection(
        tripId: UUID,
        userId: UUID,
        collectionId: UUID,
        expectedRevision: Long,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole = TripRole.EDITOR)
            if (!repository.deleteCollection(conn, tripId, collectionId)) {
                throw NotFoundException("Collection '$collectionId' was not found in trip '$tripId'.")
            }
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun createBooking(
        tripId: UUID,
        userId: UUID,
        request: WriteBookingRequest,
    ): TripSnapshot {
        val validated = validateWriteBookingRequest(request)
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            validateStopsBelongToTrip(conn, tripId, validated.stopIds, "stopIds")
            validateStaysBelongToTrip(conn, tripId, validated.stayIds.orEmpty(), "stayIds")
            validateTransportsBelongToTrip(conn, tripId, validated.transportIds.orEmpty(), "transportIds")
            repository.insertBooking(
                conn = conn,
                id = UUID.randomUUID(),
                tripId = tripId,
                title = validated.title,
                category = request.category,
                stopIds = validated.stopIds,
                stayIds = validated.stayIds.orEmpty(),
                transportIds = validated.transportIds.orEmpty(),
                provider = validated.provider,
                referenceCode = validated.referenceCode,
                url = validated.url,
                notes = validated.notes,
                start = validated.start,
                end = validated.end,
                now = now,
            )
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun updateBooking(
        tripId: UUID,
        userId: UUID,
        bookingId: UUID,
        request: WriteBookingRequest,
    ): TripSnapshot {
        val validated = validateWriteBookingRequest(request)
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            if (repository.findBooking(conn, tripId, bookingId) == null) {
                throw NotFoundException("Booking '$bookingId' was not found in trip '$tripId'.")
            }
            validateStopsBelongToTrip(conn, tripId, validated.stopIds, "stopIds")
            validateStaysBelongToTrip(conn, tripId, validated.stayIds.orEmpty(), "stayIds")
            validateTransportsBelongToTrip(conn, tripId, validated.transportIds.orEmpty(), "transportIds")
            repository.updateBooking(
                conn = conn,
                tripId = tripId,
                bookingId = bookingId,
                title = validated.title,
                category = request.category,
                stopIds = validated.stopIds,
                stayIds = validated.stayIds,
                transportIds = validated.transportIds,
                provider = validated.provider,
                referenceCode = validated.referenceCode,
                url = validated.url,
                notes = validated.notes,
                start = validated.start,
                end = validated.end,
                now = now,
            )
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun deleteBooking(
        tripId: UUID,
        userId: UUID,
        bookingId: UUID,
        expectedRevision: Long,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole = TripRole.EDITOR)
            if (!repository.deleteBooking(conn, tripId, bookingId)) {
                throw NotFoundException("Booking '$bookingId' was not found in trip '$tripId'.")
            }
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    private data class ValidatedWriteBooking(
        val title: String,
        val stopIds: List<UUID>,
        val stayIds: List<UUID>?,
        val transportIds: List<UUID>?,
        val provider: String?,
        val referenceCode: String?,
        val url: String?,
        val notes: String?,
        val start: ValidatedMoment?,
        val end: ValidatedMoment?,
    )

    private fun validateWriteBookingRequest(request: WriteBookingRequest): ValidatedWriteBooking {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val title = Validation.validateRequiredText(request.title, "title", 200, errors)
        val stopIds = Validation.parseUuidList(request.stopIds, "stopIds", MAX_STOPS_PER_BOOKING, errors)
        val stayIds = request.stayIds?.let { Validation.parseUuidList(it, "stayIds", MAX_STOPS_PER_BOOKING, errors) }
        val transportIds = request.transportIds?.let { Validation.parseUuidList(it, "transportIds", MAX_STOPS_PER_BOOKING, errors) }
        val provider = Validation.normalizeOptionalText(request.provider, "provider", 200, errors)
        val referenceCode = Validation.normalizeOptionalText(request.referenceCode, "referenceCode", 120, errors)
        val url = Validation.validateHttpUrl(request.url, "url", 2048, errors)
        val notes = Validation.normalizeOptionalText(request.notes, "notes", 10_000, errors)
        val start = ItineraryValidator.validateMoment(request.start, "start", errors)
        val end = ItineraryValidator.validateMoment(request.end, "end", errors)
        ItineraryValidator.validateMomentOrder(start, end, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }
        return ValidatedWriteBooking(
            title = title,
            stopIds = stopIds,
            stayIds = stayIds,
            transportIds = transportIds,
            provider = provider,
            referenceCode = referenceCode,
            url = url,
            notes = notes,
            start = start,
            end = end,
        )
    }

    private fun validateSavedPlacesBelongToTrip(
        conn: Connection,
        tripId: UUID,
        placeIds: List<UUID>,
        field: String,
    ) {
        if (placeIds.isEmpty()) return
        val existing = repository.findExistingSavedPlaceIds(conn, tripId, placeIds)
        val missingErrors = placeIds.mapIndexedNotNull { index, id ->
            if (id in existing) {
                null
            } else {
                FieldError("$field[$index]", "Saved place '$id' was not found in this trip.")
            }
        }
        if (missingErrors.isNotEmpty()) {
            throw ValidationException(missingErrors)
        }
    }

    private fun validateStopsBelongToTrip(
        conn: Connection,
        tripId: UUID,
        stopIds: List<UUID>,
        field: String,
    ) {
        if (stopIds.isEmpty()) return
        val existing = repository.findExistingStopIds(conn, tripId, stopIds)
        val missingErrors = stopIds.mapIndexedNotNull { index, id ->
            if (id in existing) {
                null
            } else {
                FieldError("$field[$index]", "Stop '$id' was not found in this trip.")
            }
        }
        if (missingErrors.isNotEmpty()) {
            throw ValidationException(missingErrors)
        }
    }

    private fun validateStaysBelongToTrip(
        conn: Connection,
        tripId: UUID,
        stayIds: List<UUID>,
        field: String,
    ) {
        if (stayIds.isEmpty()) return
        val existing = eventRepository.findExistingStayIds(conn, tripId, stayIds)
        val missingErrors = stayIds.mapIndexedNotNull { index, id ->
            if (id in existing) null else FieldError("$field[$index]", "Stay '$id' was not found in this trip.")
        }
        if (missingErrors.isNotEmpty()) throw ValidationException(missingErrors)
    }

    private fun validateTransportsBelongToTrip(
        conn: Connection,
        tripId: UUID,
        transportIds: List<UUID>,
        field: String,
    ) {
        if (transportIds.isEmpty()) return
        val existing = eventRepository.findExistingTransportIds(conn, tripId, transportIds)
        val missingErrors = transportIds.mapIndexedNotNull { index, id ->
            if (id in existing) null else FieldError("$field[$index]", "Transport '$id' was not found in this trip.")
        }
        if (missingErrors.isNotEmpty()) throw ValidationException(missingErrors)
    }

    // --- Stops ---

    private fun applyBookingChanges(
        conn: Connection,
        tripId: UUID,
        stopId: UUID,
        changes: StopBookingChanges?,
        hasLegacyBookings: Boolean,
        title: String,
        category: StopCategory,
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        now: Instant,
    ) {
        if (changes == null) return
        val errors = mutableListOf<FieldError>()
        val link = Validation.parseUuidList(changes.link, "bookingChanges.link", 50, errors)
        val unlink = Validation.parseUuidList(changes.unlink, "bookingChanges.unlink", 50, errors)
        if (hasLegacyBookings || link.intersect(unlink.toSet()).isNotEmpty()) {
            errors.add(FieldError("bookingChanges", "Conflicting booking edits."))
        }
        if (changes.create.size > 50) errors.add(FieldError("bookingChanges.create", "At most 50 bookings are allowed."))
        if (errors.isNotEmpty()) throw ValidationException(errors)
        for (id in link + unlink) {
            if (!repository.changeBookingLink(conn, tripId, stopId, id, id in link, MAX_STOPS_PER_BOOKING)) {
                throw ValidationException(listOf(FieldError("bookingChanges", "Booking missing or at its stop limit.")))
            }
        }
        changes.create.forEachIndexed { index, item ->
            val field = "bookingChanges.create[$index]"
            val provider = Validation.normalizeOptionalText(item.provider, "$field.provider", 200, errors)
            val reference = Validation.normalizeOptionalText(item.referenceCode, "$field.referenceCode", 120, errors)
            val url = Validation.validateHttpUrl(item.url, "$field.url", 2048, errors)
            val notes = Validation.normalizeOptionalText(item.notes, "$field.notes", 10_000, errors)
            if (listOf(provider, reference, url, notes).all { it == null }) {
                errors.add(FieldError(field, "Enter booking details."))
            }
            if (errors.isNotEmpty()) throw ValidationException(errors)
            repository.insertBooking(
                conn, UUID.randomUUID(), tripId, title, BookingCategory.fromStopCategory(category), listOf(stopId),
                provider, reference, url, notes, start, end, now,
            )
        }
    }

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
        applyBookingChanges(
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
            applyBookingChanges(
                conn, tripId, stopId, request.bookingChanges, validatedBookings != null, title, category, start, end, now,
            )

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
    companion object {
        private const val DEFAULT_TRIP_INVITE_EXPIRY_DAYS = 7
        private const val MAX_TRIP_INVITE_EXPIRY_DAYS = 30
        private const val MAX_COLLECTION_PLACES = 500
        private const val MAX_STOPS_PER_BOOKING = 200
        private val tripInviteRandom = SecureRandom()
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
