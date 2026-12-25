package app.illuc.android.ui.maps

import app.illuc.android.data.model.BasemapStyle
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.StopCategory
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.ResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class MapGeometryTest {
    @Test
    fun `whole day previews never bridge missing points, journeys or different days`() {
        val first = ItineraryStop(
            "1", "trip", "2027-05-15", 0, StopCategory.ACTIVITY, "Station",
            location = PlaceLocation("Station", latitude = 41.1456, longitude = -8.6109),
            createdAt = "2027-05-01T10:00:00Z", updatedAt = "2027-05-01T10:00:00Z",
        )
        val second = first.copy(id = "2", location = PlaceLocation("Cathedral", latitude = 41.1428, longitude = -8.611))
        assertEquals(listOf("1", "2"), listOf(first, second).routeWaypoints().map { it.stopId })
        assertTrue(listOf(first, second.copy(dayDate = "2027-05-16")).routeWaypoints().isEmpty())
        assertTrue(listOf(first, first.copy(id = "3", location = null), second).routeWaypoints().isEmpty())
        assertTrue(listOf(first.copy(category = StopCategory.FLIGHT), second).routeWaypoints().isEmpty())
        assertTrue(listOf(first.copy(category = StopCategory.TRANSIT), second).routeWaypoints().isEmpty())
        assertTrue(listOf(first.copy(arrivalLocation = second.location), second).routeWaypoints().isEmpty())
        assertTrue(listOf(first, second.copy(start = LocalMoment("2027-05-16", "10:00"))).routeWaypoints().isEmpty())
    }

    @Test
    fun `destination supplies an empty trip's fit and offline area while itinerary pins take priority`() {
        val destination = PlaceLocation("Lisbon", latitude = 38.72, longitude = -9.14).point()
        val stops = listOf(MapPoint(35.68, 139.65), MapPoint(35.69, 139.66))

        assertEquals(stops, stops.withDestinationFallback(destination))
        val initialFit = emptyList<MapPoint>().withDestinationFallback(destination)
        assertEquals(listOf(MapPoint(38.72, -9.14)), initialFit)
        assertNotNull(planOfflineTrip(initialFit))
        assertTrue(emptyList<MapPoint>().withDestinationFallback(null).isEmpty())
    }

    @Test
    fun `disabled config has no URL and custom offline is explicit and same origin`() {
        val origin = "https://home.example"
        val disabled = BasemapStyle("disabled", "https://tiles.openfreemap.org/styles/liberty")
        assertNull(disabled.resolveUrl(origin))
        assertFalse(disabled.allowsOffline(disabled.url))
        val hosted = BasemapStyle("openfreemap", "https://tiles.openfreemap.org/styles/liberty")
        assertTrue(hosted.allowsOffline(hosted.resolveUrl(origin)))
        val custom = BasemapStyle("custom", "/maps/style")
        assertEquals("$origin/maps/style", custom.resolveUrl(origin))
        assertFalse(custom.allowsOffline(custom.resolveUrl(origin), ""))
        assertTrue(custom.allowsOffline(custom.resolveUrl(origin), "$origin/maps/style"))
        assertFalse(hosted.copy(mode = "custom").allowsOffline(hosted.url, hosted.url!!))
        assertNull(custom.copy(url = "//third-party.example/style").resolveUrl(origin))
        assertNull(custom.copy(url = "https://user:pw@third-party.example/style").resolveUrl(origin))
    }

    @Test
    fun `offline plan rejects broad areas and budgets bound known and streamed resources and reject unapproved origins`() {
        val plan = planOfflineTrip(listOf(MapPoint(38.72, -9.14), MapPoint(38.73, -9.15)))!!
        assertTrue(plan.positionTiles in 1..900)
        assertTrue(plan.bounds.north > 38.73)
        assertNull(planOfflineTrip(emptyList()))
        assertNull(planOfflineTrip(listOf(MapPoint(38.72, -9.14), MapPoint(35.68, 139.65))))
        val origin = "https://maps.example/style".toHttpUrl()
        val budget = DownloadBudget(origin)
        repeat(OFFLINE_MAX_RESOURCES) { budget.begin(origin) }
        assertThrows(IOException::class.java) { budget.begin(origin) }
        assertThrows(IOException::class.java) { DownloadBudget(origin).requireFits(OFFLINE_MAX_BYTES + 1) }
        val streamed = object : ResponseBody() {
            private val bytes = Buffer().writeUtf8("0123456789")
            override fun contentType() = null
            override fun contentLength() = -1L
            override fun source() = bytes
        }
        val smallBudget = DownloadBudget(origin, transferLimit = 8)
        smallBudget.limitBody(streamed).use {
            assertThrows(IOException::class.java) { it.bytes() }
        }
        assertThrows(IOException::class.java) { DownloadBudget(origin).begin("https://cdn.example/tiles".toHttpUrl()) }
        assertNotEquals(regionKey("session-1", "trip"), regionKey("session-2", "trip"))
    }

    @Test
    fun `explore splits crossing viewports along the date line`() {
        val bounds = MapBounds(40.0, -179.0, 39.0, 178.0)
        val queries = bounds.exploreParameters()
        assertEquals(2, queries.size)
        assertEquals("180.0", queries[0]["east"])
        assertEquals("-180.0", queries[1]["west"])
        assertTrue(MapBounds(50.0, 30.0, 12.0, -50.0).exploreParameters().isEmpty())
    }

    @Test
    fun `optimization rejects moving anchors or crossing a timed stop`() {
        val day = (0..5).map { index ->
            ItineraryStop(
                "$index", "trip", "2026-10-10", index, StopCategory.ACTIVITY, "Stop $index",
                start = LocalMoment("2026-10-10", "15:00").takeIf { index == 3 },
                location = PlaceLocation("Place $index", latitude = 38.7, longitude = -9.1),
                createdAt = "2026-10-09T14:00:00Z", updatedAt = "2026-10-09T14:00:00Z",
            )
        }
        assertTrue(day.routeWaypoints()[3].fixed)
        assertEquals(listOf("0", "2", "1", "3", "4", "5"), day.safePreviewOrder(listOf(0, 2, 1, 3, 4, 5)))
        assertNull(day.safePreviewOrder(listOf(0, 4, 1, 3, 2, 5)))
        assertNull(day.safePreviewOrder(listOf(0, 2, 3, 1, 4, 5)))
        assertNull(day.map { it.copy(location = null).takeIf { value -> value.id == "2" } ?: it }
            .safePreviewOrder(listOf(0, 2, 1, 3, 4, 5)))
    }

    @Test
    fun `map poi extraction prefers English and Latin names, formats categories, filters control chars, and falls back attribution`() {
        val point = MapPoint(48.8606, 2.3376)

        val preferred = mapPoiToPlaceLocation(
            properties = mapOf(
                "name_en" to "  Louvre\nMuseum  ",
                "name:latin" to "Musée du Louvre",
                "name" to "Louvre",
                "subclass" to "art_gallery",
                "class" to "museum",
            ),
            point = point,
            basemapAttribution = listOf("Custom Map Credit", "Custom Map Credit", "  "),
        )!!
        assertEquals("Louvre Museum", preferred.name)
        assertEquals(48.8606, preferred.latitude!!, 0.0001)
        assertEquals(2.3376, preferred.longitude!!, 0.0001)
        assertEquals("Art gallery", preferred.metadata?.category)
        assertEquals("openfreemap", preferred.metadata?.source)
        assertEquals(listOf("Custom Map Credit"), preferred.metadata?.attribution)

        val latinFallback = mapPoiToPlaceLocation(
            properties = mapOf(
                "name_en" to " \u0000\u0007 ",
                "name:latin" to "Café\u0000 de Flore",
                "class" to "aerodrome",
            ),
            point = point,
        )!!
        assertEquals("Café de Flore", latinFallback.name)
        assertEquals("Airport", latinFallback.metadata?.category)
        assertEquals(
            listOf("OpenFreeMap", "© OpenMapTiles", "© OpenStreetMap contributors"),
            latinFallback.metadata?.attribution,
        )

        val localAndEnFallback = mapPoiToPlaceLocation(
            properties = mapOf("name" to "Gare du Nord", "subclass" to "  ", "class" to "railway"),
            point = point,
        )!!
        assertEquals("Gare du Nord", localAndEnFallback.name)
        assertEquals("Railway", localAndEnFallback.metadata?.category)

        val colonEnFallback = mapPoiToPlaceLocation(
            properties = mapOf("name:en" to "a".repeat(250)),
            point = point,
        )!!
        assertEquals(200, colonEnFallback.name.length)
        assertNull(colonEnFallback.metadata?.category)

        assertNull(mapPoiToPlaceLocation(mapOf("name" to "   "), point))
        assertNull(mapPoiToPlaceLocation(mapOf("name_en" to "\u0000\u001b\n\t"), point))
        assertNull(mapPoiToPlaceLocation(emptyMap(), point))
        assertNull(mapPoiToPlaceLocation(mapOf("name" to "Valid"), MapPoint(95.0, 2.0)))

        assertTrue(isPoiLayer("poi_r20", "poi"))
        assertTrue(isPoiLayer("poi_transit", "poi"))
        assertTrue(isPoiLayer("airport", "aerodrome_label"))
        assertTrue(isPoiLayer("custom_peaks", "mountain_peak"))
        assertTrue(isPoiLayer("custom_parks", "park"))
        assertFalse(isPoiLayer("illuc-pins", "poi"))
        assertFalse(isPoiLayer("road_label", "transportation_name"))
    }
}
