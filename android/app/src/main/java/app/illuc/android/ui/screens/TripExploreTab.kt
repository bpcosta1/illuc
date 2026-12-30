package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ExploreSuggestion
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.maps.ExploreFilter
import app.illuc.android.ui.maps.exploreSectionLabel
import app.illuc.android.ui.maps.unplannedExplorePlaces
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripExploreTab(
    snapshot: TripSnapshot,
    results: List<ExploreSuggestion>,
    isLoading: Boolean,
    partial: Boolean,
    rainyForecast: Boolean,
    errorMessage: String?,
    actionErrorMessage: String?,
    pendingDismissalKeys: Set<String>,
    canEdit: Boolean,
    isUndated: Boolean,
    planDates: List<String>,
    scopeDate: String?,
    afterStopId: String?,
    beforeStopId: String?,
    selectedDayDate: String?,
    activeFilters: Set<ExploreFilter>,
    selectedKey: String?,
    listState: LazyListState,
    topInset: Dp,
    bottomInset: Dp,
    onScopeChange: (String?) -> Unit,
    onToggleFilter: (ExploreFilter) -> Unit,
    onRetry: () -> Unit,
    onSelect: (ExploreSuggestion) -> Unit,
    onSave: (ExploreSuggestion) -> Unit,
    onAddToDay: (ExploreSuggestion) -> Unit,
    onSetDates: () -> Unit,
    onDismiss: (ExploreSuggestion, Boolean) -> Unit,
    onOpenSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val sections = listOf("saved", "highlights", "local_food", "nearby", "hidden_gems")
    val bySection = results.withIndex().groupBy { it.value.section }
    val anchorDescription = when {
        afterStopId != null && beforeStopId != null -> {
            val after = snapshot.allStops.firstOrNull { it.id == afterStopId }?.title ?: "previous stop"
            val before = snapshot.allStops.firstOrNull { it.id == beforeStopId }?.title ?: "next stop"
            "Between $after and $before"
        }
        afterStopId != null -> {
            val after = snapshot.allStops.firstOrNull { it.id == afterStopId }?.title ?: "selected stop"
            "Near $after"
        }
        else -> null
    }
    val scopeDescription = when {
        anchorDescription != null -> anchorDescription
        scopeDate != null -> DateTimeFormatting.formatFullDayHeader(scopeDate) ?: scopeDate
        else -> snapshot.trip.destination?.name?.takeIf(String::isNotBlank) ?: "Your destination"
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topInset + 10.dp, bottom = bottomInset + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "explore-intro") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Explore",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(onClick = onRetry, enabled = !isLoading) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Explore ideas")
                    }
                }
                Text(
                    scopeDescription,
                    color = colors.secondaryText,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        item(key = "explore-scope") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = scopeDate == null,
                    onClick = { onScopeChange(null) },
                    label = { Text("Destination") },
                )
                planDates.forEach { date ->
                    FilterChip(
                        selected = scopeDate == date,
                        onClick = { onScopeChange(date) },
                        label = { Text(DateTimeFormatting.formatMapDayPill(date)) },
                    )
                }
            }
        }
        item(key = "explore-filters") {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ExploreFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = filter in activeFilters,
                        onClick = { onToggleFilter(filter) },
                        label = { Text(filter.label) },
                    )
                }
            }
        }
        if (isLoading) {
            item(key = "explore-loading") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Finding ideas…", color = colors.secondaryText, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (partial) {
            item(key = "explore-partial") { InlineExploreNotice("Some discovery sources are unavailable right now.") }
        }
        if (rainyForecast) {
            item(key = "explore-weather") {
                InlineExploreNotice("Rain is in the selected forecast. Indoor ideas are prioritized where available.")
            }
        }
        if (errorMessage != null) {
            item(key = "explore-error") {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Explore is unavailable", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(errorMessage, color = colors.secondaryText, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = onRetry) {
                                Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Try again")
                            }
                            TextButton(onClick = onOpenSaved) { Text("Open Saved") }
                        }
                    }
                }
            }
            val unplanned = unplannedExplorePlaces(snapshot)
            if (unplanned.isNotEmpty()) {
                item(key = "explore-saved-fallback") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Unplanned saved places", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            unplanned.take(3).forEach { place ->
                                Text(place.location.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = onOpenSaved) { Text("Review in Saved") }
                        }
                    }
                }
            }
        } else if (!isLoading && results.isEmpty()) {
            item(key = "explore-empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            when {
                                activeFilters.isEmpty() -> "No ideas for this view yet"
                                ExploreFilter.DISMISSED in activeFilters -> "No dismissed ideas"
                                else -> "No ideas match these filters"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text("Try another scope or filter to see more suggestions.", color = colors.secondaryText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            sections.forEach { section ->
                val suggestions = bySection[section].orEmpty()
                if (suggestions.isNotEmpty()) {
                    item(key = "explore-section-$section") {
                        Text(
                            exploreSectionLabel(section).orEmpty(),
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    items(suggestions, key = { "explore-${it.value.key}" }) { (index, suggestion) ->
                        ExploreSuggestionCard(
                            suggestion = suggestion,
                            pinNumber = index + 1,
                            selected = suggestion.key == selectedKey,
                            canEdit = canEdit,
                            isPending = suggestion.key in pendingDismissalKeys,
                            scheduleDate = selectedDayDate,
                            isUndated = isUndated,
                            onSelect = { onSelect(suggestion) },
                            onSave = { onSave(suggestion) },
                            onAddToDay = { onAddToDay(suggestion) },
                            onSetDates = onSetDates,
                            onDismiss = { onDismiss(suggestion, !suggestion.dismissed) },
                        )
                    }
                }
            }
        }
        actionErrorMessage?.let { error ->
            item(key = "explore-action-error") {
                Text(error, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun InlineExploreNotice(message: String) {
    val colors = LocalIllucColors.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.CloudQueue, null, Modifier.size(17.dp), tint = colors.secondaryText)
        Text(message, color = colors.secondaryText, style = MaterialTheme.typography.bodySmall)
    }
}
