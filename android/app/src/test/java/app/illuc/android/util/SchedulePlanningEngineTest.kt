package app.illuc.android.util

import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.data.model.TravelLegPreference
import app.illuc.android.ui.maps.DayRoutingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SchedulePlanningEngineTest {
    private val date = "2026-05-15"
    private val zone = "Europe/Lisbon"

    private fun stop(id: String, start: String, duration: Int? = null) = ItineraryStop(
        id = id, tripId = "trip", dayDate = date, position = 0, category = StopCategory.ACTIVITY, title = id,
        start = LocalMoment(date, start, zone), durationMinutes = duration, createdAt = "", updatedAt = "",
        location = PlaceLocation(id, latitude = 38.71, longitude = if (id == "first") -9.14 else -9.13),
    )

    @Test
    fun `an eighteen minute walk produces an eight minute shortfall on either side of the edit`() {
        val first = stop("first", "10:00", 60)
        val booked = stop("booked", "11:10")
        val key = "stop:first" to "stop:booked"
        val legs = mapOf(key to TravelLegSummary(
            key.first, key.second, booked.id, TravelLegMode.WALKING, durationSeconds = 1080.0,
            status = TravelLegEstimateStatus.ESTIMATED,
        ))
        val stops = listOf(first, booked)
        val days = listOf(ItineraryDay(date, stops))
        val fixed = setOf(booked.id)
        val daily = SchedulePlanningEngine.evaluateDaySchedule(date, stops, null, legs, fixed, zone)
        assertEquals(8, daily.allIssues.single().shortfallMinutes)
        assertTrue(daily.allIssues.single().targetIsFixed)
        val incoming = SchedulePlanningEngine.previewCandidateNeighbors(booked, stops, days, 1, legs, bookedStopIds = fixed)
        val outgoing = SchedulePlanningEngine.previewCandidateNeighbors(first, stops, days, 0, legs, bookedStopIds = fixed)
        assertEquals(8, incoming.previousIssue?.shortfallMinutes)
        assertEquals(8, outgoing.nextIssue?.shortfallMinutes)
    }

    @Test
    fun `disabled missing or failed routes stay unknown and manual travel works without pins`() {
        val first = stop("first", "10:00", 60)
        val booked = stop("booked", "11:10")
        fun summaries(stops: List<ItineraryStop>, enabled: Boolean, failed: Boolean, mode: TravelLegMode) : List<TravelLegSummary> {
            val plan = DayRoutingEngine.buildDayRoutePlan(date, stops, preferences = listOf(
                TravelLegPreference("stop:first", "stop:booked", mode, if (mode == TravelLegMode.TRANSIT) 7 else null),
            ))
            val failedKeys = if (failed) plan.connections.map { it.key }.toSet() else emptySet()
            return DayRoutingEngine.buildLegSummaries(plan, emptyMap(), emptySet(), failedKeys, enabled).second
        }
        val stops = listOf(first, booked)
        assertEquals(TravelLegEstimateStatus.DISABLED, summaries(stops, false, false, TravelLegMode.WALKING).single().status)
        assertEquals(TravelLegEstimateStatus.FAILED, summaries(stops, true, true, TravelLegMode.WALKING).single().status)
        val withoutPin = listOf(first.copy(location = null), booked)
        val missing = summaries(withoutPin, false, false, TravelLegMode.WALKING)
        assertEquals(1, SchedulePlanningEngine.summarizeTravelTotals(missing).missingLocationCount)
        val manual = summaries(withoutPin, false, false, TravelLegMode.TRANSIT)
        assertEquals(420.0, SchedulePlanningEngine.summarizeTravelTotals(manual).totalDurationSeconds, 0.0)
    }

    @Test
    fun `overnight and daylight saving durations advance by elapsed minutes`() {
        assertEquals(
            LocalMoment("2026-05-16", "00:45", zone),
            SchedulePlanningEngine.resolveEffectiveEndMoment(stop("first", "23:15", 90)),
        )
        assertEquals(
            LocalMoment("2026-03-29", "03:00", zone),
            SchedulePlanningEngine.addMinutesToLocalMoment(LocalMoment("2026-03-29", "00:30", zone), 90),
        )
        val autumn = "2026-10-25"
        val start = stop("first", "00:30", 120).copy(dayDate = autumn, start = LocalMoment(autumn, "00:30", zone))
        val next = stop("booked", "02:00").copy(dayDate = autumn, start = LocalMoment(autumn, "02:00", zone))
        val key = "stop:first" to "stop:booked"
        val transfer = TravelLegSummary(key.first, key.second, next.id, TravelLegMode.WALKING,
            durationSeconds = 40 * 60.0, status = TravelLegEstimateStatus.ESTIMATED)
        val evaluation = SchedulePlanningEngine.evaluateDaySchedule(
            autumn, listOf(start, next), null, mapOf(key to transfer), setOf(next.id), zone,
        )
        assertEquals(10, evaluation.allIssues.single().shortfallMinutes)
    }
}
