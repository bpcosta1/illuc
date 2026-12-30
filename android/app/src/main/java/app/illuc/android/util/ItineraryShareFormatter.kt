package app.illuc.android.util

import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.TransportMode
import app.illuc.android.data.model.TripSnapshot
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class ItineraryShareScope {
    DAY,
    TRIP,
}

enum class RedactedEntryKind {
    ORIGIN,
    EVENT,
    STOP,
}

data class RedactedDayEntry(
    val kind: RedactedEntryKind,
    val badge: String,
    val number: Int? = null,
    val time: String? = null,
    val title: String,
    val subtitle: String? = null,
    val address: String? = null,
    val directionsUrl: String? = null,
)

data class RedactedShareDay(
    val date: String,
    val dayNumber: Int,
    val longDate: String,
    val title: String?,
    val stopCount: Int,
    val entries: List<RedactedDayEntry>,
)

data class RedactedItineraryDocument(
    val tripTitle: String,
    val destination: String?,
    val scope: ItineraryShareScope,
    val dateBadge: String,
    val subject: String,
    val shareMessage: String,
    val filename: String,
    val totalStops: Int,
    val days: List<RedactedShareDay>,
)

object ItineraryShareFormatter {

    private const val PAGE_W = 595.28
    private const val PAGE_H = 841.89
    private const val MARGIN_X = 46.0
    private const val MARGIN_TOP = 46.0
    private const val MARGIN_BOTTOM = 54.0
    private const val CONTENT_W = PAGE_W - MARGIN_X * 2

    private val winAnsiExtras = mapOf(
        0x20AC to 0x80,
        0x201A to 0x82,
        0x0192 to 0x83,
        0x201E to 0x84,
        0x2026 to 0x85,
        0x2020 to 0x86,
        0x2021 to 0x87,
        0x02C6 to 0x88,
        0x2030 to 0x89,
        0x0160 to 0x8A,
        0x2039 to 0x8B,
        0x0152 to 0x8C,
        0x017D to 0x8E,
        0x2018 to 0x91,
        0x2019 to 0x92,
        0x201C to 0x93,
        0x201D to 0x94,
        0x2022 to 0x95,
        0x2013 to 0x96,
        0x2014 to 0x97,
        0x02DC to 0x98,
        0x2122 to 0x99,
        0x0161 to 0x9A,
        0x203A to 0x9B,
        0x0153 to 0x9C,
        0x017E to 0x9E,
        0x0178 to 0x9F,
    )

    private data class PdfLinkAnnot(
        val x1: Double,
        val y1: Double,
        val x2: Double,
        val y2: Double,
        val uri: String,
    )

    private class PdfPageBuilder {
        val ops = mutableListOf<String>()
        val links = mutableListOf<PdfLinkAnnot>()
    }

    /**
     * Builds a privacy-redacted itinerary document ready for PDF generation and sharing.
     * Always excludes booking references, private notes, hidden transports, and tickets.
     */
    fun buildDocument(
        snapshot: TripSnapshot,
        days: List<ItineraryDay>,
        scope: ItineraryShareScope,
        dayDate: String?,
    ): RedactedItineraryDocument {
        val targetDays = if (scope == ItineraryShareScope.DAY && !dayDate.isNullOrBlank()) {
            days.filter { it.date == dayDate }
        } else {
            days
        }

        val tripTitle = snapshot.trip.title.trim().ifEmpty { "Trip itinerary" }
        val destination = snapshot.trip.destination?.name?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals(tripTitle, ignoreCase = true)
        }

        val tripStart = DateTimeFormatting.parseLocalDate(snapshot.trip.startDate)
        val tripEnd = DateTimeFormatting.parseLocalDate(snapshot.trip.endDate)

        val redactedDays = targetDays.map { day ->
            val idx = days.indexOf(day).coerceAtLeast(0)
            val current = DateTimeFormatting.parseLocalDate(day.date)
            val dayNumber = if (tripStart != null && current != null && !current.isBefore(tripStart) && (tripEnd == null || !current.isAfter(tripEnd))) {
                ChronoUnit.DAYS.between(tripStart, current).toInt() + 1
            } else {
                idx + 1
            }
            RedactedShareDay(
                date = day.date,
                dayNumber = dayNumber,
                longDate = DateTimeFormatting.formatFullDayHeader(day.date) ?: day.date,
                title = day.title?.trim()?.takeIf { it.isNotEmpty() },
                stopCount = day.stops.size,
                entries = collectRedactedEntries(snapshot, day),
            )
        }

