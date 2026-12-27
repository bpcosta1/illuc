package app.illuc.android.ui.maps

import app.illuc.android.BuildConfig
import app.illuc.android.data.model.BasemapStyle
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

internal const val OFFLINE_MAX_POSITION_TILES = 900
internal const val OFFLINE_MAX_SPAN_DEGREES = 1.0
internal const val OFFLINE_BOUNDS_PADDING_DEGREES = 0.012

private const val EARTH_RADIUS_KM = 6_371.0
private const val CORE_CLUSTER_RADIUS_KM = 15.0
private const val DESTINATION_ANCHOR_RADIUS_KM = 35.0
private const val NEARBY_SAVED_PLACE_RADIUS_KM = 8.0
private const val NEARBY_SAVED_PLACE_MAX_TILES = 450
private const val DISTANT_TRANSPORT_KM = 10.0

internal enum class OfflineAreaScope(val storageValue: String, val label: String) {
    DESTINATION("destination", "Destination"),
    SELECTED_DAY("day", "Selected day"),
    VISIBLE_REGION("visible", "Visible map");

    companion object {
        fun fromStorage(raw: String?): OfflineAreaScope =
            entries.firstOrNull { it.storageValue.equals(raw, ignoreCase = true) } ?: DESTINATION
    }
}

internal enum class OfflinePinKind {
    VISIT_STOP,
    TRANSPORT_DEPARTURE,
    TRANSPORT_ARRIVAL,
    SAVED_PLACE,
}

internal data class OfflinePin(
    val id: String,
    val name: String,
    val point: MapPoint,
    val kind: OfflinePinKind,
    val dayDate: String? = null,
    val stopId: String? = null,
    val savedPlaceId: String? = null,
) {
    val isTransportEndpoint: Boolean
        get() = kind == OfflinePinKind.TRANSPORT_DEPARTURE || kind == OfflinePinKind.TRANSPORT_ARRIVAL
}

internal enum class ExclusionReason(val label: String) {
    DISTANT_TRANSPORT("Distant airport or transit hub"),
    DISTANT_SAVED_PLACE("Distant saved place"),
    OUTSIDE_AREA("Outside selected area"),
}

internal data class ExcludedOfflinePin(
    val pin: OfflinePin,
    val reason: ExclusionReason,
)

internal sealed class OfflineStyleAvailability {
    data class Available(val styleUrl: String) : OfflineStyleAvailability()
    data class Unavailable(val reason: UnavailableStyleReason, val message: String, val canRetryConfig: Boolean) : OfflineStyleAvailability()
}

internal enum class UnavailableStyleReason {
    BASEMAP_DISABLED,
    CONFIG_NOT_CACHED,
    CONFIG_NOT_LOADED,
    STYLE_URL_UNAVAILABLE,
    PROVIDER_DISALLOWED,
}

internal data class OfflineAreaPreview(
    val scope: OfflineAreaScope,
    val areaLabel: String,
    val dayDate: String?,
    val plan: OfflinePlan,
    val includedStops: List<OfflinePin>,
    val includedSavedPlaces: List<OfflinePin>,
    val excludedPins: List<ExcludedOfflinePin>,
    val dimensionsSummary: String,
    val boundsSummary: String,
)

internal enum class OfflineAreaUnavailableReason {
    NO_PINS,
    NO_DAY_SELECTED,
    NO_PINS_FOR_DAY,
    NO_VIEWPORT,
    TOO_BROAD,
    UNSUPPORTED_BOUNDS,
}

internal sealed class OfflineAreaPlanResult {
    data class Ready(val preview: OfflineAreaPreview) : OfflineAreaPlanResult()
    data class Unavailable(
        val reason: OfflineAreaUnavailableReason,
        val message: String,
        val estimatedPositionTiles: Int? = null,
    ) : OfflineAreaPlanResult()
}

