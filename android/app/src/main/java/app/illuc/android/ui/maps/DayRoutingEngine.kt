package app.illuc.android.ui.maps

import app.illuc.android.data.model.CalculatedRoute
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.RouteWaypoint
import app.illuc.android.data.model.SavedRoute
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.data.model.TravelLegPreference
import app.illuc.android.util.DayOrigin
import app.illuc.android.util.DayOriginAdapter
import app.illuc.android.util.DayOriginKind
import app.illuc.android.util.StayOriginSource
import app.illuc.android.util.TravelEndpoints
import app.illuc.android.util.TravelLegEstimateStatus
import app.illuc.android.util.TravelLegSummary
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class DayConnectionKey(
    val fromStopId: String,
    val toStopId: String,
) {
    fun toEndpointPair(): Pair<String, String> =
        normalizeEndpoint(fromStopId) to normalizeEndpoint(toStopId)

    companion object {
        fun normalizeEndpoint(raw: String): String = when {
            raw.contains(':') -> raw
            raw.startsWith("arrival/") -> TravelEndpoints.arrival(raw.removePrefix("arrival/"))
            raw.startsWith("stay/") -> TravelEndpoints.stay(raw.removePrefix("stay/"))
            else -> TravelEndpoints.stop(raw)
        }
    }
}

internal data class DayConnectionSpec(
    val key: DayConnectionKey,
    val fromPoint: MapPoint,
    val toPoint: MapPoint,
    val mode: RouteMode,
    val fromLabel: String,
    val toLabel: String,
)

internal data class DayConnectionDescriptor(
    val key: DayConnectionKey,
    val fromEndpoint: String,
    val toEndpoint: String,
    val mode: TravelLegMode,
    val manualDurationMinutes: Int? = null,
    val hasCoordinates: Boolean,
    val fromLabel: String,
    val toLabel: String,
)

internal data class RouteBatch(
    val mode: RouteMode,
    val points: List<MapPoint>,
    val connections: List<DayConnectionSpec>,
) {
    fun toRouteRequest(): RouteRequest = RouteRequest(
        mode = mode,
        waypoints = points.map { RouteWaypoint(latitude = it.latitude, longitude = it.longitude) },
        optimize = false,
    )
}

data class ResolvedConnectionLeg(
    val key: DayConnectionKey,
    val mode: RouteMode,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val geometry: List<List<Double>>,
    val attribution: List<String> = emptyList(),
)

internal data class DayRoutePlan(
    val connections: List<DayConnectionSpec>,
    val batches: List<RouteBatch>,
    val dayOrigin: DayOrigin? = null,
    val descriptors: List<DayConnectionDescriptor> = emptyList(),
    val manualTransitMinutesByKey: Map<DayConnectionKey, Int> = emptyMap(),
    val missingLocationKeys: Set<DayConnectionKey> = emptySet(),
    val skippedKeys: Set<DayConnectionKey> = emptySet(),
    val modeByKey: Map<DayConnectionKey, TravelLegMode> = emptyMap(),
)

data class DayRouteState(
    val dayDate: String,
    val legsByKey: Map<DayConnectionKey, ResolvedConnectionLeg> = emptyMap(),
    val loadingKeys: Set<DayConnectionKey> = emptySet(),
    val failedKeys: Set<DayConnectionKey> = emptySet(),
    val skippedKeys: Set<DayConnectionKey> = emptySet(),
    val modeOverrides: Map<DayConnectionKey, RouteMode> = emptyMap(),
    val manualTransitMinutesByKey: Map<DayConnectionKey, Int> = emptyMap(),
    val missingLocationKeys: Set<DayConnectionKey> = emptySet(),
    val modeByKey: Map<DayConnectionKey, TravelLegMode> = emptyMap(),
    val dayOrigin: DayOrigin? = null,
    val routingEnabled: Boolean = true,
    val legSummariesByEndpoint: Map<Pair<String, String>, TravelLegSummary> = emptyMap(),
    val orderedLegSummaries: List<TravelLegSummary> = emptyList(),
    val attribution: List<String> = emptyList(),
) {
    val overlayLines: List<List<List<Double>>>
        get() = legsByKey.entries.mapNotNull { (key, leg) ->
            if (key in skippedKeys || key in manualTransitMinutesByKey) return@mapNotNull null
            leg.geometry.takeIf { it.size >= 2 }
        }
}

