package app.illuc.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.data.model.DayWeather
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.TripWeather
import app.illuc.android.data.model.WeatherHourlyPoint
import app.illuc.android.data.model.WeatherKind
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.TabularTimeStyle
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.StopWeatherCue
import app.illuc.android.util.WeatherFormatting
import app.illuc.android.util.WeatherIconKey

@Composable
internal fun DayWeatherPill(
    dayWeather: DayWeather,
    destinationName: String?,
    unitPreference: TemperatureUnitPreference,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val locale = LocalLocale.current.platformLocale
    val description = remember(dayWeather.weatherCode) {
        WeatherFormatting.describeWeatherCode(dayWeather.weatherCode)
    }
    val showLocation = remember(dayWeather.locationLabel, destinationName) {
        WeatherFormatting.shouldShowWeatherLocation(dayWeather, destinationName)
    }
    val isTypical = dayWeather.kind == WeatherKind.TYPICAL
    val summaryText = remember(dayWeather, unitPreference, locale, showLocation) {
        val tempText = if (isTypical) {
            "Typical · ${WeatherFormatting.formatTemperatureRange(dayWeather.tempMinC, dayWeather.tempMaxC, unitPreference, locale, highFirst = false)}"
        } else {
            WeatherFormatting.formatTemperatureRange(dayWeather.tempMinC, dayWeather.tempMaxC, unitPreference, locale, highFirst = true)
        }
        val precipPart = if (!isTypical && (dayWeather.precipitationProbabilityPct ?: 0) >= 20) {
            " · ${dayWeather.precipitationProbabilityPct}%"
        } else {
            ""
        }
        val locationPart = if (showLocation) " · ${dayWeather.locationLabel.trim()}" else ""
        "$tempText$precipPart$locationPart"
    }
    val spokenDescription = remember(dayWeather, description, summaryText) {
        val dateLabel = DateTimeFormatting.formatDayHeader(dayWeather.date)
        val kindLabel = if (isTypical) "Typical weather" else description.label
        "Weather for $dateLabel: $kindLabel, $summaryText. Tap for details."
    }

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = "Open weather details",
                onClick = onClick,
            )
            .semantics { contentDescription = spokenDescription },
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape = CircleShape,
            color = if (isTypical) colors.surface else MaterialTheme.colorScheme.surfaceContainerHigh,
            border = if (isTypical) BorderStroke(1.dp, colors.divider) else null,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = weatherStrokeIcon(description.icon),
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = if (isTypical) colors.secondaryText else colors.primaryText,
                )
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = if (isTypical) FontWeight.Medium else FontWeight.SemiBold,
                    ),
                    color = if (isTypical) colors.secondaryText else colors.primaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun StopWeatherCueBadge(
    cue: StopWeatherCue,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = "Open day weather forecast",
                onClick = onClick,
            )
            .semantics { contentDescription = "Forecast during stop: ${cue.label}. Tap for day weather." },
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, colors.divider),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = weatherStrokeIcon(cue.icon),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = colors.primaryText,
                )
                Text(
                    text = cue.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DayWeatherSheet(
    dayWeather: DayWeather,
    tripWeather: TripWeather,
    unitPreference: TemperatureUnitPreference,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val locale = LocalLocale.current.platformLocale
    val description = remember(dayWeather.weatherCode) {
        WeatherFormatting.describeWeatherCode(dayWeather.weatherCode)
    }
    val dateLabel = remember(dayWeather.date) {
        DateTimeFormatting.formatFullDayHeader(dayWeather.date) ?: dayWeather.date
    }
    val locationLabel = dayWeather.locationLabel.trim().takeUnless {
        it.isEmpty() || it.equals("Trip location", ignoreCase = true)
    }
    val tempRangeText = remember(dayWeather, unitPreference, locale) {
        WeatherFormatting.formatTemperatureRange(
            minC = dayWeather.tempMinC,
            maxC = dayWeather.tempMaxC,
            pref = unitPreference,
            locale = locale,
            highFirst = dayWeather.kind == WeatherKind.FORECAST,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        BackHandler(onBack = onDismiss)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.primaryText,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (locationLabel != null) {
                        Text(
                            text = locationLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText,
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = tempRangeText,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.primaryText,
                    )
                    Text(
                        text = if (dayWeather.kind == WeatherKind.FORECAST) "High / Low" else "Low - High",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.secondaryText,
                    )
                }
            }

            // Condition summary card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = weatherStrokeIcon(description.icon),
                            contentDescription = description.label,
                            modifier = Modifier.size(30.dp),
                            tint = colors.primaryText,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (dayWeather.kind == WeatherKind.TYPICAL) {
                                    "Typical weather · ${description.label}"
                                } else {
                                    description.label
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primaryText,
                            )
                            if (dayWeather.kind == WeatherKind.TYPICAL) {
                                val yearsText = dayWeather.sampleYears?.let { "$it-year" } ?: "multi-year"
                                Text(
                                    text = "Based on $yearsText historical average for this time of year. Live forecast becomes available within 16 days.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                        }
                    }
                }
            }

            // Stats grid
            val stats = buildList<Pair<String, String>> {
                val prob = dayWeather.precipitationProbabilityPct
                val mm = dayWeather.precipitationMm
                val precipText = when {
                    prob != null && mm != null -> "${prob}% · ${WeatherFormatting.formatPrecipitationMm(mm, locale)}"
                    prob != null -> "${prob}%"
                    mm != null -> WeatherFormatting.formatPrecipitationMm(mm, locale)
                    else -> null
                }
                if (precipText != null) add("Precipitation" to precipText)
                dayWeather.windSpeedMaxKmh?.let {
                    add("Wind max" to WeatherFormatting.formatWindSpeed(it, unitPreference, locale))
                }
                dayWeather.uvIndexMax?.let {
                    add("UV max" to WeatherFormatting.formatUvIndex(it, locale))
                }
                if (dayWeather.sunrise != null || dayWeather.sunset != null) {
                    val daylight = listOfNotNull(
                        dayWeather.sunrise?.let { "Rise $it" },
                        dayWeather.sunset?.let { "Set $it" },
                    ).joinToString(" · ")
                    add("Sun" to daylight)
                }
            }

            if (stats.isNotEmpty()) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val columns = if (maxWidth >= 300.dp) 2 else 1
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        stats.chunked(columns).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { (label, value) ->
                                    WeatherStatCard(
                                        label = label,
                                        value = value,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowItems.size < columns) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // Hourly forecast strip
            if (dayWeather.kind == WeatherKind.FORECAST && dayWeather.hourly.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Hourly forecast",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                        modifier = Modifier.semantics { heading() },
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 4.dp),
                    ) {
                        items(dayWeather.hourly, key = { it.time }) { point ->
                            HourlyForecastCard(
                                point = point,
                                unitPreference = unitPreference,
                            )
                        }
                    }
                }
            }

            // Footer with age + attribution
            HorizontalDivider(color = colors.divider)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val ageText = WeatherFormatting.formatWeatherUpdatedAge(
                    cachedAtEpochMillis = WeatherFormatting.weatherReferenceTimestampMillis(tripWeather),
                )
                val isCachedCue = WeatherFormatting.isWeatherCachedCueNeeded(tripWeather)
                if (ageText != null) {
                    val footerStatus = if (isCachedCue) "$ageText · Cached for offline use" else ageText
                    Text(
                        text = footerStatus,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.secondaryText,
                    )
                }
                val attributions = tripWeather.attribution.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                if (attributions.isNotEmpty()) {
                    Text(
                        text = attributions.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
        }
    }
}

