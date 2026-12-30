package app.illuc.backend.explore

import app.illuc.backend.itinerary.Location
import app.illuc.backend.maps.Coordinates
import app.illuc.backend.maps.FOOD_MATCH_KM
import app.illuc.backend.maps.FoodEntry
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.PlaceSearchRanking
import app.illuc.backend.maps.foodEntriesByName

internal fun localFoodEntry(location: Location): FoodEntry? {
    val point = Coordinates(location.latitude ?: return null, location.longitude ?: return null)
    val entries = foodEntriesByName(location.name)
    return entries.firstOrNull {
        PlaceSearchRanking.haversineKm(point, Coordinates(it.latitude, it.longitude)) <= FOOD_MATCH_KM
    }
}

internal fun LocationMetadata?.withFoodSource(guide: FoodEntry?): LocationMetadata? {
    if (guide == null) return this
    val source = "Local food tip source: ${guide.source}"
    val credits = this?.attribution.orEmpty()
    if (source in credits || credits.size >= 8) return this
    return (this ?: LocationMetadata()).copy(attribution = credits + source)
}
