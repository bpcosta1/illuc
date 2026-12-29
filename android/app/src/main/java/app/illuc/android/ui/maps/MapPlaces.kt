package app.illuc.android.ui.maps

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.illuc.android.data.api.*
import app.illuc.android.data.model.*
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.util.DateTimeFormatting
import kotlinx.coroutines.launch

@Composable
internal fun ExplorePanel(
    capabilities: MapCapabilities,
    isOnline: Boolean,
    viewport: MapBounds?,
    fallback: MapPoint?,
    searchScope: ResolvedTripSearchScope? = null,
    savedPlaces: List<SavedPlace> = emptyList(),
    results: List<PlaceLocation>,
    onResults: (List<PlaceLocation>) -> Unit,
    viewModel: IllucViewModel,
    onPick: (PlaceLocation) -> Unit,
    onPickSaved: ((SavedPlace) -> Unit)? = null,
) {
    var category by remember { mutableStateOf(ExploreCategory.SIGHTS) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val effectiveFallback = searchScope?.defaultArea?.center ?: fallback

    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (isOnline && (capabilities.autocomplete || capabilities.geocoding)) item(key = "address") {
            LocationSearch(
                capabilities = capabilities,
                lookup = viewModel::mapLookup,
                onSelect = onPick,
                bias = effectiveFallback,
                scope = searchScope,
                viewport = viewport,
                savedPlaces = savedPlaces,
                onSelectSaved = onPickSaved,
            )
        }
        if (!isOnline || !capabilities.places) item(key = "status") {
            Text(if (!isOnline) "Connect to the internet to look up places." else "Explore categories are unavailable on this server.")
        }
        if (isOnline && capabilities.places) item(key = "category") {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExploreCategory.entries.forEach { option ->
                        FilterChip(
                            selected = option == category, enabled = !busy,
                            onClick = { category = option; searched = false; error = null; onResults(emptyList()) },
                            label = { Text(option.label) },
                        )
                    }
                }
                var query by remember { mutableStateOf("") }
                OutlinedTextField(
                    value = query, onValueChange = { query = it.take(160) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("Place name or type") },
                )
                fun search(area: Boolean) {
                    val queries = if (area && viewport != null) viewport.exploreParameters()
                        else fallback?.let { listOf(it.apiParameters() + ("radiusMeters" to "2500")) }.orEmpty()
                    if (queries.isEmpty()) {
                        error = "Zoom in to search this area."
                        return
                    }
                    busy = true
                    error = null
                    onResults(emptyList())
                    val term = query.trim().takeIf { it.length >= 2 }?.let { mapOf("q" to it) }.orEmpty()
                    scope.launch {
                        try {
                            val all = mutableListOf<PlaceLocation>()
                            for (parameters in queries) {
                                when (val result = viewModel.mapLookup(MapLookup.EXPLORE, parameters + term + ("category" to category.value))) {
                                    is ApiResult.Success -> all += result.data
                                    is ApiResult.Failure -> error = result.error.userMessage
                                }
                            }
                            searched = true
                            onResults(all.distinctBy { it.metadata?.sourceId ?: "${it.name}/${it.latitude}/${it.longitude}" })
                        } finally {
                            busy = false
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(enabled = !busy && fallback != null, onClick = { search(false) }) { Text("Search nearby") }
                    FilledTonalButton(enabled = !busy && viewport != null, onClick = { search(true) }) { Text("Search this area") }
                }
                if (busy) Text("Searching…")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (searched && !busy && error == null && results.isEmpty()) Text("No places found in this area.")
            }
        }
        if (results.isNotEmpty()) item(key = "credits") { Credits(results.flatMap { it.metadata?.attribution.orEmpty() }) }
        itemsIndexed(results) { index, place ->
            MapListRow("${index + 1}. ${place.name}", place.address.orEmpty(), { onPick(place) })
        }
    }
}

internal data class PlaceDraft(
    val location: PlaceLocation,
    val saved: SavedPlace?,
    val manual: Boolean,
    val nearbyMeters: Double? = null,
)

