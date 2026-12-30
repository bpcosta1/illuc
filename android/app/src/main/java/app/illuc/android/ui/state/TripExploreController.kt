package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TripExploreController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
) {
    private var requestJob: Job? = null

    fun load(key: TripExploreRequestKey, force: Boolean = false) {
        val state = uiState.value
        val currentExplore = state.tripExplore
        val revisionStillCurrent = state.selectedTripSnapshot
            ?.takeIf { it.trip.id == key.tripId }
            ?.trip?.revision
            ?.let { it == key.tripRevision } ?: true
        if (state.selectedTripId != key.tripId || !revisionStillCurrent) return
        if (!force && currentExplore.requestKey == key &&
            (currentExplore.isLoading || currentExplore.errorMessage == null || !currentExplore.failedWhileOffline)
        ) {
            return
        }

        requestJob?.cancel()
        val requestGeneration = currentExplore.requestGeneration + 1
        uiState.update { current ->
            if (current.selectedTripId != key.tripId) current
            else current.copy(
                tripExplore = TripExploreUiState(
                    requestKey = key,
                    requestGeneration = requestGeneration,
                    isLoading = current.isOnline,
                ),
            )
        }
        if (!state.isOnline) {
            uiState.update { current ->
                if (current.tripExplore.requestKey != key) current
                else current.copy(
                    tripExplore = current.tripExplore.copy(
                        isLoading = false,
                        errorMessage = "Connect to the internet to load Explore ideas. Your Saved places are still available.",
                        failedWhileOffline = true,
                    ),
                )
            }
            return
        }
        requestJob = scope.launch {
            val result = repository.getTripExplore(
                tripId = key.tripId,
                date = key.date,
                afterStopId = key.afterStopId,
                beforeStopId = key.beforeStopId,
                rainy = key.rainy,
            )
            uiState.update { current ->
                if (current.selectedTripId != key.tripId || current.tripExplore.requestKey != key ||
                    current.tripExplore.requestGeneration != requestGeneration
                ) current
                else {
                    val revision = current.selectedTripSnapshot
                        ?.takeIf { it.trip.id == key.tripId }
                        ?.trip?.revision
                    if (revision != null && revision != key.tripRevision) current
                    else completeExploreRequest(current.tripExplore, key, result, requestGeneration).let {
                        current.copy(tripExplore = it)
                    }
                }
            }
        }
    }

    fun setDismissed(key: String, dismissed: Boolean) {
        val state = uiState.value
        val requestKey = state.tripExplore.requestKey ?: return
        val suggestion = state.tripExplore.results.firstOrNull { it.key == key } ?: return
        if (key in state.tripExplore.pendingDismissalKeys || suggestion.dismissed == dismissed) return
        val previousDismissed = suggestion.dismissed
        uiState.update { current ->
            if (current.tripExplore.requestKey != requestKey) current
            else current.copy(tripExplore = applyExploreDismissal(current.tripExplore, key, dismissed))
        }
        scope.launch {
            val result = repository.setTripExploreDismissal(requestKey.tripId, key, dismissed)
            uiState.update { current ->
                if (current.tripExplore.requestKey != requestKey) current
                else {
                    val safeResult = if (current.activeSession == state.activeSession) result
                    else ApiResult.Failure(ApiError.ConnectionFailed("Your session changed. Try again."))
                    current.copy(
                        tripExplore = completeExploreDismissal(
                            current.tripExplore,
                            key,
                            dismissed,
                            previousDismissed,
                            safeResult,
                        ),
                    )
                }
            }
        }
    }
}
