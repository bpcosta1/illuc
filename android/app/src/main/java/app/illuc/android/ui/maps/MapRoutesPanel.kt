package app.illuc.android.ui.maps

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.dp
import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.ReorderDayStopsRequestDto
import app.illuc.android.data.api.SaveRoute
import app.illuc.android.data.model.*
import app.illuc.android.ui.state.IllucViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

internal data class RouteOverlay(
    val lines: List<List<List<Double>>>,
    val dashed: Boolean,
    val revision: Long?,
    val attribution: List<String> = emptyList(),
)

@Composable
internal fun RoutesPanel(
    snapshot: TripSnapshot,
    days: List<String>,
    day: String?,
    onSelectDay: (String?) -> Unit,
    online: Boolean,
    canEdit: Boolean,
    capabilities: MapCapabilities,
    viewModel: IllucViewModel,
    onOverlay: (RouteOverlay?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val locale = LocalLocale.current.platformLocale
    val revision = snapshot.trip.revision
    val tripId = snapshot.trip.id
    val stops = snapshot.days.firstOrNull { it.date == day }?.stops.orEmpty()
    val pinned = stops.filter { it.location.point() != null }
    val waypoints = stops.routeWaypoints()
    val canRoute = online && capabilities.routing && waypoints.size in 2..12
    var mode by rememberSaveable { mutableStateOf(RouteMode.WALKING) }
    var calculated by remember(day, mode, revision) { mutableStateOf<RouteResponse?>(null) }
    var savedId by remember { mutableStateOf<String?>(null) }
    var showPreview by remember(day, mode, revision) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ApiError?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var saveName by remember { mutableStateOf<String?>(null) }
    var delete by remember { mutableStateOf<SavedRoute?>(null) }
    val saved = snapshot.savedRoutes.firstOrNull { it.id == savedId }
    val points = pinned.mapNotNull { it.location.point() }
    val fallback = remember(points) { points.zipWithNext().flatMap { (a, b) -> straightLine(a, b) } }
    val preview = calculated?.optimizationPreview
    val previewOrder = preview?.let { stops.safePreviewOrder(it.order) }
        ?.takeIf { calculated?.tripRevision == revision }
    val current = saved?.route ?: if (showPreview && previewOrder != null) preview else calculated?.route
    val canPreview = canRoute && capabilities.optimizationPreview && stops.size >= 4 && pinned.size == stops.size

    LaunchedEffect(current, saved, fallback, revision) {
        onOverlay(
            if (current != null) {
                RouteOverlay(
                    current.geometry.coordinates,
                    dashed = false,
                    revision = if (saved == null) revision else null,
                    attribution = current.attribution,
                )
            } else {
                fallback.takeIf { it.isNotEmpty() }?.let { RouteOverlay(it, true, revision) }
            },
        )
    }

    fun calculate(optimize: Boolean) {
        busy = true
        error = null
        notice = null
        savedId = null
        scope.launch {
            try {
                when (val result = viewModel.calculateMapRoute(RouteRequest(mode, waypoints, tripId, revision, optimize))) {
                    is ApiResult.Success -> {
                        calculated = result.data
                        showPreview = optimize && result.data.optimizationPreview?.let { stops.safePreviewOrder(it.order) } != null
                            && result.data.tripRevision == revision
                        if (optimize && !showPreview) notice = "No faster order was available for these stops."
                    }
                    is ApiResult.Failure -> error = result.error
                }
            } finally { busy = false }
        }
    }

    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            DayPicker(days, day, includeAll = false, onSelect = {
                if (!busy) { savedId = null; onSelectDay(it); error = null; notice = null }
            })
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RouteMode.entries.forEach { option ->
                    FilterChip(
                        selected = mode == option, enabled = !busy,
                        onClick = { mode = option; savedId = null; error = null; notice = null },
                        label = { Text(option.label) },
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = canRoute && !busy, onClick = { calculate(false) }) { Text("Calculate route") }
                if (canEdit && capabilities.optimizationPreview) {
                    TextButton(enabled = canPreview && !busy, onClick = { calculate(true) }) { Text("Preview faster order") }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                points.size < 2 -> Text("Add at least two stops with coordinates to this day.")
                points.size > 12 -> Text("Routing supports up to 12 stops per day.")
                !online -> Text("Connect to calculate new routes.")
                !capabilities.routing -> Text("Routed directions are unavailable on this server.")
            }
            if (pinned.size < stops.size && points.size >= 2) {
                Text("Stops without departure coordinates are skipped. Add their coordinates to preview a different order.")
            }
            MapActionError(error, viewModel::refreshSelectedTrip)
            notice?.let { Text(it) }
        }
        if (current != null) item {
            val names = if (saved == null) pinned.map { it.title } else saved.waypoints.mapIndexed { index, waypoint ->
                snapshot.allStops.find { it.id == waypoint.stopId }?.title ?: "Waypoint ${index + 1}"
            }
            Text(saved?.name ?: if (showPreview && previewOrder != null) "Proposed order" else "${mode.label} route",
                style = MaterialTheme.typography.titleMedium)
            Text("${formatDistance(current.distanceMeters, locale)} · ${formatDuration(current.durationSeconds)}")
            current.legs.forEach { leg ->
                Text("${names.getOrNull(leg.fromIndex) ?: "Stop ${leg.fromIndex + 1}"} → " +
                    "${names.getOrNull(leg.toIndex) ?: "Stop ${leg.toIndex + 1}"} · " +
                    "${formatDistance(leg.distanceMeters, locale)} · ${formatDuration(leg.durationSeconds)}",
                    style = MaterialTheme.typography.bodySmall)
            }
            Credits(current.attribution)
            if (canEdit && saved == null && !showPreview && capabilities.savedRoutes && canRoute) {
                TextButton(enabled = !busy, onClick = { saveName = "${mode.label} route" }) { Text("Save route for offline") }
            }
        }
        if (current == null && fallback.isNotEmpty()) item {
            Text("Dashed line · straight-line distance", style = MaterialTheme.typography.titleSmall)
            points.zipWithNext().forEachIndexed { index, (a, b) ->
                Text("${pinned[index].title} → ${pinned[index + 1].title} · ${formatDistance(straightDistanceMeters(a, b), locale)}",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        if (snapshot.savedRoutes.isNotEmpty()) {
            item { Text("Saved routes", style = MaterialTheme.typography.titleMedium) }
            snapshot.savedRoutes.forEach { route ->
                item(key = route.id) {
                    MapListRow(route.name, "${route.mode.label} · ${formatDistance(route.route.distanceMeters, locale)}",
                        onSelect = { savedId = route.id; showPreview = false },
                        trailing = {
                            if (canEdit) {
                                TextButton(onClick = { delete = route }, enabled = online && !busy && capabilities.savedRoutes) { Text("Delete") }
                            }
                        })
                }
            }
        }
    }

    if (showPreview && preview != null && previewOrder != null && day != null) {
        AlertDialog(
            onDismissRequest = { showPreview = false },
            title = { Text("Apply the proposed order?") },
            text = {
                Text("The provider estimates a ${formatDuration((calculated?.route?.durationSeconds ?: 0.0) - preview.durationSeconds)} faster route. " +
                    "First, last, timed and booked stops keep their positions. Check the schedule before applying.\n\n" +
                    preview.order.mapNotNull { stops.getOrNull(it)?.title }.joinToString(" → "))
            },
            confirmButton = {
                TextButton(enabled = !busy && online, onClick = {
                    val request = ReorderDayStopsRequestDto(revision, day, previewOrder)
                    showPreview = false
                    busy = true
                    scope.launch {
                        try {
                            when (val result = viewModel.applyMapOrder(tripId, request)) {
                                is ApiResult.Success -> notice = "Itinerary order updated."
                                is ApiResult.Failure -> error = result.error
                            }
                        } finally { busy = false }
                    }
                }) { Text("Apply order") }
            },
            dismissButton = { TextButton(onClick = { showPreview = false }) { Text("Keep current order") } },
        )
    }

    saveName?.let { name ->
        AlertDialog(
            onDismissRequest = { if (!busy) saveName = null },
            title = { Text("Save route") },
            text = {
                Column {
                    OutlinedTextField(name, { saveName = it.take(200) }, label = { Text("Name") }, enabled = !busy)
                    MapActionError(error, viewModel::refreshSelectedTrip)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && canRoute && name.isNotBlank(), onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val request = SaveRoute(name.trim(), revision, RouteRequest(mode, waypoints, tripId, revision))
                            when (val result = viewModel.saveMapRoute(tripId, request)) {
                                is ApiResult.Success -> {
                                    savedId = result.data.savedRoutes.firstOrNull { route ->
                                        snapshot.savedRoutes.none { it.id == route.id }
                                    }?.id
                                    saveName = null
                                    notice = "Route saved for offline use."
                                }
                                is ApiResult.Failure -> error = result.error
                            }
                        } finally { busy = false }
                    }
                }) { Text("Save route") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { saveName = null }) { Text("Cancel") } },
        )
    }
    delete?.let { route ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text("Delete saved route?") },
            text = { Text(route.name) },
            confirmButton = {
                TextButton(onClick = {
                    delete = null
                    busy = true
                    scope.launch {
                        try {
                            when (val result = viewModel.deleteMapItem(tripId, route.id, revision, route = true)) {
                                is ApiResult.Success -> if (savedId == route.id) savedId = null
                                is ApiResult.Failure -> error = result.error
                            }
                        } finally { busy = false }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("Cancel") } },
        )
    }
}

private fun formatDistance(meters: Double, locale: Locale): String =
    if (meters < 1000) "${meters.roundToInt()} m" else String.format(locale, "%.1f km", meters / 1000)

private fun formatDuration(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt().coerceAtLeast(0)
    return when {
        minutes == 0 -> "< 1 min"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}
