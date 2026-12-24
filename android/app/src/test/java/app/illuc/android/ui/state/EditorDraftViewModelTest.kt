package app.illuc.android.ui.state

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.auth.SecretBox
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.local.IllucDatabase
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.NetworkStatusMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditorDraftViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: IllucDatabase
    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("editor_vm_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, IllucDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
    }

    @After
    fun tearDown() {
        database.close()
        server.close()
        Dispatchers.resetMain()
    }

    private fun createViewModel(): IllucViewModel {
        val store = SecureSessionStore(
            prefs = context.getSharedPreferences("editor_vm_prefs", Context.MODE_PRIVATE),
            secretBox = object : SecretBox {
                override fun encrypt(plaintext: String) =
                    Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))

                override fun decrypt(ciphertext: String) =
                    String(Base64.getDecoder().decode(ciphertext), Charsets.UTF_8)
            },
        )
        val repo = IllucRepository(
            apiClient = IllucApiClient(ioDispatcher = testDispatcher),
            dao = database.illucDao(),
            sessionStore = store,
        )
        val net = object : NetworkStatusMonitor {
            override val isOnline = MutableStateFlow(true)
        }
        return IllucViewModel(repo, net, defaultDeviceName = "Test Phone")
    }

    @Test
    fun `new trip editor keeps a chosen time zone when a destination suggests a different zone`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInEmptyAccount(vm)

        vm.openNewTripEditor(defaultTimeZone = "Europe/Lisbon")
        val initialDraft = vm.uiState.value.tripEditor!!.draft
        assertEquals("Europe/Lisbon", initialDraft.homeTimeZone)
        assertTrue(DateTimeFormatting.isValidTimeZone(initialDraft.homeTimeZone))

        // Replace default with Warsaw, Poland (Europe/Warsaw)
        vm.updateTripDraft {
            it.copy(
                title = "Warsaw to Tokyo",
                startDate = "2026-10-10",
                endDate = "2026-10-18",
                homeTimeZone = "Europe/Warsaw",
            )
        }

        val destination = PlaceLocation(
            name = "Tokyo",
            latitude = 35.68,
            longitude = 139.65,
            metadata = LocationMetadata(timeZone = "Asia/Tokyo"),
        )
        vm.updateTripDraft { it.copy(destination = destination) }
        assertEquals("Europe/Warsaw", vm.uiState.value.tripEditor!!.draft.homeTimeZone)

        server.enqueue(jsonResponse(201, CREATED_WARSAW_TRIP_JSON))
        vm.saveTripDraft()
        advanceUntilIdle()

        assertNull(vm.uiState.value.tripEditor)
        val createRequest = takeLastRequest()
        val payload = Json.parseToJsonElement(createRequest.body!!.utf8()).jsonObject
        assertEquals("Warsaw to Tokyo", payload["title"]!!.jsonPrimitive.content)
        assertEquals("Europe/Warsaw", payload["homeTimeZone"]!!.jsonPrimitive.content)
        assertEquals("Tokyo", payload["destination"]!!.jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun `stop editor inherits home time zone, validates moment order, and clears field errors on edit`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInEmptyAccount(vm)

        // Create a trip with Europe/Warsaw home time zone
        vm.openNewTripEditor(defaultTimeZone = "Europe/Warsaw")
        vm.updateTripDraft {
            it.copy(
                title = "Warsaw to Tokyo",
                startDate = "2026-10-10",
                endDate = "2026-10-18",
                homeTimeZone = "Europe/Warsaw",
            )
        }
        server.enqueue(jsonResponse(201, CREATED_WARSAW_TRIP_JSON))
        vm.saveTripDraft()
        advanceUntilIdle()
        server.takeRequest() // Drain createTrip POST

        // Open new stop editor -> inherits Europe/Warsaw for start & end zones
        vm.openNewStopEditor(dayDate = "2026-10-10")
        val stopDraft = vm.uiState.value.stopEditor!!.draft
        assertEquals("Europe/Warsaw", stopDraft.startTimeZone)
        assertEquals("Europe/Warsaw", stopDraft.endTimeZone)

        // Invalid end time earlier than start time is caught client-side
        vm.updateStopDraft {
            it.copy(
                title = "Overnight Flight LO 79",
                startDate = "2026-10-10",
                startTime = "22:50",
                startTimeZone = "Europe/Warsaw",
                endDate = "2026-10-10",
                endTime = "20:00",
                endTimeZone = "Europe/Warsaw",
            )
        }
        vm.saveStopDraft()
        assertNotNull(vm.uiState.value.stopEditor!!.fieldErrors["end"])

        // Fixing arrival date to +1d and Asia/Tokyo clears validation errors immediately on edit
        vm.updateStopDraft {
            it.copy(
                endDate = "2026-10-11",
                endTime = "18:30",
                endTimeZone = "Asia/Tokyo",
            )
        }
        assertTrue(vm.uiState.value.stopEditor!!.fieldErrors.isEmpty())

        server.enqueue(jsonResponse(201, CREATED_STOP_JSON))
        vm.saveStopDraft()
        advanceUntilIdle()

        assertNull(vm.uiState.value.stopEditor)
        val stopRequest = takeLastRequest()
        val payload = Json.parseToJsonElement(stopRequest.body!!.utf8()).jsonObject
        assertEquals("Europe/Warsaw", payload["start"]!!.jsonObject["timeZone"]!!.jsonPrimitive.content)
        assertEquals("Asia/Tokyo", payload["end"]!!.jsonObject["timeZone"]!!.jsonPrimitive.content)
    }

    @Test
    fun `map navigation opens stop editor with pin provenance and leaves time zone as a suggestion`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInEmptyAccount(vm)
        vm.openNewTripEditor(defaultTimeZone = "Europe/Warsaw")
        vm.updateTripDraft { it.copy(title = "Warsaw to Tokyo", startDate = "2026-10-10", endDate = "2026-10-18") }
        server.enqueue(jsonResponse(201, CREATED_WARSAW_TRIP_JSON))
        vm.saveTripDraft()
        advanceUntilIdle()

        vm.selectDayFilter("2026-10-12")
        vm.openTripMap()
        assertTrue(vm.uiState.value.tripMapOpen)
        assertEquals("2026-10-12", vm.uiState.value.selectedDayFilter)
        val pin = PlaceLocation("Museum", latitude = 35.71, longitude = 139.77,
            metadata = LocationMetadata(timeZone = "Asia/Tokyo", source = "manual"))
        vm.openStopFromMap("2026-10-12", pin)
        val draft = vm.uiState.value.stopEditor!!.draft
        assertEquals(pin, draft.buildLocation())
        assertEquals("Europe/Warsaw", draft.startTimeZone)
        assertEquals("2026-10-12", draft.dayDate)

        vm.closeStopEditor()
        assertTrue(vm.uiState.value.tripMapOpen)
        vm.closeTripMap()
        assertTrue(!vm.uiState.value.tripMapOpen)
        assertNull(vm.uiState.value.selectedTripId)
    }

    @Test
    fun `404 on selected trip refresh closes trip workspace and clears cached trip`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInEmptyAccount(vm)
        vm.openNewTripEditor(defaultTimeZone = "Europe/Warsaw")
        vm.updateTripDraft { it.copy(title = "Warsaw to Tokyo", startDate = "2026-10-10", endDate = "2026-10-18") }
        server.enqueue(jsonResponse(201, CREATED_WARSAW_TRIP_JSON))
        vm.saveTripDraft()
        advanceUntilIdle()
        server.takeRequest()

        server.enqueue(jsonResponse(404, """{"code":"not_found","message":"Trip not found."}"""))
        vm.refreshSelectedTrip()
        advanceUntilIdle()

        assertNull(vm.uiState.value.selectedTripId)
        assertNull(vm.uiState.value.selectedTripSnapshot)
        assertTrue(!vm.uiState.value.tripMapOpen)
        assertEquals("This trip is no longer available.", vm.uiState.value.toastMessage)
    }

    private suspend fun kotlinx.coroutines.test.TestScope.signInEmptyAccount(vm: IllucViewModel) {
        server.enqueue(jsonResponse(200, INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_JSON))
        server.enqueue(jsonResponse(200, """{"snapshotVersion":1,"generatedAt":"2026-10-01T10:00:00Z","trips":[]}"""))
        vm.updateServerUrl(baseUrl)
        vm.updateUsername("alice")
        vm.updatePassword("pw")
        vm.signIn()
        advanceUntilIdle()
        // Drain the 3 auth/sync requests
        repeat(3) { server.takeRequest() }
    }

    private fun takeLastRequest() = server.takeRequest()

    private fun jsonResponse(code: Int, body: String): MockResponse = MockResponse.Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

    companion object {
        private const val INFO_JSON =
            """{"name":"Illuc","version":"0.2.0","apiVersions":["v1"],"authMode":"accounts","singleHousehold":false,"needsSetup":false,"registrationMode":"invite_only"}"""

        private const val LOGIN_JSON =
            """{"token":"tok","sessionId":"sess-1","deviceName":"Test Phone","createdAt":"2026-10-09T10:00:00Z","expiresAt":"2026-11-08T10:00:00Z","user":{"id":"user-1","username":"alice","displayName":"Alice","role":"admin","status":"active","createdAt":"2026-10-01T10:00:00Z"}}"""

        private const val CREATED_WARSAW_TRIP_JSON = """
            {
              "trip": {
                "id": "trip-warsaw",
                "title": "Warsaw to Tokyo",
                "startDate": "2026-10-10",
                "endDate": "2026-10-18",
                "homeTimeZone": "Europe/Warsaw",
                "revision": 1,
                "createdAt": "2026-10-01T10:00:00Z",
                "updatedAt": "2026-10-01T10:00:00Z"
              },
              "days": [],
              "snapshotVersion": 1,
              "generatedAt": "2026-10-01T10:00:00Z"
            }
        """

        private const val CREATED_STOP_JSON = """
            {
              "stop": {
                "id": "stop-flight",
                "tripId": "trip-warsaw",
                "dayDate": "2026-10-10",
                "position": 0,
                "category": "flight",
                "title": "Overnight Flight LO 79",
                "start": { "date": "2026-10-10", "time": "22:50", "timeZone": "Europe/Warsaw" },
                "end": { "date": "2026-10-11", "time": "18:30", "timeZone": "Asia/Tokyo" },
                "bookings": [],
                "createdAt": "2026-10-01T10:00:00Z",
                "updatedAt": "2026-10-01T10:05:00Z"
              },
              "snapshot": {
                "trip": {
                  "id": "trip-warsaw",
                  "title": "Warsaw to Tokyo",
                  "startDate": "2026-10-10",
                  "endDate": "2026-10-18",
                  "homeTimeZone": "Europe/Warsaw",
                  "revision": 2,
                  "createdAt": "2026-10-01T10:00:00Z",
                  "updatedAt": "2026-10-01T10:05:00Z"
                },
                "days": [
                  {
                    "date": "2026-10-10",
                    "stops": [
                      {
                        "id": "stop-flight",
                        "tripId": "trip-warsaw",
                        "dayDate": "2026-10-10",
                        "position": 0,
                        "category": "flight",
                        "title": "Overnight Flight LO 79",
                        "start": { "date": "2026-10-10", "time": "22:50", "timeZone": "Europe/Warsaw" },
                        "end": { "date": "2026-10-11", "time": "18:30", "timeZone": "Asia/Tokyo" },
                        "bookings": [],
                        "createdAt": "2026-10-01T10:00:00Z",
                        "updatedAt": "2026-10-01T10:05:00Z"
                      }
                    ]
                  }
                ],
                "snapshotVersion": 1,
                "generatedAt": "2026-10-01T10:05:00Z"
              }
            }
        """
    }
}