@Composable
private fun WeatherStatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = colors.canvas,
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.secondaryText,
            )
            Text(
                text = value,
                style = TabularTimeStyle.copy(fontSize = 14.sp, lineHeight = 19.sp),
                color = colors.primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HourlyForecastCard(
    point: WeatherHourlyPoint,
    unitPreference: TemperatureUnitPreference,
) {
    val colors = LocalIllucColors.current
    val locale = LocalLocale.current.platformLocale
    val description = remember(point.weatherCode) {
        WeatherFormatting.describeWeatherCode(point.weatherCode)
    }
    val tempText = remember(point.temperatureC, unitPreference, locale) {
        WeatherFormatting.formatTemperature(point.temperatureC, unitPreference, locale)
    }
    val precipPct = point.precipitationProbabilityPct?.takeIf { it >= 20 }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.canvas,
        border = BorderStroke(1.dp, colors.divider),
        modifier = Modifier.widthIn(min = 66.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = point.time,
                style = TabularTimeStyle.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.secondaryText,
            )
            Icon(
                imageVector = weatherStrokeIcon(description.icon),
                contentDescription = description.label,
                modifier = Modifier.size(20.dp),
                tint = colors.primaryText,
            )
            Text(
                text = tempText,
                style = TabularTimeStyle.copy(fontSize = 14.sp, lineHeight = 18.sp),
                color = colors.primaryText,
            )
            Text(
                text = if (precipPct != null) "${precipPct}%" else " ",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = colors.secondaryText,
            )
        }
    }
}

