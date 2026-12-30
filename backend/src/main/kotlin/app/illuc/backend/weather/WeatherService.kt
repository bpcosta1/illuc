package app.illuc.backend.weather

import app.illuc.backend.http.WeatherException
import app.illuc.backend.trips.TripService
import app.illuc.backend.trips.TripSnapshot
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

internal class WeatherService(
    configuration: WeatherConfig,
    private val trips: TripService,
    private val clock: Clock = Clock.systemUTC(),
    private val http: WeatherProviderHttp = WeatherProviderHttp(clock),
) : AutoCloseable {
    private val provider: WeatherProvider? = configuration.provider?.let { cfg ->
        when (cfg) {
            is WeatherProviderConfig.OpenMeteo -> OpenMeteoWeatherProvider(
                forecastBaseUrl = cfg.forecastBaseUrl,
                archiveBaseUrl = cfg.archiveBaseUrl,
                attribution = listOf(OPEN_METEO_ATTRIBUTION),
                http = http,
                clock = clock,
            )

            is WeatherProviderConfig.Local -> OpenMeteoWeatherProvider(
                forecastBaseUrl = cfg.baseUrl,
                archiveBaseUrl = cfg.baseUrl,
                attribution = listOf(LOCAL_WEATHER_ATTRIBUTION),
                http = http,
                clock = clock,
            )
        }
    }

    private data class SessionBudget(val bucket: WeatherTokenBucket, var lastUse: Long)
    private val sessions = LinkedHashMap<UUID, SessionBudget>(16, 0.75f, true)

    private data class ClusterFetchOutcome(
        val days: List<DayWeather>,
        val hadLiveCandidate: Boolean,
        val liveForecastFailure: WeatherException? = null,
    )

    @Synchronized
    fun checkBudget(sessionId: UUID) {
        val now = clock.millis()
        sessions.values.removeIf { now - it.lastUse >= SESSION_BUDGET_IDLE_MILLIS }
        val session = sessions.getOrPut(sessionId) {
            SessionBudget(WeatherTokenBucket(SESSION_BUCKET_CAPACITY, SESSION_BUCKET_REFILL_MILLIS, clock), now)
        }
        if (sessions.size > MAX_SESSION_BUCKETS) {
            sessions.remove(sessions.keys.first())
        }
        session.lastUse = now
        session.bucket.take()
    }

    suspend fun getTripWeather(
        tripId: UUID,
        userId: UUID,
        sessionId: UUID,
    ): TripWeatherResponse {
        val snapshot = trips.getTripSnapshot(tripId, userId)
        val activeProvider = provider ?: throw weatherUnavailable()

        val now = Instant.now(clock)
        val utcToday = now.atZone(ZoneOffset.UTC).toLocalDate()
        val preMinDate = utcToday.minusDays(1)
        val preMaxDate = utcToday.plusDays(MAX_TYPICAL_HORIZON_DAYS + 1)

        val clusters = TripWeatherLocationResolver.resolveClusters(
            snapshot = snapshot,
            minDate = preMinDate,
            maxDate = preMaxDate,
        )
        if (clusters.isEmpty()) {
            return TripWeatherResponse(
                tripId = tripId.toString(),
                days = emptyList(),
                fetchedAt = now.toString(),
                attribution = emptyList(),
            )
        }

        checkBudget(sessionId)

        val tripHomeZone = parseTripHomeZone(snapshot)
        val outcomes = coroutineScope {
            clusters.map { cluster ->
                async {
                    fetchClusterWeather(
                        cluster = cluster,
                        provider = activeProvider,
                        now = now,
                        utcToday = utcToday,
                        tripHomeZone = tripHomeZone,
                    )
                }
            }.awaitAll()
        }

        val allDays = outcomes
            .flatMap { it.days }
            .sortedBy { it.date }

        val liveClusters = outcomes.filter { it.hadLiveCandidate }
        if (allDays.isEmpty() && liveClusters.isNotEmpty() && liveClusters.all { it.liveForecastFailure != null }) {
            val failures = liveClusters.mapNotNull { it.liveForecastFailure }
            val prioritized = failures.firstOrNull { it.status == HttpStatusCode.TooManyRequests }
                ?: failures.firstOrNull { it.status == HttpStatusCode.GatewayTimeout }
                ?: failures.first()
            throw prioritized
        }

        return TripWeatherResponse(
            tripId = tripId.toString(),
            days = allDays,
            fetchedAt = now.toString(),
            attribution = if (allDays.isEmpty()) emptyList() else activeProvider.attribution,
        )
    }

    private suspend fun fetchClusterWeather(
        cluster: WeatherLocationCluster,
        provider: WeatherProvider,
        now: Instant,
        utcToday: LocalDate,
        tripHomeZone: ZoneId?,
    ): ClusterFetchOutcome {
        val candidateLiveCutoff = utcToday.plusDays(FORECAST_WINDOW_DAYS + 1)
        val hasLiveCandidate = cluster.days.any { !it.date.isAfter(candidateLiveCutoff) }

        var forecastResult: ForecastWeatherResult? = null
        var liveFailure: WeatherException? = null

        if (hasLiveCandidate) {
            try {
                forecastResult = provider.getForecast(cluster.center)
            } catch (ex: WeatherException) {
                liveFailure = ex
            }
        }

        val resolvedZone = forecastResult?.timeZone ?: tripHomeZone ?: ZoneOffset.UTC
        val localTodayFromForecast = now.atZone(resolvedZone).toLocalDate()
        val forecastEnd = localTodayFromForecast.plusDays(FORECAST_WINDOW_DAYS)
        val typicalStart = localTodayFromForecast.plusDays(FORECAST_WINDOW_DAYS + 1)
        val typicalEnd = localTodayFromForecast.plusDays(MAX_TYPICAL_HORIZON_DAYS)

        val dayWeatherList = mutableListOf<DayWeather>()

        if (forecastResult != null) {
            for (dayLoc in cluster.days) {
                if (dayLoc.date.isBefore(localTodayFromForecast) || dayLoc.date.isAfter(forecastEnd)) continue
                val data = forecastResult.daysByDate[dayLoc.date] ?: continue
                dayWeatherList.add(
                    DayWeather(
                        date = dayLoc.date.toString(),
                        kind = WeatherKind.FORECAST,
                        locationLabel = dayLoc.locationLabel,
                        latitude = dayLoc.latitude,
                        longitude = dayLoc.longitude,
                        timeZone = forecastResult.timeZone?.id,
                        weatherCode = data.weatherCode,
                        tempMinC = data.tempMinC,
                        tempMaxC = data.tempMaxC,
                        precipitationProbabilityPct = data.precipitationProbabilityPct,
                        precipitationMm = data.precipitationMm,
                        windSpeedMaxKmh = data.windSpeedMaxKmh,
                        uvIndexMax = data.uvIndexMax,
                        sunrise = data.sunrise,
                        sunset = data.sunset,
                        hourly = data.hourly,
                    ),
                )
            }
        }

        val typicalDayLocations = if (forecastResult != null) {
            cluster.days.filter { !it.date.isBefore(typicalStart) && !it.date.isAfter(typicalEnd) }
        } else {
            // Either no live candidates existed or live forecast failed: keep dates strictly beyond candidateLiveCutoff
            // (or in the approximate typical window) so we can still attempt seasonal averages cleanly.
            val approxTypicalStart = now.atZone(tripHomeZone ?: ZoneOffset.UTC).toLocalDate()
                .plusDays(FORECAST_WINDOW_DAYS + 1)
            val effectiveStart = if (hasLiveCandidate) {
                maxOf(approxTypicalStart, candidateLiveCutoff.plusDays(1))
            } else {
                approxTypicalStart
            }
            cluster.days.filter { !it.date.isBefore(effectiveStart) }
        }

        if (typicalDayLocations.isNotEmpty()) {
            val typicalResult = try {
                provider.getTypical(cluster.center, typicalDayLocations.map { it.date })
            } catch (_: WeatherException) {
                // Gracefully degrade when historical archive fails so forecast days (or empty list) remain usable.
                null
            }
            if (typicalResult != null) {
                val archiveZone = typicalResult.timeZone ?: resolvedZone
                val localTodayArchive = now.atZone(archiveZone).toLocalDate()
                val archiveTypicalStart = localTodayArchive.plusDays(FORECAST_WINDOW_DAYS + 1)
                val archiveTypicalEnd = localTodayArchive.plusDays(MAX_TYPICAL_HORIZON_DAYS)
                val timeZoneId = (typicalResult.timeZone ?: forecastResult?.timeZone)?.id

                for (dayLoc in typicalDayLocations) {
                    if (dayLoc.date.isBefore(archiveTypicalStart) || dayLoc.date.isAfter(archiveTypicalEnd)) continue
                    val data = typicalResult.daysByDate[dayLoc.date] ?: continue
                    dayWeatherList.add(
                        DayWeather(
                            date = dayLoc.date.toString(),
                            kind = WeatherKind.TYPICAL,
                            locationLabel = dayLoc.locationLabel,
                            latitude = dayLoc.latitude,
                            longitude = dayLoc.longitude,
                            timeZone = timeZoneId,
                            weatherCode = data.weatherCode,
                            tempMinC = data.tempMinC,
                            tempMaxC = data.tempMaxC,
                            precipitationProbabilityPct = data.precipitationProbabilityPct,
                            precipitationMm = data.precipitationMm,
                            sampleYears = data.sampleYears,
                            hourly = null,
                        ),
                    )
                }
            }
        }

        return ClusterFetchOutcome(
            days = dayWeatherList,
            hadLiveCandidate = hasLiveCandidate,
            liveForecastFailure = liveFailure,
        )
    }

    private fun parseTripHomeZone(snapshot: TripSnapshot): ZoneId? = snapshot.trip.homeTimeZone?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
        runCatching { ZoneId.of(raw) }.getOrNull()
    }

    override fun close() = http.close()

    companion object {
        internal const val OPEN_METEO_ATTRIBUTION = "Weather data by Open-Meteo.com (CC BY 4.0)"
        internal const val LOCAL_WEATHER_ATTRIBUTION = "Local weather provider"
        private const val FORECAST_WINDOW_DAYS = 15L
        private const val MAX_TYPICAL_HORIZON_DAYS = 730L
        private const val SESSION_BUDGET_IDLE_MILLIS = 120_000L
        private const val SESSION_BUCKET_CAPACITY = 24
        private const val SESSION_BUCKET_REFILL_MILLIS = 250L
        private const val MAX_SESSION_BUCKETS = 256
    }
}
