package app.illuc.backend.tickets

import app.illuc.backend.AppJson
import app.illuc.backend.auth.currentSession
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.http.Validation
import app.illuc.backend.trips.TripSnapshot
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.sync.Semaphore
import kotlinx.io.readByteArray
import java.util.UUID

internal fun Route.ticketRoutes(service: TicketService) {
    val uploads = Semaphore(2)
    suspend fun ApplicationCall.upload(target: UUID?, replacing: Boolean) {
        val trip = tripId()
        val user = currentSession().userId
        service.requireEditor(trip, user)
        if (!uploads.tryAcquire()) {
            response.header(HttpHeaders.RetryAfter, "2")
            respond(HttpStatusCode.TooManyRequests, ApiErrorResponse("uploads_busy", "Uploads are busy. Please retry shortly."))
            return
        }
        try {
            saved(service.write(trip, user, target, ticketBody(), replacing))
        } finally {
            uploads.release()
        }
    }

    route("/trips/{tripId}") {
        get("/tickets") {
            call.response.header(HttpHeaders.CacheControl, "private, no-store")
            call.respond(service.list(call.tripId(), call.currentSession().userId))
        }
        post("/tickets") {
            call.upload(null, replacing = false)
        }
        delete("/bookings/{bookingId}/tickets/unavailable") {
            val booking = Validation.parseUuidPathParam(call, "bookingId")
            val revision = Validation.parseExpectedRevisionFromDelete(call)
            call.saved(service.archiveUnavailable(call.tripId(), call.currentSession().userId, booking, revision))
        }
        post("/bookings/{bookingId}/tickets") {
            val booking = Validation.parseUuidPathParam(call, "bookingId")
            call.upload(booking, replacing = false)
        }
        put("/tickets/{ticketId}") {
            call.upload(call.ticketId(), replacing = true)
        }
        delete("/tickets/{ticketId}") {
            val revision = Validation.parseExpectedRevisionFromDelete(call)
            call.saved(service.delete(call.tripId(), call.currentSession().userId, call.ticketId(), revision))
        }
        get("/tickets/{ticketId}/file") {
            call.response.header(HttpHeaders.CacheControl, "private, no-store")
            val file = service.download(call.tripId(), call.currentSession().userId, call.ticketId())
            call.response.header(HttpHeaders.ContentDisposition, "attachment")
            call.response.header("Content-Security-Policy", "default-src 'none'; sandbox")
            call.respondBytes(requireNotNull(file.content), ContentType.parse(requireNotNull(file.mediaType)))
        }
    }
}

private fun ApplicationCall.tripId() = Validation.parseUuidPathParam(this, "tripId")
private fun ApplicationCall.ticketId() = Validation.parseUuidPathParam(this, "ticketId")

private suspend fun ApplicationCall.saved(snapshot: TripSnapshot) {
    response.header(HttpHeaders.CacheControl, "private, no-store")
    response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
    respond(snapshot)
}

private suspend fun ApplicationCall.ticketBody(): WriteTicketRequest {
    if (request.contentType().withoutParameters() != ContentType.Application.Json) {
        invalidTicket("body", "Send an application/json body.")
    }
    // Base64 expansion plus bounded metadata. Enforced for chunked bodies too.
    val limit = 12L * 1024 * 1024
    val bytes = receiveChannel().readBuffer(limit + 1).readByteArray()
    if (bytes.size > limit) invalidTicket("body", "Ticket request exceeds 12 MiB.")
    return AppJson.decodeFromString(bytes.decodeToString())
}
