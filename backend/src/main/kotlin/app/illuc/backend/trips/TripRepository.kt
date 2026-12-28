package app.illuc.backend.trips

import app.illuc.backend.AppJson
import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.auth.UserSummary
import app.illuc.backend.http.ConflictException
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.ForbiddenException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.StaleRevisionException
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.BookingReference
import app.illuc.backend.itinerary.DayOrigin
import app.illuc.backend.itinerary.ItineraryDay
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.TravelLegPreference
import app.illuc.backend.itinerary.TripStay
import app.illuc.backend.itinerary.TripTransport
import app.illuc.backend.itinerary.ValidatedBooking
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.itinerary.ValidatedMoment
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.SavedMapRepository
import app.illuc.backend.maps.SavedPlace
import app.illuc.backend.maps.SavedRoute
import java.sql.Connection
import java.sql.Date
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Time
import java.sql.Timestamp
import java.sql.Types
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

data class TripRecord(
    val id: UUID,
    val title: String,
    val description: String?,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val homeTimeZone: String?,
    val destination: Location?,
    val revision: Long,
    val createdAt: Instant,
    val updatedAt: Instant,
    val ownerId: UUID,
    val owner: UserSummary,
    val role: TripRole,
    val memberCount: Int,
) {
    fun toDto(): Trip = Trip(
        id = id.toString(),
        title = title,
        description = description,
        startDate = startDate?.toString(),
        endDate = endDate?.toString(),
        homeTimeZone = homeTimeZone,
        destination = destination,
        revision = revision,
        createdAt = createdAt.toString(),
        updatedAt = updatedAt.toString(),
        role = role,
        owner = owner,
        memberCount = memberCount,
    )
}

data class StopRecord(
    val id: UUID,
    val tripId: UUID,
    val dayDate: LocalDate,
    val position: Int,
    val category: StopCategory,
    val title: String,
    val start: ValidatedMoment?,
    val end: ValidatedMoment?,
    val durationMinutes: Int? = null,
    val location: ValidatedLocation?,
    val arrivalLocation: ValidatedLocation?,
    val notes: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val savedPlaceId: UUID? = null,
)

data class TripDayRecord(
    val tripId: UUID,
    val dayDate: LocalDate,
    val title: String?,
    val notes: String?,
    val origin: DayOrigin? = null,
)

