package app.illuc.android.util

import app.illuc.android.data.model.DayWeather
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.TripWeather
import app.illuc.android.data.model.WeatherHourlyPoint
import app.illuc.android.data.model.WeatherKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.roundToInt

enum class WeatherIconKey {
    CLEAR,
    PARTLY_CLOUDY,
    OVERCAST,
    FOG,
    DRIZZLE,
    RAIN,
    SNOW,
    SHOWERS,
    THUNDERSTORM,
}

data class WeatherDescription(
    val icon: WeatherIconKey,
    val label: String,
)

data class StopWeatherCue(
    val icon: WeatherIconKey,
    val label: String,
    val weatherCode: Int,
    val precipitationProbabilityPct: Int? = null,
    val precipitationMm: Double? = null,
)

object WeatherFormatting {
    const val WEATHER_STALE_CUTOFF_MILLIS = 72L * 3_600_000L
    const val WEATHER_OFFLINE_AGE_CUE_MILLIS = 6L * 3_600_000L
    private const val SIGNIFICANT_PRECIP_PROB_PCT = 60
    private const val SIGNIFICANT_PRECIP_MM = 1.5
    private val FAHRENHEIT_COUNTRIES = setOf("US", "LR", "MM")

    fun resolveTemperatureUnit(
        pref: TemperatureUnitPreference,
        locale: Locale = Locale.getDefault(),
    ): TemperatureUnitPreference = when (pref) {
        TemperatureUnitPreference.CELSIUS -> TemperatureUnitPreference.CELSIUS
        TemperatureUnitPreference.FAHRENHEIT -> TemperatureUnitPreference.FAHRENHEIT
        TemperatureUnitPreference.AUTO -> {
            if (locale.country.uppercase(Locale.ROOT) in FAHRENHEIT_COUNTRIES) {
                TemperatureUnitPreference.FAHRENHEIT
            } else {
                TemperatureUnitPreference.CELSIUS
            }
        }
    }

    fun celsiusToFahrenheit(tempC: Double): Double = tempC * 9.0 / 5.0 + 32.0

    fun convertTemperature(
        tempC: Double,
        pref: TemperatureUnitPreference,
        locale: Locale = Locale.getDefault(),
    ): Int {
        val resolved = resolveTemperatureUnit(pref, locale)
        val value = if (resolved == TemperatureUnitPreference.FAHRENHEIT) celsiusToFahrenheit(tempC) else tempC
        val rounded = value.roundToInt()
        return if (rounded == 0) 0 else rounded
    }

    fun formatTemperature(
        tempC: Double,
        pref: TemperatureUnitPreference,
        locale: Locale = Locale.getDefault(),
    ): String = "${convertTemperature(tempC, pref, locale)}°"

    fun formatTemperatureRange(
        minC: Double,
        maxC: Double,
        pref: TemperatureUnitPreference,
        locale: Locale = Locale.getDefault(),
        highFirst: Boolean = true,
    ): String {
        val minText = formatTemperature(minC, pref, locale)
        val maxText = formatTemperature(maxC, pref, locale)
        return if (highFirst) "$maxText / $minText" else "$minText-$maxText"
    }

    fun formatWindSpeed(
        kmh: Double,
        pref: TemperatureUnitPreference,
        locale: Locale = Locale.getDefault(),
    ): String {
        val safeKmh = kmh.coerceAtLeast(0.0)
        return if (resolveTemperatureUnit(pref, locale) == TemperatureUnitPreference.FAHRENHEIT) {
            "${(safeKmh * 0.621371).roundToInt()} mph"
        } else {
            "${safeKmh.roundToInt()} km/h"
        }
    }

    fun formatPrecipitationMm(mm: Double, locale: Locale = Locale.US): String =
        String.format(locale, "%.1f mm", mm.coerceAtLeast(0.0))

    fun formatUvIndex(uv: Double, locale: Locale = Locale.US): String {
        val safe = uv.coerceAtLeast(0.0)
        val rounded = (safe * 10.0).roundToInt() / 10.0
        val intValue = rounded.toInt()
        return if (rounded == intValue.toDouble()) intValue.toString() else String.format(locale, "%.1f", rounded)
    }