// --- Monochrome rounded-stroke weather icons (24x24 grid, ~1.9u stroke) ---

internal fun weatherStrokeIcon(key: WeatherIconKey): ImageVector = when (key) {
    WeatherIconKey.CLEAR -> WeatherIconClear
    WeatherIconKey.PARTLY_CLOUDY -> WeatherIconPartlyCloudy
    WeatherIconKey.OVERCAST -> WeatherIconOvercast
    WeatherIconKey.FOG -> WeatherIconFog
    WeatherIconKey.DRIZZLE -> WeatherIconDrizzle
    WeatherIconKey.RAIN -> WeatherIconRain
    WeatherIconKey.SNOW -> WeatherIconSnow
    WeatherIconKey.SHOWERS -> WeatherIconShowers
    WeatherIconKey.THUNDERSTORM -> WeatherIconThunderstorm
}

private inline fun strokeIcon(
    name: String,
    block: ImageVector.Builder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply(block).build()

private inline fun ImageVector.Builder.strokePath(
    strokeWidth: Float = 1.9f,
    block: PathBuilder.() -> Unit,
) {
    path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = strokeWidth,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    )
}

private val WeatherIconClear: ImageVector by lazy {
    strokeIcon("WeatherClear") {
        strokePath {
            // Circle centered at (12, 12), radius 4
            moveTo(16f, 12f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8f, 12f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16f, 12f)
            close()
            // Rays
            moveTo(12f, 2.5f); lineTo(12f, 4.5f)
            moveTo(12f, 19.5f); lineTo(12f, 21.5f)
            moveTo(2.5f, 12f); lineTo(4.5f, 12f)
            moveTo(19.5f, 12f); lineTo(21.5f, 12f)
            moveTo(5.3f, 5.3f); lineTo(6.7f, 6.7f)
            moveTo(17.3f, 17.3f); lineTo(18.7f, 18.7f)
            moveTo(18.7f, 5.3f); lineTo(17.3f, 6.7f)
            moveTo(6.7f, 17.3f); lineTo(5.3f, 18.7f)
        }
    }
}

private val WeatherIconPartlyCloudy: ImageVector by lazy {
    strokeIcon("WeatherPartlyCloudy") {
        strokePath {
            // Sun peek upper-left
            moveTo(9f, 3.2f); lineTo(9f, 4.7f)
            moveTo(4.5f, 5.1f); lineTo(5.6f, 6.2f)
            moveTo(2.7f, 9.5f); lineTo(4.2f, 9.5f)
            moveTo(13.5f, 5.1f); lineTo(12.4f, 6.2f)
            moveTo(6.2f, 12.2f)
            arcTo(3.2f, 3.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 11.7f, 8.7f)
            // Foreground cloud lower-right
            moveTo(8.5f, 19.5f)
            lineTo(17.2f, 19.5f)
            arcTo(3.3f, 3.3f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.7f, 13f)
            arcTo(4.2f, 4.2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 9.7f, 11.6f)
            arcTo(3.4f, 3.4f, 0f, isMoreThanHalf = false, isPositiveArc = false, 8.5f, 19.5f)
            close()
        }
    }
}

private val WeatherIconOvercast: ImageVector by lazy {
    strokeIcon("WeatherOvercast") {
        strokePath {
            moveTo(7.2f, 18f)
            lineTo(17.4f, 18f)
            arcTo(3.6f, 3.6f, 0f, isMoreThanHalf = false, isPositiveArc = false, 18f, 10.9f)
            arcTo(4.8f, 4.8f, 0f, isMoreThanHalf = false, isPositiveArc = false, 8.8f, 9.3f)
            arcTo(3.9f, 3.9f, 0f, isMoreThanHalf = false, isPositiveArc = false, 7.2f, 18f)
            close()
        }
    }
}

private val WeatherIconFog: ImageVector by lazy {
    strokeIcon("WeatherFog") {
        strokePath {
            // Cloud arch above mist lines
            moveTo(5.8f, 12.5f)
            arcTo(3.6f, 3.6f, 0f, isMoreThanHalf = false, isPositiveArc = true, 8.8f, 7.7f)
            arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 17.5f, 9.2f)
            arcTo(3.3f, 3.3f, 0f, isMoreThanHalf = false, isPositiveArc = true, 19.5f, 12.5f)
            // Mist bars
            moveTo(4f, 15.5f); lineTo(20f, 15.5f)
            moveTo(6f, 19f); lineTo(18f, 19f)
        }
    }
}

