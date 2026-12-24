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
import app.illuc.android.data.api.MoveStopRequestDto
import app.illuc.android.data.api.ReorderDayStopsRequestDto
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.UserSummary
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.data.repository.SignInResult
import app.illuc.android.ui.maps.point
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.NetworkStatusMonitor
import app.illuc.android.util.TimeZoneCatalog
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class IllucViewModel(
    private val repository: IllucRepository,
    private val networkMonitor: NetworkStatusMonitor,
    defaultDeviceName: String = defaultAndroidDeviceName(),
) : ViewModel() {

    private var mapsConfigRefresh: Job? = null
    private val selectedTripIdFlow = MutableStateFlow<String?>(null)

    private val _uiState = MutableStateFlow(
        IllucUiState(
            activeSession = repository.activeSession.value,
            themePreference = repository.themePreference.value,
            reduceTransparency = repository.reduceTransparency.value,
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
                        selectedTripIdFlow.value = null
                        state.copy(
                            activeSession = session,
                            trips = emptyList(),
                            selectedTripId = null,
                            selectedTripSnapshot = null,
                            selectedDayFilter = null,
                            tripMapOpen = false,
                            mapSelectedStopId = null,
                            mapsConfig = null,
                            mapsConfigError = null,
                            tripEditor = null,
                            stopEditor = null,
                            moveStopDialog = null,
                            accountSheet = AccountSheetUiState(),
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
            repository.reduceTransparency.collect { reduced ->
                _uiState.update { it.copy(reduceTransparency = reduced) }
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
                            selectedDayFilter = validFilter,
                        )
                    }
                }
        }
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
        selectedTripIdFlow.value = tripId
        _uiState.update {
            it.copy(
                selectedTripId = tripId,
                selectedTripSnapshot = it.selectedTripSnapshot?.takeIf { snapshot -> snapshot.trip.id == tripId },
                selectedDayFilter = null,
                // Plan is the first section of the trip workspace.
                tripMapOpen = tripId != null,
                mapSelectedStopId = null,
                tripDetailError = null,
                tripMembersSheet = null,
            )
        }
        if (tripId != null && _uiState.value.isOnline) {
            refreshSelectedTrip()
        }
    }

    fun openTripMap(stopId: String? = null) {
        if (_uiState.value.selectedTripSnapshot == null) return
        _uiState.update { it.copy(tripMapOpen = true, mapSelectedStopId = stopId) }
    }

    fun closeTripMap() {
        selectTrip(null)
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

    suspend fun mapPlaceDetail(sourceId: String) = repository.getPlaceDetail(sourceId)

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

    fun openStopFromMap(dayDate: String, location: PlaceLocation) {
        openNewStopEditor(dayDate)
        updateStopDraft {
            it.copy(
                title = location.name.take(200),
                locationName = location.name,
                locationAddress = location.address.orEmpty(),
                locationLatitude = location.latitude?.toString().orEmpty(),
                locationLongitude = location.longitude?.toString().orEmpty(),
                locationMetadata = location.metadata,
            )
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
                    if (result.error is ApiError.NotFound) {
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

    // --- Trip CRUD + Conflict Drafts ---

    fun openNewTripEditor(defaultTimeZone: String = TimeZoneCatalog.defaultDeviceTimeZoneId()) {
        _uiState.update {
            it.copy(tripEditor = TripEditorUiState(draft = TripDraft(homeTimeZone = defaultTimeZone)))
        }
    }

    fun openEditTripEditor(trip: Trip) {
        _uiState.update {
            it.copy(tripEditor = TripEditorUiState(draft = TripDraft.fromTrip(trip)))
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
    }

    fun saveTripDraft() {
        val editor = _uiState.value.tripEditor ?: return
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
            when (val refreshed = repository.refreshTrip(tripId)) {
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
                                cur.draft.copy(
                                    baseRevision = latestTrip.revision,
                                    original = latestTrip,
                                    destination = if (cur.draft.destination == cur.draft.original?.destination) {
                                        latestTrip.destination
                                    } else {
                                        cur.draft.destination
                                    },
                                )
                            } else {
                                TripDraft.fromTrip(latestTrip)
                            }
                            state.copy(
                                tripEditor = cur.copy(
                                    draft = updatedDraft,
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

    fun openNewStopEditor(dayDate: String? = null) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        val resolvedDate = dayDate ?: DateTimeFormatting.defaultStopDayDate(
            snapshot,
            _uiState.value.selectedDayFilter,
        )
        _uiState.update {
            it.copy(
                stopEditor = StopEditorUiState(
                    draft = StopDraft.forNew(
                        tripId = snapshot.trip.id,
                        revision = snapshot.trip.revision,
                        dayDate = resolvedDate,
                        defaultTimeZone = snapshot.trip.homeTimeZone,
                    ),
                ),
            )
        }
    }

    fun openEditStopEditor(stop: ItineraryStop) {
        val snapshot = _uiState.value.selectedTripSnapshot ?: return
        _uiState.update {
            it.copy(
                stopEditor = StopEditorUiState(
                    draft = StopDraft.fromStop(stop, snapshot.trip.revision),
                ),
            )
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
    }

    fun saveStopDraft() {
        val editor = _uiState.value.stopEditor ?: return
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

            val result = if (editor.draft.isEditing) {
                repository.updateStop(
                    tripId = editor.draft.tripId,
                    stopId = editor.draft.stopId!!,
                    payload = editor.draft.toUpdatePayload(),
                )
            } else {
                repository.createStop(
                    tripId = editor.draft.tripId,
                    request = editor.draft.toCreateRequest(),
                )
            }

            when (result) {
                is ApiResult.Success -> {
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
            when (val refreshed = repository.refreshTrip(tripId)) {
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
                            if (cur.draft.isEditing && latestStop == null) {
                                state.copy(
                                    stopEditor = cur.copy(
                                        draft = cur.draft.copy(
                                            stopId = null,
                                            baseRevision = latestSnapshot.trip.revision,
                                            original = null,
                                        ),
                                        isReloading = false,
                                        conflict = null,
                                        errorMessage = "This stop was deleted on another device. Saving will add your draft as a new stop.",
                                    ),
                                )
                            } else {
                                val nextDraft = if (keepUserDraft || latestStop == null) {
                                    cur.draft.copy(
                                        baseRevision = latestSnapshot.trip.revision,
                                        original = latestStop,
                                    )
                                } else {
                                    StopDraft.fromStop(latestStop, latestSnapshot.trip.revision)
                                }
                                state.copy(
                                    stopEditor = cur.copy(
                                        draft = nextDraft,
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

    fun updateMoveStopTarget(dayDate: String, position: Int?) {
        _uiState.update { state ->
            val dialog = state.moveStopDialog ?: return@update state
            state.copy(
                moveStopDialog = dialog.copy(
                    targetDayDate = dayDate,
                    targetPosition = position,
                    errorMessage = null,
                ),
            )
        }
    }

    fun closeMoveStopDialog() {
        _uiState.update { it.copy(moveStopDialog = null) }
    }

    fun confirmMoveStop() {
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

    // --- Account, Sessions & Settings ---

    fun openAccountSheet() {
        _uiState.update { it.copy(accountSheet = it.accountSheet.copy(isOpen = true)) }
        refreshSessions()
    }

    fun closeAccountSheet() {
        _uiState.update { it.copy(accountSheet = it.accountSheet.copy(isOpen = false)) }
    }

    fun refreshSessions() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    accountSheet = it.accountSheet.copy(
                        isLoadingSessions = true,
                        sessionsError = null,
                    ),
                )
            }
            when (val result = repository.listSessions()) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            accountSheet = it.accountSheet.copy(
                                isLoadingSessions = false,
                                sessions = result.data,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            accountSheet = it.accountSheet.copy(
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
                it.copy(accountSheet = it.accountSheet.copy(revokingSessionId = sessionId))
            }
            when (val result = repository.revokeSession(sessionId)) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            accountSheet = it.accountSheet.copy(
                                revokingSessionId = null,
                                sessions = it.accountSheet.sessions.filterNot { s -> s.sessionId == sessionId },
                            ),
                            toastMessage = "Session revoked.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            accountSheet = it.accountSheet.copy(
                                revokingSessionId = null,
                                sessionsError = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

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
        if (trip.role.isOwner && _uiState.value.isOnline) {
            searchUsersForTrip("")
        }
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

    fun updateMemberSearchQuery(query: String) {
        _uiState.update { state ->
            val cur = state.tripMembersSheet ?: return@update state
            state.copy(
                tripMembersSheet = cur.copy(
                    searchQuery = query,
                    addUsername = query.trim().removePrefix("@"),
                    errorMessage = null,
                ),
            )
        }
        searchUsersForTrip(query)
    }

    fun selectMemberCandidate(user: UserSummary) {
        _uiState.update { state ->
            val cur = state.tripMembersSheet ?: return@update state
            state.copy(
                tripMembersSheet = cur.copy(
                    searchQuery = user.username,
                    addUsername = user.username,
                    errorMessage = null,
                ),
            )
        }
    }

    fun updateAddMemberRole(role: TripCollaboratorRole) {
        _uiState.update { state ->
            val cur = state.tripMembersSheet ?: return@update state
            state.copy(tripMembersSheet = cur.copy(addRole = role))
        }
    }

    private fun searchUsersForTrip(query: String) {
        val tripId = _uiState.value.tripMembersSheet?.tripId ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSearchingUsers = true))
            }
            when (val result = repository.searchUsers(query.trim().removePrefix("@"))) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                searchResults = result.data,
                                isSearchingUsers = false,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == tripId } ?: return@update state
                        state.copy(tripMembersSheet = cur.copy(isSearchingUsers = false))
                    }
                }
            }
        }
    }

    fun addTripMember() {
        val sheet = _uiState.value.tripMembersSheet ?: return
        val username = sheet.addUsername.trim().removePrefix("@")
        if (username.isEmpty()) {
            _uiState.update { state ->
                val cur = state.tripMembersSheet ?: return@update state
                state.copy(tripMembersSheet = cur.copy(errorMessage = "Choose or enter a username to add."))
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.addTripMember(sheet.tripId, username, sheet.addRole)) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                searchQuery = "",
                                addUsername = "",
                                errorMessage = null,
                            ),
                            toastMessage = "Added ${result.data.user.displayName} as ${result.data.role.label.lowercase()}.",
                        )
                    }
                    refreshTripMembers()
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

    fun removeTripMember(userId: String) {
        val sheet = _uiState.value.tripMembersSheet ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                state.copy(tripMembersSheet = cur.copy(isSubmitting = true, errorMessage = null))
            }
            when (val result = repository.removeTripMember(sheet.tripId, userId)) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        val cur = state.tripMembersSheet?.takeIf { it.tripId == sheet.tripId } ?: return@update state
                        state.copy(
                            tripMembersSheet = cur.copy(
                                isSubmitting = false,
                                members = cur.members.filterNot { it.user.id == userId },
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
