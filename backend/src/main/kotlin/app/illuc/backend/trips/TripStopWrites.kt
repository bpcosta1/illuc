package app.illuc.backend.trips

import app.illuc.backend.AppJson
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.itinerary.ValidatedMoment
import java.sql.Connection
import java.sql.Date
import java.sql.PreparedStatement
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal class TripStopWrites(private val travelPreferences: TravelPreferenceRepository) {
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
            setMoment(stmt, 7, start)
            setMoment(stmt, 10, end)
            setLocation(stmt, 13, location)
            setLocation(stmt, 17, arrivalLocation)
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
            setMoment(stmt, 3, start)
            setMoment(stmt, 6, end)
            setLocation(stmt, 9, location)
            setLocation(stmt, 13, arrivalLocation)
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

    fun clearDelay(conn: Connection, tripId: UUID, stopId: UUID) {
        conn.prepareStatement(
            "UPDATE itinerary_stops SET progress = 'planned', departure_time = NULL WHERE trip_id = ? AND id = ? AND progress = 'delayed'",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, stopId)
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
            setMoment(stmt, 1, start)
            setMoment(stmt, 4, end)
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
                setMoment(stmt, 3, item.start)
                setMoment(stmt, 6, item.end)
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

    private fun setLocation(stmt: PreparedStatement, index: Int, location: ValidatedLocation?) {
        stmt.setString(index, location?.name)
        stmt.setString(index + 1, location?.address)
        setNullableDouble(stmt, index + 2, location?.latitude)
        setNullableDouble(stmt, index + 3, location?.longitude)
    }
}
