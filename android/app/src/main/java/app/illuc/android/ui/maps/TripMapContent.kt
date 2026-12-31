package app.illuc.android.ui.maps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.data.model.ExploreSuggestion
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.util.TripPlanningLogic

private val pinColorPrimary = 0xff111111.toInt()
private val pinColorSecondary = 0xff424242.toInt()

internal data class TripMapContent(
    val shownStops: List<ItineraryStop>,
    val markers: List<MapMarker>,
    val destinationPoint: MapPoint?,
    val searchScope: ResolvedTripSearchScope,
    val cameraFitPlan: CameraFitPlan,
    val overlayLines: List<MapRouteLine>,
    val activeSelectedMarkerId: String?,
    val selectedPoint: MapPoint?,
    val attribution: List<String>,
    val exploreSuggestions: List<ExploreSuggestion>,
) {
    val fitPoints get() = cameraFitPlan.defaultPoints
}

@Composable
internal fun rememberTripMapContent(
    snapshot: TripSnapshot,
    config: MapsConfig?,
    activeTab: TripWorkspaceTab,
    dayRouteStates: Map<String, DayRouteState>,
    days: List<ItineraryDay>,
    visibleDays: List<ItineraryDay>,
    filteredSavedPlaces: List<SavedPlace>,
    workspace: TripWorkspaceState,
    exploreSuggestions: List<ExploreSuggestion>,
    exploreResults: List<PlaceLocation>,
    placeEditor: PlaceDraft?,
    gapPreview: ExploreGapContent?,
): TripMapContent {
    val shownStops = visibleDays.flatMap { it.stops }.filterNot { it.progress == PlannerProgress.SKIPPED }
    val itineraryMarkers = remember(snapshot, days, visibleDays) {
        buildList {
            for (dayItem in visibleDays) {
                val index = days.indexOf(dayItem)
                val color = dayColor(index)
                val prefix = if (visibleDays.size > 1) "${index + 1}·" else ""
                for (arrival in TripPlanningLogic.buildDayExtras(snapshot, dayItem.date).arrivals) {
                    val point = arrival.arrivalLocation.point() ?: continue
                    add(MapMarker("arrival/${arrival.id}", "${prefix}A", point, color, "${arrival.title} arrival"))
                }
                dayItem.stops.forEachIndexed { order, stop ->
                    if (stop.progress == PlannerProgress.SKIPPED) return@forEachIndexed
                    val primary = stop.location.point()
                    val arrival = stop.arrivalLocation.point()?.takeIf { stop.end == null || stop.end.date == dayItem.date }
                    val number = "${prefix}${order + 1}"
                    if (primary != null) add(MapMarker(stop.id, number, primary, color, stop.title))
                    if (arrival != null && primary != arrival) add(MapMarker(
                        "arrival/${stop.id}", if (primary == null) number else "${number}A", arrival, color,
                        stop.arrivalLocation?.name?.takeIf { it.isNotBlank() } ?: "${stop.title} arrival",
                    ))
                }
            }
        }
    }
    val savedMarkers = remember(filteredSavedPlaces, snapshot.days) {
        filteredSavedPlaces.mapIndexedNotNull { index, place ->
            place.location.point()?.let { point ->
                MapMarker(
                    id = "saved/${place.id}",
                    label = (index + 1).toString(),
                    point = point,
                    color = pinColorPrimary,
                    title = place.location.name,
                    cluster = snapshot.allStops.none { it.savedPlaceId == place.id },
                )
            }
        }
    }
    val providerExploreMarkers = remember(exploreResults) {
        exploreResults.mapIndexedNotNull { index, place ->
            place.point()?.let { point ->
                MapMarker(
                    id = "explore/$index",
                    label = (index + 1).toString(),
                    point = point,
                    color = pinColorSecondary,
                    title = place.name,
                )
            }
        }
    }
    val suggestionMarkers = remember(exploreSuggestions) {
        exploreSuggestions.mapIndexedNotNull { index, suggestion ->
            suggestion.location.point()?.let { point ->
                MapMarker(
                    id = "suggestion/$index",
                    label = (index + 1).toString(),
                    point = point,
                    color = pinColorSecondary,
                    title = suggestion.location.name,
                )
            }
        }
    }

    val activeMarkers = when (activeTab) {
        TripWorkspaceTab.EXPLORE -> suggestionMarkers
        TripWorkspaceTab.SAVED -> savedMarkers
        else -> itineraryMarkers
    }
    val destination = snapshot.trip.destination
    val destinationPoint = destination.point()
    val fallbackDestination = destinationPoint.takeUnless { activeTab == TripWorkspaceTab.SAVED }
    val searchScope = remember(snapshot, days, workspace.selectedDayDate) {
        SearchScopeResolver.resolve(snapshot, days, workspace.selectedDayDate)
    }
    val destinationPin = fallbackDestination?.takeIf { activeMarkers.isEmpty() }?.let {
        MapMarker("destination", "D", it, pinColorPrimary, title = destination?.name)
    }
    val draftPin = placeEditor?.location?.point()?.let {
        MapMarker("draft", "+", it, pinColorPrimary, title = placeEditor.location.name.takeIf(String::isNotBlank))
    }
    val selectedHiddenStop = workspace.selectedStopId?.takeIf { selected ->
        activeTab == TripWorkspaceTab.PLAN && itineraryMarkers.none { it.id == selected }
    }?.let { selected ->
        snapshot.allStops.firstOrNull { it.id == selected.removePrefix("arrival/") }?.let { stop ->
            val point = if (selected.startsWith("arrival/")) stop.arrivalLocation.point() else stop.location.point()
            val index = days.indexOfFirst { it.date == stop.dayDate }
            val number = days.getOrNull(index)?.stops?.indexOf(stop)?.plus(1) ?: 1
            point?.let { MapMarker(selected, if (visibleDays.size > 1) "${index + 1}·$number" else "$number", it, dayColor(index), stop.title) }
        }
    }
    val gapPin = gapPreview?.selected?.let { suggestion ->
        suggestion.location.point()?.let { MapMarker("gap-preview", "+", it, 0xffb35815.toInt(), suggestion.location.name) }
    }
    val secondaryExploreMarkers = if (activeTab == TripWorkspaceTab.EXPLORE) emptyList() else providerExploreMarkers
    val allMapMarkers = activeMarkers + secondaryExploreMarkers.filterNot { it.point == draftPin?.point } +
        listOfNotNull(destinationPin, draftPin, selectedHiddenStop, gapPin)
    val cameraFitPlan = remember(activeMarkers, searchScope.distantMarkerIds, fallbackDestination, activeTab, exploreResults) {
        if (activeTab == TripWorkspaceTab.PLAN && exploreResults.isEmpty()) {
            SearchScopeResolver.resolveCameraFitPoints(
                markers = activeMarkers,
                distantMarkerIds = searchScope.distantMarkerIds,
                fallbackDestination = fallbackDestination,
            )
        } else {
            val pts = activeMarkers.map { it.point }.withDestinationFallback(fallbackDestination)
            CameraFitPlan(defaultPoints = pts, allPoints = pts, hasDistantEndpoints = false)
        }
    }

    val visibleRoutes = if (activeTab == TripWorkspaceTab.PLAN) visibleDays.mapNotNull { day ->
        val keepOriginal = gapPreview?.gap?.anchors?.date == day.date
        dayRouteStates[day.date]?.takeIf { (workspace.showRoutes || keepOriginal) && it.overlayLines.isNotEmpty() }
            ?.let { day to it }
    } else emptyList()
    val originalLines = visibleRoutes.flatMapIndexed { index, (day, state) ->
        state.overlayLines.map { points ->
            MapRouteLine(points, dayColor(days.indexOf(day)), routeLane(points, index, visibleRoutes.size))
        }
    }

    val walkingRoute = gapPreview?.walking?.route
    val detourLines = walkingRoute?.geometry?.coordinates.orEmpty().filter { it.size >= 2 }.map { points ->
        MapRouteLine(points, 0xffb35815.toInt(), routeLane(points, 1, 2))
    }
    val overlayLines = originalLines + detourLines
    val activeSelectedMarkerId = when {
        draftPin != null -> "draft"
        gapPin != null -> gapPin.id
        activeTab == TripWorkspaceTab.SAVED -> workspace.selectedSavedPlaceId?.let { "saved/$it" }
        activeTab == TripWorkspaceTab.EXPLORE -> workspace.selectedExploreKey?.let { key ->
            exploreSuggestions.indexOfFirst { it.key == key }.takeIf { it >= 0 }?.let { "suggestion/$it" }
        }
        else -> workspace.selectedStopId
    }
    val selectedPoint = allMapMarkers.firstOrNull { it.id == activeSelectedMarkerId }?.point

    val placeCredits = when (activeTab) {
        TripWorkspaceTab.SAVED -> filteredSavedPlaces.flatMap { it.location.metadata?.attribution.orEmpty() }
        TripWorkspaceTab.EXPLORE -> exploreSuggestions.flatMap { it.location.metadata?.attribution.orEmpty() }
        else -> shownStops.flatMap { it.location?.metadata?.attribution.orEmpty() + it.arrivalLocation?.metadata?.attribution.orEmpty() }
    }
    val attribution = (config?.style?.attribution.orEmpty() + placeCredits +
        exploreResults.flatMap { it.metadata?.attribution.orEmpty() }.takeUnless { activeTab == TripWorkspaceTab.EXPLORE }.orEmpty() +
        visibleRoutes.flatMap { (_, state) -> state.attribution } + walkingRoute?.attribution.orEmpty() +
        gapPreview?.selected?.location?.metadata?.attribution.orEmpty() +
        destination?.metadata?.attribution.orEmpty().takeIf { destinationPin != null }.orEmpty() +
        placeEditor?.location?.metadata?.attribution.orEmpty()).distinct()

    return TripMapContent(
        shownStops, allMapMarkers, destinationPoint, searchScope, cameraFitPlan, overlayLines,
        activeSelectedMarkerId, selectedPoint, attribution,
        exploreSuggestions,
    )
}
