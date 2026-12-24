package app.illuc.android.ui.state

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.auth.SecretBox
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.local.IllucDatabase
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.util.NetworkStatusMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class ConflictDraftViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: IllucDatabase
    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("vm_prefs", Context.MODE_PRIVATE).edit().clear().commit()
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
            prefs = context.getSharedPreferences("vm_prefs", Context.MODE_PRIVATE),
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
    fun `409 conflict preserves stop draft and allows reload-and-keep-draft then save`() = runTest(testDispatcher) {
        val vm = createViewModel()

        // Sign in and seed trip rev 2
        server.enqueue(jsonResponse(200, INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_JSON))
        server.enqueue(jsonResponse(200, SNAPSHOT_REV2_ALL_JSON))
        vm.updateServerUrl(baseUrl)
        vm.updateUsername("alice")
        vm.updatePassword("pw")
        vm.signIn()
        advanceUntilIdle()

        // Select trip (triggers conditional GET -> 304)
        server.enqueue(MockResponse.Builder().code(304).addHeader("ETag", "\"rev-2\"").build())
        vm.selectTrip("trip-1")
        advanceUntilIdle()

        val stop = vm.uiState.value.selectedTripSnapshot!!.allStops.single()
        vm.openEditStopEditor(stop)
        vm.updateStopDraft { it.copy(title = "My Edited Flight Title", notes = "Window seat 12A") }

        // Server rejects stale write at rev 2 with 409 (current is rev 3)
        server.enqueue(
            jsonResponse(
                409,
                """
                {
                  "code": "stale_revision",
                  "message": "Trip was modified since revision 2 (current revision is 3).",
                  "expectedRevision": 2,
                  "currentRevision": 3
                }
                """.trimIndent(),
            ),
        )
        vm.saveStopDraft()
        advanceUntilIdle()

        // Draft MUST stay intact with conflict notice visible
        val editorAfterConflict = vm.uiState.value.stopEditor
        assertNotNull(editorAfterConflict)
        assertEquals("My Edited Flight Title", editorAfterConflict!!.draft.title)
        assertEquals("Window seat 12A", editorAfterConflict.draft.notes)
        val conflict = editorAfterConflict.conflict
        assertNotNull(conflict)
        assertEquals(2L, conflict!!.expectedRevision)
        assertEquals(3L, conflict.currentRevision)

        // Reload & keep draft -> refreshes rev 3 from server, updates baseRevision to 3, keeps user text
        server.enqueue(jsonResponse(200, TRIP_SNAPSHOT_REV3_JSON))
        vm.reloadStopConflict(keepUserDraft = true)
        advanceUntilIdle()

        val editorAfterReload = vm.uiState.value.stopEditor!!
        assertNull(editorAfterReload.conflict)
        assertEquals(3L, editorAfterReload.draft.baseRevision)
        assertEquals("My Edited Flight Title", editorAfterReload.draft.title)
        assertEquals("Window seat 12A", editorAfterReload.draft.notes)

        // Saving again now succeeds with rev 4
        server.enqueue(jsonResponse(200, STOP_UPDATED_REV4_JSON))
        vm.saveStopDraft()
        advanceUntilIdle()

        assertNull(vm.uiState.value.stopEditor)
        val updatedSnap = vm.uiState.value.selectedTripSnapshot!!
        assertEquals(4L, updatedSnap.trip.revision)
        assertEquals("My Edited Flight Title", updatedSnap.allStops.single().title)
        assertEquals("Window seat 12A", updatedSnap.allStops.single().notes)
    }

    @Test
    fun `trip 409 conflict supports reload-and-discard to adopt latest server copy`() = runTest(testDispatcher) {
        val vm = createViewModel()

        server.enqueue(jsonResponse(200, INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_JSON))
        server.enqueue(jsonResponse(200, SNAPSHOT_REV2_ALL_JSON))
        vm.updateServerUrl(baseUrl)
        vm.updateUsername("alice")
        vm.updatePassword("pw")
        vm.signIn()
        advanceUntilIdle()

        server.enqueue(MockResponse.Builder().code(304).addHeader("ETag", "\"rev-2\"").build())
        vm.selectTrip("trip-1")
        advanceUntilIdle()

        vm.openEditTripEditor(vm.uiState.value.selectedTripSnapshot!!.trip)
        vm.updateTripDraft { it.copy(title = "Stale Local Title") }

        server.enqueue(
            jsonResponse(
                409,
                """{"code":"stale_revision","message":"Trip changed","expectedRevision":2,"currentRevision":3}""",
            ),
        )
        vm.saveTripDraft()
        advanceUntilIdle()

        val conflictEditor = vm.uiState.value.tripEditor!!
        assertNotNull(conflictEditor.conflict)
        assertEquals("Stale Local Title", conflictEditor.draft.title)

        server.enqueue(jsonResponse(200, TRIP_SNAPSHOT_REV3_JSON))
        vm.reloadTripConflict(keepUserDraft = false)
        advanceUntilIdle()

        val reloadedEditor = vm.uiState.value.tripEditor!!
        assertNull(reloadedEditor.conflict)
        assertEquals(3L, reloadedEditor.draft.baseRevision)
        assertEquals("Autumn Trip", reloadedEditor.draft.title)
    }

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

        private const val SNAPSHOT_REV2_ALL_JSON = """
            {
              "snapshotVersion": 1,
              "generatedAt": "2026-10-09T10:00:00Z",
              "trips": [
                {
                  "trip": {
                    "id": "trip-1",
                    "title": "Autumn Trip",
                    "startDate": "2026-10-10",
                    "endDate": "2026-10-12",
                    "homeTimeZone": "Europe/Lisbon",
                    "revision": 2,
                    "createdAt": "2026-10-01T10:00:00Z",
                    "updatedAt": "2026-10-09T10:00:00Z"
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
                          "title": "Flight TP 1042",
                          "notes": "Original notes",
                          "bookings": [],
                          "createdAt": "2026-10-01T10:00:00Z",
                          "updatedAt": "2026-10-09T10:00:00Z"
                        }
                      ]
                    }
                  ],
                  "snapshotVersion": 1,
                  "generatedAt": "2026-10-09T10:00:00Z"
                }
              ]
            }
        """

        private const val TRIP_SNAPSHOT_REV3_JSON = """
            {
              "trip": {
                "id": "trip-1",
                "title": "Autumn Trip",
                "startDate": "2026-10-10",
                "endDate": "2026-10-12",
                "homeTimeZone": "Europe/Lisbon",
                "revision": 3,
                "createdAt": "2026-10-01T10:00:00Z",
                "updatedAt": "2026-10-09T10:05:00Z"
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
                      "title": "Flight TP 1042 (Web Edit)",
                      "notes": "Web notes",
                      "bookings": [],
                      "createdAt": "2026-10-01T10:00:00Z",
                      "updatedAt": "2026-10-09T10:05:00Z"
                    }
                  ]
                }
              ],
              "snapshotVersion": 1,
              "generatedAt": "2026-10-09T10:05:00Z"
            }
        """

        private const val STOP_UPDATED_REV4_JSON = """
            {
              "stop": {
                "id": "stop-1",
                "tripId": "trip-1",
                "dayDate": "2026-10-10",
                "position": 0,
                "category": "flight",
                "title": "My Edited Flight Title",
                "notes": "Window seat 12A",
                "bookings": [],
                "createdAt": "2026-10-01T10:00:00Z",
                "updatedAt": "2026-10-09T10:06:00Z"
              },
              "snapshot": {
                "trip": {
                  "id": "trip-1",
                  "title": "Autumn Trip",
                  "startDate": "2026-10-10",
                  "endDate": "2026-10-12",
                  "homeTimeZone": "Europe/Lisbon",
                  "revision": 4,
                  "createdAt": "2026-10-01T10:00:00Z",
                  "updatedAt": "2026-10-09T10:06:00Z"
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
                        "title": "My Edited Flight Title",
                        "notes": "Window seat 12A",
                        "bookings": [],
                        "createdAt": "2026-10-01T10:00:00Z",
                        "updatedAt": "2026-10-09T10:06:00Z"
                      }
                    ]
                  }
                ],
                "snapshotVersion": 1,
                "generatedAt": "2026-10-09T10:06:00Z"
              }
            }
        """
    }
}
