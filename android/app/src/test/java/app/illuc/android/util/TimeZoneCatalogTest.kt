package app.illuc.android.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TimeZoneCatalogTest {

    @Test
    fun `Pol, Poland, Warsaw, and Warszawa all surface Warsaw Poland Europe Warsaw first`() {
        val queries = listOf("Pol", "pol", "Poland", "POLAND", "Warsaw", "Warszawa", "warszawa", "Polska", "Europe/Warsaw")
        val winterDate = LocalDate.of(2026, 1, 15)

        for (query in queries) {
            val results = TimeZoneCatalog.search(query, referenceDate = winterDate)
            assertTrue("Expected non-empty results for '$query'", results.isNotEmpty())
            val first = results.first()
            assertEquals("Query '$query' should rank Europe/Warsaw first", "Europe/Warsaw", first.entry.id)
            assertEquals("Warsaw, Poland", first.entry.displayTitle)
            assertEquals("UTC+01:00", first.utcOffsetLabel)
        }
    }

    @Test
    fun `diacritic tolerant and local city aliases resolve to the right canonical zone`() {
        val date = LocalDate.of(2026, 6, 15)

        assertEquals("Europe/Warsaw", TimeZoneCatalog.search("Kraków", date).first().entry.id)
        assertEquals("Europe/Warsaw", TimeZoneCatalog.search("Krakow", date).first().entry.id)
        assertEquals("Europe/Warsaw", TimeZoneCatalog.search("Łódź", date).first().entry.id)
        assertEquals("Europe/Warsaw", TimeZoneCatalog.search("Lodz", date).first().entry.id)
        assertEquals("Europe/Warsaw", TimeZoneCatalog.search("Gdańsk", date).first().entry.id)
        assertEquals("Europe/Warsaw", TimeZoneCatalog.search("Wroclaw", date).first().entry.id)

        assertEquals("Europe/Zurich", TimeZoneCatalog.search("Zürich", date).first().entry.id)
        assertEquals("Europe/Zurich", TimeZoneCatalog.search("Zurich", date).first().entry.id)
        assertEquals("America/Sao_Paulo", TimeZoneCatalog.search("São Paulo", date).first().entry.id)
        assertEquals("America/Sao_Paulo", TimeZoneCatalog.search("Sao Paulo", date).first().entry.id)
        assertEquals("Europe/Berlin", TimeZoneCatalog.search("München", date).first().entry.id)
        assertEquals("Europe/Berlin", TimeZoneCatalog.search("Munich", date).first().entry.id)
        assertEquals("Europe/Copenhagen", TimeZoneCatalog.search("København", date).first().entry.id)
        assertEquals("Europe/Lisbon", TimeZoneCatalog.search("Lisboa", date).first().entry.id)
        assertEquals("Asia/Tokyo", TimeZoneCatalog.search("Kyoto", date).first().entry.id)
        assertEquals("Asia/Tokyo", TimeZoneCatalog.search("Japan", date).first().entry.id)
        assertEquals("Europe/London", TimeZoneCatalog.search("UK", date).first().entry.id)
        assertEquals("Europe/Istanbul", TimeZoneCatalog.search("Turkey", date).first().entry.id)
        assertEquals("Europe/Istanbul", TimeZoneCatalog.search("Türkiye", date).first().entry.id)
        assertEquals("Africa/Tripoli", TimeZoneCatalog.search("Tripoli", date).first().entry.id)
    }

    @Test
    fun `date relevant UTC offsets reflect winter and summer daylight saving rules`() {
        val winter = LocalDate.of(2026, 1, 15)
        val summer = LocalDate.of(2026, 7, 15)

        val warsawWinter = TimeZoneCatalog.resolveOption("Europe/Warsaw", winter)
        val warsawSummer = TimeZoneCatalog.resolveOption("Europe/Warsaw", summer)
        assertNotNull(warsawWinter)
        assertNotNull(warsawSummer)
        assertEquals("UTC+01:00", warsawWinter!!.utcOffsetLabel)
        assertEquals("UTC+02:00", warsawSummer!!.utcOffsetLabel)

        val nyWinter = TimeZoneCatalog.resolveOption("America/New_York", winter)!!
        val nySummer = TimeZoneCatalog.resolveOption("America/New_York", summer)!!
        assertEquals("UTC-05:00", nyWinter.utcOffsetLabel)
        assertEquals("UTC-04:00", nySummer.utcOffsetLabel)

        val tokyoWinter = TimeZoneCatalog.resolveOption("Asia/Tokyo", winter)!!
        val tokyoSummer = TimeZoneCatalog.resolveOption("Asia/Tokyo", summer)!!
        assertEquals("UTC+09:00", tokyoWinter.utcOffsetLabel)
        assertEquals("UTC+09:00", tokyoSummer.utcOffsetLabel)
    }

    @Test
    fun `multi-token and legacy queries match expected canonical zones`() {
        val summer = LocalDate.of(2026, 7, 15)

        assertEquals("Europe/Warsaw", TimeZoneCatalog.search("Warsaw Poland", summer).first().entry.id)
        assertEquals("Europe/Warsaw", TimeZoneCatalog.search("Poland +2", summer).first().entry.id)
        assertEquals("America/New_York", TimeZoneCatalog.search("New York", summer).first().entry.id)
        assertEquals("Asia/Kolkata", TimeZoneCatalog.search("Asia/Calcutta", summer).first().entry.id)
        assertEquals("Europe/Warsaw", TimeZoneCatalog.canonicalizeTimeZoneId("Poland"))
    }

    @Test
    fun `offline catalog covers worldwide canonical zones and only exposes backend-valid IANA IDs`() {
        val available = ZoneId.getAvailableZoneIds()
        assertTrue("Expected full offline catalog (>350 zones), got ${TimeZoneCatalog.entries.size}", TimeZoneCatalog.entries.size > 350)
        for (entry in TimeZoneCatalog.entries) {
            assertTrue("Zone ${entry.id} must be in ZoneId.getAvailableZoneIds()", entry.id in available)
            assertTrue("Zone ${entry.id} must have a readable city", entry.city.isNotBlank())
            assertTrue("Zone ${entry.id} must have a display title", entry.displayTitle.isNotBlank())
        }

        assertTrue(DateTimeFormatting.isValidTimeZone("Europe/Warsaw"))
        assertTrue(DateTimeFormatting.isValidTimeZone("UTC"))
        assertFalse("Bare numeric offsets must be rejected to match backend validation", DateTimeFormatting.isValidTimeZone("+02:00"))
        assertFalse(DateTimeFormatting.isValidTimeZone("Not/A_Real_Zone"))
    }
}
