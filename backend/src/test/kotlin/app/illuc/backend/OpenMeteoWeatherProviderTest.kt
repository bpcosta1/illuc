package app.illuc.backend

import app.illuc.backend.http.WeatherException
import app.illuc.backend.maps.MapProviderHttp
import app.illuc.backend.weather.OpenMeteoWeatherProvider
import app.illuc.backend.weather.WeatherCoordinates
import app.illuc.backend.weather.WeatherProviderHttp
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertFailsWith

class OpenMeteoWeatherProviderTest {
    @Test
    fun `parses daily and hourly forecast, quantizes coordinates, and caches for 2 hours`() = runBlocking {
        val clock = MapTestClock() // 2026-01-01T00:00:00Z
        var seenUserAgent: String? = null
        MapProviderFixture { exchange, query ->
            seenUserAgent = exchange.requestHeaders.getFirst("User-Agent")
            when (exchange.requestURI.path) {
                "/v1/forecast" -> {
                    assertEquals("38.70", query["latitude"])
                    assertEquals("-9.15", query["longitude"])
                    assertEquals("auto", query["timezone"])
                    assertEquals("16", query["forecast_days"])
                    assertEquals("celsius", query["temperature_unit"])
                    assertEquals("kmh", query["wind_speed_unit"])
                    assertEquals("mm", query["precipitation_unit"])
                    exchange.reply(
                        200,
                        """
                        {
                          "latitude": 38.7,
                          "longitude": -9.15,
                          "timezone": "Europe/Lisbon",
                          "daily": {
                            "time": ["2026-01-01", "2026-01-02"],
                            "weather_code": [2, 61],
                            "temperature_2m_max": [16.5, 14.0],
                            "temperature_2m_min": [9.2, 8.8],
                            "precipitation_probability_max": [15, 85],
                            "precipitation_sum": [0.0, 5.4],
                            "wind_speed_10m_max": [18.2, 27.9],
                            "uv_index_max": [2.7, 1.4],
                            "sunrise": ["2026-01-01T07:54", "2026-01-02T07:54:00"],
                            "sunset": ["2026-01-01T17:25", null]
                          },
                          "hourly": {
                            "time": ["2026-01-01T09:00", "2026-01-01T15:00", "2026-01-02T12:00"],
                            "temperature_2m": [11.0, 16.2, 13.5],
                            "apparent_temperature": [9.8, 15.1, 11.4],
                            "precipitation_probability": [10, 15, 80],
                            "precipitation": [0.0, 0.0, 1.2],
                            "weather_code": [2, 1, 61],
                            "wind_speed_10m": [12.0, 16.4, 24.0]
                          }
                        }
                        """.trimIndent(),
                    )
                }

                else -> exchange.reply(404)
            }
        }.use { fixture ->
            WeatherProviderHttp(clock).use { http ->
                val provider = OpenMeteoWeatherProvider(
                    forecastBaseUrl = fixture.url,
                    archiveBaseUrl = fixture.url,
                    attribution = listOf("Weather data by Open-Meteo.com (CC BY 4.0)"),
                    http = http,
                    clock = clock,
                )

                val first = provider.getForecast(WeatherCoordinates(38.7223, -9.1393))
                assertEquals(MapProviderHttp.USER_AGENT, seenUserAgent)
                assertEquals(ZoneId.of("Europe/Lisbon"), first.timeZone)
                assertEquals(2, first.daysByDate.size)

                val day1 = first.daysByDate.getValue(LocalDate.of(2026, 1, 1))
                assertEquals(2, day1.weatherCode)
                assertEquals(9.2, day1.tempMinC)
                assertEquals(16.5, day1.tempMaxC)
                assertEquals(15, day1.precipitationProbabilityPct)
                assertEquals(0.0, day1.precipitationMm)
                assertEquals(18.2, day1.windSpeedMaxKmh)
                assertEquals(2.7, day1.uvIndexMax)
                assertEquals("07:54", day1.sunrise)
                assertEquals("17:25", day1.sunset)
                assertEquals(2, day1.hourly.size)
                assertEquals("09:00", day1.hourly[0].time)
                assertEquals(9.8, day1.hourly[0].apparentTemperatureC)

                val day2 = first.daysByDate.getValue(LocalDate.of(2026, 1, 2))
                assertEquals("07:54", day2.sunrise)
                assertNull(day2.sunset)
                assertEquals(1, day2.hourly.size)

                // Different coordinates quantizing to same 0.05-deg bucket hit the 2h cache.
                val cached = provider.getForecast(WeatherCoordinates(38.7110, -9.1310))
                assertEquals(first, cached)
                assertEquals(1, fixture.requests.size)

                // Advance 1h59m -> still cached; advance past 2h -> new request.
                clock.advance(7_140_000L)
                provider.getForecast(WeatherCoordinates(38.7110, -9.1310))
                assertEquals(1, fixture.requests.size)

                clock.advance(120_000L)
                provider.getForecast(WeatherCoordinates(38.7110, -9.1310))
                assertEquals(2, fixture.requests.size)
            }
        }
    }

