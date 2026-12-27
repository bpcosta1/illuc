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
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.json.JSONArray
import org.json.JSONObject

internal class MapAppearanceCatalog(context: Context) {
    private val data = JSONObject(context.assets.open("map-appearance.json").bufferedReader().use { it.readText() })
    private val landmarkData = JSONObject(context.assets.open("map-landmarks.json").bufferedReader().use { it.readText() })
    private val landmarks = landmarkData.getJSONArray("landmarks")
    private val landmarkIcons = landmarkData.getJSONObject("icons")
    val landmarkIconNames = landmarkIcons.keys().asSequence().toList()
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

    fun midtownCamera(close: Boolean): CameraPosition {
        val camera = landmarkData.getJSONObject("camera")
        val center = camera.getJSONArray("center")
        return CameraPosition.Builder()
            .target(LatLng(center.getDouble(1), center.getDouble(0)))
            .bearing(camera.getDouble("bearing"))
            .tilt(camera.getDouble("pitch"))
            .zoom(camera.getDouble(if (close) "closeZoom" else "wideZoom"))
            .build()
    }

    fun landmarkIcon(name: String, dark: Boolean): Bitmap {
        val bitmap = createBitmap(72, 72).apply { density = DisplayMetrics.DENSITY_DEFAULT * 2 }
        val canvas = Canvas(bitmap).apply { scale(2f, 2f) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = (if (dark) 0xff263b47 else 0xffe4eff0).toInt()
        canvas.drawCircle(18f, 18f, 16f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = (if (dark) 0xffb9d1da else 0xffffffff).toInt()
        canvas.drawCircle(18f, 18f, 16f, paint)
        canvas.translate(6f, 6f)
        paint.strokeWidth = 1.45f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = (if (dark) 0xffe1edf0 else 0xff4f747f).toInt()
        canvas.drawPath(PathParser.createPathFromPathData(landmarkIcons.getString(name)), paint)
        return bitmap
    }

    private fun landmarkFootprint(): JSONArray = expr("any").apply {
        for (index in 0 until landmarks.length()) {
            val points = landmarks.getJSONObject(index).getJSONArray("footprint")
            val ring = JSONArray()
            for (i in 0 until points.length()) ring.put(points.getJSONArray(i))
            if (points.length() > 0) ring.put(points.getJSONArray(0))
            put(expr("==", expr("distance", JSONObject().put("type", "Polygon").put("coordinates", expr(ring))), 0))
        }
    }

    // Overview tiles may omit buildings. Each illustrated tier gives a top
    // height in meters and a scale relative to the landmark envelope.
    private fun silhouetteSource(): JSONObject {
        val features = JSONArray()
        for (index in 0 until landmarks.length()) {
            val item = landmarks.getJSONObject(index)
            val center = item.getJSONArray("center")
            val footprint = item.getJSONArray("footprint")
            val tiers = item.getJSONArray("silhouette")
            var bottom = 0.0
            for (tierIndex in 0 until tiers.length()) {
                val tier = tiers.getJSONArray(tierIndex)
                val top = tier.getDouble(0)
                val scale = tier.getDouble(1)
                val ring = JSONArray()
                for (vertex in 0 until footprint.length()) {
                    val point = footprint.getJSONArray(vertex)
                    ring.put(JSONArray(List(2) { axis ->
                        val origin = center.getDouble(axis)
                        origin + (point.getDouble(axis) - origin) * scale
                    }))
                }
                ring.put(ring.getJSONArray(0))
                features.put(JSONObject().put("type", "Feature")
                    .put("geometry", JSONObject().put("type", "Polygon").put("coordinates", expr(ring)))
                    .put("properties", JSONObject().put("render_height", top).put("render_min_height", bottom)))
                bottom = top
            }
        }
        return JSONObject().put("type", "geojson")
            .put("data", JSONObject().put("type", "FeatureCollection").put("features", features))
    }

    private fun landmarkLabels(style: JSONObject, appearance: MapAppearance): JSONObject {
        val features = List(landmarks.length()) { index ->
            val item = landmarks.getJSONObject(index)
            JSONObject().put("type", "Feature")
                .put("geometry", JSONObject().put("type", "Point").put("coordinates", item.getJSONArray("center")))
                .put("properties", JSONObject().put("name", item.getString("name"))
                    .put("class", item.getString("class")).put("icon", "landmark-${item.getString("icon")}"))
        }
        style.getJSONObject("sources").put("landmark-labels", JSONObject().put("type", "geojson")
            .put("data", JSONObject().put("type", "FeatureCollection").put("features", JSONArray(features))))
        val dark = appearance.base.isDark
        val layout = JSONObject().put("icon-image", expr("get", "icon"))
            .put("icon-size", zoomStops(13, .66, 16, .95)).put("icon-padding", 10)
        if (appearance.labels) {
            layout.put("text-field", expr("get", "name")).put("text-font", expr("Noto Sans Bold"))
                .put("text-size", 11).put("text-anchor", "top").put("text-offset", expr(0, 1.35))
                .put("text-max-width", 9).put("text-padding", 5).put("text-optional", true)
        }
        return JSONObject().put("id", "poi-curated-landmarks").put("source", "landmark-labels")
            .put("type", "symbol").put("minzoom", 13)
            .put("filter", expr("match", expr("get", "class"), "station", PoiCategory.Transit in appearance.categories,
                PoiCategory.Sights in appearance.categories))
            .put("layout", layout)
            .put("paint", JSONObject().put("text-color", if (dark) "#e1edf0" else "#345461")
                .put("text-halo-color", if (dark) "#172531" else "#ffffff").put("text-halo-width", 1.4))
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
        style.getJSONObject("sources").put("landmark-silhouettes", silhouetteSource())
        fun addBuildings() {
            val detailed = building3dLayer(appearance.base, landmark = true)
            layers.put(building3dLayer(appearance.base, landmark = false))
            layers.put(JSONObject().put("id", "landmark-overview").put("source", "landmark-silhouettes")
                .put("type", "fill-extrusion").put("minzoom", 13).put("maxzoom", detailed.getInt("minzoom"))
                .put("paint", detailed.getJSONObject("paint")))
            layers.put(detailed)
        }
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
                    if (id == "building") paint.put("fill-opacity", zoomStops(12, 0, 14, .5, 17, .7))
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
                    if (id == "place_neighbourhood" || id == "place_suburb") {
                        layer.put("minzoom", maxOf(layer.optInt("minzoom"), 13))
                    }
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
                addBuildings()
                insertedBuildings3d = true
            }
            layers.put(layer)
        }
        if (!insertedBuildings3d) addBuildings()
        val enabled = symbolNames.filter { category(it) in appearance.categories }
        val stages = landmarkData.getJSONArray("poiStages")
        for (index in 0 until stages.length()) {
            val stage = stages.getJSONObject(index)
            val stageSymbols = stage.getJSONArray("symbols").let { values -> List(values.length(), values::getString) }
            val layerSymbols = enabled.filter { it in stageSymbols || (stage.getString("id") == "poi-hubs" && it in listOf("rail", "bus")) }
            if (layerSymbols.isNotEmpty()) layers.put(placeLayer(appearance, layerSymbols, stage))
        }
        if (PoiCategory.Transit in appearance.categories) layers.put(placeLayer(appearance, listOf("plane")))
        if (PoiCategory.Sights in appearance.categories || PoiCategory.Transit in appearance.categories) {
            layers.put(landmarkLabels(style, appearance))
        }
        return style.put("layers", layers).toString()
    }

