package app.illuc.android.util

import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.BookingReference
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TransportMode
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.model.TripTransportSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ItineraryShareFormatterTest {

    private fun sampleSnapshot(): TripSnapshot = TripSnapshot(
        generatedAt = "2026-05-01T10:00:00Z",
        trip = Trip(
            id = "trip-1",
            title = "Porto Weekend",
            destination = PlaceLocation("Porto, Portugal", latitude = 41.1579, longitude = -8.6291),
            description = "Private trip budget note",
            startDate = "2026-05-14",
            endDate = "2026-05-16",
            homeTimeZone = "Europe/Lisbon",
            revision = 2,
            createdAt = "2026-05-01T10:00:00Z",
            updatedAt = "2026-05-01T10:00:00Z",
            role = TripRole.OWNER,
            memberCount = 2,
        ),
        days = listOf(
            ItineraryDay(
                date = "2026-05-14",
                title = "Arrival",
                notes = "Private day 1 note",
                stops = listOf(
                    ItineraryStop(
                        id = "stop-0",
                        tripId = "trip-1",
                        dayDate = "2026-05-14",
                        position = 0,
                        category = StopCategory.FOOD,
                        title = "Dinner at Cantinho",
                        start = LocalMoment("2026-05-14", "20:00", "Europe/Lisbon"),
                        location = PlaceLocation("Cantinho", "Rua Mouzinho 166, Porto", 41.1432, -8.6138),
                        createdAt = "2026-05-01T10:00:00Z",
                        updatedAt = "2026-05-01T10:00:00Z",
                    ),
                ),
            ),
            ItineraryDay(
                date = "2026-05-15",
                title = "Old Town",
                notes = "Private day 2 note",
                stops = listOf(
                    ItineraryStop(
                        id = "stop-1",
                        tripId = "trip-1",
                        dayDate = "2026-05-15",
                        position = 0,
                        category = StopCategory.FOOD,
                        title = "Coffee at Majestic",
                        start = LocalMoment("2026-05-15", "09:30", "Europe/Lisbon"),
                        end = LocalMoment("2026-05-15", "10:30", "Europe/Lisbon"),
                        location = PlaceLocation("Cafe Majestic", "Rua de Santa Catarina 112, Porto", 41.1472, -8.6066),
                        notes = "Private window seat note",
                        bookings = listOf(
                            BookingReference("ref-1", "TheFork", "TF-SECRET-99", "https://private.example/secret", "Private booking note"),
                        ),
                        createdAt = "2026-05-01T10:00:00Z",
                        updatedAt = "2026-05-01T10:00:00Z",
                    ),
                    ItineraryStop(
                        id = "stop-2",
                        tripId = "trip-1",
                        dayDate = "2026-05-15",
                        position = 1,
                        category = StopCategory.ACTIVITY,
                        title = "Livraria Lello",
                        start = LocalMoment("2026-05-15", "11:00", "Europe/Lisbon"),
                        durationMinutes = 75,
                        location = PlaceLocation("Livraria Lello", "Rua das Carmelitas 144, Porto", 41.1468, -8.6149),
                        createdAt = "2026-05-01T10:00:00Z",
                        updatedAt = "2026-05-01T10:00:00Z",
                    ),
                ),
            ),
        ),
        stays = listOf(
            TripStay(
                id = "stay-1",
                tripId = "trip-1",
                title = "Hotel Ribeira",
                checkInDate = "2026-05-14",
                checkInTime = "15:00",
                checkOutDate = "2026-05-16",
                checkOutTime = "11:00",
                timeZone = "Europe/Lisbon",
                location = PlaceLocation("Hotel Ribeira", "Praca da Ribeira 1, Porto", 41.1406, -8.6130),
                notes = "Private PIN 4482",
                createdAt = "2026-05-01T10:00:00Z",
                updatedAt = "2026-05-01T10:00:00Z",
            ),
        ),
        transports = listOf(
            TripTransport(
                id = "tr-1",
                tripId = "trip-1",
                title = "Douro Train",
                mode = TransportMode.TRAIN,
                showOnItinerary = true,
                notes = "Private seat note",
                segments = listOf(
                    TripTransportSegment(
                        id = "seg-1",
                        position = 0,
                        mode = TransportMode.TRAIN,
                        carrier = "CP",
                        serviceNumber = "IR 861",
                        departureDate = "2026-05-15",
                        departureTime = "14:15",
                        departureTimeZone = "Europe/Lisbon",
                        departureLocation = PlaceLocation("Sao Bento", "Praca Almeida Garrett", 41.1456, -8.6107),
                        arrivalDate = "2026-05-15",
                        arrivalTime = "15:45",
                        arrivalTimeZone = "Europe/Lisbon",
                        arrivalLocation = PlaceLocation("Regua", "Peso da Regua", 41.1614, -7.7873),
                    ),
                ),
                createdAt = "2026-05-01T10:00:00Z",
                updatedAt = "2026-05-01T10:00:00Z",
            ),
            TripTransport(
                id = "tr-hidden",
                tripId = "trip-1",
                title = "Hidden Car",
                mode = TransportMode.CAR,
                showOnItinerary = false,
                segments = listOf(
                    TripTransportSegment(id = "seg-h", position = 0, departureDate = "2026-05-15", departureTime = "08:00"),
                ),
                createdAt = "2026-05-01T10:00:00Z",
                updatedAt = "2026-05-01T10:00:00Z",
            ),
        ),
        bookings = listOf(
            TripBooking(
                id = "bk-1",
                title = "Lello Entry",
                category = BookingCategory.ACTIVITY,
                stopIds = listOf("stop-2"),
                provider = "Lello",
                referenceCode = "LELLO-7788",
                url = "https://private.example/ticket/7788",
                notes = "Private booking note",
            ),
        ),
    )

    @Test
    fun `formats single day for WhatsApp with directions and redacts notes and booking refs by default`() {
        val snapshot = sampleSnapshot()
        val days = DateTimeFormatting.buildDisplayDays(snapshot)

        val result = ItineraryShareFormatter.format(
            snapshot = snapshot,
            days = days,
            scope = ItineraryShareScope.DAY,
            dayDate = "2026-05-15",
            format = ItineraryShareFormat.WHATSAPP,
        )

        assertEquals(1, result.dayCount)
        assertTrue(result.text.contains("*Porto Weekend*"))
        assertTrue(result.text.contains("*Day 2 - Fri, May 15, 2026: Old Town*"))
        assertTrue(result.text.contains("Starting from Hotel Ribeira"))
        assertTrue(result.text.contains("1. 09:30 - 10:30 - *Coffee at Majestic*"))
        assertTrue(result.text.contains("Cafe Majestic, Rua de Santa Catarina 112, Porto"))
        assertTrue(result.text.contains("2. 11:00 (1h 15m) - *Livraria Lello*"))
        assertTrue(result.text.contains("14:15 - 15:45 - *Douro Train*"))
        assertTrue(result.text.contains("https://www.google.com/maps/dir/?api=1&destination=41.1472%2C-8.6066&travelmode=walking"))

        assertFalse(result.text.contains("Hidden Car"))
        assertFalse(result.text.contains("Private trip budget"))
        assertFalse(result.text.contains("Private day 2 note"))
        assertFalse(result.text.contains("Private window seat note"))
        assertFalse(result.text.contains("Private PIN"))
        assertFalse(result.text.contains("LELLO-7788"))
        assertFalse(result.text.contains("TF-SECRET-99"))
        assertFalse(result.text.contains("private.example"))
        assertFalse(result.text.contains("Dinner at Cantinho"))
    }

    @Test
    fun `includes notes and booking references only when opted in and never leaks private URLs`() {
        val snapshot = sampleSnapshot()
        val days = DateTimeFormatting.buildDisplayDays(snapshot)

        val result = ItineraryShareFormatter.format(
            snapshot = snapshot,
            days = days,
            scope = ItineraryShareScope.DAY,
            dayDate = "2026-05-15",
            format = ItineraryShareFormat.PLAIN,
            options = ItineraryShareOptions(
                includeDirections = false,
                includeNotes = true,
                includeBookingReferences = true,
            ),
        )

        assertTrue(result.text.contains("Private trip budget note"))
        assertTrue(result.text.contains("Private day 2 note"))
        assertTrue(result.text.contains("Note: Private window seat note"))
        assertTrue(result.text.contains("Ref: TheFork TF-SECRET-99"))
        assertTrue(result.text.contains("Ref: Lello LELLO-7788"))
        assertFalse(result.text.contains("https://www.google.com/maps/dir/"))
        assertFalse(result.text.contains("private.example"))
    }

    @Test
    fun `formats whole trip in Markdown and generates valid ICS calendar output`() {
        val snapshot = sampleSnapshot()
        val days = DateTimeFormatting.buildDisplayDays(snapshot)

        val md = ItineraryShareFormatter.format(
            snapshot = snapshot,
            days = days,
            scope = ItineraryShareScope.TRIP,
            dayDate = null,
            format = ItineraryShareFormat.MARKDOWN,
        )

        assertEquals(3, md.dayCount)
        assertTrue(md.text.contains("# Porto Weekend"))
        assertTrue(md.text.contains("## Day 1 - Thu, May 14, 2026: Arrival"))
        assertTrue(md.text.contains("## Day 3 - Sat, May 16, 2026"))
        assertTrue(md.text.contains("[Directions](https://www.google.com/maps/dir/"))

        val ics = ItineraryShareFormatter.buildIcs(
            snapshot = snapshot,
            days = days,
            scope = ItineraryShareScope.DAY,
            dayDate = "2026-05-15",
            now = Instant.parse("2026-05-01T12:00:00Z"),
        )

        assertTrue(ics.contains("BEGIN:VCALENDAR\r\n"))
        assertTrue(ics.contains("SUMMARY:Coffee at Majestic\r\n"))
        assertTrue(ics.contains("DTSTART;TZID=Europe/Lisbon:20260515T093000\r\n"))
        assertTrue(ics.contains("DTEND;TZID=Europe/Lisbon:20260515T103000\r\n"))
        assertTrue(ics.contains("DTEND;TZID=Europe/Lisbon:20260515T121500\r\n"))
        assertFalse(ics.contains("Hidden Car"))
        assertFalse(ics.contains("LELLO-7788"))
        assertFalse(ics.contains("Private window seat note"))
        assertTrue(ics.contains("END:VCALENDAR\r\n"))
    }
}
