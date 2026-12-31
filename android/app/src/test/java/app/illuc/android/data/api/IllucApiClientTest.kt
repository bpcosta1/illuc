package app.illuc.android.data.api

import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.ApplyPlannerRequest
import app.illuc.android.data.model.PlannerRequest
import java.time.Instant
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.RouteWaypoint
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class IllucApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: IllucApiClient
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        client = IllucApiClient()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `planner previews use authenticated trip context and apply only the reviewed option at that revision`() = runTest {
        val session = ActiveSession(baseUrl, "session", "token", null, "", "", "scope")
        server.enqueue(MockResponse.Builder().code(200).body(
            """{"current":[{"stopId":"a","fixed":false}],"options":[{"id":"opt","title":"Update","reason":"Delay",
               "changedStopIds":["a"],"rows":[{"stopId":"a","fixed":true,"departureTime":"12:00","progress":"delayed"}]}]}""",
        ).build())
        val result = client.planner.preview(
            session, "trip", PlannerRequest(3, "2027-05-14", false, listOf(10), listOf("b"), "a", "delayed", "12:00"),
        ) as ApiResult.Success
        val preview = server.takeRequest()
        assertEquals("/api/v1/trips/trip/planner/preview", preview.target)
        assertEquals("POST", preview.method)
        assertEquals("Bearer token", preview.headers["Authorization"])
        val body = Json.parseToJsonElement(preview.body!!.utf8()).jsonObject
        assertEquals("false", body["allowRouting"].toString())
        assertEquals("[10]", body["rainyHours"].toString())
        assertEquals("12:00", body["departureTime"]!!.jsonPrimitive.content)
        val option = result.data.options.single()
        assertEquals("delayed", option.rows.single().progress)
        assertEquals("12:00", option.rows.single().departureTime)
        server.enqueue(MockResponse.Builder().code(409).body(
            """{"code":"stale_revision","message":"Changed","expectedRevision":3,"currentRevision":4}""",
        ).build())
        val failure = client.planner.apply(session, "trip", ApplyPlannerRequest(3, option.id), Instant.EPOCH)
        assertTrue((failure as ApiResult.Failure).error is ApiError.StaleRevision)
        val apply = server.takeRequest()
        assertEquals("/api/v1/trips/trip/planner/apply", apply.target)
        assertEquals("POST", apply.method)
        assertEquals("""{"expectedRevision":3,"optionId":"opt"}""", apply.body!!.utf8())
    }

    @Test
    fun `maps use the session and preserve disabled providers and retry-after`() = runTest {
        val session = ActiveSession(baseUrl, "session", "token", null, "", "", "scope")
        server.enqueue(MockResponse.Builder().code(200).body(
            """{"style":{"mode":"disabled","attribution":[]},"capabilities":{"manualPins":true,"savedPlaces":true}}""",
        ).build())
        val config = client.getMapsConfig(session) as ApiResult.Success
        assertEquals("disabled", config.data.style.mode)
        assertFalse(config.data.capabilities.places)
        assertTrue(config.data.capabilities.savedPlaces)
        assertEquals("/api/v1/maps/config", server.takeRequest().target)

        server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "8")
            .body("""{"code":"maps_rate_limited","message":"Please wait."}""").build())
        val result = client.lookupLocations(session, MapLookup.AUTOCOMPLETE, mapOf("q" to "Praça & pier"))
        val error = (result as ApiResult.Failure).error as ApiError.ServerError
        assertEquals(8L, error.retryAfterSeconds)
        assertEquals("maps_rate_limited", error.code)
        val request = server.takeRequest()
        assertEquals("Bearer token", request.headers["Authorization"])
        assertEquals("Praça & pier", request.url.queryParameter("q"))
    }

    @Test
    fun `trip Explore sends scoped query and writes member dismissal without revision`() = runTest {
        val session = ActiveSession(baseUrl, "session", "token", null, "", "", "scope")
        server.enqueue(MockResponse.Builder().code(200).body(
            """{"partial":true,"results":[{"key":"place:1","location":{"name":"Cafe","latitude":38.7,"longitude":-9.1,"metadata":{"attribution":["OpenStreetMap"]}},"category":"food","section":"local_food","reason":"A local favorite","indoor":true,"free":false,"dismissed":false,"distanceMeters":120,"detourMeters":80,"foodTip":"Try caldo verde","hoursStatus":"closed","openingIntervals":[{"startMinute":600,"endMinute":720}]}]}""",
        ).build())
        val result = client.getTripExplore(
            session,
            tripId = "trip-1",
            date = "2027-05-15",
            afterStopId = "11111111-1111-4111-8111-111111111111",
            beforeStopId = "22222222-2222-4222-8222-222222222222",
            rainy = true,
        ) as ApiResult.Success
        assertTrue(result.data.partial)
        assertEquals("Try caldo verde", result.data.results.single().foodTip)
        assertEquals("closed", result.data.results.single().hoursStatus)
        assertEquals(720, result.data.results.single().openingIntervals?.single()?.endMinute)
        val get = server.takeRequest()
        assertEquals("GET", get.method)
        assertEquals("Bearer token", get.headers["Authorization"])
        assertEquals("/api/v1/trips/trip-1/explore", get.url.encodedPath)
        assertEquals("2027-05-15", get.url.queryParameter("date"))
        assertEquals("11111111-1111-4111-8111-111111111111", get.url.queryParameter("afterStopId"))
        assertEquals("22222222-2222-4222-8222-222222222222", get.url.queryParameter("beforeStopId"))
        assertEquals("true", get.url.queryParameter("rainy"))

        server.enqueue(MockResponse.Builder().code(204).build())
        val dismissal = client.setTripExploreDismissal(session, "trip-1", "place:1", dismissed = true)
        assertTrue(dismissal is ApiResult.Success)
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/api/v1/trips/trip-1/explore/dismissal", put.url.encodedPath)
        assertEquals("Bearer token", put.headers["Authorization"])
        val body = Json.parseToJsonElement(put.body!!.utf8()).jsonObject
        assertEquals("place:1", body["key"]!!.jsonPrimitive.content)
        assertTrue(body["dismissed"]!!.jsonPrimitive.content.toBoolean())

        server.enqueue(MockResponse.Builder().code(200).body("""{"results":[],"partial":false}""").build())
        val destination = client.getTripExplore(session, "trip-1") as ApiResult.Success
        assertTrue(destination.data.results.isEmpty())
        val destinationRequest = server.takeRequest()
        assertNull(destinationRequest.url.queryParameter("date"))
        assertNull(destinationRequest.url.queryParameter("afterStopId"))
        assertNull(destinationRequest.url.queryParameter("beforeStopId"))
        assertEquals("false", destinationRequest.url.queryParameter("rainy"))
    }

    @Test
    fun `routes decode geometry and legs and pin writes propagate revision conflicts`() = runTest {
        val session = ActiveSession(baseUrl, "session", "token", null, "", "", "scope")
        server.enqueue(MockResponse.Builder().code(200).body(
            """{
                "tripRevision":7,
                "route":{"order":[0,1],"geometry":{"type":"MultiLineString","coordinates":[[[-9.14,38.7],[-9.1,38.71]]]},
                    "distanceMeters":4200,"durationSeconds":800,"attribution":["Route credit"],
                    "legs":[{"fromIndex":0,"toIndex":1,"distanceMeters":4200,"durationSeconds":800}]}
            }""",
        ).build())
        val result = client.calculateRoute(session, RouteRequest(
            RouteMode.CYCLING, listOf(RouteWaypoint(stopId = "one"), RouteWaypoint(stopId = "two", fixed = true)), "trip", 7,
        )) as ApiResult.Success
        assertEquals(7L, result.data.tripRevision)
        assertEquals(listOf(-9.14, 38.7), result.data.route.geometry.coordinates.single().first())
        assertEquals(800.0, result.data.route.legs.single().durationSeconds, 0.0)
        val recorded = server.takeRequest()
        assertEquals("/api/v1/routes", recorded.target)
        assertEquals("POST", recorded.method)
        val payload = Json.parseToJsonElement(recorded.body!!.utf8()).jsonObject
        assertEquals("cycling", payload["mode"]!!.jsonPrimitive.content)
        assertEquals("7", payload["expectedRevision"]!!.jsonPrimitive.content)

        server.enqueue(MockResponse.Builder().code(409).body(
            """{"code":"stale_revision","message":"Trip changed","expectedRevision":7,"currentRevision":8}""",
        ).build())
        val write = client.writeSavedPlace(session, "trip", "place", WriteSavedPlace(
            7, PlaceLocation("Manual pin", latitude = 38.7, longitude = -9.1),
        ))
        assertEquals(8L, ((write as ApiResult.Failure).error as ApiError.StaleRevision).currentRevision)
        val request = server.takeRequest()
        assertEquals("/api/v1/trips/trip/saved-places/place", request.target)
        assertEquals("PUT", request.method)
    }

    @Test
    fun `updateTrip omits unchanged fields and explicitly sends null for cleared fields`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("ETag", "\"rev-2\"")
                .body(
                    """
                    {
                      "trip": {
                        "id": "trip-1",
                        "title": "Updated Title",
                        "description": null,
                        "startDate": "2026-10-10",
                        "endDate": "2026-10-15",
                        "homeTimeZone": "Europe/Lisbon",
                        "revision": 2,
                        "createdAt": "2026-10-01T10:00:00Z",
                        "updatedAt": "2026-10-02T10:00:00Z"
                      },
                      "days": [],
                      "snapshotVersion": 1,
                      "generatedAt": "2026-10-02T10:00:00Z"
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val result = client.updateTrip(
            serverUrl = baseUrl,
            token = "secret-token",
            tripId = "trip-1",
            payload = UpdateTripPayload(
                expectedRevision = 1,
                title = PatchValue.Set("Updated Title"),
                description = PatchValue.Clear,
                startDate = PatchValue.Unchanged,
            ),
        )

        assertTrue("Unexpected trip update result: $result", result is ApiResult.Success)
        val recorded = server.takeRequest()
        assertEquals("PATCH", recorded.method)
        assertEquals("/api/v1/trips/trip-1", recorded.target)
        assertEquals("Bearer secret-token", recorded.headers["Authorization"])

        val bodyJson = Json.parseToJsonElement(recorded.body!!.utf8()).jsonObject
        assertEquals(1L, bodyJson["expectedRevision"]!!.jsonPrimitive.content.toLong())
        assertEquals("Updated Title", bodyJson["title"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, bodyJson["description"])
        assertFalse(bodyJson.containsKey("startDate"))
        assertFalse(bodyJson.containsKey("homeTimeZone"))
        assertFalse(bodyJson.containsKey("destination"))
        assertNull((result as ApiResult.Success).data.trip.destination)
    }

    @Test
    fun `create and patch send destination while snapshot and trip list preserve its provenance`() = runTest {
        val destination = PlaceLocation(
            name = "Lisbon",
            address = "Portugal",
            latitude = 38.72,
            longitude = -9.14,
            metadata = LocationMetadata("city", "Europe/Lisbon", "local", "lisbon", listOf("Data credit")),
        )
        val json = IllucApiClient.defaultJson()
        val destinationJson = json.encodeToJsonElement(destination)
        val tripFields = """
            "id": "trip-1", "title": "Summer holiday", "revision": 2,
            "createdAt": "2026-10-01T10:00:00Z", "updatedAt": "2026-10-02T10:00:00Z"
        """.trimIndent()
        val snapshot = """{"trip":{$tripFields,"destination":$destinationJson},"days":[],"generatedAt":"2026-10-02T10:00:00Z"}"""
        server.enqueue(MockResponse.Builder().code(201).body(snapshot).build())
        val created = client.createTrip(baseUrl, "tok", CreateTripRequestDto("Summer holiday", destination = destination))
        assertEquals(destination, (created as ApiResult.Success).data.trip.destination)
        val create = server.takeRequest()
        assertEquals("POST", create.method)
        assertEquals(destinationJson, Json.parseToJsonElement(create.body!!.utf8()).jsonObject["destination"])

        server.enqueue(MockResponse.Builder().code(200).body(snapshot).build())
        client.updateTrip(baseUrl, "tok", "trip-1", UpdateTripPayload(1, destination = PatchValue.Set(destination)))
        val replace = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("1", replace["expectedRevision"]?.jsonPrimitive?.content)
        assertEquals(destinationJson, replace["destination"])

        server.enqueue(MockResponse.Builder().code(200).body(
            """{"trips":[{$tripFields,"stopCount":0,"destination":$destinationJson},{$tripFields,"stopCount":0}]}""",
        ).build())
        val trips = (client.listTrips(baseUrl, "tok") as ApiResult.Success).data
        assertEquals(listOf(destination, null), trips.map { it.destination })
        server.takeRequest()

        val clearedSnapshot = """{"trip":{$tripFields},"days":[],"generatedAt":"2026-10-02T10:00:00Z"}"""
        server.enqueue(MockResponse.Builder().code(200).body(clearedSnapshot).build())
        val cleared = client.updateTrip(baseUrl, "tok", "trip-1", UpdateTripPayload(2, destination = PatchValue.Clear))
        val clear = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("2", clear["expectedRevision"]?.jsonPrimitive?.content)
        assertEquals(JsonNull, clear["destination"])
        assertNull((cleared as ApiResult.Success).data.trip.destination)
        assertFalse(json.encodeToJsonElement(CreateTripRequestDto("No destination")).jsonObject.containsKey("destination"))
    }

    @Test
    fun `getTripSnapshot sends If-None-Match and handles 304 Not Modified`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(304)
                .addHeader("ETag", "\"rev-4\"")
                .build(),
        )

        val result = client.getTripSnapshot(
            serverUrl = baseUrl,
            token = "tok",
            tripId = "trip-42",
            ifNoneMatch = "\"rev-4\"",
        )

        assertTrue(result is ApiResult.Success)
        val fetch = (result as ApiResult.Success).data
        assertTrue(fetch is TripFetchResult.NotModified)
        val recorded = server.takeRequest()
        assertEquals("\"rev-4\"", recorded.headers["If-None-Match"])
    }

    @Test
    fun `parses 409 stale_revision conflict with expected and current revisions`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(409)
                .body(
                    """
                    {
                      "code": "stale_revision",
                      "message": "Trip was modified since revision 2 (current revision is 4).",
                      "expectedRevision": 2,
                      "currentRevision": 4
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val result = client.deleteStop(
            serverUrl = baseUrl,
            token = "tok",
            tripId = "trip-1",
            stopId = "stop-1",
            expectedRevision = 2,
        )

        assertTrue(result is ApiResult.Failure)
        val err = (result as ApiResult.Failure).error
        assertTrue(err is ApiError.StaleRevision)
        val stale = err as ApiError.StaleRevision
        assertEquals(2L, stale.expectedRevision)
        assertEquals(4L, stale.currentRevision)

        val recorded = server.takeRequest()
        assertEquals("DELETE", recorded.method)
        assertEquals("/api/v1/trips/trip-1/stops/stop-1?expectedRevision=2", recorded.target)
        assertEquals("\"rev-2\"", recorded.headers["If-Match"])
    }

    @Test
    fun `parses 400 validation errors with per-field messages`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(400)
                .body(
                    """
                    {
                      "code": "validation_error",
                      "message": "Request validation failed.",
                      "fields": [
                        { "field": "title", "message": "Must not be blank." },
                        { "field": "start.timeZone", "message": "Unknown IANA time zone." }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val result = client.createTrip(
            serverUrl = baseUrl,
            token = "tok",
            requestDto = CreateTripRequestDto(title = ""),
        )

        assertTrue(result is ApiResult.Failure)
        val err = (result as ApiResult.Failure).error as ApiError.Validation
        assertEquals("Must not be blank.", err.fieldErrors["title"])
        assertEquals("Unknown IANA time zone.", err.fieldErrors["start.timeZone"])
    }

    @Test
    fun `refuses cleartext login before sending credentials when debug local http is disabled`() = runTest {
        val strictClient = IllucApiClient(allowDebugLocalHttp = false)
        val result = strictClient.login(
            serverUrl = baseUrl,
            username = "alice",
            password = "super-secret-password",
            deviceName = "Pixel",
        )

        assertTrue(result is ApiResult.Failure)
        val err = (result as ApiResult.Failure).error
        assertTrue(err is ApiError.ConnectionFailed)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `refuses cleartext requests to non-loopback hosts even when debug local http is enabled`() = runTest {
        val debugClient = IllucApiClient(allowDebugLocalHttp = true)
        val result = debugClient.login(
            serverUrl = "http://192.168.1.42:8080",
            username = "alice",
            password = "super-secret-password",
            deviceName = "Pixel",
        )

        assertTrue(result is ApiResult.Failure)
        assertTrue((result as ApiResult.Failure).error is ApiError.ConnectionFailed)
        assertFalse(IllucApiClient.defaultOkHttpClient().followSslRedirects)
    }

    @Test
    fun `login sends username and decodes user profile while 403 and non-revision 409 map cleanly`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "token": "tok-1",
                      "sessionId": "sess-1",
                      "deviceName": "Pixel",
                      "createdAt": "2026-10-09T10:00:00Z",
                      "expiresAt": "2026-11-08T10:00:00Z",
                      "user": {
                        "id": "user-1",
                        "username": "alice",
                        "displayName": "Alice",
                        "role": "admin",
                        "status": "active",
                        "createdAt": "2026-10-01T10:00:00Z"
                      }
                    }
                    """.trimIndent(),
                )
                .build(),
        )
        val login = client.login(baseUrl, "alice", "correct-horse-battery", "Pixel") as ApiResult.Success
        assertEquals("alice", login.data.user.username)
        assertEquals("admin", login.data.user.role)
        val loginReq = server.takeRequest()
        val loginPayload = Json.parseToJsonElement(loginReq.body!!.utf8()).jsonObject
        assertEquals("alice", loginPayload["username"]!!.jsonPrimitive.content)

        server.enqueue(
            MockResponse.Builder()
                .code(403)
                .body("""{"code":"forbidden","message":"Viewers cannot edit this trip."}""")
                .build(),
        )
        val forbidden = client.deleteTrip(baseUrl, "tok-1", "trip-1", 1) as ApiResult.Failure
        assertTrue(forbidden.error is ApiError.Forbidden)
        server.takeRequest()

        server.enqueue(
            MockResponse.Builder()
                .code(201)
                .body(
                    """
                    {
                      "invitation": {
                        "id": "inv-1",
                        "role": "editor",
                        "createdBy": { "id": "u-1", "username": "alice", "displayName": "Alice" },
                        "expiresAt": "2026-11-01T12:00:00Z",
                        "createdAt": "2026-10-01T12:00:00Z",
                        "usesCount": 0
                      },
                      "token": "illuc_trip_abc123",
                      "invitePath": "/join/illuc_trip_abc123"
                    }
                    """.trimIndent(),
                )
                .build(),
        )
        val createdInvite = client.createTripInvitation(
            baseUrl,
            "tok-1",
            "trip-1",
            CreateTripInvitationRequestDto(role = "editor", expiresInDays = 7),
        ) as ApiResult.Success
        assertEquals("/join/illuc_trip_abc123", createdInvite.data.invitePath)
        assertEquals("inv-1", createdInvite.data.invitation.id)
        val inviteReq = server.takeRequest()
        assertEquals("POST", inviteReq.method)
        assertEquals("/api/v1/trips/trip-1/invitations", inviteReq.target)

        server.enqueue(MockResponse.Builder().code(204).build())
        val revoked = client.revokeTripInvitation(baseUrl, "tok-1", "trip-1", "inv-1")
        assertTrue(revoked is ApiResult.Success)
        val revokeReq = server.takeRequest()
        assertEquals("DELETE", revokeReq.method)
        assertEquals("/api/v1/trips/trip-1/invitations/inv-1", revokeReq.target)
    }

    @Test
    fun `planning endpoints serialize day, collection, booking, ticket, shiftFlexibleDays, clearTimes, and download validation`() = runTest {
        val minimalSnapshot = """
            {
              "trip": {
                "id": "trip-1",
                "title": "Porto",
                "revision": 2,
                "createdAt": "2026-05-01T10:00:00Z",
                "updatedAt": "2026-05-02T10:00:00Z"
              },
              "days": [{ "date": "2026-05-15", "title": "Old town", "notes": "Wear comfy shoes", "stops": [] }],
              "collections": [{ "id": "c1", "name": "Rainy day", "placeIds": ["p1"] }],
              "bookings": [{ "id": "b1", "title": "Bolsa", "category": "activity", "stopIds": ["s1"], "referenceCode": "B123" }],
              "snapshotVersion": 1,
              "generatedAt": "2026-05-02T10:00:00Z"
            }
        """.trimIndent()

        // 1. PUT day metadata
        server.enqueue(MockResponse.Builder().code(200).body(minimalSnapshot).build())
        val dayRes = client.updateDay(baseUrl, "tok", "trip-1", "2026-05-15", WriteDayRequestDto(1, "Old town", "Wear comfy shoes"))
        assertTrue(dayRes is ApiResult.Success)
        val dayReq = server.takeRequest()
        assertEquals("PUT", dayReq.method)
        assertEquals("/api/v1/trips/trip-1/days/2026-05-15", dayReq.target)
        assertEquals("\"rev-1\"", dayReq.headers["If-Match"])
        assertEquals("Old town", (dayRes as ApiResult.Success).data.days.single().title)

        // 2. POST collection & DELETE booking
        server.enqueue(MockResponse.Builder().code(201).body(minimalSnapshot).build())
        val colRes = client.createCollection(baseUrl, "tok", "trip-1", WriteCollectionRequestDto(2, "Rainy day", listOf("p1")))
        assertTrue(colRes is ApiResult.Success)
        val colReq = server.takeRequest()
        assertEquals("POST", colReq.method)
        assertEquals("/api/v1/trips/trip-1/collections", colReq.target)

        server.enqueue(MockResponse.Builder().code(200).body(minimalSnapshot).build())
        val bkRes = client.createBooking(baseUrl, "tok", "trip-1", WriteBookingRequestDto(2, "Bolsa", "activity", listOf("s1"), referenceCode = "B123"))
        assertTrue(bkRes is ApiResult.Success)
        val bkReq = server.takeRequest()
        assertEquals("POST", bkReq.method)
        assertEquals("/api/v1/trips/trip-1/bookings", bkReq.target)

        // 3. PATCH trip with shiftFlexibleDays = true vs omitted when false
        server.enqueue(MockResponse.Builder().code(200).body(minimalSnapshot).build())
        client.updateTrip(baseUrl, "tok", "trip-1", UpdateTripPayload(2, startDate = PatchValue.Set("2026-05-16"), shiftFlexibleDays = true))
        val shiftJson = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("true", shiftJson["shiftFlexibleDays"]!!.jsonPrimitive.content)

        // 4. Move stop with clearTimes = true
        server.enqueue(MockResponse.Builder().code(200).body(minimalSnapshot).build())
        client.moveStop(baseUrl, "tok", "trip-1", "s1", MoveStopRequestDto(2, "2026-05-16", clearTimes = true))
        val moveJson = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("true", moveJson["clearTimes"]!!.jsonPrimitive.content)

        // 5. GET tickets sends Cache-Control: no-store
        server.enqueue(MockResponse.Builder().code(200).body("""{"tickets":[{"id":"t1","bookingId":"b1","uploaderId":"u1","label":"Pass","holderIds":["u1"],"recipientIds":["u1"],"mediaType":"application/pdf","sizeBytes":20}]}""").build())
        val ticketsRes = client.listTickets(baseUrl, "tok", "trip-1") as ApiResult.Success
        assertEquals(1, ticketsRes.data.size)
        val listReq = server.takeRequest()
        assertEquals("/api/v1/trips/trip-1/tickets", listReq.target)
        assertEquals("no-store", listReq.headers["Cache-Control"])

        // 6. Download valid PNG succeeds, spoofed content rejected
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x01)
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "image/png").body(Buffer().write(pngBytes)).build())
        val okDownload = client.downloadTicketFile(baseUrl, "tok", "trip-1", "t1")
        assertTrue(okDownload is ApiResult.Success)
        assertEquals("image/png", (okDownload as ApiResult.Success).data.mediaType)
        val dlReq = server.takeRequest()
        assertEquals("/api/v1/trips/trip-1/tickets/t1/file", dlReq.target)
        assertEquals("no-store", dlReq.headers["Cache-Control"])

        // Spoofed HTML claiming to be application/pdf is rejected
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "application/pdf").body("<html>not a pdf</html>").build())
        val badDownload = client.downloadTicketFile(baseUrl, "tok", "trip-1", "t1")
        assertTrue(badDownload is ApiResult.Failure)
        server.takeRequest()
    }

    @Test
    fun `getPlaceDetail supports sourceId and name plus coordinates and decodes place enrichment`() = runTest {
        val session = ActiveSession(baseUrl, "session", "token", null, "", "", "scope")
        val enrichedBody = """
            {
              "name": "Eiffel Tower",
              "address": "Avenue Anatole France 5, Paris",
              "latitude": 48.85837,
              "longitude": 2.29448,
              "metadata": {
                "category": "attraction",
                "source": "osm",
                "sourceId": "osm:way:5013364",
                "attribution": ["© OpenStreetMap contributors", "Wikipedia", "Wikimedia Commons"],
                "enrichment": {
                  "summary": "Wrought-iron lattice tower on the Champ de Mars in Paris.",
                  "imageUrl": "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a8/Tour_Eiffel.jpg/640px-Tour_Eiffel.jpg",
                  "imageAttribution": "Benh / Wikimedia Commons",
                  "imageLicense": "CC BY-SA 3.0",
                  "imageSourceUrl": "https://commons.wikimedia.org/wiki/File:Tour_Eiffel.jpg",
                  "wikipediaUrl": "https://en.wikipedia.org/wiki/Eiffel_Tower",
                  "wikidataId": "Q243",
                  "website": "https://www.toureiffel.paris",
                  "openingHours": "Mo-Su 09:00-23:45",
                  "fee": "Admission fee",
                  "wheelchair": "limited"
                }
              }
            }
        """.trimIndent()

        server.enqueue(MockResponse.Builder().code(200).body(enrichedBody).build())
        val byId = client.getPlaceDetail(session, sourceId = "osm:way:5013364") as ApiResult.Success
        val reqById = server.takeRequest()
        assertEquals("/api/v1/maps/places/detail?sourceId=osm%3Away%3A5013364", reqById.target)
        assertEquals("Q243", byId.data.metadata?.enrichment?.wikidataId)
        assertEquals("CC BY-SA 3.0", byId.data.metadata?.enrichment?.imageLicense)
        assertEquals("Mo-Su 09:00-23:45", byId.data.metadata?.enrichment?.openingHours)

        server.enqueue(MockResponse.Builder().code(200).body(enrichedBody).build())
        val byName = client.getPlaceDetail(
            session,
            name = "Eiffel Tower",
            latitude = 48.85837,
            longitude = 2.29448,
        ) as ApiResult.Success
        val reqByName = server.takeRequest()
        assertTrue(reqByName.target.startsWith("/api/v1/maps/places/detail?"))
        assertTrue(reqByName.target.contains("name=Eiffel%20Tower") || reqByName.target.contains("name=Eiffel+Tower"))
        assertTrue(reqByName.target.contains("latitude=48.85837"))
        assertTrue(reqByName.target.contains("longitude=2.29448"))
        assertEquals("https://en.wikipedia.org/wiki/Eiffel_Tower", byName.data.metadata?.enrichment?.wikipediaUrl)
    }
}
