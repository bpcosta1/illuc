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
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.BookingReferenceDraft
import app.illuc.android.data.model.StopCategory
import app.illuc.android.ui.components.ConflictDraftBanner
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.IllucTimePickerDialog
import app.illuc.android.ui.components.TimePickerField
import app.illuc.android.ui.components.TimeZonePickerField
import app.illuc.android.ui.components.TimeZonePickerSheet
import app.illuc.android.ui.components.TimeZoneQuickPick
import app.illuc.android.ui.components.stopCategoryIcon
import app.illuc.android.ui.maps.LocationSearch
import app.illuc.android.ui.maps.LocationProvenance
import app.illuc.android.ui.maps.TimeZoneSuggestion
import app.illuc.android.ui.maps.point
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.ui.state.StopEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.TabularTimeStyle
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TimeZoneCatalog

private enum class TimeZoneTarget { START, END }
private enum class StopDateTarget { DAY, START, END }
private enum class StopTimeTarget { START, END }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StopEditorScreen(
    state: StopEditorUiState,
    availableDays: List<String>,
    tripHomeTimeZone: String?,
    tripDestination: PlaceLocation?,
    isOnline: Boolean,
    onUpdateDraft: ((StopDraft) -> StopDraft) -> Unit,
    onSave: () -> Unit,
    mapsCapabilities: MapCapabilities?,
    onLocationLookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onReloadConflict: (keepDraft: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val draft = state.draft
    val isTravelLeg = draft.category == StopCategory.FLIGHT || draft.category == StopCategory.TRANSIT

    var tzPickerTarget by remember { mutableStateOf<TimeZoneTarget?>(null) }
    var dateTarget by remember { mutableStateOf<StopDateTarget?>(null) }
    var timeTarget by remember { mutableStateOf<StopTimeTarget?>(null) }

    var showEndMoment by remember(draft.stopId) {
        mutableStateOf(
            draft.endTime.isNotBlank() ||
                draft.category == StopCategory.FLIGHT ||
                draft.category == StopCategory.TRANSIT,
        )
    }
    var showArrivalSection by remember(draft.stopId) {
        mutableStateOf(
            draft.arrivalLocationName.isNotBlank() ||
                draft.arrivalLocationAddress.isNotBlank() ||
                draft.category == StopCategory.FLIGHT ||
                draft.category == StopCategory.TRANSIT,
        )
    }
    var showCoordinates by remember(draft.stopId) {
        mutableStateOf(
            draft.locationLatitude.isNotBlank() ||
                draft.locationLongitude.isNotBlank() ||
                draft.arrivalLocationLatitude.isNotBlank() ||
                draft.arrivalLocationLongitude.isNotBlank(),
        )
    }

    val coordinatesHaveErrors = state.fieldErrors.keys.any {
        it.endsWith(".latitude") || it.endsWith(".longitude")
    }
    val coordinatesVisible = showCoordinates || coordinatesHaveErrors

    val startRefDate = remember(draft.startDate, draft.dayDate) {
        DateTimeFormatting.parseLocalDate(draft.startDate.ifBlank { draft.dayDate })
    }
    val endRefDate = remember(draft.endDate, draft.startDate, draft.dayDate) {
        DateTimeFormatting.parseLocalDate(draft.endDate.ifBlank { draft.startDate.ifBlank { draft.dayDate } })
    }

    val schedulePreview = remember(
        draft.dayDate,
        draft.startDate,
        draft.startTime,
        draft.startTimeZone,
        draft.endDate,
        draft.endTime,
        draft.endTimeZone,
        tripHomeTimeZone,
    ) {
        DateTimeFormatting.formatStopTimeRange(
            dayDate = draft.dayDate,
            start = draft.buildStartMoment(),
            end = draft.buildEndMoment(),
            fallbackTimeZone = tripHomeTimeZone,
        )
    }

    tzPickerTarget?.let { target ->
        val deviceZone = TimeZoneCatalog.defaultDeviceTimeZoneId()
        val quickPicks = buildList {
            if (target == TimeZoneTarget.END && draft.startTimeZone.isNotBlank()) {
                add(
                    TimeZoneQuickPick(
                        label = if (isTravelLeg) "Same as departure" else "Same as start",
                        timeZoneId = draft.startTimeZone,
                    ),
                )
            }
            if (!tripHomeTimeZone.isNullOrBlank()) {
                add(TimeZoneQuickPick(label = "Trip home", timeZoneId = tripHomeTimeZone))
            }
            add(TimeZoneQuickPick(label = "This phone", timeZoneId = deviceZone))
        }
        TimeZonePickerSheet(
            title = when (target) {
                TimeZoneTarget.START -> if (isTravelLeg) "Departure time zone" else "Start time zone"
                TimeZoneTarget.END -> if (isTravelLeg) "Arrival time zone" else "End time zone"
            },
            currentTimeZone = when (target) {
                TimeZoneTarget.START -> draft.startTimeZone
                TimeZoneTarget.END -> draft.endTimeZone
            },
            referenceDate = when (target) {
                TimeZoneTarget.START -> startRefDate
                TimeZoneTarget.END -> endRefDate
            },
            quickPicks = quickPicks,
            onSelect = { zone ->
                onUpdateDraft { prev ->
                    when (target) {
                        TimeZoneTarget.START -> {
                            val shouldSyncEnd = !isTravelLeg &&
                                (prev.endTimeZone.isBlank() || prev.endTimeZone == prev.startTimeZone)
                            prev.copy(
                                startTimeZone = zone,
                                endTimeZone = if (shouldSyncEnd) zone else prev.endTimeZone,
                            )
                        }
                        TimeZoneTarget.END -> prev.copy(endTimeZone = zone)
                    }
                }
                tzPickerTarget = null
            },
            onClear = {
                onUpdateDraft { prev ->
                    when (target) {
                        TimeZoneTarget.START -> prev.copy(startTimeZone = "")
                        TimeZoneTarget.END -> prev.copy(endTimeZone = "")
                    }
                }
                tzPickerTarget = null
            },
            onDismiss = { tzPickerTarget = null },
        )
    }

    dateTarget?.let { target ->
        val initialDate = when (target) {
            StopDateTarget.DAY -> draft.dayDate
            StopDateTarget.START -> draft.startDate.ifBlank { draft.dayDate }
            StopDateTarget.END -> draft.endDate.ifBlank { draft.startDate.ifBlank { draft.dayDate } }
        }
        IllucDatePickerDialog(
            initialIsoDate = initialDate,
            onSelect = { selected ->
                onUpdateDraft { prev ->
                    when (target) {
                        StopDateTarget.DAY -> {
                            val syncStart = prev.startDate.isBlank() || prev.startDate == prev.dayDate
                            val syncEnd = prev.endDate.isBlank() || prev.endDate == prev.dayDate
                            prev.copy(
                                dayDate = selected,
                                startDate = if (syncStart) selected else prev.startDate,
                                endDate = if (syncEnd) selected else prev.endDate,
                            )
                        }
                        StopDateTarget.START -> prev.copy(startDate = selected)
                        StopDateTarget.END -> prev.copy(endDate = selected)
                    }
                }
                dateTarget = null
            },
            onDismiss = { dateTarget = null },
        )
    }

    timeTarget?.let { target ->
        IllucTimePickerDialog(
            title = when (target) {
                StopTimeTarget.START -> if (isTravelLeg) "Departure time" else "Start time"
                StopTimeTarget.END -> if (isTravelLeg) "Arrival time" else "End time"
            },
            initialTime24h = when (target) {
                StopTimeTarget.START -> draft.startTime
                StopTimeTarget.END -> draft.endTime
            },
            onSelect = { selected ->
                onUpdateDraft { prev ->
                    when (target) {
                        StopTimeTarget.START -> prev.copy(
                            startTime = selected,
                            startDate = prev.startDate.ifBlank { prev.dayDate },
                        )
                        StopTimeTarget.END -> prev.copy(
                            endTime = selected,
                            endDate = prev.endDate.ifBlank { prev.startDate.ifBlank { prev.dayDate } },
                        )
                    }
                }
                timeTarget = null
            },
            onClear = {
                onUpdateDraft { prev ->
                    when (target) {
                        StopTimeTarget.START -> prev.copy(startTime = "")
                        StopTimeTarget.END -> prev.copy(endTime = "")
                    }
                }
                timeTarget = null
            },
            onDismiss = { timeTarget = null },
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
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable {
                                    onUpdateDraft { it.copy(category = cat) }
                                    if (cat == StopCategory.FLIGHT || cat == StopCategory.TRANSIT) {
                                        showEndMoment = true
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
                placeholder = {
                    Text(
                        when (draft.category) {
                            StopCategory.FLIGHT -> "e.g. Flight LO 79 Warsaw to Tokyo"
                            StopCategory.LODGING -> "e.g. Hotel check-in"
                            else -> "e.g. Morning walk in Old Town"
                        },
                    )
                },
                singleLine = true,
                isError = state.fieldErrors["title"] != null,
                supportingText = state.fieldErrors["title"]?.let { msg -> { Text(msg, color = colors.error) } },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            // Itinerary day selector + calendar picker
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (availableDays.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableDays, key = { it }) { date ->
                            val selected = draft.dayDate == date
                            Surface(
                                shape = CircleShape,
                                color = if (selected) colors.selected else colors.canvas,
                                border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable {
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = DateTimeFormatting.formatDayHeader(date),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.primaryText,
                                    )
                                }
                            }
                        }
                    }
                }
                DatePickerField(
                    label = "Day *",
                    isoDate = draft.dayDate,
                    placeholder = "Select day",
                    errorText = state.fieldErrors["dayDate"],
                    onClick = { dateTarget = StopDateTarget.DAY },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider(color = colors.divider)

            // Local times & time zones
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Times & time zones",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText,
                )
                Text(
                    text = "Times stay in each place's local time zone, even if your phone changes zones.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }

            if (schedulePreview != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.selected,
                    border = BorderStroke(1.dp, colors.action.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = colors.action,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = schedulePreview.primary,
                            style = TabularTimeStyle,
                            color = colors.primaryText,
                            modifier = Modifier.weight(1f),
                        )
                        if (schedulePreview.dayOffsetBadge != null) {
                            Surface(
                                shape = CircleShape,
                                color = colors.sunsetAccent,
                            ) {
                                Text(
                                    text = schedulePreview.dayOffsetBadge,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (colors.isDark) colors.canvas else colors.primaryText,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Start / Departure moment card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.canvas,
                border = BorderStroke(1.dp, colors.divider),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = if (isTravelLeg) "Departure" else "Start",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.primaryText,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DatePickerField(
                            label = "Date",
                            isoDate = draft.startDate.ifBlank { draft.dayDate },
                            errorText = state.fieldErrors["start.date"],
                            onClick = { dateTarget = StopDateTarget.START },
                            modifier = Modifier.weight(1.25f),
                        )
                        TimePickerField(
                            label = "Time (24h)",
                            time24h = draft.startTime,
                            placeholder = "Optional",
                            errorText = state.fieldErrors["start.time"],
                            onClick = { timeTarget = StopTimeTarget.START },
                            onClear = if (draft.startTime.isNotBlank()) {
                                { onUpdateDraft { it.copy(startTime = "") } }
                            } else {
                                null
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    TimeZonePickerField(
                        label = if (isTravelLeg) "Departure time zone" else "Start time zone",
                        timeZoneId = draft.startTimeZone,
                        placeholder = "Search city or country",
                        errorText = state.fieldErrors["start.timeZone"],
                        referenceDate = startRefDate,
                        onClick = { tzPickerTarget = TimeZoneTarget.START },
                        onClear = if (draft.startTimeZone.isNotBlank()) {
                            { onUpdateDraft { it.copy(startTimeZone = "") } }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // End / Arrival moment card
            if (!showEndMoment) {
                OutlinedButton(
                    onClick = {
                        showEndMoment = true
                        onUpdateDraft { prev ->
                            prev.copy(
                                endDate = prev.endDate.ifBlank { prev.startDate.ifBlank { prev.dayDate } },
                                endTimeZone = prev.endTimeZone.ifBlank { prev.startTimeZone },
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isTravelLeg) "Add arrival time" else "Add end time")
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.canvas,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (state.fieldErrors["end"] != null) colors.error else colors.divider,
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (isTravelLeg) "Arrival" else "End",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.primaryText,
                            )
                            val nextDay = DateTimeFormatting.addDays(
                                draft.startDate.ifBlank { draft.dayDate },
                                1L,
                            )
                            if (nextDay != null) {
                                TextButton(
                                    onClick = {
                                        onUpdateDraft { it.copy(endDate = nextDay) }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("Next day (+1d)")
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DatePickerField(
                                label = "Date",
                                isoDate = draft.endDate.ifBlank { draft.startDate.ifBlank { draft.dayDate } },
                                errorText = state.fieldErrors["end.date"],
                                onClick = { dateTarget = StopDateTarget.END },
                                modifier = Modifier.weight(1.25f),
                            )
                            TimePickerField(
                                label = "Time (24h)",
                                time24h = draft.endTime,
                                placeholder = "Optional",
                                errorText = state.fieldErrors["end.time"],
                                onClick = { timeTarget = StopTimeTarget.END },
                                onClear = if (draft.endTime.isNotBlank()) {
                                    { onUpdateDraft { it.copy(endTime = "") } }
                                } else {
                                    null
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        TimeZonePickerField(
                            label = if (isTravelLeg) "Arrival time zone" else "End time zone",
                            timeZoneId = draft.endTimeZone,
                            placeholder = "Search city or country",
                            errorText = state.fieldErrors["end.timeZone"],
                            referenceDate = endRefDate,
                            onClick = { tzPickerTarget = TimeZoneTarget.END },
                            onClear = if (draft.endTimeZone.isNotBlank()) {
                                { onUpdateDraft { it.copy(endTimeZone = "") } }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        state.fieldErrors["end"]?.let { endOrderError ->
                            Text(
                                text = endOrderError,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.error,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.divider)

            // Primary Location
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (showArrivalSection) "Departure place" else "Location",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText,
                )
                TextButton(
                    onClick = { showCoordinates = !coordinatesVisible },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(if (coordinatesVisible) "Hide coordinates" else "+ Coordinates")
                }
            }

            OutlinedTextField(
                value = draft.locationName,
                onValueChange = { v -> onUpdateDraft { it.copy(locationName = v) } },
                label = { Text("Place name") },
                placeholder = { Text("e.g. Warsaw Chopin Airport (WAW)") },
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
                label = { Text("Address") },
                placeholder = { Text("Street, terminal, or neighborhood") },
                minLines = 1,
                maxLines = 3,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            StopLocationLookup(
                place = draft.buildLocation(),
                tripDestination = tripDestination,
                capabilities = mapsCapabilities,
                online = isOnline,
                lookup = onLocationLookup,
                onSelected = { place ->
                    showCoordinates = true
                    onUpdateDraft {
                        it.copy(
                            locationName = place.name, locationAddress = place.address.orEmpty(),
                            locationLatitude = place.latitude?.toString().orEmpty(),
                            locationLongitude = place.longitude?.toString().orEmpty(),
                            locationMetadata = place.metadata,
                        )
                    }
                },
                onUseZone = { zone -> onUpdateDraft { it.copy(startTimeZone = zone) } },
            )

            if (coordinatesVisible) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = draft.locationLatitude,
                        onValueChange = { v -> onUpdateDraft { it.copy(locationLatitude = v, locationMetadata = null) } },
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
                        onValueChange = { v -> onUpdateDraft { it.copy(locationLongitude = v, locationMetadata = null) } },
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
            }

            if (!showArrivalSection) {
                TextButton(
                    onClick = { showArrivalSection = true },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add arrival place")
                }
            } else {
                Text(
                    text = "Arrival place (optional)",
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
                StopLocationLookup(
                    place = draft.buildArrivalLocation(),
                    tripDestination = tripDestination,
                    capabilities = mapsCapabilities,
                    online = isOnline,
                    lookup = onLocationLookup,
                    onSelected = { place ->
                        showCoordinates = true
                        onUpdateDraft {
                            it.copy(
                                arrivalLocationName = place.name, arrivalLocationAddress = place.address.orEmpty(),
                                arrivalLocationLatitude = place.latitude?.toString().orEmpty(),
                                arrivalLocationLongitude = place.longitude?.toString().orEmpty(),
                                arrivalLocationMetadata = place.metadata,
                            )
                        }
                    },
                    onUseZone = { zone -> onUpdateDraft { it.copy(endTimeZone = zone) } },
                )

                if (coordinatesVisible) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = draft.arrivalLocationLatitude,
                            onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationLatitude = v, arrivalLocationMetadata = null) } },
                            label = { Text("Latitude") },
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
                            onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationLongitude = v, arrivalLocationMetadata = null) } },
                            label = { Text("Longitude") },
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
                    text = "Bookings",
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
                            placeholder = { Text("e.g. LOT Polish Airlines, Booking.com") },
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
                            label = { Text("Booking reference *") },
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
                            label = { Text("Booking link (optional)") },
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
                            label = { Text("Notes (optional)") },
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

@Composable
private fun StopLocationLookup(
    place: PlaceLocation?,
    tripDestination: PlaceLocation?,
    capabilities: MapCapabilities?,
    online: Boolean,
    lookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onSelected: (PlaceLocation) -> Unit,
    onUseZone: (String) -> Unit,
) {
    var searchOpen by remember { mutableStateOf(false) }
    val point = place.point()
    var reverse by remember(point) { mutableStateOf<PlaceLocation?>(null) }
    var message by remember(point) { mutableStateOf<String?>(null) }
    var loading by remember(point) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (online && capabilities != null && (capabilities.autocomplete || capabilities.geocoding)) {
        TextButton(onClick = { searchOpen = !searchOpen }) { Text(if (searchOpen) "Hide location search" else "Look up a place") }
        if (searchOpen) LocationSearch(capabilities, lookup, { onSelected(it); searchOpen = false }, point ?: tripDestination.point())
    }
    if (place != null) LocationProvenance(place)
    TimeZoneSuggestion(place, onUseZone)
    if (online && capabilities?.reverseGeocoding == true && point != null && place?.metadata?.timeZone == null) {
        TextButton(enabled = !loading, onClick = {
            loading = true
            message = null
            scope.launch {
                try {
                    when (val result = lookup(MapLookup.REVERSE, point.apiParameters())) {
                        is ApiResult.Success -> {
                            reverse = result.data.firstOrNull()
                            if (reverse?.metadata?.timeZone == null) message = "No time zone suggestion was found."
                        }
                        is ApiResult.Failure -> message = result.error.userMessage
                    }
                } finally { loading = false }
            }
        }) { Text(if (loading) "Looking up time zone…" else "Look up time zone from coordinates") }
        reverse?.let { LocationProvenance(it) }
        TimeZoneSuggestion(reverse, onUseZone)
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
