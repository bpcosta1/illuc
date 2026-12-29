package app.illuc.backend.trips

import app.illuc.backend.AppJson
import java.sql.Connection
import java.sql.Date
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal class TripDayDao(private val eventRepository: TripEventRepository) {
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
}
