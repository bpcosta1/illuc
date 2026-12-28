package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.ui.maps.DayConnectionKey
import app.illuc.android.ui.maps.DayRoutePlan
import app.illuc.android.ui.maps.DayRoutingEngine
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.NeighborIssueSeverity
import app.illuc.android.util.NeighborConflictKind
import app.illuc.android.util.TravelLegEstimateStatus
import app.illuc.android.util.TripPlanningLogic
import kotlinx.coroutines.delay
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.CandidateNeighborPreview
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
    val icon = travelLegModeIcon(totals.singleMode)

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
    modifier: Modifier = Modifier,
    onAdjustTime: ((NeighborScheduleIssue) -> Unit)? = null,
    onMoveStop: (() -> Unit)? = null,
    onChangeMode: ((fromEndpoint: String, toEndpoint: String, mode: TravelLegMode, manualMinutes: Int?) -> Unit)? = null,
) {
    var modeIssue by remember { mutableStateOf<NeighborScheduleIssue?>(null) }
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
                                if (onChangeMode != null) {
                                    TextButton(
                                        onClick = { modeIssue = issue },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) { Text("Change mode") }
                                }
                                if (issue.severity == NeighborIssueSeverity.CONFLICT) {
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
    modeIssue?.let { issue ->
        TravelModeDialog(
            currentMode = issue.transferMode,
            currentMinutes = issue.transferMinutes,
            fromTitle = issue.fromTitle,
            toTitle = issue.toTitle,
            onChoose = { mode, minutes ->
                modeIssue = null
                onChangeMode?.invoke(issue.fromEndpoint, issue.toEndpoint, mode, minutes)
            },
            onDismiss = { modeIssue = null },
        )
    }
}

@Composable
internal fun FixedConfirmationShiftCard(
    warnings: List<String>,
    modifier: Modifier = Modifier,
    title: String = "Fixed confirmations",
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
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    onMove: (() -> Unit)? = null,
    onChangeMode: (() -> Unit)? = null,
    onKeepConflict: (() -> Unit)? = null,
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
    val isUnknown = issue.severity == NeighborIssueSeverity.UNKNOWN
    var expanded by rememberSaveable(issue.id) { mutableStateOf(false) }
    if (isUnknown && !expanded) {
        Row(
            modifier = modifier.heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = "Show schedule details") { expanded = true }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val label = when (issue.kind) {
                NeighborConflictKind.UNKNOWN_DURATION -> "Duration unknown"
                NeighborConflictKind.UNKNOWN_ZONE -> "Time zone unknown"
                NeighborConflictKind.UNKNOWN_TRANSFER -> "Travel time unknown"
                else -> "Timing unknown"
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.secondaryText)
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(15.dp), tint = colors.secondaryText)
        }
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
            modifier = Modifier.padding(horizontal = 10.dp, vertical = if (isUnknown) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isUnknown) {
                TextButton(onClick = { expanded = false }) {
                    Text("Hide schedule details")
                    Icon(Icons.Rounded.ExpandLess, null, Modifier.size(16.dp))
                }
            }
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

internal fun travelEstimateLabel(leg: TravelLegSummary): String = when (leg.status) {
    TravelLegEstimateStatus.MANUAL -> leg.manualDurationMinutes?.let { "$it min · Manual" } ?: "Manual estimate unavailable"
    TravelLegEstimateStatus.SKIPPED -> "Travel leg skipped"
    TravelLegEstimateStatus.LOADING -> "Calculating"
    TravelLegEstimateStatus.MISSING_LOCATION -> "Location missing"
    TravelLegEstimateStatus.FAILED -> "Route unavailable"
    TravelLegEstimateStatus.DISABLED -> "Estimate unavailable"
    TravelLegEstimateStatus.ESTIMATED -> leg.durationSeconds?.let(SchedulePlanningEngine::formatTravelDuration) ?: "Estimate unavailable"
}

internal fun travelLegModeIcon(mode: TravelLegMode?) = when (mode) {
    TravelLegMode.WALKING -> Icons.AutoMirrored.Rounded.DirectionsWalk
    TravelLegMode.CYCLING -> Icons.AutoMirrored.Rounded.DirectionsBike
    TravelLegMode.DRIVING -> Icons.Rounded.DirectionsCar
    TravelLegMode.TRANSIT -> Icons.Rounded.DirectionsTransit
    else -> Icons.Rounded.Schedule
}

@Composable
internal fun TravelModeDialog(
    currentMode: TravelLegMode?,
    currentMinutes: Int?,
    fromTitle: String,
    toTitle: String,
    onChoose: (TravelLegMode, Int?) -> Unit,
    onDismiss: () -> Unit,
    showModeChoices: Boolean = true,
    estimate: String? = null,
    directionsLabel: String? = null,
    onDirections: (() -> Unit)? = null,
) {
    var manual by remember { mutableStateOf(false) }
    if (manual) {
        ManualTransitDurationDialog(
            initialMinutes = currentMinutes.takeIf { currentMode == TravelLegMode.TRANSIT },
            fromLabel = fromTitle,
            toLabel = toTitle,
            onConfirm = { onChoose(TravelLegMode.TRANSIT, it) },
            onDismiss = { manual = false },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(listOf(fromTitle, toTitle).filter(String::isNotBlank).joinToString(" to ")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                if (showModeChoices) {
                    TravelLegMode.entries.filterNot { it == TravelLegMode.SKIP }.forEach { mode ->
                        SettingsChoice(
                            label = when (mode) {
                                TravelLegMode.TRANSIT -> "Set transit duration"
                                else -> mode.label
                            } + if (mode == currentMode && estimate != null) " · $estimate" else "",
                            selected = currentMode == mode,
                            onClick = {
                                if (mode == TravelLegMode.TRANSIT) manual = true
                                else onChoose(mode, null)
                            },
                            leading = { Icon(travelLegModeIcon(mode), null, Modifier.size(19.dp)) },
                        )
                    }
                } else if (estimate != null) {
                    Text(estimate, Modifier.padding(vertical = 8.dp))
                }
                if (onDirections != null) {
                    SettingsRow(directionsLabel ?: "Directions", icon = Icons.Rounded.Navigation, onClick = {
                        onDismiss()
                        onDirections()
                    })
                }
                if (showModeChoices) {
                    SettingsDivider(0)
                    SettingsChoice("Skip this leg", currentMode == TravelLegMode.SKIP, onClick = {
                        onChoose(TravelLegMode.SKIP, null)
                    })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

internal fun StopDraft.scheduleCandidate(): ItineraryStop = ItineraryStop(
    id = stopId ?: "draft-candidate",
    tripId = tripId,
    dayDate = dayDate.trim(),
    position = original?.position ?: 0,
    category = category,
    title = title.trim().ifEmpty { "This visit" },
    start = buildStartMoment(),
    end = buildEndMoment(),
    durationMinutes = parsedDurationMinutes(),
    location = buildLocation(),
    arrivalLocation = buildArrivalLocation(),
    bookings = original?.bookings.orEmpty(),
    createdAt = original?.createdAt.orEmpty(),
    updatedAt = original?.updatedAt.orEmpty(),
)

@Composable
internal fun CandidateSchedulePreview(
    candidate: ItineraryStop,
    snapshot: TripSnapshot,
    explicitPosition: Int?,
    estimateKey: Boolean,
    estimate: suspend (DayRoutePlan) -> Map<Pair<String, String>, TravelLegSummary>,
    isBooked: Boolean = false,
    onAdjustTime: (() -> Unit)? = null,
    onMove: (() -> Unit)? = null,
    onSetTravelMode: ((DayConnectionKey, TravelLegMode, Int?) -> Unit)? = null,
) {
    if (!DateTimeFormatting.isValidIsoDate(candidate.dayDate)) return
    val dayStops = snapshot.days.firstOrNull { it.date == candidate.dayDate }?.stops.orEmpty()
    val bookedIds = remember(snapshot, isBooked, candidate.id) {
        TripPlanningLogic.effectiveBookingsForTrip(snapshot).flatMap { it.stopIds }.toMutableSet().apply {
            if (isBooked) add(candidate.id)
        }
    }
    fun preview(estimates: Map<Pair<String, String>, TravelLegSummary>) =
        SchedulePlanningEngine.previewCandidateNeighbors(
            candidate, dayStops, snapshot.days, explicitPosition, estimates,
            snapshot.travelLegPreferences, bookedIds, snapshot.trip.homeTimeZone, snapshot = snapshot,
        )

    val initial = preview(emptyMap())
    val plan = remember(candidate, initial.candidateIndex, snapshot) {
        val stops = dayStops.filterNot { it.id == candidate.id }.toMutableList()
        stops.add(initial.candidateIndex, candidate)
        val dayPlan = DayRoutingEngine.buildDayRoutePlan(
            dayDate = candidate.dayDate,
            dayStops = stops,
            allDays = snapshot.days,
            preferences = snapshot.travelLegPreferences,
            snapshot = snapshot,
        )
        val descriptors = dayPlan.descriptors.filter { it.key.fromStopId == candidate.id || it.key.toStopId == candidate.id }
        val keys = descriptors.map { it.key }.toSet()
        dayPlan.copy(connections = dayPlan.connections.filter { it.key in keys }, descriptors = descriptors, batches = emptyList())
    }
    // Key by the actual route inputs. Timing edits can reuse estimates for unchanged endpoints.
    val routeInputs = plan.connections.map { listOf(it.key, it.fromPoint, it.toPoint, it.mode) }
    val modes = plan.descriptors.map { Triple(it.key, it.mode, it.manualDurationMinutes) }
    var estimates by remember(routeInputs, modes, estimateKey) {
        mutableStateOf<Map<Pair<String, String>, TravelLegSummary>>(emptyMap())
    }
    LaunchedEffect(routeInputs, modes, estimateKey) {
        delay(300)
        estimates = estimate(plan)
    }
    val result = preview(estimates)
    var kept by remember(result.previousIssue?.id, result.nextIssue?.id) { mutableStateOf(emptySet<String>()) }
    ScheduleImpactPreviewCard(
        preview = result,
        keptIds = kept,
        onKeepConflict = { kept = kept + it },
        onAdjustTime = onAdjustTime?.let { adjust -> { adjust() } },
        onMoveStop = onMove,
        onChangeMode = onSetTravelMode?.let { setMode ->
            { from, to, mode, minutes -> setMode(DayConnectionKey(from, to), mode, minutes) }
        },
    )
}