    private fun building3dLayer(base: BaseMap, landmark: Boolean): JSONObject {
        val (low, mid, tall, opacity) = when (base) {
            BaseMap.Porcelain -> BuildingColors("#e4e4e1", "#d7dadf", "#b8c6d4", 0.88)
            BaseMap.Coast -> BuildingColors("#eae5db", "#dcdbe0", "#b6c7d6", 0.88)
            BaseMap.Parchment -> BuildingColors("#edd8bd", "#e3caa9", "#d5b794", 0.88)
            BaseMap.Lagoon -> BuildingColors("#cfe1da", "#bed6ce", "#9fc2bd", 0.78)
            BaseMap.Midnight -> BuildingColors("#2b3850", "#354766", "#49618a", 0.9)
            BaseMap.Graphite -> BuildingColors("#363635", "#444442", "#595b5d", 0.9)
        }
        val footprint = landmarkFootprint()
        val height = expr("coalesce", expr("get", "render_height"), 0)
        val baseHeight = expr("coalesce", expr("get", "render_min_height"), 0)
        fun relief(value: JSONArray) = if (landmark) zoomStops(13, expr("*", .55, value), 14.5, value)
            else zoomStops(14.5, 0, 15.3, expr("*", .12, value), 16.7, value)
        return JSONObject()
            .put("id", if (landmark) "landmark-3d" else "building-3d")
            .put("type", "fill-extrusion")
            .put("source", "openmaptiles")
            .put("source-layer", "building")
            .put("minzoom", if (landmark) 14 else 14.5)
            .put(
                "filter",
                expr(
                    "all",
                    expr("match", expr("geometry-type"), expr("MultiPolygon", "Polygon"), true, false),
                    expr("!=", expr("get", "hide_3d"), true),
                    expr(">", height, 0),
                    if (landmark) footprint else expr("!", footprint),
                ),
            )
            .put(
                "paint",
                JSONObject()
                    .put(
                        "fill-extrusion-color",
                        if (landmark) tall else expr("interpolate", expr("linear"), height, 0, low, 120, mid),
                    )
                    .put("fill-extrusion-height", relief(height))
                    .put("fill-extrusion-base", relief(baseHeight))
                    .put("fill-extrusion-opacity", if (landmark) opacity else zoomStops(14.5, 0, 15.1, opacity))
                    .put("fill-extrusion-vertical-gradient", true),
            )
    }

