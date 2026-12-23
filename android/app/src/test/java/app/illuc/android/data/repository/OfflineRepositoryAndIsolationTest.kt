package app.illuc.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.auth.SecretBox
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.local.IllucDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
                """{"code":"invalid_credentials","message":"Invalid instance password."}""",
            ),
        )
        val badPass = repo.signIn(baseUrl, "wrong-password", "Pixel 9")
        assertTrue(badPass is SignInResult.InvalidCredentials)

        // Connection failure: server shut down
        server.close()
        val offline = repo.signIn(baseUrl, "anything", "Pixel 9")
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

        val signIn = repo.signIn(baseUrl, "correct-password", "Pixel 9")
        assertTrue(signIn is SignInResult.Success)
        assertNull((signIn as SignInResult.Success).initialSyncWarning)

        // Verify token is stored encrypted, not plaintext
        val rawStored = prefs.all.values.joinToString(" ")
        assertTrue(!rawStored.contains("tok-session-1"))

        // Simulate airplane mode + cold app restart: shut down server and recreate store + repository
        server.close()
        val coldStartStore = SecureSessionStore(prefs = prefs, secretBox = secretBox)
        val coldStartRepo = IllucRepository(IllucApiClient(), database.illucDao(), coldStartStore, fixedClock)

        assertNotNull(coldStartRepo.activeSession.value)
        val trips = coldStartRepo.observeTrips().first()
        assertEquals(1, trips.size)
        assertEquals("Lisbon to Tokyo Autumn", trips[0].title)
        assertEquals(2, trips[0].stopCount)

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
        assertTrue(repo.signIn(baseUrl, "pw", "Phone") is SignInResult.Success)
        assertEquals(1, repo.observeTrips().first().size)

        // Sign out succeeds and clears cache even if server logout call fails offline
        server.enqueue(jsonResponse(204, ""))
        repo.signOut()
        assertNull(repo.activeSession.value)
        assertTrue(repo.observeTrips().first().isEmpty())
        assertNull(repo.observeTripSnapshot("trip-1").first())

        // Re-sign-in with a second session -> distinct namespace key
        val ns1 = SecureSessionStore.computeNamespaceKey(baseUrl, "sess-1")
        val ns2 = SecureSessionStore.computeNamespaceKey(baseUrl, "sess-2")
        assertNotEquals(ns1, ns2)

        server.enqueue(jsonResponse(200, SERVER_INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_SESSION_2_JSON))
        server.enqueue(jsonResponse(200, ALL_TRIPS_SNAPSHOT_JSON))
        assertTrue(repo.signIn(baseUrl, "pw", "Phone 2") is SignInResult.Success)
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
        assertTrue(repo.signIn(baseUrl, "pw", "Phone") is SignInResult.Success)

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
              "version": "0.1.0",
              "apiVersions": ["v1"],
              "authMode": "instance_password",
              "singleHousehold": true
            }
        """

        private const val LOGIN_SESSION_1_JSON = """
            {
              "token": "tok-session-1",
              "sessionId": "sess-1",
              "deviceName": "Pixel 9",
              "createdAt": "2026-10-09T14:00:00Z",
              "expiresAt": "2026-11-08T14:00:00Z"
            }
        """

        private const val LOGIN_SESSION_2_JSON = """
            {
              "token": "tok-session-2",
              "sessionId": "sess-2",
              "deviceName": "Phone 2",
              "createdAt": "2026-10-09T14:05:00Z",
              "expiresAt": "2026-11-08T14:05:00Z"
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
                    "updatedAt": "2026-10-09T14:00:00Z"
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
