package app.illuc.android.ui.maps

import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.PlaceLocation
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

internal data class MapMarker(
    val id: String,
    val label: String,
    val point: MapPoint,
    val color: Int,
    val title: String? = null,
    val cluster: Boolean = false,
)

internal data class CameraRequest(
    val points: List<MapPoint>,
    val sequence: Int,
    val position: CameraPosition? = null,
    val animated: Boolean = false,
)

private const val PINS = "illuc-pins"
private const val PIN_LABELS = "illuc-pin-labels"
private const val ROUTE = "illuc-route"

@Composable
internal fun NativeTripMap(
    styleUrl: String,
    markers: List<MapMarker>,
    selectedId: String?,
    route: List<MapRouteLine>,
    camera: CameraRequest?,
    initialPoints: List<MapPoint>,
    savedCamera: CameraPosition?,
    onCameraIdle: (CameraPosition) -> Unit,
    onCameraApplied: (CameraRequest) -> Unit,
    topInset: Dp,
    bottomInset: Dp,
    dropping: Boolean,
    canDrop: Boolean,
    onSelect: (String) -> Unit,
    onDrop: (MapPoint) -> Unit,
    onViewport: (MapBounds) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSelectMapPoi: (PlaceLocation) -> Unit = {},
    basemapAttribution: List<String> = emptyList(),
    backdrop: LayerBackdrop? = null,
    appearance: MapAppearance? = null,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val top = with(density) { topInset.roundToPx() }
    val bottom = with(density) { bottomInset.roundToPx() }
    val poiTapRadiusPx = with(density) { 20.dp.toPx() }
    val tap by rememberUpdatedState(onSelect)
    val selectPoi by rememberUpdatedState(onSelectMapPoi)
    val poiAttribution by rememberUpdatedState(basemapAttribution)
    val tapRadiusPx by rememberUpdatedState(poiTapRadiusPx)
    val drop by rememberUpdatedState(onDrop)
    val dropMode by rememberUpdatedState(dropping)
    val allowManual by rememberUpdatedState(canDrop)
    val viewport by rememberUpdatedState(onViewport)
    val cameraIdle by rememberUpdatedState(onCameraIdle)
    val initialFit by rememberUpdatedState(initialPoints)
    val restoreCamera by rememberUpdatedState(savedCamera)
    val failure by rememberUpdatedState(onError)
    val inset by rememberUpdatedState(top to bottom)
    val isDarkMap = appearance?.base?.isDark == true
    val widget = remember(context, styleUrl, appearance) {
        try {
            TileTransport.initialize(context)
            MapView(context, MapLibreMapOptions.createFromAttributes(context)
                .textureMode(true).logoEnabled(false).attributionEnabled(false).tiltGesturesEnabled(true)
                .rotateGesturesEnabled(true).compassEnabled(false))
        } catch (_: RuntimeException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }
    var ready by remember(widget) { mutableStateOf<Pair<MapLibreMap, Style>?>(null) }
    var positioned by remember(widget) { mutableStateOf(false) }
    var markerCamera by remember(widget) { mutableStateOf<CameraPosition?>(null) }
    val clusterPoints = remember(widget) { mutableMapOf<String, MapPoint>() }
    val mapView = widget
    if (mapView == null) {
        LaunchedEffect(styleUrl) { failure("The native map renderer is unavailable on this device.") }
        return
    }

    DisposableEffect(mapView, owner) {
        var disposed = false
        mapView.onCreate(null)
        val listener = MapView.OnDidFailLoadingMapListener {
            if (!disposed) failure("The basemap could not load. The itinerary and saved places are available below.")
        }
        mapView.addOnDidFailLoadingMapListener(listener)
        mapView.getMapAsync { map ->
            if (disposed) return@getMapAsync
            map.addOnMapClickListener { location ->
                val position = location.mapPoint()
                if (dropMode) {
                    if (allowManual) drop(position)
                    allowManual
                } else {
                    val screenPoint = map.projection.toScreenLocation(location)
                    val pinId = map.queryRenderedFeatures(screenPoint, PINS, PIN_LABELS)
                        .firstOrNull()
                        ?.safeStringProperty("id")
                    if (pinId != null) {
                        val cluster = clusterPoints[pinId]
                        if (cluster != null) {
                            val position = CameraPosition.Builder(map.cameraPosition)
                                .target(LatLng(cluster.mercatorLatitude, cluster.longitude))
                                .zoom((map.cameraPosition.zoom + 2.5).coerceAtMost(16.0))
                                .build()
                            map.moveCamera(CameraUpdateFactory.newCameraPosition(position))
                        } else tap(pinId)
                        true
                    } else {
                        val poiLayers = map.style?.poiLayerIds().orEmpty()
                        if (poiLayers.isEmpty()) {
                            false
                        } else {
                            val box = RectF(
                                screenPoint.x - tapRadiusPx,
                                screenPoint.y - tapRadiusPx,
                                screenPoint.x + tapRadiusPx,
                                screenPoint.y + tapRadiusPx,
                            )
                            val poi = map.queryRenderedFeatures(box, *poiLayers.toTypedArray())
                                .firstNotNullOfOrNull { feature ->
                                    feature.toMapPoiPlace(position, poiAttribution)
                                }
                            if (poi != null) {
                                selectPoi(poi)
                                true
                            } else {
                                false
                            }
                        }
                    }
                }
            }
            map.addOnMapLongClickListener { location ->
                if (allowManual) drop(location.mapPoint())
                allowManual
            }
            map.addOnCameraIdleListener {
                markerCamera = map.cameraPosition
                if (positioned) cameraIdle(map.cameraPosition)
                map.visibleWithoutSheet(inset.first, inset.second)?.let(viewport)
            }
            val catalog = appearance?.let { MapAppearanceCatalog(context) }
            val styleBuilder = if (catalog != null) {
                val json = context.assets.open("map-index-light.json").bufferedReader().use { it.readText() }
                Style.Builder().fromJson(catalog.styleJson(json, appearance))
            } else {
                Style.Builder().fromUri(styleUrl)
            }
            map.setStyle(styleBuilder) { style ->
                if (!disposed) {
                    if (catalog != null) {
                        catalog.symbolNames.filter { catalog.category(it) in appearance.categories }.forEach { symbol ->
                            style.addImage("poi-$symbol", catalog.icon(symbol, appearance.icons, isDarkMap))
                        }
                    }
                    if (catalog != null) {
                        for (icon in catalog.landmarkIconNames) style.addImage("landmark-$icon", catalog.landmarkIcon(icon, isDarkMap))
                    }
                    style.addSource(GeoJsonSource(PINS))
                    style.addSource(GeoJsonSource(PIN_LABELS))
                    style.addSource(GeoJsonSource(ROUTE))
                    style.addLayer(LineLayer("$ROUTE-casing", ROUTE).withProperties(
                        lineColor(android.graphics.Color.WHITE), lineWidth(6.5f),
                        lineOffset(Expression.toNumber(get("offset"))), lineCap("round"), lineJoin("round"),
                    ))
                    style.addLayer(LineLayer(ROUTE, ROUTE).withProperties(
                        lineColor(Expression.toColor(get("color"))), lineWidth(4f),
                        lineOffset(Expression.toNumber(get("offset"))), lineCap("round"), lineJoin("round"),
                    ))
                    style.addLayer(SymbolLayer(PIN_LABELS, PIN_LABELS).withProperties(
                        iconImage(get("image")),
                        iconAnchor("right"),
                        iconOffset(arrayOf(-22f, 0f)),
                        iconAllowOverlap(false),
                        iconIgnorePlacement(false),
                        symbolSortKey(get("priority")),
                    ))
                    style.addLayer(SymbolLayer(PINS, PINS).withProperties(
                        iconImage(get("image")), iconAllowOverlap(true), iconIgnorePlacement(false),
                        iconOffset(get("offset")),
                        symbolSortKey(get("priority")),
                    ))
                    ready = map to style
                }
            }
        }
        val observer = object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = mapView.onStart()
            override fun onResume(owner: LifecycleOwner) = mapView.onResume()
            override fun onPause(owner: LifecycleOwner) = mapView.onPause()
            override fun onStop(owner: LifecycleOwner) = mapView.onStop()
        }
        owner.lifecycle.addObserver(observer)
        val memory = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Used by Android versions that still dispatch onLowMemory")
            override fun onLowMemory() = mapView.onLowMemory()
        }
        context.applicationContext.registerComponentCallbacks(memory)
        onDispose {
            disposed = true
            val state = owner.lifecycle.currentState
            owner.lifecycle.removeObserver(observer)
            context.applicationContext.unregisterComponentCallbacks(memory)
            if (state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) mapView.onPause()
            if (state.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) mapView.onStop()
            mapView.removeOnDidFailLoadingMapListener(listener)
            mapView.onDestroy()
        }
    }

    LaunchedEffect(ready) {
        if (ready == null) {
            delay(15_000)
            failure("The basemap took too long to load.")
        }
    }
    val registeredImages = remember(ready) { mutableSetOf<String>() }
    LaunchedEffect(ready, markers, selectedId, markerCamera) {
        val (map, style) = ready ?: return@LaunchedEffect
        val visibleMarkers = if (map.cameraPosition.zoom < 16) {
            val (clusterable, fixed) = markers.partition { it.cluster && it.id != selectedId }
            val groups = clusterable.groupBy { marker ->
                val pixel = map.projection.toScreenLocation(LatLng(marker.point.mercatorLatitude, marker.point.longitude))
                (pixel.x / (44 * density.density)).toInt() to (pixel.y / (44 * density.density)).toInt()
            }
            clusterPoints.clear()
            fixed + groups.values.mapIndexed { index, group ->
                val first = group.first()
                if (group.size == 1) first else {
                    val id = "cluster/$index"
                    clusterPoints[id] = first.point
                    first.copy(id = id, label = group.size.toString(), title = null)
                }
            }
        } else {
            clusterPoints.clear()
            markers
        }
        val pinFeatures = mutableListOf<Feature>()
        val labelFeatures = mutableListOf<Feature>()
        val atPoint = mutableMapOf<MapPoint, Int>()
        for (marker in visibleMarkers.sortedBy { it.id == selectedId }) {
            val stack = atPoint.getOrDefault(marker.point, 0)
            atPoint[marker.point] = stack + 1
            val selected = marker.id == selectedId
            val image = "illuc/${marker.color}/${marker.label}/$selected"
            if (registeredImages.add(image)) style.addImage(image, markerBitmap(marker.label, marker.color, selected, density.density))
            pinFeatures += Feature.fromGeometry(marker.point.geoPoint()).apply {
                addStringProperty("id", marker.id)
                addStringProperty("image", image)
                addProperty("offset", com.google.gson.JsonArray().apply { add(stack * 30); add(0) })
                addNumberProperty("priority", if (selected) 2 else 1)
            }
            val cleanTitle = marker.title?.trim()?.take(28)?.takeIf { it.isNotEmpty() }
            if (cleanTitle != null && (selected || (stack == 0 && visibleMarkers.size <= 4))) {
                val labelImage = "illuc-lbl/$isDarkMap/$selected/${cleanTitle.hashCode()}/${cleanTitle.length}"
                if (registeredImages.add(labelImage)) {
                    style.addImage(labelImage, markerTitlePillBitmap(cleanTitle, isDarkMap, selected, density.density))
                }
                labelFeatures += Feature.fromGeometry(marker.point.geoPoint()).apply {
                    addStringProperty("id", marker.id)
                    addStringProperty("image", labelImage)
                    addNumberProperty("priority", if (selected) 2 else 0)
                }
            }
        }
        style.getSourceAs<GeoJsonSource>(PINS)?.setGeoJson(FeatureCollection.fromFeatures(pinFeatures))
        style.getSourceAs<GeoJsonSource>(PIN_LABELS)?.setGeoJson(FeatureCollection.fromFeatures(labelFeatures))
    }
    LaunchedEffect(ready, route) {
        val style = ready?.second ?: return@LaunchedEffect
        val features = route.mapNotNull { line ->
            val points = line.points.mapNotNull { p -> p.takeIf { it.size == 2 }?.let { MapPoint(it[1], it[0]).geoPoint() } }
            if (points.size < 2) null else Feature.fromGeometry(LineString.fromLngLats(points)).apply {
                addStringProperty("color", String.format(java.util.Locale.ROOT, "#%06X", line.color and 0xffffff))
                addNumberProperty("offset", line.offset)
            }
        }
        style.getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }
    LaunchedEffect(ready, camera) {
        val map = ready?.first ?: return@LaunchedEffect
        // MapLibre needs the laid-out viewport to fit a padded bounds.
        while (map.width < 1 || map.height < 1) delay(16)
        if (camera != null) {
            positioned = true
            val position = camera.position
            if (position == null) map.fit(camera.points, inset.first, inset.second)
            else {
                val update = CameraUpdateFactory.newCameraPosition(position)
                if (camera.animated) map.animateCamera(update, 350) else map.moveCamera(update)
            }
            onCameraApplied(camera)
        } else if (!positioned) {
            positioned = true
            val previous = restoreCamera
            if (previous != null) {
                map.moveCamera(CameraUpdateFactory.newCameraPosition(previous))
            } else {
                map.fit(initialFit, inset.first, inset.second)
            }
        }
    }
    LaunchedEffect(ready, top, bottom) {
        ready?.first?.visibleWithoutSheet(top, bottom)?.let(viewport)
    }

    key(mapView) {
        AndroidView(
            factory = { mapView },
            modifier = modifier.then(backdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier),
        )
    }
}

