package app.illuc.backend.maps

import app.illuc.backend.http.FieldError
import app.illuc.backend.http.MapsException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.StaleRevisionException
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.Location
import app.illuc.backend.trips.TripService
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal class MapService(
    configuration: MapConfig,
    private val trips: TripService?,
    private val clock: Clock,
    private val http: MapProviderHttp = MapProviderHttp(clock),
    weatherEnabled: Boolean = false,
) : AutoCloseable {
    val config = configuration.publicConfig(weatherEnabled)
    val geocoder: GeocodingProvider? = configuration.geocoder?.let {
        when (it.kind) {
            ProviderKind.OSM_PHOTON -> OsmPhotonProvider(it, http)
            ProviderKind.GEOAPIFY, ProviderKind.LOCAL -> GeoapifyProvider(it, http)
            ProviderKind.OSM_OVERPASS, ProviderKind.WIKIMEDIA, ProviderKind.TRANSITOUS -> error("Unsupported geocoding provider: ${it.kind}")
        }
    }
    val places: PlacesProvider? = configuration.places?.let {
        when (it.kind) {
            ProviderKind.OSM_OVERPASS -> OsmOverpassProvider(it, http)
            ProviderKind.GEOAPIFY, ProviderKind.LOCAL -> GeoapifyProvider(it, http)
            ProviderKind.OSM_PHOTON, ProviderKind.WIKIMEDIA, ProviderKind.TRANSITOUS -> error("Unsupported places provider: ${it.kind}")
        }
    }
    private val enricher: WikimediaPlaceEnricher? = configuration.enrichment?.let {
        WikimediaPlaceEnricher(it, http, clock)
    }
    private val router: RoutingProvider? = configuration.router?.let { GeoapifyProvider(it, http) }
    private val transitProvider: TransitProvider? = configuration.transit?.let {
        MotisTransitProvider(it, http, clock)
    }
    private val sessions = LinkedHashMap<UUID, SessionBudget>(16, 0.75f, true)
    private data class SessionBudget(val bucket: MapTokenBucket, var lastUse: Long)
    private val explore = ExploreDiscovery(places, enricher, clock, ::checkBudget)

    @Synchronized
    fun checkBudget(sessionId: UUID) {
        val now = clock.millis()
        sessions.values.removeIf { now - it.lastUse >= 120_000 }
        val session = sessions.getOrPut(sessionId) { SessionBudget(MapTokenBucket(24, 250, clock), now) }
        if (sessions.size > 256) sessions.remove(sessions.keys.first())
        session.lastUse = now
        session.bucket.take()
    }

    suspend fun searchLocations(
        query: String,
        bias: Coordinates?,
        bounds: PlaceArea.Bounds?,
        limit: Int,
        autocomplete: Boolean,
        sessionId: UUID,
    ): List<Location> {
        val provider = geocoder ?: throw mapsUnavailable()
        checkBudget(sessionId)
        val upstreamLimit = maxOf(limit * 3, 18).coerceAtMost(25)

        if (bias == null && bounds == null) {
            val global = provider.search(
                query = query,
                bias = null,
                limit = upstreamLimit,
                autocomplete = autocomplete,
                bounds = null,
            )
            return PlaceSearchRanking.rankAndDeduplicate(global, query, bias = null, bounds = null, limit = limit)
        }

        val effectiveCenter = bias ?: PlaceSearchRanking.boundsCenter(requireNotNull(bounds))
        val localBounds = bounds ?: PlaceSearchRanking.defaultLocalBounds(effectiveCenter)

        if (PlaceSearchRanking.isLikelyAirportCodeQuery(query)) {
            val global = provider.search(
                query = query,
                bias = effectiveCenter,
                limit = upstreamLimit,
                autocomplete = autocomplete,
                bounds = null,
            )
            val local = try {
                provider.search(
                    query = query,
                    bias = effectiveCenter,
                    limit = upstreamLimit,
                    autocomplete = autocomplete,
                    bounds = localBounds,
                )
            } catch (_: MapsException) {
                emptyList()
            }
            return PlaceSearchRanking.rankAndDeduplicate(
                candidates = local + global,
                query = query,
                bias = effectiveCenter,
                bounds = localBounds,
                limit = limit,
            )
        }

        val local = provider.search(
            query = query,
            bias = effectiveCenter,
            limit = upstreamLimit,
            autocomplete = autocomplete,
            bounds = localBounds,
        )
        val strongLocal = PlaceSearchRanking.countStrongLocalMatches(local, query, effectiveCenter, localBounds)
        val needsFallback = strongLocal < limit ||
            PlaceSearchRanking.looksExplicitlyQualified(query) ||
            PlaceSearchRanking.hasPotentialAirportCodeToken(query)
        val fallback = if (needsFallback) {
            try {
                provider.search(
                    query = query,
                    bias = effectiveCenter,
                    limit = upstreamLimit,
                    autocomplete = autocomplete,
                    bounds = null,
                )
            } catch (_: MapsException) {
                emptyList()
            }
        } else {
            emptyList()
        }
        return PlaceSearchRanking.rankAndDeduplicate(
            candidates = local + fallback,
            query = query,
            bias = effectiveCenter,
            bounds = localBounds,
            limit = limit,
        )
    }

    suspend fun placeDetail(
        sourceId: String?,
        name: String?,
        point: Coordinates?,
        sessionId: UUID,
    ): Location {
        if (sourceId != null) {
            val provider = places ?: throw mapsUnavailable()
            checkBudget(sessionId)
            val detailed = provider.detailWithHints(sourceId)
            return enricher?.enrich(detailed.location, detailed.hints) ?: detailed.location
        }
        if (name == null || point == null) {
            invalidMapField("sourceId", "Provide a place sourceId, or provide name with latitude and longitude.")
        }
        if (places == null && enricher == null) throw mapsUnavailable()
        checkBudget(sessionId)
        val fallbackLocation = Location(
            name = name,
            latitude = point.latitude,
            longitude = point.longitude,
        )
        val (nearby, directEnriched) = coroutineScope {
            val nearbyDeferred = async {
                places?.let { provider ->
                    try {
                        provider.lookupNearby(name, point)
                    } catch (_: MapsException) {
                        null
                    }
                }
            }
            val directEnrichedDeferred = async {
                enricher?.enrich(fallbackLocation)
            }
            nearbyDeferred.await() to directEnrichedDeferred.await()
        }
        val baseLocation = nearby?.location ?: fallbackLocation
        val nearbyHints = nearby?.hints ?: PlaceEnrichmentHints()
        val hasExplicitHint = nearbyHints.wikidataId != null ||
            nearbyHints.wikipediaTag != null ||
            nearbyHints.wikimediaCommons != null
        val directInfo = directEnriched?.metadata?.enrichment
        val needsHintedEnrichment = enricher != null && hasExplicitHint && (
            directInfo?.imageUrl == null ||
                (nearbyHints.wikidataId != null && directInfo.wikidataId != nearbyHints.wikidataId)
            )
        val enriched = when {
            needsHintedEnrichment -> enricher.enrich(baseLocation, nearbyHints)
            directInfo != null -> mergeDirectEnrichment(baseLocation, directEnriched)
            else -> baseLocation
        }
        if (nearby == null && enriched.metadata?.enrichment == null) {
            throw NotFoundException("Place details were not found.")
        }
        return enriched
    }

    suspend fun discoverLandmarks(
        bounds: PlaceArea.Bounds,
        limit: Int,
        sessionId: UUID,
    ): List<Location> {
        val activeEnricher = enricher ?: throw mapsUnavailable()
        checkBudget(sessionId)
        return activeEnricher.discoverLandmarks(
            bounds = bounds,
            limit = limit,
            fetchCandidates = { targetBounds ->
                places?.let { provider ->
                    try {
                        provider.discoverLandmarkCandidates(targetBounds)
                    } catch (_: MapsException) {
                        emptyList()
                    }
                }.orEmpty()
            },
        )
    }

    suspend fun discoverExplorePlaces(center: Coordinates, sessionId: UUID): ExplorePlaceDiscovery = explore.discover(center, sessionId)

    private fun mergeDirectEnrichment(base: Location, enriched: Location): Location {
        val incoming = enriched.metadata?.enrichment ?: return base
        val existing = base.metadata?.enrichment
        val mergedInfo = if (existing == null) {
            incoming
        } else {
            PlaceEnrichment(
                summary = incoming.summary ?: existing.summary,
                imageUrl = incoming.imageUrl ?: existing.imageUrl,
                imageAttribution = incoming.imageAttribution ?: existing.imageAttribution,
                imageLicense = incoming.imageLicense ?: existing.imageLicense,
                imageSourceUrl = incoming.imageSourceUrl ?: existing.imageSourceUrl,
                wikipediaUrl = incoming.wikipediaUrl ?: existing.wikipediaUrl,
                wikidataId = incoming.wikidataId ?: existing.wikidataId,
                website = existing.website ?: incoming.website,
                phone = existing.phone ?: incoming.phone,
                openingHours = existing.openingHours ?: incoming.openingHours,
                cuisine = existing.cuisine ?: incoming.cuisine,
                fee = existing.fee ?: incoming.fee,
                wheelchair = existing.wheelchair ?: incoming.wheelchair,
            )
        }
        val currentMeta = base.metadata ?: LocationMetadata()
        val mergedAttribution = (currentMeta.attribution + enriched.metadata.attribution).distinct().take(8)
        return base.copy(
            metadata = currentMeta.copy(
                attribution = mergedAttribution,
                enrichment = mergedInfo,
            ),
        )
    }

    suspend fun calculate(request: RouteRequest, sessionId: UUID, userId: UUID): ResolvedRoute {
        if (request.waypoints.size !in 2..12) invalidMapField("waypoints", "Provide 2 to 12 waypoints.")
        if ((request.tripId == null) != (request.expectedRevision == null) ||
            request.expectedRevision?.let { it < 1 } == true
        ) {
            invalidMapField("expectedRevision", "Provide a trip ID and a positive revision together.")
        }

        val stopIds = request.waypoints.mapIndexed { index, waypoint ->
            val field = "waypoints[$index]"
            val id = waypoint.stopId?.let { parseMapUuid(it, "$field.stopId") }
            if (id == null) {
                requiredCoordinates(waypoint.latitude, waypoint.longitude, field)
            } else if (waypoint.latitude != null || waypoint.longitude != null || request.tripId == null) {
                invalidMapField(field, "A stop reference requires a trip ID and replaces manual coordinates.")
            }
            id
        }
        val ids = stopIds.filterNotNull()
        if (ids.size != ids.distinct().size) invalidMapField("waypoints", "Each itinerary stop may appear only once.")
        val tripId = request.tripId?.let { parseMapUuid(it, "tripId") }
        val context = tripId?.let { requireNotNull(trips).getRoutingContext(it, userId, includeStops = ids.isNotEmpty()) }
        val provider = router ?: throw mapsUnavailable()
        val tripRevision = context?.revision
        if (tripRevision != null && request.expectedRevision != tripRevision) {
            throw StaleRevisionException(requireNotNull(request.expectedRevision), tripRevision)
        }
        val stops = context?.stops?.associateBy { it.id }.orEmpty()
        val bookedStopIds = context?.bookedStopIds.orEmpty()
        val resolved = request.waypoints.mapIndexed { index, waypoint ->
            val stopId = stopIds[index] ?: return@mapIndexed waypoint
            val stop = stops[stopId.toString()] ?: throw NotFoundException("Route stop was not found in this trip.")
            val point = requiredCoordinates(stop.location?.latitude, stop.location?.longitude, "waypoints[$index]")
            waypoint.copy(
                stopId = stop.id,
                latitude = point.latitude,
                longitude = point.longitude,
                fixed = waypoint.fixed || stop.isRouteAnchor(bookedStopIds),
            )
        }
        val points = resolved.map { Coordinates(requireNotNull(it.latitude), requireNotNull(it.longitude)) }
        val order = points.indices.toList()
        checkBudget(sessionId)
        val route = provider.route(request.mode, points, order)
        val referencedStops = ids.map { stops.getValue(it.toString()) }
        val preview = if (request.optimize && canOptimize(referencedStops, stops.values, bookedStopIds)) {
            val alternative = nearestNeighborOrder(points, resolved)
            if (alternative == order) {
                null
            } else {
                try {
                    provider.route(request.mode, points, alternative).takeIf { it.durationSeconds < route.durationSeconds }
                } catch (_: MapsException) {
                    // A failed optional candidate must not discard the ordered route.
                    null
                }
            }
        } else {
            null
        }
        return ResolvedRoute(resolved, RouteResponse(route, preview, tripRevision))
    }

    suspend fun previewTransit(request: TransitRouteRequest, sessionId: UUID): TransitRouteResponse {
        val from = requiredCoordinates(request.from.latitude, request.from.longitude, "from")
        val to = requiredCoordinates(request.to.latitude, request.to.longitude, "to")
        val departureDate = request.departureDate?.let { raw ->
            runCatching { LocalDate.parse(raw.trim()) }.getOrNull()
                ?: invalidMapField("departureDate", "Provide a valid YYYY-MM-DD date.")
        }
        val departureTime = request.departureTime?.let { raw ->
            val trimmed = raw.trim()
            if (!TRANSIT_TIME_REGEX.matches(trimmed)) {
                invalidMapField("departureTime", "Provide a valid HH:mm time.")
            }
            runCatching { LocalTime.parse(trimmed) }.getOrNull()
                ?: invalidMapField("departureTime", "Provide a valid HH:mm time.")
        }
        val timeZone = request.timeZone?.let { raw ->
            val trimmed = raw.trim()
            if (trimmed !in AVAILABLE_ZONE_IDS) {
                invalidMapField("timeZone", "Provide a valid IANA time zone.")
            }
            ZoneId.of(trimmed)
        }

        val provider = transitProvider ?: throw mapsUnavailable()
        val straightMeters = haversineMeters(from, to)
        if (straightMeters < 50.0 || straightMeters > MAX_TRANSIT_STRAIGHT_METERS) {
            throw routeNotFound()
        }
        checkBudget(sessionId)
        val route = provider.preview(
            TransitRouteQuery(
                from = from,
                to = to,
                departureDate = departureDate,
                departureTime = departureTime,
                timeZone = timeZone,
            ),
        )
        return TransitRouteResponse(route)
    }

    override fun close() = http.close()
}

