package app.illuc.backend.maps

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.Normalizer

// The coordinates bound editorial matches. Only providers or saved places supply pins.
@Serializable
internal data class FoodEntry(
    val latitude: Double,
    val longitude: Double,
    val names: List<String>,
    val tip: String,
    val source: String,
)

internal const val FOOD_MATCH_KM = 0.5

private val foodGuide by lazy {
    val resource = requireNotNull(FoodEntry::class.java.getResourceAsStream("/local-food.json"))
    resource.bufferedReader().use { Json.decodeFromString<List<FoodEntry>>(it.readText()) }
}

private val foodByName by lazy {
    foodGuide.flatMap { entry ->
        entry.names.map { name -> foodName(name) to entry }
    }.groupBy({ it.first }, { it.second })
}

private val separators = Regex("[^\\p{L}\\p{N}]+")
private val accents = Regex("\\p{InCombiningDiacriticalMarks}+")

private fun foodName(name: String): String {
    val decomposed = Normalizer.normalize(name, Normalizer.Form.NFD)
    return decomposed.replace(accents, "").lowercase().replace(separators, " ").trim()
}

internal fun foodEntriesByName(name: String): List<FoodEntry> = foodByName[foodName(name)].orEmpty()

// Give nearby guide entries a chance to appear before the provider's raw result limit.
internal fun localFoodNames(area: PlaceArea): List<String> = foodGuide.filter { entry ->
    val point = Coordinates(entry.latitude, entry.longitude)
    when (area) {
        is PlaceArea.Bounds -> PlaceSearchRanking.isInsideBounds(point, area)
        is PlaceArea.Circle -> PlaceSearchRanking.haversineKm(point, area.center) <= area.radiusMeters / 1000.0 + FOOD_MATCH_KM
    }
}.flatMap { it.names }.distinct().take(24)
