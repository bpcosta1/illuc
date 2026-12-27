package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.CandidateNeighborPreview
import app.illuc.android.util.NeighborConflictKind
import app.illuc.android.util.NeighborScheduleIssue
import app.illuc.android.util.SchedulePlanningEngine
import app.illuc.android.util.TravelLegSummary

@Composable
internal fun TravelTotalsBanner(
    legs: List<TravelLegSummary>,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val totals = remember(legs) { SchedulePlanningEngine.summarizeTravelTotals(legs) }
    val summary = remember(totals) { SchedulePlanningEngine.formatTravelTotalsSummary(totals) } ?: return
    val icon = when (totals.singleMode) {
        TravelLegMode.WALKING -> Icons.AutoMirrored.Rounded.DirectionsWalk
        TravelLegMode.CYCLING -> Icons.AutoMirrored.Rounded.DirectionsBike
        TravelLegMode.DRIVING -> Icons.Rounded.DirectionsCar
        TravelLegMode.TRANSIT -> Icons.Rounded.DirectionsTransit
        else -> Icons.Rounded.Schedule
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.divider),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(14.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.labelMedium,
                color = colors.secondaryText,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleImpactPreviewCard(
    preview: CandidateNeighborPreview,
    keptIds: Set<String>,
    onKeepConflict: (String) -> Unit,
    onAdjustTime: ((NeighborScheduleIssue) -> Unit)? = null,
    onMoveStop: (() -> Unit)? = null,
    onChangeMode: ((fromEndpoint: String, toEndpoint: String, mode: TravelLegMode, manualMinutes: Int?) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val items = buildList {
        preview.previousIssue?.let {
            add("Before (${preview.previousTitle ?: "previous visit"})" to it)
        }
        preview.nextIssue?.let {
            add("After (${preview.nextTitle ?: "next visit"})" to it)
        }
    }
    if (items.isEmpty()) return

    val colors = LocalIllucColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.canvas,
        border = BorderStroke(1.dp, colors.divider),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = colors.primaryText, modifier = Modifier.size(16.dp))
                Text(
                    text = "Schedule fit preview",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
            }
            items.forEach { (label, issue) ->
                val kept = issue.id in keptIds
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.divider),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = colors.primaryText, modifier = Modifier.size(15.dp))
                            Text(
                                text = buildString {
                                    append(label)
                                    issue.shortfallMinutes?.let { append(" · $it min short") }
                                    if (issue.targetIsFixed) append(" · Fixed")
                                    if (kept) append(" · Kept")
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primaryText,
                            )
                        }
                        Text(
                            text = issue.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        if (!kept) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (onAdjustTime != null) {
                                    TextButton(
                                        onClick = { onAdjustTime(issue) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) { Text("Adjust time") }
                                }
                                if (onMoveStop != null) {
                                    TextButton(
                                        onClick = onMoveStop,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) { Text("Move day") }
                                }
                                if (onChangeMode != null && issue.kind == NeighborConflictKind.SHORTFALL) {
                                    TextButton(
                                        onClick = { onChangeMode(issue.fromEndpoint, issue.toEndpoint, TravelLegMode.DRIVING, null) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) { Text("Try driving") }
                                    TextButton(
                                        onClick = { onChangeMode(issue.fromEndpoint, issue.toEndpoint, TravelLegMode.SKIP, null) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) { Text("Skip leg") }
                                }
                                TextButton(
                                    onClick = { onKeepConflict(issue.id) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) { Text("Keep conflict") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FixedConfirmationShiftCard(
    title: String = "Fixed confirmations",
    warnings: List<String>,
    modifier: Modifier = Modifier,
) {
    if (warnings.isEmpty()) return
    val colors = LocalIllucColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.canvas,
        border = BorderStroke(1.dp, colors.divider),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = colors.primaryText, modifier = Modifier.size(16.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
            }
            warnings.forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LegConflictBanner(
    issue: NeighborScheduleIssue,
    kept: Boolean,
    canEdit: Boolean,
    onEdit: (() -> Unit)? = null,
    onMove: (() -> Unit)? = null,
    onChangeMode: (() -> Unit)? = null,
    onKeepConflict: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    if (kept) {
        Text(
            text = issue.shortfallMinutes?.let { "Conflict kept · $it min short" } ?: "Conflict kept",
            style = MaterialTheme.typography.labelSmall,
            color = colors.secondaryText,
            modifier = modifier.padding(top = 2.dp, bottom = 4.dp),
        )
        return
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.divider),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = colors.primaryText,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(15.dp),
                )
                Text(
                    text = issue.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primaryText,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (canEdit && onEdit != null) {
                    TextButton(
                        onClick = onEdit,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("Edit") }
                }
                if (canEdit && onMove != null) {
                    TextButton(
                        onClick = onMove,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("Move") }
                }
                if (canEdit && onChangeMode != null) {
                    TextButton(
                        onClick = onChangeMode,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("Change mode") }
                }
                if (onKeepConflict != null) {
                    TextButton(
                        onClick = onKeepConflict,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("Keep conflict") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ManualTransitDurationDialog(
    initialMinutes: Int?,
    fromLabel: String,
    toLabel: String,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var rawMinutes by remember(initialMinutes) { mutableStateOf((initialMinutes ?: 20).toString()) }
    val parsed = rawMinutes.trim().toIntOrNull()
    val valid = parsed != null && parsed in 1..1440

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Public transport duration", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "$fromLabel -> $toLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SchedulePlanningEngine.MANUAL_TRANSIT_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = parsed == preset,
                            onClick = { rawMinutes = preset.toString() },
                            label = { Text("${preset}m") },
                        )
                    }
                }
                IllucLabeledTextField(
                    value = rawMinutes,
                    onValueChange = { rawMinutes = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = "Minutes (1 - 1440)",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = rawMinutes.isNotBlank() && !valid,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            IllucActionButton(
                enabled = valid,
                onClick = { parsed?.let(onConfirm) },
            ) {
                Text("Save duration")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
