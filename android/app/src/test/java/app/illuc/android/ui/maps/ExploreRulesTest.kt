package app.illuc.android.ui.maps

import app.illuc.android.data.model.DayWeather
import app.illuc.android.data.model.ExploreSuggestion
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.WeatherKind
import app.illuc.android.data.model.WeatherHourlyPoint
import app.illuc.android.ui.state.plannerRainHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExploreRulesTest {
    private fun suggestion(
        key: String,
        category: String = "food",
        indoor: Boolean = true,
        free: Boolean = false,
        dismissed: Boolean = false,
    ) = ExploreSuggestion(
        key = key,
        location = PlaceLocation(key, latitude = 38.7, longitude = -9.1),
        category = category,
        section = "nearby",
        reason = "A useful local idea",
        indoor = indoor,
        free = free,
        dismissed = dismissed,
    )

    @Test
    fun `filters combine category attributes and personal dismissed scope`() {
        val ideas = listOf(
            suggestion("food", category = "food", indoor = true, free = true),
            suggestion("sights", category = "sights", indoor = true, free = true),
            suggestion("outdoor", category = "outdoors", indoor = false, dismissed = true),
        )

        assertEquals(listOf("food"), filterExploreSuggestions(ideas, setOf(ExploreFilter.FOOD, ExploreFilter.INDOOR)).map { it.key })
        assertEquals(listOf("outdoor"), filterExploreSuggestions(ideas, setOf(ExploreFilter.DISMISSED, ExploreFilter.OUTDOORS)).map { it.key })
        val selected = setOf(ExploreFilter.FOOD, ExploreFilter.SIGHTS, ExploreFilter.FREE)
        assertEquals(listOf("food", "sights"), filterExploreSuggestions(ideas, selected).map { it.key })
        assertEquals(2, filterExploreSuggestions(ideas, emptySet()).size)
    }

    @Test
    fun `gap minutes require timed visits and known travel and subtract travel conservatively`() {
        val previous = stop(
            id = "after",
            start = LocalMoment("2027-05-15", "11:00"),
            durationMinutes = 60,
        )
        val next = stop(id = "before", start = LocalMoment("2027-05-15", "13:15"))

        assertEquals(60, freeMinutesBetween(previous, next, travelSeconds = 15 * 60.0))
        assertEquals(59, freeMinutesBetween(previous, next, travelSeconds = 15 * 60.1))
        assertNull(freeMinutesBetween(previous, next, travelSeconds = null))
        assertNull(freeMinutesBetween(previous.copy(durationMinutes = null), next, travelSeconds = 900.0))
    }

    @Test
    fun `rain preference comes from an actual forecast signal`() {
        val rainy = DayWeather("2027-05-15", WeatherKind.FORECAST, "Lisbon", 38.7, -9.1, weatherCode = 61,
            tempMinC = 14.0, tempMaxC = 18.0)
        val typicalRain = rainy.copy(kind = WeatherKind.TYPICAL)
        val likelyRain = rainy.copy(weatherCode = 3, precipitationProbabilityPct = 70)

        assertTrue(isRainyForecast(rainy))
        assertTrue(isRainyForecast(likelyRain))
        assertFalse(isRainyForecast(typicalRain))
        assertFalse(isRainyForecast(null))
        val hourly = listOf(
            WeatherHourlyPoint("09:00", 0, 13.0),
            WeatherHourlyPoint("10:00", 61, 14.0),
            WeatherHourlyPoint("11:00", 3, 14.0, precipitationProbabilityPct = 70),
        )
        assertEquals(listOf(10, 11), rainy.copy(hourly = hourly).plannerRainHours())
        assertTrue(typicalRain.copy(hourly = hourly).plannerRainHours().isEmpty())
    }

    @Test
    fun `fallback omits linked stays and independently pinned matches`() {
        val time = "2026-01-01T00:00:00Z"
        val trip = Trip("trip", "Lisbon", revision = 1, createdAt = time, updatedAt = time)
        val hotel = PlaceLocation("Hotel", latitude = 38.7, longitude = -9.1)
        val snapshot = TripSnapshot(
            trip = trip,
            days = emptyList(),
            generatedAt = time,
            stays = listOf(
                TripStay("stay", trip.id, "Lodging", location = hotel, savedPlaceId = "linked", createdAt = time, updatedAt = time),
            ),
            savedPlaces = listOf(
                SavedPlace("linked", trip.id, hotel.copy(name = "Old name"), createdAt = time, updatedAt = time),
                SavedPlace("near", trip.id, hotel.copy(latitude = 38.7001), createdAt = time, updatedAt = time),
                SavedPlace("far", trip.id, hotel.copy(latitude = 39.0), createdAt = time, updatedAt = time),
            ),
        )
        assertEquals(listOf("far"), unplannedExplorePlaces(snapshot).map { it.id })
    }

    private fun stop(
        id: String,
        start: LocalMoment? = null,
        durationMinutes: Int? = null,
    ) = ItineraryStop(
        id = id,
        tripId = "trip-1",
        dayDate = "2027-05-15",
        position = 0,
        category = StopCategory.ACTIVITY,
        title = id,
        start = start,
        durationMinutes = durationMinutes,
        createdAt = "2027-01-01T00:00:00Z",
        updatedAt = "2027-01-01T00:00:00Z",
    )
}