    private fun kindMatch(property: String, fallback: Any): JSONArray {
        return expr("match", expr("get", property)).apply {
            classes.keys().forEach { kind -> put(classes.getJSONArray(kind)).put(kind) }
            put(fallback)
        }
    }

    private fun placeLayer(appearance: MapAppearance, enabled: List<String>, stage: JSONObject? = null): JSONObject {
        val airport = stage == null
        val id = stage?.getString("id") ?: "airport"
        val stageZoom = stage?.getInt("zoom") ?: 10
        val densityOffset = when {
            airport -> 0
            appearance.density.name == "Quiet" -> 1
            appearance.density.name == "Detailed" && stageZoom > 13 -> -1
            else -> 0
        }
        val kind = kindMatch("subclass", kindMatch("class", ""))
        val names = expr("coalesce", expr("get", "name_en"), expr("get", "name:latin"),
            expr("get", "name"), expr("get", "name:en"), "")
        val filter = if (airport) expr("has", "iata") else expr("match", kind, JSONArray(enabled), true, false)
        val filters = expr("all", expr("==", expr("geometry-type"), "Point"), expr("!=", names, ""), filter)
        stage?.optJSONArray("classes")?.let { filters.put(expr("in", expr("get", "class"), expr("literal", it))) }
        stage?.optInt("rank")?.takeIf { it > 0 }?.let {
            filters.put(expr("<=", expr("coalesce", expr("get", "rank"), it), it))
        }
        if (!airport) {
            for (index in 0 until landmarks.length()) {
                val landmark = landmarks.getJSONObject(index)
                val point = JSONObject().put("type", "Point").put("coordinates", landmark.getJSONArray("center"))
                filters.put(expr("!", expr("all", expr("==", names, landmark.getString("name")),
                    expr("<", expr("distance", point), 150))))
            }
        }
        val padding = appearance.density.padding
        val layout = JSONObject()
            .put("symbol-sort-key", expr("+", expr("coalesce", expr("get", "rank"), 1000),
                expr("match", kind, "bus", 500, "shop", 20, 0)))
            .put("icon-image", if (airport) "poi-plane" else expr("concat", "poi-", kind))
            .put("icon-size", zoomStops(12, .62, 16, .86, 19, 1))
            .put("icon-padding", zoomStops(13, padding * 1.6, 16, padding, 19, padding / 2.0))
        if (appearance.labels) {
            layout.put("text-field", names).put("text-font", expr("Noto Sans Bold")).put("text-size", 11.5)
                .put("text-variable-anchor", expr("left", "right", "top", "bottom"))
                .put("text-radial-offset", 1.45).put("text-max-width", 9)
                .put("text-padding", 5).put("text-optional", true)
        }
        val textColor = if (airport) labelColor(PoiCategory.Transit, appearance) else expr("match", kind).apply {
            enabled.forEach { put(it).put(labelColor(category(it), appearance)) }
            put("#333333")
        }
        return JSONObject().put("id", id)
            .put("type", "symbol").put("source", "openmaptiles")
            .put("source-layer", if (airport) "aerodrome_label" else "poi")
            .put("minzoom", stageZoom + densityOffset)
            .apply {
                if (id == "poi-hubs" || id == "poi-landmarks") put("maxzoom", 15 + when (appearance.density.name) {
                    "Quiet" -> 1
                    "Detailed" -> -1
                    else -> 0
                })
            }
            .put("filter", filters)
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
