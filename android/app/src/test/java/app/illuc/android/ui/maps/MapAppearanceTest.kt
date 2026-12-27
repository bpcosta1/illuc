package app.illuc.android.ui.maps

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.illuc.android.data.auth.SecretBox
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.model.BaseMap
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.PoiCategory
import app.illuc.android.data.model.PoiDensity
import app.illuc.android.data.model.PoiIconPack
import app.illuc.android.data.model.ThemePreference
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MapAppearanceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val catalog = MapAppearanceCatalog(context)
    private val baseStyle = context.assets.open("map-index-light.json").bufferedReader().use { it.readText() }

    @Test
    fun `comparison keeps nonconsecutive days and recovers when trip dates change`() {
        val days = (1..3).map { ItineraryDay("2027-05-0$it", emptyList()) }
        assertEquals(listOf(days[0], days[2]), mapDays(days, days[1].date, listOf(days[0].date, days[2].date)))
        assertEquals(listOf(days[1]), mapDays(days, days[1].date, listOf("2026-03-01")))
        assertEquals(days, mapDays(days, null, null))
        val points = listOf(listOf(-74.0, 40.0), listOf(-73.0, 41.0))
        assertEquals(-3.5f, routeLane(points, 0, 2), 0f)
        assertEquals(-3.5f, routeLane(points.reversed(), 1, 2), 0f)
    }

    @Test
    fun `style applies independent colors and replaces stock POIs with configured places`() {
        val appearance = MapAppearance(
            base = BaseMap.Graphite, icons = PoiIconPack.Ink, density = PoiDensity.Detailed,
            labels = false, categories = setOf(PoiCategory.Food),
        )
        val styled = JSONObject(catalog.styleJson(baseStyle, appearance))
        assertFalse(styled.has("sprite"))
        val layers = styled.getJSONArray("layers").let { arr ->
            List(arr.length(), arr::getJSONObject).associateBy { it.getString("id") }
        }
        val background = layers.getValue("background").getJSONObject("paint")
        assertEquals("#242423", background.getString("background-color"))
        val places = layers.getValue("poi-places")
        assertEquals(16, places.getInt("minzoom"))
        val layout = places.getJSONObject("layout")
        assertTrue(layout.has("icon-image"))
        assertFalse(layout.has("text-field"))
        val categories = places.getJSONArray("filter").getJSONArray(3).getJSONArray(2)
        assertEquals(setOf("coffee", "food"), List(categories.length(), categories::getString).toSet())
        assertFalse(layers.containsKey("airport"))
        assertFalse(layers.keys.any { it.startsWith("poi_") })
        assertTrue(styled.has("light"))
        val layerIds = styled.getJSONArray("layers").let { arr ->
            List(arr.length()) { arr.getJSONObject(it).getString("id") }
        }
        val buildings3dIndex = layerIds.indexOf("building-3d")
        assertTrue(buildings3dIndex > layerIds.indexOf("highway_major_inner"))
        assertTrue(buildings3dIndex < layerIds.indexOf("highway_name_other"))
        val buildings3d = layers.getValue("building-3d")
        assertEquals("fill-extrusion", buildings3d.getString("type"))
        assertEquals("building", buildings3d.getString("source-layer"))
    }

    @Test
    fun `each map has an offline preview and empty categories remove all place layers`() {
        for (base in BaseMap.entries) {
            context.assets.open("${base.name.lowercase()}.webp").use { assertTrue(it.read() >= 0) }
            val layers = layersFor(MapAppearance(base = base, categories = emptySet()))
            assertFalse(layers.values.any {
                it.getString("type") == "symbol" && isPoiLayer(it.getString("id"), it.optString("source-layer"))
            })
        }
    }

    @Test
    fun `landmark relief and POIs progress through the shared zoom stages`() {
        val layers = layersFor(MapAppearance())
        assertEquals(11, layers.getValue("poi-hubs").getInt("minzoom"))
        assertEquals(13, layers.getValue("poi-landmarks").getInt("minzoom"))
        assertEquals(15, layers.getValue("poi-attractions").getInt("minzoom"))
        assertEquals(17, layers.getValue("poi-places").getInt("minzoom"))
        assertEquals("landmark-labels", layers.getValue("poi-curated-landmarks").getString("source"))
        val ordinary = layers.getValue("building-3d")
        val curated = layers.getValue("landmark-3d")
        assertEquals(14.5, ordinary.getDouble("minzoom"), 0.001)
        assertEquals("!", ordinary.getJSONArray("filter").getJSONArray(4).getString(0))
        val overview = layers.getValue("landmark-overview")
        assertEquals(13, overview.getInt("minzoom"))
        assertEquals(14, curated.getInt("minzoom"))
        assertEquals(curated.getInt("minzoom"), overview.getInt("maxzoom"))
        val landmarkMatch = curated.getJSONArray("filter").getJSONArray(4)
        assertEquals("any", landmarkMatch.getString(0))
        assertEquals("==", landmarkMatch.getJSONArray(1).getString(0))
        assertEquals("distance", landmarkMatch.getJSONArray(1).getJSONArray(1).getString(0))
        assertEquals(16, layersFor(MapAppearance(density = PoiDensity.Quiet)).getValue("poi-hubs").getInt("maxzoom"))
        assertEquals(13.8, catalog.midtownCamera(close = false).zoom, 0.001)
        assertEquals(16.3, catalog.midtownCamera(close = true).zoom, 0.001)
    }

    @Test
    fun `settings persist across restart independent of the app theme and can reset`() {
        val prefs = context.getSharedPreferences("map_appearance_test", Context.MODE_PRIVATE)
        val secretBox = object : SecretBox {
            override fun encrypt(plaintext: String): String = error("No session should be saved")
            override fun decrypt(ciphertext: String): String? = error("No session should be read")
        }
        fun store() = SecureSessionStore(prefs, secretBox)

        assertEquals(MapAppearance(), store().mapAppearance.value)
        val customized = MapAppearance(BaseMap.Midnight, PoiIconPack.Glow, PoiDensity.Quiet, false, emptySet())
        store().setMapAppearance(customized)
        store().setThemePreference(ThemePreference.LIGHT)
        assertEquals(customized, store().mapAppearance.value)
        store().setMapAppearance(MapAppearance())
        assertEquals(MapAppearance(), store().mapAppearance.value)
        assertEquals(ThemePreference.LIGHT, store().themePreference.value)
    }

    private fun layersFor(appearance: MapAppearance): Map<String, JSONObject> {
        val layers = JSONObject(catalog.styleJson(baseStyle, appearance)).getJSONArray("layers")
        return List(layers.length(), layers::getJSONObject).associateBy { it.getString("id") }
    }
}
