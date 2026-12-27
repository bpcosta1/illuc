package app.illuc.android.ui.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.DisplayMetrics
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import app.illuc.android.data.model.BaseMap
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.PoiCategory
import app.illuc.android.data.model.PoiIconPack
import org.json.JSONArray
import org.json.JSONObject

internal class MapAppearanceCatalog(context: Context) {
    private val data = JSONObject(context.assets.open("map-appearance.json").bufferedReader().use { it.readText() })
    private val symbols = data.getJSONObject("symbols")
    private val classes = data.getJSONObject("classes")
    private val colors = data.getJSONObject("colors")
    val symbolNames: List<String> = symbols.keys().asSequence().toList()

    val sample: List<PreviewPlace> = data.getJSONArray("sample").let { sample ->
        List(sample.length()) { index ->
            val row = sample.getJSONArray(index)
            PreviewPlace(row.getInt(0), row.getInt(1), row.getString(2), row.getString(3), row.getInt(4), row.optString(5))
        }
    }

    fun category(symbol: String): PoiCategory = PoiCategory.valueOf(symbols.getJSONObject(symbol).getString("category"))

    fun labelColor(category: PoiCategory, appearance: MapAppearance): String {
        val dark = appearance.base.isDark
        val palette = colors.getJSONArray(category.name)
        return when {
            appearance.icons == PoiIconPack.Ink -> if (dark) "#ffffff" else "#1f2528"
            dark -> palette.getString(2)
            appearance.icons == PoiIconPack.Stamps -> palette.getString(3)
            else -> palette.getString(1)
        }
    }

