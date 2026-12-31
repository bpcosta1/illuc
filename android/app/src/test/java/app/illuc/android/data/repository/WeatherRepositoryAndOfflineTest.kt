package app.illuc.android.data.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.auth.SecretBox
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.local.IllucDatabase
import app.illuc.android.data.local.TripWeatherEntity
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.WeatherKind
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.util.NetworkStatusMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WeatherRepositoryAndOfflineTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: IllucDatabase
    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String
    private lateinit var secretBox: TestSecretBox

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("weather_test_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, IllucDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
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
        Dispatchers.resetMain()
    }

    @Test
    fun `decodes MapCapabilities weather default false and TripWeather forecast plus typical with omitted hourly`() = runTest {
        val json = IllucApiClient.defaultJson()

        val legacyMaps = json.decodeFromString(
            MapsConfig.serializer(),
            """{"style":{"mode":"disabled","attribution":[]},"capabilities":{"manualPins":true}}""",
        )
        assertFalse(legacyMaps.capabilities.weather)

        val weatherMaps = json.decodeFromString(
            MapsConfig.serializer(),
            """{"style":{"mode":"disabled","attribution":[]},"capabilities":{"manualPins":true,"weather":true}}""",
        )
        assertTrue(weatherMaps.capabilities.weather)

        val client = IllucApiClient(ioDispatcher = testDispatcher)
        server.enqueue(jsonResponse(200, WEATHER_RESPONSE_JSON))
        val res = client.getTripWeather(baseUrl, "tok-1", "trip-1")
        assertTrue(res is ApiResult.Success)
        val weather = (res as ApiResult.Success).data
        assertEquals("trip-1", weather.tripId)
        assertEquals(2, weather.days.size)
        assertEquals(listOf("Weather data by Open-Meteo.com"), weather.attribution)

        val forecastDay = weather.days[0]
        assertEquals(WeatherKind.FORECAST, forecastDay.kind)
        assertEquals("Porto", forecastDay.locationLabel)
        assertEquals(2, forecastDay.hourly.size)
        assertEquals("14:00", forecastDay.hourly[1].time)
        assertEquals(75, forecastDay.hourly[1].precipitationProbabilityPct)

        val typicalDay = weather.days[1]
        assertEquals(WeatherKind.TYPICAL, typicalDay.kind)
        assertEquals(5, typicalDay.sampleYears)
        assertTrue(typicalDay.hourly.isEmpty())

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/api/v1/trips/trip-1/weather", req.target)
        assertEquals("Bearer tok-1", req.headers["Authorization"])
    }

    @Test
    fun `Room migration 8 to 9 preserves existing trips and enables trip_weather reads and writes`() = runTest {
        val dbName = "migration-8-to-9-weather-test.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        try {
            val schema = File("schemas/app.illuc.android.data.local.IllucDatabase/8.json").readText()
            val old = Json.parseToJsonElement(schema).jsonObject.getValue("database").jsonObject
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqlite ->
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
                    VALUES ('ns-1', 'trip-v8', 'Porto v8', 5, '2026-05-01T10:00:00Z', '2026-05-01T10:00:00Z',
                        2, '2026-05-01T10:00:00Z', 1700000000000, 1)
                    """.trimIndent(),
                )
                sqlite.version = 8
            }

            val migrated = Room.databaseBuilder(context, IllucDatabase::class.java, dbName)
                .addMigrations(IllucDatabase.migration8To9, IllucDatabase.migration9To10)
                .allowMainThreadQueries()
                .build()
            try {
                val dao = migrated.illucDao()
                val existingTrip = dao.getTrip("ns-1", "trip-v8")
                assertNotNull(existingTrip)
                assertEquals("Porto v8", existingTrip!!.title)
                assertFalse(existingTrip.mapsSynced)

                dao.upsertTripWeather(
                    TripWeatherEntity(
                        namespaceKey = "ns-1",
                        tripId = "trip-v8",
                        payloadJson = WEATHER_RESPONSE_JSON,
                        fetchedAtEpochMillis = 1700000050000L,
                    ),
                )
                val savedWeather = dao.getTripWeather("ns-1", "trip-v8")
                assertNotNull(savedWeather)
                assertEquals(1700000050000L, savedWeather!!.fetchedAtEpochMillis)
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `weather cache survives snapshot replacement, failed refreshes, and cold restart, and purges on 404, trip removal, 401, sign-out, and account switch`() = runTest {
        val dbName = "weather-offline-repo-test.db"
        context.deleteDatabase(dbName)
        val prefs = context.getSharedPreferences("weather_test_prefs", Context.MODE_PRIVATE)
        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)

        var currentInstant = Instant.parse("2026-05-14T10:00:00Z")
        val mutableClock = object : Clock() {
            override fun getZone(): ZoneId = ZoneOffset.UTC
            override fun withZone(zone: ZoneId): Clock = this
            override fun instant(): Instant = currentInstant
        }

        try {
            val diskDb1 = Room.databaseBuilder(context, IllucDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            try {
                val repo1 = IllucRepository(
                    IllucApiClient(ioDispatcher = testDispatcher),
                    diskDb1.illucDao(),
                    store,
                    mutableClock,
                )
                server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
                server.enqueue(jsonResponse(200, LOGIN_ALICE_JSON))
                server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
                assertTrue(repo1.signIn(baseUrl, "alice", "pw", "Phone") is SignInResult.Success)
                repeat(3) { server.takeRequest() }

                // Fetch weather -> persisted in Room with cachedAtEpochMillis
                server.enqueue(jsonResponse(200, WEATHER_RESPONSE_JSON))
                val fetched = repo1.refreshTripWeather("trip-1")
                assertTrue(fetched is ApiResult.Success)
                assertEquals(currentInstant.toEpochMilli(), (fetched as ApiResult.Success).data.cachedAtEpochMillis)
                assertEquals(1, server.requestCount - 3)
                server.takeRequest()

                // Within 1 hour freshness window: non-forced refresh skips network
                currentInstant = currentInstant.plusSeconds(1_800)
                val cachedHit = repo1.refreshTripWeather("trip-1", force = false)
                assertTrue(cachedHit is ApiResult.Success)
                assertEquals(0, server.requestCount - 4)

                // Updating trip snapshot (INSERT OR REPLACE on trips) MUST NOT cascade-delete trip_weather!
                server.enqueue(jsonResponse(200, SINGLE_TRIP_SNAPSHOT_REV3_JSON))
                assertTrue(repo1.refreshTrip("trip-1") is ApiResult.Success)
                server.takeRequest()
                val afterTripReplace = repo1.observeTripWeather("trip-1").first()
                assertNotNull(afterTripReplace)
                assertEquals(2, afterTripReplace!!.days.size)

                // Failed refresh (503 / 502 / 429) with force = true keeps cached Room copy intact
                server.enqueue(jsonResponse(503, """{"code":"weather_unavailable","message":"Unavailable"}"""))
                val failed503 = repo1.refreshTripWeather("trip-1", force = true)
                assertTrue(failed503 is ApiResult.Failure)
                assertNotNull(repo1.observeTripWeather("trip-1").first())
                server.takeRequest()
            } finally {
                diskDb1.close()
            }

            // Cold restart offline: cached weather still readable
            val diskDb2 = Room.databaseBuilder(context, IllucDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            try {
                val coldStore = SecureSessionStore(prefs = prefs, secretBox = secretBox)
                val repo2 = IllucRepository(
                    IllucApiClient(ioDispatcher = testDispatcher),
                    diskDb2.illucDao(),
                    coldStore,
                    mutableClock,
                )
                val offlineWeather = repo2.observeTripWeather("trip-1").first()
                assertNotNull(offlineWeather)
                assertEquals(Instant.parse("2026-05-14T10:00:00Z").toEpochMilli(), offlineWeather!!.cachedAtEpochMillis)

                // 404 on weather refresh purges cached weather for that trip
                server.enqueue(jsonResponse(404, """{"code":"not_found","message":"Missing"}"""))
                val notFound = repo2.refreshTripWeather("trip-1", force = true)
                assertTrue(notFound is ApiResult.Failure)
                assertTrue((notFound as ApiResult.Failure).error is ApiError.NotFound)
                assertNull(repo2.observeTripWeather("trip-1").first())
                server.takeRequest()

                // Re-cache weather, then remove trip from server -> replaceNamespaceSnapshots purges trip_weather
                server.enqueue(jsonResponse(200, WEATHER_RESPONSE_JSON))
                assertTrue(repo2.refreshTripWeather("trip-1", force = true) is ApiResult.Success)
                server.takeRequest()
                assertNotNull(repo2.observeTripWeather("trip-1").first())

                server.enqueue(jsonResponse(200, """{"snapshotVersion":1,"generatedAt":"2026-05-14T11:00:00Z","trips":[]}"""))
                assertTrue(repo2.refreshAllTrips() is ApiResult.Success)
                server.takeRequest()
                assertNull(repo2.observeTripWeather("trip-1").first())

                // Re-sync trip & weather, then sign in as another user -> old namespace cleared, new user cannot see Alice's weather
                server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
                assertTrue(repo2.refreshAllTrips() is ApiResult.Success)
                server.enqueue(jsonResponse(200, WEATHER_RESPONSE_JSON))
                assertTrue(repo2.refreshTripWeather("trip-1", force = true) is ApiResult.Success)
                val aliceNs = repo2.activeSession.value!!.namespaceKey
                repeat(2) { server.takeRequest() }

                server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
                server.enqueue(jsonResponse(200, LOGIN_JOAO_JSON))
                server.enqueue(jsonResponse(200, """{"snapshotVersion":1,"generatedAt":"2026-05-14T11:00:00Z","trips":[]}"""))
                assertTrue(repo2.signIn(baseUrl, "joao", "pw", "Phone 2") is SignInResult.Success)
                repeat(3) { server.takeRequest() }
                assertNull(diskDb2.illucDao().getTripWeather(aliceNs, "trip-1"))
                assertNull(repo2.observeTripWeather("trip-1").first())

                // Re-cache for Joao, then 401 on weather refresh revokes session and clears trip_weather
                server.enqueue(jsonResponse(200, WEATHER_RESPONSE_JSON))
                assertTrue(repo2.refreshTripWeather("trip-1", force = true) is ApiResult.Success)
                val joaoNs = repo2.activeSession.value!!.namespaceKey
                assertNotNull(diskDb2.illucDao().getTripWeather(joaoNs, "trip-1"))

                server.enqueue(jsonResponse(401, """{"code":"session_revoked","message":"Revoked"}"""))
                assertTrue(repo2.refreshTripWeather("trip-1", force = true) is ApiResult.Failure)
                assertNull(repo2.activeSession.value)
                assertNull(diskDb2.illucDao().getTripWeather(joaoNs, "trip-1"))
            } finally {
                diskDb2.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `TemperatureUnitPreference persists and ViewModel triggers lazy weather refresh only when capability enabled`() = runTest(testDispatcher) {
        val prefs = context.getSharedPreferences("weather_test_prefs", Context.MODE_PRIVATE)
        val store = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val repo = IllucRepository(IllucApiClient(ioDispatcher = testDispatcher), database.illucDao(), store)
        val net = object : NetworkStatusMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
        }
        val vm = IllucViewModel(repo, net)

        assertEquals(TemperatureUnitPreference.AUTO, vm.uiState.value.temperatureUnitPreference)
        vm.setTemperatureUnitPreference(TemperatureUnitPreference.FAHRENHEIT)
        advanceUntilIdle()
        assertEquals(TemperatureUnitPreference.FAHRENHEIT, vm.uiState.value.temperatureUnitPreference)

        // Recreate store from SharedPreferences -> persists across restarts
        val reopenedStore = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        assertEquals(TemperatureUnitPreference.FAHRENHEIT, reopenedStore.temperatureUnitPreference.value)

        // Sign in and route responses by path so async mapsConfig + trip + weather requests never race
        var weatherCapEnabled = false
        var weatherRequestCount = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.target) {
                    "/api/v1/info" -> jsonResponse(200, SERVER_INFO_JSON)
                    "/api/v1/auth/login" -> jsonResponse(200, LOGIN_ALICE_JSON)
                    "/api/v1/snapshot" -> jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON)
                    "/api/v1/maps/config" -> jsonResponse(
                        200,
                        """{"style":{"mode":"disabled","attribution":[]},"capabilities":{"manualPins":true,"weather":$weatherCapEnabled}}""",
                    )
                    "/api/v1/trips/trip-1" -> jsonResponse(200, SINGLE_TRIP_SNAPSHOT_REV3_JSON)
                    "/api/v1/trips/trip-1/weather" -> {
                        weatherRequestCount += 1
                        jsonResponse(200, WEATHER_RESPONSE_JSON)
                    }
                    else -> jsonResponse(404, """{"code":"not_found","message":"Not found"}""")
                }
            }
        }
        vm.updateServerUrl(baseUrl)
        vm.updateUsername("alice")
        vm.updatePassword("pw")
        vm.signIn()
        advanceUntilIdle()

        // When weather capability is false, selecting a trip does not hit /weather
        vm.refreshMapsConfig()
        val deadline1 = System.currentTimeMillis() + 3_000L
        while (vm.uiState.value.mapsConfig == null && System.currentTimeMillis() < deadline1) {
            withContext(Dispatchers.Default) { Thread.sleep(10) }
            advanceUntilIdle()
        }
        assertFalse(vm.uiState.value.mapsConfig!!.capabilities.weather)

        vm.selectTrip("trip-1")
        advanceUntilIdle()
        assertEquals(0, weatherRequestCount)
        assertNull(vm.uiState.value.tripWeather)

        // When weather capability becomes true, selecting a trip lazily fetches & observes weather
        weatherCapEnabled = true
        vm.refreshMapsConfig()
        val deadline2 = System.currentTimeMillis() + 3_000L
        while (vm.uiState.value.mapsConfig?.capabilities?.weather != true && System.currentTimeMillis() < deadline2) {
            withContext(Dispatchers.Default) { Thread.sleep(10) }
            advanceUntilIdle()
        }
        assertTrue(vm.uiState.value.mapsConfig!!.capabilities.weather)

        vm.selectTrip(null)
        advanceUntilIdle()
        vm.selectTrip("trip-1")
        advanceUntilIdle()

        assertEquals(1, weatherRequestCount)
        assertNotNull(vm.uiState.value.tripWeather)
        assertEquals("trip-1", vm.uiState.value.tripWeather!!.tripId)
        assertEquals(2, vm.uiState.value.tripWeather!!.days.size)
    }

    private fun jsonResponse(code: Int, body: String): MockResponse = MockResponse.Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

    private class TestSecretBox : SecretBox {
        override fun encrypt(plaintext: String): String =
            "enc:" + Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))

        override fun decrypt(ciphertext: String): String? =
            ciphertext.removePrefix("enc:").takeIf { ciphertext.startsWith("enc:") }
                ?.let { String(Base64.getDecoder().decode(it), Charsets.UTF_8) }
    }

    companion object {
        private const val SERVER_INFO_JSON = """
            {
              "name": "Illuc",
              "version": "0.3.0",
              "apiVersions": ["v1"],
              "authMode": "accounts",
              "singleHousehold": false,
              "needsSetup": false,
              "registrationMode": "invite_only"
            }
        """

        private const val LOGIN_ALICE_JSON = """
            {
              "token": "tok-alice",
              "sessionId": "sess-alice",
              "deviceName": "Pixel",
              "createdAt": "2026-05-14T10:00:00Z",
              "expiresAt": "2026-06-14T10:00:00Z",
              "user": {
                "id": "user-1",
                "username": "alice",
                "displayName": "Alice",
                "role": "user",
                "status": "active",
                "createdAt": "2026-05-01T10:00:00Z"
              }
            }
        """

        private const val LOGIN_JOAO_JSON = """
            {
              "token": "tok-joao",
              "sessionId": "sess-joao",
              "deviceName": "Pixel 2",
              "createdAt": "2026-05-14T10:05:00Z",
              "expiresAt": "2026-06-14T10:05:00Z",
              "user": {
                "id": "user-2",
                "username": "joao",
                "displayName": "Joao",
                "role": "user",
                "status": "active",
                "createdAt": "2026-05-01T10:00:00Z"
              }
            }
        """

        private const val ALL_TRIPS_SNAPSHOT_JSON = """
            {
              "snapshotVersion": 2,
              "generatedAt": "2026-05-14T10:00:00Z",
              "trips": [
                {
                  "trip": {
                    "id": "trip-1",
                    "title": "Porto",
                    "startDate": "2026-05-15",
                    "endDate": "2026-05-16",
                    "homeTimeZone": "Europe/Lisbon",
                    "revision": 2,
                    "createdAt": "2026-05-01T10:00:00Z",
                    "updatedAt": "2026-05-14T10:00:00Z"
                  },
                  "days": [],
                  "snapshotVersion": 2,
                  "generatedAt": "2026-05-14T10:00:00Z"
                }
              ]
            }
        """

        private const val SINGLE_TRIP_SNAPSHOT_REV3_JSON = """
            {
              "trip": {
                "id": "trip-1",
                "title": "Porto Updated",
                "startDate": "2026-05-15",
                "endDate": "2026-05-16",
                "homeTimeZone": "Europe/Lisbon",
                "revision": 3,
                "createdAt": "2026-05-01T10:00:00Z",
                "updatedAt": "2026-05-14T10:30:00Z"
              },
              "days": [],
              "snapshotVersion": 2,
              "generatedAt": "2026-05-14T10:30:00Z"
            }
        """

        private const val WEATHER_RESPONSE_JSON = """
            {
              "tripId": "trip-1",
              "fetchedAt": "2026-05-14T10:00:00Z",
              "attribution": ["Weather data by Open-Meteo.com"],
              "days": [
                {
                  "date": "2026-05-15",
                  "kind": "forecast",
                  "locationLabel": "Porto",
                  "latitude": 41.1579,
                  "longitude": -8.6291,
                  "timeZone": "Europe/Lisbon",
                  "weatherCode": 2,
                  "tempMinC": 12.1,
                  "tempMaxC": 19.8,
                  "precipitationProbabilityPct": 70,
                  "precipitationMm": 2.4,
                  "windSpeedMaxKmh": 14.0,
                  "uvIndexMax": 5.5,
                  "sunrise": "06:18",
                  "sunset": "20:42",
                  "hourly": [
                    {
                      "time": "12:00",
                      "weatherCode": 1,
                      "temperatureC": 18.0,
                      "precipitationProbabilityPct": 15,
                      "precipitationMm": 0.0,
                      "windSpeedKmh": 10.0
                    },
                    {
                      "time": "14:00",
                      "weatherCode": 63,
                      "temperatureC": 16.5,
                      "apparentTemperatureC": 15.8,
                      "precipitationProbabilityPct": 75,
                      "precipitationMm": 2.4,
                      "windSpeedKmh": 14.0
                    }
                  ]
                },
                {
                  "date": "2026-06-20",
                  "kind": "typical",
                  "locationLabel": "Porto",
                  "latitude": 41.1579,
                  "longitude": -8.6291,
                  "timeZone": "Europe/Lisbon",
                  "weatherCode": 0,
                  "tempMinC": 14.0,
                  "tempMaxC": 22.0,
                  "precipitationProbabilityPct": 15,
                  "precipitationMm": 0.5,
                  "sampleYears": 5
                }
              ]
            }
        """
    }
}
