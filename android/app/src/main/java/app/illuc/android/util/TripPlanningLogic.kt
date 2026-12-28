package app.illuc.android.util

import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import java.time.Instant
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

data class DirectionsHandoff(
    val uri: String,
    val fallbackGeoUri: String? = null,
    val includesOrigin: Boolean,
    val includesMode: Boolean,
    val actionLabel: String,
)

data class MoveStopPreview(
    val dayDelta: Long,
    val previewStart: LocalMoment?,
    val previewEnd: LocalMoment?,
    val dstWarnings: List<String> = emptyList(),
    val elapsedTimeError: String? = null,
    val requiresBookingReview: Boolean = false,
)

data class TripDateChangePreview(
    val startDeltaDays: Long?,
    val stopsOutsideRange: Int,
    val namedDaysOutsideRange: Int,
    val flexibleShiftCount: Int,
    val fixedKeptCount: Int,
)

data class DayTimelineExtras(
    val arrivals: List<ItineraryStop> = emptyList(),
    val stayingNights: List<ItineraryStop> = emptyList(),
    val checkouts: List<ItineraryStop> = emptyList(),
)

data class FeaturedTicketItem(
    val booking: TripBooking,
    val ticketState: TicketWithOfflineState,
    val relevantDate: String?,
    val relevantTime: String?,
    val stop: ItineraryStop? = null,
    val stayId: String? = null,
    val segmentId: String? = null,
)

object TripPlanningLogic {

    /**
     * Returns the chronological insertion index for a timed stop among existing stops on the same day.
     * Places the stop right before the first timed stop scheduled strictly after [start].
     */
    fun chronologicalInsertIndex(
        existingStops: List<ItineraryStop>,
        start: LocalMoment,
    ): Int {
        val index = existingStops.indexOfFirst { other ->
            val otherStart = other.start ?: return@indexOfFirst false
            compareLocalMoments(otherStart, start) > 0
        }
        return if (index >= 0) index else existingStops.size
    }

    private fun compareLocalMoments(a: LocalMoment, b: LocalMoment): Int {
        val instantA = toInstantOrNull(a)
        val instantB = toInstantOrNull(b)
        if (instantA != null && instantB != null) {
            val cmp = instantA.compareTo(instantB)
            if (cmp != 0) return cmp
        }
        val dateCmp = a.date.compareTo(b.date)
        if (dateCmp != 0) return dateCmp
        return a.time.compareTo(b.time)
    }

    private fun toInstantOrNull(moment: LocalMoment): java.time.Instant? {
        val tz = moment.timeZone?.takeIf { it.isNotBlank() } ?: return null
        val date = DateTimeFormatting.parseLocalDate(moment.date) ?: return null
        val time = DateTimeFormatting.parseLocalTime(moment.time) ?: return null
        return runCatching { ZonedDateTime.of(date, time, ZoneId.of(tz)).toInstant() }.getOrNull()
    }

    /**
     * Detects same-day stops whose start time is earlier than a preceding timed stop in manual order.
     * Returns a map of stopId -> human-readable conflict description while preserving manual order.
     */
    fun findSameDayTimeConflicts(stops: List<ItineraryStop>): Map<String, String> {
        val conflicts = linkedMapOf<String, String>()
        var latestSeenTime: java.time.LocalTime? = null
        var latestSeenTitle: String? = null
        var latestSeenRaw: String? = null
        for (stop in stops) {
            val start = stop.start ?: continue
            val parsed = DateTimeFormatting.parseLocalTime(start.time) ?: continue
            val prev = latestSeenTime
            if (prev != null && parsed.isBefore(prev)) {
                conflicts[stop.id] = "${start.time} is scheduled earlier than ${latestSeenRaw ?: prev} (${latestSeenTitle.orEmpty()})"
            } else {
                latestSeenTime = parsed
                latestSeenTitle = stop.title
                latestSeenRaw = start.time
            }
        }
        return conflicts
    }

