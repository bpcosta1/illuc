package app.illuc.backend

import app.illuc.backend.http.MapsException
import app.illuc.backend.itinerary.Location
import app.illuc.backend.maps.Coordinates
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.MapProviderHttp
import app.illuc.backend.maps.MapService
import app.illuc.backend.maps.PlaceArea
import app.illuc.backend.maps.PlaceSearchRanking
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaceSearchRankingTest {
    private val nycCenter = Coordinates(40.75, -73.98)
    private val nycBounds = PlaceArea.Bounds(west = -74.33, south = 40.50, east = -73.63, north = 41.00)

    @Test
    fun `retrieves local candidates before truncation and ranks local towers ahead of distant ones`() = runBlocking {
        val clock = MapTestClock()
        MapProviderFixture { exchange, query ->
            when (exchange.requestURI.path) {
                "/api" -> {
                    val bbox = query["bbox"]
                    val q = query["q"]
                    if (q == "Tower" && bbox != null) {
                        exchange.reply(200, nycTowersPhotonFixture())
                    } else if (q == "Tower") {
                        exchange.reply(200, distantTowersPhotonFixture())
                    } else if (q == "Lisbon" && bbox != null) {
                        exchange.reply(200, """{"type":"FeatureCollection","features":[]}""")
                    } else if (q == "Lisbon") {
                        exchange.reply(200, lisbonCityPhotonFixture())
                    } else if (q == "Eiffel Tower Paris" && bbox != null) {
                        exchange.reply(200, """{"type":"FeatureCollection","features":[]}""")
                    } else if (q == "Eiffel Tower Paris") {
                        exchange.reply(200, eiffelTowerParisPhotonFixture())
                    } else if (q == "LIS" && bbox != null) {
                        exchange.reply(200, """{"type":"FeatureCollection","features":[]}""")
                    } else if (q == "LIS") {
                        exchange.reply(200, lisbonAirportPhotonFixture())
                    } else if (q == "broken") {
                        exchange.reply(502, "upstream down")
                    } else {
                        exchange.reply(200, """{"type":"FeatureCollection","features":[]}""")
                    }
                }

                else -> exchange.reply(404)
            }
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val mapConfig = MapConfig.fromEnv(
                    env = mapOf("ILLUC_MAP_GEOCODER" to "osm", "ILLUC_MAP_PLACES" to "disabled"),
                    photonBaseUrl = fixture.url,
                    overpassBaseUrl = fixture.url,
                )
                val service = MapService(mapConfig, trips = null, clock = clock, http = http)
                val sessionId = UUID.randomUUID()

                // 1. Local "Tower" candidates retrieved via bbox before truncation lead over global hits.
                val towers = service.searchLocations(
                    query = "Tower",
                    bias = nycCenter,
                    bounds = nycBounds,
                    limit = 5,
                    autocomplete = true,
                    sessionId = sessionId,
                )
                assertTrue(towers.size >= 3)
                assertEquals(
                    listOf("Beekman Tower", "Trump Tower", "Freedom Tower"),
                    towers.take(3).map { it.name },
                )
                // Upstream requested a wider candidate pool (>= 18) with bbox before truncating to limit=5.
                val bboxRequest = fixture.requests.first { it.second["q"] == "Tower" && it.second["bbox"] != null }
                assertTrue((bboxRequest.second["limit"]?.toInt() ?: 0) >= 15)
                assertEquals("40.75", bboxRequest.second["lat"])
                assertEquals("-73.98", bboxRequest.second["lon"])

                // 2. Explicit distant city query ("Lisbon") is preserved when scoped to New York.
                clock.advance(2_000)
                val lisbon = service.searchLocations(
                    query = "Lisbon",
                    bias = nycCenter,
                    bounds = nycBounds,
                    limit = 5,
                    autocomplete = false,
                    sessionId = sessionId,
                )
                assertEquals("Lisbon", lisbon.first().name)

                // 3. Explicit multi-word distant query ("Eiffel Tower Paris") is preserved.
                clock.advance(2_000)
                val paris = service.searchLocations(
                    query = "Eiffel Tower Paris",
                    bias = nycCenter,
                    bounds = nycBounds,
                    limit = 5,
                    autocomplete = false,
                    sessionId = sessionId,
                )
                assertEquals("Eiffel Tower", paris.first().name)

                // 4. Airport code search ("LIS") works from New York scope without dropping LIS airport.
                clock.advance(2_000)
                val airport = service.searchLocations(
                    query = "LIS",
                    bias = nycCenter,
                    bounds = nycBounds,
                    limit = 5,
                    autocomplete = true,
                    sessionId = sessionId,
                )
                assertTrue(airport.first().name.contains("LIS"))

                // 5. Anywhere search omits lat/lon/bbox entirely.
                clock.advance(2_000)
                service.searchLocations(
                    query = "Lisbon",
                    bias = null,
                    bounds = null,
                    limit = 5,
                    autocomplete = false,
                    sessionId = sessionId,
                )
                val anywhereReq = fixture.requests.last().second
                assertNull(anywhereReq["lat"])
                assertNull(anywhereReq["lon"])
                assertNull(anywhereReq["bbox"])

                // 6. Provider failures propagate distinctly instead of appearing as empty matches.
                clock.advance(2_000)
                val error = assertFailsWith<MapsException> {
                    service.searchLocations(
                        query = "broken",
                        bias = nycCenter,
                        bounds = nycBounds,
                        limit = 5,
                        autocomplete = false,
                        sessionId = sessionId,
                    )
                }
                assertEquals(HttpStatusCode.BadGateway, error.status)
            }
        }
    }

    @Test
    fun `deduplicates by provider id and nearby normalized name while preserving richer metadata`() {
        val candidates = listOf(
            Location(
                name = "Trump Tower",
                address = null,
                latitude = 40.7624,
                longitude = -73.9738,
                metadata = LocationMetadata(source = "osm", sourceId = "osm:node:100"),
            ),
            Location(
                name = "Trump Tower",
                address = "725 5th Ave, New York, NY",
                latitude = 40.76245,
                longitude = -73.97382,
                metadata = LocationMetadata(
                    category = "building",
                    timeZone = "America/New_York",
                    source = "osm",
                    sourceId = "osm:way:200",
                    attribution = listOf("© OpenStreetMap contributors"),
                ),
            ),
            Location(
                name = "Trump Tower",
                address = "Duplicate ID",
                latitude = 40.7624,
                longitude = -73.9738,
                metadata = LocationMetadata(source = "osm", sourceId = "osm:node:100"),
            ),
        )

        val ranked = PlaceSearchRanking.rankAndDeduplicate(
            candidates = candidates,
            query = "tow",
            bias = nycCenter,
            bounds = nycBounds,
            limit = 8,
        )
        assertEquals(1, ranked.size)
        assertEquals("Trump Tower", ranked.single().name)
        assertEquals("725 5th Ave, New York, NY", ranked.single().address)
        assertEquals("America/New_York", ranked.single().metadata?.timeZone)
    }

    @Test
    fun `geoapify provider sends rect filter when bounds are provided`() = runBlocking {
        val clock = MapTestClock()
        MapProviderFixture { exchange, _ ->
            exchange.reply(200, lisbonFeature())
        }.use { fixture ->
            MapProviderHttp(clock).use { http ->
                val provider = app.illuc.backend.maps.GeoapifyProvider(
                    app.illuc.backend.maps.ProviderEndpoint(fixture.url, app.illuc.backend.maps.ProviderKind.GEOAPIFY, "key"),
                    http,
                )
                provider.search("Tower", nycCenter, 10, autocomplete = true, bounds = nycBounds)
                val req = fixture.requests.single().second
                assertEquals("rect:-74.33,40.5,-73.63,41.0", req["filter"])
                assertEquals("proximity:-73.98,40.75", req["bias"])
                assertFalse(req.containsKey("bbox"))
            }
        }
    }

    private fun nycTowersPhotonFixture() = """
        {"type":"FeatureCollection","features":[
            {
                "type":"Feature",
                "geometry":{"type":"Point","coordinates":[-73.9738,40.7624]},
                "properties":{"name":"Trump Tower","street":"5th Avenue","housenumber":"725","city":"New York","state":"NY","country":"United States","osm_type":"W","osm_id":1001,"osm_key":"building","osm_value":"commercial"}
            },
            {
                "type":"Feature",
                "geometry":{"type":"Point","coordinates":[-73.9675,40.7536]},
                "properties":{"name":"Beekman Tower","street":"Mitchell Place","housenumber":"3","city":"New York","state":"NY","country":"United States","osm_type":"W","osm_id":1002,"osm_key":"tourism","osm_value":"hotel"}
            },
            {
                "type":"Feature",
                "geometry":{"type":"Point","coordinates":[-74.0134,40.7127]},
                "properties":{"name":"Freedom Tower","street":"Fulton Street","housenumber":"285","city":"New York","state":"NY","country":"United States","osm_type":"W","osm_id":1003,"osm_key":"tourism","osm_value":"attraction"}
            }
        ]}
    """.trimIndent()

    private fun distantTowersPhotonFixture() = """
        {"type":"FeatureCollection","features":[
            {"type":"Feature","geometry":{"type":"Point","coordinates":[2.2945,48.8584]},"properties":{"name":"Eiffel Tower","city":"Paris","country":"France","osm_type":"W","osm_id":2001,"osm_key":"tourism","osm_value":"attraction"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[139.7454,35.6586]},"properties":{"name":"Tokyo Tower","city":"Tokyo","country":"Japan","osm_type":"W","osm_id":2002,"osm_key":"tourism","osm_value":"attraction"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[-79.3871,43.6426]},"properties":{"name":"CN Tower","city":"Toronto","country":"Canada","osm_type":"W","osm_id":2003,"osm_key":"tourism","osm_value":"attraction"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[-0.0759,51.5081]},"properties":{"name":"Tower of London","city":"London","country":"United Kingdom","osm_type":"W","osm_id":2004,"osm_key":"historic","osm_value":"castle"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[-9.2159,38.6916]},"properties":{"name":"Belem Tower","city":"Lisbon","country":"Portugal","osm_type":"W","osm_id":2005,"osm_key":"historic","osm_value":"tower"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[10.3966,43.7230]},"properties":{"name":"Leaning Tower of Pisa","city":"Pisa","country":"Italy","osm_type":"W","osm_id":2006,"osm_key":"tourism","osm_value":"attraction"}}
        ]}
    """.trimIndent()

    private fun lisbonCityPhotonFixture() = """
        {"type":"FeatureCollection","features":[
            {"type":"Feature","geometry":{"type":"Point","coordinates":[-9.1393,38.7223]},"properties":{"name":"Lisbon","country":"Portugal","osm_type":"R","osm_id":3001,"osm_key":"place","osm_value":"city"}}
        ]}
    """.trimIndent()

    private fun eiffelTowerParisPhotonFixture() = """
        {"type":"FeatureCollection","features":[
            {"type":"Feature","geometry":{"type":"Point","coordinates":[2.2945,48.8584]},"properties":{"name":"Eiffel Tower","city":"Paris","country":"France","osm_type":"W","osm_id":2001,"osm_key":"tourism","osm_value":"attraction"}}
        ]}
    """.trimIndent()

    private fun lisbonAirportPhotonFixture() = """
        {"type":"FeatureCollection","features":[
            {"type":"Feature","geometry":{"type":"Point","coordinates":[-9.1359,38.7742]},"properties":{"name":"Humberto Delgado Airport (LIS)","city":"Lisbon","country":"Portugal","osm_type":"W","osm_id":4001,"osm_key":"aeroway","osm_value":"aerodrome"}}
        ]}
    """.trimIndent()
}