    fun icon(symbol: String, pack: PoiIconPack, night: Boolean): Bitmap {
        val bitmap = createBitmap(72, 72).apply { density = DisplayMetrics.DENSITY_DEFAULT * 2 }
        val canvas = Canvas(bitmap).apply {
            translate(36f, 36f)
            scale(2f, 2f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val palette = colors.getJSONArray(category(symbol).name)
        val fill = Color.parseColor(palette.getString(0))
        val neon = Color.parseColor(palette.getString(2))
        val stamp = Color.parseColor(palette.getString(3))
        val ink = if (night) Color.WHITE else Color.rgb(31, 37, 40)
        val paper = if (night) Color.rgb(23, 33, 48) else Color.WHITE

        fun circle(radius: Float, color: Int, border: Int) {
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawCircle(0f, 0f, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = border
            canvas.drawCircle(0f, 0f, radius, paint)
        }

        val (line, scale) = when (pack) {
            PoiIconPack.Ink -> {
                circle(14f, paper, ink)
                ink to .82f
            }
            PoiIconPack.Pop -> {
                circle(16f, fill, Color.WHITE)
                Color.WHITE to .86f
            }
            PoiIconPack.Stamps -> {
                val frame = RectF(-15f, -15f, 15f, 15f)
                paint.color = Color.rgb(255, 246, 226)
                canvas.drawRoundRect(frame, 6f, 6f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                paint.color = stamp
                canvas.drawRoundRect(frame, 6f, 6f, paint)
                frame.inset(3f, 3f)
                paint.alpha = 128
                canvas.drawRoundRect(frame, 3f, 3f, paint)
                stamp to .78f
            }
            PoiIconPack.Outline -> (if (night) neon else fill) to 1.08f
            PoiIconPack.Glow -> {
                circle(15f, Color.rgb(23, 33, 53), neon)
                neon to .87f
            }
        }
        canvas.scale(scale, scale)
        canvas.translate(-12f, -12f)
        val path = PathParser.createPathFromPathData(symbols.getJSONObject(symbol).getString("path"))
        paint.style = Paint.Style.STROKE
        if (pack == PoiIconPack.Outline) {
            paint.color = paper
            paint.strokeWidth = 6f
            canvas.drawPath(path, paint)
        }
        paint.color = line
        paint.strokeWidth = if (pack == PoiIconPack.Outline) 2.7f else 2.1f
        canvas.drawPath(path, paint)
        return bitmap
    }

    fun styleJson(original: String, appearance: MapAppearance): String {
        val style = JSONObject(original)
        if (!style.getJSONObject("sources").has("openmaptiles")) return original
        style.remove("sprite")
        val dark = appearance.base.isDark
        style.put(
            "light",
            JSONObject()
                .put("anchor", "viewport")
                .put("color", if (dark) "#d8e4ff" else "#ffffff")
                .put("intensity", if (dark) 0.55 else 0.42)
                .put("position", expr(1.15, 210, 35)),
        )
        val palette = data.getJSONObject("palettes").getJSONArray(appearance.base.name)
        val ground = palette.getString(0)
        val building = palette.getString(1)
        val water = palette.getString(2)
        val park = palette.getString(3)
        val street = palette.getString(4)
        val major = palette.getString(5)
        val edge = palette.getString(6)
        val label = palette.getString(7)
        val source = style.getJSONArray("layers")
        val layers = JSONArray()
        var insertedBuildings3d = false
        for (index in 0 until source.length()) {
            val layer = source.getJSONObject(index)
            val id = layer.getString("id")
            val type = layer.getString("type")
            if (id == "building-3d") continue
            if (type == "symbol" && isPoiLayer(id, layer.optString("source-layer"))) continue
            val paint = layer.optJSONObject("paint") ?: JSONObject().also { layer.put("paint", it) }
            when (type) {
                "background" -> paint.put("background-color", ground)
                "fill" -> {
                    paint.remove("fill-pattern")
                    paint.put("fill-color", when {
                        id == "water" -> water
                        id == "building" -> building
                        "pier" in id || id.startsWith("aeroway") -> street
                        id == "landuse_residential" -> ground
                        else -> park
                    })
                    if (id == "landcover_wood") {
                        layer.put("filter", expr("match", expr("get", "class"), expr("grass", "wood", "farmland"), true, false))
                    }
                    if (id == "building" && appearance.base == BaseMap.Lagoon) paint.put("fill-opacity", .35)
                    if (id == "building" && appearance.base == BaseMap.Parchment) paint.put("fill-outline-color", "#dec5a6")
                }
                "line" -> {
                    paint.put("line-color", when {
                        id == "waterway" -> water
                        id.startsWith("boundary") -> label
                        "dashline" in id -> ground
                        "casing" in id || id.startsWith("railway") -> edge
                        "inner" in id || "subtle" in id -> major
                        else -> street
                    })
                    if (id == "highway_path") {
                        paint.put("line-opacity", .72)
                        if (appearance.base == BaseMap.Parchment) paint.put("line-dasharray", expr(1, 2))
                    }
                    if (id == "highway_minor") {
                        val width = if (appearance.base == BaseMap.Lagoon) 5 else 3.6
                        paint.put("line-width", zoomStops(10, .5, 15, width, 20, 20))
                    }
                }
                "symbol" -> {
                    paint.put("text-color", label)
                    paint.put("text-halo-color", if (dark) ground else street)
                    if (id.startsWith("highway_name")) {
                        layer.put("minzoom", 14)
                        layer.getJSONObject("layout").put("text-transform", "none")
                            .put("text-size", 11.5).put("text-padding", 12)
                    }
                }
            }
            if (!insertedBuildings3d && type == "symbol" && id != "water_name") {
                layers.put(building3dLayer(appearance.base))
                insertedBuildings3d = true
            }
            layers.put(layer)
        }
        if (!insertedBuildings3d) layers.put(building3dLayer(appearance.base))
        val enabled = symbolNames.filter { category(it) in appearance.categories }
        if (enabled.isNotEmpty()) layers.put(placeLayer(appearance, enabled))
        if (PoiCategory.Transit in appearance.categories) layers.put(placeLayer(appearance, listOf("plane"), airport = true))
        return style.put("layers", layers).toString()
    }

    private fun building3dLayer(base: BaseMap): JSONObject {
        val (low, mid, tall, opacity) = when (base) {
            BaseMap.Porcelain -> BuildingColors("#e4e4e1", "#d7dadf", "#b8c6d4", 0.88)
            BaseMap.Coast -> BuildingColors("#eae5db", "#dcdbe0", "#b6c7d6", 0.88)
            BaseMap.Parchment -> BuildingColors("#edd8bd", "#e3caa9", "#d5b794", 0.88)
            BaseMap.Lagoon -> BuildingColors("#cfe1da", "#bed6ce", "#9fc2bd", 0.78)
            BaseMap.Midnight -> BuildingColors("#2b3850", "#354766", "#49618a", 0.9)
            BaseMap.Graphite -> BuildingColors("#363635", "#444442", "#595b5d", 0.9)
        }
        return JSONObject()
            .put("id", "building-3d")
            .put("type", "fill-extrusion")
            .put("source", "openmaptiles")
            .put("source-layer", "building")
            .put("minzoom", 13)
            .put(
                "filter",
                expr(
                    "all",
                    expr("match", expr("geometry-type"), expr("MultiPolygon", "Polygon"), true, false),
                    expr("!=", expr("get", "hide_3d"), true),
                ),
            )
            .put(
                "paint",
                JSONObject()
                    .put(
                        "fill-extrusion-color",
                        expr(
                            "interpolate",
                            expr("linear"),
                            expr("coalesce", expr("get", "render_height"), 0),
                            0, low,
                            40, mid,
                            120, tall,
                        ),
                    )
                    .put(
                        "fill-extrusion-height",
                        zoomStops(13, 0, 14.2, expr("coalesce", expr("get", "render_height"), 8)),
                    )
                    .put(
                        "fill-extrusion-base",
                        zoomStops(13, 0, 14.2, expr("coalesce", expr("get", "render_min_height"), 0)),
                    )
                    .put("fill-extrusion-opacity", zoomStops(13, 0, 13.8, opacity))
                    .put("fill-extrusion-vertical-gradient", true),
            )
    }

    private fun kindMatch(property: String, fallback: Any): JSONArray {
        return expr("match", expr("get", property)).apply {
            classes.keys().forEach { kind -> put(classes.getJSONArray(kind)).put(kind) }
            put(fallback)
        }
    }

    private fun placeLayer(appearance: MapAppearance, enabled: List<String>, airport: Boolean = false): JSONObject {
        val kind = kindMatch("subclass", kindMatch("class", ""))
        val names = expr("coalesce", expr("get", "name_en"), expr("get", "name:latin"),
            expr("get", "name"), expr("get", "name:en"), "")
        val filter = if (airport) expr("has", "iata") else expr("match", kind, JSONArray(enabled), true, false)
        val padding = appearance.density.padding
        val layout = JSONObject()
            .put("symbol-sort-key", expr("+", expr("coalesce", expr("get", "rank"), 1000),
                expr("match", kind, "bus", 500, "shop", 20, 0)))
            .put("icon-image", if (airport) "poi-plane" else expr("concat", "poi-", kind))
            .put("icon-size", zoomStops(12, .62, 16, .86, 19, 1))
            .put("icon-padding", zoomStops(13, padding * 1.6, 16, padding, 19, padding / 2.0))
        if (appearance.labels) {
            layout.put("text-field", names).put("text-font", expr("Noto Sans Bold")).put("text-size", 13)
                .put("text-variable-anchor", expr("left", "right", "top", "bottom"))
                .put("text-radial-offset", 1.45).put("text-max-width", 9)
                .put("text-padding", 5).put("text-optional", true)
        }
        val textColor = if (airport) labelColor(PoiCategory.Transit, appearance) else expr("match", kind).apply {
            enabled.forEach { put(it).put(labelColor(category(it), appearance)) }
            put("#333333")
        }
        return JSONObject().put("id", if (airport) "airport" else "poi-places")
            .put("type", "symbol").put("source", "openmaptiles")
            .put("source-layer", if (airport) "aerodrome_label" else "poi")
            .put("minzoom", if (airport) 10 else appearance.density.minimumZoom)
            .put("filter", expr("all", expr("==", expr("geometry-type"), "Point"), expr("!=", names, ""), filter))
            .put("layout", layout)
            .put("paint", JSONObject().put("text-color", textColor)
                .put("text-halo-color", if (appearance.base.isDark) "#171c24" else "#ffffff")
                .put("text-halo-width", 1.8))
    }
}

internal data class PreviewPlace(val x: Int, val y: Int, val symbol: String, val name: String, val tier: Int, val anchor: String)

private data class BuildingColors(val low: String, val mid: String, val tall: String, val opacity: Double)

private fun expr(vararg values: Any) = JSONArray(values.toList())

private fun zoomStops(vararg values: Any) = expr("interpolate", expr("linear"), expr("zoom"), *values)
