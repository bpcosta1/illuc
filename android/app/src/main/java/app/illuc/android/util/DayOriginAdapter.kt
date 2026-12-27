package app.illuc.android.util

import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.StopCategory

/**
 * Canonical cross-client endpoint identifiers for persisted travel leg preferences.
 * Must match web `dayOrigins.ts` and backend `TravelPreferenceModels.kt`.
 */
object TravelEndpoints {
    fun stop(stopId: String): String = "stop:$stopId"
    fun stay(stayId: String): String = "stay:$stayId"
    fun arrival(stopId: String): String = "arrival:$stopId"
}

/**
 * Stable stay-origin input accepted by [DayOriginAdapter].
 *
 * Integration note for #3 (stays/lodging model):
 * - Baseline calls [DayOriginAdapter.extractBaselineStayOrigins] using lodging stops.
 * - When #3 introduces dedicated `TripSnapshot.stays`, map each stay to [StayOriginSource]
 *   with `stayId = stay.id`, `title = stay.title`, `checkInDate`, `checkOutDate`, `location`
 *   and pass that list directly to [DayOriginAdapter.resolveDayOriginForDate].
 */
data class StayOriginSource(
    val stayId: String,
    val title: String,
    val checkInDate: String,
    val checkOutDate: String,
    val location: PlaceLocation?,
    val sourceStop: ItineraryStop? = null,
)

enum class DayOriginKind {
    STAY,
    ARRIVAL,
}

data class DayOrigin(
    val kind: DayOriginKind,
    val endpointKey: String,
    val sourceId: String,
    val title: String,
    val location: PlaceLocation?,
    val readyMoment: LocalMoment? = null,
    val sourceStop: ItineraryStop? = null,
)

object DayOriginAdapter {

    /**
     * Baseline stay extractor from lodging stops.
     * Replaced by dedicated stay records when #3 lands.
     */
    fun extractBaselineStayOrigins(days: List<ItineraryDay>): List<StayOriginSource> {
        val stays = mutableListOf<StayOriginSource>()
        for (day in days) {
            for (stop in day.stops) {
                if (stop.category != StopCategory.LODGING) continue
                val checkInDate = stop.start?.date?.takeIf { it.isNotBlank() } ?: stop.dayDate
                val checkOutDate = stop.end?.date?.takeIf { it.isNotBlank() } ?: continue
                if (checkOutDate <= checkInDate) continue
                stays += StayOriginSource(
                    stayId = stop.id,
                    title = stop.title,
                    checkInDate = checkInDate,
                    checkOutDate = checkOutDate,
                    location = stop.location,
                    sourceStop = stop,
                )
            }
        }
        return stays
    }

    /**
     * Unambiguous overnight arrival per arrival day.
     * Returns null value when multiple journeys arrive on the same date.
     */
    fun resolveArrivalOrigins(days: List<ItineraryDay>): Map<String, ItineraryStop?> {
        val arrivals = linkedMapOf<String, ItineraryStop?>()
        for (day in days) {
            for (stop in day.stops) {
                val endDate = stop.end?.date ?: continue
                if (endDate <= day.date || stop.arrivalLocation == null) continue
                arrivals[endDate] = if (arrivals.containsKey(endDate)) null else stop
            }
        }
        return arrivals
    }

    /**
     * Resolves the morning origin for [dayDate]:
     * 1. Unambiguous overnight arrival landing on [dayDate] (if its arrival is not after [firstStop] start).
     * 2. Unambiguous active stay covering the night before [dayDate]:
     *    `checkInDate < dayDate && dayDate <= checkOutDate`
     *    (e.g. May 14 check-in to May 18 check-out -> active origin on May 15, 16, 17, and 18).
     *    `readyMoment` is intentionally null for stays so checkout time is never treated as departure time.
     */
    fun resolveDayOriginForDate(
        dayDate: String,
        firstStop: ItineraryStop?,
        allDays: List<ItineraryDay>,
        stays: List<StayOriginSource> = extractBaselineStayOrigins(allDays),
        arrivals: Map<String, ItineraryStop?> = resolveArrivalOrigins(allDays),
    ): DayOrigin? {
        if (firstStop == null) return null

        val arrival = arrivals[dayDate]
        if (arrival != null && arrival.id != firstStop.id) {
            val arrivalEnd = arrival.end
            val firstStart = firstStop.start
            val orderOk = if (arrivalEnd != null && firstStart != null) {
                val deltaMs = SchedulePlanningEngine.compareMomentsMillis(arrivalEnd, firstStart)
                deltaMs == null || deltaMs >= 0L
            } else {
                true
            }
            if (orderOk) {
                return DayOrigin(
                    kind = DayOriginKind.ARRIVAL,
                    endpointKey = TravelEndpoints.arrival(arrival.id),
                    sourceId = "arrival/${arrival.id}",
                    title = arrival.arrivalLocation?.name?.takeIf { it.isNotBlank() } ?: arrival.title,
                    location = arrival.arrivalLocation,
                    readyMoment = arrival.end,
                    sourceStop = arrival,
                )
            }
        }

        val matchingStays = stays.filter { stay ->
            stay.checkInDate < dayDate &&
                dayDate <= stay.checkOutDate &&
                stay.stayId != firstStop.id
        }
        if (matchingStays.size == 1) {
            val stay = matchingStays.single()
            return DayOrigin(
                kind = DayOriginKind.STAY,
                endpointKey = TravelEndpoints.stay(stay.stayId),
                sourceId = "stay/${stay.stayId}",
                title = stay.title,
                location = stay.location,
                readyMoment = null,
                sourceStop = stay.sourceStop,
            )
        }

        return null
    }
}
