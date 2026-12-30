package app.illuc.backend

import app.illuc.backend.explore.localFoodEntry
import app.illuc.backend.itinerary.Location
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocalFoodGuideTest {
    private val cafe = Location("CAFE Santiago", latitude = 41.1458, longitude = -8.6053)

    @Test
    fun `guide accepts local spelling variations but rejects lookalikes and absent coordinates`() {
        assertTrue(localFoodEntry(cafe)?.tip.orEmpty().contains("francesinha"))
        assertNull(localFoodEntry(cafe.copy(name = "Hotel Café Santiago")))
        assertNull(localFoodEntry(cafe.copy(latitude = 38.7, longitude = -9.1)))
        assertNull(localFoodEntry(cafe.copy(longitude = null)))
    }

    @Test
    fun `places with names in non-Latin scripts stay distinct`() {
        val ramen = Location("一蘭", latitude = 35.694, longitude = 139.702)
        assertTrue(localFoodEntry(ramen)?.tip.orEmpty().contains("tonkotsu"))
        assertNull(localFoodEntry(ramen.copy(name = "別の店")))
    }
}
