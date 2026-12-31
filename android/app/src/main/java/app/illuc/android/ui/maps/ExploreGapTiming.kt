package app.illuc.android.ui.maps

import app.illuc.android.data.model.CalculatedRoute
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.data.model.OpeningInterval
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.SchedulePlanningEngine
import app.illuc.android.util.TravelLegSummary
import kotlinx.serialization.Serializable
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.ceil

internal const val DEFAULT_GAP_VISIT_MINUTES = 60
internal const val GAP_VISIT_STEP_MINUTES = 15
internal const val MAX_GAP_VISIT_MINUTES = 240

@Serializable
internal data class ExploreGapAnchors(val date: String, val afterId: String, val beforeId: String) {
    fun resolve(days: List<ItineraryDay>): ExploreGap? {
        val stops = days.firstOrNull { it.date == date }?.stops?.sortedBy { it.position } ?: return null
        val earlier = stops.indexOfFirst { it.id == afterId }
        if (earlier < 0 || stops.getOrNull(earlier + 1)?.id != beforeId) return null
        return ExploreGap(this, stops[earlier], stops[earlier + 1], earlier + 1)
    }
}

internal data class ExploreGap(
    val anchors: ExploreGapAnchors,
    val after: ItineraryStop,
    val before: ItineraryStop,
    val position: Int,
)

internal data class GapWalkingRoute(val route: CalculatedRoute, val firstMinutes: Int, val secondMinutes: Int) {
    companion object {
        fun from(route: CalculatedRoute): GapWalkingRoute? {
            if (route.order != listOf(0, 1, 2) || route.legs.size != 2) return null
            val first = route.legs.singleOrNull { it.fromIndex == 0 && it.toIndex == 1 }
                ?.durationSeconds?.let(::roundedTravelMinutes) ?: return null
            val second = route.legs.singleOrNull { it.fromIndex == 1 && it.toIndex == 2 }
                ?.durationSeconds?.let(::roundedTravelMinutes) ?: return null
            return GapWalkingRoute(route, first, second)
        }
    }
}

internal data class GapTiming(
    val visitStart: LocalMoment?,
    val visitEnd: LocalMoment?,
    val arrival: LocalMoment?,
    val bufferMinutes: Int?,
    val extraTravelMinutes: Int?,
    val replacesWalking: Boolean,
    val hours: GapHours = GapHours.UNKNOWN,
    val window: OpeningInterval? = null,
    val waitMinutes: Int = 0,
)

internal fun calculateGapTiming(
    gap: ExploreGap,
    directLeg: TravelLegSummary?,
    walking: GapWalkingRoute?,
    durationMinutes: Int,
): GapTiming {
    val interval = gapInterval(gap.after, gap.before)
    val directMinutes = directLeg?.durationSeconds?.let(::roundedTravelMinutes)
    val extraTravel = if (walking != null && directMinutes != null) {
        walking.firstMinutes + walking.secondMinutes - directMinutes
    } else null
    val visitStart = if (interval != null && walking != null) {
        SchedulePlanningEngine.addMinutesToLocalMoment(interval.first, walking.firstMinutes)
            ?.takeIf { it.date == gap.anchors.date && it.isUnambiguous() }
    } else null
    val visitEnd = visitStart?.let { SchedulePlanningEngine.addMinutesToLocalMoment(it, durationMinutes) }
        ?.takeIf { it.isUnambiguous() }
    val buffer = if (visitEnd != null && interval != null && walking != null) {
        interval.second - walking.firstMinutes - walking.secondMinutes - durationMinutes
    } else null
    val arrival = buffer?.let { minutes ->
        gap.before.start?.let { SchedulePlanningEngine.addMinutesToLocalMoment(it, -minutes) }
            ?.takeIf { it.isUnambiguous() }
    }
    return GapTiming(visitStart, visitEnd, arrival, buffer.takeIf { arrival != null }, extraTravel, directLeg?.mode == TravelLegMode.WALKING)
}

internal fun gapInterval(after: ItineraryStop, before: ItineraryStop): Pair<LocalMoment, Int>? {
    if (after.progress == PlannerProgress.SKIPPED || before.progress != PlannerProgress.PLANNED) return null
    val start = after.start ?: return null
    if (after.dayDate != before.dayDate || start.date != after.dayDate || !start.isUnambiguous()) return null
    val end = SchedulePlanningEngine.resolveEffectiveEndMoment(after) ?: return null
    val next = before.start ?: return null
    if (end.date != after.dayDate || next.date != after.dayDate || !end.isUnambiguous() || !next.isUnambiguous()) return null
    val minutes = SchedulePlanningEngine.compareMomentsMillis(end, next)?.div(60_000L) ?: return null
    return if (minutes in 1..Int.MAX_VALUE.toLong()) end to minutes.toInt() else null
}

internal fun roundedTravelMinutes(seconds: Double): Int? {
    val minutes = ceil(seconds / 60.0)
    return if (seconds.isFinite() && seconds >= 0.0 && minutes <= Int.MAX_VALUE / 4) minutes.toInt() else null
}

internal fun LocalMoment.isUnambiguous(): Boolean {
    val zone = timeZone?.takeIf(String::isNotBlank) ?: return true
    if (!DateTimeFormatting.isValidTimeZone(zone)) return false
    val day = DateTimeFormatting.parseLocalDate(date) ?: return false
    val clock = DateTimeFormatting.parseLocalTime(time) ?: return false
    return ZoneId.of(zone).rules.getValidOffsets(LocalDateTime.of(day, clock)).size == 1
}

internal fun formatExploreDuration(minutes: Int): String {
    val hours = minutes / 60
    val remainder = minutes % 60
    return when {
        hours == 0 -> "$remainder min"
        remainder == 0 -> "${hours}h"
        else -> "${hours}h ${remainder}m"
    }
}
