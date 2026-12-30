package app.illuc.backend

import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.itinerary.Location
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.MapsConfig
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.weather.TripWeatherResponse
import app.illuc.backend.weather.WeatherConfig
import app.illuc.backend.weather.WeatherKind
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID

class WeatherApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `enforces auth, membership, mixed forecast and typical responses, and empty-date shortcut`() {
        val clock = MapTestClock() // 2026-01-01T00:00:00Z
        val today = LocalDate.of(2026, 1, 1)
        val yesterday = today.minusDays(1) // 2025-12-31 -> filtered out once localToday=2026-01-01 is resolved
        val forecastDay = today.plusDays(2) // 2026-01-03 -> forecast
        val typicalDay = today.plusDays(25) // 2026-01-26 -> typical

        val forecastDates = (0L..15L).map { today.plusDays(it).toString() }
        val forecastPayload = """
            {
              "timezone": "Europe/Lisbon",
              "daily": {
                "time": [${forecastDates.joinToString(",") { "\"$it\"" }}],
                "weather_code": [${forecastDates.joinToString(",") { "2" }}],
                "temperature_2m_max": [${forecastDates.joinToString(",") { "16.5" }}],
                "temperature_2m_min": [${forecastDates.joinToString(",") { "9.5" }}],
                "precipitation_probability_max": [${forecastDates.joinToString(",") { "20" }}],
                "precipitation_sum": [${forecastDates.joinToString(",") { "0.2" }}],
                "wind_speed_10m_max": [${forecastDates.joinToString(",") { "15.0" }}],
                "uv_index_max": [${forecastDates.joinToString(",") { "3.1" }}],
                "sunrise": [${forecastDates.joinToString(",") { "\"${it}T07:54\"" }}],
                "sunset": [${forecastDates.joinToString(",") { "\"${it}T17:25\"" }}]
              },
              "hourly": {
                "time": ["${forecastDay}T09:00", "${forecastDay}T15:00"],
                "temperature_2m": [11.5, 16.0],
                "apparent_temperature": [10.0, 15.2],
                "precipitation_probability": [10, 20],
                "precipitation": [0.0, 0.2],
                "weather_code": [2, 1],
                "wind_speed_10m": [12.0, 14.0]
              }
            }
        """.trimIndent()

        val archivePayload = buildSimpleArchivePayload(2021..2025)

