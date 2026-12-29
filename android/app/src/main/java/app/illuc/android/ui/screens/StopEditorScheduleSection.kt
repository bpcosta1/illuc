package app.illuc.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.StopCategory
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.PickerRow
import app.illuc.android.ui.components.TimeZonePickerField
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.ui.state.StopEditorUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.ui.theme.TabularTimeStyle
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.FormattedTimeRange
import java.time.LocalDate

@Composable
internal fun StopEditorScheduleSection(
    state: StopEditorUiState,
    isTravelLeg: Boolean,
    isLodging: Boolean,
    showEndMoment: Boolean,
    onShowEndMomentChange: (Boolean) -> Unit,
    startRefDate: LocalDate?,
    endRefDate: LocalDate?,
    schedulePreview: FormattedTimeRange?,
    onOpenDatePicker: (StopDateTarget) -> Unit,
    onOpenTimePicker: (StopTimeTarget) -> Unit,
    onOpenTimeZonePicker: (TimeZoneTarget) -> Unit,
    onUpdateDraft: ((StopDraft) -> StopDraft) -> Unit,
    schedulePreviewContent: (@Composable (onAdjustTime: () -> Unit, onMoveDay: () -> Unit) -> Unit)?,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    val draft = state.draft

    var showTimingOptions by rememberSaveable(draft.stopId) { mutableStateOf(false) }
    val separateDate = draft.startDate.isNotEmpty() && draft.startDate != draft.dayDate
    val timingErrors = state.fieldErrors.keys.any { it.startsWith("start.") && it != "start.time" }

    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
        Column {
            PickerRow(
                label = if (isLodging) "Check-in date" else "Date",
                value = DateTimeFormatting.formatFullDate(draft.dayDate) ?: "Select day",
                icon = Icons.Rounded.CalendarMonth,
                error = state.fieldErrors["dayDate"],
                onClick = { onOpenDatePicker(StopDateTarget.DAY) },
            )
            HorizontalDivider(Modifier.padding(horizontal = 14.dp))
            PickerRow(
                label = when {
                    isTravelLeg -> "Departure"
                    isLodging -> "Check-in time"
                    else -> "Start"
                },
                value = draft.startTime.ifBlank { "Optional" },
                icon = Icons.Rounded.Schedule,
                error = state.fieldErrors["start.time"],
                onClick = { onOpenTimePicker(StopTimeTarget.START) },
            )
            HorizontalDivider(Modifier.padding(horizontal = 14.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        isTravelLeg -> "Arrival time"
                        isLodging -> "Check-out"
                        else -> "End time"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Switch(
                    checked = showEndMoment,
                    modifier = Modifier.semantics {
                        contentDescription = if (isTravelLeg) "Arrival time" else "End time"
                    },
                    colors = SwitchDefaults.colors(
                        uncheckedBorderColor = Color.Transparent,
                        uncheckedTrackColor = colors.divider,
                        uncheckedThumbColor = colors.surface,
                    ),
                    onCheckedChange = { enabled ->
                        onShowEndMomentChange(enabled)
                        onUpdateDraft { prev ->
                            if (enabled) prev.copy(
                                durationMinutes = "",
                                endDate = prev.endDate.ifBlank { prev.startDate.ifBlank { prev.dayDate } },
                                endTimeZone = prev.endTimeZone.ifBlank { prev.startTimeZone },
                            ) else prev.copy(endDate = "", endTime = "", endTimeZone = "")
                        }
                    },
                )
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
        { onOpenTimePicker(StopTimeTarget.START) },
        { onOpenDatePicker(StopDateTarget.DAY) },
    )

    if (!isTravelLeg && !separateDate && !timingErrors) {
        TextButton(onClick = { showTimingOptions = !showTimingOptions }) {
            Text(
                if (showTimingOptions) "Hide start details"
                else "Start date & time zone" + draft.startTimeZone.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
            )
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
                onClick = { onOpenDatePicker(StopDateTarget.START) },
                modifier = Modifier.fillMaxWidth(),
            )
            TimeZonePickerField(
                label = if (isTravelLeg) "Departure time zone" else "Start time zone",
                timeZoneId = draft.startTimeZone,
                placeholder = "Search city or country",
                errorText = state.fieldErrors["start.timeZone"],
                referenceDate = startRefDate,
                onClick = { onOpenTimeZonePicker(TimeZoneTarget.START) },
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
                            onClick = { onUpdateDraft { it.copy(endDate = nextDay) } },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Next day (+1d)")
                        }
                    }
                }

                PickerRow(
                    label = "Date",
                    value = DateTimeFormatting.formatFullDate(
                        draft.endDate.ifBlank { draft.startDate.ifBlank { draft.dayDate } },
                    ) ?: "Select date",
                    icon = Icons.Rounded.CalendarMonth,
                    error = state.fieldErrors["end.date"],
                    onClick = { onOpenDatePicker(StopDateTarget.END) },
                )
                PickerRow(
                    label = "Time",
                    value = draft.endTime.ifBlank { "Optional" },
                    icon = Icons.Rounded.Schedule,
                    error = state.fieldErrors["end.time"],
                    onClick = { onOpenTimePicker(StopTimeTarget.END) },
                )
                TimeZonePickerField(
                    label = if (isTravelLeg) "Arrival time zone" else "End time zone",
                    timeZoneId = draft.endTimeZone,
                    placeholder = "Search city or country",
                    errorText = state.fieldErrors["end.timeZone"],
                    referenceDate = endRefDate,
                    onClick = { onOpenTimeZonePicker(TimeZoneTarget.END) },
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
}
