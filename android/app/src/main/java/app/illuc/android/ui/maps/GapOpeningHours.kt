package app.illuc.android.ui.maps

import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.OpeningInterval
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.SchedulePlanningEngine

internal enum class GapHours { OPEN, CLOSED, UNKNOWN }

private fun LocalMoment.minuteOfDay() = DateTimeFormatting.parseLocalTime(time)?.let { it.hour * 60 + it.minute }

// Before requesting a detour, remove places that cannot accommodate even the shortest visit.
internal fun ExploreGap.couldVisit(intervals: List<OpeningInterval>?, zone: String?): Boolean {
    if (intervals == null) return true
    if (intervals.isEmpty()) return false
    val earliest = gapInterval(after, before)?.first ?: return true
    val latest = before.start ?: return true
    if (earliest.timeZone != latest.timeZone || zone != null && zone != earliest.timeZone) return true
    val from = earliest.minuteOfDay() ?: return true
    val until = latest.minuteOfDay() ?: return true
    if (from >= until) return true
    return intervals.any { minOf(it.endMinute, until) - maxOf(it.startMinute, from) >= GAP_VISIT_STEP_MINUTES }
}

internal fun Int.asClock(): String = "${(this / 60).toString().padStart(2, '0')}:${(this % 60).toString().padStart(2, '0')}"

// Wait for the first window that covers the entire visit. A wait consumes the same
// amount of slack as a longer walk, but must not be added to walking time.
internal fun GapTiming.fitOpeningHours(intervals: List<OpeningInterval>?, zone: String?): GapTiming {
    if (intervals == null || visitStart == null || visitEnd == null || arrival == null || bufferMinutes == null) return this
    if (zone != null && zone != visitStart.timeZone) return this
    val earliest = visitStart.minuteOfDay() ?: return this
    for (window in intervals.sortedBy { it.startMinute }) {
        val begin = maxOf(earliest, window.startMinute)
        if (begin >= window.endMinute) continue
        val start = visitStart.copy(time = begin.asClock())
        if (!start.isUnambiguous()) continue
        val wait = SchedulePlanningEngine.compareMomentsMillis(visitStart, start)?.div(60_000)?.toInt() ?: continue
        if (wait < 0) continue
        val end = SchedulePlanningEngine.addMinutesToLocalMoment(visitEnd, wait) ?: continue
        val next = SchedulePlanningEngine.addMinutesToLocalMoment(arrival, wait) ?: continue
        if (!end.isUnambiguous() || !next.isUnambiguous()) continue
        val finish = end.minuteOfDay() ?: continue
        if (start.date != end.date || finish <= begin || finish > window.endMinute) continue
        return copy(visitStart = start, visitEnd = end, arrival = next, bufferMinutes = bufferMinutes - wait,
            hours = GapHours.OPEN, window = window, waitMinutes = wait)
    }
    return copy(hours = GapHours.CLOSED)
}