private const val MAX_TRANSIT_STRAIGHT_METERS = 1_500_000.0
private val TRANSIT_TIME_REGEX = Regex("^([01][0-9]|2[0-3]):[0-5][0-9]$")
private val AVAILABLE_ZONE_IDS = ZoneId.getAvailableZoneIds()

private fun haversineMeters(from: Coordinates, to: Coordinates): Double {
    val a = distanceScore(from, to).coerceIn(0.0, 1.0)
    return 2.0 * 6_371_000.0 * asin(sqrt(a))
}

private fun ItineraryStop.isRouteAnchor(bookedStopIds: Set<String> = emptySet()) = start != null || end != null || bookings.isNotEmpty() || id in bookedStopIds

private fun canOptimize(
    referenced: List<ItineraryStop>,
    allStops: Collection<ItineraryStop>,
    bookedStopIds: Set<String> = emptySet(),
): Boolean {
    if (referenced.isEmpty()) return true
    val first = referenced.first()
    val last = referenced.last()
    if (referenced.any { it.dayDate != first.dayDate } || referenced.zipWithNext().any { (a, b) -> a.position >= b.position }) {
        return false
    }
    val included = referenced.mapTo(hashSetOf()) { it.id }
    return allStops.none {
        it.dayDate == first.dayDate && it.position in first.position..last.position && it.isRouteAnchor(bookedStopIds) && it.id !in included
    }
}

