package app.illuc.backend.trips

import app.illuc.backend.AppJson
import app.illuc.backend.itinerary.BookingReference
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.PlannerProgress
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.maps.LocationMetadata
import java.sql.Connection
import java.sql.Date
import java.sql.ResultSet
import java.time.LocalDate
import java.util.UUID

internal object TripStopQueries {
    private val stopColumns = """
        id, trip_id, day_date, position, category, title,
        start_date, start_time, start_time_zone,
        end_date, end_time, end_time_zone,
        location_name, location_address, location_latitude, location_longitude,
        arrival_location_name, arrival_location_address, arrival_location_latitude, arrival_location_longitude,
        notes, created_at, updated_at, location_metadata, arrival_location_metadata, saved_place_id, duration_minutes, progress, departure_time
    """.trimIndent()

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

    fun findStop(conn: Connection, tripId: UUID, stopId: UUID): StopRecord? = conn.prepareStatement(
        """
            SELECT $stopColumns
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

    fun listStopRecordsForTrip(conn: Connection, tripId: UUID): List<StopRecord> = listStopRecordsForTrips(conn, listOf(tripId))

    fun listStopRecordsForDay(conn: Connection, tripId: UUID, dayDate: LocalDate): List<StopRecord> = conn.prepareStatement(
        """
            SELECT $stopColumns
            FROM itinerary_stops
            WHERE trip_id = ? AND day_date = ?
            ORDER BY position ASC, id ASC
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setDate(2, Date.valueOf(dayDate))
        stmt.executeQuery().use(::readStopRecords)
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

    fun loadStopsForTrips(
        conn: Connection,
        tripIds: List<UUID>,
        bookingsByStop: Map<UUID, List<BookingReference>>,
    ): Map<UUID, List<ItineraryStop>> = listStopRecordsForTrips(conn, tripIds)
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
                progress = record.progress,
                departureTime = record.departureTime,
            )
        }
        .groupBy { UUID.fromString(it.tripId) }

    private fun listStopRecordsForTrips(conn: Connection, tripIds: List<UUID>): List<StopRecord> {
        if (tripIds.isEmpty()) return emptyList()
        val placeholders = tripIds.joinToString(",") { "?" }

        return conn.prepareStatement(
            """
            SELECT $stopColumns
            FROM itinerary_stops
            WHERE trip_id IN ($placeholders)
            ORDER BY day_date ASC, position ASC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            tripIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use(::readStopRecords)
        }
    }

    private fun readStopRecords(rs: ResultSet): List<StopRecord> = buildList {
        while (rs.next()) {
            add(readStopRecord(rs))
        }
    }

    private fun readStopRecord(rs: ResultSet): StopRecord {
        val start = readMoment(rs, "start")
        val end = readMoment(rs, "end")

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
            location = readStopLocation(rs, "location"),
            arrivalLocation = readStopLocation(rs, "arrival_location"),
            notes = rs.getString("notes"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
            savedPlaceId = rs.getObject("saved_place_id", UUID::class.java),
            progress = PlannerProgress.valueOf(rs.getString("progress").uppercase()),
            departureTime = rs.getTime("departure_time")?.toLocalTime()?.toString(),
        )
    }

    private fun readStopLocation(rs: ResultSet, prefix: String): ValidatedLocation? {
        val name = rs.getString("${prefix}_name") ?: return null
        return ValidatedLocation(
            name = name,
            address = rs.getString("${prefix}_address"),
            latitude = getNullableDouble(rs, "${prefix}_latitude"),
            longitude = getNullableDouble(rs, "${prefix}_longitude"),
            metadata = rs.getString("${prefix}_metadata")?.let { AppJson.decodeFromString<LocationMetadata>(it) },
        )
    }
}