        MapProviderFixture { exchange, _ ->
            when (exchange.requestURI.path) {
                "/v1/forecast" -> exchange.reply(200, forecastPayload)
                "/v1/archive" -> exchange.reply(200, archivePayload)
                else -> exchange.reply(404)
            }
        }.use { fixture ->
            val weatherConfig = WeatherConfig.fromEnv(
                env = emptyMap(),
                openMeteoForecastBaseUrl = fixture.url,
                openMeteoArchiveBaseUrl = fixture.url,
            )
            val appConfig = config.copy(weather = weatherConfig)

            withIllucApp(appConfig, clock = clock) { client ->
                val unauth = client.get("/api/v1/trips/${UUID.randomUUID()}/weather")
                assertEquals(HttpStatusCode.Unauthorized, unauth.status)

                val ownerLogin = login(client)
                val ownerBearer = "Bearer ${ownerLogin.token}"
                val guestUser = createUser(client, ownerLogin.token, "weatherguest")
                assertEquals("weatherguest", guestUser.username)
                val guestBearer = "Bearer ${login(client, username = "weatherguest", password = "user-pass-1234").token}"

                // capabilities.weather is true
                val mapsConfig = client.get("/api/v1/maps/config") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<MapsConfig>()
                assertTrue(mapsConfig.capabilities.weather)

                // Invalid UUID -> 400
                val badUuid = client.get("/api/v1/trips/not-a-uuid/weather") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }
                assertEquals(HttpStatusCode.BadRequest, badUuid.status)
                assertEquals("invalid_parameter", badUuid.body<ApiErrorResponse>().code)

                // Create trip spanning yesterday (past), forecastDay, and typicalDay
                val mixedTrip = client.post("/api/v1/trips") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateTripRequest(
                            title = "Lisbon Winter",
                            startDate = yesterday.toString(),
                            endDate = typicalDay.toString(),
                            homeTimeZone = "Europe/Lisbon",
                            destination = Location("Lisbon", "Lisbon, Portugal", 38.7223, -9.1393),
                        ),
                    )
                }.body<TripSnapshot>()
                val tripId = mixedTrip.trip.id

                // Non-member -> 404
                val nonMemberResp = client.get("/api/v1/trips/$tripId/weather") {
                    header(HttpHeaders.Authorization, guestBearer)
                }
                assertEquals(HttpStatusCode.NotFound, nonMemberResp.status)

                // Owner -> 200 with Cache-Control: private, no-store
                val ownerResp = client.get("/api/v1/trips/$tripId/weather") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }
                assertEquals(HttpStatusCode.OK, ownerResp.status)
                assertEquals("private, no-store", ownerResp.headers[HttpHeaders.CacheControl])
                val weather = ownerResp.body<TripWeatherResponse>()
                assertEquals(tripId, weather.tripId)
                assertEquals(listOf("Weather data by Open-Meteo.com (CC BY 4.0)"), weather.attribution)
                // Yesterday (2025-12-31) dropped; today..today+15 are FORECAST (16 days) and today+16..today+25 are TYPICAL (10 days).
                assertEquals(26, weather.days.size)
                assertEquals(today.toString(), weather.days.first().date)
                assertEquals(typicalDay.toString(), weather.days.last().date)
                assertTrue(weather.days.zipWithNext().all { (a, b) -> a.date < b.date })

                val fcDay = weather.days.first { it.date == forecastDay.toString() }
                assertEquals(WeatherKind.FORECAST, fcDay.kind)
                assertEquals("Lisbon", fcDay.locationLabel)
                assertEquals("Europe/Lisbon", fcDay.timeZone)
                assertEquals(2, fcDay.hourly?.size)
                assertNull(fcDay.sampleYears)

                val typDay = weather.days.first { it.date == typicalDay.toString() }
                assertEquals(WeatherKind.TYPICAL, typDay.kind)
                assertEquals("Lisbon", typDay.locationLabel)
                assertEquals(5, typDay.sampleYears)
                assertNull(typDay.hourly)

                // Share with guest as viewer -> viewer also receives 200 OK
                val inviteToken = client.post("/api/v1/trips/$tripId/invitations") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(CreateTripInvitationRequest())
                }.body<app.illuc.backend.trips.CreatedTripInvitationResponse>().token
                client.post("/api/v1/trip-invitations/$inviteToken/accept") {
                    header(HttpHeaders.Authorization, guestBearer)
                }
                val viewerResp = client.get("/api/v1/trips/$tripId/weather") {
                    header(HttpHeaders.Authorization, guestBearer)
                }
                assertEquals(HttpStatusCode.OK, viewerResp.status)
                assertEquals(weather.days, viewerResp.body<TripWeatherResponse>().days)

                // Undated trip & completely past trip make 0 upstream requests and return empty days/attribution.
                val requestsBeforeEmpty = fixture.requests.size
                val undatedTrip = client.post("/api/v1/trips") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateTripRequest(
                            title = "Undated",
                            destination = Location("Lisbon", "Lisbon, Portugal", 38.7223, -9.1393),
                        ),
                    )
                }.body<TripSnapshot>()
                val undatedWeather = client.get("/api/v1/trips/${undatedTrip.trip.id}/weather") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<TripWeatherResponse>()
                assertTrue(undatedWeather.days.isEmpty())
                assertTrue(undatedWeather.attribution.isEmpty())

                val pastTrip = client.post("/api/v1/trips") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateTripRequest(
                            title = "Past Trip",
                            startDate = "2024-05-01",
                            endDate = "2024-05-05",
                            destination = Location("Lisbon", "Lisbon, Portugal", 38.7223, -9.1393),
                        ),
                    )
                }.body<TripSnapshot>()
                val pastWeather = client.get("/api/v1/trips/${pastTrip.trip.id}/weather") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<TripWeatherResponse>()
                assertTrue(pastWeather.days.isEmpty())
                assertTrue(pastWeather.attribution.isEmpty())

                val beyondHorizonTrip = client.post("/api/v1/trips") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateTripRequest(
                            title = "Far Horizon Trip",
                            startDate = today.plusDays(800).toString(),
                            endDate = today.plusDays(805).toString(),
                            destination = Location("Lisbon", "Lisbon, Portugal", 38.7223, -9.1393),
                        ),
                    )
                }.body<TripSnapshot>()
                val beyondHorizonWeather = client.get("/api/v1/trips/${beyondHorizonTrip.trip.id}/weather") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<TripWeatherResponse>()
                assertTrue(beyondHorizonWeather.days.isEmpty())
                assertTrue(beyondHorizonWeather.attribution.isEmpty())
                assertEquals(requestsBeforeEmpty, fixture.requests.size)
            }
        }
    }

    @Test
    fun `disabled weather returns 503 weather_unavailable and local provider uses local attribution`() {
        val clock = MapTestClock()
        val disabledMaps = MapConfig.fromEnv(mapOf("ILLUC_MAP_PLACES" to "disabled"))
        val disabledConfig = config.copy(
            maps = disabledMaps,
            weather = WeatherConfig.fromEnv(emptyMap(), disabledMaps),
        )
        withIllucApp(disabledConfig, clock = clock) { client ->
            val bearer = "Bearer ${login(client).token}"
            val mapsCfg = client.get("/api/v1/maps/config") {
                header(HttpHeaders.Authorization, bearer)
            }.body<MapsConfig>()
            assertFalse(mapsCfg.capabilities.weather)

            val trip = client.post("/api/v1/trips") {
                header(HttpHeaders.Authorization, bearer)
                contentType(ContentType.Application.Json)
                setBody(CreateTripRequest("No Weather"))
            }.body<TripSnapshot>()

            val resp = client.get("/api/v1/trips/${trip.trip.id}/weather") {
                header(HttpHeaders.Authorization, bearer)
            }
            assertEquals(HttpStatusCode.ServiceUnavailable, resp.status)
            assertEquals("weather_unavailable", resp.body<ApiErrorResponse>().code)
        }

        // Local weather provider with failing archive gracefully degrades to forecast-only + local attribution.
        MapProviderFixture { exchange, _ ->
            when (exchange.requestURI.path) {
                "/v1/forecast" -> exchange.reply(
                    200,
                    """
                    {
                      "timezone": "UTC",
                      "daily": {
                        "time": ["2026-01-01", "2026-01-02"],
                        "weather_code": [0, 3],
                        "temperature_2m_max": [20.0, 19.0],
                        "temperature_2m_min": [12.0, 11.0]
                      }
                    }
                    """.trimIndent(),
                )

                "/v1/archive" -> exchange.reply(502, "archive unavailable")

                else -> exchange.reply(404)
            }
        }.use { fixture ->
            val localWeatherConfig = config.copy(
                weather = WeatherConfig.fromEnv(
                    mapOf(
                        "ILLUC_WEATHER_PROVIDER" to "local",
                        "ILLUC_WEATHER_LOCAL_URL" to fixture.url,
                    ),
                ),
            )
            withIllucApp(localWeatherConfig, clock = clock) { client ->
                val bearer = "Bearer ${login(client).token}"
                val trip = client.post("/api/v1/trips") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateTripRequest(
                            title = "Local Gateway",
                            startDate = "2026-01-01",
                            endDate = "2026-01-30",
                            destination = Location("Lisbon", "Lisbon, Portugal", 38.7223, -9.1393),
                        ),
                    )
                }.body<TripSnapshot>()

                val resp = client.get("/api/v1/trips/${trip.trip.id}/weather") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.OK, resp.status)
                val body = resp.body<TripWeatherResponse>()
                assertEquals(listOf("Local weather provider"), body.attribution)
                assertEquals(listOf("2026-01-01", "2026-01-02"), body.days.map { it.date })
                assertTrue(body.days.all { it.kind == WeatherKind.FORECAST })
            }
        }
    }

    @Test
    fun `propagates 429 Retry-After and 502 without leaking upstream errors when all forecast clusters fail`() {
        val clock = MapTestClock()
        var return429 = true
        MapProviderFixture { exchange, _ ->
            if (return429) {
                exchange.responseHeaders.add("Retry-After", "7")
                exchange.reply(429, "secret-rate-limit-payload")
            } else {
                exchange.reply(502, "secret-upstream-stacktrace")
            }
        }.use { fixture ->
            val appConfig = config.copy(
                weather = WeatherConfig.fromEnv(
                    env = emptyMap(),
                    openMeteoForecastBaseUrl = fixture.url,
                    openMeteoArchiveBaseUrl = fixture.url,
                ),
            )
            withIllucApp(appConfig, clock = clock) { client ->
                val bearer = "Bearer ${login(client).token}"
                val trip = client.post("/api/v1/trips") {
                    header(HttpHeaders.Authorization, bearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateTripRequest(
                            title = "Upcoming Trip",
                            startDate = "2026-01-02",
                            endDate = "2026-01-04",
                            destination = Location("Lisbon", "Lisbon, Portugal", 38.7223, -9.1393),
                        ),
                    )
                }.body<TripSnapshot>()

                val limited = client.get("/api/v1/trips/${trip.trip.id}/weather") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.TooManyRequests, limited.status)
                assertEquals("7", limited.headers[HttpHeaders.RetryAfter])
                assertEquals("weather_rate_limited", limited.body<ApiErrorResponse>().code)
                assertFalse(limited.bodyAsText().contains("secret-rate-limit-payload"))
                assertFalse(limited.bodyAsText().contains(fixture.url))

                clock.advance(8_000L)
                return429 = false
                val upstreamErr = client.get("/api/v1/trips/${trip.trip.id}/weather") {
                    header(HttpHeaders.Authorization, bearer)
                }
                assertEquals(HttpStatusCode.BadGateway, upstreamErr.status)
                assertEquals("weather_upstream_error", upstreamErr.body<ApiErrorResponse>().code)
                assertFalse(upstreamErr.bodyAsText().contains("secret-upstream-stacktrace"))
                assertFalse(upstreamErr.bodyAsText().contains(fixture.url))
            }
        }
    }

    private fun buildSimpleArchivePayload(years: IntRange): String {
        val dates = mutableListOf<String>()
        val codes = mutableListOf<Int>()
        val tMax = mutableListOf<Double>()
        val tMin = mutableListOf<Double>()
        val precip = mutableListOf<Double>()
        var d = LocalDate.of(years.first, 1, 1)
        val end = LocalDate.of(years.last, 12, 31)
        while (!d.isAfter(end)) {
            dates.add("\"$d\"")
            codes.add(3)
            tMin.add(10.0)
            tMax.add(15.0)
            precip.add(0.4)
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
