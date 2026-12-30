package app.illuc.backend.weather

import app.illuc.backend.itinerary.DayOriginMode
import app.illuc.backend.itinerary.ItineraryDay
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.TransportMode
import app.illuc.backend.itinerary.TripStay
import app.illuc.backend.itinerary.TripTransport
import app.illuc.backend.itinerary.TripTransportSegment
import app.illuc.backend.maps.Coordinates
import app.illuc.backend.trips.TripSnapshot
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

internal data class ResolvedDayLocation(
    val date: LocalDate,
    val latitude: Double,
    val longitude: Double,
    val locationLabel: String,
)

internal data class WeatherLocationCluster(
    val center: WeatherCoordinates,
    val days: List<ResolvedDayLocation>,
)

internal object TripWeatherLocationResolver {
    private const val EARTH_RADIUS_KM = 6_371.0
    private const val CITY_CLUSTER_RADIUS_KM = 120.0
    private const val LONG_DISTANCE_KM = 120.0
    private const val FLIGHT_LONG_DISTANCE_KM = 60.0
    private const val DISTANT_OUTLIER_KM = 250.0
    private const val WEATHER_CLUSTER_RADIUS_KM = 20.0
    private const val MAX_TRIP_RANGE_DAYS = 180L
    private const val MAX_WEATHER_CLUSTERS = 8
    private const val MAX_LABEL_LENGTH = 160

