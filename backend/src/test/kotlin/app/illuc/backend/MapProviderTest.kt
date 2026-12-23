package app.illuc.backend

import app.illuc.backend.http.MapsException
import app.illuc.backend.maps.Coordinates
import app.illuc.backend.maps.GeoapifyProvider
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.MapProviderHttp
import app.illuc.backend.maps.PlaceArea
import app.illuc.backend.maps.PlaceCategory
import app.illuc.backend.maps.ProviderEndpoint
import app.illuc.backend.maps.RouteMode
import app.illuc.backend.maps.RouteWaypoint
import app.illuc.backend.maps.nearestNeighborOrder
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapProviderTest {
    @Test
    fun `style and service selection are independent and public configuration contains no key`() {
        val secret = "fixture-only-secret"
        val defaults = MapConfig.fromEnv(emptyMap()).publicConfig()
        assertEquals(MapConfig.OPENFREEMAP_STYLE, defaults.style.url)
        assertTrue(defaults.capabilities.manualPins)
        assertFalse(defaults.capabilities.geocoding)
        assertFalse(defaults.capabilities.routing)

        val config = MapConfig.fromEnv(
            mapOf(
                "ILLUC_GEOAPIFY_API_KEY" to secret,
                "ILLUC_MAP_STYLE_MODE" to "custom",
                "ILLUC_MAP_STYLE_URL" to "/assets/style.json",
                "ILLUC_MAP_STYLE_ATTRIBUTION" to "Local cartography",
                "ILLUC_MAP_GEOCODER" to "disabled",
                "ILLUC_MAP_ROUTER" to "local",
                "ILLUC_MAP_LOCAL_ROUTER_URL" to "http://regional.internal/",
            ),
        )
        assertFalse(config.publicConfig().capabilities.geocoding)
        assertTrue(config.publicConfig().capabilities.places)
        assertTrue(config.publicConfig().capabilities.routing)
        assertNull(config.router?.apiKey)
        assertFalse(AppJson.encodeToString(config.publicConfig()).contains(secret))
        assertFalse(AppJson.encodeToString(config.publicConfig()).contains("regional.internal"))

        for (url in listOf("//external.invalid/style", "/%2Fevil", "https://x.invalid/style?key=secret", "javascript:alert(1)")) {
            assertFailsWith<IllegalArgumentException> {
                MapConfig.fromEnv(
                    mapOf(
                        "ILLUC_MAP_STYLE_MODE" to "custom",
                        "ILLUC_MAP_STYLE_URL" to url,
                        "ILLUC_MAP_STYLE_ATTRIBUTION" to "Example",
                    ),
                )
            }
        }
        assertFalse(MapConfig.fromEnv(mapOf("ILLUC_MAP_ROUTER" to "geoapify")).publicConfig().capabilities.routing)
    }

    @Test
    fun `provider maps search payloads time zones geometry modes and cache directives`() = runBlocking {
        val secret = "loopback-secret"
        val clock = MapTestClock()
        MapProviderFixture { exchange, query ->
            when (exchange.requestURI.path) {
                "/v1/geocode/search" -> exchange.reply(200, lisbonFeature(secret), "max-age=3")
                "/v1/geocode/autocomplete" -> exchange.reply(200, lisbonFeature(), "no-store")
                "/v1/geocode/reverse", "/v2/places", "/v2/place-details" -> exchange.reply(200, lisbonFeature())
                "/v1/routing" -> {
                    val waypoints = query.getValue("waypoints")
                    if (waypoints.startsWith("0.0,0.0")) exchange.reply(400, "Unroutable fixture")
                    else exchange.reply(200, routeFixture(waypoints))
                }
                else -> exchange.reply(500)
            }
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val provider = GeoapifyProvider(ProviderEndpoint(fixture.url, secret), http)
                val result = provider.search("Lisboa & Alfama", null, 2, false).single()
                assertEquals("Lisbon", result.name)
                assertEquals(-9.13, result.longitude)
                assertEquals("Europe/Lisbon", result.metadata?.timeZone)
                assertEquals(listOf("Powered by Geoapify", "© OpenStreetMap contributors"), result.metadata?.attribution)
                assertFalse(AppJson.encodeToString(result).contains(secret))
                provider.search("Lisboa & Alfama", null, 2, false)
                assertEquals(1, fixture.requests.size)
                clock.advance(4_000)
                provider.search("Lisboa & Alfama", null, 2, false)

                repeat(2) { provider.search("Lis", Coordinates(38.72, -9.13), 2, true) }
                assertEquals(2, fixture.requests.count { it.first.endsWith("/autocomplete") })
                assertEquals("proximity:-9.13,38.72", fixture.requests.last().second["bias"])
                assertEquals("Lisboa & Alfama", fixture.requests.first().second["text"])
                assertEquals(secret, fixture.requests.first().second["apiKey"])

                clock.advance(1_000)
                assertEquals("Europe/Lisbon", provider.reverse(Coordinates(38.72, -9.13), 1).first().metadata?.timeZone)
                provider.places(PlaceCategory.FOOD, "Cafe", PlaceArea.Circle(Coordinates(38.72, -9.13), 1000), 2)
                assertEquals("circle:-9.13,38.72,1000", fixture.requests.last().second["filter"])
                assertEquals("Cafe", fixture.requests.last().second["name"])
                provider.places(PlaceCategory.SIGHTS, null, PlaceArea.Bounds(-9.2, 38.6, -9.1, 38.8), 3)
                assertEquals("rect:-9.2,38.6,-9.1,38.8", fixture.requests.last().second["filter"])
                assertEquals("lisbon-id", provider.detail("lisbon-id").metadata?.sourceId)

                clock.advance(1_000)
                val points = listOf(Coordinates(38.72, -9.13), Coordinates(38.73, -9.14), Coordinates(38.74, -9.15))
                RouteMode.entries.forEach { mode ->
                    val route = provider.route(mode, points, listOf(0, 2, 1))
                    assertEquals(listOf(-9.13, 38.72), route.geometry.coordinates[0][0])
                    assertEquals(listOf(-9.15, 38.74), route.geometry.coordinates[1][0])
                    assertEquals(2, route.legs.first().toIndex)
                    assertEquals(120.0, route.legs.first().distanceMeters)
                    assertEquals(30.0, route.legs.first().durationSeconds)
                    assertEquals(mode.upstream, fixture.requests.last().second["mode"])
                    assertEquals("false", fixture.requests.last().second["optimize_stops"])
                    assertEquals("38.72,-9.13|38.74,-9.15|38.73,-9.14", fixture.requests.last().second["waypoints"])
                }
                val noRoute = assertFailsWith<MapsException> {
                    provider.route(RouteMode.WALKING, listOf(Coordinates(0.0, 0.0), points.last()), listOf(0, 1))
                }
                assertEquals(HttpStatusCode.UnprocessableEntity, noRoute.status)
                assertEquals("route_not_found", noRoute.code)
            }
        }
    }

    @Test
    fun `upstream throttles failures malformed responses and deadlines are safe`() = runBlocking {
        val clock = MapTestClock()
        MapProviderFixture { exchange, query ->
            when (query["text"]) {
                "rate" -> {
                    exchange.responseHeaders.add("Retry-After", "3")
                    exchange.reply(429, "private upstream response")
                }
                "error" -> exchange.reply(500, "private upstream response")
                "invalid" -> exchange.reply(200, "not json")
                "oversize" -> exchange.reply(200, "x".repeat(513 * 1024))
                "timeout" -> {
                    exchange.sendResponseHeaders(200, 0)
                    exchange.responseBody.write('{'.code)
                    exchange.responseBody.flush()
                    Thread.sleep(1_600)
                }
                else -> exchange.reply(200, lisbonFeature())
            }
        }.use { fixture ->
            MapProviderHttp(clock, timeoutMillis = 900).use { http ->
                val provider = GeoapifyProvider(ProviderEndpoint(fixture.url, "loopback-secret"), http)
                suspend fun search(query: String) = provider.search(query, null, 2, false)
                val retry = assertFailsWith<MapsException> { search("rate") }
                assertEquals(HttpStatusCode.TooManyRequests, retry.status)
                assertEquals(3, retry.retryAfter)
                assertEquals(HttpStatusCode.TooManyRequests, assertFailsWith<MapsException> { search("other") }.status)
                assertEquals(1, fixture.requests.size)
                clock.advance(3_100)
                for (query in listOf("error", "invalid", "oversize")) {
                    val failure = assertFailsWith<MapsException> { search(query) }
                    assertEquals(HttpStatusCode.BadGateway, failure.status)
                    assertFalse(failure.message.contains("private upstream response"))
                }
                assertEquals(HttpStatusCode.GatewayTimeout, assertFailsWith<MapsException> { search("timeout") }.status)
                assertEquals(HttpStatusCode.TooManyRequests, assertFailsWith<MapsException> { search("over budget") }.status)
            }
        }
    }

    @Test
    fun `preview cannot move waypoints across fixed anchors`() {
        val points = listOf(0.0, 2.0, 1.0, 3.0, 5.0, 4.0, 6.0).map { Coordinates(0.0, it) }
        val waypoints = points.mapIndexed { index, point -> RouteWaypoint(point.latitude, point.longitude, fixed = index == 3) }
        assertEquals(listOf(0, 2, 1, 3, 5, 4, 6), nearestNeighborOrder(points, waypoints))
    }
}

