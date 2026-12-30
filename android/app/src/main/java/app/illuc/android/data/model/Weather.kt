package app.illuc.android.data.model

enum class WeatherKind(val apiValue: String) {
    FORECAST("forecast"),
    TYPICAL("typical");

    companion object {
        fun fromApi(value: String): WeatherKind =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: TYPICAL
    }
}

enum class TemperatureUnitPreference(val storageValue: String, val label: String) {
    AUTO("auto", "Auto"),
    CELSIUS("celsius", "Celsius"),
    FAHRENHEIT("fahrenheit", "Fahrenheit");

    companion object {
        fun fromStorage(value: String?): TemperatureUnitPreference =
            entries.firstOrNull { it.storageValue == value } ?: AUTO
    }
}

data class WeatherHourlyPoint(
    val time: String,
    val weatherCode: Int,
    val temperatureC: Double,
    val apparentTemperatureC: Double? = null,
    val precipitationProbabilityPct: Int? = null,
    val precipitationMm: Double? = null,
    val windSpeedKmh: Double? = null,
)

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
    val hourly: List<WeatherHourlyPoint> = emptyList(),
)

data class TripWeather(
    val tripId: String,
    val days: List<DayWeather>,
    val fetchedAt: String,
    val attribution: List<String>,
    val cachedAtEpochMillis: Long? = null,
)