private val WeatherIconDrizzle: ImageVector by lazy {
    strokeIcon("WeatherDrizzle") {
        strokePath {
            moveTo(7.2f, 14.5f)
            lineTo(17.4f, 14.5f)
            arcTo(3.4f, 3.4f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.9f, 7.8f)
            arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, 9.2f, 6.4f)
            arcTo(3.7f, 3.7f, 0f, isMoreThanHalf = false, isPositiveArc = false, 7.2f, 14.5f)
            close()
            moveTo(8.5f, 17.5f); lineTo(8f, 18.8f)
            moveTo(12.5f, 18.2f); lineTo(12f, 19.5f)
            moveTo(16.5f, 17.5f); lineTo(16f, 18.8f)
        }
    }
}

private val WeatherIconRain: ImageVector by lazy {
    strokeIcon("WeatherRain") {
        strokePath {
            moveTo(7.2f, 14f)
            lineTo(17.4f, 14f)
            arcTo(3.4f, 3.4f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.9f, 7.3f)
            arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, 9.2f, 5.9f)
            arcTo(3.7f, 3.7f, 0f, isMoreThanHalf = false, isPositiveArc = false, 7.2f, 14f)
            close()
            moveTo(8.8f, 16.6f); lineTo(7.4f, 20.5f)
            moveTo(12.8f, 16.6f); lineTo(11.4f, 20.5f)
            moveTo(16.8f, 16.6f); lineTo(15.4f, 20.5f)
        }
    }
}

private val WeatherIconSnow: ImageVector by lazy {
    strokeIcon("WeatherSnow") {
        strokePath {
            moveTo(7.2f, 13.8f)
            lineTo(17.4f, 13.8f)
            arcTo(3.4f, 3.4f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.9f, 7.1f)
            arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, 9.2f, 5.7f)
            arcTo(3.7f, 3.7f, 0f, isMoreThanHalf = false, isPositiveArc = false, 7.2f, 13.8f)
            close()
            // Crisp snow flakes
            moveTo(8f, 16.8f); lineTo(8f, 19.6f)
            moveTo(6.8f, 17.5f); lineTo(9.2f, 18.9f)
            moveTo(9.2f, 17.5f); lineTo(6.8f, 18.9f)
            moveTo(12.5f, 17.6f); lineTo(12.5f, 20.4f)
            moveTo(11.3f, 18.3f); lineTo(13.7f, 19.7f)
            moveTo(13.7f, 18.3f); lineTo(11.3f, 19.7f)
            moveTo(16.8f, 16.8f); lineTo(16.8f, 19.6f)
            moveTo(15.6f, 17.5f); lineTo(18f, 18.9f)
            moveTo(18f, 17.5f); lineTo(15.6f, 18.9f)
        }
    }
}

private val WeatherIconShowers: ImageVector by lazy {
    strokeIcon("WeatherShowers") {
        strokePath {
            // Sun peek
            moveTo(8.5f, 2.8f); lineTo(8.5f, 4.2f)
            moveTo(4.2f, 4.6f); lineTo(5.2f, 5.6f)
            moveTo(2.5f, 8.8f); lineTo(3.9f, 8.8f)
            moveTo(5.8f, 11.2f)
            arcTo(3f, 3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 11f, 8f)
            // Cloud
            moveTo(8.5f, 15.5f)
            lineTo(17.4f, 15.5f)
            arcTo(3.1f, 3.1f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.9f, 9.4f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = false, isPositiveArc = false, 10.2f, 8.2f)
            arcTo(3.3f, 3.3f, 0f, isMoreThanHalf = false, isPositiveArc = false, 8.5f, 15.5f)
            close()
            // Rain drops
            moveTo(10.5f, 18f); lineTo(9.4f, 21f)
            moveTo(15f, 18f); lineTo(13.9f, 21f)
        }
    }
}

private val WeatherIconThunderstorm: ImageVector by lazy {
    strokeIcon("WeatherThunderstorm") {
        strokePath {
            moveTo(7.2f, 14f)
            lineTo(17.4f, 14f)
            arcTo(3.4f, 3.4f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.9f, 7.3f)
            arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, 9.2f, 5.9f)
            arcTo(3.7f, 3.7f, 0f, isMoreThanHalf = false, isPositiveArc = false, 7.2f, 14f)
            close()
            // Bolt
            moveTo(13.2f, 14f)
            lineTo(10.2f, 18f)
            lineTo(13.6f, 18f)
            lineTo(11f, 21.8f)
        }
    }
}