internal data class LegCacheKey(
    val mode: RouteMode,
    val fromLatE5: Long,
    val fromLngE5: Long,
    val toLatE5: Long,
    val toLngE5: Long,
) {
    companion object {
        fun of(mode: RouteMode, from: MapPoint, to: MapPoint): LegCacheKey = LegCacheKey(
            mode = mode,
            fromLatE5 = (from.latitude * 100_000.0).roundToInt().toLong(),
            fromLngE5 = (from.longitude * 100_000.0).roundToInt().toLong(),
            toLatE5 = (to.latitude * 100_000.0).roundToInt().toLong(),
            toLngE5 = (to.longitude * 100_000.0).roundToInt().toLong(),
        )
    }
}

internal object DayRoutingEngine {
    const val MAX_BATCH_WAYPOINTS = 12

    /**
     * Builds routable connections and full leg descriptors (including stay origins, overnight
     * arrivals, manual public transport durations, skipped legs, and missing-pin legs) for a day.
     */
    fun buildDayRoutePlan(
        dayDate: String,
        dayStops: List<ItineraryStop>,
        arrivalsOnDay: List<ItineraryStop> = emptyList(),
        modeOverrides: Map<DayConnectionKey, RouteMode> = emptyMap(),
        skippedKeys: Set<DayConnectionKey> = emptySet(),
        allDays: List<ItineraryDay> = emptyList(),
        stays: List<StayOriginSource>? = null,
        preferences: List<TravelLegPreference> = emptyList(),
    ): DayRoutePlan {
        val connections = mutableListOf<DayConnectionSpec>()
        val descriptors = mutableListOf<DayConnectionDescriptor>()
        val manualTransit = linkedMapOf<DayConnectionKey, Int>()
        val missingLocations = linkedSetOf<DayConnectionKey>()
        val effectiveSkipped = linkedSetOf<DayConnectionKey>()
        val modeByKey = linkedMapOf<DayConnectionKey, TravelLegMode>()

        val prefByPair = preferences.associateBy { it.fromEndpoint to it.toEndpoint }

        fun resolvePreference(key: DayConnectionKey): Pair<TravelLegMode, Int?> {
            if (key in skippedKeys) return TravelLegMode.SKIP to null
            modeOverrides[key]?.let { return TravelLegMode.fromRouteMode(it) to null }
            val endpointPair = key.toEndpointPair()
            val pref = prefByPair[endpointPair]
            if (pref != null) {
                return pref.mode to if (pref.mode == TravelLegMode.TRANSIT) pref.manualDurationMinutes else null
            }
            return TravelLegMode.WALKING to null
        }

        val firstStop = dayStops.firstOrNull()
        val resolvedOrigin: DayOrigin? = if (firstStop != null) {
            if (allDays.isNotEmpty() || stays != null) {
                DayOriginAdapter.resolveDayOriginForDate(
                    dayDate = dayDate,
                    firstStop = firstStop,
                    allDays = allDays,
                    stays = stays ?: DayOriginAdapter.extractBaselineStayOrigins(allDays),
                )
            } else {
                arrivalsOnDay.singleOrNull()?.takeIf { stop ->
                    val end = stop.end
                    val start = firstStop.start
                    end?.date == dayDate && (start == null ||
                        (start.date == dayDate && (start.timeZone != end.timeZone || start.time >= end.time)))
                }?.let { arrival ->
                    DayOrigin(
                        kind = DayOriginKind.ARRIVAL,
                        endpointKey = TravelEndpoints.arrival(arrival.id),
                        sourceId = "arrival/${arrival.id}",
                        title = arrival.arrivalLocation?.name ?: arrival.title,
                        location = arrival.arrivalLocation,
                        readyMoment = arrival.end,
                        sourceStop = arrival,
                    )
                }
            }
        } else {
            null
        }

        fun registerEdge(
            key: DayConnectionKey,
            fromPoint: MapPoint?,
            toPoint: MapPoint?,
            fromLabel: String,
            toLabel: String,
        ) {
            if (fromPoint != null && toPoint != null && samePoint(fromPoint, toPoint)) return
            val (fromEndpoint, toEndpoint) = key.toEndpointPair()
            val (mode, manualMinutes) = resolvePreference(key)
            modeByKey[key] = mode
            val hasCoords = fromPoint != null && toPoint != null
            descriptors += DayConnectionDescriptor(
                key = key,
                fromEndpoint = fromEndpoint,
                toEndpoint = toEndpoint,
                mode = mode,
                manualDurationMinutes = manualMinutes,
                hasCoordinates = hasCoords,
                fromLabel = fromLabel,
                toLabel = toLabel,
            )
            when (mode) {
                TravelLegMode.SKIP -> {
                    effectiveSkipped += key
                }
                TravelLegMode.TRANSIT -> {
                    if (manualMinutes != null && manualMinutes > 0) {
                        manualTransit[key] = manualMinutes
                    }
                }
                TravelLegMode.WALKING, TravelLegMode.CYCLING, TravelLegMode.DRIVING -> {
                    if (fromPoint == null || toPoint == null) {
                        missingLocations += key
                    } else {
                        val routeMode = mode.toRouteModeOrNull() ?: RouteMode.WALKING
                        connections += DayConnectionSpec(
                            key = key,
                            fromPoint = fromPoint,
                            toPoint = toPoint,
                            mode = routeMode,
                            fromLabel = fromLabel,
                            toLabel = toLabel,
                        )
                    }
                }
            }
        }

        if (resolvedOrigin != null && firstStop != null) {
            val originKey = DayConnectionKey(resolvedOrigin.sourceId, firstStop.id)
            registerEdge(
                key = originKey,
                fromPoint = resolvedOrigin.location.point(),
                toPoint = stopEntrancePoint(firstStop),
                fromLabel = resolvedOrigin.title,
                toLabel = firstStop.location?.name ?: firstStop.title,
            )
        }

        for (index in 0 until dayStops.lastIndex) {
            val current = dayStops[index]
            val next = dayStops[index + 1]
            if (current.dayDate != dayDate || next.dayDate != dayDate) continue
            if (next.start != null && next.start.date != dayDate) continue
            val isTravelLeg = current.category == StopCategory.FLIGHT || current.category == StopCategory.TRANSIT
            if (isTravelLeg && current.end?.date != null && current.end.date > dayDate) continue

            val exit = stopExitPoint(current, dayDate)
            val entrance = stopEntrancePoint(next)
            val key = DayConnectionKey(current.id, next.id)
            registerEdge(
                key = key,
                fromPoint = exit,
                toPoint = entrance,
                fromLabel = current.arrivalLocation?.name ?: current.location?.name ?: current.title,
                toLabel = next.location?.name ?: next.title,
            )
        }

        return DayRoutePlan(
            connections = connections,
            batches = batchConnections(connections),
            dayOrigin = resolvedOrigin,
            descriptors = descriptors,
            manualTransitMinutesByKey = manualTransit,
            missingLocationKeys = missingLocations,
            skippedKeys = effectiveSkipped,
            modeByKey = modeByKey,
        )
    }

