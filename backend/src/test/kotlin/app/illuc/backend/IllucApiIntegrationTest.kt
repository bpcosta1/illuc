package app.illuc.backend

import app.illuc.backend.auth.AuthService
import app.illuc.backend.auth.LoginRequest
import app.illuc.backend.auth.LoginResponse
import app.illuc.backend.auth.SessionInfo
import app.illuc.backend.auth.SessionListResponse
import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.http.HealthResponse
import app.illuc.backend.http.ServerInfoResponse
import app.illuc.backend.itinerary.BookingReferenceInput
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.ReorderDayStopsRequest
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.maps.AddSavedPlaceToItineraryRequest
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.MapSearchResponse
import app.illuc.backend.maps.MapsConfig
import app.illuc.backend.maps.RouteMode
import app.illuc.backend.maps.RouteRequest
import app.illuc.backend.maps.RouteResponse
import app.illuc.backend.maps.RouteWaypoint
import app.illuc.backend.maps.SaveRouteRequest
import app.illuc.backend.maps.SavedPlace
import app.illuc.backend.maps.SavedPlaceMutation
import app.illuc.backend.maps.SavedPlaces
import app.illuc.backend.maps.SavedRoute
import app.illuc.backend.maps.SavedRouteMutation
import app.illuc.backend.maps.SavedRoutes
import app.illuc.backend.maps.WriteSavedPlaceRequest
import app.illuc.backend.trips.AllTripsSnapshotResponse
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TripListResponse
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.updates.GitHubRelease
import app.illuc.backend.updates.GitHubReleaseAsset
import app.illuc.backend.updates.ReleaseFeedClient
import app.illuc.backend.updates.UpdateCheckStatus
import app.illuc.backend.updates.UpdateService
import app.illuc.backend.updates.UpdateStatus
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.testcontainers.postgresql.PostgreSQLContainer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.serialization.json.jsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class IllucApiIntegrationTest {
    companion object {
        private val postgres = PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("illuc_test")
            .withUsername("illuc")
            .withPassword("illuc_test_pw")

        private lateinit var database: Database
        private lateinit var webDir: Path
        private lateinit var config: AppConfig

        @JvmStatic
        @BeforeAll
        fun setUpAll() {
            postgres.start()
            webDir = Files.createDirectory(Files.createTempDirectory("illuc-web-test").resolve("web"))
            Files.writeString(
                webDir.resolve("index.html"),
                "<!doctype html><html><body><div id=\"root\">Illuc SPA</div></body></html>",
            )
            Files.createDirectories(webDir.resolve("assets"))
            Files.writeString(
                webDir.resolve("assets/app-abc123.js"),
                "console.log('illuc');",
            )
            // Sibling file outside webDir to verify path traversal protection.
            Files.writeString(webDir.parent.resolve("illuc-outside-secret.txt"), "top-secret")

            config = AppConfig(
                host = "127.0.0.1",
                port = 8080,
                jdbcDatabaseUrl = postgres.jdbcUrl,
                dbUser = postgres.username,
                dbPassword = postgres.password,
                dbMaxPoolSize = 5,
                instancePassword = "correct-horse-battery-staple",
                sessionTtlDays = 30,
                webDir = webDir,
                trustForwardedHeaders = false,
            )
            database = Database.connect(config)
            database.migrate()
        }

        @JvmStatic
        @AfterAll
        fun tearDownAll() {
            if (::database.isInitialized) {
                database.close()
            }
            if (::webDir.isInitialized) {
                webDir.parent.toFile().deleteRecursively()
            }
            postgres.stop()
        }
    }

    @BeforeEach
    fun cleanDatabase() {
        database.inTransaction { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("TRUNCATE TABLE stop_bookings, itinerary_stops, trips, sessions CASCADE")
            }
        }
    }

    private fun withIllucApp(
        appConfig: AppConfig = config,
        block: suspend ApplicationTestBuilder.(HttpClient) -> Unit,
    ) = testApplication {
        application {
            illucModule(config = appConfig, database = database)
        }
        val client = createClient {
            install(ContentNegotiation) {
                json(AppJson)
            }
        }
        block(client)
    }

    private suspend fun login(client: HttpClient, deviceName: String = "Test Laptop"): LoginResponse {
        val response = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(password = config.instancePassword, deviceName = deviceName))
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return response.body()
    }

    @Test
    fun `health and discovery info endpoints work without authentication`() = withIllucApp { client ->
        val healthResp = client.get("/health")
        assertEquals(HttpStatusCode.OK, healthResp.status)
        val health = healthResp.body<HealthResponse>()
        assertEquals("ok", health.status)
        assertEquals("ok", health.database)
        assertEquals(AppConfig.APP_VERSION, health.version)

        val infoResp = client.get("/api/v1/info")
        assertEquals(HttpStatusCode.OK, infoResp.status)
        val info = infoResp.body<ServerInfoResponse>()
        assertEquals("Illuc", info.name)
        assertEquals(listOf("v1"), info.apiVersions)
        assertEquals("instance_password", info.authMode)
        assertTrue(info.singleHousehold)
    }

    @Test
    fun `login issues hashed bearer token, supports session listing, and revokes on logout or delete`() = withIllucApp { client ->
        // Unauthenticated request rejected.
        val unauth = client.get("/api/v1/trips")
        assertEquals(HttpStatusCode.Unauthorized, unauth.status)
        assertEquals("unauthorized", unauth.body<ApiErrorResponse>().code)

        // Wrong password rejected.
        val badLogin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(password = "wrong-password"))
        }
        assertEquals(HttpStatusCode.Unauthorized, badLogin.status)
        assertEquals("invalid_credentials", badLogin.body<ApiErrorResponse>().code)

        // Two valid logins.
        val laptop = login(client, "ThinkPad")
        val phone = login(client, "Pixel 9")
        assertTrue(laptop.token.startsWith("illuc_"))
        assertNotEquals(laptop.token, phone.token)

        // Verify database stores SHA-256 hash only, never plaintext token.
        val storedHash = database.withConnection { conn ->
            conn.prepareStatement("SELECT token_hash FROM sessions WHERE id = ?").use { stmt ->
                stmt.setObject(1, UUID.fromString(laptop.sessionId))
                stmt.executeQuery().use { rs ->
                    assertTrue(rs.next())
                    rs.getString("token_hash")
                }
            }
        }
        assertEquals(AuthService.sha256Hex(laptop.token), storedHash)
        assertNotEquals(laptop.token, storedHash)

        // Inspect current session and list all sessions.
        val currentResp = client.get("/api/v1/auth/session") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.OK, currentResp.status)
        val current = currentResp.body<SessionInfo>()
        assertEquals(laptop.sessionId, current.sessionId)
        assertEquals("ThinkPad", current.deviceName)
        assertTrue(current.current)

        val sessionsResp = client.get("/api/v1/auth/sessions") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.OK, sessionsResp.status)
        val sessions = sessionsResp.body<SessionListResponse>().sessions
        assertEquals(2, sessions.size)

        // Revoke phone session remotely from laptop.
        val revokePhone = client.delete("/api/v1/auth/sessions/${phone.sessionId}") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.NoContent, revokePhone.status)

        val phoneAfterRevoke = client.get("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer ${phone.token}")
        }
        assertEquals(HttpStatusCode.Unauthorized, phoneAfterRevoke.status)

        // Logout laptop session and verify it stops working immediately.
        val logoutResp = client.post("/api/v1/auth/logout") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.NoContent, logoutResp.status)

        val laptopAfterLogout = client.get("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.Unauthorized, laptopAfterLogout.status)
    }

    @Test
    fun `trips CRUD, ETag conditional reads, validation, and stale edit conflict handling`() = withIllucApp { client ->
        val token = login(client).token

        // Validation failure on create.
        val invalidCreate = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateTripRequest(
                    title = "   ",
                    startDate = "2026-10-20",
                    endDate = "2026-10-10",
                    homeTimeZone = "Not/AZone",
                ),
            )
        }
        assertEquals(HttpStatusCode.BadRequest, invalidCreate.status)
        val validationError = invalidCreate.body<ApiErrorResponse>()
        assertEquals("validation_error", validationError.code)
        val errorFields = validationError.fields.orEmpty().map { it.field }.toSet()
        assertTrue("title" in errorFields)
        assertTrue("endDate" in errorFields)
        assertTrue("homeTimeZone" in errorFields)

        // Create trip.
        val createResp = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateTripRequest(
                    title = "Japan Autumn",
                    description = "Tokyo and Kyoto",
                    startDate = "2026-10-10",
                    endDate = "2026-10-24",
                    homeTimeZone = "Europe/Lisbon",
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, createResp.status)
        assertEquals("\"rev-1\"", createResp.headers[HttpHeaders.ETag])
        val created = createResp.body<TripSnapshot>()
        val tripId = created.trip.id
        assertEquals(1L, created.trip.revision)
        assertTrue(created.days.isEmpty())

        // Conditional GET returns 304 when unchanged.
        val notModified = client.get("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.IfNoneMatch, "\"rev-1\"")
        }
        assertEquals(HttpStatusCode.NotModified, notModified.status)

        // Partial PATCH clears description with explicit null while preserving startDate/endDate.
        val patchResp = client.patch("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision": 1, "title": "Japan Autumn 2026", "description": null}""")
        }
        assertEquals(HttpStatusCode.OK, patchResp.status)
        val patched = patchResp.body<TripSnapshot>()
        assertEquals(2L, patched.trip.revision)
        assertEquals("Japan Autumn 2026", patched.trip.title)
        assertNull(patched.trip.description)
        assertEquals("2026-10-10", patched.trip.startDate)
        assertEquals("2026-10-24", patched.trip.endDate)

        // Stale PATCH with revision 1 returns 409 Conflict with revision details.
        val stalePatch = client.patch("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision": 1, "title": "Stale Edit"}""")
        }
        assertEquals(HttpStatusCode.Conflict, stalePatch.status)
        val conflict = stalePatch.body<ApiErrorResponse>()
        assertEquals("stale_revision", conflict.code)
        assertEquals(1L, conflict.expectedRevision)
        assertEquals(2L, conflict.currentRevision)

        // Delete with stale revision fails with 409; missing revision fails with 400; current revision succeeds with 204.
        val missingRevDelete = client.delete("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.BadRequest, missingRevDelete.status)

        val staleDelete = client.delete("/api/v1/trips/$tripId?expectedRevision=1") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.Conflict, staleDelete.status)

        val okDelete = client.delete("/api/v1/trips/$tripId?expectedRevision=2") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.NoContent, okDelete.status)

        val afterDelete = client.get("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.NotFound, afterDelete.status)
        val notFoundBody = afterDelete.body<ApiErrorResponse>()
        assertEquals("not_found", notFoundBody.code)
        assertTrue(notFoundBody.message.contains(tripId))
    }

    @Test
    fun `trip destination persists in reads and supports legacy writes, replacements and clear`() = withIllucApp { client ->
        val bearer = "Bearer ${login(client).token}"
        val destination = Location(
            name = "Lisbon",
            address = "Portugal",
            latitude = 38.7223,
            longitude = -9.1393,
            metadata = LocationMetadata(
                timeZone = "Europe/Lisbon",
                source = "Fixture Gazetteer",
                sourceId = "lisbon",
                attribution = listOf("Fixture attribution"),
            ),
        )
        val legacy = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"title":"Legacy trip"}""")
        }
        assertEquals(HttpStatusCode.Created, legacy.status)
        assertFalse("destination" in AppJson.parseToJsonElement(legacy.bodyAsText()).jsonObject.getValue("trip").jsonObject)

        val created = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Portugal holiday", destination = destination))
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val snapshot = created.body<TripSnapshot>()
        val path = "/api/v1/trips/${snapshot.trip.id}"
        assertEquals(destination, snapshot.trip.destination)
        assertNull(snapshot.trip.homeTimeZone)
        assertTrue(snapshot.days.isEmpty())

        suspend fun read(path: String) = client.get(path) { header(HttpHeaders.Authorization, bearer) }
        suspend fun edit(body: String) = client.patch(path) {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(body)
        }

        assertEquals(destination, read(path).body<TripSnapshot>().trip.destination)
        assertEquals(destination, read("$path/snapshot").body<TripSnapshot>().trip.destination)
        val offline = read("/api/v1/snapshot").body<AllTripsSnapshotResponse>()
        assertEquals(1, offline.snapshotVersion)
        assertEquals(destination, offline.trips.single { it.trip.id == snapshot.trip.id }.trip.destination)
        val summaries = read("/api/v1/trips").body<TripListResponse>().trips
        assertEquals(destination, summaries.single { it.id == snapshot.trip.id }.destination)
        assertNull(summaries.single { it.title == "Legacy trip" }.destination)

        val unrelated = edit("""{"expectedRevision":1,"title":"Updated by a legacy client"}""")
        assertEquals(HttpStatusCode.OK, unrelated.status)
        assertEquals(destination, unrelated.body<TripSnapshot>().trip.destination)

        val invalid = edit("""{"expectedRevision":2,"destination":{"name":"Unknown"}}""")
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        assertTrue(invalid.body<ApiErrorResponse>().fields.orEmpty().any { it.field == "destination" })

        val replacement = Location(name = "Null Island", latitude = 0.0, longitude = 0.0)
        val replaced = edit("""{"expectedRevision":2,"destination":${AppJson.encodeToString(replacement)}}""")
        assertEquals(HttpStatusCode.OK, replaced.status)
        assertEquals(replacement, replaced.body<TripSnapshot>().trip.destination)
        assertEquals(HttpStatusCode.Conflict, edit("""{"expectedRevision":2,"destination":null}""").status)
        assertEquals(replacement, read(path).body<TripSnapshot>().trip.destination)

        val cleared = edit("""{"expectedRevision":3,"destination":null}""")
        assertEquals(HttpStatusCode.OK, cleared.status)
        assertEquals("\"rev-4\"", cleared.headers[HttpHeaders.ETag])
        val reloaded = AppJson.parseToJsonElement(read("$path/snapshot").bodyAsText()).jsonObject
        assertFalse("destination" in reloaded.getValue("trip").jsonObject)
    }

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
        assertEquals(1, allSnapshot.snapshotVersion)
        assertEquals(1, allSnapshot.trips.size)
        assertEquals(trip.id, allSnapshot.trips.first().trip.id)
        assertEquals(2, allSnapshot.trips.first().days.sumOf { it.stops.size })
    }

    @Test
    fun `SPA serves index for deep links, serves static assets, blocks traversal, and returns JSON 404 for unknown API paths`() = withIllucApp { client ->
        // Root serves index.html.
        val root = client.get("/")
        assertEquals(HttpStatusCode.OK, root.status)
        assertTrue(root.bodyAsText().contains("Illuc SPA"))
        assertEquals("no-cache", root.headers[HttpHeaders.CacheControl])

        // Deep link serves index.html.
        val deepLink = client.get("/trips/12345/itinerary")
        assertEquals(HttpStatusCode.OK, deepLink.status)
        assertTrue(deepLink.bodyAsText().contains("Illuc SPA"))

        // Existing static asset served directly with immutable cache header.
        val asset = client.get("/assets/app-abc123.js")
        assertEquals(HttpStatusCode.OK, asset.status)
        assertTrue(asset.bodyAsText().contains("console.log('illuc')"))
        assertTrue(asset.headers[HttpHeaders.CacheControl]?.contains("immutable") == true)

        // Missing asset under /assets/ returns 404 (not index.html).
        val missingAsset = client.get("/assets/missing-bundle.js")
        assertEquals(HttpStatusCode.NotFound, missingAsset.status)
        assertFalse(missingAsset.bodyAsText().contains("Illuc SPA"))

        // Traversal attempt never serves files outside WEB_DIR.
        val traversal = client.get("/../illuc-outside-secret.txt")
        assertFalse(traversal.bodyAsText().contains("top-secret"))

        // Unknown API routes return JSON 404 across methods, never index.html.
        for (path in listOf("/api", "/api/v1/does-not-exist", "/api/v2/trips")) {
            val getResp = client.get(path)
            assertEquals(HttpStatusCode.NotFound, getResp.status, "Expected 404 for GET $path")
            assertEquals("not_found", getResp.body<ApiErrorResponse>().code)
            assertFalse(getResp.bodyAsText().contains("Illuc SPA"))
        }

        val postUnknown = client.post("/api/v1/does-not-exist") {
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        assertEquals(HttpStatusCode.NotFound, postUnknown.status)
        assertEquals("not_found", postUnknown.body<ApiErrorResponse>().code)

        // Wrong HTTP method on an existing API path returns JSON 405.
        val wrongMethod = client.put("/api/v1/info")
        assertEquals(HttpStatusCode.MethodNotAllowed, wrongMethod.status)
        assertEquals("method_not_allowed", wrongMethod.body<ApiErrorResponse>().code)
    }

    @Test
    fun `malformed JSON, invalid UUIDs, missing WEB_DIR, and degraded health behave predictably`() = withIllucApp { client ->
        val token = login(client).token

        val badJson = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("{invalid-json")
        }
        assertEquals(HttpStatusCode.BadRequest, badJson.status)
        assertEquals("invalid_json", badJson.body<ApiErrorResponse>().code)

        val badUuid = client.get("/api/v1/trips/not-a-uuid") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.BadRequest, badUuid.status)
        assertEquals("invalid_parameter", badUuid.body<ApiErrorResponse>().code)

        // Verify degraded /health returns 503 and missing WEB_DIR returns clean 404.
        val closedDb = Database.connect(config)
        closedDb.close()
        testApplication {
            application {
                illucModule(
                    config = config.copy(webDir = webDir.resolve("does-not-exist")),
                    database = closedDb,
                )
            }
            val degradedClient = createClient {
                install(ContentNegotiation) {
                    json(AppJson)
                }
            }
            val degradedHealth = degradedClient.get("/health")
            assertEquals(HttpStatusCode.ServiceUnavailable, degradedHealth.status)
            val healthBody = degradedHealth.body<HealthResponse>()
            assertEquals("degraded", healthBody.status)
            assertEquals("error", healthBody.database)

            val missingSpa = degradedClient.get("/")
            assertEquals(HttpStatusCode.NotFound, missingSpa.status)
            assertEquals("web_assets_unavailable", missingSpa.body<ApiErrorResponse>().code)
        }
    }

    @Test
    fun `updates endpoint requires authentication, defaults to disabled in tests, and serves cached release status`() = testApplication {
        // 1. Default test config has ILLUC_UPDATE_REPOSITORY unset -> disabled, no network calls.
        application {
            illucModule(config = config, database = database)
        }
        val client = createClient {
            install(ContentNegotiation) {
                json(AppJson)
            }
        }

        val unauth = client.get("/api/v1/updates")
        assertEquals(HttpStatusCode.Unauthorized, unauth.status)
        assertEquals("unauthorized", unauth.body<ApiErrorResponse>().code)

        val token = login(client, "Update Check Device").token
        val disabledResp = client.get("/api/v1/updates") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, disabledResp.status)
        assertEquals("no-store", disabledResp.headers[HttpHeaders.CacheControl])
        val disabledJson = AppJson.parseToJsonElement(disabledResp.bodyAsText()).jsonObject
        assertEquals(setOf("installedVersion", "status", "channel", "pinned"), disabledJson.keys)
        val disabledStatus = disabledResp.body<UpdateStatus>()
        assertEquals(UpdateCheckStatus.DISABLED, disabledStatus.status)
        assertEquals("unknown", disabledStatus.channel)
        assertTrue(disabledStatus.pinned)
        assertNull(disabledStatus.latestVersion)
        assertNull(disabledStatus.releaseUrl)
        assertNull(disabledStatus.checkedAt)
    }

    @Test
    fun `updates endpoint transitions from checking to cached available without per-request fetches`() = testApplication {
        val gate = CompletableDeferred<Unit>()
        val fetchCount = AtomicInteger(0)
        val fixedClock = Clock.fixed(Instant.parse("2026-12-23T12:00:00Z"), ZoneOffset.UTC)
        val fixtureClient = object : ReleaseFeedClient {
            override suspend fun fetchReleases(repository: String): List<GitHubRelease> {
                fetchCount.incrementAndGet()
                gate.await()
                return listOf(
                    GitHubRelease(
                        tagName = "v2.0.0",
                        publishedAt = "2026-12-22T09:00:00Z",
                        htmlUrl = "https://github.com/example/illuc/releases/tag/v2.0.0",
                        assets = listOf(GitHubReleaseAsset(name = UpdateService.VERSION_ASSET_NAME, state = "uploaded")),
                    ),
                    GitHubRelease(
                        tagName = "v1.3.2",
                        publishedAt = "2026-12-21T09:00:00Z",
                        htmlUrl = "https://github.com/example/illuc/releases/tag/v1.3.2",
                        assets = listOf(GitHubReleaseAsset(name = UpdateService.VERSION_ASSET_NAME, state = "uploaded")),
                    ),
                    GitHubRelease(
                        tagName = "v1.4.0",
                        publishedAt = "2026-12-23T09:00:00Z",
                        htmlUrl = "https://github.com/example/illuc/releases/tag/v1.4.0",
                        assets = emptyList(), // Not yet built (missing illuc-version.json)
                    ),
                )
            }
        }

        application {
            illucModule(
                config = config.copy(
                    appVersion = "1.2.0",
                    updateRepository = "example/illuc",
                    updateChecksEnabled = true,
                    imageReference = "ghcr.io/example/illuc:1",
                ),
                database = database,
                clock = fixedClock,
                releaseFeedClient = fixtureClient,
                updateCheckInterval = Duration.ofHours(24),
            )
        }
        val client = createClient {
            install(ContentNegotiation) {
                json(AppJson)
            }
        }
        val token = login(client, "Updater").token

        // While initial check is suspended, endpoint immediately returns checking without blocking.
        val checkingResp = client.get("/api/v1/updates") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, checkingResp.status)
        val checking = checkingResp.body<UpdateStatus>()
        assertEquals(UpdateCheckStatus.CHECKING, checking.status)
        assertEquals("1.2.0", checking.installedVersion)
        assertEquals("1", checking.channel)
        assertFalse(checking.pinned)
        assertNull(checking.latestVersion)
        assertNull(checking.checkedAt)

        // Release the fixture response and poll cached endpoint until startup check finishes.
        gate.complete(Unit)
        var resolved = checking
        val deadline = System.currentTimeMillis() + 2000
        while (resolved.status == UpdateCheckStatus.CHECKING && System.currentTimeMillis() < deadline) {
            delay(15)
            resolved = client.get("/api/v1/updates") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }.body()
        }

        assertEquals(UpdateCheckStatus.AVAILABLE, resolved.status)
        assertEquals("1.2.0", resolved.installedVersion)
        assertEquals("1.3.2", resolved.latestVersion)
        assertEquals("1", resolved.channel)
        assertFalse(resolved.pinned)
        assertEquals("https://github.com/example/illuc/releases/tag/v1.3.2", resolved.releaseUrl)
        assertEquals("2026-12-23T12:00:00Z", resolved.checkedAt)

        // Multiple user requests must serve cached state with zero extra feed fetches.
        repeat(3) {
            val cached = client.get("/api/v1/updates") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }.body<UpdateStatus>()
            assertEquals(resolved, cached)
        }
        assertEquals(1, fetchCount.get())
    }
    @Test
    fun `maps default to keyless OSM lookup with public style, durable manual pins, and disabled routing`() = withIllucApp { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/maps/config").status)
        val token = login(client).token
        val bearer = "Bearer $token"

        val configResponse = client.get("/api/v1/maps/config") { header(HttpHeaders.Authorization, bearer) }
        assertEquals("private, no-store", configResponse.headers[HttpHeaders.CacheControl])
        val maps = configResponse.body<MapsConfig>()
        assertEquals(MapConfig.OPENFREEMAP_STYLE, maps.style.url)
        assertTrue(maps.capabilities.manualPins)
        assertTrue(maps.capabilities.geocoding)
        assertTrue(maps.capabilities.autocomplete)
        assertTrue(maps.capabilities.reverseGeocoding)
        assertTrue(maps.capabilities.places)
        assertTrue(maps.capabilities.placeDetails)
        assertFalse(maps.capabilities.routing)
        assertFalse(maps.capabilities.optimizationPreview)

        for (invalid in listOf(
            "/api/v1/maps/autocomplete?q=L",
            "/api/v1/maps/geocode?q=Lisbon&limit=100",
            "/api/v1/maps/reverse?latitude=NaN&longitude=0",
            "/api/v1/maps/places?category=food&west=170&south=0&east=-170&north=1",
            "/api/v1/maps/places?category=food&latitude=0&longitude=0&radiusMeters=0",
        )) {
            val response = client.get(invalid) { header(HttpHeaders.Authorization, bearer) }
            assertEquals(HttpStatusCode.BadRequest, response.status, invalid)
            assertEquals("validation_error", response.body<ApiErrorResponse>().code)
        }
        val routeRequest = RouteRequest(RouteMode.WALKING, listOf(RouteWaypoint(0.0, 0.0), RouteWaypoint(0.0, 1.0)))
        val unavailableRoute = client.post("/api/v1/routes") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(routeRequest)
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, unavailableRoute.status)
        val oversized = client.post("/api/v1/routes") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(" ".repeat(65_537))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, oversized.status)

        suspend fun createTrip(title: String) = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title))
        }.body<TripSnapshot>()

        val trip = createTrip("Lisbon")
        val other = createTrip("Porto")
        val base = "/api/v1/trips/${trip.trip.id}"
        val placeLocation = Location(
            name = "Miradouro",
            address = "Alfama",
            latitude = 38.711,
            longitude = -9.13,
            metadata = LocationMetadata("sights", "Europe/Lisbon", "fixture", "point-17", listOf("Fixture attribution")),
        )
        val createdResponse = client.post("$base/saved-places") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(1, placeLocation, "Sunset"))
        }
        assertEquals(HttpStatusCode.Created, createdResponse.status)
        assertEquals("\"rev-2\"", createdResponse.headers[HttpHeaders.ETag])
        val created = createdResponse.body<SavedPlaceMutation>()
        val place = created.savedPlace
        val path = "$base/saved-places/${place.id}"
        assertEquals(listOf(place), created.snapshot.savedPlaces)
        assertTrue(created.snapshot.days.isEmpty())
        assertEquals(place, client.get(path) { header(HttpHeaders.Authorization, bearer) }.body<SavedPlace>())
        assertEquals(listOf(place), client.get("$base/saved-places") {
            header(HttpHeaders.Authorization, bearer)
        }.body<SavedPlaces>().savedPlaces)
        val wrongTrip = client.get("/api/v1/trips/${other.trip.id}/saved-places/${place.id}") {
            header(HttpHeaders.Authorization, bearer)
        }
        assertEquals(HttpStatusCode.NotFound, wrongTrip.status)

        val add = client.post("$path/add-to-itinerary") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(AddSavedPlaceToItineraryRequest(2, "2026-03-16", category = StopCategory.ACTIVITY))
        }.body<StopMutationResponse>()
        assertEquals(placeLocation, add.stop.location)
        assertEquals("Sunset", add.stop.notes)
        assertEquals(listOf(place), add.snapshot.savedPlaces)
        assertEquals(3L, add.snapshot.trip.revision)
        assertNotEquals(place.id, add.stop.id)

        suspend fun replace(revision: Long) = client.put(path) {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(revision, placeLocation.copy(name = "Lookout")))
        }
        assertEquals(HttpStatusCode.Conflict, replace(2).status)
        val updated = replace(3).body<SavedPlaceMutation>()
        assertEquals("Lookout", updated.savedPlace.location.name)
        assertNull(updated.savedPlace.notes)
        assertEquals(place.createdAt, updated.savedPlace.createdAt)
        assertEquals(4L, updated.snapshot.trip.revision)
        val cached = client.get(base) {
            header(HttpHeaders.Authorization, bearer)
            header(HttpHeaders.IfNoneMatch, "\"rev-4\"")
        }
        assertEquals(HttpStatusCode.NotModified, cached.status)
        val offline = client.get("/api/v1/snapshot") {
            header(HttpHeaders.Authorization, bearer)
        }.body<AllTripsSnapshotResponse>().trips.first { it.trip.id == trip.trip.id }
        assertEquals(listOf(updated.savedPlace), offline.savedPlaces)
        assertEquals(placeLocation, offline.days.single().stops.single().location)
        assertEquals(1, offline.snapshotVersion)

        val deleted = client.delete(path) {
            header(HttpHeaders.Authorization, bearer)
            header(HttpHeaders.IfMatch, "\"rev-4\"")
        }.body<TripSnapshot>()
        assertEquals(5L, deleted.trip.revision)
        assertTrue(deleted.savedPlaces.isEmpty())
        assertEquals(placeLocation, deleted.days.single().stops.single().location)

        val legacyEdit = client.patch("$base/stops/${add.stop.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":5,"location":{"name":"Renamed","latitude":38.711,"longitude":-9.13}}""")
        }.body<StopMutationResponse>()
        assertEquals("Renamed", legacyEdit.stop.location?.name)
        assertEquals(placeLocation.metadata, legacyEdit.stop.location?.metadata)
    }

    @Test
    fun `local gateways provide route previews without moving timed or booked stops and saved routes read offline`() {
        MapProviderFixture { exchange, query ->
            when (exchange.requestURI.path) {
                "/v1/geocode/reverse" -> exchange.reply(200, lisbonFeature())
                "/v1/routing" -> {
                    val waypoints = query.getValue("waypoints")
                    val seconds = if (waypoints.startsWith("0.0,0.0|0.0,1.0")) 15 else 30
                    exchange.reply(200, routeFixture(waypoints, seconds))
                }
                else -> exchange.reply(500)
            }
        }.use { provider ->
            val fixtureConfig = config.copy(maps = MapConfig.fromEnv(mapOf(
                "ILLUC_MAP_STYLE_MODE" to "disabled",
                "ILLUC_MAP_GEOCODER" to "local",
                "ILLUC_MAP_LOCAL_GEOCODER_URL" to provider.url,
                "ILLUC_MAP_PLACES" to "disabled",
                "ILLUC_MAP_ROUTER" to "local",
                "ILLUC_MAP_LOCAL_ROUTER_URL" to provider.url,
            )))
            withIllucApp(fixtureConfig) { client ->
                val bearer = "Bearer ${login(client).token}"
                val config = client.get("/api/v1/maps/config") { header(HttpHeaders.Authorization, bearer) }.body<MapsConfig>()
                assertEquals("disabled", config.style.mode)
                assertTrue(config.capabilities.routing)
                assertFalse(config.capabilities.places)
                val reverse = client.get("/api/v1/maps/reverse?latitude=38.72&longitude=-9.13") {
                    header(HttpHeaders.Authorization, bearer)
                }.body<MapSearchResponse>().results.single()
                assertEquals("Europe/Lisbon", reverse.metadata?.timeZone)

                val trip = client.post("/api/v1/trips") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(CreateTripRequest("Documented stop order"))
                }.body<TripSnapshot>()
                val base = "/api/v1/trips/${trip.trip.id}"
                val day = "2026-10-12"
                suspend fun createStop(revision: Long, name: String, lon: Double): StopMutationResponse =
                    client.post("$base/stops") {
                        header(HttpHeaders.Authorization, bearer)
                        contentType(ContentType.Application.Json)
                        setBody(CreateStopRequest(
                            expectedRevision = revision,
                            dayDate = day,
                            title = name,
                            start = if (name == "Timed") LocalMoment(day, "10:00", "Europe/Lisbon") else null,
                            location = Location(name, latitude = 0.0, longitude = lon),
                            bookings = if (name == "Booked") listOf(BookingReferenceInput(referenceCode = "PRIVATE-CODE")) else emptyList(),
                        ))
                    }.body()

                val timed = createStop(1, "Timed", 3.0).stop
                val booked = createStop(2, "Booked", 6.0).stop
                val coordinates = listOf(0, 2, 1, 3, 5, 4, 6, 8, 7, 9)
                val waypoints = coordinates.map { lon ->
                    when (lon) {
                        3 -> RouteWaypoint(stopId = timed.id)
                        6 -> RouteWaypoint(stopId = booked.id)
                        else -> RouteWaypoint(0.0, lon.toDouble())
                    }
                }
                val request = RouteRequest(RouteMode.WALKING, waypoints, trip.trip.id, 3, optimize = true)
                val result = client.post("/api/v1/routes") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(request)
                }.body<RouteResponse>()
                assertEquals(waypoints.indices.toList(), result.route.order)
                assertEquals(listOf(0, 2, 1, 3, 5, 4, 6, 8, 7, 9), result.optimizationPreview?.order)
                assertEquals(3L, result.tripRevision)
                assertEquals(3, result.route.legs[2].toIndex)
                assertEquals(listOf(2.0, 0.0), result.route.geometry.coordinates[0][1])
                assertEquals(listOf("Route fixture data"), result.route.attribution)
                assertEquals(3, provider.requests.size)
                assertTrue(provider.requests.all { (_, params) ->
                    "apiKey" !in params && params.values.none { "PRIVATE-CODE" in it || timed.id in it || booked.id in it }
                })

                val savedResponse = client.post("$base/saved-routes") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(SaveRouteRequest("Walk", 3, request.copy(optimize = false)))
                }
                assertEquals(HttpStatusCode.Created, savedResponse.status)
                val saved = savedResponse.body<SavedRouteMutation>()
                assertEquals(4L, saved.snapshot.trip.revision)
                assertEquals(result.route, saved.savedRoute.route)
                assertTrue(saved.savedRoute.waypoints[3].fixed)
                assertTrue(saved.savedRoute.waypoints[6].fixed)
                assertEquals(6.0, saved.savedRoute.waypoints[6].longitude)
                val list = client.get("$base/saved-routes") { header(HttpHeaders.Authorization, bearer) }
                assertEquals(listOf(saved.savedRoute), list.body<SavedRoutes>().savedRoutes)
                val stored = "$base/saved-routes/${saved.savedRoute.id}"
                assertEquals(saved.savedRoute, client.get(stored) {
                    header(HttpHeaders.Authorization, bearer)
                }.body<SavedRoute>())
                val offline = client.get("/api/v1/snapshot") { header(HttpHeaders.Authorization, bearer) }
                    .body<AllTripsSnapshotResponse>().trips.single()
                assertEquals(saved.savedRoute, offline.savedRoutes.single())
                assertEquals(listOf(timed.id, booked.id), offline.days.single().stops.map { it.id })

                val stale = client.post("/api/v1/routes") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(request)
                }
                assertEquals(HttpStatusCode.Conflict, stale.status)
                assertEquals(4, provider.requests.size)
                val deleted = client.delete("$stored?expectedRevision=4") { header(HttpHeaders.Authorization, bearer) }
                    .body<TripSnapshot>()
                assertTrue(deleted.savedRoutes.isEmpty())
                assertEquals(5L, deleted.trip.revision)
            }
        }
    }

    @Test
    fun `upstream provider errors produce a bounded Retry-After and redacted API errors`() {
        MapProviderFixture { exchange, query ->
            when (query["text"]) {
                "Broken" -> exchange.reply(500, "private provider data")
                "Limited" -> {
                    exchange.responseHeaders.add("Retry-After", "3")
                    exchange.reply(429, "private rate limit details")
                }
                else -> exchange.reply(200, lisbonFeature())
            }
        }.use { provider ->
            val fixtureConfig = config.copy(maps = MapConfig.fromEnv(mapOf(
                "ILLUC_MAP_GEOCODER" to "local",
                "ILLUC_MAP_LOCAL_GEOCODER_URL" to provider.url,
            )))
            withIllucApp(fixtureConfig) { client ->
                val bearer = "Bearer ${login(client).token}"
                suspend fun search(text: String) = client.get("/api/v1/maps/geocode?q=$text") {
                    header(HttpHeaders.Authorization, bearer)
                }
                val failure = search("Broken")
                assertEquals(HttpStatusCode.BadGateway, failure.status)
                assertFalse(failure.bodyAsText().contains("private provider data"))
                val limited = search("Limited")
                assertEquals(HttpStatusCode.TooManyRequests, limited.status)
                assertEquals("3", limited.headers[HttpHeaders.RetryAfter])
                assertEquals("maps_rate_limited", limited.body<ApiErrorResponse>().code)
                assertEquals(HttpStatusCode.TooManyRequests, search("Again").status)
                assertEquals(2, provider.requests.size)
            }
        }
    }

    @Test
    fun `default osm providers wire Photon and Overpass endpoints and explicit disabled selectors return 503`() {
        MapProviderFixture { exchange, _ ->
            when (exchange.requestURI.path) {
                "/api" -> exchange.reply(200, photonSearchFixture())
                "/reverse" -> exchange.reply(200, photonReverseFixture())
                "/api/interpreter" -> exchange.reply(200, overpassElementsFixture())
                else -> exchange.reply(404)
            }
        }.use { osmFixture ->
            val osmConfig = config.copy(
                maps = MapConfig.fromEnv(
                    env = emptyMap(),
                    photonBaseUrl = osmFixture.url,
                    overpassBaseUrl = osmFixture.url,
                ),
            )
            withIllucApp(osmConfig) { client ->
                val bearer = "Bearer ${login(client).token}"
                val search = client.get("/api/v1/maps/geocode?q=Belem&latitude=38.70&longitude=-9.20") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, search.status)
                assertEquals("Pastéis de Belém", search.body<MapSearchResponse>().results.first().name)

                val reverse = client.get("/api/v1/maps/reverse?latitude=38.7139&longitude=-9.1334") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, reverse.status)
                assertEquals("Castelo de São Jorge", reverse.body<MapSearchResponse>().results.single().name)

                val places = client.get("/api/v1/maps/places?category=food&latitude=38.71&longitude=-9.14&radiusMeters=2000") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, places.status)
                assertEquals("osm:node:101", places.body<MapSearchResponse>().results.first().metadata?.sourceId)

                val detail = client.get("/api/v1/maps/places/detail?sourceId=osm:node:101") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, detail.status)
                assertEquals("Cafe A Brasileira", detail.body<Location>().name)

                val badDetail = client.get("/api/v1/maps/places/detail?sourceId=not-an-osm-id") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.NotFound, badDetail.status)
            }
        }

        val disabledConfig = config.copy(
            maps = MapConfig.fromEnv(
                mapOf(
                    "ILLUC_MAP_GEOCODER" to "disabled",
                    "ILLUC_MAP_PLACES" to "disabled",
                ),
            ),
        )
        withIllucApp(disabledConfig) { client ->
            val bearer = "Bearer ${login(client).token}"
            val cfg = client.get("/api/v1/maps/config") { header(HttpHeaders.Authorization, bearer) }.body<MapsConfig>()
            assertFalse(cfg.capabilities.geocoding)
            assertFalse(cfg.capabilities.places)
            assertFalse(cfg.capabilities.routing)

            val disabledGeocode = client.get("/api/v1/maps/geocode?q=Lisbon") {
                header(HttpHeaders.Authorization, bearer)
            }
            assertEquals(HttpStatusCode.ServiceUnavailable, disabledGeocode.status)
            assertEquals("maps_unavailable", disabledGeocode.body<ApiErrorResponse>().code)

            val disabledPlaces = client.get("/api/v1/maps/places?category=food&latitude=38.71&longitude=-9.14") {
                header(HttpHeaders.Authorization, bearer)
            }
            assertEquals(HttpStatusCode.ServiceUnavailable, disabledPlaces.status)
            assertEquals("maps_unavailable", disabledPlaces.body<ApiErrorResponse>().code)
        }
    }

}