internal data class ResolvedRoute(val waypoints: List<RouteWaypoint>, val response: RouteResponse)

internal fun nearestNeighborOrder(points: List<Coordinates>, waypoints: List<RouteWaypoint>): List<Int> {
    val anchors = points.indices.filter { it == 0 || it == points.lastIndex || waypoints[it].fixed }
    return buildList {
        add(0)
        anchors.zipWithNext().forEach { (start, end) ->
            val remaining = (start + 1 until end).toMutableList()
            while (remaining.isNotEmpty()) {
                val previous = points[last()]
                val closest = remaining.minBy { distanceScore(previous, points[it]) }
                add(closest)
                remaining.remove(closest)
            }
            add(end)
        }
    }
}

private fun distanceScore(from: Coordinates, to: Coordinates): Double {
    val fromLat = Math.toRadians(from.latitude)
    val toLat = Math.toRadians(to.latitude)
    val lonDelta = Math.toRadians(to.longitude - from.longitude)
    return sin((toLat - fromLat) / 2).pow(2) + cos(fromLat) * cos(toLat) * sin(lonDelta / 2).pow(2)
}

internal fun requiredCoordinates(latitude: Double?, longitude: Double?, field: String): Coordinates {
    if (latitude == null || longitude == null) invalidMapField(field, "Provide latitude and longitude.")
    return Coordinates(latitude, longitude).also {
        if (!it.isValid()) invalidMapField(field, "Latitude must be within ±90 and longitude within ±180.")
    }
}

internal fun parseMapUuid(value: String, field: String): UUID = runCatching { UUID.fromString(value) }.getOrNull()?.takeIf { it.toString().equals(value, ignoreCase = true) }
    ?: invalidMapField(field, "Must be a valid UUID.")

internal fun invalidMapField(field: String, reason: String): Nothing = throw ValidationException(listOf(FieldError(field, reason)))
