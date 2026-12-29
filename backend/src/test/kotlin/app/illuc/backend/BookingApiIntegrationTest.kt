package app.illuc.backend

import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.InlineBooking
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.StopBookingChanges
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.tickets.WriteTicketRequest
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.CreatedTripInvitationResponse
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.trips.WriteBookingRequest
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class BookingApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `a stop and booking changes commit together without rewriting an existing confirmation`() = withIllucApp { client ->
        val bearer = "Bearer ${setupAdmin(client, username = "ana").token}"
        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Day tickets"))
        }.body<TripSnapshot>()
        val base = "/api/v1/trips/${trip.trip.id}/stops"
        suspend fun add(revision: Long, changes: StopBookingChanges) = client.post(base) {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = revision,
                    title = "Museum",
                    dayDate = "2027-05-15",
                    bookingChanges = changes,
                ),
            )
        }

        val valid = InlineBooking(referenceCode = "ADMIT")
        val invalid = InlineBooking(url = "invalid")
        assertEquals(HttpStatusCode.BadRequest, add(1, StopBookingChanges(create = listOf(valid, invalid))).status)
        val first = add(1, StopBookingChanges(create = listOf(valid))).body<StopMutationResponse>()
        assertEquals(2L, first.snapshot.trip.revision)
        assertEquals(first.stop, first.snapshot.days.single().stops.single())
        val bookingId = first.snapshot.bookings.single().id
        val second = add(2, StopBookingChanges(link = listOf(bookingId))).body<StopMutationResponse>()
        assertEquals(listOf(first.stop.id, second.stop.id), second.snapshot.bookings.single().stopIds)
        val unlinked = client.patch("$base/${first.stop.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":3,"bookingChanges":{"unlink":["$bookingId"]}}""")
        }.body<StopMutationResponse>()
        assertEquals(listOf(second.stop.id), unlinked.snapshot.bookings.single().stopIds)
        assertEquals("ADMIT", unlinked.snapshot.bookings.single().referenceCode)
        assertTrue(unlinked.stop.bookings.isEmpty())
    }

    @Test
    fun `independent bookings, stop projections, legacy compatibility, FK ticket conflict, and trip cascade delete work`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "ana")
        createUser(client, admin.token, username = "viewer", password = "viewer-pass-123")
        val viewer = login(client, username = "viewer", password = "viewer-pass-123")
        val bearer = "Bearer ${admin.token}"
        val viewerBearer = "Bearer ${viewer.token}"

        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Lisbon Trip"))
        }.body<TripSnapshot>()
        val otherTrip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Other Trip"))
        }.body<TripSnapshot>()
        val base = "/api/v1/trips/${trip.trip.id}"

        val viewerLink = client.post("$base/invitations") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.VIEWER))
        }.body<CreatedTripInvitationResponse>()
        client.post("/api/v1/trip-invitations/${viewerLink.token}/accept") {
            header(HttpHeaders.Authorization, viewerBearer)
        }

        val outbound = client.post("$base/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateStopRequest(expectedRevision = 2, dayDate = "2026-07-01", category = StopCategory.FLIGHT, title = "Outbound Flight"))
        }.body<StopMutationResponse>().stop

        val inbound = client.post("$base/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateStopRequest(expectedRevision = 3, dayDate = "2026-07-05", category = StopCategory.FLIGHT, title = "Return Flight"))
        }.body<StopMutationResponse>().stop

        val museumStop = client.post("$base/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateStopRequest(expectedRevision = 4, dayDate = "2026-07-02", category = StopCategory.ACTIVITY, title = "Museum Visit"))
        }.body<StopMutationResponse>().stop

        val otherStop = client.post("/api/v1/trips/${otherTrip.trip.id}/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateStopRequest(expectedRevision = 1, dayDate = "2026-07-01", title = "Other stop"))
        }.body<StopMutationResponse>().stop

        // Validation checks: viewer forbidden, cross-trip stopId, unsafe URL, inverted times.
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("$base/bookings") {
                header(HttpHeaders.Authorization, viewerBearer)
                contentType(ContentType.Application.Json)
                setBody(WriteBookingRequest(expectedRevision = 5, title = "Blocked", category = BookingCategory.OTHER))
            }.status,
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.post("$base/bookings") {
                header(HttpHeaders.Authorization, bearer)
                contentType(ContentType.Application.Json)
                setBody(WriteBookingRequest(expectedRevision = 5, title = "Cross-trip", category = BookingCategory.OTHER, stopIds = listOf(otherStop.id)))
            }.status,
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.post("$base/bookings") {
                header(HttpHeaders.Authorization, bearer)
                contentType(ContentType.Application.Json)
                setBody(
                    WriteBookingRequest(
                        expectedRevision = 5,
                        title = "Bad fields",
                        category = BookingCategory.ACTIVITY,
                        url = "javascript:alert(1)",
                        start = LocalMoment("2026-07-02", "14:00", "Europe/Lisbon"),
                        end = LocalMoment("2026-07-02", "12:00", "Europe/Lisbon"),
                    ),
                )
            }.status,
        )

        // 1. Create unlinked booking without referenceCode (e.g. filed before deciding when it fits).
        val afterUnlinked = client.post("$base/bookings") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                WriteBookingRequest(
                    expectedRevision = 5,
                    title = "Airport Lounge Pass",
                    category = BookingCategory.OTHER,
                    stopIds = emptyList(),
                    provider = "ANA Lounge",
                    url = "https://lounge.example.com/pass",
                ),
            )
        }.body<TripSnapshot>()
        val unlinkedId = afterUnlinked.bookings.single().id
        assertTrue(afterUnlinked.bookings.single().stopIds.isEmpty())
        assertNull(afterUnlinked.bookings.single().referenceCode)

        // 2. Create a shared return-flight booking linked to BOTH flight stops with a reference code.
        val afterShared = client.post("$base/bookings") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                WriteBookingRequest(
                    expectedRevision = 6,
                    title = "TAP Return Booking",
                    category = BookingCategory.TRANSPORT,
                    stopIds = listOf(outbound.id, inbound.id),
                    provider = "TAP Air Portugal",
                    referenceCode = "TP-RET-88",
                    notes = "2 passengers",
                    start = LocalMoment("2026-07-01", "09:00", "Europe/Lisbon"),
                    end = LocalMoment("2026-07-05", "18:30", "Europe/Lisbon"),
                ),
            )
        }.body<TripSnapshot>()
        val sharedBooking = afterShared.bookings.first { it.referenceCode == "TP-RET-88" }
        assertEquals(listOf(outbound.id, inbound.id), sharedBooking.stopIds)
        // Projected into both stops with the exact same ID.
        val outboundProjected = afterShared.days.flatMap { it.stops }.first { it.id == outbound.id }.bookings
        val inboundProjected = afterShared.days.flatMap { it.stops }.first { it.id == inbound.id }.bookings
        assertEquals(listOf(sharedBooking.id), outboundProjected.map { it.id })
        assertEquals(listOf(sharedBooking.id), inboundProjected.map { it.id })

        // 3. Create an uncoded booking linked to museumStop + a coded booking linked to museumStop.
        val afterUncoded = client.post("$base/bookings") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                WriteBookingRequest(
                    expectedRevision = 7,
                    title = "Audio Guide Voucher",
                    category = BookingCategory.ACTIVITY,
                    stopIds = listOf(museumStop.id),
                    url = "https://museum.example.com/audio",
                ),
            )
        }.body<TripSnapshot>()
        val uncodedId = afterUncoded.bookings.first { it.title == "Audio Guide Voucher" }.id
        // Uncoded booking is NOT projected into legacy stop.bookings.
        assertTrue(afterUncoded.days.flatMap { it.stops }.first { it.id == museumStop.id }.bookings.isEmpty())

        val afterMuseumCoded = client.post("$base/bookings") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                WriteBookingRequest(
                    expectedRevision = 8,
                    title = "Museum Entry",
                    category = BookingCategory.ACTIVITY,
                    stopIds = listOf(museumStop.id),
                    provider = "Museu Nacional",
                    referenceCode = "MUS-44",
                ),
            )
        }.body<TripSnapshot>()
        val museumCodedId = afterMuseumCoded.bookings.first { it.referenceCode == "MUS-44" }.id
        assertEquals(
            listOf(museumCodedId),
            afterMuseumCoded.days.flatMap { it.stops }.first { it.id == museumStop.id }.bookings.map { it.id },
        )

        // Legacy stop PATCH with unchanged shared booking succeeds; mutating shared booking via legacy PATCH returns 409.
        val unchangedLegacyShared = client.patch("$base/stops/${outbound.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                """{"expectedRevision":9,"title":"Outbound Flight (Gate 4)","bookings":[{"id":"${sharedBooking.id}","provider":"TAP Air Portugal","referenceCode":"TP-RET-88","notes":"2 passengers"}]}""",
            )
        }
        assertEquals(HttpStatusCode.OK, unchangedLegacyShared.status)

        val mutatedLegacyShared = client.patch("$base/stops/${outbound.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                """{"expectedRevision":10,"bookings":[{"id":"${sharedBooking.id}","provider":"TAP Air Portugal","referenceCode":"HIJACKED"}]}""",
            )
        }
        assertEquals(HttpStatusCode.Conflict, mutatedLegacyShared.status)
        assertEquals("shared_booking_conflict", mutatedLegacyShared.body<ApiErrorResponse>().code)

        // Legacy stop PATCH with bookings: [] unlinks coded reference WITHOUT deleting trip_bookings,
        // and keeps uncoded booking linked to museumStop!
        val legacyClearedStop = client.patch("$base/stops/${museumStop.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":10,"bookings":[]}""")
        }.body<StopMutationResponse>()
        assertTrue(legacyClearedStop.stop.bookings.isEmpty())
        val museumBookingStillExists = legacyClearedStop.snapshot.bookings.first { it.id == museumCodedId }
        assertTrue(museumBookingStillExists.stopIds.isEmpty())
        assertEquals(listOf(museumStop.id), legacyClearedStop.snapshot.bookings.first { it.id == uncodedId }.stopIds)

        // Deleting a linked stop leaves the booking available (even when the last linked stop is deleted).
        val afterDelOutbound = client.delete("$base/stops/${outbound.id}?expectedRevision=11") {
            header(HttpHeaders.Authorization, bearer)
        }.body<TripSnapshot>()
        assertEquals(listOf(inbound.id), afterDelOutbound.bookings.first { it.id == sharedBooking.id }.stopIds)

        val afterDelInbound = client.delete("$base/stops/${inbound.id}?expectedRevision=12") {
            header(HttpHeaders.Authorization, bearer)
        }.body<TripSnapshot>()
        assertTrue(afterDelInbound.bookings.first { it.id == sharedBooking.id }.stopIds.isEmpty())

        // Update booking via PUT preserves ID and replaces fields cleanly.
        val afterPutBooking = client.put("$base/bookings/$unlinkedId") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                WriteBookingRequest(
                    expectedRevision = 13,
                    title = "Updated Lounge Pass",
                    category = BookingCategory.OTHER,
                    stopIds = listOf(museumStop.id),
                    referenceCode = "LNG-99",
                ),
            )
        }.body<TripSnapshot>()
        val updatedLounge = afterPutBooking.bookings.first { it.id == unlinkedId }
        assertEquals("Updated Lounge Pass", updatedLounge.title)
        assertEquals(listOf(museumStop.id), updatedLounge.stopIds)
        assertEquals(listOf(unlinkedId), afterPutBooking.days.flatMap { it.stops }.first { it.id == museumStop.id }.bookings.map { it.id })

        // Deleting a booking with no tickets succeeds.
        val afterDelBooking = client.delete("$base/bookings/$museumCodedId?expectedRevision=14") {
            header(HttpHeaders.Authorization, bearer)
        }.body<TripSnapshot>()
        assertTrue(afterDelBooking.bookings.none { it.id == museumCodedId })

        val withTicket = client.post("$base/bookings/${sharedBooking.id}/tickets") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                WriteTicketRequest(
                    expectedRevision = 15,
                    label = "Boarding pass",
                    holderIds = emptyList(),
                    recipientIds = emptyList(),
                    url = "https://example.org/issuer",
                ),
            )
        }.body<TripSnapshot>()
        assertEquals(16L, withTicket.trip.revision)
        // Deleting booking with attached ticket returns 409 Conflict and preserves booking + revision.
        val blockedDelete = client.delete("$base/bookings/${sharedBooking.id}?expectedRevision=16") {
            header(HttpHeaders.Authorization, bearer)
        }
        assertEquals(HttpStatusCode.Conflict, blockedDelete.status)
        assertEquals("booking_has_tickets", blockedDelete.body<ApiErrorResponse>().code)

        val snapAfterConflict = client.get(base) {
            header(HttpHeaders.Authorization, bearer)
        }.body<TripSnapshot>()
        assertEquals(16L, snapAfterConflict.trip.revision)
        assertTrue(snapAfterConflict.bookings.any { it.id == sharedBooking.id })

        // Deleting the entire trip succeeds cleanly via cascades even while tickets reference trip_bookings.
        val deletedTrip = client.delete("$base?expectedRevision=16") {
            header(HttpHeaders.Authorization, bearer)
        }
        assertEquals(HttpStatusCode.NoContent, deletedTrip.status)
        assertEquals(
            HttpStatusCode.NotFound,
            client.get(base) { header(HttpHeaders.Authorization, bearer) }.status,
        )
        database.inTransaction { conn ->
            conn.prepareStatement("SELECT id FROM tickets WHERE trip_id = ?").use { stmt ->
                stmt.setObject(1, UUID.fromString(trip.trip.id))
                stmt.executeQuery().use { assertFalse(it.next()) }
            }
        }
    }
}
