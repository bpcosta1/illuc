package app.illuc.android.ui.maps

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.ui.components.SolidIconButton
import kotlinx.coroutines.delay

@Composable
internal fun LocationSearch(
    capabilities: MapCapabilities,
    lookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onSelect: (PlaceLocation) -> Unit,
    bias: MapPoint? = null,
    scope: ResolvedTripSearchScope? = null,
    viewport: MapBounds? = null,
    savedPlaces: List<SavedPlace> = emptyList(),
    onSelectSaved: ((SavedPlace) -> Unit)? = null,
    initialScope: ActiveSearchScope? = null,
    onBookmarks: (() -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var submission by remember { mutableIntStateOf(0) }
    var committed by remember { mutableStateOf(false) }
    var providerResults by remember { mutableStateOf<List<PlaceLocation>>(emptyList()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var searchedEmpty by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    val defaultScopeId = scope?.defaultArea?.id.orEmpty()
    var overrideScope by remember(defaultScopeId) { mutableStateOf(initialScope) }

    val fallbackArea = remember(scope?.defaultArea, bias) {
        scope?.defaultArea ?: bias?.let {
            SearchScopeArea(
                id = "bias:${it.latitude},${it.longitude}",
                label = "Trip area",
                center = it,
                bounds = SearchScopeResolver.boundsAroundPoint(it),
                kind = SearchScopeKind.DESTINATION,
            )
        }
    }
    val effectiveScope = overrideScope ?: fallbackArea?.let { ActiveSearchScope.Area(it) } ?: ActiveSearchScope.Anywhere
    val activeArea = (effectiveScope as? ActiveSearchScope.Area)?.area
    val cityChoices = scope?.cityOptions?.takeIf { it.isNotEmpty() } ?: listOfNotNull(fallbackArea)
    val showScopeControls = (capabilities.autocomplete || capabilities.geocoding) &&
        (scope != null || viewport != null || fallbackArea != null)

    val trimmedQuery = query.trim()
    val canSearch = trimmedQuery.length >= 2 && (capabilities.geocoding || capabilities.autocomplete)

    LaunchedEffect(trimmedQuery, submission, capabilities, effectiveScope) {
        providerResults = emptyList()
        errorMessage = null
        searchedEmpty = false
        busy = false
        if (trimmedQuery.length < 2) return@LaunchedEffect
        val type = if (committed && capabilities.geocoding) {
            MapLookup.GEOCODE
        } else if (capabilities.autocomplete) {
            MapLookup.AUTOCOMPLETE
        } else if (committed && capabilities.geocoding) {
            MapLookup.GEOCODE
        } else {
            return@LaunchedEffect
        }
        if (type == MapLookup.AUTOCOMPLETE) delay(300)
        busy = true
        val params = buildMap {
            put("q", trimmedQuery)
            put("limit", "8")
            if (activeArea != null) {
                putAll(activeArea.apiParameters())
            }
        }
        when (val result = lookup(type, params)) {
            is ApiResult.Success -> {
                providerResults = result.data
                searchedEmpty = result.data.isEmpty()
            }
            is ApiResult.Failure -> {
                errorMessage = result.error.userMessage
                searchedEmpty = false
            }
        }
        busy = false
    }

    val submit = {
        focus.clearFocus()
        committed = true
        submission += 1
    }

    val mergedOptions = remember(savedPlaces, providerResults, trimmedQuery, activeArea) {
        if (trimmedQuery.isEmpty()) {
            emptyList()
        } else {
            SearchScopeResolver.mergeSavedAndProviderResults(
                savedPlaces = savedPlaces,
                providerResults = providerResults,
                query = trimmedQuery,
                scopeCenter = activeArea?.center,
            )
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it.take(160)
                committed = false
            },
            placeholder = {
                Text(
                    if (activeArea != null) "Search near ${activeArea.label}" else "Search anywhere",
                )
            },
            leadingIcon = {
                IconButton(onClick = submit, enabled = canSearch && !busy) {
                    Icon(Icons.Rounded.Search, "Search places")
                }
            },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (canSearch) submit() }),
            modifier = Modifier.weight(1f),
        )
        if (onBookmarks != null) {
            SolidIconButton(Icons.Rounded.BookmarkBorder, "Saved places", onClick = onBookmarks)
        }
    }

    if (showScopeControls) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            cityChoices.forEach { city ->
                val selected = activeArea?.id == city.id
                FilterChip(
                    selected = selected,
                    onClick = {
                        overrideScope = ActiveSearchScope.Area(city)
                        if (trimmedQuery.length >= 2) {
                            committed = true
                            submission += 1
                        }
                    },
                    label = { Text(city.label) },
                )
            }
            if (viewport != null) {
                val selected = activeArea?.kind == SearchScopeKind.VIEWPORT
                FilterChip(
                    selected = selected,
                    onClick = {
                        overrideScope = ActiveSearchScope.Area(SearchScopeResolver.viewportToScopeArea(viewport))
                        if (trimmedQuery.length >= 2) {
                            committed = true
                            submission += 1
                        }
                    },
                    label = { Text("Search this area") },
                )
            }
            FilterChip(
                selected = effectiveScope is ActiveSearchScope.Anywhere,
                onClick = {
                    overrideScope = ActiveSearchScope.Anywhere
                    if (trimmedQuery.length >= 2) {
                        committed = true
                        submission += 1
                    }
                },
                label = { Text("Anywhere") },
            )
        }
    }

    if (busy) Text("Searching...", style = MaterialTheme.typography.bodySmall)
    errorMessage?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    if (!busy && errorMessage == null && searchedEmpty && mergedOptions.isEmpty() && trimmedQuery.length >= 2) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (activeArea != null) "No places found near ${activeArea.label}." else "No matching places.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (activeArea != null) {
                TextButton(
                    onClick = {
                        overrideScope = ActiveSearchScope.Anywhere
                        committed = true
                        submission += 1
                    },
                ) {
                    Text("Search anywhere")
                }
            }
        }
    }

    Credits(mergedOptions.flatMap { it.location.metadata?.attribution.orEmpty() })
    for (option in mergedOptions) {
        TextButton(
            onClick = {
                focus.clearFocus()
                query = ""
                providerResults = emptyList()
                val saved = option.savedPlace
                if (saved != null && onSelectSaved != null) {
                    onSelectSaved(saved)
                } else {
                    onSelect(option.location)
                }
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (option.savedPlace != null) Icons.Rounded.Bookmark else Icons.Rounded.Place,
                    contentDescription = if (option.savedPlace != null) "Saved place" else null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(option.location.name)
                    option.location.address?.takeIf { it != option.location.name }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun Credits(labels: List<String>) {
    val distinct = labels.distinct()
    val geoapify = distinct.any { it.contains("Geoapify", ignoreCase = true) }
    val display = distinct.filterNot {
        it.equals("Powered by Geoapify", ignoreCase = true) || it.equals("Geoapify", ignoreCase = true)
    }
    val uriHandler = LocalUriHandler.current
    if (display.isNotEmpty()) {
        Text(display.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    }
    if (geoapify) TextButton(onClick = { uriHandler.openUri("https://www.geoapify.com/") }) { Text("Powered by Geoapify") }
}

@Composable
internal fun LocationProvenance(place: PlaceLocation) {
    val meta = place.metadata ?: return
    val details = listOfNotNull(meta.source, meta.category).distinct()
    if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    Credits(meta.attribution + listOfNotNull(meta.source?.takeIf { it.equals("Geoapify", ignoreCase = true) }))
}

@Composable
internal fun TimeZoneSuggestion(place: PlaceLocation?, onUse: (String) -> Unit) {
    val zone = place?.metadata?.timeZone?.takeIf { it in java.time.ZoneId.getAvailableZoneIds() } ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { onUse(zone) }) { Text("Use suggested time zone · $zone") }
    }
}
