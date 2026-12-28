package app.illuc.android.ui.screens

import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.FeaturedTicketItem
import app.illuc.android.util.TripPlanningLogic
import java.time.LocalDate

enum class BookingAddOption(val label: String, val subtitle: String) {
    RESERVATION("Reservation", "Dining, tour, or general confirmation"),
    STAY("Stay", "Hotel, apartment, or lodging confirmation"),
    TRANSPORTATION("Transportation", "Flight, train, ferry, or transfer"),
    FILE_LINK("File or link", "Upload PDF/image pass or save issuer link"),
}

data class BookingAddHandlers(
    val openReservationEditor: () -> Unit,
    val openStayEditor: () -> Unit,
    val openTransportationEditor: () -> Unit,
    val openFileOrLinkEditor: () -> Unit,
)

fun dispatchBookingAddOption(option: BookingAddOption, handlers: BookingAddHandlers) {
    when (option) {
        BookingAddOption.RESERVATION -> handlers.openReservationEditor()
        BookingAddOption.STAY -> handlers.openStayEditor()
        BookingAddOption.TRANSPORTATION -> handlers.openTransportationEditor()
        BookingAddOption.FILE_LINK -> handlers.openFileOrLinkEditor()
    }
}

data class BookingTimelineEvent(
    val id: String,
    val booking: TripBooking,
    val stop: ItineraryStop?,
    val legLabel: String?,
    val title: String,
    val sortDate: String,
    val sortTime: String,
    val localDate: String?,
    val localTimeRange: String?,
    val localTimeZone: String?,
    val isPast: Boolean,
    val stay: TripStay? = null,
    val journey: TripTransport? = null,
    val segmentId: String? = null,
    val route: String? = null,
    val standalone: Boolean = false,
)

/**
 * Projects bookings into a single chronological list of events.
 * Multi-stop confirmations (such as outbound and return flights under one PNR) expand into
 * separate rows under the same confirmation with each event's own local date, time, and zone.
 */
