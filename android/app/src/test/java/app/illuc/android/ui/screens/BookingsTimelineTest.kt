package app.illuc.android.ui.screens

import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.UserSummary
import app.illuc.android.ui.maps.TripWorkspaceNav
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.FeaturedTicketItem
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingsTimelineTest {
    private val outbound = ItineraryStop(
        id = "stop-out",
        tripId = "trip-1",
        dayDate = "2027-05-14",
        position = 0,
        category = StopCategory.FLIGHT,
        title = "Paris to Porto",
        start = LocalMoment("2027-05-14", "09:15", "Europe/Paris"),
        end = LocalMoment("2027-05-14", "10:40", "Europe/Lisbon"),
        location = null,
        arrivalLocation = null,
        notes = null,
        bookings = emptyList(),
        createdAt = "2027-01-01T00:00:00Z",
        updatedAt = "2027-01-01T00:00:00Z",
    )

    private val returnStop = ItineraryStop(
        id = "stop-ret",
        tripId = "trip-1",
        dayDate = "2027-05-18",
        position = 0,
        category = StopCategory.FLIGHT,
        title = "Porto to Paris",
        start = LocalMoment("2027-05-18", "18:25", "Europe/Lisbon"),
        end = LocalMoment("2027-05-18", "21:45", "Europe/Paris"),
        location = null,
        arrivalLocation = null,
        notes = null,
        bookings = emptyList(),
        createdAt = "2027-01-01T00:00:00Z",
        updatedAt = "2027-01-01T00:00:00Z",
    )

    private val roundTripBooking = TripBooking(
        id = "bk-rt",
        title = "TAP Roundtrip",
        category = BookingCategory.TRANSPORT,
        stopIds = listOf("stop-out", "stop-ret"),
        provider = "TAP Air Portugal",
        referenceCode = "TAP-999",
    )

    private val stayBooking = TripBooking(
        id = "bk-stay",
        title = "Porto River",
        category = BookingCategory.STAY,
        stopIds = emptyList(),
        provider = "Ribeira",
        referenceCode = "HTL-2027",
        start = LocalMoment("2027-05-14", "15:00", "Europe/Lisbon"),
        end = LocalMoment("2027-05-18", "11:00", "Europe/Lisbon"),
    )

    @Test
    fun `expands multi-stop confirmation into separate Outbound and Return rows with local times`() {
        val (past, upcoming) = BookingsTimeline.buildEvents(
            bookings = listOf(roundTripBooking, stayBooking),
            stopsById = mapOf(outbound.id to outbound, returnStop.id to returnStop),
            tripHomeTimeZone = "Europe/Lisbon",
            today = LocalDate.of(2027, 5, 1),
        )

        assertTrue(past.isEmpty())
        assertEquals(3, upcoming.size)
        assertEquals("bk-rt:stop-out", upcoming[0].id)
        assertEquals("Outbound", upcoming[0].legLabel)
        assertEquals("09:15 - 10:40", upcoming[0].localTimeRange)
        assertEquals("Paris -> Lisbon", upcoming[0].localTimeZone)

        assertEquals("bk-stay", upcoming[1].id)
        assertEquals(null, upcoming[1].legLabel)

        assertEquals("bk-rt:stop-ret", upcoming[2].id)
        assertEquals("Return", upcoming[2].legLabel)
        assertEquals("18:25 - 21:45", upcoming[2].localTimeRange)
        assertEquals("Lisbon -> Paris", upcoming[2].localTimeZone)
    }

    @Test
    fun `inline next pass attaches once to the matching event leg`() {
        val (_, upcoming) = BookingsTimeline.buildEvents(
            bookings = listOf(roundTripBooking),
            stopsById = mapOf(outbound.id to outbound, returnStop.id to returnStop),
            tripHomeTimeZone = "Europe/Lisbon",
            today = LocalDate.of(2027, 5, 1),
        )
        val ticket = Ticket(
            id = "tk-ret",
            bookingId = "bk-rt",
            uploaderId = "u1",
            label = "Return pass",
            holderIds = listOf("u1"),
            recipientIds = listOf("u1"),
            stopId = "stop-ret",
            mediaType = "application/pdf",
            sizeBytes = 1024,
        )
        val featured = FeaturedTicketItem(
            booking = roundTripBooking,
            ticketState = TicketWithOfflineState(ticket, TicketOfflineStatus.AVAILABLE_OFFLINE),
            stop = returnStop,
            relevantDate = "2027-05-18",
            relevantTime = "18:25",
        )

        val inlineId = BookingsTimeline.findInlineNextPassEventId(upcoming, listOf(featured))
        assertEquals("bk-rt:stop-ret", inlineId)
    }

    @Test
    fun `offers Mine filter only when multi-member or partially assigned`() {
        val ana = TripMember(UserSummary("u1", "ana", "Ana"), TripRole.OWNER, "")
        val joao = TripMember(UserSummary("u2", "joao", "Joao"), TripRole.EDITOR, "")
        val anaPass = TicketWithOfflineState(
            Ticket("tk-1", "bk-rt", "u1", "Pass", listOf("u1"), listOf("u1"), mediaType = "application/pdf", sizeBytes = 100),
            TicketOfflineStatus.AVAILABLE_OFFLINE,
        )

        assertFalse(BookingsTimeline.shouldOfferMineFilter(listOf(anaPass), listOf(ana), "u1", 1, 1))
        assertFalse(BookingsTimeline.shouldOfferMineFilter(listOf(anaPass), listOf(ana, joao), "u1", 2, 1))
        val joaoPass = anaPass.copy(ticket = anaPass.ticket.copy(holderIds = listOf("u2")))
        assertTrue(BookingsTimeline.shouldOfferMineFilter(listOf(joaoPass), listOf(ana, joao), "u1", 2, 1))
        assertTrue(BookingsTimeline.shouldOfferMineFilter(listOf(anaPass), listOf(ana), "u1", 1, 2))
    }

    @Test
    fun `undated empty trip opens in Saved and never defaults new stop day to today`() {
        val undatedTrip = Trip(
            id = "trip-open",
            title = "Someday in Kyoto",
            description = null,
            startDate = null,
            endDate = null,
            homeTimeZone = null,
            revision = 1,
            createdAt = "2027-01-01T00:00:00Z",
            updatedAt = "2027-01-01T00:00:00Z",
            role = TripRole.OWNER,
            memberCount = 1,
        )
        val undatedSnapshot = TripSnapshot(
            trip = undatedTrip,
            days = emptyList(),
            savedPlaces = emptyList(),
            savedRoutes = emptyList(),
            snapshotVersion = 1,
            generatedAt = "2027-01-01T00:00:00Z",
        )

        assertTrue(TripWorkspaceNav.isUndatedEmptyTrip(undatedTrip, 0))
        assertEquals(TripWorkspaceTab.SAVED, TripWorkspaceNav.resolveInitialDestination(undatedSnapshot, 0))
        assertEquals("", DateTimeFormatting.defaultStopDayDate(undatedSnapshot, null))

        val datedSnapshot = undatedSnapshot.copy(
            trip = undatedTrip.copy(startDate = "2027-05-14", endDate = "2027-05-16"),
            days = listOf(ItineraryDay("2027-05-14", emptyList())),
        )
        assertEquals(TripWorkspaceTab.PLAN, TripWorkspaceNav.resolveInitialDestination(datedSnapshot, 1))
        assertEquals("2027-05-14", DateTimeFormatting.defaultStopDayDate(datedSnapshot, null))
    }

    @Test
    fun `tab back stack preserves in-trip history and add options dispatch cleanly`() {
        assertEquals(listOf("Plan", "Explore", "Saved", "Bookings"), TripWorkspaceTab.entries.map { it.label })
        assertTrue(TripWorkspaceTab.EXPLORE.supportsMap)
        var stack = emptyList<TripWorkspaceTab>()
        stack = TripWorkspaceNav.pushTabHistory(stack, TripWorkspaceTab.PLAN, TripWorkspaceTab.SAVED)
        stack = TripWorkspaceNav.pushTabHistory(stack, TripWorkspaceTab.SAVED, TripWorkspaceTab.BOOKINGS)
        val (firstPop, afterFirst) = TripWorkspaceNav.popTabHistory(stack)
        val (secondPop, afterSecond) = TripWorkspaceNav.popTabHistory(afterFirst)
        assertEquals(TripWorkspaceTab.SAVED, firstPop)
        assertEquals(TripWorkspaceTab.PLAN, secondPop)
        assertTrue(afterSecond.isEmpty())

        val invoked = mutableListOf<String>()
        val handlers = BookingAddHandlers(
            openReservationEditor = { invoked += "reservation" },
            openStayEditor = { invoked += "stay" },
            openTransportationEditor = { invoked += "transportation" },
            openFileOrLinkEditor = { invoked += "file_link" },
        )
        BookingAddOption.entries.forEach { dispatchBookingAddOption(it, handlers) }
        assertEquals(listOf("reservation", "stay", "transportation", "file_link"), invoked)
    }
}
