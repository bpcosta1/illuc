package app.illuc.android.ui.maps

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.illuc.android.data.auth.SecretBox
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.model.BaseMap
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
        assertEquals(12, places.getInt("minzoom"))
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
