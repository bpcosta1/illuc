package app.illuc.backend.explore

import app.illuc.backend.MapProviderFixture
import app.illuc.backend.MapTestClock
import app.illuc.backend.maps.Coordinates
import app.illuc.backend.maps.MapConfig
import app.illuc.backend.maps.MapProviderHttp
import app.illuc.backend.maps.MapService
import app.illuc.backend.reply
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class MapServiceExploreDiscoveryTest {
    @Test
    fun `explore uses diverse configured place lookups and reuses bounded provider cache`() {
        val requests = mutableListOf<Map<String, String>>()
        val clock = MapTestClock()
        MapProviderFixture { exchange, query ->
            requests += query
            val name = if (query["categories"] == "catering") "Cafe Near" else "Riverside Park"
            val category = if (query["categories"] == "catering") "catering.cafe" else "leisure.park"
            exchange.reply(200, feature(name, category, "fixture:${requests.size}"))
        }.use { fixture ->
            val config = localPlacesConfig(fixture.url)
            val http = MapProviderHttp(clock)
            MapService(config, trips = null, clock = clock, http = http).use { maps ->
                val sessionId = UUID.randomUUID()
                val first = kotlinx.coroutines.runBlocking {
                    maps.discoverExplorePlaces(Coordinates(38.7223, -9.1393), sessionId)
                }
                val second = kotlinx.coroutines.runBlocking {
                    maps.discoverExplorePlaces(Coordinates(38.7224, -9.1394), sessionId)
                }

                assertFalse(first.partial)
                assertEquals(setOf("Cafe Near", "Riverside Park"), first.places.map { it.name }.toSet())
                assertEquals(first.places, second.places)
                assertEquals(2, requests.size)
                assertTrue(requests.any { it["categories"] == "catering" })
            }
        }
    }

    @Test
    fun `provider outages return a partial empty discovery result`() {
        val clock = MapTestClock()
        MapProviderFixture { exchange, _ -> exchange.reply(502, "private upstream failure") }.use { fixture ->
            val http = MapProviderHttp(clock)
            MapService(localPlacesConfig(fixture.url), trips = null, clock = clock, http = http).use { maps ->
                val result = kotlinx.coroutines.runBlocking {
                    maps.discoverExplorePlaces(Coordinates(38.7223, -9.1393), UUID.randomUUID())
                }

                assertTrue(result.partial)
                assertTrue(result.places.isEmpty())
            }
        }
    }

    private fun localPlacesConfig(baseUrl: String): MapConfig = MapConfig.fromEnv(
        mapOf(
            "ILLUC_MAP_STYLE_MODE" to "disabled",
            "ILLUC_MAP_GEOCODER" to "disabled",
            "ILLUC_MAP_PLACES" to "local",
            "ILLUC_MAP_LOCAL_PLACES_URL" to baseUrl,
            "ILLUC_MAP_ROUTER" to "disabled",
            "ILLUC_MAP_TRANSIT" to "disabled",
            "ILLUC_MAP_ENRICHMENT" to "disabled",
        ),
    )

    private fun feature(name: String, category: String, sourceId: String) = """
            {"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[-9.14,38.72]},"properties":{"lon":-9.14,"lat":38.72,"name":"$name","place_id":"$sourceId","categories":["$category"],"datasource":{"attribution":"Fixture attribution"}}}]}
    """.trimIndent()
}