        val totalStops = redactedDays.sumOf { it.stopCount }
        val dateBadge = when {
            redactedDays.size == 1 -> redactedDays.first().longDate
            redactedDays.size > 1 -> "${redactedDays.first().longDate} - ${redactedDays.last().longDate}"
            else -> "Itinerary"
        }

        val singleDay = if (scope == ItineraryShareScope.DAY && redactedDays.size == 1) redactedDays.first() else null
        val subject = if (singleDay != null) {
            "$tripTitle - Day ${singleDay.dayNumber} (${singleDay.longDate})"
        } else {
            "$tripTitle - Itinerary"
        }
        val shareMessage = if (singleDay != null) {
            "Here is the itinerary PDF for Day ${singleDay.dayNumber} (${singleDay.longDate}) of $tripTitle."
        } else {
            "Here is the itinerary PDF for $tripTitle."
        }
        val filename = if (singleDay != null) {
            "${sanitizeFilename("$tripTitle-day-${singleDay.dayNumber}-${singleDay.date}")}.pdf"
        } else {
            "${sanitizeFilename("$tripTitle-itinerary")}.pdf"
        }

        return RedactedItineraryDocument(
            tripTitle = tripTitle,
            destination = destination,
            scope = if (singleDay != null) ItineraryShareScope.DAY else ItineraryShareScope.TRIP,
            dateBadge = dateBadge,
            subject = subject,
            shareMessage = shareMessage,
            filename = filename,
            totalStops = totalStops,
            days = redactedDays,
        )
    }

    fun generatePdfBytes(doc: RedactedItineraryDocument): ByteArray {
        val pages = mutableListOf<PdfPageBuilder>()
        var page = PdfPageBuilder()
        pages += page
        var y = MARGIN_TOP

        fun startNewPage(continuationTitle: String) {
            page = PdfPageBuilder()
            pages += page
            y = MARGIN_TOP
            drawIllucLogoMark(page.ops, MARGIN_X, y - 2.0, 14.0)
            drawText(page.ops, doc.tripTitle, MARGIN_X + 20.0, y + 8.5, 9.5, 17, 17, 17, bold = true)
            val rightW = estimateTextWidth(continuationTitle, 8.5, bold = false)
            drawText(page.ops, continuationTitle, PAGE_W - MARGIN_X - rightW, y + 8.5, 8.5, 113, 113, 122, bold = false)
            y += 20.0
            drawLine(page.ops, MARGIN_X, y, PAGE_W - MARGIN_X, y, 228, 228, 231, 0.75)
            y += 18.0
        }

        fun ensureSpace(neededHeight: Double, continuationTitle: String) {
            if (y + neededHeight > PAGE_H - MARGIN_BOTTOM) {
                startNewPage(continuationTitle)
            }
        }

        // Masthead
        drawIllucLogoMark(page.ops, MARGIN_X, y, 24.0)
        drawText(page.ops, "Illuc", MARGIN_X + 32.0, y + 11.5, 11.5, 17, 17, 17, bold = true)
        drawText(page.ops, "SHARED ITINERARY", MARGIN_X + 32.0, y + 21.5, 7.0, 113, 113, 122, bold = true)

        val badgeTextW = estimateTextWidth(doc.dateBadge, 8.5, bold = true)
        val badgeW = badgeTextW + 20.0
        drawRoundedRect(
            page.ops,
            PAGE_W - MARGIN_X - badgeW,
            y + 2.0,
            badgeW,
            20.0,
            10.0,
            fill = intArrayOf(244, 244, 245),
            stroke = intArrayOf(228, 228, 231),
            strokeWidth = 0.6,
        )
        drawText(page.ops, doc.dateBadge, PAGE_W - MARGIN_X - badgeW + 10.0, y + 15.0, 8.5, 24, 24, 27, bold = true)

        y += 46.0

        val titleLines = wrapText(doc.tripTitle, CONTENT_W, 22.0, bold = true)
        for (line in titleLines) {
            drawText(page.ops, line, MARGIN_X, y + 18.0, 22.0, 17, 17, 17, bold = true)
            y += 26.0
        }

        if (doc.destination != null) {
            drawText(page.ops, doc.destination, MARGIN_X, y + 11.0, 10.5, 82, 82, 91, bold = false)
            y += 18.0
        }

        y += 8.0
        drawLine(page.ops, MARGIN_X, y, PAGE_W - MARGIN_X, y, 228, 228, 231, 0.75)
        drawLine(page.ops, MARGIN_X, y, MARGIN_X + 42.0, y, 17, 17, 17, 2.0)
        y += 22.0

        if (doc.days.isEmpty()) {
            drawText(page.ops, "No planned days yet.", MARGIN_X, y + 12.0, 10.5, 113, 113, 122, bold = false)
        }

        doc.days.forEachIndexed { dayIdx, day ->
            val dayContLabel = "Day ${day.dayNumber} · ${day.longDate}"
            if (dayIdx > 0) {
                y += 10.0
                ensureSpace(76.0, dayContLabel)
                drawLine(page.ops, MARGIN_X, y, PAGE_W - MARGIN_X, y, 228, 228, 231, 0.75)
                y += 18.0
            } else {
                ensureSpace(64.0, dayContLabel)
            }

            val dayPillText = "DAY ${day.dayNumber}"
            val dayPillW = estimateTextWidth(dayPillText, 7.5, bold = true) + 16.0
            drawRoundedRect(page.ops, MARGIN_X, y, dayPillW, 18.0, 9.0, fill = intArrayOf(17, 17, 17))
            drawText(page.ops, dayPillText, MARGIN_X + 8.0, y + 12.0, 7.5, 255, 255, 255, bold = true)

            val headingText = if (day.title != null) "${day.longDate}  ·  ${day.title}" else day.longDate
            val stopLabel = if (day.stopCount == 1) "1 stop" else "${day.stopCount} stops"
            val stopLabelW = estimateTextWidth(stopLabel, 8.5, bold = false)
            val maxHeadingW = CONTENT_W - dayPillW - stopLabelW - 22.0
            val headingLines = wrapText(headingText, maxHeadingW, 12.5, bold = true)
            drawText(page.ops, headingLines.firstOrNull() ?: headingText, MARGIN_X + dayPillW + 10.0, y + 13.0, 12.5, 17, 17, 17, bold = true)
            drawText(page.ops, stopLabel, PAGE_W - MARGIN_X - stopLabelW, y + 12.5, 8.5, 113, 113, 122, bold = false)

            y += 22.0
            for (h in 1 until headingLines.size) {
                drawText(page.ops, headingLines[h], MARGIN_X + dayPillW + 10.0, y + 10.0, 12.5, 17, 17, 17, bold = true)
                y += 16.0
            }
            y += 8.0

            if (day.entries.isEmpty()) {
                drawRoundedRect(page.ops, MARGIN_X, y, CONTENT_W, 38.0, 8.0, fill = intArrayOf(250, 250, 250), stroke = intArrayOf(228, 228, 231), strokeWidth = 0.6)
                drawText(page.ops, "No stops planned for this day.", MARGIN_X + 14.0, y + 22.0, 9.5, 113, 113, 122, bold = false)
                y += 48.0
                return@forEachIndexed
            }

            val eventEntries = day.entries.filter { it.kind != RedactedEntryKind.STOP }
            val stopEntries = day.entries.filter { it.kind == RedactedEntryKind.STOP }

            for (entry in eventEntries) {
                val innerW = CONTENT_W - 28.0
                val titleLinesEvent = wrapText(entry.title, innerW, 10.5, bold = true)
                val subLines = entry.subtitle?.let { wrapText(it, innerW, 8.8, bold = false) }.orEmpty()
                val addrLines = entry.address?.let { wrapText(it, innerW, 8.8, bold = false) }.orEmpty()

                var cardH = 10.0 + 13.0
                cardH += titleLinesEvent.size * 14.0
                if (subLines.isNotEmpty()) cardH += 2.0 + subLines.size * 12.0
                if (addrLines.isNotEmpty()) cardH += 2.0 + addrLines.size * 12.0
                if (entry.directionsUrl != null) cardH += 16.0
                cardH += 10.0

                ensureSpace(cardH + 10.0, dayContLabel)

                drawRoundedRect(page.ops, MARGIN_X, y, CONTENT_W, cardH, 8.0, fill = intArrayOf(248, 248, 250), stroke = intArrayOf(228, 228, 231), strokeWidth = 0.65)

                var cy = y + 10.0
                drawText(page.ops, entry.badge, MARGIN_X + 14.0, cy + 8.0, 7.5, 82, 82, 91, bold = true)
                if (entry.time != null) {
                    val timeW = estimateTextWidth(entry.time, 8.5, bold = true)
                    drawText(page.ops, entry.time, MARGIN_X + CONTENT_W - 14.0 - timeW, cy + 8.5, 8.5, 17, 17, 17, bold = true)
                }
                cy += 14.0

                for (line in titleLinesEvent) {
                    drawText(page.ops, line, MARGIN_X + 14.0, cy + 10.0, 10.5, 17, 17, 17, bold = true)
                    cy += 14.0
                }
                if (subLines.isNotEmpty()) {
                    cy += 2.0
                    for (line in subLines) {
                        drawText(page.ops, line, MARGIN_X + 14.0, cy + 8.5, 8.8, 82, 82, 91, bold = false)
                        cy += 12.0
                    }
                }
                if (addrLines.isNotEmpty()) {
                    cy += 2.0
                    for (line in addrLines) {
                        drawText(page.ops, line, MARGIN_X + 14.0, cy + 8.5, 8.8, 113, 113, 122, bold = false)
                        cy += 12.0
                    }
                }
                if (entry.directionsUrl != null) {
                    cy += 4.0
                    addClickableLink(page, "Open in Google Maps ->", entry.directionsUrl, MARGIN_X + 14.0, cy + 9.0, 8.5)
                }

                y += cardH + 9.0
            }

            if (eventEntries.isNotEmpty() && stopEntries.isNotEmpty()) {
                y += 4.0
            }

            stopEntries.forEachIndexed { idx, stop ->
                val pinColW = 32.0
                val bodyX = MARGIN_X + pinColW
                val bodyW = CONTENT_W - pinColW

                val titleLinesStop = wrapText(stop.title, bodyW, 11.5, bold = true)
                val addrLines = stop.address?.let { wrapText(it, bodyW, 9.2, bold = false) }.orEmpty()

                var blockH = 0.0
                if (stop.time != null) blockH += 14.0
                blockH += titleLinesStop.size * 15.0
                if (addrLines.isNotEmpty()) blockH += 3.0 + addrLines.size * 13.0
                if (stop.directionsUrl != null) blockH += 17.0
                blockH = maxOf(blockH, 24.0)

                val isLast = idx == stopEntries.lastIndex
                val spacingAfter = if (isLast) 8.0 else 16.0

                ensureSpace(blockH + spacingAfter, dayContLabel)

                val pinCenterX = MARGIN_X + 10.0
                val pinCenterY = y + 10.0

                if (!isLast) {
                    drawLine(page.ops, pinCenterX, pinCenterY + 12.0, pinCenterX, y + blockH + spacingAfter - 2.0, 228, 228, 231, 1.1)
                }

                drawCircle(page.ops, pinCenterX, pinCenterY, 10.0, 17, 17, 17)
                val numStr = (stop.number ?: (idx + 1)).toString()
                val numW = estimateTextWidth(numStr, 8.8, bold = true)
                drawText(page.ops, numStr, pinCenterX - numW / 2.0, pinCenterY + 3.2, 8.8, 255, 255, 255, bold = true)

                var sy = y
                if (stop.time != null) {
                    drawText(page.ops, stop.time, bodyX, sy + 9.5, 9.0, 82, 82, 91, bold = true)
                    sy += 14.0
                }
                for (line in titleLinesStop) {
                    drawText(page.ops, line, bodyX, sy + 11.5, 11.5, 17, 17, 17, bold = true)
                    sy += 15.0
                }
                if (addrLines.isNotEmpty()) {
                    sy += 3.0
                    for (line in addrLines) {
                        drawText(page.ops, line, bodyX, sy + 9.0, 9.2, 82, 82, 91, bold = false)
                        sy += 13.0
                    }
                }
                if (stop.directionsUrl != null) {
                    sy += 4.0
                    addClickableLink(page, "Open in Google Maps ->", stop.directionsUrl, bodyX, sy + 9.5, 8.8)
                }

                y += blockH + spacingAfter
            }
        }

        val totalPages = pages.size
        pages.forEachIndexed { idx, p ->
            drawLine(p.ops, MARGIN_X, PAGE_H - 36.0, PAGE_W - MARGIN_X, PAGE_H - 36.0, 228, 228, 231, 0.6)
            drawText(
                p.ops,
                "Generated with Illuc  ·  Private notes, booking references and tickets excluded",
                MARGIN_X,
                PAGE_H - 22.0,
                7.5,
                140,
                140,
                148,
                bold = false,
            )
            val pageStr = "Page ${idx + 1} of $totalPages"
            val pageW = estimateTextWidth(pageStr, 7.5, bold = false)
            drawText(p.ops, pageStr, PAGE_W - MARGIN_X - pageW, PAGE_H - 22.0, 7.5, 140, 140, 148, bold = false)
        }

        return assemblePdfBytes(pages, doc.subject)
    }

    private fun collectRedactedEntries(snapshot: TripSnapshot, day: ItineraryDay): List<RedactedDayEntry> {
        val entries = mutableListOf<RedactedDayEntry>()
        val tripZone = snapshot.trip.homeTimeZone

        val origin = TripEventPlanning.resolveDayOrigin(snapshot, day.date)
        val isArrivalOrigin = origin.key?.startsWith("arrival:") == true
        if (!origin.label.isNullOrBlank() && !isArrivalOrigin) {
            entries += RedactedDayEntry(
                kind = RedactedEntryKind.ORIGIN,
                badge = "MORNING START",
                title = "Starting from ${origin.label}",
                address = formatLocationLine(origin.label, origin.location),
                directionsUrl = buildDirectionsLink(origin.location),
            )
        }

        TripEventPlanning.arrivals(snapshot, day.date).forEach { (journey, segment) ->
            val modeLabel = formatTransportMode(segment.mode ?: journey.mode, segment.customModeLabel ?: journey.customModeLabel)
            val carrier = listOfNotNull(segment.carrier?.takeIf { it.isNotBlank() }, segment.serviceNumber?.takeIf { it.isNotBlank() }).joinToString(" ")
            val depName = segment.departureLocation?.name?.takeIf { it.isNotBlank() }
            val arrName = segment.arrivalLocation?.name?.takeIf { it.isNotBlank() }
            val route = if (depName != null && arrName != null) "$depName -> $arrName" else null
            val arrTime = formatTimeWithZone(segment.arrivalTime, segment.arrivalTimeZone, tripZone)
            entries += RedactedDayEntry(
                kind = RedactedEntryKind.EVENT,
                badge = "ARRIVAL",
                time = arrTime?.let { "Arrives $it" } ?: "Arrival",
                title = journey.title,
                subtitle = listOfNotNull(modeLabel, carrier.ifBlank { null }, route).joinToString(" · ").ifBlank { null },
                address = formatLocationLine(journey.title, segment.arrivalLocation),
                directionsUrl = buildDirectionsLink(segment.arrivalLocation),
            )
        }

        val extras = TripPlanningLogic.buildDayExtras(snapshot, day.date)
        for (arrival in extras.arrivals) {
            val arrTime = formatTimeWithZone(arrival.end?.time, arrival.end?.timeZone, tripZone)
            entries += RedactedDayEntry(
                kind = RedactedEntryKind.EVENT,
                badge = "ARRIVAL",
                time = arrTime?.let { "Arrives $it" } ?: "Arrival",
                title = arrival.title,
                address = formatLocationLine(arrival.title, arrival.arrivalLocation),
                directionsUrl = buildDirectionsLink(arrival.arrivalLocation),
            )
        }
        for (checkout in extras.checkouts) {
            entries += RedactedDayEntry(
                kind = RedactedEntryKind.EVENT,
                badge = "CHECK-OUT",
                time = formatTimeWithZone(checkout.end?.time, checkout.end?.timeZone, tripZone),
                title = checkout.title,
                address = formatLocationLine(checkout.title, checkout.location),
                directionsUrl = buildDirectionsLink(checkout.location),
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
                entries += RedactedDayEntry(
                    kind = RedactedEntryKind.EVENT,
                    badge = "CHECK-OUT",
                    time = formatTimeWithZone(stay.checkOutTime, stay.timeZone, tripZone),
                    title = stay.title,
                    address = formatLocationLine(stay.title, stay.location),
                    directionsUrl = buildDirectionsLink(stay.location),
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
                entries += RedactedDayEntry(
                    kind = RedactedEntryKind.EVENT,
                    badge = modeLabel.uppercase(Locale.US),
                    time = timeText,
                    title = journey.title,
                    subtitle = listOfNotNull(carrier.ifBlank { null }, route, legLabel).joinToString(" · ").ifBlank { null },
                    address = formatLocationLine(journey.title, targetLoc),
                    directionsUrl = buildDirectionsLink(targetLoc),
                )
            }

        snapshot.stays
            .filter { it.checkInDate == day.date }
            .sortedWith(compareBy({ it.checkInTime ?: "99:99" }, { it.title }))
            .forEach { stay ->
                entries += RedactedDayEntry(
                    kind = RedactedEntryKind.EVENT,
                    badge = "CHECK-IN",
                    time = formatTimeWithZone(stay.checkInTime, stay.timeZone, tripZone),
                    title = stay.title,
                    subtitle = formatStayNights(stay.checkInDate, stay.checkOutDate),
                    address = formatLocationLine(stay.title, stay.location),
                    directionsUrl = buildDirectionsLink(stay.location),
                )
            }

        day.stops.sortedBy { it.position }.forEachIndexed { index, stop ->
            val targetLoc = stop.location ?: stop.arrivalLocation
            entries += RedactedDayEntry(
                kind = RedactedEntryKind.STOP,
                badge = "STOP",
                number = index + 1,
                time = formatStopTime(stop, tripZone),
                title = stop.title,
                address = formatLocationLine(stop.title, stop.location, stop.arrivalLocation),
                directionsUrl = buildDirectionsLink(targetLoc),
            )
        }

        return entries
    }

    private fun formatStopTime(stop: ItineraryStop, tripZone: String?): String? {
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
            return if (dur != null) "$startText · $dur" else startText
        }
        if (endText != null) return "Until $endText"
        return null
    }

    private fun formatTimeWithZone(time: String?, zone: String?, tripZone: String?): String? {
        val clean = time?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val zoneLabel = if (!zone.isNullOrBlank() && zone != tripZone) DateTimeFormatting.shortZoneLabel(zone) else null
        return if (zoneLabel != null) "$clean $zoneLabel" else clean
    }

    private fun formatMinutes(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "${m}m"
            m == 0 -> "${h}h"
            else -> "${h}h ${m}m"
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
            if (name != null && !titleTrim.contains(name, ignoreCase = true) && !address.contains(name, ignoreCase = true)) {
                return "$name, $address"
            }
            return address
        }
        if (name != null && !name.equals(titleTrim, ignoreCase = true)) return name
        return null
    }

    private fun buildDirectionsLink(location: PlaceLocation?): String? {
        if (location == null) return null
        val lat = location.latitude
        val lng = location.longitude
        val destQuery = if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) {
            "$lat,$lng"
        } else {
            val address = location.address?.trim().orEmpty()
            val name = location.name.trim()
            if (name.isNotEmpty() && address.isNotEmpty() && !address.contains(name, ignoreCase = true)) {
                "$name, $address"
            } else {
                address.ifEmpty { name }.ifEmpty { null }
            }
        } ?: return null
        return "https://www.google.com/maps/dir/?api=1&destination=${encodeUrlParam(destQuery)}&travelmode=walking"
    }

    private fun sanitizeFilename(raw: String): String {
        val folded = Normalizer.normalize(raw, Normalizer.Form.NFKD)
            .replace(Regex("[\\u0300-\\u036f]"), "")
        return folded.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(60)
            .ifEmpty { "illuc-itinerary" }
    }

    private fun encodeUrlParam(raw: String): String =
        URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun n(value: Double): String = String.format(Locale.US, "%.2f", value)

    private fun toWinAnsiLiteral(text: String): String {
        val normalized = text.replace("\u2192", "->").replace("\u2190", "<-")
        val sb = StringBuilder("(")
        for (ch in normalized) {
            val code = ch.code
            val byteVal = when {
                code in 0x20..0x7E -> code
                code in 0xA0..0xFF -> code
                code in winAnsiExtras -> winAnsiExtras.getValue(code)
                else -> {
                    val folded = Normalizer.normalize(ch.toString(), Normalizer.Form.NFKD)
                        .replace(Regex("[\\u0300-\\u036f]"), "")
                    if (folded.isNotEmpty() && folded[0].code in 0x20..0x7E) folded[0].code else 0x3F
                }
            }
            when {
                byteVal == 0x28 || byteVal == 0x29 || byteVal == 0x5C -> sb.append('\\').append(byteVal.toChar())
                byteVal >= 0x80 -> sb.append('\\').append(String.format(Locale.US, "%03o", byteVal))
                else -> sb.append(byteVal.toChar())
            }
        }
        sb.append(')')
        return sb.toString()
    }

    private fun pdfUriString(uri: String): String =
        "(" + uri.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)") + ")"

    private fun estimateTextWidth(text: String, fontSize: Double, bold: Boolean): Double {
        var units = 0.0
        for (ch in text) {
            units += when {
                ch in "ilIjft.,;:|!'` " -> 0.27
                ch in "r()[]{}-/" -> 0.34
                ch in "mwMW@%" -> 0.80
                ch in 'A'..'Z' -> 0.64
                else -> 0.50
            }
        }
        return units * fontSize * if (bold) 1.03 else 1.0
    }

    private fun wrapText(text: String, maxWidth: Double, fontSize: Double, bold: Boolean): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var current = words.first()
        for (i in 1 until words.size) {
            val candidate = "$current ${words[i]}"
            if (estimateTextWidth(candidate, fontSize, bold) <= maxWidth) {
                current = candidate
            } else {
                lines += current
                current = words[i]
            }
        }
        lines += current
        return lines
    }

    private fun rgbFill(r: Int, g: Int, b: Int): String =
        String.format(Locale.US, "%.3f %.3f %.3f rg", r / 255.0, g / 255.0, b / 255.0)

    private fun rgbStroke(r: Int, g: Int, b: Int): String =
        String.format(Locale.US, "%.3f %.3f %.3f RG", r / 255.0, g / 255.0, b / 255.0)

    private fun drawRoundedRect(
        ops: MutableList<String>,
        x: Double,
        topY: Double,
        w: Double,
        h: Double,
        radius: Double,
        fill: IntArray? = null,
        stroke: IntArray? = null,
        strokeWidth: Double = 0.75,
    ) {
        val r = minOf(radius, w / 2.0, h / 2.0)
        val y = PAGE_H - topY - h
        val k = 0.5522847498 * r

        ops += "q"
        fill?.let { ops += rgbFill(it[0], it[1], it[2]) }
        stroke?.let {
            ops += rgbStroke(it[0], it[1], it[2])
            ops += "${n(strokeWidth)} w"
        }
        ops += "${n(x + r)} ${n(y)} m"
        ops += "${n(x + w - r)} ${n(y)} l"
        ops += "${n(x + w - r + k)} ${n(y)} ${n(x + w)} ${n(y + r - k)} ${n(x + w)} ${n(y + r)} c"
        ops += "${n(x + w)} ${n(y + h - r)} l"
        ops += "${n(x + w)} ${n(y + h - r + k)} ${n(x + w - r + k)} ${n(y + h)} ${n(x + w - r)} ${n(y + h)} c"
        ops += "${n(x + r)} ${n(y + h)} l"
        ops += "${n(x + r - k)} ${n(y + h)} ${n(x)} ${n(y + h - r + k)} ${n(x)} ${n(y + h - r)} c"
        ops += "${n(x)} ${n(y + r)} l"
        ops += "${n(x)} ${n(y + r - k)} ${n(x + r - k)} ${n(y)} ${n(x + r)} ${n(y)} c"
        ops += "h"
        ops += when {
            fill != null && stroke != null -> "B"
            fill != null -> "f"
            else -> "S"
        }
        ops += "Q"
    }

    private fun drawCircle(ops: MutableList<String>, cx: Double, topCy: Double, radius: Double, r: Int, g: Int, b: Int) {
        drawRoundedRect(ops, cx - radius, topCy - radius, radius * 2.0, radius * 2.0, radius, fill = intArrayOf(r, g, b))
    }

    private fun drawLine(ops: MutableList<String>, x1: Double, topY1: Double, x2: Double, topY2: Double, r: Int, g: Int, b: Int, width: Double) {
        ops += "q"
        ops += rgbStroke(r, g, b)
        ops += "${n(width)} w"
        ops += "${n(x1)} ${n(PAGE_H - topY1)} m ${n(x2)} ${n(PAGE_H - topY2)} l S"
        ops += "Q"
    }

    private fun drawText(ops: MutableList<String>, text: String, x: Double, topBaselineY: Double, fontSize: Double, r: Int, g: Int, b: Int, bold: Boolean) {
        ops += "BT"
        ops += "/${if (bold) "F2" else "F1"} ${n(fontSize)} Tf"
        ops += rgbFill(r, g, b)
        ops += "1 0 0 1 ${n(x)} ${n(PAGE_H - topBaselineY)} Tm"
        ops += "${toWinAnsiLiteral(text)} Tj"
        ops += "ET"
    }

    private fun drawIllucLogoMark(ops: MutableList<String>, x: Double, topY: Double, size: Double) {
        val s = size / 64.0
        drawRoundedRect(ops, x, topY, size, size, 17.0 * s, fill = intArrayOf(17, 17, 17))
        fun poly(pts: List<Pair<Double, Double>>, r: Int, g: Int, b: Int) {
            ops += "q"
            ops += rgbFill(r, g, b)
            pts.forEachIndexed { idx, (px, py) ->
                val gx = x + px * s
                val gy = PAGE_H - (topY + py * s)
                ops += "${n(gx)} ${n(gy)} ${if (idx == 0) "m" else "l"}"
            }
            ops += "h f Q"
        }
        poly(listOf(25.0 to 36.0, 51.0 to 13.0, 30.0 to 49.0), 250, 250, 250)
        poly(listOf(10.0 to 28.0, 51.0 to 13.0, 25.0 to 36.0), 255, 255, 255)
        poly(listOf(30.0 to 39.0, 51.0 to 13.0, 44.0 to 51.0), 236, 236, 236)
        poly(listOf(30.0 to 39.0, 36.0 to 44.0, 30.0 to 49.0), 208, 208, 208)
    }

    private fun addClickableLink(page: PdfPageBuilder, label: String, uri: String, x: Double, topBaselineY: Double, fontSize: Double) {
        drawText(page.ops, label, x, topBaselineY, fontSize, 29, 78, 216, bold = true)
        val w = estimateTextWidth(label, fontSize, bold = true)
        drawLine(page.ops, x, topBaselineY + 2.0, x + w, topBaselineY + 2.0, 191, 219, 254, 0.85)
        page.links += PdfLinkAnnot(
            x1 = x,
            y1 = PAGE_H - topBaselineY - 3.0,
            x2 = x + w + 2.0,
            y2 = PAGE_H - topBaselineY + fontSize + 1.0,
            uri = uri,
        )
    }

    private fun assemblePdfBytes(pages: List<PdfPageBuilder>, title: String): ByteArray {
        val objects = MutableList(5) { "" }
        val pageIds = mutableListOf<Int>()

        for (page in pages) {
            val pageObjId = objects.size + 1
            objects += ""
            val contentObjId = objects.size + 1
            val streamData = page.ops.joinToString("\n")
            objects += "<< /Length ${streamData.length} >>\nstream\n$streamData\nendstream"

            val annotIds = mutableListOf<Int>()
            for (link in page.links) {
                val annotId = objects.size + 1
                objects += "<< /Type /Annot /Subtype /Link /Rect [${n(link.x1)} ${n(link.y1)} ${n(link.x2)} ${n(link.y2)}] /Border [0 0 0] /A << /S /URI /URI ${pdfUriString(link.uri)} >> >>"
                annotIds += annotId
            }

            val annotsEntry = if (annotIds.isNotEmpty()) {
                " /Annots [${annotIds.joinToString(" ") { "$it 0 R" }}]"
            } else {
                ""
            }
            objects[pageObjId - 1] = "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(PAGE_W)} ${n(PAGE_H)}] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents $contentObjId 0 R$annotsEntry >>"
            pageIds += pageObjId
        }

        objects[0] = "<< /Type /Catalog /Pages 2 0 R >>"
        objects[1] = "<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageIds.size} >>"
        objects[2] = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"
        objects[3] = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>"
        objects[4] = "<< /Title ${toWinAnsiLiteral(title)} /Creator (Illuc) /Producer (Illuc) >>"

        val out = ByteArrayOutputStream()
        val header = byteArrayOf(
            0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x34, 0x0A,
            0x25, 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), 0x0A,
        )
        out.write(header)
        val offsets = mutableListOf(0)
        objects.forEachIndexed { idx, body ->
            offsets += out.size()
            out.write("${idx + 1} 0 obj\n$body\nendobj\n".toByteArray(StandardCharsets.US_ASCII))
        }
        val xrefOffset = out.size()
        val xref = StringBuilder("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        for (i in 1..objects.size) {
            xref.append(String.format(Locale.US, "%010d 00000 n \n", offsets[i]))
        }
        xref.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R /Info 5 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        out.write(xref.toString().toByteArray(StandardCharsets.US_ASCII))
        return out.toByteArray()
    }
}
