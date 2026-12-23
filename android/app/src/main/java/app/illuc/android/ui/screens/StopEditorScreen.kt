package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.BookingReferenceDraft
import app.illuc.android.data.model.StopCategory
import app.illuc.android.ui.components.ConflictDraftBanner
import app.illuc.android.ui.components.TimeZonePickerDialog
import app.illuc.android.ui.components.stopCategoryIcon
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.ui.state.StopEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

private enum class TimeZoneTarget { START, END }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StopEditorScreen(
    state: StopEditorUiState,
    availableDays: List<String>,
    isOnline: Boolean,
    onUpdateDraft: ((StopDraft) -> StopDraft) -> Unit,
    onSave: () -> Unit,
    onReloadConflict: (keepDraft: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val draft = state.draft
    var tzPickerTarget by remember { mutableStateOf<TimeZoneTarget?>(null) }
    var showArrivalSection by remember(draft.stopId) {
        mutableStateOf(
            draft.arrivalLocationName.isNotBlank() ||
                draft.arrivalLocationAddress.isNotBlank() ||
                draft.category == StopCategory.FLIGHT ||
                draft.category == StopCategory.TRANSIT,
        )
    }

    tzPickerTarget?.let { target ->
        TimeZonePickerDialog(
            currentTimeZone = when (target) {
                TimeZoneTarget.START -> draft.startTimeZone
                TimeZoneTarget.END -> draft.endTimeZone
            },
            onSelect = { zone ->
                onUpdateDraft {
                    when (target) {
                        TimeZoneTarget.START -> it.copy(startTimeZone = zone)
                        TimeZoneTarget.END -> it.copy(endTimeZone = zone)
                    }
                }
                tzPickerTarget = null
            },
            onClear = {
                onUpdateDraft {
                    when (target) {
                        TimeZoneTarget.START -> it.copy(startTimeZone = "")
                        TimeZoneTarget.END -> it.copy(endTimeZone = "")
                    }
                }
                tzPickerTarget = null
            },
            onDismiss = { tzPickerTarget = null },
        )
    }

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (draft.isEditing) "Edit stop" else "Add stop",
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
                            Text(if (draft.isEditing) "Save stop" else "Add stop")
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
                        text = "You appear offline. Saving requires a connection to your Illuc server; your draft stays intact if saving fails.",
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

            // Category selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Category",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.secondaryText,
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 8.dp),
                ) {
                    items(StopCategory.entries, key = { it.apiValue }) { cat ->
                        val selected = draft.category == cat
                        Surface(
                            shape = CircleShape,
                            color = if (selected) colors.action else colors.canvas,
                            border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clickable {
                                    onUpdateDraft { it.copy(category = cat) }
                                    if (cat == StopCategory.FLIGHT || cat == StopCategory.TRANSIT) {
                                        showArrivalSection = true
                                    }
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Icon(
                                    imageVector = stopCategoryIcon(cat),
                                    contentDescription = null,
                                    tint = if (selected) colors.onAction else colors.primaryText,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = cat.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) colors.onAction else colors.primaryText,
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = draft.title,
                onValueChange = { v -> onUpdateDraft { it.copy(title = v) } },
                label = { Text("Stop title *") },
                placeholder = { Text("e.g. Overnight flight TP 1042, Hotel check-in") },
                singleLine = true,
                isError = state.fieldErrors["title"] != null,
                supportingText = state.fieldErrors["title"]?.let { msg -> { Text(msg, color = colors.error) } },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            // Day date + quick day chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (availableDays.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableDays, key = { it }) { date ->
                            val selected = draft.dayDate == date
                            Surface(
                                shape = CircleShape,
                                color = if (selected) colors.selected else colors.canvas,
                                border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                                modifier = Modifier.clickable {
                                    onUpdateDraft { prev ->
                                        val syncStart = prev.startDate.isBlank() || prev.startDate == prev.dayDate
                                        val syncEnd = prev.endDate.isBlank() || prev.endDate == prev.dayDate
                                        prev.copy(
                                            dayDate = date,
                                            startDate = if (syncStart) date else prev.startDate,
                                            endDate = if (syncEnd) date else prev.endDate,
                                        )
                                    }
                                },
                            ) {
                                Text(
                                    text = DateTimeFormatting.formatDayHeader(date),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.primaryText,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = draft.dayDate,
                    onValueChange = { v -> onUpdateDraft { it.copy(dayDate = v) } },
                    label = { Text("Itinerary day (YYYY-MM-DD) *") },
                    singleLine = true,
                    isError = state.fieldErrors["dayDate"] != null,
                    supportingText = state.fieldErrors["dayDate"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider(color = colors.divider)

            // Local times & time zones
            Text(
                text = "Local times & time zones",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryText,
            )
            Text(
                text = "Stored in each place's local date, 24-hour time, and IANA time zone so overnight travel stays accurate in any phone time zone.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )

            // Start moment
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = draft.startDate,
                    onValueChange = { v -> onUpdateDraft { it.copy(startDate = v) } },
                    label = { Text("Start date") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    isError = state.fieldErrors["start.date"] != null,
                    supportingText = state.fieldErrors["start.date"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1.2f),
                )
                OutlinedTextField(
                    value = draft.startTime,
                    onValueChange = { v -> onUpdateDraft { it.copy(startTime = v) } },
                    label = { Text("Start time") },
                    placeholder = { Text("22:15") },
                    singleLine = true,
                    isError = state.fieldErrors["start.time"] != null,
                    supportingText = state.fieldErrors["start.time"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft.startTimeZone,
                    onValueChange = { v -> onUpdateDraft { it.copy(startTimeZone = v) } },
                    label = { Text("Departure / start time zone") },
                    placeholder = { Text("Europe/Lisbon") },
                    singleLine = true,
                    isError = state.fieldErrors["start.timeZone"] != null,
                    supportingText = state.fieldErrors["start.timeZone"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { tzPickerTarget = TimeZoneTarget.START },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = "Select start time zone",
                    )
                }
            }

            // End moment
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = draft.endDate,
                    onValueChange = { v -> onUpdateDraft { it.copy(endDate = v) } },
                    label = { Text("End / arrival date") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    isError = state.fieldErrors["end.date"] != null,
                    supportingText = state.fieldErrors["end.date"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1.2f),
                )
                OutlinedTextField(
                    value = draft.endTime,
                    onValueChange = { v -> onUpdateDraft { it.copy(endTime = v) } },
                    label = { Text("End time") },
                    placeholder = { Text("07:45") },
                    singleLine = true,
                    isError = state.fieldErrors["end.time"] != null,
                    supportingText = state.fieldErrors["end.time"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft.endTimeZone,
                    onValueChange = { v -> onUpdateDraft { it.copy(endTimeZone = v) } },
                    label = { Text("Arrival / end time zone") },
                    placeholder = { Text("Asia/Tokyo") },
                    singleLine = true,
                    isError = state.fieldErrors["end.timeZone"] != null,
                    supportingText = state.fieldErrors["end.timeZone"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { tzPickerTarget = TimeZoneTarget.END },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = "Select end time zone",
                    )
                }
            }

            HorizontalDivider(color = colors.divider)

            // Primary Location
            Text(
                text = if (showArrivalSection) "Origin / departure location" else "Location & address",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryText,
            )

            OutlinedTextField(
                value = draft.locationName,
                onValueChange = { v -> onUpdateDraft { it.copy(locationName = v) } },
                label = { Text("Place name") },
                placeholder = { Text("e.g. Humberto Delgado Airport (LIS)") },
                singleLine = true,
                isError = state.fieldErrors["location.name"] != null,
                supportingText = state.fieldErrors["location.name"]?.let { msg ->
                    { Text(msg, color = colors.error) }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = draft.locationAddress,
                onValueChange = { v -> onUpdateDraft { it.copy(locationAddress = v) } },
                label = { Text("Street address") },
                placeholder = { Text("Alameda das Comunidades Portuguesas, Lisbon") },
                minLines = 1,
                maxLines = 3,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = draft.locationLatitude,
                    onValueChange = { v -> onUpdateDraft { it.copy(locationLatitude = v) } },
                    label = { Text("Latitude") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = state.fieldErrors["location.latitude"] != null,
                    supportingText = state.fieldErrors["location.latitude"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = draft.locationLongitude,
                    onValueChange = { v -> onUpdateDraft { it.copy(locationLongitude = v) } },
                    label = { Text("Longitude") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = state.fieldErrors["location.longitude"] != null,
                    supportingText = state.fieldErrors["location.longitude"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
            }

            if (!showArrivalSection) {
                TextButton(
                    onClick = { showArrivalSection = true },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add separate arrival location")
                }
            } else {
                Text(
                    text = "Arrival location (optional)",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText,
                )
                OutlinedTextField(
                    value = draft.arrivalLocationName,
                    onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationName = v) } },
                    label = { Text("Arrival place name") },
                    placeholder = { Text("e.g. Haneda Airport Terminal 3 (HND)") },
                    singleLine = true,
                    isError = state.fieldErrors["arrivalLocation.name"] != null,
                    supportingText = state.fieldErrors["arrivalLocation.name"]?.let { msg ->
                        { Text(msg, color = colors.error) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = draft.arrivalLocationAddress,
                    onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationAddress = v) } },
                    label = { Text("Arrival address") },
                    minLines = 1,
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = draft.arrivalLocationLatitude,
                        onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationLatitude = v) } },
                        label = { Text("Arrival lat") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = state.fieldErrors["arrivalLocation.latitude"] != null,
                        supportingText = state.fieldErrors["arrivalLocation.latitude"]?.let { msg ->
                            { Text(msg, color = colors.error) }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = draft.arrivalLocationLongitude,
                        onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationLongitude = v) } },
                        label = { Text("Arrival lng") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = state.fieldErrors["arrivalLocation.longitude"] != null,
                        supportingText = state.fieldErrors["arrivalLocation.longitude"]?.let { msg ->
                            { Text(msg, color = colors.error) }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            HorizontalDivider(color = colors.divider)

            // Notes
            OutlinedTextField(
                value = draft.notes,
                onValueChange = { v -> onUpdateDraft { it.copy(notes = v) } },
                label = { Text("Notes") },
                placeholder = { Text("Terminal info, check-in window, seat numbers") },
                minLines = 3,
                maxLines = 8,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider(color = colors.divider)

            // Bookings
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Booking references",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText,
                )
                TextButton(
                    onClick = {
                        onUpdateDraft { it.copy(bookings = it.bookings + BookingReferenceDraft()) }
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add booking")
                }
            }

            draft.bookings.forEachIndexed { index, booking ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, colors.divider),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Booking ${index + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.secondaryText,
                            )
                            IconButton(
                                onClick = {
                                    onUpdateDraft { prev ->
                                        prev.copy(
                                            bookings = prev.bookings.filterIndexed { i, _ -> i != index },
                                        )
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove booking ${index + 1}",
                                    tint = colors.error,
                                )
                            }
                        }

                        OutlinedTextField(
                            value = booking.provider,
                            onValueChange = { v ->
                                onUpdateDraft { prev ->
                                    prev.copy(
                                        bookings = prev.bookings.mapIndexed { i, b ->
                                            if (i == index) b.copy(provider = v) else b
                                        },
                                    )
                                }
                            },
                            label = { Text("Provider") },
                            placeholder = { Text("e.g. TAP Air Portugal, Booking.com") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = booking.referenceCode,
                            onValueChange = { v ->
                                onUpdateDraft { prev ->
                                    prev.copy(
                                        bookings = prev.bookings.mapIndexed { i, b ->
                                            if (i == index) b.copy(referenceCode = v) else b
                                        },
                                    )
                                }
                            },
                            label = { Text("Confirmation / reference code *") },
                            placeholder = { Text("e.g. PNR9X4") },
                            singleLine = true,
                            isError = state.fieldErrors["bookings[$index].referenceCode"] != null,
                            supportingText = state.fieldErrors["bookings[$index].referenceCode"]?.let { msg ->
                                { Text(msg, color = colors.error) }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = booking.url,
                            onValueChange = { v ->
                                onUpdateDraft { prev ->
                                    prev.copy(
                                        bookings = prev.bookings.mapIndexed { i, b ->
                                            if (i == index) b.copy(url = v) else b
                                        },
                                    )
                                }
                            },
                            label = { Text("Booking URL (optional)") },
                            placeholder = { Text("https://...") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            isError = state.fieldErrors["bookings[$index].url"] != null,
                            supportingText = state.fieldErrors["bookings[$index].url"]?.let { msg ->
                                { Text(msg, color = colors.error) }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = booking.notes,
                            onValueChange = { v ->
                                onUpdateDraft { prev ->
                                    prev.copy(
                                        bookings = prev.bookings.mapIndexed { i, b ->
                                            if (i == index) b.copy(notes = v) else b
                                        },
                                    )
                                }
                            },
                            label = { Text("Booking notes (optional)") },
                            minLines = 1,
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
