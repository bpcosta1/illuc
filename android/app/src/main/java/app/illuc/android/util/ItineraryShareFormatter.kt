package app.illuc.android.util

import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.TransportMode
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

enum class ItineraryShareScope {
    DAY,
    TRIP,
}

enum class ItineraryShareFormat(val label: String) {
    WHATSAPP("WhatsApp"),
    PLAIN("Plain text"),
    MARKDOWN("Markdown"),
}

data class ItineraryShareOptions(
    val includeDirections: Boolean = true,
    val includeNotes: Boolean = false,
    val includeBookingReferences: Boolean = false,
)

data class FormattedItineraryShare(
    val subject: String,
    val text: String,
    val filenameBase: String,
    val dayCount: Int,
    val itemCount: Int,
)

object ItineraryShareFormatter {

    private val icsStampFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

    private data class ShareEntry(
        val isStop: Boolean,
        val number: Int? = null,
        val time: String? = null,
        val title: String,
        val subtitle: String? = null,
        val address: String? = null,
        val directionsUrl: String? = null,
        val bookingRef: String? = null,
        val note: String? = null,
    )

    fun format(
        snapshot: TripSnapshot,
        days: List<ItineraryDay>,
        scope: ItineraryShareScope,
        dayDate: String?,
        format: ItineraryShareFormat,
        options: ItineraryShareOptions = ItineraryShareOptions(),
    ): FormattedItineraryShare {
        val targetDays = if (scope == ItineraryShareScope.DAY && !dayDate.isNullOrBlank()) {
            days.filter { it.date == dayDate }
        } else {
            days
        }

        val tripTitle = snapshot.trip.title.trim().ifEmpty { "Trip itinerary" }
        val destinationName = snapshot.trip.destination?.name?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals(tripTitle, ignoreCase = true)
        }

        val subject = if (scope == ItineraryShareScope.DAY && targetDays.size == 1) {
            val slot = targetDays.first()
            "$tripTitle - ${formatDayHeading(snapshot, slot, days.indexOf(slot).coerceAtLeast(0))}"
        } else {
            "$tripTitle - Itinerary"
        }

        val filenameBase = if (scope == ItineraryShareScope.DAY && targetDays.size == 1) {
            sanitizeFilename("$tripTitle-${targetDays.first().date}")
        } else {
            sanitizeFilename("$tripTitle-itinerary")
        }

        val blocks = mutableListOf<String>()

        val headerLines = mutableListOf<String>()
        headerLines += when (format) {
            ItineraryShareFormat.WHATSAPP -> "*$tripTitle*"
            ItineraryShareFormat.MARKDOWN -> "# $tripTitle"
            ItineraryShareFormat.PLAIN -> tripTitle
        }
        if (destinationName != null) {
            headerLines += destinationName
        }
        if (options.includeNotes) {
            snapshot.trip.description?.trim()?.takeIf { it.isNotEmpty() }?.let { headerLines += it }
        }
        blocks += headerLines.joinToString("\n")

        var totalItems = 0
        if (targetDays.isEmpty()) {
            blocks += "No planned days yet."
        } else {
            for (day in targetDays) {
                val index = days.indexOf(day).coerceAtLeast(0)
                val heading = formatDayHeading(snapshot, day, index)
                val dayLines = mutableListOf<String>()
                dayLines += when (format) {
                    ItineraryShareFormat.WHATSAPP -> "*$heading*"
                    ItineraryShareFormat.MARKDOWN -> "## $heading"
                    ItineraryShareFormat.PLAIN -> heading
                }
                if (options.includeNotes) {
                    day.notes?.trim()?.takeIf { it.isNotEmpty() }?.let { dayLines += it }
                }
                val entries = collectDayEntries(snapshot, day, options)
                totalItems += entries.size
                if (entries.isEmpty()) {
                    dayLines += "No stops planned for this day."
                } else {
                    dayLines += entries.joinToString("\n\n") { renderEntry(it, format) }
                }
                blocks += dayLines.joinToString("\n\n")
            }
        }

