package app.illuc.android.ui.maps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.screens.SavedFilterSelection
import app.illuc.android.ui.state.TripWorkspaceTab
import org.maplibre.android.camera.CameraPosition

internal class TripMapState(
    fallbackStyle: MutableState<Boolean>,
    renderedError: MutableState<String?>,
    viewport: MutableState<MapBounds?>,
    droppingPin: MutableState<Boolean>,
    camera: MutableState<CameraRequest?>,
    savedCamera: MutableState<CameraPosition?>,
    exploreResults: MutableState<List<PlaceLocation>>,
) {
    var fallbackStyle by fallbackStyle
    var renderedError by renderedError
    var viewport by viewport
    var droppingPin by droppingPin
    var camera by camera
    var savedCamera by savedCamera
    var exploreResults by exploreResults
}

@Composable
internal fun rememberTripMapState(
    tripId: String,
    config: MapsConfig?,
    styleUrl: String?,
    appearance: MapAppearance,
    isOnline: Boolean,
): TripMapState {
    val fallbackStyle = remember(config?.style, appearance, isOnline) { mutableStateOf(false) }
    val renderedError = remember(styleUrl, appearance, isOnline) { mutableStateOf<String?>(null) }
    val viewport = remember { mutableStateOf<MapBounds?>(null) }
    val droppingPin = remember { mutableStateOf(false) }
    val camera = remember { mutableStateOf<CameraRequest?>(null) }
    val savedCamera = rememberSaveable(tripId) { mutableStateOf<CameraPosition?>(null) }
    val exploreResults = remember(tripId) { mutableStateOf<List<PlaceLocation>>(emptyList()) }

    return TripMapState(
        fallbackStyle = fallbackStyle,
        renderedError = renderedError,
        viewport = viewport,
        droppingPin = droppingPin,
        camera = camera,
        savedCamera = savedCamera,
        exploreResults = exploreResults,
    )
}

internal class TripMapCamera(
    private val state: TripMapState,
    private val content: TripMapContent,
    private val reducedMotion: Boolean,
) {
    private val fitPoints get() = content.fitPoints

    fun focusPoints(points: List<MapPoint>) {
        if (points.isEmpty()) return
        state.camera = CameraRequest(points, (state.camera?.sequence ?: 0) + 1)
    }

    fun positionMap(position: CameraPosition, animated: Boolean = true) {
        state.camera = CameraRequest(emptyList(), (state.camera?.sequence ?: 0) + 1, position, animated && !reducedMotion)
    }

    fun fitVisible() {
        // A route to an excluded endpoint would undo the destination framing.
        if (content.cameraFitPlan.hasDistantEndpoints) {
            focusPoints(fitPoints)
            return
        }
        val routePoints = content.overlayLines.flatMap { it.points }.mapNotNull { coord ->
            if (coord.size == 2) MapPoint(coord[1], coord[0]) else null
        }
        focusPoints((routePoints + fitPoints).distinct().ifEmpty { fitPoints })
    }

    fun fitFullJourney() {
        focusPoints(content.cameraFitPlan.allPoints.ifEmpty { fitPoints })
    }

    fun fitEntireTrip(snapshot: TripSnapshot, activeTab: TripWorkspaceTab) {
        val tripPoints = if (activeTab == TripWorkspaceTab.PLAN) {
            snapshot.allStops.flatMap { stop ->
                listOfNotNull(stop.location.point(), stop.arrivalLocation.point())
            }
        } else emptyList()
        focusPoints(tripPoints.ifEmpty { content.cameraFitPlan.allPoints.ifEmpty { fitPoints } })
    }
}

@Composable
internal fun KeepMapCameraInSync(
    activeTab: TripWorkspaceTab,
    visibleDates: List<String>,
    savedFilter: SavedFilterSelection,
    mapState: TripMapState,
    content: TripMapContent,
    camera: TripMapCamera,
) {
    var lastMapFilter by remember { mutableStateOf(Triple(activeTab, visibleDates, savedFilter)) }
    LaunchedEffect(activeTab, visibleDates, savedFilter) {
        if (!activeTab.supportsMap) return@LaunchedEffect
        val next = Triple(activeTab, visibleDates, savedFilter)
        if (next != lastMapFilter) {
            val filterOrDayChanged = lastMapFilter.second != visibleDates || lastMapFilter.third != savedFilter
            if (filterOrDayChanged || mapState.savedCamera == null) {
                val targetPoints = content.selectedPoint?.let(::listOf) ?: content.fitPoints
                camera.focusPoints(targetPoints)
            }
            lastMapFilter = next
        }
    }
}