    fun buildLegSummaries(
        plan: DayRoutePlan,
        resolvedLegs: Map<DayConnectionKey, ResolvedConnectionLeg>,
        loadingKeys: Set<DayConnectionKey>,
        failedKeys: Set<DayConnectionKey>,
        routingEnabled: Boolean,
    ): Pair<Map<Pair<String, String>, TravelLegSummary>, List<TravelLegSummary>> {
        val byEndpoint = linkedMapOf<Pair<String, String>, TravelLegSummary>()
        val ordered = mutableListOf<TravelLegSummary>()

        for (desc in plan.descriptors) {
            val resolved = resolvedLegs[desc.key]
            val summary = when {
                desc.mode == TravelLegMode.SKIP -> TravelLegSummary(
                    fromEndpoint = desc.fromEndpoint,
                    toEndpoint = desc.toEndpoint,
                    toStopId = desc.key.toStopId,
                    mode = TravelLegMode.SKIP,
                    status = TravelLegEstimateStatus.SKIPPED,
                )
                desc.mode == TravelLegMode.TRANSIT -> if (desc.manualDurationMinutes != null && desc.manualDurationMinutes > 0) {
                    TravelLegSummary(
                        fromEndpoint = desc.fromEndpoint,
                        toEndpoint = desc.toEndpoint,
                        toStopId = desc.key.toStopId,
                        mode = TravelLegMode.TRANSIT,
                        manualDurationMinutes = desc.manualDurationMinutes,
                        durationSeconds = desc.manualDurationMinutes * 60.0,
                        distanceMeters = null,
                        status = TravelLegEstimateStatus.MANUAL,
                    )
                } else {
                    TravelLegSummary(
                        fromEndpoint = desc.fromEndpoint,
                        toEndpoint = desc.toEndpoint,
                        toStopId = desc.key.toStopId,
                        mode = TravelLegMode.TRANSIT,
                        status = TravelLegEstimateStatus.DISABLED,
                    )
                }
                !desc.hasCoordinates -> TravelLegSummary(
                    fromEndpoint = desc.fromEndpoint,
                    toEndpoint = desc.toEndpoint,
                    toStopId = desc.key.toStopId,
                    mode = desc.mode,
                    status = TravelLegEstimateStatus.MISSING_LOCATION,
                )
                resolved != null -> TravelLegSummary(
                    fromEndpoint = desc.fromEndpoint,
                    toEndpoint = desc.toEndpoint,
                    toStopId = desc.key.toStopId,
                    mode = desc.mode,
                    durationSeconds = resolved.durationSeconds,
                    distanceMeters = resolved.distanceMeters,
                    status = TravelLegEstimateStatus.ESTIMATED,
                )
                desc.key in loadingKeys -> TravelLegSummary(
                    fromEndpoint = desc.fromEndpoint,
                    toEndpoint = desc.toEndpoint,
                    toStopId = desc.key.toStopId,
                    mode = desc.mode,
                    status = TravelLegEstimateStatus.LOADING,
                )
                desc.key in failedKeys -> TravelLegSummary(
                    fromEndpoint = desc.fromEndpoint,
                    toEndpoint = desc.toEndpoint,
                    toStopId = desc.key.toStopId,
                    mode = desc.mode,
                    status = TravelLegEstimateStatus.FAILED,
                )
                !routingEnabled -> TravelLegSummary(
                    fromEndpoint = desc.fromEndpoint,
                    toEndpoint = desc.toEndpoint,
                    toStopId = desc.key.toStopId,
                    mode = desc.mode,
                    status = TravelLegEstimateStatus.DISABLED,
                )
                else -> TravelLegSummary(
                    fromEndpoint = desc.fromEndpoint,
                    toEndpoint = desc.toEndpoint,
                    toStopId = desc.key.toStopId,
                    mode = desc.mode,
                    status = TravelLegEstimateStatus.DISABLED,
                )
            }
            byEndpoint[desc.fromEndpoint to desc.toEndpoint] = summary
            ordered += summary
        }

        return byEndpoint to ordered
    }

