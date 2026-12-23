package app.illuc.android.ui.maps

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.*
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.util.DateTimeFormatting
import kotlin.math.abs
import org.maplibre.android.camera.CameraPosition

private enum class MapPanel(val label: String) {
    ITINERARY("Itinerary"), EXPLORE("Explore"), SAVED("Saved places"), ROUTES("Routes"),
}

private enum class SheetPosition(val fraction: Float, val description: String) {
    COLLAPSED(0f, "Collapsed"), PARTIAL(0.47f, "Partially expanded"), FULL(1f, "Expanded"),
}

private val dayColors = listOf(0xff00695e, 0xff244d94, 0xff993650, 0xff793e20, 0xff6a408a, 0xff326020)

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
    val days = remember(snapshot) { DateTimeFormatting.buildDisplayDays(snapshot) }
    val capabilities = config?.capabilities ?: MapCapabilities()
    val styleUrl = config?.style?.resolveUrl(session.serverUrl)
    var panel by rememberSaveable { mutableStateOf(MapPanel.ITINERARY) }
    var day by rememberSaveable { mutableStateOf(initialDay) }
    var sheetPosition by rememberSaveable { mutableStateOf(SheetPosition.PARTIAL) }
    var listOnly by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(initialStopId) }
    var renderedError by remember(styleUrl) { mutableStateOf<String?>(null) }
    var viewport by remember { mutableStateOf<MapBounds?>(null) }
    var dropping by remember { mutableStateOf(false) }
    var placeEditor by remember { mutableStateOf<PlaceDraft?>(null) }
    var showOffline by remember { mutableStateOf(false) }
    var showCredits by remember { mutableStateOf(false) }
    var places by remember { mutableStateOf<List<PlaceLocation>>(emptyList()) }
    var routeOverlay by remember { mutableStateOf<RouteOverlay?>(null) }
    val activeRoute = routeOverlay?.takeIf { it.revision == null || it.revision == snapshot.trip.revision }
    val routeDay = day ?: days.firstOrNull()?.date
    val hasMap = styleUrl != null && renderedError == null && !listOnly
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
            place.location.point()?.let { MapMarker("saved/${place.id}", (index + 1).toString(), it, 0xff663962.toInt()) }
        }
    }
    val exploreMarkers = remember(places) {
        places.mapIndexedNotNull { index, place ->
            place.point()?.let { MapMarker("explore/$index", (index + 1).toString(), it, 0xff244d94.toInt()) }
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
        MapMarker("destination", "D", it, 0xff00695e.toInt())
    }
    var camera by remember { mutableStateOf<CameraRequest?>(null) }
    var savedCamera by rememberSaveable { mutableStateOf<CameraPosition?>(null) }
    val placePin = placeEditor?.location?.point()?.let { MapMarker("draft", "+", it, 0xff993650.toInt()) }
    val overlayLines = if (panel == MapPanel.ROUTES) activeRoute?.lines.orEmpty() else emptyList()

    val destinationCredits = destination?.metadata?.attribution.orEmpty().takeIf { destinationPin != null }.orEmpty()
    val attribution = remember(
        config?.style, panel, shownStops, snapshot.savedPlaces, places, activeRoute, placeEditor, destinationCredits,
    ) {
        val placeCredits = when (panel) {
            MapPanel.SAVED -> snapshot.savedPlaces.flatMap { it.location.metadata?.attribution.orEmpty() }
            MapPanel.EXPLORE -> places.flatMap { it.metadata?.attribution.orEmpty() }
            MapPanel.ITINERARY, MapPanel.ROUTES -> shownStops.flatMap { stop ->
                stop.location?.metadata?.attribution.orEmpty() + stop.arrivalLocation?.metadata?.attribution.orEmpty()
            }
        }
        (config?.style?.attribution.orEmpty() + placeCredits + destinationCredits +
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
            else -> viewModel.closeTripMap()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val upperInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 64.dp
        val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val collapsed = (64.dp + safeBottom).coerceAtMost(maxHeight)
        val full = (maxHeight - upperInset).coerceAtLeast(collapsed)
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
                dashed = activeRoute?.dashed == true,
                camera = camera,
                initialPoints = selectedPoint?.let(::listOf) ?: fitPoints,
                savedCamera = savedCamera,
                onCameraIdle = { savedCamera = it },
                onCameraApplied = { if (camera == it) camera = null },
                topInset = upperInset,
                bottomInset = sheetHeight,
                dropping = dropping,
                canDrop = capabilities.manualPins,
                onSelect = ::selectMarker,
                onSelectMapPoi = { openPlace(it) },
                basemapAttribution = config.style.attribution,
                onDrop = {
                    if (capabilities.manualPins) openPlace(
                        PlaceLocation("", latitude = it.latitude, longitude = it.longitude), reverse = true,
                    )
                },
                onViewport = { viewport = it },
                onError = { renderedError = it; dropping = false },
                modifier = Modifier.fillMaxSize(),
            )
            if (sheetPosition != SheetPosition.FULL) {
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(bottom = sheetHeight + 5.dp, start = 10.dp, end = 74.dp),
                ) {
                    if (attribution.isNotEmpty()) {
                        Surface(
                            onClick = { showCredits = true },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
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

        Surface(
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(20.dp),
            shadowElevation = if (hasMap) 3.dp else 0.dp,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = viewModel::closeTripMap) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to itinerary") }
                Column(Modifier.weight(1f)) {
                    Text("Trip map", style = MaterialTheme.typography.titleMedium)
                    Text(snapshot.trip.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (hasMap) {
                    IconButton(onClick = ::fit, enabled = fitPoints.isNotEmpty() || overlayLines.isNotEmpty()) {
                        Icon(Icons.Rounded.MyLocation, "Fit visible pins and route")
                    }
                }
                if (styleUrl != null && renderedError == null) {
                    TextButton(onClick = { listOnly = !listOnly; dropping = false }) { Text(if (listOnly) "Map" else "List") }
                }
                var actions by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { actions = true }) { Text("Options") }
                    DropdownMenu(expanded = actions, onDismissRequest = { actions = false }) {
                        DropdownMenuItem(text = { Text("Offline trip map") }, onClick = { actions = false; showOffline = true })
                        if (capabilities.manualPins) DropdownMenuItem(
                            text = { Text(if (hasMap) "Drop a pin" else "Enter pin coordinates") },
                            onClick = {
                                actions = false
                                if (hasMap) { dropping = true; sheetPosition = SheetPosition.COLLAPSED }
                                else openPlace(PlaceLocation(""), reverse = true)
                            },
                        )
                        if (isOnline) DropdownMenuItem(text = { Text("Refresh maps") }, onClick = {
                            actions = false
                            renderedError = null
                            viewModel.refreshMapsConfig()
                        })
                    }
                }
            }
        }

        if (dropping && hasMap) {
            Surface(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = upperInset + 12.dp),
                shape = RoundedCornerShape(16.dp),
                shadowElevation = 3.dp,
            ) {
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tap the map to place a pin")
                    TextButton(onClick = { dropping = false }) { Text("Cancel") }
                }
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(sheetHeight),
            shape = if (hasMap) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp) else RoundedCornerShape(0.dp),
            shadowElevation = if (hasMap) 8.dp else 0.dp,
        ) {
            Column(Modifier.navigationBarsPadding()) {
                if (hasMap) {
                    Row(
                        Modifier.fillMaxWidth().height(64.dp)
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
                        Column {
                            Box(Modifier.size(28.dp, 4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
                            Spacer(Modifier.height(6.dp))
                            Text(panel.label, style = MaterialTheme.typography.titleMedium)
                        }
                        Row {
                            if (sheetPosition != SheetPosition.COLLAPSED)
                                TextButton(onClick = { sheetPosition = SheetPosition.COLLAPSED }) { Text("Collapse") }
                            if (sheetPosition != SheetPosition.FULL)
                                TextButton(onClick = {
                                    sheetPosition = if (sheetPosition == SheetPosition.COLLAPSED) SheetPosition.PARTIAL else SheetPosition.FULL
                                }) { Text("Expand") }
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
                    if (notice != null) Text(
                        notice, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MapPanel.entries.forEach { option ->
                            FilterChip(selected = panel == option, onClick = { panel = option; selected = null },
                                label = { Text(option.label) })
                        }
                    }
                    when (panel) {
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
                            LazyColumn(state = scroll, contentPadding = PaddingValues(12.dp)) {
                                if (shownStops.isEmpty()) item { Text("There are no stops for this day.") }
                                itemsIndexed(shownStops, key = { _, stop -> stop.id }) { _, stop ->
                                    val marker = tripMarkers.firstOrNull { it.id == stop.id }
                                    val number = (days.firstOrNull { it.date == stop.dayDate }?.stops?.indexOf(stop) ?: 0) + 1
                                    val isSelected = selected?.removePrefix("arrival/") == stop.id
                                    Surface(
                                        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                                            else MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Column {
                                            MapListRow(
                                                title = "$number. ${stop.title}",
                                                subtitle = listOfNotNull(
                                                    if (day == null) DateTimeFormatting.formatDayHeader(stop.dayDate) else null,
                                                    stop.start?.time,
                                                    stop.location?.address ?: stop.location?.name ?: stop.arrivalLocation?.name,
                                                    if (marker == null) "No coordinates" else null,
                                                ).joinToString(" · "),
                                                onSelect = {
                                                    selected = stop.id
                                                    marker?.let { focus(listOf(it.point)) }
                                                },
                                                trailing = {
                                                    TextButton(onClick = { viewModel.openEditStopEditor(stop) }) { Text("Edit") }
                                                },
                                            )
                                            if (isSelected) {
                                                Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                                    listOfNotNull(stop.location, stop.arrivalLocation).distinct().forEach {
                                                        LocationProvenance(it)
                                                    }
                                                }
                                            }
                                        }
                                    }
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
                        MapPanel.SAVED -> LazyColumn(contentPadding = PaddingValues(12.dp)) {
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
                            isOnline, capabilities, viewModel,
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

    placeEditor?.let { draft ->
        key(draft) {
            MapPlaceDialog(
                draft, snapshot, days.map { it.date }, day, capabilities, isOnline, viewModel,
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
        text = { Credits(attribution) },
        confirmButton = { TextButton(onClick = { showCredits = false }) { Text("Close") } },
    )
}

@Composable
internal fun DayPicker(days: List<String>, day: String?, includeAll: Boolean, onSelect: (String?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (includeAll) FilterChip(selected = day == null, onClick = { onSelect(null) }, label = { Text("All days") })
        days.forEach { date ->
            FilterChip(selected = day == date, onClick = { onSelect(date) },
                label = { Text(DateTimeFormatting.formatDayHeader(date)) })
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
