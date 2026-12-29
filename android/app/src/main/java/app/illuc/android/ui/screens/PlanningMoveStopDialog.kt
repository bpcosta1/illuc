package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.destructiveColor
import app.illuc.android.ui.state.MoveStopDialogState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic

@Composable
fun PlanningMoveStopDialog(
    state: MoveStopDialogState,
    snapshot: TripSnapshot,
    availableDays: List<String>,
    onUpdateTarget: (dayDate: String, position: Int?, clearTimes: Boolean?, bookingReviewed: Boolean?) -> Unit,
    onConfirm: () -> Unit,
    onReloadTrip: () -> Unit,
    onDismiss: () -> Unit,
    schedulePreviewContent: (@Composable (ItineraryStop, Int?) -> Unit)? = null,
) {
    val colors = LocalIllucColors.current
    var showDatePicker by remember { mutableStateOf(false) }
    val linkedBookings = remember(snapshot, state.stop.id) {
        TripPlanningLogic.bookingsForStop(snapshot, state.stop.id)
    }
    val preview = remember(state.stop, state.targetDayDate, state.clearTimes, linkedBookings) {
        TripPlanningLogic.previewMoveStop(state.stop, state.targetDayDate, state.clearTimes, linkedBookings)
    }
    val hasTimes = state.stop.start != null || state.stop.end != null
    val dayChanged = state.targetDayDate != state.stop.dayDate

    if (showDatePicker) {
        IllucDatePickerDialog(
            initialIsoDate = state.targetDayDate,
            onSelect = { date ->
                onUpdateTarget(date, state.targetPosition, null, null)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "Move \"${state.stop.title}\"",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.conflict?.let { conflict ->
                    Surface(shape = RoundedCornerShape(12.dp), color = colors.errorContainer) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(conflict.message, style = MaterialTheme.typography.bodySmall, color = colors.error)
                            TextButton(onClick = onReloadTrip) { Text("Reload latest trip") }
                        }
                    }
                }

                if (availableDays.isNotEmpty()) {
                    Text("Choose a day", style = MaterialTheme.typography.labelLarge, color = colors.secondaryText)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableDays, key = { it }) { date ->
                            val selected = state.targetDayDate == date
                            Surface(
                                shape = CircleShape,
                                color = if (selected) colors.action else colors.canvas,
                                border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clickable { onUpdateTarget(date, state.targetPosition, null, null) },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = DateTimeFormatting.formatMapDayPill(date),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) colors.onAction else colors.primaryText,
                                    )
                                }
                            }
                        }
                    }
                }

                DatePickerField(
                    label = "Target day",
                    isoDate = state.targetDayDate,
                    placeholder = "Select date",
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.targetPosition == null,
                        onClick = { onUpdateTarget(state.targetDayDate, null, null, null) },
                        label = { Text("End of day") },
                    )
                    FilterChip(
                        selected = state.targetPosition == 0,
                        onClick = { onUpdateTarget(state.targetDayDate, 0, null, null) },
                        label = { Text("Start of day") },
                    )
                }

                if (hasTimes) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Schedule preview", style = MaterialTheme.typography.labelLarge)
                            if (state.clearTimes) {
                                Text("Scheduled times will be removed (item becomes untimed).", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            } else {
                                val formatted = DateTimeFormatting.formatStopTimeRange(
                                    dayDate = state.targetDayDate,
                                    start = preview.previewStart,
                                    end = preview.previewEnd,
                                    fallbackTimeZone = snapshot.trip.homeTimeZone,
                                )
                                Text(
                                    text = buildString {
                                        append(DateTimeFormatting.formatMapDayPill(state.targetDayDate))
                                        formatted?.primary?.let { append(" · $it") }
                                        formatted?.dayOffsetBadge?.let { append(" ($it)") }
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                formatted?.secondaryDetail?.let { detail ->
                                    Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onUpdateTarget(state.targetDayDate, state.targetPosition, !state.clearTimes, null) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = state.clearTimes,
                                    onCheckedChange = { onUpdateTarget(state.targetDayDate, state.targetPosition, it, null) },
                                )
                                Text("Remove times instead of shifting dates", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                preview.dstWarnings.forEach { warning ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.WarningAmber, null, Modifier.size(16.dp), tint = colors.primaryText)
                        Text(warning, style = MaterialTheme.typography.bodySmall, color = colors.primaryText)
                    }
                }

                preview.elapsedTimeError?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = destructiveColor)
                }

                if (preview.requiresBookingReview && dayChanged) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.errorContainer,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Booked travel requires review",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Moving this stop only updates your itinerary plan and never changes an issued reservation or ticket.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onUpdateTarget(state.targetDayDate, state.targetPosition, null, !state.bookingReviewed) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = state.bookingReviewed,
                                    onCheckedChange = { onUpdateTarget(state.targetDayDate, state.targetPosition, null, it) },
                                )
                                Text("I understand this will not change my booking", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    Text(state.errorMessage, style = MaterialTheme.typography.bodySmall, color = destructiveColor)
                }
                schedulePreviewContent?.invoke(
                    state.stop.copy(
                        dayDate = state.targetDayDate,
                        start = preview.previewStart,
                        end = preview.previewEnd,
                    ),
                    state.targetPosition ?: snapshot.days.firstOrNull { it.date == state.targetDayDate }
                        ?.stops.orEmpty().count { it.id != state.stop.id },
                )
            }
        },
        confirmButton = {
            val canConfirm = !state.isMoving &&
                preview.elapsedTimeError == null &&
                (!preview.requiresBookingReview || !dayChanged || state.bookingReviewed)
            IllucActionButton(
                onClick = onConfirm,
                enabled = canConfirm,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (state.isMoving) "Moving..." else "Move")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