    fun previewMoveStop(
        stop: ItineraryStop,
        targetDayDate: String,
        clearTimes: Boolean,
        linkedBookings: List<TripBooking>,
    ): MoveStopPreview {
        val sourceDate = DateTimeFormatting.parseLocalDate(stop.dayDate)
        val destDate = DateTimeFormatting.parseLocalDate(targetDayDate)
        val delta = if (sourceDate != null && destDate != null) {
            ChronoUnit.DAYS.between(sourceDate, destDate)
        } else {
            0L
        }
        val requiresReview = stop.category == StopCategory.FLIGHT ||
            stop.category == StopCategory.TRANSIT ||
            stop.category == StopCategory.LODGING ||
            linkedBookings.isNotEmpty() ||
            stop.bookings.isNotEmpty()

        if (clearTimes || (stop.start == null && stop.end == null)) {
            return MoveStopPreview(
                dayDelta = delta,
                previewStart = null,
                previewEnd = null,
                requiresBookingReview = requiresReview,
            )
        }

        val shiftedStart = stop.start?.let { shiftMoment(it, delta) }
        val shiftedEnd = stop.end?.let { shiftMoment(it, delta) }
        val warnings = mutableListOf<String>()

        shiftedStart?.let { moment ->
            checkDstTransition(moment, "Start")?.let { warnings += it }
        }
        shiftedEnd?.let { moment ->
            checkDstTransition(moment, "End")?.let { warnings += it }
        }

        val elapsedError = validateElapsedOrder(shiftedStart, shiftedEnd)
        return MoveStopPreview(
            dayDelta = delta,
            previewStart = shiftedStart,
            previewEnd = shiftedEnd,
            dstWarnings = warnings,
            elapsedTimeError = elapsedError,
            requiresBookingReview = requiresReview,
        )
    }

    fun previewTripDateChange(
        snapshot: TripSnapshot,
        newStartDate: String?,
        newEndDate: String?,
    ): TripDateChangePreview {
        val oldStart = DateTimeFormatting.parseLocalDate(snapshot.trip.startDate)
        val parsedNewStart = DateTimeFormatting.parseLocalDate(newStartDate)
        val parsedNewEnd = DateTimeFormatting.parseLocalDate(newEndDate)
        val delta = if (oldStart != null && parsedNewStart != null) {
            ChronoUnit.DAYS.between(oldStart, parsedNewStart)
        } else {
            null
        }

        val bookedStopIds = effectiveBookingsForTrip(snapshot)
            .flatMapTo(mutableSetOf()) { it.stopIds }

        var outsideStops = 0
        var flexibleCount = 0
        var fixedCount = 0
        for (stop in snapshot.allStops) {
            val stopDate = DateTimeFormatting.parseLocalDate(stop.dayDate)
            val outside = stopDate != null && (
                (parsedNewStart != null && stopDate.isBefore(parsedNewStart)) ||
                    (parsedNewEnd != null && stopDate.isAfter(parsedNewEnd))
                )
            if (outside) outsideStops += 1

            val isFixed = stop.category == StopCategory.FLIGHT ||
                stop.category == StopCategory.TRANSIT ||
                stop.category == StopCategory.LODGING ||
                stop.id in bookedStopIds ||
                stop.bookings.isNotEmpty()
            if (isFixed) fixedCount += 1 else flexibleCount += 1
        }

        val outsideNamedDays = snapshot.days.count { day ->
            val hasMeta = !day.title.isNullOrBlank() || !day.notes.isNullOrBlank()
            val d = DateTimeFormatting.parseLocalDate(day.date)
            hasMeta && d != null && (
                (parsedNewStart != null && d.isBefore(parsedNewStart)) ||
                    (parsedNewEnd != null && d.isAfter(parsedNewEnd))
                )
        }

        return TripDateChangePreview(
            startDeltaDays = delta,
            stopsOutsideRange = outsideStops,
            namedDaysOutsideRange = outsideNamedDays,
            flexibleShiftCount = flexibleCount,
            fixedKeptCount = fixedCount,
        )
    }

    fun buildDayExtras(snapshot: TripSnapshot, dayDate: String): DayTimelineExtras {
        val target = DateTimeFormatting.parseLocalDate(dayDate) ?: return DayTimelineExtras()
        val arrivals = mutableListOf<ItineraryStop>()
        val stayingNights = mutableListOf<ItineraryStop>()
        val checkouts = mutableListOf<ItineraryStop>()

        for (stop in snapshot.allStops) {
            val startDay = DateTimeFormatting.parseLocalDate(stop.start?.date ?: stop.dayDate) ?: continue
            val endDay = DateTimeFormatting.parseLocalDate(stop.end?.date)
            when (stop.category) {
                StopCategory.FLIGHT, StopCategory.TRANSIT -> {
                    if (endDay != null && endDay == target && stop.dayDate != dayDate) {
                        arrivals += stop
                    }
                }
                StopCategory.LODGING -> {
                    if (endDay != null && endDay.isAfter(startDay)) {
                        if (endDay == target && stop.dayDate != dayDate) {
                            checkouts += stop
                        } else if (!target.isBefore(startDay) && target.isBefore(endDay) && stop.dayDate != dayDate) {
                            stayingNights += stop
                        }
                    }
                }
                else -> Unit
            }
        }
        return DayTimelineExtras(
            arrivals = arrivals.sortedBy { it.end?.time ?: "99:99" },
            stayingNights = stayingNights,
            checkouts = checkouts.sortedBy { it.end?.time ?: "99:99" },
        )
    }

