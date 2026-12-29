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

internal class TripMembershipService(
    private val database: Database,
    private val repository: TripRepository,
    private val clock: Clock,
) {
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

    companion object {
        private const val DEFAULT_TRIP_INVITE_EXPIRY_DAYS = 7
        private const val MAX_TRIP_INVITE_EXPIRY_DAYS = 30
        private val tripInviteRandom = SecureRandom()
    }
}
