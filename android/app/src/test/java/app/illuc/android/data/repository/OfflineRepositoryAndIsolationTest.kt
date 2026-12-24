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
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.TripRole
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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
    fun `Room migrations 1 to 2 to 3 to 4 preserve cached data and backfill role metadata`() = runTest {
        val dbName = "migration-1-to-4-test.db"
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
                assertEquals(1, dao.observeStopsForTrip("ns1", "trip-legacy").first().size)
                assertEquals("REF-99", dao.observeBookingsForTrip("ns1", "trip-legacy").first().single().referenceCode)
                assertTrue(dao.observeMapItems("ns1", "trip-legacy").first().isEmpty())
            } finally {
                migrated.close()
            }

            // Also verify v2 -> v3 -> v4 resets mapsSynced = 1 back to 0 so destination & roles are backfilled.
            val v2Name = "migration-2-to-4-test.db"
            context.deleteDatabase(v2Name)
            val v2File = context.getDatabasePath(v2Name)
            try {
                SQLiteDatabase.openOrCreateDatabase(v2File, null).use { sqlite ->
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `sync_metadata` (`namespaceKey` TEXT NOT NULL, `lastRefreshedAtEpochMillis` INTEGER NOT NULL, PRIMARY KEY(`namespaceKey`))")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `trips` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT, `startDate` TEXT, `endDate` TEXT, `homeTimeZone` TEXT, `revision` INTEGER NOT NULL, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `snapshotVersion` INTEGER NOT NULL, `generatedAt` TEXT NOT NULL, `lastRefreshedAtEpochMillis` INTEGER NOT NULL, `mapsSynced` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`namespaceKey`, `id`))")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_namespaceKey_startDate_updatedAt` ON `trips` (`namespaceKey`, `startDate`, `updatedAt`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `stops` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `tripId` TEXT NOT NULL, `dayDate` TEXT NOT NULL, `position` INTEGER NOT NULL, `category` TEXT NOT NULL, `title` TEXT NOT NULL, `startDate` TEXT, `startTime` TEXT, `startTimeZone` TEXT, `endDate` TEXT, `endTime` TEXT, `endTimeZone` TEXT, `locationName` TEXT, `locationAddress` TEXT, `locationLatitude` REAL, `locationLongitude` REAL, `arrivalLocationName` TEXT, `arrivalLocationAddress` TEXT, `arrivalLocationLatitude` REAL, `arrivalLocationLongitude` REAL, `notes` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `locationMetadataJson` TEXT, `arrivalMetadataJson` TEXT, PRIMARY KEY(`namespaceKey`, `id`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_stops_namespaceKey_tripId_dayDate_position` ON `stops` (`namespaceKey`, `tripId`, `dayDate`, `position`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `bookings` (`namespaceKey` TEXT NOT NULL, `id` TEXT NOT NULL, `tripId` TEXT NOT NULL, `stopId` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `provider` TEXT, `referenceCode` TEXT NOT NULL, `url` TEXT, `notes` TEXT, PRIMARY KEY(`namespaceKey`, `id`), FOREIGN KEY(`namespaceKey`, `stopId`) REFERENCES `stops`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_bookings_namespaceKey_stopId` ON `bookings` (`namespaceKey`, `stopId`)")
                    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_bookings_namespaceKey_tripId_stopId_sortOrder` ON `bookings` (`namespaceKey`, `tripId`, `stopId`, `sortOrder`)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `map_items` (`namespaceKey` TEXT NOT NULL, `tripId` TEXT NOT NULL, `kind` TEXT NOT NULL, `id` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`, `tripId`, `kind`, `id`), FOREIGN KEY(`namespaceKey`, `tripId`) REFERENCES `trips`(`namespaceKey`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    sqlite.execSQL("CREATE TABLE IF NOT EXISTS `maps_config` (`namespaceKey` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`namespaceKey`))")
                    sqlite.execSQL("INSERT INTO trips VALUES ('ns1', 'trip-v2', 'Lisbon v2', NULL, NULL, NULL, NULL, 4, '2026-10-01T10:00:00Z', '2026-10-01T10:00:00Z', 1, '2026-10-01T10:00:00Z', 1700000000000, 1)")
                    sqlite.version = 2
                }

                val migratedV4 = Room.databaseBuilder(context, IllucDatabase::class.java, v2Name)
                    .addMigrations(
                        IllucDatabase.migration1To2,
                        IllucDatabase.migration2To3,
                        IllucDatabase.migration3To4,
                    )
                    .allowMainThreadQueries()
                    .build()
                try {
                    val trip = migratedV4.illucDao().getTrip("ns1", "trip-v2")
                    assertNotNull(trip)
                    assertEquals(false, trip!!.mapsSynced)
                    assertNull(trip.destinationJson)
                    assertEquals("owner", trip.role)
                    assertEquals(1, trip.memberCount)
                } finally {
                    migratedV4.close()
                }
            } finally {
                context.deleteDatabase(v2Name)
            }
        } finally {
            context.deleteDatabase(dbName)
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
                          "title": "Park Hotel Tokyo Check-in",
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
