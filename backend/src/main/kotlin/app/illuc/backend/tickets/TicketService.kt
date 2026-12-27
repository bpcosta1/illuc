package app.illuc.backend.tickets

import app.illuc.backend.auth.TripRole
import app.illuc.backend.db.Database
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.trips.TripRepository
import app.illuc.backend.trips.TripSnapshot
import java.sql.Connection
import java.sql.ResultSet
import java.time.Clock
import java.util.UUID

internal class TicketService(private val database: Database, private val clock: Clock) {
    private val trips = TripRepository()

    // Check access before buffering any document. The write checks it again under the trip lock.
    fun requireEditor(tripId: UUID, userId: UUID) {
        database.inTransaction(readOnly = true) { conn ->
            trips.requireTripAccess(conn, tripId, userId, minRole = TripRole.EDITOR)
        }
    }

    fun list(tripId: UUID, userId: UUID): TicketListResponse = database.inTransaction(readOnly = true) { conn ->
        trips.requireTripAccess(conn, tripId, userId)
        conn.prepareStatement(
            """
            SELECT id, booking_id, label, uploader_id, holder_ids, recipient_ids, url, media_type, octet_length(content) AS size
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
                                    rs.getString("id"), rs.getString("booking_id"), rs.getString("label"),
                                    rs.getString("uploader_id"), rs.ids("holder_ids"), rs.ids("recipient_ids"),
                                    rs.getString("url"), rs.getString("media_type"), rs.getObject("size") as Int?,
                                ),
                            )
                        }
                    },
                )
            }
        }
    }

    private fun ResultSet.ids(name: String): List<String> = (getArray(name).array as Array<*>).map { it.toString() }

    fun download(tripId: UUID, userId: UUID, id: UUID): TicketSource = database.inTransaction(readOnly = true) { conn ->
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

    fun write(tripId: UUID, userId: UUID, target: UUID, request: WriteTicketRequest, replacing: Boolean): TripSnapshot {
        val source = request.validate(replacing)
        return database.inTransaction { conn ->
            val trip = trips.lockTripForUpdate(conn, tripId, userId, request.expectedRevision)
            val members = trips.listTripMembers(conn, trip).map { it.user.id }.toSet()
            fun memberIds(ids: List<String>, field: String): java.sql.Array {
                if (ids.size > members.size || ids.toSet().size != ids.size || !members.containsAll(ids)) {
                    invalidTicket(field, "Choose distinct members of this trip.")
                }
                return conn.createArrayOf("uuid", ids.map(UUID::fromString).toTypedArray())
            }
            // Rotate the ID even for a permissions change so an offline client can discard old copies.
            val sql = if (replacing) {
                val assignment = if (source == null) "" else ", url = ?, media_type = ?, content = ?"
                """
                UPDATE tickets SET id = ?, label = ?, holder_ids = ?, recipient_ids = ? $assignment
                WHERE trip_id = ? AND id = ? AND uploader_id = ?
                """
            } else {
                """
                INSERT INTO tickets(id, label, holder_ids, recipient_ids, url, media_type, content, uploader_id, trip_id, booking_id)
                SELECT ?, ?, ?, ?, ?, ?, ?, ?, trip_id, id FROM trip_bookings WHERE trip_id = ? AND id = ?
                """
            }
            conn.prepareStatement(sql).use { stmt ->
                stmt.setObject(1, UUID.randomUUID())
                stmt.setString(2, request.label.trim())
                stmt.setArray(3, memberIds(request.holderIds, "holderIds"))
                stmt.setArray(4, memberIds(request.recipientIds, "recipientIds"))
                var index = 5
                if (source != null) {
                    stmt.setString(index++, source.url)
                    stmt.setString(index++, source.mediaType)
                    stmt.setBytes(index++, source.content)
                }
                if (!replacing) stmt.setObject(index++, userId)
                stmt.setObject(index++, tripId)
                stmt.setObject(index++, target)
                if (replacing) stmt.setObject(index, userId)
                if (stmt.executeUpdate() == 0) throw NotFoundException()
            }
            updated(conn, tripId, userId)
        }
    }

    fun delete(tripId: UUID, userId: UUID, id: UUID, revision: Long): TripSnapshot = database.inTransaction { conn ->
        trips.lockTripForUpdate(conn, tripId, userId, revision)
        conn.prepareStatement("DELETE FROM tickets WHERE trip_id = ? AND id = ? AND uploader_id = ?").use { stmt ->
            stmt.setObject(1, tripId)
            stmt.setObject(2, id)
            stmt.setObject(3, userId)
            if (stmt.executeUpdate() == 0) throw NotFoundException()
        }
        updated(conn, tripId, userId)
    }

    private fun updated(conn: Connection, tripId: UUID, userId: UUID): TripSnapshot {
        val now = clock.instant()
        trips.bumpTripRevision(conn, tripId, now)
        return trips.loadTripSnapshot(conn, tripId, userId, now)
    }
}
