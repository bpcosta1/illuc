package app.illuc.backend.planner

import app.illuc.backend.explore.ExploreCategory
import app.illuc.backend.explore.ExploreRanking
import app.illuc.backend.explore.OpeningHoursEvaluator
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.PlannerProgress
import app.illuc.backend.trips.TripSnapshot
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal fun String.minutes() = LocalTime.parse(this).toSecondOfDay() / 60

internal fun Int.clockTime() = LocalTime.of(this / 60, this % 60).toString()

internal fun PlannerRow.departure(): Int? = departureTime?.minutes() ?: startTime?.minutes()?.let { it + (durationMinutes ?: return null) }

internal fun List<PlannerRow>.travelTotal(): Int? {
    val legs = active().drop(1)
    if (legs.any { it.travelMinutes == null }) return null
    return legs.sumOf { requireNotNull(it.travelMinutes) }
}

internal data class Schedule(
    val rows: List<PlannerRow>,
    val warning: String? = null,
    val conflict: Int? = null,
    val lateMinutes: Int = 0,
)

internal class DaySchedule(
    snapshot: TripSnapshot,
    private val request: PlannerRequest,
    private val stops: Map<String, ItineraryStop>,
) {
    private val date = LocalDate.parse(request.dayDate)
    private val hours = stops.mapValues { (_, stop) ->
        OpeningHoursEvaluator.intervals(stop.location?.metadata?.enrichment?.openingHours, date)
    }
    private val outdoor = stops.values.filter { stop ->
        val location = stop.location
        location != null && (
            ExploreRanking.category(location) == ExploreCategory.OUTDOORS ||
                location.metadata?.category?.contains("viewpoint", ignoreCase = true) == true
            )
    }.mapTo(mutableSetOf()) { it.id }

    // Only compare wall times on a single, unambiguous civil day. Trips with
    // separate journeys or timed stays need bounds beyond visit-to-visit legs.
    val limitation: String? = run {
        val zones = stops.values.flatMap { stop ->
            listOfNotNull(stop.start?.timeZone, stop.end?.timeZone, stop.location?.metadata?.timeZone)
        }.distinct().ifEmpty { listOfNotNull(snapshot.trip.homeTimeZone) }
        val zone = zones.singleOrNull()?.let { ZoneId.of(it) }
        when {
            zones.size > 1 || (zone != null && ChronoUnit.MINUTES.between(date.atStartOfDay(zone), date.plusDays(1).atStartOfDay(zone)) != 1440L) ->
                "Review this day manually because the local time zone or offset changes."

            stops.values.any { stop ->
                listOfNotNull(stop.start, stop.end).any { it.date != request.dayDate } || (stop.end != null && stop.start == null)
            } -> "Review overnight visits and visits without a start time manually."

            snapshot.transports.any { journey ->
                journey.segments.any { it.departureDate == request.dayDate || it.arrivalDate == request.dayDate }
            } || snapshot.stays.any {
                (it.checkInDate == request.dayDate && it.checkInTime != null) || (it.checkOutDate == request.dayDate && it.checkOutTime != null)
            } -> "Review this day manually to protect your transport and stay times."

            else -> null
        }
    }

    fun wet(row: PlannerRow): Boolean {
        if (row.stopId !in outdoor || row.progress != PlannerProgress.PLANNED) return false
        val start = row.startTime?.minutes() ?: return false
        val end = row.departure() ?: (start + 1)
        return request.rainyHours.any { start < (it + 1) * 60 && end > it * 60 }
    }

    // Move only flexible visits. Waiting until the scheduled time is allowed.
    // Unknown durations, travel and missing anchors break the timing proof.
    fun fit(rows: List<PlannerRow>, shift: Boolean): Schedule {
        val result = rows.toMutableList()
        val resume = rows.indexOfLast { it.progress == PlannerProgress.COMPLETED || it.progress == PlannerProgress.DELAYED }
        var previous: PlannerRow? = null
        for ((index, row) in rows.withIndex()) {
            if (index < resume || row.progress == PlannerProgress.SKIPPED) continue
            if (index == resume) {
                previous = row
                continue
            }
            val incoming = previous
            val arrival = if (incoming != null) {
                val leave = incoming.departure() ?: return Schedule(rows, "Set a start time and duration for ${title(incoming)} to check this schedule.")
                val travel = row.travelMinutes ?: return Schedule(rows, "Travel time to ${title(row)} is unavailable.")
                leave + travel
            } else {
                null
            }
            val start = row.startTime?.minutes()
            val movable = shift && !row.fixed
            var target = if (movable && arrival != null) maxOf(start ?: arrival, arrival) else start
            if (target == null) return Schedule(rows, "Set a start time for ${title(row)} to check this schedule.")
            if (arrival != null && arrival > target) {
                val late = arrival - target
                return Schedule(result, "You would arrive $late min late for ${title(row)}.", index, late)
            }
            val duration = row.durationMinutes
            val intervals = hours[row.stopId]
            if (intervals != null && duration == null && (intervals.none { target in it.startMinute until it.endMinute } || target != start)) {
                return Schedule(rows, "Set a duration for ${title(row)} to check opening hours.")
            }
            if (intervals != null && duration != null) {
                val earliest = target
                val open = intervals.map { maxOf(earliest, it.startMinute) to it.endMinute }
                    .filter { (begin, close) -> begin + duration <= close }
                    .minOfOrNull { it.first }
                if (open == null || (!movable && open > target)) return Schedule(rows, "${title(row)} is closed during this visit.")
                target = open
            }
            if (target + (duration ?: 0) >= 1440) return Schedule(rows, "The visit would extend into the next day.")
            result[index] = row.copy(startTime = target.clockTime())
            previous = result[index]
        }
        return Schedule(result)
    }

    private fun title(row: PlannerRow) = stops.getValue(row.stopId).title
}
