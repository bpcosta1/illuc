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
    fun `explore splits crossing viewports and fallback line uses the short crossing`() {
        val bounds = MapBounds(40.0, -179.0, 39.0, 178.0)
        val queries = bounds.exploreParameters()
        assertEquals(2, queries.size)
        assertEquals("180.0", queries[0]["east"])
        assertEquals("-180.0", queries[1]["west"])
        assertTrue(MapBounds(50.0, 30.0, 12.0, -50.0).exploreParameters().isEmpty())
        val a = MapPoint(39.0, 179.0)
        val b = MapPoint(39.0, -179.0)
        val line = straightLine(a, b)
        assertEquals(listOf(180.0, 39.0), line[0].last())
        assertEquals(listOf(-180.0, 39.0), line[1].first())
        assertTrue(straightDistanceMeters(a, b) < 180_000)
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
}