    @Test
    fun `quantizeCoordinate avoids negative zero`() {
        assertEquals("0.00", OpenMeteoWeatherProvider.quantizeCoordinate(-0.01))
        assertEquals("0.00", OpenMeteoWeatherProvider.quantizeCoordinate(0.01))
        assertEquals("38.70", OpenMeteoWeatherProvider.quantizeCoordinate(38.7223))
        assertEquals("-9.15", OpenMeteoWeatherProvider.quantizeCoordinate(-9.1393))
    }

    @Test
    fun `computes 5-year rolling typical averages including Dec-Jan wrap and Feb 29 handling and caches 7 days`() = runBlocking {
        val clock = MapTestClock() // 2026-01-01 -> archive years 2021..2025
        val archivePayload = buildArchivePayload(2021..2025)

        MapProviderFixture { exchange, query ->
            when (exchange.requestURI.path) {
                "/v1/archive" -> {
                    assertEquals("2021-01-01", query["start_date"])
                    assertEquals("2025-12-31", query["end_date"])
                    assertEquals("weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum", query["daily"])
                    exchange.reply(200, archivePayload)
                }

                else -> exchange.reply(404)
            }
        }.use { fixture ->
            WeatherProviderHttp(clock).use { http ->
                val provider = OpenMeteoWeatherProvider(
                    forecastBaseUrl = fixture.url,
                    archiveBaseUrl = fixture.url,
                    attribution = listOf("Weather data by Open-Meteo.com (CC BY 4.0)"),
                    http = http,
                    clock = clock,
                )

                val jan1 = LocalDate.of(2027, 1, 1)
                val jul15 = LocalDate.of(2027, 7, 15)
                val feb29 = LocalDate.of(2028, 2, 29)
                val result = provider.getTypical(
                    WeatherCoordinates(38.722, -9.139),
                    listOf(jan1, jul15, feb29),
                )
                assertEquals(ZoneId.of("Europe/Lisbon"), result.timeZone)

                // Jan 1 (wet Dec/Jan window: 21 of 35 days >= 1.0 mm = 60%, wet WMO code 63 dominates).
                val janTypical = result.daysByDate.getValue(jan1)
                assertEquals(5, janTypical.sampleYears)
                assertEquals(60, janTypical.precipitationProbabilityPct)
                assertEquals(63, janTypical.weatherCode)
                assertEquals(8.0, janTypical.tempMinC)
                assertEquals(14.0, janTypical.tempMaxC)
                assertEquals(3.0, janTypical.precipitationMm)

                // Jul 15 (dry summer window: 0% rain, dry WMO code 1).
                val julTypical = result.daysByDate.getValue(jul15)
                assertEquals(5, julTypical.sampleYears)
                assertEquals(0, julTypical.precipitationProbabilityPct)
                assertEquals(1, julTypical.weatherCode)
                assertEquals(18.0, julTypical.tempMinC)
                assertEquals(28.0, julTypical.tempMaxC)
                assertEquals(0.0, julTypical.precipitationMm)

                // Feb 29 (maps to Feb 28 in non-leap years; all 5 years contribute).
                val febTypical = result.daysByDate.getValue(feb29)
                assertEquals(5, febTypical.sampleYears)

                // Subsequent call within 7 days hits cache.
                clock.advance(6L * 24L * 60L * 60L * 1000L)
                provider.getTypical(WeatherCoordinates(38.711, -9.131), listOf(jan1))
                assertEquals(1, fixture.requests.size)

                // After 7 days -> cache expires and refreshes.
                clock.advance(2L * 24L * 60L * 60L * 1000L)
                provider.getTypical(WeatherCoordinates(38.711, -9.131), listOf(jan1))
                assertEquals(2, fixture.requests.size)
            }
        }
    }

