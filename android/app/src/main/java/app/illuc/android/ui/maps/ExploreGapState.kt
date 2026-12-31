package app.illuc.android.ui.maps

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Museum
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.ExploreSuggestion
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.RouteResponse
import app.illuc.android.data.model.RouteWaypoint
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.state.TripExploreUiState
import app.illuc.android.util.TravelLegSummary
import app.illuc.android.util.TripPlanningLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal enum class GapExploreFilter(val label: String) {
    ALL("All"), FOOD("Food"), SIGHTS("Sights"), SAVED("Saved");

    fun includes(suggestion: ExploreSuggestion): Boolean = when (this) {
        ALL -> true
        FOOD -> suggestion.category == "food"
        SIGHTS -> suggestion.category == "sights"
        SAVED -> suggestion.savedPlaceId != null
    }
}

internal val GapExploreFilter.icon get() = when (this) {
    GapExploreFilter.ALL -> null
    GapExploreFilter.FOOD -> Icons.Rounded.Restaurant
    GapExploreFilter.SIGHTS -> Icons.Rounded.Museum
    GapExploreFilter.SAVED -> Icons.Rounded.BookmarkBorder
}

internal class ExploreGapState(
    anchors: MutableState<ExploreGapAnchors?>,
    filter: MutableState<GapExploreFilter>,
    selectedKey: MutableState<String?>,
    duration: MutableIntState,
    expanded: MutableState<Boolean>,
) {
    var anchors by anchors
        private set
    var filter by filter
    var selectedKey by selectedKey
    var duration by duration
    var expanded by expanded
    private var originalScroll: Pair<Int, Int>? = null

    fun open(value: ExploreGapAnchors, itinerary: LazyListState, scope: CoroutineScope) {
        if (anchors == value) return
        if (anchors == null) originalScroll = itinerary.firstVisibleItemIndex to itinerary.firstVisibleItemScrollOffset
        val visible = itinerary.layoutInfo.visibleItemsInfo
        val afterIndex = visible.firstOrNull { it.key == value.afterId }?.index
            ?: visible.firstOrNull { it.key == itineraryTravelKey(value.beforeId) }?.index?.minus(1)
        anchors = value
        selectedKey = null
        filter = GapExploreFilter.ALL
        duration = DEFAULT_GAP_VISIT_MINUTES
        expanded = false
        if (afterIndex != null && afterIndex >= 0) scope.launch { itinerary.scrollToItem(afterIndex) }
    }

    fun close(itinerary: LazyListState, scope: CoroutineScope, restoreScroll: Boolean = true) {
        anchors = null
        selectedKey = null
        expanded = false
        val scroll = originalScroll
        originalScroll = null
        if (restoreScroll && scroll != null) scope.launch {
            itinerary.scrollToItem(scroll.first, scroll.second)
        }
    }
}

@Composable
internal fun rememberExploreGapState(tripId: String): ExploreGapState {
    val anchors = rememberSaveable(tripId, stateSaver = Saver(
        save = { it?.let { value -> arrayListOf(value.date, value.afterId, value.beforeId) } },
        restore = { ExploreGapAnchors(it[0], it[1], it[2]) },
    )) { mutableStateOf<ExploreGapAnchors?>(null) }
    val filter = rememberSaveable(tripId) { mutableStateOf(GapExploreFilter.ALL) }
    val selectedKey = rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    val duration = rememberSaveable(tripId) { mutableIntStateOf(DEFAULT_GAP_VISIT_MINUTES) }
    val expanded = rememberSaveable(tripId) { mutableStateOf(false) }
    return remember(tripId) { ExploreGapState(anchors, filter, selectedKey, duration, expanded) }
}

internal fun itineraryTravelKey(stopId: String) = "travel_before/$stopId"

internal data class ExploreGapContent(
    val gap: ExploreGap,
    val results: List<ExploreSuggestion>,
    val selected: ExploreSuggestion?,
    val duration: Int,
    val timing: GapTiming,
    val walking: GapWalkingRoute?,
    val routing: Boolean,
    val stale: Boolean,
) {
    val hours: GapHours get() = timing.hours
    val canAdd: Boolean get() = !stale && !routing && selected != null &&
        hours != GapHours.CLOSED && (timing.bufferMinutes ?: 0) >= 0
    val points: List<MapPoint> get() = gapPoints(gap, selected)
}

