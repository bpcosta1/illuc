package app.illuc.android.ui.maps

import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TripSnapshot
import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class SearchScopeKind {
    VIEWPORT,
    DAY_CITY,
    DESTINATION,
    TRIP_CLUSTER,
}

internal data class SearchScopeArea(
    val id: String,
    val label: String,
    val center: MapPoint,
    val bounds: MapBounds,
    val kind: SearchScopeKind,
) {
    fun apiParameters(): Map<String, String> = mapOf(
        "latitude" to center.latitude.toString(),
        "longitude" to center.longitude.toString(),
        "west" to bounds.west.toString(),
        "south" to bounds.south.toString(),
        "east" to bounds.east.toString(),
        "north" to bounds.north.toString(),
    )
}

internal sealed interface ActiveSearchScope {
    data class Area(val area: SearchScopeArea) : ActiveSearchScope
    data object Anywhere : ActiveSearchScope
}

internal data class ResolvedTripSearchScope(
    val defaultArea: SearchScopeArea?,
    val cityOptions: List<SearchScopeArea>,
    val hasAmbiguousCities: Boolean,
    val distantMarkerIds: Set<String>,
)

internal data class CameraFitPlan(
    val defaultPoints: List<MapPoint>,
    val allPoints: List<MapPoint>,
    val hasDistantEndpoints: Boolean,
)

internal data class SearchCandidateOption(
    val location: PlaceLocation,
    val savedPlace: SavedPlace? = null,
)

internal object SearchScopeResolver {
    private const val EARTH_RADIUS_KM = 6371.0
    private const val CLUSTER_RADIUS_KM = 120.0
    private const val LONG_DISTANCE_KM = 120.0
    private const val FLIGHT_LONG_DISTANCE_KM = 60.0
    private const val DISTANT_OUTLIER_KM = 250.0
    private const val DEDUPE_DISTANCE_KM = 0.12

    private val DIACRITICS_REGEX = Regex("\\p{Mn}+")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val POSTAL_REGEX = Regex("\\b\\d{4,6}(-\\d{4})?\\b")
    private val HOUSE_NUMBER_REGEX = Regex("""\d+[a-z]?(?:[-/]\d+[a-z]?)?""", RegexOption.IGNORE_CASE)
    private val US_STATE_REGEX = Regex("^[A-Z]{2}$")
    private val STREET_HINT_REGEX = Regex(
        "\\b(st|street|ave|avenue|rd|road|blvd|boulevard|dr|drive|ln|lane|pl|place|sq|square|rua|av|avenida|rynek|ul|ulica|platz|str|strasse|via|calle|rue)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun haversineKm(a: MapPoint, b: MapPoint): Double {
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * EARTH_RADIUS_KM * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
    }

