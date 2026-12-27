package app.illuc.android.ui.maps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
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
import app.illuc.android.ui.components.SolidIconButton
import kotlinx.coroutines.delay

@Composable
internal fun LocationSearch(
    capabilities: MapCapabilities,
    lookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onSelect: (PlaceLocation) -> Unit,
    bias: MapPoint? = null,
    onBookmarks: (() -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var submission by remember { mutableIntStateOf(0) }
    var committed by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<PlaceLocation>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val canSearch = query.trim().length >= 2 && capabilities.geocoding
    LaunchedEffect(query, submission, capabilities, bias) {
        results = emptyList()
        message = null
        busy = false
        if (query.trim().length < 2) return@LaunchedEffect
        val type = if (committed && capabilities.geocoding) MapLookup.GEOCODE
            else if (capabilities.autocomplete) MapLookup.AUTOCOMPLETE else return@LaunchedEffect
        if (type == MapLookup.AUTOCOMPLETE) delay(300)
        busy = true
        when (val result = lookup(type, bias?.apiParameters().orEmpty() + ("q" to query.trim()))) {
            is ApiResult.Success -> {
                results = result.data
                if (results.isEmpty() && type == MapLookup.GEOCODE) message = "No matching places."
            }
            is ApiResult.Failure -> message = result.error.userMessage
        }
        busy = false
    }
    val submit = {
        focus.clearFocus()
        committed = true
        submission += 1
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(160); committed = false },
            placeholder = { Text("Search places") },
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
        if (onBookmarks != null) SolidIconButton(Icons.Rounded.BookmarkBorder, "Saved places", onClick = onBookmarks)
    }
    if (busy) Text("Searching…", style = MaterialTheme.typography.bodySmall)
    message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    Credits(results.flatMap { it.metadata?.attribution.orEmpty() })
    for (place in results) {
        TextButton(onClick = {
            focus.clearFocus()
            query = ""
            results = emptyList()
            onSelect(place)
        }) {
            Column {
                Text(place.name)
                place.address?.takeIf { it != place.name }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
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
