package app.illuc.android.util

import app.illuc.android.data.model.DayWeather
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.TripWeather
import app.illuc.android.data.model.WeatherHourlyPoint
import app.illuc.android.data.model.WeatherKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class WeatherFormattingTest {

    @Test
    fun `describeWeatherCode maps all WMO groups to rounded-stroke icon keys and labels`() {
        assertEquals(WeatherDescription(WeatherIconKey.CLEAR, "Clear"), WeatherFormatting.describeWeatherCode(0))
        assertEquals(WeatherDescription(WeatherIconKey.PARTLY_CLOUDY, "Partly cloudy"), WeatherFormatting.describeWeatherCode(1))
        assertEquals(WeatherDescription(WeatherIconKey.PARTLY_CLOUDY, "Partly cloudy"), WeatherFormatting.describeWeatherCode(2))
        assertEquals(WeatherDescription(WeatherIconKey.OVERCAST, "Overcast"), WeatherFormatting.describeWeatherCode(3))
        assertEquals(WeatherDescription(WeatherIconKey.FOG, "Fog"), WeatherFormatting.describeWeatherCode(45))
        assertEquals(WeatherDescription(WeatherIconKey.FOG, "Fog"), WeatherFormatting.describeWeatherCode(48))
        assertEquals(WeatherDescription(WeatherIconKey.DRIZZLE, "Drizzle"), WeatherFormatting.describeWeatherCode(53))
        assertEquals(WeatherDescription(WeatherIconKey.RAIN, "Rain"), WeatherFormatting.describeWeatherCode(63))
        assertEquals(WeatherDescription(WeatherIconKey.SNOW, "Snow"), WeatherFormatting.describeWeatherCode(73))
        assertEquals(WeatherDescription(WeatherIconKey.SNOW, "Snow"), WeatherFormatting.describeWeatherCode(85))
        assertEquals(WeatherDescription(WeatherIconKey.SHOWERS, "Showers"), WeatherFormatting.describeWeatherCode(80))
        assertEquals(WeatherDescription(WeatherIconKey.THUNDERSTORM, "Thunderstorm"), WeatherFormatting.describeWeatherCode(95))
        assertEquals(WeatherDescription(WeatherIconKey.THUNDERSTORM, "Thunderstorm"), WeatherFormatting.describeWeatherCode(99))
    }

    @Test
    fun `resolveTemperatureUnit resolves AUTO for US LR MM to Fahrenheit and others to Celsius`() {
        assertEquals(
            TemperatureUnitPreference.FAHRENHEIT,
            WeatherFormatting.resolveTemperatureUnit(TemperatureUnitPreference.AUTO, Locale.US),
        )
        assertEquals(
            TemperatureUnitPreference.FAHRENHEIT,
            WeatherFormatting.resolveTemperatureUnit(TemperatureUnitPreference.AUTO, Locale.Builder().setRegion("LR").build()),
        )
        assertEquals(
            TemperatureUnitPreference.FAHRENHEIT,
            WeatherFormatting.resolveTemperatureUnit(TemperatureUnitPreference.AUTO, Locale.Builder().setRegion("MM").build()),
        )
        assertEquals(
            TemperatureUnitPreference.CELSIUS,
            WeatherFormatting.resolveTemperatureUnit(TemperatureUnitPreference.AUTO, Locale.Builder().setRegion("PT").build()),
        )
        assertEquals(
            TemperatureUnitPreference.CELSIUS,
            WeatherFormatting.resolveTemperatureUnit(TemperatureUnitPreference.AUTO, Locale.UK),
        )
        assertEquals(
            TemperatureUnitPreference.CELSIUS,
            WeatherFormatting.resolveTemperatureUnit(TemperatureUnitPreference.CELSIUS, Locale.US),
        )
        assertEquals(
            TemperatureUnitPreference.FAHRENHEIT,
            WeatherFormatting.resolveTemperatureUnit(TemperatureUnitPreference.FAHRENHEIT, Locale.GERMANY),
        )
    }

    @Test
    fun `formats temperatures, ranges, wind speed, precipitation, and relative age`() {
        assertEquals("18°", WeatherFormatting.formatTemperature(17.8, TemperatureUnitPreference.CELSIUS))
        assertEquals("64°", WeatherFormatting.formatTemperature(17.8, TemperatureUnitPreference.FAHRENHEIT))
        assertEquals("0°", WeatherFormatting.formatTemperature(-0.2, TemperatureUnitPreference.CELSIUS))

        assertEquals(
            "18° / 11°",
            WeatherFormatting.formatTemperatureRange(11.1, 18.4, TemperatureUnitPreference.CELSIUS, highFirst = true),
        )
        assertEquals(
            "14°-22°",
            WeatherFormatting.formatTemperatureRange(14.2, 21.8, TemperatureUnitPreference.CELSIUS, highFirst = false),
        )

        assertEquals("14 km/h", WeatherFormatting.formatWindSpeed(14.2, TemperatureUnitPreference.CELSIUS))
        assertEquals("9 mph", WeatherFormatting.formatWindSpeed(14.0, TemperatureUnitPreference.FAHRENHEIT))
        assertEquals("2.4 mm", WeatherFormatting.formatPrecipitationMm(2.43, Locale.US))

        val now = 1_700_000_000_000L
        assertEquals("Just now", WeatherFormatting.formatWeatherUpdatedAge(now - 20_000L, now))
        assertEquals("Updated 25m ago", WeatherFormatting.formatWeatherUpdatedAge(now - 25 * 60_000L, now))
        assertEquals("Updated 4h ago", WeatherFormatting.formatWeatherUpdatedAge(now - 4 * 3_600_000L, now))
        assertEquals("Updated 2d ago", WeatherFormatting.formatWeatherUpdatedAge(now - 48 * 3_600_000L, now))
    }

    @Test
    fun `72h staleness cutoff marks weather stale only strictly past 72 hours`() {
        val now = 1_700_000_000_000L
        val exact72h = now - 72L * 3_600_000L
        val over72h = now - (72L * 3_600_000L + 1L)

        assertFalse(WeatherFormatting.isTooStale(exact72h, now))
        assertTrue(WeatherFormatting.isTooStale(over72h, now))

        val fresh = TripWeather(
            tripId = "trip-1",
            days = emptyList(),
            fetchedAt = "2026-05-15T10:00:00Z",
            attribution = emptyList(),
            cachedAtEpochMillis = exact72h,
        )
        assertFalse(WeatherFormatting.isWeatherTooStale(fresh, now))
        assertTrue(WeatherFormatting.isWeatherTooStale(fresh.copy(cachedAtEpochMillis = over72h), now))
        assertTrue(WeatherFormatting.isWeatherCachedCueNeeded(fresh.copy(cachedAtEpochMillis = now - 7 * 3_600_000L), now))
        assertFalse(WeatherFormatting.isWeatherCachedCueNeeded(fresh.copy(cachedAtEpochMillis = now - 2 * 3_600_000L), now))
    }

    @Test
    fun `shouldShowWeatherLocation suppresses redundant single-city labels and highlights multi-city differences`() {
        val tokyoDay = sampleForecastDay(locationLabel = "Tokyo")
        val kyotoDay = sampleForecastDay(locationLabel = "Kyoto")
        val fallbackDay = sampleForecastDay(locationLabel = "Trip location")

        assertFalse(WeatherFormatting.shouldShowWeatherLocation(tokyoDay, "Tokyo"))
        assertFalse(WeatherFormatting.shouldShowWeatherLocation(tokyoDay, "Tokyo, Japan"))
        assertTrue(WeatherFormatting.shouldShowWeatherLocation(kyotoDay, "Tokyo"))
        assertTrue(WeatherFormatting.shouldShowWeatherLocation(kyotoDay, "Tokyo, Japan"))
        assertTrue(WeatherFormatting.shouldShowWeatherLocation(kyotoDay, null))
        assertFalse(WeatherFormatting.shouldShowWeatherLocation(fallbackDay, null))
    }

    @Test
    fun `findStopWeatherCue detects overlapping significant rain, snow, and storms and ignores dry or non-overlapping hours`() {
        val hourly = listOf(
            WeatherHourlyPoint("09:00", weatherCode = 1, temperatureC = 17.0, precipitationProbabilityPct = 10, precipitationMm = 0.0),
            WeatherHourlyPoint("10:00", weatherCode = 2, temperatureC = 19.0, precipitationProbabilityPct = 20, precipitationMm = 0.2),
            WeatherHourlyPoint("12:00", weatherCode = 80, temperatureC = 18.0, precipitationProbabilityPct = 25, precipitationMm = 0.2),
            WeatherHourlyPoint("14:00", weatherCode = 63, temperatureC = 16.0, precipitationProbabilityPct = 75, precipitationMm = 2.4),
            WeatherHourlyPoint("16:00", weatherCode = 3, temperatureC = 15.0, precipitationProbabilityPct = 55, precipitationMm = 1.4),
            WeatherHourlyPoint("18:00", weatherCode = 61, temperatureC = 14.0, precipitationProbabilityPct = 35, precipitationMm = 1.6),
            WeatherHourlyPoint("20:00", weatherCode = 95, temperatureC = 13.0, precipitationProbabilityPct = 40, precipitationMm = 0.5),
            WeatherHourlyPoint("22:00", weatherCode = 73, temperatureC = 1.0, precipitationProbabilityPct = 30, precipitationMm = 0.3),
        )
        val forecastDay = sampleForecastDay(hourly = hourly)
        val typicalDay = forecastDay.copy(kind = WeatherKind.TYPICAL, hourly = emptyList())

        // Untimed stop -> null
        val untimed = sampleStop(start = null, end = null)
        assertNull(WeatherFormatting.findStopWeatherCue(untimed, forecastDay))

        // Typical day -> null even with timed stop
        val rainyWindow = sampleStop(
            start = LocalMoment("2026-05-15", "14:00"),
            end = LocalMoment("2026-05-15", "15:00"),
        )
        assertNull(WeatherFormatting.findStopWeatherCue(rainyWindow, typicalDay))

        // Dry morning stop (09:30 - 11:00) -> null
        val dryMorning = sampleStop(
            start = LocalMoment("2026-05-15", "09:30"),
            end = LocalMoment("2026-05-15", "11:00"),
        )
        assertNull(WeatherFormatting.findStopWeatherCue(dryMorning, forecastDay))

        // Light passing shower below precipitation thresholds -> null
        val lightShower = sampleStop(
            start = LocalMoment("2026-05-15", "12:00"),
            end = LocalMoment("2026-05-15", "13:00"),
        )
        assertNull(WeatherFormatting.findStopWeatherCue(lightShower, forecastDay))

        // Borderline 55% / 1.4mm at 16:00 -> null (below 60% and 1.5mm)
        val borderline = sampleStop(
            start = LocalMoment("2026-05-15", "16:00"),
            end = LocalMoment("2026-05-15", "17:00"),
        )
        assertNull(WeatherFormatting.findStopWeatherCue(borderline, forecastDay))

        // Significant prob >= 60% at 14:00 -> Rain cue
        val rainyCue = WeatherFormatting.findStopWeatherCue(rainyWindow, forecastDay)
        assertNotNull(rainyCue)
        assertEquals(WeatherIconKey.RAIN, rainyCue!!.icon)
        assertEquals("Rain · 75%", rainyCue.label)

        // Significant precip mm >= 1.5 with durationMinutes at 18:00 -> Rain cue
        val durationMmStop = sampleStop(
            start = LocalMoment("2026-05-15", "18:15"),
            end = null,
            durationMinutes = 45,
        )
        val mmCue = WeatherFormatting.findStopWeatherCue(durationMmStop, forecastDay)
        assertNotNull(mmCue)
        assertEquals("Rain · 35%", mmCue!!.label)

        // Storm code >= 95 with only start time (no end / duration) -> Thunderstorm cue
        val stormPointStop = sampleStop(
            start = LocalMoment("2026-05-15", "20:30"),
            end = null,
        )
        val stormCue = WeatherFormatting.findStopWeatherCue(stormPointStop, forecastDay)
        assertNotNull(stormCue)
        assertEquals(WeatherIconKey.THUNDERSTORM, stormCue!!.icon)
        assertEquals("Thunderstorm · 40%", stormCue.label)

        // Snow code >= 71 even with low precip -> Snow cue
        val snowStop = sampleStop(
            start = LocalMoment("2026-05-15", "22:00"),
            end = LocalMoment("2026-05-15", "23:00"),
        )
        val snowCue = WeatherFormatting.findStopWeatherCue(snowStop, forecastDay)
        assertNotNull(snowCue)
        assertEquals(WeatherIconKey.SNOW, snowCue!!.icon)
        assertEquals("Snow · 30%", snowCue.label)
    }

    private fun sampleForecastDay(
        date: String = "2026-05-15",
        locationLabel: String = "Porto",
        hourly: List<WeatherHourlyPoint> = emptyList(),
    ) = DayWeather(
        date = date,
        kind = WeatherKind.FORECAST,
        locationLabel = locationLabel,
        latitude = 41.1579,
        longitude = -8.6291,
        timeZone = "Europe/Lisbon",
        weatherCode = 2,
        tempMinC = 12.0,
        tempMaxC = 20.0,
        precipitationProbabilityPct = 20,
        hourly = hourly,
    )

    private fun sampleStop(
        start: LocalMoment?,
        end: LocalMoment?,
        durationMinutes: Int? = null,
    ) = ItineraryStop(
        id = "stop-1",
        tripId = "trip-1",
        dayDate = "2026-05-15",
        position = 0,
        category = StopCategory.ACTIVITY,
        title = "Ribeira Walk",
        start = start,
        end = end,
        durationMinutes = durationMinutes,
        createdAt = "2026-05-01T10:00:00Z",
        updatedAt = "2026-05-01T10:00:00Z",
    )
}
