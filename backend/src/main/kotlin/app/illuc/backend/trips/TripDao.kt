package app.illuc.backend.trips

import app.illuc.backend.AppJson
import app.illuc.backend.auth.TripRole
import app.illuc.backend.auth.UserSummary
import app.illuc.backend.http.ForbiddenException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.StaleRevisionException
import app.illuc.backend.itinerary.Location
import java.sql.Connection
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal object TripDao {
    private val tripColumns = """
        t.id, t.title, t.description, t.start_date, t.end_date, t.home_time_zone,
        t.destination, t.revision, t.created_at, t.updated_at, t.owner_id,
        ou.username AS owner_username, ou.display_name AS owner_display_name,
        CASE WHEN t.owner_id = ? THEN 'owner' ELSE tm.role END AS caller_role,
        (1 + (SELECT COUNT(*) FROM trip_members m WHERE m.trip_id = t.id)) AS member_count
    """.trimIndent()

    private val tripJoins = """
        FROM trips t
        JOIN users ou ON ou.id = t.owner_id
        LEFT JOIN trip_members tm ON tm.trip_id = t.id AND tm.user_id = ?
    """.trimIndent()

    private const val TRIP_ACCESS = "(t.owner_id = ? OR tm.user_id IS NOT NULL)"
    private const val TRIP_ORDER = "COALESCE(t.start_date, DATE '9999-12-31') ASC, t.updated_at DESC, t.id ASC"

    fun listTripSummaries(conn: Connection, userId: UUID): List<TripSummary> = listTrips(
        conn,
        userId,
        extraColumns = ", (SELECT COUNT(*) FROM itinerary_stops s WHERE s.trip_id = t.id) AS stop_count",
    ) { rs ->
        val trip = readTripRecord(rs).toDto()
        TripSummary(
            id = trip.id,
            title = trip.title,
            description = trip.description,
            startDate = trip.startDate,
            endDate = trip.endDate,
            homeTimeZone = trip.homeTimeZone,
            destination = trip.destination,
            stopCount = rs.getInt("stop_count"),
            revision = trip.revision,
            createdAt = trip.createdAt,
            updatedAt = trip.updatedAt,
            role = trip.role,
            owner = trip.owner,
            memberCount = trip.memberCount,
        )
    }

    fun listTripsForUser(conn: Connection, userId: UUID): List<TripRecord> = listTrips(conn, userId, readRow = ::readTripRecord)

    private fun <T> listTrips(
        conn: Connection,
        userId: UUID,
        extraColumns: String = "",
        readRow: (ResultSet) -> T,
    ): List<T> = conn.prepareStatement(
        """
        SELECT $tripColumns$extraColumns
        $tripJoins
        WHERE $TRIP_ACCESS
        ORDER BY $TRIP_ORDER
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, userId)
        stmt.setObject(2, userId)
        stmt.setObject(3, userId)
        stmt.executeQuery().use { rs ->
            buildList {
                while (rs.next()) {
                    add(readRow(rs))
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
        val owner = TripMemberDao.findUserSummary(conn, ownerId)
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
            SELECT $tripColumns
            $tripJoins
            WHERE t.id = ?
              AND $TRIP_ACCESS$lockClause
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

    fun lockTripForInvitation(conn: Connection, tripId: UUID): Boolean = conn.prepareStatement("SELECT id FROM trips WHERE id = ? FOR UPDATE").use { stmt ->
        stmt.setObject(1, tripId)
        stmt.executeQuery().use { it.next() }
    }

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
}