private fun MapLibreMap.visibleWithoutSheet(top: Int, bottom: Int): MapBounds? {
    if (height <= top + bottom + 24 || width <= 0) return null
    val corners = listOf(
        projection.fromScreenLocation(PointF(0f, top.toFloat())).mapPoint(),
        projection.fromScreenLocation(PointF(width, top.toFloat())).mapPoint(),
        projection.fromScreenLocation(PointF(0f, height - bottom)).mapPoint(),
        projection.fromScreenLocation(PointF(width, height - bottom)).mapPoint(),
    )
    return MapBounds(
        north = corners.maxOf { it.latitude },
        east = corners.maxOf { it.longitude },
        south = corners.minOf { it.latitude },
        west = corners.minOf { it.longitude },
    )
}

private fun MapLibreMap.fit(points: List<MapPoint>, top: Int, bottom: Int) {
    val distinct = points.distinct()
    if (distinct.isEmpty()) return
    val room = (height.toInt() - top - 48).coerceAtLeast(0)
    val bottomPadding = bottom.coerceAtMost(minOf(room, (height * 0.58f).toInt()))
    val padding = intArrayOf(54, top + 16, 54, bottomPadding + 16)
    val geometry = if (distinct.size == 1) distinct.first().geoPoint() else {
        org.maplibre.geojson.MultiPoint.fromLngLats(distinct.map { it.geoPoint() })
    }
    val position = getCameraForGeometry(geometry, padding)
    if (position != null && position.zoom.isFinite() && position.zoom <= 16) {
        animateCamera(CameraUpdateFactory.newCameraPosition(position), 240)
    } else {
        // At a single point the fit may be degenerate. Apply the same visible-area padding.
        val first = distinct.first()
        animateCamera(CameraUpdateFactory.newCameraPosition(
            org.maplibre.android.camera.CameraPosition.Builder()
                .target(LatLng(first.mercatorLatitude, first.longitude))
                .zoom(15.5).padding(0.0, top.toDouble(), 0.0, bottomPadding.toDouble()).build(),
        ), 240)
    }
}

