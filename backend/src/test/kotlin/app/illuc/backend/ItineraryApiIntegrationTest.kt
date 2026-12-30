package app.illuc.backend

import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.BookingReferenceInput
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.ReorderDayStopsRequest
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.WriteDayRequest
import app.illuc.backend.trips.AllTripsSnapshotResponse
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.CreatedTripInvitationResponse
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TripListResponse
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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ItineraryApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `ordered itinerary stops, overnight flight, bookings, reorder, cross-day move, and offline snapshots`() = withIllucApp { client ->
        val token = login(client).token

        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateTripRequest(
                    title = "Lisbon to Tokyo",
                    startDate = "2026-10-10",
                    endDate = "2026-10-15",
                    homeTimeZone = "Europe/Lisbon",
                ),
            )
        }.body<TripSnapshot>().trip

        // Stop 1: Overnight flight Lisbon -> Tokyo with arrivalLocation and two bookings.
        val flightResp = client.post("/api/v1/trips/${trip.id}/stops") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 1,
                    dayDate = "2026-10-10",
                    category = StopCategory.FLIGHT,
                    title = "Flight LIS to HND",
                    start = LocalMoment("2026-10-10", "22:15", "Europe/Lisbon"),
                    end = LocalMoment("2026-10-11", "17:40", "Asia/Tokyo"),
                    location = Location(
                        name = "Humberto Delgado Airport",
                        address = "Alameda das Comunidades Portuguesas, Lisboa",
                        latitude = 38.7742,
                        longitude = -9.1342,
                    ),
                    arrivalLocation = Location(
                        name = "Haneda Airport",
                        address = "Hanedakuko, Ota City, Tokyo",
                        latitude = 35.5494,
                        longitude = 139.7798,
                    ),
                    notes = "Terminal 1, boarding 21:30",
                    bookings = listOf(
                        BookingReferenceInput(
                            provider = "ANA",
                            referenceCode = "NH882-XY9",
                            url = "https://www.ana.co.jp/en/jp/",
                            notes = "Seat 14A",
                        ),
                        BookingReferenceInput(
                            provider = "Airport Lounge",
                            referenceCode = "LNG-402",
                        ),
                    ),
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, flightResp.status)
        val flightMutation = flightResp.body<StopMutationResponse>()
        val flightStop = flightMutation.stop
        assertEquals(2L, flightMutation.snapshot.trip.revision)
        assertEquals(0, flightStop.position)
        assertEquals(2, flightStop.bookings.size)
        assertEquals("Europe/Lisbon", flightStop.start?.timeZone)
        assertEquals("Asia/Tokyo", flightStop.end?.timeZone)

        // Stop 2: Insert at position 0 on the same day (pre-flight coffee).
        val coffeeStop = client.post("/api/v1/trips/${trip.id}/stops") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 2,
                    dayDate = "2026-10-10",
                    position = 0,
                    category = StopCategory.FOOD,
                    title = "Pre-flight dinner",
                    start = LocalMoment("2026-10-10", "19:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop
        assertEquals(0, coffeeStop.position)

        // Stop 3: Hotel check-in on next day.
        val hotelStop = client.post("/api/v1/trips/${trip.id}/stops") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 3,
                    dayDate = "2026-10-11",
                    category = StopCategory.LODGING,
                    title = "Hotel Shinjuku Check-in",
                    start = LocalMoment("2026-10-11", "19:30", "Asia/Tokyo"),
                    location = Location(
                        name = "Hotel Gracery Shinjuku",
                        address = "1-19-1 Kabukicho, Shinjuku",
                        latitude = 35.6955,
                        longitude = 139.7021,
                    ),
                    bookings = listOf(
                        BookingReferenceInput(provider = "Booking.com", referenceCode = "BK-77410"),
                    ),
                ),
            )
        }.body<StopMutationResponse>().stop

        // Reorder day 2026-10-10: put flight back before dinner.
        val reorderResp = client.post("/api/v1/trips/${trip.id}/stops/reorder") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                ReorderDayStopsRequest(
                    expectedRevision = 4,
                    dayDate = "2026-10-10",
                    stopIds = listOf(flightStop.id, coffeeStop.id),
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, reorderResp.status)
        val afterReorder = reorderResp.body<TripSnapshot>()
        assertEquals(5L, afterReorder.trip.revision)
        assertEquals(
            listOf(flightStop.id, coffeeStop.id),
            afterReorder.days.first { it.date == "2026-10-10" }.stops.map { it.id },
        )
        assertEquals(listOf(0, 1), afterReorder.days.first { it.date == "2026-10-10" }.stops.map { it.position })

        // Reject incomplete permutation on reorder.
        val badReorder = client.post("/api/v1/trips/${trip.id}/stops/reorder") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                ReorderDayStopsRequest(
                    expectedRevision = 5,
                    dayDate = "2026-10-10",
                    stopIds = listOf(flightStop.id),
                ),
            )
        }
        assertEquals(HttpStatusCode.BadRequest, badReorder.status)

        // Move dinner stop across days to 2026-10-11 position 0.
        val moveResp = client.post("/api/v1/trips/${trip.id}/stops/${coffeeStop.id}/move") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                MoveStopRequest(
                    expectedRevision = 5,
                    targetDayDate = "2026-10-11",
                    targetPosition = 0,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, moveResp.status)
        val afterMove = moveResp.body<TripSnapshot>()
        assertEquals(6L, afterMove.trip.revision)
        assertEquals(listOf(flightStop.id), afterMove.days.first { it.date == "2026-10-10" }.stops.map { it.id })
        assertEquals(listOf(coffeeStop.id, hotelStop.id), afterMove.days.first { it.date == "2026-10-11" }.stops.map { it.id })
        assertEquals(listOf(0, 1), afterMove.days.first { it.date == "2026-10-11" }.stops.map { it.position })
        assertEquals(
            LocalMoment("2026-10-11", "19:00", "Europe/Lisbon"),
            afterMove.days.first { it.date == "2026-10-11" }.stops.first { it.id == coffeeStop.id }.start,
        )

        // Edit stop via PATCH: clear notes and keep location intact.
        val patchStopResp = client.patch("/api/v1/trips/${trip.id}/stops/${flightStop.id}") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision": 6, "title": "ANA Flight LIS -> HND", "notes": null}""")
        }
        assertEquals(HttpStatusCode.OK, patchStopResp.status)
        val patchedStop = patchStopResp.body<StopMutationResponse>().stop
        assertEquals("ANA Flight LIS -> HND", patchedStop.title)
        assertNull(patchedStop.notes)
        assertEquals("Humberto Delgado Airport", patchedStop.location?.name)
        assertEquals(2, patchedStop.bookings.size)

        // Stale edit on stop fails with 409.
        val staleStopEdit = client.patch("/api/v1/trips/${trip.id}/stops/${flightStop.id}") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision": 6, "title": "Should Fail"}""")
        }
        assertEquals(HttpStatusCode.Conflict, staleStopEdit.status)

        // Delete stop using If-Match header and confirm remaining positions compact.
        val deleteStopResp = client.delete("/api/v1/trips/${trip.id}/stops/${coffeeStop.id}") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.IfMatch, "\"rev-7\"")
        }
        assertEquals(HttpStatusCode.OK, deleteStopResp.status)
        val afterDeleteStop = deleteStopResp.body<TripSnapshot>()
        assertEquals(8L, afterDeleteStop.trip.revision)
        val day11Stops = afterDeleteStop.days.first { it.date == "2026-10-11" }.stops
        assertEquals(listOf(hotelStop.id), day11Stops.map { it.id })
        assertEquals(listOf(0), day11Stops.map { it.position })

        // Verify listTrips stopCount and both snapshot endpoints.
        val listResp = client.get("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }.body<TripListResponse>()
        assertEquals(1, listResp.trips.size)
        assertEquals(2, listResp.trips.first().stopCount)
        assertEquals(8L, listResp.trips.first().revision)

        val tripSnapshotResp = client.get("/api/v1/trips/${trip.id}/snapshot") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, tripSnapshotResp.status)
        assertEquals("\"rev-8\"", tripSnapshotResp.headers[HttpHeaders.ETag])
        val tripSnapshot = tripSnapshotResp.body<TripSnapshot>()
        assertEquals(listOf("2026-10-10", "2026-10-11"), tripSnapshot.days.map { it.date })

        val allSnapshot = client.get("/api/v1/snapshot") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }.body<AllTripsSnapshotResponse>()
        assertEquals(2, allSnapshot.snapshotVersion)
        assertEquals(1, allSnapshot.trips.size)
        assertEquals(trip.id, allSnapshot.trips.first().trip.id)
        assertEquals(2, allSnapshot.trips.first().days.sumOf { it.stops.size })
    }

    @Test
    fun `trip day details merge empty rest days, survive stop deletion, clear cleanly, and enforce permissions`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "admin")
        createUser(client, admin.token, username = "viewer", password = "viewer-pass-123")
        val viewer = login(client, username = "viewer", password = "viewer-pass-123")
        val adminBearer = "Bearer ${admin.token}"
        val viewerBearer = "Bearer ${viewer.token}"

        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Porto Weekend", startDate = "2026-05-01", endDate = "2026-05-03"))
        }.body<TripSnapshot>()
        val base = "/api/v1/trips/${trip.trip.id}"

        // Add viewer via trip-join invite link so we can test 403 on day metadata writes.
        val viewerLink = client.post("$base/invitations") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.VIEWER))
        }.body<CreatedTripInvitationResponse>()
        client.post("/api/v1/trip-invitations/${viewerLink.token}/accept") {
            header(HttpHeaders.Authorization, viewerBearer)
        }

        // Viewer cannot edit day metadata (403).
        val viewerPut = client.put("$base/days/2026-05-02") {
            header(HttpHeaders.Authorization, viewerBearer)
            contentType(ContentType.Application.Json)
            setBody(WriteDayRequest(expectedRevision = 2, title = "Blocked"))
        }
        assertEquals(HttpStatusCode.Forbidden, viewerPut.status)

        // Invalid date path parameter returns 400.
        val badDate = client.put("$base/days/2026-02-30") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(WriteDayRequest(expectedRevision = 2, title = "Invalid"))
        }
        assertEquals(HttpStatusCode.BadRequest, badDate.status)
        assertEquals("invalid_parameter", badDate.body<ApiErrorResponse>().code)

        // Name an empty rest day with title and notes.
        val namedDayResp = client.put("$base/days/2026-05-02") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(WriteDayRequest(expectedRevision = 2, title = "Old town & riverside", notes = "Wear walking shoes"))
        }
        assertEquals(HttpStatusCode.OK, namedDayResp.status)
        assertEquals("\"rev-3\"", namedDayResp.headers[HttpHeaders.ETag])
        val namedDaySnap = namedDayResp.body<TripSnapshot>()
        assertEquals(1, namedDaySnap.days.size)
        val restDay = namedDaySnap.days.single()
        assertEquals("2026-05-02", restDay.date)
        assertEquals("Old town & riverside", restDay.title)
        assertEquals("Wear walking shoes", restDay.notes)
        assertTrue(restDay.stops.isEmpty())

        // Stale revision returns 409.
        val stalePut = client.put("$base/days/2026-05-02") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(WriteDayRequest(expectedRevision = 2, title = "Stale"))
        }
        assertEquals(HttpStatusCode.Conflict, stalePut.status)
        assertEquals("stale_revision", stalePut.body<ApiErrorResponse>().code)

        // Add a stop on 2026-05-01 and a stop on 2026-05-02, verify chronological merge in both snapshot endpoints.
        val stop1 = client.post("$base/stops") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(CreateStopRequest(expectedRevision = 3, dayDate = "2026-05-01", title = "Arrive"))
        }.body<StopMutationResponse>().stop

        val stop2 = client.post("$base/stops") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(CreateStopRequest(expectedRevision = 4, dayDate = "2026-05-02", title = "Walk Ribeira"))
        }.body<StopMutationResponse>().stop

        val allSnap = client.get("/api/v1/snapshot") {
            header(HttpHeaders.Authorization, adminBearer)
        }.body<AllTripsSnapshotResponse>().trips.single()
        assertEquals(listOf("2026-05-01", "2026-05-02"), allSnap.days.map { it.date })
        assertNull(allSnap.days[0].title)
        assertEquals("Old town & riverside", allSnap.days[1].title)
        assertEquals(listOf(stop2.id), allSnap.days[1].stops.map { it.id })

        // Deleting the last stop on 2026-05-02 preserves the named rest day in snapshots.
        val afterDeleteStop = client.delete("$base/stops/${stop2.id}?expectedRevision=5") {
            header(HttpHeaders.Authorization, adminBearer)
        }.body<TripSnapshot>()
        assertEquals(listOf("2026-05-01", "2026-05-02"), afterDeleteStop.days.map { it.date })
        assertEquals("Old town & riverside", afterDeleteStop.days[1].title)
        assertTrue(afterDeleteStop.days[1].stops.isEmpty())

        // Clearing both title and notes removes empty day 2026-05-02 from snapshot.days.
        val clearedEmpty = client.put("$base/days/2026-05-02") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(WriteDayRequest(expectedRevision = 6, title = "   ", notes = ""))
        }.body<TripSnapshot>()
        assertEquals(listOf("2026-05-01"), clearedEmpty.days.map { it.date })
        assertEquals(listOf(stop1.id), clearedEmpty.days.single().stops.map { it.id })

        // Naming and then clearing a day with stops keeps the day and stops intact.
        val namedDay1 = client.put("$base/days/2026-05-01") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(WriteDayRequest(expectedRevision = 7, title = "Arrival day"))
        }.body<TripSnapshot>()
        assertEquals("Arrival day", namedDay1.days.single().title)
        val clearedDay1 = client.put("$base/days/2026-05-01") {
            header(HttpHeaders.Authorization, adminBearer)
            contentType(ContentType.Application.Json)
            setBody(WriteDayRequest(expectedRevision = 8))
        }.body<TripSnapshot>()
        assertNull(clearedDay1.days.single().title)
        assertEquals(listOf(stop1.id), clearedDay1.days.single().stops.map { it.id })
    }

    @Test
    fun `safe moves shift overnight offsets, honor clearTimes, enforce DST rules, and shiftFlexibleDays protects fixed plans`() = withIllucApp { client ->
        val bearer = "Bearer ${login(client).token}"

        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Spring Europe", startDate = "2026-03-27", endDate = "2026-03-31"))
        }.body<TripSnapshot>()
        val base = "/api/v1/trips/${trip.trip.id}"

        // Create stops on 2026-03-27: untimed, overnight stay, early morning Lisbon stop, cross-zone stop.
        val untimed = client.post("$base/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateStopRequest(expectedRevision = 1, dayDate = "2026-03-27", title = "Wander Baixa"))
        }.body<StopMutationResponse>().stop

        val overnight = client.post("$base/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 2,
                    dayDate = "2026-03-27",
                    category = StopCategory.LODGING,
                    title = "Boutique Hotel",
                    start = LocalMoment("2026-03-27", "15:00", "Europe/Lisbon"),
                    end = LocalMoment("2026-03-29", "11:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop

        val lateNight = client.post("$base/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 3,
                    dayDate = "2026-03-28",
                    title = "Night bus check",
                    start = LocalMoment("2026-03-28", "01:30", "Europe/Lisbon"),
                    end = LocalMoment("2026-03-28", "02:30", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop

        val crossZone = client.post("$base/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 4,
                    dayDate = "2026-03-28",
                    title = "Cross-zone call",
                    start = LocalMoment("2026-03-28", "02:30", "UTC"),
                    end = LocalMoment("2026-03-28", "02:45", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop

        val gapPatch = client.patch("$base/stops/${lateNight.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":5,"dayDate":"2026-03-29"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, gapPatch.status)

        // Same-day reorder preserves times even if manually inverted.
        val reordered = client.post("$base/stops/reorder") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(ReorderDayStopsRequest(expectedRevision = 5, dayDate = "2026-03-28", stopIds = listOf(crossZone.id, lateNight.id)))
        }.body<TripSnapshot>()
        val day28Stops = reordered.days.first { it.date == "2026-03-28" }.stops
        assertEquals(listOf(crossZone.id, lateNight.id), day28Stops.map { it.id })
        assertEquals(LocalMoment("2026-03-28", "02:30", "UTC"), day28Stops[0].start)
        assertEquals(LocalMoment("2026-03-28", "01:30", "Europe/Lisbon"), day28Stops[1].start)

        // Move untimed stop to another day: stays untimed.
        val movedUntimed = client.post("$base/stops/${untimed.id}/move") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(MoveStopRequest(expectedRevision = 6, targetDayDate = "2026-03-30"))
        }.body<TripSnapshot>()
        val untimedAfter = movedUntimed.days.first { it.date == "2026-03-30" }.stops.single()
        assertNull(untimedAfter.start)
        assertNull(untimedAfter.end)

        // Attach a booking with confirmed times to the overnight hotel stay, then move the stop +2 days:
        // stop shifts both start & end by +2 days preserving 2-night offset, while booking stays untouched.
        val bookingSnap = client.post("$base/bookings") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                WriteBookingRequest(
                    expectedRevision = 7,
                    title = "Boutique Hotel Confirmation",
                    category = BookingCategory.STAY,
                    stopIds = listOf(overnight.id),
                    referenceCode = "HTL-202",
                    start = LocalMoment("2026-03-27", "15:00", "Europe/Lisbon"),
                    end = LocalMoment("2026-03-29", "11:00", "Europe/Lisbon"),
                ),
            )
        }.body<TripSnapshot>()
        assertEquals(1, bookingSnap.bookings.size)

        val movedOvernight = client.post("$base/stops/${overnight.id}/move") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(MoveStopRequest(expectedRevision = 8, targetDayDate = "2026-03-29"))
        }.body<TripSnapshot>()
        val overnightAfter = movedOvernight.days.first { it.date == "2026-03-29" }.stops.single()
        assertEquals(LocalMoment("2026-03-29", "15:00", "Europe/Lisbon"), overnightAfter.start)
        assertEquals(LocalMoment("2026-03-31", "11:00", "Europe/Lisbon"), overnightAfter.end)
        // Issued reservation times were NOT silently modified.
        assertEquals(LocalMoment("2026-03-27", "15:00", "Europe/Lisbon"), movedOvernight.bookings.single().start)
        assertEquals(LocalMoment("2026-03-29", "11:00", "Europe/Lisbon"), movedOvernight.bookings.single().end)

        // Moving 01:30 Europe/Lisbon onto spring-forward Sunday 2026-03-29 fails DST gap validation (400).
        val dstGapMove = client.post("$base/stops/${lateNight.id}/move") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(MoveStopRequest(expectedRevision = 9, targetDayDate = "2026-03-29"))
        }
        assertEquals(HttpStatusCode.BadRequest, dstGapMove.status)
        assertEquals("validation_error", dstGapMove.body<ApiErrorResponse>().code)

        // Retrying the same DST move with clearTimes = true succeeds and clears times.
        val clearedMove = client.post("$base/stops/${lateNight.id}/move") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(MoveStopRequest(expectedRevision = 9, targetDayDate = "2026-03-29", clearTimes = true))
        }.body<TripSnapshot>()
        val lateNightAfter = clearedMove.days.first { it.date == "2026-03-29" }.stops.first { it.id == lateNight.id }
        assertNull(lateNightAfter.start)
        assertNull(lateNightAfter.end)

        // Moving cross-zone stop onto 2026-03-29 flips endInstant (01:45 UTC) before startInstant (02:30 UTC) -> 400.
        val dstOrderMove = client.post("$base/stops/${crossZone.id}/move") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(MoveStopRequest(expectedRevision = 10, targetDayDate = "2026-03-29"))
        }
        assertEquals(HttpStatusCode.BadRequest, dstOrderMove.status)
        assertEquals("validation_error", dstOrderMove.body<ApiErrorResponse>().code)

        // Test shiftFlexibleDays on a dedicated trip with fixed (flight, transit, lodging, booked activity) and flexible stops + named days.
        val shiftTrip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Autumn Shift", startDate = "2026-10-10", endDate = "2026-10-13"))
        }.body<TripSnapshot>()
        val sBase = "/api/v1/trips/${shiftTrip.trip.id}"

        val sFlight = client.post("$sBase/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 1,
                    dayDate = "2026-10-10",
                    category = StopCategory.FLIGHT,
                    title = "Inbound Flight",
                    start = LocalMoment("2026-10-10", "08:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop

        val sFlex1 = client.post("$sBase/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 2,
                    dayDate = "2026-10-10",
                    category = StopCategory.FOOD,
                    title = "Tapas Dinner",
                    start = LocalMoment("2026-10-10", "19:30", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop

        val sTransit = client.post("$sBase/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 3,
                    dayDate = "2026-10-11",
                    category = StopCategory.TRANSIT,
                    title = "Morning Train",
                    start = LocalMoment("2026-10-11", "09:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop

        val sBookedActivity = client.post("$sBase/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 4,
                    dayDate = "2026-10-11",
                    category = StopCategory.ACTIVITY,
                    title = "Timed Museum Tour",
                    start = LocalMoment("2026-10-11", "11:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop

        val sFlex2 = client.post("$sBase/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 5,
                    dayDate = "2026-10-11",
                    category = StopCategory.ACTIVITY,
                    title = "Park Stroll",
                    start = LocalMoment("2026-10-11", "16:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>().stop

        // Link an uncoded booking to sBookedActivity so it is marked booked (fixed).
        client.post("$sBase/bookings") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                WriteBookingRequest(
                    expectedRevision = 6,
                    title = "Museum Pass",
                    category = BookingCategory.ACTIVITY,
                    stopIds = listOf(sBookedActivity.id),
                    url = "https://tickets.example.com/museum",
                ),
            )
        }

        // Name a fixed day (2026-10-10) and a flexible empty rest day (2026-10-12).
        client.put("$sBase/days/2026-10-10") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteDayRequest(expectedRevision = 7, title = "Arrival"))
        }
        client.put("$sBase/days/2026-10-12") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteDayRequest(expectedRevision = 8, title = "Flexible rest day"))
        }

        // Default shiftFlexibleDays = false keeps all stop dates unchanged.
        val unshifted = client.patch(sBase) {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":9,"startDate":"2026-10-11","endDate":"2026-10-14"}""")
        }.body<TripSnapshot>()
        assertEquals(
            "2026-10-10",
            unshifted.days.flatMap { it.stops }.first { it.id == sFlex1.id }.dayDate,
        )

        // Restore startDate back to 2026-10-10, then shift +1 day with shiftFlexibleDays = true.
        client.patch(sBase) {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":10,"startDate":"2026-10-10","endDate":"2026-10-13"}""")
        }

        val shifted = client.patch(sBase) {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":11,"startDate":"2026-10-11","endDate":"2026-10-14","shiftFlexibleDays":true}""")
        }.body<TripSnapshot>()

        val stopsById = shifted.days.flatMap { it.stops }.associateBy { it.id }
        // Fixed items never move.
        assertEquals("2026-10-10", stopsById.getValue(sFlight.id).dayDate)
        assertEquals("2026-10-10", stopsById.getValue(sFlight.id).start?.date)
        assertEquals("2026-10-11", stopsById.getValue(sTransit.id).dayDate)
        assertEquals("2026-10-11", stopsById.getValue(sBookedActivity.id).dayDate)
        assertEquals("2026-10-11", stopsById.getValue(sBookedActivity.id).start?.date)

        // Flexible items shift +1 day along with their start dates.
        assertEquals("2026-10-11", stopsById.getValue(sFlex1.id).dayDate)
        assertEquals(LocalMoment("2026-10-11", "19:30", "Europe/Lisbon"), stopsById.getValue(sFlex1.id).start)
        assertEquals("2026-10-12", stopsById.getValue(sFlex2.id).dayDate)
        assertEquals(LocalMoment("2026-10-12", "16:00", "Europe/Lisbon"), stopsById.getValue(sFlex2.id).start)

        // Positions on every day remain contiguous 0..n-1.
        shifted.days.forEach { day ->
            assertEquals(day.stops.indices.toList(), day.stops.map { it.position })
        }

        // Fixed day's metadata stayed on 2026-10-10; flexible rest day shifted to 2026-10-13.
        assertEquals("Arrival", shifted.days.first { it.date == "2026-10-10" }.title)
        assertEquals("Flexible rest day", shifted.days.first { it.date == "2026-10-13" }.title)
        assertNull(shifted.days.first { it.date == "2026-10-12" }.title)
    }

    @Test
    fun `timed stops insert and update chronologically by hour while respecting explicit manual position`() = withIllucApp { client ->
        val token = login(client).token
        val trip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Porto Day", startDate = "2026-10-10", endDate = "2026-10-10", homeTimeZone = "Europe/Lisbon"))
        }.body<TripSnapshot>().trip

        // Add 09:00 and 14:00 stops first.
        val morning = client.post("/api/v1/trips/${trip.id}/stops") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 1,
                    dayDate = "2026-10-10",
                    category = StopCategory.FOOD,
                    title = "Morning coffee",
                    start = LocalMoment("2026-10-10", "09:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>()

        val afternoon = client.post("/api/v1/trips/${trip.id}/stops") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = morning.snapshot.trip.revision,
                    dayDate = "2026-10-10",
                    category = StopCategory.ACTIVITY,
                    title = "Afternoon museum",
                    start = LocalMoment("2026-10-10", "14:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>()

        // Add 11:30 stop without explicit position -> must land between 09:00 and 14:00.
        val midday = client.post("/api/v1/trips/${trip.id}/stops") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = afternoon.snapshot.trip.revision,
                    dayDate = "2026-10-10",
                    category = StopCategory.ACTIVITY,
                    title = "Midday walk",
                    start = LocalMoment("2026-10-10", "11:30", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>()

        assertEquals(
            listOf("Morning coffee", "Midday walk", "Afternoon museum"),
            midday.snapshot.days.single().stops.map { it.title },
        )

        // Add 08:00 stop -> must land at position 0.
        val early = client.post("/api/v1/trips/${trip.id}/stops") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = midday.snapshot.trip.revision,
                    dayDate = "2026-10-10",
                    category = StopCategory.FOOD,
                    title = "Early bakery",
                    start = LocalMoment("2026-10-10", "08:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>()

        assertEquals(
            listOf("Early bakery", "Morning coffee", "Midday walk", "Afternoon museum"),
            early.snapshot.days.single().stops.map { it.title },
        )

        // Edit Afternoon museum time from 14:00 -> 10:00 -> automatically moves between 09:00 and 11:30.
        val edited = client.patch("/api/v1/trips/${trip.id}/stops/${afternoon.stop.id}") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                """{"expectedRevision":${early.snapshot.trip.revision},"start":{"date":"2026-10-10","time":"10:00","timeZone":"Europe/Lisbon"}}""",
            )
        }.body<StopMutationResponse>()

        assertEquals(
            listOf("Early bakery", "Morning coffee", "Afternoon museum", "Midday walk"),
            edited.snapshot.days.single().stops.map { it.title },
        )

        // Explicit manual position still overrides chronological placement.
        val manual = client.post("/api/v1/trips/${trip.id}/stops") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = edited.snapshot.trip.revision,
                    dayDate = "2026-10-10",
                    position = 0,
                    category = StopCategory.OTHER,
                    title = "Pinned note at top",
                    start = LocalMoment("2026-10-10", "20:00", "Europe/Lisbon"),
                ),
            )
        }.body<StopMutationResponse>()

        assertEquals(
            listOf("Pinned note at top", "Early bakery", "Morning coffee", "Afternoon museum", "Midday walk"),
            manual.snapshot.days.single().stops.map { it.title },
        )
    }
}
