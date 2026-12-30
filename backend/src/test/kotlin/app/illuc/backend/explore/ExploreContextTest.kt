package app.illuc.backend.explore

import app.illuc.backend.itinerary.ItineraryDay
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.trips.Trip
import app.illuc.backend.trips.TripSnapshot
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExploreContextTest {
    private val date = LocalDate.of(2027, 4, 4)
    private val firstId = UUID.randomUUID()
    private val secondId = UUID.randomUUID()
    private val trip = Trip("trip", "Visit", revision = 1, createdAt = "", updatedAt = "")
    private val first = ItineraryStop(
        firstId.toString(), trip.id, date.toString(), 0, StopCategory.ACTIVITY, "Museum",
        start = LocalMoment(date.toString(), "10:00", "Europe/Lisbon"),
        durationMinutes = 60,
        location = Location("Museum", latitude = 41.15, longitude = -8.61),
        createdAt = "", updatedAt = "",
    )
    private val second = first.copy(
        id = secondId.toString(),
        position = 1,
        start = LocalMoment(date.toString(), "13:00", "Europe/Lisbon"),
    )

    private fun snapshot(vararg stops: ItineraryStop) = TripSnapshot(
        trip,
        listOf(ItineraryDay(date.toString(), stops.toList())),
        generatedAt = "",
    )

    @Test
    fun `a gap starts at the end of the visit duration and needs consistent zones`() {
        val gap = ExploreContextResolver.resolve(snapshot(first, second), date, firstId, secondId)
        assertEquals(LocalTime.NOON, gap.targetTime)
        val changedZone = second.copy(start = second.start!!.copy(timeZone = "Europe/Madrid"))
        assertNull(ExploreContextResolver.resolve(snapshot(first, changedZone), date, firstId, secondId).targetTime)
    }

    @Test
    fun `distant departure does not move the search away from the day's visits`() {
        val flight = first.copy(
            category = StopCategory.FLIGHT,
            location = Location("Departure", latitude = 52.3, longitude = 4.7),
            arrivalLocation = first.location,
        )
        val tripDay = snapshot(flight, second)
        val context = ExploreContextResolver.resolve(tripDay, date, null, null)
        assertEquals(41.15, context.center!!.latitude, 0.001)
        val afterLanding = ExploreContextResolver.resolve(tripDay, date, firstId, null)
        assertEquals(41.15, afterLanding.center!!.latitude, 0.001)
    }
}
