package app.illuc.android.ui.maps

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import app.illuc.android.data.model.*
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.BackdropGlassSurface
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.GlassActionButton
import app.illuc.android.ui.components.GlassControlSurface
import app.illuc.android.ui.components.GlassIcon
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.components.TravelPhoto
import app.illuc.android.ui.components.controlGlass
import app.illuc.android.ui.components.fadeBehindControls
import app.illuc.android.ui.components.glassBackdrop
import app.illuc.android.ui.components.menuBackdrop
import app.illuc.android.ui.components.rememberGlassSource
import app.illuc.android.ui.components.rememberMenuBackdrop
import app.illuc.android.ui.components.stopPhoto
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import com.kyant.backdrop.backdrops.layerBackdrop
import java.time.LocalDate
import kotlin.math.abs
import org.maplibre.android.camera.CameraPosition

private enum class MapPanel(val label: String) {
    ITINERARY("Itinerary"), EXPLORE("Explore"), SAVED("Saved places"), ROUTES("Routes"),
}

private enum class SheetPosition(val fraction: Float, val description: String) {
    COLLAPSED(0f, "Collapsed"), PARTIAL(0.47f, "Partially expanded"), FULL(1f, "Expanded"),
}

private enum class WorkspaceSection(val label: String, val icon: ImageVector) {
    ITINERARY("Itinerary", Icons.Rounded.FormatListNumbered),
    PLAN("Map", Icons.Outlined.Map),
    BOOKINGS("Bookings", Icons.Outlined.ConfirmationNumber),
    TRANSPORTS("Transport", Icons.Outlined.Train),
    DETAILS("More", Icons.Rounded.MoreHoriz),
}