internal fun evaluateOfflineStyleAvailability(
    config: MapsConfig?,
    styleUrl: String?,
    isOnline: Boolean,
    customAllowedUrl: String = BuildConfig.OFFLINE_STYLE_URL,
): OfflineStyleAvailability {
    if (config == null) {
        return if (isOnline) {
            OfflineStyleAvailability.Unavailable(
                reason = UnavailableStyleReason.CONFIG_NOT_LOADED,
                message = "Map settings have not loaded yet. Refresh map settings to check offline download support.",
                canRetryConfig = true,
            )
        } else {
            OfflineStyleAvailability.Unavailable(
                reason = UnavailableStyleReason.CONFIG_NOT_CACHED,
                message = "Offline - map settings were not cached before losing connectivity.",
                canRetryConfig = false,
            )
        }
    }
    val style: BasemapStyle = config.style
    if (style.mode == "disabled") {
        return OfflineStyleAvailability.Unavailable(
            reason = UnavailableStyleReason.BASEMAP_DISABLED,
            message = "Basemap is disabled on this server. Offline map downloads are unavailable.",
            canRetryConfig = false,
        )
    }
    if (styleUrl.isNullOrBlank()) {
        return OfflineStyleAvailability.Unavailable(
            reason = UnavailableStyleReason.STYLE_URL_UNAVAILABLE,
            message = "The server basemap style URL is unavailable or does not meet HTTPS requirements.",
            canRetryConfig = isOnline,
        )
    }
    if (!style.allowsOffline(styleUrl, customAllowedUrl)) {
        return OfflineStyleAvailability.Unavailable(
            reason = UnavailableStyleReason.PROVIDER_DISALLOWED,
            message = "The configured map style does not have approved offline download permission in this build.",
            canRetryConfig = false,
        )
    }
    return OfflineStyleAvailability.Available(styleUrl)
}

// A tile position can require multiple sources plus shared fonts, sprites and style data.
// Use a range for sparse and dense areas. A 21-position Midtown pack measured 12 MB.
internal fun estimateOfflineBytes(positionTiles: Int): LongRange {
    val positions = positionTiles.coerceAtLeast(0).toLong()
    val low = 1_500_000L + positions * 42_000L
    val high = 12_000_000L + positions * 100_000L
    return low.coerceAtMost(OFFLINE_MAX_BYTES)..high.coerceAtMost(OFFLINE_MAX_BYTES)
}

internal fun estimateOfflineTilePositions(bounds: MapBounds): Int {
    if (!bounds.isValidSingleBox()) return Int.MAX_VALUE
    val clampedNorth = bounds.north.coerceIn(-85.0, 85.0)
    val clampedSouth = bounds.south.coerceIn(-85.0, 85.0)
    fun y(lat: Double, n: Int) = floor((1 - asinh(tan(Math.toRadians(lat))) / PI) * n / 2).toInt()
    fun x(lon: Double, n: Int) = floor((lon + 180.0) * n / 360.0).toInt()
    var total = 0L
    for (z in 0..OFFLINE_MAX_ZOOM) {
        val n = 1 shl z
        val width = (x(bounds.east, n) - x(bounds.west, n) + 1).coerceAtLeast(1).toLong()
        val height = (y(clampedSouth, n) - y(clampedNorth, n) + 1).coerceAtLeast(1).toLong()
        total += width * height
        if (total > Int.MAX_VALUE) return Int.MAX_VALUE
    }
    return total.toInt()
}

internal fun planBoundsForOffline(bounds: MapBounds): OfflinePlan? {
    if (!bounds.isValidSingleBox()) return null
    if (bounds.north > 85.0 || bounds.south < -85.0 || bounds.east >= 180.0 || bounds.west <= -180.0) return null
    if (bounds.east - bounds.west > OFFLINE_MAX_SPAN_DEGREES || bounds.north - bounds.south > OFFLINE_MAX_SPAN_DEGREES) {
        return null
    }
    val estimate = estimateOfflineTilePositions(bounds)
    // Leave room for secondary sources and non-tile resources. The transport also limits
    // total HTTP requests, regardless of how many tile sources a style contains.
    if (estimate <= 0 || estimate > OFFLINE_MAX_POSITION_TILES) return null
    return OfflinePlan(bounds = bounds, positionTiles = estimate)
}

internal fun MapBounds.isValidSingleBox(): Boolean =
    north.isFinite() && east.isFinite() && south.isFinite() && west.isFinite() &&
        north > south && east > west &&
        north <= 90.0 && south >= -90.0 &&
        east <= 180.0 && west >= -180.0

internal fun MapBounds.contains(point: MapPoint): Boolean =
    point.latitude in south..north && point.longitude in west..east

