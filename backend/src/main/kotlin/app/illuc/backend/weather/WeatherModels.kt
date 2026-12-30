package app.illuc.backend.weather

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class WeatherKind {
    @SerialName("forecast")
    FORECAST,

    @SerialName("typical")
    TYPICAL,
}

@Serializable
data class WeatherHourlyPoint(
    val time: String,
    val weatherCode: Int,
    val temperatureC: Double,
    val apparentTemperatureC: Double? = null,
    val precipitationProbabilityPct: Int? = null,
    val precipitationMm: Double? = null,
    val windSpeedKmh: Double? = null,
)

@Serializable
data class DayWeather(
    val date: String,
    val kind: WeatherKind,
    val locationLabel: String,
    val latitude: Double,
    val longitude: Double,
    val timeZone: String? = null,
    val weatherCode: Int,
    val tempMinC: Double,
    val tempMaxC: Double,
    val precipitationProbabilityPct: Int? = null,
    val precipitationMm: Double? = null,
    val windSpeedMaxKmh: Double? = null,
    val uvIndexMax: Double? = null,
    val sunrise: String? = null,
    val sunset: String? = null,
    val sampleYears: Int? = null,
    val hourly: List<WeatherHourlyPoint>? = null,
)

@Serializable
data class TripWeatherResponse(
    val tripId: String,
    val days: List<DayWeather>,
    val fetchedAt: String,
    val attribution: List<String>,
)