internal class MapTestClock : Clock() {
    private var now = Instant.parse("2026-01-01T00:00:00Z")

    override fun instant() = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)
    fun advance(millis: Long) { now = now.plusMillis(millis) }
}

internal class MapProviderFixture(handler: (HttpExchange, Map<String, String>) -> Unit) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url: String get() = "http://127.0.0.1:${server.address.port}"
    val requests = CopyOnWriteArrayList<Pair<String, Map<String, String>>>()

    init {
        server.createContext("/") { exchange ->
            val query = exchange.requestURI.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
                val (name, value) = it.split('=', limit = 2)
                name to URLDecoder.decode(value, UTF_8)
            }
            requests.add(exchange.requestURI.path to query)
            exchange.use { handler(exchange, query) }
        }
        server.start()
    }

    override fun close() = server.stop(0)
}

internal fun HttpExchange.reply(status: Int, json: String = "", cacheControl: String? = null) {
    responseHeaders.add("Content-Type", "application/json")
    cacheControl?.let { responseHeaders.add("Cache-Control", it) }
    val bytes = json.toByteArray(UTF_8)
    sendResponseHeaders(status, bytes.size.toLong())
    responseBody.write(bytes)
}

internal fun lisbonFeature(echo: String = "Lisbon, Portugal") = """
    {"type":"FeatureCollection","features":[{
        "type":"Feature","geometry":{"type":"Point","coordinates":[-9.13,38.72]},
        "properties":{"lon":-9.13,"lat":38.72,"name":"Lisbon","formatted":"$echo",
        "result_type":"city","timezone":{"name":"Europe/Lisbon"},"place_id":"lisbon-id",
        "datasource":{"attribution":"© OpenStreetMap contributors"}}
    }]}
""".trimIndent()

internal fun routeFixture(waypoints: String, secondsPerLeg: Int = 30): String {
    val positions = waypoints.split('|').map {
        val (lat, lon) = it.split(',')
        "[$lon,$lat]"
    }
    val lines = positions.zipWithNext().joinToString(",") { (from, to) -> "[$from,$to]" }
    val count = positions.size - 1
    val legs = List(count) { """{"distance":120,"time":$secondsPerLeg}""" }.joinToString(",")
    return """
        {"type":"FeatureCollection","features":[{"type":"Feature",
        "geometry":{"type":"MultiLineString","coordinates":[$lines]},
        "properties":{"distance":${120 * count},"time":${secondsPerLeg * count},"legs":[$legs],
        "datasource":{"attribution":"Route fixture data"}}}]}
    """.trimIndent()
}
