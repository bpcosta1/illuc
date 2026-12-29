package app.illuc.backend

import app.illuc.backend.http.MapsException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.maps.Coordinates
import app.illuc.backend.maps.GeoapifyProvider
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.MapProviderHttp
import app.illuc.backend.maps.MotisTransitProvider
import app.illuc.backend.maps.OsmOverpassProvider
import app.illuc.backend.maps.OsmPhotonProvider
import app.illuc.backend.maps.PlaceArea
import app.illuc.backend.maps.PlaceCategory
import app.illuc.backend.maps.PlaceEnrichmentHints
import app.illuc.backend.maps.ProviderEndpoint
import app.illuc.backend.maps.ProviderKind
import app.illuc.backend.maps.RouteMode
import app.illuc.backend.maps.RouteWaypoint
import app.illuc.backend.maps.TransitLegMode
import app.illuc.backend.maps.TransitRouteQuery
import app.illuc.backend.maps.TransitScheduleType
import app.illuc.backend.maps.WikimediaEndpoints
import app.illuc.backend.maps.WikimediaPlaceEnricher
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
        assertTrue(defaults.capabilities.placeEnrichment)
        assertTrue(defaults.capabilities.transitRouting)
        assertFalse(defaults.capabilities.routing)
        assertFalse(defaults.capabilities.optimizationPreview)
        assertEquals(ProviderKind.OSM_PHOTON, zeroConfig.geocoder?.kind)
        assertEquals("osm", zeroConfig.geocoder.toString())
        assertEquals(ProviderKind.OSM_OVERPASS, zeroConfig.places?.kind)
        assertEquals("osm", zeroConfig.places.toString())
        assertEquals(ProviderKind.TRANSITOUS, zeroConfig.transit?.kind)
        assertNull(zeroConfig.router)

        val disabled = MapConfig.fromEnv(
            mapOf(
                "ILLUC_MAP_GEOCODER" to "disabled",
                "ILLUC_MAP_PLACES" to "disabled",
            ),
        )
        assertFalse(disabled.publicConfig().capabilities.geocoding)
        assertFalse(disabled.publicConfig().capabilities.places)
        assertFalse(disabled.publicConfig().capabilities.placeDetails)
        assertFalse(disabled.publicConfig().capabilities.placeEnrichment)
        assertFalse(disabled.publicConfig().capabilities.transitRouting)
        assertFalse(disabled.publicConfig().capabilities.routing)

        val transitDisabled = MapConfig.fromEnv(mapOf("ILLUC_MAP_TRANSIT" to "disabled"))
        assertFalse(transitDisabled.publicConfig().capabilities.transitRouting)
        val localTransit = MapConfig.fromEnv(
            mapOf(
                "ILLUC_MAP_TRANSIT" to "local",
                "ILLUC_MAP_LOCAL_TRANSIT_URL" to "http://motis.internal:8080/",
            ),
        )
        assertTrue(localTransit.publicConfig().capabilities.transitRouting)
        assertEquals(ProviderKind.LOCAL, localTransit.transit?.kind)
        assertFalse(AppJson.encodeToString(localTransit.publicConfig()).contains("motis.internal"))
        assertFailsWith<IllegalStateException> {
            MapConfig.fromEnv(mapOf("ILLUC_MAP_TRANSIT" to "invalid"))
        }

        val enrichmentDisabled = MapConfig.fromEnv(mapOf("ILLUC_MAP_ENRICHMENT" to "disabled"))
        assertTrue(enrichmentDisabled.publicConfig().capabilities.placeDetails)
        assertFalse(enrichmentDisabled.publicConfig().capabilities.placeEnrichment)
        assertFailsWith<IllegalStateException> {
            MapConfig.fromEnv(mapOf("ILLUC_MAP_ENRICHMENT" to "invalid"))
        }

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
    fun `geoapify ignores attribute tags like wheelchair when selecting display category`() = runBlocking {
        val clock = MapTestClock()
        val grandCentralJson = """
            {"type":"FeatureCollection","features":[{
                "type":"Feature",
                "geometry":{"type":"Point","coordinates":[-73.9772,40.7527]},
                "properties":{
                    "lon":-73.9772,
                    "lat":40.7527,
                    "name":"Grand Central Terminal",
                    "formatted":"89 E 42nd St, New York, NY",
                    "place_id":"gct-id",
                    "categories":["public_transport","public_transport.train","building","named","wheelchair","wheelchair.yes"],
                    "datasource":{"attribution":"© OpenStreetMap contributors"}
                }
            }]}
        """.trimIndent()

        MapProviderFixture { exchange, _ ->
            when (exchange.requestURI.path) {
                "/v2/place-details" -> exchange.reply(200, grandCentralJson)
                else -> exchange.reply(404)
            }
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val provider = GeoapifyProvider(ProviderEndpoint(fixture.url, ProviderKind.GEOAPIFY, "key"), http)
                val detailed = provider.detail("gct-id")
                assertEquals("Train", detailed.metadata?.category)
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
    fun `overpass and geoapify extract rich place tags and wikimedia enriches landmarks with verified attribution and caching`() = runBlocking {
        val clock = MapTestClock()
        lateinit var baseUrl: String
        MapProviderFixture { exchange, query ->
            when (exchange.requestURI.path) {
                "/api/interpreter" -> exchange.reply(
                    200,
                    """
                    {"elements":[{
                        "type":"way",
                        "id":5013364,
                        "center":{"lat":48.85837,"lon":2.29448},
                        "tags":{
                            "name":"Tour Eiffel",
                            "name:en":"Eiffel Tower",
                            "tourism":"attraction",
                            "addr:street":"Avenue Anatole France",
                            "addr:housenumber":"5",
                            "addr:city":"Paris",
                            "opening_hours":"Mo-Su 09:00-23:45",
                            "website":"www.toureiffel.paris",
                            "phone":"+33 892 70 12 39",
                            "fee":"yes",
                            "wheelchair":"limited",
                            "wikidata":"Q243",
                            "wikipedia":"fr:Tour Eiffel",
                            "description:en":"Wrought-iron lattice tower on the Champ de Mars."
                        }
                    }]}
                    """.trimIndent(),
                )

                "/v2/place-details" -> exchange.reply(
                    200,
                    """
                    {"type":"FeatureCollection","features":[{
                        "type":"Feature",
                        "geometry":{"type":"Point","coordinates":[-9.1421,38.7106]},
                        "properties":{
                            "lon":-9.1421,"lat":38.7106,"name":"A Brasileira",
                            "formatted":"Rua Garrett 120, Lisbon",
                            "place_id":"geo-123",
                            "opening_hours":"Mo-Su 08:00-24:00",
                            "website":"https://abrasileira.pt",
                            "contact":{"phone":"+351 21 346 9541"},
                            "catering":{"cuisine":"portuguese;coffee_shop"},
                            "facilities":{"wheelchair":true},
                            "wiki_and_media":{"wikidata":"Q300338","wikipedia":"en:A Brasileira"},
                            "datasource":{"attribution":"© OpenStreetMap contributors","raw":{"fee":"no"}}
                        }
                    }]}
                    """.trimIndent(),
                )

                "/w/api.php" -> when (query["action"]) {
                    "wbgetentities" -> exchange.reply(
                        200,
                        """
                        {"entities":{"Q243":{
                            "sitelinks":{"enwiki":{"title":"Eiffel Tower"}},
                            "descriptions":{"en":{"value":"wrought-iron lattice tower in Paris, France"}},
                            "claims":{"P18":[{"mainsnak":{"datavalue":{"value":"Tour_Eiffel_Wikimedia_Commons.jpg"}}}]}
                        }}}
                        """.trimIndent(),
                    )

                    "query" -> when {
                        query["prop"]?.contains("imageinfo") == true -> {
                            val title = query["titles"].orEmpty()
                            if (title.contains("Svg_Map")) {
                                exchange.reply(
                                    200,
                                    """
                                    {"query":{"pages":{"1":{"imageinfo":[{
                                        "mime":"image/svg+xml",
                                        "thumburl":"$baseUrl/img/map.svg",
                                        "descriptionurl":"https://commons.wikimedia.org/wiki/File:Svg_Map.svg"
                                    }]}}}}
                                    """.trimIndent(),
                                )
                            } else {
                                exchange.reply(
                                    200,
                                    """
                                    {"query":{"pages":{"1":{"imageinfo":[{
                                        "mime":"image/jpeg",
                                        "thumburl":"$baseUrl/img/eiffel-640.jpg",
                                        "descriptionurl":"https://commons.wikimedia.org/wiki/File:Tour_Eiffel_Wikimedia_Commons.jpg",
                                        "extmetadata":{
                                            "Artist":{"value":"<a href=\"https://commons.wikimedia.org/wiki/User:Benh\">Benh LIEU SONG</a>"},
                                            "LicenseShortName":{"value":"CC BY-SA 3.0"}
                                        }
                                    }]}}}}
                                    """.trimIndent(),
                                )
                            }
                        }

                        query["generator"] == "geosearch" -> exchange.reply(
                            200,
                            """
                            {"query":{"pages":{
                                "10":{
                                    "title":"7th arrondissement of Paris",
                                    "extract":"The 7th arrondissement of Paris is one of the 20 arrondissements of the capital city of France.",
                                    "fullurl":"https://en.wikipedia.org/wiki/7th_arrondissement_of_Paris"
                                },
                                "11":{
                                    "title":"Eiffel Tower",
                                    "extract":"The Eiffel Tower is a wrought-iron lattice tower on the Champ de Mars in Paris, France.",
                                    "fullurl":"https://en.wikipedia.org/wiki/Eiffel_Tower",
                                    "pageimage":"Tour_Eiffel_Wikimedia_Commons.jpg",
                                    "pageprops":{"wikibase_item":"Q243"}
                                }
                            }}}
                            """.trimIndent(),
                        )

                        else -> exchange.reply(
                            200,
                            """
                            {"query":{"pages":{"99":{
                                "title":"Eiffel Tower",
                                "extract":"The Eiffel Tower is a wrought-iron lattice tower on the Champ de Mars in Paris, France.",
                                "fullurl":"https://en.wikipedia.org/wiki/Eiffel_Tower",
                                "pageimage":"Tour_Eiffel_Wikimedia_Commons.jpg",
                                "pageprops":{"wikibase_item":"Q243"}
                            }}}}
                            """.trimIndent(),
                        )
                    }

                    else -> exchange.reply(404)
                }

                else -> exchange.reply(404)
            }
        }.use { fixture ->
            baseUrl = fixture.url
            MapProviderHttp(clock).use { http ->
                val overpass = OsmOverpassProvider(ProviderEndpoint(fixture.url, ProviderKind.OSM_OVERPASS), http)
                val detailed = overpass.detailWithHints("osm:way:5013364")
                assertEquals("Eiffel Tower", detailed.location.name)
                assertEquals("Mo-Su 09:00-23:45", detailed.location.metadata?.enrichment?.openingHours)
                assertEquals("https://www.toureiffel.paris", detailed.location.metadata?.enrichment?.website)
                assertEquals("+33 892 70 12 39", detailed.location.metadata?.enrichment?.phone)
                assertEquals("Admission fee", detailed.location.metadata?.enrichment?.fee)
                assertEquals("limited", detailed.location.metadata?.enrichment?.wheelchair)
                assertEquals("Q243", detailed.hints.wikidataId)
                assertEquals("fr:Tour Eiffel", detailed.hints.wikipediaTag)

                val endpoints = WikimediaEndpoints(fixture.url, fixture.url, fixture.url)
                val enricher = WikimediaPlaceEnricher(endpoints, http, clock)
                val enriched = enricher.enrich(detailed.location, detailed.hints)
                val info = enriched.metadata?.enrichment
                assertEquals("The Eiffel Tower is a wrought-iron lattice tower on the Champ de Mars in Paris, France.", info?.summary)
                assertEquals("$baseUrl/img/eiffel-640.jpg", info?.imageUrl)
                assertEquals("Benh LIEU SONG / Wikimedia Commons", info?.imageAttribution)
                assertEquals("CC BY-SA 3.0", info?.imageLicense)
                assertEquals("https://commons.wikimedia.org/wiki/File:Tour_Eiffel_Wikimedia_Commons.jpg", info?.imageSourceUrl)
                assertEquals("https://en.wikipedia.org/wiki/Eiffel_Tower", info?.wikipediaUrl)
                assertEquals("Q243", info?.wikidataId)
                // OSM practical details stay intact alongside Wikimedia data.
                assertEquals("Mo-Su 09:00-23:45", info?.openingHours)
                assertEquals("https://www.toureiffel.paris", info?.website)
                assertTrue("Wikipedia" in enriched.metadata?.attribution.orEmpty())
                assertTrue("Wikimedia Commons" in enriched.metadata?.attribution.orEmpty())

                // Second call hits the enricher cache with zero new upstream calls.
                val requestCountAfterFirst = fixture.requests.size
                val cached = enricher.enrich(detailed.location, detailed.hints)
                assertEquals(enriched, cached)
                assertEquals(requestCountAfterFirst, fixture.requests.size)

                // GeoSearch fallback matches exact landmark and ignores administrative parent articles.
                val nearbyMatch = enricher.enrich(
                    app.illuc.backend.itinerary.Location(name = "Eiffel Tower", latitude = 48.85837, longitude = 2.29448),
                    PlaceEnrichmentHints(),
                )
                assertEquals("https://en.wikipedia.org/wiki/Eiffel_Tower", nearbyMatch.metadata?.enrichment?.wikipediaUrl)

                val unrelatedCafe = enricher.enrich(
                    app.illuc.backend.itinerary.Location(name = "Boulangerie Champ", latitude = 48.85837, longitude = 2.29448),
                    PlaceEnrichmentHints(),
                )
                assertNull(unrelatedCafe.metadata?.enrichment)

                // Geoapify provider extracts structured fields and raw OSM tags cleanly.
                val geoapify = GeoapifyProvider(ProviderEndpoint(fixture.url, ProviderKind.GEOAPIFY, "secret-key"), http)
                val geoDetail = geoapify.detailWithHints("geo-123")
                assertEquals("Portuguese, coffee shop", geoDetail.location.metadata?.enrichment?.cuisine)
                assertEquals("yes", geoDetail.location.metadata?.enrichment?.wheelchair)
                assertEquals("Free", geoDetail.location.metadata?.enrichment?.fee)
                assertEquals("Q300338", geoDetail.hints.wikidataId)
                assertEquals("en:A Brasileira", geoDetail.hints.wikipediaTag)
            }
        }
    }

    @Test
    fun `landmark name matching accepts diacritic and parenthetical variants while rejecting unrelated places`() {
        assertTrue(WikimediaPlaceEnricher.matchesLandmarkName("Clérigos Tower", "Clerigos Tower"))
        assertTrue(WikimediaPlaceEnricher.matchesLandmarkName("Clérigos Church", "Clérigos Church (Porto)"))
        assertTrue(WikimediaPlaceEnricher.matchesLandmarkName("Louvre", "Louvre Museum"))
        assertTrue(WikimediaPlaceEnricher.matchesLandmarkName("Sagrada Família", "Sagrada Familia"))
        assertFalse(WikimediaPlaceEnricher.matchesLandmarkName("Cafe Central", "Vienna"))
        assertFalse(WikimediaPlaceEnricher.matchesLandmarkName("Pastéis de Belém", "Belém, Lisbon"))
        assertFalse(WikimediaPlaceEnricher.matchesLandmarkName("Random Museum", "Louvre Museum"))
        assertFalse(WikimediaPlaceEnricher.matchesLandmarkName("Boulangerie Champ", "7th arrondissement of Paris"))
        assertTrue(WikimediaPlaceEnricher.isNonPlaceArticleTitle("WQXR-FM"))
        assertTrue(WikimediaPlaceEnricher.isNonPlaceArticleTitle("1945 Empire State Building B-25 crash"))
        assertTrue(WikimediaPlaceEnricher.isNonPlaceArticleTitle("2012 Empire State Building shooting"))
        assertFalse(WikimediaPlaceEnricher.isNonPlaceArticleTitle("Empire State Building"))
    }

    @Test
    fun `wikimedia search prefers exact co-located landmark over incident pages and supports nearby aliases and thumb host`() = runBlocking {
        val clock = MapTestClock()
        MapProviderFixture { exchange, query ->
            when {
                exchange.requestURI.path == "/w/api.php" && query["generator"] == "search" -> {
                    val term = query["gsrsearch"].orEmpty()
                    when {
                        term.contains("Empire State") -> exchange.reply(
                            200,
                            """
                            {"query":{"pages":{
                                "1":{"title":"1945 Empire State Building B-25 crash","extract":"Crash event.","fullurl":"https://en.wikipedia.org/wiki/1945_crash","coordinates":[{"lat":40.7486,"lon":-73.9855}]},
                                "2":{"title":"Empire State Building","extract":"The Empire State Building is a 102-story Art Deco skyscraper in Midtown Manhattan.","fullurl":"https://en.wikipedia.org/wiki/Empire_State_Building","thumbnail":{"source":"https://thumb.wikimedia.org/wikipedia/commons/thumb/e/e1/ESB.jpg/640px-ESB.jpg"},"pageprops":{"wikibase_item":"Q9188"},"coordinates":[{"lat":40.7483,"lon":-73.9856}]}
                            }}}
                            """.trimIndent(),
                        )

                        term == "MoMA" -> exchange.reply(
                            200,
                            """
                            {"query":{"pages":{
                                "3":{"title":"Museum of Modern Art","extract":"The Museum of Modern Art is an art museum in Midtown Manhattan, New York City.","fullurl":"https://en.wikipedia.org/wiki/Museum_of_Modern_Art","thumbnail":{"source":"https://upload.wikimedia.org/wikipedia/commons/thumb/m/m1/MoMA.jpg/640px-MoMA.jpg"},"pageprops":{"wikibase_item":"Q188740"},"coordinates":[{"lat":40.7617,"lon":-73.9775}]}
                            }}}
                            """.trimIndent(),
                        )

                        else -> exchange.reply(200, """{"query":{"pages":{}}}""")
                    }
                }

                exchange.requestURI.path == "/w/api.php" -> exchange.reply(200, """{"query":{"pages":{}}}""")

                else -> exchange.reply(404)
            }
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val enricher = WikimediaPlaceEnricher(WikimediaEndpoints(fixture.url, fixture.url, fixture.url), http, clock)
                val esb = enricher.enrich(
                    app.illuc.backend.itinerary.Location(name = "Empire State Building", latitude = 40.7484, longitude = -73.9857),
                )
                assertEquals("Q9188", esb.metadata?.enrichment?.wikidataId)
                assertEquals(
                    "https://thumb.wikimedia.org/wikipedia/commons/thumb/e/e1/ESB.jpg/640px-ESB.jpg",
                    esb.metadata?.enrichment?.imageUrl,
                )

                val moma = enricher.enrich(
                    app.illuc.backend.itinerary.Location(name = "MoMA", latitude = 40.7614, longitude = -73.9776),
                )
                assertEquals("Q188740", moma.metadata?.enrichment?.wikidataId)
                assertEquals("https://en.wikipedia.org/wiki/Museum_of_Modern_Art", moma.metadata?.enrichment?.wikipediaUrl)
            }
        }
    }

    @Test
    fun `wikimedia enrichment degrades gracefully when upstream errors`() = runBlocking {
        val clock = MapTestClock()
        MapProviderFixture { exchange, _ ->
            exchange.reply(503, "unavailable")
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val enricher = WikimediaPlaceEnricher(WikimediaEndpoints(fixture.url, fixture.url, fixture.url), http, clock)
                val base = app.illuc.backend.itinerary.Location(
                    name = "Eiffel Tower",
                    latitude = 48.85837,
                    longitude = 2.29448,
                    metadata = app.illuc.backend.maps.LocationMetadata(
                        source = "osm",
                        sourceId = "osm:way:5013364",
                        enrichment = app.illuc.backend.maps.PlaceEnrichment(openingHours = "Mo-Su 09:00-23:45"),
                    ),
                )
                val result = enricher.enrich(base, PlaceEnrichmentHints(wikidataId = "Q243"))
                assertEquals(base, result)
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

    @Test
    fun `motis transit provider ranks low-transfer itineraries, decodes polylines, shifts far dates, and caches`() = runBlocking {
        val clock = MapTestClock()
        var returnEmpty = false
        val motisPayload = """
            {
                "itineraries": [
                    {
                        "duration": 960,
                        "transfers": 2,
                        "legs": [
                            {
                                "mode": "BUS",
                                "duration": 10,
                                "routeShortName": "M55",
                                "routeColor": "6cbe45",
                                "routeTextColor": "ffffff",
                                "from": {"name": "Stop A", "lat": 40.7484, "lon": -73.9857},
                                "to": {"name": "Stop B", "lat": 40.7490, "lon": -73.9850},
                                "intermediateStops": []
                            },
                            {
                                "mode": "SUBWAY",
                                "duration": 240,
                                "routeShortName": "D",
                                "from": {"name": "34 St", "lat": 40.7497, "lon": -73.9878},
                                "to": {"name": "47-50 Sts", "lat": 40.7586, "lon": -73.9813},
                                "intermediateStops": [{}]
                            },
                            {
                                "mode": "BUS",
                                "duration": 20,
                                "routeShortName": "M5",
                                "from": {"name": "Stop C", "lat": 40.7590, "lon": -73.9810},
                                "to": {"name": "Stop D", "lat": 40.7614, "lon": -73.9776},
                                "intermediateStops": []
                            }
                        ]
                    },
                    {
                        "duration": 1080,
                        "transfers": 0,
                        "legs": [
                            {
                                "mode": "WALK",
                                "duration": 240,
                                "distance": 260.0,
                                "from": {"name": "START", "lat": 40.7484, "lon": -73.9857},
                                "to": {"name": "34 St-Herald Sq", "lat": 40.7497, "lon": -73.9878},
                                "legGeometry": {"points": "", "precision": 7, "length": 0}
                            },
                            {
                                "mode": "SUBWAY",
                                "duration": 360,
                                "routeShortName": "D",
                                "routeColor": "eb6800",
                                "routeTextColor": "ffffff",
                                "headsign": "Norwood-205 St",
                                "agencyName": "MTA New York City Transit",
                                "from": {"name": "34 St-Herald Sq", "lat": 40.7497, "lon": -73.9878},
                                "to": {"name": "47-50 Sts-Rockefeller Ctr", "lat": 40.7586, "lon": -73.9813},
                                "intermediateStops": [{"name": "42 St-Bryant Pk"}],
                                "legGeometry": {"points": "_p~iF~ps|U_ulLnnqC", "precision": 5, "length": 2}
                            },
                            {
                                "mode": "WALK",
                                "duration": 480,
                                "distance": 420.0,
                                "from": {"name": "47-50 Sts-Rockefeller Ctr", "lat": 40.7586, "lon": -73.9813},
                                "to": {"name": "END", "lat": 40.7614, "lon": -73.9776},
                                "legGeometry": {"points": "", "precision": 7, "length": 0}
                            }
                        ]
                    }
                ]
            }
        """.trimIndent()

        MapProviderFixture { exchange, _ ->
            when (exchange.requestURI.path) {
                "/api/v1/plan" -> {
                    if (returnEmpty) {
                        exchange.reply(200, """{"itineraries":[]}""")
                    } else {
                        exchange.reply(200, motisPayload)
                    }
                }

                else -> exchange.reply(404)
            }
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val provider = MotisTransitProvider(
                    ProviderEndpoint(fixture.url, ProviderKind.TRANSITOUS),
                    http,
                    clock,
                )

                val farQuery = TransitRouteQuery(
                    from = Coordinates(40.74841, -73.98572),
                    to = Coordinates(40.76144, -73.97763),
                    departureDate = java.time.LocalDate.of(2026, 7, 15),
                    departureTime = java.time.LocalTime.of(10, 18),
                    timeZone = ZoneId.of("America/New_York"),
                )
                val preview = provider.preview(farQuery)
                assertEquals(TransitScheduleType.TYPICAL, preview.scheduleType)
                assertEquals(1080.0, preview.durationSeconds)
                assertEquals(720.0, preview.walkingDurationSeconds)
                assertEquals(680.0, preview.walkingDistanceMeters)
                assertEquals(0, preview.transfers)
                assertEquals(3, preview.legs.size)
                assertEquals(TransitLegMode.WALK, preview.legs[0].mode)
                assertNull(preview.legs[0].fromName)
                assertEquals("34 St-Herald Sq", preview.legs[0].toName)
                val subway = preview.legs[1]
                assertEquals(TransitLegMode.SUBWAY, subway.mode)
                assertEquals("D", subway.line)
                assertEquals("#EB6800", subway.lineColor)
                assertEquals("#FFFFFF", subway.lineTextColor)
                assertEquals(2, subway.stopCount)
                assertEquals("Norwood-205 St", subway.headsign)
                assertEquals(listOf("Transitous", "© OpenStreetMap contributors"), preview.attribution)
                assertEquals(3, preview.geometry.coordinates.size)

                // Repeat query in same 30-min bucket and 4-decimal coord hits memory cache.
                val cached = provider.preview(
                    farQuery.copy(
                        from = Coordinates(40.74843, -73.98571),
                        departureTime = java.time.LocalTime.of(10, 25),
                    ),
                )
                assertEquals(preview, cached)
                assertEquals(1, fixture.requests.size)

                // Empty itineraries yields 422 route_not_found.
                returnEmpty = true
                val missing = assertFailsWith<MapsException> {
                    provider.preview(
                        TransitRouteQuery(
                            from = Coordinates(38.71, -9.14),
                            to = Coordinates(38.73, -9.13),
                            departureDate = java.time.LocalDate.of(2026, 1, 2),
                            departureTime = java.time.LocalTime.of(9, 0),
                            timeZone = ZoneId.of("Europe/Lisbon"),
                        ),
                    )
                }
                assertEquals(HttpStatusCode.UnprocessableEntity, missing.status)
                assertEquals("route_not_found", missing.code)
            }
        }
    }

    @Test
    fun `overpass and wikimedia discover viewport landmarks ranked by sitelinks with p18 fallback, filtering, and caching`() = runBlocking {
        val clock = MapTestClock()
        var baseUrl = ""
        var overpassHits = 0
        var emptyOverpass = false

        MapProviderFixture { exchange, query ->
            when (exchange.requestURI.path) {
                "/api/interpreter" -> {
                    overpassHits += 1
                    if (emptyOverpass) {
                        exchange.reply(200, """{"elements":[]}""")
                    } else {
                        exchange.reply(
                            200,
                            """
                            {"elements":[
                                {"type":"way","id":101,"center":{"lat":40.7580,"lon":-73.9855},"tags":{"name":"Times Square","place":"square","tourism":"attraction","wikidata":"Q11259","wikipedia":"en:Times Square"}},
                                {"type":"way","id":102,"center":{"lat":40.7127,"lon":-74.0134},"tags":{"name":"One World Trade Center","building":"commercial","height":"417","tourism":"attraction","wikidata":"Q11245","wikipedia":"en:One World Trade Center"}},
                                {"type":"node","id":103,"lat":40.7538,"lon":-74.0009,"tags":{"name":"Edge","tourism":"viewpoint","wikidata":"Q118976798"}},
                                {"type":"way","id":104,"center":{"lat":40.7336,"lon":-74.0027},"tags":{"name":"Greenwich Village","historic":"district","wikidata":"Q205380"}},
                                {"type":"node","id":105,"lat":40.7610,"lon":-73.9750,"tags":{"name":"Mislinked Statue","historic":"monument","wikidata":"Q34836"}}
                            ]}
                            """.trimIndent(),
                        )
                    }
                }

                "/w/api.php" -> when {
                    query["action"] == "wbgetentities" -> exchange.reply(
                        200,
                        """
                        {"entities":{
                            "Q11259":{"labels":{"en":{"value":"Times Square"}},"descriptions":{"en":{"value":"major commercial intersection and square in Midtown Manhattan"}},"sitelinks":{"enwiki":{"title":"Times Square"},"frwiki":{"title":"Times Square"},"dewiki":{"title":"Times Square"},"eswiki":{"title":"Times Square"},"ptwiki":{"title":"Times Square"}}},
                            "Q11245":{"labels":{"en":{"value":"One World Trade Center"}},"descriptions":{"en":{"value":"supertall skyscraper in Lower Manhattan, New York City"}},"sitelinks":{"enwiki":{"title":"One World Trade Center"},"frwiki":{"title":"One World Trade Center"},"dewiki":{"title":"One World Trade Center"},"eswiki":{"title":"One World Trade Center"},"ptwiki":{"title":"One World Trade Center"},"itwiki":{"title":"One World Trade Center"}}},
                            "Q118976798":{"labels":{"en":{"value":"Edge"}},"descriptions":{"en":{"value":"observation deck at 30 Hudson Yards in New York City"}},"sitelinks":{"enwiki":{"title":"Edge (observation deck)"},"frwiki":{"title":"Edge"}}},
                            "Q205380":{"labels":{"en":{"value":"Greenwich Village"}},"descriptions":{"en":{"value":"neighborhood in Manhattan, New York City"}},"sitelinks":{"enwiki":{"title":"Greenwich Village"},"frwiki":{"title":"a"},"dewiki":{"title":"b"},"eswiki":{"title":"c"},"ptwiki":{"title":"d"},"itwiki":{"title":"e"},"ruwiki":{"title":"f"}}},
                            "Q34836":{"labels":{"en":{"value":"Ulysses S. Grant"}},"descriptions":{"en":{"value":"18th president of the United States"}},"sitelinks":{"enwiki":{"title":"Ulysses S. Grant"},"frwiki":{"title":"a"},"dewiki":{"title":"b"},"eswiki":{"title":"c"},"ptwiki":{"title":"d"},"itwiki":{"title":"e"},"ruwiki":{"title":"f"},"jawiki":{"title":"g"}}}
                        }}
                        """.trimIndent(),
                    )

                    query["action"] == "wbgetclaims" && query["entity"] == "Q11245" -> exchange.reply(
                        200,
                        """{"claims":{"P18":[{"mainsnak":{"datavalue":{"value":"One_World_Trade_Center_Photo.jpg"}}}]}}""",
                    )

                    query["action"] == "wbgetclaims" && query["entity"] == "Q118976798" -> exchange.reply(
                        200,
                        """{"claims":{"P18":[{"mainsnak":{"datavalue":{"value":"Edge_Hudson_Yards.jpg"}}}]}}""",
                    )

                    query["prop"]?.contains("imageinfo") == true -> exchange.reply(
                        200,
                        """
                        {"query":{"pages":{
                            "1":{"title":"File:Times Square Night.jpg","imageinfo":[{"mime":"image/jpeg","thumburl":"$baseUrl/img/times-square.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:Times_Square_Night.jpg","extmetadata":{"Artist":{"value":"Alice"},"LicenseShortName":{"value":"CC BY-SA 4.0"}}}]},
                            "2":{"title":"File:One World Trade Center Photo.jpg","imageinfo":[{"mime":"image/jpeg","thumburl":"$baseUrl/img/owtc.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:One_World_Trade_Center_Photo.jpg","extmetadata":{"Artist":{"value":"Bob"},"LicenseShortName":{"value":"CC BY 4.0"}}}]},
                            "3":{"title":"File:Edge Hudson Yards.jpg","imageinfo":[{"mime":"image/jpeg","thumburl":"$baseUrl/img/edge.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:Edge_Hudson_Yards.jpg","extmetadata":{"Artist":{"value":"Carol"},"LicenseShortName":{"value":"CC BY-SA 4.0"}}}]}
                        }}}
                        """.trimIndent(),
                    )

                    query["generator"] == "geosearch" -> exchange.reply(
                        200,
                        """
                        {"query":{"pages":{
                            "10":{"title":"Times Square","fullurl":"https://en.wikipedia.org/wiki/Times_Square","pageimage":"Times_Square_Night.jpg","thumbnail":{"source":"$baseUrl/img/times-square.jpg"},"pageprops":{"wikibase_item":"Q11259"},"coordinates":[{"lat":40.7580,"lon":-73.9855}]}
                        }}}
                        """.trimIndent(),
                    )

                    else -> exchange.reply(
                        200,
                        """
                        {"query":{"pages":{
                            "1":{"title":"Times Square","fullurl":"https://en.wikipedia.org/wiki/Times_Square","pageimage":"Times_Square_Night.jpg","thumbnail":{"source":"$baseUrl/img/times-square.jpg"},"pageprops":{"wikibase_item":"Q11259"},"coordinates":[{"lat":40.7580,"lon":-73.9855}]},
                            "2":{"title":"One World Trade Center","fullurl":"https://en.wikipedia.org/wiki/One_World_Trade_Center","pageimage":"One_WTC_logo.svg","thumbnail":{"source":"$baseUrl/img/logo.svg"},"pageprops":{"wikibase_item":"Q11245"},"coordinates":[{"lat":40.7127,"lon":-74.0134}]},
                            "3":{"title":"Edge (observation deck)","fullurl":"https://en.wikipedia.org/wiki/Edge_(observation_deck)","pageprops":{"wikibase_item":"Q118976798"},"coordinates":[{"lat":40.7538,"lon":-74.0009}]}
                        }}}
                        """.trimIndent(),
                    )
                }

                else -> exchange.reply(404)
            }
        }.use { fixture ->
            baseUrl = fixture.url
            MapProviderHttp(clock).use { http ->
                val overpass = OsmOverpassProvider(ProviderEndpoint(fixture.url, ProviderKind.OSM_OVERPASS), http)
                val enricher = WikimediaPlaceEnricher(
                    WikimediaEndpoints(fixture.url, fixture.url, fixture.url),
                    http,
                    clock,
                )
                val bounds = PlaceArea.Bounds(west = -74.02, south = 40.70, east = -73.95, north = 40.79)
                val landmarks = enricher.discoverLandmarks(bounds, limit = 16) { overpass.discoverLandmarkCandidates(it) }

                // Ordered by sitelink count + attraction bonus: One WTC (6+8=14), Times Square (5+8+4=17 -> #1!), Edge (2+8=10).
                // Neighborhood (Greenwich Village) and person (Ulysses S. Grant) are excluded.
                assertEquals(listOf("Times Square", "One World Trade Center", "Edge"), landmarks.map { it.name })
                assertEquals("$baseUrl/img/times-square.jpg", landmarks[0].metadata?.enrichment?.imageUrl)
                // One WTC rejected One_WTC_logo.svg and resolved its Wikidata P18 photo via Commons batch.
                assertEquals("$baseUrl/img/owtc.jpg", landmarks[1].metadata?.enrichment?.imageUrl)
                assertEquals("Bob / Wikimedia Commons", landmarks[1].metadata?.enrichment?.imageAttribution)
                assertEquals("CC BY 4.0", landmarks[1].metadata?.enrichment?.imageLicense)
                assertEquals("Q11245", landmarks[1].metadata?.enrichment?.wikidataId)
                assertEquals("$baseUrl/img/edge.jpg", landmarks[2].metadata?.enrichment?.imageUrl)
                assertEquals(1, overpassHits)

                // Slightly panned bounds within the same quantized 0.02-deg cell hit the landmark cache.
                val cached = enricher.discoverLandmarks(
                    PlaceArea.Bounds(west = -74.019, south = 40.701, east = -73.951, north = 40.789),
                    limit = 2,
                ) { overpass.discoverLandmarkCandidates(it) }
                assertEquals(listOf("Times Square", "One World Trade Center"), cached.map { it.name })
                assertEquals(1, overpassHits)

                // When Overpass returns no candidates on a new viewport, falls back to Wikipedia geosearch.
                emptyOverpass = true
                val fallback = enricher.discoverLandmarks(
                    PlaceArea.Bounds(west = -74.05, south = 40.72, east = -73.96, north = 40.80),
                    limit = 8,
                ) { overpass.discoverLandmarkCandidates(it) }
                assertEquals(listOf("Times Square"), fallback.map { it.name })
                assertEquals("$baseUrl/img/times-square.jpg", fallback[0].metadata?.enrichment?.imageUrl)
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
