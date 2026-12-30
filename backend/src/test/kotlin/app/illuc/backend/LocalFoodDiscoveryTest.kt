package app.illuc.backend

import app.illuc.backend.maps.Coordinates
import app.illuc.backend.maps.MapProviderHttp
import app.illuc.backend.maps.OsmOverpassProvider
import app.illuc.backend.maps.PlaceArea
import app.illuc.backend.maps.PlaceCategory
import app.illuc.backend.maps.ProviderEndpoint
import app.illuc.backend.maps.ProviderKind
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalFoodDiscoveryTest {
    @Test
    fun `explore requests only named activities and food in a single Overpass call`() = runBlocking {
        val bodies = CopyOnWriteArrayList<String>()
        MapProviderFixture { exchange, _ ->
            val raw = exchange.requestBody.readAllBytes().toString(UTF_8)
            bodies.add(URLDecoder.decode(raw.substringAfter("data="), UTF_8))
            exchange.reply(200, overpassElementsFixture())
        }.use { fixture ->
            MapProviderHttp(MapTestClock()).use { http ->
                val provider = OsmOverpassProvider(ProviderEndpoint(fixture.url, ProviderKind.OSM_OVERPASS), http)
                val response = provider.explore(PlaceArea.Circle(Coordinates(41.146, -8.605), 1200))
                assertEquals(2, response.places.size)
                val query = bodies.single()
                assertFalse("""nwr["name"]""" in query)
                assertTrue(listOf("museum", "park", "marketplace", "Café Santiago").all { it in query })
            }
        }
    }

    @Test
    fun `one area lookup prioritizes local guide names and preserves explicit search terms`() = runBlocking {
        val bodies = CopyOnWriteArrayList<String>()
        val porto = PlaceArea.Circle(Coordinates(41.146, -8.605), 1200)
        MapProviderFixture { exchange, _ ->
            val raw = exchange.requestBody.readAllBytes().toString(UTF_8)
            bodies.add(URLDecoder.decode(raw.substringAfter("data="), UTF_8))
            exchange.reply(200, """{"elements":[]}""")
        }.use { fixture ->
            MapProviderHttp(MapTestClock()).use { http ->
                val provider = OsmOverpassProvider(ProviderEndpoint(fixture.url, ProviderKind.OSM_OVERPASS), http)
                assertTrue(provider.places(PlaceCategory.FOOD, null, porto, 10).isEmpty())
                val areaQuery = bodies.single()
                assertTrue("Café Santiago" in areaQuery.substringBefore("out center tags"))
                assertTrue("marketplace" in areaQuery)
                assertFalse("San Ginés" in areaQuery)
                provider.places(PlaceCategory.FOOD, "Sushi", porto, 10)
                assertEquals(2, bodies.size)
                assertTrue("Sushi" in bodies.last())
                assertFalse("Café Santiago" in bodies.last())
            }
        }
    }
}
