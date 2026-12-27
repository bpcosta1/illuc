package app.illuc.backend.trips

import app.illuc.backend.auth.currentSession
import app.illuc.backend.http.Validation
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.ReorderDayStopsRequest
import app.illuc.backend.itinerary.UpdateStopRequest
import app.illuc.backend.itinerary.WriteDayRequest
import app.illuc.backend.itinerary.WriteTravelLegPreferenceRequest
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
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.tripRoutes(
    tripService: TripService,
    tripEventService: TripEventService? = null,
) {
    get("/snapshot") {
        val userId = call.currentSession().userId
        call.response.header(HttpHeaders.CacheControl, "private, no-cache")
        call.respond(HttpStatusCode.OK, tripService.getAllTripsSnapshot(userId))
    }

    route("/trips") {
        get {
            val userId = call.currentSession().userId
            call.response.header(HttpHeaders.CacheControl, "private, no-cache")
            call.respond(HttpStatusCode.OK, tripService.listTrips(userId))
        }

        post {
            val userId = call.currentSession().userId
            val request = call.receive<CreateTripRequest>()
            val created = tripService.createTrip(userId, request)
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
                val userId = call.currentSession().userId
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                val request = call.receive<UpdateTripRequest>()
                val updated = tripService.updateTrip(tripId, userId, request)
                call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(updated.trip.revision))
                call.respond(HttpStatusCode.OK, updated)
            }

            delete {
                val userId = call.currentSession().userId
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                val expectedRevision = Validation.parseExpectedRevisionFromDelete(call)
                tripService.deleteTrip(tripId, userId, expectedRevision)
                call.respond(HttpStatusCode.NoContent)
            }

            route("/members") {
                get {
                    val session = call.currentSession()
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    call.response.header(HttpHeaders.CacheControl, "private, no-store")
                    call.respond(HttpStatusCode.OK, tripService.listMembers(tripId, session.userId, session.userRole))
                }

                route("/{userId}") {
                    patch {
                        val actingUserId = call.currentSession().userId
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val targetUserId = Validation.parseUuidPathParam(call, "userId")
                        val request = call.receive<UpdateTripMemberRequest>()
                        val updated = tripService.updateMemberRole(tripId, actingUserId, targetUserId, request)
                        call.respond(HttpStatusCode.OK, updated)
                    }

                    delete {
                        val actingUserId = call.currentSession().userId
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val targetUserId = Validation.parseUuidPathParam(call, "userId")
                        val revoke = call.request.queryParameters["revokeInvitations"]
                        if (revoke != null && revoke.toBooleanStrictOrNull() == null) {
                            throw app.illuc.backend.http.BadRequestException(message = "revokeInvitations must be true or false.")
                        }
                        tripService.removeMember(tripId, actingUserId, targetUserId, revoke == "true")
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
            }

            route("/invitations") {
                get {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    call.response.header(HttpHeaders.CacheControl, "private, no-store")
                    call.respond(HttpStatusCode.OK, tripService.listTripInvitations(tripId, userId))
                }

                post {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val request = call.receive<CreateTripInvitationRequest>()
                    call.response.header(HttpHeaders.CacheControl, "no-store")
                    call.respond(HttpStatusCode.Created, tripService.createTripInvitation(tripId, userId, request))
                }

                delete("/{invitationId}") {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val invitationId = Validation.parseUuidPathParam(call, "invitationId")
                    tripService.revokeTripInvitation(tripId, userId, invitationId)
                    call.respond(HttpStatusCode.NoContent)
                }
            }

            post("/transfer-ownership") {
                val actingUserId = call.currentSession().userId
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                val request = call.receive<TransferTripOwnershipRequest>()
                val response = tripService.transferOwnership(tripId, actingUserId, request)
                call.respond(HttpStatusCode.OK, response)
            }

            post("/leave") {
                val userId = call.currentSession().userId
                val tripId = Validation.parseUuidPathParam(call, "tripId")
                tripService.leaveTrip(tripId, userId)
                call.respond(HttpStatusCode.NoContent)
            }

            route("/days") {
                put("/{date}") {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val dayDate = Validation.parseLocalDatePathParam(call, "date")
                    val request = call.receive<WriteDayRequest>()
                    val snapshot = tripService.updateDay(tripId, userId, dayDate, request)
                    call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                    call.respond(HttpStatusCode.OK, snapshot)
                }
            }

            if (tripEventService != null) {
                tripEventRoutes(tripEventService)
            }
            route("/travel-legs") {
                put {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val request = call.receive<WriteTravelLegPreferenceRequest>()
                    val snapshot = tripService.upsertTravelLegPreference(tripId, userId, request)
                    call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                    call.respond(HttpStatusCode.OK, snapshot)
                }

                delete {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val expectedRevision = Validation.parseExpectedRevisionFromDelete(call)
                    val fromEndpoint = call.request.queryParameters["fromEndpoint"]
                    val toEndpoint = call.request.queryParameters["toEndpoint"]
                    val snapshot = tripService.deleteTravelLegPreference(
                        tripId = tripId,
                        userId = userId,
                        fromEndpoint = fromEndpoint,
                        toEndpoint = toEndpoint,
                        expectedRevision = expectedRevision,
                    )
                    call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                    call.respond(HttpStatusCode.OK, snapshot)
                }
            }

            route("/collections") {
                post {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val request = call.receive<WriteCollectionRequest>()
                    val snapshot = tripService.createCollection(tripId, userId, request)
                    call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                    call.respond(HttpStatusCode.OK, snapshot)
                }

                route("/{collectionId}") {
                    put {
                        val userId = call.currentSession().userId
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val collectionId = Validation.parseUuidPathParam(call, "collectionId")
                        val request = call.receive<WriteCollectionRequest>()
                        val snapshot = tripService.updateCollection(tripId, userId, collectionId, request)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, snapshot)
                    }

                    delete {
                        val userId = call.currentSession().userId
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val collectionId = Validation.parseUuidPathParam(call, "collectionId")
                        val expectedRevision = Validation.parseExpectedRevisionFromDelete(call)
                        val snapshot = tripService.deleteCollection(tripId, userId, collectionId, expectedRevision)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, snapshot)
                    }
                }
            }

            route("/bookings") {
                post {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val request = call.receive<WriteBookingRequest>()
                    val snapshot = tripService.createBooking(tripId, userId, request)
                    call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                    call.respond(HttpStatusCode.OK, snapshot)
                }

                route("/{bookingId}") {
                    put {
                        val userId = call.currentSession().userId
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val bookingId = Validation.parseUuidPathParam(call, "bookingId")
                        val request = call.receive<WriteBookingRequest>()
                        val snapshot = tripService.updateBooking(tripId, userId, bookingId, request)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, snapshot)
                    }

                    delete {
                        val userId = call.currentSession().userId
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val bookingId = Validation.parseUuidPathParam(call, "bookingId")
                        val expectedRevision = Validation.parseExpectedRevisionFromDelete(call)
                        val snapshot = tripService.deleteBooking(tripId, userId, bookingId, expectedRevision)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, snapshot)
                    }
                }
            }

            route("/stops") {
                post {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val request = call.receive<CreateStopRequest>()
                    val result = tripService.createStop(tripId, userId, request)
                    call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(result.snapshot.trip.revision))
                    call.respond(HttpStatusCode.Created, result)
                }

                post("/reorder") {
                    val userId = call.currentSession().userId
                    val tripId = Validation.parseUuidPathParam(call, "tripId")
                    val request = call.receive<ReorderDayStopsRequest>()
                    val snapshot = tripService.reorderDayStops(tripId, userId, request)
                    call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                    call.respond(HttpStatusCode.OK, snapshot)
                }

                route("/{stopId}") {
                    patch {
                        val userId = call.currentSession().userId
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val stopId = Validation.parseUuidPathParam(call, "stopId")
                        val request = call.receive<UpdateStopRequest>()
                        val result = tripService.updateStop(tripId, userId, stopId, request)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(result.snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, result)
                    }

                    post("/move") {
                        val userId = call.currentSession().userId
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val stopId = Validation.parseUuidPathParam(call, "stopId")
                        val request = call.receive<MoveStopRequest>()
                        val snapshot = tripService.moveStop(tripId, userId, stopId, request)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, snapshot)
                    }

                    delete {
                        val userId = call.currentSession().userId
                        val tripId = Validation.parseUuidPathParam(call, "tripId")
                        val stopId = Validation.parseUuidPathParam(call, "stopId")
                        val expectedRevision = Validation.parseExpectedRevisionFromDelete(call)
                        val snapshot = tripService.deleteStop(tripId, userId, stopId, expectedRevision)
                        call.response.header(HttpHeaders.ETag, Validation.formatRevisionEtag(snapshot.trip.revision))
                        call.respond(HttpStatusCode.OK, snapshot)
                    }
                }
            }
        }
    }

    route("/trip-invitations/{token}") {
        get {
            val userId = call.currentSession().userId
            val token = call.parameters["token"].orEmpty()
            call.response.header(HttpHeaders.CacheControl, "private, no-store")
            call.respond(HttpStatusCode.OK, tripService.previewTripInvitation(token, userId))
        }

        post("/accept") {
            val userId = call.currentSession().userId
            val token = call.parameters["token"].orEmpty()
            call.response.header(HttpHeaders.CacheControl, "private, no-store")
            call.respond(HttpStatusCode.OK, tripService.acceptTripInvitation(token, userId))
        }
    }
}

private suspend fun respondTripSnapshot(call: ApplicationCall, tripService: TripService) {
    val userId = call.currentSession().userId
    val tripId = Validation.parseUuidPathParam(call, "tripId")
    val snapshot = tripService.getTripSnapshot(tripId, userId)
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

private fun matchesRevisionEtag(headerValue: String, currentRevision: Long): Boolean = headerValue
    .split(',')
    .map { it.trim() }
    .any { token ->
        token == "*" || Validation.parseRevisionTag(token) == currentRevision
    }