internal fun ExploreSuggestion.gapSelectionKey(): String = with(location) {
    metadata?.sourceId?.let { "${metadata.source}:$it" } ?: "$name:$latitude:$longitude"
}

internal fun gapPoints(gap: ExploreGap, suggestion: ExploreSuggestion?): List<MapPoint> = listOfNotNull(
    TripPlanningLogic.stopExitLocation(gap.after, gap.anchors.date).point(),
    suggestion?.location.point(),
    gap.before.location.point(),
)

@Composable
internal fun rememberExploreGapContent(
    state: ExploreGapState,
    gap: ExploreGap?,
    snapshot: TripSnapshot,
    explore: TripExploreUiState,
    directLeg: TravelLegSummary?,
    isOnline: Boolean,
    canRoute: Boolean,
    viewModel: IllucViewModel,
): ExploreGapContent? {
    if (gap == null) return null
    val results = remember(snapshot, gap, explore.results, explore.errorMessage, explore.partial, isOnline, state.filter) {
        gapSuggestions(snapshot, explore, isOnline).filter { !it.dismissed && state.filter.includes(it) && gap.couldVisit(it.openingIntervals, it.location.metadata?.timeZone) }
            .sortedBy { it.openingIntervals == null }
    }
    val selected = results.firstOrNull { it.gapSelectionKey() == state.selectedKey } ?: results.firstOrNull()
    val points = gapPoints(gap, selected)
    var stale by remember(gap.anchors, snapshot.trip.revision) { mutableStateOf(false) }
    val request = if (selected != null && points.size == 3 && canRoute && isOnline && !stale) RouteRequest(
        mode = RouteMode.WALKING,
        waypoints = points.map { RouteWaypoint(latitude = it.latitude, longitude = it.longitude) },
        tripId = snapshot.trip.id,
        expectedRevision = snapshot.trip.revision,
    ) else null
    val routeCache = remember(gap.anchors, snapshot.trip.revision) { mutableMapOf<RouteRequest, GapWalkingRoute>() }
    var walking by remember(request) { mutableStateOf(routeCache[request]) }
    var loading by remember(request) { mutableStateOf(request != null && walking == null) }
    LaunchedEffect(request) {
        if (request != null && walking == null) {
            val response = viewModel.calculateMapRoute(request)
            if (isStaleGapRoute(response, snapshot.trip.revision)) {
                stale = true
            } else if (response is ApiResult.Success) {
                walking = GapWalkingRoute.from(response.data.route)?.also { routeCache[request] = it }
            }
            loading = false
        }
    }
    val timing = calculateGapTiming(gap, directLeg, walking, state.duration)
        .fitOpeningHours(selected?.openingIntervals, selected?.location?.metadata?.timeZone)
    return ExploreGapContent(gap, results, selected, state.duration, timing, walking, loading, stale)
}

internal fun isStaleGapRoute(response: ApiResult<RouteResponse>, expectedRevision: Long): Boolean = when (response) {
    is ApiResult.Success -> response.data.tripRevision?.let { it != expectedRevision } ?: false
    is ApiResult.Failure -> when (val error = response.error) {
        is ApiError.StaleRevision -> true
        is ApiError.ServerError -> error.statusCode == 409
        else -> false
    }
}

private fun gapSuggestions(snapshot: TripSnapshot, explore: TripExploreUiState, online: Boolean): List<ExploreSuggestion> {
    if (online && explore.errorMessage == null && !explore.partial) return explore.results
    val knownSaved = explore.results.mapNotNull { it.savedPlaceId }.toSet()
    return explore.results + unplannedExplorePlaces(snapshot).filterNot { it.id in knownSaved }.map { place ->
        val category = place.location.metadata?.category.orEmpty().lowercase()
        ExploreSuggestion(
            key = "saved/${place.id}",
            location = place.location,
            category = when {
                listOf("restaurant", "cafe", "coffee", "food", "bakery", "bar").any { it in category } -> "food"
                listOf("museum", "sight", "attraction", "gallery", "landmark").any { it in category } -> "sights"
                else -> "other"
            },
            section = "saved",
            reason = "Saved for this trip",
            indoor = false,
            free = false,
            dismissed = false,
            savedPlaceId = place.id,
        )
    }
}
