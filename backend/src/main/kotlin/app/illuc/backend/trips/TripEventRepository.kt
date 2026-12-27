package app.illuc.backend.trips

import app.illuc.backend.AppJson
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.DayOrigin
import app.illuc.backend.itinerary.DayOriginMode
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.TransportMode
import app.illuc.backend.itinerary.TripStay
import app.illuc.backend.itinerary.TripTransport
import app.illuc.backend.itinerary.TripTransportSegment
import app.illuc.backend.itinerary.ValidatedDayOrigin
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.itinerary.ValidatedStayWrite
import app.illuc.backend.itinerary.ValidatedTransportSegmentWrite
import app.illuc.backend.itinerary.ValidatedTransportWrite
import app.illuc.backend.maps.LocationMetadata
import java.sql.Connection
import java.sql.Date
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Time
import java.sql.Timestamp
import java.sql.Types
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

data class StayRecord(
    val id: UUID,
    val tripId: UUID,
    val title: String,
    val checkInDate: LocalDate?,
    val checkInTime: LocalTime?,
    val checkOutDate: LocalDate?,
    val checkOutTime: LocalTime?,
    val timeZone: String?,
    val tentative: Boolean,
    val needsReview: Boolean,
    val location: ValidatedLocation?,
    val savedPlaceId: UUID?,
    val notes: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

class TripEventRepository {
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    // --- Stays ---

    fun findStay(conn: Connection, tripId: UUID, stayId: UUID): StayRecord? = conn.prepareStatement(
        """
            SELECT
                id, trip_id, title,
                check_in_date, check_in_time, check_out_date, check_out_time, time_zone,
                tentative, needs_review,
                location_name, location_address, location_latitude, location_longitude, location_metadata,
                saved_place_id, notes, created_at, updated_at
            FROM trip_stays
            WHERE trip_id = ? AND id = ?
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, stayId)
        stmt.executeQuery().use { rs -> if (!rs.next()) null else readStayRecord(rs) }
    }

    fun findExistingStayIds(conn: Connection, tripId: UUID, stayIds: Collection<UUID>): Set<UUID> {
        if (stayIds.isEmpty()) return emptySet()
        val unique = stayIds.distinct()
        val placeholders = unique.joinToString(",") { "?" }
        return conn.prepareStatement(
            "SELECT id FROM trip_stays WHERE trip_id = ? AND id IN ($placeholders)",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            unique.forEachIndexed { idx, id -> stmt.setObject(idx + 2, id) }
            stmt.executeQuery().use { rs ->
                buildSet {
                    while (rs.next()) add(rs.getObject("id", UUID::class.java))
                }
            }
        }
    }

    fun insertStay(
        conn: Connection,
        id: UUID,
        tripId: UUID,
        data: ValidatedStayWrite,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO trip_stays (
                id, trip_id, title,
                check_in_date, check_in_time, check_out_date, check_out_time, time_zone,
                tentative, needs_review,
                location_name, location_address, location_latitude, location_longitude, location_metadata,
                saved_place_id, notes, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setObject(2, tripId)
            stmt.setString(3, data.title)
            setNullableDate(stmt, 4, data.checkInDate)
            setNullableTime(stmt, 5, data.checkInTime)
            setNullableDate(stmt, 6, data.checkOutDate)
            setNullableTime(stmt, 7, data.checkOutTime)
            stmt.setString(8, data.timeZone)
            stmt.setBoolean(9, data.tentative)
            stmt.setBoolean(10, data.needsReview)
            stmt.setString(11, data.location?.name)
            stmt.setString(12, data.location?.address)
            setNullableDouble(stmt, 13, data.location?.latitude)
            setNullableDouble(stmt, 14, data.location?.longitude)
            stmt.setString(15, data.location?.metadata?.let(AppJson::encodeToString))
            setNullableUuid(stmt, 16, data.savedPlaceId)
            stmt.setString(17, data.notes)
            stmt.setTimestamp(18, Timestamp.from(now))
            stmt.setTimestamp(19, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    fun updateStay(
        conn: Connection,
        tripId: UUID,
        stayId: UUID,
        data: ValidatedStayWrite,
        now: Instant,
    ): Boolean = conn.prepareStatement(
        """
            UPDATE trip_stays
            SET title = ?,
                check_in_date = ?,
                check_in_time = ?,
                check_out_date = ?,
                check_out_time = ?,
                time_zone = ?,
                tentative = ?,
                needs_review = ?,
                location_name = ?,
                location_address = ?,
                location_latitude = ?,
                location_longitude = ?,
                location_metadata = ?::jsonb,
                saved_place_id = ?,
                notes = ?,
                updated_at = ?
            WHERE trip_id = ? AND id = ?
        """.trimIndent(),
    ).use { stmt ->
        stmt.setString(1, data.title)
        setNullableDate(stmt, 2, data.checkInDate)
        setNullableTime(stmt, 3, data.checkInTime)
        setNullableDate(stmt, 4, data.checkOutDate)
        setNullableTime(stmt, 5, data.checkOutTime)
        stmt.setString(6, data.timeZone)
        stmt.setBoolean(7, data.tentative)
        stmt.setBoolean(8, data.needsReview)
        stmt.setString(9, data.location?.name)
        stmt.setString(10, data.location?.address)
        setNullableDouble(stmt, 11, data.location?.latitude)
        setNullableDouble(stmt, 12, data.location?.longitude)
        stmt.setString(13, data.location?.metadata?.let(AppJson::encodeToString))
        setNullableUuid(stmt, 14, data.savedPlaceId)
        stmt.setString(15, data.notes)
        stmt.setTimestamp(16, Timestamp.from(now))
        stmt.setObject(17, tripId)
        stmt.setObject(18, stayId)
        stmt.executeUpdate() > 0
    }

    fun deleteStay(conn: Connection, tripId: UUID, stayId: UUID): Boolean = conn.prepareStatement(
        "DELETE FROM trip_stays WHERE trip_id = ? AND id = ?",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, stayId)
        stmt.executeUpdate() > 0
    }

    fun loadStaysForTrips(conn: Connection, tripIds: List<UUID>): Map<UUID, List<TripStay>> {
        if (tripIds.isEmpty()) return emptyMap()
        val placeholders = tripIds.joinToString(",") { "?" }
        return conn.prepareStatement(
            """
            SELECT
                id, trip_id, title,
                check_in_date, check_in_time, check_out_date, check_out_time, time_zone,
                tentative, needs_review,
                location_name, location_address, location_latitude, location_longitude, location_metadata,
                saved_place_id, notes, created_at, updated_at
            FROM trip_stays
            WHERE trip_id IN ($placeholders)
            ORDER BY check_in_date ASC NULLS LAST, check_out_date ASC NULLS LAST, created_at ASC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            tripIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                val byTrip = mutableMapOf<UUID, MutableList<TripStay>>()
                while (rs.next()) {
                    val rec = readStayRecord(rs)
                    byTrip.computeIfAbsent(rec.tripId) { mutableListOf() }.add(rec.toDto(timeFormatter))
                }
                byTrip
            }
        }
    }

    // --- Transports & Segments ---

    fun transportExists(conn: Connection, tripId: UUID, transportId: UUID): Boolean = conn.prepareStatement(
        "SELECT EXISTS (SELECT 1 FROM trip_transports WHERE trip_id = ? AND id = ?)",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, transportId)
        stmt.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
    }

    fun findExistingTransportIds(conn: Connection, tripId: UUID, transportIds: Collection<UUID>): Set<UUID> {
        if (transportIds.isEmpty()) return emptySet()
        val unique = transportIds.distinct()
        val placeholders = unique.joinToString(",") { "?" }
        return conn.prepareStatement(
            "SELECT id FROM trip_transports WHERE trip_id = ? AND id IN ($placeholders)",
        ).use { stmt ->
            stmt.setObject(1, tripId)
            unique.forEachIndexed { idx, id -> stmt.setObject(idx + 2, id) }
            stmt.executeQuery().use { rs ->
                buildSet {
                    while (rs.next()) add(rs.getObject("id", UUID::class.java))
                }
            }
        }
    }

    fun findTransportIdForSegment(conn: Connection, tripId: UUID, segmentId: UUID): UUID? = conn.prepareStatement(
        "SELECT transport_id FROM trip_transport_segments WHERE trip_id = ? AND id = ?",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, segmentId)
        stmt.executeQuery().use { rs -> if (!rs.next()) null else rs.getObject("transport_id", UUID::class.java) }
    }

    fun insertTransport(
        conn: Connection,
        id: UUID,
        tripId: UUID,
        data: ValidatedTransportWrite,
        now: Instant,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO trip_transports (
                id, trip_id, title, mode, custom_mode_label, show_on_itinerary, notes, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, id)
            stmt.setObject(2, tripId)
            stmt.setString(3, data.title)
            stmt.setString(4, data.mode.dbValue)
            stmt.setString(5, data.customModeLabel)
            stmt.setBoolean(6, data.showOnItinerary)
            stmt.setString(7, data.notes)
            stmt.setTimestamp(8, Timestamp.from(now))
            stmt.setTimestamp(9, Timestamp.from(now))
            stmt.executeUpdate()
        }
        replaceTransportSegments(conn, tripId, id, data.segments)
    }

    fun updateTransport(
        conn: Connection,
        tripId: UUID,
        transportId: UUID,
        data: ValidatedTransportWrite,
        now: Instant,
    ): Boolean {
        val updated = conn.prepareStatement(
            """
            UPDATE trip_transports
            SET title = ?,
                mode = ?,
                custom_mode_label = ?,
                show_on_itinerary = ?,
                notes = ?,
                updated_at = ?
            WHERE trip_id = ? AND id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, data.title)
            stmt.setString(2, data.mode.dbValue)
            stmt.setString(3, data.customModeLabel)
            stmt.setBoolean(4, data.showOnItinerary)
            stmt.setString(5, data.notes)
            stmt.setTimestamp(6, Timestamp.from(now))
            stmt.setObject(7, tripId)
            stmt.setObject(8, transportId)
            stmt.executeUpdate() > 0
        }
        if (!updated) return false
        replaceTransportSegments(conn, tripId, transportId, data.segments)
        return true
    }

    fun deleteTransport(conn: Connection, tripId: UUID, transportId: UUID): Boolean = conn.prepareStatement(
        "DELETE FROM trip_transports WHERE trip_id = ? AND id = ?",
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setObject(2, transportId)
        stmt.executeUpdate() > 0
    }

    private fun replaceTransportSegments(
        conn: Connection,
        tripId: UUID,
        transportId: UUID,
        segments: List<ValidatedTransportSegmentWrite>,
    ) {
        if (segments.isNotEmpty()) {
            val placeholders = segments.joinToString(",") { "?" }
            val conflicting = conn.prepareStatement(
                """
                SELECT id FROM trip_transport_segments
                WHERE id IN ($placeholders) AND (trip_id <> ? OR transport_id <> ?)
                """.trimIndent(),
            ).use { stmt ->
                segments.forEachIndexed { idx, seg -> stmt.setObject(idx + 1, seg.id) }
                stmt.setObject(segments.size + 1, tripId)
                stmt.setObject(segments.size + 2, transportId)
                stmt.executeQuery().use { rs ->
                    buildSet {
                        while (rs.next()) add(rs.getObject("id", UUID::class.java))
                    }
                }
            }
            if (conflicting.isNotEmpty()) {
                val errors = segments.mapIndexedNotNull { idx, seg ->
                    if (seg.id in conflicting) {
                        FieldError("segments[$idx].id", "Segment id '${seg.id}' belongs to another journey.")
                    } else {
                        null
                    }
                }
                throw ValidationException(errors)
            }
        }

        // Delete only removed segments so retained segments preserve ticket transport_segment_id links.
        if (segments.isEmpty()) {
            conn.prepareStatement(
                "DELETE FROM trip_transport_segments WHERE trip_id = ? AND transport_id = ?",
            ).use { stmt ->
                stmt.setObject(1, tripId)
                stmt.setObject(2, transportId)
                stmt.executeUpdate()
            }
            return
        }

        val keepPlaceholders = segments.joinToString(",") { "?" }
        conn.prepareStatement(
            """
            DELETE FROM trip_transport_segments
            WHERE trip_id = ? AND transport_id = ? AND id NOT IN ($keepPlaceholders)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, transportId)
            segments.forEachIndexed { idx, seg -> stmt.setObject(idx + 3, seg.id) }
            stmt.executeUpdate()
        }

        conn.prepareStatement(
            """
            INSERT INTO trip_transport_segments (
                id, trip_id, transport_id, position,
                mode, custom_mode_label, carrier, service_number,
                departure_date, departure_time, departure_time_zone,
                arrival_date, arrival_time, arrival_time_zone,
                departure_location_name, departure_location_address,
                departure_location_latitude, departure_location_longitude, departure_location_metadata,
                arrival_location_name, arrival_location_address,
                arrival_location_latitude, arrival_location_longitude, arrival_location_metadata,
                notes
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?::jsonb, ?)
            ON CONFLICT (id) DO UPDATE SET
                position = EXCLUDED.position,
                mode = EXCLUDED.mode,
                custom_mode_label = EXCLUDED.custom_mode_label,
                carrier = EXCLUDED.carrier,
                service_number = EXCLUDED.service_number,
                departure_date = EXCLUDED.departure_date,
                departure_time = EXCLUDED.departure_time,
                departure_time_zone = EXCLUDED.departure_time_zone,
                arrival_date = EXCLUDED.arrival_date,
                arrival_time = EXCLUDED.arrival_time,
                arrival_time_zone = EXCLUDED.arrival_time_zone,
                departure_location_name = EXCLUDED.departure_location_name,
                departure_location_address = EXCLUDED.departure_location_address,
                departure_location_latitude = EXCLUDED.departure_location_latitude,
                departure_location_longitude = EXCLUDED.departure_location_longitude,
                departure_location_metadata = EXCLUDED.departure_location_metadata,
                arrival_location_name = EXCLUDED.arrival_location_name,
                arrival_location_address = EXCLUDED.arrival_location_address,
                arrival_location_latitude = EXCLUDED.arrival_location_latitude,
                arrival_location_longitude = EXCLUDED.arrival_location_longitude,
                arrival_location_metadata = EXCLUDED.arrival_location_metadata,
                notes = EXCLUDED.notes
            """.trimIndent(),
        ).use { stmt ->
            segments.forEach { seg ->
                stmt.setObject(1, seg.id)
                stmt.setObject(2, tripId)
                stmt.setObject(3, transportId)
                stmt.setInt(4, seg.position)
                stmt.setString(5, seg.mode?.dbValue)
                stmt.setString(6, seg.customModeLabel)
                stmt.setString(7, seg.carrier)
                stmt.setString(8, seg.serviceNumber)
                setNullableDate(stmt, 9, seg.departureDate)
                setNullableTime(stmt, 10, seg.departureTime)
                stmt.setString(11, seg.departureTimeZone)
                setNullableDate(stmt, 12, seg.arrivalDate)
                setNullableTime(stmt, 13, seg.arrivalTime)
                stmt.setString(14, seg.arrivalTimeZone)
                stmt.setString(15, seg.departureLocation?.name)
                stmt.setString(16, seg.departureLocation?.address)
                setNullableDouble(stmt, 17, seg.departureLocation?.latitude)
                setNullableDouble(stmt, 18, seg.departureLocation?.longitude)
                stmt.setString(19, seg.departureLocation?.metadata?.let(AppJson::encodeToString))
                stmt.setString(20, seg.arrivalLocation?.name)
                stmt.setString(21, seg.arrivalLocation?.address)
                setNullableDouble(stmt, 22, seg.arrivalLocation?.latitude)
                setNullableDouble(stmt, 23, seg.arrivalLocation?.longitude)
                stmt.setString(24, seg.arrivalLocation?.metadata?.let(AppJson::encodeToString))
                stmt.setString(25, seg.notes)
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    fun loadTransportsForTrips(conn: Connection, tripIds: List<UUID>): Map<UUID, List<TripTransport>> {
        if (tripIds.isEmpty()) return emptyMap()
        val placeholders = tripIds.joinToString(",") { "?" }

        data class RawTransport(
            val id: UUID,
            val tripId: UUID,
            val title: String,
            val mode: TransportMode,
            val customModeLabel: String?,
            val showOnItinerary: Boolean,
            val notes: String?,
            val createdAt: Instant,
            val updatedAt: Instant,
        )

        val rawTransports = conn.prepareStatement(
            """
            SELECT id, trip_id, title, mode, custom_mode_label, show_on_itinerary, notes, created_at, updated_at
            FROM trip_transports
            WHERE trip_id IN ($placeholders)
            ORDER BY created_at ASC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            tripIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            RawTransport(
                                id = rs.getObject("id", UUID::class.java),
                                tripId = rs.getObject("trip_id", UUID::class.java),
                                title = rs.getString("title"),
                                mode = TransportMode.fromDbValue(rs.getString("mode")),
                                customModeLabel = rs.getString("custom_mode_label"),
                                showOnItinerary = rs.getBoolean("show_on_itinerary"),
                                notes = rs.getString("notes"),
                                createdAt = rs.getTimestamp("created_at").toInstant(),
                                updatedAt = rs.getTimestamp("updated_at").toInstant(),
                            ),
                        )
                    }
                }
            }
        }
        if (rawTransports.isEmpty()) return emptyMap()

        val transportIds = rawTransports.map { it.id }
        val segPlaceholders = transportIds.joinToString(",") { "?" }
        val segmentsByTransport = mutableMapOf<UUID, MutableList<TripTransportSegment>>()
        conn.prepareStatement(
            """
            SELECT
                id, transport_id, position, mode, custom_mode_label, carrier, service_number,
                departure_date, departure_time, departure_time_zone,
                arrival_date, arrival_time, arrival_time_zone,
                departure_location_name, departure_location_address,
                departure_location_latitude, departure_location_longitude, departure_location_metadata,
                arrival_location_name, arrival_location_address,
                arrival_location_latitude, arrival_location_longitude, arrival_location_metadata,
                notes
            FROM trip_transport_segments
            WHERE transport_id IN ($segPlaceholders)
            ORDER BY position ASC, id ASC
            """.trimIndent(),
        ).use { stmt ->
            transportIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val transportId = rs.getObject("transport_id", UUID::class.java)
                    val depName = rs.getString("departure_location_name")
                    val depLocation = if (depName != null) {
                        Location(
                            name = depName,
                            address = rs.getString("departure_location_address"),
                            latitude = getNullableDouble(rs, "departure_location_latitude"),
                            longitude = getNullableDouble(rs, "departure_location_longitude"),
                            metadata = rs.getString("departure_location_metadata")?.let {
                                AppJson.decodeFromString<LocationMetadata>(it)
                            },
                        )
                    } else {
                        null
                    }
                    val arrName = rs.getString("arrival_location_name")
                    val arrLocation = if (arrName != null) {
                        Location(
                            name = arrName,
                            address = rs.getString("arrival_location_address"),
                            latitude = getNullableDouble(rs, "arrival_location_latitude"),
                            longitude = getNullableDouble(rs, "arrival_location_longitude"),
                            metadata = rs.getString("arrival_location_metadata")?.let {
                                AppJson.decodeFromString<LocationMetadata>(it)
                            },
                        )
                    } else {
                        null
                    }
                    segmentsByTransport.computeIfAbsent(transportId) { mutableListOf() }.add(
                        TripTransportSegment(
                            id = rs.getObject("id", UUID::class.java).toString(),
                            position = rs.getInt("position"),
                            mode = rs.getString("mode")?.let(TransportMode::fromDbValue),
                            customModeLabel = rs.getString("custom_mode_label"),
                            carrier = rs.getString("carrier"),
                            serviceNumber = rs.getString("service_number"),
                            departureDate = rs.getDate("departure_date")?.toLocalDate()?.toString(),
                            departureTime = rs.getTime("departure_time")?.toLocalTime()?.format(timeFormatter),
                            departureTimeZone = rs.getString("departure_time_zone"),
                            arrivalDate = rs.getDate("arrival_date")?.toLocalDate()?.toString(),
                            arrivalTime = rs.getTime("arrival_time")?.toLocalTime()?.format(timeFormatter),
                            arrivalTimeZone = rs.getString("arrival_time_zone"),
                            departureLocation = depLocation,
                            arrivalLocation = arrLocation,
                            notes = rs.getString("notes"),
                        ),
                    )
                }
            }
        }

        val byTrip = mutableMapOf<UUID, MutableList<TripTransport>>()
        rawTransports.forEach { raw ->
            byTrip.computeIfAbsent(raw.tripId) { mutableListOf() }.add(
                TripTransport(
                    id = raw.id.toString(),
                    tripId = raw.tripId.toString(),
                    title = raw.title,
                    mode = raw.mode,
                    customModeLabel = raw.customModeLabel,
                    showOnItinerary = raw.showOnItinerary,
                    notes = raw.notes,
                    segments = segmentsByTransport[raw.id].orEmpty(),
                    createdAt = raw.createdAt.toString(),
                    updatedAt = raw.updatedAt.toString(),
                ),
            )
        }
        return byTrip
    }

    // --- Booking <-> Stay / Transport Links ---

    fun replaceBookingStayLinks(conn: Connection, bookingId: UUID, stayIds: List<UUID>) {
        val existingPositions = conn.prepareStatement(
            "SELECT stay_id, booking_position FROM trip_booking_stays WHERE booking_id = ?",
        ).use { stmt ->
            stmt.setObject(1, bookingId)
            stmt.executeQuery().use { rs ->
                buildMap {
                    while (rs.next()) put(rs.getObject("stay_id", UUID::class.java), rs.getInt("booking_position"))
                }
            }
        }
        conn.prepareStatement("DELETE FROM trip_booking_stays WHERE booking_id = ?").use { stmt ->
            stmt.setObject(1, bookingId)
            stmt.executeUpdate()
        }
        if (stayIds.isEmpty()) return
        conn.prepareStatement(
            """
            INSERT INTO trip_booking_stays (booking_id, stay_id, stay_position, booking_position)
            VALUES (?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stayIds.forEachIndexed { idx, stayId ->
                stmt.setObject(1, bookingId)
                stmt.setObject(2, stayId)
                stmt.setInt(3, idx)
                stmt.setInt(4, existingPositions[stayId] ?: 0)
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    fun replaceBookingTransportLinks(conn: Connection, bookingId: UUID, transportIds: List<UUID>) {
        val existingPositions = conn.prepareStatement(
            "SELECT transport_id, booking_position FROM trip_booking_transports WHERE booking_id = ?",
        ).use { stmt ->
            stmt.setObject(1, bookingId)
            stmt.executeQuery().use { rs ->
                buildMap {
                    while (rs.next()) put(rs.getObject("transport_id", UUID::class.java), rs.getInt("booking_position"))
                }
            }
        }
        conn.prepareStatement("DELETE FROM trip_booking_transports WHERE booking_id = ?").use { stmt ->
            stmt.setObject(1, bookingId)
            stmt.executeUpdate()
        }
        if (transportIds.isEmpty()) return
        conn.prepareStatement(
            """
            INSERT INTO trip_booking_transports (booking_id, transport_id, transport_position, booking_position)
            VALUES (?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            transportIds.forEachIndexed { idx, transportId ->
                stmt.setObject(1, bookingId)
                stmt.setObject(2, transportId)
                stmt.setInt(3, idx)
                stmt.setInt(4, existingPositions[transportId] ?: 0)
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    fun changeStayBookingLink(
        conn: Connection,
        tripId: UUID,
        stayId: UUID,
        bookingId: UUID,
        link: Boolean,
        limit: Int,
    ): Boolean {
        val bookingExists = conn.prepareStatement(
            "SELECT 1 FROM trip_bookings WHERE trip_id = ? AND id = ?",
        ).use {
            it.setObject(1, tripId)
            it.setObject(2, bookingId)
            it.executeQuery().use { rs -> rs.next() }
        }
        if (!bookingExists) return false
        if (!link) {
            conn.prepareStatement("DELETE FROM trip_booking_stays WHERE booking_id = ? AND stay_id = ?").use {
                it.setObject(1, bookingId)
                it.setObject(2, stayId)
                it.executeUpdate()
            }
            return true
        }
        return conn.prepareStatement(
            """
            INSERT INTO trip_booking_stays (booking_id, stay_id, stay_position, booking_position)
            SELECT ?, ?, COALESCE(MAX(stay_position) + 1, 0),
                (SELECT COALESCE(MAX(booking_position) + 1, 0) FROM trip_booking_stays WHERE stay_id = ?)
            FROM trip_booking_stays WHERE booking_id = ?
            HAVING count(*) < ? OR bool_or(stay_id = ?)
            ON CONFLICT DO NOTHING
            """.trimIndent(),
        ).use {
            it.setObject(1, bookingId)
            it.setObject(2, stayId)
            it.setObject(3, stayId)
            it.setObject(4, bookingId)
            it.setInt(5, limit)
            it.setObject(6, stayId)
            it.executeUpdate() == 1 || conn.prepareStatement(
                "SELECT 1 FROM trip_booking_stays WHERE booking_id = ? AND stay_id = ?",
            ).use { check ->
                check.setObject(1, bookingId)
                check.setObject(2, stayId)
                check.executeQuery().use { rs -> rs.next() }
            }
        }
    }

    fun changeTransportBookingLink(
        conn: Connection,
        tripId: UUID,
        transportId: UUID,
        bookingId: UUID,
        link: Boolean,
        limit: Int,
    ): Boolean {
        val bookingExists = conn.prepareStatement(
            "SELECT 1 FROM trip_bookings WHERE trip_id = ? AND id = ?",
        ).use {
            it.setObject(1, tripId)
            it.setObject(2, bookingId)
            it.executeQuery().use { rs -> rs.next() }
        }
        if (!bookingExists) return false
        if (!link) {
            conn.prepareStatement("DELETE FROM trip_booking_transports WHERE booking_id = ? AND transport_id = ?").use {
                it.setObject(1, bookingId)
                it.setObject(2, transportId)
                it.executeUpdate()
            }
            return true
        }
        return conn.prepareStatement(
            """
            INSERT INTO trip_booking_transports (booking_id, transport_id, transport_position, booking_position)
            SELECT ?, ?, COALESCE(MAX(transport_position) + 1, 0),
                (SELECT COALESCE(MAX(booking_position) + 1, 0) FROM trip_booking_transports WHERE transport_id = ?)
            FROM trip_booking_transports WHERE booking_id = ?
            HAVING count(*) < ? OR bool_or(transport_id = ?)
            ON CONFLICT DO NOTHING
            """.trimIndent(),
        ).use {
            it.setObject(1, bookingId)
            it.setObject(2, transportId)
            it.setObject(3, transportId)
            it.setObject(4, bookingId)
            it.setInt(5, limit)
            it.setObject(6, transportId)
            it.executeUpdate() == 1 || conn.prepareStatement(
                "SELECT 1 FROM trip_booking_transports WHERE booking_id = ? AND transport_id = ?",
            ).use { check ->
                check.setObject(1, bookingId)
                check.setObject(2, transportId)
                check.executeQuery().use { rs -> rs.next() }
            }
        }
    }

    fun loadBookingStayIds(conn: Connection, bookingIds: List<UUID>): Map<UUID, List<String>> {
        if (bookingIds.isEmpty()) return emptyMap()
        val placeholders = bookingIds.joinToString(",") { "?" }
        val result = mutableMapOf<UUID, MutableList<String>>()
        conn.prepareStatement(
            """
            SELECT booking_id, stay_id
            FROM trip_booking_stays
            WHERE booking_id IN ($placeholders)
            ORDER BY stay_position ASC, stay_id ASC
            """.trimIndent(),
        ).use { stmt ->
            bookingIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val bookingId = rs.getObject("booking_id", UUID::class.java)
                    val stayId = rs.getObject("stay_id", UUID::class.java).toString()
                    result.computeIfAbsent(bookingId) { mutableListOf() }.add(stayId)
                }
            }
        }
        return result
    }

    fun loadBookingTransportIds(conn: Connection, bookingIds: List<UUID>): Map<UUID, List<String>> {
        if (bookingIds.isEmpty()) return emptyMap()
        val placeholders = bookingIds.joinToString(",") { "?" }
        val result = mutableMapOf<UUID, MutableList<String>>()
        conn.prepareStatement(
            """
            SELECT booking_id, transport_id
            FROM trip_booking_transports
            WHERE booking_id IN ($placeholders)
            ORDER BY transport_position ASC, transport_id ASC
            """.trimIndent(),
        ).use { stmt ->
            bookingIds.forEachIndexed { idx, id -> stmt.setObject(idx + 1, id) }
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val bookingId = rs.getObject("booking_id", UUID::class.java)
                    val transportId = rs.getObject("transport_id", UUID::class.java).toString()
                    result.computeIfAbsent(bookingId) { mutableListOf() }.add(transportId)
                }
            }
        }
        return result
    }

    // --- Day origin helpers ---

    fun readDayOrigin(rs: ResultSet): DayOrigin? {
        val mode = DayOriginMode.fromDbValue(rs.getString("origin_mode")) ?: return null
        val stayId = rs.getObject("origin_stay_id", UUID::class.java)?.toString()
        val location = rs.getString("origin_location")?.let { AppJson.decodeFromString<Location>(it) }
        return DayOrigin(mode = mode, stayId = stayId, location = location)
    }

    fun findTripDay(conn: Connection, tripId: UUID, dayDate: LocalDate): TripDayRecord? = conn.prepareStatement(
        """
            SELECT trip_id, day_date, title, notes, origin_mode, origin_stay_id, origin_location
            FROM trip_days
            WHERE trip_id = ? AND day_date = ?
        """.trimIndent(),
    ).use { stmt ->
        stmt.setObject(1, tripId)
        stmt.setDate(2, Date.valueOf(dayDate))
        stmt.executeQuery().use { rs ->
            if (!rs.next()) {
                null
            } else {
                TripDayRecord(
                    tripId = rs.getObject("trip_id", UUID::class.java),
                    dayDate = rs.getDate("day_date").toLocalDate(),
                    title = rs.getString("title"),
                    notes = rs.getString("notes"),
                    origin = readDayOrigin(rs),
                )
            }
        }
    }

    fun upsertTripDayOrigin(
        conn: Connection,
        tripId: UUID,
        dayDate: LocalDate,
        title: String?,
        notes: String?,
        origin: ValidatedDayOrigin?,
        now: Instant,
    ) {
        if (title == null && notes == null && origin == null) {
            conn.prepareStatement("DELETE FROM trip_days WHERE trip_id = ? AND day_date = ?").use { stmt ->
                stmt.setObject(1, tripId)
                stmt.setDate(2, Date.valueOf(dayDate))
                stmt.executeUpdate()
            }
            return
        }
        conn.prepareStatement(
            """
            INSERT INTO trip_days (trip_id, day_date, title, notes, origin_mode, origin_stay_id, origin_location, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
            ON CONFLICT (trip_id, day_date)
            DO UPDATE SET
                title = EXCLUDED.title,
                notes = EXCLUDED.notes,
                origin_mode = EXCLUDED.origin_mode,
                origin_stay_id = EXCLUDED.origin_stay_id,
                origin_location = EXCLUDED.origin_location,
                updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setDate(2, Date.valueOf(dayDate))
            stmt.setString(3, title)
            stmt.setString(4, notes)
            stmt.setString(5, origin?.mode?.dbValue)
            setNullableUuid(stmt, 6, origin?.stayId)
            stmt.setString(7, origin?.location?.toDto()?.let(AppJson::encodeToString))
            stmt.setTimestamp(8, Timestamp.from(now))
            stmt.executeUpdate()
        }
    }

    private fun readStayRecord(rs: ResultSet): StayRecord {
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
        return StayRecord(
            id = rs.getObject("id", UUID::class.java),
            tripId = rs.getObject("trip_id", UUID::class.java),
            title = rs.getString("title"),
            checkInDate = rs.getDate("check_in_date")?.toLocalDate(),
            checkInTime = rs.getTime("check_in_time")?.toLocalTime(),
            checkOutDate = rs.getDate("check_out_date")?.toLocalDate(),
            checkOutTime = rs.getTime("check_out_time")?.toLocalTime(),
            timeZone = rs.getString("time_zone"),
            tentative = rs.getBoolean("tentative"),
            needsReview = rs.getBoolean("needs_review"),
            location = location,
            savedPlaceId = rs.getObject("saved_place_id", UUID::class.java),
            notes = rs.getString("notes"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
        )
    }

    private fun StayRecord.toDto(formatter: DateTimeFormatter): TripStay = TripStay(
        id = id.toString(),
        tripId = tripId.toString(),
        title = title,
        checkInDate = checkInDate?.toString(),
        checkInTime = checkInTime?.format(formatter),
        checkOutDate = checkOutDate?.toString(),
        checkOutTime = checkOutTime?.format(formatter),
        timeZone = timeZone,
        tentative = tentative,
        needsReview = needsReview,
        location = location?.toDto(),
        savedPlaceId = savedPlaceId?.toString(),
        notes = notes,
        createdAt = createdAt.toString(),
        updatedAt = updatedAt.toString(),
    )

    private fun setNullableDate(stmt: PreparedStatement, index: Int, value: LocalDate?) {
        if (value == null) stmt.setNull(index, Types.DATE) else stmt.setDate(index, Date.valueOf(value))
    }

    private fun setNullableTime(stmt: PreparedStatement, index: Int, value: LocalTime?) {
        if (value == null) stmt.setNull(index, Types.TIME) else stmt.setTime(index, Time.valueOf(value))
    }

    private fun setNullableDouble(stmt: PreparedStatement, index: Int, value: Double?) {
        if (value == null) stmt.setNull(index, Types.DOUBLE) else stmt.setDouble(index, value)
    }

    private fun setNullableUuid(stmt: PreparedStatement, index: Int, value: UUID?) {
        if (value == null) stmt.setNull(index, Types.OTHER) else stmt.setObject(index, value)
    }

    private fun getNullableDouble(rs: ResultSet, column: String): Double? {
        val raw = rs.getObject(column) ?: return null
        return (raw as Number).toDouble()
    }
}