object BookingsTimeline {
    fun buildEvents(
        bookings: List<TripBooking>,
        stopsById: Map<String, ItineraryStop>,
        tripHomeTimeZone: String?,
        today: LocalDate = LocalDate.now(),
        stays: List<TripStay> = emptyList(),
        journeys: List<TripTransport> = emptyList(),
        showUnlinked: Boolean = true,
    ): Pair<List<BookingTimelineEvent>, List<BookingTimelineEvent>> {
        val raw = mutableListOf<BookingTimelineEvent>()
        val stayIds = bookings.flatMapTo(mutableSetOf()) { it.stayIds }
        val journeyIds = bookings.flatMapTo(mutableSetOf()) { it.transportIds }
        val standalone = if (showUnlinked) {
            stays.filterNot { it.id in stayIds }.map {
                TripBooking("stay:${it.id}", it.title, BookingCategory.STAY, stayIds = listOf(it.id))
            } + journeys.filterNot { it.id in journeyIds }.map {
                TripBooking("transport:${it.id}", it.title, BookingCategory.TRANSPORT, transportIds = listOf(it.id))
            }
        } else {
            emptyList()
        }
        val standaloneIds = standalone.mapTo(mutableSetOf()) { it.id }
        val staysById = stays.associateBy { it.id }
        val journeysById = journeys.associateBy { it.id }
        for (booking in bookings + standalone) {
            val eventStart = raw.size
            for (stay in booking.stayIds.mapNotNull(staysById::get)) {
                val date = stay.checkInDate ?: stay.checkOutDate
                val end = DateTimeFormatting.parseLocalDate(stay.checkOutDate ?: date)
                val range = listOfNotNull(
                    formatEndpoint(stay.checkInDate, stay.checkInTime, stay.timeZone),
                    formatEndpoint(stay.checkOutDate, stay.checkOutTime, stay.timeZone),
                ).joinToString(" - ")
                raw += BookingTimelineEvent(
                    "${booking.id}:stay:${stay.id}", booking, null, null, stay.title,
                    date ?: "9999-99-99", stay.checkInTime ?: "99:99", date,
                    range.ifBlank { null }, null, end?.isBefore(today) == true,
                    stay = stay, route = stay.location?.address, standalone = booking.id in standaloneIds,
                )
            }
            for (journey in booking.transportIds.mapNotNull(journeysById::get)) {
                journey.segments.sortedBy { it.position }.forEachIndexed { index, segment ->
                    val date = segment.departureDate ?: segment.arrivalDate
                    val end = DateTimeFormatting.parseLocalDate(segment.arrivalDate ?: date)
                    val range = listOfNotNull(
                        formatEndpoint(segment.departureDate, segment.departureTime, segment.departureTimeZone),
                        formatEndpoint(segment.arrivalDate, segment.arrivalTime, segment.arrivalTimeZone),
                    ).joinToString(" → ")
                    val route = listOfNotNull(segment.departureLocation?.name, segment.arrivalLocation?.name)
                        .joinToString(" → ")
                    raw += BookingTimelineEvent(
                        "${booking.id}:segment:${segment.id}", booking, null,
                        if (journey.segments.size > 1) "Leg ${index + 1} of ${journey.segments.size}" else null,
                        journey.title, date ?: "9999-99-99", segment.departureTime ?: "99:99", date,
                        range.ifBlank { null }, null, end?.isBefore(today) == true,
                        journey = journey, segmentId = segment.id, route = route.ifBlank { null },
                        standalone = booking.id in standaloneIds,
                    )
                }
            }
            val linkedStops = booking.stopIds
                .mapNotNull { stopsById[it] }
                .sortedWith(
                    compareBy<ItineraryStop>(
                        { it.dayDate },
                        { it.start?.time ?: "99:99" },
                        { it.position },
                        { it.title.lowercase() },
                    ),
                )

            if (linkedStops.isEmpty() && raw.size > eventStart) continue
            if (linkedStops.size > 1) {
                linkedStops.forEachIndexed { index, stop ->
                    val legLabel = when {
                        linkedStops.size == 2 && index == 0 -> "Outbound"
                        linkedStops.size == 2 && index == 1 -> "Return"
                        else -> "Leg ${index + 1} of ${linkedStops.size}"
                    }
                    val date = stop.start?.date ?: stop.dayDate
                    val timeRange = formatLocalTimeRange(stop.start, stop.end)
                    val tz = resolveLocalZone(stop.start, stop.end, tripHomeTimeZone)
                    val endDate = stop.end?.date ?: date
                    val parsedEnd = DateTimeFormatting.parseLocalDate(endDate)
                    raw += BookingTimelineEvent(
                        id = "${booking.id}:${stop.id}",
                        booking = booking,
                        stop = stop,
                        legLabel = legLabel,
                        title = stop.title.ifBlank { booking.title },
                        sortDate = date.ifBlank { "9999-99-99" },
                        sortTime = stop.start?.time?.ifBlank { "99:99" } ?: "99:99",
                        localDate = date.takeIf { it.isNotBlank() },
                        localTimeRange = timeRange,
                        localTimeZone = tz,
                        isPast = parsedEnd != null && parsedEnd.isBefore(today),
                    )
                }
            } else {
                val singleStop = linkedStops.firstOrNull()
                val effDate = TripPlanningLogic.bookingEffectiveDate(booking, stopsById)
                val effTime = TripPlanningLogic.bookingEffectiveTime(booking, stopsById)
                val startMoment = booking.start ?: singleStop?.start
                val endMoment = booking.end ?: singleStop?.end
                val timeRange = formatLocalTimeRange(startMoment, endMoment)
                val tz = resolveLocalZone(startMoment, endMoment, tripHomeTimeZone)
                raw += BookingTimelineEvent(
                    id = booking.id,
                    booking = booking,
                    stop = singleStop,
                    legLabel = null,
                    title = booking.title,
                    sortDate = effDate ?: "9999-99-99",
                    sortTime = effTime ?: "99:99",
                    localDate = effDate,
                    localTimeRange = timeRange,
                    localTimeZone = tz,
                    isPast = TripPlanningLogic.isBookingPast(booking, stopsById, today),
                )
            }
        }

        val (past, upcoming) = raw.partition { it.isPast }
        val sortedUpcoming = upcoming.sortedWith(
            compareBy<BookingTimelineEvent>(
                { it.sortDate },
                { it.sortTime },
                { it.title.lowercase() },
                { it.id },
            ),
        )
        val sortedPast = past.sortedWith(
            compareByDescending<BookingTimelineEvent> { it.sortDate }
                .thenByDescending { it.sortTime }
                .thenBy { it.title.lowercase() },
        )
        return sortedPast to sortedUpcoming
    }

