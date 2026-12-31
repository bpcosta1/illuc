package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TripWorkspaceController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
    private val selectedTripIdFlow: MutableStateFlow<String?>,
    private val dayRoutes: DayRoutesController,
) {
    private var weatherRefreshJob: Job? = null
    private var weatherRefreshTripId: String? = null

    // --- Navigation & Sync ---

    fun selectTrip(tripId: String?) {
        if (selectedTripIdFlow.value != tripId) {
            dayRoutes.clearRouteState()
            weatherRefreshJob?.cancel()
            weatherRefreshJob = null
            weatherRefreshTripId = null
        }
        selectedTripIdFlow.value = tripId
        uiState.update {
            it.copy(
                selectedTripId = tripId,
                selectedTripSnapshot = it.selectedTripSnapshot?.takeIf { snapshot -> snapshot.trip.id == tripId },
                tripWeather = it.tripWeather?.takeIf { weather -> weather.tripId == tripId },
                tripExplore = it.tripExplore.takeIf { explore -> explore.requestKey?.tripId == tripId } ?: TripExploreUiState(),
                planner = null,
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
        if (tripId != null && uiState.value.isOnline) {
            refreshSelectedTrip(forceWeather = false)
        }
    }

    fun selectWorkspaceTab(tab: TripWorkspaceTab) {
        uiState.update {
            it.copy(
                activeWorkspaceTab = tab,
            )
        }
    }

    fun setMapModeActive(active: Boolean) {
        uiState.update { it.copy(mapModeActive = active && it.activeWorkspaceTab.supportsMap) }
    }

    fun openTripMap(stopId: String? = null) {
        if (uiState.value.selectedTripSnapshot == null) return
        uiState.update {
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

    fun selectDayFilter(dayDate: String?) {
        uiState.update { it.copy(selectedDayFilter = dayDate) }
    }

    fun refreshAllTrips() {
        if (uiState.value.activeSession == null) return
        scope.launch {
            uiState.update { it.copy(isRefreshingTrips = true, tripsError = null) }
            when (val result = repository.refreshAllTrips()) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            isRefreshingTrips = false,
                            tripsError = null,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update {
                        it.copy(
                            isRefreshingTrips = false,
                            tripsError = result.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    fun refreshSelectedTrip(forceWeather: Boolean = true) {
        val tripId = uiState.value.selectedTripId ?: return
        if (uiState.value.activeSession == null) return
        scope.launch {
            uiState.update { it.copy(isRefreshingSelectedTrip = true, tripDetailError = null) }
            when (val result = repository.refreshTrip(tripId)) {
                is ApiResult.Success -> {
                    uiState.update {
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
                        uiState.update {
                            it.copy(
                                isRefreshingSelectedTrip = false,
                                selectedTripId = if (it.selectedTripId == tripId) null else it.selectedTripId,
                                selectedTripSnapshot = if (it.selectedTripId == tripId) null else it.selectedTripSnapshot,
                                tripWeather = if (it.selectedTripId == tripId) null else it.tripWeather,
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
                        uiState.update {
                            it.copy(
                                isRefreshingSelectedTrip = false,
                                tripDetailError = result.error.userMessage,
                            )
                        }
                    }
                }
            }
        }
        if (uiState.value.isOnline && uiState.value.mapsConfig?.capabilities?.weather == true) {
            refreshSelectedTripWeather(force = forceWeather)
        }
    }

    fun refreshSelectedTripWeather(force: Boolean = false) {
        val state = uiState.value
        val tripId = state.selectedTripId ?: return
        if (state.activeSession == null || !state.isOnline) return
        if (state.mapsConfig?.capabilities?.weather != true) return
        if (!force && weatherRefreshJob?.isActive == true && weatherRefreshTripId == tripId) return
        if (force) {
            weatherRefreshJob?.cancel()
        }
        weatherRefreshTripId = tripId
        weatherRefreshJob = scope.launch {
            repository.refreshTripWeather(tripId, force = force)
        }
    }
}
