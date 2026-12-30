package app.illuc.backend.explore

import app.illuc.backend.itinerary.Location
import app.illuc.backend.maps.LocationMetadata
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

class ExploreRankingTest {
    @Test
    fun `provider identity and name with nearby coordinates deduplicate conservatively`() {
        val source = Location("Museum", latitude = 38.7, longitude = -9.1, metadata = LocationMetadata(source = "osm", sourceId = "node:17"))
        val sameSource = source.copy(name = "National Museum", latitude = 38.7002)
        val sameNameNearby = Location("Museum", latitude = 38.7001, longitude = -9.1001)
        val sameNameFarAway = Location("Museum", latitude = 38.8, longitude = -9.1)
        val differentName = Location("Gallery", latitude = 38.7, longitude = -9.1)

        assertTrue(ExploreRanking.samePlace(source, sameSource))
        assertTrue(ExploreRanking.samePlace(source, sameNameNearby))
        assertFalse(ExploreRanking.samePlace(source, sameNameFarAway))
        assertFalse(ExploreRanking.samePlace(source, differentName))
        assertFalse(ExploreRanking.samePlace(source, source.copy(metadata = source.metadata!!.copy(sourceId = "node:18"))))
        assertNotEquals(ExploreRanking.identity(source), ExploreRanking.identity(sameNameNearby))
    }

    @Test
    fun `rain prioritizes indoor ideas within a section while keeping deterministic order`() {
        val outdoor = suggestion("Park", ExploreCategory.OUTDOORS, indoor = false, distance = 80.0)
        val indoor = suggestion("Museum", ExploreCategory.SIGHTS, indoor = true, distance = 900.0)
        val candidates = listOf(outdoor, indoor)

        assertEquals(listOf("Museum", "Park"), ExploreRanking.diverseOrder(candidates, rainy = true).map { it.location.name })
        assertEquals(listOf("Park", "Museum"), ExploreRanking.diverseOrder(candidates, rainy = false).map { it.location.name })
        assertEquals(ExploreRanking.diverseOrder(candidates, rainy = true), ExploreRanking.diverseOrder(candidates, rainy = true))
    }

    @Test
    fun `category tags distinguish markets and parks from unrelated names`() {
        fun classify(tag: String) = ExploreRanking.category(Location("Example", metadata = LocationMetadata(category = tag)))
        assertEquals(ExploreCategory.FOOD, classify("marketplace"))
        assertEquals(ExploreCategory.OUTDOORS, classify("leisure.park"))
        assertEquals(ExploreCategory.OTHER, classify("parking"))
        assertEquals(ExploreCategory.SHOPPING, classify("shop.barber"))
    }

    @Test
    fun `preserve notability order when the less prominent landmark is closer`() {
        val major = suggestion("Fort", ExploreCategory.SIGHTS, false, 900.0).copy(section = ExploreSection.HIGHLIGHTS)
        val nearby = suggestion("Gallery", ExploreCategory.SIGHTS, true, 80.0).copy(section = ExploreSection.HIGHLIGHTS)
        val highlights = listOf(major, nearby)
        assertEquals(highlights, ExploreRanking.diverseOrder(highlights, false))
        assertEquals(listOf(nearby, major), ExploreRanking.diverseOrder(highlights, true))
    }

    @Test
    fun `opening hours reports only supported date and time schedules`() {
        val monday = LocalDate.parse("2026-03-16")
        val sunday = LocalDate.parse("2026-03-22")

        assertEquals(
            ExploreHoursStatus.OPEN,
            OpeningHoursEvaluator.evaluate("Mo-Fr 09:00-18:00; Sa 10:00-14:00", monday, LocalTime.of(17, 30)),
        )
        assertEquals(
            ExploreHoursStatus.CLOSED,
            OpeningHoursEvaluator.evaluate("Mo-Fr 09:00-18:00; Sa 10:00-14:00", monday, LocalTime.of(18, 0)),
        )
        assertEquals(
            ExploreHoursStatus.CLOSED,
            OpeningHoursEvaluator.evaluate("Mo-Fr 09:00-18:00; Sa 10:00-14:00", sunday, LocalTime.NOON),
        )
        assertEquals(ExploreHoursStatus.OPEN, OpeningHoursEvaluator.evaluate("24/7", monday, LocalTime.MIDNIGHT))
        assertEquals(null, OpeningHoursEvaluator.evaluate("sunrise-sunset", monday, LocalTime.NOON))
        assertEquals(null, OpeningHoursEvaluator.evaluate("Mo-Fr 09:00-18:00", monday, null))
    }

    private fun suggestion(
        name: String,
        category: ExploreCategory,
        indoor: Boolean,
        distance: Double,
    ) = ExploreSuggestion(
        key = name.lowercase(),
        location = PinnedLocation(name, latitude = 38.7, longitude = -9.1),
        category = category,
        section = ExploreSection.NEARBY,
        reason = "Nearby place.",
        indoor = indoor,
        free = false,
        dismissed = false,
        distanceMeters = distance,
    )
}