@Composable
internal fun MapPlaceDialog(
    initial: PlaceDraft,
    snapshot: TripSnapshot,
    days: List<String>,
    selectedDay: String?,
    capabilities: MapCapabilities,
    online: Boolean,
    canEdit: Boolean,
    viewModel: IllucViewModel,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var location by remember { mutableStateOf(initial.location) }
    var name by remember { mutableStateOf(location.name) }
    var address by remember { mutableStateOf(location.address.orEmpty()) }
    var latitude by remember { mutableStateOf(location.latitude?.toString().orEmpty()) }
    var longitude by remember { mutableStateOf(location.longitude?.toString().orEmpty()) }
    var notes by remember { mutableStateOf(initial.saved?.notes.orEmpty()) }
    var day by remember { mutableStateOf(selectedDay ?: days.firstOrNull() ?: DateTimeFormatting.defaultStopDayDate(snapshot, null)) }
    var copyNotesToStop by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ApiError?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var detailsFetched by remember { mutableStateOf(location.metadata?.enrichment != null) }
    var loadingDetails by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val saved = initial.saved

    LaunchedEffect(initial.location, capabilities.placeDetails, online) {
        val sourceId = initial.location.metadata?.sourceId
        val initialPoint = initial.location.point()
        val canAutoFetch = !initial.manual &&
            saved == null &&
            capabilities.placeDetails &&
            online &&
            !detailsFetched &&
            (sourceId != null || (initialPoint != null && initial.location.name.isNotBlank()))
        if (!canAutoFetch) return@LaunchedEffect
        loadingDetails = true
        try {
            val response = if (sourceId != null) {
                viewModel.mapPlaceDetail(sourceId = sourceId)
            } else {
                viewModel.mapPlaceDetail(
                    name = initial.location.name,
                    latitude = initialPoint?.latitude,
                    longitude = initialPoint?.longitude,
                )
            }
            if (response is ApiResult.Success) {
                val detail = response.data
                val mergedAttribution = (location.metadata?.attribution.orEmpty() + detail.metadata?.attribution.orEmpty()).distinct()
                val mergedMeta = (detail.metadata ?: location.metadata)?.copy(
                    category = detail.metadata?.category ?: location.metadata?.category,
                    timeZone = detail.metadata?.timeZone ?: location.metadata?.timeZone,
                    source = detail.metadata?.source ?: location.metadata?.source,
                    sourceId = detail.metadata?.sourceId ?: location.metadata?.sourceId,
                    attribution = mergedAttribution,
                    enrichment = detail.metadata?.enrichment ?: location.metadata?.enrichment,
                )
                location = location.copy(
                    name = detail.name.ifBlank { location.name },
                    address = detail.address ?: location.address,
                    latitude = detail.latitude ?: location.latitude,
                    longitude = detail.longitude ?: location.longitude,
                    metadata = mergedMeta,
                )
                name = location.name
                address = location.address.orEmpty()
                latitude = location.latitude?.toString().orEmpty()
                longitude = location.longitude?.toString().orEmpty()
            }
            detailsFetched = true
        } finally {
            loadingDetails = false
        }
    }
    val current = location.copy(
        name = name.trim(),
        address = address.trim().ifBlank { null },
        latitude = latitude.toDoubleOrNull(),
        longitude = longitude.toDoubleOrNull(),
    )
    val point = current.point()
    val canWrite = canEdit && online && !busy && point != null && name.isNotBlank()
    val dirty = saved != null && (current != saved.location || notes.trim().ifBlank { null } != saved.notes)
    var revision by remember { mutableLongStateOf(snapshot.trip.revision) }
    var awaitingReload by remember { mutableStateOf(false) }
    var latestPlace by remember { mutableStateOf(initial.saved) }

    LaunchedEffect(snapshot.trip.revision, awaitingReload) {
        if (awaitingReload && snapshot.trip.revision > revision) {
            revision = snapshot.trip.revision
            awaitingReload = false
            val refreshed = snapshot.savedPlaces.firstOrNull { it.id == saved?.id }
            latestPlace = refreshed
            if (saved != null && refreshed == null) {
                info = "This saved place was deleted on another device."
            } else {
                info = "Latest trip loaded. Review your edits before trying again."
                error = null
            }
        }
    }

    val available = saved == null || latestPlace != null
    val tripId = snapshot.trip.id

    fun mutate(message: String, request: suspend () -> ApiResult<TripSnapshot>) {
        busy = true
        error = null
        scope.launch {
            try {
                when (val response = request()) {
                    is ApiResult.Failure -> error = response.error
                    is ApiResult.Success -> { viewModel.showNotice(message); onClose() }
                }
            } finally { busy = false }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(if (initial.manual) "New pin" else if (saved != null) "Saved place" else "Place details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canEdit && (initial.manual || saved != null)) {
                    OutlinedTextField(name, { name = it.take(200) }, label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !busy)
                    OutlinedTextField(address, { address = it.take(500) }, label = { Text("Address") },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy)
                } else {
                    Text(name, style = MaterialTheme.typography.titleLarge)
                    if (address.isNotBlank() && address != name) Text(address)
                }
                if (initial.manual && initial.location.point() == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(latitude, { latitude = it; location = location.copy(metadata = null) },
                            label = { Text("Latitude") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = !busy)
                        OutlinedTextField(longitude, { longitude = it; location = location.copy(metadata = null) },
                            label = { Text("Longitude") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = !busy)
                    }
                    if ((latitude.isNotBlank() || longitude.isNotBlank()) && point == null) {
                        Text("Use latitude −90 to 90 and longitude −180 to 180.", color = MaterialTheme.colorScheme.error)
                    }
                } else if (point != null) {
                    Text("${point.latitude}, ${point.longitude}", style = MaterialTheme.typography.bodySmall)
                }
                initial.nearbyMeters?.let { meters ->
                    val locale = LocalLocale.current.platformLocale
                    val distance = if (meters < 1000) "${meters.toInt()} m"
                        else String.format(locale, "%.1f km", meters / 1000)
                    Text("$distance straight-line from the nearest visible stop", style = MaterialTheme.typography.bodySmall)
                }
                LocationProvenance(location)
                if (loadingDetails) {
                    Text("Loading place details…", style = MaterialTheme.typography.bodySmall)
                }
                PlaceEnrichmentSection(
                    enrichment = location.metadata?.enrichment,
                    placeName = location.name,
                    online = online,
                )
                location.metadata?.timeZone?.let { Text("Suggested time zone · $it") }
                if (initial.manual && point != null && capabilities.reverseGeocoding && online) {
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        error = null
                        info = null
                        scope.launch {
                            try {
                                when (val result = viewModel.mapLookup(MapLookup.REVERSE, point.apiParameters())) {
                                    is ApiResult.Failure -> error = result.error
                                    is ApiResult.Success -> {
                                        val match = result.data.firstOrNull()
                                        if (match == null) info = "No address or time zone was found."
                                        else {
                                            if (address.isBlank()) address = match.address ?: match.name
                                            location = location.copy(metadata = match.metadata?.copy(sourceId = null))
                                        }
                                    }
                                }
                            } finally { busy = false }
                        }
                    }) { Text("Look up address and time zone") }
                }
                val sourceId = initial.location.metadata?.sourceId
                if (sourceId != null && capabilities.placeDetails && online && !detailsFetched && !loadingDetails && saved == null) {
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                when (val response = viewModel.mapPlaceDetail(sourceId = sourceId)) {
                                    is ApiResult.Success -> {
                                        location = response.data
                                        name = location.name
                                        address = location.address.orEmpty()
                                        latitude = location.latitude?.toString().orEmpty()
                                        longitude = location.longitude?.toString().orEmpty()
                                        detailsFetched = true
                                    }
                                    is ApiResult.Failure -> error = response.error
                                }
                            } finally { busy = false }
                        }
                    }) { Text("Load provider details") }
                }
                if (canEdit && (capabilities.savedPlaces || saved != null)) {
                    OutlinedTextField(
                        notes,
                        { notes = it.take(10_000) },
                        label = { Text("Saved place notes (shared with trip)") },
                        supportingText = { Text("Separate from any itinerary visit notes.") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    )
                } else if (notes.isNotBlank()) {
                    Text(notes, style = MaterialTheme.typography.bodyMedium)
                }
                if (canEdit) {
                    Text("Itinerary day", style = MaterialTheme.typography.titleSmall)
                    DayPicker(days.ifEmpty { listOf(day) }, day, includeAll = false, onSelect = { day = it ?: day })
                    if (saved != null && !saved.notes.isNullOrBlank()) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(checked = copyNotesToStop, onCheckedChange = { copyNotesToStop = it })
                            Text("Copy saved note to this visit", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    TextButton(enabled = canWrite && !dirty && available && (saved == null || capabilities.savedPlaces), onClick = {
                        if (saved == null) {
                            onClose()
                            viewModel.openStopFromMap(day, current)
                        } else {
                            mutate("Place added to itinerary.") {
                                viewModel.addMapPlace(
                                    tripId,
                                    saved.id,
                                    AddSavedPlace(revision, day, copyNotes = copyNotesToStop),
                                )
                            }
                        }
                    }) { Text(if (saved == null) "Add to day..." else "Add to day") }
                    if (dirty) Text("Save your place edits before adding it to a day.", style = MaterialTheme.typography.bodySmall)
                    if (saved != null && capabilities.savedPlaces) TextButton(enabled = online && !busy && available, onClick = { confirmDelete = true }) { Text("Unsave from trip") }
                    if (!online) Text("Connect to the server to save changes.")
                }
                info?.let { Text(it) }
                MapActionError(error) {
                    awaitingReload = true
                    viewModel.refreshSelectedTrip()
                }
            }
        },
        confirmButton = {
            if (canEdit && capabilities.savedPlaces) TextButton(
                enabled = canWrite && available && (saved == null || dirty),
                onClick = {
                    mutate("Place saved.") {
                        viewModel.writeMapPlace(tripId, saved?.id, WriteSavedPlace(revision, current, notes.trim().ifBlank { null }))
                    }
                },
            ) { Text(if (busy) "Saving…" else "Save place") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Close") } },
    )

    if (confirmDelete && saved != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete saved place?") },
        text = { Text(saved.location.name) },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                mutate("Saved place deleted.") { viewModel.deleteMapItem(tripId, saved.id, revision, route = false) }
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
internal fun MapActionError(error: ApiError?, reload: () -> Unit) {
    if (error == null) return
    Text(error.userMessage, color = MaterialTheme.colorScheme.error)
    if (error is ApiError.StaleRevision) TextButton(onClick = reload) { Text("Reload latest trip") }
}
