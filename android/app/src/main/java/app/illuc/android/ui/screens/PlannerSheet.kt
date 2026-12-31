package app.illuc.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.DayWeather
import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.ui.components.IllucTimePickerDialog
import app.illuc.android.ui.components.weatherStrokeIcon
import app.illuc.android.ui.maps.gapPreviewColor
import app.illuc.android.ui.state.PlannerDraft
import app.illuc.android.ui.state.PlannerUiState
import app.illuc.android.ui.state.canReportDelay
import app.illuc.android.ui.state.plannerRainHours
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.WeatherFormatting

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlannerSheet(
    state: PlannerUiState,
    isOnline: Boolean,
    stale: Boolean,
    onEdit: (PlannerDraft) -> Unit,
    onPreview: () -> Unit,
    onApply: (String) -> Unit,
    onIndoor: () -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val preview = state.preview
    var choice by rememberSaveable(preview) { mutableIntStateOf(0) }
    val option = preview?.options?.getOrNull(choice)
    val busy = state.loading || state.applying
    val forecast = state.forecast?.takeIf { it.plannerRainHours().isNotEmpty() }
    val title = when {
        preview != null -> "Review changes"
        state.stop != null -> "Update ${state.stop.title}"
        forecast != null -> "Plan around the rain"
        else -> "Plan this day"
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !state.applying }),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        BackHandler {
            if (preview != null && !stale) onEdit(state.draft) else onClose()
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            key(preview) {
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            PlannerCaption(DateTimeFormatting.formatDayHeader(state.day.date))
                        }
                        IconButton(onClick = onClose, enabled = !state.applying) { Icon(Icons.Rounded.Close, "Close planner") }
                    }
                    if (state.stop != null && preview == null) {
                        ProgressControls(state, onEdit)
                    } else if (forecast != null && preview == null) {
                        PlannerForecast(forecast)
                        TextButton(onClick = onIndoor, enabled = !busy) {
                            Icon(Icons.Rounded.Explore, null, Modifier.size(18.dp))
                            Text("Find indoor alternatives", Modifier.padding(start = 8.dp))
                        }
                    }
                    if (preview == null) {
                        FlexibleVisits(state, onEdit)
                    } else {
                        PlannerReview(state.day, preview, choice, !state.applying) { choice = it }
                        TextButton(onClick = { onEdit(state.draft) }, enabled = !busy) { Text("Adjust preferences") }
                    }
                    when {
                        state.applying -> Unit
                        stale -> PlannerWarning("This trip changed. Refresh it before planning again.")
                        !isOnline -> PlannerWarning("Connect to the server to review and save changes.")
                        state.error != null -> PlannerWarning(state.error)
                    }
                }
            }
            val validDelay = state.draft.progress != PlannerProgress.DELAYED || !state.draft.departureTime.isNullOrBlank()
            Button(
                onClick = {
                    when {
                        stale -> onRefresh()
                        option != null -> onApply(option.id)
                        else -> onPreview()
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 52.dp),
                enabled = isOnline && !busy && (stale || validDelay),
            ) {
                Text(
                    when {
                        state.applying -> "Applying…"
                        state.loading -> "Checking the schedule…"
                        stale -> "Refresh trip"
                        option != null -> "Apply changes"
                        preview != null -> "Check again"
                        else -> "Preview changes"
                    },
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun FlexibleVisits(state: PlannerUiState, onEdit: (PlannerDraft) -> Unit) {
    if (state.flexibleCandidates.isEmpty()) {
        PlannerCaption("Bookings and fixed times stay in place. Untimed visits can move.")
        return
    }
    Column {
        Text("Which times can move?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        PlannerCaption("Untimed visits can move. Bookings and unchecked times stay fixed.")
        state.flexibleCandidates.forEach { stop ->
            val ids = state.draft.flexible
            val checked = stop.id in ids
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(checked, role = Role.Checkbox, onValueChange = {
                        onEdit(state.draft.copy(flexible = if (it) ids + stop.id else ids - stop.id))
                    }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Checkbox(checked, onCheckedChange = null)
                Text(stop.start?.time.orEmpty(), style = MaterialTheme.typography.labelLarge)
                Text(stop.title, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProgressControls(state: PlannerUiState, onEdit: (PlannerDraft) -> Unit) {
    val stop = requireNotNull(state.stop)
    val colors = LocalIllucColors.current
    val draft = state.draft
    val choices = listOf(
        Triple(PlannerProgress.COMPLETED, "Done", Icons.Rounded.Check),
        Triple(PlannerProgress.DELAYED, "Delayed", Icons.Rounded.Schedule),
        Triple(PlannerProgress.SKIPPED, "Skip", Icons.Rounded.SkipNext),
    )
    FlowRow(
        Modifier.fillMaxWidth().background(colors.selected, RoundedCornerShape(28.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        choices.forEach { (progress, label, icon) ->
            if (progress == PlannerProgress.DELAYED && !stop.canReportDelay()) return@forEach
            val active = draft.progress == progress
            val tint = if (active) colors.onAction else colors.primaryText
            Row(
                modifier = Modifier.clip(CircleShape).background(if (active) colors.action else colors.selected)
                    .selectable(active, role = Role.RadioButton, onClick = { onEdit(draft.copy(progress = progress)) })
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(icon, null, Modifier.size(17.dp), tint = tint)
                Text(label, style = MaterialTheme.typography.labelLarge, color = tint)
            }
        }
    }
    if (draft.progress == PlannerProgress.DELAYED) {
        DepartureTime(draft.departureTime) { onEdit(draft.copy(departureTime = it)) }
    }
    if (stop.progress != PlannerProgress.PLANNED) {
        TextButton(onClick = { onEdit(draft.copy(progress = PlannerProgress.PLANNED)) }) {
            if (draft.progress == PlannerProgress.PLANNED) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
            Text("Mark as planned")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DepartureTime(value: String?, onChange: (String) -> Unit) {
    val time = DateTimeFormatting.parseLocalTime(value.orEmpty())
    var pickTime by rememberSaveable { mutableStateOf(false) }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("New departure", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Surface(shape = CircleShape, border = BorderStroke(1.dp, LocalIllucColors.current.divider)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = time != null && time.toSecondOfDay() >= 900, onClick = { time?.let { onChange(it.minusMinutes(15).toString()) } }) {
                    Icon(Icons.Rounded.Remove, "15 minutes earlier")
                }
                TextButton(onClick = { pickTime = true }) { Text(value ?: "Set time", fontWeight = FontWeight.Bold) }
                IconButton(enabled = time != null && time.toSecondOfDay() < 85500, onClick = { time?.let { onChange(it.plusMinutes(15).toString()) } }) {
                    Icon(Icons.Rounded.Add, "15 minutes later")
                }
            }
        }
    }
    if (pickTime) IllucTimePickerDialog(
        title = "New departure",
        initialTime24h = value,
        onSelect = { onChange(it); pickTime = false },
        onDismiss = { pickTime = false },
    )
}

@Composable
private fun PlannerForecast(day: DayWeather) {
    val colors = LocalIllucColors.current
    val rain = day.plannerRainHours()
    val start = (day.hourly.indexOfFirst { DateTimeFormatting.parseLocalTime(it.time)?.hour in rain } - 1).coerceAtLeast(0)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            day.hourly.drop(start).take(6).forEach { point ->
                val wet = DateTimeFormatting.parseLocalTime(point.time)?.hour in rain
                val accent = if (wet) gapPreviewColor() else colors.primaryText
                val weather = WeatherFormatting.describeWeatherCode(point.weatherCode)
                Column(
                    Modifier.background(if (wet) accent.copy(alpha = 0.1f) else colors.selected, RoundedCornerShape(14.dp))
                        .padding(11.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text(point.time, color = accent, style = MaterialTheme.typography.labelMedium)
                    Icon(weatherStrokeIcon(weather.icon), weather.label, Modifier.size(22.dp), tint = accent)
                    Text(point.precipitationProbabilityPct?.let { "$it%" } ?: "N/A", color = accent, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        PlannerCaption("Chance of rain · ${day.locationLabel}")
    }
}