    internal fun stopEntrancePoint(stop: ItineraryStop): MapPoint? = stop.location.point()

    internal fun stopExitPoint(stop: ItineraryStop, dayDate: String): MapPoint? {
        val isTravelLeg = stop.category == StopCategory.FLIGHT || stop.category == StopCategory.TRANSIT
        if (isTravelLeg) {
            val endDate = stop.end?.date
            // Overnight travel leaves this day and arrives on a later day; break routing here.
            if (endDate != null && endDate > dayDate) return null
            // Resume from arrival location after a same-day train/flight; never walk from departure station.
            return stop.arrivalLocation.point()
        }
        return stop.arrivalLocation.point() ?: stop.location.point()
    }

    fun batchConnections(connections: List<DayConnectionSpec>): List<RouteBatch> {
        if (connections.isEmpty()) return emptyList()
        val batches = mutableListOf<RouteBatch>()
        var currentMode = connections.first().mode
        var currentPoints = mutableListOf(connections.first().fromPoint, connections.first().toPoint)
        var currentConnections = mutableListOf(connections.first())

        for (i in 1 until connections.size) {
            val next = connections[i]
            val canExtend = next.mode == currentMode &&
                currentConnections.last().key.toStopId == next.key.fromStopId &&
                samePoint(currentPoints.last(), next.fromPoint) &&
                currentPoints.size < MAX_BATCH_WAYPOINTS
            if (canExtend) {
                currentPoints.add(next.toPoint)
                currentConnections.add(next)
            } else {
                batches += RouteBatch(currentMode, currentPoints.toList(), currentConnections.toList())
                currentMode = next.mode
                currentPoints = mutableListOf(next.fromPoint, next.toPoint)
                currentConnections = mutableListOf(next)
            }
        }
        batches += RouteBatch(currentMode, currentPoints.toList(), currentConnections.toList())
        return batches
    }

