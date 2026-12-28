package app.illuc.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.ui.semantics.selected
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.menuBackdrop
import app.illuc.android.ui.components.rememberMenuBackdrop
import app.illuc.android.ui.components.MenuAction
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.ui.components.ConflictDraftBanner
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.EditorSheet
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.IllucTimePickerDialog
import app.illuc.android.ui.components.PickerRow
import app.illuc.android.ui.components.TimeZonePickerField
import app.illuc.android.ui.components.TimeZonePickerSheet
import app.illuc.android.ui.components.TimeZoneQuickPick
import app.illuc.android.ui.components.stopCategoryIcon
import app.illuc.android.ui.maps.LocationProvenance
import app.illuc.android.ui.maps.LocationSearch
import app.illuc.android.ui.maps.ResolvedTripSearchScope
import app.illuc.android.ui.maps.TimeZoneSuggestion
import app.illuc.android.ui.maps.point
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.ui.state.StopEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.ui.theme.TabularTimeStyle
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TimeZoneCatalog
import kotlinx.coroutines.launch

private enum class TimeZoneTarget { START, END }
private enum class StopDateTarget { DAY, START, END }
private enum class StopTimeTarget { START, END }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StopEditorScreen(
    state: StopEditorUiState,
    savedPlaces: List<SavedPlace>,
    tripBookings: List<TripBooking> = emptyList(),
    tripTickets: List<TicketWithOfflineState> = emptyList(),
    tripHomeTimeZone: String?,
    tripDestination: PlaceLocation?,
    searchScope: ResolvedTripSearchScope? = null,
    isOnline: Boolean,
    onUpdateDraft: ((StopDraft) -> StopDraft) -> Unit,
    onSave: () -> Unit,
    onCreateNewTicket: () -> Unit = {},
    mapsCapabilities: MapCapabilities?,
    onLocationLookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onReloadConflict: (keepDraft: Boolean) -> Unit,
    onClose: () -> Unit,
    schedulePreviewContent: (@Composable (onAdjustTime: () -> Unit, onMoveDay: () -> Unit) -> Unit)? = null,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    val draft = state.draft
    val isTravelLeg = draft.category == StopCategory.FLIGHT || draft.category == StopCategory.TRANSIT
    val isLodging = draft.category == StopCategory.LODGING
    val linkedSavedPlace = remember(draft.savedPlaceId, savedPlaces) {
        draft.savedPlaceId?.let { id -> savedPlaces.firstOrNull { it.id == id } }
    }

    var tzPickerTarget by remember { mutableStateOf<TimeZoneTarget?>(null) }
    var dateTarget by remember { mutableStateOf<StopDateTarget?>(null) }
    var timeTarget by remember { mutableStateOf<StopTimeTarget?>(null) }

    var showEndMoment by rememberSaveable(draft.stopId) {
        mutableStateOf(
            draft.endTime.isNotBlank() ||
                draft.category == StopCategory.FLIGHT ||
                draft.category == StopCategory.TRANSIT ||
                draft.category == StopCategory.LODGING,
        )
    }
    var showArrivalSection by rememberSaveable(draft.stopId) {
        mutableStateOf(
            draft.arrivalLocationName.isNotBlank() ||
                draft.arrivalLocationAddress.isNotBlank() ||
                draft.category == StopCategory.FLIGHT ||
                draft.category == StopCategory.TRANSIT,
        )
    }
    var showCoordinates by rememberSaveable(draft.stopId) { mutableStateOf(false) }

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

    val menuBackdrop = rememberMenuBackdrop()
    EditorSheet(
        // The modal sheet already dims the window behind it.
        modifier = Modifier.menuBackdrop(menuBackdrop, dimAmount = 0f),
        title = if (draft.isEditing) "Edit stop" else "Add stop",
        confirm = "Save stop",
        onClose = onClose,
        onSave = onSave,
        enabled = !state.isReloading && state.conflict == null,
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

        state.latestStop?.let { latest ->
            Text("Latest saved stop: ${latest.title} · ${latest.dayDate}", style = MaterialTheme.typography.bodyMedium)
            latest.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text("Saving reapplies your changed fields and booking links.", style = MaterialTheme.typography.bodySmall)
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

        StopLocationLookup(
            place = draft.buildLocation(),
            initiallyOpen = !draft.isEditing,
            savedPlaces = savedPlaces,
            tripDestination = tripDestination,
            searchScope = searchScope,
            capabilities = mapsCapabilities,
            online = isOnline,
            lookup = onLocationLookup,
            onSelected = { place ->
                onUpdateDraft { it.withSelectedLocation(place, selectedSavedPlaceId = null) }
            },
            onSelectedSavedPlace = { saved ->
                onUpdateDraft { it.withSelectedLocation(saved.location, selectedSavedPlaceId = saved.id) }
            },
            onClearPlace = { onUpdateDraft { it.withClearedLocation() } },
            onUseZone = { zone -> onUpdateDraft { it.copy(startTimeZone = zone) } },
        )

        if (linkedSavedPlace != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Linked to saved place: ${linkedSavedPlace.location.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!linkedSavedPlace.notes.isNullOrBlank()) {
                        TextButton(
                            onClick = {
                                onUpdateDraft { cur ->
                                    val existing = cur.notes.trim()
                                    val savedNote = linkedSavedPlace.notes.trim()
                                    val merged = if (existing.isEmpty()) savedNote else "$existing\n$savedNote"
                                    cur.copy(notes = merged)
                                }
                            },
                        ) {
                            Text("Copy saved note")
                        }
                    }
                }
            }
        }

        IllucLabeledTextField(
            value = draft.title,
            onValueChange = { v -> onUpdateDraft { it.withRenamedTitle(v) } },
            label = "Stop title *",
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
            modifier = Modifier.fillMaxWidth(),
        )

        // Category selector
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Category",
                style = MaterialTheme.typography.labelLarge,
                color = colors.secondaryText,
            )
            var otherCategories by remember { mutableStateOf(false) }
            val quick = listOf(StopCategory.ACTIVITY, StopCategory.FOOD)
            fun selectCategory(category: StopCategory) {
                onUpdateDraft { prev ->
                    if (category == StopCategory.LODGING && prev.endDate.isBlank()) {
                        val nextDay = DateTimeFormatting.addDays(prev.startDate.ifBlank { prev.dayDate }, 1L)
                        prev.copy(
                            category = category,
                            endDate = nextDay ?: prev.dayDate,
                        )
                    } else {
                        prev.copy(category = category)
                    }
                }
                if (category == StopCategory.FLIGHT || category == StopCategory.TRANSIT) {
                    showEndMoment = true
                    showArrivalSection = true
                } else if (category == StopCategory.LODGING) {
                    showEndMoment = true
                }
                otherCategories = false
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                quick.forEach { category ->
                    CategoryChip(category, draft.category == category, Modifier.weight(1f)) {
                        selectCategory(category)
                    }
                }
                Box(Modifier.weight(1f)) {
                    val current = draft.category.takeUnless { it in quick }
                    CategoryChip(current, current != null, Modifier.fillMaxWidth(), dropdown = true) {
                        otherCategories = true
                    }
                    ActionMenu(otherCategories, menuBackdrop, { otherCategories = false }) {
                        StopCategory.entries.filterNot { it in quick }.forEach { category ->
                            MenuAction(category.label, stopCategoryIcon(category)) { selectCategory(category) }
                        }
                    }
                }
            }
        }

        var showTimingOptions by rememberSaveable(draft.stopId) { mutableStateOf(false) }
        val separateDate = draft.startDate.isNotEmpty() && draft.startDate != draft.dayDate
        val timingErrors = state.fieldErrors.keys.any { it.startsWith("start.") && it != "start.time" }
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
            Column {
                PickerRow(if (isLodging) "Check-in date" else "Date", DateTimeFormatting.formatFullDate(draft.dayDate) ?: "Select day",
                    Icons.Rounded.CalendarMonth, state.fieldErrors["dayDate"]) { dateTarget = StopDateTarget.DAY }
                HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                PickerRow(when {
                    isTravelLeg -> "Departure"
                    isLodging -> "Check-in time"
                    else -> "Start"
                }, draft.startTime.ifBlank { "Optional" },
                    Icons.Rounded.Schedule, state.fieldErrors["start.time"]) { timeTarget = StopTimeTarget.START }
                HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(when {
                        isTravelLeg -> "Arrival time"
                        isLodging -> "Check-out"
                        else -> "End time"
                    }, style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = showEndMoment,
                        modifier = Modifier.semantics { contentDescription = if (isTravelLeg) "Arrival time" else "End time" },
                        colors = SwitchDefaults.colors(uncheckedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                            uncheckedTrackColor = colors.divider, uncheckedThumbColor = colors.surface),
                        onCheckedChange = { enabled ->
                            showEndMoment = enabled
                            onUpdateDraft { prev ->
                                if (enabled) prev.copy(
                                    durationMinutes = "",
                                    endDate = prev.endDate.ifBlank { prev.startDate.ifBlank { prev.dayDate } },
                                    endTimeZone = prev.endTimeZone.ifBlank { prev.startTimeZone },
                                ) else prev.copy(endDate = "", endTime = "", endTimeZone = "")
                            }
                        })
                }
            }
        }
        if (draft.category == StopCategory.ACTIVITY || draft.category == StopCategory.FOOD) {
            if (!showEndMoment) {
                IllucLabeledTextField(
                    value = draft.durationMinutes,
                    onValueChange = { value -> onUpdateDraft { it.copy(durationMinutes = value) } },
                    label = "Duration in minutes (optional)",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = state.fieldErrors["durationMinutes"] != null,
                    supportingText = state.fieldErrors["durationMinutes"]?.let { error -> { Text(error) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                if (draft.linkedBookingIds.isEmpty() && draft.original?.bookings.isNullOrEmpty()) {
                    if (draft.startTime.isBlank()) "Unscheduled visit" else "Flexible plan"
                } else {
                    "Linked confirmation · Reservation times are managed in Bookings"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }
        val original = draft.original
        if (original != null &&
            (isTravelLeg || isLodging || draft.linkedBookingIds.isNotEmpty() || original.bookings.isNotEmpty()) &&
            (draft.dayDate != original.dayDate || draft.buildStartMoment() != original.start ||
                draft.buildEndMoment() != original.end)
        ) {
            FixedConfirmationShiftCard(
                warnings = listOf("These edits change the itinerary plan. Review linked reservation times in Bookings."),
            )
        }
        schedulePreviewContent?.invoke(
            { timeTarget = StopTimeTarget.START },
            { dateTarget = StopDateTarget.DAY },
        )
        if (!isTravelLeg && !separateDate && !timingErrors) {
            TextButton(onClick = { showTimingOptions = !showTimingOptions }) {
                Text(if (showTimingOptions) "Hide start details" else
                    "Start date & time zone" + draft.startTimeZone.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
            }
        }
        AnimatedVisibility(
            visible = isTravelLeg || separateDate || timingErrors || showTimingOptions,
            enter = IllucMotion.expandEnter(reducedMotion),
            exit = IllucMotion.collapseExit(reducedMotion),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                DatePickerField(
                    label = if (isTravelLeg) "Departure date" else "Start date",
                    isoDate = draft.startDate.ifBlank { draft.dayDate },
                    errorText = state.fieldErrors["start.date"],
                    onClick = { dateTarget = StopDateTarget.START },
                    modifier = Modifier.fillMaxWidth(),
                )
                TimeZonePickerField(
                    label = if (isTravelLeg) "Departure time zone" else "Start time zone",
                    timeZoneId = draft.startTimeZone,
                    placeholder = "Search city or country",
                    errorText = state.fieldErrors["start.timeZone"],
                    referenceDate = startRefDate,
                    onClick = { tzPickerTarget = TimeZoneTarget.START },
                    onClear = { onUpdateDraft { it.copy(startTimeZone = "") } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        AnimatedVisibility(
            visible = schedulePreview != null,
            enter = IllucMotion.expandEnter(reducedMotion),
            exit = IllucMotion.collapseExit(reducedMotion),
        ) {
            schedulePreview?.let { preview ->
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
                            text = preview.primary,
                            style = TabularTimeStyle,
                            color = colors.primaryText,
                            modifier = Modifier.weight(1f),
                        )
                        if (preview.dayOffsetBadge != null) {
                            Surface(
                                shape = CircleShape,
                                color = colors.sunsetAccent,
                            ) {
                                Text(
                                    text = preview.dayOffsetBadge,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (colors.isDark) colors.canvas else colors.primaryText,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showEndMoment,
            enter = IllucMotion.expandEnter(reducedMotion),
            exit = IllucMotion.collapseExit(reducedMotion),
        ) {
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
                            text = when {
                                isTravelLeg -> "Arrival"
                                isLodging -> "Check-out"
                                else -> "End"
                            },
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

                    PickerRow("Date", DateTimeFormatting.formatFullDate(
                        draft.endDate.ifBlank { draft.startDate.ifBlank { draft.dayDate } }) ?: "Select date",
                        Icons.Rounded.CalendarMonth, state.fieldErrors["end.date"]) { dateTarget = StopDateTarget.END }
                    PickerRow("Time", draft.endTime.ifBlank { "Optional" }, Icons.Rounded.Schedule,
                        state.fieldErrors["end.time"]) { timeTarget = StopTimeTarget.END }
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

        var manual by rememberSaveable(draft.stopId) { mutableStateOf(false) }
        val locationRequired = isTravelLeg || showArrivalSection || coordinatesHaveErrors ||
            state.fieldErrors.keys.any { it.startsWith("location") }
        if (!locationRequired) {
            TextButton(onClick = { manual = !manual }) {
                Text(when {
                    manual -> "Hide location details"
                    draft.locationName.isNotBlank() -> "Edit location · ${draft.locationName}"
                    else -> "Enter location manually"
                })
            }
        }
        if (manual || locationRequired) {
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

            IllucLabeledTextField(
                value = draft.locationName,
                onValueChange = { v -> onUpdateDraft { it.withReplacedLocationName(v) } },
                label = "Place name",
                placeholder = { Text("e.g. Warsaw Chopin Airport (WAW)") },
                singleLine = true,
                isError = state.fieldErrors["location.name"] != null,
                supportingText = state.fieldErrors["location.name"]?.let { msg ->
                    { Text(msg, color = colors.error) }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            IllucLabeledTextField(
                value = draft.locationAddress,
                onValueChange = { v -> onUpdateDraft { it.copy(locationAddress = v) } },
                label = "Address",
                placeholder = { Text("Street, terminal, or neighborhood") },
                singleLine = false,
                minLines = 1,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            if (coordinatesVisible) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IllucLabeledTextField(
                        value = draft.locationLatitude,
                        onValueChange = { v -> onUpdateDraft { it.copy(locationLatitude = v, locationMetadata = null, savedPlaceId = null) } },
                        label = "Latitude",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = state.fieldErrors["location.latitude"] != null,
                        supportingText = state.fieldErrors["location.latitude"]?.let { msg ->
                            { Text(msg, color = colors.error) }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    IllucLabeledTextField(
                        value = draft.locationLongitude,
                        onValueChange = { v -> onUpdateDraft { it.copy(locationLongitude = v, locationMetadata = null, savedPlaceId = null) } },
                        label = "Longitude",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = state.fieldErrors["location.longitude"] != null,
                        supportingText = state.fieldErrors["location.longitude"]?.let { msg ->
                            { Text(msg, color = colors.error) }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (!showArrivalSection && manual) {
            TextButton(
                onClick = { showArrivalSection = true },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add arrival place")
            }
        } else if (showArrivalSection) {
            Text(
                text = "Arrival place (optional)",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryText,
            )
            IllucLabeledTextField(
                value = draft.arrivalLocationName,
                onValueChange = { v -> onUpdateDraft { it.withReplacedArrivalLocationName(v) } },
                label = "Arrival place name",
                placeholder = { Text("e.g. Haneda Airport Terminal 3 (HND)") },
                singleLine = true,
                isError = state.fieldErrors["arrivalLocation.name"] != null,
                supportingText = state.fieldErrors["arrivalLocation.name"]?.let { msg ->
                    { Text(msg, color = colors.error) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            IllucLabeledTextField(
                value = draft.arrivalLocationAddress,
                onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationAddress = v) } },
                label = "Arrival address",
                singleLine = false,
                minLines = 1,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            StopLocationLookup(
                place = draft.buildArrivalLocation(),
                savedPlaces = savedPlaces,
                tripDestination = tripDestination,
                searchScope = searchScope,
                capabilities = mapsCapabilities,
                online = isOnline,
                lookup = onLocationLookup,
                onSelected = { place ->
                    showCoordinates = true
                    onUpdateDraft { it.withSelectedArrivalLocation(place) }
                },
                onSelectedSavedPlace = { saved ->
                    showCoordinates = true
                    onUpdateDraft { it.withSelectedArrivalLocation(saved.location) }
                },
                onClearPlace = { onUpdateDraft { it.withClearedArrivalLocation() } },
                onUseZone = { zone -> onUpdateDraft { it.copy(endTimeZone = zone) } },
            )

            if (coordinatesVisible) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IllucLabeledTextField(
                        value = draft.arrivalLocationLatitude,
                        onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationLatitude = v, arrivalLocationMetadata = null) } },
                        label = "Latitude",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = state.fieldErrors["arrivalLocation.latitude"] != null,
                        supportingText = state.fieldErrors["arrivalLocation.latitude"]?.let { msg ->
                            { Text(msg, color = colors.error) }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    IllucLabeledTextField(
                        value = draft.arrivalLocationLongitude,
                        onValueChange = { v -> onUpdateDraft { it.copy(arrivalLocationLongitude = v, arrivalLocationMetadata = null) } },
                        label = "Longitude",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = state.fieldErrors["arrivalLocation.longitude"] != null,
                        supportingText = state.fieldErrors["arrivalLocation.longitude"]?.let { msg ->
                            { Text(msg, color = colors.error) }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        HorizontalDivider(color = colors.divider)

        // Notes
        IllucLabeledTextField(
            value = draft.notes,
            onValueChange = { v -> onUpdateDraft { it.copy(notes = v) } },
            label = "Visit notes (visible to trip members)",
            placeholder = { Text("Meet-up notes, terminal info, check-in window, seat numbers") },
            singleLine = false,
            minLines = 3,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth(),
        )

        HorizontalDivider(color = colors.divider)

        // Link existing tickets / bookings or upload a new ticket inline
        val ticketLabelsByBookingId = remember(tripTickets) {
            tripTickets.groupBy { it.ticket.bookingId }.mapValues { (_, list) ->
                list.mapNotNull { it.ticket.label.trim().takeIf { l -> l.isNotEmpty() } }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Link ticket",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryText,
            )
            if (isOnline) {
                TextButton(
                    onClick = onCreateNewTicket,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New ticket")
                }
            }
        }

        if (tripBookings.isEmpty()) {
            Text(
                text = "No trip tickets yet. Upload tickets in Tickets or tap New ticket to associate one with this stop.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tripBookings.forEach { booking ->
                    val linked = booking.id in draft.linkedBookingIds
                    val ticketLabels = ticketLabelsByBookingId[booking.id].orEmpty()
                    val ticketSummary = when {
                        ticketLabels.isEmpty() -> null
                        ticketLabels.size == 1 -> "Ticket: ${ticketLabels.first()}"
                        else -> "${ticketLabels.size} tickets (${ticketLabels.take(2).joinToString(", ")}${if (ticketLabels.size > 2) "..." else ""})"
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.canvas,
                        border = BorderStroke(1.dp, if (linked) colors.action else colors.divider),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onUpdateDraft { prev ->
                                    val next = if (linked) prev.linkedBookingIds - booking.id else prev.linkedBookingIds + booking.id
                                    prev.copy(linkedBookingIds = next)
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(
                                checked = linked,
                                onCheckedChange = { checked ->
                                    onUpdateDraft { prev ->
                                        val next = if (checked) prev.linkedBookingIds + booking.id else prev.linkedBookingIds - booking.id
                                        prev.copy(linkedBookingIds = next)
                                    }
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = booking.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.primaryText,
                                )
                                val subtitle = listOfNotNull(
                                    ticketSummary,
                                    booking.provider?.takeIf { it.isNotBlank() },
                                    booking.referenceCode?.takeIf { it.isNotBlank() },
                                    DateTimeFormatting.formatBookingDateRange(booking.start, booking.end),
                                ).joinToString(" · ")
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(
    category: StopCategory?,
    active: Boolean,
    modifier: Modifier,
    dropdown: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier.defaultMinSize(minHeight = 48.dp).semantics { selected = active },
        shape = CircleShape,
        onClick = onClick,
        color = if (active) colors.action else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (active) colors.onAction else colors.primaryText,
    ) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
            if (!dropdown && category != null) Icon(stopCategoryIcon(category), null, Modifier.size(16.dp))
            Text(category?.label ?: "More", style = MaterialTheme.typography.labelLarge)
            if (dropdown) Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StopLocationLookup(
    initiallyOpen: Boolean = false,
    savedPlaces: List<SavedPlace> = emptyList(),
    place: PlaceLocation?,
    tripDestination: PlaceLocation?,
    searchScope: ResolvedTripSearchScope? = null,
    capabilities: MapCapabilities?,
    online: Boolean,
    lookup: suspend (MapLookup, Map<String, String>) -> ApiResult<List<PlaceLocation>>,
    onSelected: (PlaceLocation) -> Unit,
    onSelectedSavedPlace: ((SavedPlace) -> Unit)? = null,
    onClearPlace: (() -> Unit)? = null,
    onUseZone: (String) -> Unit,
) {
    var searchOpen by remember { mutableStateOf(initiallyOpen && place == null) }
    val point = place.point()
    var reverse by remember(point) { mutableStateOf<PlaceLocation?>(null) }
    var message by remember(point) { mutableStateOf<String?>(null) }
    var loading by remember(point) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var savedOpen by remember { mutableStateOf(false) }
    val searchable = online && capabilities != null && (capabilities.autocomplete || capabilities.geocoding)
    if (searchable && searchOpen) {
        LocationSearch(
            capabilities = requireNotNull(capabilities),
            lookup = lookup,
            onSelect = { onSelected(it); searchOpen = false },
            bias = searchScope?.defaultArea?.center ?: point ?: tripDestination.point(),
            scope = searchScope,
            savedPlaces = savedPlaces,
            onSelectSaved = { saved ->
                if (onSelectedSavedPlace != null) onSelectedSavedPlace(saved)
                else onSelected(saved.location)
                searchOpen = false
            },
            onBookmarks = if (savedPlaces.isEmpty()) null else ({ savedOpen = true }),
        )
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (searchable) TextButton(onClick = { searchOpen = true }) { Text(if (place != null) "Replace place" else "Look up a place") }
            if (savedPlaces.isNotEmpty()) TextButton(onClick = { savedOpen = true }) { Text("Saved places") }
            if (place != null && onClearPlace != null) {
                TextButton(onClick = { onClearPlace(); searchOpen = true }) { Text("Clear") }
            }
        }
    }
    if (savedOpen) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { savedOpen = false }, containerColor = LocalIllucColors.current.surface) {
            Text("Saved places", Modifier.padding(horizontal = 18.dp), style = MaterialTheme.typography.titleLarge)
            androidx.compose.foundation.lazy.LazyColumn(contentPadding = PaddingValues(16.dp)) {
                items(savedPlaces, key = { it.id }) { saved ->
                    Column(Modifier.fillMaxWidth().clickable {
                        if (onSelectedSavedPlace != null) onSelectedSavedPlace(saved)
                        else onSelected(saved.location)
                        searchOpen = false
                        savedOpen = false
                    }.padding(vertical = 14.dp)) {
                        Text(saved.location.name, style = MaterialTheme.typography.titleMedium)
                        saved.location.address?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    HorizontalDivider()
                }
            }
        }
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
