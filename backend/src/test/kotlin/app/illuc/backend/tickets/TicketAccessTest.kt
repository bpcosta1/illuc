package app.illuc.backend.tickets

import app.illuc.backend.AppJson
import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import app.illuc.backend.http.ForbiddenException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.StaleRevisionException
import app.illuc.backend.http.ValidationException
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
        val service = TicketService(db, Clock.systemUTC())
        fun fixture(sql: String) = db.inTransaction { conn -> conn.createStatement().use { it.execute(sql) } }
        fixture(
            """
            INSERT INTO users (id, username, display_name, password_hash, role)
            VALUES ('$owner','owner','Owner','test','admin'), ('$editor','editor','Editor','test','user'),
                   ('$viewer','viewer','Viewer','test','user'), ('$outsider','guest','Guest','test','user');
            INSERT INTO trips (id,title,owner_id) VALUES ('$trip','Porto','$owner'), ('$other','Paris','$owner');
            INSERT INTO trip_members (trip_id,user_id,role) VALUES ('$trip','$editor','editor'), ('$trip','$viewer','viewer');
            INSERT INTO trip_bookings (id,trip_id,title,category) VALUES ('$booking','$trip','Museum','activity');
            """,
        )
        val png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
        val upload = WriteTicketRequest(
            expectedRevision = 1,
            label = "Private pass",
            holderIds = listOf(owner.toString()),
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
        val snapshot = service.write(trip, editor, booking, upload, false)
        assertFalse(AppJson.encodeToString(snapshot).contains(upload.label))
        assertEquals(2L, snapshot.trip.revision)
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
        val updated = upload.copy(expectedRevision = 2, url = "https://example.org/pass", mediaType = null, contentBase64 = null)
        service.write(trip, editor, id, updated, true)
        assertFailsWith<NotFoundException> { service.download(trip, editor, id) }
        val link = service.list(trip, viewer).tickets.single()
        assertEquals(updated.url, link.url)
        service.delete(trip, editor, UUID.fromString(link.id), 3)
        assertTrue(service.list(trip, viewer).tickets.isEmpty())
    }
}