private val dayColors = listOf(0xff111111, 0xff373737, 0xff505050)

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
) {
    val context = LocalContext.current
    val canEdit = snapshot.trip.role.canEdit
    val isOwner = snapshot.trip.role.isOwner
    var fallbackStyle by remember(config?.style, LocalIllucColors.current.isDark) { mutableStateOf(false) }
    val styleAsset = when {
        fallbackStyle || config?.style?.mode != "openfreemap" -> null
        LocalIllucColors.current.isDark -> "map-liberty-dark.json"
        else -> "map-index-light.json"
    }
    var workspace by rememberSaveable { mutableStateOf(if (initialStopId == null) WorkspaceSection.ITINERARY else WorkspaceSection.PLAN) }
    val days = remember(snapshot) { DateTimeFormatting.buildDisplayDays(snapshot) }
    val capabilities = config?.capabilities ?: MapCapabilities()
    val styleUrl = config?.style?.resolveUrl(session.serverUrl)
    var panel by rememberSaveable { mutableStateOf(MapPanel.ITINERARY) }
    var day by rememberSaveable {
        val today = LocalDate.now().toString()
        mutableStateOf(initialDay ?: days.find { it.date == today }?.date
            ?: days.find { it.stops.isNotEmpty() }?.date ?: days.firstOrNull()?.date)
    }
    LaunchedEffect(days) {
        if (day != null && days.none { it.date == day }) day = days.firstOrNull()?.date
    }
    var sheetPosition by rememberSaveable { mutableStateOf(SheetPosition.COLLAPSED) }
    var listOnly by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(initialStopId) }
    var renderedError by remember(styleUrl, styleAsset) { mutableStateOf<String?>(null) }
    var viewport by remember { mutableStateOf<MapBounds?>(null) }
    var dropping by remember { mutableStateOf(false) }
    var placeEditor by remember { mutableStateOf<PlaceDraft?>(null) }
    var showOffline by remember { mutableStateOf(false) }
    var showCredits by remember { mutableStateOf(false) }
    var confirmTripDelete by remember { mutableStateOf(false) }
    var pendingStopDelete by remember { mutableStateOf<ItineraryStop?>(null) }
    var places by remember { mutableStateOf<List<PlaceLocation>>(emptyList()) }
    var routeOverlay by remember { mutableStateOf<RouteOverlay?>(null) }
    val activeRoute = routeOverlay?.takeIf { it.revision == null || it.revision == snapshot.trip.revision }
    val routeDay = day ?: days.firstOrNull()?.date
    val hasMap = workspace == WorkspaceSection.PLAN && styleUrl != null && renderedError == null && !listOnly
    val destination = snapshot.trip.destination
    val destinationPoint = destination.point()
    val shownStops = remember(days, day) { days.filter { day == null || it.date == day }.flatMap { it.stops } }

    val tripMarkers = remember(days, day, panel) {
        val mapDay = if (panel == MapPanel.ROUTES) routeDay else day
        days.flatMapIndexed { colorIndex, item ->
            if (mapDay != null && item.date != mapDay) emptyList()
            else item.stops.flatMapIndexed { index, stop ->
                val color = dayColors[colorIndex % dayColors.size].toInt()
                val primary = stop.location.point()
                val arrival = stop.arrivalLocation.point()
                val number = (index + 1).toString()
                listOfNotNull(
                    (primary ?: arrival)?.let { MapMarker(stop.id, number, it, color) },
                    arrival?.takeIf { primary != null && it != primary }?.let {
                        MapMarker("arrival/${stop.id}", "${number}A", it, color)
                    },
                )
            }
        }
    }
    val savedMarkers = remember(snapshot.savedPlaces) {
        snapshot.savedPlaces.mapIndexedNotNull { index, place ->
            place.location.point()?.let { MapMarker("saved/${place.id}", (index + 1).toString(), it, 0xff151515.toInt()) }
        }
    }
    val exploreMarkers = remember(places) {
        places.mapIndexedNotNull { index, place ->
            place.point()?.let { MapMarker("explore/$index", (index + 1).toString(), it, 0xff151515.toInt()) }
        }
    }
    val markers = when (panel) {
        MapPanel.SAVED -> savedMarkers
        MapPanel.EXPLORE -> exploreMarkers.ifEmpty { tripMarkers }
        else -> tripMarkers
    }
    val fallbackDestination = destinationPoint.takeUnless { panel == MapPanel.SAVED }
    val fitPoints = markers.map { it.point }.withDestinationFallback(fallbackDestination)
    val selectedPoint = markers.firstOrNull { it.id == selected }?.point
    val destinationPin = fallbackDestination?.takeIf { markers.isEmpty() }?.let {
        MapMarker("destination", "D", it, 0xff151515.toInt())
    }
    var camera by remember { mutableStateOf<CameraRequest?>(null) }
    var savedCamera by rememberSaveable { mutableStateOf<CameraPosition?>(null) }
    val placePin = placeEditor?.location?.point()?.let { MapMarker("draft", "+", it, 0xff151515.toInt()) }
    val savedDayRoute = remember(snapshot.savedRoutes, shownStops, day) {
        if (day == null) null else snapshot.savedRoutes.firstOrNull { route ->
            route.mode == RouteMode.WALKING && route.waypoints.size == shownStops.size &&
                route.waypoints.zip(shownStops).all { (pin, stop) ->
                    pin.stopId == stop.id && pin.latitude == stop.location?.latitude && pin.longitude == stop.location.longitude
                }
        }?.route
    }
    val overlayLines = when (panel) {
        MapPanel.ROUTES -> activeRoute?.lines.orEmpty()
        MapPanel.ITINERARY -> savedDayRoute?.geometry?.coordinates ?: remember(shownStops) { shownStops.directConnections() }
        else -> emptyList()
    }

    if (confirmTripDelete) ConfirmDestructiveDialog(
        title = "Delete trip?",
        body = "Delete \"${snapshot.trip.title}\" and all of its stops and booking references on the server?",
        confirmLabel = "Delete trip",
        onConfirm = { confirmTripDelete = false; viewModel.deleteTrip(snapshot.trip) },
        onDismiss = { confirmTripDelete = false },
    )
    pendingStopDelete?.let { stop -> ConfirmDestructiveDialog(
        title = "Delete stop?",
        body = "${stop.title} will be removed from ${DateTimeFormatting.formatDayHeader(stop.dayDate)}." +
            if (stop.bookings.isEmpty()) "" else " Its booking references will also be deleted.",
        confirmLabel = "Delete",
        onConfirm = { pendingStopDelete = null; viewModel.deleteStop(stop) },
        onDismiss = { pendingStopDelete = null },
    ) }

    val destinationCredits = destination?.metadata?.attribution.orEmpty().takeIf { destinationPin != null }.orEmpty()
    val attribution = remember(
        config?.style, panel, shownStops, snapshot.savedPlaces, places, activeRoute, savedDayRoute, placeEditor, destinationCredits,
    ) {
        val placeCredits = when (panel) {
            MapPanel.SAVED -> snapshot.savedPlaces.flatMap { it.location.metadata?.attribution.orEmpty() }
            MapPanel.EXPLORE -> places.flatMap { it.metadata?.attribution.orEmpty() }
            MapPanel.ITINERARY, MapPanel.ROUTES -> shownStops.flatMap { stop ->
                stop.location?.metadata?.attribution.orEmpty() + stop.arrivalLocation?.metadata?.attribution.orEmpty()
            }
        }
        (config?.style?.attribution.orEmpty() + placeCredits + destinationCredits +
            savedDayRoute?.attribution.orEmpty().takeIf { panel == MapPanel.ITINERARY }.orEmpty() +
            activeRoute?.attribution.orEmpty().takeIf { panel == MapPanel.ROUTES }.orEmpty() +
            placeEditor?.location?.metadata?.attribution.orEmpty()).distinct()
    }

    fun focus(points: List<MapPoint>) {
        if (hasMap && sheetPosition == SheetPosition.FULL) sheetPosition = SheetPosition.PARTIAL
        camera = CameraRequest(points, (camera?.sequence ?: 0) + 1)
    }

    fun fit() {
        val routePoints = overlayLines.flatten().mapNotNull { if (it.size == 2) MapPoint(it[1], it[0]) else null }
        focus(routePoints.ifEmpty { fitPoints })
    }

    var lastFilter by remember { mutableStateOf(panel to day) }
    LaunchedEffect(panel, day) {
        val filter = panel to day
        if (filter != lastFilter && (panel != MapPanel.EXPLORE || day != lastFilter.second)) {
            camera = CameraRequest(selectedPoint?.let(::listOf) ?: fitPoints, (camera?.sequence ?: 0) + 1)
        }
        lastFilter = filter
    }
    LaunchedEffect(isOnline) {
        if (isOnline) viewModel.refreshMapsConfig()
    }
    fun openPlace(place: PlaceLocation, saved: SavedPlace? = null, reverse: Boolean = false) {
        val draft = PlaceDraft(place, saved, reverse)
        dropping = false
        placeEditor = draft
        place.point()?.let { focus(listOf(it)) }
    }
    fun selectMarker(id: String) {
        when {
            id.startsWith("explore/") -> id.substringAfter('/').toIntOrNull()?.let { places.getOrNull(it) }?.let { openPlace(it) }
            id.startsWith("saved/") -> snapshot.savedPlaces.find { "saved/${it.id}" == id }?.let { openPlace(it.location, it) }
            id == "draft" -> Unit
            id == "destination" -> {
                panel = MapPanel.ITINERARY
                if (sheetPosition == SheetPosition.COLLAPSED) sheetPosition = SheetPosition.PARTIAL
            }
            else -> {
                selected = id
                panel = MapPanel.ITINERARY
                if (sheetPosition == SheetPosition.COLLAPSED) sheetPosition = SheetPosition.PARTIAL
            }
        }
    }
    BackHandler {
        when {
            dropping -> dropping = false
            hasMap && sheetPosition == SheetPosition.FULL -> sheetPosition = SheetPosition.PARTIAL
            hasMap && sheetPosition == SheetPosition.PARTIAL -> sheetPosition = SheetPosition.COLLAPSED
            workspace != WorkspaceSection.ITINERARY -> workspace = WorkspaceSection.ITINERARY
            else -> viewModel.closeTripMap()
        }
    }

    val colors = LocalIllucColors.current
    val backdrop = if (hasMap) rememberGlassSource() else null
    val sheetBackdrop = if (workspace != WorkspaceSection.PLAN ||
        (canEdit && panel == MapPanel.ITINERARY && (!hasMap || sheetPosition != SheetPosition.COLLAPSED))
    ) rememberGlassSource() else null
    val menuBackdrop = rememberMenuBackdrop()
    Box(Modifier.fillMaxSize().menuBackdrop(menuBackdrop).background(colors.canvas)) {
        val dockHeight = 84.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        // Keep the map sheet above the dock. On list tabs let rows pass behind
        // the glass, with enough trailing scroll space to reveal the final item.
        val scrollInset = if (workspace == WorkspaceSection.PLAN) 0.dp else dockHeight
        val listPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp + scrollInset)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val upperInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 64.dp
            val collapsed = 68.dp.coerceAtMost(maxHeight)
            val full = (maxHeight - upperInset - dockHeight).coerceAtLeast(collapsed)
            val travel = full - collapsed
            val travelPx = with(LocalDensity.current) { travel.toPx() }.coerceAtLeast(1f)
            var drag by remember { mutableStateOf<Float?>(null) }
            val animated by animateFloatAsState(sheetPosition.fraction, label = "Itinerary sheet")
            val fraction = drag ?: animated
            val sheetHeight = if (hasMap) collapsed + travel * fraction else full
            if (hasMap) {
                NativeTripMap(
                    styleUrl = styleUrl,
                    markers = markers + listOfNotNull(destinationPin, placePin),
                    selectedId = if (placePin != null) "draft" else selected,
                    route = overlayLines,
                    dashed = if (panel == MapPanel.ITINERARY) savedDayRoute == null else activeRoute?.dashed == true,
                    camera = camera,
                    initialPoints = selectedPoint?.let(::listOf) ?: fitPoints,
                    savedCamera = savedCamera,
                    onCameraIdle = { savedCamera = it },
                    onCameraApplied = { if (camera == it) camera = null },
                    topInset = upperInset + 86.dp,
                    bottomInset = sheetHeight + dockHeight + 78.dp,
                    dropping = dropping && canEdit,
                    canDrop = canEdit && capabilities.manualPins,
                    onSelect = ::selectMarker,
                    onSelectMapPoi = { openPlace(it) },
                    basemapAttribution = config.style.attribution,
                    backdrop = backdrop,
                    styleAsset = styleAsset,
                    onDrop = {
                        if (canEdit && capabilities.manualPins) openPlace(
                            PlaceLocation("", latitude = it.latitude, longitude = it.longitude), reverse = true,
                        )
                    },
                    onViewport = { viewport = it },
                    onError = {
                        if (styleAsset != null) fallbackStyle = true
                        else { renderedError = it; dropping = false }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (sheetPosition != SheetPosition.FULL) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .padding(bottom = sheetHeight + dockHeight + 5.dp, start = 10.dp, end = 74.dp),
                    ) {
                        if (hasMap && attribution.isNotEmpty()) {
                            val shape = RoundedCornerShape(8.dp)
                            val glass = Modifier.glassBackdrop(backdrop, shape, colors.surface.copy(alpha = 0.9f))
                            Surface(
                                onClick = { showCredits = true },
                                shape = shape,
                                color = if (glass != null) Color.Transparent else colors.surface,
                                modifier = glass ?: Modifier,
                            ) {
                                Text(
                                    attribution.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            val header = Modifier.align(Alignment.TopCenter).fillMaxWidth()
            Column(header.background(Brush.verticalGradient(listOf(
                colors.canvas.copy(alpha = 0.96f), colors.canvas.copy(alpha = 0.82f),
                if (hasMap) Color.Transparent else colors.canvas,
            )))) {
                Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        GlassIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back to trips", backdrop, viewModel::closeTripMap)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(snapshot.trip.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val status = listOfNotNull(
                                "View only".takeUnless { canEdit },
                                if (!isOnline) "Offline" else if (snapshot.lastRefreshedAt != null) "Saved offline" else null,
                            ).joinToString(" · ")
                            if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        var actions by remember { mutableStateOf(false) }
                        Box {
                            GlassIcon(Icons.Rounded.MoreHoriz, "Trip options", backdrop) { actions = true }
                            ActionMenu(actions, menuBackdrop, { actions = false }) {
                                MenuAction(if (isOwner) "Share & members" else "Trip members", Icons.Rounded.PersonAddAlt) {
                                    actions = false
                                    viewModel.openTripMembersSheet()
                                }
                                if (canEdit) MenuAction("Edit trip", Icons.Outlined.Edit) {
                                    actions = false
                                    viewModel.openEditTripEditor(snapshot.trip)
                                }
                                MenuAction("Refresh trip", Icons.Rounded.Refresh) {
                                    actions = false
                                    viewModel.refreshSelectedTrip()
                                }
                                if (hasMap && sheetPosition != SheetPosition.COLLAPSED) {
                                    MenuAction("Fit pins and route", Icons.Rounded.CenterFocusStrong) {
                                        actions = false
                                        fit()
                                    }
                                }
                                if (workspace == WorkspaceSection.PLAN && styleUrl != null && renderedError == null) {
                                    MenuAction(if (listOnly) "Show map" else "Show list", Icons.Outlined.Map) {
                                        actions = false
                                        listOnly = !listOnly
                                        dropping = false
                                    }
                                }
                                MenuAction("Offline trip map", Icons.Rounded.CloudDone) {
                                    actions = false
                                    showOffline = true
                                }
                                if (workspace == WorkspaceSection.PLAN && canEdit && capabilities.manualPins) {
                                    MenuAction(if (hasMap) "Drop a pin" else "Enter pin coordinates", Icons.Rounded.Place) {
                                        actions = false
                                        if (hasMap) {
                                            dropping = true
                                            sheetPosition = SheetPosition.COLLAPSED
                                        } else openPlace(PlaceLocation(""), reverse = true)
                                    }
                                }
                                if (isOnline) MenuAction("Refresh map settings", Icons.Rounded.Sync) {
                                    actions = false
                                    fallbackStyle = false
                                    renderedError = null
                                    viewModel.refreshMapsConfig()
                                }
                                if (isOwner) MenuAction("Delete trip", Icons.Rounded.DeleteOutline, destructive = true) {
                                    actions = false
                                    confirmTripDelete = true
                                }
                            }
                        }
                    }
                }
            }

            if (hasMap && !dropping && sheetPosition == SheetPosition.COLLAPSED) {
                Row(Modifier.align(Alignment.TopCenter).padding(top = upperInset + 8.dp, start = 16.dp, end = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassControlSurface(backdrop = backdrop, contentPadding = PaddingValues(0.dp), onClick = {
                        panel = MapPanel.EXPLORE
                        selected = null
                        sheetPosition = SheetPosition.PARTIAL
                    }, modifier = Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Search, null)
                            Text("Search places", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    GlassIcon(Icons.Rounded.CenterFocusStrong, "Fit visible pins and route", backdrop) { fit() }
                }
            }

            if (dropping && hasMap) {
                BackdropGlassSurface(
                    backdrop = backdrop,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = upperInset + 12.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Tap the map to place a pin")
                        TextButton(onClick = { dropping = false }) { Text("Cancel") }
                    }
                }
            }

            Surface(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = dockHeight - scrollInset).padding(horizontal = if (hasMap) 8.dp else 0.dp)
                    .fillMaxWidth().height(sheetHeight + scrollInset)
                    .then(if (scrollInset > 0.dp) Modifier.fadeBehindControls(112.dp) else Modifier)
                    .then(sheetBackdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier),
                shape = if (hasMap) RoundedCornerShape(22.dp) else RoundedCornerShape(0.dp),
                shadowElevation = if (hasMap) 8.dp else 0.dp,
            ) {
                Column {
                    if (hasMap) {
                        Spacer(Modifier.align(Alignment.CenterHorizontally).padding(top = 5.dp)
                            .size(34.dp, 4.dp).background(colors.divider, CircleShape))
                        Row(
                            Modifier.fillMaxWidth().height(58.dp)
                                .semantics { stateDescription = sheetPosition.description }
                                .draggable(
                                    state = rememberDraggableState { delta ->
                                        drag = ((drag ?: animated) - delta / travelPx).coerceIn(0f, 1f)
                                    },
                                    orientation = Orientation.Vertical,
                                    onDragStopped = { velocity ->
                                        val target = ((drag ?: animated) - velocity / (travelPx * 6)).coerceIn(0f, 1f)
                                        sheetPosition = SheetPosition.entries.minBy { abs(it.fraction - target) }
                                        drag = null
                                    },
                                ).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).clickable {
                                sheetPosition = if (sheetPosition == SheetPosition.COLLAPSED) SheetPosition.PARTIAL else SheetPosition.COLLAPSED
                            }) {
                                Text(if (panel == MapPanel.ITINERARY) day?.let { DateTimeFormatting.formatDayHeader(it) } ?: "All days"
                                    else panel.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (sheetPosition == SheetPosition.COLLAPSED) "Show list" else "Hide list",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (sheetPosition == SheetPosition.COLLAPSED && canEdit && panel == MapPanel.ITINERARY) {
                                GlassActionButton(onClick = { viewModel.openNewStopEditor(day) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Icon(Icons.Rounded.Add, null)
                                    Text("Add stop")
                                }
                            } else {
                                IconButton(onClick = {
                                    sheetPosition = if (sheetPosition == SheetPosition.FULL) SheetPosition.PARTIAL else SheetPosition.FULL
                                }) {
                                    if (sheetPosition == SheetPosition.FULL) Icon(Icons.Rounded.ExpandMore, "Collapse")
                                    else Icon(Icons.Rounded.ExpandLess, "Expand")
                                }
                            }
                        }
                    }
                    if (!hasMap || sheetPosition != SheetPosition.COLLAPSED || drag != null) {
                        val notice = renderedError ?: when {
                            listOnly -> null
                            !isOnline && config == null -> "Basemap settings are unavailable offline."
                            configError != null && config == null -> configError
                            config?.style?.mode == "disabled" -> "The server has disabled the basemap."
                            config != null && styleUrl == null -> "The basemap style is unavailable."
                            config == null -> "Loading map settings…"
                            else -> null
                        }
                        val tripState = viewModel.uiState.collectAsState().value
                        if (!isOnline) Text("Offline · saved trip details are available",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (tripState.isRefreshingSelectedTrip || tripState.isMutatingTrip) {
                            Text(if (tripState.isMutatingTrip) "Saving trip changes…" else "Refreshing trip…",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        tripState.tripDetailError?.let { error ->
                            Text(error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        if (workspace == WorkspaceSection.PLAN && notice != null) Text(
                            notice, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (workspace == WorkspaceSection.PLAN) {
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MapPanel.entries.forEach { option ->
                                    FilterChip(selected = panel == option, onClick = { panel = option; selected = null },
                                        label = { Text(option.label) })
                                }
                            }
                        }
                        when (workspace) {
                            WorkspaceSection.TRANSPORTS -> {
                                val transportStops = snapshot.allStops.filter {
                                    it.category == StopCategory.FLIGHT || it.category == StopCategory.TRANSIT
                                }
                                LazyColumn(contentPadding = listPadding) {
                                    if (transportStops.isEmpty()) item { Text("No transport legs yet.") }
                                    itemsIndexed(transportStops, key = { _, stop -> stop.id }) { _, stop ->
                                        val showOnMap: () -> Unit = {
                                            selected = stop.id
                                            workspace = WorkspaceSection.PLAN
                                            panel = MapPanel.ITINERARY
                                            day = stop.dayDate
                                            val point = stop.location?.point() ?: stop.arrivalLocation?.point()
                                            if (point != null) focus(listOf(point))
                                        }
                                        Surface(
                                            color = MaterialTheme.colorScheme.surface,
                                            shape = RoundedCornerShape(16.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                                        ) {
                                            Column(Modifier.padding(14.dp)) {
                                                Text(stop.title, style = MaterialTheme.typography.titleMedium)
                                                Text("${DateTimeFormatting.formatDayHeader(stop.dayDate)} · ${stop.category.label}",
                                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Spacer(Modifier.height(10.dp))
                                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text("DEPARTS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        Text(stop.start?.time ?: "Time not set", style = MaterialTheme.typography.titleSmall)
                                                        stop.location?.name?.takeIf(String::isNotBlank)?.let {
                                                            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                        }
                                                    }
                                                    Column(Modifier.weight(1f)) {
                                                        Text("ARRIVES", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        Text(stop.end?.time ?: "Time not set", style = MaterialTheme.typography.titleSmall)
                                                        stop.arrivalLocation?.name?.takeIf(String::isNotBlank)?.let {
                                                            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                        }
                                                    }
                                                }
                                                DateTimeFormatting.formatStopTimeRange(
                                                    stop.dayDate, stop.start, stop.end, snapshot.trip.homeTimeZone,
                                                )?.let { range ->
                                                    Text("${range.primary}${range.dayOffsetBadge?.let { " · $it" }.orEmpty()}${range.secondaryDetail?.let { " · $it" }.orEmpty()}",
                                                        style = MaterialTheme.typography.bodySmall)
                                                }
                                                val duration = stop.start?.let { start -> stop.end?.let { end ->
                                                    val startTime = DateTimeFormatting.parseLocalTime(start.time)
                                                    val endTime = DateTimeFormatting.parseLocalTime(end.time)
                                                    if (start.date == end.date && startTime != null && endTime != null && !endTime.isBefore(startTime)) {
                                                        java.time.Duration.between(startTime, endTime).toMinutes().let { minutes ->
                                                            if (minutes > 0) "${minutes / 60}h${if (minutes % 60 == 0L) "" else " ${minutes % 60}m"}" else null
                                                        }
                                                    } else null
                                                } }
                                                duration?.let { Text("Duration $it", style = MaterialTheme.typography.bodySmall) }
                                                TextButton(onClick = showOnMap, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Show on map") }
                                            }
                                        }
                                    }
                                }
                            }
                            WorkspaceSection.BOOKINGS -> {
                                val bookings = snapshot.allStops.flatMap { stop -> stop.bookings.map { stop to it } }
                                LazyColumn(contentPadding = listPadding) {
                                    if (bookings.isEmpty()) item { Text("No booking references yet.") }
                                    itemsIndexed(bookings, key = { _, pair -> pair.second.id }) { _, (stop, booking) ->
                                        val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
                                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                            Text(booking.referenceCode, style = MaterialTheme.typography.titleLarge, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                                            Text(listOfNotNull(booking.provider?.takeIf(String::isNotBlank), stop.title, DateTimeFormatting.formatDayHeader(stop.dayDate)).joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            TextButton(onClick = {
                                                clipboard?.setPrimaryClip(ClipData.newPlainText("Booking reference", booking.referenceCode))
                                                viewModel.showNotice("Booking reference copied.")
                                            }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Copy reference") }
                                            HorizontalDivider()
                                        }
                                    }
                                }
                            }
                            WorkspaceSection.DETAILS -> {
                                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = scrollInset).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(snapshot.trip.title, style = MaterialTheme.typography.headlineLarge)
                                    Text(listOfNotNull(
                                        DateTimeFormatting.formatDateRange(snapshot.trip.startDate, snapshot.trip.endDate),
                                        snapshot.trip.destination?.name,
                                        snapshot.trip.homeTimeZone,
                                    ).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                                    val accessSummary = if (snapshot.trip.memberCount > 1) {
                                        "Your role: ${snapshot.trip.role.label} · ${snapshot.trip.memberCount} members"
                                    } else {
                                        "Private trip · Owner"
                                    }
                                    Text(accessSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    snapshot.trip.description?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (canEdit) {
                                            GlassActionButton(secondary = true, onClick = { viewModel.openEditTripEditor(snapshot.trip) }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                                                Text("Edit trip details")
                                            }
                                        }
                                        GlassActionButton(secondary = true, onClick = { viewModel.openTripMembersSheet() }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                                            Text(if (isOwner) "Share & members" else "Trip members")
                                        }
                                    }
                                }
                            }
                            WorkspaceSection.ITINERARY -> {
                                DayPicker(days.map { it.date }, day, includeAll = true, onSelect = { day = it; selected = null })
                                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(day?.let { LocalDate.parse(it).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US) } ?: "All days",
                                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                                    GlassControlSurface(onClick = viewModel::openTripMembersSheet) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Rounded.PersonAddAlt, null, Modifier.size(18.dp))
                                            Text(if (isOwner) "Share" else "Members", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                                val scroll = rememberLazyListState()
                                LaunchedEffect(selected, shownStops) {
                                    val index = shownStops.indexOfFirst { it.id == selected?.removePrefix("arrival/") }
                                    if (index >= 0) scroll.animateScrollToItem(index)
                                }
                                LazyColumn(state = scroll, contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 84.dp + scrollInset)) {
                                    if (shownStops.isEmpty()) item {
                                        Text("No stops planned yet.", Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    itemsIndexed(shownStops, key = { _, stop -> stop.id }) { index, stop ->
                                        if (day == null && shownStops.getOrNull(index - 1)?.dayDate != stop.dayDate) {
                                            Text(DateTimeFormatting.formatDayHeader(stop.dayDate), Modifier.padding(8.dp),
                                                style = MaterialTheme.typography.titleMedium)
                                        }
                                        WorkspaceStopRow(
                                            menuBackdrop = menuBackdrop,
                                            stop = stop,
                                            number = days.firstOrNull { it.date == stop.dayDate }?.stops?.indexOf(stop)?.plus(1) ?: 1,
                                            selected = selected?.removePrefix("arrival/") == stop.id,
                                            canEdit = canEdit,
                                            actionsEnabled = !tripState.isMutatingTrip,
                                            canMoveUp = (days.firstOrNull { it.date == stop.dayDate }?.stops?.firstOrNull()?.id != stop.id),
                                            canMoveDown = (days.firstOrNull { it.date == stop.dayDate }?.stops?.lastOrNull()?.id != stop.id),
                                            onSelect = { selected = if (selected == stop.id) null else stop.id },
                                            onShowOnMap = {
                                                workspace = WorkspaceSection.PLAN
                                                panel = MapPanel.ITINERARY
                                                sheetPosition = SheetPosition.COLLAPSED
                                                listOnly = false
                                                day = stop.dayDate
                                                selected = stop.id
                                                (stop.location.point() ?: stop.arrivalLocation.point())?.let { focus(listOf(it)) }
                                            },
                                            onEdit = { viewModel.openEditStopEditor(stop) },
                                            onMoveToDay = { viewModel.openMoveStopDialog(stop) },
                                            onMoveUp = { viewModel.reorderStopWithinDay(stop.dayDate, stop.id, moveUp = true) },
                                            onMoveDown = { viewModel.reorderStopWithinDay(stop.dayDate, stop.id, moveUp = false) },
                                            onDelete = { pendingStopDelete = stop },
                                        )
                                    }
                                }
                            }
                            WorkspaceSection.PLAN -> when (panel) {
                                MapPanel.ITINERARY -> {
                                    if (destination != null && destinationPin != null) {
                                        Column(Modifier.padding(horizontal = 12.dp)) {
                                            MapListRow(
                                                title = destination.name,
                                                subtitle = destination.address?.takeIf { it != destination.name }.orEmpty(),
                                                onSelect = { focus(listOf(destinationPin.point)) },
                                            )
                                            LocationProvenance(destination)
                                        }
                                    }
                                    DayPicker(days.map { it.date }, day, includeAll = true, onSelect = { day = it; selected = null })
                                    val scroll = rememberLazyListState()
                                    LaunchedEffect(selected, shownStops) {
                                        val index = shownStops.indexOfFirst { it.id == selected?.removePrefix("arrival/") }
                                        if (index >= 0) scroll.animateScrollToItem(index)
                                    }
                                    LazyColumn(state = scroll, contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 84.dp + scrollInset)) {
                                        if (shownStops.isEmpty()) item { Text("There are no stops for this day.") }
                                        itemsIndexed(shownStops, key = { _, stop -> stop.id }) { index, stop ->
                                            if (day == null && shownStops.getOrNull(index - 1)?.dayDate != stop.dayDate) {
                                                Text(DateTimeFormatting.formatDayHeader(stop.dayDate), Modifier.padding(8.dp),
                                                    style = MaterialTheme.typography.titleMedium)
                                            }
                                            val marker = tripMarkers.firstOrNull { it.id == stop.id }
                                            val number = (days.firstOrNull { it.date == stop.dayDate }?.stops?.indexOf(stop) ?: 0) + 1
                                            val isSelected = selected?.removePrefix("arrival/") == stop.id
                                            WorkspaceStopRow(
                                                menuBackdrop = menuBackdrop,
                                                stop = stop,
                                                number = number,
                                                selected = isSelected,
                                                canEdit = canEdit,
                                                actionsEnabled = !tripState.isMutatingTrip,
                                                canMoveUp = days.firstOrNull { it.date == stop.dayDate }?.stops?.firstOrNull()?.id != stop.id,
                                                canMoveDown = days.firstOrNull { it.date == stop.dayDate }?.stops?.lastOrNull()?.id != stop.id,
                                                onSelect = { selected = stop.id; marker?.let { focus(listOf(it.point)) } },
                                                onShowOnMap = { marker?.let { focus(listOf(it.point)) } },
                                                onEdit = { viewModel.openEditStopEditor(stop) },
                                                onMoveToDay = { viewModel.openMoveStopDialog(stop) },
                                                onMoveUp = { viewModel.reorderStopWithinDay(stop.dayDate, stop.id, moveUp = true) },
                                                onMoveDown = { viewModel.reorderStopWithinDay(stop.dayDate, stop.id, moveUp = false) },
                                                onDelete = { pendingStopDelete = stop },
                                            )
                                        }
                                    }
                                }
                                MapPanel.EXPLORE -> ExplorePanel(
                                    capabilities = capabilities, isOnline = isOnline, viewport = viewport.takeIf { hasMap },
                                    fallback = selectedPoint ?: tripMarkers.firstOrNull()?.point ?: destinationPoint,
                                    results = places,
                                    onResults = {
                                        places = it
                                        val points = it.mapNotNull { place -> place.point() }
                                        if (points.isNotEmpty()) focus(points)
                                    },
                                    viewModel = viewModel, onPick = { openPlace(it) },
                                )
                                MapPanel.SAVED -> LazyColumn(contentPadding = listPadding) {
                                    if (snapshot.savedPlaces.isEmpty()) item { Text("No saved places yet.") }
                                    itemsIndexed(snapshot.savedPlaces, key = { _, place -> place.id }) { index, place ->
                                        MapListRow(
                                            title = "${index + 1}. ${place.location.name}",
                                            subtitle = place.location.address ?: place.notes.orEmpty(),
                                            onSelect = { openPlace(place.location, place) },
                                        )
                                        LocationProvenance(place.location)
                                    }
                                }
                                MapPanel.ROUTES -> RoutesPanel(
                                    snapshot, days.map { it.date }, routeDay, { day = it },
                                    isOnline, canEdit, capabilities, viewModel,
                                    onOverlay = { overlay ->
                                        routeOverlay = overlay
                                        if (overlay != null) {
                                            val points = overlay.lines.flatten().mapNotNull { p -> if (p.size == 2) MapPoint(p[1], p[0]) else null }
                                            if (points.isNotEmpty()) focus(points)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (canEdit && (workspace == WorkspaceSection.ITINERARY ||
                    (workspace == WorkspaceSection.PLAN && panel == MapPanel.ITINERARY &&
                        (!hasMap || sheetPosition != SheetPosition.COLLAPSED)))) {
                Box(Modifier.align(Alignment.BottomEnd).padding(bottom = dockHeight)) {
                    GlassActionButton(onClick = { viewModel.openNewStopEditor(day) }, backdrop = sheetBackdrop,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 48.dp)) {
                        Icon(Icons.Rounded.Add, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add stop")
                    }
                }
            }
        }
        val dockBackdrop = if (workspace == WorkspaceSection.PLAN) backdrop else sheetBackdrop
        BackdropGlassSurface(dockBackdrop, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 540.dp).fillMaxWidth(),
            shape = CircleShape) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(5.dp)) {
                val tabWidth = maxWidth / WorkspaceSection.entries.size
                val target = tabWidth * workspace.ordinal
                val offset = if (LocalReducedMotion.current) target else {
                    animateDpAsState(target, label = "Selected workspace").value
                }
                val selectionTint = if (colors.isDark) Color(0xB34C4C50) else Color(0xBFDADADD)
                val lens = Modifier.controlGlass(dockBackdrop, CircleShape, selectionTint)
                Spacer(Modifier.offset(x = offset).width(tabWidth).height(58.dp)
                    .then(lens ?: Modifier.background(colors.selected, CircleShape)))
                Row(Modifier.fillMaxWidth()) {
                    WorkspaceSection.entries.forEach { section ->
                        val active = workspace == section
                        val color = if (active) colors.action else colors.primaryText.copy(alpha = 0.79f)
                        Column(Modifier.weight(1f).clip(CircleShape)
                            .clickable {
                                workspace = section
                                dropping = false
                                if (section == WorkspaceSection.PLAN) {
                                    panel = MapPanel.ITINERARY
                                    sheetPosition = SheetPosition.COLLAPSED
                                }
                            }.semantics { this.selected = active }.height(58.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            Icon(section.icon, null, tint = color, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.height(4.dp))
                            Text(section.label, color = color, style = MaterialTheme.typography.labelSmall,
                                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.Bold else null)
                        }
                    }
                }
            }
        }
    }

    placeEditor?.let { draft ->
        key(draft) {
            MapPlaceDialog(
                draft, snapshot, days.map { it.date }, day, capabilities, isOnline, canEdit, viewModel,
                onClose = { placeEditor = null },
            )
        }
    }
    if (showOffline) {
        val offlinePoints = snapshot.allStops.flatMap { listOfNotNull(it.location.point(), it.arrivalLocation.point()) } +
            savedMarkers.map { it.point }
        val plan = remember(offlinePoints, destinationPoint) {
            planOfflineTrip(offlinePoints.withDestinationFallback(destinationPoint))
        }
        OfflineMapsDialog(session.namespaceKey, snapshot.trip.id, tripTitles, config?.style, styleUrl, plan, isOnline) {
            showOffline = false
        }
    }
    if (showCredits) AlertDialog(
        onDismissRequest = { showCredits = false },
        title = { Text("Map attribution") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Credits(attribution)
                if (styleAsset != null) {
                    HorizontalDivider()
                    Text("Index map style", style = MaterialTheme.typography.titleSmall)
                    Text("Based on OpenFreeMap Dark, using the OpenMapTiles Dark Matter look-and-feel and Liberty points of interest.",
                        style = MaterialTheme.typography.bodySmall)
                    Text("Dark Matter look-and-feel: CC BY 4.0. OpenFreeMap style code: BSD-3-Clause.",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                            "https://github.com/hyperknot/openfreemap-styles/blob/main/styles/dark/LICENSE.md".toUri()))
                    }) { Text("View dark style license") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showCredits = false }) { Text("Close") } },
    )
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
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(LocalDate.parse(month).format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.US)),
            style = MaterialTheme.typography.titleMedium)
        Text(if (days.size == 1) "1 day" else "${days.size} days", color = colors.secondaryText)
    }
    androidx.compose.foundation.lazy.LazyRow(state = state,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentPadding = PaddingValues(3.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        itemsIndexed(choices) { _, date ->
            val active = day == date
            val shape = RoundedCornerShape(19.dp)
            val glass = if (active) Modifier.controlGlass(null, shape, colors.action.copy(alpha = 0.93f)) else null
            Surface(onClick = { onSelect(date) }, modifier = Modifier.semantics { selected = active }.then(glass ?: Modifier),
                shape = shape, color = if (active && glass == null) colors.action else Color.Transparent,
                contentColor = if (active) colors.onAction else colors.primaryText) {
                Column(Modifier.defaultMinSize(minWidth = 58.dp, minHeight = 62.dp).padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    val (weekday, label) = date?.let { DateTimeFormatting.formatDayChipParts(it) } ?: ("All" to "days")
                    Text(weekday, style = MaterialTheme.typography.bodySmall)
                    Text(if (date != null && date.take(7) == month.take(7)) date.takeLast(2).toInt().toString() else label,
                        style = if (date == null || date.take(7) != month.take(7)) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium)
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

@Composable
private fun WorkspaceStopRow(
    menuBackdrop: MenuBackdrop,
    stop: ItineraryStop,
    number: Int,
    selected: Boolean,
    canEdit: Boolean,
    actionsEnabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelect: () -> Unit,
    onShowOnMap: () -> Unit,
    onEdit: () -> Unit,
    onMoveToDay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember(stop.id) { mutableStateOf(false) }
    Surface(
        color = if (selected) LocalIllucColors.current.selected else LocalIllucColors.current.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        val divider = LocalIllucColors.current.divider
        Column(Modifier.drawBehind {
            val x = 20.dp.toPx()
            val middle = size.height / 2
            val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
            if (canMoveUp) drawLine(divider, Offset(x, 0f), Offset(x, middle), 1.5.dp.toPx(), pathEffect = dash)
            if (canMoveDown) drawLine(divider, Offset(x, middle), Offset(x, size.height), 1.5.dp.toPx(), pathEffect = dash)
        }.padding(vertical = 16.dp, horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp)) {
                    Box(contentAlignment = Alignment.Center) { Text(number.toString(), style = MaterialTheme.typography.labelMedium) }
                }
                Column(Modifier.weight(1f).clickable(onClick = onSelect).padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val schedule = DateTimeFormatting.formatStopTimeRange(stop.dayDate, stop.start, stop.end)
                    val time = listOfNotNull(schedule?.primary, schedule?.dayOffsetBadge).joinToString(" ")
                    Text(time.ifBlank { stop.category.label }, style = app.illuc.android.ui.theme.TabularTimeStyle)
                    Text(stop.title, style = MaterialTheme.typography.titleMedium)
                    val location = stop.location?.address ?: stop.location?.name?.takeUnless { it == stop.title } ?: stop.arrivalLocation?.address
                    if (!location.isNullOrBlank()) Text(location, style = MaterialTheme.typography.bodySmall,
                        maxLines = if (selected) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (stop.bookings.isNotEmpty()) Text("Booked", Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
                }
                TravelPhoto(stop.stopPhoto(), Modifier.size(62.dp, 66.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onSelect))
                if (canEdit) {
                    Box {
                        androidx.compose.material3.IconButton(onClick = { menuOpen = true }, enabled = actionsEnabled) {
                            Icon(Icons.Rounded.MoreHoriz, "Stop options")
                        }
                        ActionMenu(menuOpen, menuBackdrop, { menuOpen = false }) {
                            MenuAction("Edit stop", Icons.Outlined.Edit) { menuOpen = false; onEdit() }
                            MenuAction("Move to another day", Icons.Outlined.CalendarMonth) { menuOpen = false; onMoveToDay() }
                            MenuAction("Move up", Icons.Rounded.ArrowUpward, canMoveUp) { menuOpen = false; onMoveUp() }
                            MenuAction("Move down", Icons.Rounded.ArrowDownward, canMoveDown) { menuOpen = false; onMoveDown() }
                            MenuAction("Delete stop", Icons.Rounded.DeleteOutline, destructive = true) { menuOpen = false; onDelete() }
                        }
                    }
                }
            }
            if (selected) {
                stop.notes?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                stop.bookings.forEach { booking ->
                    Text("${booking.provider?.takeIf(String::isNotBlank)?.plus(" · ").orEmpty()}${booking.referenceCode}",
                        style = MaterialTheme.typography.labelMedium, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    booking.url?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    booking.notes?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                if (stop.location.point() != null || stop.arrivalLocation.point() != null) {
                    TextButton(onClick = onShowOnMap, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Show on map") }
                }
            }
        }
    }
}
