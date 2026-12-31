package app.illuc.backend

import app.illuc.backend.explore.OpeningHoursEvaluator
import app.illuc.backend.explore.OpeningInterval
import app.illuc.backend.http.BadRequestException
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.ItineraryDay
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.PlannerProgress
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.TravelLegMode
import app.illuc.backend.itinerary.TravelLegPreference
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.PlaceEnrichment
import app.illuc.backend.planner.DayPlanner
import app.illuc.backend.planner.PlannerRequest
import app.illuc.backend.planner.PlannerRouter
import app.illuc.backend.trips.Trip
import app.illuc.backend.trips.TripBooking
import app.illuc.backend.trips.TripSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class DayPlannerTest {
    private val date = "2027-05-14"
    private val request = PlannerRequest(1, date, flexibleStopIds = listOf("2", "3", "4"), allowRouting = true)
    private val router = PlannerRouter { _, points ->
        val times = mapOf("12" to 10, "23" to 14, "34" to 16, "13" to 8, "32" to 12, "24" to 5)
        points.zipWithNext { a, b -> times.getValue("${a.latitude!!.toInt()}${b.latitude!!.toInt()}") }
    }

    private fun stop(id: Int, time: String, minutes: Int, category: String = "museum", hours: String? = null) = ItineraryStop(
        id.toString(), "trip", date, id - 1, StopCategory.ACTIVITY, "Visit $id",
        start = LocalMoment(date, time, "Europe/Lisbon"),
        durationMinutes = minutes,
        location = Location("Site", latitude = id.toDouble(), longitude = 1.0, metadata = LocationMetadata(category, enrichment = PlaceEnrichment(openingHours = hours))),
        createdAt = "",
        updatedAt = "",
    )

    private val stops = listOf(stop(1, "09:30", 30), stop(2, "10:15", 20, "tourism.viewpoint"), stop(3, "10:50", 20), stop(4, "12:30", 45))

    private fun snapshot(visits: List<ItineraryStop>) = TripSnapshot(
        Trip("trip", "Porto", revision = 1, createdAt = "", updatedAt = ""),
        listOf(ItineraryDay(date, visits)),
        generatedAt = "",
        bookings = listOf(TripBooking("book", "Tour", BookingCategory.ACTIVITY, stopIds = listOf("4"))),
    )

    @Test
    fun `compares provider legs and keeps fixed and booked visits in place`() = runBlocking {
        val result = DayPlanner(snapshot(stops), request, router).preview()
        val option = result.options.single()
        assertEquals(15, option.savedMinutes)
        assertEquals(listOf("3", "2"), option.changedStopIds)
        assertEquals(listOf("1", "3", "2", "4"), option.rows.map { it.stopId })
        assertEquals(listOf(null, 8, 12, 5), option.rows.map { it.travelMinutes })
        assertTrue(option.rows.first().fixed && option.rows.last().fixed)
        assertEquals("12:30", option.rows.last().startTime)
        assertTrue(DayPlanner(snapshot(stops), request.copy(flexibleStopIds = emptyList()), router).preview().options.isEmpty())
    }

    @Test
    fun `delay offers shorter visit or skip without dropping the booking`() = runBlocking {
        val optimized = listOf(stops[0], stop(3, "10:10", 20), stop(2, "10:50", 20), stops[3])
        val delay = request.copy(stopId = "3", progress = PlannerProgress.DELAYED, departureTime = "12:00")
        val result = DayPlanner(snapshot(optimized), delay, router).preview()
        val (shorter, skip, only) = result.options
        assertEquals("12:12", shorter.rows[2].startTime)
        assertEquals(10, shorter.rows[2].durationMinutes)
        assertEquals(PlannerProgress.SKIPPED, skip.rows[2].progress)
        assertEquals(16, skip.rows[3].travelMinutes)
        assertTrue(only.warning!!.contains("7 min late"))
        assertTrue(result.options.all { it.rows[3].startTime == "12:30" && it.rows[1].departureTime == "12:00" })
    }

    @Test
    fun `forecasts and opening windows apply to entire visit`() = runBlocking {
        val outdoor = stop(2, "10:15", 20, "park", "Fr 09:00-11:10,11:30-13:00")
        val day = snapshot(listOf(stops.first(), outdoor, stops.last()))
        val result = DayPlanner(day, request.copy(flexibleStopIds = listOf("2"), rainyHours = listOf(10)), router).preview()
        assertEquals("11:30", result.options.single().rows[1].startTime)
        val dayDate = LocalDate.parse(date)
        assertEquals(listOf(OpeningInterval(0, 1440)), OpeningHoursEvaluator.intervals("24/7", dayDate))
        assertEquals(emptyList<OpeningInterval>(), OpeningHoursEvaluator.intervals("Fr off", dayDate))
        assertNull(OpeningHoursEvaluator.intervals("Fr sunrise-sunset", dayDate))
    }

    @Test
    fun `manual transit preference is preserved and unavailable travel cannot justify a change`() = runBlocking {
        val pref = TravelLegPreference("stop:2", "stop:3", TravelLegMode.TRANSIT, 11, "")
        val day = snapshot(stops).copy(travelLegPreferences = listOf(pref))
        val checked = DayPlanner(day, request, router).preview()
        assertEquals(11, checked.current[2].travelMinutes)
        assertTrue(checked.options.isEmpty())
        val offline = DayPlanner(day, request.copy(allowRouting = false), PlannerRouter { _, _ -> error("Routing disabled") }).preview()
        assertNull(offline.current[1].travelMinutes)
        assertTrue(offline.options.isEmpty())
    }

    @Test
    fun `invalid departure and visits outside the day are rejected`() {
        for (invalid in listOf(
            request.copy(stopId = "2", progress = PlannerProgress.DELAYED, departureTime = "10:00"),
            request.copy(stopId = "2", progress = PlannerProgress.DELAYED, departureTime = "25:01"),
            request.copy(stopId = "another", progress = PlannerProgress.COMPLETED),
        )) {
            assertThrows(BadRequestException::class.java) { runBlocking { DayPlanner(snapshot(stops), invalid, router).preview() } }
        }
    }
}
