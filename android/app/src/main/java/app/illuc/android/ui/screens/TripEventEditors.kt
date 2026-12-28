package app.illuc.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.illuc.android.data.api.WriteTransportSegmentRequest
import app.illuc.android.data.model.DayOrigin
import app.illuc.android.data.model.DayOriginMode
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TransportMode
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.EditorSheet
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.IllucTimePickerDialog
import app.illuc.android.ui.state.TripEventDraft
import app.illuc.android.ui.state.TripEventEditorState
import app.illuc.android.util.DateTimeFormatting

@Composable
internal fun AddTripEventDialog(
    onVisit: (StopCategory) -> Unit,
    onStay: () -> Unit,
    onTransport: () -> Unit,
    supportsTripEvents: Boolean,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add to trip") },
        text = {
            Column {
                TextButton(onClick = { onVisit(StopCategory.ACTIVITY) }) { Text("Activity") }
                TextButton(onClick = { onVisit(StopCategory.FOOD) }) { Text("Food & drink") }
                if (supportsTripEvents) {
                    TextButton(onClick = onStay) { Text("Stay") }
                    TextButton(onClick = onTransport) { Text("Transportation") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripEventEditorSheet(
    state: TripEventEditorState,
    snapshot: TripSnapshot,
    canEdit: Boolean,
    isOnline: Boolean,
    onChange: (TripEventDraft) -> Unit,
    onSave: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val draft = state.draft
    val title = when (draft) {
        is TripEventDraft.Stay -> if (draft.id == null) "Add stay" else "Stay"
        is TripEventDraft.Transport -> if (draft.id == null) "Add transportation" else "Transportation"
        is TripEventDraft.Origin -> "Change day origin"
    }
    val eventTitle = when (draft) {
        is TripEventDraft.Stay -> draft.request.title.takeIf { draft.id != null }
        is TripEventDraft.Transport -> draft.request.title.takeIf { draft.id != null }
        is TripEventDraft.Origin -> null
    }
    val writable = canEdit && isOnline && !state.saving
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete && eventTitle != null) {
        ConfirmDestructiveDialog(
            title = "Delete event?",
            body = "Delete “$eventTitle”? Linked booking confirmations and tickets will remain.",
            confirmLabel = "Delete event",
            onConfirm = { confirmDelete = false; onSave(true) },
            onDismiss = { confirmDelete = false },
        )
    }

    EditorSheet(
        title = title,
        confirm = "Save",
        onClose = onClose,
        onSave = { onSave(false) },
        enabled = writable,
        saving = state.saving,
    ) {
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!isOnline && canEdit) Text("Connect to save changes.")
        when (draft) {
            is TripEventDraft.Stay -> {
                val stay = draft.request
                if (draft.needsReview) Text("Review the dates for this imported stay.")
                EventField("Title", stay.title, writable) { onChange(draft.copy(request = stay.copy(title = it))) }
                if (snapshot.savedPlaces.isNotEmpty() && writable) {
                    var picking by remember { mutableStateOf(false) }
                    TextButton(onClick = { picking = !picking }) { Text("Choose a saved place") }
                    if (picking) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            snapshot.savedPlaces.forEach { place ->
                                FilterChip(
                                    selected = place.id == stay.savedPlaceId,
                                    onClick = {
                                        onChange(draft.copy(request = stay.copy(
                                            savedPlaceId = place.id,
                                            location = place.location,
                                            title = stay.title.ifBlank { place.location.name },
                                        )))
                                        picking = false
                                    },
                                    label = { Text(place.location.name) },
                                )
                            }
                        }
                    }
                }
                EventLocationFields("Property", stay.location, writable) { location ->
                    onChange(draft.copy(request = stay.copy(location = location, savedPlaceId = null)))
                }
                EventMomentFields("Check-in", stay.checkInDate, stay.checkInTime, writable,
                    onDate = { onChange(draft.copy(request = stay.copy(checkInDate = it))) },
                    onTime = { onChange(draft.copy(request = stay.copy(checkInTime = it))) },
                )
                EventMomentFields("Checkout", stay.checkOutDate, stay.checkOutTime, writable,
                    onDate = { onChange(draft.copy(request = stay.copy(checkOutDate = it))) },
                    onTime = { onChange(draft.copy(request = stay.copy(checkOutTime = it))) },
                )
                EventField("Time zone", stay.timeZone.orEmpty(), writable, "Europe/Lisbon") {
                    onChange(draft.copy(request = stay.copy(timeZone = it.ifBlank { null })))
                }
                EventToggle("Tentative stay", stay.tentative, writable) {
                    onChange(draft.copy(request = stay.copy(tentative = it)))
                }
                EventField("Notes", stay.notes.orEmpty(), writable, multiline = true) {
                    onChange(draft.copy(request = stay.copy(notes = it.ifBlank { null })))
                }
            }
            is TripEventDraft.Transport -> {
                val journey = draft.request
                EventField("Title", journey.title, writable) { onChange(draft.copy(request = journey.copy(title = it))) }
                TransportModes(journey.mode, writable) { onChange(draft.copy(request = journey.copy(mode = it))) }
                if (journey.mode == TransportMode.CUSTOM) {
                    EventField("Custom mode", journey.customModeLabel.orEmpty(), writable) {
                        onChange(draft.copy(request = journey.copy(customModeLabel = it.ifBlank { null })))
                    }
                }
                EventToggle("Show on itinerary", journey.showOnItinerary, writable) {
                    onChange(draft.copy(request = journey.copy(showOnItinerary = it)))
                }
                journey.segments.forEachIndexed { index, segment ->
                    HorizontalDivider()
                    Text("Segment ${index + 1}", style = MaterialTheme.typography.titleMedium)
                    TransportSegmentFields(segment, writable) { updated ->
                        val segments = journey.segments.toMutableList().apply { set(index, updated) }
                        onChange(draft.copy(request = journey.copy(segments = segments)))
                    }
                    if (journey.segments.size > 1 && writable) {
                        TextButton(onClick = {
                            val segments = journey.segments.filterIndexed { position, _ -> position != index }
                            onChange(draft.copy(request = journey.copy(segments = segments)))
                        }) { Text("Remove segment ${index + 1}") }
                    }
                }
                if (journey.segments.size < 20 && writable) {
                    TextButton(onClick = {
                        val segments = journey.segments + WriteTransportSegmentRequest()
                        onChange(draft.copy(request = journey.copy(segments = segments)))
                    }) { Text("Add segment") }
                }
                EventField("Notes", journey.notes.orEmpty(), writable, multiline = true) {
                    onChange(draft.copy(request = journey.copy(notes = it.ifBlank { null })))
                }
            }
            is TripEventDraft.Origin -> {
                val origin = draft.request.origin
                fun change(value: DayOrigin?) = onChange(draft.copy(request = draft.request.copy(origin = value)))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(origin == null, { change(null) }, { Text("Automatic") }, enabled = writable)
                    FilterChip(origin?.mode == DayOriginMode.NONE, { change(DayOrigin(DayOriginMode.NONE)) },
                        { Text("No origin") }, enabled = writable)
                    FilterChip(origin?.mode == DayOriginMode.CUSTOM, { change(DayOrigin(DayOriginMode.CUSTOM, location = origin?.location)) },
                        { Text("Custom place") }, enabled = writable)
                    snapshot.stays.forEach { stay ->
                        FilterChip(origin?.stayId == stay.id, { change(DayOrigin(DayOriginMode.STAY, stayId = stay.id)) },
                            { Text(stay.title) }, enabled = writable)
                    }
                }
                if (origin?.mode == DayOriginMode.CUSTOM) {
                    EventLocationFields("Starting place", origin.location, writable) {
                        change(origin.copy(location = it))
                    }
                }
            }
        }
        if (eventTitle != null && writable) {
            TextButton(onClick = { confirmDelete = true }) { Text("Delete event") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransportModes(mode: TransportMode?, writable: Boolean, onMode: (TransportMode) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TransportMode.entries.filter { it != TransportMode.UNSPECIFIED || mode == it }.forEach { option ->
            FilterChip(mode == option, { onMode(option) }, { Text(option.label) }, enabled = writable)
        }
    }
}

@Composable
private fun TransportSegmentFields(
    segment: WriteTransportSegmentRequest,
    writable: Boolean,
    onChange: (WriteTransportSegmentRequest) -> Unit,
) {
    Text("Segment mode", style = MaterialTheme.typography.labelLarge)
    FilterChip(segment.mode == null, { onChange(segment.copy(mode = null)) }, { Text("Journey mode") }, enabled = writable)
    TransportModes(segment.mode, writable) { onChange(segment.copy(mode = it)) }
    if (segment.mode == TransportMode.CUSTOM) {
        EventField("Segment custom mode", segment.customModeLabel.orEmpty(), writable) {
            onChange(segment.copy(customModeLabel = it.ifBlank { null }))
        }
    }
    EventField("Carrier", segment.carrier.orEmpty(), writable) { onChange(segment.copy(carrier = it.ifBlank { null })) }
    EventField("Service number", segment.serviceNumber.orEmpty(), writable) {
        onChange(segment.copy(serviceNumber = it.ifBlank { null }))
    }
    EventLocationFields("Departure", segment.departureLocation, writable) { onChange(segment.copy(departureLocation = it)) }
    EventMomentFields("Departure", segment.departureDate, segment.departureTime, writable,
        onDate = { onChange(segment.copy(departureDate = it)) },
        onTime = { onChange(segment.copy(departureTime = it)) },
    )
    EventField("Departure time zone", segment.departureTimeZone.orEmpty(), writable, "Europe/Lisbon") {
        onChange(segment.copy(departureTimeZone = it.ifBlank { null }))
    }
    EventLocationFields("Arrival", segment.arrivalLocation, writable) { onChange(segment.copy(arrivalLocation = it)) }
    EventMomentFields("Arrival", segment.arrivalDate, segment.arrivalTime, writable,
        onDate = { onChange(segment.copy(arrivalDate = it)) },
        onTime = { onChange(segment.copy(arrivalTime = it)) },
    )
    EventField("Arrival time zone", segment.arrivalTimeZone.orEmpty(), writable, "America/New_York") {
        onChange(segment.copy(arrivalTimeZone = it.ifBlank { null }))
    }
    EventField("Segment notes", segment.notes.orEmpty(), writable, multiline = true) {
        onChange(segment.copy(notes = it.ifBlank { null }))
    }
}

@Composable
private fun EventLocationFields(label: String, location: PlaceLocation?, writable: Boolean, onChange: (PlaceLocation?) -> Unit) {
    EventField("$label name", location?.name.orEmpty(), writable) { name ->
        onChange(if (name.isBlank()) null else location?.copy(name = name) ?: PlaceLocation(name))
    }
    if (location != null) {
        EventField("$label address", location.address.orEmpty(), writable) {
            onChange(location.copy(address = it.ifBlank { null }))
        }
    }
}

@Composable
private fun EventMomentFields(
    label: String,
    date: String?,
    time: String?,
    writable: Boolean,
    onDate: (String?) -> Unit,
    onTime: (String?) -> Unit,
) {
    var chooseDate by remember { mutableStateOf(false) }
    var chooseTime by remember { mutableStateOf(false) }
    if (chooseDate) IllucDatePickerDialog(
        initialIsoDate = date.orEmpty(),
        onSelect = { onDate(it); chooseDate = false },
        onClear = { onDate(null); chooseDate = false },
        onDismiss = { chooseDate = false },
    )
    if (chooseTime) IllucTimePickerDialog(
        title = "$label time",
        initialTime24h = time.orEmpty(),
        onSelect = { onTime(it); chooseTime = false },
        onClear = { onTime(null); chooseTime = false },
        onDismiss = { chooseTime = false },
    )
    if (writable) {
        DatePickerField(
            label = "$label date",
            isoDate = date.orEmpty(),
            onClick = { chooseDate = true },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "Optional",
        )
        TextButton(onClick = { chooseTime = true }) { Text("$label time · ${time ?: "Optional"}") }
    } else {
        Text(listOfNotNull(DateTimeFormatting.formatFullDate(date), time).joinToString(" · ").ifBlank { "$label date and time pending" })
    }
}

@Composable
private fun EventField(
    label: String,
    value: String,
    writable: Boolean,
    example: String? = null,
    multiline: Boolean = false,
    onChange: (String) -> Unit,
) {
    if (!writable) {
        if (value.isNotBlank()) {
            Column {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(value, style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }
    IllucLabeledTextField(
        label = label,
        value = value,
        onValueChange = onChange,
        placeholder = { example?.let { Text(it) } },
        singleLine = !multiline,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun EventToggle(label: String, checked: Boolean, writable: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange, enabled = writable)
    }
}
