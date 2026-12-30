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
import java.nio.charset.StandardCharsets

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
                        location = PlaceLocation("Café Majestic", "Rua de Santa Catarina 112, Porto", 41.1472, -8.6066),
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
                location = PlaceLocation("Hotel Ribeira", "Praça da Ribeira 1, Porto", 41.1406, -8.6130),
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
                        departureLocation = PlaceLocation("São Bento", "Praça Almeida Garrett", 41.1456, -8.6107),
                        arrivalDate = "2026-05-15",
                        arrivalTime = "15:45",
                        arrivalTimeZone = "Europe/Lisbon",
                        arrivalLocation = PlaceLocation("Régua", "Peso da Régua", 41.1614, -7.7873),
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
    fun `generates redacted single-day PDF with clickable Google Maps links and excludes private notes and booking refs`() {
        val snapshot = sampleSnapshot()
        val days = DateTimeFormatting.buildDisplayDays(snapshot)

        val doc = ItineraryShareFormatter.buildDocument(
            snapshot = snapshot,
            days = days,
            scope = ItineraryShareScope.DAY,
            dayDate = "2026-05-15",
        )

        assertEquals("porto-weekend-day-2-2026-05-15.pdf", doc.filename)
        assertEquals(1, doc.days.size)
        assertEquals(2, doc.totalStops)

        val pdfText = String(ItineraryShareFormatter.generatePdfBytes(doc), StandardCharsets.ISO_8859_1)
        assertTrue(pdfText.startsWith("%PDF-1.4\n"))
        assertTrue(pdfText.trimEnd().endsWith("%%EOF"))
        assertTrue(pdfText.contains("Porto Weekend"))
        assertTrue(pdfText.contains("Coffee at Majestic"))
        assertTrue(pdfText.contains("Livraria Lello"))
        assertTrue(pdfText.contains("Douro Train"))
        assertTrue(pdfText.contains("Starting from Hotel Ribeira"))
        assertTrue(pdfText.contains("09:30 - 10:30"))
        assertTrue(pdfText.contains("/URI (https://www.google.com/maps/dir/?api=1&destination=41.1472%2C-8.6066&travelmode=walking)"))

        assertFalse(pdfText.contains("Hidden Car"))
        assertFalse(pdfText.contains("Private trip budget"))
        assertFalse(pdfText.contains("Private day 2 note"))
        assertFalse(pdfText.contains("Private window seat note"))
        assertFalse(pdfText.contains("Private PIN"))
        assertFalse(pdfText.contains("LELLO-7788"))
        assertFalse(pdfText.contains("TF-SECRET-99"))
        assertFalse(pdfText.contains("private.example"))
        assertFalse(pdfText.contains("Dinner at Cantinho"))
    }

    @Test
    fun `paginates cleanly for multi-day itineraries with many stops`() {
        val base = sampleSnapshot()
        val extraStops = (0 until 16).map { idx ->
            ItineraryStop(
                id = "extra-$idx",
                tripId = "trip-1",
                dayDate = "2026-05-15",
                position = idx,
                category = StopCategory.ACTIVITY,
                title = "Viewpoint Stop ${idx + 1}",
                start = LocalMoment("2026-05-15", "%02d:00".format(8 + idx / 2), "Europe/Lisbon"),
                location = PlaceLocation("Viewpoint ${idx + 1}", "Rua das Flores ${10 + idx}, Porto", 41.14 + idx * 0.001, -8.61),
                createdAt = "2026-05-01T10:00:00Z",
                updatedAt = "2026-05-01T10:00:00Z",
            )
        }
        val snapshot = base.copy(
            days = base.days.map { if (it.date == "2026-05-15") it.copy(stops = extraStops) else it },
        )
        val days = DateTimeFormatting.buildDisplayDays(snapshot)
        val doc = ItineraryShareFormatter.buildDocument(snapshot, days, ItineraryShareScope.TRIP, null)
        val pdfText = String(ItineraryShareFormatter.generatePdfBytes(doc), StandardCharsets.ISO_8859_1)

        assertEquals("porto-weekend-itinerary.pdf", doc.filename)
        assertTrue(Regex("Page 1 of [2-9]").containsMatchIn(pdfText))
        assertTrue(Regex("Page 2 of [2-9]").containsMatchIn(pdfText))
    }
}
