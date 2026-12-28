package app.illuc.android.util

import app.illuc.android.data.local.TicketFileValidator
import app.illuc.android.data.model.CalculatedRoute
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.MultiLineGeometry
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteLeg
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.SavedRoute
import app.illuc.android.data.model.SavedRouteWaypoint
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.maps.DayConnectionKey
import app.illuc.android.ui.maps.DayRoutingEngine
import app.illuc.android.ui.maps.LegCacheKey
import app.illuc.android.ui.maps.MapPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TripPlanningAndRoutingTest {

    @Test
    fun `DayRoutingEngine batches 13 stops into overlapping 12-waypoint and 2-waypoint batches`() {
        val stops = (1..13).map { i ->
            stop(
                id = "s$i",
                dayDate = "2026-05-15",
                position = i - 1,
                title = "Stop $i",
                location = PlaceLocation("Place $i", latitude = 41.14 + i * 0.001, longitude = -8.61 - i * 0.001),
            )
        }
        val plan = DayRoutingEngine.buildDayRoutePlan("2026-05-15", stops)
        assertEquals(12, plan.connections.size)
        assertEquals(2, plan.batches.size)
        assertEquals(12, plan.batches[0].points.size)
        assertEquals(11, plan.batches[0].connections.size)
        assertEquals(2, plan.batches[1].points.size)
        assertEquals(1, plan.batches[1].connections.size)
        // Boundary point #12 is shared as last of batch 1 and first of batch 2
        assertEquals(plan.batches[0].points.last(), plan.batches[1].points.first())
        assertEquals(DayConnectionKey("s12", "s13"), plan.batches[1].connections.single().key)
    }

    @Test
    fun `DayRoutingEngine breaks on missing coordinates and never connects across missing stops`() {
        val s1 = stop("s1", "2026-05-15", 0, "A", location = PlaceLocation("A", latitude = 41.14, longitude = -8.61))
        val s2 = stop("s2", "2026-05-15", 1, "No pin", location = PlaceLocation("Somewhere"))
        val s3 = stop("s3", "2026-05-15", 2, "C", location = PlaceLocation("C", latitude = 41.15, longitude = -8.62))
        val s4 = stop("s4", "2026-05-15", 3, "D", location = PlaceLocation("D", latitude = 41.16, longitude = -8.63))

        val plan = DayRoutingEngine.buildDayRoutePlan("2026-05-15", listOf(s1, s2, s3, s4))
        assertEquals(listOf(DayConnectionKey("s3", "s4")), plan.connections.map { it.key })
    }

    @Test
    fun `DayRoutingEngine walks to transit departure, skips transit leg, and resumes from arrival`() {
        val hotel = stop("s1", "2026-05-15", 0, "Hotel", location = PlaceLocation("Hotel", latitude = 41.140, longitude = -8.610))
        val train = stop(
            id = "s2",
            dayDate = "2026-05-15",
            position = 1,
            title = "Porto to Lisbon",
            category = StopCategory.TRANSIT,
            start = LocalMoment("2026-05-15", "10:00", "Europe/Lisbon"),
            end = LocalMoment("2026-05-15", "13:00", "Europe/Lisbon"),
            location = PlaceLocation("Campanha", latitude = 41.148, longitude = -8.585),
            arrivalLocation = PlaceLocation("Oriente", latitude = 38.767, longitude = -9.099),
        )
        val museum = stop("s3", "2026-05-15", 2, "Museum", location = PlaceLocation("Museum", latitude = 38.765, longitude = -9.095))

        val plan = DayRoutingEngine.buildDayRoutePlan("2026-05-15", listOf(hotel, train, museum))
        assertEquals(2, plan.connections.size)
        // Leg 1: Hotel -> Campanha (departure)
        assertEquals(DayConnectionKey("s1", "s2"), plan.connections[0].key)
        assertEquals(MapPoint(41.140, -8.610), plan.connections[0].fromPoint)
        assertEquals(MapPoint(41.148, -8.585), plan.connections[0].toPoint)
        // Leg 2: Oriente (arrival) -> Museum (never walks Campanha -> Oriente!)
        assertEquals(DayConnectionKey("s2", "s3"), plan.connections[1].key)
        assertEquals(MapPoint(38.767, -9.099), plan.connections[1].fromPoint)
        assertEquals(MapPoint(38.765, -9.095), plan.connections[1].toPoint)
        // Because departure != arrival, these are NOT contiguous waypoints and split into 2 separate route requests!
        assertEquals(2, plan.batches.size)
    }

    @Test
    fun `DayRoutingEngine breaks overnight transit on departure day and resumes from arrival next day`() {
        val hotel = stop("s1", "2026-05-15", 0, "Hotel", location = PlaceLocation("Hotel", latitude = 41.140, longitude = -8.610))
        val nightFlight = stop(
            id = "s2",
            dayDate = "2026-05-15",
            position = 1,
            title = "Overnight flight",
            category = StopCategory.FLIGHT,
            start = LocalMoment("2026-05-15", "22:00", "Europe/Lisbon"),
            end = LocalMoment("2026-05-16", "08:00", "Asia/Tokyo"),
            location = PlaceLocation("LIS", latitude = 38.774, longitude = -9.134),
            arrivalLocation = PlaceLocation("HND", latitude = 35.549, longitude = 139.779),
        )
        val afterFlightSameDayPlaceholder = stop("s3", "2026-05-15", 2, "Late note", location = PlaceLocation("X", latitude = 35.60, longitude = 139.70))
        val day2Cafe = stop("s4", "2026-05-16", 0, "Tokyo Cafe", location = PlaceLocation("Cafe", latitude = 35.65, longitude = 139.74))

        // Day 1 breaks after reaching LIS departure because arrival is on 2026-05-16
        val day1Plan = DayRoutingEngine.buildDayRoutePlan("2026-05-15", listOf(hotel, nightFlight, afterFlightSameDayPlaceholder))
        assertEquals(listOf(DayConnectionKey("s1", "s2")), day1Plan.connections.map { it.key })

        // Day 2 resumes from cross-day arrival at HND -> Tokyo Cafe
        val day2Plan = DayRoutingEngine.buildDayRoutePlan(
            dayDate = "2026-05-16",
            dayStops = listOf(day2Cafe),
            arrivalsOnDay = listOf(nightFlight),
        )
        assertEquals(1, day2Plan.connections.size)
        assertEquals(DayConnectionKey("arrival/s2", "s4"), day2Plan.connections.single().key)
        assertEquals(MapPoint(35.549, 139.779), day2Plan.connections.single().fromPoint)
        assertEquals(MapPoint(35.65, 139.74), day2Plan.connections.single().toPoint)
        val earlier = day2Cafe.copy(start = LocalMoment("2026-05-16", "07:00", "Asia/Tokyo"))
        assertTrue(DayRoutingEngine.buildDayRoutePlan("2026-05-16", listOf(earlier), listOf(nightFlight)).connections.isEmpty())
        assertTrue(DayRoutingEngine.buildDayRoutePlan(
            "2026-05-16", listOf(day2Cafe), listOf(nightFlight, nightFlight.copy(id = "s5")),
        ).connections.isEmpty())
    }

    @Test
    fun `DayRoutingEngine respects per-connection mode overrides, skips, and saved route leg reuse`() {
        val s1 = stop("s1", "2026-05-15", 0, "A", location = PlaceLocation("A", latitude = 41.14, longitude = -8.61))
        val s2 = stop("s2", "2026-05-15", 1, "B", location = PlaceLocation("B", latitude = 41.15, longitude = -8.62))
        val s3 = stop("s3", "2026-05-15", 2, "C", location = PlaceLocation("C", latitude = 41.16, longitude = -8.63))

        val k12 = DayConnectionKey("s1", "s2")
        val k23 = DayConnectionKey("s2", "s3")
        val plan = DayRoutingEngine.buildDayRoutePlan(
            dayDate = "2026-05-15",
            dayStops = listOf(s1, s2, s3),
            modeOverrides = mapOf(k12 to RouteMode.DRIVING),
            skippedKeys = setOf(k23),
        )
        assertEquals(1, plan.connections.size)
        assertEquals(RouteMode.DRIVING, plan.connections.single().mode)

        // Saved route leg cache extraction
        val savedRoute = SavedRoute(
            id = "sr1",
            tripId = "t1",
            name = "Saved walk",
            mode = RouteMode.WALKING,
            waypoints = listOf(
                SavedRouteWaypoint(latitude = 41.14, longitude = -8.61, fixed = false, stopId = "s1"),
                SavedRouteWaypoint(latitude = 41.15, longitude = -8.62, fixed = false, stopId = "s2"),
            ),
            route = CalculatedRoute(
                order = listOf(0, 1),
                geometry = MultiLineGeometry(type = "MultiLineString", coordinates = listOf(listOf(listOf(-8.61, 41.14), listOf(-8.62, 41.15)))),
                distanceMeters = 550.0,
                durationSeconds = 480.0,
                attribution = listOf("OSRM"),
                legs = listOf(RouteLeg(0, 1, 550.0, 480.0)),
            ),
            createdAt = "2026-05-01T00:00:00Z",
        )
        val cache = DayRoutingEngine.extractSavedRouteLegCache(listOf(savedRoute))
        val hit = cache[LegCacheKey.of(RouteMode.WALKING, MapPoint(41.14, -8.61), MapPoint(41.15, -8.62))]
        assertNotNull(hit)
        assertEquals(480.0, hit!!.durationSeconds, 0.01)
    }

    @Test
    fun `TripPlanningLogic detects same-day time conflicts while preserving manual order`() {
        val late = stop("s1", "2026-05-15", 0, "Lunch", start = LocalMoment("2026-05-15", "14:00", "Europe/Lisbon"))
        val untimed = stop("s2", "2026-05-15", 1, "Walk")
        val early = stop("s3", "2026-05-15", 2, "Breakfast", start = LocalMoment("2026-05-15", "09:30", "Europe/Lisbon"))
        val dinner = stop("s4", "2026-05-15", 3, "Dinner", start = LocalMoment("2026-05-15", "19:00", "Europe/Lisbon"))

        val conflicts = TripPlanningLogic.findSameDayTimeConflicts(listOf(late, untimed, early, dinner))
        assertEquals(setOf("s3"), conflicts.keys)
        assertTrue(conflicts["s3"]!!.contains("09:30"))
    }

    @Test
    fun `TripPlanningLogic move preview shifts dates, handles clearTimes, DST gap, and booked travel review`() {
        val flight = stop(
            id = "f1",
            dayDate = "2026-03-28",
            position = 0,
            title = "Morning flight",
            category = StopCategory.FLIGHT,
            start = LocalMoment("2026-03-28", "01:30", "Europe/Lisbon"),
            end = LocalMoment("2026-03-28", "04:00", "Europe/Lisbon"),
        )
        // Moving onto 2026-03-29 hits Europe/Lisbon spring-forward DST gap at 01:30!
        val dstPreview = TripPlanningLogic.previewMoveStop(flight, "2026-03-29", clearTimes = false, linkedBookings = emptyList())
        assertEquals(1L, dstPreview.dayDelta)
        assertEquals("2026-03-29", dstPreview.previewStart?.date)
        assertEquals("01:30", dstPreview.previewStart?.time)
        assertTrue(dstPreview.requiresBookingReview)
        assertTrue(dstPreview.dstWarnings.isNotEmpty())

        val cleared = TripPlanningLogic.previewMoveStop(flight, "2026-03-30", clearTimes = true, linkedBookings = emptyList())
        assertNull(cleared.previewStart)
        assertNull(cleared.previewEnd)
        assertTrue(cleared.requiresBookingReview)
    }

    @Test
    fun `TripPlanningLogic previews trip date change separating flexible stops from booked and fixed items`() {
        val snap = TripSnapshot(
            trip = Trip("t1", "Porto", null, "2026-05-14", "2026-05-18", "Europe/Lisbon", 1, "2026-05-01T00:00:00Z", "2026-05-01T00:00:00Z"),
            days = listOf(
                ItineraryDay("2026-05-14", listOf(
                    stop("s-flex", "2026-05-14", 0, "Cafe", category = StopCategory.FOOD),
                    stop("s-booked", "2026-05-14", 1, "Tour", category = StopCategory.ACTIVITY),
                    stop("s-hotel", "2026-05-14", 2, "Hotel", category = StopCategory.LODGING),
                ), title = "Arrival day"),
                ItineraryDay("2026-05-18", emptyList(), title = "Departure day"),
            ),
            generatedAt = "2026-05-01T00:00:00Z",
            bookings = listOf(TripBooking("b1", "Tour", BookingCategory.ACTIVITY, listOf("s-booked"))),
        )
        val preview = TripPlanningLogic.previewTripDateChange(snap, "2026-05-15", "2026-05-17")
        assertEquals(1L, preview.startDeltaDays)
        assertEquals(3, preview.stopsOutsideRange)
        assertEquals(2, preview.namedDaysOutsideRange)
        assertEquals(1, preview.flexibleShiftCount)
        assertEquals(2, preview.fixedKeptCount)
    }

    @Test
    fun `TripPlanningLogic builds overnight arrivals, staying nights, and checkouts without duplicating stops`() {
        val flight = stop(
            id = "f1",
            dayDate = "2026-05-14",
            position = 0,
            title = "Red-eye",
            category = StopCategory.FLIGHT,
            start = LocalMoment("2026-05-14", "23:00", "Europe/Lisbon"),
            end = LocalMoment("2026-05-15", "07:00", "Europe/Lisbon"),
        )
        val hotel = stop(
            id = "h1",
            dayDate = "2026-05-14",
            position = 1,
            title = "Porto River",
            category = StopCategory.LODGING,
            start = LocalMoment("2026-05-14", "15:00", "Europe/Lisbon"),
            end = LocalMoment("2026-05-17", "11:00", "Europe/Lisbon"),
        )
        val snap = TripSnapshot(
            trip = Trip("t1", "Porto", null, "2026-05-14", "2026-05-17", "Europe/Lisbon", 1, "2026-05-01T00:00:00Z", "2026-05-01T00:00:00Z"),
            days = listOf(ItineraryDay("2026-05-14", listOf(flight, hotel))),
            generatedAt = "2026-05-01T00:00:00Z",
        )
        val day15 = TripPlanningLogic.buildDayExtras(snap, "2026-05-15")
        assertEquals(listOf("f1"), day15.arrivals.map { it.id })
        assertEquals(listOf("h1"), day15.stayingNights.map { it.id })
        assertTrue(day15.checkouts.isEmpty())

        val day17 = TripPlanningLogic.buildDayExtras(snap, "2026-05-17")
        assertTrue(day17.arrivals.isEmpty())
        assertTrue(day17.stayingNights.isEmpty())
        assertEquals(listOf("h1"), day17.checkouts.map { it.id })
    }

    @Test
    fun `TripPlanningLogic links visits only by explicit savedPlaceId and suggests matches only by provider id`() {
        val place = SavedPlace(
            id = "p1",
            tripId = "t1",
            location = PlaceLocation(
                "Palacio da Bolsa",
                latitude = 41.1414,
                longitude = -8.6156,
                metadata = LocationMetadata(source = "osm", sourceId = "way/123"),
            ),
            createdAt = "2026-05-01T00:00:00Z",
            updatedAt = "2026-05-01T00:00:00Z",
        )
        val linkedStop = stop("s1", "2026-05-15", 0, "Palacio Visit", savedPlaceId = "p1")
        val sameCoordsUnlinked = stop(
            "s2",
            "2026-05-15",
            1,
            "Nearby Cafe",
            location = PlaceLocation("Nearby Cafe", latitude = 41.1414, longitude = -8.6156),
        )
        val sameProviderIdUnlinked = stop(
            "s3",
            "2026-05-16",
            0,
            "Palacio Tour",
            location = PlaceLocation("Palacio", metadata = LocationMetadata(source = "osm", sourceId = "way/123")),
        )
        val snap = TripSnapshot(
            trip = Trip("t1", "Porto", null, "2026-05-15", "2026-05-16", "Europe/Lisbon", 1, "2026-05-01T00:00:00Z", "2026-05-01T00:00:00Z"),
            days = listOf(ItineraryDay("2026-05-15", listOf(linkedStop, sameCoordsUnlinked)), ItineraryDay("2026-05-16", listOf(sameProviderIdUnlinked))),
            generatedAt = "2026-05-01T00:00:00Z",
            savedPlaces = listOf(place),
        )
        assertEquals(listOf("s1"), TripPlanningLogic.visitsForSavedPlace(snap, "p1").map { it.id })
        // Proximity-only stop is NOT suggested; exact provider source+sourceId stop IS suggested.
        assertEquals(listOf("s3"), TripPlanningLogic.suggestedMatchesForSavedPlace(snap, place).map { it.id })
    }

    @Test
    fun `TripPlanningLogic detects booking discrepancies and picks next relevant user ticket`() {
        val stop = stop(
            "s1",
            "2026-05-15",
            0,
            "Bolsa",
            start = LocalMoment("2026-05-15", "14:00", "Europe/Lisbon"),
        )
        val booking = TripBooking(
            id = "b1",
            title = "Palacio da Bolsa",
            category = BookingCategory.ACTIVITY,
            stopIds = listOf("s1"),
            start = LocalMoment("2026-05-15", "12:30", "Europe/Lisbon"),
        )
        val mismatch = TripPlanningLogic.bookingTimeDiscrepancy(booking, stop)
        assertNotNull(mismatch)
        assertTrue(mismatch!!.contains("12:30"))

        val pastBooking = TripBooking("b-past", "Past Train", BookingCategory.TRANSPORT, start = LocalMoment("2026-05-10", "09:00"))
        val snap = TripSnapshot(
            trip = Trip("t1", "Porto", null, "2026-05-10", "2026-05-18", "Europe/Lisbon", 1, "2026-05-01T00:00:00Z", "2026-05-01T00:00:00Z"),
            days = listOf(ItineraryDay("2026-05-15", listOf(stop))),
            generatedAt = "2026-05-01T00:00:00Z",
            bookings = listOf(pastBooking, booking),
        )
        val tPast = TicketWithOfflineState(
            Ticket("tp", "b-past", "u1", "Old", holderIds = listOf("u1"), recipientIds = listOf("u1"), mediaType = "application/pdf", sizeBytes = 10),
            TicketOfflineStatus.AVAILABLE_OFFLINE,
        )
        val tNext = TicketWithOfflineState(
            Ticket("tn", "b1", "u1", "Bolsa", holderIds = listOf("u1"), recipientIds = listOf("u1"), mediaType = "application/pdf", sizeBytes = 10),
            TicketOfflineStatus.AVAILABLE_OFFLINE,
        )
        val featured = TripPlanningLogic.selectRelevantTickets(snap, listOf(tPast, tNext), "u1", Instant.parse("2026-05-15T10:00:00Z")).singleOrNull()
        assertEquals("tn", featured?.ticketState?.ticket?.id)
    }

    @Test
    fun `round trip selection respects holder access segment and validity before offline status`() {
        val outbound = stop("out", "2026-05-15", 0, "Outbound", start = LocalMoment("2026-05-15", "10:00", "Europe/Lisbon"))
        val visit = stop("visit", "2026-05-16", 0, "Museum", start = LocalMoment("2026-05-16", "10:00", "Europe/Lisbon"))
        val returning = stop("return", "2026-05-18", 0, "Return", start = LocalMoment("2026-05-18", "10:00", "Europe/Lisbon"))
        val snapshot = TripSnapshot(
            trip = Trip("t1", "Porto", revision = 1, createdAt = "", updatedAt = "", homeTimeZone = "Europe/Lisbon"),
            days = listOf(outbound, visit, returning).map { ItineraryDay(it.dayDate, listOf(it)) },
            generatedAt = "",
            bookings = listOf(
                TripBooking("flight", "Round trip", BookingCategory.TRANSPORT, stopIds = listOf(outbound.id, returning.id)),
                TripBooking("museum", "Museum", BookingCategory.ACTIVITY, stopIds = listOf(visit.id)),
            ),
        )
        fun pass(id: String, booking: String, stop: String?, holder: String = "ana", access: List<String> = listOf("ana"),
                 offline: Boolean = false, from: String? = null, until: String? = null) =
            TicketWithOfflineState(
                Ticket(id, booking, "joao", id, listOf(holder), access, mediaType = "application/pdf",
                    stopId = stop, validFrom = from, validUntil = until),
                if (offline) TicketOfflineStatus.AVAILABLE_OFFLINE else TicketOfflineStatus.NOT_DOWNLOADED,
            )
        val outboundPass = pass("outbound", "flight", "out", until = "2026-05-15T09:00:00Z")
        val visitPass = pass("museum", "museum", "visit")
        val returnPass = pass("return", "flight", "return", from = "2026-05-17T09:00:00Z")
        val tickets = listOf(
            pass("companion", "flight", "out", holder = "joao", offline = true),
            pass("private", "flight", "out", access = emptyList(), offline = true),
            pass("legacy", "flight", null, offline = true),
            outboundPass, visitPass, returnPass,
        )
        fun choose(now: String, stop: String? = null, options: List<TicketWithOfflineState> = tickets) =
            TripPlanningLogic.selectRelevantTickets(snapshot, options, "ana", Instant.parse(now), stop).map { it.ticketState.ticket.id }

        assertEquals(listOf("outbound"), choose("2026-05-15T08:00:00Z"))
        assertEquals(listOf("museum"), choose("2026-05-16T08:00:00Z"))
        assertEquals(listOf("return"), choose("2026-05-18T08:00:00Z", "return"))
        assertEquals(listOf("legacy"), choose("2026-05-15T09:00:00Z", "out"))
        assertEquals(listOf("return-copy", "return"), choose("2026-05-18T08:00:00Z", options = tickets + pass("return-copy", "flight", "return", offline = true)))
    }

    @Test
    fun `TicketFileValidator validates PDF, JPEG, PNG magic bytes and enforces 8 MiB limit`() {
        val pdf = "%PDF-1.7\n...".toByteArray()
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val html = "<!DOCTYPE html><html></html>".toByteArray()

        assertEquals("application/pdf", TicketFileValidator.validateBytes(pdf, "application/pdf"))
        assertEquals("image/jpeg", TicketFileValidator.validateBytes(jpg, "image/jpeg"))
        assertEquals("image/png", TicketFileValidator.validateBytes(png, "image/png"))
        assertNull(TicketFileValidator.validateBytes(html, "application/pdf"))
        assertNull(TicketFileValidator.validateBytes(pdf, "image/png"))
        assertNull(TicketFileValidator.validateBytes(ByteArray(0), "application/pdf"))
        assertNull(TicketFileValidator.validateBytes(ByteArray(TicketFileValidator.MAX_TICKET_FILE_BYTES + 1), "application/pdf"))
        assertNull(TicketFileValidator.normalizeMediaType("text/html"))
    }

    private fun stop(
        id: String,
        dayDate: String,
        position: Int,
        title: String,
        category: StopCategory = StopCategory.ACTIVITY,
        start: LocalMoment? = null,
        end: LocalMoment? = null,
        location: PlaceLocation? = null,
        arrivalLocation: PlaceLocation? = null,
        savedPlaceId: String? = null,
    ): ItineraryStop = ItineraryStop(
        id = id,
        tripId = "t1",
        dayDate = dayDate,
        position = position,
        category = category,
        title = title,
        start = start,
        end = end,
        location = location,
        arrivalLocation = arrivalLocation,
        savedPlaceId = savedPlaceId,
        createdAt = "2026-05-01T00:00:00Z",
        updatedAt = "2026-05-01T00:00:00Z",
    )
}
