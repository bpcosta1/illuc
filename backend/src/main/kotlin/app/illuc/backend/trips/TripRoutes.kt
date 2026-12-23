package app.illuc.backend.trips

import app.illuc.backend.http.Validation
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.ReorderDayStopsRequest
import app.illuc.backend.itinerary.UpdateStopRequest
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route

fun Route.tripRoutes(tripService: TripService) {
    get("/snapshot") {
        call.response.header(HttpHeaders.CacheControl, "private, no-cache")
        call.respond(HttpStatusCode.OK, tripService.getAllTripsSnapshot())
    }

    route("/trips") {
        get {
            call.response.header(HttpHeaders.CacheControl, "private, no-cache")
            call.respond(HttpStatusCode.OK, tripService.listTrips())
        }

        post {
            val request = call.receive<CreateTripRequest>()
            val created = tripService.createTrip(request)
            call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(created.trip.revision))
            call.respond(HttpStatusCode.Created, created)
        }

        route("/{tripId}") {
            get {
                respondTripSnapshot(call, tripService)
            }

            get("/snapshot") {
                respondTripSnapshot(call, tripService)
            }

            patch {
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                val request = call.receive<UpdateTripRequest>()
                val updated = tripService.updateTrip(tripId, request)
                call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(updated.trip.revision))
                call.respond(HttpStatusCode.OK, updated)
            }

            delete {
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                val expectedRevision = Validation.parseExpectedRevisionFromDelete(call)
                tripService.deleteTrip(tripId, expectedRevision)
                call.respond(HttpStatusCode.NoContent)
            }

            route("/stops") {
                post {
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val request = call.receive<CreateStopRequest>()
                    val result = tripService.createStop(tripId, request)
                    call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(result.snapshot.trip.revision))
                    call.respond(HttpStatusCode.Created, result)
                }

                post("/reorder") {
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val request = call.receive<ReorderDayStopsRequest>()
                    val snapshot = tripService.reorderDayStops(tripId, request)
                    call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                    call.respond(HttpStatusCode.OK, snapshot)
                }

                route("/{stopId}") {
                    patch {
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val stopId = Validation.parseUuidPathParam(call, "stopId")
                        val request = call.receive<UpdateStopRequest>()
                        val result = tripService.updateStop(tripId, stopId, request)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(result.snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, result)
                    }

                    post("/move") {
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val stopId = Validation.parseUuidPathParam(call, "stopId")
                        val request = call.receive<MoveStopRequest>()
                        val snapshot = tripService.moveStop(tripId, stopId, request)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, snapshot)
                    }

                    delete {
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val stopId = Validation.parseUuidPathParam(call, "stopId")
                        val expectedRevision = Validation.parseExpectedRevisionFromDelete(call)
                        val snapshot = tripService.deleteStop(tripId, stopId, expectedRevision)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, snapshot)
                    }
                }
            }
        }
    }
}

private suspend fun respondTripSnapshot(call: ApplicationCall, tripService: TripService) {
    val tripId = Validation.parseUuidPathParam(call, "tripId")
    val snapshot = tripService.getTripSnapshot(tripId)
    val etag = Validation.formatRevisionEtag(snapshot.trip.revision)
    call.response.header(HttpHeaders.ETag, etag)
    call.response.header(HttpHeaders.CacheControl, "private, no-cache")

    val ifNoneMatch = call.request.headers[HttpHeaders.IfNoneMatch]
    if (!ifNoneMatch.isNullOrBlank() && matchesRevisionEtag(ifNoneMatch, snapshot.trip.revision)) {
        call.respond(HttpStatusCode.NotModified)
        return
    }
    call.respond(HttpStatusCode.OK, snapshot)
}

private fun matchesRevisionEtag(headerValue: String, currentRevision: Long): Boolean {
    return headerValue
        .split(',')
        .map { it.trim() }
        .any { token ->
            token == "*" || Validation.parseRevisionTag(token) == currentRevision
        }
}