    private val STREET_HINT_REGEX = Regex(
        """\b(st|street|ave|avenue|rd|road|blvd|boulevard|dr|drive|ln|lane|pl|place|sq|square|rua|av|avenida|rynek|ul|ulica|platz|str|strasse|via|calle|rue)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val POSTAL_CODE_REGEX = Regex("""\b\d{4,6}(-\d{4})?\b""")
    private val US_STATE_REGEX = Regex("""^[A-Z]{2}$""")
    private val HOUSE_NUMBER_REGEX = Regex("""^\d+[a-z]?(?:[-/]\d+[a-z]?)?$""", RegexOption.IGNORE_CASE)
    private val HAS_LETTER_REGEX = Regex("""\p{L}""")
    private val HAS_DIGIT_REGEX = Regex("""\d""")

    private data class Anchor(
        val point: Coordinates,
        val label: String?,
        val weight: Int,
        val order: Int,
    )

    private data class AnchorCluster(
        val anchors: MutableList<Anchor>,
        var center: Coordinates,
        var totalWeight: Int,
        var maxOrder: Int,
    )

    private class MutableWeatherCluster(
        var centerLat: Double,
        var centerLon: Double,
        val days: MutableList<ResolvedDayLocation>,
    ) {
        val center: Coordinates
            get() = Coordinates(centerLat, centerLon)

        fun add(day: ResolvedDayLocation) {
            val count = days.size
            centerLat = (centerLat * count + day.latitude) / (count + 1)
            centerLon = (centerLon * count + day.longitude) / (count + 1)
            days.add(day)
        }
    }

    fun collectTripDates(snapshot: TripSnapshot): List<LocalDate> {
        val dates = sortedSetOf<LocalDate>()

        val startDate = snapshot.trip.startDate?.let(::parseIsoDate)
        val endDate = snapshot.trip.endDate?.let(::parseIsoDate)
        if (startDate != null && endDate != null && !endDate.isBefore(startDate)) {
            val span = ChronoUnit.DAYS.between(startDate, endDate)
            val daysCount = (span + 1).coerceAtMost(MAX_TRIP_RANGE_DAYS)
            for (offset in 0L until daysCount) {
                dates.add(startDate.plusDays(offset))
            }
        } else {
            if (startDate != null) dates.add(startDate)
            if (endDate != null) dates.add(endDate)
        }

        for (day in snapshot.days) {
            val dayDate = parseIsoDate(day.date) ?: continue
            dates.add(dayDate)
            for (stop in day.stops) {
                val endStopDate = stop.end?.date?.let(::parseIsoDate)
                if (endStopDate != null && endStopDate.isAfter(dayDate)) {
                    dates.add(endStopDate)
                }
            }
        }

        for (stay in snapshot.stays) {
            val checkIn = stay.checkInDate?.let(::parseIsoDate)
            val checkOut = stay.checkOutDate?.let(::parseIsoDate)
            if (checkIn != null) dates.add(checkIn)
            if (checkOut != null) dates.add(checkOut)
            if (checkIn != null && checkOut != null && checkOut.isAfter(checkIn)) {
                val span = ChronoUnit.DAYS.between(checkIn, checkOut)
                if (span in 1L until MAX_TRIP_RANGE_DAYS) {
                    for (offset in 1L until span) {
                        dates.add(checkIn.plusDays(offset))
                    }
                }
            }
        }

        for (transport in snapshot.transports) {
            if (!transport.showOnItinerary) continue
            for (segment in transport.segments) {
                segment.departureDate?.let(::parseIsoDate)?.let(dates::add)
                segment.arrivalDate?.let(::parseIsoDate)?.let(dates::add)
            }
        }

        return dates.toList()
    }

    fun resolveDayLocations(
        snapshot: TripSnapshot,
        minDate: LocalDate? = null,
        maxDate: LocalDate? = null,
    ): List<ResolvedDayLocation> {
        val candidateDates = collectTripDates(snapshot).filter { date ->
            (minDate == null || !date.isBefore(minDate)) &&
                (maxDate == null || !date.isAfter(maxDate))
        }
        if (candidateDates.isEmpty()) return emptyList()

        val destination = snapshot.trip.destination
        val destinationCoords = coordinatesOf(destination)
        val tripClusters = clusterAnchors(collectTripWideNonTransportAnchors(snapshot))
            .sortedByDescending { it.totalWeight }
        val primaryTripReference = destinationCoords ?: tripClusters.firstOrNull()?.center

        val daysByDate = snapshot.days.associateBy { it.date }
        val staysById = snapshot.stays.associateBy { it.id }

        return candidateDates.mapNotNull { date ->
            resolveDayLocation(
                date = date,
                snapshot = snapshot,
                dayRecord = daysByDate[date.toString()],
                staysById = staysById,
                destination = destination,
                destinationCoords = destinationCoords,
                primaryTripReference = primaryTripReference,
                tripClusters = tripClusters,
            )
        }
    }

    fun resolveClusters(
        snapshot: TripSnapshot,
        minDate: LocalDate? = null,
        maxDate: LocalDate? = null,
    ): List<WeatherLocationCluster> {
        val resolvedDays = resolveDayLocations(snapshot, minDate, maxDate)
        if (resolvedDays.isEmpty()) return emptyList()

        val clusters = mutableListOf<MutableWeatherCluster>()
        for (day in resolvedDays) {
            val point = Coordinates(day.latitude, day.longitude)
            var best: MutableWeatherCluster? = null
            var bestDist = Double.POSITIVE_INFINITY
            for (cluster in clusters) {
                val dist = haversineKm(point, cluster.center)
                if (dist <= WEATHER_CLUSTER_RADIUS_KM && dist < bestDist) {
                    best = cluster
                    bestDist = dist
                }
            }
            if (best != null) {
                best.add(day)
            } else if (clusters.size < MAX_WEATHER_CLUSTERS) {
                clusters.add(
                    MutableWeatherCluster(
                        centerLat = day.latitude,
                        centerLon = day.longitude,
                        days = mutableListOf(day),
                    ),
                )
            }
        }

        return clusters.map { cluster ->
            WeatherLocationCluster(
                center = WeatherCoordinates(
                    latitude = roundToFiveDecimals(cluster.centerLat),
                    longitude = roundToFiveDecimals(cluster.centerLon),
                ),
                days = cluster.days.toList(),
            )
        }
    }

    private fun resolveDayLocation(
        date: LocalDate,
        snapshot: TripSnapshot,
        dayRecord: ItineraryDay?,
        staysById: Map<String, TripStay>,
        destination: Location?,
        destinationCoords: Coordinates?,
        primaryTripReference: Coordinates?,
        tripClusters: List<AnchorCluster>,
    ): ResolvedDayLocation? {
        // Priority 1: Weighted centroid of pinned non-transport visits on that day.
        val visitAnchors = collectDayVisitAnchors(dayRecord)
        if (visitAnchors.isNotEmpty()) {
            val chosen = clusterAnchors(visitAnchors)
                .sortedWith(
                    compareByDescending<AnchorCluster> { it.totalWeight }
                        .thenByDescending { it.maxOrder },
                )
                .first()
            return toResolvedDay(date, chosen.center, labelForCluster(chosen, destination, destinationCoords))
        }

        // Priority 2: Explicit day.origin (custom coords or referenced stay coords).
        val origin = dayRecord?.origin
        if (origin != null) {
            val originLocation = when (origin.mode) {
                DayOriginMode.CUSTOM -> origin.location
                DayOriginMode.STAY -> origin.stayId?.let { staysById[it]?.location }
                DayOriginMode.NONE -> null
            }
            val originCoords = coordinatesOf(originLocation)
            if (originLocation != null && originCoords != null) {
                return toResolvedDay(
                    date,
                    originCoords,
                    labelForLocation(originCoords, originLocation, destination, destinationCoords),
                )
            }
        }

        // Priority 3: Active stay covering that day (checkInDate == date or checkInDate < date <= checkOutDate).
        val activeStay = selectActiveStay(snapshot.stays, date.toString())
        val stayLocation = activeStay?.location
        val stayCoords = coordinatesOf(stayLocation)
        if (stayLocation != null && stayCoords != null) {
            return toResolvedDay(
                date,
                stayCoords,
                labelForLocation(stayCoords, stayLocation, destination, destinationCoords),
            )
        }

        // Priority 4: Local transport arrival on that day (or return departure from primary cluster).
        val transportAnchors = collectDayTransportAnchors(
            snapshot = snapshot,
            dateStr = date.toString(),
            primaryTripReference = primaryTripReference,
            tripClusters = tripClusters,
        )
        if (transportAnchors.isNotEmpty()) {
            val chosen = clusterAnchors(transportAnchors)
                .sortedWith(
                    compareByDescending<AnchorCluster> { it.totalWeight }
                        .thenByDescending { it.maxOrder },
                )
                .first()
            return toResolvedDay(date, chosen.center, labelForCluster(chosen, destination, destinationCoords))
        }

        // Priority 5: Trip destination coordinates.
        if (destination != null && destinationCoords != null) {
            val label = sanitizeLabel(destination.name) ?: "Trip destination"
            return toResolvedDay(date, destinationCoords, label)
        }

        return null
    }

    private fun collectDayVisitAnchors(dayRecord: ItineraryDay?): List<Anchor> {
        if (dayRecord == null) return emptyList()
        val anchors = mutableListOf<Anchor>()
        dayRecord.stops.sortedBy { it.position }.forEachIndexed { index, stop ->
            if (stop.category == StopCategory.FLIGHT || stop.category == StopCategory.TRANSIT) return@forEachIndexed
            val coords = coordinatesOf(stop.location) ?: return@forEachIndexed
            val location = requireNotNull(stop.location)
            anchors.add(
                Anchor(
                    point = coords,
                    label = extractCityFromLocation(location) ?: sanitizeLabel(location.name),
                    weight = if (stop.category == StopCategory.LODGING) 3 else 2,
                    order = index + 1,
                ),
            )
        }
        return anchors
    }

    private fun selectActiveStay(stays: List<TripStay>, dateStr: String): TripStay? = stays.asSequence()
        .filter { stay ->
            val coords = coordinatesOf(stay.location)
            if (coords == null) return@filter false
            val checkIn = stay.checkInDate
            val checkOut = stay.checkOutDate
            checkIn == dateStr || (checkIn != null && checkOut != null && checkIn < dateStr && dateStr <= checkOut)
        }
        .sortedWith(
            compareBy<TripStay> { it.tentative }
                .thenByDescending { it.checkInDate.orEmpty() }
                .thenBy { it.id },
        )
        .firstOrNull()

    private fun collectDayTransportAnchors(
        snapshot: TripSnapshot,
        dateStr: String,
        primaryTripReference: Coordinates?,
        tripClusters: List<AnchorCluster>,
    ): List<Anchor> {
        val anchors = mutableListOf<Anchor>()
        var order = 0

        for (transport in snapshot.transports) {
            if (!transport.showOnItinerary) continue
            for (segment in transport.segments.sortedBy { it.position }) {
                val depDate = segment.departureDate
                val arrDate = segment.arrivalDate
                val arrivesToday = arrDate == dateStr || (arrDate == null && depDate == dateStr)
                val departsToday = depDate == dateStr

                val depLoc = segment.departureLocation
                val arrLoc = segment.arrivalLocation
                val depPt = coordinatesOf(depLoc)
                val arrPt = coordinatesOf(arrLoc)
                val mode = segment.mode ?: transport.mode

                if (depPt != null && arrPt != null && isLongDistanceSegment(mode, depPt, arrPt)) {
                    val depOutlier = isOutlierEndpoint(depPt, arrPt, primaryTripReference, tripClusters, isDeparture = true)
                    val arrOutlier = isOutlierEndpoint(arrPt, depPt, primaryTripReference, tripClusters, isDeparture = false)
                    if (arrivesToday && !arrOutlier && arrLoc != null) {
                        order += 1
                        anchors.add(anchorForLocation(arrPt, arrLoc, weight = 2, order = order))
                    } else if (departsToday && !depOutlier && arrOutlier && depLoc != null) {
                        order += 1
                        anchors.add(anchorForLocation(depPt, depLoc, weight = 2, order = order))
                    }
                } else if (arrivesToday || departsToday) {
                    val chosenLoc = if (arrivesToday && arrLoc != null && arrPt != null) arrLoc else depLoc
                    val chosenPt = if (arrivesToday && arrPt != null) arrPt else depPt
                    if (chosenLoc != null && chosenPt != null) {
                        val isOutlier = primaryTripReference != null &&
                            tripClusters.none { haversineKm(chosenPt, it.center) <= CITY_CLUSTER_RADIUS_KM } &&
                            haversineKm(chosenPt, primaryTripReference) > DISTANT_OUTLIER_KM
                        if (!isOutlier) {
                            order += 1
                            anchors.add(anchorForLocation(chosenPt, chosenLoc, weight = 1, order = order))
                        }
                    }
                }
            }
        }

        // Legacy flight/transit stops.
        for (day in snapshot.days) {
            for (stop in day.stops.sortedBy { it.position }) {
                if (stop.category != StopCategory.FLIGHT && stop.category != StopCategory.TRANSIT) continue
                val depPt = coordinatesOf(stop.location)
                val arrPt = coordinatesOf(stop.arrivalLocation)
                val crossDayArrival = stop.dayDate != dateStr && stop.end?.date == dateStr
                val sameDay = stop.dayDate == dateStr
                val legacyMode = if (stop.category == StopCategory.FLIGHT) TransportMode.PLANE else TransportMode.TRAIN

                if (crossDayArrival && arrPt != null && stop.arrivalLocation != null) {
                    val arrOutlier = depPt != null &&
                        isLongDistanceSegment(legacyMode, depPt, arrPt) &&
                        isOutlierEndpoint(arrPt, depPt, primaryTripReference, tripClusters, isDeparture = false)
                    if (!arrOutlier) {
                        order += 1
                        anchors.add(anchorForLocation(arrPt, stop.arrivalLocation, weight = 2, order = order))
                    }
                } else if (sameDay) {
                    if (depPt != null && arrPt != null && isLongDistanceSegment(legacyMode, depPt, arrPt)) {
                        val depOutlier = isOutlierEndpoint(depPt, arrPt, primaryTripReference, tripClusters, isDeparture = true)
                        val arrOutlier = isOutlierEndpoint(arrPt, depPt, primaryTripReference, tripClusters, isDeparture = false)
                        if (!arrOutlier && (stop.end == null || stop.end.date == dateStr)) {
                            order += 1
                            anchors.add(anchorForLocation(arrPt, stop.arrivalLocation!!, weight = 2, order = order))
                        } else if (!depOutlier && arrOutlier) {
                            order += 1
                            anchors.add(anchorForLocation(depPt, stop.location!!, weight = 2, order = order))
                        }
                    } else {
                        val chosenLoc = if (arrPt != null) stop.arrivalLocation else stop.location
                        val chosenPt = arrPt ?: depPt
                        if (chosenLoc != null && chosenPt != null) {
                            val isOutlier = primaryTripReference != null &&
                                tripClusters.none { haversineKm(chosenPt, it.center) <= CITY_CLUSTER_RADIUS_KM } &&
                                haversineKm(chosenPt, primaryTripReference) > DISTANT_OUTLIER_KM
                            if (!isOutlier) {
                                order += 1
                                anchors.add(anchorForLocation(chosenPt, chosenLoc, weight = 1, order = order))
                            }
                        }
                    }
                }
            }
        }

        return anchors
    }

    private fun collectTripWideNonTransportAnchors(snapshot: TripSnapshot): List<Anchor> {
        val anchors = mutableListOf<Anchor>()
        var order = 0
        for (day in snapshot.days) {
            for (stop in day.stops.sortedBy { it.position }) {
                if (stop.category == StopCategory.FLIGHT || stop.category == StopCategory.TRANSIT) continue
                val pt = coordinatesOf(stop.location) ?: continue
                order += 1
                anchors.add(
                    anchorForLocation(
                        point = pt,
                        location = requireNotNull(stop.location),
                        weight = if (stop.category == StopCategory.LODGING) 3 else 2,
                        order = order,
                    ),
                )
            }
        }
        for (stay in snapshot.stays) {
            val pt = coordinatesOf(stay.location) ?: continue
            order += 1
            anchors.add(
                anchorForLocation(
                    point = pt,
                    location = requireNotNull(stay.location),
                    weight = if (stay.tentative) 2 else 3,
                    order = order,
                ),
            )
        }
        for (saved in snapshot.savedPlaces) {
            val pt = coordinatesOf(saved.location) ?: continue
            order += 1
            anchors.add(
                anchorForLocation(
                    point = pt,
                    location = saved.location,
                    weight = 1,
                    order = order,
                ),
            )
        }
        return anchors
    }

    private fun clusterAnchors(anchors: List<Anchor>): List<AnchorCluster> {
        val clusters = mutableListOf<AnchorCluster>()
        for (anchor in anchors) {
            var best: AnchorCluster? = null
            var bestDist = Double.POSITIVE_INFINITY
            for (cluster in clusters) {
                val dist = haversineKm(anchor.point, cluster.center)
                if (dist <= CITY_CLUSTER_RADIUS_KM && dist < bestDist) {
                    best = cluster
                    bestDist = dist
                }
            }
            if (best != null) {
                best.anchors.add(anchor)
                val nextWeight = best.totalWeight + anchor.weight
                best.center = Coordinates(
                    latitude = (best.center.latitude * best.totalWeight + anchor.point.latitude * anchor.weight) / nextWeight,
                    longitude = (best.center.longitude * best.totalWeight + anchor.point.longitude * anchor.weight) / nextWeight,
                )
                best.totalWeight = nextWeight
                best.maxOrder = max(best.maxOrder, anchor.order)
            } else {
                clusters.add(
                    AnchorCluster(
                        anchors = mutableListOf(anchor),
                        center = anchor.point,
                        totalWeight = anchor.weight,
                        maxOrder = anchor.order,
                    ),
                )
            }
        }
        return clusters
    }

    private fun labelForCluster(
        cluster: AnchorCluster,
        destination: Location?,
        destinationCoords: Coordinates?,
    ): String {
        if (destination != null && destinationCoords != null &&
            haversineKm(cluster.center, destinationCoords) <= CITY_CLUSTER_RADIUS_KM
        ) {
            sanitizeLabel(destination.name)?.let { return it }
        }
        val sortedAnchors = cluster.anchors.sortedWith(
            compareByDescending<Anchor> { it.weight }.thenByDescending { it.order },
        )
        for (anchor in sortedAnchors) {
            anchor.label?.let { return it }
        }
        return "Trip location"
    }

    private fun labelForLocation(
        point: Coordinates,
        location: Location,
        destination: Location?,
        destinationCoords: Coordinates?,
    ): String {
        if (destination != null && destinationCoords != null &&
            haversineKm(point, destinationCoords) <= CITY_CLUSTER_RADIUS_KM
        ) {
            sanitizeLabel(destination.name)?.let { return it }
        }
        return extractCityFromLocation(location)
            ?: sanitizeLabel(location.name)
            ?: "Trip location"
    }

    private fun anchorForLocation(point: Coordinates, location: Location, weight: Int, order: Int) = Anchor(
        point = point,
        label = extractCityFromLocation(location) ?: sanitizeLabel(location.name),
        weight = weight,
        order = order,
    )

    private fun toResolvedDay(date: LocalDate, coords: Coordinates, label: String): ResolvedDayLocation = ResolvedDayLocation(
        date = date,
        latitude = roundToFiveDecimals(coords.latitude),
        longitude = roundToFiveDecimals(coords.longitude),
        locationLabel = label,
    )

    private fun isLongDistanceSegment(mode: TransportMode, dep: Coordinates, arr: Coordinates): Boolean {
        val threshold = if (mode == TransportMode.PLANE) FLIGHT_LONG_DISTANCE_KM else LONG_DISTANCE_KM
        return haversineKm(dep, arr) > threshold
    }

    private fun isOutlierEndpoint(
        endpoint: Coordinates,
        otherEndpoint: Coordinates,
        primaryTripReference: Coordinates?,
        tripClusters: List<AnchorCluster>,
        isDeparture: Boolean,
    ): Boolean {
        if (tripClusters.any { haversineKm(endpoint, it.center) <= CITY_CLUSTER_RADIUS_KM }) {
            return false
        }
        if (primaryTripReference != null) {
            if (haversineKm(endpoint, primaryTripReference) <= CITY_CLUSTER_RADIUS_KM) {
                return false
            }
            val endpointDist = haversineKm(endpoint, primaryTripReference)
            val otherDist = haversineKm(otherEndpoint, primaryTripReference)
            if (endpointDist > DISTANT_OUTLIER_KM && otherDist <= DISTANT_OUTLIER_KM) {
                return true
            }
            if (endpointDist > DISTANT_OUTLIER_KM && endpointDist > otherDist * 2.5) {
                return true
            }
            return false
        }
        return isDeparture
    }

    internal fun extractCityFromLocation(location: Location?): String? {
        val address = location?.address?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = address.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 3) {
            for (i in parts.size - 2 downTo 1) {
                val segment = parts[i].replace(POSTAL_CODE_REGEX, "").trim()
                if (US_STATE_REGEX.matches(segment) && i > 1) continue
                if (segment.length >= 2 && HAS_LETTER_REGEX.containsMatchIn(segment)) {
                    return sanitizeLabel(segment)
                }
            }
        }
        if (parts.size == 2) {
            val first = parts[0].replace(POSTAL_CODE_REGEX, "").trim()
            val second = parts[1].replace(POSTAL_CODE_REGEX, "").trim()
            if (HOUSE_NUMBER_REGEX.matches(parts[1])) return null
            if (HAS_DIGIT_REGEX.containsMatchIn(parts[0]) || STREET_HINT_REGEX.containsMatchIn(first)) {
                if (second.length >= 2) return sanitizeLabel(second)
            }
            if (first.length >= 2 && !HAS_DIGIT_REGEX.containsMatchIn(first)) {
                return sanitizeLabel(first)
            }
            if (second.length >= 2) return sanitizeLabel(second)
        }
        return null
    }

    internal fun haversineKm(a: Coordinates, b: Coordinates): Double {
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val h = sin(dLat / 2.0).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2.0).pow(2)
        return 2.0 * EARTH_RADIUS_KM * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
    }

    private fun coordinatesOf(location: Location?): Coordinates? {
        val lat = location?.latitude ?: return null
        val lon = location.longitude ?: return null
        if (!lat.isFinite() || !lon.isFinite()) return null
        val coords = Coordinates(lat, lon)
        return coords.takeIf { it.isValid() }
    }

    private fun parseIsoDate(raw: String?): LocalDate? = raw?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun sanitizeLabel(raw: String?): String? = raw?.filterNot(Char::isISOControl)?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_LABEL_LENGTH)

    private fun roundToFiveDecimals(value: Double): Double {
        val rounded = round(value * 100_000.0) / 100_000.0
        return if (rounded == 0.0) 0.0 else rounded
    }
}