private fun LatLng.mapPoint(): MapPoint =
    MapPoint(latitude, ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0)

private fun MapPoint.geoPoint(): Point = Point.fromLngLat(longitude, mercatorLatitude)

private val poiFeaturePropertyKeys = listOf("name_en", "name:latin", "name", "name:en", "subclass", "class")

private fun Feature.safeStringProperty(key: String): String? {
    val value = properties()?.get(key) ?: return null
    return if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString else null
}

private fun Feature.toMapPoiPlace(fallback: MapPoint, basemapAttribution: List<String>): PlaceLocation? {
    val coordinates = (geometry() as? Point)
        ?.takeIf { it.latitude().isFinite() && it.longitude().isFinite() && it.latitude() in -90.0..90.0 }
        ?.let { LatLng(it.latitude(), it.longitude()).mapPoint() }
        ?: fallback
    val props = buildMap(poiFeaturePropertyKeys.size) {
        for (key in poiFeaturePropertyKeys) {
            safeStringProperty(key)?.let { put(key, it) }
        }
    }
    return mapPoiToPlaceLocation(props, coordinates, basemapAttribution)
}

private fun Style.poiLayerIds(): List<String> = layers
    .filterIsInstance<SymbolLayer>()
    .filter { isPoiLayer(it.id, it.sourceLayer) }
    .map { it.id }

