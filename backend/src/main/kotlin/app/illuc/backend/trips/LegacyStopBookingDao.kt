package app.illuc.backend.trips

import app.illuc.backend.http.ConflictException
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.ValidatedBooking
import java.sql.Connection
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

internal object LegacyStopBookingDao {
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
        val bookingIds = bookings.map { it.id }
        val existingById = loadExistingBookings(conn, bookingIds)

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

        val otherStopCounts = countOtherStops(conn, existingById.keys, stopId)
        bookings.forEachIndexed { index, booking ->
            val existing = existingById[booking.id]
            if (existing == null) {
                insertBooking(conn, tripId, stopTitle, BookingCategory.fromStopCategory(stopCategory), booking, now)
            } else {
                val isShared = (otherStopCounts[booking.id] ?: 0) > 0
                val fieldsChanged = existing.provider != booking.provider ||
                    existing.referenceCode != booking.referenceCode ||
                    existing.url != booking.url ||
                    existing.notes != booking.notes
                if (fieldsChanged && isShared) {
                    throw ConflictException(
                        code = "shared_booking_conflict",
                        message = "Booking '${booking.id}' is linked to multiple stops and must be edited via the bookings endpoint.",
                    )
                }
                if (fieldsChanged) {
                    updateBooking(conn, tripId, booking, now)
                }
            }

            saveStopLink(conn, booking.id, stopId, index)
        }

        unlinkOmittedBookings(conn, tripId, stopId, bookingIds)
    }

    private data class ExistingBookingSummary(
        val tripId: UUID,
        val provider: String?,
        val referenceCode: String?,
        val url: String?,
        val notes: String?,
    )

    private fun loadExistingBookings(conn: Connection, bookingIds: List<UUID>): Map<UUID, ExistingBookingSummary> {
        if (bookingIds.isEmpty()) return emptyMap()
        val placeholders = bookingIds.joinToString(",") { "?" }
        return conn.prepareStatement(
            """
            SELECT id, trip_id, provider, reference_code, url, notes
            FROM trip_bookings
            WHERE id IN ($placeholders)
            """.trimIndent(),
        ).use { stmt ->
            bookingIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                buildMap {
                    while (rs.next()) {
                        val id = rs.getObject("id", UUID::class.java)
                        put(
                            id,
                            ExistingBookingSummary(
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

    private fun countOtherStops(conn: Connection, bookingIds: Set<UUID>, stopId: UUID): Map<UUID, Int> {
        if (bookingIds.isEmpty()) return emptyMap()
        val placeholders = bookingIds.joinToString(",") { "?" }
        return conn.prepareStatement(
            """
            SELECT booking_id, COUNT(*) AS other_count
            FROM trip_booking_stops
            WHERE booking_id IN ($placeholders) AND stop_id <> ?
            GROUP BY booking_id
            """.trimIndent(),
        ).use { stmt ->
            bookingIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.setObject(bookingIds.size + 1, stopId)
            stmt.executeQuery().use { rs ->
                buildMap {
                    while (rs.next()) {
                        put(rs.getObject("booking_id", UUID::class.java), rs.getInt("other_count"))
                    }
                }
            }
        }
    }

    private fun insertBooking(
        conn: Connection,
        tripId: UUID,
        stopTitle: String,
        category: BookingCategory,
        booking: ValidatedBooking,
        now: Instant,
    ) {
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
            stmt.setString(4, category.dbValue)
            stmt.setString(5, booking.provider)
            stmt.setString(6, booking.referenceCode)
            stmt.setString(7, booking.url)
            stmt.setString(8, booking.notes)
            stmt.setTimestamp(9, Timestamp.from(now))
            stmt.setTimestamp(10, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    private fun updateBooking(conn: Connection, tripId: UUID, booking: ValidatedBooking, now: Instant) {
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

    private fun saveStopLink(conn: Connection, bookingId: UUID, stopId: UUID, position: Int) {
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
            stmt.setObject(1, bookingId)
            stmt.setObject(2, stopId)
            stmt.setObject(3, bookingId)
            stmt.setInt(4, position)
            stmt.executeUpdate()
        }
    }

    private fun unlinkOmittedBookings(conn: Connection, tripId: UUID, stopId: UUID, bookingIds: List<UUID>) {
        // Unlink only coded bookings previously attached to this stop that were omitted from the legacy list.
        // Trip booking rows themselves are never deleted by legacy stop writes, and uncoded bookings remain linked.
        val exclusions = if (bookingIds.isEmpty()) {
            ""
        } else {
            val placeholders = bookingIds.joinToString(",") { "?" }
            "AND tbs.booking_id NOT IN ($placeholders)"
        }
        conn.prepareStatement(
            """
            DELETE FROM trip_booking_stops tbs
            USING trip_bookings tb
            WHERE tbs.booking_id = tb.id
              AND tbs.stop_id = ?
              AND tb.trip_id = ?
              AND tb.reference_code IS NOT NULL
              $exclusions
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, stopId)
            stmt.setObject(2, tripId)
            bookingIds.forEachIndexed { idx, id -> stmt.setObject(idx + 3, id) }
            stmt.executeUpdate()
        }
    }
}
