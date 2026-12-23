package app.illuc.android.util

import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripSnapshot
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale

data class FormattedTimeRange(
    val primary: String,
    val dayOffsetBadge: String? = null,
    val secondaryDetail: String? = null,
)

object DateTimeFormatting {
    private val shortDateFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val fullDateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
    private val dayHeaderFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
    private val fullDayHeaderFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US)
    private val dayChipWeekdayFormatter = DateTimeFormatter.ofPattern("EEE", Locale.US)
    private val dayChipDayFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val timestampFormatter = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US)

    private const val MAX_GENERATED_RANGE_DAYS = 180L

    val commonTimeZones: List<String> = listOf(
        "UTC",
        "Europe/Lisbon",
        "Europe/London",
        "Europe/Paris",
        "Europe/Madrid",
        "Europe/Rome",
        "Europe/Berlin",
        "Europe/Zurich",
        "Europe/Athens",
        "America/New_York",
        "America/Chicago",
        "America/Denver",
        "America/Los_Angeles",
        "America/Toronto",
        "America/Mexico_City",
        "America/Sao_Paulo",
        "Asia/Tokyo",
        "Asia/Seoul",
        "Asia/Singapore",
        "Asia/Hong_Kong",
        "Asia/Bangkok",
        "Asia/Dubai",
        "Asia/Kolkata",
        "Australia/Sydney",
        "Pacific/Auckland",
        "Pacific/Honolulu",
    )

    val allAvailableTimeZones: List<String> by lazy {
        val all = ZoneId.getAvailableZoneIds().sorted()
        val prioritized = commonTimeZones.filter { it in all }
        val rest = all.filterNot { it in commonTimeZones }
        prioritized + rest
    }

    fun isValidIsoDate(raw: String): Boolean = parseLocalDate(raw) != null

    fun isValidLocalTime(raw: String): Boolean {
        if (!Regex("^\\d{2}:\\d{2}$").matches(raw)) return false
        return try {
            LocalTime.parse(raw)
            true
        } catch (_: DateTimeParseException) {
            false
        }
    }

    fun isValidTimeZone(raw: String): Boolean = TimeZoneCatalog.isValidIanaTimeZone(raw)

    fun parseLocalDate(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        return try {
            LocalDate.parse(raw.trim())
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun parseLocalTime(raw: String?): LocalTime? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (!Regex("^\\d{2}:\\d{2}$").matches(trimmed)) return null
        return try {
            LocalTime.parse(trimmed)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun addDays(isoDate: String?, days: Long): String? {
        val parsed = parseLocalDate(isoDate) ?: return null
        return parsed.plusDays(days).toString()
    }

    fun formatFullDate(isoDate: String?): String? {
        val parsed = parseLocalDate(isoDate) ?: return null
        return parsed.format(fullDateFormatter)
    }

    fun formatFullDayHeader(isoDate: String?): String? {
        val parsed = parseLocalDate(isoDate) ?: return null
        return parsed.format(fullDayHeaderFormatter)
    }

    fun formatDateRange(startDate: String?, endDate: String?): String? {
        val start = parseLocalDate(startDate)
        val end = parseLocalDate(endDate)
        return when {
            start != null && end != null -> {
                if (start == end) {
                    start.format(fullDateFormatter)
                } else if (start.year == end.year) {
                    "${start.format(shortDateFormatter)} - ${end.format(fullDateFormatter)}"
                } else {
                    "${start.format(fullDateFormatter)} - ${end.format(fullDateFormatter)}"
                }
            }
            start != null -> "Starts ${start.format(fullDateFormatter)}"
            end != null -> "Ends ${end.format(fullDateFormatter)}"
            else -> null
        }
    }

    fun formatDayHeader(isoDate: String): String {
        val parsed = parseLocalDate(isoDate) ?: return isoDate
        return parsed.format(dayHeaderFormatter)
    }

    fun formatDayChipParts(isoDate: String): Pair<String, String> {
        val parsed = parseLocalDate(isoDate) ?: return "" to isoDate
        return parsed.format(dayChipWeekdayFormatter) to parsed.format(dayChipDayFormatter)
    }

    /**
     * Builds the ordered list of calendar days for a trip, including empty days between
     * [Trip.startDate] and [Trip.endDate] plus any stop dates outside that range.
     */
    fun buildDisplayDays(snapshot: TripSnapshot): List<ItineraryDay> {
        val byDate = linkedMapOf<String, List<ItineraryStop>>()
        for (day in snapshot.days) {
            byDate[day.date] = day.stops.sortedBy { it.position }
        }

        val start = parseLocalDate(snapshot.trip.startDate)
        val end = parseLocalDate(snapshot.trip.endDate)
        if (start != null && end != null && !end.isBefore(start)) {
            val totalDays = ChronoUnit.DAYS.between(start, end)
            if (totalDays <= MAX_GENERATED_RANGE_DAYS) {
                var cursor: LocalDate = start
                while (!cursor.isAfter(end)) {
                    val key = cursor.toString()
                    if (key !in byDate) {
                        byDate[key] = emptyList()
                    }
                    cursor = cursor.plusDays(1)
                }
            } else {
                byDate.putIfAbsent(start.toString(), emptyList())
                byDate.putIfAbsent(end.toString(), emptyList())
            }
        } else if (start != null && byDate.isEmpty()) {
            byDate[start.toString()] = emptyList()
        }

        return byDate.entries
            .sortedBy { it.key }
            .map { (date, stops) -> ItineraryDay(date = date, stops = stops) }
    }

    /**
     * Formats local stop times purely using the stored local date, time, and IANA time zone.
     * Changing the device's system time zone never alters the displayed itinerary times.
     */
    fun formatStopTimeRange(
        dayDate: String,
        start: LocalMoment?,
        end: LocalMoment?,
        fallbackTimeZone: String? = null,
    ): FormattedTimeRange? {
        if (start == null && end == null) return null

        val baseDate = parseLocalDate(start?.date ?: dayDate)
        val endDate = parseLocalDate(end?.date)
        val dayDelta = if (baseDate != null && endDate != null) {
            ChronoUnit.DAYS.between(baseDate, endDate).toInt()
        } else {
            0
        }

        val startTz = start?.timeZone ?: fallbackTimeZone
        val endTz = end?.timeZone ?: startTz

        val primary = when {
            start != null && end != null -> {
                val startTzLabel = shortZoneLabel(startTz)
                val endTzLabel = shortZoneLabel(endTz)
                when {
                    startTzLabel != null && endTzLabel != null && startTz != endTz ->
                        "${start.time} $startTzLabel - ${end.time} $endTzLabel"
                    startTzLabel != null ->
                        "${start.time} - ${end.time} $startTzLabel"
                    else ->
                        "${start.time} - ${end.time}"
                }
            }
            start != null -> {
                val tzLabel = shortZoneLabel(startTz)
                if (tzLabel != null) "${start.time} $tzLabel" else start.time
            }
            end != null -> {
                val tzLabel = shortZoneLabel(endTz)
                if (tzLabel != null) "Until ${end.time} $tzLabel" else "Until ${end.time}"
            }
            else -> return null
        }

        val dayOffsetBadge = when {
            dayDelta > 0 -> "+${dayDelta}d"
            dayDelta < 0 -> "${dayDelta}d"
            else -> null
        }

        val secondaryDetail = buildString {
            if (dayDelta != 0 && end != null) {
                append("Arrives ${formatDayHeader(end.date)}")
            }
            val tzParts = listOfNotNull(start?.timeZone, end?.timeZone).distinct()
            if (tzParts.isNotEmpty()) {
                if (isNotEmpty()) append(" · ")
                append(tzParts.joinToString(" -> "))
            }
        }.ifEmpty { null }

        return FormattedTimeRange(
            primary = primary,
            dayOffsetBadge = dayOffsetBadge,
            secondaryDetail = secondaryDetail,
        )
    }

    fun shortZoneLabel(ianaZone: String?): String? {
        if (ianaZone.isNullOrBlank()) return null
        val slash = ianaZone.lastIndexOf('/')
        return if (slash >= 0 && slash < ianaZone.length - 1) {
            ianaZone.substring(slash + 1).replace('_', ' ')
        } else {
            ianaZone
        }
    }

    fun formatLastRefreshed(
        instant: Instant?,
        now: Instant = Instant.now(),
        displayZone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (instant == null) return "Not synced yet"
        val elapsedSeconds = ChronoUnit.SECONDS.between(instant, now)
        val absolute = timestampFormatter.format(instant.atZone(displayZone))
        return when {
            elapsedSeconds < 45 -> "Updated just now ($absolute)"
            elapsedSeconds < 3600 -> {
                val mins = elapsedSeconds / 60
                "Updated ${mins}m ago ($absolute)"
            }
            elapsedSeconds < 86_400 -> {
                val hours = elapsedSeconds / 3600
                "Updated ${hours}h ago ($absolute)"
            }
            else -> "Updated $absolute"
        }
    }

    fun defaultStopDayDate(snapshot: TripSnapshot, selectedDay: String?): String {
        if (!selectedDay.isNullOrBlank()) return selectedDay
        return snapshot.days.firstOrNull()?.date
            ?: snapshot.trip.startDate
            ?: LocalDate.now().toString()
    }
}
