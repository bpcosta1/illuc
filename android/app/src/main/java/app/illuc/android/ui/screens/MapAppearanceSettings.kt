package app.illuc.android.ui.screens

import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withScale
import androidx.core.graphics.toColorInt
import app.illuc.android.data.model.BaseMap
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.PoiCategory
import app.illuc.android.data.model.PoiDensity
import app.illuc.android.data.model.PoiIconPack
import app.illuc.android.ui.components.GlassIcon
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.rememberGlassSource
import app.illuc.android.ui.maps.MapAppearanceCatalog
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import com.kyant.backdrop.backdrops.layerBackdrop

private enum class MapPicker(val title: String) {
    Icons("Icon pack"), Density("Density"), Categories("Categories"),
}

@Composable
internal fun MapAppearanceSettings(
    appearance: MapAppearance,
    mapStyleMode: String?,
    onChange: (MapAppearance) -> Unit,
) {
    val context = LocalContext.current
    val catalog = remember(context) { MapAppearanceCatalog(context) }
    val previews = remember(context) {
        BaseMap.entries.associateWith { map ->
            context.assets.open("${map.name.lowercase()}.webp").use { BitmapFactory.decodeStream(it) }
        }
    }
    var picker by rememberSaveable { mutableStateOf<MapPicker?>(null) }
    val colors = LocalIllucColors.current

    if (mapStyleMode != null && mapStyleMode != "openfreemap") {
        val lead = if (mapStyleMode == "custom") "This server uses a custom map." else "Maps are disabled on this server."
        SettingsCaption("$lead These preferences apply to built-in OpenFreeMap maps.")
    }
    MapPreview(appearance, catalog, previews.getValue(appearance.base))
    SettingsGroup {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Base map",
                Modifier.padding(horizontal = 3.dp).semantics { heading() },
                color = colors.primaryText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BaseMap.entries.chunked(3).forEach { maps ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        maps.forEach { map ->
                            val selected = appearance.base == map
                            val shape = RoundedCornerShape(10.dp)
                            Column(
                                modifier = Modifier.weight(1f).clip(shape).selectable(selected, role = Role.RadioButton) {
                                    onChange(appearance.copy(base = map))
                                }.padding(3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(Modifier.fillMaxWidth().aspectRatio(1.7f).clip(shape)
                                    .border(if (selected) 2.dp else 1.dp, if (selected) colors.action else colors.divider, shape)) {
                                    Image(previews.getValue(map).asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    if (selected) Box(
                                        Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).clip(CircleShape).background(colors.action),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = colors.onAction)
                                    }
                                }
                                Text(map.name, color = colors.primaryText, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
    SettingsGroup {
        SettingsRow("Icon pack", appearance.icons.name, Icons.Outlined.LocationOn) { picker = MapPicker.Icons }
        SettingsDivider()
        SettingsRow("Density", appearance.density.name, Icons.Outlined.Layers) { picker = MapPicker.Density }
        SettingsDivider()
        SettingsToggle("Place labels", appearance.labels, { onChange(appearance.copy(labels = it)) }, Icons.AutoMirrored.Outlined.Label)
        SettingsDivider()
        val categorySummary = when (appearance.categories.size) {
            PoiCategory.entries.size -> "All"
            0 -> "None"
            else -> appearance.categories.size.toString()
        }
        SettingsRow("Categories", categorySummary, Icons.Outlined.Category) { picker = MapPicker.Categories }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(onClick = { onChange(MapAppearance()) }, enabled = appearance != MapAppearance()) { Text("Reset to defaults") }
    }

    picker?.let { active ->
        AlertDialog(
            onDismissRequest = { picker = null },
            title = { Text(active.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SettingsGroup {
                        when (active) {
                            MapPicker.Icons -> Column(Modifier.selectableGroup()) {
                                PoiIconPack.entries.forEachIndexed { index, pack ->
                                    if (index > 0) SettingsDivider(16)
                                    val samples = remember(catalog, pack, appearance.base.isDark) {
                                        listOf("museum", "coffee", "tree").map { symbol ->
                                            catalog.icon(symbol, pack, appearance.base.isDark).asImageBitmap()
                                        }
                                    }
                                    SettingsChoice(pack.name, appearance.icons == pack, onClick = {
                                        onChange(appearance.copy(icons = pack))
                                        picker = null
                                    }) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            samples.forEach { image -> Image(image, null, Modifier.size(24.dp)) }
                                        }
                                    }
                                }
                            }
                            MapPicker.Density -> Column(Modifier.selectableGroup()) {
                                PoiDensity.entries.forEachIndexed { index, density ->
                                    if (index > 0) SettingsDivider(16)
                                    SettingsChoice(density.name, appearance.density == density, onClick = {
                                        onChange(appearance.copy(density = density))
                                        picker = null
                                    })
                                }
                            }
                            MapPicker.Categories -> PoiCategory.entries.forEachIndexed { index, category ->
                                if (index > 0) SettingsDivider(16)
                                SettingsToggle(category.name, category in appearance.categories, { selected ->
                                    val categories = if (selected) appearance.categories + category else appearance.categories - category
                                    onChange(appearance.copy(categories = categories))
                                })
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picker = null }) { Text("Done") } },
        )
    }
}

@Composable
private fun MapPreview(appearance: MapAppearance, catalog: MapAppearanceCatalog, background: android.graphics.Bitmap) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    val previewBackdrop = rememberGlassSource()
    val previewRatio by animateFloatAsState(
        targetValue = if (expanded) 960f / 680f else 960f / 400f,
        animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.contentTween(IllucMotion.ScreenDurationMs),
        label = "Map preview ratio",
    )
    val previewOffsetY by animateFloatAsState(
        targetValue = if (expanded) 0f else -250f,
        animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.contentTween(IllucMotion.ScreenDurationMs),
        label = "Map preview offset",
    )
    val icons = remember(catalog, appearance.icons, appearance.base.isDark) {
        catalog.symbolNames.associateWith { catalog.icon(it, appearance.icons, appearance.base.isDark) }
    }
    val places = remember(catalog, appearance, expanded) {
        catalog.sample.filter { place ->
            place.tier <= appearance.density.ordinal && catalog.category(place.symbol) in appearance.categories &&
                (expanded || place.y >= 230)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(previewRatio).clip(RoundedCornerShape(20.dp))) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .then(previewBackdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier)
                    .semantics {
                        contentDescription = "Porto map preview, ${appearance.base.name}, ${appearance.icons.name} icons, ${appearance.density.name} density"
                    },
            ) {
                // Both the bundled map and the sample POI anchors use 960 x 680 coordinates.
                drawIntoCanvas { composeCanvas ->
                    val canvas = composeCanvas.nativeCanvas
                    canvas.withScale(size.width / 960f, size.width / 960f) {
                        canvas.translate(0f, previewOffsetY)
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        canvas.drawBitmap(background, null, RectF(0f, 0f, 960f, 680f), paint)
                        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        for (place in places) {
                            val radius = when (place.tier) { 0 -> 18f; 1 -> 16f; else -> 13f }
                            val x = place.x.toFloat()
                            val y = place.y.toFloat()
                            canvas.drawBitmap(icons.getValue(place.symbol), null, RectF(x - radius, y - radius, x + radius, y + radius), paint)
                            if (!appearance.labels || place.tier == 2) continue
                            val lines = place.name.split('|')
                            val textX = when (place.anchor) { "l" -> x - 22f; "t", "b" -> x; else -> x + 22f }
                            val textY = when (place.anchor) { "t" -> y - 28f; "b" -> y + 32f; else -> y + 5f - (lines.size - 1) * 8f }
                            paint.textAlign = when (place.anchor) { "l" -> Paint.Align.RIGHT; "t", "b" -> Paint.Align.CENTER; else -> Paint.Align.LEFT }
                            paint.textSize = if (place.tier == 0) 16f else 15f
                            lines.forEachIndexed { index, line ->
                                val lineY = textY + index * 17f
                                paint.style = Paint.Style.STROKE
                                paint.strokeWidth = 4.5f
                                paint.color = if (appearance.base.isDark) AndroidColor.rgb(23, 28, 36) else AndroidColor.WHITE
                                canvas.drawText(line, textX, lineY, paint)
                                paint.style = Paint.Style.FILL
                                paint.color = catalog.labelColor(catalog.category(place.symbol), appearance).toColorInt()
                                canvas.drawText(line, textX, lineY, paint)
                            }
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                GlassIcon(
                    icon = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.OpenInFull,
                    label = if (expanded) "Collapse map preview" else "Expand map preview",
                    backdrop = previewBackdrop,
                    onClick = { expanded = !expanded },
                )
            }
        }
        Text("OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors",
            color = colors.secondaryText, style = MaterialTheme.typography.labelSmall)
    }
}