    /**
     * Returns trip-level bookings from the snapshot. When connected to an older server that
     * does not return TripSnapshot.bookings, projects legacy stop.bookings with their original IDs.
     */
    fun effectiveBookingsForTrip(snapshot: TripSnapshot): List<TripBooking> {
        if (snapshot.bookings.isNotEmpty()) return snapshot.bookings
        val projected = mutableListOf<TripBooking>()
        val seenIds = mutableSetOf<String>()
        for (stop in snapshot.allStops) {
            for (ref in stop.bookings) {
                if (seenIds.add(ref.id)) {
                    projected += TripBooking(
                        id = ref.id,
                        title = ref.provider?.takeIf { it.isNotBlank() } ?: stop.title,
                        category = BookingCategory.fromApi(stop.category.apiValue),
                        stopIds = listOf(stop.id),
                        provider = ref.provider,
                        referenceCode = ref.referenceCode,
                        url = ref.url,
                        notes = ref.notes,
                        start = stop.start,
                        end = stop.end,
                    )
                }
            }
        }
        return projected
    }

    fun bookingsForStop(snapshot: TripSnapshot, stopId: String): List<TripBooking> =
        effectiveBookingsForTrip(snapshot).filter { stopId in it.stopIds }

    fun bookingTimeDiscrepancy(booking: TripBooking, stop: ItineraryStop): String? {
        val bookingStart = booking.start
        val stopStart = stop.start
        if (bookingStart != null && stopStart != null) {
            if (bookingStart.date != stopStart.date || bookingStart.time != stopStart.time) {
                return "Confirmed ${bookingStart.date} ${bookingStart.time} differs from planned ${stopStart.date} ${stopStart.time}"
            }
        } else if (bookingStart != null && bookingStart.date != stop.dayDate) {
            return "Confirmed date ${DateTimeFormatting.formatMapDayPill(bookingStart.date)} differs from planned day ${DateTimeFormatting.formatMapDayPill(stop.dayDate)}"
        }
        val bookingEnd = booking.end
        val stopEnd = stop.end
        if (bookingEnd != null && stopEnd != null) {
            if (bookingEnd.date != stopEnd.date || bookingEnd.time != stopEnd.time) {
                return "Confirmed end ${bookingEnd.date} ${bookingEnd.time} differs from planned ${stopEnd.date} ${stopEnd.time}"
            }
        }
        return null
    }

    private data class BookingEvent(
        val date: String,
        val start: LocalMoment?,
        val end: LocalMoment?,
        val endDate: String? = end?.date,
        val stop: ItineraryStop? = null,
        val stayId: String? = null,
        val transportId: String? = null,
        val segmentId: String? = null,
    )

    private fun bookingEvents(
        booking: TripBooking,
        stopsById: Map<String, ItineraryStop>,
        snapshot: TripSnapshot?,
    ): List<BookingEvent> = buildList {
        booking.stopIds.mapNotNull(stopsById::get).forEach {
            add(BookingEvent(it.dayDate, it.start, it.end, stop = it))
        }
        fun moment(date: String?, time: String?, zone: String?) =
            if (date != null && time != null) LocalMoment(date, time, zone) else null
        snapshot?.stays?.filter { it.id in booking.stayIds }?.forEach { stay ->
            val date = stay.checkInDate ?: stay.checkOutDate ?: return@forEach
            add(BookingEvent(
                date,
                moment(stay.checkInDate, stay.checkInTime, stay.timeZone),
                moment(stay.checkOutDate, stay.checkOutTime, stay.timeZone),
                endDate = stay.checkOutDate,
                stayId = stay.id,
            ))
        }
        snapshot?.transports?.filter { it.id in booking.transportIds }?.forEach { transport ->
            transport.segments.forEach segment@{ segment ->
                val date = segment.departureDate ?: segment.arrivalDate ?: return@segment
                add(BookingEvent(
                    date,
                    moment(segment.departureDate, segment.departureTime, segment.departureTimeZone),
                    moment(segment.arrivalDate, segment.arrivalTime, segment.arrivalTimeZone),
                    endDate = segment.arrivalDate,
                    transportId = transport.id,
                    segmentId = segment.id,
                ))
            }
        }
    }