internal fun MapBounds.containsBounds(other: MapBounds): Boolean =
    other.south >= south && other.north <= north && other.west >= west && other.east <= east

internal fun MapBounds.overlaps(other: MapBounds): Boolean =
    north >= other.south && south <= other.north && east >= other.west && west <= other.east

internal fun MapBounds.centerPoint(): MapPoint =
    MapPoint((north + south) / 2.0, (east + west) / 2.0)

internal fun distanceKm(a: MapPoint, b: MapPoint): Double {
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val sinLat = sin(dLat / 2.0)
    val sinLon = sin(dLon / 2.0)
    val h = sinLat * sinLat + cos(lat1) * cos(lat2) * sinLon * sinLon
    return 2.0 * EARTH_RADIUS_KM * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

internal fun formatAreaDimensionsKm(bounds: MapBounds, locale: Locale = Locale.US): String {
    val midLat = (bounds.north + bounds.south) / 2.0
    val heightKm = distanceKm(MapPoint(bounds.south, bounds.west), MapPoint(bounds.north, bounds.west))
    val widthKm = distanceKm(MapPoint(midLat, bounds.west), MapPoint(midLat, bounds.east))
    return String.format(locale, "%.1f x %.1f km", widthKm.coerceAtLeast(0.1), heightKm.coerceAtLeast(0.1))
}

internal fun formatBoundsSummary(bounds: MapBounds, locale: Locale = Locale.US): String {
    fun lat(value: Double): String =
        String.format(locale, "%.2f°%s", kotlin.math.abs(value), if (value >= 0.0) "N" else "S")
    fun lon(value: Double): String =
        String.format(locale, "%.2f°%s", kotlin.math.abs(value), if (value >= 0.0) "E" else "W")
    return "${lat(bounds.south)}-${lat(bounds.north)}, ${lon(bounds.west)}-${lon(bounds.east)}"
}

internal fun collectTripPins(snapshot: TripSnapshot): List<OfflinePin> = buildList {
    for (stop in snapshot.allStops) {
        val isTransport = stop.category == StopCategory.FLIGHT || stop.category == StopCategory.TRANSIT
        val primary = stop.location.point()
        val arrival = stop.arrivalLocation.point()
        if (primary != null) {
            add(
                OfflinePin(
                    id = "stop:${stop.id}",
                    name = if (isTransport) {
                        stop.location?.name?.takeIf { it.isNotBlank() } ?: stop.title
                    } else {
                        stop.title.ifBlank { stop.location?.name.orEmpty() }
                    },
                    point = primary,
                    kind = if (isTransport) OfflinePinKind.TRANSPORT_DEPARTURE else OfflinePinKind.VISIT_STOP,
                    dayDate = stop.dayDate,
                    stopId = stop.id,
                ),
            )
        }
        if (arrival != null && arrival != primary) {
            add(
                OfflinePin(
                    id = "arrival:${stop.id}",
                    name = stop.arrivalLocation?.name?.takeIf { it.isNotBlank() } ?: "${stop.title} arrival",
                    point = arrival,
                    kind = if (isTransport) OfflinePinKind.TRANSPORT_ARRIVAL else OfflinePinKind.VISIT_STOP,
                    dayDate = stop.end?.date ?: stop.dayDate,
                    stopId = stop.id,
                ),
            )
        }
    }
    for (place in snapshot.savedPlaces) {
        val pt = place.location.point() ?: continue
        add(
            OfflinePin(
                id = "saved:${place.id}",
                name = place.location.name.ifBlank { "Saved place" },
                point = pt,
                kind = OfflinePinKind.SAVED_PLACE,
                savedPlaceId = place.id,
            ),
        )
    }
}

internal fun planOfflineArea(
    snapshot: TripSnapshot,
    scope: OfflineAreaScope,
    selectedDayDate: String? = null,
    viewport: MapBounds? = null,
    locale: Locale = Locale.US,
): OfflineAreaPlanResult {
    val allPins = collectTripPins(snapshot)
    val destination = snapshot.trip.destination
    val destinationPoint = destination.point()

    return when (scope) {
        OfflineAreaScope.DESTINATION -> planDestinationArea(snapshot, allPins, destinationPoint, locale)
        OfflineAreaScope.SELECTED_DAY -> planSelectedDayArea(snapshot, allPins, selectedDayDate, locale)
        OfflineAreaScope.VISIBLE_REGION -> planVisibleRegionArea(snapshot, allPins, destinationPoint, viewport, locale)
    }
}

private fun planDestinationArea(
    snapshot: TripSnapshot,
    allPins: List<OfflinePin>,
    destinationPoint: MapPoint?,
    locale: Locale,
): OfflineAreaPlanResult {
    val visitPins = allPins.filter { it.kind == OfflinePinKind.VISIT_STOP }
    val savedPins = allPins.filter { it.kind == OfflinePinKind.SAVED_PLACE }
    val arrivalPins = allPins.filter { it.kind == OfflinePinKind.TRANSPORT_ARRIVAL }
    val departurePins = allPins.filter { it.kind == OfflinePinKind.TRANSPORT_DEPARTURE }

    val seedPoints: List<MapPoint> = when {
        visitPins.isNotEmpty() -> {
            val corePins = selectCoherentCluster(visitPins, destinationPoint)
            val fittedCore = fitPointsWithinBudget(corePins.map { it.point }, destinationPoint)
            val coreCentroid = centroidOf(fittedCore)
            // Only expand to include nearby saved places when they stay inside the compact city area.
            var expanded = fittedCore
            var currentPlan = planOfflineTrip(expanded)
            if (currentPlan != null && coreCentroid != null) {
                val nearbySaved = savedPins
                    .filter { distanceKm(coreCentroid, it.point) <= NEARBY_SAVED_PLACE_RADIUS_KM }
                    .sortedBy { distanceKm(coreCentroid, it.point) }
                for (saved in nearbySaved) {
                    val candidate = expanded + saved.point
                    val candidatePlan = planOfflineTrip(candidate)
                    if (candidatePlan != null && candidatePlan.positionTiles <= NEARBY_SAVED_PLACE_MAX_TILES) {
                        expanded = candidate
                        currentPlan = candidatePlan
                    }
                }
            }
            expanded
        }
        destinationPoint != null -> listOf(destinationPoint)
        savedPins.isNotEmpty() -> {
            val cluster = selectCoherentCluster(savedPins, null)
            fitPointsWithinBudget(cluster.map { it.point }, null)
        }
        arrivalPins.isNotEmpty() -> {
            val cluster = selectCoherentCluster(arrivalPins, null)
            fitPointsWithinBudget(cluster.map { it.point }, null)
        }
        departurePins.isNotEmpty() -> listOf(departurePins.first().point)
        else -> return OfflineAreaPlanResult.Unavailable(
            reason = OfflineAreaUnavailableReason.NO_PINS,
            message = "Add a trip destination or at least one pinned stop, or switch to Visible map.",
        )
    }

    val plan = planOfflineTrip(seedPoints)
        ?: return OfflineAreaPlanResult.Unavailable(
            reason = OfflineAreaUnavailableReason.TOO_BROAD,
            message = "The destination pins span too large an area. Choose a single day or Visible map.",
        )

    val center = plan.bounds.centerPoint()
    val destName = snapshot.trip.destination?.name?.takeIf { it.isNotBlank() }
    val label = if (destName != null && (destinationPoint == null || distanceKm(destinationPoint, center) <= DESTINATION_ANCHOR_RADIUS_KM)) {
        destName
    } else {
        "Destination area"
    }

    return OfflineAreaPlanResult.Ready(
        buildPreview(
            scope = OfflineAreaScope.DESTINATION,
            areaLabel = label,
            dayDate = null,
            plan = plan,
            allPins = allPins,
            locale = locale,
        ),
    )
}

private fun planSelectedDayArea(
    snapshot: TripSnapshot,
    allPins: List<OfflinePin>,
    selectedDayDate: String?,
    locale: Locale,
): OfflineAreaPlanResult {
    if (selectedDayDate.isNullOrBlank()) {
        return OfflineAreaPlanResult.Unavailable(
            reason = OfflineAreaUnavailableReason.NO_DAY_SELECTED,
            message = "Choose a trip day to download its map area.",
        )
    }
    val extras = TripPlanningLogic.buildDayExtras(snapshot, selectedDayDate)
    val extraArrivalIds = extras.arrivals.mapTo(mutableSetOf()) { "arrival:${it.id}" }
    val dayPins = allPins.filter { pin ->
        pin.dayDate == selectedDayDate || pin.id in extraArrivalIds
    }
    if (dayPins.isEmpty()) {
        return OfflineAreaPlanResult.Unavailable(
            reason = OfflineAreaUnavailableReason.NO_PINS_FOR_DAY,
            message = "No pinned stops on ${DateTimeFormatting.formatMapDayPill(selectedDayDate)}.",
        )
    }
    val dayVisits = dayPins.filter { it.kind == OfflinePinKind.VISIT_STOP }
    val dayArrivals = dayPins.filter { it.kind == OfflinePinKind.TRANSPORT_ARRIVAL }
    val destinationPoint = snapshot.trip.destination.point()

    val chosenPins = when {
        dayVisits.isNotEmpty() -> selectCoherentCluster(dayVisits, destinationPoint)
        dayArrivals.isNotEmpty() -> selectCoherentCluster(dayArrivals, destinationPoint)
        else -> selectCoherentCluster(dayPins, destinationPoint)
    }
    val fittedPoints = fitPointsWithinBudget(chosenPins.map { it.point }, destinationPoint)
    val plan = planOfflineTrip(fittedPoints)
        ?: return OfflineAreaPlanResult.Unavailable(
            reason = OfflineAreaUnavailableReason.TOO_BROAD,
            message = "The stops on ${DateTimeFormatting.formatMapDayPill(selectedDayDate)} span too large an area. Use Visible map to pick a neighborhood.",
        )

    return OfflineAreaPlanResult.Ready(
        buildPreview(
            scope = OfflineAreaScope.SELECTED_DAY,
            areaLabel = DateTimeFormatting.formatMapDayPill(selectedDayDate),
            dayDate = selectedDayDate,
            plan = plan,
            allPins = allPins,
            locale = locale,
        ),
    )
}

private fun planVisibleRegionArea(
    snapshot: TripSnapshot,
    allPins: List<OfflinePin>,
    destinationPoint: MapPoint?,
    viewport: MapBounds?,
    locale: Locale,
): OfflineAreaPlanResult {
    if (viewport == null) {
        return OfflineAreaPlanResult.Unavailable(
            reason = OfflineAreaUnavailableReason.NO_VIEWPORT,
            message = "Open the map and frame the area you want, then return here to download the visible region.",
        )
    }
    if (!viewport.isValidSingleBox()) {
        return OfflineAreaPlanResult.Unavailable(
            reason = OfflineAreaUnavailableReason.UNSUPPORTED_BOUNDS,
            message = "Pan away from the date line or polar edges so the visible area forms a single region.",
        )
    }
    val clamped = MapBounds(
        north = viewport.north.coerceAtMost(85.0),
        east = viewport.east.coerceAtMost(179.999),
        south = viewport.south.coerceAtLeast(-85.0),
        west = viewport.west.coerceAtLeast(-179.999),
    )
    if (!clamped.isValidSingleBox()) {
        return OfflineAreaPlanResult.Unavailable(
            reason = OfflineAreaUnavailableReason.UNSUPPORTED_BOUNDS,
            message = "The current map bounds cannot be downloaded.",
        )
    }
    val estimate = estimateOfflineTilePositions(clamped)
    val plan = planBoundsForOffline(clamped)
    if (plan == null) {
        val detail = if (estimate in 1..999_999) {
            " (about $estimate tile positions; limit is $OFFLINE_MAX_POSITION_TILES)"
        } else {
            ""
        }
        return OfflineAreaPlanResult.Unavailable(
            reason = OfflineAreaUnavailableReason.TOO_BROAD,
            message = "Zoom in closer on the map to fit within the offline area limit$detail.",
            estimatedPositionTiles = estimate.takeIf { it < Int.MAX_VALUE },
        )
    }

    val destName = snapshot.trip.destination?.name?.takeIf { it.isNotBlank() }
    val label = if (destName != null && destinationPoint != null && plan.bounds.contains(destinationPoint)) {
        "$destName (visible area)"
    } else {
        "Visible map area"
    }

    return OfflineAreaPlanResult.Ready(
        buildPreview(
            scope = OfflineAreaScope.VISIBLE_REGION,
            areaLabel = label,
            dayDate = null,
            plan = plan,
            allPins = allPins,
            locale = locale,
        ),
    )
}

private fun buildPreview(
    scope: OfflineAreaScope,
    areaLabel: String,
    dayDate: String?,
    plan: OfflinePlan,
    allPins: List<OfflinePin>,
    locale: Locale,
): OfflineAreaPreview {
    val center = plan.bounds.centerPoint()
    val includedStops = mutableListOf<OfflinePin>()
    val includedSavedPlaces = mutableListOf<OfflinePin>()
    val excluded = mutableListOf<ExcludedOfflinePin>()

    for (pin in allPins) {
        if (plan.bounds.contains(pin.point)) {
            if (pin.kind == OfflinePinKind.SAVED_PLACE) includedSavedPlaces += pin
            else includedStops += pin
        } else {
            val reason = when {
                pin.isTransportEndpoint && distanceKm(center, pin.point) >= DISTANT_TRANSPORT_KM ->
                    ExclusionReason.DISTANT_TRANSPORT
                pin.kind == OfflinePinKind.SAVED_PLACE -> ExclusionReason.DISTANT_SAVED_PLACE
                else -> ExclusionReason.OUTSIDE_AREA
            }
            excluded += ExcludedOfflinePin(pin, reason)
        }
    }

    return OfflineAreaPreview(
        scope = scope,
        areaLabel = areaLabel,
        dayDate = dayDate,
        plan = plan,
        includedStops = includedStops,
        includedSavedPlaces = includedSavedPlaces,
        excludedPins = excluded,
        dimensionsSummary = formatAreaDimensionsKm(plan.bounds, locale),
        boundsSummary = formatBoundsSummary(plan.bounds, locale),
    )
}

private fun selectCoherentCluster(
    pins: List<OfflinePin>,
    destinationPoint: MapPoint?,
): List<OfflinePin> {
    if (pins.size <= 1) return pins

    // If a trip destination is set and at least one pin is near it, anchor clustering near the destination.
    val candidates = if (destinationPoint != null) {
        val nearDestination = pins.filter { distanceKm(it.point, destinationPoint) <= DESTINATION_ANCHOR_RADIUS_KM }
        if (nearDestination.isNotEmpty()) nearDestination else pins
    } else {
        pins
    }

    var bestCluster = listOf(candidates.first())
    var bestScore = -1.0

    for (anchor in candidates) {
        val cluster = candidates.filter { distanceKm(anchor.point, it.point) <= CORE_CLUSTER_RADIUS_KM }
        val distinctDays = cluster.mapNotNull { it.dayDate }.distinct().size
        val destBonus = if (destinationPoint != null) {
            val avgDist = cluster.map { distanceKm(it.point, destinationPoint) }.average()
            1.0 / (1.0 + avgDist / 10.0)
        } else {
            0.0
        }
        val score = cluster.size * 100.0 + distinctDays * 5.0 + destBonus
        if (score > bestScore) {
            bestScore = score
            bestCluster = cluster
        }
    }
    return bestCluster
}

private fun fitPointsWithinBudget(
    points: List<MapPoint>,
    anchorHint: MapPoint?,
): List<MapPoint> {
    if (points.isEmpty()) return emptyList()
    if (planOfflineTrip(points) != null) return points

    val center = anchorHint?.takeIf { hint ->
        points.any { distanceKm(it, hint) <= DESTINATION_ANCHOR_RADIUS_KM }
    } ?: centroidOf(points) ?: points.first()

    val sorted = points.sortedBy { distanceKm(center, it) }
    val kept = mutableListOf(sorted.first())
    for (pt in sorted.drop(1)) {
        if (planOfflineTrip(kept + pt) != null) {
            kept += pt
        }
    }
    return kept
}

private fun centroidOf(points: List<MapPoint>): MapPoint? {
    if (points.isEmpty()) return null
    val lat = points.map { it.latitude }.average()
    val lon = points.map { it.longitude }.average()
    return MapPoint(lat, lon)
}

internal fun isAreaAlreadyCovered(
    bounds: MapBounds,
    compatibleRegions: List<OfflineRegionRecord>,
): Boolean = compatibleRegions.any { region ->
    region.bounds != null && region.bounds.containsBounds(bounds)
}
