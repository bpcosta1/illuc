package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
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
    // --- Navigation & Sync ---

    fun selectTrip(tripId: String?) {
        if (selectedTripIdFlow.value != tripId) {
            dayRoutes.clearRouteState()
        }
        selectedTripIdFlow.value = tripId
        uiState.update {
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
        if (tripId != null && uiState.value.isOnline) {
            refreshSelectedTrip()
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

    fun refreshSelectedTrip() {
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
    }
}
