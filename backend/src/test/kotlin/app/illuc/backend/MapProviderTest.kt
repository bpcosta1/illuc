package app.illuc.backend

import app.illuc.backend.http.MapsException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.maps.Coordinates
import app.illuc.backend.maps.GeoapifyProvider
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.MapProviderHttp
import app.illuc.backend.maps.OsmOverpassProvider
import app.illuc.backend.maps.OsmPhotonProvider
import app.illuc.backend.maps.PlaceArea
import app.illuc.backend.maps.PlaceCategory
import app.illuc.backend.maps.ProviderEndpoint
import app.illuc.backend.maps.ProviderKind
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
        val zeroConfig = MapConfig.fromEnv(emptyMap())
        val defaults = zeroConfig.publicConfig()
        assertEquals(MapConfig.OPENFREEMAP_STYLE, defaults.style.url)
        assertTrue(defaults.capabilities.manualPins)
        assertTrue(defaults.capabilities.geocoding)
        assertTrue(defaults.capabilities.autocomplete)
        assertTrue(defaults.capabilities.reverseGeocoding)
        assertTrue(defaults.capabilities.places)
        assertTrue(defaults.capabilities.placeDetails)
        assertFalse(defaults.capabilities.routing)
        assertFalse(defaults.capabilities.optimizationPreview)
        assertEquals(ProviderKind.OSM_PHOTON, zeroConfig.geocoder?.kind)
        assertEquals("osm", zeroConfig.geocoder.toString())
        assertEquals(ProviderKind.OSM_OVERPASS, zeroConfig.places?.kind)
        assertEquals("osm", zeroConfig.places.toString())
        assertNull(zeroConfig.router)

        val disabled = MapConfig.fromEnv(
            mapOf(
                "ILLUC_MAP_GEOCODER" to "disabled",
                "ILLUC_MAP_PLACES" to "disabled",
            ),
        )
        assertFalse(disabled.publicConfig().capabilities.geocoding)
        assertFalse(disabled.publicConfig().capabilities.places)
        assertFalse(disabled.publicConfig().capabilities.routing)

        assertFailsWith<IllegalStateException> {
            MapConfig.fromEnv(mapOf("ILLUC_MAP_ROUTER" to "osm"))
        }

        val geoapifyDefaults = MapConfig.fromEnv(mapOf("ILLUC_GEOAPIFY_API_KEY" to secret))
        assertEquals(ProviderKind.GEOAPIFY, geoapifyDefaults.geocoder?.kind)
        assertEquals(ProviderKind.GEOAPIFY, geoapifyDefaults.places?.kind)
        assertEquals(ProviderKind.GEOAPIFY, geoapifyDefaults.router?.kind)
        assertEquals("geoapify", geoapifyDefaults.geocoder.toString())

        val hybrid = MapConfig.fromEnv(
            mapOf(
                "ILLUC_GEOAPIFY_API_KEY" to secret,
                "ILLUC_MAP_GEOCODER" to "osm",
            ),
        )
        assertEquals(ProviderKind.OSM_PHOTON, hybrid.geocoder?.kind)
        assertEquals(ProviderKind.GEOAPIFY, hybrid.places?.kind)
        assertEquals(ProviderKind.GEOAPIFY, hybrid.router?.kind)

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
        assertEquals("local", config.router.toString())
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
                    if (waypoints.startsWith("0.0,0.0")) {
                        exchange.reply(400, "Unroutable fixture")
                    } else {
                        exchange.reply(200, routeFixture(waypoints))
                    }
                }

                else -> exchange.reply(500)
            }
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val provider = GeoapifyProvider(ProviderEndpoint(fixture.url, ProviderKind.GEOAPIFY, secret), http)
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
                val provider = GeoapifyProvider(ProviderEndpoint(fixture.url, ProviderKind.GEOAPIFY, "loopback-secret"), http)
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

    @Test
    fun `osm photon provider parses search and reverse payloads, rounds bias for cache hits, and handles errors`() = runBlocking {
        val clock = MapTestClock()
        val seenUserAgents = CopyOnWriteArrayList<String>()
        MapProviderFixture { exchange, query ->
            exchange.requestHeaders.getFirst("User-Agent")?.let { seenUserAgents.add(it) }
            when (exchange.requestURI.path) {
                "/api" -> when (query["q"]) {
                    "rate" -> {
                        exchange.responseHeaders.add("Retry-After", "4")
                        exchange.reply(429, "slow down")
                    }

                    "nostore" -> exchange.reply(200, photonSearchFixture(), "no-store")

                    "broken" -> exchange.reply(502, "upstream failure")

                    else -> exchange.reply(200, photonSearchFixture())
                }

                "/reverse" -> exchange.reply(200, photonReverseFixture())

                else -> exchange.reply(404)
            }
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val provider = OsmPhotonProvider(ProviderEndpoint(fixture.url, ProviderKind.OSM_PHOTON), http)

                val first = provider.search("Pastelaria", Coordinates(38.721, -9.134), 5, autocomplete = true)
                assertEquals(2, first.size)
                assertEquals("Pastéis de Belém", first[0].name)
                assertEquals("Rua de Belém 84, Lisbon, Lisboa, Portugal", first[0].address)
                assertEquals(38.6975, first[0].latitude)
                assertEquals(-9.2032, first[0].longitude)
                assertEquals("cafe", first[0].metadata?.category)
                assertEquals("osm", first[0].metadata?.source)
                assertEquals("osm:node:12345", first[0].metadata?.sourceId)
                assertEquals(listOf("Search by Photon", "© OpenStreetMap contributors"), first[0].metadata?.attribution)

                // Second feature tests way sourceId, fallback name, and control-char stripping.
                assertEquals("Alfama Square", first[1].name)
                assertEquals("osm:way:67890", first[1].metadata?.sourceId)
                assertEquals("place", first[1].metadata?.category)

                // Bias coordinates are rounded to 2 decimal places so nearby pan hits cache.
                assertEquals("38.72", fixture.requests.last().second["lat"])
                assertEquals("-9.13", fixture.requests.last().second["lon"])
                assertEquals(MapProviderHttp.USER_AGENT, seenUserAgents.first())

                val cached = provider.search("Pastelaria", Coordinates(38.724, -9.131), 5, autocomplete = false)
                assertEquals(first, cached)
                assertEquals(1, fixture.requests.size)

                // Default fallback TTL for Photon is 600s.
                clock.advance(599_000)
                provider.search("Pastelaria", Coordinates(38.724, -9.131), 5, autocomplete = false)
                assertEquals(1, fixture.requests.size)
                clock.advance(2_000)
                provider.search("Pastelaria", Coordinates(38.724, -9.131), 5, autocomplete = false)
                assertEquals(2, fixture.requests.size)

                // Cache-Control: no-store is respected.
                clock.advance(1_000)
                repeat(2) { provider.search("nostore", null, 3, autocomplete = false) }
                assertEquals(2, fixture.requests.count { it.second["q"] == "nostore" })

                // Reverse geocoding rounds to 4 decimal places and caches.
                clock.advance(1_000)
                val reversed = provider.reverse(Coordinates(38.71124, -9.13004), 2).single()
                assertEquals("Castelo de São Jorge", reversed.name)
                assertEquals("osm:relation:999", reversed.metadata?.sourceId)
                assertEquals("38.7112", fixture.requests.last().second["lat"])
                assertEquals("-9.1300", fixture.requests.last().second["lon"])
                provider.reverse(Coordinates(38.71121, -9.13001), 2)
                assertEquals(1, fixture.requests.count { it.first == "/reverse" })

                // Upstream 502 and 429 cooldown.
                clock.advance(1_000)
                assertEquals(
                    HttpStatusCode.BadGateway,
                    assertFailsWith<MapsException> { provider.search("broken", null, 2, false) }.status,
                )
                val limited = assertFailsWith<MapsException> { provider.search("rate", null, 2, false) }
                assertEquals(HttpStatusCode.TooManyRequests, limited.status)
                assertEquals(4, limited.retryAfter)
                val countBeforeCooldown = fixture.requests.size
                assertEquals(
                    HttpStatusCode.TooManyRequests,
                    assertFailsWith<MapsException> { provider.search("after-rate", null, 2, false) }.status,
                )
                assertEquals(countBeforeCooldown, fixture.requests.size)
            }
        }
    }

    @Test
    fun `osm overpass provider queries all categories, clamps areas, blocks injection, handles details and rate limits`() = runBlocking {
        val clock = MapTestClock()
        val capturedBodies = CopyOnWriteArrayList<String>()
        val capturedContentTypes = CopyOnWriteArrayList<String>()
        val capturedUserAgents = CopyOnWriteArrayList<String>()
        var failWith429 = false

        MapProviderFixture { exchange, _ ->
            capturedContentTypes.add(exchange.requestHeaders.getFirst("Content-Type").orEmpty())
            capturedUserAgents.add(exchange.requestHeaders.getFirst("User-Agent").orEmpty())
            val rawBody = exchange.requestBody.readAllBytes().toString(UTF_8)
            val decodedData = rawBody.substringAfter("data=", "").let { URLDecoder.decode(it, UTF_8) }
            capturedBodies.add(decodedData)
            if (failWith429) {
                exchange.responseHeaders.add("Retry-After", "5")
                exchange.reply(429, "overpass busy")
            } else if (decodedData.contains("node(40404)")) {
                exchange.reply(200, """{"elements":[]}""")
            } else {
                exchange.reply(200, overpassElementsFixture())
            }
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val provider = OsmOverpassProvider(ProviderEndpoint(fixture.url, ProviderKind.OSM_OVERPASS), http)

                // Exercise all 6 categories.
                for (category in PlaceCategory.entries) {
                    clock.advance(2_500)
                    val results = provider.places(
                        category = category,
                        query = null,
                        area = PlaceArea.Circle(Coordinates(38.7223, -9.1393), radiusMeters = 15_000),
                        limit = 50,
                    )
                    assertEquals(2, results.size)
                    assertEquals("Cafe A Brasileira", results[0].name)
                    assertEquals("Rua Garrett 120, Lisbon", results[0].address)
                    assertEquals("osm:node:101", results[0].metadata?.sourceId)
                    assertEquals("osm", results[0].metadata?.source)
                    assertEquals(listOf("© OpenStreetMap contributors"), results[0].metadata?.attribution)
                    assertEquals("National Tile Museum", results[1].name) // name:en preferred over name
                    assertEquals("osm:way:202", results[1].metadata?.sourceId)
                    assertEquals(38.725, results[1].latitude)
                    assertEquals(-9.113, results[1].longitude)
                }
                assertTrue(capturedContentTypes.all { it == "application/x-www-form-urlencoded" })
                assertTrue(capturedUserAgents.all { it == MapProviderHttp.USER_AGENT })
                // Circle radius clamped to 5000m, center rounded to 3 decimals, limit capped to 30.
                assertTrue(capturedBodies.all { "(around:5000,38.722,-9.139)" in it && "out center tags 30;" in it })

                // Bounds clamping (> 0.25 lat or > 0.35 lon clamped to 0.12 x 0.18 around center, rounded to 3 decimals).
                clock.advance(2_500)
                provider.places(
                    category = PlaceCategory.SIGHTS,
                    query = null,
                    area = PlaceArea.Bounds(west = -10.0, south = 38.0, east = -8.0, north = 40.0),
                    limit = 10,
                )
                assertTrue("(38.940,-9.090,39.060,-8.910)" in capturedBodies.last())
                val countAfterBounds = capturedBodies.size
                // Identical clamped bounds hit Overpass 1800s cache.
                clock.advance(1_799_000)
                provider.places(
                    category = PlaceCategory.SIGHTS,
                    query = null,
                    area = PlaceArea.Bounds(west = -10.0, south = 38.0, east = -8.0, north = 40.0),
                    limit = 10,
                )
                assertEquals(countAfterBounds, capturedBodies.size)
                clock.advance(2_000)
                provider.places(
                    category = PlaceCategory.SIGHTS,
                    query = null,
                    area = PlaceArea.Bounds(west = -10.0, south = 38.0, east = -8.0, north = 40.0),
                    limit = 10,
                )
                assertEquals(countAfterBounds + 1, capturedBodies.size)

                // Query injection safety: quotes, backslashes, control chars stripped; regex metacharacters escaped.
                clock.advance(2_500)
                provider.places(
                    category = null,
                    query = "Cafe\"];out;(a+b.*)\u0000\\x",
                    area = PlaceArea.Bounds(west = -9.15, south = 38.70, east = -9.12, north = 38.73),
                    limit = 5,
                )
                val injectedQuery = capturedBodies.last()
                assertTrue("""["name"~"Cafe\];out;\(a\+b\.\*\)x",i]""" in injectedQuery, "Unexpected query: $injectedQuery")

                // Place detail lookup and strict sourceId validation.
                clock.advance(2_500)
                val detail = provider.detail("osm:way:202")
                assertEquals("osm:node:101", detail.metadata?.sourceId)
                assertEquals("[out:json][timeout:8];way(202);out center tags 1;", capturedBodies.last())

                clock.advance(2_500)
                assertFailsWith<NotFoundException> { provider.detail("osm:node:40404") }

                val countBeforeInvalid = capturedBodies.size
                for (badId in listOf("osm:node:1);out;(", "geoapify-id", "osm:node:0", "osm:area:12", "osm:node:1234567890123456")) {
                    assertFailsWith<NotFoundException> { provider.detail(badId) }
                }
                assertEquals(countBeforeInvalid, capturedBodies.size)

                // Conservative Overpass token bucket (capacity 2, refill 1 per 2000ms).
                clock.advance(10_000)
                provider.detail("osm:node:1")
                provider.detail("osm:node:2")
                val throttled = assertFailsWith<MapsException> { provider.detail("osm:node:3") }
                assertEquals(HttpStatusCode.TooManyRequests, throttled.status)
                clock.advance(2_000)
                provider.detail("osm:node:3")

                // Upstream 429 cooldown.
                clock.advance(5_000)
                failWith429 = true
                val upstreamLimited = assertFailsWith<MapsException> { provider.detail("osm:relation:789") }
                assertEquals(HttpStatusCode.TooManyRequests, upstreamLimited.status)
                assertEquals(5, upstreamLimited.retryAfter)
                val countBefore429Cooldown = capturedBodies.size
                assertEquals(
                    HttpStatusCode.TooManyRequests,
                    assertFailsWith<MapsException> { provider.detail("osm:relation:790") }.status,
                )
                assertEquals(countBefore429Cooldown, capturedBodies.size)
            }
        }
    }
}