    fun formatWeatherUpdatedAge(
        cachedAtEpochMillis: Long?,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): String? {
        if (cachedAtEpochMillis == null) return null
        val elapsedMillis = (nowEpochMillis - cachedAtEpochMillis).coerceAtLeast(0L)
        val elapsedMinutes = elapsedMillis / 60_000L
        val elapsedHours = elapsedMillis / 3_600_000L
        val elapsedDays = elapsedMillis / 86_400_000L
        return when {
            elapsedMinutes < 1L -> "Just now"
            elapsedMinutes < 60L -> "Updated ${elapsedMinutes}m ago"
            elapsedHours < 24L -> "Updated ${elapsedHours}h ago"
            else -> "Updated ${elapsedDays}d ago"
        }
    }

    fun weatherReferenceTimestampMillis(weather: TripWeather): Long? =
        weather.cachedAtEpochMillis ?: runCatching { Instant.parse(weather.fetchedAt).toEpochMilli() }.getOrNull()

    fun isTooStale(
        cachedAtEpochMillis: Long?,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (cachedAtEpochMillis == null) return false
        return (nowEpochMillis - cachedAtEpochMillis) > WEATHER_STALE_CUTOFF_MILLIS
    }

    fun isWeatherTooStale(
        weather: TripWeather,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Boolean = isTooStale(weatherReferenceTimestampMillis(weather), nowEpochMillis)

    fun isWeatherCachedCueNeeded(
        weather: TripWeather,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        val timestamp = weatherReferenceTimestampMillis(weather) ?: return false
        return (nowEpochMillis - timestamp) > WEATHER_OFFLINE_AGE_CUE_MILLIS
    }

    fun describeWeatherCode(code: Int): WeatherDescription = when (code) {
        0 -> WeatherDescription(WeatherIconKey.CLEAR, "Clear")
        1, 2 -> WeatherDescription(WeatherIconKey.PARTLY_CLOUDY, "Partly cloudy")
        3 -> WeatherDescription(WeatherIconKey.OVERCAST, "Overcast")
        in 40..49 -> WeatherDescription(WeatherIconKey.FOG, "Fog")
        in 50..59 -> WeatherDescription(WeatherIconKey.DRIZZLE, "Drizzle")
        in 60..69 -> WeatherDescription(WeatherIconKey.RAIN, "Rain")
        in 70..79, 85, 86 -> WeatherDescription(WeatherIconKey.SNOW, "Snow")
        in 80..84, in 87..90 -> WeatherDescription(WeatherIconKey.SHOWERS, "Showers")
        in 91..99 -> WeatherDescription(WeatherIconKey.THUNDERSTORM, "Thunderstorm")
        else -> WeatherDescription(WeatherIconKey.OVERCAST, "Overcast")
    }

    fun shouldShowWeatherLocation(dayWeather: DayWeather, destinationName: String?): Boolean {
        val label = dayWeather.locationLabel.trim()
        if (label.isEmpty() || label.equals("Trip location", ignoreCase = true)) return false
        val dest = destinationName?.trim()?.takeIf { it.isNotEmpty() } ?: return true
        if (label.equals(dest, ignoreCase = true)) return false
        val destPrimary = dest.substringBefore(',').trim()
        return !label.equals(destPrimary, ignoreCase = true)
    }

    fun findStopWeatherCue(stop: ItineraryStop, dayWeather: DayWeather?): StopWeatherCue? {
        if (dayWeather == null || dayWeather.kind != WeatherKind.FORECAST || dayWeather.hourly.isEmpty()) {
            return null
        }
        val startMoment = stop.start ?: return null
        val targetDate = DateTimeFormatting.parseLocalDate(dayWeather.date) ?: return null
        val startDate = DateTimeFormatting.parseLocalDate(startMoment.date)
            ?: DateTimeFormatting.parseLocalDate(stop.dayDate)
            ?: return null
        val startTime = DateTimeFormatting.parseLocalTime(startMoment.time) ?: return null

        val startLocal = resolveLocalDateTime(
            date = startDate,
            time = startTime,
            momentZoneId = startMoment.timeZone,
            weatherZoneId = dayWeather.timeZone,
        )

        val endMoment = SchedulePlanningEngine.resolveEffectiveEndMoment(stop)
        val endLocal = endMoment?.let { end ->
            val eDate = DateTimeFormatting.parseLocalDate(end.date) ?: return@let null
            val eTime = DateTimeFormatting.parseLocalTime(end.time) ?: return@let null
            resolveLocalDateTime(
                date = eDate,
                time = eTime,
                momentZoneId = end.timeZone ?: startMoment.timeZone,
                weatherZoneId = dayWeather.timeZone,
            )
        }

        val matchingPoints = if (endLocal != null && endLocal.isAfter(startLocal)) {
            val dayStart = targetDate.atStartOfDay()
            val dayEnd = targetDate.plusDays(1).atStartOfDay()
            if (!endLocal.isAfter(dayStart) || !startLocal.isBefore(dayEnd)) {
                return null
            }
            val clampedStart = if (startLocal.isBefore(dayStart)) dayStart else startLocal
            val clampedEnd = if (endLocal.isAfter(dayEnd)) dayEnd else endLocal
            val winStartMin = clampedStart.hour * 60 + clampedStart.minute
            val winEndMin = if (clampedEnd == dayEnd) 1440 else clampedEnd.hour * 60 + clampedEnd.minute
            dayWeather.hourly.filter { point ->
                val slotStartMin = parseHourSlotStartMinutes(point.time) ?: return@filter false
                slotStartMin < winEndMin && (slotStartMin + 60) > winStartMin
            }
        } else {
            if (startLocal.toLocalDate() != targetDate) return null
            val pointMin = startLocal.hour * 60 + startLocal.minute
            dayWeather.hourly.filter { point ->
                val slotStartMin = parseHourSlotStartMinutes(point.time) ?: return@filter false
                pointMin in slotStartMin until (slotStartMin + 60)
            }
        }

        val significant = matchingPoints.filter(::isSignificantWeatherPoint)
        if (significant.isEmpty()) return null

        val worst = significant.maxWith(
            compareBy<WeatherHourlyPoint>(
                { severityRank(it.weatherCode) },
                { it.precipitationMm ?: 0.0 },
                { it.precipitationProbabilityPct ?: 0 },
            ),
        )
        val desc = describeWeatherCode(worst.weatherCode)
        val prob = worst.precipitationProbabilityPct?.takeIf { it >= 20 }
        val mm = worst.precipitationMm?.takeIf { it >= SIGNIFICANT_PRECIP_MM }
        val label = when {
            prob != null -> "${desc.label} · ${prob}%"
            mm != null -> "${desc.label} · ${formatPrecipitationMm(mm)}"
            else -> desc.label
        }
        return StopWeatherCue(
            icon = desc.icon,
            label = label,
            weatherCode = worst.weatherCode,
            precipitationProbabilityPct = worst.precipitationProbabilityPct,
            precipitationMm = worst.precipitationMm,
        )
    }

    private fun isSignificantWeatherPoint(point: WeatherHourlyPoint): Boolean {
        val prob = point.precipitationProbabilityPct ?: 0
        val mm = point.precipitationMm ?: 0.0
        val isSnow = point.weatherCode in 71..77 || point.weatherCode in 85..86
        return prob >= SIGNIFICANT_PRECIP_PROB_PCT ||
            mm >= SIGNIFICANT_PRECIP_MM ||
            isSnow ||
            point.weatherCode >= 95
    }

    private fun severityRank(weatherCode: Int): Int = when {
        weatherCode >= 95 -> 4
        weatherCode in 71..79 || weatherCode in 85..86 -> 3
        weatherCode in 60..69 || weatherCode in 80..84 -> 2
        else -> 1
    }

    private fun parseHourSlotStartMinutes(time: String): Int? {
        val parsed = DateTimeFormatting.parseLocalTime(time) ?: return null
        return parsed.hour * 60 + parsed.minute
    }

    private fun resolveLocalDateTime(
        date: LocalDate,
        time: LocalTime,
        momentZoneId: String?,
        weatherZoneId: String?,
    ): LocalDateTime {
        val raw = LocalDateTime.of(date, time)
        val mZone = momentZoneId?.takeIf(DateTimeFormatting::isValidTimeZone)?.let(ZoneId::of)
        val wZone = weatherZoneId?.takeIf(DateTimeFormatting::isValidTimeZone)?.let(ZoneId::of)
        return if (mZone != null && wZone != null && mZone != wZone) {
            ZonedDateTime.of(raw, mZone).withZoneSameInstant(wZone).toLocalDateTime()
        } else {
            raw
        }
    }
}
