package app.illuc.backend.weather

import app.illuc.backend.http.WeatherException
import io.ktor.http.HttpStatusCode
import java.time.LocalDate
import java.time.ZoneId

internal data class WeatherCoordinates(
    val latitude: Double,
    val longitude: Double,
)

internal data class ForecastDayData(
    val date: LocalDate,
    val weatherCode: Int,
    val tempMinC: Double,
    val tempMaxC: Double,
    val precipitationProbabilityPct: Int? = null,
    val precipitationMm: Double? = null,
    val windSpeedMaxKmh: Double? = null,
    val uvIndexMax: Double? = null,
    val sunrise: String? = null,
    val sunset: String? = null,
    val hourly: List<WeatherHourlyPoint> = emptyList(),
)

internal data class ForecastWeatherResult(
    val timeZone: ZoneId?,
    val daysByDate: Map<LocalDate, ForecastDayData>,
)

internal data class TypicalDayData(
    val date: LocalDate,
    val weatherCode: Int,
    val tempMinC: Double,
    val tempMaxC: Double,
    val precipitationProbabilityPct: Int? = null,
    val precipitationMm: Double? = null,
    val sampleYears: Int,
)

internal data class TypicalWeatherResult(
    val timeZone: ZoneId?,
    val daysByDate: Map<LocalDate, TypicalDayData>,
)

internal interface WeatherProvider {
    val attribution: List<String>

    suspend fun getForecast(coordinates: WeatherCoordinates): ForecastWeatherResult

    suspend fun getTypical(
        coordinates: WeatherCoordinates,
        dates: List<LocalDate>,
    ): TypicalWeatherResult
}

internal fun weatherUpstreamError() = WeatherException(
    HttpStatusCode.BadGateway,
    "weather_upstream_error",
    "The weather provider did not return a usable response.",
)

internal fun weatherUnavailable() = WeatherException(
    HttpStatusCode.ServiceUnavailable,
    "weather_unavailable",
    "Weather forecasts are unavailable.",
)

internal fun weatherRateLimited(seconds: Int) = WeatherException(
    HttpStatusCode.TooManyRequests,
    "weather_rate_limited",
    "The weather request budget is temporarily exhausted.",
    seconds,
)

internal fun weatherUpstreamTimeout() = WeatherException(
    HttpStatusCode.GatewayTimeout,
    "weather_timeout",
    "The weather provider timed out.",
)
