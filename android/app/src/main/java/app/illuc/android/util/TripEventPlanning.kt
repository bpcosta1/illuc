package app.illuc.android.util

import app.illuc.android.data.model.DayOriginMode
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.model.TripTransportSegment
import java.time.temporal.ChronoUnit

internal data class JourneySegment(val journey: TripTransport, val segment: TripTransportSegment)

internal data class ResolvedDayOrigin(
    val key: String?,
    val label: String?,
    val location: PlaceLocation?,
    val overlappingStays: List<TripStay> = emptyList(),
    val tentative: Boolean = false,
    val readyMoment: LocalMoment? = null,
    val sourceStop: ItineraryStop? = null,
)

internal object TripEventPlanning {
    fun staysOvernight(snapshot: TripSnapshot, date: String): List<TripStay> = snapshot.stays.filter { stay ->
        val start = stay.checkInDate
        val end = stay.checkOutDate
        start != null && end != null && start < date && date <= end
    }.sortedWith(compareBy<TripStay> { it.tentative }
        .thenBy { if (it.location?.latitude != null && it.location.longitude != null) 0 else if (it.location != null) 1 else 2 }
        .thenByDescending { it.checkInDate }
        .thenBy { it.id })

    fun visibleSegments(snapshot: TripSnapshot): List<JourneySegment> = snapshot.transports
        .filter { it.showOnItinerary }
        .flatMap { journey -> journey.segments.map { JourneySegment(journey, it) } }

    fun arrivals(snapshot: TripSnapshot, date: String): List<JourneySegment> = visibleSegments(snapshot)
        .filter { it.segment.arrivalDate == date && it.segment.departureDate != date }
        .sortedWith(compareBy({ it.segment.arrivalTime ?: "99:99" }, { it.journey.title }, { it.segment.id }))

    fun resolveDayOrigin(snapshot: TripSnapshot, date: String): ResolvedDayOrigin {
        val override = snapshot.days.firstOrNull { it.date == date }?.origin
        val stays = staysOvernight(snapshot, date)
        when (override?.mode) {
            DayOriginMode.NONE -> return ResolvedDayOrigin(null, null, null)
            DayOriginMode.CUSTOM -> return ResolvedDayOrigin("origin:$date", override.location?.name, override.location)
            DayOriginMode.STAY -> snapshot.stays.firstOrNull { it.id == override.stayId }?.let {
                return ResolvedDayOrigin("stay:${it.id}", it.location?.name ?: it.title, it.location, tentative = it.tentative)
            }
            null -> Unit
        }
        val arrivals = arrivals(snapshot, date)
        val arrival = arrivals.firstOrNull { it.segment.arrivalLocation != null } ?: arrivals.firstOrNull()
        if (arrival != null) {
            val location = arrival.segment.arrivalLocation
            val segment = arrival.segment
            val ready = segment.arrivalTime?.let { time ->
                segment.arrivalDate?.let { LocalMoment(it, time, segment.arrivalTimeZone) }
            }
            return ResolvedDayOrigin(
                "arrival:${segment.id}", location?.name ?: arrival.journey.title, location, stays, readyMoment = ready,
            )
        }
        val legacy = TripPlanningLogic.buildDayExtras(snapshot, date).arrivals.singleOrNull()
        if (legacy != null) {
            return ResolvedDayOrigin("arrival:${legacy.id}", legacy.arrivalLocation?.name ?: legacy.title, legacy.arrivalLocation, readyMoment = legacy.end, sourceStop = legacy)
        }
        val stay = stays.firstOrNull()
        if (stay == null) {
            val legacyStay = DayOriginAdapter.extractBaselineStayOrigins(snapshot.days)
                .singleOrNull { it.checkInDate < date && date <= it.checkOutDate }
            return if (legacyStay == null) ResolvedDayOrigin(null, null, null) else ResolvedDayOrigin(
                TravelEndpoints.stay(legacyStay.stayId), legacyStay.title, legacyStay.location,
                sourceStop = legacyStay.sourceStop,
            )
        }
        return ResolvedDayOrigin("stay:${stay.id}", stay.location?.name ?: stay.title, stay.location, stays, stay.tentative)
    }

    fun routingOrigin(snapshot: TripSnapshot, date: String): DayOrigin? {
        val origin = resolveDayOrigin(snapshot, date)
        val key = origin.key ?: return null
        val kind = when (key.substringBefore(':')) {
            "stay" -> DayOriginKind.STAY
            "arrival" -> DayOriginKind.ARRIVAL
            else -> DayOriginKind.CUSTOM
        }
        return DayOrigin(kind, key, key, origin.label ?: "Day start", origin.location, origin.readyMoment, origin.sourceStop)
    }

    fun eventDates(snapshot: TripSnapshot): Set<String> = buildSet {
        for (stay in snapshot.stays) {
            val start = DateTimeFormatting.parseLocalDate(stay.checkInDate)
            val end = DateTimeFormatting.parseLocalDate(stay.checkOutDate)
            start?.let { add(it.toString()) }
            end?.let { add(it.toString()) }
            if (start != null && end != null) {
                val span = ChronoUnit.DAYS.between(start, end)
                if (span in 1 until 180) {
                    for (offset in 1 until span) add(start.plusDays(offset).toString())
                }
            }
        }
        visibleSegments(snapshot).forEach { (_, segment) ->
            listOfNotNull(segment.departureDate, segment.arrivalDate)
                .filter { DateTimeFormatting.parseLocalDate(it) != null }
                .forEach { add(it) }
        }
    }
}
