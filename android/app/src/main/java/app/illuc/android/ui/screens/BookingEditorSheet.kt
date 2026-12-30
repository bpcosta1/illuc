package app.illuc.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.EditorSheet
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.IllucTimePickerDialog
import app.illuc.android.ui.components.destructiveColor
import app.illuc.android.ui.state.BookingEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

@Composable
fun BookingEditorSheet(
    state: BookingEditorUiState,
    allStops: List<ItineraryStop>,
    stays: List<TripStay>,
    transports: List<TripTransport>,
    isOnline: Boolean,
    onUpdate: ((BookingEditorUiState) -> BookingEditorUiState) -> Unit,
    onSave: () -> Unit,
    onReloadConflict: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var pickStartDate by remember { mutableStateOf(false) }
    var pickStartTime by remember { mutableStateOf(false) }
    var pickEndDate by remember { mutableStateOf(false) }
    var pickEndTime by remember { mutableStateOf(false) }

    if (pickStartDate) {
        IllucDatePickerDialog(
            initialIsoDate = state.startDate,
            onSelect = { d -> onUpdate { it.copy(startDate = d) }; pickStartDate = false },
            onClear = { onUpdate { it.copy(startDate = "", startTime = "") }; pickStartDate = false },
            onDismiss = { pickStartDate = false },
        )
    }
    if (pickEndDate) {
        IllucDatePickerDialog(
            initialIsoDate = state.endDate.ifBlank { state.startDate },
            onSelect = { d -> onUpdate { it.copy(endDate = d) }; pickEndDate = false },
            onClear = { onUpdate { it.copy(endDate = "", endTime = "") }; pickEndDate = false },
            onDismiss = { pickEndDate = false },
        )
    }
    if (pickStartTime) {
        IllucTimePickerDialog(
            title = "Confirmed start time",
            initialTime24h = state.startTime,
            onSelect = { t -> onUpdate { it.copy(startTime = t) }; pickStartTime = false },
            onClear = { onUpdate { it.copy(startTime = "") }; pickStartTime = false },
            onDismiss = { pickStartTime = false },
        )
    }
    if (pickEndTime) {
        IllucTimePickerDialog(
            title = "Confirmed end time",
            initialTime24h = state.endTime,
            onSelect = { t -> onUpdate { it.copy(endTime = t) }; pickEndTime = false },
            onClear = { onUpdate { it.copy(endTime = "") }; pickEndTime = false },
            onDismiss = { pickEndTime = false },
        )
    }

    EditorSheet(
        title = if (state.isEditing) "Edit booking" else "Add booking",
        confirm = "Save booking",
        onClose = onClose,
        onSave = onSave,
        enabled = isOnline && state.conflict == null && state.title.isNotBlank(),
        saving = state.isSaving,
    ) {
        state.conflict?.let { conflict ->
            Surface(shape = RoundedCornerShape(14.dp), color = colors.errorContainer) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(conflict.message, style = MaterialTheme.typography.bodySmall, color = colors.error)
                    TextButton(onClick = onReloadConflict) { Text("Reload latest trip") }
                }
            }
        }
        state.errorMessage?.let { err ->
            Text(err, color = destructiveColor, style = MaterialTheme.typography.bodySmall)
        }
        IllucLabeledTextField(
            label = "Title *",
            value = state.title,
            onValueChange = { v -> onUpdate { it.copy(title = v.take(200)) } },
            placeholder = { Text("e.g. Palácio da Bolsa, Porto River Hotel") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Category", style = MaterialTheme.typography.labelLarge, color = colors.secondaryText)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(BookingCategory.entries, key = { it.apiValue }) { cat ->
                FilterChip(
                    selected = state.category == cat,
                    onClick = { onUpdate { it.copy(category = cat) } },
                    label = { Text(cat.label) },
                )
            }
        }
        IllucLabeledTextField(
            label = "Provider",
            value = state.provider,
            onValueChange = { v -> onUpdate { it.copy(provider = v.take(200)) } },
            placeholder = { Text("e.g. CP Comboios, TAP Air Portugal") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        IllucLabeledTextField(
            label = "Reference code (shared)",
            value = state.referenceCode,
            onValueChange = { v -> onUpdate { it.copy(referenceCode = v.take(120)) } },
            placeholder = { Text("e.g. PNR9X4") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        IllucLabeledTextField(
            label = "Booking link (optional)",
            value = state.url,
            onValueChange = { v -> onUpdate { it.copy(url = v.take(2048)) } },
            placeholder = { Text("https://...") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Confirmed schedule (optional)", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DatePickerField(
                label = "Start date",
                isoDate = state.startDate,
                placeholder = "Optional",
                onClick = { pickStartDate = true },
                onClear = state.startDate.takeIf { it.isNotBlank() }?.let { { onUpdate { s -> s.copy(startDate = "", startTime = "") } } },
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp).clickable { pickStartTime = true },
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("Start time", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                    Text(state.startTime.ifBlank { "Optional" }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DatePickerField(
                label = "End date",
                isoDate = state.endDate,
                placeholder = "Optional",
                onClick = { pickEndDate = true },
                onClear = state.endDate.takeIf { it.isNotBlank() }?.let { { onUpdate { s -> s.copy(endDate = "", endTime = "") } } },
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp).clickable { pickEndTime = true },
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("End time", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                    Text(state.endTime.ifBlank { "Optional" }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        IllucLabeledTextField(
            label = "Notes (visible to trip members)",
            value = state.notes,
            onValueChange = { v -> onUpdate { it.copy(notes = v.take(2000)) } },
            singleLine = false,
            minLines = 2,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Link to events (optional)", style = MaterialTheme.typography.titleSmall)
        stays.forEach { stay ->
            FilterChip(
                selected = stay.id in state.stayIds,
                onClick = { onUpdate { it.copy(stayIds = it.stayIds.toggle(stay.id)) } },
                label = { Text("Stay · ${stay.title}") },
            )
        }
        transports.forEach { journey ->
            FilterChip(
                selected = journey.id in state.transportIds,
                onClick = { onUpdate { it.copy(transportIds = it.transportIds.toggle(journey.id)) } },
                label = { Text("Transportation · ${journey.title}") },
            )
        }
        if (allStops.isEmpty() && stays.isEmpty() && transports.isEmpty()) {
            Text(
                text = "You can link this confirmation to events later.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        } else {
            allStops.forEach { stop ->
                val linked = stop.id in state.stopIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdate { cur ->
                                cur.copy(stopIds = if (linked) cur.stopIds - stop.id else cur.stopIds + stop.id)
                            }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked = linked,
                        onCheckedChange = { c ->
                            onUpdate { cur ->
                                cur.copy(stopIds = if (c) cur.stopIds + stop.id else cur.stopIds - stop.id)
                            }
                        },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(stop.title, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = DateTimeFormatting.formatMapDayPill(stop.dayDate),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            }
        }
    }
}
