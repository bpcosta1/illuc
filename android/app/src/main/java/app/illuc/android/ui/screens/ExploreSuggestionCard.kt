package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ExploreSuggestion
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExploreSuggestionCard(
    suggestion: ExploreSuggestion,
    pinNumber: Int,
    selected: Boolean,
    canEdit: Boolean,
    isPending: Boolean,
    scheduleDate: String?,
    isUndated: Boolean,
    onSelect: () -> Unit,
    onSave: () -> Unit,
    onAddToDay: () -> Unit,
    onSetDates: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .clickable(role = Role.Button, onClickLabel = "Select ${suggestion.location.name}", onClick = onSelect),
        shape = RoundedCornerShape(22.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) colors.primaryText.copy(alpha = 0.8f) else colors.divider),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            exploreCategoryLabel(suggestion.category),
                            modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.secondaryText,
                        )
                        if (suggestion.savedPlaceId != null) {
                            Icon(Icons.Rounded.Check, "Saved", Modifier.size(16.dp), tint = colors.secondaryText)
                        }
                    }
                    Text("$pinNumber · ${suggestion.location.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    suggestion.location.address?.let { address ->
                        Text(address, color = colors.secondaryText, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (suggestion.dismissed) {
                    Icon(Icons.Rounded.VisibilityOff, "Dismissed", Modifier.size(19.dp), tint = colors.secondaryText)
                }
            }
            if (suggestion.section != "saved") {
                Text(suggestion.reason, style = MaterialTheme.typography.bodyMedium, color = colors.primaryText)
            }
            suggestion.foodTip?.takeIf(String::isNotBlank)?.let { tip ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Restaurant, null, Modifier.padding(top = 2.dp).size(16.dp), tint = colors.secondaryText)
                    Text(tip, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
            }
            if (suggestion.indoor || suggestion.free || suggestion.distanceMeters != null || suggestion.detourMeters != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (suggestion.indoor) ExploreFact("Indoor")
                    if (suggestion.free) ExploreFact("Free")
                    suggestion.distanceMeters?.let { ExploreFact("${formatExploreDistance(it)} away · straight line") }
                    suggestion.detourMeters?.let { ExploreFact("${formatExploreDistance(it)} extra straight line") }
                }
            }
            when (suggestion.hoursStatus) {
                "open" -> Text("Reported open at the planned time", color = colors.secondaryText, style = MaterialTheme.typography.labelSmall)
                "closed" -> Text("Reported closed at the planned time", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
            }
            ExploreCredits(suggestion.location.metadata?.attribution.orEmpty())
            if (canEdit) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (suggestion.savedPlaceId == null) {
                        TextButton(onClick = onSave, enabled = !isPending) {
                            Icon(Icons.Rounded.BookmarkAdd, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Save")
                        }
                    }
                    if (scheduleDate != null) {
                        TextButton(onClick = onAddToDay, enabled = !isPending) {
                            Icon(Icons.Rounded.AddLocationAlt, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Add · ${DateTimeFormatting.formatMapDayPill(scheduleDate)}")
                        }
                    } else if (isUndated) {
                        TextButton(onClick = onSetDates) { Text("Set dates") }
                    }
                    TextButton(onClick = onDismiss, enabled = !isPending) {
                        Text(if (suggestion.dismissed) "Restore" else "Hide")
                    }
                }
            } else {
                TextButton(onClick = onDismiss, enabled = !isPending) {
                    Text(if (suggestion.dismissed) "Restore this idea" else "Hide for me")
                }
            }
            if (isPending) Text("Updating…", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
        }
    }
}

@Composable
private fun ExploreCredits(credits: List<String>) {
    if (credits.isEmpty()) return
    val context = LocalContext.current
    val color = LocalIllucColors.current.secondaryText
    val (sources, labels) = credits.partition { it.startsWith("Local food tip source: https://") }
    if (labels.isNotEmpty()) {
        Text(labels.joinToString(" · "), color = color, style = MaterialTheme.typography.labelSmall)
    }
    sources.forEach { source ->
        val url = source.substringAfter("Local food tip source: ")
        Text(
            text = "Local food tip source",
            modifier = Modifier.clickable { openExternalWebUrl(context, url) }.padding(vertical = 6.dp),
            color = color,
            style = MaterialTheme.typography.labelMedium,
            textDecoration = TextDecoration.Underline,
        )
    }
}

@Composable
private fun ExploreFact(label: String) {
    val colors = LocalIllucColors.current
    Text(
        label,
        modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        style = MaterialTheme.typography.labelSmall,
        color = colors.secondaryText,
    )
}

private fun exploreCategoryLabel(category: String): String = when (category) {
    "food" -> "Food"
    "sights" -> "Sight"
    "outdoors" -> "Outdoors"
    "shopping" -> "Shopping"
    else -> "Place"
}

private fun formatExploreDistance(meters: Double): String = when {
    meters < 1000 -> "${meters.toInt().coerceAtLeast(0)} m"
    else -> "${"%.1f".format(meters / 1000.0)} km"
}
