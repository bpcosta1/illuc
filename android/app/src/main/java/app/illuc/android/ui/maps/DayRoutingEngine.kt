package app.illuc.android.ui.maps

import app.illuc.android.data.model.CalculatedRoute
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.RouteWaypoint
import app.illuc.android.data.model.SavedRoute
import app.illuc.android.data.model.StopCategory
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class DayConnectionKey(
    val fromStopId: String,
    val toStopId: String,
)

internal data class DayConnectionSpec(
    val key: DayConnectionKey,
    val fromPoint: MapPoint,
    val toPoint: MapPoint,
    val mode: RouteMode,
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
)

data class DayRouteState(
    val dayDate: String,
    val legsByKey: Map<DayConnectionKey, ResolvedConnectionLeg> = emptyMap(),
    val loadingKeys: Set<DayConnectionKey> = emptySet(),
    val failedKeys: Set<DayConnectionKey> = emptySet(),
    val skippedKeys: Set<DayConnectionKey> = emptySet(),
    val modeOverrides: Map<DayConnectionKey, RouteMode> = emptyMap(),
    val attribution: List<String> = emptyList(),
) {
    val overlayLines: List<List<List<Double>>>
        get() = legsByKey.values.mapNotNull { leg ->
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
     * Builds routable connections for a single day respecting:
     * - exit -> entrance endpoints (walk to departure station, resume from arrival station; never walk transit leg)
     * - breaks at missing coordinates, overnight gaps, and day boundaries
     * - resumes from cross-day arrival stops whose arrival lands on [dayDate]
     * - per-connection mode overrides (default walking) and explicit skips
     * - contiguous same-mode batching within the 12-waypoint limit, overlapping boundary points
     */
    fun buildDayRoutePlan(
        dayDate: String,
        dayStops: List<ItineraryStop>,
        arrivalsOnDay: List<ItineraryStop> = emptyList(),
        modeOverrides: Map<DayConnectionKey, RouteMode> = emptyMap(),
        skippedKeys: Set<DayConnectionKey> = emptySet(),
    ): DayRoutePlan {
        val connections = mutableListOf<DayConnectionSpec>()

        // Only a single, unambiguous overnight arrival can start the next walk.
        val firstStop = dayStops.firstOrNull()
        if (firstStop != null && arrivalsOnDay.isNotEmpty()) {
            val arrival = arrivalsOnDay.singleOrNull()?.takeIf { stop ->
                val end = stop.end
                val start = firstStop.start
                end?.date == dayDate && (start == null ||
                    (start.date == dayDate && (start.timeZone != end.timeZone || start.time >= end.time)))
            }
            val arrivalExit = arrival?.arrivalLocation.point()
            val firstEntrance = stopEntrancePoint(firstStop)
            if (arrival != null && arrivalExit != null && firstEntrance != null && !samePoint(arrivalExit, firstEntrance)) {
                val key = DayConnectionKey("arrival/${arrival.id}", firstStop.id)
                if (key !in skippedKeys) {
                    connections += DayConnectionSpec(
                        key = key,
                        fromPoint = arrivalExit,
                        toPoint = firstEntrance,
                        mode = modeOverrides[key] ?: RouteMode.WALKING,
                        fromLabel = arrival.arrivalLocation?.name ?: arrival.title,
                        toLabel = firstStop.location?.name ?: firstStop.title,
                    )
                }
            }
        }

        for (index in 0 until dayStops.lastIndex) {
            val current = dayStops[index]
            val next = dayStops[index + 1]
            if (current.dayDate != dayDate || next.dayDate != dayDate) continue
            if (next.start != null && next.start.date != dayDate) continue

            val exit = stopExitPoint(current, dayDate)
            val entrance = stopEntrancePoint(next)
            if (exit == null || entrance == null) continue
            if (samePoint(exit, entrance)) continue

            val key = DayConnectionKey(current.id, next.id)
            if (key in skippedKeys) continue

            connections += DayConnectionSpec(
                key = key,
                fromPoint = exit,
                toPoint = entrance,
                mode = modeOverrides[key] ?: RouteMode.WALKING,
                fromLabel = current.arrivalLocation?.name ?: current.location?.name ?: current.title,
                toLabel = next.location?.name ?: next.title,
            )
        }

        return DayRoutePlan(
            connections = connections,
            batches = batchConnections(connections),
        )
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
