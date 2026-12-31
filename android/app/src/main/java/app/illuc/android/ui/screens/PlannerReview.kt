package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.PlannerPreview
import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.data.model.PlannerRow
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.ui.maps.gapPreviewColor
import app.illuc.android.ui.theme.LocalIllucColors

@Composable
internal fun PlannerCaption(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalIllucColors.current.secondaryText)
}

@Composable
internal fun PlannerWarning(text: String) {
    val dark = LocalIllucColors.current.isDark
    Surface(
        color = if (dark) Color(0xff402a13) else Color(0xfffff2df),
        contentColor = if (dark) Color(0xffffdcac) else Color(0xff603606),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.WarningAmber, null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun PlannerReview(
    day: ItineraryDay,
    preview: PlannerPreview,
    choice: Int,
    enabled: Boolean,
    onChoice: (Int) -> Unit,
) {
    val accent = gapPreviewColor()
    val colors = LocalIllucColors.current
    preview.message?.let { PlannerCaption(it) }
    preview.options.forEachIndexed { index, option ->
        val selected = index == choice
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (selected) accent.copy(alpha = 0.08f) else colors.surface,
            border = if (selected) BorderStroke(1.5.dp, accent) else BorderStroke(1.dp, colors.divider),
        ) {
            Row(
                Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton) { onChoice(index) }
                    .padding(15.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                RadioButton(selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = accent))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(option.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    PlannerCaption(option.reason)
                    option.savedMinutes?.takeIf { it > 0 }?.let {
                        Text("$it min less travel", color = accent, style = MaterialTheme.typography.labelLarge)
                    }
                    option.warning?.let { PlannerWarning(it) }
                }
            }
        }
    }
    val option = preview.options.getOrNull(choice) ?: return
    val current = preview.current.associateBy { it.stopId }
    val names = day.stops.associate { it.id to it.title }
    val changes = option.changedStopIds.toSet()
    Text(
        if (changes.size == 1) "1 stop affected" else "${changes.size} stops affected",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
    )
    option.rows.forEachIndexed { index, row ->
        val changed = row.stopId in changes
        val before = current[row.stopId]
        val mode = row.mode?.let { TravelLegMode.fromApi(it) }
        if (mode != null && mode != TravelLegMode.SKIP) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(travelLegModeIcon(mode), null, Modifier.size(16.dp), tint = colors.secondaryText)
                PlannerCaption("${mode.label} · " + (row.travelMinutes?.let { "$it min" } ?: "Time unavailable"))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val tint = if (changed) accent else colors.primaryText
            Text("${index + 1}", color = tint, style = MaterialTheme.typography.titleMedium)
            Column(Modifier.weight(1f)) {
                Text(names[row.stopId].orEmpty(), color = tint, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (changed && before != null) {
                    val previousIndex = preview.current.indexOf(before)
                    PlannerCaption("Was #${previousIndex + 1} · ${before.scheduleLabel()}")
                }
                Text(row.scheduleLabel(), style = MaterialTheme.typography.bodyMedium, color = tint)
            }
            if (row.fixed && row.progress.let { it == null || it == PlannerProgress.PLANNED.apiValue }) {
                Icon(Icons.Rounded.Lock, "Fixed time", Modifier.size(17.dp), tint = colors.secondaryText)
            }
        }
    }
}

internal fun PlannerRow.scheduleLabel() = buildList {
    add(startTime ?: "No start time")
    val status = PlannerProgress.fromApi(progress)
    if (status != PlannerProgress.SKIPPED && departureTime == null) durationMinutes?.let { add("$it min") }
    if (status != PlannerProgress.PLANNED) add(status.label)
    departureTime?.let { add("Leave at $it") }
}.joinToString(" · ")
