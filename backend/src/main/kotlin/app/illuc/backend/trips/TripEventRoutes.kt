package app.illuc.backend.trips

import app.illuc.backend.auth.currentSession
import app.illuc.backend.http.Validation
import app.illuc.backend.itinerary.WriteDayOriginRequest
import app.illuc.backend.itinerary.WriteStayRequest
import app.illuc.backend.itinerary.WriteTransportRequest
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.tripEventRoutes(eventService: TripEventService) {
    put("/days/{date}/origin") {
        val userId = call.currentSession().userId
        val tripId = Validation.parseUuidPathParam(call, "tripId")
        val dayDate = Validation.parseLocalDatePathParam(call, "date")
        val request = call.receive<WriteDayOriginRequest>()
        val snapshot = eventService.updateDayOrigin(tripId, userId, dayDate, request)
        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
        call.respond(HttpStatusCode.OK, snapshot)
    }

    route("/stays") {
        post {
            val userId = call.currentSession().userId
            val tripId = Validation.parseUuidPathParam(call, "tripId")
            val request = call.receive<WriteStayRequest>()
            val result = eventService.createStay(tripId, userId, request)
            call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(result.snapshot.trip.revision))
            call.respond(HttpStatusCode.Created, result)
        }

        route("/{stayId}") {
            put {
                val userId = call.currentSession().userId
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                val stayId = Validation.parseUuidPathParam(call, "stayId")
                val request = call.receive<WriteStayRequest>()
                val result = eventService.updateStay(tripId, userId, stayId, request)
                call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(result.snapshot.trip.revision))
                call.respond(HttpStatusCode.OK, result)
            }

            delete {
                val userId = call.currentSession().userId
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                val stayId = Validation.parseUuidPathParam(call, "stayId")
                val expectedRevision = Validation.parseExpectedRevisionFromDelete(call)
                val snapshot = eventService.deleteStay(tripId, userId, stayId, expectedRevision)
                call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                call.respond(HttpStatusCode.OK, snapshot)
            }
        }
    }

    route("/transports") {
        post {
            val userId = call.currentSession().userId
            val tripId = Validation.parseUuidPathParam(call, "tripId")
            val request = call.receive<WriteTransportRequest>()
            val result = eventService.createTransport(tripId, userId, request)
            call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(result.snapshot.trip.revision))
            call.respond(HttpStatusCode.Created, result)
        }

        route("/{transportId}") {
            put {
                val userId = call.currentSession().userId
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                val transportId = Validation.parseUuidPathParam(call, "transportId")
                val request = call.receive<WriteTransportRequest>()
                val result = eventService.updateTransport(tripId, userId, transportId, request)
                call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(result.snapshot.trip.revision))
                call.respond(HttpStatusCode.OK, result)
            }

            delete {
                val userId = call.currentSession().userId
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                val transportId = Validation.parseUuidPathParam(call, "transportId")
                val expectedRevision = Validation.parseExpectedRevisionFromDelete(call)
                val snapshot = eventService.deleteTransport(tripId, userId, transportId, expectedRevision)
                call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                call.respond(HttpStatusCode.OK, snapshot)
            }
        }
    }
}