    @Test
    fun `handles 429 Retry-After cooldown, 502 upstream errors, 504 timeouts, and token bucket safely`() = runBlocking {
        val clock = MapTestClock()
        MapProviderFixture { exchange, query ->
            when (query["latitude"]) {
                "10.00" -> {
                    exchange.responseHeaders.add("Retry-After", "4")
                    exchange.reply(429, "private rate limit secret")
                }

                "20.00" -> exchange.reply(502, "private internal upstream body")

                "25.00" -> exchange.reply(200, "not-json")

                "30.00" -> {
                    exchange.sendResponseHeaders(200, 0)
                    exchange.responseBody.write('{'.code)
                    exchange.responseBody.flush()
                    Thread.sleep(600)
                }

                else -> exchange.reply(
                    200,
                    """{"timezone":"UTC","daily":{"time":["2026-01-01"],"weather_code":[1],"temperature_2m_max":[20.0],"temperature_2m_min":[10.0]}}""",
                )
            }
        }.use { fixture ->
            WeatherProviderHttp(
                clock = clock,
                forecastTimeoutMillis = 250,
                archiveTimeoutMillis = 250,
                bucketCapacity = 2,
                bucketRefillMillis = 1_000,
            ).use { http ->
                val provider = OpenMeteoWeatherProvider(
                    forecastBaseUrl = fixture.url,
                    archiveBaseUrl = fixture.url,
                    attribution = listOf("Weather data by Open-Meteo.com (CC BY 4.0)"),
                    http = http,
                    clock = clock,
                )

                val err502 = assertFailsWith<WeatherException> {
                    provider.getForecast(WeatherCoordinates(20.0, 0.0))
                }
                assertEquals(HttpStatusCode.BadGateway, err502.status)
                assertEquals("weather_upstream_error", err502.code)
                assertFalse(err502.message.contains("private internal upstream body"))
                assertFalse(err502.message.contains(fixture.url))

                val errJson = assertFailsWith<WeatherException> {
                    provider.getForecast(WeatherCoordinates(25.0, 0.0))
                }
                assertEquals(HttpStatusCode.BadGateway, errJson.status)

                clock.advance(5_000L)
                val errTimeout = assertFailsWith<WeatherException> {
                    provider.getForecast(WeatherCoordinates(30.0, 0.0))
                }
                assertEquals(HttpStatusCode.GatewayTimeout, errTimeout.status)
                assertEquals("weather_timeout", errTimeout.code)
                // Let the single-threaded fixture HttpServer finish sleeping before the next request.
                Thread.sleep(450L)

                clock.advance(5_000L)
                val err429 = assertFailsWith<WeatherException> {
                    provider.getForecast(WeatherCoordinates(10.0, 0.0))
                }
                assertEquals(HttpStatusCode.TooManyRequests, err429.status)
                assertEquals("weather_rate_limited", err429.code)
                assertEquals(4, err429.retryAfter)

                val countDuringCooldown = fixture.requests.size
                val cooldownErr = assertFailsWith<WeatherException> {
                    provider.getForecast(WeatherCoordinates(40.0, 0.0))
                }
                assertEquals(HttpStatusCode.TooManyRequests, cooldownErr.status)
                assertEquals(countDuringCooldown, fixture.requests.size)

                // After cooldown, token bucket (capacity 2) allows 2 calls then rate-limits 3rd.
                clock.advance(5_000L)
                provider.getForecast(WeatherCoordinates(41.0, 0.0))
                provider.getForecast(WeatherCoordinates(42.0, 0.0))
                val bucketErr = assertFailsWith<WeatherException> {
                    provider.getForecast(WeatherCoordinates(43.0, 0.0))
                }
                assertEquals(HttpStatusCode.TooManyRequests, bucketErr.status)
            }
        }
    }

    private fun buildArchivePayload(years: IntRange): String {
        val dates = mutableListOf<String>()
        val codes = mutableListOf<Int>()
        val tMax = mutableListOf<Double>()
        val tMin = mutableListOf<Double>()
        val precip = mutableListOf<Double>()

        var d = LocalDate.of(years.first, 1, 1)
        val end = LocalDate.of(years.last, 12, 31)
        var winterIndex = 0
        while (!d.isAfter(end)) {
            dates.add("\"$d\"")
            val isDecJanWindow = (d.monthValue == 12 && d.dayOfMonth >= 29) || (d.monthValue == 1 && d.dayOfMonth <= 4)
            if (isDecJanWindow) {
                // 3 of every 5 days wet (60%), precip = 5.0 -> overall mean 3.0; dry days code 3, wet days code 63.
                val wet = (winterIndex % 5) < 3
                codes.add(if (wet) 63 else 3)
                tMin.add(8.0)
                tMax.add(14.0)
                precip.add(if (wet) 5.0 else 0.0)
                winterIndex += 1
            } else {
                codes.add(1)
                tMin.add(18.0)
                tMax.add(28.0)
                precip.add(0.0)
            }
            d = d.plusDays(1)
        }
        return """
            {
              "timezone": "Europe/Lisbon",
              "daily": {
                "time": [${dates.joinToString(",")}],
                "weather_code": [${codes.joinToString(",")}],
                "temperature_2m_max": [${tMax.joinToString(",")}],
                "temperature_2m_min": [${tMin.joinToString(",")}],
                "precipitation_sum": [${precip.joinToString(",")}]
              }
            }
        """.trimIndent()
    }
}
