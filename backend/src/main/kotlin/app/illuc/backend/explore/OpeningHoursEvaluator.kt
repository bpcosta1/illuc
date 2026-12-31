package app.illuc.backend.explore

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

internal object OpeningHoursEvaluator {
    private val dayNames = mapOf(
        "Mo" to DayOfWeek.MONDAY,
        "Tu" to DayOfWeek.TUESDAY,
        "We" to DayOfWeek.WEDNESDAY,
        "Th" to DayOfWeek.THURSDAY,
        "Fr" to DayOfWeek.FRIDAY,
        "Sa" to DayOfWeek.SATURDAY,
        "Su" to DayOfWeek.SUNDAY,
    )
    private val rulePattern = Regex("^([A-Z][a-z](?:-[A-Z][a-z])?(?:,[A-Z][a-z](?:-[A-Z][a-z])?)*)\\s+(.+)$")
    private val intervalPattern = Regex("^(\\d{1,2}:\\d{2})-(\\d{1,2}:\\d{2})$")

    private data class Rule(
        val days: Set<DayOfWeek>,
        val intervals: List<Pair<LocalTime, LocalTime?>>?,
    )

    fun evaluate(openingHours: String?, date: LocalDate?, time: LocalTime?): ExploreHoursStatus? {
        val minute = time?.toSecondOfDay()?.div(60) ?: return null
        val intervals = intervals(openingHours, date) ?: return null
        return if (intervals.any { minute in it.startMinute until it.endMinute }) ExploreHoursStatus.OPEN else ExploreHoursStatus.CLOSED
    }

    // Unknown or ambiguous schedules must never be treated as all-day availability.
    fun intervals(openingHours: String?, date: LocalDate?): List<OpeningInterval>? {
        val expression = openingHours?.trim()?.takeIf(String::isNotEmpty) ?: return null
        if (date == null) return null
        if (expression == "24/7") return listOf(OpeningInterval(0, 1440))
        val rules = expression.split(';').map { parseRule(it.trim()) ?: return null }
        val matching = rules.filter { date.dayOfWeek in it.days }
        if (matching.size > 1) return null
        return matching.singleOrNull()?.intervals.orEmpty().map { (start, end) ->
            OpeningInterval(start.toSecondOfDay() / 60, end?.toSecondOfDay()?.div(60) ?: 1440)
        }
    }

    private fun parseRule(raw: String): Rule? {
        val match = rulePattern.matchEntire(raw) ?: return null
        val days = parseDays(match.groupValues[1]) ?: return null
        val schedule = match.groupValues[2].trim()
        if (schedule.equals("off", ignoreCase = true) || schedule.equals("closed", ignoreCase = true)) {
            return Rule(days, emptyList())
        }

        val intervals = schedule.split(',').map { range ->
            val interval = intervalPattern.matchEntire(range.trim()) ?: return null
            val start = parseTime(interval.groupValues[1]) ?: return null
            val end = if (interval.groupValues[2] == "24:00") {
                null
            } else {
                parseTime(interval.groupValues[2]) ?: return null
            }
            if (end != null && end <= start) return null
            start to end
        }
        return Rule(days, intervals)
    }

    private fun parseDays(raw: String): Set<DayOfWeek>? {
        val result = linkedSetOf<DayOfWeek>()
        for (part in raw.split(',')) {
            val range = part.split('-')
            val first = dayNames[range.first()] ?: return null
            if (range.size == 1) {
                result += first
                continue
            }
            val last = dayNames[range.last()] ?: return null
            var day = first
            while (true) {
                result += day
                if (day == last) break
                day = day.plus(1)
            }
        }
        return result.takeIf { it.isNotEmpty() }
    }

    private fun parseTime(raw: String): LocalTime? {
        val pieces = raw.split(':')
        if (pieces.size != 2) return null
        val hour = pieces[0].toIntOrNull() ?: return null
        val minute = pieces[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return runCatching { LocalTime.of(hour, minute) }.getOrNull()
    }
}
