package app.illuc.android.ui.maps

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.illuc.android.data.api.AddSavedPlace
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.UserSummary
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.BackdropGlassSurface
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.GlassControlSurface
import app.illuc.android.ui.components.GlassIcon
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.components.fadeBehindControls
import app.illuc.android.ui.components.fadeBehindTopControls
import app.illuc.android.ui.components.menuBackdrop
import app.illuc.android.ui.components.rememberGlassSource
import app.illuc.android.ui.components.rememberMenuBackdrop
import app.illuc.android.ui.screens.AddSavedPlaceToDayDialog
import app.illuc.android.ui.screens.BookingAddHandlers
import app.illuc.android.ui.screens.BookingDetailSheet
import app.illuc.android.ui.screens.TicketChoicesDialog
import app.illuc.android.ui.screens.BookingsFilter
import app.illuc.android.ui.screens.MapAppearanceSettings
import app.illuc.android.ui.screens.PlaceCollectionsSheet
import app.illuc.android.ui.screens.SavedFilterSelection
import app.illuc.android.ui.screens.AddTripEventDialog
import app.illuc.android.ui.screens.TripEventEditorSheet
import app.illuc.android.ui.screens.TripBookingsTab
import app.illuc.android.ui.screens.TripDetailsSheet
import app.illuc.android.ui.screens.TripItineraryTab
import app.illuc.android.ui.screens.TripSavedTab
import app.illuc.android.ui.screens.filterSavedPlaces
import app.illuc.android.ui.screens.openExternalDirections
import app.illuc.android.ui.screens.openExternalWebUrl
import app.illuc.android.ui.screens.savedPlaceCategoryIcon
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripEventPlanning
import app.illuc.android.util.TripPlanningLogic
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition

private enum class MapSheet(val title: String) {
    APPEARANCE("Map appearance"),
    SEARCH("Search map"),
}

