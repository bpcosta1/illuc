package app.illuc.android.ui.maps

import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.ExploreSuggestion
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.state.TripWorkspaceTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class TripWorkspaceActions(
    private val snapshot: TripSnapshot,
    private val workspace: TripWorkspaceState,
    private val sheets: TripWorkspaceSheetState,
    private val mapState: TripMapState,
    private val content: TripMapContent,
    private val camera: TripMapCamera,
    private val scope: CoroutineScope,
    private val viewModel: IllucViewModel,
    private val activeTab: TripWorkspaceTab,
    private val canSearch: Boolean,
) {
    fun selectPlanDay(date: String?) {
        if (workspace.selectedDayDate == date) return
        closeGapExplore(restoreScroll = false)
        workspace.selectedDayDate = date
        workspace.selectedStopId = null
        scope.launch { workspace.itineraryListState.scrollToItem(0) }
    }

    fun addTripEvent(date: String?) {
        sheets.addEventDate = date
        sheets.chooseTripEvent = true
    }

    fun addPlace() {
        if (canSearch) sheets.mapSheet = MapSheet.SEARCH
        else openPlaceEditor(PlaceLocation(""), manual = true)
    }

    fun selectTab(tab: TripWorkspaceTab) {
        if (tab != TripWorkspaceTab.PLAN) closeGapExplore()
        mapState.droppingPin = false
        workspace.tabBackStack = TripWorkspaceNav.pushTabHistory(workspace.tabBackStack, activeTab, tab)
        viewModel.selectWorkspaceTab(tab)
    }

    fun clearMapSelection() {
        when (activeTab) {
            TripWorkspaceTab.SAVED -> workspace.selectedSavedPlaceId = null
            TripWorkspaceTab.EXPLORE -> workspace.selectedExploreKey = null
            else -> workspace.selectedStopId = null
        }
    }

    fun openStopOnMap(stopId: String?) {
        selectTab(TripWorkspaceTab.PLAN)
        if (stopId != null) focusStop(stopId, selectDay = workspace.gap.anchors == null)
        viewModel.setMapModeActive(true)
    }

    fun openSavedPlaceOnMap(placeId: String?) {
        if (placeId != null) focusSavedPlace(placeId)
        viewModel.setMapModeActive(true)
    }

    fun selectMarker(markerId: String) {
        when {
            markerId == "gap-preview" -> Unit
            markerId.startsWith("suggestion/") -> {
                markerId.substringAfter('/').toIntOrNull()?.let { index ->
                    content.exploreSuggestions.getOrNull(index)?.let(::selectExploreSuggestion)
                }
            }
            markerId.startsWith("explore/") -> {
                markerId.substringAfter('/').toIntOrNull()?.let { index ->
                    mapState.exploreResults.getOrNull(index)?.let { openPlaceEditor(it) }
                }
            }
            markerId.startsWith("saved/") -> focusSavedPlace(markerId.removePrefix("saved/"))
            markerId == "draft" || markerId == "destination" -> Unit
            else -> focusStop(markerId)
        }
    }

    fun openExploreNearby(date: String, stopId: String) {
        closeGapExplore()
        workspace.selectedDayDate = date
        workspace.exploreDate = date
        workspace.exploreAfterStopId = stopId
        workspace.exploreBeforeStopId = null
        workspace.selectedExploreKey = null
        selectTab(TripWorkspaceTab.EXPLORE)
        viewModel.setMapModeActive(false)
    }

    fun openExploreGap(date: String, afterStopId: String, beforeStopId: String) {
        val anchors = ExploreGapAnchors(date, afterStopId, beforeStopId)
        if (anchors.resolve(snapshot.days) == null) return
        mapState.droppingPin = false
        workspace.gap.open(anchors, workspace.itineraryListState, scope)
        viewModel.setMapModeActive(false)
    }

    fun selectGapSuggestion(gap: ExploreGap, suggestion: ExploreSuggestion) {
        workspace.gap.selectedKey = suggestion.gapSelectionKey()
        camera.focusPoints(gapPoints(gap, suggestion))
    }

    fun addGapSuggestion(preview: ExploreGapContent) {
        if (preview.stale || preview.routing) return
        val suggestion = preview.selected ?: return
        val opened = viewModel.openGapStopEditor(
            anchors = preview.gap.anchors,
            category = exploreStopCategory(suggestion.category),
            place = suggestion.location,
            savedPlaceId = suggestion.savedPlaceId,
            durationMinutes = preview.duration,
            start = preview.timing.visitStart,
            previewRevision = snapshot.trip.revision,
        )
        if (opened) closeGapExplore() else viewModel.showNotice("This gap changed. Reopen it to get current ideas.")
    }

    fun toggleGapMap(preview: ExploreGapContent, showMap: Boolean) {
        if (showMap) {
            workspace.gap.expanded = false
            camera.focusPoints(preview.points)
        }
        viewModel.setMapModeActive(showMap)
    }

    fun selectExploreSuggestion(suggestion: ExploreSuggestion) {
        workspace.selectedExploreKey = suggestion.key
        suggestion.location.point()?.let { camera.focusPoints(listOf(it)) }
    }

    fun saveExploreSuggestion(suggestion: ExploreSuggestion) {
        if (suggestion.savedPlaceId != null) return
        openPlaceEditor(suggestion.location)
    }

    fun addExploreSuggestionToDay(suggestion: ExploreSuggestion) {
        val dayDate = workspace.exploreDate ?: workspace.selectedDayDate ?: return
        val positionHint = workspace.exploreAfterStopId?.let { afterId ->
            snapshot.days.firstOrNull { it.date == dayDate }?.stops?.indexOfFirst { it.id == afterId }
                ?.takeIf { it >= 0 }
                ?.plus(1)
        }
        viewModel.openNewStopEditorFromPlace(
            dayDate = dayDate,
            category = exploreStopCategory(suggestion.category),
            place = suggestion.location,
            savedPlaceId = suggestion.savedPlaceId,
            positionHint = positionHint,
        )
    }

    fun backFromGap(mapActive: Boolean): Boolean {
        if (workspace.gap.anchors == null) return false
        when {
            workspace.gap.expanded -> workspace.gap.expanded = false
            mapActive -> viewModel.setMapModeActive(false)
            else -> closeGapExplore()
        }
        return true
    }

    fun closeGapExplore(restoreScroll: Boolean = true) {
        if (workspace.gap.anchors == null) return
        workspace.gap.close(workspace.itineraryListState, scope, restoreScroll)
        viewModel.setMapModeActive(false)
    }

    fun setExploreDismissed(suggestion: ExploreSuggestion, dismissed: Boolean) {
        viewModel.setTripExploreDismissed(suggestion.key, dismissed)
    }

    private fun focusSavedPlace(placeId: String) {
        workspace.selectedSavedPlaceId = placeId
        snapshot.savedPlaces.firstOrNull { it.id == placeId }?.location?.point()?.let {
            camera.focusPoints(listOf(it))
        }
    }

    private fun focusStop(stopId: String, selectDay: Boolean = false) {
        workspace.selectedStopId = stopId
        val cleanId = stopId.removePrefix("arrival/")
        snapshot.allStops.firstOrNull { it.id == cleanId }?.let { stop ->
            if (selectDay) workspace.selectedDayDate = stop.dayDate
            val point = if (stopId.startsWith("arrival/")) {
                stop.arrivalLocation.point() ?: stop.location.point()
            } else {
                stop.location.point() ?: stop.arrivalLocation.point()
            }
            if (point != null) camera.focusPoints(listOf(point))
        }
    }

    fun linkBooking(stop: ItineraryStop) {
        viewModel.openBookingEditor(prelinkedStopId = stop.id, defaultCategory = stop.category)
    }

    fun retryMap() {
        mapState.fallbackStyle = false
        mapState.renderedError = null
        viewModel.refreshMapsConfig()
    }

    fun openPlaceEditor(place: PlaceLocation, saved: SavedPlace? = null, manual: Boolean = false) {
        mapState.droppingPin = false
        val point = place.point()
        val nearby = point?.takeIf { candidate -> mapState.exploreResults.any { it.point() == candidate } }?.let { candidate ->
            content.shownStops.mapNotNull { it.location.point() }.minOfOrNull { nearbyDistanceMeters(it, candidate) }
        }
        sheets.placeEditor = PlaceDraft(place, saved, manual, nearby)
        point?.let { camera.focusPoints(listOf(it)) }
    }
}
