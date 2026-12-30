package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

@Composable
fun AddSavedPlaceToDayDialog(
    place: SavedPlace,
    availableDays: List<String>,
    defaultDay: String,
    isOnline: Boolean,
    onSetDates: (() -> Unit)? = null,
    onConfirm: (dayDate: String, category: StopCategory, copyNotes: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var selectedDay by remember(place.id) { mutableStateOf(defaultDay) }
    var category by remember(place.id) { mutableStateOf(StopCategory.ACTIVITY) }
    var copyNotes by remember(place.id) { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        IllucDatePickerDialog(
            initialIsoDate = selectedDay,
            onSelect = { selectedDay = it; showDatePicker = false },
            onDismiss = { showDatePicker = false },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Add to itinerary", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(place.location.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (availableDays.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableDays, key = { it }) { date ->
                            val active = selectedDay == date
                            FilterChip(
                                selected = active,
                                onClick = { selectedDay = date },
                                label = { Text(DateTimeFormatting.formatMapDayPill(date)) },
                            )
                        }
                    }
                }
                DatePickerField(
                    label = "Day",
                    isoDate = selectedDay,
                    placeholder = "Pick a date",
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (availableDays.isEmpty()) {
                    Text(
                        text = "This trip has no dates yet. Pick a date for this visit, or set trip dates first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    if (onSetDates != null) {
                        TextButton(onClick = onSetDates) {
                            Text("Set dates")
                        }
                    }
                }
                Text("Category", style = MaterialTheme.typography.labelLarge, color = colors.secondaryText)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(StopCategory.ACTIVITY, StopCategory.FOOD), key = { it.apiValue }) { item ->
                        FilterChip(
                            selected = category == item,
                            onClick = { category = item },
                            label = { Text(item.label) },
                        )
                    }
                }
                if (!place.notes.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.canvas,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { copyNotes = !copyNotes }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(checked = copyNotes, onCheckedChange = { copyNotes = it })
                            Column(Modifier.weight(1f)) {
                                Text("Copy saved note to this visit", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = "Saved place notes and visit notes stay independent after adding.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            IllucActionButton(
                enabled = isOnline && DateTimeFormatting.isValidIsoDate(selectedDay),
                onClick = { onConfirm(selectedDay, category, copyNotes) },
            ) {
                Text("Add to day")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
