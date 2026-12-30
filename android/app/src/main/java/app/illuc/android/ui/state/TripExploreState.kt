package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.ExploreResponse
import app.illuc.android.data.model.ExploreSuggestion

data class TripExploreRequestKey(
    val tripId: String,
    val tripRevision: Long,
    val date: String?,
    val afterStopId: String?,
    val beforeStopId: String?,
    val rainy: Boolean,
)

data class TripExploreUiState(
    val requestKey: TripExploreRequestKey? = null,
    val requestGeneration: Long = 0,
    val results: List<ExploreSuggestion> = emptyList(),
    val partial: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val failedWhileOffline: Boolean = false,
    val pendingDismissalKeys: Set<String> = emptySet(),
    val actionErrorMessage: String? = null,
)

internal fun completeExploreRequest(
    current: TripExploreUiState,
    requestKey: TripExploreRequestKey,
    result: ApiResult<ExploreResponse>,
    requestGeneration: Long = current.requestGeneration,
): TripExploreUiState {
    if (current.requestKey != requestKey || current.requestGeneration != requestGeneration) return current
    return when (result) {
        is ApiResult.Success -> current.copy(
            results = result.data.results,
            partial = result.data.partial,
            isLoading = false,
            errorMessage = null,
            failedWhileOffline = false,
            actionErrorMessage = null,
        )
        is ApiResult.Failure -> current.copy(
            results = emptyList(),
            partial = false,
            isLoading = false,
            errorMessage = result.error.userMessage,
            failedWhileOffline = result.error is app.illuc.android.data.api.ApiError.ConnectionFailed,
        )
    }
}

internal fun applyExploreDismissal(
    current: TripExploreUiState,
    key: String,
    dismissed: Boolean,
): TripExploreUiState = current.copy(
    results = current.results.map { if (it.key == key) it.copy(dismissed = dismissed) else it },
    pendingDismissalKeys = current.pendingDismissalKeys + key,
    actionErrorMessage = null,
)

internal fun completeExploreDismissal(
    current: TripExploreUiState,
    key: String,
    requestedDismissed: Boolean,
    previousDismissed: Boolean,
    result: ApiResult<Unit>,
): TripExploreUiState = when (result) {
    is ApiResult.Success -> current.copy(
        pendingDismissalKeys = current.pendingDismissalKeys - key,
        actionErrorMessage = null,
    )
    is ApiResult.Failure -> current.copy(
        results = current.results.map {
            if (it.key == key && it.dismissed == requestedDismissed) it.copy(dismissed = previousDismissed) else it
        },
        pendingDismissalKeys = current.pendingDismissalKeys - key,
        actionErrorMessage = result.error.userMessage,
    )
}