    private fun firstBookingEvent(booking: TripBooking, stopsById: Map<String, ItineraryStop>, snapshot: TripSnapshot?) =
        bookingEvents(booking, stopsById, snapshot).minWithOrNull(compareBy({ it.date }, { it.start?.time ?: "99:99" }))

    fun bookingEffectiveDate(booking: TripBooking, stopsById: Map<String, ItineraryStop>, snapshot: TripSnapshot? = null): String? =
        booking.start?.date ?: firstBookingEvent(booking, stopsById, snapshot)?.date

    fun bookingEffectiveTime(booking: TripBooking, stopsById: Map<String, ItineraryStop>, snapshot: TripSnapshot? = null): String? =
        booking.start?.time ?: firstBookingEvent(booking, stopsById, snapshot)?.start?.time

    fun isBookingPast(
        booking: TripBooking,
        stopsById: Map<String, ItineraryStop>,
        today: LocalDate,
        snapshot: TripSnapshot? = null,
    ): Boolean {
        val endOrStart = DateTimeFormatting.parseLocalDate(booking.end?.date)
            ?: DateTimeFormatting.parseLocalDate(booking.start?.date)
            ?: bookingEvents(booking, stopsById, snapshot).mapNotNull { DateTimeFormatting.parseLocalDate(it.endDate ?: it.date) }
                .maxOrNull()
            ?: return false
        return endOrStart.isBefore(today)
    }

    fun canOpenTicket(ticket: Ticket, userId: String): Boolean =
        userId.isNotBlank() && (userId == ticket.uploaderId || userId in ticket.recipientIds)

    fun isTicketForUser(ticket: Ticket, userId: String): Boolean =
        canOpenTicket(ticket, userId) && (ticket.holderIds.isEmpty() || userId in ticket.holderIds)

    fun selectRelevantTickets(
        snapshot: TripSnapshot,
        tickets: List<TicketWithOfflineState>,
        currentUserId: String,
        now: Instant = Instant.now(),
        stopId: String? = null,
    ): List<FeaturedTicketItem> {
        val bookingsById = effectiveBookingsForTrip(snapshot).associateBy { it.id }
        val stopsById = snapshot.allStops.associateBy { it.id }
        val tripZone = snapshot.trip.homeTimeZone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: ZoneId.systemDefault()
        data class Candidate(val item: FeaturedTicketItem, val holderRank: Int, val start: Instant, val specificity: Int)
        fun instant(moment: LocalMoment): Instant? = runCatching {
            val zone = moment.timeZone?.let(ZoneId::of) ?: tripZone
            LocalDateTime.parse("${moment.date}T${moment.time}").atZone(zone).toInstant()
        }.getOrNull()
        val candidates = tickets.mapNotNull { state ->
            val ticket = state.ticket
            if (!isTicketForUser(ticket, currentUserId)) return@mapNotNull null
            val validFrom = ticket.validFrom?.let { runCatching { Instant.parse(it) }.getOrNull() }
            val validUntil = ticket.validUntil?.let { runCatching { Instant.parse(it) }.getOrNull() }
            if ((validFrom != null && now < validFrom) || (validUntil != null && now >= validUntil)) return@mapNotNull null
            if (stopId != null && ticket.stopId != null && ticket.stopId != stopId) return@mapNotNull null
            val booking = bookingsById[ticket.bookingId] ?: return@mapNotNull null
            val hasEventLink = ticket.stopId != null || ticket.stayId != null || ticket.transportId != null
            val events = bookingEvents(booking, stopsById, snapshot).filter { event ->
                (stopId == null || event.stop?.id == stopId) &&
                    (ticket.stopId == null || event.stop?.id == ticket.stopId) &&
                    (ticket.stayId == null || event.stayId == ticket.stayId) &&
                    (ticket.transportId == null || event.transportId == ticket.transportId) &&
                    (ticket.transportSegmentId == null || event.segmentId == ticket.transportSegmentId)
            }.ifEmpty {
                val date = booking.start?.date ?: booking.end?.date
                if (hasEventLink || stopId != null || date == null) emptyList()
                else listOf(BookingEvent(date, booking.start, booking.end))
            }
            val (event, start) = events.mapNotNull eventWindow@{ event ->
                val eventEnd = event.end
                    ?: event.endDate?.let { LocalMoment(it, "23:59", event.start?.timeZone) }
                    ?: event.start
                    ?: LocalMoment(event.date, "23:59")
                val end = instant(eventEnd) ?: return@eventWindow null
                if (end < now) return@eventWindow null
                val start = instant(event.start ?: LocalMoment(event.date, "00:00", event.end?.timeZone)) ?: return@eventWindow null
                event to start
            }.minByOrNull { it.second } ?: return@mapNotNull null
            Candidate(
                FeaturedTicketItem(booking, state, event.start?.date ?: event.date, event.start?.time, event.stop, event.stayId, event.segmentId),
                holderRank = if (ticket.holderIds.isEmpty()) 1 else 0,
                start = start,
                specificity = if (hasEventLink) 0 else 1,
            )
        }
        val byRelevance = compareBy<Candidate>({ it.holderRank }, { it.start }, { it.specificity })
        val best = candidates.minWithOrNull(byRelevance) ?: return emptyList()
        return candidates.filter { byRelevance.compare(it, best) == 0 }
            .map { it.item }
            .sortedBy { it.ticketState.offlineStatus != TicketOfflineStatus.AVAILABLE_OFFLINE }
            .distinctBy { it.ticketState.ticket.id }
    }

