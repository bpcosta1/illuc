package app.illuc.android.ui.screens

import androidx.compose.runtime.Composable
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.IllucTimePickerDialog
import app.illuc.android.ui.components.TimeZonePickerSheet
import app.illuc.android.ui.components.TimeZoneQuickPick
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.util.TimeZoneCatalog

internal enum class TimeZoneTarget { START, END }
internal enum class StopDateTarget { DAY, START, END }
internal enum class StopTimeTarget { START, END }

@Composable
internal fun StopEditorPickerDialogs(
    draft: StopDraft,
    isTravelLeg: Boolean,
    tripHomeTimeZone: String?,
    startRefDate: java.time.LocalDate?,
    endRefDate: java.time.LocalDate?,
    tzPickerTarget: TimeZoneTarget?,
    dateTarget: StopDateTarget?,
    timeTarget: StopTimeTarget?,
    onDismissTz: () -> Unit,
    onDismissDate: () -> Unit,
    onDismissTime: () -> Unit,
    onUpdateDraft: ((StopDraft) -> StopDraft) -> Unit,
) {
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
                onDismissTz()
            },
            onClear = {
                onUpdateDraft { prev ->
                    when (target) {
                        TimeZoneTarget.START -> prev.copy(startTimeZone = "")
                        TimeZoneTarget.END -> prev.copy(endTimeZone = "")
                    }
                }
                onDismissTz()
            },
            onDismiss = onDismissTz,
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
                onDismissDate()
            },
            onDismiss = onDismissDate,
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
                onDismissTime()
            },
            onClear = {
                onUpdateDraft { prev ->
                    when (target) {
                        StopTimeTarget.START -> prev.copy(startTime = "")
                        StopTimeTarget.END -> prev.copy(endTime = "")
                    }
                }
                onDismissTime()
            },
            onDismiss = onDismissTime,
        )
    }
}