        return FormattedItineraryShare(
            subject = subject,
            text = blocks.joinToString("\n\n"),
            filenameBase = filenameBase,
            dayCount = targetDays.size,
            itemCount = totalItems,
        )
    }

    fun buildWhatsAppUrl(text: String): String =
        "https://wa.me/?text=${encodeUrlParam(text)}"

    fun buildMailtoUri(subject: String, body: String): String =
        "mailto:?subject=${encodeUrlParam(subject)}&body=${encodeUrlParam(body)}"

    fun buildIcs(
        snapshot: TripSnapshot,
        days: List<ItineraryDay>,
        scope: ItineraryShareScope,
        dayDate: String?,
        options: ItineraryShareOptions = ItineraryShareOptions(),
        now: Instant = Instant.now(),
    ): String {
        val targetDays = if (scope == ItineraryShareScope.DAY && !dayDate.isNullOrBlank()) {
            days.filter { it.date == dayDate }
        } else {
            days
        }
        val targetDates = targetDays.mapTo(mutableSetOf()) { it.date }
        val tripZone = snapshot.trip.homeTimeZone
        val bookings = TripPlanningLogic.effectiveBookingsForTrip(snapshot)
        val dtStamp = icsStampFormatter.format(now)

        val lines = mutableListOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//Illuc//Itinerary//EN",
            "CALSCALE:GREGORIAN",
        )
        pushIcsProp(lines, "X-WR-CALNAME", escapeIcsText(snapshot.trip.title.trim().ifEmpty { "Illuc Itinerary" }))

        fun bookingsForStop(stopId: String) = bookings.filter { stopId in it.stopIds }
        fun bookingsForStay(stayId: String) = bookings.filter { stayId in it.stayIds }
        fun bookingsForTransport(transportId: String) = bookings.filter { transportId in it.transportIds }

        for (transport in snapshot.transports) {
            if (!transport.showOnItinerary) continue
            for (seg in transport.segments.sortedBy { it.position }) {
                val startDate = seg.departureDate ?: seg.arrivalDate ?: continue
                if (startDate !in targetDates && seg.arrivalDate !in targetDates) continue
                val targetLoc = seg.departureLocation ?: seg.arrivalLocation
                val dirUrl = buildShareDirectionsUrl(targetLoc, options)
                val ref = if (options.includeBookingReferences) formatBookingRefs(bookingsForTransport(transport.id)) else null
                appendIcsEvent(
                    lines = lines,
                    uid = "transport-${seg.id}",
                    summary = transport.title,
                    startDate = startDate,
                    startTime = seg.departureTime ?: seg.arrivalTime,
                    startZone = seg.departureTimeZone ?: seg.arrivalTimeZone ?: tripZone,
                    endDate = seg.arrivalDate ?: startDate,
                    endTime = seg.arrivalTime,
                    endZone = seg.arrivalTimeZone ?: seg.departureTimeZone ?: tripZone,
                    durationMinutes = null,
                    location = formatLocationLine(transport.title, targetLoc),
                    url = dirUrl,
                    description = buildDescription(
                        dirUrl?.let { "Directions: $it" },
                        ref,
                        if (options.includeNotes) transport.notes else null,
                    ),
                    dtStamp = dtStamp,
                )
            }
        }

        for (stay in snapshot.stays) {
            val dirUrl = buildShareDirectionsUrl(stay.location, options)
            val ref = if (options.includeBookingReferences) formatBookingRefs(bookingsForStay(stay.id)) else null
            if (stay.checkInDate != null && stay.checkInDate in targetDates) {
                appendIcsEvent(
                    lines = lines,
                    uid = "stay-checkin-${stay.id}",
                    summary = "Check-in: ${stay.title}",
                    startDate = stay.checkInDate,
                    startTime = stay.checkInTime,
                    startZone = stay.timeZone ?: tripZone,
                    endDate = stay.checkInDate,
                    endTime = null,
                    endZone = stay.timeZone ?: tripZone,
                    durationMinutes = 30,
                    location = formatLocationLine(stay.title, stay.location),
                    url = dirUrl,
                    description = buildDescription(
                        dirUrl?.let { "Directions: $it" },
                        ref,
                        if (options.includeNotes) stay.notes else null,
                    ),
                    dtStamp = dtStamp,
                )
            }
            if (stay.checkOutDate != null && stay.checkOutDate in targetDates && stay.checkOutDate != stay.checkInDate) {
                appendIcsEvent(
                    lines = lines,
                    uid = "stay-checkout-${stay.id}",
                    summary = "Check-out: ${stay.title}",
                    startDate = stay.checkOutDate,
                    startTime = stay.checkOutTime,
                    startZone = stay.timeZone ?: tripZone,
                    endDate = stay.checkOutDate,
                    endTime = null,
                    endZone = stay.timeZone ?: tripZone,
                    durationMinutes = 30,
                    location = formatLocationLine(stay.title, stay.location),
                    url = dirUrl,
                    description = buildDescription(
                        dirUrl?.let { "Directions: $it" },
                        ref,
                        if (options.includeNotes) stay.notes else null,
                    ),
                    dtStamp = dtStamp,
                )
            }
        }

        for (day in targetDays) {
            for (stop in day.stops.sortedBy { it.position }) {
                val targetLoc = stop.location ?: stop.arrivalLocation
                val dirUrl = buildShareDirectionsUrl(targetLoc, options)
                val ref = if (options.includeBookingReferences) {
                    formatBookingRefs(bookingsForStop(stop.id), stop.bookings.map { it.provider to it.referenceCode })
                } else {
                    null
                }
                appendIcsEvent(
                    lines = lines,
                    uid = "stop-${stop.id}",
                    summary = stop.title,
                    startDate = stop.start?.date ?: day.date,
                    startTime = stop.start?.time,
                    startZone = stop.start?.timeZone ?: tripZone,
                    endDate = stop.end?.date ?: stop.start?.date ?: day.date,
                    endTime = stop.end?.time,
                    endZone = stop.end?.timeZone ?: stop.start?.timeZone ?: tripZone,
                    durationMinutes = stop.durationMinutes,
                    location = formatLocationLine(stop.title, stop.location, stop.arrivalLocation),
                    url = dirUrl,
                    description = buildDescription(
                        dirUrl?.let { "Directions: $it" },
                        ref,
                        if (options.includeNotes) stop.notes else null,
                    ),
                    dtStamp = dtStamp,
                )
            }
        }

        lines += "END:VCALENDAR"
        return lines.joinToString("\r\n") + "\r\n"
    }

    private fun collectDayEntries(
        snapshot: TripSnapshot,
        day: ItineraryDay,
        options: ItineraryShareOptions,
    ): List<ShareEntry> {
        val entries = mutableListOf<ShareEntry>()
        val tripZone = snapshot.trip.homeTimeZone
        val bookings = TripPlanningLogic.effectiveBookingsForTrip(snapshot)

        fun bookingsForStop(stopId: String) = bookings.filter { stopId in it.stopIds }
        fun bookingsForStay(stayId: String) = bookings.filter { stayId in it.stayIds }
        fun bookingsForTransport(transportId: String) = bookings.filter { transportId in it.transportIds }

        val origin = TripEventPlanning.resolveDayOrigin(snapshot, day.date)
        val isArrivalOrigin = origin.key?.startsWith("arrival:") == true
        if (!origin.label.isNullOrBlank() && !isArrivalOrigin) {
            entries += ShareEntry(
                isStop = false,
                title = "Starting from ${origin.label}",
                address = formatLocationLine(origin.label, origin.location),
                directionsUrl = buildShareDirectionsUrl(origin.location, options),
            )
        }

        val arrivals = TripEventPlanning.arrivals(snapshot, day.date)
        for ((journey, segment) in arrivals) {
            val modeLabel = formatTransportMode(segment.mode ?: journey.mode, segment.customModeLabel ?: journey.customModeLabel)
            val carrier = listOfNotNull(segment.carrier?.takeIf { it.isNotBlank() }, segment.serviceNumber?.takeIf { it.isNotBlank() }).joinToString(" ")
            val depName = segment.departureLocation?.name?.takeIf { it.isNotBlank() }
            val arrName = segment.arrivalLocation?.name?.takeIf { it.isNotBlank() }
            val route = if (depName != null && arrName != null) "$depName -> $arrName" else null
            val arrTime = formatTimeWithZone(segment.arrivalTime, segment.arrivalTimeZone, tripZone)
            entries += ShareEntry(
                isStop = false,
                time = arrTime?.let { "Arrives $it" } ?: "Arrival",
                title = journey.title,
                subtitle = listOfNotNull(modeLabel, carrier.ifBlank { null }, route).joinToString(" · ").ifBlank { null },
                address = formatLocationLine(journey.title, segment.arrivalLocation),
                directionsUrl = buildShareDirectionsUrl(segment.arrivalLocation, options),
                bookingRef = if (options.includeBookingReferences) formatBookingRefs(bookingsForTransport(journey.id)) else null,
                note = if (options.includeNotes) journey.notes?.trim()?.takeIf { it.isNotEmpty() } else null,
            )
        }

        val extras = TripPlanningLogic.buildDayExtras(snapshot, day.date)
        for (arrival in extras.arrivals) {
            val arrTime = formatTimeWithZone(arrival.end?.time, arrival.end?.timeZone, tripZone)
            entries += ShareEntry(
                isStop = false,
                time = arrTime?.let { "Arrives $it" } ?: "Arrival",
                title = arrival.title,
                address = formatLocationLine(arrival.title, arrival.arrivalLocation),
                directionsUrl = buildShareDirectionsUrl(arrival.arrivalLocation, options),
                bookingRef = if (options.includeBookingReferences) {
                    formatBookingRefs(bookingsForStop(arrival.id), arrival.bookings.map { it.provider to it.referenceCode })
                } else {
                    null
                },
                note = if (options.includeNotes) arrival.notes?.trim()?.takeIf { it.isNotEmpty() } else null,
            )
        }

        for (checkout in extras.checkouts) {
            val outTime = formatTimeWithZone(checkout.end?.time, checkout.end?.timeZone, tripZone)
            entries += ShareEntry(
                isStop = false,
                time = outTime?.let { "Check-out $it" } ?: "Check-out",
                title = checkout.title,
                address = formatLocationLine(checkout.title, checkout.location),
                directionsUrl = buildShareDirectionsUrl(checkout.location, options),
                bookingRef = if (options.includeBookingReferences) {
                    formatBookingRefs(bookingsForStop(checkout.id), checkout.bookings.map { it.provider to it.referenceCode })
                } else {
                    null
                },
                note = if (options.includeNotes) checkout.notes?.trim()?.takeIf { it.isNotEmpty() } else null,
            )
        }

        snapshot.stays
            .filter { stay ->
                stay.checkOutDate == day.date &&
                    ((stay.checkInDate != null && stay.checkOutDate > stay.checkInDate) ||
                        (stay.checkInDate == stay.checkOutDate && !stay.checkOutTime.isNullOrBlank()))
            }
            .sortedWith(compareBy({ it.checkOutTime ?: "99:99" }, { it.title }))
            .forEach { stay ->
                val time = formatTimeWithZone(stay.checkOutTime, stay.timeZone, tripZone)
                entries += ShareEntry(
                    isStop = false,
                    time = time?.let { "Check-out $it" } ?: "Check-out",
                    title = stay.title,
                    address = formatLocationLine(stay.title, stay.location),
                    directionsUrl = buildShareDirectionsUrl(stay.location, options),
                    bookingRef = if (options.includeBookingReferences) formatBookingRefs(bookingsForStay(stay.id)) else null,
                    note = if (options.includeNotes) stay.notes?.trim()?.takeIf { it.isNotEmpty() } else null,
                )
            }

        TripEventPlanning.visibleSegments(snapshot)
            .filter { it.segment.departureDate == day.date }
            .sortedWith(compareBy({ it.segment.departureTime ?: "99:99" }, { it.journey.title }))
            .forEach { (journey, segment) ->
                val ordered = journey.segments.sortedBy { it.position }
                val legIndex = ordered.indexOfFirst { it.id == segment.id }
                val legLabel = if (ordered.size > 1 && legIndex >= 0) "Leg ${legIndex + 1}/${ordered.size}" else null
                val modeLabel = formatTransportMode(segment.mode ?: journey.mode, segment.customModeLabel ?: journey.customModeLabel)
                val carrier = listOfNotNull(segment.carrier?.takeIf { it.isNotBlank() }, segment.serviceNumber?.takeIf { it.isNotBlank() }).joinToString(" ")
                val depName = segment.departureLocation?.name?.takeIf { it.isNotBlank() }
                val arrName = segment.arrivalLocation?.name?.takeIf { it.isNotBlank() }
                val route = when {
                    depName != null && arrName != null -> "$depName -> $arrName"
                    else -> arrName ?: depName
                }
                val depTime = formatTimeWithZone(segment.departureTime, segment.departureTimeZone, tripZone)
                val arrTime = formatTimeWithZone(segment.arrivalTime, segment.arrivalTimeZone, tripZone)
                val depLocalDate = DateTimeFormatting.parseLocalDate(segment.departureDate)
                val arrLocalDate = DateTimeFormatting.parseLocalDate(segment.arrivalDate)
                val dayDelta = if (depLocalDate != null && arrLocalDate != null) {
                    ChronoUnit.DAYS.between(depLocalDate, arrLocalDate).toInt()
                } else {
                    0
                }
                val offset = if (dayDelta > 0) " (+${dayDelta}d)" else ""
                val timeText = when {
                    depTime != null && arrTime != null -> "$depTime - $arrTime$offset"
                    depTime != null -> depTime
                    arrTime != null -> arrTime
                    else -> null
                }
                val targetLoc = segment.departureLocation ?: segment.arrivalLocation
                entries += ShareEntry(
                    isStop = false,
                    time = timeText,
                    title = journey.title,
                    subtitle = listOfNotNull(modeLabel, carrier.ifBlank { null }, route, legLabel).joinToString(" · ").ifBlank { null },
                    address = formatLocationLine(journey.title, targetLoc),
                    directionsUrl = buildShareDirectionsUrl(targetLoc, options),
                    bookingRef = if (options.includeBookingReferences) formatBookingRefs(bookingsForTransport(journey.id)) else null,
                    note = if (options.includeNotes) journey.notes?.trim()?.takeIf { it.isNotEmpty() } else null,
                )
            }

        snapshot.stays
            .filter { it.checkInDate == day.date }
            .sortedWith(compareBy({ it.checkInTime ?: "99:99" }, { it.title }))
            .forEach { stay ->
                val time = formatTimeWithZone(stay.checkInTime, stay.timeZone, tripZone)
                val nights = formatStayNights(stay.checkInDate, stay.checkOutDate)
                entries += ShareEntry(
                    isStop = false,
                    time = time?.let { "Check-in $it" } ?: "Check-in",
                    title = stay.title,
                    subtitle = nights,
                    address = formatLocationLine(stay.title, stay.location),
                    directionsUrl = buildShareDirectionsUrl(stay.location, options),
                    bookingRef = if (options.includeBookingReferences) formatBookingRefs(bookingsForStay(stay.id)) else null,
                    note = if (options.includeNotes) stay.notes?.trim()?.takeIf { it.isNotEmpty() } else null,
                )
            }

        day.stops.sortedBy { it.position }.forEachIndexed { index, stop ->
            val targetLoc = stop.location ?: stop.arrivalLocation
            entries += ShareEntry(
                isStop = true,
                number = index + 1,
                time = formatStopTime(day.date, stop, tripZone),
                title = stop.title,
                address = formatLocationLine(stop.title, stop.location, stop.arrivalLocation),
                directionsUrl = buildShareDirectionsUrl(targetLoc, options),
                bookingRef = if (options.includeBookingReferences) {
                    formatBookingRefs(bookingsForStop(stop.id), stop.bookings.map { it.provider to it.referenceCode })
                } else {
                    null
                },
                note = if (options.includeNotes) stop.notes?.trim()?.takeIf { it.isNotEmpty() } else null,
            )
        }

        return entries
    }

    private fun renderEntry(entry: ShareEntry, format: ItineraryShareFormat): String {
        val lines = mutableListOf<String>()
        val prefix = if (entry.isStop && entry.number != null) "${entry.number}. " else "- "
        val titleText = when (format) {
            ItineraryShareFormat.WHATSAPP -> "*${entry.title}*"
            ItineraryShareFormat.MARKDOWN -> "**${entry.title}**"
            ItineraryShareFormat.PLAIN -> entry.title
        }
        lines += if (!entry.time.isNullOrBlank()) "$prefix${entry.time} - $titleText" else "$prefix$titleText"
        val indent = "   "
        entry.subtitle?.takeIf { it.isNotBlank() }?.let { lines += "$indent$it" }
        entry.address?.takeIf { it.isNotBlank() }?.let { lines += "$indent$it" }
        entry.directionsUrl?.takeIf { it.isNotBlank() }?.let { url ->
            lines += if (format == ItineraryShareFormat.MARKDOWN) {
                "${indent}[Directions]($url)"
            } else {
                "${indent}Directions: $url"
            }
        }
        entry.bookingRef?.takeIf { it.isNotBlank() }?.let { lines += "$indent$it" }
        entry.note?.takeIf { it.isNotBlank() }?.let { lines += "${indent}Note: $it" }
        return lines.joinToString("\n")
    }

    private fun formatDayHeading(snapshot: TripSnapshot, day: ItineraryDay, fallbackIndex: Int): String {
        val longDate = DateTimeFormatting.formatFullDayHeader(day.date) ?: day.date
        val tripStart = DateTimeFormatting.parseLocalDate(snapshot.trip.startDate)
        val tripEnd = DateTimeFormatting.parseLocalDate(snapshot.trip.endDate)
        val current = DateTimeFormatting.parseLocalDate(day.date)
        val dayNumber = if (tripStart != null && current != null && !current.isBefore(tripStart) && (tripEnd == null || !current.isAfter(tripEnd))) {
            ChronoUnit.DAYS.between(tripStart, current).toInt() + 1
        } else {
            fallbackIndex + 1
        }
        val title = day.title?.trim()?.takeIf { it.isNotEmpty() }
        return if (title != null) "Day $dayNumber - $longDate: $title" else "Day $dayNumber - $longDate"
    }

    private fun formatStopTime(dayDate: String, stop: ItineraryStop, tripZone: String?): String? {
        val start = stop.start
        val end = stop.end
        val startText = formatTimeWithZone(start?.time, start?.timeZone, tripZone)
        val endText = formatTimeWithZone(end?.time, end?.timeZone, tripZone)
        if (start != null && end != null && startText != null && endText != null) {
            val sDate = DateTimeFormatting.parseLocalDate(start.date)
            val eDate = DateTimeFormatting.parseLocalDate(end.date)
            val delta = if (sDate != null && eDate != null) ChronoUnit.DAYS.between(sDate, eDate).toInt() else 0
            val offset = when {
                delta > 0 -> " (+$delta ${if (delta == 1) "day" else "days"})"
                delta < 0 -> " ($delta ${if (delta == -1) "day" else "days"})"
                else -> ""
            }
            return "$startText - $endText$offset"
        }
        if (startText != null) {
            val dur = stop.durationMinutes?.takeIf { it > 0 }?.let { formatMinutes(it) }
            return if (dur != null) "$startText ($dur)" else startText
        }
        if (endText != null) {
            return "Until $endText"
        }
        return null
    }

    private fun formatTimeWithZone(time: String?, zone: String?, tripZone: String?): String? {
        val clean = time?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val zoneDiff = !zone.isNullOrBlank() && zone != tripZone
        val zoneLabel = if (zoneDiff) DateTimeFormatting.shortZoneLabel(zone) else null
        return if (zoneLabel != null) "$clean $zoneLabel" else clean
    }

    private fun formatMinutes(minutes: Int): String {
        val hours = minutes / 60
        val rem = minutes % 60
        return when {
            hours == 0 -> "${rem}m"
            rem == 0 -> "${hours}h"
            else -> "${hours}h ${rem}m"
        }
    }

    private fun formatStayNights(checkInDate: String?, checkOutDate: String?): String? {
        val start = DateTimeFormatting.parseLocalDate(checkInDate) ?: return null
        val end = DateTimeFormatting.parseLocalDate(checkOutDate) ?: return null
        val nights = ChronoUnit.DAYS.between(start, end)
        if (nights <= 0) return null
        return "$nights ${if (nights == 1L) "night" else "nights"}"
    }

    private fun formatTransportMode(mode: TransportMode, customLabel: String?): String =
        if (mode == TransportMode.CUSTOM && !customLabel.isNullOrBlank()) customLabel.trim() else mode.label

    private fun formatLocationLine(
        title: String,
        location: PlaceLocation? = null,
        arrivalLocation: PlaceLocation? = null,
    ): String? {
        if (location != null && arrivalLocation != null) {
            val dep = location.name.trim().ifEmpty { location.address?.trim().orEmpty() }
            val arr = arrivalLocation.name.trim().ifEmpty { arrivalLocation.address?.trim().orEmpty() }
            if (dep.isNotEmpty() && arr.isNotEmpty()) return "$dep -> $arr"
        }
        val target = location ?: arrivalLocation ?: return null
        val address = target.address?.trim()?.takeIf { it.isNotEmpty() }
        val name = target.name.trim().takeIf { it.isNotEmpty() }
        val titleTrim = title.trim()
        if (address != null) {
            if (name != null && !name.equals(titleTrim, ignoreCase = true) && !address.contains(name, ignoreCase = true)) {
                return "$name, $address"
            }
            return address
        }
        if (name != null && !name.equals(titleTrim, ignoreCase = true)) {
            return name
        }
        return null
    }

    private fun buildShareDirectionsUrl(
        location: PlaceLocation?,
        options: ItineraryShareOptions,
    ): String? {
        if (!options.includeDirections || location == null) return null
        val destQuery = locationQuery(location) ?: return null
        return "https://www.google.com/maps/dir/?api=1&destination=${encodeUrlParam(destQuery)}&travelmode=walking"
    }

    private fun locationQuery(location: PlaceLocation): String? {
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

    private fun formatBookingRefs(
        bookings: List<TripBooking>,
        legacyRefs: List<Pair<String?, String?>> = emptyList(),
    ): String? {
        val parts = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        fun addRef(provider: String?, code: String?) {
            val cleanCode = code?.trim()?.takeIf { it.isNotEmpty() } ?: return
            if (!seen.add(cleanCode.lowercase())) return
            val cleanProvider = provider?.trim()?.takeIf { it.isNotEmpty() }
            parts += if (cleanProvider != null) "$cleanProvider $cleanCode" else cleanCode
        }
        bookings.forEach { addRef(it.provider, it.referenceCode) }
        legacyRefs.forEach { (provider, code) -> addRef(provider, code) }
        return if (parts.isEmpty()) null else "Ref: ${parts.joinToString(", ")}"
    }

    private fun sanitizeFilename(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(64)
            .ifEmpty { "illuc-itinerary" }

    private fun encodeUrlParam(raw: String): String =
        URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun escapeIcsText(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("\r\n", "\\n")
            .replace("\r", "\\n")
            .replace("\n", "\\n")
            .replace(";", "\\;")
            .replace(",", "\\,")

    private fun pushIcsProp(lines: MutableList<String>, key: String, value: String) {
        val full = "$key:$value"
        if (full.length <= 75) {
            lines += full
            return
        }
        var remaining = full
        var first = true
        while (remaining.isNotEmpty()) {
            val limit = if (first) 75 else 74
            val chunk = remaining.take(limit)
            lines += if (first) chunk else " $chunk"
            remaining = remaining.drop(chunk.length)
            first = false
        }
    }

    private fun formatIcsDate(date: LocalDate): String =
        "%04d%02d%02d".format(date.year, date.monthValue, date.dayOfMonth)

    private fun formatIcsDateTime(date: LocalDate, time: LocalTime): String =
        "%04d%02d%02dT%02d%02d00".format(date.year, date.monthValue, date.dayOfMonth, time.hour, time.minute)

    private fun buildDescription(vararg parts: String?): String? {
        val cleaned = parts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
        return if (cleaned.isEmpty()) null else cleaned.joinToString("\n")
    }

    private fun appendIcsEvent(
        lines: MutableList<String>,
        uid: String,
        summary: String,
        startDate: String,
        startTime: String?,
        startZone: String?,
        endDate: String?,
        endTime: String?,
        endZone: String?,
        durationMinutes: Int?,
        location: String?,
        url: String?,
        description: String?,
        dtStamp: String,
    ) {
        val parsedStartDate = DateTimeFormatting.parseLocalDate(startDate) ?: return
        val parsedStartTime = DateTimeFormatting.parseLocalTime(startTime)

        lines += "BEGIN:VEVENT"
        pushIcsProp(lines, "UID", "$uid@illuc")
        pushIcsProp(lines, "DTSTAMP", dtStamp)

        if (parsedStartTime != null) {
            val validStartTz = startZone?.takeIf { DateTimeFormatting.isValidTimeZone(it) }
            pushIcsProp(
                lines,
                if (validStartTz != null) "DTSTART;TZID=$validStartTz" else "DTSTART",
                formatIcsDateTime(parsedStartDate, parsedStartTime),
            )
            val parsedEndDate = DateTimeFormatting.parseLocalDate(endDate) ?: parsedStartDate
            val parsedEndTime = DateTimeFormatting.parseLocalTime(endTime)
            val (resolvedEndDate, resolvedEndTime) = if (parsedEndTime != null) {
                parsedEndDate to parsedEndTime
            } else {
                val mins = (durationMinutes?.takeIf { it > 0 } ?: 60).toLong()
                val endDateTime = parsedStartDate.atTime(parsedStartTime).plusMinutes(mins)
                endDateTime.toLocalDate() to endDateTime.toLocalTime()
            }
            val validEndTz = endZone?.takeIf { DateTimeFormatting.isValidTimeZone(it) } ?: validStartTz
            pushIcsProp(
                lines,
                if (validEndTz != null) "DTEND;TZID=$validEndTz" else "DTEND",
                formatIcsDateTime(resolvedEndDate, resolvedEndTime),
            )
        } else {
            pushIcsProp(lines, "DTSTART;VALUE=DATE", formatIcsDate(parsedStartDate))
            val parsedEndDate = DateTimeFormatting.parseLocalDate(endDate) ?: parsedStartDate
            pushIcsProp(lines, "DTEND;VALUE=DATE", formatIcsDate(parsedEndDate.plusDays(1)))
        }

        pushIcsProp(lines, "SUMMARY", escapeIcsText(summary))
        location?.takeIf { it.isNotBlank() }?.let { pushIcsProp(lines, "LOCATION", escapeIcsText(it)) }
        url?.takeIf { it.isNotBlank() }?.let { pushIcsProp(lines, "URL", it) }
        description?.takeIf { it.isNotBlank() }?.let { pushIcsProp(lines, "DESCRIPTION", escapeIcsText(it)) }
        lines += "END:VEVENT"
    }
}
