package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.ExploreResponse
import app.illuc.android.data.model.ExploreSuggestion
import app.illuc.android.data.model.PlaceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripExploreStateTest {
    private val key = TripExploreRequestKey("trip-1", 4, "2027-05-15", "after", "before", rainy = true)
    private val staleKey = key.copy(tripRevision = 3)
    private val suggestion = ExploreSuggestion(
        key = "idea:1",
        location = PlaceLocation("Cafe", latitude = 38.7, longitude = -9.1),
        category = "food",
        section = "local_food",
        reason = "A local favorite",
        indoor = true,
        free = false,
        dismissed = false,
    )

    @Test
    fun `old request completion cannot replace newer revision results`() {
        val current = TripExploreUiState(requestKey = key, results = listOf(suggestion), isLoading = true)
        val oldResponse = ApiResult.Success(ExploreResponse(emptyList(), partial = false))

        assertEquals(current, completeExploreRequest(current, staleKey, oldResponse))
    }

    @Test
    fun `older same-scope refresh cannot replace newer response`() {
        val current = TripExploreUiState(requestKey = key, requestGeneration = 2, results = listOf(suggestion))
        val oldResponse = ApiResult.Success(ExploreResponse(emptyList(), partial = false))

        assertEquals(current, completeExploreRequest(current, key, oldResponse, requestGeneration = 1))
    }

    @Test
    fun `provider failure clears results and reports recoverable error`() {
        val current = TripExploreUiState(requestKey = key, results = listOf(suggestion), isLoading = true)
        val failed = completeExploreRequest(
            current,
            key,
            ApiResult.Failure(ApiError.ServerError(503, "explore_unavailable", "Explore is unavailable.")),
        )

        assertTrue(failed.results.isEmpty())
        assertFalse(failed.isLoading)
        assertEquals("Explore is unavailable.", failed.errorMessage)
    }

    @Test
    fun `dismissal is optimistic and rolls back after request failure`() {
        val initial = TripExploreUiState(requestKey = key, results = listOf(suggestion))
        val optimistic = applyExploreDismissal(initial, suggestion.key, dismissed = true)
        assertTrue(optimistic.results.single().dismissed)
        assertTrue(suggestion.key in optimistic.pendingDismissalKeys)

        val restored = completeExploreDismissal(
            optimistic,
            suggestion.key,
            requestedDismissed = true,
            previousDismissed = false,
            result = ApiResult.Failure(ApiError.ConnectionFailed("Try again.")),
        )
        assertFalse(restored.results.single().dismissed)
        assertFalse(suggestion.key in restored.pendingDismissalKeys)
        assertEquals("Try again.", restored.actionErrorMessage)
        assertNull(restored.errorMessage)
    }
}
