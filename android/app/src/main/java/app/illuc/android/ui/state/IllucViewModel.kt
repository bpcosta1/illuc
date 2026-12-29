package app.illuc.android.ui.state

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.illuc.android.data.api.AddSavedPlace
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.api.SaveRoute
import app.illuc.android.data.api.WriteSavedPlace
import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.LocalMomentDto
import app.illuc.android.data.api.MoveStopRequestDto
import app.illuc.android.data.api.PatchValue
import app.illuc.android.data.api.ReorderDayStopsRequestDto
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.api.WriteBookingRequestDto
import app.illuc.android.data.api.WriteCollectionRequestDto
import app.illuc.android.data.api.WriteDayRequestDto
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.model.TransportMode
import app.illuc.android.data.api.WriteDayOriginRequest
import app.illuc.android.data.api.WriteStayRequest
import app.illuc.android.data.api.WriteTransportRequest
import app.illuc.android.data.api.WriteTransportSegmentRequest
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.data.repository.SignInResult
import app.illuc.android.ui.maps.DayConnectionKey
import app.illuc.android.ui.maps.DayRouteState
import app.illuc.android.ui.maps.DayRoutingEngine
import app.illuc.android.ui.maps.LegCacheKey
import app.illuc.android.ui.maps.ResolvedConnectionLeg
import app.illuc.android.ui.maps.RouteBatch
import app.illuc.android.ui.maps.point
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.data.api.WriteTravelLegPreferenceRequestDto
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.util.NetworkStatusMonitor
import app.illuc.android.util.TimeZoneCatalog
import app.illuc.android.util.TripPlanningLogic
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
class IllucViewModel(
    private val repository: IllucRepository,
    private val networkMonitor: NetworkStatusMonitor,
    defaultDeviceName: String = defaultAndroidDeviceName(),
) : ViewModel() {

    private var mapsConfigRefresh: Job? = null
    private val selectedTripIdFlow = MutableStateFlow<String?>(null)
    private var dayRouteJob: Job? = null
    private var requestedRouteDates: List<String> = emptyList()
    private val legRouteCache = mutableMapOf<LegCacheKey, ResolvedConnectionLeg>()
    private var dayRouteGeneration = 0L

    private val _uiState = MutableStateFlow(
        IllucUiState(
            activeSession = repository.activeSession.value,
            themePreference = repository.themePreference.value,
            mapAppearance = repository.mapAppearance.value,
            reduceTransparency = repository.reduceTransparency.value,
            autoRoutingEnabled = repository.autoRoutingEnabled.value,
            signIn = SignInUiState(
                serverUrl = repository.lastServerUrl.value,
                deviceName = defaultDeviceName,
            ),
        ),
    )
    val uiState: StateFlow<IllucUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.activeSession.collect { session ->
                _uiState.update { state ->
                    if (session?.namespaceKey != state.activeSession?.namespaceKey) {
                        mapsConfigRefresh?.cancel()
                        clearRouteState()
                        selectedTripIdFlow.value = null
                        state.copy(
                            activeSession = session,
                            trips = emptyList(),
                            selectedTripId = null,
                            selectedTripSnapshot = null,
                            selectedDayFilter = null,
                            activeWorkspaceTab = TripWorkspaceTab.PLAN,
                            mapModeActive = false,
                            tripMapOpen = false,
                            mapSelectedStopId = null,
                            mapsConfig = null,
                            mapsConfigError = null,
                            tripTickets = emptyList(),
                            isLoadingTickets = false,
                            ticketsError = null,
                            downloadingTicketIds = emptySet(),
                            ticketDownloadErrors = emptyMap(),
                            tripMembersCache = emptyList(),
                            dayRouteStates = emptyMap(),
                            tripEditor = null,
                            stopEditor = null,
                            moveStopDialog = null,
                            dayEditor = null,
                            collectionEditor = null,
                            bookingEditor = null,
                            ticketEditor = null,
                            ticketViewer = null,
                            settings = SettingsUiState(),
                            tripMembersSheet = null,
                            tripsError = null,
                            tripDetailError = null,
                            signIn = state.signIn.copy(
                                serverUrl = state.signIn.serverUrl.ifBlank { repository.lastServerUrl.value },
                                password = "",
                                isSigningIn = false,
                            ),
                        )
                    } else {
                        state.copy(activeSession = session)
                    }
                }
            }
        }

        viewModelScope.launch {
            repository.observeMapsConfig().collect { config -> _uiState.update { it.copy(mapsConfig = config) } }
        }

        viewModelScope.launch {
            repository.themePreference.collect { pref ->
                _uiState.update { it.copy(themePreference = pref) }
            }
        }

        viewModelScope.launch {
            repository.mapAppearance.collect { appearance ->
                _uiState.update { it.copy(mapAppearance = appearance) }
            }
        }
        viewModelScope.launch {
            repository.reduceTransparency.collect { reduced ->
                _uiState.update { it.copy(reduceTransparency = reduced) }
            }
        }

        viewModelScope.launch {
            repository.autoRoutingEnabled.collect { enabled ->
                _uiState.update { it.copy(autoRoutingEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            repository.sessionExpiredMessage.collect { msg ->
                _uiState.update { it.copy(sessionExpiredNotice = msg) }
            }
        }

        viewModelScope.launch {
            networkMonitor.isOnline.collect { online ->
                _uiState.update { it.copy(isOnline = online) }
            }
        }

        viewModelScope.launch {
            repository.observeTrips().collect { trips ->
                _uiState.update { it.copy(trips = trips) }
            }
        }

        viewModelScope.launch {
            repository.observeSyncMetadata().collect { meta ->
                _uiState.update { it.copy(lastAllTripsRefreshedAt = meta.lastRefreshedAt) }
            }
        }

        viewModelScope.launch {
            selectedTripIdFlow
                .flatMapLatest { tripId ->
                    if (tripId == null) flowOf(null) else repository.observeTripSnapshot(tripId)
                }
                .collect { snapshot ->
                    _uiState.update { state ->
                        val days = snapshot?.let { DateTimeFormatting.buildDisplayDays(it) }.orEmpty()
                        val currentFilter = state.selectedDayFilter
                        val validFilter = if (currentFilter != null && days.any { it.date == currentFilter }) {
                            currentFilter
                        } else {
                            null
                        }
                        state.copy(
                            selectedTripSnapshot = snapshot,
                            dayRouteStates = state.dayRouteStates.takeIf {
                                state.selectedTripSnapshot?.trip == snapshot?.trip &&
                                    state.selectedTripSnapshot?.travelLegPreferences == snapshot?.travelLegPreferences
                            }.orEmpty(),
                            selectedDayFilter = validFilter,
                        )
                    }
                }
        }

        viewModelScope.launch {
            selectedTripIdFlow
                .flatMapLatest { tripId ->
                    if (tripId == null) flowOf(emptyList()) else repository.observeTripTickets(tripId)
                }
                .collect { tickets ->
                    _uiState.update { state ->
                        val merged = tickets.map { item ->
                            val id = item.ticket.id
                            when {
                                id in state.downloadingTicketIds -> item.copy(offlineStatus = TicketOfflineStatus.DOWNLOADING)
                                state.ticketDownloadErrors[id] != null && item.offlineStatus != TicketOfflineStatus.AVAILABLE_OFFLINE ->
                                    item.copy(
                                        offlineStatus = TicketOfflineStatus.ERROR,
                                        errorMessage = state.ticketDownloadErrors[id],
                                    )
                                else -> item
                            }
                        }
                        state.copy(
                            tripTickets = merged,
                            ticketViewer = state.ticketViewer?.takeIf { viewer ->
                                merged.any { it.ticket.id == viewer.ticket.id }
                            },
                        )
                    }
                }
        }

        viewModelScope.launch {
            selectedTripIdFlow
                .flatMapLatest { tripId ->
                    val members = if (tripId == null) flowOf(emptyList()) else repository.observeTripMembersCache(tripId)
                    members.map { tripId to it }
                }
                .collect { (tripId, members) ->
                    _uiState.update { state ->
                        if (state.selectedTripId == tripId) state.copy(tripMembersCache = members) else state
                    }
                }
        }
    }

    fun cancelDayRoutes() {
        dayRouteGeneration++
        dayRouteJob?.cancel()
        dayRouteJob = null
    }

    private fun clearRouteState() {
        cancelDayRoutes()
        requestedRouteDates = emptyList()
        legRouteCache.clear()
    }

    // --- Sign in & Server Configuration ---

    fun updateServerUrl(value: String) {
        _uiState.update {
            it.copy(
                signIn = it.signIn.copy(
                    serverUrl = value,
                    urlError = null,
                    connectionError = null,
                    verifiedServerInfo = null,
                ),
            )
        }
    }

    fun updateUsername(value: String) {
        _uiState.update {
            it.copy(signIn = it.signIn.copy(username = value, authError = null))
        }
    }

    fun updatePassword(value: String) {
        _uiState.update {
            it.copy(signIn = it.signIn.copy(password = value, authError = null))
        }
    }

    fun updateDeviceName(value: String) {
        _uiState.update {
            it.copy(signIn = it.signIn.copy(deviceName = value))
        }
    }

    fun testServerConnection() {
        val rawUrl = _uiState.value.signIn.serverUrl
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    signIn = it.signIn.copy(
                        isTestingConnection = true,
                        urlError = null,
                        connectionError = null,
                        verifiedServerInfo = null,
                    ),
                )
            }
            when (val result = repository.probeServer(rawUrl)) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(
                                isTestingConnection = false,
                                verifiedServerInfo = result.data,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        when (val err = result.error) {
                            is ApiError.Validation -> state.copy(
                                signIn = state.signIn.copy(
                                    isTestingConnection = false,
                                    urlError = err.userMessage,
                                ),
                            )
                            else -> state.copy(
                                signIn = state.signIn.copy(
                                    isTestingConnection = false,
                                    connectionError = err.userMessage,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun signIn() {
        val form = _uiState.value.signIn
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    signIn = it.signIn.copy(
                        isSigningIn = true,
                        urlError = null,
                        connectionError = null,
                        authError = null,
                    ),
                )
            }
            when (val result = repository.signIn(form.serverUrl, form.username, form.password, form.deviceName)) {
                is SignInResult.Success -> {
                    _uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(isSigningIn = false, password = ""),
                            tripsError = result.initialSyncWarning,
                            toastMessage = if (result.initialSyncWarning == null) {
                                "Signed in and saved itineraries offline."
                            } else {
                                null
                            },
                        )
                    }
                }
                is SignInResult.UrlInvalid -> {
                    _uiState.update {
                        it.copy(signIn = it.signIn.copy(isSigningIn = false, urlError = result.message))
                    }
                }
                is SignInResult.ConnectionError -> {
                    _uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(
                                isSigningIn = false,
                                connectionError = result.message,
                            ),
                        )
                    }
                }
                is SignInResult.InvalidCredentials -> {
                    _uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(
                                isSigningIn = false,
                                authError = result.message,
                            ),
                        )
                    }
                }
                is SignInResult.ServerProblem -> {
                    _uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(
                                isSigningIn = false,
                                connectionError = result.message,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun dismissSessionExpiredNotice() {
        repository.dismissSessionExpiredMessage()
    }

    fun showNotice(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    // --- Navigation & Sync ---

    fun selectTrip(tripId: String?) {
        if (selectedTripIdFlow.value != tripId) {
            clearRouteState()
        }
        selectedTripIdFlow.value = tripId
        _uiState.update {
            it.copy(
                selectedTripId = tripId,
                selectedTripSnapshot = it.selectedTripSnapshot?.takeIf { snapshot -> snapshot.trip.id == tripId },
                selectedDayFilter = null,
                activeWorkspaceTab = TripWorkspaceTab.PLAN,
                mapModeActive = false,
                tripMapOpen = tripId != null,
                mapSelectedStopId = null,
                dayRouteStates = emptyMap(),
                tripTickets = if (tripId == it.selectedTripId) it.tripTickets else emptyList(),
                ticketsError = null,
                tripDetailError = null,
                tripMembersCache = if (tripId == it.selectedTripId) it.tripMembersCache else emptyList(),
                tripMembersSheet = null,
                dayEditor = null,
                tripEventEditor = null,
                collectionEditor = null,
                bookingEditor = null,
                ticketEditor = null,
                ticketViewer = null,
            )
        }
        if (tripId != null && _uiState.value.isOnline) {
            refreshSelectedTrip()
        }
    }

    fun selectWorkspaceTab(tab: TripWorkspaceTab) {
        _uiState.update {
            it.copy(
                activeWorkspaceTab = tab,
            )
        }
    }

    fun setMapModeActive(active: Boolean) {
        _uiState.update { it.copy(mapModeActive = active && it.activeWorkspaceTab.supportsMap) }
    }

    fun openTripMap(stopId: String? = null) {
        if (_uiState.value.selectedTripSnapshot == null) return
        _uiState.update {
            it.copy(
                tripMapOpen = true,
                mapModeActive = true,
                mapSelectedStopId = stopId,
            )
        }
    }

    fun closeTripMap() {
        selectTrip(null)
    }

    fun setAutoRoutingEnabled(enabled: Boolean) {
        repository.setAutoRoutingEnabled(enabled)
        cancelDayRoutes()
        if (!enabled) {
            _uiState.update { state ->
                state.copy(dayRouteStates = state.dayRouteStates.mapValues { (_, day) -> day.copy(loadingKeys = emptySet()) })
            }
        }
    }

    fun refreshMapsConfig() {
        if (!_uiState.value.isOnline || mapsConfigRefresh?.isActive == true) return
        val owner = _uiState.value.activeSession?.namespaceKey ?: return
        mapsConfigRefresh = viewModelScope.launch {
            val result = repository.refreshMapsConfig()
            _uiState.update {
                if (it.activeSession?.namespaceKey != owner) it
                else it.copy(mapsConfigError = (result as? ApiResult.Failure)?.error?.userMessage)
            }
        }
    }

    suspend fun mapLookup(type: MapLookup, parameters: Map<String, String>) = repository.lookupLocations(type, parameters)

    suspend fun mapPlaceDetail(
        sourceId: String? = null,
        name: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
    ) = repository.getPlaceDetail(sourceId = sourceId, name = name, latitude = latitude, longitude = longitude)

    suspend fun calculateMapRoute(request: RouteRequest) = repository.calculateRoute(request)

    suspend fun writeMapPlace(tripId: String, placeId: String?, request: WriteSavedPlace) =
        completeMapWrite { repository.writeSavedPlace(tripId, placeId, request) }

    suspend fun addMapPlace(tripId: String, placeId: String, request: AddSavedPlace) =
        completeMapWrite { repository.addSavedPlace(tripId, placeId, request) }

    suspend fun saveMapRoute(tripId: String, request: SaveRoute) =
        completeMapWrite { repository.saveMapRoute(tripId, request) }

    suspend fun deleteMapItem(tripId: String, id: String, revision: Long, route: Boolean) =
        completeMapWrite { repository.deleteMapItem(tripId, id, revision, route) }

    suspend fun applyMapOrder(tripId: String, request: ReorderDayStopsRequestDto) =
        completeMapWrite { repository.reorderDayStops(tripId, request) }

    private suspend fun <T> completeMapWrite(action: suspend () -> ApiResult<T>): ApiResult<T> =
        viewModelScope.async { action() }.await()

    fun openStopFromMap(dayDate: String, location: PlaceLocation, savedPlaceId: String? = null) {
        openNewStopEditor(dayDate)
        updateStopDraft {
            it.copy(
                title = location.name.take(200),
                locationName = location.name,
                locationAddress = location.address.orEmpty(),
                locationLatitude = location.latitude?.toString().orEmpty(),
                locationLongitude = location.longitude?.toString().orEmpty(),
                locationMetadata = location.metadata,
                savedPlaceId = savedPlaceId,
            )
        }
    }

    fun linkStopToSavedPlace(stop: ItineraryStop, savedPlaceId: String) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            val payload = app.illuc.android.data.api.UpdateStopPayload(
                expectedRevision = snapshot.trip.revision,
                savedPlaceId = app.illuc.android.data.api.PatchValue.Set(savedPlaceId),
            )
            when (val res = repository.updateStop(snapshot.trip.id, stop.id, payload)) {
                is ApiResult.Success -> _uiState.update {
                    it.copy(isMutatingTrip = false, toastMessage = "Linked \"${stop.title}\" to saved place.")
                }
                is ApiResult.Failure -> _uiState.update {
                    it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage)
                }
            }
        }
    }

    fun selectDayFilter(dayDate: String?) {
        _uiState.update { it.copy(selectedDayFilter = dayDate) }
    }

    fun refreshAllTrips() {
        if (_uiState.value.activeSession == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingTrips = true, tripsError = null) }
            when (val result = repository.refreshAllTrips()) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isRefreshingTrips = false,
                            tripsError = null,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isRefreshingTrips = false,
                            tripsError = result.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    fun refreshSelectedTrip() {
        val tripId = _uiState.value.selectedTripId ?: return
        if (_uiState.value.activeSession == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingSelectedTrip = true, tripDetailError = null) }
            when (val result = repository.refreshTrip(tripId)) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isRefreshingSelectedTrip = false,
                            tripDetailError = null,
                            toastMessage = when (result.data) {
                                is TripFetchResult.NotModified -> null
                                is TripFetchResult.Updated -> null
                            },
                        )
                    }
                }
                is ApiResult.Failure -> {
                    if (result.error is ApiError.NotFound || result.error is ApiError.Forbidden) {
                        if (selectedTripIdFlow.value == tripId) {
                            selectedTripIdFlow.value = null
                        }
                        _uiState.update {
                            it.copy(
                                isRefreshingSelectedTrip = false,
                                selectedTripId = if (it.selectedTripId == tripId) null else it.selectedTripId,
                                selectedTripSnapshot = if (it.selectedTripId == tripId) null else it.selectedTripSnapshot,
                                tripMapOpen = if (it.selectedTripId == tripId) false else it.tripMapOpen,
                                tripEditor = null,
                                stopEditor = null,
                                moveStopDialog = null,
                                tripMembersSheet = null,
                                tripDetailError = null,
                                toastMessage = "This trip is no longer available.",
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isRefreshingSelectedTrip = false,
                                tripDetailError = result.error.userMessage,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun tripDraftKey(tripId: String?) = "trip.${tripId ?: "new"}"

    private fun stopDraftKey(tripId: String, stopId: String?) = "stop.$tripId.${stopId ?: "new"}"

    private inline fun <reified T> restoreDraft(key: String): T? =
        repository.loadPlanningDraft(key)?.let { runCatching { Json.decodeFromString<T>(it) }.getOrNull() }

    private fun draftConflict(base: Long?, latest: Long): ConflictNotice? =
        base?.takeIf { it != latest }?.let {
            ConflictNotice("The trip changed since you started this draft.", it, latest)
        }

    // --- Trip CRUD + Conflict Drafts ---

    fun openNewTripEditor(defaultTimeZone: String = TimeZoneCatalog.defaultDeviceTimeZoneId()) {
        _uiState.update {
            it.copy(tripEditor = TripEditorUiState(
                draft = restoreDraft<TripDraft>(tripDraftKey(null)) ?: TripDraft(homeTimeZone = defaultTimeZone),
            ))
        }
    }

    fun openEditTripEditor(trip: Trip) {
        _uiState.update {
            val draft = restoreDraft<TripDraft>(tripDraftKey(trip.id)) ?: TripDraft.fromTrip(trip)
            val conflict = draftConflict(draft.baseRevision, trip.revision)
            it.copy(tripEditor = TripEditorUiState(draft = draft, conflict = conflict, latestTrip = trip.takeIf { conflict != null }))
        }
    }

    fun closeTripEditor() {
        _uiState.update { it.copy(tripEditor = null) }
    }

    fun updateTripDraft(transform: (TripDraft) -> TripDraft) {
        _uiState.update { state ->
            val editor = state.tripEditor ?: return@update state
            state.copy(
                tripEditor = editor.copy(
                    draft = transform(editor.draft),
                    fieldErrors = emptyMap(),
                    errorMessage = null,
                ),
            )
        }
        _uiState.value.tripEditor?.draft?.let { draft ->
            repository.savePlanningDraft(tripDraftKey(draft.tripId), Json.encodeToString(TripDraft.serializer(), draft))
        }
    }

    fun saveTripDraft() {
        val editor = _uiState.value.tripEditor ?: return
        if (editor.isSaving || editor.isReloading || editor.conflict != null) return
        val validationErrors = validateTripDraft(editor.draft)
        if (validationErrors.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    tripEditor = editor.copy(
                        fieldErrors = validationErrors,
                        errorMessage = "Please fix the highlighted fields.",
                    ),
                )
            }
            return
        }

        val sessionKey = _uiState.value.activeSession?.namespaceKey
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    tripEditor = editor.copy(
                        isSaving = true,
                        fieldErrors = emptyMap(),
                        errorMessage = null,
                    ),
                )
            }

            val result = if (editor.draft.isEditing) {
                repository.updateTrip(editor.draft.tripId!!, editor.draft.toUpdatePayload())
            } else {
                repository.createTrip(editor.draft.toCreateRequest())
            }

            when (result) {
                is ApiResult.Success -> {
                    if (sessionKey != _uiState.value.activeSession?.namespaceKey) return@launch
                    repository.savePlanningDraft(tripDraftKey(editor.draft.tripId), null)
                    val savedId = result.data.trip.id
                    selectedTripIdFlow.value = savedId
                    _uiState.update {
                        it.copy(
                            selectedTripId = savedId,
                            tripEditor = null,
                            toastMessage = if (editor.draft.isEditing) "Trip updated." else "Trip created.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val currentEditor = state.tripEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                tripEditor = currentEditor.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(
                                        message = err.userMessage,
                                        expectedRevision = err.expectedRevision,
                                        currentRevision = err.currentRevision,
                                    ),
                                ),
                            )
                            is ApiError.Validation -> state.copy(
                                tripEditor = currentEditor.copy(
                                    isSaving = false,
                                    fieldErrors = err.fieldErrors,
                                    errorMessage = err.userMessage,
                                ),
                            )
                            else -> state.copy(
                                tripEditor = currentEditor.copy(
                                    isSaving = false,
                                    errorMessage = err.userMessage,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun reloadTripConflict(keepUserDraft: Boolean) {
        val editor = _uiState.value.tripEditor ?: return
        val tripId = editor.draft.tripId ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(tripEditor = editor.copy(isReloading = true, errorMessage = null))
            }
            when (val refreshed = repository.refreshTrip(tripId, forceFullFetch = true)) {
                is ApiResult.Success -> {
                    val latestTrip = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot.trip
                        is TripFetchResult.NotModified -> _uiState.value.selectedTripSnapshot?.trip
                    }
                    _uiState.update { state ->
                        val cur = state.tripEditor ?: return@update state
                        if (latestTrip == null) {
                            state.copy(
                                tripEditor = cur.copy(
                                    isReloading = false,
                                    errorMessage = "Could not load the latest trip version.",
                                ),
                            )
                        } else {
                            val updatedDraft = if (keepUserDraft) {
                                cur.draft.copy(baseRevision = latestTrip.revision)
                            } else {
                                TripDraft.fromTrip(latestTrip)
                            }
                            state.copy(
                                tripEditor = cur.copy(
                                    draft = updatedDraft,
                                    latestTrip = latestTrip.takeIf { keepUserDraft },
                                    isReloading = false,
                                    conflict = null,
                                    errorMessage = null,
                                ),
                                toastMessage = if (keepUserDraft) {
                                    "Reloaded latest version. Your draft is ready to save."
                                } else {
                                    "Loaded latest saved copy."
                                },
                            )
                        }
                    }
                    if (keepUserDraft) {
                        _uiState.value.tripEditor?.takeIf { it.draft.tripId == tripId }?.draft?.let { draft ->
                            repository.savePlanningDraft(tripDraftKey(tripId), Json.encodeToString(TripDraft.serializer(), draft))
                        }
                    } else {
                        repository.savePlanningDraft(tripDraftKey(tripId), null)
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.tripEditor ?: return@update state
                        state.copy(
                            tripEditor = cur.copy(
                                isReloading = false,
                                errorMessage = refreshed.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun deleteTrip(trip: Trip) {
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (val result = repository.deleteTrip(trip.id, trip.revision)) {
                is ApiResult.Success -> {
                    if (selectedTripIdFlow.value == trip.id) {
                        selectedTripIdFlow.value = null
                    }
                    _uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            selectedTripId = if (it.selectedTripId == trip.id) null else it.selectedTripId,
                            selectedTripSnapshot = if (it.selectedTripId == trip.id) null else it.selectedTripSnapshot,
                            tripEditor = null,
                            toastMessage = "Deleted \"${trip.title}\".",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            tripDetailError = result.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    // --- Stop CRUD, Reorder, Move + Conflict Drafts ---

    fun openStayEditor(dayDate: String? = null, stay: TripStay? = null) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val request = WriteStayRequest(
            expectedRevision = snapshot.trip.revision,
            title = stay?.title.orEmpty(),
            checkInDate = if (stay == null) dayDate else stay.checkInDate,
            checkInTime = stay?.checkInTime,
            checkOutDate = stay?.checkOutDate,
            checkOutTime = stay?.checkOutTime,
            timeZone = if (stay == null) snapshot.trip.homeTimeZone else stay.timeZone,
            tentative = stay?.tentative ?: false,
            location = stay?.location,
            savedPlaceId = stay?.savedPlaceId,
            notes = stay?.notes,
        )
        _uiState.update {
            it.copy(tripEventEditor = TripEventEditorState(
                snapshot.trip.id, TripEventDraft.Stay(stay?.id, request, stay?.needsReview == true),
            ))
        }
    }

    fun openTransportEditor(dayDate: String? = null, transport: TripTransport? = null, fromBookings: Boolean = false) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val request = WriteTransportRequest(
            expectedRevision = snapshot.trip.revision,
            title = transport?.title.orEmpty(),
            mode = transport?.mode ?: TransportMode.PLANE,
            customModeLabel = transport?.customModeLabel,
            showOnItinerary = transport?.showOnItinerary ?: !fromBookings,
            notes = transport?.notes,
            segments = transport?.segments?.sortedBy { it.position }?.map { segment ->
                WriteTransportSegmentRequest(
                    id = segment.id,
                    mode = segment.mode,
                    customModeLabel = segment.customModeLabel,
                    carrier = segment.carrier,
                    serviceNumber = segment.serviceNumber,
                    departureDate = segment.departureDate,
                    departureTime = segment.departureTime,
                    departureTimeZone = segment.departureTimeZone,
                    arrivalDate = segment.arrivalDate,
                    arrivalTime = segment.arrivalTime,
                    arrivalTimeZone = segment.arrivalTimeZone,
                    departureLocation = segment.departureLocation,
                    arrivalLocation = segment.arrivalLocation,
                    notes = segment.notes,
                )
            } ?: listOf(WriteTransportSegmentRequest(departureDate = dayDate)),
        )
        _uiState.update {
            it.copy(tripEventEditor = TripEventEditorState(
                snapshot.trip.id, TripEventDraft.Transport(transport?.id, request),
            ))
        }
    }

    fun openDayOriginEditor(date: String) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val request = WriteDayOriginRequest(snapshot.trip.revision, snapshot.days.firstOrNull { it.date == date }?.origin)
        _uiState.update { it.copy(tripEventEditor = TripEventEditorState(snapshot.trip.id, TripEventDraft.Origin(date, request))) }
    }

    fun updateTripEventDraft(draft: TripEventDraft) {
        _uiState.update { state ->
            val editor = state.tripEventEditor ?: return@update state
            if (editor.saving) state else state.copy(tripEventEditor = editor.copy(draft = draft))
        }
    }

    fun closeTripEventEditor() {
        _uiState.update { if (it.tripEventEditor?.saving == true) it else it.copy(tripEventEditor = null) }
    }

    fun saveTripEvent(delete: Boolean = false) {
        val editor = _uiState.value.tripEventEditor ?: return
        if (editor.saving || editor.tripId != _uiState.value.selectedTripId) return
        val pending = editor.copy(saving = true, error = null)
        _uiState.update { it.copy(tripEventEditor = pending) }
        viewModelScope.launch {
            val result = when (val draft = pending.draft) {
                is TripEventDraft.Stay -> if (delete && draft.id != null) {
                    repository.deleteTripEvent(editor.tripId, "stays", draft.id, draft.request.expectedRevision)
                } else {
                    repository.writeStay(editor.tripId, draft.id, draft.request)
                }
                is TripEventDraft.Transport -> if (delete && draft.id != null) {
                    repository.deleteTripEvent(editor.tripId, "transports", draft.id, draft.request.expectedRevision)
                } else {
                    repository.writeTransport(editor.tripId, draft.id, draft.request)
                }
                is TripEventDraft.Origin -> repository.writeDayOrigin(editor.tripId, draft.date, draft.request)
            }
            _uiState.update { state ->
                if (state.tripEventEditor !== pending) return@update state
                when (result) {
                    is ApiResult.Success -> state.copy(tripEventEditor = null)
                    is ApiResult.Failure -> {
                        val error = result.error
                        val message = (error as? ApiError.Validation)?.fieldErrors?.values?.firstOrNull()
                            ?: error.userMessage
                        state.copy(tripEventEditor = editor.copy(error = message))
                    }
                }
            }
            if (result is ApiResult.Success && delete) refreshSelectedTripTickets()
        }
    }

    fun openNewStopEditor(dayDate: String? = null, category: StopCategory? = null) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val resolvedDate = dayDate ?: DateTimeFormatting.defaultStopDayDate(
            snapshot,
            _uiState.value.selectedDayFilter,
        )
        val draft = restoreDraft<StopDraft>(stopDraftKey(snapshot.trip.id, null)) ?: StopDraft.forNew(
            tripId = snapshot.trip.id,
            revision = snapshot.trip.revision,
            dayDate = resolvedDate,
            defaultTimeZone = snapshot.trip.homeTimeZone,
        )
        val selected = category?.let { draft.copy(category = it) } ?: draft
        _uiState.update {
            it.copy(stopEditor = StopEditorUiState(draft = selected, conflict = draftConflict(draft.baseRevision, snapshot.trip.revision)))
        }
    }

    fun openEditStopEditor(stop: ItineraryStop) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val linkedIds = snapshot.bookings
            .filter { stop.id in it.stopIds }
            .mapTo(mutableSetOf()) { it.id }
        val draft = restoreDraft<StopDraft>(stopDraftKey(snapshot.trip.id, stop.id))
            ?: StopDraft.fromStop(stop, snapshot.trip.revision, linkedIds)
        val conflict = draftConflict(draft.baseRevision, snapshot.trip.revision)
        _uiState.update {
            it.copy(stopEditor = StopEditorUiState(
                draft = draft,
                backupStopId = stop.id,
                conflict = conflict,
                latestStop = stop.takeIf { conflict != null },
            ))
        }
    }

    fun closeStopEditor() {
        _uiState.update { it.copy(stopEditor = null) }
    }

    fun updateStopDraft(transform: (StopDraft) -> StopDraft) {
        _uiState.update { state ->
            val editor = state.stopEditor ?: return@update state
            state.copy(
                stopEditor = editor.copy(
                    draft = transform(editor.draft),
                    fieldErrors = emptyMap(),
                    errorMessage = null,
                ),
            )
        }
        persistStopDraft()
    }

    private fun persistStopDraft() {
        val editor = _uiState.value.stopEditor ?: return
        repository.savePlanningDraft(
            stopDraftKey(editor.draft.tripId, editor.backupStopId),
            Json.encodeToString(StopDraft.serializer(), editor.draft),
        )
    }

    fun saveStopDraft() {
        val editor = _uiState.value.stopEditor ?: return
        if (editor.isSaving || editor.isReloading || editor.conflict != null || _uiState.value.isMutatingTrip) return
        val validationErrors = validateStopDraft(editor.draft)
        if (validationErrors.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    stopEditor = editor.copy(
                        fieldErrors = validationErrors,
                        errorMessage = "Please fix the highlighted fields.",
                    ),
                )
            }
            return
        }

        val sessionKey = _uiState.value.activeSession?.namespaceKey
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    stopEditor = editor.copy(
                        isSaving = true,
                        fieldErrors = emptyMap(),
                        errorMessage = null,
                    ),
                )
            }

            val draft = editor.draft
            val targetDayStops = _uiState.value.selectedTripSnapshot
                ?.days
                ?.firstOrNull { it.date == draft.dayDate.trim() }
                ?.stops
                ?.filterNot { draft.isEditing && it.id == draft.stopId }
                .orEmpty()
            val startMoment = draft.buildStartMoment()
            val result = if (draft.isEditing) {
                val orig = draft.original
                val timeOrDayChanged = orig == null || orig.dayDate != draft.dayDate.trim() || orig.start != startMoment
                val positionPatch = if (startMoment != null && timeOrDayChanged) {
                    PatchValue.Set(TripPlanningLogic.chronologicalInsertIndex(targetDayStops, startMoment))
                } else {
                    PatchValue.Unchanged
                }
                repository.updateStop(
                    tripId = draft.tripId,
                    stopId = draft.stopId!!,
                    payload = draft.toUpdatePayload(position = positionPatch),
                )
            } else {
                val targetPosition = startMoment?.let {
                    TripPlanningLogic.chronologicalInsertIndex(targetDayStops, it)
                }
                repository.createStop(
                    tripId = draft.tripId,
                    request = draft.toCreateRequest(position = targetPosition),
                )
            }

            when (result) {
                is ApiResult.Success -> {
                    if (sessionKey != _uiState.value.activeSession?.namespaceKey) return@launch
                    repository.savePlanningDraft(stopDraftKey(draft.tripId, editor.backupStopId), null)
                    _uiState.update {
                        it.copy(
                            stopEditor = null,
                            toastMessage = if (editor.draft.isEditing) "Stop updated." else "Stop added.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.stopEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                stopEditor = cur.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(
                                        message = err.userMessage,
                                        expectedRevision = err.expectedRevision,
                                        currentRevision = err.currentRevision,
                                    ),
                                ),
                            )
                            is ApiError.Validation -> state.copy(
                                stopEditor = cur.copy(
                                    isSaving = false,
                                    fieldErrors = err.fieldErrors,
                                    errorMessage = err.userMessage,
                                ),
                            )
                            else -> state.copy(
                                stopEditor = cur.copy(
                                    isSaving = false,
                                    errorMessage = err.userMessage,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun reloadStopConflict(keepUserDraft: Boolean) {
        val editor = _uiState.value.stopEditor ?: return
        val tripId = editor.draft.tripId
        viewModelScope.launch {
            _uiState.update {
                it.copy(stopEditor = editor.copy(isReloading = true, errorMessage = null))
            }
            when (val refreshed = repository.refreshTrip(tripId, forceFullFetch = true)) {
                is ApiResult.Success -> {
                    val latestSnapshot = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> _uiState.value.selectedTripSnapshot
                    }
                    _uiState.update { state ->
                        val cur = state.stopEditor ?: return@update state
                        if (latestSnapshot == null) {
                            state.copy(
                                stopEditor = cur.copy(
                                    isReloading = false,
                                    errorMessage = "Could not load the latest trip version.",
                                ),
                            )
                        } else {
                            val latestStop = cur.draft.stopId?.let { id ->
                                latestSnapshot.allStops.firstOrNull { it.id == id }
                            }
                            val latestLinks = latestSnapshot.bookings.filter { latestStop?.id in it.stopIds }.mapTo(mutableSetOf()) { it.id }
                            if (cur.draft.isEditing && latestStop == null && !keepUserDraft) {
                                repository.savePlanningDraft(stopDraftKey(tripId, cur.backupStopId), null)
                                state.copy(stopEditor = null)
                            } else if (cur.draft.isEditing && latestStop == null) {
                                state.copy(
                                    stopEditor = cur.copy(
                                        draft = cur.draft.copy(
                                            stopId = null,
                                            baseRevision = latestSnapshot.trip.revision,
                                            original = null,
                                            linkedBookingIds = cur.draft.linkedBookingIds.intersect(latestSnapshot.bookings.map { it.id }.toSet()),
                                        ),
                                        isReloading = false,
                                        conflict = null,
                                        errorMessage = "This stop was deleted on another device. Saving will add your draft as a new stop.",
                                    ),
                                )
                            } else {
                                val nextDraft = when {
                                    keepUserDraft -> cur.draft.copy(baseRevision = latestSnapshot.trip.revision)
                                    latestStop != null -> StopDraft.fromStop(latestStop, latestSnapshot.trip.revision, latestLinks)
                                    else -> StopDraft.forNew(tripId, latestSnapshot.trip.revision, cur.draft.dayDate, latestSnapshot.trip.homeTimeZone)
                                }
                                val additions = nextDraft.linkedBookingIds - nextDraft.originalLinkedBookingIds
                                val removals = nextDraft.originalLinkedBookingIds - nextDraft.linkedBookingIds
                                val rebasedDraft = if (keepUserDraft && latestStop != null) nextDraft.copy(
                                    linkedBookingIds = (latestLinks + additions) - removals,
                                    originalLinkedBookingIds = latestLinks,
                                ) else nextDraft
                                state.copy(
                                    stopEditor = cur.copy(
                                        draft = rebasedDraft,
                                        latestStop = latestStop.takeIf { keepUserDraft },
                                        isReloading = false,
                                        conflict = null,
                                        errorMessage = null,
                                    ),
                                    toastMessage = if (keepUserDraft) {
                                        "Reloaded latest version. Your draft is ready to save."
                                    } else {
                                        "Loaded latest saved copy."
                                    },
                                )
                            }
                        }
                    }
                    if (keepUserDraft) {
                        persistStopDraft()
                    } else {
                        repository.savePlanningDraft(stopDraftKey(tripId, editor.backupStopId), null)
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.stopEditor ?: return@update state
                        state.copy(
                            stopEditor = cur.copy(
                                isReloading = false,
                                errorMessage = refreshed.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun deleteStop(stop: ItineraryStop) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (
                val result = repository.deleteStop(
                    tripId = snapshot.trip.id,
                    stopId = stop.id,
                    expectedRevision = snapshot.trip.revision,
                )
            ) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            toastMessage = "Removed \"${stop.title}\".",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            tripDetailError = result.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    fun reorderStopWithinDay(dayDate: String, stopId: String, moveUp: Boolean) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val dayStops = snapshot.days.firstOrNull { it.date == dayDate }?.stops ?: return
        val index = dayStops.indexOfFirst { it.id == stopId }
        if (index < 0) return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in dayStops.indices) return

        val reordered = dayStops.map { it.id }.toMutableList()
        val moved = reordered.removeAt(index)
        reordered.add(targetIndex, moved)

        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            val result = repository.reorderDayStops(
                tripId = snapshot.trip.id,
                request = ReorderDayStopsRequestDto(
                    expectedRevision = snapshot.trip.revision,
                    dayDate = dayDate,
                    stopIds = reordered,
                ),
            )
            when (result) {
                is ApiResult.Success -> {
                    _uiState.update { it.copy(isMutatingTrip = false) }
                }
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            tripDetailError = result.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    fun openMoveStopDialog(stop: ItineraryStop) {
        _uiState.update {
            it.copy(
                moveStopDialog = MoveStopDialogState(
                    stop = stop,
                    targetDayDate = stop.dayDate,
                    targetPosition = null,
                ),
            )
        }
    }

    fun updateMoveStopTarget(
        dayDate: String,
        position: Int?,
        clearTimes: Boolean? = null,
        bookingReviewed: Boolean? = null,
    ) {
        _uiState.update { state ->
            val dialog = state.moveStopDialog ?: return@update state
            state.copy(
                moveStopDialog = dialog.copy(
                    targetDayDate = dayDate,
                    targetPosition = position,
                    clearTimes = clearTimes ?: dialog.clearTimes,
                    bookingReviewed = bookingReviewed ?: (dayDate == dialog.targetDayDate && dialog.bookingReviewed),
                    errorMessage = null,
                ),
            )
        }
    }

    fun closeMoveStopDialog() {
        _uiState.update { it.copy(moveStopDialog = null) }
    }

    fun confirmMoveStop() {
        if (_uiState.value.isMutatingTrip) return
        val dialog = _uiState.value.moveStopDialog ?: return
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val targetDate = dialog.targetDayDate.trim()
        if (!DateTimeFormatting.isValidIsoDate(targetDate)) {
            _uiState.update {
                it.copy(
                    moveStopDialog = dialog.copy(
                        errorMessage = "Choose a valid date.",
                    ),
                )
            }
            return
        }
        val linkedBookings = TripPlanningLogic.bookingsForStop(snapshot, dialog.stop.id)
        val preview = TripPlanningLogic.previewMoveStop(dialog.stop, targetDate, dialog.clearTimes, linkedBookings)
        if (preview.elapsedTimeError != null) {
            _uiState.update {
                it.copy(moveStopDialog = dialog.copy(errorMessage = preview.elapsedTimeError))
            }
            return
        }
        if (preview.requiresBookingReview && targetDate != dialog.stop.dayDate && !dialog.bookingReviewed) {
            _uiState.update {
                it.copy(
                    moveStopDialog = dialog.copy(
                        errorMessage = "Confirm that moving this itinerary item does not change your reservation.",
                    ),
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(moveStopDialog = dialog.copy(isMoving = true, errorMessage = null, conflict = null))
            }
            val result = repository.moveStop(
                tripId = snapshot.trip.id,
                stopId = dialog.stop.id,
                request = MoveStopRequestDto(
                    expectedRevision = snapshot.trip.revision,
                    targetDayDate = targetDate,
                    targetPosition = dialog.targetPosition,
                    clearTimes = dialog.clearTimes,
                ),
            )
            when (result) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            moveStopDialog = null,
                            toastMessage = "Moved stop to ${DateTimeFormatting.formatDayHeader(targetDate)}.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.moveStopDialog ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                moveStopDialog = cur.copy(
                                    isMoving = false,
                                    conflict = ConflictNotice(
                                        message = err.userMessage,
                                        expectedRevision = err.expectedRevision,
                                        currentRevision = err.currentRevision,
                                    ),
                                ),
                            )
                            else -> state.copy(
                                moveStopDialog = cur.copy(
                                    isMoving = false,
                                    errorMessage = err.userMessage,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    // --- Day Metadata (Title & Notes) ---

    fun openDayEditor(day: ItineraryDay) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        _uiState.update {
            it.copy(dayEditor = DayEditorUiState.fromDay(snapshot.trip.id, day, snapshot.trip.revision))
        }
    }

    fun updateDayEditor(transform: (DayEditorUiState) -> DayEditorUiState) {
        _uiState.update { state ->
            val cur = state.dayEditor ?: return@update state
            state.copy(dayEditor = transform(cur).copy(errorMessage = null))
        }
    }

    fun closeDayEditor() {
        _uiState.update { it.copy(dayEditor = null) }
    }

    fun saveDayDetails() {
        val editor = _uiState.value.dayEditor ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(dayEditor = editor.copy(isSaving = true, errorMessage = null, conflict = null))
            }
            when (val result = repository.updateDay(editor.tripId, editor.date, editor.toRequest())) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            dayEditor = null,
                            toastMessage = "Day details saved.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.dayEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                dayEditor = cur.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(err.userMessage, err.expectedRevision, err.currentRevision),
                                ),
                            )
                            else -> state.copy(
                                dayEditor = cur.copy(isSaving = false, errorMessage = err.userMessage),
                            )
                        }
                    }
                }
            }
        }
    }

    fun reloadDayConflict(keepDraft: Boolean) {
        val editor = _uiState.value.dayEditor ?: return
        viewModelScope.launch {
            when (val refreshed = repository.refreshTrip(editor.tripId)) {
                is ApiResult.Success -> {
                    val snap = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> _uiState.value.selectedTripSnapshot
                    } ?: return@launch
                    val latestDay = snap.days.firstOrNull { it.date == editor.date }
                        ?: ItineraryDay(editor.date, emptyList())
                    _uiState.update { state ->
                        val cur = state.dayEditor ?: return@update state
                        state.copy(
                            dayEditor = if (keepDraft) {
                                cur.copy(baseRevision = snap.trip.revision, conflict = null, errorMessage = null)
                            } else {
                                DayEditorUiState.fromDay(editor.tripId, latestDay, snap.trip.revision)
                            },
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.dayEditor ?: return@update state
                        state.copy(dayEditor = cur.copy(errorMessage = refreshed.error.userMessage))
                    }
                }
            }
        }
    }

    // --- Saved Place Collections ---

    fun openCollectionEditor(collection: PlaceCollection? = null, initialPlaceIds: Set<String> = emptySet()) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val editor = if (collection != null) {
            CollectionEditorUiState.fromCollection(snapshot.trip.id, collection, snapshot.trip.revision)
        } else {
            CollectionEditorUiState(
                tripId = snapshot.trip.id,
                baseRevision = snapshot.trip.revision,
                placeIds = initialPlaceIds,
            )
        }
        _uiState.update { it.copy(collectionEditor = editor) }
    }

    fun updateCollectionEditor(transform: (CollectionEditorUiState) -> CollectionEditorUiState) {
        _uiState.update { state ->
            val cur = state.collectionEditor ?: return@update state
            state.copy(collectionEditor = transform(cur).copy(errorMessage = null))
        }
    }

    fun closeCollectionEditor() {
        _uiState.update { it.copy(collectionEditor = null) }
    }

    fun saveCollection() {
        val editor = _uiState.value.collectionEditor ?: return
        if (editor.name.trim().isEmpty()) {
            _uiState.update {
                it.copy(collectionEditor = editor.copy(errorMessage = "Enter a collection name."))
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(collectionEditor = editor.copy(isSaving = true, errorMessage = null, conflict = null))
            }
            val result = if (editor.isEditing) {
                repository.updateCollection(editor.tripId, editor.collectionId!!, editor.toRequest())
            } else {
                repository.createCollection(editor.tripId, editor.toRequest())
            }
            when (result) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            collectionEditor = null,
                            toastMessage = if (editor.isEditing) "Collection updated." else "Collection created.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.collectionEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                collectionEditor = cur.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(err.userMessage, err.expectedRevision, err.currentRevision),
                                ),
                            )
                            else -> state.copy(
                                collectionEditor = cur.copy(isSaving = false, errorMessage = err.userMessage),
                            )
                        }
                    }
                }
            }
        }
    }

    fun reloadCollectionConflict() {
        val editor = _uiState.value.collectionEditor ?: return
        viewModelScope.launch {
            when (val refreshed = repository.refreshTrip(editor.tripId)) {
                is ApiResult.Success -> {
                    val snap = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> _uiState.value.selectedTripSnapshot
                    } ?: return@launch
                    _uiState.update { state ->
                        val cur = state.collectionEditor ?: return@update state
                        state.copy(
                            collectionEditor = cur.copy(
                                baseRevision = snap.trip.revision,
                                conflict = null,
                                errorMessage = null,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> _uiState.update { state ->
                    state.copy(collectionEditor = state.collectionEditor?.copy(errorMessage = refreshed.error.userMessage))
                }
            }
        }
    }

    fun reloadBookingConflict() {
        val editor = _uiState.value.bookingEditor ?: return
        viewModelScope.launch {
            when (val refreshed = repository.refreshTrip(editor.tripId)) {
                is ApiResult.Success -> {
                    val snap = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> _uiState.value.selectedTripSnapshot
                    } ?: return@launch
                    _uiState.update { state ->
                        val cur = state.bookingEditor ?: return@update state
                        state.copy(
                            bookingEditor = cur.copy(
                                baseRevision = snap.trip.revision,
                                conflict = null,
                                errorMessage = null,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> _uiState.update { state ->
                    state.copy(bookingEditor = state.bookingEditor?.copy(errorMessage = refreshed.error.userMessage))
                }
            }
        }
    }

    fun reloadTicketConflict() {
        val editor = _uiState.value.ticketEditor ?: return
        viewModelScope.launch {
            when (val refreshed = repository.refreshTrip(editor.tripId)) {
                is ApiResult.Success -> {
                    val snap = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> _uiState.value.selectedTripSnapshot
                    } ?: return@launch
                    _uiState.update { state ->
                        val cur = state.ticketEditor ?: return@update state
                        state.copy(
                            ticketEditor = cur.copy(
                                baseRevision = snap.trip.revision,
                                conflict = null,
                                errorMessage = null,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> _uiState.update { state ->
                    state.copy(ticketEditor = state.ticketEditor?.copy(errorMessage = refreshed.error.userMessage))
                }
            }
        }
    }

    fun deleteCollection(collection: PlaceCollection) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (val res = repository.deleteCollection(snapshot.trip.id, collection.id, snapshot.trip.revision)) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            toastMessage = "Removed collection \"${collection.name}\". Saved places were kept.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage) }
                }
            }
        }
    }

    fun setPlaceCollections(placeId: String, desiredCollectionIds: Set<String>) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            var currentSnapshot = snapshot
            for (collection in snapshot.collections) {
                val latest = currentSnapshot.collections.firstOrNull { it.id == collection.id } ?: continue
                val currentlyMember = placeId in latest.placeIds
                val shouldBeMember = latest.id in desiredCollectionIds
                if (currentlyMember == shouldBeMember) continue
                val nextIds = if (shouldBeMember) {
                    (latest.placeIds + placeId).distinct()
                } else {
                    latest.placeIds.filterNot { it == placeId }
                }
                when (
                    val res = repository.updateCollection(
                        tripId = currentSnapshot.trip.id,
                        collectionId = latest.id,
                        request = WriteCollectionRequestDto(
                            expectedRevision = currentSnapshot.trip.revision,
                            name = latest.name,
                            placeIds = nextIds,
                        ),
                    )
                ) {
                    is ApiResult.Success -> currentSnapshot = res.data
                    is ApiResult.Failure -> {
                        _uiState.update {
                            it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage)
                        }
                        return@launch
                    }
                }
            }
            _uiState.update { it.copy(isMutatingTrip = false, toastMessage = "Collections updated.") }
        }
    }

    fun removePlaceFromCollection(collection: PlaceCollection, placeId: String) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val nextIds = collection.placeIds.filterNot { it == placeId }
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (
                val res = repository.updateCollection(
                    tripId = snapshot.trip.id,
                    collectionId = collection.id,
                    request = WriteCollectionRequestDto(
                        expectedRevision = snapshot.trip.revision,
                        name = collection.name,
                        placeIds = nextIds,
                    ),
                )
            ) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            toastMessage = "Removed from ${collection.name}. Place remains saved.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage) }
                }
            }
        }
    }

    // --- Trip Bookings CRUD ---

    fun openBookingEditor(
        booking: TripBooking? = null,
        prelinkedStopId: String? = null,
        defaultCategory: StopCategory = StopCategory.ACTIVITY,
    ) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val editor = if (booking != null) {
            BookingEditorUiState.fromBooking(snapshot.trip.id, booking, snapshot.trip.revision)
        } else {
            BookingEditorUiState(
                tripId = snapshot.trip.id,
                baseRevision = snapshot.trip.revision,
                category = BookingCategory.fromApi(defaultCategory.apiValue),
                stopIds = setOfNotNull(prelinkedStopId),
                startTimeZone = snapshot.trip.homeTimeZone.orEmpty(),
                endTimeZone = snapshot.trip.homeTimeZone.orEmpty(),
            )
        }
        _uiState.update { it.copy(bookingEditor = editor) }
    }

    fun updateBookingEditor(transform: (BookingEditorUiState) -> BookingEditorUiState) {
        _uiState.update { state ->
            val cur = state.bookingEditor ?: return@update state
            state.copy(bookingEditor = transform(cur).copy(errorMessage = null))
        }
    }

    fun closeBookingEditor() {
        _uiState.update { it.copy(bookingEditor = null) }
    }

    fun saveBooking() {
        val editor = _uiState.value.bookingEditor ?: return
        if (editor.title.trim().isEmpty()) {
            _uiState.update { it.copy(bookingEditor = editor.copy(errorMessage = "Enter a booking title.")) }
            return
        }
        val url = editor.url.trim()
        if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
            _uiState.update {
                it.copy(bookingEditor = editor.copy(errorMessage = "Booking link must start with http:// or https://."))
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(bookingEditor = editor.copy(isSaving = true, errorMessage = null, conflict = null))
            }
            val previousBookingIds = _uiState.value.selectedTripSnapshot?.bookings.orEmpty().mapTo(mutableSetOf()) { it.id }
            val result = if (editor.isEditing) {
                repository.updateBooking(editor.tripId, editor.bookingId!!, editor.toRequest())
            } else {
                repository.createBooking(editor.tripId, editor.toRequest())
            }
            when (result) {
                is ApiResult.Success -> {
                    val createdBookingId = if (!editor.isEditing) {
                        result.data.bookings.firstOrNull { it.id !in previousBookingIds }?.id
                    } else {
                        null
                    }
                    _uiState.update { state ->
                        val updatedStopEditor = state.stopEditor?.let { se ->
                            if (se.draft.tripId != editor.tripId) return@let se
                            val nextRevision = if (se.draft.baseRevision == editor.baseRevision) result.data.trip.revision else se.draft.baseRevision
                            if (createdBookingId != null) {
                                se.copy(
                                    draft = se.draft.copy(
                                        baseRevision = nextRevision,
                                        linkedBookingIds = se.draft.linkedBookingIds + createdBookingId,
                                    ),
                                )
                            } else {
                                se.copy(draft = se.draft.copy(baseRevision = nextRevision))
                            }
                        }
                        state.copy(
                            bookingEditor = null,
                            stopEditor = updatedStopEditor,
                            toastMessage = if (editor.isEditing) "Booking updated." else "Booking added.",
                        )
                    }
                    persistStopDraft()
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.bookingEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                bookingEditor = cur.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(err.userMessage, err.expectedRevision, err.currentRevision),
                                ),
                            )
                            else -> state.copy(
                                bookingEditor = cur.copy(isSaving = false, errorMessage = err.userMessage),
                            )
                        }
                    }
                }
            }
        }
    }

    fun deleteBooking(booking: TripBooking) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val hasTickets = _uiState.value.tripTickets.any { it.ticket.bookingId == booking.id }
        if (hasTickets) {
            _uiState.update {
                it.copy(tripDetailError = "Remove attached tickets from \"${booking.title}\" before deleting the booking.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (val res = repository.deleteBooking(snapshot.trip.id, booking.id, snapshot.trip.revision)) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(isMutatingTrip = false, toastMessage = "Deleted booking \"${booking.title}\".")
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage) }
                }
            }
        }
    }

    // --- Private Tickets (Permission-aware downloads, CRUD, offline viewer) ---

    fun refreshSelectedTripTickets(autoDownloadPermitted: Boolean = true, retryFailed: Boolean = false) {
        val tripId = _uiState.value.selectedTripId ?: return
        if (_uiState.value.activeSession == null || !_uiState.value.isOnline) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingTickets = true, ticketsError = null) }
            when (val result = repository.refreshTripTickets(tripId)) {
                is ApiResult.Success -> {
                    _uiState.update { it.copy(isLoadingTickets = false, ticketsError = null) }
                    if (autoDownloadPermitted) {
                        ensurePermittedTicketsDownloaded(tripId, includeFailed = retryFailed)
                    }
                }
                is ApiResult.Failure -> {
                    val revoked = result.error is ApiError.NotFound || result.error is ApiError.Forbidden
                    _uiState.update {
                        it.copy(
                            isLoadingTickets = false,
                            ticketsError = if (revoked) null else result.error.userMessage,
                            ticketDownloadErrors = if (revoked) emptyMap() else it.ticketDownloadErrors,
                        )
                    }
                }
            }
        }
    }

    fun retryPendingAndFailedTickets(tripId: String? = _uiState.value.selectedTripId) {
        val id = tripId ?: return
        if (!_uiState.value.isOnline) {
            showNotice("Connect to the internet to retry pass downloads.")
            return
        }
        _uiState.update { it.copy(ticketDownloadErrors = emptyMap(), ticketsError = null) }
        refreshSelectedTripTickets(autoDownloadPermitted = true, retryFailed = true)
    }

    fun refreshTripMembersCache() {
        val tripId = _uiState.value.selectedTripId ?: return
        if (_uiState.value.activeSession == null || !_uiState.value.isOnline) return
        viewModelScope.launch {
            repository.listTripMembers(tripId)
        }
    }

    fun ensurePermittedTicketsDownloaded(
        tripId: String? = _uiState.value.selectedTripId,
        includeFailed: Boolean = false,
    ) {
        val id = tripId ?: return
        if (!_uiState.value.isOnline) return
        viewModelScope.launch {
            val latestTickets = repository.observeTripTickets(id).first()
            val pending = latestTickets.filter { state ->
                state.ticket.hasFile &&
                    (state.offlineStatus == TicketOfflineStatus.NOT_DOWNLOADED ||
                        state.offlineStatus == TicketOfflineStatus.OUTDATED ||
                        (includeFailed && state.offlineStatus == TicketOfflineStatus.ERROR)) &&
                    state.ticket.id !in _uiState.value.downloadingTicketIds
            }
            pending.forEach { item ->
                downloadTicketFile(id, item.ticket.id, silent = true)
            }
        }
    }

    fun downloadTicketFile(tripId: String, ticketId: String, silent: Boolean = false) {
        if (!_uiState.value.isOnline) {
            if (!silent) showNotice("Connect to the internet to download this ticket.")
            return
        }
        if (ticketId in _uiState.value.downloadingTicketIds) return
        viewModelScope.launch {
            _uiState.update { state ->
                val nextDownloading = state.downloadingTicketIds + ticketId
                val nextErrors = state.ticketDownloadErrors - ticketId
                state.copy(
                    downloadingTicketIds = nextDownloading,
                    ticketDownloadErrors = nextErrors,
                    tripTickets = state.tripTickets.map {
                        if (it.ticket.id == ticketId) it.copy(offlineStatus = TicketOfflineStatus.DOWNLOADING, errorMessage = null) else it
                    },
                )
            }
            when (val res = repository.downloadTicketFile(tripId, ticketId)) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            downloadingTicketIds = state.downloadingTicketIds - ticketId,
                            ticketDownloadErrors = state.ticketDownloadErrors - ticketId,
                            tripTickets = state.tripTickets.map {
                                if (it.ticket.id == ticketId) it.copy(
                                    offlineStatus = TicketOfflineStatus.AVAILABLE_OFFLINE,
                                    localFilePath = res.data.absolutePath,
                                    errorMessage = null,
                                ) else it
                            },
                            toastMessage = if (silent) state.toastMessage else "Ticket saved for offline viewing.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val nextErrors = state.ticketDownloadErrors + (ticketId to res.error.userMessage)
                        state.copy(
                            downloadingTicketIds = state.downloadingTicketIds - ticketId,
                            ticketDownloadErrors = nextErrors,
                            tripTickets = state.tripTickets.map {
                                if (it.ticket.id == ticketId) {
                                    it.copy(offlineStatus = TicketOfflineStatus.ERROR, errorMessage = res.error.userMessage)
                                } else {
                                    it
                                }
                            },
                            toastMessage = if (silent) state.toastMessage else res.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    fun removeLocalTicketFile(tripId: String, ticketId: String) {
        viewModelScope.launch {
            repository.removeLocalTicketFile(tripId, ticketId)
            showNotice("Removed local offline copy.")
        }
    }

    fun removeAllLocalTicketFilesForTrip(tripId: String) {
        viewModelScope.launch {
            repository.removeAllLocalTicketFiles(tripId)
            showNotice("Removed downloaded pass files. Trip data was kept.")
        }
    }

    fun openTicketViewer(ticket: Ticket, booking: TripBooking) {
        val tripId = _uiState.value.selectedTripId ?: return
        val membersById = _uiState.value.tripMembersCache.associateBy { it.user.id }
        val currentUser = _uiState.value.activeSession
        val holderNames = ticket.holderIds.map { id ->
            membersById[id]?.user?.displayName
                ?: if (currentUser != null && id == currentUser.userId) {
                    currentUser.displayName.ifBlank { currentUser.username }
                } else {
                    "Traveler"
                }
        }
        viewModelScope.launch {
            val verifiedFile = repository.verifyLocalTicketFile(tripId, ticket.id)
            if (verifiedFile != null) {
                _uiState.update {
                    it.copy(
                        ticketViewer = TicketViewerState(
                            ticket = ticket,
                            bookingTitle = booking.title,
                            referenceCode = booking.referenceCode,
                            holderNames = holderNames,
                            localFilePath = verifiedFile.absolutePath,
                        ),
                    )
                }
            } else if (_uiState.value.isOnline && ticket.hasFile) {
                // Download and verify on demand, then open.
                when (val downloaded = repository.downloadTicketFile(tripId, ticket.id)) {
                    is ApiResult.Success -> {
                        _uiState.update {
                            it.copy(
                                ticketViewer = TicketViewerState(
                                    ticket = ticket,
                                    bookingTitle = booking.title,
                                    referenceCode = booking.referenceCode,
                                    holderNames = holderNames,
                                    localFilePath = downloaded.data.absolutePath,
                                ),
                            )
                        }
                    }
                    is ApiResult.Failure -> showNotice(downloaded.error.userMessage)
                }
            } else {
                showNotice("Ticket is not downloaded for offline viewing yet.")
            }
        }
    }

    fun closeTicketViewer() {
        _uiState.update { it.copy(ticketViewer = null) }
    }

    fun openTicketEditor(
        booking: TripBooking? = null,
        existingTicket: Ticket? = null,
        prelinkedStopId: String? = null,
    ) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val currentUserId = _uiState.value.activeSession?.userId.orEmpty()
        val parentBooking = booking
            ?: existingTicket?.let { ticket -> snapshot.bookings.firstOrNull { it.id == ticket.bookingId } }
        val existingStops = parentBooking?.stopIds?.toSet().orEmpty()
        val editor = if (existingTicket != null) {
            TicketEditorUiState.fromTicket(
                tripId = snapshot.trip.id,
                ticket = existingTicket,
                revision = snapshot.trip.revision,
                bookingStopIds = existingStops,
            )
        } else {
            val defaultUsers = if (currentUserId.isNotBlank()) setOf(currentUserId) else emptySet()
            TicketEditorUiState(
                tripId = snapshot.trip.id,
                bookingId = booking?.id,
                baseRevision = snapshot.trip.revision,
                bookingTitle = booking?.title.orEmpty(),
                bookingCategory = booking?.category ?: BookingCategory.ACTIVITY,
                bookingStopIds = existingStops + setOfNotNull(prelinkedStopId),
                stopId = prelinkedStopId,
                holderIds = defaultUsers,
                recipientIds = defaultUsers,
            )
        }
        _uiState.update { it.copy(ticketEditor = editor) }
        if (_uiState.value.tripMembersCache.isEmpty() && _uiState.value.isOnline) {
            refreshTripMembersCache()
        }
    }

    fun updateTicketEditor(transform: (TicketEditorUiState) -> TicketEditorUiState) {
        _uiState.update { state ->
            val cur = state.ticketEditor ?: return@update state
            state.copy(ticketEditor = transform(cur.copy(errorMessage = null)))
        }
    }

    fun closeTicketEditor() {
        _uiState.update { it.copy(ticketEditor = null) }
    }

    fun saveTicket() {
        val editor = _uiState.value.ticketEditor ?: return
        if (editor.createsBooking && editor.bookingTitle.trim().isEmpty()) {
            _uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Enter a title for this booking and ticket.")) }
            return
        }
        val effectiveLabel = editor.label.trim().ifEmpty { editor.bookingTitle.trim() }
        if (effectiveLabel.isEmpty()) {
            _uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Enter a ticket label.")) }
            return
        }
        val url = editor.url.trim()
        if (editor.useIssuerLink) {
            if (!editor.isEditing && url.isEmpty()) {
                _uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Enter an issuer link starting with https://.")) }
                return
            }
            if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
                _uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Issuer link must start with http:// or https://.")) }
                return
            }
        } else if (!editor.isEditing && editor.selectedFileBytes == null) {
            _uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Choose a PDF, JPEG, or PNG ticket file, or switch to issuer link.")) }
            return
        }

        val zone = ZoneId.systemDefault()
        fun parseValidity(text: String): java.time.Instant? {
            if (text.isBlank()) return null
            val local = LocalDateTime.parse(text.trim().replace(' ', 'T'))
            val offset = zone.rules.getValidOffsets(local).firstOrNull()
                ?: throw java.time.DateTimeException("Invalid local time")
            return local.toInstant(offset)
        }
        val validity = runCatching { parseValidity(editor.validFrom) to parseValidity(editor.validUntil) }.getOrNull()
        if (validity == null || (validity.first != null && validity.second != null && validity.first!! >= validity.second!!)) {
            _uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Use valid local dates and times, with the end later than the start.")) }
            return
        }

        val normalizedEditor = editor.copy(label = effectiveLabel)
        val request = normalizedEditor.toRequest(validity.first?.toString(), validity.second?.toString())
        viewModelScope.launch {
            _uiState.update {
                it.copy(ticketEditor = normalizedEditor.copy(isSaving = true, errorMessage = null, conflict = null))
            }
            val result = if (normalizedEditor.isEditing) {
                repository.updateTicket(normalizedEditor.tripId, requireNotNull(normalizedEditor.ticketId), request)
            } else {
                repository.createTicket(normalizedEditor.tripId, normalizedEditor.bookingId, request)
            }
            when (result) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            ticketEditor = null,
                            toastMessage = if (normalizedEditor.isEditing) "Ticket updated." else "Ticket saved.",
                        )
                    }
                    ensurePermittedTicketsDownloaded(normalizedEditor.tripId)
                }
                is ApiResult.Failure -> handleTicketEditorError(result.error)
            }
        }
    }

    private fun handleTicketEditorError(err: ApiError) {
        _uiState.update { state ->
            val cur = state.ticketEditor ?: return@update state
            when (err) {
                is ApiError.StaleRevision -> state.copy(
                    ticketEditor = cur.copy(
                        isSaving = false,
                        conflict = ConflictNotice(err.userMessage, err.expectedRevision, err.currentRevision),
                    ),
                )
                else -> state.copy(
                    ticketEditor = cur.copy(isSaving = false, errorMessage = err.userMessage),
                )
            }
        }
    }

    fun archiveUnavailableTickets(bookingId: String) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        viewModelScope.launch {
            when (val result = repository.archiveUnavailableTickets(snapshot.trip.id, bookingId, snapshot.trip.revision)) {
                is ApiResult.Success -> showNotice("Unavailable uploads deleted.")
                is ApiResult.Failure -> showNotice(result.error.userMessage)
            }
        }
    }

    fun deleteTicket(ticket: Ticket) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (val res = repository.deleteTicket(snapshot.trip.id, ticket.id, snapshot.trip.revision)) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(isMutatingTrip = false, toastMessage = "Removed ticket \"${ticket.label}\".")
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage) }
                }
            }
        }
    }

    // --- Automatic Day Routing (shared by Itinerary rows & Map view) ---

    fun ensureDayRoutes(dayDate: String) = ensureDayRoutes(listOf(dayDate))

    fun ensureDayRoutes(dates: List<String>) {
        cancelDayRoutes()
        requestedRouteDates = dates.distinct()
        val state = _uiState.value
        val snapshot = state.selectedTripSnapshot ?: return
        val tripId = snapshot.trip.id
        val routingAvailable = state.autoRoutingEnabled && state.mapsConfig?.capabilities?.routing == true
        val canFetchOnline = state.isOnline && routingAvailable
        val savedLegCache = DayRoutingEngine.extractSavedRouteLegCache(snapshot.savedRoutes)

        val work = requestedRouteDates.associateWith { date ->
            val plan = DayRoutingEngine.buildDayRoutePlan(
                dayDate = date,
                dayStops = snapshot.days.firstOrNull { it.date == date }?.stops.orEmpty(),
                arrivalsOnDay = TripPlanningLogic.buildDayExtras(snapshot, date).arrivals,
                allDays = snapshot.days,
                preferences = snapshot.travelLegPreferences,
                snapshot = snapshot,
            )
            val resolved = plan.connections.mapNotNull { spec ->
                val key = LegCacheKey.of(spec.mode, spec.fromPoint, spec.toPoint)
                (legRouteCache[key] ?: savedLegCache[key])?.let { spec.key to it.copy(key = spec.key) }
            }.toMap()
            val missing = if (canFetchOnline) plan.connections.filterNot { it.key in resolved } else emptyList()
            val loadingKeys = missing.mapTo(mutableSetOf()) { it.key }
            val (summariesByEndpoint, orderedSummaries) = DayRoutingEngine.buildLegSummaries(
                plan = plan,
                resolvedLegs = resolved,
                loadingKeys = loadingKeys,
                failedKeys = emptySet(),
                routingEnabled = canFetchOnline,
            )
            val initial = DayRouteState(
                dayDate = date,
                legsByKey = resolved,
                loadingKeys = loadingKeys,
                skippedKeys = plan.skippedKeys,
                manualTransitMinutesByKey = plan.manualTransitMinutesByKey,
                missingLocationKeys = plan.missingLocationKeys,
                modeByKey = plan.modeByKey,
                dayOrigin = plan.dayOrigin,
                routingEnabled = canFetchOnline,
                legSummariesByEndpoint = summariesByEndpoint,
                orderedLegSummaries = orderedSummaries,
                attribution = resolved.values.flatMap { it.attribution }.distinct(),
            )
            Triple(initial, plan, DayRoutingEngine.batchConnections(missing))
        }
        _uiState.update { it.copy(dayRouteStates = work.mapValues { (_, value) -> value.first }) }
        if (work.values.none { (_, _, batches) -> batches.isNotEmpty() }) return

        val generation = dayRouteGeneration
        dayRouteJob = viewModelScope.launch {
            delay(220)
            var remaining = 48
            var stopFetching = false
            fun current(): Boolean {
                val latest = _uiState.value.selectedTripSnapshot
                return dayRouteGeneration == generation && latest?.trip?.id == tripId &&
                    latest.trip.revision == snapshot.trip.revision && latest.travelLegPreferences == snapshot.travelLegPreferences
            }

            for ((date, item) in work) {
                val (initial, plan, batches) = item
                val legs = initial.legsByKey.toMutableMap()
                val failed = mutableSetOf<DayConnectionKey>()

                suspend fun resolve(batch: RouteBatch) {
                    if (!current() || remaining <= 0 || stopFetching) return
                    val fromCache = batch.connections.mapNotNull { spec ->
                        val key = LegCacheKey.of(spec.mode, spec.fromPoint, spec.toPoint)
                        legRouteCache[key]?.let { spec.key to it.copy(key = spec.key) }
                    }.toMap()
                    legs.putAll(fromCache)
                    val outstanding = batch.connections.filterNot { it.key in fromCache }
                    if (outstanding.size != batch.connections.size) {
                        for (part in DayRoutingEngine.batchConnections(outstanding)) resolve(part)
                        return
                    }
                    remaining--
                    val result = repository.calculateRoute(batch.toRouteRequest())
                    if (!current()) return
                    when (result) {
                        is ApiResult.Success -> {
                            val resolved = DayRoutingEngine.extractResolvedLegs(batch, result.data.route).associateBy { it.key }
                            for (spec in batch.connections) {
                                val leg = resolved[spec.key]
                                if (leg == null) {
                                    failed += spec.key
                                } else {
                                    legs[leg.key] = leg
                                    legRouteCache[LegCacheKey.of(spec.mode, spec.fromPoint, spec.toPoint)] = leg
                                    if (legRouteCache.size > 256) legRouteCache.remove(legRouteCache.keys.first())
                                }
                            }
                        }
                        is ApiResult.Failure -> {
                            val status = (result.error as? ApiError.ServerError)?.statusCode
                            if (status == 422 && batch.connections.size > 1) {
                                val middle = batch.connections.size / 2
                                for (half in listOf(batch.connections.take(middle), batch.connections.drop(middle))) {
                                    for (part in DayRoutingEngine.batchConnections(half)) resolve(part)
                                }
                            } else {
                                batch.connections.mapTo(failed) { it.key }
                                stopFetching = status != 422
                            }
                        }
                    }
                }

                for (batch in batches) resolve(batch)
                if (!current()) return@launch
                val finalLegs = legs.toMap()
                val (summariesByEndpoint, orderedSummaries) = DayRoutingEngine.buildLegSummaries(
                    plan = plan,
                    resolvedLegs = finalLegs,
                    loadingKeys = emptySet(),
                    failedKeys = failed,
                    routingEnabled = canFetchOnline,
                )
                val complete = initial.copy(
                    legsByKey = finalLegs,
                    loadingKeys = emptySet(),
                    failedKeys = failed,
                    legSummariesByEndpoint = summariesByEndpoint,
                    orderedLegSummaries = orderedSummaries,
                    attribution = finalLegs.values.flatMap { it.attribution }.distinct(),
                )
                _uiState.update { it.copy(dayRouteStates = it.dayRouteStates + (date to complete)) }
            }
        }
    }

    fun setTravelLegPreference(
        key: DayConnectionKey,
        mode: TravelLegMode,
        manualDurationMinutes: Int? = null,
    ) {
        val state = _uiState.value
        val snapshot = state.selectedTripSnapshot ?: return
        if (!snapshot.trip.role.canEdit || !state.isOnline || state.isMutatingTrip) return
        val (fromEndpoint, toEndpoint) = key.toEndpointPair()
        _uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
        viewModelScope.launch {
            val result = repository.upsertTravelLegPreference(
                tripId = snapshot.trip.id,
                request = WriteTravelLegPreferenceRequestDto(
                    expectedRevision = snapshot.trip.revision,
                    fromEndpoint = fromEndpoint,
                    toEndpoint = toEndpoint,
                    mode = mode.apiValue,
                    manualDurationMinutes = manualDurationMinutes,
                ),
            )
            _uiState.update { current ->
                if (current.activeSession?.namespaceKey != state.activeSession?.namespaceKey) return@update current
                if (current.selectedTripId != snapshot.trip.id) return@update current.copy(isMutatingTrip = false)
                when (result) {
                    is ApiResult.Success -> current.copy(
                        isMutatingTrip = false,
                        stopEditor = current.stopEditor?.let { editor ->
                            if (editor.draft.baseRevision == snapshot.trip.revision) {
                                editor.copy(draft = editor.draft.copy(baseRevision = result.data.trip.revision))
                            } else {
                                editor
                            }
                        },
                    )
                    is ApiResult.Failure -> current.copy(
                        isMutatingTrip = false,
                        tripDetailError = result.error.userMessage,
                        stopEditor = current.stopEditor?.copy(errorMessage = result.error.userMessage),
                        moveStopDialog = current.moveStopDialog?.copy(errorMessage = result.error.userMessage),
                    )
                }
            }
        }
    }

    internal suspend fun estimateScheduleLegs(
        plan: app.illuc.android.ui.maps.DayRoutePlan,
    ): Map<Pair<String, String>, app.illuc.android.util.TravelLegSummary> {
        val state = _uiState.value
        val snapshot = state.selectedTripSnapshot ?: return emptyMap()
        val enabled = state.isOnline && state.autoRoutingEnabled && state.mapsConfig?.capabilities?.routing == true
        val saved = DayRoutingEngine.extractSavedRouteLegCache(snapshot.savedRoutes)
        val resolved = mutableMapOf<DayConnectionKey, ResolvedConnectionLeg>()
        val failed = mutableSetOf<DayConnectionKey>()
        for (spec in plan.connections) {
            val cacheKey = LegCacheKey.of(spec.mode, spec.fromPoint, spec.toPoint)
            val leg = legRouteCache[cacheKey] ?: saved[cacheKey] ?: if (enabled) {
                val batch = RouteBatch(spec.mode, listOf(spec.fromPoint, spec.toPoint), listOf(spec))
                when (val result = repository.calculateRoute(batch.toRouteRequest())) {
                    is ApiResult.Success -> DayRoutingEngine.extractResolvedLegs(batch, result.data.route).singleOrNull()
                    is ApiResult.Failure -> null
                }
            } else {
                null
            }
            if (leg != null) resolved[spec.key] = leg.copy(key = spec.key)
            else if (enabled) failed += spec.key
        }
        return DayRoutingEngine.buildLegSummaries(plan, resolved, emptySet(), failed, enabled).first
    }

    fun keepScheduleConflict(issueId: String) {
        _uiState.update { it.copy(keptConflictIds = it.keptConflictIds + issueId) }
    }

    // --- Account, Sessions & Settings ---

    fun openSettings() {
        _uiState.update { it.copy(settings = it.settings.copy(isOpen = true)) }
        refreshSessions()
        refreshMapsConfig()
    }

    fun closeSettings() {
        _uiState.update { it.copy(settings = it.settings.copy(isOpen = false)) }
    }

    fun refreshSessions() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    settings = it.settings.copy(
                        isLoadingSessions = true,
                        sessionsError = null,
                    ),
                )
            }
            when (val result = repository.listSessions()) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            settings = it.settings.copy(
                                isLoadingSessions = false,
                                sessions = result.data,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            settings = it.settings.copy(
                                isLoadingSessions = false,
                                sessionsError = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun revokeSession(sessionId: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(settings = it.settings.copy(revokingSessionId = sessionId))
            }
            when (val result = repository.revokeSession(sessionId)) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            settings = it.settings.copy(
                                revokingSessionId = null,
                                sessions = it.settings.sessions.filterNot { s -> s.sessionId == sessionId },
                            ),
                            toastMessage = "Session revoked.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            settings = it.settings.copy(
                                revokingSessionId = null,
                                sessionsError = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun setMapAppearance(appearance: MapAppearance) = repository.setMapAppearance(appearance)

    fun setThemePreference(preference: ThemePreference) {
        repository.setThemePreference(preference)
    }

    fun setReduceTransparency(enabled: Boolean) {
        repository.setReduceTransparency(enabled)
    }

    fun signOut() {
        viewModelScope.launch {
            repository.signOut()
            _uiState.update { it.copy(toastMessage = "Signed out and cleared saved trips.") }
        }
    }

    // --- Trip Members & Sharing ---

    fun openTripMembersSheet() {
        val trip = _uiState.value.selectedTripSnapshot?.trip ?: return
        _uiState.update {
            it.copy(
                tripMembersSheet = TripMembersSheetUiState(
                    tripId = trip.id,
                    tripTitle = trip.title,
                    myRole = trip.role,
                    isLoading = true,
                ),
            )
        }
        refreshTripMembers()
    }

    fun closeTripMembersSheet() {
        _uiState.update { it.copy(tripMembersSheet = null) }
    }

    fun refreshTripMembers() {
        val sheet = _uiState.value.tripMembersSheet ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isLoading = true, errorMessage = null))
            }
            when (val result = repository.listTripMembers(sheet.tripId)) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                myRole = result.data.myRole,
                                members = result.data.members,
                                invitations = result.data.tripInvitations,
                                isLoading = false,
                                errorMessage = null,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> {
                    if (result.error is ApiError.NotFound) {
                        if (selectedTripIdFlow.value == sheet.tripId) {
                            selectedTripIdFlow.value = null
                        }
                        _uiState.update {
                            it.copy(
                                selectedTripId = if (it.selectedTripId == sheet.tripId) null else it.selectedTripId,
                                selectedTripSnapshot = if (it.selectedTripId == sheet.tripId) null else it.selectedTripSnapshot,
                                tripMapOpen = if (it.selectedTripId == sheet.tripId) false else it.tripMapOpen,
                                tripMembersSheet = null,
                                toastMessage = "This trip is no longer available.",
                            )
                        }
                    } else {
                        _uiState.update { state ->
                            val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                            state.copy(
                                tripMembersSheet = cur.copy(
                                    isLoading = false,
                                    errorMessage = result.error.userMessage,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun updateTripInviteRole(role: TripCollaboratorRole) {
        _uiState.update { state ->
            val cur = state.tripMembersSheet ?: return@update state
            state.copy(tripMembersSheet = cur.copy(inviteRole = role, createdInvitation = null))
        }
    }

    fun createTripInvitation() {
        val sheet = _uiState.value.tripMembersSheet ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.createTripInvitation(sheet.tripId, sheet.inviteRole)) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                createdInvitation = result.data,
                                invitations = listOf(result.data.invitation) + cur.invitations,
                                errorMessage = null,
                            ),
                            toastMessage = "Created invite link.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun revokeTripInvitation(invitationId: String) {
        val sheet = _uiState.value.tripMembersSheet ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.revokeTripInvitation(sheet.tripId, invitationId)) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        val nextCreated = cur.createdInvitation?.takeUnless { it.invitation.id == invitationId }
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                invitations = cur.invitations.filterNot { it.id == invitationId },
                                createdInvitation = nextCreated,
                                errorMessage = null,
                            ),
                            toastMessage = "Revoked invite link.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun updateTripMemberRole(userId: String, role: TripCollaboratorRole) {
        val sheet = _uiState.value.tripMembersSheet ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.updateTripMemberRole(sheet.tripId, userId, role)) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                members = cur.members.map { m ->
                                    if (m.user.id == userId) result.data else m
                                },
                                errorMessage = null,
                            ),
                            toastMessage = "Updated ${result.data.user.displayName} to ${result.data.role.label.lowercase()}.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun removeTripMember(userId: String, revokeInvitations: Boolean) {
        val sheet = _uiState.value.tripMembersSheet ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.removeTripMember(sheet.tripId, userId, revokeInvitations)) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                members = cur.members.filterNot { it.user.id == userId },
                                invitations = if (revokeInvitations) emptyList() else cur.invitations,
                                createdInvitation = if (revokeInvitations) null else cur.createdInvitation,
                                errorMessage = null,
                            ),
                            toastMessage = "Member removed from trip.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun transferTripOwnership(newOwnerUserId: String) {
        val sheet = _uiState.value.tripMembersSheet ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.transferTripOwnership(sheet.tripId, newOwnerUserId)) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                myRole = result.data.myRole,
                                members = result.data.members,
                                isSubmitting = false,
                                errorMessage = null,
                            ),
                            toastMessage = "Trip ownership transferred.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun leaveCurrentTrip() {
        val sheet = _uiState.value.tripMembersSheet ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.leaveTrip(sheet.tripId)) {
                is ApiResult.Success -> {
                    if (selectedTripIdFlow.value == sheet.tripId) {
                        selectedTripIdFlow.value = null
                    }
                    _uiState.update {
                        it.copy(
                            selectedTripId = if (it.selectedTripId == sheet.tripId) null else it.selectedTripId,
                            selectedTripSnapshot = if (it.selectedTripId == sheet.tripId) null else it.selectedTripSnapshot,
                            tripMapOpen = if (it.selectedTripId == sheet.tripId) false else it.tripMapOpen,
                            tripMembersSheet = null,
                            toastMessage = "Left \"${sheet.tripTitle}\".",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                errorMessage = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun validateTripDraft(draft: TripDraft): Map<String, String> {
        val errors = linkedMapOf<String, String>()
        if (draft.title.trim().isEmpty()) {
            errors["title"] = "Trip title is required."
        }
        val destination = draft.destination
        if (destination != null && (destination.name.isBlank() || destination.point() == null)) {
            errors["destination"] = "Choose a destination with valid coordinates."
        }
        val startStr = draft.startDate.trim()
        val endStr = draft.endDate.trim()
        val parsedStart = if (startStr.isNotEmpty()) {
            DateTimeFormatting.parseLocalDate(startStr) ?: run {
                errors["startDate"] = "Choose a valid start date."
                null
            }
        } else {
            null
        }
        val parsedEnd = if (endStr.isNotEmpty()) {
            DateTimeFormatting.parseLocalDate(endStr) ?: run {
                errors["endDate"] = "Choose a valid end date."
                null
            }
        } else {
            null
        }
        if (parsedStart != null && parsedEnd != null && parsedEnd.isBefore(parsedStart)) {
            errors["endDate"] = "End date cannot be before start date."
        }
        val tz = draft.homeTimeZone.trim()
        if (tz.isNotEmpty() && !DateTimeFormatting.isValidTimeZone(tz)) {
            errors["homeTimeZone"] = "Choose a valid time zone."
        }
        return errors
    }

    private fun validateStopDraft(draft: StopDraft): Map<String, String> {
        val errors = linkedMapOf<String, String>()
        if (draft.title.trim().isEmpty()) {
            errors["title"] = "Stop title is required."
        }
        if (!DateTimeFormatting.isValidIsoDate(draft.dayDate.trim())) {
            errors["dayDate"] = "Choose a valid day."
        }
        val durationRaw = draft.durationMinutes.trim()
        if (durationRaw.isNotEmpty()) {
            val parsedDuration = durationRaw.toIntOrNull()
            if (parsedDuration == null || parsedDuration !in 1..10_080) {
                errors["durationMinutes"] = "Enter duration between 1 and 10080 minutes."
            }
        }

        val startTimeStr = draft.startTime.trim()
        val endTimeStr = draft.endTime.trim()
        val startDateStr = draft.startDate.trim().ifEmpty { draft.dayDate.trim() }
        val endDateStr = draft.endDate.trim().ifEmpty { startDateStr }

        val parsedStartDate = DateTimeFormatting.parseLocalDate(startDateStr)
        val parsedStartTime = DateTimeFormatting.parseLocalTime(startTimeStr)
        val startTz = draft.startTimeZone.trim()

        if (startTimeStr.isNotEmpty()) {
            if (parsedStartTime == null) {
                errors["start.time"] = "Use 24-hour HH:mm format."
            }
            if (parsedStartDate == null) {
                errors["start.date"] = "Choose a valid start date."
            }
            if (startTz.isNotEmpty() && !DateTimeFormatting.isValidTimeZone(startTz)) {
                errors["start.timeZone"] = "Choose a valid time zone."
            }
        }

        val parsedEndDate = DateTimeFormatting.parseLocalDate(endDateStr)
        val parsedEndTime = DateTimeFormatting.parseLocalTime(endTimeStr)
        val endTz = draft.endTimeZone.trim()

        if (endTimeStr.isNotEmpty()) {
            if (parsedEndTime == null) {
                errors["end.time"] = "Use 24-hour HH:mm format."
            }
            if (parsedEndDate == null) {
                errors["end.date"] = "Choose a valid end date."
            }
            if (endTz.isNotEmpty() && !DateTimeFormatting.isValidTimeZone(endTz)) {
                errors["end.timeZone"] = "Choose a valid time zone."
            }
        }

        if (parsedStartDate != null && parsedStartTime != null && parsedEndDate != null && parsedEndTime != null) {
            val startZoneValid = startTz.isNotEmpty() && DateTimeFormatting.isValidTimeZone(startTz)
            val endZoneValid = endTz.isNotEmpty() && DateTimeFormatting.isValidTimeZone(endTz)
            if (startZoneValid && endZoneValid) {
                val startInstant = ZonedDateTime.of(parsedStartDate, parsedStartTime, ZoneId.of(startTz)).toInstant()
                val endInstant = ZonedDateTime.of(parsedEndDate, parsedEndTime, ZoneId.of(endTz)).toInstant()
                if (endInstant.isBefore(startInstant)) {
                    errors["end"] = "Arrival or end time cannot be earlier than start time."
                }
            } else if (startTz.isEmpty() && endTz.isEmpty()) {
                val startLdt = LocalDateTime.of(parsedStartDate, parsedStartTime)
                val endLdt = LocalDateTime.of(parsedEndDate, parsedEndTime)
                if (endLdt.isBefore(startLdt)) {
                    errors["end"] = "Arrival or end time cannot be earlier than start time."
                }
            }
        }

        validateCoordinatePair(
            latRaw = draft.locationLatitude.trim(),
            lngRaw = draft.locationLongitude.trim(),
            hasName = draft.locationName.trim().isNotEmpty(),
            prefix = "location",
            errors = errors,
        )
        validateCoordinatePair(
            latRaw = draft.arrivalLocationLatitude.trim(),
            lngRaw = draft.arrivalLocationLongitude.trim(),
            hasName = draft.arrivalLocationName.trim().isNotEmpty(),
            prefix = "arrivalLocation",
            errors = errors,
        )

        draft.bookings.forEachIndexed { index, b ->
            val anyFilled = b.provider.isNotBlank() || b.url.isNotBlank() || b.notes.isNotBlank() || b.referenceCode.isNotBlank()
            if (anyFilled && b.referenceCode.trim().isEmpty()) {
                errors["bookings[$index].referenceCode"] = "Reference code is required."
            }
            val url = b.url.trim()
            if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
                errors["bookings[$index].url"] = "URL must start with http:// or https://."
            }
        }

        return errors
    }

    private fun validateCoordinatePair(
        latRaw: String,
        lngRaw: String,
        hasName: Boolean,
        prefix: String,
        errors: MutableMap<String, String>,
    ) {
        if ((latRaw.isNotEmpty() || lngRaw.isNotEmpty()) && !hasName) {
            errors["$prefix.name"] = "Add a place name to save coordinates."
        }
        if (latRaw.isNotEmpty()) {
            val lat = latRaw.toDoubleOrNull()
            if (lat == null || lat < -90.0 || lat > 90.0) {
                errors["$prefix.latitude"] = "Latitude must be between -90 and 90."
            }
        }
        if (lngRaw.isNotEmpty()) {
            val lng = lngRaw.toDoubleOrNull()
            if (lng == null || lng < -180.0 || lng > 180.0) {
                errors["$prefix.longitude"] = "Longitude must be between -180 and 180."
            }
        }
    }

    companion object {
        fun defaultAndroidDeviceName(): String {
            val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
            val model = Build.MODEL?.trim().orEmpty()
            val combined = when {
                model.isBlank() -> "Android"
                manufacturer.isBlank() || model.startsWith(manufacturer, ignoreCase = true) -> model
                else -> "$manufacturer $model"
            }
            return combined.take(120)
        }

        fun factory(
            repository: IllucRepository,
            networkMonitor: NetworkStatusMonitor,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                IllucViewModel(repository = repository, networkMonitor = networkMonitor) as T
        }
    }
}
