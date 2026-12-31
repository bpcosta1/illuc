package app.illuc.backend.explore

import app.illuc.backend.http.BadRequestException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.maps.Coordinates
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.weather.TripWeatherLocationResolver
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

internal data class ExploreContext(
    val date: LocalDate?,
    val afterStop: ItineraryStop?,
    val beforeStop: ItineraryStop?,
    val center: Coordinates?,
    val targetTime: LocalTime?,
    val timeZoneId: String?,
)

internal object ExploreContextResolver {
    fun resolve(
        snapshot: TripSnapshot,
        requestedDate: LocalDate?,
        afterStopId: UUID?,
        beforeStopId: UUID?,
    ): ExploreContext {
        if (afterStopId != null && afterStopId == beforeStopId) {
            invalid("afterStopId", "The visit anchors must be different.")
        }

        val stopsById = snapshot.days.flatMap { it.stops }.associateBy { it.id }
        val after = afterStopId?.let { stopsById[it.toString()] ?: throw NotFoundException("Explore visit anchor was not found in this trip.") }
        val before = beforeStopId?.let { stopsById[it.toString()] ?: throw NotFoundException("Explore visit anchor was not found in this trip.") }
        val afterDate = after?.dayDate?.let(::parseSnapshotDate)
        val beforeDate = before?.dayDate?.let(::parseSnapshotDate)
        if ((after != null && afterDate == null) || (before != null && beforeDate == null)) {
            throw IllegalStateException("A persisted itinerary visit has an invalid date.")
        }
        if (afterDate != null && beforeDate != null && afterDate != beforeDate) {
            invalid("beforeStopId", "Both visit anchors must be on the same local itinerary date.")
        }
        val anchorDate = afterDate ?: beforeDate
        if (requestedDate != null && anchorDate != null && requestedDate != anchorDate) {
            invalid("date", "The requested date must match the visit anchor date.")
        }
        val date = requestedDate ?: anchorDate
        validateTripDate(snapshot, date)
        validateAnchorOrder(snapshot, after, before)

        val anchors = listOfNotNull(after?.arrivalLocation ?: after?.location, before?.location)
        // Reuse the local day cluster so distant departures do not pull results away from the destination.
        val center = midpoint(anchors) ?: date?.let {
            TripWeatherLocationResolver.resolveDayLocations(snapshot, it, it).firstOrNull()?.let { day ->
                Coordinates(day.latitude, day.longitude)
            }
        } ?: snapshot.trip.destination?.toCoordinates()
        val (targetTime, timeZoneId) = resolveTime(snapshot, date, after, before)
        return ExploreContext(date, after, before, center, targetTime, timeZoneId)
    }

    private fun validateTripDate(snapshot: TripSnapshot, date: LocalDate?) {
        if (date == null) return
        val start = snapshot.trip.startDate?.let(::parseSnapshotDate)
        val end = snapshot.trip.endDate?.let(::parseSnapshotDate)
        if ((start != null && date.isBefore(start)) || (end != null && date.isAfter(end))) {
            invalid("date", "The requested date must fall within this trip's date range.")
        }
    }

    private fun validateAnchorOrder(snapshot: TripSnapshot, after: ItineraryStop?, before: ItineraryStop?) {
        if (after == null || before == null) return
        val day = snapshot.days.firstOrNull { it.date == after.dayDate } ?: return
        val stops = day.stops.sortedBy { it.position }
        val afterIndex = stops.indexOfFirst { it.id == after.id }
        val beforeIndex = stops.indexOfFirst { it.id == before.id }
        if (afterIndex < 0 || beforeIndex < 0 || afterIndex >= beforeIndex) {
            invalid("beforeStopId", "Select two visits in itinerary order.")
        }
    }

    private fun resolveTime(
        snapshot: TripSnapshot,
        date: LocalDate?,
        after: ItineraryStop?,
        before: ItineraryStop?,
    ): Pair<LocalTime?, String?> {
        if (date == null) return null to null
        val afterMoment = after?.endMoment()?.takeIf { it.date == date.toString() }
        val beforeMoment = before?.start?.takeIf { it.date == date.toString() }
        val moments = listOfNotNull(afterMoment, beforeMoment)
        if (moments.mapNotNull { it.timeZone }.distinct().size > 1) return null to null
        if (after != null && before != null && moments.size != 2) return null to null
        val selectedTime = when {
            afterMoment != null && beforeMoment != null -> {
                val start = parseTime(afterMoment.time)
                val end = parseTime(beforeMoment.time)
                if (start == null || end == null || !end.isAfter(start)) {
                    null
                } else {
                    start.plusSeconds((end.toSecondOfDay() - start.toSecondOfDay()) / 2L)
                }
            }

            afterMoment != null -> parseTime(afterMoment.time)

            beforeMoment != null -> parseTime(beforeMoment.time)

            else -> null
        }
        val zone = moments.firstNotNullOfOrNull { it.timeZone?.trim()?.takeIf(String::isNotEmpty) }
            ?: after?.location?.metadata?.timeZone?.takeIf(String::isNotBlank)
            ?: before?.location?.metadata?.timeZone?.takeIf(String::isNotBlank)
            ?: snapshot.trip.homeTimeZone?.takeIf(String::isNotBlank)
        val validZone = zone?.takeIf { runCatching { ZoneId.of(it) }.isSuccess }
        return if (selectedTime != null && validZone != null) selectedTime to validZone else null to null
    }

    private fun midpoint(locations: List<Location>): Coordinates? {
        val points = locations.mapNotNull { it.toCoordinates() }
        if (points.isEmpty()) return null
        return Coordinates(
            latitude = points.sumOf { it.latitude } / points.size,
            longitude = points.sumOf { it.longitude } / points.size,
        )
    }

    private fun Location.toCoordinates(): Coordinates? {
        val lat = latitude?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
        val lon = longitude?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
        return Coordinates(lat, lon)
    }

    private fun ItineraryStop.endMoment(): LocalMoment? {
        departureTime?.let { return start?.copy(time = it) }
        end?.let { return it }
        val start = start ?: return null
        val duration = durationMinutes ?: return null
        val startTime = parseTime(start.time) ?: return null
        if (startTime.toSecondOfDay() + duration * 60L >= 86_400L) return null
        return start.copy(time = startTime.plusMinutes(duration.toLong()).toString())
    }

    private fun parseSnapshotDate(raw: String): LocalDate? = runCatching { LocalDate.parse(raw) }.getOrNull()

    private fun parseTime(raw: String): LocalTime? = runCatching { LocalTime.parse(raw) }.getOrNull()

    private fun invalid(field: String, message: String): Nothing = throw BadRequestException(
        code = "invalid_parameter",
        message = "Query parameter '$field' is invalid. $message",
    )
}
