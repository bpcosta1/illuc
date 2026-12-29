package app.illuc.backend

import app.illuc.backend.auth.AdminCreateUserRequest
import app.illuc.backend.auth.InitialSetupRequest
import app.illuc.backend.auth.InstanceRole
import app.illuc.backend.auth.LoginRequest
import app.illuc.backend.auth.LoginResponse
import app.illuc.backend.auth.PasswordHasher
import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.TravelLegMode
import app.illuc.backend.itinerary.WriteTravelLegPreferenceRequest
import app.illuc.backend.trips.AcceptTripInvitationResponse
import app.illuc.backend.trips.AllTripsSnapshotResponse
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.CreatedTripInvitationResponse
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.trips.WriteBookingRequest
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
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.testcontainers.postgresql.PostgreSQLContainer
import java.nio.file.Files
import java.nio.file.Path

class ScheduleAndTravelPreferencesTest {
    companion object {
        private val postgres = PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("illuc_schedule_test")
            .withUsername("illuc")
            .withPassword("illuc_test_pw")

        private lateinit var database: Database
        private lateinit var webDir: Path
        private lateinit var config: AppConfig
        private val passwordHasher = PasswordHasher(iterations = 10_000)

        @JvmStatic
        @BeforeAll
        fun setUpAll() {
            postgres.start()
            webDir = Files.createDirectory(Files.createTempDirectory("illuc-sched-web").resolve("web"))
            Files.writeString(webDir.resolve("index.html"), "<!doctype html><html><body>OK</body></html>")
            config = AppConfig(
                host = "127.0.0.1",
                port = 8080,
                jdbcDatabaseUrl = postgres.jdbcUrl,
                dbUser = postgres.username,
                dbPassword = postgres.password,
                dbMaxPoolSize = 5,
                setupToken = "setup-token-schedule-test",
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
            if (::database.isInitialized) database.close()
            if (::webDir.isInitialized) webDir.parent.toFile().deleteRecursively()
            postgres.stop()
        }
    }

    @BeforeEach
    fun cleanDatabase() {
        database.inTransaction { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    "TRUNCATE TABLE trip_travel_leg_preferences, invitations, trip_members, trip_booking_stops, trip_bookings, place_collection_items, place_collections, trip_days, saved_routes, saved_places, itinerary_stops, trips, sessions, users CASCADE",
                )
            }
        }
    }

    private fun withApp(block: suspend (HttpClient) -> Unit) = testApplication {
        application {
            illucModule(config = config, database = database, passwordHasher = passwordHasher)
        }
        val client = createClient {
            install(ContentNegotiation) { json(AppJson) }
        }
        block(client)
    }

    private suspend fun setupOwnerAndViewer(client: HttpClient): Triple<String, String, String> {
        val ownerLogin = client.post("/api/v1/auth/setup") {
            contentType(ContentType.Application.Json)
            setBody(
                InitialSetupRequest(
                    setupToken = "setup-token-schedule-test",
                    username = "owner",
                    displayName = "Owner",
                    password = "correct-horse-battery-staple",
                ),
            )
        }.body<LoginResponse>()

        client.post("/api/v1/admin/users") {
            header(HttpHeaders.Authorization, "Bearer ${ownerLogin.token}")
            contentType(ContentType.Application.Json)
            setBody(
                AdminCreateUserRequest(
                    username = "viewer",
                    displayName = "Viewer",
                    password = "viewer-password-1234",
                    role = InstanceRole.USER,
                ),
            )
        }
        client.post("/api/v1/admin/users") {
            header(HttpHeaders.Authorization, "Bearer ${ownerLogin.token}")
            contentType(ContentType.Application.Json)
            setBody(
                AdminCreateUserRequest(
                    username = "outsider",
                    displayName = "Outsider",
                    password = "outsider-password-1234",
                    role = InstanceRole.USER,
                ),
            )
        }

        val viewerToken = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = "viewer", password = "viewer-password-1234"))
        }.body<LoginResponse>().token

        val outsiderToken = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = "outsider", password = "outsider-password-1234"))
        }.body<LoginResponse>().token

        return Triple(ownerLogin.token, viewerToken, outsiderToken)
    }

    @Test
    fun `visit duration supports timed and unscheduled stops, omitted vs null patch, and preserves booking times on move`() = withApp { client ->
        val (ownerToken, _, _) = setupOwnerAndViewer(client)

        val created = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateTripRequest(
                    title = "Porto Weekend",
                    startDate = "2027-05-14",
                    endDate = "2027-05-18",
                    homeTimeZone = "Europe/Lisbon",
                ),
            )
        }.body<TripSnapshot>()
        val tripId = created.trip.id

        // Unscheduled flexible visit with planned duration (no start/end)
        val unscheduledResp = client.post("/api/v1/trips/$tripId/stops") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = created.trip.revision,
                    dayDate = "2027-05-15",
                    category = StopCategory.ACTIVITY,
                    title = "Flexible Museum",
                    durationMinutes = 90,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, unscheduledResp.status)
        val unscheduled = unscheduledResp.body<StopMutationResponse>()
        assertNull(unscheduled.stop.start)
        assertNull(unscheduled.stop.end)
        assertEquals(90, unscheduled.stop.durationMinutes)

        // Omitting durationMinutes keeps 90
        val renameResp = client.patch("/api/v1/trips/$tripId/stops/${unscheduled.stop.id}") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":${unscheduled.snapshot.trip.revision},"title":"Flexible Art Museum"}""")
        }.body<StopMutationResponse>()
        assertEquals(90, renameResp.stop.durationMinutes)

        // Explicit null clears durationMinutes
        val clearResp = client.patch("/api/v1/trips/$tripId/stops/${unscheduled.stop.id}") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision":${renameResp.snapshot.trip.revision},"durationMinutes":null}""")
        }.body<StopMutationResponse>()
        assertNull(clearResp.stop.durationMinutes)

        // Invalid duration (0 or > 10080) returns 400
        val badDuration = client.post("/api/v1/trips/$tripId/stops") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = clearResp.snapshot.trip.revision,
                    dayDate = "2027-05-15",
                    category = StopCategory.FOOD,
                    title = "Invalid Lunch",
                    durationMinutes = 0,
                ),
            )
        }
        assertEquals(HttpStatusCode.BadRequest, badDuration.status)

        // Booked meal with start + end + durationMinutes; moving stop must preserve booking confirmed times
        val meal = client.post("/api/v1/trips/$tripId/stops") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = clearResp.snapshot.trip.revision,
                    dayDate = "2027-05-15",
                    category = StopCategory.FOOD,
                    title = "Taberna Lunch",
                    start = LocalMoment("2027-05-15", "11:10", "Europe/Lisbon"),
                    end = LocalMoment("2027-05-15", "12:10", "Europe/Lisbon"),
                    durationMinutes = 60,
                ),
            )
        }.body<StopMutationResponse>()

        val bookedSnapshot = client.post("/api/v1/trips/$tripId/bookings") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                WriteBookingRequest(
                    expectedRevision = meal.snapshot.trip.revision,
                    title = "Taberna Reservation",
                    category = BookingCategory.FOOD,
                    stopIds = listOf(meal.stop.id),
                    referenceCode = "TAB-1110",
                    start = LocalMoment("2027-05-15", "11:10", "Europe/Lisbon"),
                    end = LocalMoment("2027-05-15", "12:10", "Europe/Lisbon"),
                ),
            )
        }.body<TripSnapshot>()

        val moved = client.post("/api/v1/trips/$tripId/stops/${meal.stop.id}/move") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                MoveStopRequest(
                    expectedRevision = bookedSnapshot.trip.revision,
                    targetDayDate = "2027-05-16",
                    clearTimes = false,
                ),
            )
        }.body<TripSnapshot>()
        val movedStop = moved.days.flatMap { it.stops }.single { it.id == meal.stop.id }
        assertEquals("2027-05-16", movedStop.dayDate)
        assertEquals("2027-05-16", movedStop.start?.date)
        assertEquals(60, movedStop.durationMinutes)
        // Linked booking keeps its original confirmed date and time!
        val bookingAfterMove = moved.bookings.single()
        assertEquals("2027-05-15", bookingAfterMove.start?.date)
        assertEquals("11:10", bookingAfterMove.start?.time)
    }

    @Test
    fun `persists ordered travel leg preferences including stay origins, manual transit, skip, auth, stale revision and stop cleanup`() = withApp { client ->
        val (ownerToken, viewerToken, outsiderToken) = setupOwnerAndViewer(client)

        val tripSnap = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Lisbon", startDate = "2027-05-14", endDate = "2027-05-18", homeTimeZone = "Europe/Lisbon"))
        }.body<TripSnapshot>()
        val tripId = tripSnap.trip.id

        // Invite viewer
        val invite = client.post("/api/v1/trips/$tripId/invitations") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.VIEWER))
        }.body<CreatedTripInvitationResponse>()
        client.post("/api/v1/trip-invitations/${invite.token}/accept") {
            header(HttpHeaders.Authorization, "Bearer $viewerToken")
        }.body<AcceptTripInvitationResponse>()

        val afterInvite = client.get("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<TripSnapshot>()

        val stayStop = client.post("/api/v1/trips/$tripId/stops") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = afterInvite.trip.revision,
                    dayDate = "2027-05-14",
                    category = StopCategory.LODGING,
                    title = "Hotel Alma",
                    start = LocalMoment("2027-05-14", "15:00", "Europe/Lisbon"),
                    end = LocalMoment("2027-05-18", "11:00", "Europe/Lisbon"),
                    location = Location("Hotel Alma", latitude = 38.711, longitude = -9.139),
                ),
            )
        }.body<StopMutationResponse>()

        val stop1 = client.post("/api/v1/trips/$tripId/stops") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = stayStop.snapshot.trip.revision,
                    dayDate = "2027-05-15",
                    category = StopCategory.ACTIVITY,
                    title = "Castelo",
                    location = Location("Castelo", latitude = 38.7139, longitude = -9.1334),
                ),
            )
        }.body<StopMutationResponse>()

        val stop2 = client.post("/api/v1/trips/$tripId/stops") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateStopRequest(
                    expectedRevision = stop1.snapshot.trip.revision,
                    dayDate = "2027-05-15",
                    category = StopCategory.FOOD,
                    title = "Time Out Market",
                    location = Location("Time Out Market", latitude = 38.707, longitude = -9.146),
                ),
            )
        }.body<StopMutationResponse>()

        val stayOriginKey = "stay:${stayStop.stop.id}"
        val stop1Key = "stop:${stop1.stop.id}"
        val stop2Key = "stop:${stop2.stop.id}"

        // Viewer gets 403, outsider gets 404
        val viewerWrite = client.put("/api/v1/trips/$tripId/travel-legs") {
            header(HttpHeaders.Authorization, "Bearer $viewerToken")
            contentType(ContentType.Application.Json)
            setBody(
                WriteTravelLegPreferenceRequest(
                    expectedRevision = stop2.snapshot.trip.revision,
                    fromEndpoint = stayOriginKey,
                    toEndpoint = stop1Key,
                    mode = TravelLegMode.TRANSIT,
                    manualDurationMinutes = 22,
                ),
            )
        }
        assertEquals(HttpStatusCode.Forbidden, viewerWrite.status)

        val outsiderWrite = client.put("/api/v1/trips/$tripId/travel-legs") {
            header(HttpHeaders.Authorization, "Bearer $outsiderToken")
            contentType(ContentType.Application.Json)
            setBody(
                WriteTravelLegPreferenceRequest(
                    expectedRevision = stop2.snapshot.trip.revision,
                    fromEndpoint = stayOriginKey,
                    toEndpoint = stop1Key,
                    mode = TravelLegMode.CYCLING,
                ),
            )
        }
        assertEquals(HttpStatusCode.NotFound, outsiderWrite.status)

        // Validation: out-of-range transit manual duration fails; walking with manual duration fails
        val invalidManual = client.put("/api/v1/trips/$tripId/travel-legs") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                WriteTravelLegPreferenceRequest(
                    expectedRevision = stop2.snapshot.trip.revision,
                    fromEndpoint = stayOriginKey,
                    toEndpoint = stop1Key,
                    mode = TravelLegMode.TRANSIT,
                    manualDurationMinutes = 0,
                ),
            )
        }
        assertEquals(HttpStatusCode.BadRequest, invalidManual.status)

        val extraManual = client.put("/api/v1/trips/$tripId/travel-legs") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                WriteTravelLegPreferenceRequest(
                    expectedRevision = stop2.snapshot.trip.revision,
                    fromEndpoint = stayOriginKey,
                    toEndpoint = stop1Key,
                    mode = TravelLegMode.WALKING,
                    manualDurationMinutes = 15,
                ),
            )
        }
        assertEquals(HttpStatusCode.BadRequest, extraManual.status)

        // Auto public transport preference (no manual override) is allowed for live transit previews
        val savedAutoTransit = client.put("/api/v1/trips/$tripId/travel-legs") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                WriteTravelLegPreferenceRequest(
                    expectedRevision = stop2.snapshot.trip.revision,
                    fromEndpoint = stayOriginKey,
                    toEndpoint = stop1Key,
                    mode = TravelLegMode.TRANSIT,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, savedAutoTransit.status)
        val snapAfterAutoTransit = savedAutoTransit.body<TripSnapshot>()
        assertEquals(1, snapAfterAutoTransit.travelLegPreferences.size)
        assertEquals(TravelLegMode.TRANSIT, snapAfterAutoTransit.travelLegPreferences.single().mode)
        assertNull(snapAfterAutoTransit.travelLegPreferences.single().manualDurationMinutes)

        // Save manual transit preference override from derived stay origin -> stop 1
        val savedTransit = client.put("/api/v1/trips/$tripId/travel-legs") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                WriteTravelLegPreferenceRequest(
                    expectedRevision = snapAfterAutoTransit.trip.revision,
                    fromEndpoint = stayOriginKey,
                    toEndpoint = stop1Key,
                    mode = TravelLegMode.TRANSIT,
                    manualDurationMinutes = 22,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, savedTransit.status)
        val snapAfterTransit = savedTransit.body<TripSnapshot>()
        assertEquals(1, snapAfterTransit.travelLegPreferences.size)
        assertEquals(TravelLegMode.TRANSIT, snapAfterTransit.travelLegPreferences.single().mode)
        assertEquals(22, snapAfterTransit.travelLegPreferences.single().manualDurationMinutes)

        // Stale revision gets 409
        val staleWrite = client.put("/api/v1/trips/$tripId/travel-legs") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                WriteTravelLegPreferenceRequest(
                    expectedRevision = stop2.snapshot.trip.revision,
                    fromEndpoint = stop1Key,
                    toEndpoint = stop2Key,
                    mode = TravelLegMode.SKIP,
                ),
            )
        }
        assertEquals(HttpStatusCode.Conflict, staleWrite.status)
        assertEquals("stale_revision", staleWrite.body<ApiErrorResponse>().code)

        // Save skip preference for stop 1 -> stop 2
        val snapAfterSkip = client.put("/api/v1/trips/$tripId/travel-legs") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(
                WriteTravelLegPreferenceRequest(
                    expectedRevision = snapAfterTransit.trip.revision,
                    fromEndpoint = stop1Key,
                    toEndpoint = stop2Key,
                    mode = TravelLegMode.SKIP,
                ),
            )
        }.body<TripSnapshot>()
        assertEquals(2, snapAfterSkip.travelLegPreferences.size)

        // Cross-client reload via /api/v1/snapshot returns both preferences to viewer too
        val allSnapshots = client.get("/api/v1/snapshot") {
            header(HttpHeaders.Authorization, "Bearer $viewerToken")
        }.body<AllTripsSnapshotResponse>()
        val reloaded = allSnapshots.trips.single()
        assertEquals(2, reloaded.travelLegPreferences.size)
        assertTrue(reloaded.travelLegPreferences.any { it.fromEndpoint == stayOriginKey && it.mode == TravelLegMode.TRANSIT && it.manualDurationMinutes == 22 })
        assertTrue(reloaded.travelLegPreferences.any { it.fromEndpoint == stop1Key && it.toEndpoint == stop2Key && it.mode == TravelLegMode.SKIP })

        // Deleting stop2 removes stop1 -> stop2 preference while keeping stay -> stop1
        val afterDeleteStop = client.delete("/api/v1/trips/$tripId/stops/${stop2.stop.id}?expectedRevision=${snapAfterSkip.trip.revision}") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<TripSnapshot>()
        assertEquals(1, afterDeleteStop.travelLegPreferences.size)
        assertEquals(stayOriginKey, afterDeleteStop.travelLegPreferences.single().fromEndpoint)

        // Explicitly delete stay -> stop1 preference
        val afterDeletePref = client.delete(
            "/api/v1/trips/$tripId/travel-legs?fromEndpoint=$stayOriginKey&toEndpoint=$stop1Key&expectedRevision=${afterDeleteStop.trip.revision}",
        ) {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<TripSnapshot>()
        assertTrue(afterDeletePref.travelLegPreferences.isEmpty())
    }

    @Test
    fun `flyway V10 upgrades existing V8 database preserving stops and defaults`() {
        val upgradeContainer = PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("illuc_v8_to_v10")
            .withUsername("illuc")
            .withPassword("illuc_pw")
        upgradeContainer.start()
        try {
            val flywayV8 = Flyway.configure()
                .dataSource(upgradeContainer.jdbcUrl, upgradeContainer.username, upgradeContainer.password)
                .locations("classpath:db/migration")
                .target("8")
                .load()
            flywayV8.migrate()

            val upgradeConfig = config.copy(
                jdbcDatabaseUrl = upgradeContainer.jdbcUrl,
                dbUser = upgradeContainer.username,
                dbPassword = upgradeContainer.password,
            )
            Database.connect(upgradeConfig).use { upgradeDb ->
                // Seed a representative pre-V10 user, trip, and stop
                val userId = java.util.UUID.randomUUID()
                val tripId = java.util.UUID.randomUUID()
                val stopId = java.util.UUID.randomUUID()
                upgradeDb.inTransaction { conn ->
                    conn.prepareStatement(
                        "INSERT INTO users (id, username, display_name, password_hash, role, status) VALUES (?, 'legacy', 'Legacy', 'hash', 'admin', 'active')",
                    ).use { stmt ->
                        stmt.setObject(1, userId)
                        stmt.executeUpdate()
                    }
                    conn.prepareStatement(
                        "INSERT INTO trips (id, owner_id, title, revision) VALUES (?, ?, 'Legacy Trip', 3)",
                    ).use { stmt ->
                        stmt.setObject(1, tripId)
                        stmt.setObject(2, userId)
                        stmt.executeUpdate()
                    }
                    conn.prepareStatement(
                        "INSERT INTO itinerary_stops (id, trip_id, day_date, position, category, title) VALUES (?, ?, DATE '2027-05-15', 0, 'activity', 'Legacy Stop')",
                    ).use { stmt ->
                        stmt.setObject(1, stopId)
                        stmt.setObject(2, tripId)
                        stmt.executeUpdate()
                    }
                }

                // Apply V10 migration
                upgradeDb.migrate()

                val snapshot = upgradeDb.inTransaction { conn ->
                    app.illuc.backend.trips.TripRepository().loadTripSnapshot(
                        conn = conn,
                        tripId = tripId,
                        userId = userId,
                        generatedAt = java.time.Instant.now(),
                    )
                }
                assertEquals(3L, snapshot.trip.revision)
                val stop = snapshot.days.single().stops.single()
                assertEquals("Legacy Stop", stop.title)
                assertNull(stop.durationMinutes)
                assertTrue(snapshot.travelLegPreferences.isEmpty())
            }
        } finally {
            upgradeContainer.stop()
        }
    }
}
