package app.illuc.android.data.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.auth.SecretBox
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.local.IllucDatabase
import app.illuc.android.data.local.LocalTicketFileStore
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TripRole
import app.illuc.android.ui.maps.OfflineMapCleaner
import app.illuc.android.ui.maps.DayRoutingEngine
import app.illuc.android.ui.screens.BookingsTimeline
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripEventPlanning
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OfflineRepositoryAndIsolationTest {

    private lateinit var context: Context
    private lateinit var database: IllucDatabase
    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String
    private lateinit var secretBox: TestSecretBox

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        database = Room.inMemoryDatabaseBuilder(context, IllucDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        secretBox = TestSecretBox()
    }

    @After
    fun tearDown() {
        database.close()
        server.close()
    }

    @Test
    fun `separates wrong password from server connection failure`() = runTest {
        val store = SecureSessionStore(
            prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE),
            secretBox = secretBox,
        )
        val repo = IllucRepository(IllucApiClient(), database.illucDao(), store)

        // Wrong password: /api/v1/info succeeds, /api/v1/auth/login returns 401
        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(
            jsonResponse(
                401,
                """{"code":"invalid_credentials","message":"Invalid username or password."}""",
            ),
        )
        val badPass = repo.signIn(baseUrl, "alice", "wrong-password", "Pixel 9")
        assertTrue(badPass is SignInResult.InvalidCredentials)

        // Disabled account returns distinct server message
        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(
            jsonResponse(
                401,
                """{"code":"account_disabled","message":"This account has been disabled."}""",
            ),
        )
        val disabled = repo.signIn(baseUrl, "alice", "correct-password", "Pixel 9")
        assertTrue(disabled is SignInResult.InvalidCredentials)
        assertEquals("This account has been disabled.", (disabled as SignInResult.InvalidCredentials).message)

        // Uninitialized server blocks login until initial web setup completes
        server.enqueue(
            jsonResponse(
                200,
                """{"name":"Illuc","version":"0.2.0","apiVersions":["v1"],"authMode":"accounts","singleHousehold":false,"needsSetup":true,"registrationMode":"invite_only"}""",
            ),
        )
        val needsSetup = repo.signIn(baseUrl, "alice", "correct-password", "Pixel 9")
        assertTrue(needsSetup is SignInResult.ServerProblem)

        // Connection failure: server shut down
        server.close()
        val offline = repo.signIn(baseUrl, "alice", "anything", "Pixel 9")
        assertTrue(offline is SignInResult.ConnectionError)
    }

    @Test
    fun `cold start in airplane mode reads saved itinerary, bookings, times, and refresh timestamp`() = runTest {
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        val fixedClock = Clock.fixed(Instant.parse("2026-10-09T14:30:00Z"), ZoneOffset.UTC)
        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val repo = IllucRepository(IllucApiClient(), database.illucDao(), store, fixedClock)

        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_SESSION_1_JSON))
        server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))

        val signIn = repo.signIn(baseUrl, "alice", "correct-password", "Pixel 9")
        assertTrue(signIn is SignInResult.Success)
        assertNull((signIn as SignInResult.Success).initialSyncWarning)
        assertEquals("alice", signIn.session.username)
        assertEquals("Alice", signIn.session.displayName)

        // Verify token is stored encrypted, not plaintext
        val rawStored = prefs.all.values.joinToString(" ")
        assertTrue(!rawStored.contains("tok-session-1"))

        // Simulate airplane mode + cold app restart: shut down server and recreate store + repository
        server.close()
        val coldStartStore = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val coldStartRepo = IllucRepository(IllucApiClient(), database.illucDao(), coldStartStore, fixedClock)

        assertNotNull(coldStartRepo.activeSession.value)
        assertEquals("alice", coldStartRepo.activeSession.value!!.username)
        val trips = coldStartRepo.observeTrips().first()
        assertEquals(1, trips.size)
        assertEquals("Lisbon to Tokyo Autumn", trips[0].title)
        assertEquals(2, trips[0].stopCount)
        assertEquals(TripRole.OWNER, trips[0].role)
        assertEquals(2, trips[0].memberCount)

        val meta = coldStartRepo.observeSyncMetadata().first()
        assertEquals(Instant.parse("2026-10-09T14:30:00Z"), meta.lastRefreshedAt)

        val snapshot = coldStartRepo.observeTripSnapshot("trip-1").first()
        assertNotNull(snapshot)
        assertEquals(Instant.parse("2026-10-09T14:30:00Z"), snapshot!!.lastRefreshedAt)
        val stops = snapshot.days.single().stops
        assertEquals(listOf("Overnight flight TP 1042", "Park Hotel Tokyo Check-in"), stops.map { it.title })
        assertEquals("22:15", stops[0].start!!.time)
        assertEquals("Europe/Lisbon", stops[0].start!!.timeZone)
        assertEquals("2026-10-11", stops[0].end!!.date)
        assertEquals("Asia/Tokyo", stops[0].end!!.timeZone)
        assertEquals("Humberto Delgado Airport", stops[0].location!!.name)
        assertEquals("Haneda Airport Terminal 3", stops[0].arrivalLocation!!.name)
        assertEquals("PNR9X4", stops[0].bookings.single().referenceCode)
        assertEquals("delayed", stops[1].progress.apiValue)
        assertEquals("16:45", stops[1].departureTime)

        // Failed refresh offline retains the previous saved snapshot untouched
        val failedRefresh = coldStartRepo.refreshAllTrips()
        assertTrue(failedRefresh is ApiResult.Failure)
        val stillCached = coldStartRepo.observeTripSnapshot("trip-1").first()
        assertNotNull(stillCached)
        assertEquals(2, stillCached!!.allStops.size)
    }

    @Test
    fun `sign out and 401 revocation wipe encrypted session and cached trips`() = runTest {
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val repo = IllucRepository(IllucApiClient(), database.illucDao(), store)

        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_SESSION_1_JSON))
        server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
        assertTrue(repo.signIn(baseUrl, "alice", "pw", "Phone") is SignInResult.Success)
        assertEquals(1, repo.observeTrips().first().size)

        // Sign out succeeds and clears cache even if server logout call fails offline
        server.enqueue(jsonResponse(204, ""))
        repo.signOut()
        assertNull(repo.activeSession.value)
        assertTrue(repo.observeTrips().first().isEmpty())
        assertNull(repo.observeTripSnapshot("trip-1").first())

        // Re-sign-in with a second account/session -> distinct namespace key
        val ns1 = SecureSessionStore.computeNamespaceKey(baseUrl, "sess-1", "user-1")
        val ns2 = SecureSessionStore.computeNamespaceKey(baseUrl, "sess-2", "user-2")
        assertNotEquals(ns1, ns2)

        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_SESSION_2_JSON))
        server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
        assertTrue(repo.signIn(baseUrl, "joao", "pw", "Phone 2") is SignInResult.Success)
        assertEquals(1, repo.observeTrips().first().size)

        // 401 on refresh immediately revokes local session and wipes Room cache
        server.enqueue(jsonResponse(401, """{"code":"session_revoked","message":"Revoked."}"""))
        val refresh = repo.refreshAllTrips()
        assertTrue(refresh is ApiResult.Failure)
        assertNull(repo.activeSession.value)
        assertNotNull(repo.sessionExpiredMessage.value)
        assertTrue(repo.observeTrips().first().isEmpty())
    }

    @Test
    fun `removing a user from a trip clears their offline copy on next sync`() = runTest {
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        val fixedClock = Clock.fixed(Instant.parse("2026-10-09T14:30:00Z"), ZoneOffset.UTC)
        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val dao = database.illucDao()
        val repo = IllucRepository(IllucApiClient(), dao, store, fixedClock)

        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_SESSION_2_JSON))
        server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
        assertTrue(repo.signIn(baseUrl, "joao", "pw", "Phone") is SignInResult.Success)
        val ns = repo.activeSession.value!!.namespaceKey
        assertNotNull(repo.observeTripSnapshot("trip-1").first())
        assertEquals(2, dao.observeStopsForTrip(ns, "trip-1").first().size)
        assertEquals(1, dao.observeBookingsForTrip(ns, "trip-1").first().size)

        // User is removed from trip-1; next full sync returns empty list (even within the same millisecond)
        server.enqueue(jsonResponse(200, """{"snapshotVersion":1,"generatedAt":"2026-10-09T14:30:00Z","trips":[]}"""))
        assertTrue(repo.refreshAllTrips() is ApiResult.Success)
        assertTrue(repo.observeTrips().first().isEmpty())
        assertNull(repo.observeTripSnapshot("trip-1").first())
        assertTrue(dao.observeStopsForTrip(ns, "trip-1").first().isEmpty())
        assertTrue(dao.observeBookingsForTrip(ns, "trip-1").first().isEmpty())

        // Re-cache trip-1 and verify 404 on single-trip refresh also purges cached data immediately
        server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
        assertTrue(repo.refreshAllTrips() is ApiResult.Success)
        assertNotNull(repo.observeTripSnapshot("trip-1").first())

        server.enqueue(jsonResponse(404, """{"code":"not_found","message":"Trip not found."}"""))
        val singleRefresh = repo.refreshTrip("trip-1")
        assertTrue(singleRefresh is ApiResult.Failure)
        assertNull(repo.observeTripSnapshot("trip-1").first())
        assertTrue(dao.observeStopsForTrip(ns, "trip-1").first().isEmpty())
    }

    @Test
    fun `refreshTrip handles 304 Not Modified and updates last refresh timestamp`() = runTest {
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        val t1 = Instant.parse("2026-10-09T14:00:00Z")
        val t2 = Instant.parse("2026-10-09T15:15:00Z")
        var currentInstant = t1
        val mutableClock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId) = this
            override fun instant() = currentInstant
        }

        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val repo = IllucRepository(IllucApiClient(), database.illucDao(), store, mutableClock)

        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_SESSION_1_JSON))
        server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
        assertTrue(repo.signIn(baseUrl, "alice", "pw", "Phone") is SignInResult.Success)

        currentInstant = t2
        server.enqueue(
            MockResponse.Builder()
                .code(304)
                .addHeader("ETag", "\"rev-2\"")
                .build(),
        )
        val refreshed = repo.refreshTrip("trip-1")
        assertTrue(refreshed is ApiResult.Success)
        assertTrue((refreshed as ApiResult.Success).data is TripFetchResult.NotModified)

        val snap = repo.observeTripSnapshot("trip-1").first()!!
        assertEquals(t2, snap.lastRefreshedAt)
        assertEquals(2, snap.allStops.size)
    }

    @Test
    fun `legacy Room rows request a full map-aware snapshot before using the revision ETag`() = runTest {
        val store = SecureSessionStore(
            prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE),
            secretBox = secretBox,
        )
        val dao = database.illucDao()
        val repo = IllucRepository(IllucApiClient(), dao, store)
        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_SESSION_1_JSON))
        server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
        assertTrue(repo.signIn(baseUrl, "alice", "pw", "Phone") is SignInResult.Success)
        repeat(3) { server.takeRequest() }

        val namespace = repo.activeSession.value!!.namespaceKey
        val cached = dao.getTrip(namespace, "trip-1")!!
        dao.upsertTrips(listOf(cached.copy(mapsSynced = false)))
        val fullSnapshot = Json.parseToJsonElement(ALL_TRIPS_SNAPSHOT_JSON).jsonObject
            .getValue("trips").jsonArray.single().toString()
        server.enqueue(jsonResponse(200, fullSnapshot))
        assertTrue(repo.refreshTrip("trip-1") is ApiResult.Success)
        assertNull(server.takeRequest().headers["If-None-Match"])
        assertTrue(dao.getTrip(namespace, "trip-1")!!.mapsSynced)

        server.enqueue(MockResponse.Builder().code(304).build())
        assertTrue(repo.refreshTrip("trip-1") is ApiResult.Success)
        assertEquals("\"rev-${cached.revision}\"", server.takeRequest().headers["If-None-Match"])
    }

    @Test
    fun `disk snapshots retain destination and map items on failed sync and isolate them across sessions`() = runTest {
        val name = "maps-storage-test.db"
        context.deleteDatabase(name)
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val destination = PlaceLocation(
            name = "Lisbon",
            address = "Portugal",
            latitude = 38.72,
            longitude = -9.14,
            metadata = LocationMetadata("city", "Europe/Lisbon", "local", "lisbon", listOf("Data credit")),
        )
        val mapsSnapshot = ALL_TRIPS_SNAPSHOT_JSON.replaceFirst(
            "\"trip\": {",
            "\"trip\": {\"destination\": ${IllucApiClient.defaultJson().encodeToString(destination)},",
        ).replaceFirst(
            "\"days\": [",
            """
            "savedPlaces": [{
                "id": "p1", "tripId": "trip-1",
                "location": {"name": "Museum", "latitude": 38.7, "longitude": -9.1,
                    "metadata": {"source": "local", "timeZone": "Europe/Lisbon", "attribution": ["Data credit"]}},
                "createdAt": "2026-10-09T14:00:00Z", "updatedAt": "2026-10-09T14:00:00Z"
            }],
            "savedRoutes": [{
                "id": "r1", "tripId": "trip-1", "name": "Morning walk", "mode": "walking",
                "waypoints": [{"latitude":38.7,"longitude":-9.1,"fixed":false},
                    {"latitude":38.71,"longitude":-9.12,"fixed":false}],
                "route": {"order":[0,1],"geometry":{"type":"MultiLineString","coordinates":[[[-9.1,38.7],[-9.12,38.71]]]},
                    "distanceMeters":2200,"durationSeconds":1400,"attribution":["Route credit"],
                    "legs":[{"fromIndex":0,"toIndex":1,"distanceMeters":2200,"durationSeconds":1400}]},
                "createdAt": "2026-10-09T14:00:00Z"
            }],
            "days": [
            """.trimIndent(),
        )
        try {
            val initialDisk = Room.databaseBuilder(context, IllucDatabase::class.java, name).build()
            try {
                val disk = initialDisk
                val first = IllucRepository(IllucApiClient(), disk.illucDao(), store)
                server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
                server.enqueue(jsonResponse(200, LOGIN_SESSION_1_JSON))
                server.enqueue(jsonResponse(200, mapsSnapshot))
                assertTrue(first.signIn(baseUrl, "alice", "pw", "Phone") is SignInResult.Success)
                server.enqueue(jsonResponse(200, """{"style":{"mode":"disabled","attribution":[]},"capabilities":{"manualPins":true,"savedPlaces":true}}"""))
                assertTrue(first.refreshMapsConfig() is ApiResult.Success)
            } finally {
                initialDisk.close()
            }
            val reopenedDisk = Room.databaseBuilder(context, IllucDatabase::class.java, name).build()
            try {
                val disk = reopenedDisk
                val reopened = IllucRepository(IllucApiClient(), disk.illucDao(), store)
                val before = reopened.observeTripSnapshot("trip-1").first()!!
                assertEquals(destination, before.trip.destination)
                assertEquals(destination, reopened.observeTrips().first().single().destination)
                assertEquals("Europe/Lisbon", before.savedPlaces.single().location.metadata?.timeZone)
                assertEquals(listOf(-9.12, 38.71), before.savedRoutes.single().route.geometry.coordinates.single().last())
                val config = reopened.observeMapsConfig().first()!!
                assertEquals("disabled", config.style.mode)
                assertTrue(config.capabilities.manualPins && !config.capabilities.routing)

                server.enqueue(jsonResponse(503, "{}"))
                assertTrue(reopened.refreshAllTrips() is ApiResult.Failure)
                assertEquals(before, reopened.observeTripSnapshot("trip-1").first())
                val oldNamespace = reopened.activeSession.value!!.namespaceKey

                server.enqueue(jsonResponse(204, ""))
                reopened.signOut()
                assertNull(reopened.observeMapsConfig().first())
                assertTrue(disk.illucDao().observeMapItems(oldNamespace, "trip-1").first().isEmpty())

                server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
                server.enqueue(jsonResponse(200, LOGIN_SESSION_2_JSON))
                server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
                assertTrue(reopened.signIn(baseUrl, "joao", "pw", "Phone") is SignInResult.Success)
                val next = reopened.observeTripSnapshot("trip-1").first()!!
                assertNull(next.trip.destination)
                assertNull(reopened.observeTrips().first().single().destination)
                assertTrue(next.savedPlaces.isEmpty() && next.savedRoutes.isEmpty())
            } finally {
                reopenedDisk.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `cached saved places and routes preserve creation order instead of id order`() = runTest {
        val store = SecureSessionStore(
            prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE),
            secretBox = secretBox,
        )
        val repo = IllucRepository(IllucApiClient(), database.illucDao(), store)
        val orderedSnapshot = ALL_TRIPS_SNAPSHOT_JSON.replaceFirst(
            "\"days\": [",
            """
            "savedPlaces": [
                {
                    "id": "z-early", "tripId": "trip-1",
                    "location": {"name": "First Spot", "latitude": 38.7, "longitude": -9.1},
                    "createdAt": "2026-10-09T10:00:00Z", "updatedAt": "2026-10-09T10:00:00Z"
                },
                {
                    "id": "a-late", "tripId": "trip-1",
                    "location": {"name": "Second Spot", "latitude": 38.72, "longitude": -9.14},
                    "createdAt": "2026-10-09T12:00:00Z", "updatedAt": "2026-10-09T12:00:00Z"
                }
            ],
            "savedRoutes": [
                {
                    "id": "z-route", "tripId": "trip-1", "name": "Morning walk", "mode": "walking",
                    "waypoints": [{"latitude":38.7,"longitude":-9.1,"fixed":false},{"latitude":38.71,"longitude":-9.12,"fixed":false}],
                    "route": {"order":[0,1],"geometry":{"type":"MultiLineString","coordinates":[[[-9.1,38.7],[-9.12,38.71]]]},
                        "distanceMeters":1200,"durationSeconds":900,"attribution":["Route credit"],
                        "legs":[{"fromIndex":0,"toIndex":1,"distanceMeters":1200,"durationSeconds":900}]},
                    "createdAt": "2026-10-09T09:00:00Z"
                },
                {
                    "id": "a-route", "tripId": "trip-1", "name": "Evening walk", "mode": "walking",
                    "waypoints": [{"latitude":38.71,"longitude":-9.12,"fixed":false},{"latitude":38.72,"longitude":-9.14,"fixed":false}],
                    "route": {"order":[0,1],"geometry":{"type":"MultiLineString","coordinates":[[[-9.12,38.71],[-9.14,38.72]]]},
                        "distanceMeters":1400,"durationSeconds":1000,"attribution":["Route credit"],
                        "legs":[{"fromIndex":0,"toIndex":1,"distanceMeters":1400,"durationSeconds":1000}]},
                    "createdAt": "2026-10-09T18:00:00Z"
                }
            ],
            "days": [
            """.trimIndent(),
        )
        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_SESSION_1_JSON))
        server.enqueue(jsonResponse(200, orderedSnapshot))
        assertTrue(repo.signIn(baseUrl, "alice", "pw", "Phone") is SignInResult.Success)

        val snapshot = repo.observeTripSnapshot("trip-1").first()!!
        assertEquals(listOf("z-early", "a-late"), snapshot.savedPlaces.map { it.id })
        assertEquals(listOf("z-route", "a-route"), snapshot.savedRoutes.map { it.id })
    }

    @Test
    fun `Room migrations 1 to 2 to 3 to 4 to 5 preserve cached data and backfill metadata`() = runTest {
        val dbName = "migration-1-to-5-test.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        try {
            // Seed a real v1 SQLite database matching schemas/1.json.
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqlite ->
                sqlite.execSQL("CREATE TABLE IF NOT EXISTS `sync_metadata` (`namespaceKey` TEXT NOT NULL, `lastRefreshedAtEpochMillis` INTEGER NOT NULL, PRIMARY KEY(`namespaceKey`))")
                sqlite.execSQL("CREATE TABLE IF NOT EXISTS `trips` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT, `startDate` TEXT, `endDate` TEXT, `homeTimeZone` TEXT, `revision` INTEGER NOT NULL, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `snapshotVersion` INTEGER NOT NULL, `generatedAt` TEXT NOT NULL, `lastRefreshedAtEpochMillis` INTEGER NOT NULL, PRIMARY KEY(`namespaceKey`, `id`))")
                sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_namespaceKey_startDate_updatedAt` ON `trips` (`namespaceKey`, `startDate`, `updatedAt`)")
                sqlite.execSQL("CREATE TABLE IF NOT EXISTS `stops` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `tripId` TEXT NOT NULL, `dayDate` TEXT NOT NULL, `position` INTEGER NOT NULL, `category` TEXT NOT NULL, `title` TEXT NOT NULL, `startDate` TEXT, `startTime` TEXT, `startTimeZone` TEXT, `endDate` TEXT, `endTime` TEXT, `endTimeZone` TEXT, `locationName` TEXT, `locationAddress` TEXT, `locationLatitude` REAL, `locationLongitude` REAL, `arrivalLocationName` TEXT, `arrivalLocationAddress` TEXT, `arrivalLocationLatitude` REAL, `arrivalLocationLongitude` REAL, `notes` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`, `id`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_stops_namespaceKey_tripId_dayDate_position` ON `stops` (`namespaceKey`, `tripId`, `dayDate`, `position`)")
                sqlite.execSQL("CREATE TABLE IF NOT EXISTS `bookings` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `tripId` TEXT NOT NULL, `stopId` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `provider` TEXT, `referenceCode` TEXT NOT NULL, `url` TEXT, `notes` TEXT, PRIMARY KEY(`namespaceKey`, `id`), FOREIGN KEY(`namespaceKey`, `stopId`) REFERENCES `stops`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_bookings_namespaceKey_stopId` ON `bookings` (`namespaceKey`, `stopId`)")
                sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_bookings_namespaceKey_tripId_stopId_sortOrder` ON `bookings` (`namespaceKey`, `tripId`, `stopId`, `sortOrder`)")
                sqlite.execSQL("INSERT INTO sync_metadata VALUES ('ns1', 1700000000000)")
                sqlite.execSQL("INSERT INTO trips VALUES ('ns1', 'trip-legacy', 'Warsaw Legacy', 'Saved in v1', '2026-10-10', '2026-10-12', 'Europe/Warsaw', 3, '2026-10-01T10:00:00Z', '2026-10-01T10:00:00Z', 1, '2026-10-01T10:00:00Z', 1700000000000)")
                sqlite.execSQL("INSERT INTO stops VALUES ('ns1', 'stop-1', 'trip-legacy', '2026-10-10', 0, 'activity', 'Old Town', '2026-10-10', '10:00', 'Europe/Warsaw', NULL, NULL, NULL, 'Old Town', 'Warsaw', 52.249, 21.012, NULL, NULL, NULL, NULL, 'Walk', '2026-10-01T10:00:00Z', '2026-10-01T10:00:00Z')")
                sqlite.execSQL("INSERT INTO bookings VALUES ('ns1', 'book-1', 'trip-legacy', 'stop-1', 0, 'Museum', 'REF-99', NULL, NULL)")
                sqlite.version = 1
            }

            val migrated = Room.databaseBuilder(context, IllucDatabase::class.java, dbName)
                .addMigrations(
                    IllucDatabase.migration1To2,
                    IllucDatabase.migration2To3,
                    IllucDatabase.migration3To4,
                    IllucDatabase.migration4To5,
                    IllucDatabase.migration5To6,
                    IllucDatabase.migration6To7,
                    IllucDatabase.migration7To8,
                    IllucDatabase.migration8To9,
                    IllucDatabase.migration9To10,
                )
                .allowMainThreadQueries()
                .build()
            try {
                val dao = migrated.illucDao()
                val trip = dao.getTrip("ns1", "trip-legacy")
                assertNotNull(trip)
                assertEquals("Warsaw Legacy", trip!!.title)
                assertEquals(false, trip.mapsSynced)
                assertNull(trip.destinationJson)
                assertEquals("owner", trip.role)
                assertNull(trip.ownerJson)
                assertEquals(1, trip.memberCount)
                val stops = dao.observeStopsForTrip("ns1", "trip-legacy").first()
                assertEquals(1, stops.size)
                assertNull(stops.single().savedPlaceId)
                assertEquals("REF-99", dao.observeBookingsForTrip("ns1", "trip-legacy").first().single().referenceCode)
                assertTrue(dao.observeMapItems("ns1", "trip-legacy").first().isEmpty())
                assertTrue(dao.observeTripDays("ns1", "trip-legacy").first().isEmpty())
                assertTrue(dao.observePlaceCollections("ns1", "trip-legacy").first().isEmpty())
                assertTrue(dao.observeTripBookings("ns1", "trip-legacy").first().isEmpty())
                assertTrue(dao.observePrivateTickets("ns1", "trip-legacy").first().isEmpty())
                assertTrue(dao.observeTripMembersCache("ns1", "trip-legacy").first().isEmpty())
            } finally {
                migrated.close()
            }

            // Also verify v4 -> v5 resets mapsSynced = 1 back to 0 so new planning fields backfill.
            val v4Name = "migration-4-to-5-test.db"
            context.deleteDatabase(v4Name)
            val v4File = context.getDatabasePath(v4Name)
            try {
                SQLiteDatabase.openOrCreateDatabase(v4File, null).use { sqlite ->
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `sync_metadata` (`namespaceKey` TEXT NOT NULL, `lastRefreshedAtEpochMillis` INTEGER NOT NULL, PRIMARY KEY(`namespaceKey`))")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `trips` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT, `startDate` TEXT, `endDate` TEXT, `homeTimeZone` TEXT, `revision` INTEGER NOT NULL, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `snapshotVersion` INTEGER NOT NULL, `generatedAt` TEXT NOT NULL, `lastRefreshedAtEpochMillis` INTEGER NOT NULL, `mapsSynced` INTEGER NOT NULL DEFAULT 0, `destinationJson` TEXT, `role` TEXT NOT NULL DEFAULT 'owner', `ownerJson` TEXT, `memberCount` INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(`namespaceKey`, `id`))")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_namespaceKey_startDate_updatedAt` ON `trips` (`namespaceKey`, `startDate`, `updatedAt`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `stops` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `tripId` TEXT NOT NULL, `dayDate` TEXT NOT NULL, `position` INTEGER NOT NULL, `category` TEXT NOT NULL, `title` TEXT NOT NULL, `startDate` TEXT, `startTime` TEXT, `startTimeZone` TEXT, `endDate` TEXT, `endTime` TEXT, `endTimeZone` TEXT, `locationName` TEXT, `locationAddress` TEXT, `locationLatitude` REAL, `locationLongitude` REAL, `arrivalLocationName` TEXT, `arrivalLocationAddress` TEXT, `arrivalLocationLatitude` REAL, `arrivalLocationLongitude` REAL, `locationMetadataJson` TEXT, `arrivalMetadataJson` TEXT, `notes` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`, `id`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_stops_namespaceKey_tripId_dayDate_position` ON `stops` (`namespaceKey`, `tripId`, `dayDate`, `position`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `bookings` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `tripId` TEXT NOT NULL, `stopId` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `provider` TEXT, `referenceCode` TEXT NOT NULL, `url` TEXT, `notes` TEXT, PRIMARY KEY(`namespaceKey`, `id`), FOREIGN KEY(`namespaceKey`, `stopId`) REFERENCES `stops`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_bookings_namespaceKey_stopId` ON `bookings` (`namespaceKey`, `stopId`)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_bookings_namespaceKey_tripId_stopId_sortOrder` ON `bookings` (`namespaceKey`, `tripId`, `stopId`, `sortOrder`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `map_items` (`namespaceKey` TEXT NOT NULL, `tripId` TEXT NOT NULL, `kind` TEXT NOT NULL, `id` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`, `tripId`, `kind`, `id`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `maps_config` (`namespaceKey` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`))")
                    sqlite.execSQL("INSERT INTO trips VALUES ('ns1', 'trip-v4', 'Porto v4', NULL, '2026-05-14', '2026-05-18', 'Europe/Lisbon', 7, '2026-05-01T10:00:00Z', '2026-05-01T10:00:00Z', 1, '2026-05-01T10:00:00Z', 1700000000000, 1, NULL, 'editor', NULL, 2)")
                    sqlite.version = 4
                }

                val migratedV5 = Room.databaseBuilder(context, IllucDatabase::class.java, v4Name)
                    .addMigrations(
                        IllucDatabase.migration4To5,
                        IllucDatabase.migration5To6,
                        IllucDatabase.migration6To7,
                        IllucDatabase.migration7To8,
                        IllucDatabase.migration8To9,
                        IllucDatabase.migration9To10,
                    )
                    .allowMainThreadQueries()
                    .build()
                try {
                    val trip = migratedV5.illucDao().getTrip("ns1", "trip-v4")
                    assertNotNull(trip)
                    assertEquals(false, trip!!.mapsSynced)
                    assertEquals("editor", trip.role)
                    assertEquals(2, trip.memberCount)
                } finally {
                    migratedV5.close()
                }
            } finally {
                context.deleteDatabase(v4Name)
            }

            // Verify v5 -> v6 preserves existing private_tickets rows with null relevance columns.
            val v5Name = "migration-5-to-6-test.db"
            context.deleteDatabase(v5Name)
            val v5File = context.getDatabasePath(v5Name)
            try {
                SQLiteDatabase.openOrCreateDatabase(v5File, null).use { sqlite ->
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `sync_metadata` (`namespaceKey` TEXT NOT NULL, `lastRefreshedAtEpochMillis` INTEGER NOT NULL, PRIMARY KEY(`namespaceKey`))")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `trips` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT, `startDate` TEXT, `endDate` TEXT, `homeTimeZone` TEXT, `revision` INTEGER NOT NULL, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `snapshotVersion` INTEGER NOT NULL, `generatedAt` TEXT NOT NULL, `lastRefreshedAtEpochMillis` INTEGER NOT NULL, `mapsSynced` INTEGER NOT NULL DEFAULT 0, `destinationJson` TEXT, `role` TEXT NOT NULL DEFAULT 'owner', `ownerJson` TEXT, `memberCount` INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(`namespaceKey`, `id`))")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_namespaceKey_startDate_updatedAt` ON `trips` (`namespaceKey`, `startDate`, `updatedAt`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `stops` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `tripId` TEXT NOT NULL, `dayDate` TEXT NOT NULL, `position` INTEGER NOT NULL, `category` TEXT NOT NULL, `title` TEXT NOT NULL, `startDate` TEXT, `startTime` TEXT, `startTimeZone` TEXT, `endDate` TEXT, `endTime` TEXT, `endTimeZone` TEXT, `locationName` TEXT, `locationAddress` TEXT, `locationLatitude` REAL, `locationLongitude` REAL, `arrivalLocationName` TEXT, `arrivalLocationAddress` TEXT, `arrivalLocationLatitude` REAL, `arrivalLocationLongitude` REAL, `locationMetadataJson` TEXT, `arrivalMetadataJson` TEXT, `notes` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `savedPlaceId` TEXT, PRIMARY KEY(`namespaceKey`, `id`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_stops_namespaceKey_tripId_dayDate_position` ON `stops` (`namespaceKey`, `tripId`, `dayDate`, `position`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `bookings` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `tripId` TEXT NOT NULL, `stopId` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `provider` TEXT, `referenceCode` TEXT NOT NULL, `url` TEXT, `notes` TEXT, PRIMARY KEY(`namespaceKey`, `id`), FOREIGN KEY(`namespaceKey`, `stopId`) REFERENCES `stops`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_bookings_namespaceKey_stopId` ON `bookings` (`namespaceKey`, `stopId`)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_bookings_namespaceKey_tripId_stopId_sortOrder` ON `bookings` (`namespaceKey`, `tripId`, `stopId`, `sortOrder`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `map_items` (`namespaceKey` TEXT NOT NULL, `tripId` TEXT NOT NULL, `kind` TEXT NOT NULL, `id` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`, `tripId`, `kind`, `id`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `maps_config` (`namespaceKey` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`))")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `trip_days` (`namespaceKey` TEXT NOT NULL, `tripId` TEXT NOT NULL, `date` TEXT NOT NULL, `title` TEXT, `notes` TEXT, PRIMARY KEY(`namespaceKey`, `tripId`, `date`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `place_collections` (`namespaceKey` TEXT NOT NULL, `tripId` TEXT NOT NULL, `id` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `name` TEXT NOT NULL, `placeIdsJson` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`, `tripId`, `id`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_place_collections_namespaceKey_tripId_sortOrder` ON `place_collections` (`namespaceKey`, `tripId`, `sortOrder`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `trip_bookings` (`namespaceKey` TEXT NOT NULL, `tripId` TEXT NOT NULL, `id` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `stopIdsJson` TEXT NOT NULL, `provider` TEXT, `referenceCode` TEXT, `url` TEXT, `notes` TEXT, `startDate` TEXT, `startTime` TEXT, `startTimeZone` TEXT, `endDate` TEXT, `endTime` TEXT, `endTimeZone` TEXT, PRIMARY KEY(`namespaceKey`, `tripId`, `id`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_bookings_namespaceKey_tripId_sortOrder` ON `trip_bookings` (`namespaceKey`, `tripId`, `sortOrder`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `private_tickets` (`namespaceKey` TEXT NOT NULL, `tripId` TEXT NOT NULL, `id` TEXT NOT NULL, `bookingId` TEXT NOT NULL, `uploaderId` TEXT NOT NULL, `label` TEXT NOT NULL, `holderIdsJson` TEXT NOT NULL, `recipientIdsJson` TEXT NOT NULL, `url` TEXT, `mediaType` TEXT, `sizeBytes` INTEGER, `localFileName` TEXT, `localVerifiedBytes` INTEGER, `localVerifiedMediaType` TEXT, PRIMARY KEY(`namespaceKey`, `tripId`, `id`))")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_private_tickets_namespaceKey_tripId_bookingId` ON `private_tickets` (`namespaceKey`, `tripId`, `bookingId`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `trip_members` (`namespaceKey` TEXT NOT NULL, `tripId` TEXT NOT NULL, `userId` TEXT NOT NULL, `username` TEXT NOT NULL, `displayName` TEXT NOT NULL, `role` TEXT NOT NULL, `joinedAt` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`, `tripId`, `userId`))")
                    sqlite.execSQL("INSERT INTO trips VALUES ('ns1', 'trip-v5', 'Porto v5', NULL, '2026-05-14', '2026-05-18', 'Europe/Lisbon', 7, '2026-05-01T10:00:00Z', '2026-05-01T10:00:00Z', 1, '2026-05-01T10:00:00Z', 1700000000000, 1, NULL, 'owner', NULL, 2)")
                    sqlite.execSQL("INSERT INTO private_tickets VALUES ('ns1', 'trip-v5', 't-legacy', 'b-1', 'u-1', 'Old Pass', '[\"u-1\"]', '[\"u-1\"]', NULL, 'application/pdf', 128, 't-legacy.pdf', 128, 'application/pdf')")
                    sqlite.version = 5
                }

                val migratedV6 = Room.databaseBuilder(context, IllucDatabase::class.java, v5Name)
                    .addMigrations(
                        IllucDatabase.migration5To6,
                        IllucDatabase.migration6To7,
                        IllucDatabase.migration7To8,
                        IllucDatabase.migration8To9,
                        IllucDatabase.migration9To10,
                    )
                    .allowMainThreadQueries()
                    .build()
                try {
                    val saved = migratedV6.illucDao().getPrivateTickets("ns1", "trip-v5").single()
                    assertEquals("t-legacy", saved.id)
                    assertNull(saved.stopId)
                    assertNull(saved.validFrom)
                    assertNull(saved.validUntil)
                    assertNull(saved.transportSegmentId)
                    assertEquals("[\"u-1\"]", saved.recipientIdsJson)
                    assertEquals("t-legacy.pdf", saved.localFileName)
                    assertFalse(migratedV6.illucDao().getTrip("ns1", "trip-v5")!!.mapsSynced)
                } finally {
                    migratedV6.close()
                }
            } finally {
                context.deleteDatabase(v5Name)
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `Room 6 to 8 retains cached visits and requests preference backfill`() = runTest {
        val name = "migration-6-to-8-test.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        try {
            val schema = File("schemas/app.illuc.android.data.local.IllucDatabase/6.json").readText()
            val old = Json.parseToJsonElement(schema).jsonObject.getValue("database").jsonObject
            SQLiteDatabase.openOrCreateDatabase(file, null).use { sqlite ->
                old.getValue("entities").jsonArray.forEach { item ->
                    val entity = item.jsonObject
                    val table = entity.getValue("tableName").jsonPrimitive.content
                    val statements = listOf(entity.getValue("createSql")) +
                        entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject.getValue("createSql") }
                    statements.forEach { sqlite.execSQL(it.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
                }
                old.getValue("setupQueries").jsonArray.forEach { sqlite.execSQL(it.jsonPrimitive.content) }
                sqlite.execSQL(
                    """
                    INSERT INTO trips (namespaceKey, id, title, revision, createdAt, updatedAt,
                        snapshotVersion, generatedAt, lastRefreshedAtEpochMillis, mapsSynced)
                    VALUES ('ns', 'trip', 'Existing trip', 7, '', '', 1, '', 0, 1)
                    """.trimIndent(),
                )
                sqlite.execSQL(
                    """
                    INSERT INTO stops (namespaceKey, id, tripId, dayDate, position, category, title,
                        startDate, startTime, startTimeZone, createdAt, updatedAt)
                    VALUES ('ns', 'visit', 'trip', '2026-05-15', 0, 'food', 'Lunch',
                        '2026-05-15', '12:30', 'Europe/Lisbon', '', '')
                    """.trimIndent(),
                )
                sqlite.version = 6
            }
            val migrated = Room.databaseBuilder(context, IllucDatabase::class.java, name)
                .addMigrations(
                    IllucDatabase.migration6To7,
                    IllucDatabase.migration7To8,
                    IllucDatabase.migration8To9,
                    IllucDatabase.migration9To10,
                )
                .allowMainThreadQueries()
                .build()
            try {
                val dao = migrated.illucDao()
                assertEquals(false, dao.getTrip("ns", "trip")?.mapsSynced)
                val visit = dao.observeStopsForTrip("ns", "trip").first().single()
                assertEquals("12:30", visit.startTime)
                assertEquals("Europe/Lisbon", visit.startTimeZone)
                assertNull(visit.durationMinutes)
                assertTrue(dao.observeTravelLegPreferences("ns", "trip").first().isEmpty())
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `trip events and private ticket associations refresh and survive offline cold restart`() = runTest {
        val dbName = "planning-offline-test.db"
        context.deleteDatabase(dbName)
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)

        val planningSnapshotJson = """
            {
              "snapshotVersion": 2,
              "generatedAt": "2026-05-10T10:00:00Z",
              "trips": [
                {
                  "trip": {
                    "id": "trip-porto",
                    "title": "Porto",
                    "startDate": "2026-05-14",
                    "endDate": "2026-05-16",
                    "homeTimeZone": "Europe/Lisbon",
                    "revision": 5,
                    "createdAt": "2026-05-01T10:00:00Z",
                    "updatedAt": "2026-05-10T10:00:00Z",
                    "role": "owner",
                    "memberCount": 2
                  },
                  "savedPlaces": [
                    {
                      "id": "place-bolsa",
                      "tripId": "trip-porto",
                      "location": { "name": "Palacio da Bolsa", "address": "Rua de Ferreira Borges", "latitude": 41.1414, "longitude": -8.6156 },
                      "notes": "Book the English tour.",
                      "createdAt": "2026-05-01T10:00:00Z",
                      "updatedAt": "2026-05-01T10:00:00Z"
                    }
                  ],
                  "collections": [
                    { "id": "col-rainy", "name": "Rainy day", "placeIds": ["place-bolsa"] }
                  ],
                  "stays": [
                    {
                      "id": "stay-porto", "tripId": "trip-porto", "title": "Porto Hotel",
                      "checkInDate": "2026-05-14", "checkOutDate": "2026-05-18",
                      "checkOutTime": "11:00", "timeZone": "Europe/Lisbon",
                      "location": { "name": "Porto Hotel", "address": "Rua das Flores" },
                      "createdAt": "2026-05-01T10:00:00Z", "updatedAt": "2026-05-10T10:00:00Z"
                    }
                  ],
                  "transports": [
                    {
                      "id": "journey-1", "tripId": "trip-porto", "title": "Overnight flight",
                      "mode": "plane", "showOnItinerary": false,
                      "segments": [
                        {
                          "id": "segment-1", "position": 0,
                          "departureDate": "2026-05-13", "departureTime": "23:00", "departureTimeZone": "America/New_York",
                          "arrivalDate": "2026-05-14", "arrivalTime": "11:00", "arrivalTimeZone": "Europe/Lisbon"
                        }
                      ],
                      "createdAt": "2026-05-01T10:00:00Z", "updatedAt": "2026-05-10T10:00:00Z"
                    }
                  ],
                  "bookings": [
                    {
                      "id": "bk-bolsa",
                      "title": "Palacio da Bolsa",
                      "category": "activity",
                      "stopIds": ["stop-bolsa"],
                      "stayIds": ["stay-porto"],
                      "transportIds": ["journey-1"],
                      "provider": "Bolsa Porto",
                      "referenceCode": "BOLSA-22",
                      "start": { "date": "2026-05-15", "time": "12:30", "timeZone": "Europe/Lisbon" }
                    }
                  ],
                  "travelLegPreferences": [
                    {
                      "fromEndpoint": "stay:stay-porto",
                      "toEndpoint": "stop:stop-bolsa",
                      "mode": "transit",
                      "manualDurationMinutes": 25,
                      "updatedAt": "2026-05-10T10:00:00Z"
                    }
                  ],
                  "days": [
                    {
                      "date": "2026-05-14",
                      "title": "Rest & arrival",
                      "notes": "Take it slow after the flight.",
                      "origin": { "mode": "custom", "location": { "name": "Campanhã" } },
                      "stops": []
                    },
                    {
                      "date": "2026-05-15",
                      "title": "Old town & riverside",
                      "notes": "Comfy shoes today.",
                      "stops": [
                        {
                          "id": "stop-bolsa",
                          "tripId": "trip-porto",
                          "dayDate": "2026-05-15",
                          "position": 0,
                          "category": "activity",
                          "title": "Palacio da Bolsa",
                          "savedPlaceId": "place-bolsa",
                          "durationMinutes": 45,
                          "start": { "date": "2026-05-15", "time": "12:30", "timeZone": "Europe/Lisbon" },
                          "notes": "Meet at main door.",
                          "createdAt": "2026-05-01T10:00:00Z",
                          "updatedAt": "2026-05-10T10:00:00Z"
                        }
                      ]
                    }
                  ],
                  "snapshotVersion": 2,
                  "generatedAt": "2026-05-10T10:00:00Z"
                }
              ]
            }
        """.trimIndent()

        try {
            val db1 = Room.databaseBuilder(context, IllucDatabase::class.java, dbName).allowMainThreadQueries().build()
            try {
                val repo1 = IllucRepository(IllucApiClient(), db1.illucDao(), store)
                server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
                server.enqueue(jsonResponse(200, LOGIN_SESSION_1_JSON))
                val allTrips = Json.parseToJsonElement(planningSnapshotJson).jsonObject
                val updated = allTrips.getValue("trips").jsonArray.single().jsonObject
                val initial = JsonObject(
                    (updated - setOf("stays", "transports", "bookings", "days")) +
                        ("trip" to JsonObject(updated.getValue("trip").jsonObject + ("revision" to JsonPrimitive(4)))) +
                        ("days" to JsonArray(emptyList())),
                )
                server.enqueue(jsonResponse(200, JsonObject(allTrips + ("trips" to JsonArray(listOf(initial)))).toString()))
                val signedIn = repo1.signIn(baseUrl, "alice", "pw", "Phone")
                assertTrue(signedIn is SignInResult.Success)
                assertNull((signedIn as SignInResult.Success).initialSyncWarning)
                assertTrue(requireNotNull(repo1.observeTripSnapshot("trip-porto").first()).stays.isEmpty())

                server.enqueue(jsonResponse(200, updated.toString()))
                assertTrue(repo1.refreshTrip("trip-porto") is ApiResult.Success)
                server.enqueue(jsonResponse(200, """
                    {"tickets":[{"id":"ticket-1","bookingId":"bk-bolsa","uploaderId":"user-1",
                    "label":"Boarding pass","holderIds":["user-1"],"recipientIds":["user-1"],
                    "transportId":"journey-1","transportSegmentId":"segment-1","url":"https://issuer.example/pass"}]}
                """.trimIndent()))
                assertTrue(repo1.refreshTripTickets("trip-porto") is ApiResult.Success)
            } finally {
                db1.close()
            }

            // Shut down server and cold-start from disk offline.
            server.close()
            val db2 = Room.databaseBuilder(context, IllucDatabase::class.java, dbName).allowMainThreadQueries().build()
            try {
                val coldStore = SecureSessionStore(prefs = prefs, secretBox = secretBox)
                val repo2 = IllucRepository(IllucApiClient(), db2.illucDao(), coldStore)
                val snap = repo2.observeTripSnapshot("trip-porto").first()
                assertNotNull(snap)
                val restDay = snap!!.days.first { it.date == "2026-05-14" }
                assertEquals("Rest & arrival", restDay.title)
                assertEquals("Take it slow after the flight.", restDay.notes)
                assertTrue(restDay.stops.isEmpty())

                val displayDays = DateTimeFormatting.buildDisplayDays(snap)
                assertEquals(listOf(14, 15, 16, 17, 18), displayDays.map { it.date.takeLast(2).toInt() })
                assertEquals("Rest & arrival", displayDays[0].title)
                assertEquals("Old town & riverside", displayDays[1].title)

                assertEquals("Rainy day", snap.collections.single().name)
                assertEquals(listOf("place-bolsa"), snap.collections.single().placeIds)
                assertEquals("BOLSA-22", snap.bookings.single().referenceCode)
                assertEquals(listOf("stop-bolsa"), snap.bookings.single().stopIds)
                assertEquals(listOf("stay-porto"), snap.bookings.single().stayIds)
                assertEquals(listOf("journey-1"), snap.bookings.single().transportIds)
                assertEquals("Campanhã", TripEventPlanning.resolveDayOrigin(snap, "2026-05-14").label)
                assertEquals(null, TripEventPlanning.resolveDayOrigin(snap, "2026-05-19").label)
                for (day in 15..18) {
                    assertEquals("Porto Hotel", TripEventPlanning.resolveDayOrigin(snap, "2026-05-$day").label)
                }
                assertEquals("11:00", snap.stays.single().checkOutTime)
                val journey = snap.transports.single()
                assertFalse(journey.showOnItinerary)
                assertEquals("America/New_York", journey.segments.single().departureTimeZone)
                assertEquals("2026-05-14", journey.segments.single().arrivalDate)
                val ticket = repo2.observeTripTickets("trip-porto").first().single().ticket
                assertEquals("segment-1", ticket.transportSegmentId)
                assertEquals(listOf("user-1"), ticket.recipientIds)
                val stop = snap.allStops.single()
                assertEquals("place-bolsa", stop.savedPlaceId)
                assertEquals(45, stop.durationMinutes)
                val preference = snap.travelLegPreferences.single()
                assertEquals("stay:stay-porto", preference.fromEndpoint)
                assertEquals("stop:stop-bolsa", preference.toEndpoint)
                assertEquals("transit", preference.mode.apiValue)
                assertEquals(25, preference.manualDurationMinutes)
                val routePlan = DayRoutingEngine.buildDayRoutePlan(
                    dayDate = stop.dayDate,
                    dayStops = listOf(stop),
                    preferences = snap.travelLegPreferences,
                    snapshot = snap,
                )
                assertEquals("stay:stay-porto", routePlan.dayOrigin?.endpointKey)
                assertNull(routePlan.dayOrigin?.readyMoment)
                assertEquals(25, routePlan.manualTransitMinutesByKey.values.single())
                val (past, upcoming) = BookingsTimeline.buildEvents(
                    bookings = snap.bookings,
                    stopsById = snap.allStops.associateBy { it.id },
                    tripHomeTimeZone = snap.trip.homeTimeZone,
                    today = java.time.LocalDate.parse("2026-05-14"),
                    stays = snap.stays,
                    journeys = snap.transports,
                )
                assertTrue(past.isEmpty())
                assertEquals(listOf("Overnight flight", "Porto Hotel", stop.title), upcoming.map { it.title })
                assertEquals(ticket.transportSegmentId, upcoming.first().segmentId)
                assertTrue(upcoming.all { it.booking.id == "bk-bolsa" })
                // Saved place notes and visit notes stay completely independent.
                assertEquals("Book the English tour.", snap.savedPlaces.single().notes)
                assertEquals("Meet at main door.", stop.notes)
            } finally {
                db2.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `private tickets verify offline across cold start and purge on revocation, 403, 401, and sign-out`() = runTest {
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        val ticketRoot = File(context.filesDir, "test_tickets_${System.nanoTime()}")
        val ticketStore = LocalTicketFileStore(ticketRoot)
        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val repo = IllucRepository(
            apiClient = IllucApiClient(),
            dao = database.illucDao(),
            sessionStore = store,
            ticketFileStore = ticketStore,
        )

        val pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".toByteArray()
        val ticketsListJson = """
            {
              "tickets": [
                {
                  "id": "t-pdf",
                  "bookingId": "book-1",
                  "uploaderId": "user-1",
                  "label": "Guided tour - Alice",
                  "holderIds": ["user-1"],
                  "recipientIds": ["user-1"],
                  "mediaType": "application/pdf",
                  "sizeBytes": ${pdfBytes.size}
                },
                {
                  "id": "t-link",
                  "bookingId": "book-1",
                  "uploaderId": "user-1",
                  "label": "Airline app pass",
                  "holderIds": ["user-1"],
                  "recipientIds": ["user-1"],
                  "url": "https://airline.example/pass/1"
                }
              ]
            }
        """.trimIndent()

        try {
            server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
            server.enqueue(jsonResponse(200, LOGIN_SESSION_1_JSON))
            server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
            assertTrue(repo.signIn(baseUrl, "alice", "pw", "Phone") is SignInResult.Success)
            val ns = repo.activeSession.value!!.namespaceKey

            // Fetch permitted tickets metadata
            server.enqueue(jsonResponse(200, ticketsListJson))
            assertTrue(repo.refreshTripTickets("trip-1") is ApiResult.Success)

            val beforeDownload = repo.observeTripTickets("trip-1").first()
            assertEquals(2, beforeDownload.size)
            assertEquals(TicketOfflineStatus.NOT_DOWNLOADED, beforeDownload.first { it.ticket.id == "t-pdf" }.offlineStatus)
            assertEquals(TicketOfflineStatus.ISSUER_ONLY, beforeDownload.first { it.ticket.id == "t-link" }.offlineStatus)

            // Download PDF file and verify local verification marks AVAILABLE_OFFLINE
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "application/pdf")
                    .body(Buffer().write(pdfBytes))
                    .build(),
            )
            val downloaded = repo.downloadTicketFile("trip-1", "t-pdf")
            assertTrue(downloaded is ApiResult.Success)
            val localFile = File((downloaded as ApiResult.Success).data.absolutePath)
            assertTrue(localFile.exists())

            // Refreshing TripSnapshot refreshes permitted tickets and preserves permitted local files.
            val singleSnap = Json.parseToJsonElement(ALL_TRIPS_SNAPSHOT_JSON).jsonObject
                .getValue("trips").jsonArray.single().toString()
            server.enqueue(jsonResponse(200, singleSnap))
            server.enqueue(jsonResponse(200, ticketsListJson))
            assertTrue(repo.refreshTrip("trip-1") is ApiResult.Success)

            // Cold-start verification reads file from disk and confirms AVAILABLE_OFFLINE
            val verified = repo.verifyLocalTicketFile("trip-1", "t-pdf")
            assertNotNull(verified)
            assertEquals(localFile.absolutePath, verified!!.absolutePath)
            val afterDownload = repo.observeTripTickets("trip-1").first()
            assertEquals(TicketOfflineStatus.AVAILABLE_OFFLINE, afterDownload.first { it.ticket.id == "t-pdf" }.offlineStatus)

            // If server replaces ticket with different sizeBytes, local copy becomes OUTDATED
            val replacedListJson = ticketsListJson.replace("\"sizeBytes\": ${pdfBytes.size}", "\"sizeBytes\": ${pdfBytes.size + 42}")
            server.enqueue(jsonResponse(200, replacedListJson))
            assertTrue(repo.refreshTripTickets("trip-1") is ApiResult.Success)
            val outdated = repo.observeTripTickets("trip-1").first().first { it.ticket.id == "t-pdf" }
            assertEquals(TicketOfflineStatus.OUTDATED, outdated.offlineStatus)

            // If a ticket is revoked (403 on file fetch), local copy and Room row are immediately purged
            server.enqueue(jsonResponse(403, """{"code":"forbidden","message":"Access revoked."}"""))
            assertTrue(repo.downloadTicketFile("trip-1", "t-pdf") is ApiResult.Failure)
            assertFalse(localFile.exists())
            assertNull(repo.observeTripTickets("trip-1").first().firstOrNull { it.ticket.id == "t-pdf" })

            // Re-download and verify sign-out purges everything on disk and in DB
            server.enqueue(jsonResponse(200, ticketsListJson))
            assertTrue(repo.refreshTripTickets("trip-1") is ApiResult.Success)
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "application/pdf")
                    .body(Buffer().write(pdfBytes))
                    .build(),
            )
            val redownloaded = File((repo.downloadTicketFile("trip-1", "t-pdf") as ApiResult.Success).data.absolutePath)
            assertTrue(redownloaded.exists())
            assertTrue(database.illucDao().observePrivateTickets(ns, "trip-1").first().isNotEmpty())

            server.enqueue(jsonResponse(204, ""))
            repo.signOut()
            assertFalse(redownloaded.exists())
            assertTrue(database.illucDao().observePrivateTickets(ns, "trip-1").first().isEmpty())
        } finally {
            ticketRoot.deleteRecursively()
        }
    }

    @Test
    fun `reclaiming pass files preserves trip data while revocation cleans trips, tickets, and offline maps and transient outages preserve access`() = runTest {
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        val ticketRoot = File(context.filesDir, "test_reclaim_tickets_${System.nanoTime()}")
        val ticketStore = LocalTicketFileStore(ticketRoot)
        val clearedTrips = mutableListOf<Pair<String, String>>()
        val clearedOtherSessions = mutableListOf<String?>()
        val fakeMapCleaner = object : OfflineMapCleaner {
            override suspend fun clearTrip(namespaceKey: String, tripId: String) {
                clearedTrips += namespaceKey to tripId
            }

            override suspend fun clearOtherSessions(activeNamespaceKey: String?) {
                clearedOtherSessions += activeNamespaceKey
            }

            override suspend fun clearAll() {
                clearedOtherSessions += null
            }
        }
        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val repo = IllucRepository(
            apiClient = IllucApiClient(),
            dao = database.illucDao(),
            sessionStore = store,
            ticketFileStore = ticketStore,
            offlineMapCleaner = fakeMapCleaner,
        )

        val pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".toByteArray()
        val ticketsJson = """
            {
              "tickets": [
                {
                  "id": "t-1",
                  "bookingId": "book-1",
                  "uploaderId": "user-1",
                  "label": "Pass 1",
                  "holderIds": ["user-1"],
                  "recipientIds": ["user-1"],
                  "mediaType": "application/pdf",
                  "sizeBytes": ${pdfBytes.size}
                },
                {
                  "id": "t-2",
                  "bookingId": "book-1",
                  "uploaderId": "user-1",
                  "label": "Pass 2",
                  "holderIds": ["user-1"],
                  "recipientIds": ["user-1"],
                  "mediaType": "application/pdf",
                  "sizeBytes": ${pdfBytes.size}
                }
              ]
            }
        """.trimIndent()

        try {
            server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
            server.enqueue(jsonResponse(200, LOGIN_SESSION_1_JSON))
            server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
            assertTrue(repo.signIn(baseUrl, "alice", "pw", "Phone") is SignInResult.Success)
            val ns = repo.activeSession.value!!.namespaceKey

            server.enqueue(jsonResponse(200, ticketsJson))
            assertTrue(repo.refreshTripTickets("trip-1") is ApiResult.Success)
            repeat(2) {
                server.enqueue(
                    MockResponse.Builder()
                        .code(200)
                        .addHeader("Content-Type", "application/pdf")
                        .body(Buffer().write(pdfBytes))
                        .build(),
                )
            }
            val f1 = File((repo.downloadTicketFile("trip-1", "t-1") as ApiResult.Success).data.absolutePath)
            val f2 = File((repo.downloadTicketFile("trip-1", "t-2") as ApiResult.Success).data.absolutePath)
            assertTrue(f1.exists() && f2.exists())

            // Transient 503 outage must preserve session, snapshot, downloaded pass files, and offline maps.
            server.enqueue(jsonResponse(503, """{"code":"unavailable","message":"Temporary outage"}"""))
            assertTrue(repo.refreshTrip("trip-1") is ApiResult.Failure)
            assertNotNull(repo.activeSession.value)
            assertNotNull(repo.observeTripSnapshot("trip-1").first())
            assertTrue(f1.exists() && f2.exists())
            assertTrue(clearedTrips.isEmpty() && clearedOtherSessions.isEmpty())

            // Reclaiming downloaded pass files deletes local files but keeps trip, stops, and ticket metadata!
            repo.removeAllLocalTicketFiles("trip-1")
            assertFalse(f1.exists())
            assertFalse(f2.exists())
            assertNotNull(repo.observeTripSnapshot("trip-1").first())
            val afterReclaim = repo.observeTripTickets("trip-1").first()
            assertEquals(2, afterReclaim.size)
            assertTrue(afterReclaim.all { it.offlineStatus == TicketOfflineStatus.NOT_DOWNLOADED })

            // Loss of access (403 on refreshTrip) purges Room trip/tickets/members, ticket files, AND offline map packs.
            server.enqueue(jsonResponse(403, """{"code":"forbidden","message":"Access removed"}"""))
            assertTrue(repo.refreshTrip("trip-1") is ApiResult.Failure)
            assertNull(repo.observeTripSnapshot("trip-1").first())
            assertTrue(repo.observeTripTickets("trip-1").first().isEmpty())
            assertEquals(listOf(ns to "trip-1"), clearedTrips)

            // Re-sync trip-1, then verify 401 session revocation wipes everything including offline map packs.
            server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
            assertTrue(repo.refreshAllTrips() is ApiResult.Success)
            assertNotNull(repo.observeTripSnapshot("trip-1").first())

            server.enqueue(jsonResponse(401, """{"code":"session_revoked","message":"Revoked"}"""))
            assertTrue(repo.refreshAllTrips() is ApiResult.Failure)
            assertNull(repo.activeSession.value)
            assertTrue(repo.observeTrips().first().isEmpty())
            assertEquals(listOf<String?>(null), clearedOtherSessions)
        } finally {
            ticketRoot.deleteRecursively()
        }
    }

    private suspend fun withDiskDatabase(name: String, run: suspend (IllucDatabase) -> Unit) {
        val disk = Room.databaseBuilder(context, IllucDatabase::class.java, name).build()
        try {
            run(disk)
        } finally {
            disk.close()
        }
    }

    private fun jsonResponse(code: Int, body: String): MockResponse = MockResponse.Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

    private class TestSecretBox : SecretBox {
        override fun encrypt(plaintext: String): String =
            "enc:" + Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))

        override fun decrypt(ciphertext: String): String? {
            if (!ciphertext.startsWith("enc:")) return null
            return String(Base64.getDecoder().decode(ciphertext.removePrefix("enc:")), Charsets.UTF_8)
        }
    }

    companion object {
        private const val SERVER_INFO_JSON = """
            {
              "name": "Illuc",
              "version": "0.2.0",
              "apiVersions": ["v1"],
              "authMode": "accounts",
              "singleHousehold": false,
              "needsSetup": false,
              "registrationMode": "invite_only"
            }
        """

        private const val LOGIN_SESSION_1_JSON = """
            {
              "token": "tok-session-1",
              "sessionId": "sess-1",
              "deviceName": "Pixel 9",
              "createdAt": "2026-10-09T14:00:00Z",
              "expiresAt": "2026-11-08T14:00:00Z",
              "user": {
                "id": "user-1",
                "username": "alice",
                "displayName": "Alice",
                "role": "admin",
                "status": "active",
                "createdAt": "2026-10-01T10:00:00Z"
              }
            }
        """

        private const val LOGIN_SESSION_2_JSON = """
            {
              "token": "tok-session-2",
              "sessionId": "sess-2",
              "deviceName": "Phone 2",
              "createdAt": "2026-10-09T14:05:00Z",
              "expiresAt": "2026-11-08T14:05:00Z",
              "user": {
                "id": "user-2",
                "username": "joao",
                "displayName": "Joao",
                "role": "user",
                "status": "active",
                "createdAt": "2026-10-02T10:00:00Z"
              }
            }
        """

        private const val ALL_TRIPS_SNAPSHOT_JSON = """
            {
              "snapshotVersion": 1,
              "generatedAt": "2026-10-09T14:30:00Z",
              "trips": [
                {
                  "trip": {
                    "id": "trip-1",
                    "title": "Lisbon to Tokyo Autumn",
                    "description": "Two-week autumn itinerary",
                    "startDate": "2026-10-10",
                    "endDate": "2026-10-20",
                    "homeTimeZone": "Europe/Lisbon",
                    "revision": 2,
                    "createdAt": "2026-10-01T10:00:00Z",
                    "updatedAt": "2026-10-09T14:00:00Z",
                    "role": "owner",
                    "owner": { "id": "user-1", "username": "alice", "displayName": "Alice" },
                    "memberCount": 2
                  },
                  "days": [
                    {
                      "date": "2026-10-10",
                      "stops": [
                        {
                          "id": "stop-1",
                          "tripId": "trip-1",
                          "dayDate": "2026-10-10",
                          "position": 0,
                          "category": "flight",
                          "title": "Overnight flight TP 1042",
                          "start": { "date": "2026-10-10", "time": "22:15", "timeZone": "Europe/Lisbon" },
                          "end": { "date": "2026-10-11", "time": "17:45", "timeZone": "Asia/Tokyo" },
                          "location": {
                            "name": "Humberto Delgado Airport",
                            "address": "Alameda das Comunidades Portuguesas, Lisbon",
                            "latitude": 38.7742,
                            "longitude": -9.1342
                          },
                          "arrivalLocation": {
                            "name": "Haneda Airport Terminal 3",
                            "address": "2-6-5 Hanedakuko, Ota City, Tokyo"
                          },
                          "notes": "Terminal 1, boarding 21:30",
                          "bookings": [
                            {
                              "id": "book-1",
                              "provider": "TAP Air Portugal",
                              "referenceCode": "PNR9X4",
                              "url": "https://flytap.com",
                              "notes": "Seat 14A"
                            }
                          ],
                          "createdAt": "2026-10-01T10:00:00Z",
                          "updatedAt": "2026-10-09T14:00:00Z"
                        },
                        {
                          "id": "stop-2",
                          "tripId": "trip-1",
                          "dayDate": "2026-10-10",
                          "position": 1,
                          "category": "lodging",
                          "title": "Park Hotel Tokyo Check-in", "progress": "delayed", "departureTime": "16:45",
                          "location": {
                            "name": "Park Hotel Tokyo",
                            "address": "1-7-1 Higashi-Shimbashi, Minato-ku, Tokyo"
                          },
                          "bookings": [],
                          "createdAt": "2026-10-01T10:00:00Z",
                          "updatedAt": "2026-10-09T14:00:00Z"
                        }
                      ]
                    }
                  ],
                  "snapshotVersion": 1,
                  "generatedAt": "2026-10-09T14:30:00Z"
                }
              ]
            }
        """
    }
}
