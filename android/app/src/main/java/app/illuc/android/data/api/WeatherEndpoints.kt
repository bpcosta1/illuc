package app.illuc.android.data.api

import app.illuc.android.data.model.DayWeather
import app.illuc.android.data.model.TripWeather
import app.illuc.android.data.model.WeatherHourlyPoint
import app.illuc.android.data.model.WeatherKind
import kotlinx.serialization.Serializable

@Serializable
data class WeatherHourlyPointDto(
    val time: String,
    val weatherCode: Int,
    val temperatureC: Double,
    val apparentTemperatureC: Double? = null,
    val precipitationProbabilityPct: Int? = null,
    val precipitationMm: Double? = null,
    val windSpeedKmh: Double? = null,
) {
    fun toDomain() = WeatherHourlyPoint(
        time = time,
        weatherCode = weatherCode,
        temperatureC = temperatureC,
        apparentTemperatureC = apparentTemperatureC,
        precipitationProbabilityPct = precipitationProbabilityPct,
        precipitationMm = precipitationMm,
        windSpeedKmh = windSpeedKmh,
    )

    companion object {
        fun fromDomain(point: WeatherHourlyPoint) = WeatherHourlyPointDto(
            time = point.time,
            weatherCode = point.weatherCode,
            temperatureC = point.temperatureC,
            apparentTemperatureC = point.apparentTemperatureC,
            precipitationProbabilityPct = point.precipitationProbabilityPct,
            precipitationMm = point.precipitationMm,
            windSpeedKmh = point.windSpeedKmh,
        )
    }
}

@Serializable
data class DayWeatherDto(
    val date: String,
    val kind: String,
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
    val hourly: List<WeatherHourlyPointDto>? = null,
) {
    fun toDomain() = DayWeather(
        date = date,
        kind = WeatherKind.fromApi(kind),
        locationLabel = locationLabel,
        latitude = latitude,
        longitude = longitude,
        timeZone = timeZone,
        weatherCode = weatherCode,
        tempMinC = tempMinC,
        tempMaxC = tempMaxC,
        precipitationProbabilityPct = precipitationProbabilityPct,
        precipitationMm = precipitationMm,
        windSpeedMaxKmh = windSpeedMaxKmh,
        uvIndexMax = uvIndexMax,
        sunrise = sunrise,
        sunset = sunset,
        sampleYears = sampleYears,
        hourly = hourly.orEmpty().map { it.toDomain() },
    )

    companion object {
        fun fromDomain(day: DayWeather) = DayWeatherDto(
            date = day.date,
            kind = day.kind.apiValue,
            locationLabel = day.locationLabel,
            latitude = day.latitude,
            longitude = day.longitude,
            timeZone = day.timeZone,
            weatherCode = day.weatherCode,
            tempMinC = day.tempMinC,
            tempMaxC = day.tempMaxC,
            precipitationProbabilityPct = day.precipitationProbabilityPct,
            precipitationMm = day.precipitationMm,
            windSpeedMaxKmh = day.windSpeedMaxKmh,
            uvIndexMax = day.uvIndexMax,
            sunrise = day.sunrise,
            sunset = day.sunset,
            sampleYears = day.sampleYears,
            hourly = day.hourly.takeIf { it.isNotEmpty() || day.kind == WeatherKind.FORECAST }
                ?.map(WeatherHourlyPointDto::fromDomain),
        )
    }
}

@Serializable
data class TripWeatherResponseDto(
    val tripId: String,
    val days: List<DayWeatherDto> = emptyList(),
    val fetchedAt: String,
    val attribution: List<String> = emptyList(),
) {
    fun toDomain(cachedAtEpochMillis: Long? = null) = TripWeather(
        tripId = tripId,
        days = days.map { it.toDomain() },
        fetchedAt = fetchedAt,
        attribution = attribution,
        cachedAtEpochMillis = cachedAtEpochMillis,
    )

    companion object {
        fun fromDomain(weather: TripWeather) = TripWeatherResponseDto(
            tripId = weather.tripId,
            days = weather.days.map(DayWeatherDto::fromDomain),
            fetchedAt = weather.fetchedAt,
            attribution = weather.attribution,
        )
    }
}

internal class WeatherEndpoints(
    private val http: ApiHttpTransport,
) {
    suspend fun getTripWeather(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<TripWeather> = http.execute(
        request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "weather"))
            .get()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = http.json.decodeFromString(TripWeatherResponseDto.serializer(), body)
            ApiResult.Success(dto.toDomain(), etag = etag)
        } else {
            http.parseError(code, body)
        }
    }
}
