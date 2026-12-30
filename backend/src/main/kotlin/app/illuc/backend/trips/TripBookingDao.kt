package app.illuc.backend.trips

import app.illuc.backend.http.ConflictException
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.ValidatedMoment
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

internal class TripBookingDao(private val eventRepository: TripEventRepository) {
    private val bookingColumns = """
        id, trip_id, title, category, provider, reference_code, url, notes,
        start_date, start_time, start_time_zone,
        end_date, end_time, end_time_zone,
        created_at, updated_at
    """.trimIndent()

    fun findBooking(conn: Connection, tripId: UUID, bookingId: UUID): TripBookingRecord? = conn.prepareStatement(
        """
            SELECT $bookingColumns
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

    fun loadBookingRecords(conn: Connection, tripIds: List<UUID>): List<TripBookingRecord> {
        if (tripIds.isEmpty()) return emptyList()
        val placeholders = tripIds.joinToString(",") { "?" }
        return conn.prepareStatement(
            """
            SELECT $bookingColumns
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
            setMoment(stmt, 9, start)
            setMoment(stmt, 12, end)
            stmt.setTimestamp(15, Timestamp.from(now))
            stmt.setTimestamp(16, Timestamp.from(now))
            stmt.executeUpdate()
        }
        TripBookingStopLinks.replaceBookingStopLinks(conn, id, stopIds)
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
            setMoment(stmt, 7, start)
            setMoment(stmt, 10, end)
            stmt.setTimestamp(13, Timestamp.from(now))
            stmt.setObject(14, tripId)
            stmt.setObject(15, bookingId)
            stmt.executeUpdate() > 0
        }
        if (!updated) return false
        TripBookingStopLinks.replaceBookingStopLinks(conn, bookingId, stopIds)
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
        return TripBookingStopLinks.changeLink(conn, stopId, bookingId, link, limit)
    }

    private fun readTripBookingRecord(rs: ResultSet): TripBookingRecord {
        val start = readMoment(rs, "start")
        val end = readMoment(rs, "end")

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
}