internal class MapTestClock : Clock() {
    private var now = Instant.parse("2026-01-01T00:00:00Z")

    override fun instant() = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)
    fun advance(millis: Long) {
        now = now.plusMillis(millis)
    }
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

internal fun photonSearchFixture() = """
    {"type":"FeatureCollection","features":[
        {
            "type":"Feature",
            "geometry":{"type":"Point","coordinates":[-9.2032,38.6975]},
            "properties":{
                "name":"Pastéis de Belém",
                "street":"Rua de Belém",
                "housenumber":"84",
                "city":"Lisbon",
                "state":"Lisboa",
                "country":"Portugal",
                "osm_type":"N",
                "osm_id":12345,
                "osm_key":"amenity",
                "osm_value":"cafe"
            }
        },
        {
            "type":"Feature",
            "geometry":{"type":"Point","coordinates":[-9.13,38.711]},
            "properties":{
                "name":"Alfama\u0007 Square",
                "city":"Lisbon",
                "country":"Portugal",
                "osm_type":"W",
                "osm_id":67890,
                "osm_key":"place"
            }
        },
        {
            "type":"Feature",
            "geometry":{"type":"Point","coordinates":[200.0,95.0]},
            "properties":{"name":"Invalid coords","osm_type":"N","osm_id":1}
        }
    ]}
""".trimIndent()

internal fun photonReverseFixture() = """
    {"type":"FeatureCollection","features":[
        {
            "type":"Feature",
            "geometry":{"type":"Point","coordinates":[-9.1334,38.7139]},
            "properties":{
                "name":"Castelo de São Jorge",
                "city":"Lisbon",
                "country":"Portugal",
                "osm_type":"R",
                "osm_id":999,
                "osm_key":"historic",
                "osm_value":"castle"
            }
        }
    ]}
""".trimIndent()

internal fun overpassElementsFixture() = """
    {"elements":[
        {
            "type":"node",
            "id":101,
            "lat":38.7106,
            "lon":-9.1421,
            "tags":{
                "name":"Cafe A Brasileira",
                "amenity":"cafe",
                "addr:street":"Rua Garrett",
                "addr:housenumber":"120",
                "addr:city":"Lisbon"
            }
        },
        {
            "type":"way",
            "id":202,
            "center":{"lat":38.725,"lon":-9.113},
            "tags":{
                "name":"Museu Nacional do Azulejo",
                "name:en":"National Tile Museum",
                "tourism":"museum"
            }
        }
    ]}
""".trimIndent()
