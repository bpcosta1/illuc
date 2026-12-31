package app.illuc.backend.planner

import app.illuc.backend.explore.ExploreRanking
import app.illuc.backend.http.BadRequestException
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.PlannerProgress
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.trips.TripSnapshot
import java.time.LocalTime

internal class DayPlanner(
    private val snapshot: TripSnapshot,
    private val request: PlannerRequest,
    router: PlannerRouter,
) {
    private val day = snapshot.days.find { it.date == request.dayDate }
    private val visits = day?.stops.orEmpty()
    private val stops = visits.associateBy { it.id }
    private val travel = PlannerTravel(stops, snapshot.travelLegPreferences, router.takeIf { request.allowRouting })
    private val booked = snapshot.bookings.flatMapTo(mutableSetOf()) { it.stopIds }
    private val flexible = request.flexibleStopIds.toSet()
    private val options = mutableListOf<PlannerOption>()
    private lateinit var current: List<PlannerRow>

    suspend fun preview(): PlannerPreview {
        validate()
        if (visits.isEmpty()) return PlannerPreview(emptyList(), emptyList(), "Add a visit before planning this day.")
        val schedule = DaySchedule(snapshot, request, stops)
        val rows = visits.map { it.row() }
        val changed = rows.map { row ->
            if (row.stopId != request.stopId) row else row.copy(progress = requireNotNull(request.progress), departureTime = request.departureTime)
        }
        val boundary = maxOf(
            changed.indexOfLast { it.progress == PlannerProgress.COMPLETED || it.progress == PlannerProgress.DELAYED },
            changed.indexOfFirst { it.stopId == request.stopId },
        )
        val base = changed.mapIndexed { i, row -> row.copy(fixed = row.fixed || i <= boundary || row.progress != PlannerProgress.PLANNED) }
        current = travel.resolve(rows.mapIndexed { i, row -> row.copy(fixed = base[i].fixed) })
        val proposed = if (current.active().map { it.stopId } == base.active().map { it.stopId }) {
            base.mapIndexed { i, row -> row.copy(mode = current[i].mode, travelMinutes = current[i].travelMinutes) }
        } else {
            travel.resolve(base)
        }
        val limitation = schedule.limitation
        val check = if (limitation == null) schedule.fit(proposed, false) else Schedule(proposed, limitation)
        var warning = check.warning
        if (limitation == null && request.progress != PlannerProgress.PLANNED) {
            val fit = schedule.fit(proposed, true)
            if (fit.warning == null) {
                if (fit.rows != proposed) offer("Adjust visit times", "Move flexible visits to allow for travel and opening hours.", fit.rows)
                avoidRain(schedule, fit.rows)
            } else if (fit.conflict != null) {
                warning = fit.warning
                repair(schedule, fit)
            }
            optimize(schedule, proposed, check)
        }
        if (request.progress != null) {
            val title = when (request.progress) {
                PlannerProgress.COMPLETED -> "Mark as completed"
                PlannerProgress.SKIPPED -> "Skip this visit"
                PlannerProgress.DELAYED -> "Leave at ${request.departureTime}"
                PlannerProgress.PLANNED -> "Reset visit status"
            }
            offer(title, "Update ${stops.getValue(requireNotNull(request.stopId)).title} without changing other visits.", proposed, warning)
        }
        val message = if (options.isNotEmpty()) {
            null
        } else {
            warning ?: when {
                proposed.any(schedule::wet) -> "Rain is forecast during an outdoor visit. Try an indoor place in Explore or allow the visit to move."
                proposed.all { it.fixed } -> "All visits are fixed. Allow unbooked visits to move to compare alternatives."
                else -> "No better schedule found for these visits and travel preferences."
            }
        }
        return PlannerPreview(current, options, message)
    }

    private fun validate() {
        if (request.rainyHours.size > 24 || request.rainyHours.any { it !in 0..23 }) invalid("Provide local forecast hours from 0 to 23.")
        if (flexible.any { it !in stops }) invalid("Choose flexible visits from this day.")
        if ((request.stopId == null) != (request.progress == null)) invalid("Provide a visit and its new status together.")
        if (request.stopId != null && request.stopId !in stops) invalid("Choose a visit from this day.")
        if (request.progress == PlannerProgress.DELAYED) {
            val time = request.departureTime ?: invalid("Choose a new departure time.")
            val visit = stops.getValue(requireNotNull(request.stopId))
            val start = visit.start ?: invalid("Set a visit time before reporting a delay.")
            if (start.date != request.dayDate || (visit.end != null && visit.end.date != request.dayDate)) {
                invalid("Enter overnight schedule changes in the visit editor.")
            }
            val plannedEnd = visit.row().copy(departureTime = null).departure() ?: start.time.minutes()
            if (!Regex("([01][0-9]|2[0-3]):[0-5][0-9]").matches(time) || time.minutes() <= plannedEnd) {
                invalid("Choose a later departure on this day in HH:mm format.")
            }
        } else if (request.departureTime != null) {
            invalid("Only a delayed visit can have a new departure time.")
        }
    }

    private fun invalid(message: String): Nothing = throw BadRequestException(message = message)

    private fun ItineraryStop.row(): PlannerRow {
        val duration = if (start != null && end != null && start.date == end.date) {
            (end.time.minutes() - start.time.minutes()).takeIf { it > 0 }
        } else {
            durationMinutes
        }
        val fixed = bookings.isNotEmpty() || id in booked || category !in setOf(StopCategory.ACTIVITY, StopCategory.FOOD, StopCategory.OTHER) ||
            (start != null && id !in flexible) || (end != null && duration == null)
        return PlannerRow(id, fixed, start?.time, duration, progress, departureTime)
    }

    private fun offer(title: String, reason: String, rows: List<PlannerRow>, warning: String? = null, saved: Int? = null) {
        if (options.any { it.rows == rows }) return
        val changed = rows.filterIndexed { i, row ->
            val old = current[i]
            row.stopId != old.stopId || row.startTime != old.startTime || row.durationMinutes != old.durationMinutes ||
                row.progress != old.progress || row.departureTime != old.departureTime
        }.map { it.stopId }
        if (changed.isNotEmpty()) options += PlannerOption(title, reason, rows, changed, saved, warning)
    }

    private fun avoidRain(schedule: DaySchedule, rows: List<PlannerRow>) {
        val index = rows.indexOfFirst { !it.fixed && schedule.wet(it) }
        if (index < 0) return
        val row = rows[index]
        val start = requireNotNull(row.startTime).minutes()
        val duration = row.durationMinutes ?: return
        for (hour in (start / 60 + 1)..23) {
            if (hour * 60 - start > 180 || hour * 60 + duration >= 1440) break
            val later = row.copy(startTime = LocalTime.of(hour, 0).toString())
            if (schedule.wet(later)) continue
            val trial = schedule.fit(rows.toMutableList().apply { set(index, later) }, true)
            if (trial.warning != null || trial.rows.count(schedule::wet) >= rows.count(schedule::wet)) continue
            offer("Move ${title(row)} to ${trial.rows[index].startTime}", "The forecast looks drier then. Fixed visits stay in place.", trial.rows)
            break
        }
    }

    private suspend fun repair(schedule: DaySchedule, fit: Schedule) {
        val target = requireNotNull(fit.conflict)
        val index = (target - 1 downTo 0).firstOrNull { fit.rows[it].progress != PlannerProgress.SKIPPED } ?: return
        val visit = fit.rows[index]
        if (visit.fixed) return
        val duration = visit.durationMinutes ?: return
        val shorter = (duration - fit.lateMinutes) / 5 * 5
        if (shorter >= 5) {
            val trial = schedule.fit(fit.rows.toMutableList().apply { set(index, visit.copy(durationMinutes = shorter)) }, true)
            if (trial.warning == null) {
                offer("Shorten ${title(visit)}", "Visit for $shorter min instead of $duration min to reach ${title(fit.rows[target])} on time.", trial.rows)
            }
        }
        val skipped = fit.rows.toMutableList().apply {
            set(index, current.first { it.stopId == visit.stopId }.copy(progress = PlannerProgress.SKIPPED, fixed = true))
        }
        if (!travel.preservesPreferences(fit.rows, skipped)) return
        val trial = schedule.fit(travel.resolve(skipped), true)
        if (trial.warning == null) offer("Skip ${title(visit)}", "Go directly to ${title(fit.rows[target])}. The skipped visit stays in your itinerary.", trial.rows)
    }

    private suspend fun optimize(schedule: DaySchedule, base: List<PlannerRow>, check: Schedule) {
        val total = base.travelTotal() ?: return
        val untimed = base.all { it.startTime == null }
        val rain = base.count(schedule::wet)
        // Rank adjacent exchanges cheaply, then verify the leading candidates
        // using actual route durations. Distance alone never justifies an edit.
        val pairs = (0 until base.lastIndex).filter { !base[it].fixed && !base[it + 1].fixed }
            .filter { it > 0 || (day?.origin == null && snapshot.stays.isEmpty()) }
            .sortedByDescending { score(base, it) }
        for (index in pairs.take(3)) {
            val a = base[index]
            val b = base[index + 1]
            val swapped = base.toMutableList().apply {
                set(index, b.copy(startTime = a.startTime))
                set(index + 1, a.copy(startTime = b.startTime))
            }
            if (!travel.preservesPreferences(base, swapped)) continue
            val routed = travel.resolve(swapped)
            val saved = total - (routed.travelTotal() ?: continue)
            val trial = if (untimed) Schedule(routed) else schedule.fit(routed, true)
            if (trial.warning != null) continue
            val wet = trial.rows.count(schedule::wet)
            if (wet > rain || (saved <= 0 && wet == rain && check.conflict == null)) continue
            val title = when {
                wet < rain -> "Avoid forecast rain"
                saved > 0 -> "Save $saved min of travel"
                else -> "Resolve the timing conflict"
            }
            val reason = "Visit ${title(b)} before ${title(a)}." + if (wet < rain) " Spend less time outdoors during forecast rain." else ""
            val warning = when {
                untimed -> "Set visit times to check opening hours and schedule conflicts."
                saved < 0 -> "This route adds ${-saved} min of travel."
                else -> null
            }
            offer(title, reason, trial.rows, warning, saved.takeIf { it > 0 })
        }
    }

    private fun score(rows: List<PlannerRow>, index: Int): Double {
        fun distance(x: Int, y: Int): Double {
            val a = rows.getOrNull(x)?.let { stops.getValue(it.stopId).location } ?: return 0.0
            val b = rows.getOrNull(y)?.let { stops.getValue(it.stopId).location } ?: return 0.0
            return ExploreRanking.distanceMeters(a.latitude ?: return 0.0, a.longitude ?: return 0.0, b.latitude ?: return 0.0, b.longitude ?: return 0.0)
        }
        return distance(index - 1, index) + distance(index + 1, index + 2) - distance(index - 1, index + 1) - distance(index, index + 2)
    }

    private fun title(row: PlannerRow) = stops.getValue(row.stopId).title
}
