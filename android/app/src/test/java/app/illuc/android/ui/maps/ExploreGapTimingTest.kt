package app.illuc.android.ui.maps

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.CalculatedRoute
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.OpeningInterval
import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.data.model.MultiLineGeometry
import app.illuc.android.data.model.RouteLeg
import app.illuc.android.data.model.RouteResponse
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.ui.state.canReportDelay
import app.illuc.android.util.TravelLegEstimateStatus
import app.illuc.android.util.TravelLegSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExploreGapTimingTest {
    private val date = "2027-05-10"
    private val anchors = ExploreGapAnchors(date, "museum", "castle")
    private val first = visit("museum", "10:30").copy(durationMinutes = 76)
    private val second = visit("castle", "15:00")
    private val direct = TravelLegSummary("museum", "castle", "castle", TravelLegMode.WALKING,
        durationSeconds = 28 * 60.0, status = TravelLegEstimateStatus.ESTIMATED)

    @Test
    fun `detour replaces the direct leg and calculates arrival and remaining time`() {
        val gap = requireNotNull(anchors.resolve(listOf(ItineraryDay(date, listOf(first, second)))))
        val route = GapWalkingRoute.from(walkingRoute(600.0, 1_320.0))
        val timing = calculateGapTiming(gap, direct, route, durationMinutes = 60)

        assertEquals(166, freeMinutesBetween(first, second, direct.durationSeconds))
        assertEquals("2h 46m", formatExploreDuration(166))
        assertEquals("11:56", timing.visitStart?.time)
        assertEquals("12:56", timing.visitEnd?.time)
        assertEquals("13:18", timing.arrival?.time)
        assertEquals(102, timing.bufferMinutes)
        assertEquals(4, timing.extraTravelMinutes)
    }

    @Test
    fun `each walking leg rounds up and a negative buffer remains visible`() {
        val gap = ExploreGap(anchors, first, second, position = 1)
        val route = GapWalkingRoute.from(walkingRoute(601.0, 1_321.0))
        val timing = calculateGapTiming(gap, direct.copy(mode = TravelLegMode.DRIVING), route, durationMinutes = 180)
        assertEquals("11:57", timing.visitStart?.time)
        assertEquals("15:20", timing.arrival?.time)
        assertEquals(-20, timing.bufferMinutes)
        assertEquals(6, timing.extraTravelMinutes)
        assertFalse(timing.replacesWalking)
    }

    @Test
    fun `arrival uses the following stop zone and ambiguous times are withheld`() {
        val route = GapWalkingRoute.from(walkingRoute(600.0, 1_320.0))
        val after = first.copy(start = first.start?.copy(timeZone = "Europe/Lisbon"))
        val before = second.copy(start = second.start?.copy(time = "16:00", timeZone = "Europe/Madrid"))
        val timing = calculateGapTiming(ExploreGap(anchors, after, before, position = 1), direct, route, durationMinutes = 60)
        assertEquals("14:18", timing.arrival?.time)
        assertEquals("Europe/Madrid", timing.arrival?.timeZone)
        assertEquals(102, timing.bufferMinutes)
        val ambiguousDate = "2027-10-31"
        val autumnFirst = first.copy(dayDate = ambiguousDate, start = LocalMoment(ambiguousDate, "01:30", "Europe/Lisbon"))
        val autumnSecond = second.copy(dayDate = ambiguousDate, start = LocalMoment(ambiguousDate, "15:00", "Europe/Lisbon"))
        assertNull(freeMinutesBetween(autumnFirst, autumnSecond, 1_680.0))
    }

    @Test
    fun `missing legs never produce an arrival or fit estimate`() {
        val gap = ExploreGap(anchors, first, second, position = 1)
        val original = walkingRoute(600.0, 1_320.0)
        listOf(
            original.copy(legs = original.legs.take(1)),
            original.copy(order = listOf(0, 2, 1)),
            walkingRoute(Double.NaN, 1_320.0),
            walkingRoute(600.0, Double.POSITIVE_INFINITY),
            walkingRoute(-5.0, 1_320.0),
        ).forEach { invalid ->
            val walking = GapWalkingRoute.from(invalid)
            assertNull(walking)
            val timing = calculateGapTiming(gap, direct, walking, durationMinutes = 60)
            assertNull(timing.visitStart)
            assertNull(timing.arrival)
            assertNull(timing.bufferMinutes)
        }
        assertNull(freeMinutesBetween(first, second, Double.NaN))
        assertNull(freeMinutesBetween(first, second.copy(start = second.start?.copy(date = "2027-05-11")), 1_680.0))
    }

    @Test
    fun `insertion uses current order and requires adjacent anchors`() {
        val prior = visit("earlier", "08:00")
        val stops = listOf(prior, first, second)
        assertEquals(2, anchors.resolve(listOf(ItineraryDay(date, stops)))?.position)
        val ordered = stops.mapIndexed { index, stop -> stop.copy(position = index) }
        assertEquals(2, anchors.resolve(listOf(ItineraryDay(date, ordered.reversed())))?.position)
        assertNull(anchors.resolve(listOf(ItineraryDay(date, listOf(first, prior, second)))))
        assertNull(anchors.resolve(listOf(ItineraryDay(date, stops - second))))
        assertNull(anchors.resolve(listOf(ItineraryDay("2027-05-11", stops))))
    }

    @Test
    fun `a stale detour is distinct from routing being unavailable`() {
        val route = walkingRoute(600.0, 1_320.0)
        assertTrue(isStaleGapRoute(ApiResult.Success(RouteResponse(route, tripRevision = 3)), expectedRevision = 2))
        assertTrue(isStaleGapRoute(ApiResult.Failure(ApiError.StaleRevision("Changed", 2, 3)), expectedRevision = 2))
        assertTrue(isStaleGapRoute(ApiResult.Failure(ApiError.ServerError(409, "conflict", "Conflict")), expectedRevision = 2))
        assertFalse(isStaleGapRoute(ApiResult.Success(RouteResponse(route)), expectedRevision = 2))
        assertFalse(isStaleGapRoute(ApiResult.Failure(ApiError.ConnectionFailed("Offline")), expectedRevision = 2))
    }

    @Test
    fun `opening windows cover the whole visit and waiting reduces the arrival buffer`() {
        val gap = ExploreGap(anchors, first, second, position = 1)
        val route = GapWalkingRoute.from(walkingRoute(600.0, 1_320.0))
        val timing = calculateGapTiming(gap, direct, route, durationMinutes = 60)
        val windows = listOf(OpeningInterval(720, 780), OpeningInterval(540, 718))
        assertTrue(gap.couldVisit(windows, null))
        assertFalse(gap.couldVisit(emptyList(), null))
        assertFalse(gap.couldVisit(listOf(OpeningInterval(500, 570)), null))
        val open = timing.fitOpeningHours(windows, null)
        assertEquals(GapHours.OPEN, open.hours)
        assertEquals(4, open.waitMinutes)
        assertEquals("12:00", open.visitStart?.time)
        assertEquals("13:00", open.visitEnd?.time)
        assertEquals("13:22", open.arrival?.time)
        assertEquals(98, open.bufferMinutes)
        assertEquals(GapHours.CLOSED, timing.fitOpeningHours(listOf(OpeningInterval(720, 779)), null).hours)
        assertEquals(GapHours.UNKNOWN, timing.fitOpeningHours(windows, "Asia/Tokyo").hours)
        assertEquals(GapHours.UNKNOWN, timing.fitOpeningHours(null, null).hours)
        assertEquals("24:00", 1440.asClock())
    }

    @Test
    fun `only timed visits ending today can report a later departure`() {
        assertTrue(first.canReportDelay())
        assertFalse(first.copy(start = null).canReportDelay())
        assertFalse(first.copy(end = LocalMoment("2027-05-11", "02:00")).canReportDelay())
        assertFalse(visit("late", "23:30").copy(durationMinutes = 45).canReportDelay())
    }

    @Test
    fun `delayed departures replace planned durations and skipped stops are bypassed`() {
        val delayed = first.copy(progress = PlannerProgress.DELAYED, departureTime = "12:30")
        val skipped = visit("tour", "12:05").copy(progress = PlannerProgress.SKIPPED)
        assertNull(gapInterval(delayed, skipped))
        assertNull(gapInterval(skipped, second))
        assertEquals(122, freeMinutesBetween(delayed, second, direct.durationSeconds))
        val plan = DayRoutingEngine.buildDayRoutePlan(date, listOf(delayed, skipped, second))
        assertEquals(listOf(DayConnectionKey(first.id, second.id)), plan.descriptors.map { it.key })
    }

    private fun visit(id: String, time: String) = ItineraryStop(
        id = id, tripId = "trip", dayDate = date, position = 0, category = StopCategory.ACTIVITY,
        title = id, start = LocalMoment(date, time), createdAt = date, updatedAt = date,
    )

    private fun walkingRoute(firstSeconds: Double, secondSeconds: Double) = CalculatedRoute(
        order = listOf(0, 1, 2),
        geometry = MultiLineGeometry("MultiLineString", emptyList()),
        legs = listOf(RouteLeg(0, 1, 100.0, firstSeconds), RouteLeg(1, 2, 200.0, secondSeconds)),
        attribution = emptyList(),
        distanceMeters = 300.0,
        durationSeconds = firstSeconds + secondSeconds,
    )
}
