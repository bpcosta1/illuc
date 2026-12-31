package app.illuc.android.ui.state

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.PatchValue
import app.illuc.android.data.auth.SecretBox
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.local.IllucDatabase
import app.illuc.android.data.local.LocalTicketFileStore
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.ui.maps.DayConnectionKey
import app.illuc.android.ui.maps.ExploreGapAnchors
import app.illuc.android.util.NetworkStatusMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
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
import java.util.Base64
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlanningWorkspaceViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: IllucDatabase
    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String
    private lateinit var ticketRoot: File

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("planning_vm_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, IllucDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        ticketRoot = File(context.filesDir, "planning_vm_tickets_${System.nanoTime()}")
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
    }

    @After
    fun tearDown() {
        database.close()
        server.close()
        ticketRoot.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun createViewModel(): IllucViewModel {
        val store = SecureSessionStore(
            prefs = context.getSharedPreferences("planning_vm_prefs", Context.MODE_PRIVATE),
            secretBox = object : SecretBox {
                override fun encrypt(plaintext: String): String =
                    "enc:" + Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))

                override fun decrypt(ciphertext: String): String? =
                    ciphertext.removePrefix("enc:").takeIf { ciphertext.startsWith("enc:") }
                        ?.let { String(Base64.getDecoder().decode(it), Charsets.UTF_8) }
            },
        )
        val repo = IllucRepository(
            apiClient = IllucApiClient(ioDispatcher = testDispatcher),
            dao = database.illucDao(),
            sessionStore = store,
            ticketFileStore = LocalTicketFileStore(ticketRoot),
        )
        val net = object : NetworkStatusMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
        }
        return IllucViewModel(repo, net)
    }

    private suspend fun TestScope.signInWithPortoTrip(vm: IllucViewModel, snapshotJson: String = PORTO_SNAPSHOT_REV1) {
        server.enqueue(jsonResponse(200, INFO_JSON))
        server.enqueue(jsonResponse(200, LOGIN_JSON))
        server.enqueue(jsonResponse(200, ALL_TRIPS_PORTO_JSON))
        vm.updateServerUrl(baseUrl)
        vm.updateUsername("alice")
        vm.updatePassword("pw")
        vm.signIn()
        advanceUntilIdle()
        repeat(3) { server.takeRequest() }

        server.enqueue(jsonResponse(200, snapshotJson))
        vm.selectTrip("trip-porto")
        advanceUntilIdle()
        server.takeRequest()
    }

    @Test
    fun `plan explore and saved share map mode and switching through bookings preserves day and map preference`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)
        vm.selectDayFilter("2026-05-15")
        assertEquals(TripWorkspaceTab.PLAN, vm.uiState.value.activeWorkspaceTab)
        vm.setMapModeActive(true)
        vm.selectWorkspaceTab(TripWorkspaceTab.SAVED)
        assertTrue(vm.uiState.value.mapModeActive)

        vm.selectWorkspaceTab(TripWorkspaceTab.EXPLORE)
        assertTrue(TripWorkspaceTab.EXPLORE.supportsMap)
        assertTrue(vm.uiState.value.mapModeActive)

        vm.selectWorkspaceTab(TripWorkspaceTab.BOOKINGS)
        assertEquals("2026-05-15", vm.uiState.value.selectedDayFilter)
        assertFalse(TripWorkspaceTab.BOOKINGS.supportsMap)
        // Map mode preference is preserved across Bookings so returning to Plan restores it.
        assertTrue(vm.uiState.value.mapModeActive)

        vm.selectWorkspaceTab(TripWorkspaceTab.PLAN)
        assertTrue(vm.uiState.value.mapModeActive)
        assertEquals("2026-05-15", vm.uiState.value.selectedDayFilter)

        vm.setMapModeActive(false)
        assertFalse(vm.uiState.value.mapModeActive)
        vm.selectWorkspaceTab(TripWorkspaceTab.BOOKINGS)
        vm.setMapModeActive(true)
        assertFalse(vm.uiState.value.mapModeActive)
    }

    @Test
    fun `Explore add opens the existing stop editor with location saved link and gap position`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)
        val place = PlaceLocation(
            name = "Tasca da Praça",
            address = "Rua da Praça, Porto",
            latitude = 41.145,
            longitude = -8.61,
        )

        vm.openNewStopEditorFromPlace(
            dayDate = "2026-05-15",
            category = StopCategory.FOOD,
            place = place,
            savedPlaceId = "saved-1",
            positionHint = 2,
        )

        val draft = requireNotNull(vm.uiState.value.stopEditor).draft
        assertEquals(StopCategory.FOOD, draft.category)
        assertEquals("Tasca da Praça", draft.title)
        assertEquals("Rua da Praça, Porto", draft.locationAddress)
        assertEquals("41.145", draft.locationLatitude)
        assertEquals("-8.61", draft.locationLongitude)
        assertEquals("saved-1", draft.savedPlaceId)
        assertEquals(2, draft.positionHint)

        vm.updateStopDraft { it.copy(dayDate = "2026-05-16") }
        assertEquals(null, vm.uiState.value.stopEditor?.draft?.positionHint)
    }

    @Test
    fun `gap editor sends one timed insertion and keeps the draft if a stale reload removes an anchor`() = runTest(testDispatcher) {
        val vm = createViewModel()
        val date = "2026-05-15"
        val timed = PORTO_SNAPSHOT_REV1
            .replace(STOP_1_JSON, STOP_1_JSON.dropLast(1) +
                ""","start":{"date":"$date","time":"10:30","timeZone":"Europe/Lisbon"},"durationMinutes":76}""")
            .replace(STOP_2_JSON, STOP_2_JSON.dropLast(1) +
                ""","start":{"date":"$date","time":"15:00","timeZone":"Europe/Lisbon"}}""")
        signInWithPortoTrip(vm, timed)
        val requestsBefore = server.requestCount
        fun open(revision: Long) = vm.openGapStopEditor(
            anchors = ExploreGapAnchors(date, "s1", "s2"),
            category = StopCategory.FOOD,
            place = PlaceLocation("Riverside Market", latitude = 41.145, longitude = -8.61),
            savedPlaceId = null,
            durationMinutes = 75,
            start = LocalMoment(date, "11:56", "Europe/Lisbon"),
            previewRevision = revision,
        )
        assertFalse(open(0))
        assertNull(vm.uiState.value.stopEditor)
        assertTrue(open(1))
        assertEquals(requestsBefore, server.requestCount)
        assertEquals("75", vm.uiState.value.stopEditor?.draft?.durationMinutes)
        server.enqueue(jsonResponse(409, """{"code":"stale_revision","message":"Trip changed","expectedRevision":1,"currentRevision":2}"""))
        vm.saveStopDraft()
        advanceUntilIdle()
        val request = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        assertEquals("POST", request.method)
        assertEquals("/api/v1/trips/trip-porto/stops", request.target)
        val body = Json.parseToJsonElement(requireNotNull(request.body).utf8()).jsonObject
        assertEquals("1", body.getValue("position").jsonPrimitive.content)
        assertEquals("75", body.getValue("durationMinutes").jsonPrimitive.content)
        assertEquals("11:56", body.getValue("start").jsonObject.getValue("time").jsonPrimitive.content)
        assertEquals(2L, vm.uiState.value.stopEditor?.conflict?.currentRevision)

        server.enqueue(jsonResponse(200, PORTO_SNAPSHOT_REV2.replace("$STOP_2_JSON, ", "")))
        vm.reloadStopConflict(keepUserDraft = true)
        advanceUntilIdle()
        assertEquals("Riverside Market", vm.uiState.value.stopEditor?.draft?.title)
        assertTrue(vm.uiState.value.stopEditor?.errorMessage?.contains("gap") == true)
        // A retry must not silently append the stop to the day.
        server.enqueue(jsonResponse(400, """{"code":"unexpected_write","message":"Unexpected write"}"""))
        vm.saveStopDraft()
        advanceUntilIdle()
        assertEquals(requestsBefore + 2, server.requestCount)
        assertFalse(requireNotNull(vm.uiState.value.stopEditor).isSaving)
    }

    @Test
    fun `stop PATCH never overwrites bookings and preserves savedPlaceId on title rename`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)

        val stop = vm.uiState.value.selectedTripSnapshot!!.allStops.first { it.id == "s1" }
        vm.openEditStopEditor(stop)
        vm.updateStopDraft { it.copy(title = "Sao Bento Tile Hall") }
        val patchPayload = vm.uiState.value.stopEditor!!.draft.toUpdatePayload()
        assertEquals(PatchValue.Unchanged, patchPayload.bookings)
        assertEquals(PatchValue.Unchanged, patchPayload.savedPlaceId)

        server.enqueue(jsonResponse(200, """{"stop":$STOP_1_RENAMED_JSON,"trip":$PORTO_SNAPSHOT_REV2}"""))
        vm.saveStopDraft()
        advanceUntilIdle()
        val req = server.takeRequest()
        val body = Json.parseToJsonElement(req.body!!.utf8()).jsonObject
        assertFalse(body.containsKey("bookings"))
        assertEquals("Sao Bento Tile Hall", body["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun `day metadata editor preserves user draft across 409 stale revision conflict`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)

        vm.openDayEditor(ItineraryDay("2026-05-15", emptyList()))
        vm.updateDayEditor { it.copy(title = "Old town & riverside", notes = "Comfy shoes today.") }

        server.enqueue(jsonResponse(409, """{"code":"stale_revision","message":"Trip changed","expectedRevision":1,"currentRevision":2}"""))
        vm.saveDayDetails()
        advanceUntilIdle()
        server.takeRequest()

        val editor = vm.uiState.value.dayEditor!!
        assertNotNull(editor.conflict)
        assertEquals("Old town & riverside", editor.title)

        // Reload keeping draft bumps baseRevision to 2 while keeping user input
        server.enqueue(jsonResponse(200, PORTO_SNAPSHOT_REV2))
        vm.reloadDayConflict(keepDraft = true)
        advanceUntilIdle()
        server.takeRequest()
        assertNull(vm.uiState.value.dayEditor!!.conflict)
        assertEquals(2L, vm.uiState.value.dayEditor!!.baseRevision)
        assertEquals("Old town & riverside", vm.uiState.value.dayEditor!!.title)
    }

    @Test
    fun `restored stop draft retains revision and reapplies pending booking links`() = runTest(testDispatcher) {
        val originalViewModel = createViewModel()
        signInWithPortoTrip(originalViewModel)
        originalViewModel.openEditStopEditor(originalViewModel.uiState.value.selectedTripSnapshot!!.allStops.first())
        originalViewModel.updateStopDraft { it.copy(notes = "My draft notes", linkedBookingIds = setOf("b-new")) }
        originalViewModel.closeStopEditor()

        val restoredViewModel = createViewModel()
        val latest = PORTO_SNAPSHOT_WITH_BOOKING_REV2.replace(STOP_1_JSON, STOP_1_RENAMED_JSON)
        server.enqueue(jsonResponse(200, latest))
        restoredViewModel.selectTrip("trip-porto")
        advanceUntilIdle()
        server.takeRequest(5, TimeUnit.SECONDS)!!
        restoredViewModel.openEditStopEditor(restoredViewModel.uiState.value.selectedTripSnapshot!!.allStops.first())

        val restored = restoredViewModel.uiState.value.stopEditor!!
        assertEquals(1L, restored.draft.baseRevision)
        assertEquals("My draft notes", restored.draft.notes)
        assertEquals(setOf("b-new"), restored.draft.linkedBookingIds)
        assertEquals(2L, restored.conflict?.currentRevision)
        assertEquals("Sao Bento Tile Hall", restored.latestStop?.title)

        server.enqueue(jsonResponse(200, latest))
        restoredViewModel.reloadStopConflict(keepUserDraft = true)
        advanceUntilIdle()
        server.takeRequest(5, TimeUnit.SECONDS)!!
        val patch = restoredViewModel.uiState.value.stopEditor!!.draft.toUpdatePayload()
        assertEquals(2L, patch.expectedRevision)
        assertEquals(PatchValue.Unchanged, patch.title)
        assertEquals(PatchValue.Set("My draft notes"), patch.notes)
        assertEquals(listOf("b-new"), patch.bookingChanges?.link)
    }

    @Test
    fun `standalone ticket creation uploads atomically and sync purges revoked offline copy`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)

        val pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".toByteArray()
        // openTicketEditor triggers background GET /members when members cache is empty
        server.enqueue(jsonResponse(200, """{"myRole":"owner","members":[{"user":{"id":"u1","username":"alice","displayName":"Alice"},"role":"owner","joinedAt":"2026-05-01T10:00:00Z"}]}"""))
        vm.openTicketEditor()
        advanceUntilIdle()
        assertEquals("/api/v1/trips/trip-porto/members", server.takeRequest(5, TimeUnit.SECONDS)!!.target)

        vm.updateTicketEditor {
            it.copy(
                bookingTitle = "Palacio da Bolsa",
                bookingCategory = BookingCategory.ACTIVITY,
                bookingStopIds = setOf("s1"),
                label = "Guided tour - Alice",
                selectedFileName = "bolsa.pdf",
                selectedMediaType = "application/pdf",
                selectedFileBytes = pdfBytes,
            )
        }

        // POST /tickets creates both objects at the same revision.
        server.enqueue(jsonResponse(200, PORTO_SNAPSHOT_WITH_BOOKING_REV2))
        // Repository auto-refreshes GET /tickets after the write.
        server.enqueue(
            jsonResponse(
                200,
                """{"tickets":[{"id":"t-new","bookingId":"b-new","uploaderId":"u1","label":"Guided tour - Alice","holderIds":["u1"],"recipientIds":["u1"],"mediaType":"application/pdf","sizeBytes":${pdfBytes.size}}]}""",
            ),
        )
        // ViewModel auto-downloads permitted file GET /tickets/t-new/file
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "application/pdf")
                .body(Buffer().write(pdfBytes))
                .build(),
        )

        vm.saveTicket()
        advanceUntilIdle()

        assertNull(vm.uiState.value.ticketEditor)
        val upload = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST", upload.method)
        assertEquals("/api/v1/trips/trip-porto/tickets", upload.target)
        val body = Json.parseToJsonElement(upload.body!!.utf8()).jsonObject
        assertEquals("1", body["expectedRevision"]!!.jsonPrimitive.content)
        assertEquals("Palacio da Bolsa", body["newBooking"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("/api/v1/trips/trip-porto/tickets", server.takeRequest(5, TimeUnit.SECONDS)!!.target)
        assertEquals("/api/v1/trips/trip-porto/tickets/t-new/file", server.takeRequest(5, TimeUnit.SECONDS)!!.target)

        val savedTicket = vm.uiState.value.tripTickets.single()
        assertEquals("t-new", savedTicket.ticket.id)
        assertEquals(TicketOfflineStatus.AVAILABLE_OFFLINE, savedTicket.offlineStatus)

        server.enqueue(jsonResponse(200, PORTO_SNAPSHOT_REV3))
        server.enqueue(jsonResponse(200, """{"tickets":[]}"""))
        vm.refreshSelectedTrip()
        advanceUntilIdle()
        assertEquals("/api/v1/trips/trip-porto", server.takeRequest(5, TimeUnit.SECONDS)!!.target)
        assertEquals("/api/v1/trips/trip-porto/tickets", server.takeRequest(5, TimeUnit.SECONDS)!!.target)
        assertTrue(vm.uiState.value.tripTickets.isEmpty())
        assertFalse(ticketRoot.walk().any { it.isFile })
    }

    @Test
    fun `failed ticket upload leaves booking links untouched and retries idempotently`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)

        val roundTripSnapshot = PORTO_SNAPSHOT_WITH_BOOKING_REV2.replace(
            """stopIds":[]""",
            """stopIds":["s1"]""",
        )
        server.enqueue(jsonResponse(200, roundTripSnapshot))
        vm.refreshSelectedTrip()
        advanceUntilIdle()
        server.takeRequest(5, TimeUnit.SECONDS)

        val booking = vm.uiState.value.selectedTripSnapshot!!.bookings.single()
        val pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".toByteArray()
        server.enqueue(jsonResponse(200, """{"myRole":"owner","members":[{"user":{"id":"u1","username":"alice","displayName":"Alice"},"role":"owner","joinedAt":"2026-05-01T10:00:00Z"}]}"""))
        vm.openTicketEditor(booking = booking, prelinkedStopId = "s2")
        advanceUntilIdle()
        server.takeRequest(5, TimeUnit.SECONDS)

        vm.updateTicketEditor {
            it.copy(
                label = "Return pass",
                selectedFileName = "return.pdf",
                selectedMediaType = "application/pdf",
                selectedFileBytes = pdfBytes,
            )
        }

        // First upload fails: no booking mutation happens and existing outbound link stays intact.
        server.enqueue(jsonResponse(500, """{"code":"internal_error","message":"Upload failed"}"""))
        vm.saveTicket()
        advanceUntilIdle()

        val firstReq = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST", firstReq.method)
        assertEquals("/api/v1/trips/trip-porto/bookings/b-new/tickets", firstReq.target)
        assertEquals(listOf("s1"), vm.uiState.value.selectedTripSnapshot!!.bookings.single().stopIds)
        assertNotNull(vm.uiState.value.ticketEditor)

        // Retry sends the exact same payload and succeeds.
        val linkedSnapshot = PORTO_SNAPSHOT_REV3.replace("""stopIds":[]""", """stopIds":["s1","s2"]""")
        server.enqueue(jsonResponse(200, linkedSnapshot))
        server.enqueue(jsonResponse(200, """{"tickets":[{"id":"t-ret","bookingId":"b-new","uploaderId":"u1","label":"Return pass","holderIds":["u1"],"recipientIds":["u1"],"stopId":"s2","mediaType":"application/pdf","sizeBytes":${pdfBytes.size}}]}"""))
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "application/pdf")
                .body(Buffer().write(pdfBytes))
                .build(),
        )
        vm.saveTicket()
        advanceUntilIdle()

        val retryReq = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals(firstReq.target, retryReq.target)
        assertEquals(firstReq.body!!.utf8(), retryReq.body!!.utf8())
        assertEquals(listOf("s1", "s2"), vm.uiState.value.selectedTripSnapshot!!.bookings.single().stopIds)
        assertNull(vm.uiState.value.ticketEditor)
    }

    @Test
    fun `member removal can revoke invitations and owner can archive unavailable uploads`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)

        server.enqueue(
            jsonResponse(
                200,
                """{"tripId":"trip-porto","myRole":"owner","members":[{"user":{"id":"u1","username":"alice","displayName":"Alice"},"role":"owner","joinedAt":"2026-05-01T10:00:00Z"},{"user":{"id":"u2","username":"bob","displayName":"Bob"},"role":"editor","joinedAt":"2026-05-01T11:00:00Z"}],"tripInvitations":[{"id":"inv-1","role":"viewer","createdBy":{"id":"u1","username":"alice","displayName":"Alice"},"expiresAt":"2026-05-10T10:00:00Z","usesCount":1,"createdAt":"2026-05-01T10:00:00Z"}]}""",
            ),
        )
        vm.openTripMembersSheet()
        advanceUntilIdle()
        assertEquals("/api/v1/trips/trip-porto/members", server.takeRequest(5, TimeUnit.SECONDS)!!.target)
        assertEquals(app.illuc.android.data.model.TripCollaboratorRole.VIEWER, vm.uiState.value.tripMembersSheet!!.inviteRole)
        assertEquals(1, vm.uiState.value.tripMembersSheet!!.invitations.size)

        server.enqueue(MockResponse.Builder().code(204).build())
        server.enqueue(jsonResponse(200, PORTO_SNAPSHOT_WITH_BOOKING_REV2))
        vm.removeTripMember("u2", revokeInvitations = true)
        advanceUntilIdle()

        val removeReq = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("DELETE", removeReq.method)
        assertEquals("/api/v1/trips/trip-porto/members/u2?revokeInvitations=true", removeReq.target)
        assertTrue(vm.uiState.value.tripMembersSheet!!.invitations.isEmpty())
        server.takeRequest(5, TimeUnit.SECONDS)
        awaitCondition { vm.uiState.value.selectedTripSnapshot?.trip?.revision == 2L }

        server.enqueue(jsonResponse(200, PORTO_SNAPSHOT_REV3))
        server.enqueue(jsonResponse(200, """{"tickets":[]}"""))
        vm.archiveUnavailableTickets("b-new")
        advanceUntilIdle()

        val archiveReq = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("DELETE", archiveReq.method)
        assertEquals("/api/v1/trips/trip-porto/bookings/b-new/tickets/unavailable?expectedRevision=2", archiveReq.target)
        assertEquals("/api/v1/trips/trip-porto/tickets", server.takeRequest(5, TimeUnit.SECONDS)!!.target)
    }

    @Test
    fun `editing a ticket can associate or change linked itinerary stops`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)

        // Seed snapshot with booking b-new (initially unlinked) and one existing ticket
        server.enqueue(jsonResponse(200, PORTO_SNAPSHOT_WITH_BOOKING_REV2))
        vm.refreshSelectedTrip()
        advanceUntilIdle()
        server.takeRequest(5, TimeUnit.SECONDS)

        server.enqueue(
            jsonResponse(
                200,
                """{"tickets":[{"id":"t-1","bookingId":"b-new","uploaderId":"u1","label":"Admission","holderIds":["u1"],"recipientIds":["u1"],"url":"https://issuer.example/pass"}]}""",
            ),
        )
        vm.refreshSelectedTripTickets(autoDownloadPermitted = false)
        advanceUntilIdle()
        server.takeRequest(5, TimeUnit.SECONDS)

        val existingTicket = vm.uiState.value.tripTickets.single().ticket
        server.enqueue(jsonResponse(200, """{"myRole":"owner","members":[{"user":{"id":"u1","username":"alice","displayName":"Alice"},"role":"owner","joinedAt":"2026-05-01T10:00:00Z"}]}"""))
        vm.openTicketEditor(existingTicket = existingTicket)
        advanceUntilIdle()
        server.takeRequest(5, TimeUnit.SECONDS)

        // Associate stop s1 directly from the ticket editor
        vm.updateTicketEditor { it.copy(stopId = "s1") }

        server.enqueue(jsonResponse(200, PORTO_SNAPSHOT_REV3))
        server.enqueue(
            jsonResponse(
                200,
                """{"tickets":[{"id":"t-1","bookingId":"b-new","uploaderId":"u1","label":"Admission","holderIds":["u1"],"recipientIds":["u1"],"url":"https://issuer.example/pass"}]}""",
            ),
        )
        vm.saveTicket()
        advanceUntilIdle()

        val updateTicketReq = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("PUT", updateTicketReq.method)
        assertEquals("/api/v1/trips/trip-porto/tickets/t-1", updateTicketReq.target)
        val payload = Json.parseToJsonElement(updateTicketReq.body!!.utf8()).jsonObject
        assertEquals("2", payload["expectedRevision"]!!.jsonPrimitive.content)
        assertEquals("s1", payload["relevance"]!!.jsonObject["stopId"]!!.jsonPrimitive.content)
        assertEquals("/api/v1/trips/trip-porto/tickets", server.takeRequest(5, TimeUnit.SECONDS)!!.target)
    }

    @Test
    fun `creating a timed stop sends chronological position between existing stops`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)

        // Seed timed stops: 09:00 and 14:00 on 2026-05-15.
        val timedSnapshot = """
            {
              "trip": { "id":"trip-porto", "title":"Porto", "startDate":"2026-05-15", "endDate":"2026-05-16", "homeTimeZone":"Europe/Lisbon", "revision":2, "createdAt":"2026-05-01T10:00:00Z", "updatedAt":"2026-05-02T10:00:00Z", "role":"owner", "memberCount":1 },
              "days": [{
                "date":"2026-05-15",
                "stops":[
                  {"id":"s-9","tripId":"trip-porto","dayDate":"2026-05-15","position":0,"category":"food","title":"Morning Coffee","start":{"date":"2026-05-15","time":"09:00","timeZone":"Europe/Lisbon"},"bookings":[],"createdAt":"2026-05-01T10:00:00Z","updatedAt":"2026-05-01T10:00:00Z"},
                  {"id":"s-14","tripId":"trip-porto","dayDate":"2026-05-15","position":1,"category":"activity","title":"Afternoon Museum","start":{"date":"2026-05-15","time":"14:00","timeZone":"Europe/Lisbon"},"bookings":[],"createdAt":"2026-05-01T10:00:00Z","updatedAt":"2026-05-01T10:00:00Z"}
                ]
              }],
              "bookings": [],
              "collections": [],
              "snapshotVersion": 1,
              "generatedAt": "2026-05-02T10:00:00Z"
            }
        """.trimIndent()
        server.enqueue(jsonResponse(200, timedSnapshot))
        vm.refreshSelectedTrip()
        advanceUntilIdle()
        server.takeRequest(5, TimeUnit.SECONDS)

        val dayStops = vm.uiState.value.selectedTripSnapshot!!.days.single().stops
        assertEquals(
            1,
            app.illuc.android.util.TripPlanningLogic.chronologicalInsertIndex(
                dayStops,
                app.illuc.android.data.model.LocalMoment("2026-05-15", "11:30", "Europe/Lisbon"),
            ),
        )
        assertEquals(
            0,
            app.illuc.android.util.TripPlanningLogic.chronologicalInsertIndex(
                dayStops,
                app.illuc.android.data.model.LocalMoment("2026-05-15", "08:00", "Europe/Lisbon"),
            ),
        )

        vm.openNewStopEditor(dayDate = "2026-05-15")
        vm.updateStopDraft {
            it.copy(
                title = "Midday Walk",
                startDate = "2026-05-15",
                startTime = "11:30",
                startTimeZone = "Europe/Lisbon",
            )
        }
        server.enqueue(jsonResponse(201, """{"stop":{"id":"s-mid","tripId":"trip-porto","dayDate":"2026-05-15","position":1,"category":"activity","title":"Midday Walk","createdAt":"2026-05-01T10:00:00Z","updatedAt":"2026-05-01T10:00:00Z"},"snapshot":$PORTO_SNAPSHOT_REV3}"""))
        vm.saveStopDraft()
        advanceUntilIdle()

        val createReq = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST", createReq.method)
        assertEquals("/api/v1/trips/trip-porto/stops", createReq.target)
        assertTrue(createReq.body!!.utf8().contains("\"position\":1"))
    }

    @Test
    fun `ensureDayRoutes falls back to individual legs when a multi-leg batch fails so unaffected legs survive`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)

        // Load maps config with routing = true (mapsRequest uses async OkHttp call.enqueue)
        server.enqueue(jsonResponse(200, """{"style":{"mode":"openfreemap","attribution":["OSM"]},"capabilities":{"routing":true,"manualPins":true}}"""))
        vm.refreshMapsConfig()
        awaitCondition { vm.uiState.value.mapsConfig?.capabilities?.routing == true }
        server.takeRequest(5, TimeUnit.SECONDS)

        // 3 pinned stops -> 1 multi-leg batch of 2 connections (s1->s2, s2->s3)
        // The router reports an unreachable point. The first leg alone can be routed.
        server.enqueue(jsonResponse(422, """{"code":"routing_error","message":"Provider error"}"""))
        server.enqueue(
            jsonResponse(
                200,
                """{
                    "route": {
                      "order": [0, 1],
                      "geometry": { "type": "MultiLineString", "coordinates": [[[-8.610, 41.145], [-8.611, 41.143]]] },
                      "distanceMeters": 550,
                      "durationSeconds": 480,
                      "attribution": ["OSRM"],
                      "legs": [{ "fromIndex": 0, "toIndex": 1, "distanceMeters": 550, "durationSeconds": 480 }]
                    }
                }""",
            ),
        )
        server.enqueue(jsonResponse(422, """{"code":"routing_error","message":"Unreachable"}"""))

        vm.ensureDayRoutes("2026-05-15")
        awaitCondition {
            val rs = vm.uiState.value.dayRouteStates["2026-05-15"]
            rs != null && rs.loadingKeys.isEmpty()
        }

        val routeState = vm.uiState.value.dayRouteStates["2026-05-15"]!!
        val k12 = DayConnectionKey("s1", "s2")
        val k23 = DayConnectionKey("s2", "s3")
        assertTrue(routeState.legsByKey.containsKey(k12))
        assertEquals(480.0, routeState.legsByKey[k12]!!.durationSeconds, 0.01)
        assertEquals(setOf(k23), routeState.failedKeys)
        assertEquals(1, routeState.overlayLines.size)
    }

    @Test
    fun `retryPendingAndFailedTickets recovers failed passes and removeAllLocalTicketFilesForTrip keeps trip data`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)

        val pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".toByteArray()
        val ticketsJson = """
            {
              "tickets": [
                {"id":"t-1","bookingId":"b-new","uploaderId":"u1","label":"Pass 1","holderIds":["u1"],"recipientIds":["u1"],"mediaType":"application/pdf","sizeBytes":${pdfBytes.size}},
                {"id":"t-2","bookingId":"b-new","uploaderId":"u1","label":"Pass 2","holderIds":["u1"],"recipientIds":["u1"],"mediaType":"application/pdf","sizeBytes":${pdfBytes.size}}
              ]
            }
        """.trimIndent()

        // First ticket succeeds, second fails with 503.
        server.enqueue(jsonResponse(200, ticketsJson))
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "application/pdf").body(Buffer().write(pdfBytes)).build())
        server.enqueue(jsonResponse(503, """{"code":"unavailable","message":"Temporary error"}"""))
        vm.refreshSelectedTripTickets(autoDownloadPermitted = true)
        advanceUntilIdle()
        repeat(3) { server.takeRequest(5, TimeUnit.SECONDS) }

        val partial = vm.uiState.value.tripTickets.associateBy { it.ticket.id }
        assertEquals(TicketOfflineStatus.AVAILABLE_OFFLINE, partial["t-1"]!!.offlineStatus)
        assertEquals(TicketOfflineStatus.ERROR, partial["t-2"]!!.offlineStatus)

        // Retry recovers the failed ticket.
        server.enqueue(jsonResponse(200, ticketsJson))
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "application/pdf").body(Buffer().write(pdfBytes)).build())
        vm.retryPendingAndFailedTickets("trip-porto")
        advanceUntilIdle()
        repeat(2) { server.takeRequest(5, TimeUnit.SECONDS) }

        val recovered = vm.uiState.value.tripTickets.associateBy { it.ticket.id }
        assertEquals(TicketOfflineStatus.AVAILABLE_OFFLINE, recovered["t-1"]!!.offlineStatus)
        assertEquals(TicketOfflineStatus.AVAILABLE_OFFLINE, recovered["t-2"]!!.offlineStatus)

        // Reclaiming pass copies clears local files while keeping snapshot and ticket rows.
        vm.removeAllLocalTicketFilesForTrip("trip-porto")
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.selectedTripSnapshot)
        assertEquals(2, vm.uiState.value.tripTickets.size)
        assertTrue(vm.uiState.value.tripTickets.all { it.offlineStatus == TicketOfflineStatus.NOT_DOWNLOADED })
    }

    @Test
    fun `comparison routes the focused day first and reuses matching legs per day`() = runTest(testDispatcher) {
        val vm = createViewModel()
        val first = "2026-05-15"
        val focused = "2026-05-16"
        val firstStop = STOP_1_JSON.replace(first, focused).replace("\"s1\"", "\"b1\"")
        val secondStop = STOP_2_JSON.replace(first, focused).replace("\"s2\"", "\"b2\"")
        val snapshot = PORTO_SNAPSHOT_REV1.replace(
            "$STOP_3_JSON] }]",
            "$STOP_3_JSON] }, {\"date\":\"$focused\",\"stops\":[$firstStop,$secondStop]}]",
        )
        signInWithPortoTrip(vm, snapshot)
        server.enqueue(jsonResponse(200, """{"style":{"mode":"openfreemap","attribution":["OSM"]},"capabilities":{"routing":true}}"""))
        vm.refreshMapsConfig()
        awaitCondition { vm.uiState.value.mapsConfig?.capabilities?.routing == true }
        server.takeRequest(5, TimeUnit.SECONDS)

        server.enqueue(jsonResponse(200, routeResponse("[[-8.6106,41.1456],[-8.6111,41.143]]")))
        server.enqueue(jsonResponse(200, routeResponse("[[-8.6111,41.143],[-8.613,41.1406]]")))
        vm.ensureDayRoutes(listOf(focused, first))
        awaitCondition { vm.uiState.value.dayRouteStates[first]?.loadingKeys?.isEmpty() == true }

        val states = vm.uiState.value.dayRouteStates
        assertEquals(setOf(DayConnectionKey("b1", "b2")), states.getValue(focused).legsByKey.keys)
        assertEquals(setOf(DayConnectionKey("s1", "s2"), DayConnectionKey("s2", "s3")), states.getValue(first).legsByKey.keys)
        val requests = List(2) { server.takeRequest(5, TimeUnit.SECONDS)!!.body!!.utf8() }
        assertTrue(requests[0].contains("41.1456"))
        assertFalse(requests[0].contains("41.1406"))
        assertFalse(requests[1].contains("41.1456"))
        assertTrue(requests[1].contains("41.1406"))
    }

    @Test
    fun `planner protects bookings and only writes the selected preview once`() = runTest(testDispatcher) {
        val vm = createViewModel()
        val date = "2026-05-15"
        fun timed(stop: String, time: String) = stop.dropLast(1) +
            ""","start":{"date":"$date","time":"$time"},"durationMinutes":20}"""
        val snapshot = PORTO_SNAPSHOT_WITH_BOOKING_REV2
            .replace(STOP_1_JSON, timed(STOP_1_JSON, "10:10"))
            .replace(STOP_2_JSON, timed(STOP_2_JSON, "10:50"))
            .replace(STOP_3_JSON, timed(STOP_3_JSON, "12:30"))
            .replace(""""stopIds":[]""", """"stopIds":["s3"]""")
        signInWithPortoTrip(vm, snapshot)
        val count = server.requestCount
        vm.planner.open(date, "s1")
        val state = requireNotNull(vm.uiState.value.planner)
        assertEquals(listOf("s2"), state.flexibleCandidates.map { it.id })
        assertTrue(state.draft.flexible.isEmpty())
        assertEquals("10:45", state.draft.departureTime)
        vm.planner.edit(PlannerDraft(PlannerProgress.DELAYED, "12:00", setOf("s2", "s3")))
        vm.planner.apply("unreviewed")
        assertEquals(count, server.requestCount)
        server.enqueue(jsonResponse(200, """{"current":[{"stopId":"s1","fixed":true}],"options":[
            {"id":"delay","title":"Leave at noon","reason":"Delay","rows":[{"stopId":"s1","fixed":true,
            "progress":"delayed","departureTime":"12:00"}],"changedStopIds":["s1"]}]}"""))
        vm.planner.preview()
        awaitCondition { vm.uiState.value.planner?.loading == false }
        assertEquals("delay", vm.uiState.value.planner?.preview?.options?.single()?.id)
        val body = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("""["s2"]""", body.getValue("flexibleStopIds").toString())
        assertEquals("delayed", body.getValue("progress").jsonPrimitive.content)
        assertEquals(2L, vm.uiState.value.selectedTripSnapshot?.trip?.revision)
        vm.planner.apply("unreviewed")
        assertEquals(count + 1, server.requestCount)
        server.enqueue(jsonResponse(200, snapshot
            .replace(""""revision":2""", """"revision":3""")
            .replace(""""id":"s1"""", """"id":"s1","progress":"delayed","departureTime":"12:00"""")))
        vm.planner.apply("delay")
        vm.planner.apply("delay")
        advanceUntilIdle()
        assertEquals(count + 2, server.requestCount)
        assertEquals("/api/v1/trips/trip-porto/planner/apply", server.takeRequest().target)
        val saved = requireNotNull(vm.uiState.value.selectedTripSnapshot)
        assertEquals(3L, saved.trip.revision)
        assertEquals("12:00", saved.allStops.first().departureTime)
        assertNull(vm.uiState.value.planner)
    }

    @Test
    fun `stale planner preview preserves preferences and blocks retry until refresh`() = runTest(testDispatcher) {
        val vm = createViewModel()
        signInWithPortoTrip(vm)
        vm.planner.open("2026-05-15", "s1")
        vm.planner.edit(PlannerDraft(PlannerProgress.SKIPPED))
        server.enqueue(jsonResponse(409, """{"code":"stale_revision","message":"Trip changed","expectedRevision":1,"currentRevision":2}"""))
        vm.planner.preview()
        awaitCondition { vm.uiState.value.planner?.loading == false }
        val state = requireNotNull(vm.uiState.value.planner)
        assertTrue(state.stale)
        assertEquals(PlannerProgress.SKIPPED, state.draft.progress)
        val count = server.requestCount
        vm.planner.preview()
        vm.planner.apply("delay")
        advanceUntilIdle()
        assertEquals(count, server.requestCount)
        vm.selectTrip(null)
        assertNull(vm.uiState.value.planner)
    }

    private fun routeResponse(line: String) = """
        {"route":{"order":[0,1],"geometry":{"type":"MultiLineString","coordinates":[$line]},
         "distanceMeters":500,"durationSeconds":360,"attribution":["OSRM"],
         "legs":[{"fromIndex":0,"toIndex":1,"distanceMeters":500,"durationSeconds":360}]}}
    """.trimIndent()

    private fun TestScope.awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            Thread.sleep(15)
        }
        advanceUntilIdle()
    }

    private fun jsonResponse(code: Int, body: String): MockResponse = MockResponse.Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

    companion object {
        private const val INFO_JSON = """{"name":"Illuc","version":"0.3.0","apiVersions":["v1"],"authMode":"accounts","singleHousehold":false,"needsSetup":false,"registrationMode":"invite_only"}"""
        private const val LOGIN_JSON = """{"token":"tok-1","sessionId":"sess-1","deviceName":"Phone","createdAt":"2026-05-01T10:00:00Z","expiresAt":"2026-06-01T10:00:00Z","user":{"id":"u1","username":"alice","displayName":"Alice","role":"admin","status":"active","createdAt":"2026-05-01T10:00:00Z"}}"""
        private const val STOP_1_JSON = """{"id":"s1","tripId":"trip-porto","dayDate":"2026-05-15","position":0,"category":"activity","title":"Sao Bento Station","savedPlaceId":"p1","location":{"name":"Sao Bento","latitude":41.1456,"longitude":-8.6106},"bookings":[],"createdAt":"2026-05-01T10:00:00Z","updatedAt":"2026-05-01T10:00:00Z"}"""
        private const val STOP_1_RENAMED_JSON = """{"id":"s1","tripId":"trip-porto","dayDate":"2026-05-15","position":0,"category":"activity","title":"Sao Bento Tile Hall","savedPlaceId":"p1","location":{"name":"Sao Bento","latitude":41.1456,"longitude":-8.6106},"bookings":[],"createdAt":"2026-05-01T10:00:00Z","updatedAt":"2026-05-02T10:00:00Z"}"""
        private const val STOP_2_JSON = """{"id":"s2","tripId":"trip-porto","dayDate":"2026-05-15","position":1,"category":"activity","title":"Porto Cathedral","location":{"name":"Cathedral","latitude":41.1430,"longitude":-8.6111},"bookings":[],"createdAt":"2026-05-01T10:00:00Z","updatedAt":"2026-05-01T10:00:00Z"}"""
        private const val STOP_3_JSON = """{"id":"s3","tripId":"trip-porto","dayDate":"2026-05-15","position":2,"category":"activity","title":"Ribeira Square","location":{"name":"Ribeira","latitude":41.1406,"longitude":-8.6130},"bookings":[],"createdAt":"2026-05-01T10:00:00Z","updatedAt":"2026-05-01T10:00:00Z"}"""

        private const val PORTO_SNAPSHOT_REV1 = """
            {
              "trip": { "id":"trip-porto", "title":"Porto", "startDate":"2026-05-15", "endDate":"2026-05-16", "homeTimeZone":"Europe/Lisbon", "revision":1, "createdAt":"2026-05-01T10:00:00Z", "updatedAt":"2026-05-01T10:00:00Z", "role":"owner", "memberCount":1 },
              "days": [{ "date":"2026-05-15", "stops":[$STOP_1_JSON, $STOP_2_JSON, $STOP_3_JSON] }],
              "bookings": [],
              "collections": [],
              "snapshotVersion": 1,
              "generatedAt": "2026-05-01T10:00:00Z"
            }
        """

        private const val PORTO_SNAPSHOT_REV2 = """
            {
              "trip": { "id":"trip-porto", "title":"Porto", "startDate":"2026-05-15", "endDate":"2026-05-16", "homeTimeZone":"Europe/Lisbon", "revision":2, "createdAt":"2026-05-01T10:00:00Z", "updatedAt":"2026-05-02T10:00:00Z", "role":"owner", "memberCount":1 },
              "days": [{ "date":"2026-05-15", "stops":[$STOP_1_RENAMED_JSON, $STOP_2_JSON, $STOP_3_JSON] }],
              "bookings": [],
              "collections": [],
              "snapshotVersion": 1,
              "generatedAt": "2026-05-02T10:00:00Z"
            }
        """

        private const val PORTO_SNAPSHOT_WITH_BOOKING_REV2 = """
            {
              "trip": { "id":"trip-porto", "title":"Porto", "startDate":"2026-05-15", "endDate":"2026-05-16", "homeTimeZone":"Europe/Lisbon", "revision":2, "createdAt":"2026-05-01T10:00:00Z", "updatedAt":"2026-05-02T10:00:00Z", "role":"owner", "memberCount":1 },
              "days": [{ "date":"2026-05-15", "stops":[$STOP_1_JSON, $STOP_2_JSON, $STOP_3_JSON] }],
              "bookings": [{ "id":"b-new", "title":"Palacio da Bolsa", "category":"activity", "stopIds":[] }],
              "collections": [],
              "snapshotVersion": 1,
              "generatedAt": "2026-05-02T10:00:00Z"
            }
        """

        private const val PORTO_SNAPSHOT_REV3 = """
            {
              "trip": { "id":"trip-porto", "title":"Porto", "startDate":"2026-05-15", "endDate":"2026-05-16", "homeTimeZone":"Europe/Lisbon", "revision":3, "createdAt":"2026-05-01T10:00:00Z", "updatedAt":"2026-05-03T10:00:00Z", "role":"owner", "memberCount":1 },
              "days": [{ "date":"2026-05-15", "stops":[$STOP_1_JSON, $STOP_2_JSON, $STOP_3_JSON] }],
              "bookings": [{ "id":"b-new", "title":"Palacio da Bolsa", "category":"activity", "stopIds":[] }],
              "collections": [],
              "snapshotVersion": 1,
              "generatedAt": "2026-05-03T10:00:00Z"
            }
        """

        private const val ALL_TRIPS_PORTO_JSON = """{"snapshotVersion":1,"generatedAt":"2026-05-01T10:00:00Z","trips":[$PORTO_SNAPSHOT_REV1]}"""
    }
}