private fun markerBitmap(label: String, color: Int, selected: Boolean, scale: Float): Bitmap {
    val size = if (selected) 46 else if (label.length >= 4) 42 else 36
    val pixels = (size * scale).toInt()
    val bitmap = createBitmap(pixels, pixels)
    val canvas = Canvas(bitmap).apply { scale(scale, scale) }
    val center = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(center, center, center - 1f, paint)
    paint.color = color
    canvas.drawCircle(center, center, center - if (selected) 5f else 3f, paint)
    paint.color = android.graphics.Color.WHITE
    paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = if (label.length > 2) 12f else 16f
    canvas.drawText(label, center, center - (paint.ascent() + paint.descent()) / 2, paint)
    return bitmap
}

private fun markerTitlePillBitmap(title: String, dark: Boolean, selected: Boolean, scale: Float): Bitmap {
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) android.graphics.Color.WHITE else android.graphics.Color.rgb(17, 17, 17)
        typeface = if (selected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.create(
            android.graphics.Typeface.DEFAULT,
            android.graphics.Typeface.BOLD,
        )
        textSize = 12.5f
    }
    val textWidth = textPaint.measureText(title)
    val padH = 10f
    val heightDp = 28f
    val widthDp = (textWidth + padH * 2).coerceIn(48f, 188f)
    val bitmap = createBitmap((widthDp * scale).toInt().coerceAtLeast(1), (heightDp * scale).toInt().coerceAtLeast(1))
    val canvas = Canvas(bitmap).apply { scale(scale, scale) }
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) android.graphics.Color.argb(240, 28, 28, 30) else android.graphics.Color.argb(245, 255, 255, 255)
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = if (selected) 1.5f else 1f
        color = if (dark) android.graphics.Color.argb(120, 255, 255, 255) else android.graphics.Color.argb(45, 17, 17, 17)
    }
    val rect = RectF(1f, 1f, widthDp - 1f, heightDp - 1f)
    val radius = heightDp / 2f
    canvas.drawRoundRect(rect, radius, radius, bgPaint)
    canvas.drawRoundRect(rect, radius, radius, borderPaint)
    val centerY = heightDp / 2f - (textPaint.ascent() + textPaint.descent()) / 2f
    canvas.drawText(title, padH, centerY, textPaint)
    return bitmap
}