    fun normalizeText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFKD)
        val stripped = DIACRITICS_REGEX.replace(decomposed, "")
        return NON_ALNUM_REGEX.replace(stripped.lowercase(Locale.ROOT), " ").trim()
    }

    fun tokenize(raw: String?): List<String> = normalizeText(raw).split(' ').filter { it.isNotEmpty() }

    fun boundsAroundPoint(
        center: MapPoint,
        halfLat: Double = 0.25,
        halfLon: Double = 0.35,
    ): MapBounds {
        val cosLat = cos(center.latitude * PI / 180.0).coerceAtLeast(0.25)
        val scaledHalfLon = min(halfLon / cosLat, 2.0)
        val clampedHalfLat = min(halfLat, 2.0)
        return MapBounds(
            north = round4(min(89.5, center.latitude + clampedHalfLat)),
            east = round4(min(179.9, center.longitude + scaledHalfLon)),
            south = round4(max(-89.5, center.latitude - clampedHalfLat)),
            west = round4(max(-179.9, center.longitude - scaledHalfLon)),
        )
    }

    fun clampBoundsForSearch(bounds: MapBounds): MapBounds {
        val centerLat = (bounds.south + bounds.north) / 2.0
        val rawLonSpan = if (bounds.east >= bounds.west) bounds.east - bounds.west else bounds.east + 360.0 - bounds.west
        val centerLon = if (bounds.east >= bounds.west) {
            (bounds.west + bounds.east) / 2.0
        } else {
            (((bounds.west + rawLonSpan / 2.0 + 180.0) % 360.0) + 360.0) % 360.0 - 180.0
        }
        val latSpan = (bounds.north - bounds.south).coerceIn(0.04, 4.5)
        val lonSpan = rawLonSpan.coerceIn(0.04, 4.5)
        return MapBounds(
            north = round4(min(89.5, centerLat + latSpan / 2.0)),
            east = round4(min(179.9, centerLon + lonSpan / 2.0)),
            south = round4(max(-89.5, centerLat - latSpan / 2.0)),
            west = round4(max(-179.9, centerLon - lonSpan / 2.0)),
        )
    }

    fun boundsCenter(bounds: MapBounds): MapPoint = MapPoint(
        latitude = round5((bounds.south + bounds.north) / 2.0),
        longitude = round5((bounds.west + bounds.east) / 2.0),
    )

    fun boundsFromPoints(points: List<MapPoint>): MapBounds {
        if (points.isEmpty()) return boundsAroundPoint(MapPoint(0.0, 0.0))
        if (points.size == 1) return boundsAroundPoint(points.first())
        val south = points.minOf { it.latitude }
        val north = points.maxOf { it.latitude }
        val west = points.minOf { it.longitude }
        val east = points.maxOf { it.longitude }
        val latPad = max(0.12, (north - south) * 0.25)
        val lonPad = max(0.16, (east - west) * 0.25)
        return clampBoundsForSearch(
            MapBounds(
                north = north + latPad,
                east = east + lonPad,
                south = south - latPad,
                west = west - lonPad,
            ),
        )
    }

    fun viewportToScopeArea(bounds: MapBounds, label: String = "This map area"): SearchScopeArea {
        val clamped = clampBoundsForSearch(bounds)
        return SearchScopeArea(
            id = "viewport:${clamped.west},${clamped.south},${clamped.east},${clamped.north}",
            label = label,
            center = boundsCenter(clamped),
            bounds = clamped,
            kind = SearchScopeKind.VIEWPORT,
        )
    }

    fun resolve(
        snapshot: TripSnapshot,
        days: List<ItineraryDay>,
        selectedDayDate: String?,
    ): ResolvedTripSearchScope {
        val destination = snapshot.trip.destination
        val destinationPoint = destination.point()
        val savedPlaces = snapshot.savedPlaces

        val nonTransportTripAnchors = collectTripWideNonTransportAnchors(days, savedPlaces)
        val tripClusters = clusterAnchors(nonTransportTripAnchors).sortedByDescending { it.totalWeight }
        val primaryTripReference = destinationPoint ?: tripClusters.firstOrNull()?.center

        val activeDaySlot = selectedDayDate?.let { date -> days.firstOrNull { it.date == date } }

        val activeDayVisitAnchors = mutableListOf<Anchor>()
        val activeDayArrivalAnchors = mutableListOf<Anchor>()

        if (activeDaySlot != null) {
            var order = 0
            // Overnight stays continuing through activeDaySlot.date
            for (day in days) {
                for (stop in day.stops) {
                    if (stop.category != StopCategory.LODGING || stop.dayDate == activeDaySlot.date) continue
                    val startDate = stop.start?.date ?: stop.dayDate
                    val endDate = stop.end?.date ?: continue
                    if (activeDaySlot.date > startDate && activeDaySlot.date <= endDate) {
                        val pt = stop.location.point() ?: continue
                        order += 1
                        activeDayVisitAnchors += Anchor(pt, extractCityFromLocation(stop.location), 3, order)
                    }
                }
            }
            // Cross-day transport arrivals landing on activeDaySlot.date
            for (day in days) {
                for (stop in day.stops) {
                    if (stop.dayDate == activeDaySlot.date) continue
                    if (stop.end?.date != activeDaySlot.date) continue
                    val arrPt = stop.arrivalLocation.point() ?: continue
                    val depPt = stop.location.point()
                    if (depPt != null &&
                        isLongDistanceTransport(stop) &&
                        isOutlierTransportEndpoint(arrPt, depPt, primaryTripReference, isDeparture = false)
                    ) {
                        continue
                    }
                    order += 1
                    activeDayArrivalAnchors += Anchor(arrPt, extractCityFromLocation(stop.arrivalLocation), 2, order)
                }
            }
            // Stops scheduled on activeDaySlot.date
            for (stop in activeDaySlot.stops) {
                order += 1
                val isTransport = stop.category == StopCategory.FLIGHT || stop.category == StopCategory.TRANSIT
                val depPt = stop.location.point()
                val arrPt = stop.arrivalLocation.point()
                if (isTransport && depPt != null && arrPt != null && isLongDistanceTransport(stop)) {
                    val depOutlier = isOutlierTransportEndpoint(depPt, arrPt, primaryTripReference, isDeparture = true)
                    val arrOutlier = isOutlierTransportEndpoint(arrPt, depPt, primaryTripReference, isDeparture = false)
                    if (!arrOutlier && (stop.end == null || stop.end.date == activeDaySlot.date)) {
                        activeDayArrivalAnchors += Anchor(arrPt, extractCityFromLocation(stop.arrivalLocation), 2, order)
                    }
                    if (!depOutlier && arrOutlier) {
                        activeDayArrivalAnchors += Anchor(depPt, extractCityFromLocation(stop.location), 2, order)
                    }
                } else if (isTransport) {
                    val pt = arrPt ?: depPt
                    if (pt != null) {
                        val loc = if (arrPt != null) stop.arrivalLocation else stop.location
                        activeDayArrivalAnchors += Anchor(pt, extractCityFromLocation(loc), 1, order)
                    }
                } else if (depPt != null) {
                    val weight = if (stop.category == StopCategory.LODGING) 3 else 2
                    activeDayVisitAnchors += Anchor(depPt, extractCityFromLocation(stop.location), weight, order)
                }
            }
        }

        val destinationArea = if (destination != null && destinationPoint != null) {
            SearchScopeArea(
                id = "destination:${normalizeText(destination.name).ifEmpty { "${destinationPoint.latitude},${destinationPoint.longitude}" }}",
                label = destination.name,
                center = destinationPoint,
                bounds = boundsAroundPoint(destinationPoint),
                kind = SearchScopeKind.DESTINATION,
            )
        } else {
            null
        }

        var defaultArea: SearchScopeArea? = null
        val cityOptions = mutableListOf<SearchScopeArea>()
        var hasAmbiguousCities = false

        fun addOptionUnique(area: SearchScopeArea) {
            val exists = cityOptions.any {
                normalizeText(it.label) == normalizeText(area.label) &&
                    haversineKm(it.center, area.center) <= CLUSTER_RADIUS_KM
            }
            if (!exists) cityOptions += area
        }

        when {
            activeDayVisitAnchors.isNotEmpty() -> {
                val dayClusters = clusterAnchors(activeDayVisitAnchors + activeDayArrivalAnchors)
                    .sortedWith(compareByDescending<AnchorCluster> { it.totalWeight }.thenByDescending { it.maxOrder })
                val areas = dayClusters.map { clusterToArea(it, SearchScopeKind.DAY_CITY, destination, destinationPoint) }
                areas.forEach(::addOptionUnique)
                defaultArea = areas.firstOrNull() ?: destinationArea
                hasAmbiguousCities = areas.size > 1
                if (destinationArea != null) addOptionUnique(destinationArea)
            }
            activeDayArrivalAnchors.isNotEmpty() -> {
                val arrivalClusters = clusterAnchors(activeDayArrivalAnchors)
                    .sortedWith(compareByDescending<AnchorCluster> { it.totalWeight }.thenByDescending { it.maxOrder })
                val primaryArrival = arrivalClusters.first()
                if (destinationArea != null &&
                    destinationPoint != null &&
                    haversineKm(primaryArrival.center, destinationPoint) <= CLUSTER_RADIUS_KM
                ) {
                    defaultArea = destinationArea
                    addOptionUnique(destinationArea)
                } else {
                    val areas = arrivalClusters.map { clusterToArea(it, SearchScopeKind.DAY_CITY, destination, destinationPoint) }
                    areas.forEach(::addOptionUnique)
                    defaultArea = areas.firstOrNull() ?: destinationArea
                    hasAmbiguousCities = areas.size > 1
                    if (destinationArea != null) addOptionUnique(destinationArea)
                }
            }
            destinationArea != null -> {
                defaultArea = destinationArea
                addOptionUnique(destinationArea)
                for (cluster in tripClusters) {
                    if (destinationPoint != null && haversineKm(cluster.center, destinationPoint) <= CLUSTER_RADIUS_KM) {
                        continue
                    }
                    addOptionUnique(clusterToArea(cluster, SearchScopeKind.TRIP_CLUSTER, destination, destinationPoint))
                }
            }
            tripClusters.isNotEmpty() -> {
                val areas = tripClusters.map { clusterToArea(it, SearchScopeKind.TRIP_CLUSTER, destination, destinationPoint) }
                areas.forEach(::addOptionUnique)
                defaultArea = areas.firstOrNull()
                hasAmbiguousCities = areas.size > 1
            }
            else -> {
                val flightArrivals = mutableListOf<Anchor>()
                var order = 0
                for (day in days) {
                    for (stop in day.stops) {
                        val arrPt = stop.arrivalLocation.point() ?: continue
                        order += 1
                        flightArrivals += Anchor(arrPt, extractCityFromLocation(stop.arrivalLocation), 1, order)
                    }
                }
                if (flightArrivals.isNotEmpty()) {
                    val areas = clusterAnchors(flightArrivals).map {
                        clusterToArea(it, SearchScopeKind.TRIP_CLUSTER, destination, destinationPoint)
                    }
                    areas.forEach(::addOptionUnique)
                    defaultArea = areas.firstOrNull()
                }
            }
        }

        val localFocusReference = defaultArea?.center ?: primaryTripReference
        val distantMarkerIds = mutableSetOf<String>()
        val shownDays = if (activeDaySlot != null) listOf(activeDaySlot) else days
        for (day in shownDays) {
            for (stop in day.stops) {
                if (!isLongDistanceTransport(stop)) continue
                val depPt = stop.location.point() ?: continue
                val arrPt = stop.arrivalLocation.point() ?: continue
                if (isOutlierTransportEndpoint(depPt, arrPt, localFocusReference, isDeparture = true)) {
                    distantMarkerIds += stop.id
                }
                if (isOutlierTransportEndpoint(arrPt, depPt, localFocusReference, isDeparture = false)) {
                    distantMarkerIds += "arrival/${stop.id}"
                }
            }
        }

        return ResolvedTripSearchScope(
            defaultArea = defaultArea,
            cityOptions = cityOptions,
            hasAmbiguousCities = hasAmbiguousCities,
            distantMarkerIds = distantMarkerIds,
        )
    }

    fun resolveCameraFitPoints(
        markers: List<MapMarker>,
        distantMarkerIds: Set<String>,
        fallbackDestination: MapPoint?,
    ): CameraFitPlan {
        val allPoints = markers.map { it.point }.withDestinationFallback(fallbackDestination)
        if (markers.isEmpty() || distantMarkerIds.isEmpty()) {
            return CameraFitPlan(
                defaultPoints = allPoints,
                allPoints = allPoints,
                hasDistantEndpoints = false,
            )
        }
        val localMarkers = markers.filterNot { it.id in distantMarkerIds }
        if (localMarkers.isEmpty() || localMarkers.size == markers.size) {
            return CameraFitPlan(
                defaultPoints = allPoints,
                allPoints = allPoints,
                hasDistantEndpoints = false,
            )
        }
        return CameraFitPlan(
            defaultPoints = localMarkers.map { it.point }.withDestinationFallback(fallbackDestination),
            allPoints = allPoints,
            hasDistantEndpoints = true,
        )
    }

    fun mergeSavedAndProviderResults(
        savedPlaces: List<SavedPlace>,
        providerResults: List<PlaceLocation>,
        query: String,
        scopeCenter: MapPoint? = null,
    ): List<SearchCandidateOption> {
        val matchedSaved = savedPlaces
            .mapNotNull { saved ->
                val score = savedPlaceMatchScore(saved, query)
                if (score <= 0) return@mapNotNull null
                val pt = saved.location.point()
                val dist = if (scopeCenter != null && pt != null) haversineKm(scopeCenter, pt) else 0.0
                Triple(saved, score, dist)
            }
            .sortedWith(compareByDescending<Triple<SavedPlace, Int, Double>> { it.second }.thenBy { it.third })
            .map { SearchCandidateOption(location = it.first.location, savedPlace = it.first) }

        val merged = matchedSaved.toMutableList()
        for (candidate in providerResults) {
            val existingIdx = merged.indexOfFirst { isSamePlace(it.location, candidate) }
            if (existingIdx >= 0) {
                val existing = merged[existingIdx]
                if (existing.location.address.isNullOrBlank() && !candidate.address.isNullOrBlank()) {
                    merged[existingIdx] = existing.copy(
                        location = existing.location.copy(
                            address = candidate.address,
                            metadata = existing.location.metadata ?: candidate.metadata,
                        ),
                    )
                }
            } else {
                merged += SearchCandidateOption(location = candidate)
            }
        }
        return merged
    }

    private fun savedPlaceMatchScore(saved: SavedPlace, query: String): Int {
        val queryNorm = normalizeText(query)
        if (queryNorm.isEmpty()) return 1
        val queryTokens = tokenize(query)
        val nameNorm = normalizeText(saved.location.name)
        val addressNorm = normalizeText(saved.location.address)
        val combinedNorm = listOf(nameNorm, addressNorm).filter { it.isNotEmpty() }.joinToString(" ")
        val nameTokens = nameNorm.split(' ').filter { it.isNotEmpty() }
        val combinedTokens = combinedNorm.split(' ').filter { it.isNotEmpty() }

        return when {
            nameNorm == queryNorm -> 100
            nameNorm.startsWith(queryNorm) -> 90
            queryTokens.all { qt -> nameTokens.any { nt -> nt.startsWith(qt) } } -> 80
            queryTokens.all { qt -> nameNorm.contains(qt) } -> 70
            queryTokens.all { qt -> combinedTokens.any { ct -> ct.startsWith(qt) } } -> 55
            queryTokens.all { qt -> combinedNorm.contains(qt) } -> 45
            else -> 0
        }
    }

    private fun isSamePlace(a: PlaceLocation, b: PlaceLocation): Boolean {
        val aId = a.metadata?.sourceId?.trim()?.takeIf { it.isNotEmpty() }
        val bId = b.metadata?.sourceId?.trim()?.takeIf { it.isNotEmpty() }
        if (aId != null && bId != null && aId == bId &&
            (a.metadata.source.orEmpty()) == (b.metadata.source.orEmpty())
        ) {
            return true
        }
        val aName = normalizeText(a.name)
        val bName = normalizeText(b.name)
        if (aName.isEmpty() || aName != bName) return false
        val aPt = a.point()
        val bPt = b.point()
        return if (aPt != null && bPt != null) {
            haversineKm(aPt, bPt) <= DEDUPE_DISTANCE_KM
        } else {
            normalizeText(a.address) == normalizeText(b.address)
        }
    }

    private fun isLongDistanceTransport(stop: ItineraryStop): Boolean {
        if (stop.category != StopCategory.FLIGHT && stop.category != StopCategory.TRANSIT) return false
        val dep = stop.location.point() ?: return false
        val arr = stop.arrivalLocation.point() ?: return false
        val threshold = if (stop.category == StopCategory.FLIGHT) FLIGHT_LONG_DISTANCE_KM else LONG_DISTANCE_KM
        return haversineKm(dep, arr) > threshold
    }

    private fun isOutlierTransportEndpoint(
        endpoint: MapPoint,
        otherEndpoint: MapPoint,
        referenceCenter: MapPoint?,
        isDeparture: Boolean,
    ): Boolean {
        if (referenceCenter != null) {
            val endpointDist = haversineKm(endpoint, referenceCenter)
            val otherDist = haversineKm(otherEndpoint, referenceCenter)
            if (endpointDist > DISTANT_OUTLIER_KM && otherDist <= DISTANT_OUTLIER_KM) return true
            if (endpointDist > DISTANT_OUTLIER_KM && endpointDist > otherDist * 2.5) return true
            return false
        }
        return isDeparture
    }

    private fun collectTripWideNonTransportAnchors(
        days: List<ItineraryDay>,
        savedPlaces: List<SavedPlace>,
    ): List<Anchor> {
        val anchors = mutableListOf<Anchor>()
        var order = 0
        for (day in days) {
            for (stop in day.stops) {
                order += 1
                if (stop.category == StopCategory.FLIGHT || stop.category == StopCategory.TRANSIT) continue
                val pt = stop.location.point() ?: continue
                val weight = if (stop.category == StopCategory.LODGING) 3 else 2
                anchors += Anchor(pt, extractCityFromLocation(stop.location), weight, order)
            }
        }
        for (saved in savedPlaces) {
            order += 1
            val pt = saved.location.point() ?: continue
            anchors += Anchor(pt, extractCityFromLocation(saved.location), 1, order)
        }
        return anchors
    }

    private fun extractCityFromLocation(location: PlaceLocation?): String? {
        if (location == null) return null
        val address = location.address?.trim()
        if (address.isNullOrEmpty()) return null
        val parts = address.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 3) {
            for (i in parts.size - 2 downTo 1) {
                val segment = POSTAL_REGEX.replace(parts[i], "").trim()
                if (US_STATE_REGEX.matches(segment) && i > 1) continue
                if (segment.length >= 2 && segment.any(Char::isLetter)) return segment
            }
        }
        if (parts.size == 2) {
            if (HOUSE_NUMBER_REGEX.matches(parts[1])) return null
            val first = POSTAL_REGEX.replace(parts[0], "").trim()
            val second = POSTAL_REGEX.replace(parts[1], "").trim()
            if (parts[0].any { it.isDigit() } || STREET_HINT_REGEX.containsMatchIn(first)) {
                if (second.length >= 2) return second
            }
            if (first.length >= 2 && first.none { it.isDigit() }) return first
            if (second.length >= 2) return second
        }
        return null
    }

    private fun clusterAnchors(anchors: List<Anchor>): List<AnchorCluster> {
        val clusters = mutableListOf<AnchorCluster>()
        for (anchor in anchors) {
            var best: AnchorCluster? = null
            var bestDist = Double.MAX_VALUE
            for (cluster in clusters) {
                val dist = haversineKm(anchor.point, cluster.center)
                if (dist <= CLUSTER_RADIUS_KM && dist < bestDist) {
                    best = cluster
                    bestDist = dist
                }
            }
            if (best != null) {
                best.anchors += anchor
                val nextWeight = best.totalWeight + anchor.weight
                best.center = MapPoint(
                    latitude = (best.center.latitude * best.totalWeight + anchor.point.latitude * anchor.weight) / nextWeight,
                    longitude = (best.center.longitude * best.totalWeight + anchor.point.longitude * anchor.weight) / nextWeight,
                )
                best.totalWeight = nextWeight
                best.maxOrder = max(best.maxOrder, anchor.order)
            } else {
                clusters += AnchorCluster(
                    anchors = mutableListOf(anchor),
                    center = anchor.point,
                    totalWeight = anchor.weight,
                    maxOrder = anchor.order,
                )
            }
        }
        return clusters
    }

    private fun clusterToArea(
        cluster: AnchorCluster,
        kind: SearchScopeKind,
        destination: PlaceLocation?,
        destinationPoint: MapPoint?,
    ): SearchScopeArea {
        val label = if (destination != null &&
            destinationPoint != null &&
            haversineKm(cluster.center, destinationPoint) <= CLUSTER_RADIUS_KM
        ) {
            destination.name
        } else {
            cluster.anchors
                .sortedByDescending { it.weight }
                .firstNotNullOfOrNull { it.label }
                ?: if (kind == SearchScopeKind.DAY_CITY) "Day area" else "Trip area"
        }
        val center = MapPoint(round5(cluster.center.latitude), round5(cluster.center.longitude))
        return SearchScopeArea(
            id = "${kind.name.lowercase(Locale.ROOT)}:${normalizeText(label).ifEmpty { "${center.latitude},${center.longitude}" }}",
            label = label,
            center = center,
            bounds = boundsFromPoints(cluster.anchors.map { it.point }),
            kind = kind,
        )
    }

    private fun round4(v: Double): Double = round(v * 10_000.0) / 10_000.0
    private fun round5(v: Double): Double = round(v * 100_000.0) / 100_000.0

    private data class Anchor(
        val point: MapPoint,
        val label: String?,
        val weight: Int,
        val order: Int,
    )

    private class AnchorCluster(
        val anchors: MutableList<Anchor>,
        var center: MapPoint,
        var totalWeight: Int,
        var maxOrder: Int,
    )
}
