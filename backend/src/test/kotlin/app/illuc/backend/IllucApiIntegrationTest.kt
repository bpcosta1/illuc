package app.illuc.backend

import app.illuc.backend.auth.AcceptInvitationRequest
import app.illuc.backend.auth.AcceptInvitationResponse
import app.illuc.backend.auth.AdminCreateUserRequest
import app.illuc.backend.auth.AdminResetPasswordRequest
import app.illuc.backend.auth.AdminUpdateUserRequest
import app.illuc.backend.auth.AdminUserInfo
import app.illuc.backend.auth.AdminUserListResponse
import app.illuc.backend.auth.AuthService
import app.illuc.backend.auth.ChangePasswordRequest
import app.illuc.backend.auth.CreateInvitationRequest
import app.illuc.backend.auth.CreatedInvitationResponse
import app.illuc.backend.auth.InitialSetupRequest
import app.illuc.backend.auth.InstanceRole
import app.illuc.backend.auth.InvitationListResponse
import app.illuc.backend.auth.InvitationPreview
import app.illuc.backend.auth.InvitationStatus
import app.illuc.backend.auth.LoginRequest
import app.illuc.backend.auth.LoginResponse
import app.illuc.backend.auth.PasswordHasher
import app.illuc.backend.auth.SessionInfo
import app.illuc.backend.auth.SessionListResponse
import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.auth.UpdateAccountRequest
import app.illuc.backend.auth.UserDirectoryResponse
import app.illuc.backend.auth.UserProfile
import app.illuc.backend.auth.UserStatus
import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.http.HealthResponse
import app.illuc.backend.http.ServerInfoResponse
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.BookingReferenceInput
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.InlineBooking
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.ReorderDayStopsRequest
import app.illuc.backend.itinerary.StopBookingChanges
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.WriteDayRequest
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
import app.illuc.backend.tickets.WriteTicketRequest
import app.illuc.backend.trips.AcceptTripInvitationResponse
import app.illuc.backend.trips.AddTripMemberRequest
import app.illuc.backend.trips.AllTripsSnapshotResponse
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.CreatedTripInvitationResponse
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TransferTripOwnershipRequest
import app.illuc.backend.trips.TripInvitationPreview
import app.illuc.backend.trips.TripListResponse
import app.illuc.backend.trips.TripMember
import app.illuc.backend.trips.TripMembersResponse
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.trips.UpdateTripMemberRequest
import app.illuc.backend.trips.WriteBookingRequest
import app.illuc.backend.trips.WriteCollectionRequest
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.serialization.json.jsonObject
import org.flywaydb.core.Flyway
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
                setupToken = "setup-token-correct-horse-battery",
                sessionTtlDays = 30,
                webDir = webDir,
                trustForwardedHeaders = false,
            )
            database = Database.connect(config)
            database.migrate()
        }

        private val testPasswordHasher = PasswordHasher(iterations = 10_000)
        private const val ADMIN_USERNAME = "admin"
        private const val ADMIN_PASSWORD = "correct-horse-battery-staple"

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
                stmt.execute(
                    "TRUNCATE TABLE invitations, trip_members, trip_booking_stops, trip_bookings, place_collection_items, place_collections, trip_days, saved_routes, saved_places, itinerary_stops, trips, sessions, users CASCADE",
                )
            }
        }
    }

    private fun withIllucApp(
        appConfig: AppConfig = config,
        clock: Clock = Clock.systemUTC(),
        block: suspend ApplicationTestBuilder.(HttpClient) -> Unit,
    ) = testApplication {
        application {
            illucModule(
                config = appConfig,
                database = database,
                clock = clock,
                passwordHasher = testPasswordHasher,
            )
        }
        val client = createClient {
            install(ContentNegotiation) {
                json(AppJson)
            }
        }
        block(client)
    }

    private suspend fun setupAdmin(
        client: HttpClient,
        username: String = ADMIN_USERNAME,
        displayName: String = "Instance Admin",
        password: String = ADMIN_PASSWORD,
        deviceName: String = "Test Laptop",
    ): LoginResponse {
        val response = client.post("/api/v1/auth/setup") {
            contentType(ContentType.Application.Json)
            setBody(
                InitialSetupRequest(
                    setupToken = config.setupToken!!,
                    username = username,
                    displayName = displayName,
                    password = password,
                    deviceName = deviceName,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    private suspend fun login(
        client: HttpClient,
        deviceName: String = "Test Laptop",
        username: String = ADMIN_USERNAME,
        password: String = ADMIN_PASSWORD,
    ): LoginResponse {
        val info = client.get("/api/v1/info").body<ServerInfoResponse>()
        if (info.needsSetup && username == ADMIN_USERNAME) {
            return setupAdmin(client, username = username, password = password, deviceName = deviceName)
        }
        val response = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = username, password = password, deviceName = deviceName))
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return response.body()
    }

    private suspend fun createUser(
        client: HttpClient,
        adminToken: String,
        username: String,
        password: String = "user-pass-1234",
        displayName: String? = null,
        role: InstanceRole = InstanceRole.USER,
    ): AdminUserInfo {
        val resp = client.post("/api/v1/admin/users") {
            header(HttpHeaders.Authorization, "Bearer $adminToken")
            contentType(ContentType.Application.Json)
            setBody(
                AdminCreateUserRequest(
                    username = username,
                    displayName = displayName,
                    password = password,
                    role = role,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, resp.status)
        return resp.body()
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
        assertEquals("accounts", info.authMode)
        assertFalse(info.singleHousehold)
        assertTrue(info.needsSetup)
        assertEquals("invite_only", info.registrationMode)

        setupAdmin(client)
        val afterSetup = client.get("/api/v1/info").body<ServerInfoResponse>()
        assertFalse(afterSetup.needsSetup)
    }

    @Test
    fun `login issues hashed bearer token, supports session listing, and revokes on logout or delete`() = withIllucApp { client ->
        // Unauthenticated request rejected.
        val unauth = client.get("/api/v1/trips")
        assertEquals(HttpStatusCode.Unauthorized, unauth.status)
        assertEquals("unauthorized", unauth.body<ApiErrorResponse>().code)

        // Complete initial admin setup first.
        val laptop = setupAdmin(client, deviceName = "ThinkPad")
        assertEquals(ADMIN_USERNAME, laptop.user.username)
        assertEquals(InstanceRole.ADMIN, laptop.user.role)

        // Wrong password rejected.
        val badLogin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = ADMIN_USERNAME, password = "wrong-password"))
        }
        assertEquals(HttpStatusCode.Unauthorized, badLogin.status)
        assertEquals("invalid_credentials", badLogin.body<ApiErrorResponse>().code)

        // Second valid login on another device.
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
        assertEquals(ADMIN_USERNAME, current.user?.username)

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
        assertEquals(2, offline.snapshotVersion)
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
            illucModule(config = config, database = database, passwordHasher = testPasswordHasher)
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
                passwordHasher = testPasswordHasher,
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
        assertEquals(
            listOf(place),
            client.get("$base/saved-places") {
                header(HttpHeaders.Authorization, bearer)
            }.body<SavedPlaces>().savedPlaces,
        )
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
        assertNull(add.stop.notes)
        assertEquals(place.id, add.stop.savedPlaceId)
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
        assertEquals(2, offline.snapshotVersion)

        val deleted = client.delete(path) {
            header(HttpHeaders.Authorization, bearer)
            header(HttpHeaders.IfMatch, "\"rev-4\"")
        }.body<TripSnapshot>()
        assertEquals(5L, deleted.trip.revision)
        assertTrue(deleted.savedPlaces.isEmpty())
        assertEquals(placeLocation, deleted.days.single().stops.single().location)
        assertNull(deleted.days.single().stops.single().savedPlaceId)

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
            val fixtureConfig = config.copy(
                maps = MapConfig.fromEnv(
                    mapOf(
                        "ILLUC_MAP_STYLE_MODE" to "disabled",
                        "ILLUC_MAP_GEOCODER" to "local",
                        "ILLUC_MAP_LOCAL_GEOCODER_URL" to provider.url,
                        "ILLUC_MAP_PLACES" to "disabled",
                        "ILLUC_MAP_ROUTER" to "local",
                        "ILLUC_MAP_LOCAL_ROUTER_URL" to provider.url,
                    ),
                ),
            )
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
                suspend fun createStop(revision: Long, name: String, lon: Double): StopMutationResponse = client.post("$base/stops") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateStopRequest(
                            expectedRevision = revision,
                            dayDate = day,
                            title = name,
                            start = if (name == "Timed") LocalMoment(day, "10:00", "Europe/Lisbon") else null,
                            location = Location(name, latitude = 0.0, longitude = lon),
                            bookings = if (name == "Booked") listOf(BookingReferenceInput(referenceCode = "PRIVATE-CODE")) else emptyList(),
                        ),
                    )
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
                assertTrue(
                    provider.requests.all { (_, params) ->
                        "apiKey" !in params && params.values.none { "PRIVATE-CODE" in it || timed.id in it || booked.id in it }
                    },
                )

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
                assertEquals(
                    saved.savedRoute,
                    client.get(stored) {
                        header(HttpHeaders.Authorization, bearer)
                    }.body<SavedRoute>(),
                )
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
            val fixtureConfig = config.copy(
                maps = MapConfig.fromEnv(
                    mapOf(
                        "ILLUC_MAP_GEOCODER" to "local",
                        "ILLUC_MAP_LOCAL_GEOCODER_URL" to provider.url,
                    ),
                ),
            )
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
        lateinit var fixtureBaseUrl: String
        MapProviderFixture { exchange, query ->
            when (exchange.requestURI.path) {
                "/api" -> exchange.reply(200, photonSearchFixture())

                "/reverse" -> exchange.reply(200, photonReverseFixture())

                "/api/interpreter" -> exchange.reply(200, overpassElementsFixture())

                "/w/api.php" -> when {
                    query["action"] == "wbgetentities" -> exchange.reply(
                        200,
                        """{"entities":{"Q300338":{"labels":{"en":{"value":"Cafe A Brasileira"}},"descriptions":{"en":{"value":"historic cafe in Chiado, Lisbon"}},"sitelinks":{"enwiki":{"title":"A Brasileira"},"ptwiki":{"title":"Café A Brasileira"},"frwiki":{"title":"A Brasileira"}}}}}""",
                    )

                    query["prop"]?.contains("imageinfo") == true -> exchange.reply(
                        200,
                        """
                        {"query":{"pages":{"1":{"title":"File:Cafe A Brasileira.jpg","imageinfo":[{
                            "mime":"image/jpeg",
                            "thumburl":"$fixtureBaseUrl/img/cafe.jpg",
                            "descriptionurl":"https://commons.wikimedia.org/wiki/File:Cafe_A_Brasileira.jpg",
                            "extmetadata":{
                                "Artist":{"value":"Test Photographer"},
                                "LicenseShortName":{"value":"CC BY-SA 4.0"}
                            }
                        }]}}}}
                        """.trimIndent(),
                    )

                    query["generator"] == "geosearch" || query["titles"]?.contains("Brasileira") == true -> exchange.reply(
                        200,
                        """
                        {"query":{"pages":{"1":{"title":"Cafe A Brasileira","extract":"Historic cafe in Chiado, Lisbon founded in 1905.","fullurl":"https://en.wikipedia.org/wiki/A_Brasileira","pageimage":"Cafe_A_Brasileira.jpg","thumbnail":{"source":"$fixtureBaseUrl/img/cafe.jpg"},"pageprops":{"wikibase_item":"Q300338"},"coordinates":[{"lat":38.7106,"lon":-9.1421}]}}}}
                        """.trimIndent(),
                    )

                    else -> exchange.reply(200, """{"query":{"pages":{}}}""")
                }

                "/api/v1/plan" -> exchange.reply(
                    200,
                    """
                    {"itineraries":[{"duration":1080,"transfers":0,"legs":[
                        {"mode":"WALK","duration":240,"distance":220.0,"from":{"name":"START","lat":38.7106,"lon":-9.1421},"to":{"name":"Baixa-Chiado","lat":38.7107,"lon":-9.1401}},
                        {"mode":"SUBWAY","duration":480,"routeShortName":"Verde","routeColor":"00a859","routeTextColor":"ffffff","headsign":"Telheiras","from":{"name":"Baixa-Chiado","lat":38.7107,"lon":-9.1401},"to":{"name":"Alameda","lat":38.7371,"lon":-9.1338},"intermediateStops":[{"name":"Rossio"},{"name":"Martim Moniz"},{"name":"Intendente"},{"name":"Anjos"},{"name":"Arroios"}]},
                        {"mode":"WALK","duration":360,"distance":310.0,"from":{"name":"Alameda","lat":38.7371,"lon":-9.1338},"to":{"name":"END","lat":38.7390,"lon":-9.1320}}
                    ]}]}
                    """.trimIndent(),
                )

                else -> exchange.reply(404)
            }
        }.use { osmFixture ->
            fixtureBaseUrl = osmFixture.url
            val osmConfig = config.copy(
                maps = MapConfig.fromEnv(
                    env = emptyMap(),
                    photonBaseUrl = osmFixture.url,
                    overpassBaseUrl = osmFixture.url,
                    wikipediaBaseUrl = osmFixture.url,
                    wikidataBaseUrl = osmFixture.url,
                    commonsBaseUrl = osmFixture.url,
                    transitousBaseUrl = osmFixture.url,
                ),
            )
            withIllucApp(osmConfig) { client ->
                val bearer = "Bearer ${login(client).token}"
                val cfg = client.get("/api/v1/maps/config") { header(HttpHeaders.Authorization, bearer) }.body<MapsConfig>()
                assertTrue(cfg.capabilities.placeEnrichment)
                assertTrue(cfg.capabilities.transitRouting)

                val transitResp = client.post("/api/v1/maps/transit") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        app.illuc.backend.maps.TransitRouteRequest(
                            from = app.illuc.backend.maps.TransitCoordinate(38.7106, -9.1421),
                            to = app.illuc.backend.maps.TransitCoordinate(38.7390, -9.1320),
                            departureDate = "2027-05-15",
                            departureTime = "10:00",
                            timeZone = "Europe/Lisbon",
                        ),
                    )
                }
                assertEquals(HttpStatusCode.OK, transitResp.status)
                val transitBody = transitResp.body<app.illuc.backend.maps.TransitRouteResponse>()
                assertEquals(1080.0, transitBody.route.durationSeconds)
                assertEquals(app.illuc.backend.maps.TransitScheduleType.TYPICAL, transitBody.route.scheduleType)
                assertEquals("Verde", transitBody.route.legs[1].line)
                assertEquals(6, transitBody.route.legs[1].stopCount)

                val samePointTransit = client.post("/api/v1/maps/transit") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        app.illuc.backend.maps.TransitRouteRequest(
                            from = app.illuc.backend.maps.TransitCoordinate(38.7106, -9.1421),
                            to = app.illuc.backend.maps.TransitCoordinate(38.7106, -9.1421),
                        ),
                    )
                }
                assertEquals(HttpStatusCode.UnprocessableEntity, samePointTransit.status)

                val badTimeTransit = client.post("/api/v1/maps/transit") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        app.illuc.backend.maps.TransitRouteRequest(
                            from = app.illuc.backend.maps.TransitCoordinate(38.7106, -9.1421),
                            to = app.illuc.backend.maps.TransitCoordinate(38.7390, -9.1320),
                            departureTime = "25:99",
                        ),
                    )
                }
                assertEquals(HttpStatusCode.BadRequest, badTimeTransit.status)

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
                val detailBody = detail.body<Location>()
                assertEquals("Cafe A Brasileira", detailBody.name)
                assertEquals("Historic cafe in Chiado, Lisbon founded in 1905.", detailBody.metadata?.enrichment?.summary)
                assertEquals("$fixtureBaseUrl/img/cafe.jpg", detailBody.metadata?.enrichment?.imageUrl)
                assertEquals("CC BY-SA 4.0", detailBody.metadata?.enrichment?.imageLicense)

                val missingParams = client.get("/api/v1/maps/places/detail") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.BadRequest, missingParams.status)

                val badDetail = client.get("/api/v1/maps/places/detail?sourceId=not-an-osm-id") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.NotFound, badDetail.status)

                val landmarks = client.get("/api/v1/maps/landmarks?west=-9.16&south=38.70&east=-9.12&north=38.73") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, landmarks.status)
                val landmarkBody = landmarks.body<MapSearchResponse>()
                assertEquals("Cafe A Brasileira", landmarkBody.results.first().name)
                assertEquals("$fixtureBaseUrl/img/cafe.jpg", landmarkBody.results.first().metadata?.enrichment?.imageUrl)

                val missingLandmarkBounds = client.get("/api/v1/maps/landmarks") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.BadRequest, missingLandmarkBounds.status)

                val unauthLandmarks = client.get("/api/v1/maps/landmarks?west=-9.16&south=38.70&east=-9.12&north=38.73")
                assertEquals(HttpStatusCode.Unauthorized, unauthLandmarks.status)
            }

            withIllucApp(osmConfig) { client ->
                val bearer = "Bearer ${login(client).token}"
                val nearbyDetail = client.get("/api/v1/maps/places/detail?name=Cafe%20A%20Brasileira&latitude=38.7106&longitude=-9.1421") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, nearbyDetail.status)
                val nearbyBody = nearbyDetail.body<Location>()
                assertEquals("osm:node:101", nearbyBody.metadata?.sourceId)
                assertEquals("Historic cafe in Chiado, Lisbon founded in 1905.", nearbyBody.metadata?.enrichment?.summary)
                assertEquals("$fixtureBaseUrl/img/cafe.jpg", nearbyBody.metadata?.enrichment?.imageUrl)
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

            val disabledLandmarks = client.get("/api/v1/maps/landmarks?west=-9.16&south=38.70&east=-9.12&north=38.73") {
                header(HttpHeaders.Authorization, bearer)
            }
            assertEquals(HttpStatusCode.ServiceUnavailable, disabledLandmarks.status)
            assertEquals("maps_unavailable", disabledLandmarks.body<ApiErrorResponse>().code)
        }
    }

    @Test
    fun `initial setup claims legacy unowned trips, blocks replay, and rejects invalid setup token`() = withIllucApp { client ->
        // Simulate a legacy trip present from a pre-accounts database (owner_id IS NULL).
        val legacyTripId = UUID.randomUUID()
        database.inTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO trips (id, title, description, revision, owner_id)
                VALUES (?, 'Legacy Family Holiday', 'Migrated trip', 1, NULL)
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, legacyTripId)
                stmt.executeUpdate()
            }
        }

        // Wrong setup token is rejected with 401 and leaves needsSetup = true.
        val wrongToken = client.post("/api/v1/auth/setup") {
            contentType(ContentType.Application.Json)
            setBody(
                InitialSetupRequest(
                    setupToken = "wrong-setup-token",
                    username = "admin",
                    password = "admin-password-123",
                ),
            )
        }
        assertEquals(HttpStatusCode.Unauthorized, wrongToken.status)
        assertEquals("invalid_setup_token", wrongToken.body<ApiErrorResponse>().code)
        assertTrue(client.get("/api/v1/info").body<ServerInfoResponse>().needsSetup)

        // Valid setup token creates the initial admin and claims legacy trips.
        val admin = setupAdmin(client, username = "bruno", displayName = "Bruno")
        assertEquals("bruno", admin.user.username)
        assertEquals("Bruno", admin.user.displayName)
        assertEquals(InstanceRole.ADMIN, admin.user.role)
        assertFalse(client.get("/api/v1/info").body<ServerInfoResponse>().needsSetup)

        // Legacy trip is now owned by Bruno.
        val trips = client.get("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
        }.body<TripListResponse>().trips
        assertEquals(1, trips.size)
        assertEquals(legacyTripId.toString(), trips.single().id)
        assertEquals(TripRole.OWNER, trips.single().role)
        assertEquals("bruno", trips.single().owner?.username)

        // Second setup attempt fails with 409 setup_already_completed even with valid token.
        val secondSetup = client.post("/api/v1/auth/setup") {
            contentType(ContentType.Application.Json)
            setBody(
                InitialSetupRequest(
                    setupToken = config.setupToken!!,
                    username = "attacker",
                    password = "attacker-password-123",
                ),
            )
        }
        assertEquals(HttpStatusCode.Conflict, secondSetup.status)
        assertEquals("setup_already_completed", secondSetup.body<ApiErrorResponse>().code)
    }

    @Test
    fun `per-user sessions are isolated and self-service account and password changes work`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "admin", deviceName = "Admin Desk")
        createUser(client, admin.token, username = "joao", displayName = "Joao", password = "joao-password-1")

        val joaoLaptop = login(client, deviceName = "Joao Laptop", username = "joao", password = "joao-password-1")
        val joaoPhone = login(client, deviceName = "Joao Phone", username = "joao", password = "joao-password-1")

        // Admin only sees Admin's own session; Joao only sees Joao's 2 sessions.
        val adminSessions = client.get("/api/v1/auth/sessions") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
        }.body<SessionListResponse>().sessions
        assertEquals(listOf(admin.sessionId), adminSessions.map { it.sessionId })

        val joaoSessions = client.get("/api/v1/auth/sessions") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
        }.body<SessionListResponse>().sessions
        assertEquals(setOf(joaoLaptop.sessionId, joaoPhone.sessionId), joaoSessions.map { it.sessionId }.toSet())

        // Joao cannot revoke Admin's session, and Admin cannot revoke Joao's session via /auth/sessions.
        val crossRevoke1 = client.delete("/api/v1/auth/sessions/${admin.sessionId}") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
        }
        assertEquals(HttpStatusCode.NotFound, crossRevoke1.status)

        val crossRevoke2 = client.delete("/api/v1/auth/sessions/${joaoPhone.sessionId}") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
        }
        assertEquals(HttpStatusCode.NotFound, crossRevoke2.status)

        // Self-service display name update.
        val updatedProfile = client.patch("/api/v1/account") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
            contentType(ContentType.Application.Json)
            setBody(UpdateAccountRequest(displayName = "Joao Silva"))
        }
        assertEquals(HttpStatusCode.OK, updatedProfile.status)
        assertEquals("Joao Silva", updatedProfile.body<UserProfile>().displayName)

        // Wrong current password rejected.
        val badPwChange = client.post("/api/v1/account/password") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
            contentType(ContentType.Application.Json)
            setBody(ChangePasswordRequest(currentPassword = "wrong-pw", newPassword = "new-joao-password-2"))
        }
        assertEquals(HttpStatusCode.Unauthorized, badPwChange.status)

        // Valid password change revokes other sessions (phone) while keeping current session (laptop).
        val okPwChange = client.post("/api/v1/account/password") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
            contentType(ContentType.Application.Json)
            setBody(ChangePasswordRequest(currentPassword = "joao-password-1", newPassword = "new-joao-password-2"))
        }
        assertEquals(HttpStatusCode.NoContent, okPwChange.status)

        assertEquals(
            HttpStatusCode.OK,
            client.get("/api/v1/auth/session") {
                header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/v1/auth/session") {
                header(HttpHeaders.Authorization, "Bearer ${joaoPhone.token}")
            }.status,
        )

        // Old password no longer works; new password works.
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.post("/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(LoginRequest(username = "joao", password = "joao-password-1"))
            }.status,
        )
        val relogin = login(client, username = "joao", password = "new-joao-password-2")
        assertEquals("Joao Silva", relogin.user.displayName)
    }

    @Test
    fun `admin user lifecycle, session revocation, safety guards, and non-admin 403 enforcement`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "admin")
        val maria = createUser(client, admin.token, username = "maria", displayName = "Maria", password = "maria-password-1")
        val mariaSession = login(client, username = "maria", password = "maria-password-1")

        // Regular user is forbidden from all /admin endpoints.
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/api/v1/admin/users") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/admin/users") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession.token}")
                contentType(ContentType.Application.Json)
                setBody(AdminCreateUserRequest(username = "other", password = "password-1234"))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateInvitationRequest())
            }.status,
        )

        // Admin cannot disable self or demote the last active admin.
        assertEquals(
            HttpStatusCode.Conflict,
            client.patch("/api/v1/admin/users/${admin.user.id}") {
                header(HttpHeaders.Authorization, "Bearer ${admin.token}")
                contentType(ContentType.Application.Json)
                setBody(AdminUpdateUserRequest(status = UserStatus.DISABLED))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Conflict,
            client.patch("/api/v1/admin/users/${admin.user.id}") {
                header(HttpHeaders.Authorization, "Bearer ${admin.token}")
                contentType(ContentType.Application.Json)
                setBody(AdminUpdateUserRequest(role = InstanceRole.USER))
            }.status,
        )

        // Duplicate username returns 409 username_taken.
        val dup = client.post("/api/v1/admin/users") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
            contentType(ContentType.Application.Json)
            setBody(AdminCreateUserRequest(username = "MARIA", password = "password-1234"))
        }
        assertEquals(HttpStatusCode.Conflict, dup.status)
        assertEquals("username_taken", dup.body<ApiErrorResponse>().code)

        // Disabling Maria immediately revokes her sessions and blocks login with account_disabled.
        val disabled = client.patch("/api/v1/admin/users/${maria.id}") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
            contentType(ContentType.Application.Json)
            setBody(AdminUpdateUserRequest(status = UserStatus.DISABLED))
        }
        assertEquals(HttpStatusCode.OK, disabled.status)
        assertEquals(UserStatus.DISABLED, disabled.body<AdminUserInfo>().status)
        assertEquals(0, disabled.body<AdminUserInfo>().activeSessionCount)

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/v1/trips") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession.token}")
            }.status,
        )
        val disabledLogin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = "maria", password = "maria-password-1"))
        }
        assertEquals(HttpStatusCode.Unauthorized, disabledLogin.status)
        assertEquals("account_disabled", disabledLogin.body<ApiErrorResponse>().code)

        // Re-enable Maria, sign in, then admin resets password -> immediately revokes active sessions.
        assertEquals(
            HttpStatusCode.OK,
            client.patch("/api/v1/admin/users/${maria.id}") {
                header(HttpHeaders.Authorization, "Bearer ${admin.token}")
                contentType(ContentType.Application.Json)
                setBody(AdminUpdateUserRequest(status = UserStatus.ACTIVE))
            }.status,
        )
        val mariaSession2 = login(client, username = "maria", password = "maria-password-1")
        val resetResp = client.post("/api/v1/admin/users/${maria.id}/reset-password") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
            contentType(ContentType.Application.Json)
            setBody(AdminResetPasswordRequest(newPassword = "maria-reset-999"))
        }
        assertEquals(HttpStatusCode.NoContent, resetResp.status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/v1/auth/session") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession2.token}")
            }.status,
        )
        login(client, username = "maria", password = "maria-reset-999")

        // Admin user listing reflects both users.
        val allUsers = client.get("/api/v1/admin/users") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
        }.body<AdminUserListResponse>().users
        assertEquals(setOf("admin", "maria"), allUsers.map { it.username }.toSet())
    }

    @Test
    fun `trips are strictly private by default, admins cannot view unshared trips, and trip roles enforce permissions`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "admin")
        val aliceInfo = createUser(client, admin.token, username = "alice", displayName = "Alice", password = "alice-pass-123")
        val bobInfo = createUser(client, admin.token, username = "bob", displayName = "Bob", password = "bob-pass-123")
        val carolInfo = createUser(client, admin.token, username = "carol", displayName = "Carol", password = "carol-pass-123")

        val alice = login(client, username = "alice", password = "alice-pass-123")
        val bob = login(client, username = "bob", password = "bob-pass-123")
        val carol = login(client, username = "carol", password = "carol-pass-123")

        // User directory search finds active users by username or display name.
        val search = client.get("/api/v1/users?q=bo") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
        }.body<UserDirectoryResponse>().users
        assertEquals(listOf("bob"), search.map { it.username })

        // Alice creates a private trip.
        val aliceTrip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Alice Solo Iceland"))
        }.body<TripSnapshot>()
        val tripId = aliceTrip.trip.id
        assertEquals(TripRole.OWNER, aliceTrip.trip.role)
        assertEquals("alice", aliceTrip.trip.owner?.username)
        assertEquals(1, aliceTrip.trip.memberCount)

        // Neither Admin nor Bob can see Alice's private trip (404 on every endpoint, absent from lists/snapshots).
        for (outsiderToken in listOf(admin.token, bob.token)) {
            assertTrue(
                client.get("/api/v1/trips") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.body<TripListResponse>().trips.isEmpty(),
            )
            assertTrue(
                client.get("/api/v1/snapshot") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.body<AllTripsSnapshotResponse>().trips.isEmpty(),
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/v1/trips/$tripId") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/v1/trips/$tripId/members") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/v1/trips/$tripId/saved-places") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.post("/api/v1/routes") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                    contentType(ContentType.Application.Json)
                    setBody(
                        RouteRequest(
                            mode = RouteMode.WALKING,
                            waypoints = listOf(RouteWaypoint(0.0, 0.0), RouteWaypoint(0.0, 1.0)),
                            tripId = tripId,
                            expectedRevision = 1,
                        ),
                    )
                }.status,
            )
        }

        // Direct add-member-by-username is disabled (even for owner/admin).
        assertEquals(
            HttpStatusCode.NotFound,
            client.post("/api/v1/trips/$tripId/members") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
                contentType(ContentType.Application.Json)
                setBody(AddTripMemberRequest(username = "bob", role = TripCollaboratorRole.VIEWER))
            }.status,
        )

        // Alice creates a shareable viewer invite link and Bob (an existing authenticated user) joins via that link.
        val bobInvite = client.post("/api/v1/trips/$tripId/invitations") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            contentType(ContentType.Application.Json)
            setBody("""{"expiresInDays":7}""")
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<CreatedTripInvitationResponse>()
        assertEquals(TripCollaboratorRole.VIEWER, bobInvite.invitation.role)
        assertTrue(bobInvite.token.startsWith("illuc_trip_"))
        assertEquals("/join/${bobInvite.token}", bobInvite.invitePath)

        // Unauthenticated visitors cannot preview or accept a trip invite link (no registration allowed).
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/trip-invitations/${bobInvite.token}").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/v1/trip-invitations/${bobInvite.token}/accept").status)

        val bobPreview = client.get("/api/v1/trip-invitations/${bobInvite.token}") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<TripInvitationPreview>()
        assertTrue(bobPreview.valid)
        assertEquals(tripId, bobPreview.tripId)
        assertEquals(TripCollaboratorRole.VIEWER, bobPreview.role)
        assertFalse(bobPreview.alreadyMember)

        val bobJoined = client.post("/api/v1/trip-invitations/${bobInvite.token}/accept") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }
        assertEquals(HttpStatusCode.OK, bobJoined.status)
        val bobJoinBody = bobJoined.body<AcceptTripInvitationResponse>()
        assertEquals(TripRole.VIEWER, bobJoinBody.role)
        assertFalse(bobJoinBody.alreadyMember)

        // Re-accepting as an existing member is idempotent and does not error.
        val bobRejoin = client.post("/api/v1/trip-invitations/${bobInvite.token}/accept") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<AcceptTripInvitationResponse>()
        assertTrue(bobRejoin.alreadyMember)
        assertEquals(TripRole.VIEWER, bobRejoin.role)

        // Bob can read trip, snapshot, and members, and sees role=viewer & memberCount=2.
        val bobView = client.get("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<TripSnapshot>()
        assertEquals(TripRole.VIEWER, bobView.trip.role)
        assertEquals(2, bobView.trip.memberCount)
        assertEquals(2L, bobView.trip.revision)

        val bobMembers = client.get("/api/v1/trips/$tripId/members") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<TripMembersResponse>()
        assertEquals(TripRole.VIEWER, bobMembers.myRole)
        assertEquals(2, bobMembers.members.size)

        // Viewer gets 403 on all write operations (trip, stops, saved places, invite links, delete).
        assertEquals(
            HttpStatusCode.Forbidden,
            client.patch("/api/v1/trips/$tripId") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody("""{"expectedRevision": 2, "title": "Hijacked"}""")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/trips/$tripId/stops") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateStopRequest(expectedRevision = 2, dayDate = "2026-10-10", title = "Nope"))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/trips/$tripId/saved-places") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody(WriteSavedPlaceRequest(2, Location("Cafe", latitude = 64.14, longitude = -21.94)))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/trips/$tripId/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.VIEWER))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.delete("/api/v1/trips/$tripId?expectedRevision=2") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            }.status,
        )

        // Alice promotes Bob to editor.
        val promoted = client.patch("/api/v1/trips/$tripId/members/${bobInfo.id}") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            contentType(ContentType.Application.Json)
            setBody(UpdateTripMemberRequest(role = TripCollaboratorRole.EDITOR))
        }
        assertEquals(HttpStatusCode.OK, promoted.status)
        assertEquals(TripRole.EDITOR, promoted.body<TripMember>().role)

        // Bob (editor) can now edit trip and add stops/saved places, but still gets 403 on delete and invite creation.
        val bobEdit = client.patch("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision": 3, "title": "Iceland Ring Road"}""")
        }
        assertEquals(HttpStatusCode.OK, bobEdit.status)
        val rev4 = bobEdit.body<TripSnapshot>().trip.revision
        assertEquals(4L, rev4)

        val bobStop = client.post("/api/v1/trips/$tripId/stops") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            contentType(ContentType.Application.Json)
            setBody(CreateStopRequest(expectedRevision = rev4, dayDate = "2026-10-10", title = "Blue Lagoon"))
        }
        assertEquals(HttpStatusCode.Created, bobStop.status)
        val rev5 = bobStop.body<StopMutationResponse>().snapshot.trip.revision

        assertEquals(
            HttpStatusCode.Forbidden,
            client.delete("/api/v1/trips/$tripId?expectedRevision=$rev5") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/trips/$tripId/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.EDITOR))
            }.status,
        )

        // Alice (owner) cannot leave without transferring ownership first (409).
        assertEquals(
            HttpStatusCode.Conflict,
            client.post("/api/v1/trips/$tripId/leave") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            }.status,
        )

        // Carol joins via Alice's viewer invite link.
        assertEquals(
            HttpStatusCode.OK,
            client.post("/api/v1/trip-invitations/${bobInvite.token}/accept") {
                header(HttpHeaders.Authorization, "Bearer ${carol.token}")
            }.status,
        )
        // Removing Carol and revoking the active links is a single write.
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("/api/v1/trips/$tripId/members/${carolInfo.id}?revokeInvitations=true") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Gone,
            client.post("/api/v1/trip-invitations/${bobInvite.token}/accept") {
                header(HttpHeaders.Authorization, "Bearer ${carol.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/api/v1/trips/$tripId") {
                header(HttpHeaders.Authorization, "Bearer ${carol.token}")
            }.status,
        )

        // Alice transfers ownership to Bob -> Bob is owner, Alice becomes editor and can leave.
        val transferred = client.post("/api/v1/trips/$tripId/transfer-ownership") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            contentType(ContentType.Application.Json)
            setBody(TransferTripOwnershipRequest(newOwnerUserId = bobInfo.id))
        }
        assertEquals(HttpStatusCode.OK, transferred.status)
        val transferredMembers = transferred.body<TripMembersResponse>()
        assertEquals(TripRole.EDITOR, transferredMembers.myRole)
        assertEquals(TripRole.OWNER, transferredMembers.members.first { it.user.id == bobInfo.id }.role)
        assertEquals(TripRole.EDITOR, transferredMembers.members.first { it.user.id == aliceInfo.id }.role)

        assertEquals(
            HttpStatusCode.NoContent,
            client.post("/api/v1/trips/$tripId/leave") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/api/v1/trips/$tripId") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            }.status,
        )

        // Bob (new owner) can delete the trip.
        val latestRev = client.get("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<TripSnapshot>().trip.revision
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("/api/v1/trips/$tripId?expectedRevision=$latestRev") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            }.status,
        )
    }

    @Test
    fun `registration invitations support standalone and trip-scoped signup, single-use, revocation, expiry, and privacy`() {
        var currentTime = Instant.parse("2026-12-23T12:00:00Z")
        val mutableClock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId?) = this
            override fun instant() = currentTime
        }

        withIllucApp(clock = mutableClock) { client ->
            val admin1 = setupAdmin(client, username = "admin1", displayName = "Admin One")
            createUser(
                client,
                admin1.token,
                username = "admin2",
                displayName = "Admin Two",
                password = "admin2-password-1",
                role = InstanceRole.ADMIN,
            )
            val admin2 = login(client, username = "admin2", password = "admin2-password-1")

            // Admin1 creates a private Madeira trip.
            val madeira = client.post("/api/v1/trips") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateTripRequest(title = "Madeira Weekend"))
            }.body<TripSnapshot>()

            // Registration invitations cannot be scoped to a trip (400 validation_error).
            assertEquals(
                HttpStatusCode.BadRequest,
                client.post("/api/v1/admin/invitations") {
                    header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateInvitationRequest(
                            tripId = madeira.trip.id,
                            tripRole = TripCollaboratorRole.EDITOR,
                        ),
                    )
                }.status,
            )

            // Admin1 creates a global account registration invitation for Joao.
            val regInviteResp = client.post("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(
                    CreateInvitationRequest(
                        expiresInDays = 7,
                        note = "Invite for Joao",
                    ),
                )
            }
            assertEquals(HttpStatusCode.Created, regInviteResp.status)
            val tripInvite = regInviteResp.body<CreatedInvitationResponse>()
            assertTrue(tripInvite.token.startsWith("illuc_inv_"))
            assertEquals("/invite/${tripInvite.token}", tripInvite.invitePath)
            assertEquals(InvitationStatus.PENDING, tripInvite.invitation.status)
            assertNull(tripInvite.invitation.trip)

            // Admin2 listing /admin/invitations sees the global registration invitation exists.
            val admin2Invites = client.get("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin2.token}")
            }.body<InvitationListResponse>().invitations
            val seenByAdmin2 = admin2Invites.single { it.id == tripInvite.invitation.id }
            assertNull(seenByAdmin2.trip)

            // Public preview returns inviter info without auth and never exposes a trip.
            val preview = client.get("/api/v1/invitations/${tripInvite.token}").body<InvitationPreview>()
            assertTrue(preview.valid)
            assertEquals("admin1", preview.invitedBy.username)
            assertNull(preview.trip)
            assertNull(preview.tripRole)

            // Unknown token returns 404.
            assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/invitations/illuc_inv_unknown").status)

            // Duplicate username on accept returns 409 and does NOT consume the invitation.
            val dupAccept = client.post("/api/v1/invitations/${tripInvite.token}/accept") {
                contentType(ContentType.Application.Json)
                setBody(AcceptInvitationRequest(username = "admin1", password = "joao-password-123"))
            }
            assertEquals(HttpStatusCode.Conflict, dupAccept.status)
            assertEquals("username_taken", dupAccept.body<ApiErrorResponse>().code)

            // Valid accept creates Joao (no trip joined yet).
            val acceptedResp = client.post("/api/v1/invitations/${tripInvite.token}/accept") {
                contentType(ContentType.Application.Json)
                setBody(
                    AcceptInvitationRequest(
                        username = "joao",
                        displayName = "Joao",
                        password = "joao-password-123",
                        deviceName = "Joao Browser",
                    ),
                )
            }
            assertEquals(HttpStatusCode.Created, acceptedResp.status)
            val accepted = acceptedResp.body<AcceptInvitationResponse>()
            assertEquals("joao", accepted.user.username)
            assertEquals(InstanceRole.USER, accepted.user.role)
            assertNull(accepted.joinedTripId)

            // Now Admin1 shares Madeira via a trip-join link; Joao (existing user) accepts it to join as Editor.
            val joinLink = client.post("/api/v1/trips/${madeira.trip.id}/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.EDITOR, expiresInDays = 7))
            }.body<CreatedTripInvitationResponse>()
            val membersBeforeJoin = client.get("/api/v1/trips/${madeira.trip.id}/members") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
            }.body<TripMembersResponse>()
            assertEquals(listOf(joinLink.invitation.id), membersBeforeJoin.tripInvitations.map { it.id })

            val joaoJoined = client.post("/api/v1/trip-invitations/${joinLink.token}/accept") {
                header(HttpHeaders.Authorization, "Bearer ${accepted.token}")
            }.body<AcceptTripInvitationResponse>()
            assertEquals(madeira.trip.id, joaoJoined.tripId)
            assertEquals(TripRole.EDITOR, joaoJoined.role)

            // Joao immediately has editor access to Madeira.
            val joaoTrip = client.get("/api/v1/trips/${madeira.trip.id}") {
                header(HttpHeaders.Authorization, "Bearer ${accepted.token}")
            }.body<TripSnapshot>()
            assertEquals(TripRole.EDITOR, joaoTrip.trip.role)
            assertEquals(2, joaoTrip.trip.memberCount)
            assertEquals(2L, joaoTrip.trip.revision)

            // Reusing the same token returns 410 invitation_used.
            val reusedPreview = client.get("/api/v1/invitations/${tripInvite.token}")
            assertEquals(HttpStatusCode.Gone, reusedPreview.status)
            assertEquals("invitation_used", reusedPreview.body<ApiErrorResponse>().code)

            val reusedAccept = client.post("/api/v1/invitations/${tripInvite.token}/accept") {
                contentType(ContentType.Application.Json)
                setBody(AcceptInvitationRequest(username = "other", password = "other-password-123"))
            }
            assertEquals(HttpStatusCode.Gone, reusedAccept.status)
            assertEquals("invitation_used", reusedAccept.body<ApiErrorResponse>().code)

            // Standalone invitation revoked before acceptance returns 410 invitation_revoked.
            val revocable = client.post("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateInvitationRequest(expiresInDays = 2, note = "Revoke test"))
            }.body<CreatedInvitationResponse>()
            assertEquals(
                HttpStatusCode.NoContent,
                client.delete("/api/v1/admin/invitations/${revocable.invitation.id}") {
                    header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                }.status,
            )
            val revokedPreview = client.get("/api/v1/invitations/${revocable.token}")
            assertEquals(HttpStatusCode.Gone, revokedPreview.status)
            assertEquals("invitation_revoked", revokedPreview.body<ApiErrorResponse>().code)

            // Expiring invitation returns 410 invitation_expired after clock advances.
            val expiring = client.post("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateInvitationRequest(expiresInDays = 1))
            }.body<CreatedInvitationResponse>()
            currentTime = currentTime.plus(Duration.ofDays(2))
            val expiredPreview = client.get("/api/v1/invitations/${expiring.token}")
            assertEquals(HttpStatusCode.Gone, expiredPreview.status)
            assertEquals("invitation_expired", expiredPreview.body<ApiErrorResponse>().code)
        }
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
    fun `collections, saved-place links, copyNotes, venue replacement, and unsave follow planning rules`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "ana")
        createUser(client, admin.token, username = "viewer", password = "viewer-pass-123")
        val viewer = login(client, username = "viewer", password = "viewer-pass-123")
        val bearer = "Bearer ${admin.token}"
        val viewerBearer = "Bearer ${viewer.token}"

        val porto = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Porto"))
        }.body<TripSnapshot>()
        val otherTrip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Lisbon"))
        }.body<TripSnapshot>()
        val base = "/api/v1/trips/${porto.trip.id}"

        val viewerLink = client.post("$base/invitations") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.VIEWER))
        }.body<CreatedTripInvitationResponse>()
        client.post("/api/v1/trip-invitations/${viewerLink.token}/accept") {
            header(HttpHeaders.Authorization, viewerBearer)
        }

        val cafeLoc = Location(
            name = "Fabrica da Nata",
            address = "Rua de Santa Catarina, Porto",
            latitude = 41.1486,
            longitude = -8.6063,
            metadata = LocationMetadata(category = "food", source = "osm", sourceId = "osm:node:5001"),
        )
        val museumLoc = Location(
            name = "Palacio da Bolsa",
            address = "Rua de Ferreira Borges, Porto",
            latitude = 41.1414,
            longitude = -8.6156,
            metadata = LocationMetadata(category = "sights", source = "osm", sourceId = "osm:node:5002"),
        )

        val cafe = client.post("$base/saved-places") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(expectedRevision = 2, location = cafeLoc, notes = "Try the custard tart."))
        }.body<SavedPlaceMutation>().savedPlace

        val museum = client.post("$base/saved-places") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(expectedRevision = 3, location = museumLoc, notes = "Book guided tour"))
        }.body<SavedPlaceMutation>().savedPlace

        val otherPlace = client.post("/api/v1/trips/${otherTrip.trip.id}/saved-places") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteSavedPlaceRequest(expectedRevision = 1, location = Location("Other", latitude = 38.7, longitude = -9.1)))
        }.body<SavedPlaceMutation>().savedPlace

        // Viewer cannot create collections (403); cross-trip placeId rejected (400).
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("$base/collections") {
                header(HttpHeaders.Authorization, viewerBearer)
                contentType(ContentType.Application.Json)
                setBody(WriteCollectionRequest(expectedRevision = 4, name = "Viewer list", placeIds = listOf(cafe.id)))
            }.status,
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.post("$base/collections") {
                header(HttpHeaders.Authorization, bearer)
                contentType(ContentType.Application.Json)
                setBody(WriteCollectionRequest(expectedRevision = 4, name = "Bad", placeIds = listOf(otherPlace.id)))
            }.status,
        )

        // Create two collections sharing the same cafe (many-to-many).
        val afterCol1 = client.post("$base/collections") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteCollectionRequest(expectedRevision = 4, name = "Breakfast", placeIds = listOf(cafe.id)))
        }.body<TripSnapshot>()
        val breakfastId = afterCol1.collections.single().id

        val afterCol2 = client.post("$base/collections") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteCollectionRequest(expectedRevision = 5, name = "Rainy day", placeIds = listOf(cafe.id, museum.id)))
        }.body<TripSnapshot>()
        val rainyDayId = afterCol2.collections.first { it.name == "Rainy day" }.id
        assertEquals(listOf(cafe.id, museum.id), afterCol2.collections.first { it.id == rainyDayId }.placeIds)

        // Add cafe to Tuesday with default copyNotes=false: linked, no note copied.
        val tuesdayVisit1 = client.post("$base/saved-places/${cafe.id}/add-to-itinerary") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(AddSavedPlaceToItineraryRequest(expectedRevision = 6, dayDate = "2026-06-02", category = StopCategory.FOOD))
        }.body<StopMutationResponse>().stop
        assertEquals(cafe.id, tuesdayVisit1.savedPlaceId)
        assertNull(tuesdayVisit1.notes)

        // Add cafe a second time on the SAME day with copyNotes=true: linked and copies saved note on request.
        val tuesdayVisit2 = client.post("$base/saved-places/${cafe.id}/add-to-itinerary") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(AddSavedPlaceToItineraryRequest(expectedRevision = 7, dayDate = "2026-06-02", category = StopCategory.FOOD, copyNotes = true))
        }.body<StopMutationResponse>().stop
        assertEquals(cafe.id, tuesdayVisit2.savedPlaceId)
        assertEquals("Try the custard tart.", tuesdayVisit2.notes)

        // Add Friday visit via POST /stops with explicit savedPlaceId; reject cross-trip savedPlaceId.
        assertEquals(
            HttpStatusCode.BadRequest,
            client.post("$base/stops") {
                header(HttpHeaders.Authorization, bearer)
                contentType(ContentType.Application.Json)
                setBody(CreateStopRequest(expectedRevision = 8, dayDate = "2026-06-05", title = "Wrong", savedPlaceId = otherPlace.id))
            }.status,
        )
        val fridayVisit = client.post("$base/stops") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = 8,
                    dayDate = "2026-06-05",
                    category = StopCategory.FOOD,
                    title = "Morning pastel de nata",
                    location = cafeLoc,
                    savedPlaceId = cafe.id,
                ),
            )
        }.body<StopMutationResponse>().stop
        assertEquals(cafe.id, fridayVisit.savedPlaceId)

        // Rename Tuesday visit and add visit-only note -> keeps savedPlaceId and leaves savedPlace.notes untouched.
        val renamedVisit = client.patch("$base/stops/${tuesdayVisit1.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":9,"title":"Breakfast with Joao","notes":"Meet Joao at 09:00"}""")
        }.body<StopMutationResponse>()
        assertEquals(cafe.id, renamedVisit.stop.savedPlaceId)
        assertEquals("Meet Joao at 09:00", renamedVisit.stop.notes)
        assertEquals("Try the custard tart.", renamedVisit.snapshot.savedPlaces.first { it.id == cafe.id }.notes)

        // Replace venue on tuesdayVisit2 without savedPlaceId -> clears savedPlaceId automatically.
        val replacedVenue = client.patch("$base/stops/${tuesdayVisit2.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":10,"location":${AppJson.encodeToString(museumLoc)}}""")
        }.body<StopMutationResponse>()
        assertNull(replacedVenue.stop.savedPlaceId)

        // Explicitly link tuesdayVisit2 to museum, then explicitly clear via null.
        val relinked = client.patch("$base/stops/${tuesdayVisit2.id}") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":11,"savedPlaceId":"${museum.id}"}""")
        }.body<StopMutationResponse>()
        assertEquals(museum.id, relinked.stop.savedPlaceId)

        // Remove cafe from Breakfast collection via PUT -> Rainy day and visits remain intact.
        val updatedBreakfast = client.put("$base/collections/$breakfastId") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(WriteCollectionRequest(expectedRevision = 12, name = "Breakfast", placeIds = emptyList()))
        }.body<TripSnapshot>()
        assertTrue(updatedBreakfast.collections.first { it.id == breakfastId }.placeIds.isEmpty())
        assertEquals(listOf(cafe.id, museum.id), updatedBreakfast.collections.first { it.id == rainyDayId }.placeIds)

        // Delete Breakfast collection -> saved places survive.
        val afterDelCol = client.delete("$base/collections/$breakfastId?expectedRevision=13") {
            header(HttpHeaders.Authorization, bearer)
        }.body<TripSnapshot>()
        assertEquals(listOf(rainyDayId), afterDelCol.collections.map { it.id })
        assertEquals(2, afterDelCol.savedPlaces.size)

        // Unsave cafe -> detaches savedPlaceId on all visits and removes cafe from Rainy day, keeping visits intact.
        val afterUnsave = client.delete("$base/saved-places/${cafe.id}?expectedRevision=14") {
            header(HttpHeaders.Authorization, bearer)
        }.body<TripSnapshot>()
        assertEquals(listOf(museum.id), afterUnsave.savedPlaces.map { it.id })
        assertEquals(listOf(museum.id), afterUnsave.collections.single().placeIds)
        val remainingStops = afterUnsave.days.flatMap { it.stops }.associateBy { it.id }
        assertNull(remainingStops.getValue(tuesdayVisit1.id).savedPlaceId)
        assertEquals("Meet Joao at 09:00", remainingStops.getValue(tuesdayVisit1.id).notes)
        assertEquals(cafeLoc, remainingStops.getValue(tuesdayVisit1.id).location)
        assertNull(remainingStops.getValue(fridayVisit.id).savedPlaceId)
        assertEquals(museum.id, remainingStops.getValue(tuesdayVisit2.id).savedPlaceId)
    }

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

    @Test
    fun `V5 migration preserves stop_bookings IDs without merging identical reference codes`() {
        val schema = "v5_migration_test_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        database.inTransaction { conn ->
            conn.createStatement().use { stmt -> stmt.execute("CREATE SCHEMA $schema") }
        }
        try {
            Flyway.configure()
                .dataSource(database.rawDataSource)
                .schemas(schema)
                .defaultSchema(schema)
                .locations("classpath:db/migration")
                .target("4")
                .load()
                .migrate()

            val userId = UUID.randomUUID()
            val tripId = UUID.randomUUID()
            val stop1Id = UUID.randomUUID()
            val stop2Id = UUID.randomUUID()
            val booking1Id = UUID.randomUUID()
            val booking2Id = UUID.randomUUID()
            val booking3Id = UUID.randomUUID()

            database.inTransaction { conn ->
                conn.createStatement().use { stmt -> stmt.execute("SET LOCAL search_path TO $schema") }
                conn.prepareStatement(
                    "INSERT INTO users (id, username, display_name, password_hash, role) VALUES (?, 'ana', 'Ana', 'hash', 'admin')",
                ).use { stmt ->
                    stmt.setObject(1, userId)
                    stmt.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO trips (id, owner_id, title, revision) VALUES (?, ?, 'Migrated Trip', 1)",
                ).use { stmt ->
                    stmt.setObject(1, tripId)
                    stmt.setObject(2, userId)
                    stmt.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO itinerary_stops (id, trip_id, day_date, position, category, title) VALUES (?, ?, DATE '2026-08-01', 0, 'flight', 'Flight Out'), (?, ?, DATE '2026-08-05', 0, 'flight', 'Flight Back')",
                ).use { stmt ->
                    stmt.setObject(1, stop1Id)
                    stmt.setObject(2, tripId)
                    stmt.setObject(3, stop2Id)
                    stmt.setObject(4, tripId)
                    stmt.executeUpdate()
                }
                // Two stops share the same reference code 'SHARED-CODE' plus an extra booking on stop1.
                conn.prepareStatement(
                    """
                    INSERT INTO stop_bookings (id, stop_id, position, provider, reference_code, url, notes)
                    VALUES
                        (?, ?, 0, 'Airline', 'SHARED-CODE', 'https://airline.example/1', 'Seat 1A'),
                        (?, ?, 1, 'Lounge', 'LOUNGE-1', NULL, NULL),
                        (?, ?, 0, 'Airline', 'SHARED-CODE', 'https://airline.example/2', 'Seat 2B')
                    """.trimIndent(),
                ).use { stmt ->
                    stmt.setObject(1, booking1Id)
                    stmt.setObject(2, stop1Id)
                    stmt.setObject(3, booking2Id)
                    stmt.setObject(4, stop1Id)
                    stmt.setObject(5, booking3Id)
                    stmt.setObject(6, stop2Id)
                    stmt.executeUpdate()
                }
            }

            Flyway.configure()
                .dataSource(database.rawDataSource)
                .schemas(schema)
                .defaultSchema(schema)
                .locations("classpath:db/migration")
                .target("5")
                .load()
                .migrate()

            database.inTransaction { conn ->
                conn.createStatement().use { stmt -> stmt.execute("SET LOCAL search_path TO $schema") }
                // All 3 original bookings must exist separately with exact original IDs (never merged by code).
                val migrated = conn.prepareStatement(
                    "SELECT id, trip_id, title, category, provider, reference_code FROM trip_bookings",
                ).use { stmt ->
                    stmt.executeQuery().use { rs ->
                        buildMap {
                            while (rs.next()) {
                                put(
                                    rs.getObject("id", UUID::class.java),
                                    listOf(
                                        rs.getObject("trip_id", UUID::class.java).toString(),
                                        rs.getString("title"),
                                        rs.getString("category"),
                                        rs.getString("provider"),
                                        rs.getString("reference_code"),
                                    ),
                                )
                            }
                        }
                    }
                }
                assertEquals(setOf(booking1Id, booking2Id, booking3Id), migrated.keys)
                assertEquals("Flight Out", migrated.getValue(booking1Id)[1])
                assertEquals("flight", migrated.getValue(booking1Id)[2])
                assertEquals("SHARED-CODE", migrated.getValue(booking1Id)[4])
                assertEquals("Flight Back", migrated.getValue(booking3Id)[1])
                assertEquals("SHARED-CODE", migrated.getValue(booking3Id)[4])

                // Each migrated booking has exactly one stop link with preserved booking_position.
                val links = conn.prepareStatement(
                    "SELECT booking_id, stop_id, booking_position FROM trip_booking_stops",
                ).use { stmt ->
                    stmt.executeQuery().use { rs ->
                        buildMap {
                            while (rs.next()) {
                                put(
                                    rs.getObject("booking_id", UUID::class.java),
                                    rs.getObject("stop_id", UUID::class.java) to rs.getInt("booking_position"),
                                )
                            }
                        }
                    }
                }
                assertEquals(
                    mapOf(
                        booking1Id to (stop1Id to 0),
                        booking2Id to (stop1Id to 1),
                        booking3Id to (stop2Id to 0),
                    ),
                    links,
                )

                // Legacy stop_bookings table was dropped.
                val stopBookingsExists = conn.prepareStatement(
                    "SELECT to_regclass(?)",
                ).use { stmt ->
                    stmt.setString(1, "$schema.stop_bookings")
                    stmt.executeQuery().use { rs -> rs.next() && rs.getString(1) != null }
                }
                assertFalse(stopBookingsExists)
            }
        } finally {
            database.inTransaction { conn ->
                conn.createStatement().use { stmt -> stmt.execute("DROP SCHEMA IF EXISTS $schema CASCADE") }
            }
        }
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
