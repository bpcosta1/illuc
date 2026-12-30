package app.illuc.backend.trips

import java.sql.Connection
import java.util.UUID

internal data class BookingStopLink(
    val bookingId: UUID,
    val stopId: UUID,
    val stopPosition: Int,
    val bookingPosition: Int,
)

internal object TripBookingStopLinks {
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

    fun changeLink(conn: Connection, stopId: UUID, bookingId: UUID, link: Boolean, limit: Int): Boolean {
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

    fun replaceBookingStopLinks(conn: Connection, bookingId: UUID, stopIds: List<UUID>) {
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

    fun loadLinks(conn: Connection, bookingIds: List<UUID>): List<BookingStopLink> {
        val linkPlaceholders = bookingIds.joinToString(",") { "?" }
        return conn.prepareStatement(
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
    }
}
