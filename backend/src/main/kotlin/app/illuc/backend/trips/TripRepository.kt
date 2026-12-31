package app.illuc.backend.trips

import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.auth.UserSummary
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.ValidatedBooking
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.itinerary.ValidatedMoment
import java.sql.Connection
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Trip persistence entry point. Every collaborator uses the caller's connection so
 * access checks, revision locks, writes and snapshot reads share the same transaction.
 */
class TripRepository(
    eventRepository: TripEventRepository = TripEventRepository(),
    val travelPreferences: TravelPreferenceRepository = TravelPreferenceRepository(),
) {
    private val days = TripDayDao(eventRepository)
    private val stopWrites = TripStopWrites(travelPreferences)
    private val bookings = TripBookingDao(eventRepository)
    private val snapshots = TripSnapshotReader(TripBookingSnapshotReader(bookings, eventRepository), days, eventRepository, travelPreferences)

    fun listTripSummaries(conn: Connection, userId: UUID): List<TripSummary> = TripDao.listTripSummaries(conn, userId)

    fun insertTrip(
        conn: Connection,
        id: UUID,
        ownerId: UUID,
        title: String,
        description: String?,
        startDate: LocalDate?,
        endDate: LocalDate?,
        homeTimeZone: String?,
        destination: Location?,
        now: Instant,
    ): TripRecord = TripDao.insertTrip(conn, id, ownerId, title, description, startDate, endDate, homeTimeZone, destination, now)

    fun findTripForUser(conn: Connection, tripId: UUID, userId: UUID, forUpdate: Boolean = false): TripRecord? = TripDao.findTripForUser(conn, tripId, userId, forUpdate)

    fun requireTripAccess(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        minRole: TripRole = TripRole.VIEWER,
        forUpdate: Boolean = false,
    ): TripRecord = TripDao.requireTripAccess(conn, tripId, userId, minRole, forUpdate)

    fun lockTripForUpdate(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        expectedRevision: Long,
        minRole: TripRole = TripRole.EDITOR,
    ): TripRecord = TripDao.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole)

    fun updateTripFields(
        conn: Connection,
        tripId: UUID,
        title: String,
        description: String?,
        startDate: LocalDate?,
        endDate: LocalDate?,
        homeTimeZone: String?,
        destination: Location?,
        now: Instant,
    ) = TripDao.updateTripFields(conn, tripId, title, description, startDate, endDate, homeTimeZone, destination, now)

    fun bumpTripRevision(conn: Connection, tripId: UUID, now: Instant) = TripDao.bumpTripRevision(conn, tripId, now)

    fun deleteTrip(conn: Connection, tripId: UUID) = TripDao.deleteTrip(conn, tripId)

    fun lockTripForInvitation(conn: Connection, tripId: UUID): Boolean = TripDao.lockTripForInvitation(conn, tripId)

    fun listTripMembers(conn: Connection, trip: TripRecord): List<TripMember> = TripMemberDao.listTripMembers(conn, trip)

    fun findActiveUserByUsername(conn: Connection, username: String): UserSummary? = TripMemberDao.findActiveUserByUsername(conn, username)

    fun findActiveUserById(conn: Connection, userId: UUID): UserSummary? = TripMemberDao.findActiveUserById(conn, userId)

    fun findUserSummary(conn: Connection, userId: UUID): UserSummary? = TripMemberDao.findUserSummary(conn, userId)

    fun isTripCollaborator(conn: Connection, tripId: UUID, userId: UUID): Boolean = TripMemberDao.isTripCollaborator(conn, tripId, userId)

    fun findTripCollaboratorRole(conn: Connection, tripId: UUID, userId: UUID): TripRole? = TripMemberDao.findTripCollaboratorRole(conn, tripId, userId)

    fun insertTripMember(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        role: TripCollaboratorRole,
        addedByUserId: UUID,
        now: Instant,
    ) = TripMemberDao.insertTripMember(conn, tripId, userId, role, addedByUserId, now)

    fun updateTripMemberRole(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        role: TripCollaboratorRole,
        now: Instant,
    ): Instant? = TripMemberDao.updateTripMemberRole(conn, tripId, userId, role, now)

    fun deleteTripMember(conn: Connection, tripId: UUID, userId: UUID): Boolean = TripMemberDao.deleteTripMember(conn, tripId, userId)

    fun transferTripOwnership(conn: Connection, tripId: UUID, previousOwnerId: UUID, newOwnerId: UUID, now: Instant) = TripMemberDao.transferTripOwnership(conn, tripId, previousOwnerId, newOwnerId, now)

    fun insertTripInvitation(
        conn: Connection,
        id: UUID,
        tripId: UUID,
        tokenHash: String,
        createdByUserId: UUID,
        role: TripCollaboratorRole,
        note: String?,
        expiresAt: Instant,
        now: Instant,
    ) = TripInvitationDao.insertTripInvitation(conn, id, tripId, tokenHash, createdByUserId, role, note, expiresAt, now)

    fun listActiveTripInvitations(conn: Connection, tripId: UUID, now: Instant): List<TripInvitationInfo> = TripInvitationDao.listActiveTripInvitations(conn, tripId, now)

    fun revokeAllTripInvitations(conn: Connection, tripId: UUID, now: Instant) = TripInvitationDao.revokeAllTripInvitations(conn, tripId, now)

    fun revokeTripInvitation(conn: Connection, tripId: UUID, invitationId: UUID, now: Instant): Boolean = TripInvitationDao.revokeTripInvitation(conn, tripId, invitationId, now)

    fun findTripInvitationState(conn: Connection, tripId: UUID, invitationId: UUID): Pair<Boolean, Boolean>? = TripInvitationDao.findTripInvitationState(conn, tripId, invitationId)

    internal fun findTripInvitationByHash(
        conn: Connection,
        tokenHash: String,
        forUpdate: Boolean,
    ): TripInvitationRecord? = TripInvitationDao.findTripInvitationByHash(conn, tokenHash, forUpdate)

    fun incrementTripInvitationUse(conn: Connection, invitationId: UUID, now: Instant) = TripInvitationDao.incrementTripInvitationUse(conn, invitationId, now)

    internal data class TripInvitationRecord(
        val id: UUID,
        val tripId: UUID,
        val tripTitle: String,
        val tripOwnerId: UUID,
        val tripStartDate: LocalDate?,
        val tripEndDate: LocalDate?,
        val createdBy: UserSummary,
        val role: TripCollaboratorRole,
        val note: String?,
        val expiresAt: Instant,
        val revokedAt: Instant?,
        val usesCount: Int,
        val lastUsedAt: Instant?,
        val createdAt: Instant,
    )

    fun upsertTripDay(
        conn: Connection,
        tripId: UUID,
        dayDate: LocalDate,
        title: String?,
        notes: String?,
        now: Instant,
    ) = days.upsertTripDay(conn, tripId, dayDate, title, notes, now)

    fun deleteTripDay(conn: Connection, tripId: UUID, dayDate: LocalDate) = days.deleteTripDay(conn, tripId, dayDate)

    fun loadTripDaysForTrips(conn: Connection, tripIds: List<UUID>): Map<UUID, List<TripDayRecord>> = days.loadTripDaysForTrips(conn, tripIds)

    fun replaceShiftedTripDays(
        conn: Connection,
        tripId: UUID,
        datesToDelete: List<LocalDate>,
        rowsToInsert: List<TripDayRecord>,
        now: Instant,
    ) = days.replaceShiftedTripDays(conn, tripId, datesToDelete, rowsToInsert, now)

    fun findExistingSavedPlaceIds(conn: Connection, tripId: UUID, placeIds: Collection<UUID>): Set<UUID> = TripCollectionDao.findExistingSavedPlaceIds(conn, tripId, placeIds)

    fun collectionExists(conn: Connection, tripId: UUID, collectionId: UUID): Boolean = TripCollectionDao.collectionExists(conn, tripId, collectionId)

    fun insertCollection(conn: Connection, id: UUID, tripId: UUID, name: String, placeIds: List<UUID>, now: Instant) = TripCollectionDao.insertCollection(conn, id, tripId, name, placeIds, now)

    fun updateCollection(
        conn: Connection,
        tripId: UUID,
        collectionId: UUID,
        name: String,
        placeIds: List<UUID>,
        now: Instant,
    ): Boolean = TripCollectionDao.updateCollection(conn, tripId, collectionId, name, placeIds, now)

    fun deleteCollection(conn: Connection, tripId: UUID, collectionId: UUID): Boolean = TripCollectionDao.deleteCollection(conn, tripId, collectionId)

    fun loadCollectionsForTrips(conn: Connection, tripIds: List<UUID>): Map<UUID, List<PlaceCollection>> = TripCollectionDao.loadCollectionsForTrips(conn, tripIds)

    fun findExistingStopIds(conn: Connection, tripId: UUID, stopIds: Collection<UUID>): Set<UUID> = TripStopQueries.findExistingStopIds(conn, tripId, stopIds)

    fun findStop(conn: Connection, tripId: UUID, stopId: UUID): StopRecord? = TripStopQueries.findStop(conn, tripId, stopId)

    fun listStopRecordsForTrip(conn: Connection, tripId: UUID): List<StopRecord> = TripStopQueries.listStopRecordsForTrip(conn, tripId)

    fun listStopRecordsForDay(conn: Connection, tripId: UUID, dayDate: LocalDate): List<StopRecord> = TripStopQueries.listStopRecordsForDay(conn, tripId, dayDate)

    fun listStopIdsForDay(conn: Connection, tripId: UUID, dayDate: LocalDate): MutableList<UUID> = TripStopQueries.listStopIdsForDay(conn, tripId, dayDate)

    fun insertStop(
        conn: Connection,
        id: UUID,
        tripId: UUID,
        dayDate: LocalDate,
        position: Int,
        category: StopCategory,
        title: String,
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        durationMinutes: Int?,
        location: ValidatedLocation?,
        arrivalLocation: ValidatedLocation?,
        notes: String?,
        savedPlaceId: UUID?,
        now: Instant,
    ) = stopWrites.insertStop(
        conn, id, tripId, dayDate, position, category, title, start, end, durationMinutes,
        location, arrivalLocation, notes, savedPlaceId, now,
    )

    fun updateStopDetails(
        conn: Connection,
        stopId: UUID,
        tripId: UUID,
        category: StopCategory,
        title: String,
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        durationMinutes: Int?,
        location: ValidatedLocation?,
        arrivalLocation: ValidatedLocation?,
        notes: String?,
        savedPlaceId: UUID?,
        now: Instant,
    ) = stopWrites.updateStopDetails(
        conn, stopId, tripId, category, title, start, end, durationMinutes,
        location, arrivalLocation, notes, savedPlaceId, now,
    )

    fun clearDelay(conn: Connection, tripId: UUID, stopId: UUID) = stopWrites.clearDelay(conn, tripId, stopId)

    fun updateStopSchedule(
        conn: Connection,
        stopId: UUID,
        tripId: UUID,
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        now: Instant,
    ) = stopWrites.updateStopSchedule(conn, stopId, tripId, start, end, now)

    fun batchUpdateStopSchedulesAndPositions(
        conn: Connection,
        tripId: UUID,
        updates: List<StopShiftUpdate>,
        now: Instant,
    ) = stopWrites.batchUpdateStopSchedulesAndPositions(conn, tripId, updates, now)

    fun reindexDayStops(
        conn: Connection,
        tripId: UUID,
        dayDate: LocalDate,
        orderedStopIds: List<UUID>,
        now: Instant,
    ) = stopWrites.reindexDayStops(conn, tripId, dayDate, orderedStopIds, now)

    fun deleteStop(conn: Connection, tripId: UUID, stopId: UUID) = stopWrites.deleteStop(conn, tripId, stopId)

    fun findBooking(conn: Connection, tripId: UUID, bookingId: UUID): TripBookingRecord? = bookings.findBooking(conn, tripId, bookingId)

    fun insertBooking(
        conn: Connection,
        id: UUID,
        tripId: UUID,
        title: String,
        category: BookingCategory,
        stopIds: List<UUID>,
        provider: String?,
        referenceCode: String?,
        url: String?,
        notes: String?,
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        now: Instant,
        stayIds: List<UUID> = emptyList(),
        transportIds: List<UUID> = emptyList(),
    ) = bookings.insertBooking(
        conn, id, tripId, title, category, stopIds, provider, referenceCode, url, notes,
        start, end, now, stayIds, transportIds,
    )

    fun updateBooking(
        conn: Connection,
        tripId: UUID,
        bookingId: UUID,
        title: String,
        category: BookingCategory,
        stopIds: List<UUID>,
        provider: String?,
        referenceCode: String?,
        url: String?,
        notes: String?,
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        now: Instant,
        stayIds: List<UUID>? = null,
        transportIds: List<UUID>? = null,
    ): Boolean = bookings.updateBooking(
        conn, tripId, bookingId, title, category, stopIds, provider, referenceCode, url, notes,
        start, end, now, stayIds, transportIds,
    )

    fun deleteBooking(conn: Connection, tripId: UUID, bookingId: UUID): Boolean = bookings.deleteBooking(conn, tripId, bookingId)

    fun changeBookingLink(
        conn: Connection,
        tripId: UUID,
        stopId: UUID,
        bookingId: UUID,
        link: Boolean,
        limit: Int,
    ): Boolean = bookings.changeBookingLink(conn, tripId, stopId, bookingId, link, limit)

    fun listBookedStopIds(conn: Connection, tripId: UUID): Set<UUID> = TripBookingStopLinks.listBookedStopIds(conn, tripId)

    fun syncLegacyStopBookings(
        conn: Connection,
        tripId: UUID,
        stopId: UUID,
        stopTitle: String,
        stopCategory: StopCategory,
        bookings: List<ValidatedBooking>,
        now: Instant,
    ) = LegacyStopBookingDao.syncLegacyStopBookings(conn, tripId, stopId, stopTitle, stopCategory, bookings, now)

    fun loadTripStops(conn: Connection, tripId: UUID): List<ItineraryStop> = snapshots.loadTripStops(conn, tripId)

    fun loadTripSnapshot(conn: Connection, tripId: UUID, userId: UUID, generatedAt: Instant): TripSnapshot = snapshots.loadTripSnapshot(conn, tripId, userId, generatedAt)

    fun loadAllTripSnapshots(conn: Connection, userId: UUID, generatedAt: Instant): AllTripsSnapshotResponse = snapshots.loadAllTripSnapshots(conn, userId, generatedAt)
}