data class TripBookingRecord(
    val id: UUID,
    val tripId: UUID,
    val title: String,
    val category: BookingCategory,
    val provider: String?,
    val referenceCode: String?,
    val url: String?,
    val notes: String?,
    val start: ValidatedMoment?,
    val end: ValidatedMoment?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class StopShiftUpdate(
    val stopId: UUID,
    val dayDate: LocalDate,
    val position: Int,
    val start: ValidatedMoment?,
    val end: ValidatedMoment?,
)

private data class LoadedTripBookings(
    val bookingsByTrip: Map<UUID, List<TripBooking>>,
    val projectedStopBookings: Map<UUID, List<BookingReference>>,
    val bookedStopIdsByTrip: Map<UUID, Set<UUID>>,
)

class TripRepository(
    private val eventRepository: TripEventRepository = TripEventRepository(),
    val travelPreferences: TravelPreferenceRepository = TravelPreferenceRepository(),
) {
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun listTripSummaries(conn: Connection, userId: UUID): List<TripSummary> = conn.prepareStatement(
        """
            SELECT
                t.id,
                t.title,
                t.description,
                t.start_date,
                t.end_date,
                t.home_time_zone,
                t.destination,
                t.revision,
                t.created_at,
                t.updated_at,
                t.owner_id,
                ou.username AS owner_username,
                ou.display_name AS owner_display_name,
                CASE
                    WHEN t.owner_id = ? THEN 'owner'
                    ELSE tm.role
                END AS caller_role,
                (SELECT COUNT(*) FROM itinerary_stops s WHERE s.trip_id = t.id) AS stop_count,
                (1 + (SELECT COUNT(*) FROM trip_members m WHERE m.trip_id = t.id)) AS member_count
            FROM trips t
            JOIN users ou ON ou.id = t.owner_id
            LEFT JOIN trip_members tm ON tm.trip_id = t.id AND tm.user_id = ?
            WHERE t.owner_id = ? OR tm.user_id IS NOT NULL
            ORDER BY COALESCE(t.start_date, DATE '9999-12-31') ASC, t.updated_at DESC, t.id ASC
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, userId)
        stmt.setObject(2, userId)
        stmt.setObject(3, userId)
        stmt.executeQuery().use { rs ->
            buildList {
                while (rs.next()) {
                    val ownerId = rs.getObject("owner_id", UUID::class.java)
                    add(
                        TripSummary(
                            id = rs.getObject("id", UUID::class.java).toString(),
                            title = rs.getString("title"),
                            description = rs.getString("description"),
                            startDate = rs.getDate("start_date")?.toLocalDate()?.toString(),
                            endDate = rs.getDate("end_date")?.toLocalDate()?.toString(),
                            homeTimeZone = rs.getString("home_time_zone"),
                            destination = rs.getString("destination")?.let(AppJson::decodeFromString),
                            stopCount = rs.getInt("stop_count"),
                            revision = rs.getLong("revision"),
                            createdAt = rs.getTimestamp("created_at").toInstant().toString(),
                            updatedAt = rs.getTimestamp("updated_at").toInstant().toString(),
                            role = TripRole.fromDbValue(rs.getString("caller_role")),
                            owner = UserSummary(
                                id = ownerId.toString(),
                                username = rs.getString("owner_username"),
                                displayName = rs.getString("owner_display_name"),
                            ),
                            memberCount = rs.getInt("member_count"),
                        ),
                    )
                }
            }
        }
    }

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
    ): TripRecord {
        conn.prepareStatement(
            """
            INSERT INTO trips (
                id, owner_id, title, description, start_date, end_date, home_time_zone, destination,
                revision, created_at, updated_at
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, 1, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setObject(2, ownerId)
            stmt.setString(3, title)
            stmt.setString(4, description)
            setNullableDate(stmt, 5, startDate)
            setNullableDate(stmt, 6, endDate)
            stmt.setString(7, homeTimeZone)
            stmt.setString(8, destination?.let(AppJson::encodeToString))
            stmt.setTimestamp(9, Timestamp.from(now))
            stmt.setTimestamp(10, Timestamp.from(now))
            stmt.executeUpdate()
        }
        val owner = findUserSummary(conn, ownerId)
            ?: throw IllegalStateException("Owner '$ownerId' was not found after inserting trip.")
        return TripRecord(
            id = id,
            title = title,
            description = description,
            startDate = startDate,
            endDate = endDate,
            homeTimeZone = homeTimeZone,
            destination = destination,
            revision = 1L,
            createdAt = now,
            updatedAt = now,
            ownerId = ownerId,
            owner = owner,
            role = TripRole.OWNER,
            memberCount = 1,
        )
    }

    fun findTripForUser(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        forUpdate: Boolean = false,
    ): TripRecord? {
        val lockClause = if (forUpdate) " FOR UPDATE OF t" else ""
        return conn.prepareStatement(
            """
            SELECT
                t.id,
                t.title,
                t.description,
                t.start_date,
                t.end_date,
                t.home_time_zone,
                t.destination,
                t.revision,
                t.created_at,
                t.updated_at,
                t.owner_id,
                ou.username AS owner_username,
                ou.display_name AS owner_display_name,
                CASE
                    WHEN t.owner_id = ? THEN 'owner'
                    ELSE tm.role
                END AS caller_role,
                (1 + (SELECT COUNT(*) FROM trip_members m WHERE m.trip_id = t.id)) AS member_count
            FROM trips t
            JOIN users ou ON ou.id = t.owner_id
            LEFT JOIN trip_members tm ON tm.trip_id = t.id AND tm.user_id = ?
            WHERE t.id = ?
              AND (t.owner_id = ? OR tm.user_id IS NOT NULL)$lockClause
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, userId)
            stmt.setObject(3, tripId)
            stmt.setObject(4, userId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) null else readTripRecord(rs)
            }
        }
    }

    fun requireTripAccess(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        minRole: TripRole = TripRole.VIEWER,
        forUpdate: Boolean = false,
    ): TripRecord {
        val trip = findTripForUser(conn, tripId, userId, forUpdate = forUpdate)
            ?: throw NotFoundException("Trip '$tripId' was not found.")
        when (minRole) {
            TripRole.VIEWER -> Unit

            TripRole.EDITOR -> if (!trip.role.canEdit) {
                throw ForbiddenException(message = "You have view-only access to this trip.")
            }

            TripRole.OWNER -> if (!trip.role.isOwner) {
                throw ForbiddenException(message = "Only the trip owner can perform this action.")
            }
        }
        return trip
    }

    fun lockTripForUpdate(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        expectedRevision: Long,
        minRole: TripRole = TripRole.EDITOR,
    ): TripRecord {
        val trip = requireTripAccess(conn, tripId, userId, minRole = minRole, forUpdate = true)
        if (trip.revision != expectedRevision) {
            throw StaleRevisionException(expectedRevision = expectedRevision, currentRevision = trip.revision)
        }
        return trip
    }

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
    ) {
        conn.prepareStatement(
            """
            UPDATE trips
            SET title = ?,
                description = ?,
                start_date = ?,
                end_date = ?,
                home_time_zone = ?,
                destination = ?::jsonb,
                revision = revision + 1,
                updated_at = ?
            WHERE id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, title)
            stmt.setString(2, description)
            setNullableDate(stmt, 3, startDate)
            setNullableDate(stmt, 4, endDate)
            stmt.setString(5, homeTimeZone)
            stmt.setString(6, destination?.let(AppJson::encodeToString))
            stmt.setTimestamp(7, Timestamp.from(now))
            stmt.setObject(8, tripId)
            stmt.executeUpdate()
        }
    }

    fun bumpTripRevision(conn: Connection, tripId: UUID, now: Instant) {
        conn.prepareStatement(
            """
            UPDATE trips
            SET revision = revision + 1,
                updated_at = ?
            WHERE id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setTimestamp(1, Timestamp.from(now))
            stmt.setObject(2, tripId)
            stmt.executeUpdate()
        }
    }

    fun deleteTrip(conn: Connection, tripId: UUID) {
        conn.prepareStatement("DELETE FROM trips WHERE id = ?").use { stmt ->
            stmt.setObject(1, tripId)
            stmt.executeUpdate()
        }
    }

    // --- Trip members ---

    fun listTripMembers(conn: Connection, trip: TripRecord): List<TripMember> {
        val members = mutableListOf(
            TripMember(
                user = trip.owner,
                role = TripRole.OWNER,
                joinedAt = trip.createdAt.toString(),
            ),
        )
        conn.prepareStatement(
            """
            SELECT u.id, u.username, u.display_name, tm.role, tm.created_at
            FROM trip_members tm
            JOIN users u ON u.id = tm.user_id
            WHERE tm.trip_id = ?
            ORDER BY tm.created_at ASC, u.username ASC
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, trip.id)
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    members.add(
                        TripMember(
                            user = UserSummary(
                                id = rs.getObject("id", UUID::class.java).toString(),
                                username = rs.getString("username"),
                                displayName = rs.getString("display_name"),
                            ),
                            role = TripRole.fromDbValue(rs.getString("role")),
                            joinedAt = rs.getTimestamp("created_at").toInstant().toString(),
                        ),
                    )
                }
            }
        }
        return members
    }

    fun findActiveUserByUsername(conn: Connection, username: String): UserSummary? = conn.prepareStatement(
        """
            SELECT id, username, display_name
            FROM users
            WHERE username = ? AND status = 'active'
        """.trimIndent(),
    ).use { stmt ->
        stmt.setString(1, username)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) {
                null
            } else {
                UserSummary(
                    id = rs.getObject("id", UUID::class.java).toString(),
                    username = rs.getString("username"),
                    displayName = rs.getString("display_name"),
                )
            }
        }
    }

    fun findActiveUserById(conn: Connection, userId: UUID): UserSummary? = conn.prepareStatement(
        """
            SELECT id, username, display_name
            FROM users
            WHERE id = ? AND status = 'active'
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, userId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) {
                null
            } else {
                UserSummary(
                    id = rs.getObject("id", UUID::class.java).toString(),
                    username = rs.getString("username"),
                    displayName = rs.getString("display_name"),
                )
            }
        }
    }

    fun findUserSummary(conn: Connection, userId: UUID): UserSummary? = conn.prepareStatement(
        "SELECT id, username, display_name FROM users WHERE id = ?",
    ).use { stmt ->
        stmt.setObject(1, userId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) {
                null
            } else {
                UserSummary(
                    id = rs.getObject("id", UUID::class.java).toString(),
                    username = rs.getString("username"),
                    displayName = rs.getString("display_name"),
                )
            }
        }
    }

    fun isTripCollaborator(conn: Connection, tripId: UUID, userId: UUID): Boolean = conn.prepareStatement(
        "SELECT EXISTS (SELECT 1 FROM trip_members WHERE trip_id = ? AND user_id = ?)",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, userId)
        stmt.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
    }

    fun findTripCollaboratorRole(conn: Connection, tripId: UUID, userId: UUID): TripRole? = conn.prepareStatement(
        "SELECT role FROM trip_members WHERE trip_id = ? AND user_id = ?",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, userId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) null else TripRole.fromDbValue(rs.getString("role"))
        }
    }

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
    ) {
        conn.prepareStatement(
            """
            INSERT INTO trip_invitations (
                id, trip_id, token_hash, created_by_user_id, role, note, expires_at, created_at
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setObject(2, tripId)
            stmt.setString(3, tokenHash)
            stmt.setObject(4, createdByUserId)
            stmt.setString(5, role.dbValue)
            stmt.setString(6, note)
            stmt.setTimestamp(7, Timestamp.from(expiresAt))
            stmt.setTimestamp(8, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    fun listActiveTripInvitations(
        conn: Connection,
        tripId: UUID,
        now: Instant,
    ): List<TripInvitationInfo> = conn.prepareStatement(
        """
            SELECT
                ti.id,
                ti.role,
                ti.note,
                ti.expires_at,
                ti.revoked_at,
                ti.uses_count,
                ti.last_used_at,
                ti.created_at,
                u.id AS creator_id,
                u.username AS creator_username,
                u.display_name AS creator_display_name
            FROM trip_invitations ti
            JOIN users u ON u.id = ti.created_by_user_id
            WHERE ti.trip_id = ?
              AND ti.revoked_at IS NULL
              AND ti.expires_at > ?
            ORDER BY ti.created_at DESC
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setTimestamp(2, Timestamp.from(now))
        stmt.executeQuery().use { rs ->
            buildList {
                while (rs.next()) {
                    add(
                        TripInvitationInfo(
                            id = rs.getObject("id", UUID::class.java).toString(),
                            role = TripCollaboratorRole.fromDbValue(rs.getString("role")),
                            note = rs.getString("note"),
                            expiresAt = rs.getTimestamp("expires_at").toInstant().toString(),
                            revokedAt = rs.getTimestamp("revoked_at")?.toInstant()?.toString(),
                            usesCount = rs.getInt("uses_count"),
                            lastUsedAt = rs.getTimestamp("last_used_at")?.toInstant()?.toString(),
                            createdAt = rs.getTimestamp("created_at").toInstant().toString(),
                            createdBy = UserSummary(
                                id = rs.getObject("creator_id", UUID::class.java).toString(),
                                username = rs.getString("creator_username"),
                                displayName = rs.getString("creator_display_name"),
                            ),
                        ),
                    )
                }
            }
        }
    }

    fun lockTripForInvitation(conn: Connection, tripId: UUID): Boolean = conn.prepareStatement("SELECT id FROM trips WHERE id = ? FOR UPDATE").use { stmt ->
        stmt.setObject(1, tripId)
        stmt.executeQuery().use { it.next() }
    }

    fun revokeAllTripInvitations(conn: Connection, tripId: UUID, now: Instant) {
        conn.prepareStatement("UPDATE trip_invitations SET revoked_at = ? WHERE trip_id = ? AND revoked_at IS NULL").use { stmt ->
            stmt.setTimestamp(1, Timestamp.from(now))
            stmt.setObject(2, tripId)
            stmt.executeUpdate()
        }
    }

    fun revokeTripInvitation(
        conn: Connection,
        tripId: UUID,
        invitationId: UUID,
        now: Instant,
    ): Boolean = conn.prepareStatement(
        """
            UPDATE trip_invitations
            SET revoked_at = ?
            WHERE id = ? AND trip_id = ? AND revoked_at IS NULL
        """.trimIndent(),
    ).use { stmt ->
        stmt.setTimestamp(1, Timestamp.from(now))
        stmt.setObject(2, invitationId)
        stmt.setObject(3, tripId)
        stmt.executeUpdate() > 0
    }

    fun findTripInvitationState(
        conn: Connection,
        tripId: UUID,
        invitationId: UUID,
    ): Pair<Boolean, Boolean>? = conn.prepareStatement(
        """
            SELECT revoked_at IS NOT NULL AS is_revoked
            FROM trip_invitations
            WHERE id = ? AND trip_id = ?
            FOR UPDATE
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, invitationId)
        stmt.setObject(2, tripId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) null else (true to rs.getBoolean("is_revoked"))
        }
    }

    internal fun findTripInvitationByHash(
        conn: Connection,
        tokenHash: String,
        forUpdate: Boolean,
    ): TripInvitationRecord? {
        val lockClause = if (forUpdate) " FOR UPDATE OF ti" else ""
        return conn.prepareStatement(
            """
            SELECT
                ti.id,
                ti.trip_id,
                t.title AS trip_title,
                t.owner_id AS trip_owner_id,
                t.start_date AS trip_start_date,
                t.end_date AS trip_end_date,
                ti.role,
                ti.note,
                ti.expires_at,
                ti.revoked_at,
                ti.uses_count,
                ti.last_used_at,
                ti.created_at,
                u.id AS creator_id,
                u.username AS creator_username,
                u.display_name AS creator_display_name
            FROM trip_invitations ti
            JOIN trips t ON t.id = ti.trip_id
            JOIN users u ON u.id = ti.created_by_user_id
            WHERE ti.token_hash = ?$lockClause
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, tokenHash)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) {
                    null
                } else {
                    TripInvitationRecord(
                        id = rs.getObject("id", UUID::class.java),
                        tripId = rs.getObject("trip_id", UUID::class.java),
                        tripTitle = rs.getString("trip_title"),
                        tripOwnerId = rs.getObject("trip_owner_id", UUID::class.java),
                        tripStartDate = rs.getObject("trip_start_date", LocalDate::class.java),
                        tripEndDate = rs.getObject("trip_end_date", LocalDate::class.java),
                        createdBy = UserSummary(
                            id = rs.getObject("creator_id", UUID::class.java).toString(),
                            username = rs.getString("creator_username"),
                            displayName = rs.getString("creator_display_name"),
                        ),
                        role = TripCollaboratorRole.fromDbValue(rs.getString("role")),
                        note = rs.getString("note"),
                        expiresAt = rs.getTimestamp("expires_at").toInstant(),
                        revokedAt = rs.getTimestamp("revoked_at")?.toInstant(),
                        usesCount = rs.getInt("uses_count"),
                        lastUsedAt = rs.getTimestamp("last_used_at")?.toInstant(),
                        createdAt = rs.getTimestamp("created_at").toInstant(),
                    )
                }
            }
        }
    }

    fun incrementTripInvitationUse(
        conn: Connection,
        invitationId: UUID,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            UPDATE trip_invitations
            SET uses_count = uses_count + 1, last_used_at = ?
            WHERE id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setTimestamp(1, Timestamp.from(now))
            stmt.setObject(2, invitationId)
            stmt.executeUpdate()
        }
    }

    fun insertTripMember(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        role: TripCollaboratorRole,
        addedByUserId: UUID,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO trip_members (trip_id, user_id, role, added_by_user_id, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, userId)
            stmt.setString(3, role.dbValue)
            stmt.setObject(4, addedByUserId)
            stmt.setTimestamp(5, Timestamp.from(now))
            stmt.setTimestamp(6, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    fun updateTripMemberRole(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
        role: TripCollaboratorRole,
        now: Instant,
    ): Instant? = conn.prepareStatement(
        """
            UPDATE trip_members
            SET role = ?, updated_at = ?
            WHERE trip_id = ? AND user_id = ?
            RETURNING created_at
        """.trimIndent(),
    ).use { stmt ->
        stmt.setString(1, role.dbValue)
        stmt.setTimestamp(2, Timestamp.from(now))
        stmt.setObject(3, tripId)
        stmt.setObject(4, userId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) null else rs.getTimestamp("created_at").toInstant()
        }
    }

    fun deleteTripMember(conn: Connection, tripId: UUID, userId: UUID): Boolean = conn.prepareStatement(
        "DELETE FROM trip_members WHERE trip_id = ? AND user_id = ?",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, userId)
        stmt.executeUpdate() > 0
    }

    fun transferTripOwnership(
        conn: Connection,
        tripId: UUID,
        previousOwnerId: UUID,
        newOwnerId: UUID,
        now: Instant,
    ) {
        conn.prepareStatement(
            "DELETE FROM trip_members WHERE trip_id = ? AND user_id = ?",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, newOwnerId)
            stmt.executeUpdate()
        }
        conn.prepareStatement(
            """
            UPDATE trips
            SET owner_id = ?, revision = revision + 1, updated_at = ?
            WHERE id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, newOwnerId)
            stmt.setTimestamp(2, Timestamp.from(now))
            stmt.setObject(3, tripId)
            stmt.executeUpdate()
        }
        conn.prepareStatement(
            """
            INSERT INTO trip_members (trip_id, user_id, role, added_by_user_id, created_at, updated_at)
            VALUES (?, ?, 'editor', ?, ?, ?)
            ON CONFLICT (trip_id, user_id) DO UPDATE SET role = 'editor', updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, previousOwnerId)
            stmt.setObject(3, previousOwnerId)
            stmt.setTimestamp(4, Timestamp.from(now))
            stmt.setTimestamp(5, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    // --- Days ---

    fun upsertTripDay(
        conn: Connection,
        tripId: UUID,
        dayDate: LocalDate,
        title: String?,
        notes: String?,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO trip_days (trip_id, day_date, title, notes, updated_at)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (trip_id, day_date)
            DO UPDATE SET title = EXCLUDED.title, notes = EXCLUDED.notes, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setDate(2, Date.valueOf(dayDate))
            stmt.setString(3, title)
            stmt.setString(4, notes)
            stmt.setTimestamp(5, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    fun deleteTripDay(conn: Connection, tripId: UUID, dayDate: LocalDate) {
        conn.prepareStatement("DELETE FROM trip_days WHERE trip_id = ? AND day_date = ?").use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setDate(2, Date.valueOf(dayDate))
            stmt.executeUpdate()
        }
    }

    fun loadTripDaysForTrips(conn: Connection, tripIds: List<UUID>): Map<UUID, List<TripDayRecord>> {
        if (tripIds.isEmpty()) return emptyMap()
        val placeholders = tripIds.joinToString(",") { "?" }
        return conn.prepareStatement(
            """
            SELECT trip_id, day_date, title, notes, origin_mode, origin_stay_id, origin_location
            FROM trip_days
            WHERE trip_id IN ($placeholders)
            ORDER BY day_date ASC
            """.trimIndent(),
        ).use { stmt ->
            tripIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                val result = mutableMapOf<UUID, MutableList<TripDayRecord>>()
                while (rs.next()) {
                    val record = TripDayRecord(
                        tripId = rs.getObject("trip_id", UUID::class.java),
                        dayDate = rs.getDate("day_date").toLocalDate(),
                        title = rs.getString("title"),
                        notes = rs.getString("notes"),
                        origin = eventRepository.readDayOrigin(rs),
                    )
                    result.computeIfAbsent(record.tripId) { mutableListOf() }.add(record)
                }
                result
            }
        }
    }

    fun replaceShiftedTripDays(
        conn: Connection,
        tripId: UUID,
        datesToDelete: List<LocalDate>,
        rowsToInsert: List<TripDayRecord>,
        now: Instant,
    ) {
        if (datesToDelete.isNotEmpty()) {
            val placeholders = datesToDelete.joinToString(",") { "?" }
            conn.prepareStatement(
                "DELETE FROM trip_days WHERE trip_id = ? AND day_date IN ($placeholders)",
            ).use { stmt ->
                stmt.setObject(1, tripId)
                datesToDelete.forEachIndexed { idx, date -> stmt.setDate(idx + 2, Date.valueOf(date)) }
                stmt.executeUpdate()
            }
        }
        if (rowsToInsert.isNotEmpty()) {
            conn.prepareStatement(
                """
                INSERT INTO trip_days (trip_id, day_date, title, notes, origin_mode, origin_stay_id, origin_location, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                """.trimIndent(),
            ).use { stmt ->
                rowsToInsert.forEach { row ->
                    stmt.setObject(1, tripId)
                    stmt.setDate(2, Date.valueOf(row.dayDate))
                    stmt.setString(3, row.title)
                    stmt.setString(4, row.notes)
                    stmt.setString(5, row.origin?.mode?.dbValue)
                    setNullableUuid(stmt, 6, row.origin?.stayId?.let(UUID::fromString))
                    stmt.setString(7, row.origin?.location?.let(AppJson::encodeToString))
                    stmt.setTimestamp(8, Timestamp.from(now))
                    stmt.addBatch()
                }
                stmt.executeBatch()
            }
        }
    }

    // --- Saved places & collections ---

    fun findExistingSavedPlaceIds(conn: Connection, tripId: UUID, placeIds: Collection<UUID>): Set<UUID> {
        if (placeIds.isEmpty()) return emptySet()
        val unique = placeIds.distinct()
        val placeholders = unique.joinToString(",") { "?" }
        return conn.prepareStatement(
            "SELECT id FROM saved_places WHERE trip_id = ? AND id IN ($placeholders)",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            unique.forEachIndexed { idx, id -> stmt.setObject(idx + 2, id) }
            stmt.executeQuery().use { rs ->
                buildSet {
                    while (rs.next()) {
                        add(rs.getObject("id", UUID::class.java))
                    }
                }
            }
        }
    }

    fun findExistingStopIds(conn: Connection, tripId: UUID, stopIds: Collection<UUID>): Set<UUID> {
        if (stopIds.isEmpty()) return emptySet()
        val unique = stopIds.distinct()
        val placeholders = unique.joinToString(",") { "?" }
        return conn.prepareStatement(
            "SELECT id FROM itinerary_stops WHERE trip_id = ? AND id IN ($placeholders)",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            unique.forEachIndexed { idx, id -> stmt.setObject(idx + 2, id) }
            stmt.executeQuery().use { rs ->
                buildSet {
                    while (rs.next()) {
                        add(rs.getObject("id", UUID::class.java))
                    }
                }
            }
        }
    }

    fun collectionExists(conn: Connection, tripId: UUID, collectionId: UUID): Boolean = conn.prepareStatement(
        "SELECT EXISTS (SELECT 1 FROM place_collections WHERE trip_id = ? AND id = ?)",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, collectionId)
        stmt.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
    }

    fun insertCollection(
        conn: Connection,
        id: UUID,
        tripId: UUID,
        name: String,
        placeIds: List<UUID>,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO place_collections (id, trip_id, name, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setObject(2, tripId)
            stmt.setString(3, name)
            stmt.setTimestamp(4, Timestamp.from(now))
            stmt.setTimestamp(5, Timestamp.from(now))
            stmt.executeUpdate()
        }
        replaceCollectionItems(conn, id, placeIds)
    }

    fun updateCollection(
        conn: Connection,
        tripId: UUID,
        collectionId: UUID,
        name: String,
        placeIds: List<UUID>,
        now: Instant,
    ): Boolean {
        val updated = conn.prepareStatement(
            """
            UPDATE place_collections
            SET name = ?, updated_at = ?
            WHERE trip_id = ? AND id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, name)
            stmt.setTimestamp(2, Timestamp.from(now))
            stmt.setObject(3, tripId)
            stmt.setObject(4, collectionId)
            stmt.executeUpdate() > 0
        }
        if (!updated) return false
        replaceCollectionItems(conn, collectionId, placeIds)
        return true
    }

    fun deleteCollection(conn: Connection, tripId: UUID, collectionId: UUID): Boolean = conn.prepareStatement(
        "DELETE FROM place_collections WHERE trip_id = ? AND id = ?",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, collectionId)
        stmt.executeUpdate() > 0
    }

    private fun replaceCollectionItems(conn: Connection, collectionId: UUID, placeIds: List<UUID>) {
        conn.prepareStatement("DELETE FROM place_collection_items WHERE collection_id = ?").use { stmt ->
            stmt.setObject(1, collectionId)
            stmt.executeUpdate()
        }
        if (placeIds.isEmpty()) return
        conn.prepareStatement(
            """
            INSERT INTO place_collection_items (collection_id, place_id, position)
            VALUES (?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            placeIds.forEachIndexed { index, placeId ->
                stmt.setObject(1, collectionId)
                stmt.setObject(2, placeId)
                stmt.setInt(3, index)
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    fun loadCollectionsForTrips(conn: Connection, tripIds: List<UUID>): Map<UUID, List<PlaceCollection>> {
        if (tripIds.isEmpty()) return emptyMap()
        val placeholders = tripIds.joinToString(",") { "?" }

        data class RawCollection(val id: UUID, val tripId: UUID, val name: String)

        val rawCollections = conn.prepareStatement(
            """
            SELECT id, trip_id, name
            FROM place_collections
            WHERE trip_id IN ($placeholders)
            ORDER BY created_at ASC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            tripIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            RawCollection(
                                id = rs.getObject("id", UUID::class.java),
                                tripId = rs.getObject("trip_id", UUID::class.java),
                                name = rs.getString("name"),
                            ),
                        )
                    }
                }
            }
        }
        if (rawCollections.isEmpty()) return emptyMap()

        val collectionIds = rawCollections.map { it.id }
        val itemPlaceholders = collectionIds.joinToString(",") { "?" }
        val placeIdsByCollection = mutableMapOf<UUID, MutableList<String>>()
        conn.prepareStatement(
            """
            SELECT collection_id, place_id
            FROM place_collection_items
            WHERE collection_id IN ($itemPlaceholders)
            ORDER BY position ASC, place_id ASC
            """.trimIndent(),
        ).use { stmt ->
            collectionIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val colId = rs.getObject("collection_id", UUID::class.java)
                    val placeId = rs.getObject("place_id", UUID::class.java).toString()
                    placeIdsByCollection.computeIfAbsent(colId) { mutableListOf() }.add(placeId)
                }
            }
        }

        val result = mutableMapOf<UUID, MutableList<PlaceCollection>>()
        rawCollections.forEach { raw ->
            result.computeIfAbsent(raw.tripId) { mutableListOf() }.add(
                PlaceCollection(
                    id = raw.id.toString(),
                    name = raw.name,
                    placeIds = placeIdsByCollection[raw.id].orEmpty(),
                ),
            )
        }
        return result
    }

    // --- Stops ---

    fun findStop(conn: Connection, tripId: UUID, stopId: UUID): StopRecord? = conn.prepareStatement(
        """
            SELECT
                id, trip_id, day_date, position, category, title,
                start_date, start_time, start_time_zone,
                end_date, end_time, end_time_zone,
                location_name, location_address, location_latitude, location_longitude,
                arrival_location_name, arrival_location_address, arrival_location_latitude, arrival_location_longitude,
                notes, created_at, updated_at, location_metadata, arrival_location_metadata, saved_place_id, duration_minutes
            FROM itinerary_stops
            WHERE trip_id = ? AND id = ?
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, stopId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) null else readStopRecord(rs)
        }
    }

    fun listStopRecordsForTrip(conn: Connection, tripId: UUID): List<StopRecord> = conn.prepareStatement(
        """
            SELECT
                id, trip_id, day_date, position, category, title,
                start_date, start_time, start_time_zone,
                end_date, end_time, end_time_zone,
                location_name, location_address, location_latitude, location_longitude,
                arrival_location_name, arrival_location_address, arrival_location_latitude, arrival_location_longitude,
                notes, created_at, updated_at, location_metadata, arrival_location_metadata, saved_place_id, duration_minutes
            FROM itinerary_stops
            WHERE trip_id = ?
            ORDER BY day_date ASC, position ASC, id ASC
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.executeQuery().use { rs ->
            buildList {
                while (rs.next()) {
                    add(readStopRecord(rs))
                }
            }
        }
    }

    fun listStopRecordsForDay(conn: Connection, tripId: UUID, dayDate: LocalDate): List<StopRecord> = conn.prepareStatement(
        """
            SELECT
                id, trip_id, day_date, position, category, title,
                start_date, start_time, start_time_zone,
                end_date, end_time, end_time_zone,
                location_name, location_address, location_latitude, location_longitude,
                arrival_location_name, arrival_location_address, arrival_location_latitude, arrival_location_longitude,
                notes, created_at, updated_at, location_metadata, arrival_location_metadata, saved_place_id, duration_minutes
            FROM itinerary_stops
            WHERE trip_id = ? AND day_date = ?
            ORDER BY position ASC, id ASC
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setDate(2, Date.valueOf(dayDate))
        stmt.executeQuery().use { rs ->
            buildList {
                while (rs.next()) {
                    add(readStopRecord(rs))
                }
            }
        }
    }

    fun listStopIdsForDay(conn: Connection, tripId: UUID, dayDate: LocalDate): MutableList<UUID> = conn.prepareStatement(
        """
            SELECT id
            FROM itinerary_stops
            WHERE trip_id = ? AND day_date = ?
            ORDER BY position ASC, id ASC
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setDate(2, Date.valueOf(dayDate))
        stmt.executeQuery().use { rs ->
            val list = mutableListOf<UUID>()
            while (rs.next()) {
                list.add(rs.getObject("id", UUID::class.java))
            }
            list
        }
    }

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
    ) {
        conn.prepareStatement(
            """
            INSERT INTO itinerary_stops (
                id, trip_id, day_date, position, category, title,
                start_date, start_time, start_time_zone,
                end_date, end_time, end_time_zone,
                location_name, location_address, location_latitude, location_longitude,
                arrival_location_name, arrival_location_address, arrival_location_latitude, arrival_location_longitude,
                notes, created_at, updated_at, location_metadata, arrival_location_metadata, saved_place_id, duration_minutes
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setObject(2, tripId)
            stmt.setDate(3, Date.valueOf(dayDate))
            stmt.setInt(4, position)
            stmt.setString(5, category.dbValue)
            stmt.setString(6, title)
            setNullableDate(stmt, 7, start?.date)
            setNullableTime(stmt, 8, start?.time)
            stmt.setString(9, start?.timeZone)
            setNullableDate(stmt, 10, end?.date)
            setNullableTime(stmt, 11, end?.time)
            stmt.setString(12, end?.timeZone)
            stmt.setString(13, location?.name)
            stmt.setString(14, location?.address)
            setNullableDouble(stmt, 15, location?.latitude)
            setNullableDouble(stmt, 16, location?.longitude)
            stmt.setString(17, arrivalLocation?.name)
            stmt.setString(18, arrivalLocation?.address)
            setNullableDouble(stmt, 19, arrivalLocation?.latitude)
            setNullableDouble(stmt, 20, arrivalLocation?.longitude)
            stmt.setString(21, notes)
            stmt.setTimestamp(22, Timestamp.from(now))
            stmt.setTimestamp(23, Timestamp.from(now))
            stmt.setString(24, location?.metadata?.let(AppJson::encodeToString))
            stmt.setString(25, arrivalLocation?.metadata?.let(AppJson::encodeToString))
            setNullableUuid(stmt, 26, savedPlaceId)
            setNullableInt(stmt, 27, durationMinutes)
            stmt.executeUpdate()
        }
    }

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
    ) {
        conn.prepareStatement(
            """
            UPDATE itinerary_stops
            SET category = ?,
                title = ?,
                start_date = ?,
                start_time = ?,
                start_time_zone = ?,
                end_date = ?,
                end_time = ?,
                end_time_zone = ?,
                location_name = ?,
                location_address = ?,
                location_latitude = ?,
                location_longitude = ?,
                arrival_location_name = ?,
                arrival_location_address = ?,
                arrival_location_latitude = ?,
                arrival_location_longitude = ?,
                notes = ?,
                updated_at = ?,
                location_metadata = ?::jsonb,
                arrival_location_metadata = ?::jsonb,
                saved_place_id = ?,
                duration_minutes = ?
            WHERE id = ? AND trip_id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, category.dbValue)
            stmt.setString(2, title)
            setNullableDate(stmt, 3, start?.date)
            setNullableTime(stmt, 4, start?.time)
            stmt.setString(5, start?.timeZone)
            setNullableDate(stmt, 6, end?.date)
            setNullableTime(stmt, 7, end?.time)
            stmt.setString(8, end?.timeZone)
            stmt.setString(9, location?.name)
            stmt.setString(10, location?.address)
            setNullableDouble(stmt, 11, location?.latitude)
            setNullableDouble(stmt, 12, location?.longitude)
            stmt.setString(13, arrivalLocation?.name)
            stmt.setString(14, arrivalLocation?.address)
            setNullableDouble(stmt, 15, arrivalLocation?.latitude)
            setNullableDouble(stmt, 16, arrivalLocation?.longitude)
            stmt.setString(17, notes)
            stmt.setTimestamp(18, Timestamp.from(now))
            stmt.setString(19, location?.metadata?.let(AppJson::encodeToString))
            stmt.setString(20, arrivalLocation?.metadata?.let(AppJson::encodeToString))
            setNullableUuid(stmt, 21, savedPlaceId)
            setNullableInt(stmt, 22, durationMinutes)
            stmt.setObject(23, stopId)
            stmt.setObject(24, tripId)
            stmt.executeUpdate()
        }
    }

    fun updateStopSchedule(
        conn: Connection,
        stopId: UUID,
        tripId: UUID,
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            UPDATE itinerary_stops
            SET start_date = ?,
                start_time = ?,
                start_time_zone = ?,
                end_date = ?,
                end_time = ?,
                end_time_zone = ?,
                updated_at = ?
            WHERE id = ? AND trip_id = ?
            """.trimIndent(),
        ).use { stmt ->
            setNullableDate(stmt, 1, start?.date)
            setNullableTime(stmt, 2, start?.time)
            stmt.setString(3, start?.timeZone)
            setNullableDate(stmt, 4, end?.date)
            setNullableTime(stmt, 5, end?.time)
            stmt.setString(6, end?.timeZone)
            stmt.setTimestamp(7, Timestamp.from(now))
            stmt.setObject(8, stopId)
            stmt.setObject(9, tripId)
            stmt.executeUpdate()
        }
    }

    fun batchUpdateStopSchedulesAndPositions(
        conn: Connection,
        tripId: UUID,
        updates: List<StopShiftUpdate>,
        now: Instant,
    ) {
        if (updates.isEmpty()) return
        conn.prepareStatement(
            """
            UPDATE itinerary_stops
            SET day_date = ?,
                position = ?,
                start_date = ?,
                start_time = ?,
                start_time_zone = ?,
                end_date = ?,
                end_time = ?,
                end_time_zone = ?,
                updated_at = ?
            WHERE id = ? AND trip_id = ?
            """.trimIndent(),
        ).use { stmt ->
            updates.forEach { item ->
                stmt.setDate(1, Date.valueOf(item.dayDate))
                stmt.setInt(2, item.position)
                setNullableDate(stmt, 3, item.start?.date)
                setNullableTime(stmt, 4, item.start?.time)
                stmt.setString(5, item.start?.timeZone)
                setNullableDate(stmt, 6, item.end?.date)
                setNullableTime(stmt, 7, item.end?.time)
                stmt.setString(8, item.end?.timeZone)
                stmt.setTimestamp(9, Timestamp.from(now))
                stmt.setObject(10, item.stopId)
                stmt.setObject(11, tripId)
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    fun reindexDayStops(
        conn: Connection,
        tripId: UUID,
        dayDate: LocalDate,
        orderedStopIds: List<UUID>,
        now: Instant,
    ) {
        if (orderedStopIds.isEmpty()) return
        conn.prepareStatement(
            """
            UPDATE itinerary_stops
            SET day_date = ?, position = ?, updated_at = ?
            WHERE id = ? AND trip_id = ?
            """.trimIndent(),
        ).use { stmt ->
            orderedStopIds.forEachIndexed { index, stopId ->
                stmt.setDate(1, Date.valueOf(dayDate))
                stmt.setInt(2, index)
                stmt.setTimestamp(3, Timestamp.from(now))
                stmt.setObject(4, stopId)
                stmt.setObject(5, tripId)
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    fun deleteStop(conn: Connection, tripId: UUID, stopId: UUID) {
        travelPreferences.deleteForRemovedStop(conn, tripId, stopId)
        conn.prepareStatement("DELETE FROM itinerary_stops WHERE trip_id = ? AND id = ?").use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, stopId)
            stmt.executeUpdate()
        }
    }

    // --- Independent bookings & legacy stop-booking compatibility ---

    fun findBooking(conn: Connection, tripId: UUID, bookingId: UUID): TripBookingRecord? = conn.prepareStatement(
        """
            SELECT
                id, trip_id, title, category, provider, reference_code, url, notes,
                start_date, start_time, start_time_zone,
                end_date, end_time, end_time_zone,
                created_at, updated_at
            FROM trip_bookings
            WHERE trip_id = ? AND id = ?
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, bookingId)
        stmt.executeQuery().use { rs ->
            if (!rs.next()) null else readTripBookingRecord(rs)
        }
    }

    fun listBookedStopIds(conn: Connection, tripId: UUID): Set<UUID> = conn.prepareStatement(
        """
            SELECT DISTINCT tbs.stop_id
            FROM trip_booking_stops tbs
            JOIN trip_bookings tb ON tb.id = tbs.booking_id
            WHERE tb.trip_id = ?
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.executeQuery().use { rs ->
            buildSet {
                while (rs.next()) {
                    add(rs.getObject("stop_id", UUID::class.java))
                }
            }
        }
    }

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
    ) {
        conn.prepareStatement(
            """
            INSERT INTO trip_bookings (
                id, trip_id, title, category, provider, reference_code, url, notes,
                start_date, start_time, start_time_zone,
                end_date, end_time, end_time_zone,
                created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setObject(2, tripId)
            stmt.setString(3, title)
            stmt.setString(4, category.dbValue)
            stmt.setString(5, provider)
            stmt.setString(6, referenceCode)
            stmt.setString(7, url)
            stmt.setString(8, notes)
            setNullableDate(stmt, 9, start?.date)
            setNullableTime(stmt, 10, start?.time)
            stmt.setString(11, start?.timeZone)
            setNullableDate(stmt, 12, end?.date)
            setNullableTime(stmt, 13, end?.time)
            stmt.setString(14, end?.timeZone)
            stmt.setTimestamp(15, Timestamp.from(now))
            stmt.setTimestamp(16, Timestamp.from(now))
            stmt.executeUpdate()
        }
        replaceBookingStopLinks(conn, id, stopIds)
        eventRepository.replaceBookingStayLinks(conn, id, stayIds)
        eventRepository.replaceBookingTransportLinks(conn, id, transportIds)
    }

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
    ): Boolean {
        val updated = conn.prepareStatement(
            """
            UPDATE trip_bookings
            SET title = ?,
                category = ?,
                provider = ?,
                reference_code = ?,
                url = ?,
                notes = ?,
                start_date = ?,
                start_time = ?,
                start_time_zone = ?,
                end_date = ?,
                end_time = ?,
                end_time_zone = ?,
                updated_at = ?
            WHERE trip_id = ? AND id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, title)
            stmt.setString(2, category.dbValue)
            stmt.setString(3, provider)
            stmt.setString(4, referenceCode)
            stmt.setString(5, url)
            stmt.setString(6, notes)
            setNullableDate(stmt, 7, start?.date)
            setNullableTime(stmt, 8, start?.time)
            stmt.setString(9, start?.timeZone)
            setNullableDate(stmt, 10, end?.date)
            setNullableTime(stmt, 11, end?.time)
            stmt.setString(12, end?.timeZone)
            stmt.setTimestamp(13, Timestamp.from(now))
            stmt.setObject(14, tripId)
            stmt.setObject(15, bookingId)
            stmt.executeUpdate() > 0
        }
        if (!updated) return false
        replaceBookingStopLinks(conn, bookingId, stopIds)
        if (stayIds != null) eventRepository.replaceBookingStayLinks(conn, bookingId, stayIds)
        if (transportIds != null) eventRepository.replaceBookingTransportLinks(conn, bookingId, transportIds)
        return true
    }

    fun deleteBooking(conn: Connection, tripId: UUID, bookingId: UUID): Boolean = try {
        conn.prepareStatement(
            "DELETE FROM trip_bookings WHERE trip_id = ? AND id = ?",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, bookingId)
            stmt.executeUpdate() > 0
        }
    } catch (ex: SQLException) {
        if (ex.sqlState == "23503") {
            throw ConflictException(
                code = "booking_has_tickets",
                message = "Cannot delete a booking while tickets are attached. Remove its tickets first.",
            )
        }
        throw ex
    }

    // The caller holds the trip lock. Only change links for this stop, so a stale
    // form can never overwrite confirmed times or remove another stop's link.
    fun changeBookingLink(
        conn: Connection,
        tripId: UUID,
        stopId: UUID,
        bookingId: UUID,
        link: Boolean,
        limit: Int,
    ): Boolean {
        if (findBooking(conn, tripId, bookingId) == null) return false
        if (!link) {
            conn.prepareStatement("DELETE FROM trip_booking_stops WHERE booking_id = ? AND stop_id = ?").use {
                it.setObject(1, bookingId)
                it.setObject(2, stopId)
                it.executeUpdate()
            }
            return true
        }
        return conn.prepareStatement(
            """
            INSERT INTO trip_booking_stops (booking_id, stop_id, stop_position, booking_position)
            SELECT ?, ?, COALESCE(MAX(stop_position) + 1, 0),
                (SELECT COALESCE(MAX(booking_position) + 1, 0) FROM trip_booking_stops WHERE stop_id = ?)
            FROM trip_booking_stops WHERE booking_id = ?
            HAVING count(*) < ? OR bool_or(stop_id = ?)
            ON CONFLICT DO NOTHING
            """,
        ).use {
            it.setObject(1, bookingId)
            it.setObject(2, stopId)
            it.setObject(3, stopId)
            it.setObject(4, bookingId)
            it.setInt(5, limit)
            it.setObject(6, stopId)
            // A repeated link is a successful no-op.
            it.executeUpdate() == 1 || conn.prepareStatement(
                "SELECT 1 FROM trip_booking_stops WHERE booking_id = ? AND stop_id = ?",
            ).use { check ->
                check.setObject(1, bookingId)
                check.setObject(2, stopId)
                check.executeQuery().use { rs -> rs.next() }
            }
        }
    }

    private fun replaceBookingStopLinks(conn: Connection, bookingId: UUID, stopIds: List<UUID>) {
        val existingBookingPositions = conn.prepareStatement(
            "SELECT stop_id, booking_position FROM trip_booking_stops WHERE booking_id = ?",
        ).use { stmt ->
            stmt.setObject(1, bookingId)
            stmt.executeQuery().use { rs ->
                buildMap {
                    while (rs.next()) {
                        put(rs.getObject("stop_id", UUID::class.java), rs.getInt("booking_position"))
                    }
                }
            }
        }

        conn.prepareStatement("DELETE FROM trip_booking_stops WHERE booking_id = ?").use { stmt ->
            stmt.setObject(1, bookingId)
            stmt.executeUpdate()
        }
        if (stopIds.isEmpty()) return

        val nextPositionByStop = findNextBookingPositionsForStops(conn, stopIds)
        conn.prepareStatement(
            """
            INSERT INTO trip_booking_stops (booking_id, stop_id, stop_position, booking_position)
            VALUES (?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stopIds.forEachIndexed { stopIndex, stopId ->
                val bookingPosition = existingBookingPositions[stopId] ?: nextPositionByStop[stopId] ?: 0
                stmt.setObject(1, bookingId)
                stmt.setObject(2, stopId)
                stmt.setInt(3, stopIndex)
                stmt.setInt(4, bookingPosition)
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    private fun findNextBookingPositionsForStops(conn: Connection, stopIds: List<UUID>): Map<UUID, Int> {
        if (stopIds.isEmpty()) return emptyMap()
        val placeholders = stopIds.joinToString(",") { "?" }
        return conn.prepareStatement(
            """
            SELECT stop_id, COALESCE(MAX(booking_position) + 1, 0) AS next_pos
            FROM trip_booking_stops
            WHERE stop_id IN ($placeholders)
            GROUP BY stop_id
            """.trimIndent(),
        ).use { stmt ->
            stopIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                buildMap {
                    while (rs.next()) {
                        put(rs.getObject("stop_id", UUID::class.java), rs.getInt("next_pos"))
                    }
                }
            }
        }
    }

    /**
     * Compatibility bridge for legacy stop writes that send `stop.bookings`.
     * Creates/updates single-stop bookings and unlinks omitted coded references from this stop,
     * while never deleting any `trip_bookings` row and never mutating shared multi-stop bookings.
     */
    fun syncLegacyStopBookings(
        conn: Connection,
        tripId: UUID,
        stopId: UUID,
        stopTitle: String,
        stopCategory: StopCategory,
        bookings: List<ValidatedBooking>,
        now: Instant,
    ) {
        data class ExistingBookingSummary(
            val id: UUID,
            val tripId: UUID,
            val provider: String?,
            val referenceCode: String?,
            val url: String?,
            val notes: String?,
        )

        val existingById = if (bookings.isEmpty()) {
            emptyMap()
        } else {
            val placeholders = bookings.joinToString(",") { "?" }
            conn.prepareStatement(
                """
                SELECT id, trip_id, provider, reference_code, url, notes
                FROM trip_bookings
                WHERE id IN ($placeholders)
                """.trimIndent(),
            ).use { stmt ->
                bookings.forEachIndexed { idx, b -> stmt.setObject(idx + 1, b.id) }
                stmt.executeQuery().use { rs ->
                    buildMap {
                        while (rs.next()) {
                            val id = rs.getObject("id", UUID::class.java)
                            put(
                                id,
                                ExistingBookingSummary(
                                    id = id,
                                    tripId = rs.getObject("trip_id", UUID::class.java),
                                    provider = rs.getString("provider"),
                                    referenceCode = rs.getString("reference_code"),
                                    url = rs.getString("url"),
                                    notes = rs.getString("notes"),
                                ),
                            )
                        }
                    }
                }
            }
        }

        val crossTripErrors = mutableListOf<FieldError>()
        bookings.forEachIndexed { index, booking ->
            val existing = existingById[booking.id]
            if (existing != null && existing.tripId != tripId) {
                crossTripErrors.add(
                    FieldError("bookings[$index].id", "Booking id '${booking.id}' does not belong to this trip."),
                )
            }
        }
        if (crossTripErrors.isNotEmpty()) {
            throw ValidationException(crossTripErrors)
        }

        val existingTripBookingIds = existingById.values.filter { it.tripId == tripId }.map { it.id }
        val otherStopCounts = if (existingTripBookingIds.isEmpty()) {
            emptyMap()
        } else {
            val placeholders = existingTripBookingIds.joinToString(",") { "?" }
            conn.prepareStatement(
                """
                SELECT booking_id, COUNT(*) AS other_count
                FROM trip_booking_stops
                WHERE booking_id IN ($placeholders) AND stop_id <> ?
                GROUP BY booking_id
                """.trimIndent(),
            ).use { stmt ->
                existingTripBookingIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
                stmt.setObject(existingTripBookingIds.size + 1, stopId)
                stmt.executeQuery().use { rs ->
                    buildMap {
                        while (rs.next()) {
                            put(rs.getObject("booking_id", UUID::class.java), rs.getInt("other_count"))
                        }
                    }
                }
            }
        }

        bookings.forEachIndexed { index, booking ->
            val existing = existingById[booking.id]
            if (existing == null) {
                conn.prepareStatement(
                    """
                    INSERT INTO trip_bookings (
                        id, trip_id, title, category, provider, reference_code, url, notes,
                        created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ).use { stmt ->
                    stmt.setObject(1, booking.id)
                    stmt.setObject(2, tripId)
                    stmt.setString(3, stopTitle)
                    stmt.setString(4, BookingCategory.fromStopCategory(stopCategory).dbValue)
                    stmt.setString(5, booking.provider)
                    stmt.setString(6, booking.referenceCode)
                    stmt.setString(7, booking.url)
                    stmt.setString(8, booking.notes)
                    stmt.setTimestamp(9, Timestamp.from(now))
                    stmt.setTimestamp(10, Timestamp.from(now))
                    stmt.executeUpdate()
                }
            } else {
                val isShared = (otherStopCounts[booking.id] ?: 0) > 0
                val fieldsChanged = existing.provider != booking.provider ||
                    existing.referenceCode != booking.referenceCode ||
                    existing.url != booking.url ||
                    existing.notes != booking.notes
                if (isShared && fieldsChanged) {
                    throw ConflictException(
                        code = "shared_booking_conflict",
                        message = "Booking '${booking.id}' is linked to multiple stops and must be edited via the bookings endpoint.",
                    )
                }
                if (!isShared && fieldsChanged) {
                    conn.prepareStatement(
                        """
                        UPDATE trip_bookings
                        SET provider = ?, reference_code = ?, url = ?, notes = ?, updated_at = ?
                        WHERE trip_id = ? AND id = ?
                        """.trimIndent(),
                    ).use { stmt ->
                        stmt.setString(1, booking.provider)
                        stmt.setString(2, booking.referenceCode)
                        stmt.setString(3, booking.url)
                        stmt.setString(4, booking.notes)
                        stmt.setTimestamp(5, Timestamp.from(now))
                        stmt.setObject(6, tripId)
                        stmt.setObject(7, booking.id)
                        stmt.executeUpdate()
                    }
                }
            }

            conn.prepareStatement(
                """
                INSERT INTO trip_booking_stops (booking_id, stop_id, stop_position, booking_position)
                VALUES (
                    ?,
                    ?,
                    COALESCE((SELECT MAX(stop_position) + 1 FROM trip_booking_stops WHERE booking_id = ?), 0),
                    ?
                )
                ON CONFLICT (booking_id, stop_id)
                DO UPDATE SET booking_position = EXCLUDED.booking_position
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, booking.id)
                stmt.setObject(2, stopId)
                stmt.setObject(3, booking.id)
                stmt.setInt(4, index)
                stmt.executeUpdate()
            }
        }

        // Unlink only coded bookings previously attached to this stop that were omitted from the legacy list.
        // Trip booking rows themselves are never deleted by legacy stop writes, and uncoded bookings remain linked.
        if (bookings.isEmpty()) {
            conn.prepareStatement(
                """
                DELETE FROM trip_booking_stops tbs
                USING trip_bookings tb
                WHERE tbs.booking_id = tb.id
                  AND tbs.stop_id = ?
                  AND tb.trip_id = ?
                  AND tb.reference_code IS NOT NULL
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, stopId)
                stmt.setObject(2, tripId)
                stmt.executeUpdate()
            }
        } else {
            val placeholders = bookings.joinToString(",") { "?" }
            conn.prepareStatement(
                """
                DELETE FROM trip_booking_stops tbs
                USING trip_bookings tb
                WHERE tbs.booking_id = tb.id
                  AND tbs.stop_id = ?
                  AND tb.trip_id = ?
                  AND tb.reference_code IS NOT NULL
                  AND tbs.booking_id NOT IN ($placeholders)
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, stopId)
                stmt.setObject(2, tripId)
                bookings.forEachIndexed { idx, b -> stmt.setObject(idx + 3, b.id) }
                stmt.executeUpdate()
            }
        }
    }

    fun loadTripStops(conn: Connection, tripId: UUID): List<ItineraryStop> {
        val loadedBookings = loadBookingsAndLinksForTrips(conn, listOf(tripId))
        return loadStopsForTrips(conn, listOf(tripId), loadedBookings.projectedStopBookings)[tripId].orEmpty()
    }

    fun loadTripSnapshot(conn: Connection, tripId: UUID, userId: UUID, generatedAt: Instant): TripSnapshot {
        val trip = requireTripAccess(conn, tripId, userId, minRole = TripRole.VIEWER)
        val tripIds = listOf(trip.id)
        val loadedBookings = loadBookingsAndLinksForTrips(conn, tripIds)
        val stops = loadStopsForTrips(conn, tripIds, loadedBookings.projectedStopBookings)[trip.id].orEmpty()
        val dayDetails = loadTripDaysForTrips(conn, tripIds)[trip.id].orEmpty()
        val places = SavedMapRepository.places.loadByTrip(conn, tripIds)[trip.id].orEmpty()
        val routes = SavedMapRepository.routes.loadByTrip(conn, tripIds)[trip.id].orEmpty()
        val collections = loadCollectionsForTrips(conn, tripIds)[trip.id].orEmpty()
        val bookings = loadedBookings.bookingsByTrip[trip.id].orEmpty()
        val travelLegPreferences = travelPreferences.loadForTrips(conn, tripIds)[trip.id].orEmpty()
        val stays = eventRepository.loadStaysForTrips(conn, tripIds)[trip.id].orEmpty()
        val transports = eventRepository.loadTransportsForTrips(conn, tripIds)[trip.id].orEmpty()
        return buildSnapshot(trip, stops, dayDetails, generatedAt, places, routes, collections, bookings, stays, transports, travelLegPreferences)
    }

    fun loadAllTripSnapshots(conn: Connection, userId: UUID, generatedAt: Instant): AllTripsSnapshotResponse {
        val trips = conn.prepareStatement(
            """
            SELECT
                t.id,
                t.title,
                t.description,
                t.start_date,
                t.end_date,
                t.home_time_zone,
                t.destination,
                t.revision,
                t.created_at,
                t.updated_at,
                t.owner_id,
                ou.username AS owner_username,
                ou.display_name AS owner_display_name,
                CASE
                    WHEN t.owner_id = ? THEN 'owner'
                    ELSE tm.role
                END AS caller_role,
                (1 + (SELECT COUNT(*) FROM trip_members m WHERE m.trip_id = t.id)) AS member_count
            FROM trips t
            JOIN users ou ON ou.id = t.owner_id
            LEFT JOIN trip_members tm ON tm.trip_id = t.id AND tm.user_id = ?
            WHERE t.owner_id = ? OR tm.user_id IS NOT NULL
            ORDER BY COALESCE(t.start_date, DATE '9999-12-31') ASC, t.updated_at DESC, t.id ASC
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, userId)
            stmt.setObject(3, userId)
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(readTripRecord(rs))
                    }
                }
            }
        }

        val tripIds = trips.map { it.id }
        val loadedBookings = loadBookingsAndLinksForTrips(conn, tripIds)
        val stopsByTrip = loadStopsForTrips(conn, tripIds, loadedBookings.projectedStopBookings)
        val dayDetailsByTrip = loadTripDaysForTrips(conn, tripIds)
        val placesByTrip = SavedMapRepository.places.loadByTrip(conn, tripIds)
        val routesByTrip = SavedMapRepository.routes.loadByTrip(conn, tripIds)
        val collectionsByTrip = loadCollectionsForTrips(conn, tripIds)
        val staysByTrip = eventRepository.loadStaysForTrips(conn, tripIds)
        val transportsByTrip = eventRepository.loadTransportsForTrips(conn, tripIds)
        val travelPrefsByTrip = travelPreferences.loadForTrips(conn, tripIds)
        return AllTripsSnapshotResponse(
            snapshotVersion = 2,
            generatedAt = generatedAt.toString(),
            trips = trips.map { trip ->
                buildSnapshot(
                    trip = trip,
                    stops = stopsByTrip[trip.id].orEmpty(),
                    dayDetails = dayDetailsByTrip[trip.id].orEmpty(),
                    generatedAt = generatedAt,
                    places = placesByTrip[trip.id].orEmpty(),
                    routes = routesByTrip[trip.id].orEmpty(),
                    collections = collectionsByTrip[trip.id].orEmpty(),
                    bookings = loadedBookings.bookingsByTrip[trip.id].orEmpty(),
                    stays = staysByTrip[trip.id].orEmpty(),
                    transports = transportsByTrip[trip.id].orEmpty(),
                    travelLegPreferences = travelPrefsByTrip[trip.id].orEmpty(),
                )
            },
        )
    }

    private fun buildSnapshot(
        trip: TripRecord,
        stops: List<ItineraryStop>,
        dayDetails: List<TripDayRecord>,
        generatedAt: Instant,
        places: List<SavedPlace>,
        routes: List<SavedRoute>,
        collections: List<PlaceCollection>,
        bookings: List<TripBooking>,
        stays: List<TripStay>,
        transports: List<TripTransport>,
        travelLegPreferences: List<TravelLegPreference> = emptyList(),
    ): TripSnapshot {
        val stopsByDate = stops.groupBy { it.dayDate }
        val dayDetailsByDate = dayDetails.associateBy { it.dayDate.toString() }
        val allDates = (stopsByDate.keys + dayDetailsByDate.keys).sorted()
        val days = allDates.map { dayDate ->
            val details = dayDetailsByDate[dayDate]
            ItineraryDay(
                date = dayDate,
                stops = stopsByDate[dayDate].orEmpty().sortedBy { it.position },
                title = details?.title,
                notes = details?.notes,
                origin = details?.origin,
            )
        }

        return TripSnapshot(
            trip = trip.toDto(),
            days = days,
            snapshotVersion = 2,
            generatedAt = generatedAt.toString(),
            savedPlaces = places,
            savedRoutes = routes,
            collections = collections,
            bookings = bookings,
            stays = stays,
            transports = transports,
            travelLegPreferences = travelLegPreferences,
        )
    }

    private fun loadBookingsAndLinksForTrips(conn: Connection, tripIds: List<UUID>): LoadedTripBookings {
        if (tripIds.isEmpty()) {
            return LoadedTripBookings(emptyMap(), emptyMap(), emptyMap())
        }
        val placeholders = tripIds.joinToString(",") { "?" }
        val bookingRecords = conn.prepareStatement(
            """
            SELECT
                id, trip_id, title, category, provider, reference_code, url, notes,
                start_date, start_time, start_time_zone,
                end_date, end_time, end_time_zone,
                created_at, updated_at
            FROM trip_bookings
            WHERE trip_id IN ($placeholders)
            ORDER BY created_at ASC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            tripIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(readTripBookingRecord(rs))
                    }
                }
            }
        }
        if (bookingRecords.isEmpty()) {
            return LoadedTripBookings(emptyMap(), emptyMap(), emptyMap())
        }

        data class BookingStopLink(
            val bookingId: UUID,
            val stopId: UUID,
            val stopPosition: Int,
            val bookingPosition: Int,
        )

        val bookingIds = bookingRecords.map { it.id }
        val linkPlaceholders = bookingIds.joinToString(",") { "?" }
        val links = conn.prepareStatement(
            """
            SELECT booking_id, stop_id, stop_position, booking_position
            FROM trip_booking_stops
            WHERE booking_id IN ($linkPlaceholders)
            """.trimIndent(),
        ).use { stmt ->
            bookingIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            BookingStopLink(
                                bookingId = rs.getObject("booking_id", UUID::class.java),
                                stopId = rs.getObject("stop_id", UUID::class.java),
                                stopPosition = rs.getInt("stop_position"),
                                bookingPosition = rs.getInt("booking_position"),
                            ),
                        )
                    }
                }
            }
        }

        val bookingById = bookingRecords.associateBy { it.id }
        val stayIdsByBooking = eventRepository.loadBookingStayIds(conn, bookingIds)
        val transportIdsByBooking = eventRepository.loadBookingTransportIds(conn, bookingIds)
        val stopIdsByBooking = links
            .groupBy { it.bookingId }
            .mapValues { (_, bookingLinks) ->
                bookingLinks
                    .sortedWith(compareBy<BookingStopLink> { it.stopPosition }.thenBy { it.stopId.toString() })
                    .map { it.stopId.toString() }
            }

        val bookingsByTrip = mutableMapOf<UUID, MutableList<TripBooking>>()
        bookingRecords.forEach { record ->
            bookingsByTrip.computeIfAbsent(record.tripId) { mutableListOf() }.add(
                TripBooking(
                    id = record.id.toString(),
                    title = record.title,
                    category = record.category,
                    stopIds = stopIdsByBooking[record.id].orEmpty(),
                    stayIds = stayIdsByBooking[record.id].orEmpty(),
                    transportIds = transportIdsByBooking[record.id].orEmpty(),
                    provider = record.provider,
                    referenceCode = record.referenceCode,
                    url = record.url,
                    notes = record.notes,
                    start = record.start?.toDto(),
                    end = record.end?.toDto(),
                ),
            )
        }

        val projectedStopBookings = links
            .groupBy { it.stopId }
            .mapValues { (_, stopLinks) ->
                stopLinks
                    .mapNotNull { link ->
                        val booking = bookingById[link.bookingId] ?: return@mapNotNull null
                        val code = booking.referenceCode ?: return@mapNotNull null
                        Triple(link, booking, code)
                    }
                    .sortedWith(
                        compareBy<Triple<BookingStopLink, TripBookingRecord, String>> { it.first.bookingPosition }
                            .thenBy { it.second.createdAt }
                            .thenBy { it.second.id.toString() },
                    )
                    .map { (_, booking, code) ->
                        BookingReference(
                            id = booking.id.toString(),
                            provider = booking.provider,
                            referenceCode = code,
                            url = booking.url,
                            notes = booking.notes,
                        )
                    }
            }

        val bookedStopIdsByTrip = mutableMapOf<UUID, MutableSet<UUID>>()
        links.forEach { link ->
            val booking = bookingById[link.bookingId] ?: return@forEach
            bookedStopIdsByTrip.computeIfAbsent(booking.tripId) { mutableSetOf() }.add(link.stopId)
        }

        return LoadedTripBookings(
            bookingsByTrip = bookingsByTrip,
            projectedStopBookings = projectedStopBookings,
            bookedStopIdsByTrip = bookedStopIdsByTrip,
        )
    }

    private fun loadStopsForTrips(
        conn: Connection,
        tripIds: List<UUID>,
        bookingsByStop: Map<UUID, List<BookingReference>>,
    ): Map<UUID, List<ItineraryStop>> {
        if (tripIds.isEmpty()) return emptyMap()
        val placeholders = tripIds.joinToString(",") { "?" }

        val stopRecords = conn.prepareStatement(
            """
            SELECT
                id, trip_id, day_date, position, category, title,
                start_date, start_time, start_time_zone,
                end_date, end_time, end_time_zone,
                location_name, location_address, location_latitude, location_longitude,
                arrival_location_name, arrival_location_address, arrival_location_latitude, arrival_location_longitude,
                notes, created_at, updated_at, location_metadata, arrival_location_metadata, saved_place_id, duration_minutes
            FROM itinerary_stops
            WHERE trip_id IN ($placeholders)
            ORDER BY day_date ASC, position ASC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            tripIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(readStopRecord(rs))
                    }
                }
            }
        }

        if (stopRecords.isEmpty()) return emptyMap()

        return stopRecords
            .map { record ->
                ItineraryStop(
                    id = record.id.toString(),
                    tripId = record.tripId.toString(),
                    dayDate = record.dayDate.toString(),
                    position = record.position,
                    category = record.category,
                    title = record.title,
                    start = record.start?.toDto(),
                    end = record.end?.toDto(),
                    durationMinutes = record.durationMinutes,
                    location = record.location?.toDto(),
                    arrivalLocation = record.arrivalLocation?.toDto(),
                    notes = record.notes,
                    bookings = bookingsByStop[record.id].orEmpty(),
                    createdAt = record.createdAt.toString(),
                    updatedAt = record.updatedAt.toString(),
                    savedPlaceId = record.savedPlaceId?.toString(),
                )
            }
            .groupBy { UUID.fromString(it.tripId) }
    }

    private fun ValidatedMoment.toDto(): LocalMoment = LocalMoment(
        date = date.toString(),
        time = time.format(timeFormatter),
        timeZone = timeZone,
    )

    private fun readTripRecord(rs: ResultSet): TripRecord {
        val ownerId = rs.getObject("owner_id", UUID::class.java)
        return TripRecord(
            id = rs.getObject("id", UUID::class.java),
            title = rs.getString("title"),
            description = rs.getString("description"),
            startDate = rs.getDate("start_date")?.toLocalDate(),
            endDate = rs.getDate("end_date")?.toLocalDate(),
            homeTimeZone = rs.getString("home_time_zone"),
            destination = rs.getString("destination")?.let(AppJson::decodeFromString),
            revision = rs.getLong("revision"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
            ownerId = ownerId,
            owner = UserSummary(
                id = ownerId.toString(),
                username = rs.getString("owner_username"),
                displayName = rs.getString("owner_display_name"),
            ),
            role = TripRole.fromDbValue(rs.getString("caller_role")),
            memberCount = rs.getInt("member_count"),
        )
    }

    private fun readStopRecord(rs: ResultSet): StopRecord {
        val startDate = rs.getDate("start_date")?.toLocalDate()
        val startTime = rs.getTime("start_time")?.toLocalTime()
        val start = if (startDate != null && startTime != null) {
            ValidatedMoment(startDate, startTime, rs.getString("start_time_zone"))
        } else {
            null
        }

        val endDate = rs.getDate("end_date")?.toLocalDate()
        val endTime = rs.getTime("end_time")?.toLocalTime()
        val end = if (endDate != null && endTime != null) {
            ValidatedMoment(endDate, endTime, rs.getString("end_time_zone"))
        } else {
            null
        }

        val locName = rs.getString("location_name")
        val location = if (locName != null) {
            ValidatedLocation(
                name = locName,
                address = rs.getString("location_address"),
                latitude = getNullableDouble(rs, "location_latitude"),
                longitude = getNullableDouble(rs, "location_longitude"),
                metadata = rs.getString("location_metadata")?.let { AppJson.decodeFromString<LocationMetadata>(it) },
            )
        } else {
            null
        }

        val arrName = rs.getString("arrival_location_name")
        val arrivalLocation = if (arrName != null) {
            ValidatedLocation(
                name = arrName,
                address = rs.getString("arrival_location_address"),
                latitude = getNullableDouble(rs, "arrival_location_latitude"),
                longitude = getNullableDouble(rs, "arrival_location_longitude"),
                metadata = rs.getString("arrival_location_metadata")?.let { AppJson.decodeFromString<LocationMetadata>(it) },
            )
        } else {
            null
        }

        return StopRecord(
            id = rs.getObject("id", UUID::class.java),
            tripId = rs.getObject("trip_id", UUID::class.java),
            dayDate = rs.getDate("day_date").toLocalDate(),
            position = rs.getInt("position"),
            category = StopCategory.fromDbValue(rs.getString("category")),
            title = rs.getString("title"),
            start = start,
            end = end,
            durationMinutes = (rs.getObject("duration_minutes") as? Number)?.toInt(),
            location = location,
            arrivalLocation = arrivalLocation,
            notes = rs.getString("notes"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
            savedPlaceId = rs.getObject("saved_place_id", UUID::class.java),
        )
    }

    private fun readTripBookingRecord(rs: ResultSet): TripBookingRecord {
        val startDate = rs.getDate("start_date")?.toLocalDate()
        val startTime = rs.getTime("start_time")?.toLocalTime()
        val start = if (startDate != null && startTime != null) {
            ValidatedMoment(startDate, startTime, rs.getString("start_time_zone"))
        } else {
            null
        }

        val endDate = rs.getDate("end_date")?.toLocalDate()
        val endTime = rs.getTime("end_time")?.toLocalTime()
        val end = if (endDate != null && endTime != null) {
            ValidatedMoment(endDate, endTime, rs.getString("end_time_zone"))
        } else {
            null
        }

        return TripBookingRecord(
            id = rs.getObject("id", UUID::class.java),
            tripId = rs.getObject("trip_id", UUID::class.java),
            title = rs.getString("title"),
            category = BookingCategory.fromDbValue(rs.getString("category")),
            provider = rs.getString("provider"),
            referenceCode = rs.getString("reference_code"),
            url = rs.getString("url"),
            notes = rs.getString("notes"),
            start = start,
            end = end,
            createdAt = rs.getTimestamp("created_at").toInstant(),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
        )
    }

    private fun setNullableDate(stmt: java.sql.PreparedStatement, index: Int, value: LocalDate?) {
        if (value == null) stmt.setNull(index, Types.DATE) else stmt.setDate(index, Date.valueOf(value))
    }

    private fun setNullableTime(stmt: java.sql.PreparedStatement, index: Int, value: LocalTime?) {
        if (value == null) stmt.setNull(index, Types.TIME) else stmt.setTime(index, Time.valueOf(value))
    }

    private fun setNullableDouble(stmt: java.sql.PreparedStatement, index: Int, value: Double?) {
        if (value == null) stmt.setNull(index, Types.DOUBLE) else stmt.setDouble(index, value)
    }

    private fun setNullableInt(stmt: java.sql.PreparedStatement, index: Int, value: Int?) {
        if (value == null) stmt.setNull(index, Types.INTEGER) else stmt.setInt(index, value)
    }

    private fun setNullableUuid(stmt: java.sql.PreparedStatement, index: Int, value: UUID?) {
        if (value == null) stmt.setNull(index, Types.OTHER) else stmt.setObject(index, value)
    }

    private fun getNullableDouble(rs: ResultSet, column: String): Double? {
        val raw = rs.getObject(column) ?: return null
        return (raw as Number).toDouble()
    }
}
