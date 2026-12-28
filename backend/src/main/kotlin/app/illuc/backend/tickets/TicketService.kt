package app.illuc.backend.tickets

import app.illuc.backend.auth.TripRole
import app.illuc.backend.db.Database
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import app.illuc.backend.trips.TripEventRepository
import app.illuc.backend.trips.TripRepository
import app.illuc.backend.trips.TripSnapshot
import java.sql.Connection
import java.sql.ResultSet
import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

internal class TicketService(private val database: Database, private val clock: Clock) {
    private val trips = TripRepository()
    private val events = TripEventRepository()

    // Check access before buffering any document. The write checks it again under the trip lock.
    fun requireEditor(tripId: UUID, userId: UUID) {
        database.inTransaction(readOnly = true) { conn ->
            trips.requireTripAccess(conn, tripId, userId, minRole = TripRole.EDITOR)
        }
    }

    fun list(tripId: UUID, userId: UUID): TicketListResponse = database.inTransaction(isolation = Connection.TRANSACTION_REPEATABLE_READ, readOnly = true) { conn ->
        trips.requireTripAccess(conn, tripId, userId)
        conn.prepareStatement(
            """
            SELECT id, booking_id, label, uploader_id, holder_ids, recipient_ids, url, media_type, octet_length(content) AS size,
                   stop_id, stay_id, transport_id, transport_segment_id, valid_from, valid_until
            FROM tickets WHERE trip_id = ? AND (uploader_id = ? OR ? = ANY(recipient_ids))
            ORDER BY created_at, id
            """,
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, userId)
            stmt.setObject(3, userId)
            stmt.executeQuery().use { rs ->
                TicketListResponse(
                    buildList {
                        while (rs.next()) {
                            add(
                                Ticket(
                                    id = rs.getString("id"),
                                    bookingId = rs.getString("booking_id"),
                                    label = rs.getString("label"),
                                    uploaderId = rs.getString("uploader_id"),
                                    holderIds = rs.ids("holder_ids"),
                                    recipientIds = rs.ids("recipient_ids"),
                                    url = rs.getString("url"),
                                    mediaType = rs.getString("media_type"),
                                    sizeBytes = rs.getObject("size") as Int?,
                                    stopId = rs.getString("stop_id"),
                                    stayId = rs.getString("stay_id"),
                                    transportId = rs.getString("transport_id"),
                                    transportSegmentId = rs.getString("transport_segment_id"),
                                    validFrom = rs.getObject("valid_from", OffsetDateTime::class.java)?.toInstant()?.toString(),
                                    validUntil = rs.getObject("valid_until", OffsetDateTime::class.java)?.toInstant()?.toString(),
                                ),
                            )
                        }
                    },
                )
            }
        }
    }

    private fun ResultSet.ids(name: String): List<String> = (getArray(name).array as Array<*>).map { it.toString() }

    fun download(tripId: UUID, userId: UUID, id: UUID): TicketSource = database.inTransaction(isolation = Connection.TRANSACTION_REPEATABLE_READ, readOnly = true) { conn ->
        trips.requireTripAccess(conn, tripId, userId)
        conn.prepareStatement(
            """
            SELECT media_type, content FROM tickets WHERE trip_id = ? AND id = ? AND content IS NOT NULL
            AND (uploader_id = ? OR ? = ANY(recipient_ids))
            """,
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, id)
            stmt.setObject(3, userId)
            stmt.setObject(4, userId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) throw NotFoundException()
                TicketSource(null, rs.getString("media_type"), rs.getBytes("content"))
            }
        }
    }

    fun write(tripId: UUID, userId: UUID, target: UUID?, request: WriteTicketRequest, replacing: Boolean): TripSnapshot {
        val source = request.validate(replacing)
        return database.inTransaction { conn ->
            val trip = trips.lockTripForUpdate(conn, tripId, userId, request.expectedRevision)
            val members = trips.listTripMembers(conn, trip).map { it.user.id }.toSet()
            data class ExistingTicket(
                val bookingId: UUID,
                val stopId: String?,
                val stayId: String?,
                val transportId: String?,
                val transportSegmentId: String?,
                val holderIds: List<String>,
            )
            val oldTicket = if (replacing) {
                conn.prepareStatement(
                    "SELECT booking_id, stop_id, stay_id, transport_id, transport_segment_id, holder_ids FROM tickets WHERE trip_id = ? AND id = ? AND uploader_id = ?",
                ).use { stmt ->
                    stmt.setObject(1, tripId)
                    stmt.setObject(2, target)
                    stmt.setObject(3, userId)
                    stmt.executeQuery().use { rs ->
                        if (!rs.next()) throw NotFoundException()
                        ExistingTicket(
                            bookingId = rs.getObject("booking_id", UUID::class.java),
                            stopId = rs.getString("stop_id"),
                            stayId = rs.getString("stay_id"),
                            transportId = rs.getString("transport_id"),
                            transportSegmentId = rs.getString("transport_segment_id"),
                            holderIds = rs.ids("holder_ids"),
                        )
                    }
                }
            } else {
                null
            }
            val newBooking = request.newBooking
            if ((target == null) != (newBooking != null)) invalidTicket("newBooking", "Choose an existing booking or supply a new booking.")
            val errors = mutableListOf<FieldError>()
            val stopId = request.relevance?.stopId?.let { Validation.parseUuidList(listOf(it), "stopId", 1, errors).singleOrNull() }
            val stayId = request.relevance?.stayId?.let { Validation.parseUuidList(listOf(it), "stayId", 1, errors).singleOrNull() }
            var transportId = request.relevance?.transportId?.let { Validation.parseUuidList(listOf(it), "transportId", 1, errors).singleOrNull() }
            val transportSegmentId = request.relevance?.transportSegmentId?.let {
                Validation.parseUuidList(listOf(it), "transportSegmentId", 1, errors).singleOrNull()
            }
            if (listOf(stopId != null, stayId != null, transportId != null || transportSegmentId != null).count { it } > 1) {
                errors.add(FieldError("relevance", "Choose a single event for the ticket."))
            }
            val preserveNewLink = request.relevance?.replaceEventLink != true &&
                stopId == null && stayId == null && transportId == null && transportSegmentId == null
            val bookingId = if (newBooking != null) {
                val title = Validation.validateRequiredText(newBooking.title, "newBooking.title", 200, errors)
                val stops = Validation.parseUuidList(newBooking.stopIds, "newBooking.stopIds", 200, errors)
                val stays = Validation.parseUuidList(newBooking.stayIds, "newBooking.stayIds", 200, errors)
                val transports = Validation.parseUuidList(newBooking.transportIds, "newBooking.transportIds", 200, errors)
                if (errors.isNotEmpty()) throw ValidationException(errors)
                if (!trips.findExistingStopIds(conn, tripId, stops).containsAll(stops)) {
                    invalidTicket("newBooking.stopIds", "Choose stops in this trip.")
                }
                if (!events.findExistingStayIds(conn, tripId, stays).containsAll(stays)) {
                    invalidTicket("newBooking.stayIds", "Choose stays in this trip.")
                }
                if (!events.findExistingTransportIds(conn, tripId, transports).containsAll(transports)) {
                    invalidTicket("newBooking.transportIds", "Choose transportation in this trip.")
                }
                UUID.randomUUID().also { id ->
                    trips.insertBooking(
                        conn = conn,
                        id = id,
                        tripId = tripId,
                        title = title,
                        category = newBooking.category,
                        stopIds = stops,
                        provider = null,
                        referenceCode = null,
                        url = null,
                        notes = null,
                        start = null,
                        end = null,
                        now = clock.instant(),
                        stayIds = stays,
                        transportIds = transports,
                    )
                }
            } else {
                oldTicket?.bookingId ?: requireNotNull(target)
            }
            if (errors.isNotEmpty()) throw ValidationException(errors)
            if (trips.findBooking(conn, tripId, bookingId) == null) throw NotFoundException()
            if (transportSegmentId != null) {
                val ownerTransport = events.findTransportIdForSegment(conn, tripId, transportSegmentId)
                    ?: invalidTicket("transportSegmentId", "Choose a transportation segment in this trip.")
                if (transportId != null && transportId != ownerTransport) {
                    invalidTicket("transportSegmentId", "Segment does not belong to the selected transportation.")
                }
                transportId = ownerTransport
            }
            if (stopId != null && stopId.toString() != oldTicket?.stopId) {
                if (!trips.findExistingStopIds(conn, tripId, listOf(stopId)).contains(stopId) ||
                    !trips.changeBookingLink(conn, tripId, stopId, bookingId, link = true, limit = 200)
                ) {
                    invalidTicket("stopId", "Choose a stop in this trip. A booking can link to at most 200 stops.")
                }
            }
            if (stayId != null && stayId.toString() != oldTicket?.stayId) {
                if (!events.findExistingStayIds(conn, tripId, listOf(stayId)).contains(stayId) ||
                    !events.changeStayBookingLink(conn, tripId, stayId, bookingId, link = true, limit = 200)
                ) {
                    invalidTicket("stayId", "Choose a stay in this trip. A booking can link to at most 200 stays.")
                }
            }
            if (transportId != null && transportId.toString() != oldTicket?.transportId) {
                if (!events.findExistingTransportIds(conn, tripId, listOf(transportId)).contains(transportId) ||
                    !events.changeTransportBookingLink(conn, tripId, transportId, bookingId, link = true, limit = 200)
                ) {
                    invalidTicket("transportId", "Choose transportation in this trip. A booking can link to at most 200 journeys.")
                }
            }
            fun memberIds(ids: List<String>, allowed: Set<String>, field: String): java.sql.Array {
                if (ids.size > allowed.size || ids.toSet().size != ids.size || !allowed.containsAll(ids)) {
                    invalidTicket(field, "Choose distinct members of this trip.")
                }
                return conn.createArrayOf("uuid", ids.map(UUID::fromString).toTypedArray())
            }
            // Rotate the ID even for a permissions change so an offline client can discard old copies.
            val sql = if (replacing) {
                val assignment = if (source == null) "" else ", url = ?, media_type = ?, content = ?"
                val relevance = if (request.relevance == null) {
                    ""
                } else {
                    ", stop_id = ?, stay_id = ?, transport_id = ?, transport_segment_id = ?, valid_from = ?, valid_until = ?"
                }
                """
                UPDATE tickets SET id = ?, label = ?, holder_ids = ?, recipient_ids = ? $relevance $assignment
                WHERE trip_id = ? AND id = ? AND uploader_id = ?
                """
            } else {
                """
                INSERT INTO tickets(
                    id, label, holder_ids, recipient_ids,
                    stop_id, stay_id, transport_id, transport_segment_id,
                    valid_from, valid_until, url, media_type, content, uploader_id, trip_id, booking_id
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """
            }
            conn.prepareStatement(sql).use { stmt ->
                stmt.setObject(1, UUID.randomUUID())
                stmt.setString(2, request.label.trim())
                stmt.setArray(3, memberIds(request.holderIds, members + oldTicket?.holderIds.orEmpty(), "holderIds"))
                stmt.setArray(4, memberIds(request.recipientIds, members, "recipientIds"))
                var index = 5
                if (!replacing || request.relevance != null) {
                    stmt.setObject(index++, stopId)
                    stmt.setObject(index++, if (preserveNewLink) oldTicket?.stayId?.let(UUID::fromString) else stayId)
                    stmt.setObject(index++, if (preserveNewLink) oldTicket?.transportId?.let(UUID::fromString) else transportId)
                    stmt.setObject(
                        index++,
                        if (preserveNewLink) oldTicket?.transportSegmentId?.let(UUID::fromString) else transportSegmentId,
                    )
                    stmt.setObject(index++, ticketInstant(request.relevance?.validFrom, "validFrom")?.atOffset(ZoneOffset.UTC))
                    stmt.setObject(index++, ticketInstant(request.relevance?.validUntil, "validUntil")?.atOffset(ZoneOffset.UTC))
                }
                if (source != null) {
                    stmt.setString(index++, source.url)
                    stmt.setString(index++, source.mediaType)
                    stmt.setBytes(index++, source.content)
                }
                if (!replacing) stmt.setObject(index++, userId)
                stmt.setObject(index++, tripId)
                stmt.setObject(index++, if (replacing) target else bookingId)
                if (replacing) stmt.setObject(index, userId)
                if (stmt.executeUpdate() == 0) throw NotFoundException()
            }
            updated(conn, tripId, userId)
        }
    }

    fun delete(tripId: UUID, userId: UUID, id: UUID, revision: Long): TripSnapshot = database.inTransaction { conn ->
        trips.lockTripForUpdate(conn, tripId, userId, revision, minRole = TripRole.VIEWER)
        conn.prepareStatement("DELETE FROM tickets WHERE trip_id = ? AND id = ? AND uploader_id = ?").use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, id)
            stmt.setObject(3, userId)
            if (stmt.executeUpdate() == 0) throw NotFoundException()
        }
        updated(conn, tripId, userId)
    }

    fun archiveUnavailable(tripId: UUID, userId: UUID, bookingId: UUID, revision: Long): TripSnapshot = database.inTransaction { conn ->
        val trip = trips.lockTripForUpdate(conn, tripId, userId, revision, minRole = TripRole.OWNER)
        if (trips.findBooking(conn, tripId, bookingId) == null) throw NotFoundException()
        val deleted = conn.prepareStatement(
            """
                DELETE FROM tickets AS t
                WHERE trip_id = ? AND booking_id = ? AND uploader_id <> ?
                AND NOT EXISTS (
                    SELECT 1 FROM trip_members AS m
                    WHERE m.trip_id = t.trip_id AND m.user_id = t.uploader_id AND m.role = 'editor'
                )
                """,
        ).use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, bookingId)
            stmt.setObject(3, trip.ownerId)
            stmt.executeUpdate()
        }
        if (deleted > 0) {
            updated(conn, tripId, userId)
        } else {
            trips.loadTripSnapshot(conn, tripId, userId, clock.instant())
        }
    }

    private fun updated(conn: Connection, tripId: UUID, userId: UUID): TripSnapshot {
        val now = clock.instant()
        trips.bumpTripRevision(conn, tripId, now)
        return trips.loadTripSnapshot(conn, tripId, userId, now)
    }
}
