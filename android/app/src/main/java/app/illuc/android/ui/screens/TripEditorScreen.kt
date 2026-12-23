package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.ui.components.ConflictDraftBanner
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.TimeZonePickerField
import app.illuc.android.ui.components.TimeZonePickerSheet
import app.illuc.android.ui.components.TimeZoneQuickPick
import app.illuc.android.ui.maps.LocationProvenance
import app.illuc.android.ui.maps.LocationSearch
import app.illuc.android.ui.maps.TimeZoneSuggestion
import app.illuc.android.ui.maps.point
import app.illuc.android.ui.state.TripDraft
import app.illuc.android.ui.state.TripEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TimeZoneCatalog

private enum class TripDateTarget { START, END }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripEditorScreen(
    state: TripEditorUiState,
    isOnline: Boolean,
    mapsCapabilities: MapCapabilities?,
    onLocationLookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onUpdateDraft: ((TripDraft) -> TripDraft) -> Unit,
    onSave: () -> Unit,
    onReloadConflict: (keepDraft: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val draft = state.draft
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

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (draft.isEditing) "Edit trip" else "New trip",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(imageVector = Icons.Rounded.Close, contentDescription = "Close")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.primaryText,
                ),
            )
        },
        bottomBar = {
            Surface(
                color = colors.surface,
                border = BorderStroke(1.dp, colors.divider),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onClose,
                        enabled = !state.isSaving,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 52.dp),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = onSave,
                        enabled = !state.isSaving && !state.isReloading && state.conflict == null,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1.4f)
                            .defaultMinSize(minHeight = 52.dp),
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colors.onAction,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Saving")
                        } else {
                            Text(if (draft.isEditing) "Save changes" else "Create trip")
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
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

            OutlinedTextField(
                value = draft.title,
                onValueChange = { v -> onUpdateDraft { it.copy(title = v) } },
                label = { Text("Trip name *") },
                placeholder = { Text("e.g. Warsaw & Kyoto Autumn") },
                isError = state.fieldErrors["title"] != null,
                supportingText = state.fieldErrors["title"]?.let { msg -> { Text(msg, color = colors.error) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                    modifier = Modifier.weight(1f),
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
                    modifier = Modifier.weight(1f),
                )
            }

            Column {
                val destination = draft.destination
                val canEditDestination = !state.isSaving && !state.isReloading
                val searchCapabilities = mapsCapabilities?.takeIf { it.geocoding || it.autocomplete }
                Text("Destination", style = MaterialTheme.typography.titleSmall)
                if (destination != null) {
                    Text(destination.name)
                    destination.address?.takeIf { it != destination.name }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    LocationProvenance(destination)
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
                if (showDestinationSearch && canEditDestination && isOnline && searchCapabilities != null) {
                    LocationSearch(
                        capabilities = searchCapabilities,
                        lookup = onLocationLookup,
                        onSelect = { place ->
                            onUpdateDraft { it.copy(destination = place) }
                            showDestinationSearch = false
                        },
                        bias = destination.point(),
                    )
                } else if (destination == null && mapsCapabilities != null && searchCapabilities == null) {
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

            if (!state.isSaving && !state.isReloading) {
                val suggestion = draft.destination?.takeUnless { it.metadata?.timeZone == draft.homeTimeZone }
                TimeZoneSuggestion(suggestion) { zone -> onUpdateDraft { it.copy(homeTimeZone = zone) } }
            }

            OutlinedTextField(
                value = draft.description,
                onValueChange = { v -> onUpdateDraft { it.copy(description = v) } },
                label = { Text("Notes") },
                placeholder = { Text("Neighborhoods, packing reminders, or trip goals") },
                minLines = 3,
                maxLines = 6,
                isError = state.fieldErrors["description"] != null,
                supportingText = state.fieldErrors["description"]?.let { msg ->
                    { Text(msg, color = colors.error) }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
