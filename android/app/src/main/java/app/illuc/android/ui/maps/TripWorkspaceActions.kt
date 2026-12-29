package app.illuc.android.ui.maps

import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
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
        mapState.droppingPin = false
        workspace.tabBackStack = TripWorkspaceNav.pushTabHistory(workspace.tabBackStack, activeTab, tab)
        viewModel.selectWorkspaceTab(tab)
    }

    fun clearMapSelection() {
        if (activeTab == TripWorkspaceTab.SAVED) workspace.selectedSavedPlaceId = null else workspace.selectedStopId = null
    }

    fun openStopOnMap(stopId: String?) {
        selectTab(TripWorkspaceTab.PLAN)
        if (stopId != null) focusStop(stopId, selectDay = true)
        viewModel.setMapModeActive(true)
    }

    fun openSavedPlaceOnMap(placeId: String?) {
        if (placeId != null) focusSavedPlace(placeId)
        viewModel.setMapModeActive(true)
    }

    fun selectMarker(markerId: String) {
        when {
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
