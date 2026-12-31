package app.illuc.backend.planner

import app.illuc.backend.http.MapsException
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.PlannerProgress
import app.illuc.backend.itinerary.TravelLegMode
import app.illuc.backend.itinerary.TravelLegPreference
import app.illuc.backend.maps.MapService
import app.illuc.backend.maps.RouteMode
import app.illuc.backend.maps.RouteRequest
import app.illuc.backend.maps.RouteWaypoint
import java.util.UUID
import kotlin.math.ceil

internal fun interface PlannerRouter {
    suspend fun minutes(mode: RouteMode, points: List<RouteWaypoint>): List<Int>
}

internal fun MapService.plannerRouter(sessionId: UUID, userId: UUID) = PlannerRouter { mode, points ->
    val route = calculate(RouteRequest(mode, points), sessionId, userId).response.route
    route.legs.map { ceil(it.durationSeconds / 60).toInt() }
}

internal fun List<PlannerRow>.active() = filterNot { it.progress == PlannerProgress.SKIPPED }

internal class PlannerTravel(
    private val stops: Map<String, ItineraryStop>,
    preferences: List<TravelLegPreference>,
    private val router: PlannerRouter?,
) {
    private val prefs = preferences.associateBy { it.fromEndpoint to it.toEndpoint }
    private val estimates = mutableMapOf<Pair<String, String>, Int>()
    private var budget = 5

    private fun preference(a: PlannerRow, b: PlannerRow) = prefs["stop:${a.stopId}" to "stop:${b.stopId}"]

    // A changed pair has no inherited mode. Don't silently discard an explicit
    // preference when comparing orders or suggesting a skipped visit.
    fun preservesPreferences(original: List<PlannerRow>, candidate: List<PlannerRow>): Boolean {
        val pairs = candidate.active().zipWithNext { a, b -> a.stopId to b.stopId }.toSet()
        return original.active().zipWithNext().all { (a, b) ->
            preference(a, b) == null || (a.stopId to b.stopId) in pairs
        }
    }

    suspend fun resolve(rows: List<PlannerRow>): List<PlannerRow> {
        val legs = rows.active().zipWithNext()
        val incoming = legs.associate { (a, b) -> b.stopId to a }
        var i = 0
        while (i < legs.size && router != null && budget > 0) {
            val (from, to) = legs[i]
            val mode = routeMode(from, to)
            val origin = origin(from)
            if (mode == null || origin == null || (from.stopId to to.stopId) in estimates) {
                i++
                continue
            }
            val points = mutableListOf(origin)
            val offset = i
            while (i < legs.size && points.size < 12) {
                val (a, b) = legs[i]
                if (routeMode(a, b) != mode || origin(a) != points.last()) break
                points += stops.getValue(b.stopId).location.point() ?: break
                i++
            }
            if (points.size == 1) {
                i++
                continue
            }
            budget--
            try {
                router.minutes(mode, points).forEachIndexed { index, minutes ->
                    val (a, b) = legs[offset + index]
                    if (minutes in 0..1440) estimates[a.stopId to b.stopId] = minutes
                }
            } catch (_: MapsException) {
                // A missing route must never count as a zero-minute walk.
                budget = 0
            }
        }
        return rows.map { row ->
            val previous = incoming[row.stopId] ?: return@map row.copy(mode = null, travelMinutes = null)
            val pref = preference(previous, row)
            val mode = pref?.mode ?: TravelLegMode.WALKING
            val minutes = when (mode) {
                TravelLegMode.SKIP -> 0
                TravelLegMode.TRANSIT -> pref?.manualDurationMinutes
                else -> estimates[previous.stopId to row.stopId]
            }
            row.copy(mode = mode, travelMinutes = minutes)
        }
    }

    private fun routeMode(a: PlannerRow, b: PlannerRow) = when (preference(a, b)?.mode) {
        TravelLegMode.DRIVING -> RouteMode.DRIVING
        TravelLegMode.CYCLING -> RouteMode.CYCLING
        TravelLegMode.TRANSIT, TravelLegMode.SKIP -> null
        else -> RouteMode.WALKING
    }

    private fun origin(row: PlannerRow) = stops.getValue(row.stopId).let { (it.arrivalLocation ?: it.location).point() }

    private fun Location?.point() = if (this?.latitude != null && longitude != null) RouteWaypoint(latitude, longitude) else null
}