    /**
     * Explicit planned visits only. Never infers links from coordinates or generic names.
     */
    fun visitsForSavedPlace(snapshot: TripSnapshot, savedPlaceId: String): List<ItineraryStop> =
        snapshot.allStops.filter { it.savedPlaceId == savedPlaceId }

    /**
     * Optional link suggestions for legacy unlinked stops using reliable provider identity only.
     */
    fun suggestedMatchesForSavedPlace(snapshot: TripSnapshot, place: SavedPlace): List<ItineraryStop> {
        val source = place.location.metadata?.source?.takeIf { it.isNotBlank() } ?: return emptyList()
        val sourceId = place.location.metadata.sourceId?.takeIf { it.isNotBlank() } ?: return emptyList()
        return snapshot.allStops.filter { stop ->
            stop.savedPlaceId == null &&
                stop.location?.metadata?.source == source &&
                stop.location.metadata.sourceId == sourceId
        }
    }

    fun stopExitLocation(stop: ItineraryStop?, dayDate: String? = null): PlaceLocation? {
        if (stop == null) return null
        val isTransport = stop.category == StopCategory.FLIGHT || stop.category == StopCategory.TRANSIT
        if (isTransport) {
            if (dayDate != null && stop.end?.date != null && stop.end.date > dayDate) {
                return null
            }
            return stop.arrivalLocation
        }
        return stop.arrivalLocation ?: stop.location
    }

    fun resolvePrecedingOrigin(
        dayDate: String,
        dayStops: List<ItineraryStop>,
        stopIndex: Int,
        arrivalsOnDay: List<ItineraryStop> = emptyList(),
    ): Pair<PlaceLocation?, String?> {
        if (stopIndex > 0 && stopIndex < dayStops.size) {
            val previous = dayStops[stopIndex - 1]
            return stopExitLocation(previous, dayDate) to previous.id
        }
        if (stopIndex == 0 && arrivalsOnDay.size == 1) {
            val arrival = arrivalsOnDay.single()
            return arrival.arrivalLocation to "arrival/${arrival.id}"
        }
        return null to null
    }

