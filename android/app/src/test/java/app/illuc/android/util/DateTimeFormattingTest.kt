package app.illuc.android.util

import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

class DateTimeFormattingTest {
    @Test
    fun `compact trip header preserves month and year boundaries`() {
        assertEquals("May 14 - 18", DateTimeFormatting.formatCompactRange("2027-05-14", "2027-05-18"))
        assertEquals("May 31 - Jun 1", DateTimeFormatting.formatCompactRange("2027-05-31", "2027-06-01"))
        assertEquals("Dec 31, 2027 - Jan 1, 2028", DateTimeFormatting.formatCompactRange("2027-12-31", "2028-01-01"))
        assertEquals("May 14", DateTimeFormatting.formatCompactRange("2027-05-14", "2027-05-14"))
        assertEquals(null, DateTimeFormatting.formatCompactRange(null, null))
    }

    @Test
    fun `overnight flight preserves local times and time zones regardless of device time zone`() {
        val originalDefault = TimeZone.getDefault()
        try {
            val start = LocalMoment(date = "2026-10-10", time = "22:15", timeZone = "Europe/Lisbon")
            val end = LocalMoment(date = "2026-10-11", time = "17:45", timeZone = "Asia/Tokyo")

            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val inLa = DateTimeFormatting.formatStopTimeRange("2026-10-10", start, end)

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
            val inTokyo = DateTimeFormatting.formatStopTimeRange("2026-10-10", start, end)

            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val inUtc = DateTimeFormatting.formatStopTimeRange("2026-10-10", start, end)

            assertNotNull(inLa)
            assertEquals(inLa, inTokyo)
            assertEquals(inLa, inUtc)
            assertEquals("22:15 Lisbon - 17:45 Tokyo", inLa!!.primary)
            assertEquals("+1d", inLa.dayOffsetBadge)
            assertTrue(inLa.secondaryDetail!!.contains("Europe/Lisbon -> Asia/Tokyo"))
            assertTrue(inLa.secondaryDetail.contains("Arrives"))
        } finally {
            TimeZone.setDefault(originalDefault)
        }
    }

    @Test
    fun `buildDisplayDays includes empty days in trip date range and stop days outside range`() {
        val trip = Trip(
            id = "trip-1",
            title = "Lisbon & Kyoto",
            startDate = "2026-10-10",
            endDate = "2026-10-12",
            homeTimeZone = "Europe/Lisbon",
            revision = 1,
            createdAt = "2026-10-01T10:00:00Z",
            updatedAt = "2026-10-01T10:00:00Z",
        )
        val stop = ItineraryStop(
            id = "stop-1",
            tripId = "trip-1",
            dayDate = "2026-10-14",
            position = 0,
            category = StopCategory.LODGING,
            title = "Late checkout",
            createdAt = "2026-10-01T10:00:00Z",
            updatedAt = "2026-10-01T10:00:00Z",
        )
        val snapshot = TripSnapshot(
            trip = trip,
            days = listOf(ItineraryDay(date = "2026-10-14", stops = listOf(stop))),
            generatedAt = "2026-10-01T10:00:00Z",
        )

        val days = DateTimeFormatting.buildDisplayDays(snapshot)
        assertEquals(listOf("2026-10-10", "2026-10-11", "2026-10-12", "2026-10-14"), days.map { it.date })
        assertTrue(days[0].stops.isEmpty())
        assertTrue(days[1].stops.isEmpty())
        assertTrue(days[2].stops.isEmpty())
        assertEquals(1, days[3].stops.size)
    }

    @Test
    fun `formatLastRefreshed renders explicit relative and absolute timestamp`() {
        val refreshed = Instant.parse("2026-10-10T10:00:00Z")
        val fiveMinutesLater = Instant.parse("2026-10-10T10:05:00Z")
        val formatted = DateTimeFormatting.formatLastRefreshed(
            instant = refreshed,
            now = fiveMinutesLater,
            displayZone = ZoneId.of("UTC"),
        )
        assertEquals("Updated 5m ago (Oct 10, 10:00)", formatted)
        assertEquals("Not synced yet", DateTimeFormatting.formatLastRefreshed(null))
    }
}