private val pinColorPrimary = 0xff111111.toInt()
private val pinColorSecondary = 0xff424242.toInt()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripMapScreen(
    snapshot: TripSnapshot,
    session: ActiveSession,
    config: MapsConfig?,
    configError: String?,
    initialDay: String?,
    initialStopId: String?,
    tripTitles: Map<String, String>,
    isOnline: Boolean,
    viewModel: IllucViewModel,
    showBackButton: Boolean = true,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeTab = uiState.activeWorkspaceTab

    val canEdit = snapshot.trip.role.canEdit
    val isOwner = snapshot.trip.role.isOwner
    val capabilities = config?.capabilities ?: MapCapabilities()
    val styleUrl = config?.style?.resolveUrl(session.serverUrl)
    var fallbackStyle by remember(config?.style, uiState.mapAppearance, isOnline) { mutableStateOf(false) }
    val mapAppearance = uiState.mapAppearance.takeIf { !fallbackStyle && config?.style?.mode == "openfreemap" }

    val days = remember(snapshot) { DateTimeFormatting.buildDisplayDays(snapshot) }
    val isUndatedTrip = remember(snapshot.trip, days.size) {
        TripWorkspaceNav.isUndatedEmptyTrip(snapshot.trip, days.size)
    }
    var initialDestinationApplied by rememberSaveable(snapshot.trip.id) { mutableStateOf(false) }
    LaunchedEffect(snapshot.trip.id, isUndatedTrip) {
        if (!initialDestinationApplied) {
            initialDestinationApplied = true
            val initialDest = TripWorkspaceNav.resolveInitialDestination(snapshot, days.size)
            if (initialDest != activeTab) {
                viewModel.selectWorkspaceTab(initialDest)
            }
        }
    }
    var tabBackStack by remember(snapshot.trip.id) { mutableStateOf<List<TripWorkspaceTab>>(emptyList()) }
    var selectedDayDate by rememberSaveable(snapshot.trip.id) {
        val today = LocalDate.now().toString()
        mutableStateOf(
            initialDay
                ?: days.find { it.date == today }?.date
                ?: days.find { it.stops.isNotEmpty() }?.date
                ?: days.firstOrNull()?.date,
        )
    }
    var selectedStopId by rememberSaveable(snapshot.trip.id) { mutableStateOf(initialStopId) }
    var selectedSavedPlaceId by rememberSaveable(snapshot.trip.id) { mutableStateOf<String?>(null) }
    var savedFilter by remember(snapshot.trip.id) { mutableStateOf<SavedFilterSelection>(SavedFilterSelection.All) }
    var savedSearchQuery by rememberSaveable(snapshot.trip.id) { mutableStateOf("") }
    var bookingsFilter by rememberSaveable(snapshot.trip.id) { mutableStateOf(BookingsFilter.ALL) }
    var showTripDetails by rememberSaveable(snapshot.trip.id) { mutableStateOf(false) }
    var chooseTripEvent by rememberSaveable(snapshot.trip.id) { mutableStateOf(false) }
    var addEventDate by rememberSaveable(snapshot.trip.id) { mutableStateOf<String?>(null) }

    // Hoisted list states preserve scroll positions across List <-> Map and tab switches.
    val itineraryListState = rememberLazyListState()
    val planDateStripState = rememberLazyListState()
    val savedListState = rememberLazyListState()
    val bookingsListState = rememberLazyListState()

    // Keep day & saved collection filters valid if the trip snapshot changes.
    LaunchedEffect(days) {
        if (selectedDayDate != null && days.none { it.date == selectedDayDate }) {
            selectedDayDate = days.firstOrNull()?.date
        }
    }
    LaunchedEffect(selectedDayDate) {
        viewModel.selectDayFilter(selectedDayDate)
    }
    LaunchedEffect(snapshot.collections) {
        val current = savedFilter
        if (current is SavedFilterSelection.CustomCollection &&
            snapshot.collections.none { it.id == current.collectionId }
        ) {
            savedFilter = SavedFilterSelection.All
        }
    }
    LaunchedEffect(uiState.mapSelectedStopId) {
        val requested = uiState.mapSelectedStopId
        if (!requested.isNullOrBlank()) {
            selectedStopId = requested
            val cleanId = requested.removePrefix("arrival/")
            snapshot.allStops.firstOrNull { it.id == cleanId }?.let { stop ->
                selectedDayDate = if (requested.startsWith("arrival/")) stop.end?.date ?: stop.dayDate else stop.dayDate
            }
        }
    }

    // Background refreshes triggered safely from UI (keeps ViewModel unit tests deterministic).
    LaunchedEffect(isOnline) {
        if (isOnline) viewModel.refreshMapsConfig()
    }
    LaunchedEffect(snapshot.trip.id, isOnline) {
        if (isOnline) {
            viewModel.refreshSelectedTripTickets(autoDownloadPermitted = true)
            viewModel.refreshTripMembersCache()
        }
    }
    var offlineRegions by remember(session.namespaceKey) { mutableStateOf<List<OfflineRegionRecord>>(emptyList()) }
    LaunchedEffect(session.namespaceKey, snapshot.trip.id, styleUrl) {
        try {
            offlineRegions = OfflineTripStore(context.applicationContext).list(session.namespaceKey).map { it.record }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep existing offline readiness state if native offline storage is unavailable.
        } catch (_: LinkageError) {
            // Native MapLibre is unavailable on this device.
        }
    }
    var visibleMapDates by rememberSaveable(
        snapshot.trip.id,
        stateSaver = Saver(save = { it?.let { dates -> ArrayList(dates) } }, restore = { it.toList() }),
    ) { mutableStateOf<List<String>?>(null) }
    val visibleDays = remember(days, selectedDayDate, visibleMapDates) { mapDays(days, selectedDayDate, visibleMapDates) }
    val visibleDates = visibleDays.map { it.date }
    val routingDates = (listOfNotNull(selectedDayDate) + visibleDates +
        if (selectedDayDate == null) days.map { it.date } else emptyList()).distinct()
    LaunchedEffect(snapshot.trip.id, snapshot.trip.revision, snapshot.travelLegPreferences, routingDates, activeTab, config?.capabilities?.routing,
        isOnline, uiState.autoRoutingEnabled) {
        if (activeTab == TripWorkspaceTab.PLAN) viewModel.ensureDayRoutes(routingDates)
        else viewModel.cancelDayRoutes()
    }
    DisposableEffect(viewModel) {
        onDispose { viewModel.cancelDayRoutes() }
    }

    var renderedError by remember(styleUrl, uiState.mapAppearance, isOnline) { mutableStateOf<String?>(null) }
    var viewport by remember { mutableStateOf<MapBounds?>(null) }
    var droppingPin by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<CameraRequest?>(null) }
    var savedCamera by rememberSaveable(snapshot.trip.id) { mutableStateOf<CameraPosition?>(null) }
    var exploreResults by remember(snapshot.trip.id) { mutableStateOf<List<PlaceLocation>>(emptyList()) }

    // Local sheets & dialogs
    var placeEditor by remember { mutableStateOf<PlaceDraft?>(null) }
    var addPlaceToDayTarget by remember { mutableStateOf<SavedPlace?>(null) }
    var manageCollectionsPlace by remember { mutableStateOf<SavedPlace?>(null) }
    var selectedBookingDetailId by remember { mutableStateOf<String?>(null) }
    var mapSheet by remember { mutableStateOf<MapSheet?>(null) }
    var compareMapDays by remember { mutableStateOf(false) }
    var showRoutes by rememberSaveable(snapshot.trip.id) { mutableStateOf(true) }
    var showOfflineMaps by remember { mutableStateOf(false) }
    var showCreditsDialog by remember { mutableStateOf(false) }
    var confirmTripDelete by remember { mutableStateOf(false) }
    var pendingStopDelete by remember { mutableStateOf<ItineraryStop?>(null) }
    var pendingUnsavePlace by remember { mutableStateOf<SavedPlace?>(null) }

    val effectiveBookings = remember(snapshot) { TripPlanningLogic.effectiveBookingsForTrip(snapshot) }
    val ticketsByBookingId = remember(uiState.tripTickets) { uiState.tripTickets.groupBy { it.ticket.bookingId } }
    val filteredSavedPlaces = remember(snapshot, savedFilter, savedSearchQuery) {
        filterSavedPlaces(snapshot, savedFilter, savedSearchQuery)
    }

    val shownStops = visibleDays.flatMap { it.stops }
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
    val exploreMarkers = remember(exploreResults) {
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

    val activeMarkers = if (activeTab == TripWorkspaceTab.SAVED) savedMarkers else itineraryMarkers
    val destination = snapshot.trip.destination
    val destinationPoint = destination.point()
    val fallbackDestination = destinationPoint.takeUnless { activeTab == TripWorkspaceTab.SAVED }
    val searchScope = remember(snapshot, days, selectedDayDate) {
        SearchScopeResolver.resolve(snapshot, days, selectedDayDate)
    }
    val destinationPin = fallbackDestination?.takeIf { activeMarkers.isEmpty() }?.let {
        MapMarker("destination", "D", it, pinColorPrimary, title = destination?.name)
    }
    val draftPin = placeEditor?.location?.point()?.let {
        MapMarker("draft", "+", it, pinColorPrimary, title = placeEditor?.location?.name?.takeIf { n -> n.isNotBlank() })
    }
    val selectedHiddenStop = selectedStopId?.takeIf { selected ->
        activeTab == TripWorkspaceTab.PLAN && itineraryMarkers.none { it.id == selected }
    }?.let { selected ->
        snapshot.allStops.firstOrNull { it.id == selected.removePrefix("arrival/") }?.let { stop ->
            val point = if (selected.startsWith("arrival/")) stop.arrivalLocation.point() else stop.location.point()
            val index = days.indexOfFirst { it.date == stop.dayDate }
            val number = days.getOrNull(index)?.stops?.indexOf(stop)?.plus(1) ?: 1
            point?.let { MapMarker(selected, if (visibleDays.size > 1) "${index + 1}·$number" else "$number", it, dayColor(index), stop.title) }
        }
    }
    val allMapMarkers = activeMarkers + exploreMarkers.filterNot { it.point == draftPin?.point } +
        listOfNotNull(destinationPin, draftPin, selectedHiddenStop)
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
    val fitPoints = cameraFitPlan.defaultPoints

    val visibleRoutes = if (showRoutes && activeTab == TripWorkspaceTab.PLAN) visibleDays.mapNotNull { day ->
        uiState.dayRouteStates[day.date]?.takeIf { it.overlayLines.isNotEmpty() }?.let { day to it }
    } else emptyList()
    val overlayLines = visibleRoutes.flatMapIndexed { index, (day, state) ->
        state.overlayLines.map { points ->
            MapRouteLine(points, dayColor(days.indexOf(day)), routeLane(points, index, visibleRoutes.size))
        }
    }

    val activeSelectedMarkerId = when {
        draftPin != null -> "draft"
        activeTab == TripWorkspaceTab.SAVED -> selectedSavedPlaceId?.let { "saved/$it" }
        else -> selectedStopId
    }
    val selectedPoint = allMapMarkers.firstOrNull { it.id == activeSelectedMarkerId }?.point

    val placeCredits = if (activeTab == TripWorkspaceTab.SAVED) filteredSavedPlaces.flatMap { it.location.metadata?.attribution.orEmpty() }
        else shownStops.flatMap { it.location?.metadata?.attribution.orEmpty() + it.arrivalLocation?.metadata?.attribution.orEmpty() }
    val attribution = (config?.style?.attribution.orEmpty() + placeCredits +
        exploreResults.flatMap { it.metadata?.attribution.orEmpty() } +
        visibleRoutes.flatMap { (_, state) -> state.attribution } +
        destination?.metadata?.attribution.orEmpty().takeIf { destinationPin != null }.orEmpty() +
        placeEditor?.location?.metadata?.attribution.orEmpty()).distinct()

    fun focusPoints(points: List<MapPoint>) {
        if (points.isEmpty()) return
        camera = CameraRequest(points, (camera?.sequence ?: 0) + 1)
    }

    fun positionMap(position: CameraPosition, animated: Boolean = true) {
        camera = CameraRequest(emptyList(), (camera?.sequence ?: 0) + 1, position, animated && !reducedMotion)
    }

    fun fitVisible() {
        // A route to an excluded endpoint would undo the destination framing.
        if (cameraFitPlan.hasDistantEndpoints) {
            focusPoints(fitPoints)
            return
        }
        val routePoints = overlayLines.flatMap { it.points }.mapNotNull { coord ->
            if (coord.size == 2) MapPoint(coord[1], coord[0]) else null
        }
        focusPoints((routePoints + fitPoints).distinct().ifEmpty { fitPoints })
    }

    fun fitFullJourney() {
        focusPoints(cameraFitPlan.allPoints.ifEmpty { fitPoints })
    }

    fun openPlaceEditor(place: PlaceLocation, saved: SavedPlace? = null, manual: Boolean = false) {
        droppingPin = false
        val point = place.point()
        val nearby = point?.takeIf { candidate -> exploreResults.any { it.point() == candidate } }?.let { candidate ->
            shownStops.mapNotNull { it.location.point() }.minOfOrNull { nearbyDistanceMeters(it, candidate) }
        }
        placeEditor = PlaceDraft(place, saved, manual, nearby)
        place.point()?.let { focusPoints(listOf(it)) }
    }

    var ticketChoiceTarget by remember(snapshot.trip.id) { mutableStateOf<Pair<String, String>?>(null) }

    fun openChosenPass(booking: TripBooking, item: TicketWithOfflineState) {
        if (item.ticket.isIssuerOnly) {
            val url = item.ticket.url
            if (isOnline && !url.isNullOrBlank()) {
                openExternalWebUrl(context, url)
            } else {
                selectedBookingDetailId = booking.id
            }
        } else if (item.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE || isOnline) {
            viewModel.openTicketViewer(item.ticket, booking)
        } else {
            selectedBookingDetailId = booking.id
        }
    }

    fun openTicketShortcut(booking: TripBooking, bookingTickets: List<TicketWithOfflineState>, stopId: String) {
        val choices = TripPlanningLogic.selectRelevantTickets(snapshot, bookingTickets, session.userId, stopId = stopId)
        when {
            choices.size > 1 -> ticketChoiceTarget = booking.id to stopId
            choices.size == 1 -> openChosenPass(booking, choices.single().ticketState)
            else -> selectedBookingDetailId = booking.id
        }
    }

    val offlineReadiness = remember(
        snapshot,
        uiState.tripTickets,
        offlineRegions,
        config,
        styleUrl,
        isOnline,
        uiState.isRefreshingSelectedTrip,
        uiState.tripDetailError,
        uiState.isLoadingTickets,
        uiState.ticketsError,
        session.userId,
    ) {
        computeTripOfflineReadiness(
            snapshot = snapshot,
            tickets = uiState.tripTickets,
            storedRegions = offlineRegions,
            config = config,
            styleUrl = styleUrl,
            isOnline = isOnline,
            isRefreshingTrip = uiState.isRefreshingSelectedTrip,
            tripRefreshError = uiState.tripDetailError,
            isLoadingTickets = uiState.isLoadingTickets,
            ticketsError = uiState.ticketsError,
            currentUserId = session.userId,
        )
    }
    val viewportCoverage = remember(viewport, offlineReadiness.mapCoverage.compatibleRegions) {
        evaluateViewportCoverage(viewport, offlineReadiness.mapCoverage.compatibleRegions)
    }

    ticketChoiceTarget?.let { (bookingId, stopId) ->
        val choices = TripPlanningLogic.selectRelevantTickets(
            snapshot, ticketsByBookingId[bookingId].orEmpty(), session.userId, stopId = stopId,
        )
        if (choices.isNotEmpty()) {
            TicketChoicesDialog(
                choices = choices,
                members = uiState.tripMembersCache,
                isOnline = isOnline,
                onSelect = { choice ->
                    ticketChoiceTarget = null
                    openChosenPass(choice.booking, choice.ticketState)
                },
                onDismiss = { ticketChoiceTarget = null },
            )
        }
    }

    var lastMapFilter by remember { mutableStateOf(Triple(activeTab, visibleDates, savedFilter)) }
    LaunchedEffect(activeTab, visibleDates, savedFilter) {
        if (!activeTab.supportsMap) return@LaunchedEffect
        val next = Triple(activeTab, visibleDates, savedFilter)
        if (next != lastMapFilter) {
            val filterOrDayChanged = lastMapFilter.second != visibleDates || lastMapFilter.third != savedFilter
            if (filterOrDayChanged || savedCamera == null) {
                val targetPoints = selectedPoint?.let(::listOf) ?: fitPoints
                if (targetPoints.isNotEmpty()) focusPoints(targetPoints)
            }
            lastMapFilter = next
        }
    }

    val menuBackdrop = rememberMenuBackdrop()
    val planDates = remember(days) { days.map { it.date } }
    val memberNames = remember(uiState.tripMembersCache, snapshot.trip.owner, session) {
        val members = uiState.tripMembersCache.map { it.user }.ifEmpty {
            listOfNotNull(snapshot.trip.owner, UserSummary(session.userId, session.username, session.displayName))
                .distinctBy { it.id }
        }
        members.map { it.displayName.ifBlank { it.username } }.filter(String::isNotBlank)
    }

    fun selectPlanDay(date: String?) {
        if (selectedDayDate == date) return
        selectedDayDate = date
        selectedStopId = null
        scope.launch { itineraryListState.scrollToItem(0) }
    }


    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .menuBackdrop(menuBackdrop)
            .background(colors.canvas),
    ) {
        val isSplitPane = (maxWidth >= 700.dp || (maxHeight < 480.dp && maxWidth >= 640.dp)) && activeTab.supportsMap
        val mapVisible = isSplitPane || (uiState.mapModeActive && activeTab.supportsMap)
        val canRenderMap = styleUrl != null && renderedError == null

        val mapBackdrop = if (mapVisible && canRenderMap) rememberGlassSource() else null
        val listBackdrop = if (isSplitPane || !mapVisible) rememberGlassSource() else null
        val lensBackdrop = if (mapVisible && !isSplitPane) mapBackdrop else listBackdrop
        val canSearch = isOnline && (capabilities.places || capabilities.autocomplete || capabilities.geocoding)

        fun addPlace() {
            if (canSearch) mapSheet = MapSheet.SEARCH
            else openPlaceEditor(PlaceLocation(""), manual = true)
        }

        fun selectTab(tab: TripWorkspaceTab) {
            droppingPin = false
            tabBackStack = TripWorkspaceNav.pushTabHistory(tabBackStack, activeTab, tab)
            viewModel.selectWorkspaceTab(tab)
        }

        fun clearMapSelection() {
            if (activeTab == TripWorkspaceTab.SAVED) selectedSavedPlaceId = null else selectedStopId = null
        }

        BackHandler {
            when {
                showTripDetails -> showTripDetails = false
                selectedBookingDetailId != null -> selectedBookingDetailId = null
                droppingPin -> droppingPin = false
                mapVisible && activeSelectedMarkerId != null -> clearMapSelection()
                !isSplitPane && activeTab.supportsMap && uiState.mapModeActive -> viewModel.setMapModeActive(false)
                tabBackStack.isNotEmpty() -> {
                    val (prev, rest) = TripWorkspaceNav.popTabHistory(tabBackStack)
                    tabBackStack = rest
                    if (prev != null) viewModel.selectWorkspaceTab(prev)
                }
                activeTab != TripWorkspaceTab.PLAN && !isUndatedTrip -> viewModel.selectWorkspaceTab(TripWorkspaceTab.PLAN)
                else -> viewModel.closeTripMap()
            }
        }

        val lensClearance = if (activeTab.supportsMap && (!isSplitPane || canEdit)) 88.dp else 0.dp
        val creditsVisible = canRenderMap && attribution.isNotEmpty()
        val creditsClearance = if (!creditsVisible) 0.dp else if (density.fontScale >= 1.5f) 64.dp else 48.dp
        val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

        @Composable
        fun workspaceHeader(headerBackdrop: LayerBackdrop?) {
            TripWorkspaceHeader(
                tripTitle = snapshot.trip.title,
                tripDates = DateTimeFormatting.formatCompactRange(snapshot.trip.startDate, snapshot.trip.endDate)
                    ?: DateTimeFormatting.formatCompactRange(planDates.firstOrNull(), planDates.lastOrNull()),
                memberNames = memberNames,
                memberCount = snapshot.trip.memberCount,
                canEdit = canEdit,
                isOwner = isOwner,
                isOnline = isOnline,
                isRefreshing = uiState.isRefreshingSelectedTrip || uiState.isMutatingTrip,
                offlineStatusLabel = offlineReadiness.headerStatusLabel?.takeUnless {
                    it == "Itinerary saved" || it == "Itinerary & passes saved"
                },
                showBackButton = showBackButton,
                backdrop = headerBackdrop,
                menuBackdrop = menuBackdrop,
                onBack = viewModel::closeTripMap,
                onOpenTripInfo = { showTripDetails = true },
                onEditTrip = { viewModel.openEditTripEditor(snapshot.trip) },
                onOpenMembers = viewModel::openTripMembersSheet,
                onRefresh = {
                    viewModel.refreshSelectedTrip()
                    if (isOnline) {
                        viewModel.refreshSelectedTripTickets(autoDownloadPermitted = true)
                        viewModel.refreshTripMembersCache()
                    }
                },
                onOpenOfflineMaps = { showOfflineMaps = true },
                onDeleteTrip = { confirmTripDelete = true },
            )
            TripTabs(
                active = activeTab,
                onSelect = ::selectTab,
            )
        }

        @Composable
        fun renderMapPane(modifier: Modifier) {
            var mapTopChromeHeight by remember { mutableIntStateOf(0) }
            val topInset = if (mapTopChromeHeight > 0) with(density) { mapTopChromeHeight.toDp() } + 62.dp
                else if (isSplitPane) 108.dp else 208.dp
            val showSelectionCard = activeTab == TripWorkspaceTab.SAVED || selectedStopId != null
            Box(modifier = modifier.background(colors.canvas)) {
                if (canRenderMap) {
                    NativeTripMap(
                        styleUrl = styleUrl,
                        markers = allMapMarkers,
                        selectedId = activeSelectedMarkerId,
                        route = overlayLines,
                        camera = camera,
                        initialPoints = selectedPoint?.let(::listOf) ?: fitPoints,
                        savedCamera = savedCamera,
                        onCameraIdle = { savedCamera = it },
                        onCameraApplied = { if (camera == it) camera = null },
                        topInset = topInset,
                        bottomInset = creditsClearance + (if (!isSplitPane) lensClearance + 45.dp else 0.dp) +
                            (if (showSelectionCard) 140.dp else 12.dp),
                        dropping = droppingPin && canEdit,
                        canDrop = canEdit && capabilities.manualPins,
                        onSelect = { markerId ->
                            when {
                                markerId.startsWith("explore/") -> {
                                    markerId.substringAfter('/').toIntOrNull()?.let { idx ->
                                        exploreResults.getOrNull(idx)?.let { openPlaceEditor(it) }
                                    }
                                }
                                markerId.startsWith("saved/") -> {
                                    val pid = markerId.removePrefix("saved/")
                                    selectedSavedPlaceId = pid
                                    snapshot.savedPlaces.firstOrNull { it.id == pid }?.location?.point()?.let {
                                        focusPoints(listOf(it))
                                    }
                                }
                                markerId == "draft" || markerId == "destination" -> Unit
                                else -> {
                                    selectedStopId = markerId
                                    val cleanId = markerId.removePrefix("arrival/")
                                    snapshot.allStops.firstOrNull { it.id == cleanId }?.let { stop ->
                                        val point = if (markerId.startsWith("arrival/")) {
                                            stop.arrivalLocation.point() ?: stop.location.point()
                                        } else {
                                            stop.location.point() ?: stop.arrivalLocation.point()
                                        }
                                        if (point != null) focusPoints(listOf(point))
                                    }
                                }
                            }
                        },
                        onSelectMapPoi = { poi -> openPlaceEditor(poi) },
                        basemapAttribution = config.style.attribution,
                        backdrop = mapBackdrop,
                        appearance = mapAppearance,
                        onDrop = { pt ->
                            if (canEdit && capabilities.manualPins) {
                                openPlaceEditor(
                                    PlaceLocation("", latitude = pt.latitude, longitude = pt.longitude),
                                    manual = true,
                                )
                            }
                        },
                        onViewport = { viewport = it },
                        onError = { err ->
                            if (mapAppearance != null) fallbackStyle = true
                            else {
                                renderedError = err
                                droppingPin = false
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    val fallbackNotice = renderedError ?: when {
                        !isOnline && config == null -> "Offline - basemap settings have not been cached yet."
                        configError != null && config == null -> configError
                        config?.style?.mode == "disabled" -> "The server has disabled the basemap."
                        config != null && styleUrl == null -> "Basemap style is unavailable."
                        else -> "Loading map..."
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = colors.secondaryText,
                            modifier = Modifier.size(34.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = fallbackNotice,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText,
                        )
                        if (isOnline) {
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = {
                                fallbackStyle = false
                                renderedError = null
                                viewModel.refreshMapsConfig()
                            }) {
                                Text("Retry map")
                            }
                        }
                    }
                }

                Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().onSizeChanged { mapTopChromeHeight = it.height }) {
                        if (!isSplitPane) {
                            Column(Modifier.background(Brush.verticalGradient(listOf(
                                colors.canvas.copy(alpha = 0.96f), colors.canvas.copy(alpha = 0.78f), Color.Transparent,
                            )))) { workspaceHeader(headerBackdrop = mapBackdrop) }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .then(if (isSplitPane) Modifier.statusBarsPadding() else Modifier)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val area = searchScope.defaultArea?.label
                                ?.takeUnless { it == "Day area" || it == "Trip area" }
                                ?: destination?.name
                            val searchLabel = if (area.isNullOrBlank()) "Search map" else "Search near $area"
                            GlassControlSurface(
                                backdrop = mapBackdrop,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                onClick = if (canSearch) ({ mapSheet = MapSheet.SEARCH }) else null,
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = colors.secondaryText)
                                    Text(
                                        if (canSearch) searchLabel else "Map search unavailable",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            var toolsOpen by remember { mutableStateOf(false) }
                            Box {
                                GlassIcon(Icons.Rounded.Tune, "Map tools", mapBackdrop) { toolsOpen = true }
                                ActionMenu(toolsOpen, menuBackdrop, { toolsOpen = false }) {
                                    Text(
                                        "Map tools",
                                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    if (activeTab == TripWorkspaceTab.PLAN && planDates.isNotEmpty()) {
                                        MenuAction(
                                            if (visibleMapDates == null) "Visible days · Follow Plan" else "Visible days · ${visibleDays.size} selected",
                                            Icons.Rounded.Layers,
                                        ) {
                                            toolsOpen = false
                                            compareMapDays = true
                                        }
                                        MenuAction("Show routes", if (showRoutes) Icons.Rounded.Check else Icons.Rounded.Route) {
                                            showRoutes = !showRoutes
                                        }
                                    }
                                    if (fitPoints.isNotEmpty()) {
                                        MenuAction("Fit entire trip", Icons.Rounded.Public) {
                                            toolsOpen = false
                                            val tripPoints = if (activeTab == TripWorkspaceTab.PLAN) {
                                                snapshot.allStops.flatMap { stop ->
                                                    listOfNotNull(stop.location.point(), stop.arrivalLocation.point())
                                                }
                                            } else emptyList()
                                            focusPoints(tripPoints.ifEmpty { cameraFitPlan.allPoints.ifEmpty { fitPoints } })
                                        }
                                    }
                                    if (canEdit && capabilities.manualPins) {
                                        MenuAction(if (canRenderMap) "Drop pin" else "Enter pin coordinates", Icons.Rounded.Place) {
                                            toolsOpen = false
                                            if (canRenderMap) {
                                                droppingPin = true
                                            } else {
                                                openPlaceEditor(PlaceLocation(""), manual = true)
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = colors.divider)
                                    MenuAction("Offline maps", Icons.Rounded.CloudDone) {
                                        toolsOpen = false
                                        showOfflineMaps = true
                                    }
                                    MenuAction("Map appearance", Icons.Outlined.Map) {
                                        toolsOpen = false
                                        mapSheet = MapSheet.APPEARANCE
                                    }
                                    MenuAction("Map attribution & licenses", Icons.Rounded.Info) {
                                        toolsOpen = false
                                        showCreditsDialog = true
                                    }
                                    if (isOnline) {
                                        MenuAction("Refresh map settings", Icons.Rounded.Sync) {
                                            toolsOpen = false
                                            fallbackStyle = false
                                            renderedError = null
                                            viewModel.refreshMapsConfig()
                                        }
                                    }
                                    if (app.illuc.android.BuildConfig.DEBUG && mapAppearance != null) {
                                        val catalog = remember(context) { MapAppearanceCatalog(context) }
                                        MenuAction("Midtown test camera", Icons.Rounded.Place) {
                                            toolsOpen = false
                                            positionMap(catalog.midtownCamera(close = false), animated = false)
                                        }
                                        MenuAction("Midtown zoom in", Icons.Rounded.Place) {
                                            toolsOpen = false
                                            positionMap(catalog.midtownCamera(close = true))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        // The context selector keeps the list filter available on the map.
                        if (activeTab == TripWorkspaceTab.SAVED) {
                            var collectionMenuOpen by remember { mutableStateOf(false) }
                            val label = when (val f = savedFilter) {
                                SavedFilterSelection.All -> "All saved (${snapshot.savedPlaces.size})"
                                SavedFilterSelection.Planned -> "Planned"
                                SavedFilterSelection.Unplanned -> "Unplanned"
                                SavedFilterSelection.Unfiled -> "Unfiled"
                                is SavedFilterSelection.CustomCollection ->
                                    snapshot.collections.firstOrNull { it.id == f.collectionId }?.name ?: "Collection"
                                is SavedFilterSelection.PlaceCategory -> f.category
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .padding(horizontal = 8.dp),
                            ) {
                                GlassControlSurface(
                                    backdrop = mapBackdrop,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                                    onClick = { collectionMenuOpen = true },
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.BookmarkBorder,
                                            contentDescription = null,
                                            tint = colors.primaryText,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.primaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                ActionMenu(collectionMenuOpen, menuBackdrop, { collectionMenuOpen = false }) {
                                    MenuAction(
                                        label = "All saved (${snapshot.savedPlaces.size})",
                                        icon = if (savedFilter == SavedFilterSelection.All) Icons.Rounded.Check else Icons.Outlined.BookmarkBorder,
                                    ) {
                                        savedFilter = SavedFilterSelection.All
                                        collectionMenuOpen = false
                                    }
                                    snapshot.collections.forEach { col ->
                                        val isCurrent = savedFilter == SavedFilterSelection.CustomCollection(col.id)
                                        MenuAction(
                                            label = "${col.name} (${col.placeIds.size})",
                                            icon = if (isCurrent) Icons.Rounded.Check else Icons.Rounded.CollectionsBookmark,
                                        ) {
                                            savedFilter = SavedFilterSelection.CustomCollection(col.id)
                                            collectionMenuOpen = false
                                        }
                                    }
                                    MenuAction(
                                        label = "Planned",
                                        icon = if (savedFilter == SavedFilterSelection.Planned) Icons.Rounded.Check else Icons.Outlined.BookmarkBorder,
                                    ) {
                                        savedFilter = SavedFilterSelection.Planned
                                        collectionMenuOpen = false
                                    }
                                    MenuAction(
                                        label = "Unplanned",
                                        icon = if (savedFilter == SavedFilterSelection.Unplanned) Icons.Rounded.Check else Icons.Outlined.BookmarkBorder,
                                    ) {
                                        savedFilter = SavedFilterSelection.Unplanned
                                        collectionMenuOpen = false
                                    }
                                }
                            }
                        } else if (planDates.isNotEmpty()) {
                            var dayMenuOpen by remember { mutableStateOf(false) }
                            val dayLabel = when {
                                visibleDays.size == 1 -> DateTimeFormatting.formatMapDayPill(visibleDays.first().date)
                                visibleDays.size == days.size -> "All days"
                                else -> "${visibleDays.size} days"
                            }
                            Box(Modifier.weight(1f, fill = false).padding(end = 8.dp)) {
                                GlassControlSurface(
                                    backdrop = mapBackdrop,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    onClick = { dayMenuOpen = true },
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(17.dp), tint = colors.primaryText)
                                        Text(
                                            dayLabel, style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp), tint = colors.secondaryText)
                                    }
                                }
                                ActionMenu(dayMenuOpen, menuBackdrop, { dayMenuOpen = false }) {
                                    MenuAction("All days", if (selectedDayDate == null && visibleMapDates == null) Icons.Rounded.Check else Icons.Rounded.Layers) {
                                        dayMenuOpen = false
                                        visibleMapDates = null
                                        selectPlanDay(null)
                                    }
                                    planDates.forEach { date ->
                                        MenuAction(
                                            DateTimeFormatting.formatMapDayPill(date),
                                            if (date == selectedDayDate && visibleMapDates == null) Icons.Rounded.Check else Icons.Outlined.CalendarMonth,
                                        ) {
                                            dayMenuOpen = false
                                            visibleMapDates = null
                                            selectPlanDay(date)
                                        }
                                    }
                                }
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }

                        if (canRenderMap) {
                            BackdropGlassSurface(mapBackdrop, shape = RoundedCornerShape(24.dp)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    val position = savedCamera
                                    val tilted = (position?.tilt ?: 0.0) >= 10.0
                                    TextButton(
                                        onClick = {
                                            position?.let {
                                                positionMap(CameraPosition.Builder(it).tilt(if (tilted) 0.0 else 52.0).build())
                                            }
                                        },
                                        enabled = position != null,
                                        modifier = Modifier.size(48.dp),
                                        contentPadding = PaddingValues(0.dp),
                                    ) {
                                        Text(if (tilted) "2D" else "3D", fontWeight = FontWeight.Bold)
                                    }
                                    IconButton(
                                        onClick = { position?.let { positionMap(CameraPosition.Builder(it).bearing(0.0).build()) } },
                                        enabled = position != null,
                                        modifier = Modifier.size(48.dp),
                                    ) { Icon(Icons.Rounded.Navigation, "Reset map north", Modifier.size(20.dp)) }
                                    IconButton(
                                        onClick = ::fitVisible,
                                        enabled = fitPoints.isNotEmpty(),
                                        modifier = Modifier.size(48.dp),
                                    ) { Icon(Icons.Rounded.CenterFocusStrong, "Fit pins and route", Modifier.size(20.dp)) }
                                }
                            }
                        }
                    }

                    // Drop-pin banner if active
                    AnimatedVisibility(
                        visible = droppingPin,
                        enter = IllucMotion.expandEnter(reducedMotion),
                        exit = IllucMotion.collapseExit(reducedMotion),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        BackdropGlassSurface(
                            backdrop = mapBackdrop,
                            shape = CircleShape,
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Tap the map to drop a pin", style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { droppingPin = false }) { Text("Cancel") }
                            }
                        }
                    }

                    // Offline coverage banner when panning outside downloaded area
                    AnimatedVisibility(
                        visible = !isOnline && canRenderMap &&
                            (viewportCoverage == ViewportCoverageStatus.OUTSIDE || viewportCoverage == ViewportCoverageStatus.NO_PACKS),
                        enter = IllucMotion.expandEnter(reducedMotion),
                        exit = IllucMotion.collapseExit(reducedMotion),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        val firstPackBounds = offlineReadiness.mapCoverage.compatibleRegions
                            .firstOrNull { it.bounds != null }?.bounds
                        OfflineMapCoverageBanner(
                            status = viewportCoverage,
                            backdrop = mapBackdrop,
                            onReturnToDownloadedArea = firstPackBounds?.let { b ->
                                { focusPoints(listOf(MapPoint(b.north, b.east), MapPoint(b.south, b.west))) }
                            },
                            onOpenOfflineMaps = { showOfflineMaps = true },
                        )
                    }

                    // Explore results dismissal banner
                    AnimatedVisibility(
                        visible = exploreResults.isNotEmpty(),
                        enter = IllucMotion.expandEnter(reducedMotion),
                        exit = IllucMotion.collapseExit(reducedMotion),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        BackdropGlassSurface(
                            backdrop = mapBackdrop,
                            shape = CircleShape,
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${exploreResults.size} explore results", style = MaterialTheme.typography.labelMedium)
                                TextButton(onClick = { exploreResults = emptyList() }) { Text("Clear") }
                            }
                        }
                    }
                }

                // Attribution and the selected item float above the lens.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                ) {
                    if (showSelectionCard) MapSelectedItemCard(
                        activeTab = activeTab,
                        snapshot = snapshot,
                        days = days,
                        selectedDayDate = visibleDays.singleOrNull()?.date,
                        visibleDayCount = visibleDays.size,
                        shownStops = shownStops,
                        selectedStopId = selectedStopId,
                        dayRouteStates = uiState.dayRouteStates,
                        filteredSavedPlaces = filteredSavedPlaces,
                        selectedSavedPlaceId = selectedSavedPlaceId,
                        effectiveBookings = effectiveBookings,
                        ticketsByBookingId = ticketsByBookingId,
                        canEdit = canEdit,
                        isMutating = uiState.isMutatingTrip,
                        bottomPadding = if (isSplitPane) 8.dp else lensClearance,
                        menuBackdrop = menuBackdrop,
                        backdropSource = mapBackdrop,
                        onEditStop = viewModel::openEditStopEditor,
                        onMoveStopToDay = viewModel::openMoveStopDialog,
                        onMoveStopUp = { stop -> viewModel.reorderStopWithinDay(stop.dayDate, stop.id, moveUp = true) },
                        onMoveStopDown = { stop -> viewModel.reorderStopWithinDay(stop.dayDate, stop.id, moveUp = false) },
                        onLinkBookingForStop = { stop ->
                            viewModel.openBookingEditor(prelinkedStopId = stop.id, defaultCategory = stop.category)
                        },
                        onDeleteStop = { stop -> pendingStopDelete = stop },
                        onOpenTicketShortcut = ::openTicketShortcut,
                        onClear = ::clearMapSelection,
                        onAddSavedPlaceToDay = { place -> addPlaceToDayTarget = place },
                        onEditSavedPlace = { place -> openPlaceEditor(place.location, saved = place) },
                        onManagePlaceCollections = { place -> manageCollectionsPlace = place },
                        onUnsavePlace = { place -> pendingUnsavePlace = place },
                        onFitAll = ::fitVisible,
                        onFullJourney = if (cameraFitPlan.hasDistantEndpoints && exploreResults.isEmpty() && !droppingPin) {
                            ::fitFullJourney
                        } else null,
                        onCopiedFeedback = viewModel::showNotice,
                    )
                    if (creditsVisible) {
                        Box(
                            Modifier.fillMaxWidth().height(creditsClearance).background(colors.surface)
                                .clickable(onClickLabel = "Map credits") { showCreditsDialog = true }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                attribution.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.secondaryText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        @Composable
        fun renderListPane(modifier: Modifier) {
            var listHeaderHeightPx by remember { mutableIntStateOf(0) }
            val listHeaderHeight = if (listHeaderHeightPx > 0) {
                with(density) { listHeaderHeightPx.toDp() }
            } else {
                statusBarTop + 114.dp
            }
            val topFadeHeight = (listHeaderHeight - statusBarTop + 10.dp).coerceAtLeast(112.dp)

            Box(modifier = modifier.background(colors.canvas)) {
                AnimatedContent(
                    targetState = activeTab,
                    modifier = Modifier
                        .fillMaxSize()
                        .fadeBehindTopControls(topFadeHeight)
                        .then(if (lensClearance > 0.dp) Modifier.fadeBehindControls(96.dp) else Modifier)
                        .navigationBarsPadding()
                        .then(listBackdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier)
                        .background(colors.canvas),
                    transitionSpec = {
                        val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                        IllucMotion.tabTransition(direction = direction, reducedMotion = reducedMotion)
                    },
                    label = "Workspace tab content",
                ) { tab ->
                    when (tab) {
                        TripWorkspaceTab.PLAN -> TripItineraryTab(
                            snapshot = snapshot,
                            days = days,
                            selectedDayDate = selectedDayDate,
                            isUndated = isUndatedTrip,
                            selectedStopId = selectedStopId,
                            dayRouteStates = uiState.dayRouteStates,
                            routingNotice = when {
                                !uiState.autoRoutingEnabled -> "Automatic travel estimates are off. Open Directions from any stop."
                                config?.capabilities?.routing == false -> "Travel estimates are unavailable. Open Directions from any stop."
                                !isOnline -> "New travel estimates require a connection."
                                else -> null
                            },
                            tickets = uiState.tripTickets,
                            canEdit = canEdit,
                            isMutating = uiState.isMutatingTrip,
                            listState = itineraryListState,
                            topInset = listHeaderHeight,
                            bottomInset = lensClearance,
                            menuBackdrop = menuBackdrop,
                            onOpenMap = { stopId ->
                                selectTab(TripWorkspaceTab.PLAN)
                                if (stopId != null) {
                                    selectedStopId = stopId
                                    val cleanId = stopId.removePrefix("arrival/")
                                    snapshot.allStops.firstOrNull { it.id == cleanId }?.let { stop ->
                                        selectedDayDate = stop.dayDate
                                        val pt = if (stopId.startsWith("arrival/")) {
                                            stop.arrivalLocation.point() ?: stop.location.point()
                                        } else {
                                            stop.location.point() ?: stop.arrivalLocation.point()
                                        }
                                        if (pt != null) focusPoints(listOf(pt))
                                    }
                                }
                                viewModel.setMapModeActive(true)
                            },
                            onSetDates = { viewModel.openEditTripEditor(snapshot.trip) },
                            onGoToSaved = { selectTab(TripWorkspaceTab.SAVED) },
                            onAddStop = { dayDate ->
                                addEventDate = dayDate
                                chooseTripEvent = true
                            },
                            onStay = { viewModel.openStayEditor(stay = it) },
                            onTransport = { viewModel.openTransportEditor(transport = it) },
                            onChangeOrigin = viewModel::openDayOriginEditor,
                            onEditDay = { day -> viewModel.openDayEditor(day) },
                            onSelectStop = { stop ->
                                selectedStopId = if (selectedStopId == stop.id && !isSplitPane) null else stop.id
                                if (isSplitPane) {
                                    (stop.location.point() ?: stop.arrivalLocation.point())?.let { focusPoints(listOf(it)) }
                                }
                            },
                            onEditStop = viewModel::openEditStopEditor,
                            onMoveStopUp = { dayDate, stopId -> viewModel.reorderStopWithinDay(dayDate, stopId, moveUp = true) },
                            onMoveStopDown = { dayDate, stopId -> viewModel.reorderStopWithinDay(dayDate, stopId, moveUp = false) },
                            onMoveStopToDay = viewModel::openMoveStopDialog,
                            onDeleteStop = { stop -> pendingStopDelete = stop },
                            onLinkBookingForStop = { stop ->
                                viewModel.openBookingEditor(prelinkedStopId = stop.id, defaultCategory = stop.category)
                            },
                            onOpenTicketShortcut = ::openTicketShortcut,
                            onSetTravelMode = viewModel::setTravelLegPreference,
                            canChangeTravelMode = canEdit && isOnline,
                            keptConflictIds = uiState.keptConflictIds,
                            onKeepConflict = viewModel::keepScheduleConflict,
                            onCopiedFeedback = viewModel::showNotice,
                            modifier = Modifier.fillMaxSize(),
                        )

                        TripWorkspaceTab.SAVED -> TripSavedTab(
                            snapshot = snapshot,
                            days = days,
                            isUndated = isUndatedTrip,
                            activeFilter = savedFilter,
                            searchQuery = savedSearchQuery,
                            canEdit = canEdit,
                            isOnline = isOnline,
                            listState = savedListState,
                            topInset = listHeaderHeight,
                            bottomInset = lensClearance,
                            menuBackdrop = menuBackdrop,
                            onSetDates = { viewModel.openEditTripEditor(snapshot.trip) },
                            onFilterChange = { savedFilter = it },
                            onSearchQueryChange = { savedSearchQuery = it },
                            onOpenMap = { placeId ->
                                if (placeId != null) {
                                    selectedSavedPlaceId = placeId
                                    snapshot.savedPlaces.firstOrNull { it.id == placeId }?.location?.point()?.let {
                                        focusPoints(listOf(it))
                                    }
                                }
                                viewModel.setMapModeActive(true)
                            },
                            onAddSavedPlace = ::addPlace,
                            onEditSavedPlace = { place -> openPlaceEditor(place.location, saved = place) },
                            onAddPlaceToDay = { place -> addPlaceToDayTarget = place },
                            onJumpToStop = { stop ->
                                selectedDayDate = stop.dayDate
                                selectedStopId = stop.id
                                selectTab(TripWorkspaceTab.PLAN)
                                viewModel.setMapModeActive(false)
                            },
                            onLinkSuggestedStop = { stop, place ->
                                viewModel.linkStopToSavedPlace(stop, place.id)
                            },
                            onManagePlaceCollections = { place -> manageCollectionsPlace = place },
                            onRemoveFromCollection = { collection, place ->
                                viewModel.removePlaceFromCollection(collection, place.id)
                            },
                            onUnsavePlace = { place -> pendingUnsavePlace = place },
                            onCreateCollection = { viewModel.openCollectionEditor() },
                            onEditCollection = { collection -> viewModel.openCollectionEditor(collection) },
                            onDeleteCollection = { collection -> viewModel.deleteCollection(collection) },
                            onCopiedFeedback = viewModel::showNotice,
                            modifier = Modifier.fillMaxSize(),
                        )

                        TripWorkspaceTab.BOOKINGS -> TripBookingsTab(
                            snapshot = snapshot,
                            tickets = uiState.tripTickets,
                            members = uiState.tripMembersCache,
                            currentUserId = session.userId,
                            currentUserDisplayName = session.displayName.ifBlank { session.username },
                            activeFilter = bookingsFilter,
                            canEdit = canEdit,
                            isOnline = isOnline,
                            ticketsError = uiState.ticketsError,
                            listState = bookingsListState,
                            topInset = listHeaderHeight,
                            bottomInset = lensClearance,
                            menuBackdrop = menuBackdrop,
                            onSelectFilter = { bookingsFilter = it },
                            addHandlers = BookingAddHandlers(
                                openReservationEditor = {
                                    viewModel.openBookingEditor(defaultCategory = StopCategory.ACTIVITY)
                                },
                                openStayEditor = {
                                    viewModel.openStayEditor()
                                },
                                openTransportationEditor = {
                                    viewModel.openTransportEditor(fromBookings = true)
                                },
                                openFileOrLinkEditor = {
                                    viewModel.openTicketEditor()
                                },
                            ),
                            onStay = { viewModel.openStayEditor(stay = it) },
                            onTransport = { viewModel.openTransportEditor(transport = it) },
                            onOpenBookingDetail = { booking -> selectedBookingDetailId = booking.id },
                            onOpenTicket = { booking, ticketState ->
                                if (ticketState.ticket.isIssuerOnly) {
                                    ticketState.ticket.url?.let { openExternalWebUrl(context, it) }
                                } else {
                                    viewModel.openTicketViewer(ticketState.ticket, booking)
                                }
                            },
                            onDownloadTicket = { ticketId ->
                                viewModel.downloadTicketFile(snapshot.trip.id, ticketId, silent = false)
                            },
                            onCopiedFeedback = viewModel::showNotice,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .onSizeChanged { listHeaderHeightPx = it.height },
                ) {
                    workspaceHeader(headerBackdrop = listBackdrop)
                    if (activeTab == TripWorkspaceTab.PLAN) {
                        PlanDateStrip(planDates, selectedDayDate, planDateStripState, ::selectPlanDay)
                    }
                    uiState.tripDetailError?.let { error ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.error,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        if (isSplitPane) {
            Row(modifier = Modifier.fillMaxSize()) {
                renderListPane(
                    modifier = Modifier
                        .weight(0.47f)
                        .fillMaxHeight(),
                )
                VerticalDivider(color = colors.divider)
                renderMapPane(
                    modifier = Modifier
                        .weight(0.53f)
                        .fillMaxHeight(),
                )
            }
        } else {
            AnimatedContent(
                targetState = mapVisible,
                transitionSpec = { IllucMotion.crossfadeTransition(reducedMotion) },
                label = "List and map mode",
            ) { showMap ->
                if (showMap) {
                    renderMapPane(modifier = Modifier.fillMaxSize())
                } else {
                    renderListPane(modifier = Modifier.fillMaxSize())
                }
            }
        }

        AnimatedVisibility(
            visible = activeTab.supportsMap,
            enter = IllucMotion.dockEnter(reducedMotion),
            exit = IllucMotion.dockExit(reducedMotion),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(if (isSplitPane) 0.47f else 1f)
                .navigationBarsPadding()
                .padding(bottom = if (mapVisible && !isSplitPane) creditsClearance else 0.dp)
                .padding(12.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TripLens(
                    mapVisible = mapVisible,
                    split = isSplitPane,
                    backdrop = lensBackdrop,
                    canEdit = canEdit,
                    saved = activeTab == TripWorkspaceTab.SAVED,
                    search = canSearch,
                    onMapChange = { droppingPin = false; viewModel.setMapModeActive(it) },
                    onAction = {
                        if (activeTab == TripWorkspaceTab.SAVED) addPlace()
                        else {
                            addEventDate = selectedDayDate
                            chooseTripEvent = true
                        }
                    },
                )
            }
        }
    }

    if (chooseTripEvent) {
        AddTripEventDialog(
            onVisit = {
                chooseTripEvent = false
                viewModel.openNewStopEditor(addEventDate, it)
            },
            onStay = {
                chooseTripEvent = false
                viewModel.openStayEditor(addEventDate)
            },
            onTransport = {
                chooseTripEvent = false
                viewModel.openTransportEditor(addEventDate)
            },
            supportsTripEvents = snapshot.snapshotVersion >= 2,
            onClose = { chooseTripEvent = false },
        )
    }

    uiState.tripEventEditor?.takeIf { it.tripId == snapshot.trip.id }?.let { editor ->
        TripEventEditorSheet(
            state = editor,
            snapshot = snapshot,
            canEdit = canEdit,
            isOnline = isOnline,
            onChange = viewModel::updateTripEventDraft,
            onSave = viewModel::saveTripEvent,
            onClose = viewModel::closeTripEventEditor,
        )
    }

    // --- Confirmation Dialogs & Auxiliary Sheets ---

    if (confirmTripDelete) {
        ConfirmDestructiveDialog(
            title = "Delete trip?",
            body = "Delete \"${snapshot.trip.title}\" and all of its stops, bookings, and cached tickets on this phone?",
            confirmLabel = "Delete trip",
            onConfirm = {
                confirmTripDelete = false
                viewModel.deleteTrip(snapshot.trip)
            },
            onDismiss = { confirmTripDelete = false },
        )
    }

    pendingStopDelete?.let { stop ->
        val linkedCount = TripPlanningLogic.bookingsForStop(snapshot, stop.id).size
        ConfirmDestructiveDialog(
            title = "Delete stop?",
            body = buildString {
                append("\"${stop.title}\" will be removed from ${DateTimeFormatting.formatDayHeader(stop.dayDate)}.")
                if (linkedCount > 0) {
                    append(" Its linked booking${if (linkedCount == 1) "" else "s"} will remain in Bookings.")
                }
            },
            confirmLabel = "Delete stop",
            onConfirm = {
                pendingStopDelete = null
                viewModel.deleteStop(stop)
            },
            onDismiss = { pendingStopDelete = null },
        )
    }

    pendingUnsavePlace?.let { place ->
        ConfirmDestructiveDialog(
            title = "Unsave from trip?",
            body = "Remove \"${place.location.name}\" from Saved places and all collections? Any stops already on your itinerary will stay.",
            confirmLabel = "Unsave",
            onConfirm = {
                val target = place
                pendingUnsavePlace = null
                scope.launch {
                    when (val res = viewModel.deleteMapItem(snapshot.trip.id, target.id, snapshot.trip.revision, route = false)) {
                        is ApiResult.Success -> viewModel.showNotice("Removed \"${target.location.name}\" from Saved.")
                        is ApiResult.Failure -> viewModel.showNotice(res.error.userMessage)
                    }
                }
            },
            onDismiss = { pendingUnsavePlace = null },
        )
    }

    placeEditor?.let { draft ->
        key(draft) {
            MapPlaceDialog(
                initial = draft,
                snapshot = snapshot,
                days = days.map { it.date },
                selectedDay = selectedDayDate,
                capabilities = capabilities,
                online = isOnline,
                canEdit = canEdit,
                viewModel = viewModel,
                onClose = { placeEditor = null },
            )
        }
    }

    if (showTripDetails) {
        TripDetailsSheet(
            snapshot = snapshot,
            offlineReadiness = offlineReadiness,
            isOnline = isOnline,
            isRefreshing = uiState.isRefreshingSelectedTrip || uiState.isLoadingTickets,
            autoRoutingEnabled = uiState.autoRoutingEnabled,
            routingSupportedByServer = capabilities.routing,
            onToggleAutoRouting = viewModel::setAutoRoutingEnabled,
            onEditTrip = { viewModel.openEditTripEditor(snapshot.trip) },
            onOpenMembers = viewModel::openTripMembersSheet,
            onOpenOfflineMaps = { showOfflineMaps = true },
            onRetrySync = {
                viewModel.refreshSelectedTrip()
                if (isOnline) {
                    viewModel.refreshSelectedTripTickets(autoDownloadPermitted = true, retryFailed = true)
                    viewModel.refreshTripMembersCache()
                    viewModel.refreshMapsConfig()
                }
            },
            onRetryPasses = { viewModel.retryPendingAndFailedTickets(snapshot.trip.id) },
            onRetryMapsConfig = viewModel::refreshMapsConfig,
            onReclaimPassFiles = { viewModel.removeAllLocalTicketFilesForTrip(snapshot.trip.id) },
            onReclaimMapDownloads = {
                scope.launch {
                    try {
                        val store = OfflineTripStore(context.applicationContext)
                        store.clearTrip(session.namespaceKey, snapshot.trip.id)
                        offlineRegions = store.list(session.namespaceKey).map { it.record }
                        viewModel.showNotice("Removed offline map downloads. Trip data was kept.")
                    } catch (_: Exception) {
                        viewModel.showNotice("Offline map downloads could not be removed.")
                    } catch (_: LinkageError) {
                        viewModel.showNotice("Offline map storage is unavailable.")
                    }
                }
            },
            onDelete = { confirmTripDelete = true },
            onDismiss = { showTripDetails = false },
        )
    }

    addPlaceToDayTarget?.let { place ->
        AddSavedPlaceToDayDialog(
            place = place,
            availableDays = days.map { it.date },
            defaultDay = selectedDayDate ?: days.firstOrNull()?.date ?: DateTimeFormatting.defaultStopDayDate(snapshot, null),
            isOnline = isOnline,
            onSetDates = if (canEdit && isUndatedTrip) {
                {
                    addPlaceToDayTarget = null
                    viewModel.openEditTripEditor(snapshot.trip)
                }
            } else {
                null
            },
            onConfirm = { dayDate, category, copyNotes ->
                val target = place
                addPlaceToDayTarget = null
                scope.launch {
                    val res = viewModel.addMapPlace(
                        snapshot.trip.id,
                        target.id,
                        AddSavedPlace(
                            expectedRevision = snapshot.trip.revision,
                            dayDate = dayDate,
                            category = category.apiValue,
                            copyNotes = copyNotes,
                        ),
                    )
                    when (res) {
                        is ApiResult.Success -> viewModel.showNotice("Added \"${target.location.name}\" to ${DateTimeFormatting.formatMapDayPill(dayDate)}.")
                        is ApiResult.Failure -> viewModel.showNotice(res.error.userMessage)
                    }
                }
            },
            onDismiss = { addPlaceToDayTarget = null },
        )
    }

    manageCollectionsPlace?.let { place ->
        PlaceCollectionsSheet(
            place = place,
            collections = snapshot.collections,
            canEdit = canEdit,
            isOnline = isOnline,
            onSaveMemberships = { desiredIds -> viewModel.setPlaceCollections(place.id, desiredIds) },
            onCreateCollection = { viewModel.openCollectionEditor(initialPlaceIds = setOf(place.id)) },
            onDismiss = { manageCollectionsPlace = null },
        )
    }

    selectedBookingDetailId?.let { bookingId ->
        val booking = effectiveBookings.firstOrNull { it.id == bookingId }
        if (booking == null) {
            selectedBookingDetailId = null
        } else {
            BookingDetailSheet(
                booking = booking,
                snapshot = snapshot,
                tickets = ticketsByBookingId[booking.id].orEmpty(),
                members = uiState.tripMembersCache,
                currentUserId = session.userId,
                currentUserDisplayName = session.displayName.ifBlank { session.username },
                canEdit = canEdit,
                isOnline = isOnline,
                onJumpToStop = { stop ->
                    selectedDayDate = stop.dayDate
                    selectedStopId = stop.id
                    viewModel.selectWorkspaceTab(TripWorkspaceTab.PLAN)
                    viewModel.setMapModeActive(false)
                },
                onEditBooking = { viewModel.openBookingEditor(booking = booking) },
                onDeleteBooking = { viewModel.deleteBooking(booking) },
                onAddTicket = { viewModel.openTicketEditor(booking = booking) },
                onArchiveUnavailableTickets = { viewModel.archiveUnavailableTickets(booking.id) },
                onOpenTicket = { ticketState ->
                    if (ticketState.ticket.isIssuerOnly) {
                        ticketState.ticket.url?.let { openExternalWebUrl(context, it) }
                    } else {
                        viewModel.openTicketViewer(ticketState.ticket, booking)
                    }
                },
                onDownloadTicket = { ticket ->
                    viewModel.downloadTicketFile(snapshot.trip.id, ticket.id, silent = false)
                },
                onRemoveLocalTicket = { ticket ->
                    viewModel.removeLocalTicketFile(snapshot.trip.id, ticket.id)
                },
                onEditTicket = { ticket -> viewModel.openTicketEditor(booking = booking, existingTicket = ticket) },
                onDeleteTicket = { ticket -> viewModel.deleteTicket(ticket) },
                onCopiedFeedback = viewModel::showNotice,
                onDismiss = { selectedBookingDetailId = null },
            )
        }
    }

    if (compareMapDays) {
        AlertDialog(
            onDismissRequest = { compareMapDays = false },
            title = { Text("Visible map days") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    TextButton(onClick = { visibleMapDates = planDates }) { Text("Show all days") }
                    TextButton(onClick = { visibleMapDates = null }) { Text("Follow Plan") }
                    days.forEachIndexed { index, day ->
                        val checked = day.date in visibleDates
                        Row(
                            Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                .toggleable(value = checked, enabled = !checked || visibleDates.size > 1, onValueChange = { show ->
                                    visibleMapDates = if (show) visibleDates + day.date else visibleDates - day.date
                                }),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(checked, onCheckedChange = null, enabled = !checked || visibleDates.size > 1)
                            Surface(shape = CircleShape, color = Color(dayColor(index)), contentColor = Color.White) {
                                Text("${index + 1}", Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                            Text(DateTimeFormatting.formatMapDayPill(day.date))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { compareMapDays = false }) { Text("Done") } },
        )
    }

    mapSheet?.let { sheet ->
        ModalBottomSheet(
            onDismissRequest = { mapSheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(sheet.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                when (sheet) {
                    MapSheet.APPEARANCE -> {
                        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            MapAppearanceSettings(uiState.mapAppearance, config?.style?.mode, viewModel::setMapAppearance)
                        }
                    }
                    MapSheet.SEARCH -> {
                        Box(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                            ExplorePanel(
                                capabilities = capabilities,
                                isOnline = isOnline,
                                viewport = viewport,
                                fallback = savedCamera?.target?.let { MapPoint(it.latitude, it.longitude) }
                                    ?: searchScope.defaultArea?.center ?: destinationPoint,
                                searchScope = searchScope,
                                savedPlaces = snapshot.savedPlaces,
                                results = exploreResults,
                                onResults = { exploreResults = it },
                                viewModel = viewModel,
                                onPick = { picked ->
                                    mapSheet = null
                                    openPlaceEditor(picked)
                                },
                                onPickSaved = { saved ->
                                    mapSheet = null
                                    openPlaceEditor(saved.location, saved = saved)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showOfflineMaps) {
        OfflineMapsDialog(
            namespace = session.namespaceKey,
            snapshot = snapshot,
            days = days,
            initialDayDate = selectedDayDate,
            viewport = viewport,
            otherTripTitles = tripTitles,
            config = config,
            styleUrl = styleUrl,
            isOnline = isOnline,
            onRegionsChanged = { offlineRegions = it },
            onRetryMapsConfig = viewModel::refreshMapsConfig,
            onClose = { showOfflineMaps = false },
        )
    }

    if (showCreditsDialog) {
        AlertDialog(
            onDismissRequest = { showCreditsDialog = false },
            title = { Text("Map attribution") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Credits(attribution)
                    if (mapAppearance != null) {
                        HorizontalDivider()
                        Text("Illuc map styles", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Based on OpenFreeMap Liberty and Dark, with Illuc colors and place icons.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "Dark Matter look-and-feel: CC BY 4.0. OpenFreeMap style code: BSD-3-Clause.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    "https://github.com/hyperknot/openfreemap-styles/blob/main/styles/dark/LICENSE.md".toUri(),
                                ),
                            )
                        }) { Text("View dark style license") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCreditsDialog = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun MapSummary(title: String, count: Int, noun: String, onFit: () -> Unit, onFullJourney: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("$count $noun${if (count == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall,
                color = LocalIllucColors.current.secondaryText)
        }
        if (onFullJourney != null) {
            IconButton(onClick = onFullJourney) { Icon(Icons.Rounded.Public, "Show full journey") }
        }
        IconButton(onClick = onFit) { Icon(Icons.Rounded.CenterFocusStrong, "Fit pins and route") }
    }
}

@Composable
private fun MapSelectedItemCard(
    activeTab: TripWorkspaceTab,
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    selectedDayDate: String?,
    visibleDayCount: Int,
    shownStops: List<ItineraryStop>,
    selectedStopId: String?,
    dayRouteStates: Map<String, DayRouteState>,
    filteredSavedPlaces: List<SavedPlace>,
    selectedSavedPlaceId: String?,
    effectiveBookings: List<TripBooking>,
    ticketsByBookingId: Map<String, List<TicketWithOfflineState>>,
    canEdit: Boolean,
    isMutating: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    menuBackdrop: MenuBackdrop,
    backdropSource: LayerBackdrop? = null,
    onEditStop: (ItineraryStop) -> Unit,
    onMoveStopToDay: (ItineraryStop) -> Unit,
    onMoveStopUp: (ItineraryStop) -> Unit,
    onMoveStopDown: (ItineraryStop) -> Unit,
    onLinkBookingForStop: (ItineraryStop) -> Unit,
    onDeleteStop: (ItineraryStop) -> Unit,
    onOpenTicketShortcut: (TripBooking, List<TicketWithOfflineState>, String) -> Unit,
    onClear: () -> Unit,
    onAddSavedPlaceToDay: (SavedPlace) -> Unit,
    onEditSavedPlace: (SavedPlace) -> Unit,
    onManagePlaceCollections: (SavedPlace) -> Unit,
    onUnsavePlace: (SavedPlace) -> Unit,
    onFitAll: () -> Unit,
    onFullJourney: (() -> Unit)?,
    onCopiedFeedback: (String) -> Unit,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    val context = LocalContext.current
    val selectionKey = Triple(
        activeTab,
        if (activeTab == TripWorkspaceTab.SAVED) null else selectedStopId,
        if (activeTab == TripWorkspaceTab.SAVED) selectedSavedPlaceId else null,
    )

    BackdropGlassSurface(
        backdropSource,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(bottom = bottomPadding)
            .then(if (reducedMotion) Modifier else Modifier.animateContentSize(IllucMotion.sizeSpring())),
        shape = RoundedCornerShape(24.dp),
    ) {
        AnimatedContent(
            targetState = selectionKey,
            transitionSpec = { IllucMotion.crossfadeTransition(reducedMotion, IllucMotion.FastDurationMs) },
            label = "Map selection card",
        ) { (cardTab, cardStopId, cardSavedId) ->
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 216.dp).verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (cardTab == TripWorkspaceTab.SAVED) {
                val place = filteredSavedPlaces.firstOrNull { it.id == cardSavedId }
                if (place == null) {
                    MapSummary("Saved places", filteredSavedPlaces.size, "place", onFitAll)
                } else {
                    var menuOpen by remember(place.id) { mutableStateOf(false) }
                    val plannedStops = remember(snapshot, place.id) {
                        TripPlanningLogic.visitsForSavedPlace(snapshot, place.id)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = savedPlaceCategoryIcon(place.location),
                                    contentDescription = null,
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Text(
                            text = place.location.name,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = colors.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, "Clear selection") }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Rounded.MoreHoriz, "Saved place options", tint = colors.primaryText)
                            }
                            ActionMenu(menuOpen, menuBackdrop, { menuOpen = false }) {
                                if (canEdit) {
                                    MenuAction("Edit saved place", Icons.Outlined.Edit) {
                                        menuOpen = false
                                        onEditSavedPlace(place)
                                    }
                                    MenuAction("Collections", Icons.Rounded.CollectionsBookmark) {
                                        menuOpen = false
                                        onManagePlaceCollections(place)
                                    }
                                    MenuAction("Unsave from trip", Icons.Rounded.DeleteOutline, destructive = true) {
                                        menuOpen = false
                                        onUnsavePlace(place)
                                    }
                                }
                            }
                        }
                    }

                    val subtitle = listOfNotNull(
                        place.location.metadata?.category?.takeIf { it.isNotBlank() },
                        place.location.address?.takeIf { it.isNotBlank() && it != place.location.name },
                    ).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (canEdit) {
                            IllucActionButton(
                                onClick = { onAddSavedPlaceToDay(place) },
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            ) {
                                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (plannedStops.isEmpty()) "Add to day" else "Visit again",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        IllucActionButton(
                            onClick = { openExternalDirections(context, place.location, onCopiedFeedback) },
                            secondary = true,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                        ) {
                            Icon(Icons.Rounded.NorthEast, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Open destination",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            } else {
                val cleanSelectedId = cardStopId?.removePrefix("arrival/")
                val selectedStop = shownStops.firstOrNull { it.id == cleanSelectedId }
                    ?: if (cardStopId?.startsWith("arrival/") == true) {
                        snapshot.allStops.firstOrNull { it.id == cleanSelectedId }
                    } else null
                if (selectedStop == null) {
                    val summary = selectedDayDate?.let(DateTimeFormatting::formatDayHeader)
                        ?: if (visibleDayCount == days.size) "All days" else "$visibleDayCount days"
                    MapSummary(summary, shownStops.size, "stop", onFitAll, onFullJourney)
                } else {
                    var menuOpen by remember(selectedStop.id) { mutableStateOf(false) }
                    val dayStops = days.firstOrNull { it.date == selectedStop.dayDate }?.stops.orEmpty()
                    val stopIndex = dayStops.indexOfFirst { it.id == selectedStop.id }
                    val stopNumber = (stopIndex + 1).coerceAtLeast(1)
                    val stopBookings = remember(effectiveBookings, selectedStop.id) {
                        effectiveBookings.filter { selectedStop.id in it.stopIds }
                    }
                    val primaryBooking = stopBookings.firstOrNull()
                    val bookingTickets = primaryBooking?.let { ticketsByBookingId[it.id].orEmpty() }.orEmpty()
                    val targetLocation = if (cardStopId?.startsWith("arrival/") == true) {
                        selectedStop.arrivalLocation ?: selectedStop.location
                    } else {
                        selectedStop.location ?: selectedStop.arrivalLocation
                    }
                    val isArrivalPin = cardStopId?.startsWith("arrival/") == true
                    val selectedDayArrivals = remember(snapshot, selectedStop.dayDate) {
                        TripPlanningLogic.buildDayExtras(snapshot, selectedStop.dayDate).arrivals
                    }
                    val (precedingOrigin, precedingFromId) = if (!isArrivalPin && stopIndex == 0) {
                        val origin = TripEventPlanning.resolveDayOrigin(snapshot, selectedStop.dayDate)
                        origin.location to origin.key
                    } else if (!isArrivalPin && stopIndex > 0) {
                        TripPlanningLogic.resolvePrecedingOrigin(
                            dayDate = selectedStop.dayDate,
                            dayStops = dayStops,
                            stopIndex = stopIndex,
                            arrivalsOnDay = selectedDayArrivals,
                        )
                    } else {
                        null to null
                    }
                    val plannedMode = precedingFromId?.let { fromId ->
                        val dayRouteState = dayRouteStates[selectedStop.dayDate]
                        val connKey = DayConnectionKey(fromId, selectedStop.id)
                        dayRouteState?.legsByKey?.get(connKey)?.mode
                            ?: dayRouteState?.modeByKey?.get(connKey)?.toRouteModeOrNull()
                    } ?: app.illuc.android.data.model.RouteMode.WALKING
                    val stopDirectionsHandoff = TripPlanningLogic.buildDirectionsHandoff(
                        destination = targetLocation,
                        origin = precedingOrigin,
                        mode = plannedMode,
                    )
                    val timeRange = remember(selectedStop, snapshot.trip.homeTimeZone) {
                        DateTimeFormatting.formatStopTimeRange(
                            dayDate = selectedStop.dayDate,
                            start = selectedStop.start,
                            end = selectedStop.end,
                            fallbackTimeZone = snapshot.trip.homeTimeZone,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = colors.action,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (cardStopId?.startsWith("arrival/") == true) {
                                        if (selectedDayDate != null && selectedDayDate != selectedStop.dayDate) "A" else "${stopNumber}A"
                                    } else stopNumber.toString(),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = colors.onAction,
                                )
                            }
                        }
                        Text(
                            text = selectedStop.title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = colors.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, "Clear selection") }
                        Box {
                            IconButton(onClick = { menuOpen = true }, enabled = !isMutating) {
                                Icon(Icons.Rounded.MoreHoriz, "Stop options", tint = colors.primaryText)
                            }
                            ActionMenu(menuOpen, menuBackdrop, { menuOpen = false }) {
                                MenuAction("Fit all pins", Icons.Rounded.CenterFocusStrong) {
                                    menuOpen = false
                                    onFitAll()
                                }
                                if (canEdit) {
                                    MenuAction("Edit stop", Icons.Outlined.Edit) {
                                        menuOpen = false
                                        onEditStop(selectedStop)
                                    }
                                    MenuAction("Link booking", Icons.Rounded.Link) {
                                        menuOpen = false
                                        onLinkBookingForStop(selectedStop)
                                    }
                                    MenuAction("Move to another day", Icons.Outlined.CalendarMonth) {
                                        menuOpen = false
                                        onMoveStopToDay(selectedStop)
                                    }
                                    MenuAction("Move up", Icons.Rounded.ArrowUpward, enabled = stopIndex > 0) {
                                        menuOpen = false
                                        onMoveStopUp(selectedStop)
                                    }
                                    MenuAction("Move down", Icons.Rounded.ArrowDownward, enabled = stopIndex in 0 until dayStops.lastIndex) {
                                        menuOpen = false
                                        onMoveStopDown(selectedStop)
                                    }
                                    MenuAction("Delete stop", Icons.Rounded.DeleteOutline, destructive = true) {
                                        menuOpen = false
                                        onDeleteStop(selectedStop)
                                    }
                                }
                            }
                        }
                    }

                    val subtitle = listOfNotNull(
                        timeRange?.primary,
                        targetLocation?.address?.takeIf { it.isNotBlank() }
                            ?: targetLocation?.name?.takeIf { it.isNotBlank() && it != selectedStop.title },
                    ).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (primaryBooking != null) {
                            IllucActionButton(
                                onClick = { onOpenTicketShortcut(primaryBooking, bookingTickets, selectedStop.id) },
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ConfirmationNumber,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = if (bookingTickets.isNotEmpty()) "View ticket" else "View booking",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        if (targetLocation != null && stopDirectionsHandoff != null) {
                            IllucActionButton(
                                onClick = {
                                    openExternalDirections(
                                        context = context,
                                        location = targetLocation,
                                        onFallbackCopy = onCopiedFeedback,
                                        origin = precedingOrigin,
                                        mode = plannedMode,
                                    )
                                },
                                secondary = true,
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NorthEast,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stopDirectionsHandoff.actionLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        } else if (canEdit) {
                            IllucActionButton(
                                onClick = { onEditStop(selectedStop) },
                                secondary = true,
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            ) {
                                Icon(Icons.Rounded.Place, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Add location",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
internal fun DayPicker(days: List<String>, day: String?, includeAll: Boolean, onSelect: (String?) -> Unit) {
    if (days.isEmpty()) return
    val choices = if (includeAll) listOf(null) + days else days
    val state = rememberLazyListState()
    LaunchedEffect(day, choices) {
        val index = choices.indexOf(day)
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
    }
    val colors = LocalIllucColors.current
    val month = day ?: days.first()
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            LocalDate.parse(month).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(if (days.size == 1) "1 day" else "${days.size} days", color = colors.secondaryText)
    }
    LazyRow(
        state = state,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentPadding = PaddingValues(3.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        itemsIndexed(choices) { _, date ->
            val active = day == date
            val shape = RoundedCornerShape(19.dp)
            val reducedMotion = LocalReducedMotion.current
            val chipBg by animateColorAsState(
                targetValue = if (active) colors.action else Color.Transparent,
                animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                label = "Dialog day picker bg",
            )
            val chipInk by animateColorAsState(
                targetValue = if (active) colors.onAction else colors.primaryText,
                animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                label = "Dialog day picker ink",
            )
            Surface(
                onClick = { onSelect(date) },
                modifier = Modifier.semantics { selected = active },
                shape = shape,
                color = chipBg,
                contentColor = chipInk,
            ) {
                Column(
                    Modifier
                        .defaultMinSize(minWidth = 56.dp, minHeight = 58.dp)
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val (weekday, label) = date?.let { DateTimeFormatting.formatDayChipParts(it) } ?: ("All" to "days")
                    Text(weekday, style = MaterialTheme.typography.bodySmall)
                    Text(
                        if (date != null && date.take(7) == month.take(7)) date.takeLast(2).toInt().toString() else label,
                        style = if (date == null || date.take(7) != month.take(7)) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MapListRow(title: String, subtitle: String, onSelect: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = onSelect, modifier = Modifier.weight(1f), color = Color.Transparent) {
            Column(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 7.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
        }
        trailing()
    }
}
