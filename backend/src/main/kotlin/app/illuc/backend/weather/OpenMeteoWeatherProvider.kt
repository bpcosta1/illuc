package app.illuc.backend.weather

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.Year
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.round

internal class OpenMeteoWeatherProvider(
    private val forecastBaseUrl: String,
    private val archiveBaseUrl: String,
    override val attribution: List<String>,
    private val http: WeatherProviderHttp,
    private val clock: Clock,
) : WeatherProvider {
    private data class CachedForecast(
        val result: ForecastWeatherResult,
        val expiresAt: Long,
    )

    private data class ArchiveDaySample(
        val date: LocalDate,
        val tempMinC: Double,
        val tempMaxC: Double,
        val precipitationMm: Double?,
        val weatherCode: Int?,
    )

    private data class CachedArchive(
        val timeZone: ZoneId?,
        val startYear: Int,
        val endYear: Int,
        val samplesByDate: Map<LocalDate, ArchiveDaySample>,
        val expiresAt: Long,
    )

    private val forecastCache = LinkedHashMap<String, CachedForecast>(32, 0.75f, true)
    private val archiveCache = LinkedHashMap<String, CachedArchive>(32, 0.75f, true)

    override suspend fun getForecast(coordinates: WeatherCoordinates): ForecastWeatherResult {
        val qLat = quantizeCoordinate(coordinates.latitude)
        val qLon = quantizeCoordinate(coordinates.longitude)
        val cacheKey = "$qLat,$qLon"
        readForecastCache(cacheKey)?.let { return it }

        val response = http.get(
            baseUrl = forecastBaseUrl,
            path = "/v1/forecast",
            params = linkedMapOf(
                "latitude" to qLat,
                "longitude" to qLon,
                "timezone" to "auto",
                "forecast_days" to "16",
                "temperature_unit" to "celsius",
                "wind_speed_unit" to "kmh",
                "precipitation_unit" to "mm",
                "daily" to DAILY_FORECAST_FIELDS,
                "hourly" to HOURLY_FORECAST_FIELDS,
            ),
            timeoutMillis = http.forecastTimeoutMillis,
        )

        val parsed = parseForecastResponse(response)
        writeForecastCache(cacheKey, parsed)
        return parsed
    }

    override suspend fun getTypical(
        coordinates: WeatherCoordinates,
        dates: List<LocalDate>,
    ): TypicalWeatherResult {
        if (dates.isEmpty()) {
            return TypicalWeatherResult(timeZone = null, daysByDate = emptyMap())
        }
        val qLat = quantizeCoordinate(coordinates.latitude)
        val qLon = quantizeCoordinate(coordinates.longitude)
        val utcYear = Instant.now(clock).atZone(ZoneOffset.UTC).toLocalDate().year
        val startYear = utcYear - ARCHIVE_YEARS_LOOKBACK
        val endYear = utcYear - 1
        val cacheKey = "$qLat,$qLon:$startYear-$endYear"

        val archive = readArchiveCache(cacheKey) ?: run {
            val response = http.get(
                baseUrl = archiveBaseUrl,
                path = "/v1/archive",
                params = linkedMapOf(
                    "latitude" to qLat,
                    "longitude" to qLon,
                    "start_date" to "$startYear-01-01",
                    "end_date" to "$endYear-12-31",
                    "daily" to DAILY_ARCHIVE_FIELDS,
                    "timezone" to "auto",
                    "temperature_unit" to "celsius",
                    "precipitation_unit" to "mm",
                ),
                timeoutMillis = http.archiveTimeoutMillis,
            )
            val parsed = parseArchiveResponse(response, startYear, endYear)
            writeArchiveCache(cacheKey, parsed)
            parsed
        }

        val result = linkedMapOf<LocalDate, TypicalDayData>()
        for (targetDate in dates.distinct()) {
            computeTypicalDay(archive, targetDate)?.let { day ->
                result[targetDate] = day
            }
        }
        return TypicalWeatherResult(timeZone = archive.timeZone, daysByDate = result)
    }

    private fun parseForecastResponse(payload: JsonObject): ForecastWeatherResult {
        val timeZone = parseTimeZone(payload.str("timezone"))
        val hourlyByDate = parseHourlyPoints(payload.obj("hourly"))
        val daily = payload.obj("daily") ?: throw weatherUpstreamError()
        val dates = daily.arr("time") ?: throw weatherUpstreamError()
        if (dates.isEmpty()) throw weatherUpstreamError()

        val weatherCodes = daily.arr("weather_code")
        val tempMaxList = daily.arr("temperature_2m_max")
        val tempMinList = daily.arr("temperature_2m_min")
        val precipProbList = daily.arr("precipitation_probability_max")
        val precipMmList = daily.arr("precipitation_sum")
        val windMaxList = daily.arr("wind_speed_10m_max")
        val uvIndexList = daily.arr("uv_index_max")
        val sunriseList = daily.arr("sunrise")
        val sunsetList = daily.arr("sunset")

        val daysByDate = linkedMapOf<LocalDate, ForecastDayData>()
        for (i in 0 until dates.size) {
            val date = dates.strAt(i)?.let(::parseIsoDate) ?: continue
            val weatherCode = weatherCodes?.intAt(i)?.takeIf { it in 0..99 } ?: continue
            val tempMin = tempMinList?.doubleAt(i) ?: continue
            val tempMax = tempMaxList?.doubleAt(i) ?: continue

            daysByDate[date] = ForecastDayData(
                date = date,
                weatherCode = weatherCode,
                tempMinC = tempMin,
                tempMaxC = tempMax,
                precipitationProbabilityPct = precipProbList?.intAt(i)?.coerceIn(0, 100),
                precipitationMm = precipMmList?.doubleAt(i)?.coerceAtLeast(0.0),
                windSpeedMaxKmh = windMaxList?.doubleAt(i)?.coerceAtLeast(0.0),
                uvIndexMax = uvIndexList?.doubleAt(i)?.coerceAtLeast(0.0),
                sunrise = parseLocalTimeFromIso(sunriseList?.strAt(i)),
                sunset = parseLocalTimeFromIso(sunsetList?.strAt(i)),
                hourly = hourlyByDate[date].orEmpty(),
            )
        }
        if (daysByDate.isEmpty()) throw weatherUpstreamError()
        return ForecastWeatherResult(timeZone = timeZone, daysByDate = daysByDate)
    }

    private fun parseHourlyPoints(hourly: JsonObject?): Map<LocalDate, List<WeatherHourlyPoint>> {
        if (hourly == null) return emptyMap()
        val times = hourly.arr("time") ?: return emptyMap()
        val temperatures = hourly.arr("temperature_2m")
        val apparentTemperatures = hourly.arr("apparent_temperature")
        val precipProbs = hourly.arr("precipitation_probability")
        val precipMms = hourly.arr("precipitation")
        val weatherCodes = hourly.arr("weather_code")
        val windSpeeds = hourly.arr("wind_speed_10m")

        val grouped = linkedMapOf<LocalDate, MutableList<WeatherHourlyPoint>>()
        for (i in 0 until times.size) {
            val dateAndTime = parseIsoDateTime(times.strAt(i)) ?: continue
            val weatherCode = weatherCodes?.intAt(i)?.takeIf { it in 0..99 } ?: continue
            val tempC = temperatures?.doubleAt(i) ?: continue

            grouped.getOrPut(dateAndTime.first) { mutableListOf() }.add(
                WeatherHourlyPoint(
                    time = dateAndTime.second,
                    weatherCode = weatherCode,
                    temperatureC = tempC,
                    apparentTemperatureC = apparentTemperatures?.doubleAt(i),
                    precipitationProbabilityPct = precipProbs?.intAt(i)?.coerceIn(0, 100),
                    precipitationMm = precipMms?.doubleAt(i)?.coerceAtLeast(0.0),
                    windSpeedKmh = windSpeeds?.doubleAt(i)?.coerceAtLeast(0.0),
                ),
            )
        }
        return grouped
    }

    private fun parseArchiveResponse(
        payload: JsonObject,
        startYear: Int,
        endYear: Int,
    ): CachedArchive {
        val timeZone = parseTimeZone(payload.str("timezone"))
        val daily = payload.obj("daily") ?: throw weatherUpstreamError()
        val dates = daily.arr("time") ?: throw weatherUpstreamError()
        if (dates.isEmpty()) throw weatherUpstreamError()

        val weatherCodes = daily.arr("weather_code")
        val tempMaxList = daily.arr("temperature_2m_max")
        val tempMinList = daily.arr("temperature_2m_min")
        val precipMmList = daily.arr("precipitation_sum")

        val samples = linkedMapOf<LocalDate, ArchiveDaySample>()
        for (i in 0 until dates.size) {
            val date = dates.strAt(i)?.let(::parseIsoDate) ?: continue
            val tempMin = tempMinList?.doubleAt(i) ?: continue
            val tempMax = tempMaxList?.doubleAt(i) ?: continue
            samples[date] = ArchiveDaySample(
                date = date,
                tempMinC = tempMin,
                tempMaxC = tempMax,
                precipitationMm = precipMmList?.doubleAt(i)?.coerceAtLeast(0.0),
                weatherCode = weatherCodes?.intAt(i)?.takeIf { it in 0..99 },
            )
        }
        if (samples.isEmpty()) throw weatherUpstreamError()
        return CachedArchive(
            timeZone = timeZone,
            startYear = startYear,
            endYear = endYear,
            samplesByDate = samples,
            expiresAt = clock.millis() + ARCHIVE_CACHE_TTL_MILLIS,
        )
    }

    private fun computeTypicalDay(archive: CachedArchive, targetDate: LocalDate): TypicalDayData? {
        val candidateDates = LinkedHashSet<LocalDate>(35)
        for (year in (archive.startYear - 1)..(archive.endYear + 1)) {
            val anchor = anchorDateInYear(year, targetDate.month, targetDate.dayOfMonth)
            for (offset in -ROLLING_WINDOW_DAYS..ROLLING_WINDOW_DAYS) {
                val candidate = anchor.plusDays(offset)
                if (candidate.year in archive.startYear..archive.endYear) {
                    candidateDates.add(candidate)
                }
            }
        }
        val samples = candidateDates.mapNotNull { archive.samplesByDate[it] }
        if (samples.isEmpty()) return null

        val tempMinMean = roundToOneDecimal(samples.map { it.tempMinC }.average())
        val tempMaxMean = roundToOneDecimal(samples.map { it.tempMaxC }.average())
        val precipSamples = samples.mapNotNull { it.precipitationMm }
        val precipPct = if (precipSamples.isNotEmpty()) {
            round(100.0 * precipSamples.count { it >= WET_DAY_MM_THRESHOLD } / precipSamples.size)
                .toInt()
                .coerceIn(0, 100)
        } else {
            null
        }
        val precipMmMean = if (precipSamples.isNotEmpty()) {
            roundToOneDecimal(precipSamples.average()).coerceAtLeast(0.0)
        } else {
            null
        }

        val codes = samples.mapNotNull { it.weatherCode }
        val wetPct = precipPct ?: 0
        val preferredCodes = if (wetPct >= 50) {
            codes.filter { it >= WET_WMO_CODE_THRESHOLD }
        } else {
            codes.filter { it < WET_WMO_CODE_THRESHOLD }
        }
        val representativeCode = modalCode(preferredCodes)
            ?: modalCode(codes)
            ?: DEFAULT_TYPICAL_WMO_CODE

        val sampleYears = samples.map { it.date.year }.distinct().size.coerceIn(1, 30)
        return TypicalDayData(
            date = targetDate,
            weatherCode = representativeCode,
            tempMinC = tempMinMean,
            tempMaxC = tempMaxMean,
            precipitationProbabilityPct = precipPct,
            precipitationMm = precipMmMean,
            sampleYears = sampleYears,
        )
    }

    private fun readForecastCache(key: String): ForecastWeatherResult? = synchronized(forecastCache) {
        val now = clock.millis()
        forecastCache.values.removeIf { it.expiresAt <= now }
        forecastCache[key]?.result
    }

    private fun writeForecastCache(key: String, result: ForecastWeatherResult) = synchronized(forecastCache) {
        forecastCache[key] = CachedForecast(result, clock.millis() + FORECAST_CACHE_TTL_MILLIS)
        if (forecastCache.size > MAX_FORECAST_CACHE_ENTRIES) {
            forecastCache.remove(forecastCache.keys.first())
        }
    }

    private fun readArchiveCache(key: String): CachedArchive? = synchronized(archiveCache) {
        val now = clock.millis()
        archiveCache.values.removeIf { it.expiresAt <= now }
        archiveCache[key]
    }

    private fun writeArchiveCache(key: String, archive: CachedArchive) = synchronized(archiveCache) {
        archiveCache[key] = archive
        if (archiveCache.size > MAX_ARCHIVE_CACHE_ENTRIES) {
            archiveCache.remove(archiveCache.keys.first())
        }
    }

    companion object {
        private const val DAILY_FORECAST_FIELDS =
            "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,wind_speed_10m_max,uv_index_max,sunrise,sunset"
        private const val HOURLY_FORECAST_FIELDS =
            "temperature_2m,apparent_temperature,precipitation_probability,precipitation,weather_code,wind_speed_10m"
        private const val DAILY_ARCHIVE_FIELDS =
            "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum"

        private const val MAX_FORECAST_CACHE_ENTRIES = 256
        private const val FORECAST_CACHE_TTL_MILLIS = 2L * 60L * 60L * 1000L
        private const val MAX_ARCHIVE_CACHE_ENTRIES = 128
        private const val ARCHIVE_CACHE_TTL_MILLIS = 7L * 24L * 60L * 60L * 1000L
        private const val ARCHIVE_YEARS_LOOKBACK = 5
        private const val ROLLING_WINDOW_DAYS = 3L
        private const val WET_DAY_MM_THRESHOLD = 1.0
        private const val WET_WMO_CODE_THRESHOLD = 51
        private const val DEFAULT_TYPICAL_WMO_CODE = 3

        private val AVAILABLE_ZONE_IDS = ZoneId.getAvailableZoneIds()
        private val ISO_LOCAL_DATE_TIME_REGEX =
            Regex("""^(\d{4}-\d{2}-\d{2})T(([01][0-9]|2[0-3]):[0-5][0-9])(?::[0-5][0-9](?:\.\d+)?)?(?:Z|[+-]\d{2}:?\d{2})?$""")

        internal fun quantizeCoordinate(value: Double): String {
            val rounded = round(value * 20.0) / 20.0
            val normalized = if (rounded == 0.0) 0.0 else rounded
            return String.format(Locale.US, "%.2f", normalized)
        }

        private fun roundToOneDecimal(value: Double): Double {
            val rounded = round(value * 10.0) / 10.0
            return if (rounded == 0.0) 0.0 else rounded
        }

        private fun anchorDateInYear(year: Int, month: Month, dayOfMonth: Int): LocalDate {
            val safeDay = if (month == Month.FEBRUARY && dayOfMonth == 29 && !Year.isLeap(year.toLong())) {
                28
            } else {
                dayOfMonth
            }
            return LocalDate.of(year, month, safeDay)
        }

        private fun modalCode(codes: List<Int>): Int? {
            if (codes.isEmpty()) return null
            return codes.groupingBy { it }
                .eachCount()
                .entries
                .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
                .first()
                .key
        }

        private fun parseTimeZone(raw: String?): ZoneId? {
            val trimmed = raw?.trim()?.takeIf { it.length in 1..100 } ?: return null
            if (trimmed !in AVAILABLE_ZONE_IDS) return null
            return runCatching { ZoneId.of(trimmed) }.getOrNull()
        }

        private fun parseIsoDate(raw: String): LocalDate? = runCatching { LocalDate.parse(raw.trim()) }.getOrNull()

        private fun parseLocalTimeFromIso(raw: String?): String? = parseIsoDateTime(raw)?.second

        private fun parseIsoDateTime(raw: String?): Pair<LocalDate, String>? {
            val match = ISO_LOCAL_DATE_TIME_REGEX.matchEntire(raw?.trim().orEmpty()) ?: return null
            val date = parseIsoDate(match.groupValues[1]) ?: return null
            val time = match.groupValues[2]
            return date to time
        }
    }
}

private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.arr(key: String) = this[key] as? JsonArray
private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonArray.strAt(index: Int) = (getOrNull(index) as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonArray.doubleAt(index: Int) = (getOrNull(index) as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }

private fun JsonArray.intAt(index: Int): Int? {
    val primitive = getOrNull(index) as? JsonPrimitive ?: return null
    primitive.intOrNull?.let { return it }
    return primitive.doubleOrNull?.takeIf { it.isFinite() }?.let { round(it).toInt() }
}
