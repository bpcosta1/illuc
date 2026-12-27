package app.illuc.backend.tickets

import app.illuc.backend.AppJson
import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import app.illuc.backend.http.ForbiddenException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.StaleRevisionException
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.BookingCategory
import org.junit.jupiter.api.Test
import org.testcontainers.postgresql.PostgreSQLContainer
import java.nio.file.Path
import java.time.Clock
import java.util.Base64
import java.util.UUID
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TicketAccessTest {
    @Test
    fun `ticket grants are independent of trip roles and holder labels and disappear on removal`() {
        PostgreSQLContainer("postgres:17-alpine").use { postgres ->
            postgres.start()
            val config = AppConfig(
                host = "127.0.0.1", port = 8080, jdbcDatabaseUrl = postgres.jdbcUrl,
                dbUser = postgres.username, dbPassword = postgres.password, dbMaxPoolSize = 3,
                sessionTtlDays = 30, webDir = Path.of("."), trustForwardedHeaders = false,
            )
            Database.connect(config).use { database ->
                database.migrate()
                verifyGrants(database)
            }
        }
    }

    private fun verifyGrants(db: Database) {
        val owner = UUID.randomUUID()
        val editor = UUID.randomUUID()
        val viewer = UUID.randomUUID()
        val outsider = UUID.randomUUID()
        val trip = UUID.randomUUID()
        val booking = UUID.randomUUID()
        val other = UUID.randomUUID()
        val outbound = UUID.randomUUID()
        val returning = UUID.randomUUID()
        val unrelated = UUID.randomUUID()
        val service = TicketService(db, Clock.systemUTC())
        fun fixture(sql: String) = db.inTransaction { conn -> conn.createStatement().use { it.execute(sql) } }
        fixture(
            """
            INSERT INTO users (id, username, display_name, password_hash, role)
            VALUES ('$owner','owner','Owner','test','admin'), ('$editor','editor','Editor','test','user'),
                   ('$viewer','viewer','Viewer','test','user'), ('$outsider','guest','Guest','test','user');
            INSERT INTO trips (id,title,owner_id) VALUES ('$trip','Porto','$owner'), ('$other','Paris','$owner');
            INSERT INTO trip_members (trip_id,user_id,role) VALUES ('$trip','$editor','editor'), ('$trip','$viewer','viewer');
            INSERT INTO trip_bookings (id,trip_id,title,category) VALUES ('$booking','$trip','Round trip','flight');
            INSERT INTO itinerary_stops (id,trip_id,day_date,position,category,title)
            VALUES ('$outbound','$trip','2027-05-14',0,'flight','Outbound'),
                   ('$returning','$trip','2027-05-18',0,'flight','Return'),
                   ('$unrelated','$other','2027-05-14',0,'activity','Visit');
            INSERT INTO trip_booking_stops (booking_id, stop_id) VALUES ('$booking','$outbound');
            """,
        )
        val png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
        val upload = WriteTicketRequest(
            expectedRevision = 1,
            label = "Private pass",
            holderIds = listOf(owner.toString(), viewer.toString()),
            recipientIds = listOf(viewer.toString()),
            mediaType = "image/png",
            contentBase64 = png,
        )
        assertFailsWith<ForbiddenException> { service.write(trip, viewer, booking, upload, false) }
        assertFailsWith<ValidationException> {
            service.write(trip, editor, booking, upload.copy(recipientIds = listOf(outsider.toString())), false)
        }
        assertFailsWith<NotFoundException> {
            service.write(other, owner, booking, upload.copy(recipientIds = emptyList()), false)
        }
        val returnRelevance = TicketRelevance(
            stopId = returning.toString(),
            validFrom = "2027-05-17T10:00:00Z",
            validUntil = "2027-05-18T10:00:00Z",
        )
        assertFailsWith<ValidationException> {
            service.write(trip, editor, booking, upload.copy(relevance = returnRelevance, contentBase64 = "damaged"), false)
        }
        // This failure comes after the tentative booking link has been added in the transaction.
        assertFailsWith<ValidationException> {
            service.write(trip, editor, booking, upload.copy(relevance = returnRelevance, recipientIds = listOf(outsider.toString())), false)
        }
        assertFailsWith<ValidationException> {
            service.write(trip, editor, booking, upload.copy(relevance = TicketRelevance(stopId = unrelated.toString())), false)
        }
        assertFailsWith<ValidationException> {
            service.write(
                trip,
                editor,
                null,
                upload.copy(
                    newBooking = NewTicketBooking("Museum", BookingCategory.ACTIVITY, listOf(returning.toString())),
                    recipientIds = listOf(outsider.toString()),
                ),
                false,
            )
        }
        val snapshot = service.write(trip, editor, booking, upload, false)
        assertFalse(AppJson.encodeToString(snapshot).contains(upload.label))
        assertEquals(2L, snapshot.trip.revision)
        assertEquals(listOf(outbound.toString()), snapshot.bookings.single().stopIds)
        val ticket = service.list(trip, editor).tickets.single()
        val id = UUID.fromString(ticket.id)
        assertEquals(ticket, service.list(trip, viewer).tickets.single())
        assertTrue(service.list(trip, owner).tickets.isEmpty())
        assertFailsWith<NotFoundException> { service.download(trip, owner, id) }
        assertFailsWith<NotFoundException> { service.download(trip, outsider, id) }
        assertFailsWith<NotFoundException> { service.delete(trip, owner, id, 2) }
        assertFailsWith<StaleRevisionException> { service.write(trip, editor, id, upload, true) }
        assertContentEquals(Base64.getDecoder().decode(png), service.download(trip, viewer, id).content)

        fixture("DELETE FROM trip_members WHERE trip_id='$trip' AND user_id='$viewer'")
        fixture("INSERT INTO trip_members(trip_id,user_id,role) VALUES ('$trip','$viewer','viewer')")
        assertTrue(service.list(trip, viewer).tickets.isEmpty())
        assertFailsWith<NotFoundException> { service.download(trip, viewer, id) }
        val afterRemoval = service.list(trip, editor).tickets.single()
        assertEquals(listOf(owner.toString(), viewer.toString()), afterRemoval.holderIds)
        assertTrue(afterRemoval.recipientIds.isEmpty())
        assertEquals(null, afterRemoval.stopId)
        assertEquals(null, afterRemoval.validFrom)
        assertEquals(null, afterRemoval.validUntil)
        val updated = upload.copy(expectedRevision = 2, relevance = returnRelevance, url = "https://example.org/pass", mediaType = null, contentBase64 = null)
        val linked = service.write(trip, editor, id, updated, true)
        assertEquals(listOf(outbound.toString(), returning.toString()), linked.bookings.single().stopIds)
        assertFailsWith<NotFoundException> { service.download(trip, editor, id) }
        val link = service.list(trip, viewer).tickets.single()
        assertEquals(updated.url, link.url)
        assertEquals(returnRelevance.validFrom, link.validFrom)
        assertEquals(returnRelevance.validUntil, link.validUntil)
        assertEquals(returnRelevance.stopId, link.stopId)
        val created = service.write(
            trip,
            editor,
            null,
            updated.copy(
                expectedRevision = 3,
                newBooking = NewTicketBooking("Museum", BookingCategory.ACTIVITY, emptyList()),
            ),
            false,
        )
        assertEquals(2, created.bookings.size)
        assertEquals(4L, created.trip.revision)
        fixture("UPDATE trip_members SET role='viewer' WHERE trip_id='$trip' AND user_id='$editor'")
        assertFailsWith<ForbiddenException> { service.archiveUnavailable(trip, viewer, booking, 4) }
        assertTrue(service.list(trip, owner).tickets.isEmpty())
        val archived = service.archiveUnavailable(trip, owner, booking, 4)
        assertEquals(2, archived.bookings.size)
        assertFalse(AppJson.encodeToString(archived).contains(updated.url!!))
        assertTrue(service.list(trip, viewer).tickets.none { it.bookingId == booking.toString() })
        val otherPass = service.list(trip, editor).tickets.single()
        service.delete(trip, editor, UUID.fromString(otherPass.id), 5)
        assertTrue(service.list(trip, viewer).tickets.isEmpty())
        val museumBooking = UUID.fromString(created.bookings.first { it.id != booking.toString() }.id)
        fixture("UPDATE trip_members SET role='editor' WHERE trip_id='$trip' AND user_id='$editor'")
        service.write(trip, editor, museumBooking, updated.copy(expectedRevision = 6, newBooking = null), false)
        fixture("DELETE FROM trip_members WHERE trip_id='$trip' AND user_id='$editor'")
        val archivedFormerMember = service.archiveUnavailable(trip, owner, museumBooking, 7)
        assertEquals(8L, archivedFormerMember.trip.revision)
        assertFalse(AppJson.encodeToString(archivedFormerMember).contains(updated.url))
        assertTrue(service.list(trip, viewer).tickets.isEmpty())
    }
}
