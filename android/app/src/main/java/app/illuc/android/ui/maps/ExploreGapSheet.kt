package app.illuc.android.ui.maps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ExploreSuggestion
import app.illuc.android.ui.state.TripExploreUiState
import app.illuc.android.ui.theme.LocalIllucColors
import kotlin.math.abs

@Composable
internal fun ExploreGapSheet(
    preview: ExploreGapContent,
    explore: TripExploreUiState,
    filter: GapExploreFilter,
    isOnline: Boolean,
    canWrite: Boolean,
    mapActive: Boolean,
    showMapToggle: Boolean,
    modifier: Modifier,
    handleModifier: Modifier,
    onFilter: (GapExploreFilter) -> Unit,
    onSelect: (ExploreSuggestion) -> Unit,
    onSave: (ExploreSuggestion) -> Unit,
    onDismissSuggestion: (ExploreSuggestion) -> Unit,
    onAdd: () -> Unit,
    onRetry: () -> Unit,
    onRefreshTrip: () -> Unit,
    onMap: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val selected = preview.selected
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        shadowElevation = 12.dp,
    ) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Box(handleModifier.fillMaxWidth().heightIn(min = 30.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(38.dp).heightIn(min = 4.dp).background(colors.divider, CircleShape))
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "heading") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Explore this gap", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            GapTimingStatus(preview)
                        }
                        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close gap suggestions") }
                    }
                }
                item(key = "filters") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GapExploreFilter.entries.forEach { option ->
                            FilterChip(
                                selected = filter == option,
                                onClick = { onFilter(option) },
                                label = { Text(option.label) },
                                leadingIcon = option.icon?.let { { Icon(it, null, Modifier.size(16.dp)) } },
                                shape = CircleShape,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.action,
                                    selectedLabelColor = colors.onAction,
                                    selectedLeadingIconColor = colors.onAction,
                                ),
                            )
                        }
                    }
                }
                val notice = when {
                    preview.stale -> "This trip changed. Refresh it to check the gap again."
                    !isOnline -> "Offline. Showing available ideas from this trip."
                    explore.errorMessage != null -> explore.errorMessage
                    explore.partial -> "Some discovery sources are unavailable."
                    explore.isLoading && preview.results.isEmpty() -> "Finding nearby ideas…"
                    preview.results.isEmpty() -> "No ideas match this filter."
                    else -> null
                }
                if (notice != null) item(key = "notice") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Text(notice, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        if (isOnline && preview.stale) {
                            TextButton(onClick = onRefreshTrip) { Text("Refresh trip") }
                        } else if (isOnline && explore.errorMessage != null) {
                            TextButton(onClick = onRetry) { Text("Try again") }
                        }
                    }
                }
                if (explore.actionErrorMessage != null) item(key = "action-error") {
                    Text(
                        explore.actionErrorMessage,
                        Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                items(preview.results, key = { it.key }) { suggestion ->
                    val isSelected = selected?.key == suggestion.key
                    val impact = when {
                        !isSelected -> "Select to check travel impact"
                        preview.routing -> "Checking walking routes…"
                        preview.timing.extraTravelMinutes != null -> travelImpactLabel(preview.timing)
                        else -> "Travel impact unavailable"
                    }
                    ExploreGapSuggestionRow(
                        suggestion = suggestion,
                        selected = isSelected,
                        visitMinutes = preview.duration.takeIf { isSelected },
                        impact = impact,
                        isOnline = isOnline,
                        canSave = canWrite && !preview.stale,
                        canDismiss = isOnline && !suggestion.key.startsWith("saved/") && suggestion.key !in explore.pendingDismissalKeys,
                        onSelect = { onSelect(suggestion) },
                        onSave = { onSave(suggestion) },
                        onDismiss = { onDismissSuggestion(suggestion) },
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onAdd,
                    enabled = canWrite && preview.canAdd,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(
                        when {
                            selected == null -> "Select an idea"
                            preview.hours == GapHours.CLOSED -> "Closed during visit"
                            (preview.timing.bufferMinutes ?: 0) < 0 -> "Visit too long"
                            else -> "Add ${selected.location.name}"
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showMapToggle) Surface(shape = CircleShape, border = BorderStroke(1.dp, colors.divider)) {
                    IconButton(onClick = onMap) {
                        Icon(if (mapActive) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.Map, if (mapActive) "Show itinerary" else "Show gap on map")
                    }
                }
            }
        }
    }
}

@Composable
private fun GapTimingStatus(preview: ExploreGapContent) {
    val colors = LocalIllucColors.current
    val timing = preview.timing
    val minutes = timing.bufferMinutes
    val arrival = timing.arrival
    if (minutes == null || arrival == null) {
        val anchors = preview.gap
        Text(
            if (preview.routing) "Checking walking routes…" else if (preview.selected != null) "Arrival and time left unavailable"
            else "${anchors.after.title} → ${anchors.before.title}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }
    val overrun = minutes < 0
    val closed = preview.hours == GapHours.CLOSED
    val status = when {
        overrun -> "${formatExploreDuration(-minutes)} over"
        minutes == 0 -> "No time to spare"
        else -> "${formatExploreDuration(minutes)} to spare"
    }
    val arrivalDate = if (arrival.date != preview.gap.anchors.date) " (${arrival.date})" else ""
    val tint = when {
        overrun || closed -> MaterialTheme.colorScheme.error
        preview.hours == GapHours.UNKNOWN -> colors.secondaryText
        colors.isDark -> Color(0xff9adca2)
        else -> Color(0xff237534)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (closed || overrun || preview.hours == GapHours.OPEN) {
            Icon(if (closed || overrun) Icons.Rounded.WarningAmber else Icons.Rounded.Check, null, Modifier.size(18.dp), tint = tint)
        }
        Text("Arrive ${arrival.time}$arrivalDate · $status", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
    }
    val hoursText = when (preview.hours) {
        GapHours.OPEN -> listOfNotNull(
            timing.window?.let { "Open ${it.startMinute.asClock()} - ${it.endMinute.asClock()}" },
            timing.waitMinutes.takeIf { it > 0 }?.let { "Wait ${formatExploreDuration(it)}" },
        ).joinToString(" · ")
        GapHours.CLOSED -> "Closed for part or all of this visit"
        GapHours.UNKNOWN -> "Opening hours unconfirmed"
    }
    Text(hoursText, style = MaterialTheme.typography.bodySmall, color = tint)
}

private fun travelImpactLabel(timing: GapTiming): String {
    val minutes = timing.extraTravelMinutes ?: return "Travel impact unavailable"
    if (minutes == 0) return "Same travel time"
    val sign = if (minutes > 0) "+" else "−"
    val mode = if (timing.replacesWalking) "walking" else "travel"
    return "$sign${formatExploreDuration(abs(minutes))} $mode"
}

@Composable
private fun ExploreGapSuggestionRow(
    suggestion: ExploreSuggestion,
    selected: Boolean,
    visitMinutes: Int?,
    impact: String,
    isOnline: Boolean,
    canSave: Boolean,
    canDismiss: Boolean,
    onSelect: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val shape = RoundedCornerShape(14.dp)
    val accent = gapPreviewColor()
    var menuOpen by remember { mutableStateOf(false) }
    val enrichment = suggestion.location.metadata?.enrichment
    val bitmap = rememberPlaceImage(enrichment?.imageUrl?.takeIf { it.startsWith("https://", true) }, isOnline)
    val credit = listOfNotNull(enrichment?.imageAttribution, enrichment?.imageLicense).joinToString(" · ")
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        shape = shape,
        color = if (selected) accent.copy(alpha = 0.11f) else MaterialTheme.colorScheme.surface,
        border = if (selected) null else BorderStroke(1.dp, colors.divider),
    ) {
        Row(
            modifier = Modifier.selectable(selected = selected, onClick = onSelect, role = Role.RadioButton).padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val thumbShape = RoundedCornerShape(10.dp)
            if (bitmap != null) {
                Image(bitmap, null, Modifier.size(54.dp).clip(thumbShape), contentScale = ContentScale.Crop)
            } else {
                Box(
                    Modifier.size(42.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, thumbShape),
                    contentAlignment = Alignment.Center,
                ) {
                    val icon = when (suggestion.category) {
                        "food" -> GapExploreFilter.FOOD.icon
                        "sights" -> GapExploreFilter.SIGHTS.icon
                        else -> Icons.Rounded.Place
                    }
                    Icon(icon ?: Icons.Rounded.Place, null, Modifier.size(20.dp), tint = colors.secondaryText)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    suggestion.location.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val category = when (suggestion.category) {
                    "food" -> "Food & drink"
                    "sights" -> "Sight"
                    "outdoors" -> "Outdoors"
                    else -> null
                }
                val details = listOfNotNull(category, visitMinutes?.let { "${formatExploreDuration(it)} visit" }).joinToString(" · ")
                if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                Text(impact, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                if (bitmap != null && credit.isNotBlank()) Text(credit, style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
            }
            if (suggestion.savedPlaceId != null) {
                Icon(Icons.Rounded.Bookmark, "Saved", Modifier.padding(horizontal = 12.dp).size(20.dp))
            } else if (canSave) {
                IconButton(onClick = onSave) { Icon(Icons.Rounded.BookmarkBorder, "Save ${suggestion.location.name}") }
            }
            if (canDismiss) Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreHoriz, "Options for ${suggestion.location.name}") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Hide idea") }, onClick = {
                        menuOpen = false
                        onDismiss()
                    })
                }
            }
        }
    }
}

@Composable
internal fun gapPreviewColor(): Color = if (LocalIllucColors.current.isDark) Color(0xff91b7ff) else Color(0xff185ac8)
