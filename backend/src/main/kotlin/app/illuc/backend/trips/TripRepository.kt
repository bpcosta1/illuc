package app.illuc.backend.trips

import app.illuc.backend.AppJson
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.StaleRevisionException
import app.illuc.backend.itinerary.BookingReference
import app.illuc.backend.itinerary.ItineraryDay
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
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
) {
    fun toDto(): Trip =
        Trip(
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
    val location: ValidatedLocation?,
    val arrivalLocation: ValidatedLocation?,
    val notes: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

class TripRepository {
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun listTripSummaries(conn: Connection): List<TripSummary> =
        conn.prepareStatement(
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
                COUNT(s.id) AS stop_count
            FROM trips t
            LEFT JOIN itinerary_stops s ON s.trip_id = t.id
            GROUP BY t.id
            ORDER BY COALESCE(t.start_date, DATE '9999-12-31') ASC, t.updated_at DESC, t.id ASC
            """.trimIndent(),
        ).use { stmt ->
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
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
                            ),
                        )
                    }
                }
            }
        }

    fun insertTrip(
        conn: Connection,
        id: UUID,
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
            INSERT INTO trips (id, title, description, start_date, end_date, home_time_zone, destination, revision, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, 1, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setString(2, title)
            stmt.setString(3, description)
            setNullableDate(stmt, 4, startDate)
            setNullableDate(stmt, 5, endDate)
            stmt.setString(6, homeTimeZone)
            stmt.setString(7, destination?.let(AppJson::encodeToString))
            stmt.setTimestamp(8, Timestamp.from(now))
            stmt.setTimestamp(9, Timestamp.from(now))
            stmt.executeUpdate()
        }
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
        )
    }

    fun findTrip(conn: Connection, tripId: UUID): TripRecord? =
        conn.prepareStatement(
            """
            SELECT id, title, description, start_date, end_date, home_time_zone, destination, revision, created_at, updated_at
            FROM trips
            WHERE id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) null else readTripRecord(rs)
            }
        }

    fun lockTripForUpdate(conn: Connection, tripId: UUID, expectedRevision: Long): TripRecord {
        val trip = conn.prepareStatement(
            """
            SELECT id, title, description, start_date, end_date, home_time_zone, destination, revision, created_at, updated_at
            FROM trips
            WHERE id = ?
            FOR UPDATE
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) null else readTripRecord(rs)
            }
        } ?: throw NotFoundException("Trip '$tripId' was not found.")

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

    fun findStop(conn: Connection, tripId: UUID, stopId: UUID): StopRecord? =
        conn.prepareStatement(
            """
            SELECT
                id, trip_id, day_date, position, category, title,
                start_date, start_time, start_time_zone,
                end_date, end_time, end_time_zone,
                location_name, location_address, location_latitude, location_longitude,
                arrival_location_name, arrival_location_address, arrival_location_latitude, arrival_location_longitude,
                notes, created_at, updated_at, location_metadata, arrival_location_metadata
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

    fun listStopIdsForDay(conn: Connection, tripId: UUID, dayDate: LocalDate): MutableList<UUID> =
        conn.prepareStatement(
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
        location: ValidatedLocation?,
        arrivalLocation: ValidatedLocation?,
        notes: String?,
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
                notes, created_at, updated_at, location_metadata, arrival_location_metadata
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb)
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
        location: ValidatedLocation?,
        arrivalLocation: ValidatedLocation?,
        notes: String?,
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
                arrival_location_metadata = ?::jsonb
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
            stmt.setObject(21, stopId)
            stmt.setObject(22, tripId)
            stmt.executeUpdate()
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
        conn.prepareStatement("DELETE FROM itinerary_stops WHERE trip_id = ? AND id = ?").use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, stopId)
            stmt.executeUpdate()
        }
    }

    fun replaceStopBookings(
        conn: Connection,
        stopId: UUID,
        bookings: List<ValidatedBooking>,
        now: Instant,
    ) {
        conn.prepareStatement("DELETE FROM stop_bookings WHERE stop_id = ?").use { stmt ->
            stmt.setObject(1, stopId)
            stmt.executeUpdate()
        }
        if (bookings.isEmpty()) return
        conn.prepareStatement(
            """
            INSERT INTO stop_bookings (id, stop_id, position, provider, reference_code, url, notes, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            bookings.forEachIndexed { index, booking ->
                stmt.setObject(1, booking.id)
                stmt.setObject(2, stopId)
                stmt.setInt(3, index)
                stmt.setString(4, booking.provider)
                stmt.setString(5, booking.referenceCode)
                stmt.setString(6, booking.url)
                stmt.setString(7, booking.notes)
                stmt.setTimestamp(8, Timestamp.from(now))
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    fun loadTripStops(conn: Connection, tripId: UUID): List<ItineraryStop> =
        loadStopsForTrips(conn, listOf(tripId))[tripId].orEmpty()

    fun loadTripSnapshot(conn: Connection, tripId: UUID, generatedAt: Instant): TripSnapshot {
        val trip = findTrip(conn, tripId) ?: throw NotFoundException("Trip '$tripId' was not found.")
        val stops = loadTripStops(conn, trip.id)
        val places = SavedMapRepository.places.loadByTrip(conn, listOf(tripId))[tripId].orEmpty()
        val routes = SavedMapRepository.routes.loadByTrip(conn, listOf(tripId))[tripId].orEmpty()
        return buildSnapshot(trip, stops, generatedAt, places, routes)
    }

    fun loadAllTripSnapshots(conn: Connection, generatedAt: Instant): AllTripsSnapshotResponse {
        val trips = conn.prepareStatement(
            """
            SELECT id, title, description, start_date, end_date, home_time_zone, destination, revision, created_at, updated_at
            FROM trips
            ORDER BY COALESCE(start_date, DATE '9999-12-31') ASC, updated_at DESC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(readTripRecord(rs))
                    }
                }
            }
        }

        val tripIds = trips.map { it.id }
        val stopsByTrip = loadStopsForTrips(conn, tripIds)
        val placesByTrip = SavedMapRepository.places.loadByTrip(conn, tripIds)
        val routesByTrip = SavedMapRepository.routes.loadByTrip(conn, tripIds)
        return AllTripsSnapshotResponse(
            snapshotVersion = 1,
            generatedAt = generatedAt.toString(),
            trips = trips.map { trip ->
                buildSnapshot(
                    trip,
                    stopsByTrip[trip.id].orEmpty(),
                    generatedAt,
                    placesByTrip[trip.id].orEmpty(),
                    routesByTrip[trip.id].orEmpty(),
                )
            },
        )
    }

    private fun buildSnapshot(
        trip: TripRecord,
        stops: List<ItineraryStop>,
        generatedAt: Instant,
        places: List<SavedPlace>,
        routes: List<SavedRoute>,
    ): TripSnapshot {
        val days = stops
            .groupBy { it.dayDate }
            .entries
            .sortedBy { it.key }
            .map { (dayDate, dayStops) ->
                ItineraryDay(
                    date = dayDate,
                    stops = dayStops.sortedBy { it.position },
                )
            }

        return TripSnapshot(
            trip = trip.toDto(),
            days = days,
            snapshotVersion = 1,
            generatedAt = generatedAt.toString(),
            savedPlaces = places,
            savedRoutes = routes,
        )
    }

    private fun loadStopsForTrips(conn: Connection, tripIds: List<UUID>): Map<UUID, List<ItineraryStop>> {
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
                notes, created_at, updated_at, location_metadata, arrival_location_metadata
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

        val stopIds = stopRecords.map { it.id }
        val bookingPlaceholders = stopIds.joinToString(",") { "?" }
        val bookingsByStop = mutableMapOf<UUID, MutableList<BookingReference>>()

        conn.prepareStatement(
            """
            SELECT id, stop_id, provider, reference_code, url, notes
            FROM stop_bookings
            WHERE stop_id IN ($bookingPlaceholders)
            ORDER BY position ASC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            stopIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val stopId = rs.getObject("stop_id", UUID::class.java)
                    val booking = BookingReference(
                        id = rs.getObject("id", UUID::class.java).toString(),
                        provider = rs.getString("provider"),
                        referenceCode = rs.getString("reference_code"),
                        url = rs.getString("url"),
                        notes = rs.getString("notes"),
                    )
                    bookingsByStop.computeIfAbsent(stopId) { mutableListOf() }.add(booking)
                }
            }
        }

        return stopRecords
            .map { record ->
                ItineraryStop(
                    id = record.id.toString(),
                    tripId = record.tripId.toString(),
                    dayDate = record.dayDate.toString(),
                    position = record.position,
                    category = record.category,
                    title = record.title,
                    start = record.start?.let {
                        LocalMoment(
                            date = it.date.toString(),
                            time = it.time.format(timeFormatter),
                            timeZone = it.timeZone,
                        )
                    },
                    end = record.end?.let {
                        LocalMoment(
                            date = it.date.toString(),
                            time = it.time.format(timeFormatter),
                            timeZone = it.timeZone,
                        )
                    },
                    location = record.location?.toDto(),
                    arrivalLocation = record.arrivalLocation?.toDto(),
                    notes = record.notes,
                    bookings = bookingsByStop[record.id].orEmpty(),
                    createdAt = record.createdAt.toString(),
                    updatedAt = record.updatedAt.toString(),
                )
            }
            .groupBy { UUID.fromString(it.tripId) }
    }

    private fun readTripRecord(rs: ResultSet): TripRecord =
        TripRecord(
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
        )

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
            location = location,
            arrivalLocation = arrivalLocation,
            notes = rs.getString("notes"),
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

    private fun getNullableDouble(rs: ResultSet, column: String): Double? {
        val raw = rs.getObject(column) ?: return null
        return (raw as Number).toDouble()
    }
}