    fun extractResolvedLegs(
        batch: RouteBatch,
        calculated: CalculatedRoute,
    ): List<ResolvedConnectionLeg> {
        val results = mutableListOf<ResolvedConnectionLeg>()
        val coordsByLegIndex = calculated.geometry.coordinates
        batch.connections.forEachIndexed { idx, spec ->
            val legIndex = calculated.legs.indexOfFirst { it.fromIndex == idx && it.toIndex == idx + 1 }
            val leg = calculated.legs.getOrNull(legIndex) ?: return@forEachIndexed
            val line = coordsByLegIndex.getOrNull(legIndex)?.takeIf { it.size >= 2 } ?: return@forEachIndexed
            results += ResolvedConnectionLeg(
                key = spec.key,
                mode = spec.mode,
                distanceMeters = leg.distanceMeters,
                durationSeconds = leg.durationSeconds,
                geometry = line,
                attribution = calculated.attribution,
            )
        }
        return results
    }

    /**
     * Extracts cached legs from persisted offline saved routes when coordinates and mode match.
     */
    fun extractSavedRouteLegCache(savedRoutes: List<SavedRoute>): Map<LegCacheKey, ResolvedConnectionLeg> {
        val cache = linkedMapOf<LegCacheKey, ResolvedConnectionLeg>()
        for (saved in savedRoutes) {
            val waypoints = saved.waypoints
            val route = saved.route
            route.legs.forEachIndexed { idx, leg ->
                val from = waypoints.getOrNull(leg.fromIndex) ?: return@forEachIndexed
                val to = waypoints.getOrNull(leg.toIndex) ?: return@forEachIndexed
                val fromPoint = MapPoint(from.latitude, from.longitude)
                val toPoint = MapPoint(to.latitude, to.longitude)
                val cacheKey = LegCacheKey.of(saved.mode, fromPoint, toPoint)
                val line = route.geometry.coordinates.getOrNull(idx).orEmpty()
                if (line.size >= 2) {
                    cache.putIfAbsent(
                        cacheKey,
                        ResolvedConnectionLeg(
                            key = DayConnectionKey(from.stopId.orEmpty(), to.stopId.orEmpty()),
                            mode = saved.mode,
                            distanceMeters = leg.distanceMeters,
                            durationSeconds = leg.durationSeconds,
                            geometry = line,
                            attribution = route.attribution,
                        ),
                    )
                }
            }
        }
        return cache
    }

    fun formatInlineEstimate(leg: ResolvedConnectionLeg, locale: Locale = Locale.US): String {
        val minutes = (leg.durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
        val durationText = when {
            minutes < 60 -> "$minutes min"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
        val verb = when (leg.mode) {
            RouteMode.WALKING -> "walk"
            RouteMode.CYCLING -> "bike"
            RouteMode.DRIVING -> "drive"
        }
        val distanceText = if (leg.distanceMeters < 1000.0) {
            val rounded = ((leg.distanceMeters / 10.0).roundToInt() * 10).coerceAtLeast(10)
            "$rounded m"
        } else {
            String.format(locale, "%.1f km", leg.distanceMeters / 1000.0)
        }
        return "$durationText $verb · $distanceText"
    }

    private fun samePoint(a: MapPoint, b: MapPoint): Boolean =
        abs(a.latitude - b.latitude) < 1e-5 && abs(a.longitude - b.longitude) < 1e-5
}