    /**
     * Returns the single timeline event id where the next relevant pass should render inline.
     * Guarantees the next pass appears inline ONCE instead of duplicating a booking row.
     */
    fun findInlineNextPassEventId(
        events: List<BookingTimelineEvent>,
        featuredTickets: List<FeaturedTicketItem>,
    ): String? {
        val lead = featuredTickets.firstOrNull() ?: return null
        val targetBookingId = lead.booking.id
        val ticket = lead.ticketState.ticket
        val targetSegmentId = lead.segmentId ?: ticket.transportSegmentId
        val targetStayId = lead.stayId ?: ticket.stayId
        if (targetSegmentId != null || targetStayId != null) {
            events.firstOrNull {
                it.booking.id == targetBookingId &&
                    ((targetSegmentId != null && it.segmentId == targetSegmentId) ||
                        (targetStayId != null && it.stay?.id == targetStayId))
            }?.let { return it.id }
        }
        val targetStopId = lead.stop?.id ?: lead.ticketState.ticket.stopId
        if (!targetStopId.isNullOrBlank()) {
            val exact = events.firstOrNull {
                it.booking.id == targetBookingId && it.stop?.id == targetStopId
            }
            if (exact != null) return exact.id
        }
        return events.firstOrNull { it.booking.id == targetBookingId }?.id
    }

    /**
     * Show the Mine filter only when there is meaningful multi-person or partial-assignment
     * filtering value (shared trip with multiple members, or tickets assigned to someone else
     * or only a subset of bookings).
     */
    fun shouldOfferMineFilter(
        tickets: List<TicketWithOfflineState>,
        members: List<TripMember>,
        currentUserId: String,
        tripMemberCount: Int,
        totalBookings: Int,
    ): Boolean {
        if (currentUserId.isBlank() || totalBookings == 0) return false
        val mineBookingIds = tickets
            .filter { TripPlanningLogic.isTicketForUser(it.ticket, currentUserId) }
            .mapTo(mutableSetOf()) { it.ticket.bookingId }
        if (mineBookingIds.isNotEmpty()) return mineBookingIds.size < totalBookings
        val hasMultipleMembers = tripMemberCount > 1 || members.size > 1
        return hasMultipleMembers && tickets.any { entry -> entry.ticket.holderIds.any { it != currentUserId } }
    }

    private fun formatEndpoint(date: String?, time: String?, zone: String?): String? =
        date?.let { listOfNotNull(DateTimeFormatting.formatMapDayPill(it), time, DateTimeFormatting.shortZoneLabel(zone)).joinToString(" ") }

    private fun formatLocalTimeRange(start: LocalMoment?, end: LocalMoment?): String? {
        val startTime = start?.time?.takeIf { it.isNotBlank() }
        val endTime = end?.time?.takeIf { it.isNotBlank() }
        return when {
            startTime != null && endTime != null -> "$startTime - $endTime"
            startTime != null -> startTime
            endTime != null -> endTime
            else -> null
        }
    }

    private fun resolveLocalZone(
        start: LocalMoment?,
        end: LocalMoment?,
        tripHomeTimeZone: String?,
    ): String? {
        val startZone = start?.timeZone?.takeIf { it.isNotBlank() }
        val endZone = end?.timeZone?.takeIf { it.isNotBlank() }
        val startLabel = DateTimeFormatting.shortZoneLabel(startZone)
        val endLabel = DateTimeFormatting.shortZoneLabel(endZone)
        return when {
            startLabel != null && endLabel != null && startZone != endZone -> "$startLabel -> $endLabel"
            startLabel != null -> startLabel
            endLabel != null -> endLabel
            else -> DateTimeFormatting.shortZoneLabel(tripHomeTimeZone)
        }
    }
}