    private fun encodeUrlParam(raw: String): String =
        URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun locationQuery(location: PlaceLocation?): String? {
        if (location == null) return null
        val lat = location.latitude
        val lng = location.longitude
        if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) {
            return "$lat,$lng"
        }
        val address = location.address?.trim().orEmpty()
        val name = location.name.trim()
        if (name.isNotEmpty() && address.isNotEmpty() && !address.contains(name, ignoreCase = true)) {
            return "$name, $address"
        }
        return address.ifEmpty { name }.ifEmpty { null }
    }

    fun buildDirectionsUri(destination: PlaceLocation): String? {
        val lat = destination.latitude
        val lng = destination.longitude
        if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) {
            val label = destination.name.ifBlank { destination.address.orEmpty() }
            return if (label.isNotBlank()) {
                "geo:$lat,$lng?q=$lat,$lng(${encodeUrlParam(label)})"
            } else {
                "geo:$lat,$lng?q=$lat,$lng"
            }
        }
        val query = destination.address?.takeIf { it.isNotBlank() }
            ?: destination.name.takeIf { it.isNotBlank() }
            ?: return null
        return "geo:0,0?q=${encodeUrlParam(query)}"
    }

    /**
     * Builds an external directions handoff. When a preceding origin is available, uses an HTTPS
     * directions link preserving origin, destination, and planned travel mode (with geo: fallback).
     * When only a destination is available, uses geo: and explicitly labels it "Open destination".
     */
    fun buildDirectionsHandoff(
        destination: PlaceLocation?,
        origin: PlaceLocation? = null,
        mode: RouteMode = RouteMode.WALKING,
    ): DirectionsHandoff? {
        if (destination == null) return null
        val destQuery = locationQuery(destination) ?: return null
        val geoUri = buildDirectionsUri(destination)
        val originQuery = locationQuery(origin)
        if (originQuery != null) {
            val googleMode = when (mode) {
                RouteMode.WALKING -> "walking"
                RouteMode.CYCLING -> "bicycling"
                RouteMode.DRIVING -> "driving"
            }
            val uri = "https://www.google.com/maps/dir/?api=1" +
                "&origin=${encodeUrlParam(originQuery)}" +
                "&destination=${encodeUrlParam(destQuery)}" +
                "&travelmode=$googleMode"
            return DirectionsHandoff(
                uri = uri,
                fallbackGeoUri = geoUri,
                includesOrigin = true,
                includesMode = true,
                actionLabel = "Directions",
            )
        }
        val targetUri = geoUri ?: return null
        return DirectionsHandoff(
            uri = targetUri,
            fallbackGeoUri = null,
            includesOrigin = false,
            includesMode = false,
            actionLabel = "Open destination",
        )
    }

    private fun shiftMoment(moment: LocalMoment, dayDelta: Long): LocalMoment {
        val parsed = DateTimeFormatting.parseLocalDate(moment.date) ?: return moment
        return moment.copy(date = parsed.plusDays(dayDelta).toString())
    }

    private fun checkDstTransition(moment: LocalMoment, label: String): String? {
        val tzId = moment.timeZone?.takeIf { it.isNotBlank() } ?: return null
        if (!DateTimeFormatting.isValidTimeZone(tzId)) return null
        val date = DateTimeFormatting.parseLocalDate(moment.date) ?: return null
        val time = DateTimeFormatting.parseLocalTime(moment.time) ?: return null
        val zone = ZoneId.of(tzId)
        val local = LocalDateTime.of(date, time)
        val transition = zone.rules.getTransition(local)
        return when {
            transition != null && transition.isGap -> {
                val resolved = ZonedDateTime.of(local, zone)
                "$label time ${moment.time} falls in a daylight-saving gap in $tzId and resolves to ${resolved.toLocalTime()}."
            }
            transition != null && transition.isOverlap -> {
                "$label time ${moment.time} occurs twice due to a daylight-saving change in $tzId."
            }
            else -> null
        }
    }

    private fun validateElapsedOrder(start: LocalMoment?, end: LocalMoment?): String? {
        if (start == null || end == null) return null
        val sd = DateTimeFormatting.parseLocalDate(start.date) ?: return null
        val st = DateTimeFormatting.parseLocalTime(start.time) ?: return null
        val ed = DateTimeFormatting.parseLocalDate(end.date) ?: return null
        val et = DateTimeFormatting.parseLocalTime(end.time) ?: return null
        val stz = start.timeZone?.takeIf { DateTimeFormatting.isValidTimeZone(it) }
        val etz = end.timeZone?.takeIf { DateTimeFormatting.isValidTimeZone(it) }
        return if (stz != null && etz != null) {
            val sInst = ZonedDateTime.of(sd, st, ZoneId.of(stz)).toInstant()
            val eInst = ZonedDateTime.of(ed, et, ZoneId.of(etz)).toInstant()
            if (eInst.isBefore(sInst)) "Shifted end time falls before start time after time-zone adjustment." else null
        } else {
            if (LocalDateTime.of(ed, et).isBefore(LocalDateTime.of(sd, st))) {
                "Shifted end time falls before start time."
            } else {
                null
            }
        }
    }
}
