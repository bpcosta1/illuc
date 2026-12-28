package app.illuc.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ConflictDraftBanner
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.EditorSheet
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.TimeZonePickerField
import app.illuc.android.ui.components.TimeZonePickerSheet
import app.illuc.android.ui.components.TimeZoneQuickPick
import app.illuc.android.ui.maps.LocationProvenance
import app.illuc.android.ui.maps.LocationSearch
import app.illuc.android.ui.maps.point
import app.illuc.android.ui.state.TripDraft
import app.illuc.android.ui.state.TripEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TimeZoneCatalog
import app.illuc.android.util.TripPlanningLogic
import app.illuc.android.util.SchedulePlanningEngine

private enum class TripDateTarget { START, END }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripEditorScreen(
    state: TripEditorUiState,
    snapshot: TripSnapshot? = null,
    isOnline: Boolean,
    mapsCapabilities: MapCapabilities?,
    onLocationLookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onUpdateDraft: ((TripDraft) -> TripDraft) -> Unit,
    onSave: () -> Unit,
    onReloadConflict: (keepDraft: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    val draft = state.draft
    var confirmed by remember(draft.destination, draft.homeTimeZone) { mutableStateOf(false) }
    var showDestinationSearch by remember { mutableStateOf(false) }
    var showTimeZonePicker by remember { mutableStateOf(false) }
    var dateTarget by remember { mutableStateOf<TripDateTarget?>(null) }

    val referenceDate = remember(draft.startDate, draft.endDate) {
        DateTimeFormatting.parseLocalDate(draft.startDate)
            ?: DateTimeFormatting.parseLocalDate(draft.endDate)
    }

    val quickPicks = remember {
        listOf(TimeZoneQuickPick(label = "This phone", timeZoneId = TimeZoneCatalog.defaultDeviceTimeZoneId()))
    }

    if (showTimeZonePicker) {
        TimeZonePickerSheet(
            title = "Home time zone",
            currentTimeZone = draft.homeTimeZone,
            referenceDate = referenceDate,
            quickPicks = quickPicks,
            onSelect = { zone ->
                onUpdateDraft { it.copy(homeTimeZone = zone) }
                showTimeZonePicker = false
            },
            onClear = {
                onUpdateDraft { it.copy(homeTimeZone = "") }
                showTimeZonePicker = false
            },
            onDismiss = { showTimeZonePicker = false },
        )
    }

    dateTarget?.let { target ->
        val initialIso = when (target) {
            TripDateTarget.START -> draft.startDate.ifBlank { draft.endDate }
            TripDateTarget.END -> draft.endDate.ifBlank { draft.startDate }
        }
        IllucDatePickerDialog(
            initialIsoDate = initialIso,
            onSelect = { selected ->
                onUpdateDraft { prev ->
                    when (target) {
                        TripDateTarget.START -> prev.copy(startDate = selected)
                        TripDateTarget.END -> prev.copy(endDate = selected)
                    }
                }
                dateTarget = null
            },
            onClear = {
                onUpdateDraft { prev ->
                    when (target) {
                        TripDateTarget.START -> prev.copy(startDate = "")
                        TripDateTarget.END -> prev.copy(endDate = "")
                    }
                }
                dateTarget = null
            },
            onDismiss = { dateTarget = null },
        )
    }

    EditorSheet(
        title = if (draft.isEditing) "Edit trip" else "New trip",
        confirm = if (draft.isEditing) "Save trip" else "Create trip",
        onClose = onClose,
        onSave = onSave,
        enabled = !state.isReloading && state.conflict == null && (draft.isEditing || confirmed),
        saving = state.isSaving,
    ) {
        if (!isOnline) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.canvas,
                border = BorderStroke(1.dp, colors.sunsetAccent),
            ) {
                Text(
                    text = "Offline. Saving needs a connection to your server - your draft will stay here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primaryText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                )
            }
        }

        if (state.conflict != null) {
            ConflictDraftBanner(
                message = state.conflict.message,
                expectedRevision = state.conflict.expectedRevision,
                currentRevision = state.conflict.currentRevision,
                isReloading = state.isReloading,
                onReloadKeepDraft = { onReloadConflict(true) },
                onReloadDiscardDraft = { onReloadConflict(false) },
            )
        }

        state.latestTrip?.let { latest ->
            Text("Latest saved trip: ${latest.title}", style = MaterialTheme.typography.bodyMedium)
            latest.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text("Saving reapplies your changed fields.", style = MaterialTheme.typography.bodySmall)
        }

        if (!state.errorMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.errorContainer,
            ) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                )
            }
        }

        IllucLabeledTextField(
            value = draft.title,
            onValueChange = { v -> onUpdateDraft { it.copy(title = v) } },
            label = "Trip name *",
            placeholder = { Text("e.g. Warsaw & Kyoto Autumn") },
            isError = state.fieldErrors["title"] != null,
            supportingText = state.fieldErrors["title"]?.let { msg -> { Text(msg, color = colors.error) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DatePickerField(
                label = "Start date",
                isoDate = draft.startDate,
                placeholder = "Optional",
                errorText = state.fieldErrors["startDate"],
                onClick = { dateTarget = TripDateTarget.START },
                onClear = if (draft.startDate.isNotBlank()) {
                    { onUpdateDraft { it.copy(startDate = "") } }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            )

            DatePickerField(
                label = "End date",
                isoDate = draft.endDate,
                placeholder = "Optional",
                errorText = state.fieldErrors["endDate"],
                onClick = { dateTarget = TripDateTarget.END },
                onClear = if (draft.endDate.isNotBlank()) {
                    { onUpdateDraft { it.copy(endDate = "") } }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        val dateChangePreview = remember(snapshot, draft.isEditing, draft.startDate, draft.endDate) {
            if (draft.isEditing && snapshot != null && snapshot.trip.id == draft.tripId) {
                TripPlanningLogic.previewTripDateChange(
                    snapshot = snapshot,
                    newStartDate = draft.startDate.trim().ifEmpty { null },
                    newEndDate = draft.endDate.trim().ifEmpty { null },
                )
            } else {
                null
            }
        }
        val deltaDays = dateChangePreview?.startDeltaDays ?: 0L
        if (dateChangePreview != null && (
                dateChangePreview.stopsOutsideRange > 0 ||
                    dateChangePreview.namedDaysOutsideRange > 0 ||
                    (deltaDays != 0L && (dateChangePreview.flexibleShiftCount > 0 || dateChangePreview.fixedKeptCount > 0))
                )
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.canvas,
                border = BorderStroke(1.dp, colors.divider),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (dateChangePreview.stopsOutsideRange > 0 || dateChangePreview.namedDaysOutsideRange > 0) {
                        val parts = buildList {
                            if (dateChangePreview.stopsOutsideRange > 0) {
                                add("${dateChangePreview.stopsOutsideRange} ${if (dateChangePreview.stopsOutsideRange == 1) "stop" else "stops"}")
                            }
                            if (dateChangePreview.namedDaysOutsideRange > 0) {
                                add("${dateChangePreview.namedDaysOutsideRange} named ${if (dateChangePreview.namedDaysOutsideRange == 1) "day" else "days"}")
                            }
                        }.joinToString(" and ")
                        Text(
                            text = "$parts fall outside the new dates and will remain visible.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.primaryText,
                        )
                    }
                    if (deltaDays != 0L && dateChangePreview.flexibleShiftCount > 0) {
                        val delta = if (deltaDays > 0) "+$deltaDays" else "$deltaDays"
                        val dayWord = if (kotlin.math.abs(deltaDays) == 1L) "day" else "days"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onUpdateDraft { it.copy(shiftFlexibleDays = !it.shiftFlexibleDays) } },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(
                                checked = draft.shiftFlexibleDays,
                                onCheckedChange = { checked -> onUpdateDraft { it.copy(shiftFlexibleDays = checked) } },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Shift flexible plans by $delta $dayWord",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.primaryText,
                                )
                                Text(
                                    text = "${dateChangePreview.flexibleShiftCount} flexible stop${if (dateChangePreview.flexibleShiftCount == 1) "" else "s"} will shift. " +
                                        "${dateChangePreview.fixedKeptCount} booked, transport, or lodging stop${if (dateChangePreview.fixedKeptCount == 1) "" else "s"} stay fixed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (draft.isEditing && snapshot != null && snapshot.trip.id == draft.tripId) {
            val warnings = remember(snapshot, draft.startDate, draft.endDate, draft.shiftFlexibleDays) {
                SchedulePlanningEngine.analyzeFixedConfirmationShift(
                    snapshot.trip,
                    snapshot.days,
                    TripPlanningLogic.effectiveBookingsForTrip(snapshot),
                    draft.startDate,
                    draft.endDate,
                    draft.shiftFlexibleDays,
                    snapshot,
                ).warningLines
            }
            FixedConfirmationShiftCard(warnings = warnings)
        }

        Column {
            val destination = draft.destination
            val canEditDestination = !state.isSaving && !state.isReloading
            val searchCapabilities = mapsCapabilities?.takeIf { it.geocoding || it.autocomplete }
            val suggestedZone = destination?.metadata?.timeZone?.trim()?.takeIf { it.isNotEmpty() }
            Text("Destination", style = MaterialTheme.typography.titleSmall)
            if (destination != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, colors.divider),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Destination confirmed: ${destination.name}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primaryText,
                        )
                        destination.address?.takeIf { it != destination.name }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                        LocationProvenance(destination)
                        if (suggestedZone != null) {
                            val friendlyZone = DateTimeFormatting.shortZoneLabel(suggestedZone) ?: suggestedZone
                            if (draft.homeTimeZone == suggestedZone) {
                                Text(
                                    text = "Time zone confirmed: $friendlyZone ($suggestedZone)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            } else if (canEditDestination) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Suggested time zone: $friendlyZone",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { onUpdateDraft { it.copy(homeTimeZone = suggestedZone) } }) {
                                        Text("Use $friendlyZone")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isOnline && searchCapabilities != null) {
                    TextButton(
                        enabled = canEditDestination,
                        onClick = { showDestinationSearch = !showDestinationSearch },
                    ) {
                        Text(when {
                            showDestinationSearch -> "Hide search"
                            destination != null -> "Change destination"
                            else -> "Find a destination"
                        })
                    }
                }
                if (destination != null) {
                    TextButton(enabled = canEditDestination, onClick = {
                        onUpdateDraft { it.copy(destination = null) }
                        showDestinationSearch = false
                    }) { Text("Clear destination") }
                }
            }
            AnimatedVisibility(
                visible = showDestinationSearch && canEditDestination && isOnline && searchCapabilities != null,
                enter = IllucMotion.expandEnter(reducedMotion),
                exit = IllucMotion.collapseExit(reducedMotion),
            ) {
                searchCapabilities?.let { caps ->
                    LocationSearch(
                        capabilities = caps,
                        lookup = onLocationLookup,
                        onSelect = { place ->
                            onUpdateDraft { prev ->
                                prev.copy(
                                    title = if (!prev.isEditing && prev.title.isBlank()) place.name else prev.title,
                                    destination = place,
                                )
                            }
                            showDestinationSearch = false
                        },
                        bias = destination.point(),
                    )
                }
            }
            if (!(showDestinationSearch && canEditDestination && isOnline && searchCapabilities != null) &&
                destination == null && mapsCapabilities != null && searchCapabilities == null
            ) {
                Text("Destination search is unavailable on this server.", style = MaterialTheme.typography.bodySmall)
            }
            state.fieldErrors.filterKeys { it == "destination" || it.startsWith("destination.") }
                .values.forEach { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
        }

        TimeZonePickerField(
            label = "Home time zone",
            timeZoneId = draft.homeTimeZone,
            placeholder = "Search city or country",
            supportingText = "Default time zone for new stops. Each stop can use its own zones.",
            errorText = state.fieldErrors["homeTimeZone"],
            referenceDate = referenceDate,
            onClick = { showTimeZonePicker = true },
            onClear = if (draft.homeTimeZone.isNotBlank()) {
                { onUpdateDraft { it.copy(homeTimeZone = "") } }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )

        if (!draft.isEditing) {
            val summaryZone = draft.homeTimeZone.trim().takeIf { it.isNotEmpty() }?.let { tz ->
                val friendly = DateTimeFormatting.shortZoneLabel(tz) ?: tz
                if (friendly != tz) "$friendly ($tz)" else tz
            } ?: "Not set yet"
            val summaryDates = DateTimeFormatting.formatCompactRange(
                draft.startDate.trim().ifEmpty { null },
                draft.endDate.trim().ifEmpty { null },
            ) ?: "No dates yet (opens in Saved)"
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.canvas,
                border = BorderStroke(1.dp, colors.divider),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Trip summary",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                    Text(
                        text = "Destination: ${draft.destination?.name ?: "Not set"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    Text(
                        text = "Time zone: $summaryZone",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    Text(
                        text = "Dates: $summaryDates",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().toggleable(
                            value = confirmed,
                            role = Role.Checkbox,
                            onValueChange = { confirmed = it },
                        ).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = confirmed, onCheckedChange = null)
                        Text("Confirm destination and time zone")
                    }
                }
            }
        }

        IllucLabeledTextField(
            value = draft.description,
            onValueChange = { v -> onUpdateDraft { it.copy(description = v) } },
            label = "Notes",
            placeholder = { Text("Neighborhoods, packing reminders, or trip goals") },
            singleLine = false,
            minLines = 3,
            maxLines = 6,
            isError = state.fieldErrors["description"] != null,
            supportingText = state.fieldErrors["description"]?.let { msg ->
                { Text(msg, color = colors.error) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
