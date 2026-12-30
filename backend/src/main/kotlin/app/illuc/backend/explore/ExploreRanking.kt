package app.illuc.backend.explore

import app.illuc.backend.itinerary.Location
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Base64
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal object ExploreRanking {
    private val sectionOrder = listOf(
        ExploreSection.SAVED,
        ExploreSection.HIGHLIGHTS,
        ExploreSection.LOCAL_FOOD,
        ExploreSection.NEARBY,
        ExploreSection.HIDDEN_GEMS,
    )

    fun category(location: Location): ExploreCategory {
        val raw = location.metadata?.category?.lowercase(Locale.ROOT).orEmpty()
        return when {
            raw.hasAny(
                "marketplace", "ice_cream", "biergarten", "food_court", "catering", "restaurant", "cafe", "coffee",
                "food", "fast_food", "bakery", "pub", "bar",
            ) -> ExploreCategory.FOOD

            raw.hasAny(
                "aquarium", "zoo", "artwork", "theme_park", "fort", "cathedral", "palace", "ruins",
                "archaeological_site", "memorial", "museum", "attraction", "tourism", "historic", "monument",
                "castle", "gallery", "viewpoint", "landmark", "theatre", "cinema",
            ) -> ExploreCategory.SIGHTS

            raw.hasAny(
                "nature_reserve", "beach_resort", "wood", "peak", "waterfall", "cliff", "bay", "park", "garden",
                "beach", "nature", "trail", "leisure", "outdoor", "hiking", "playground",
            ) -> ExploreCategory.OUTDOORS

            raw.hasAny("market", "shop", "commercial", "retail", "supermarket", "shopping") -> ExploreCategory.SHOPPING

            else -> ExploreCategory.OTHER
        }
    }

    fun isLandmark(location: Location): Boolean = location.metadata?.category.equals("Landmark", ignoreCase = true) ||
        location.metadata?.enrichment?.wikidataId != null

    fun isIndoor(location: Location, category: ExploreCategory): Boolean {
        val raw = location.metadata?.category?.lowercase(Locale.ROOT).orEmpty()
        return when (category) {
            ExploreCategory.FOOD -> raw.hasAny("restaurant", "cafe", "coffee", "fast_food", "food_court", "bakery", "pub", "bar")
            ExploreCategory.SHOPPING -> raw.hasAny("shop", "supermarket", "retail", "commercial")
            ExploreCategory.SIGHTS -> raw.hasAny("museum", "gallery", "cinema", "theatre", "aquarium")
            ExploreCategory.OUTDOORS, ExploreCategory.OTHER -> false
        }
    }

    fun isFree(location: Location): Boolean = location.metadata?.enrichment?.fee?.trim()?.lowercase(Locale.ROOT) in
        setOf("free", "no", "no fee", "0")

    fun identity(location: Location, savedPlaceId: String? = null): String {
        val savedId = savedPlaceId?.trim()?.takeIf(String::isNotEmpty)
        if (savedId != null) return digest("saved:$savedId")

        val metadata = location.metadata
        val sourceId = metadata?.sourceId?.trim()?.takeIf(String::isNotEmpty)
        val source = metadata?.source?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val identity = if (sourceId != null) {
            "provider:$source:$sourceId"
        } else {
            "place:${normalizeName(location.name)}:${coordinateToken(location.latitude)}:${coordinateToken(location.longitude)}"
        }
        return digest(identity)
    }

    fun samePlace(left: Location, right: Location, maxDistanceMeters: Double = 60.0): Boolean {
        val leftMetadata = left.metadata
        val rightMetadata = right.metadata
        val leftId = leftMetadata?.sourceId?.trim()?.takeIf(String::isNotEmpty)
        val rightId = rightMetadata?.sourceId?.trim()?.takeIf(String::isNotEmpty)
        if (leftId != null && rightId != null) {
            val leftSource = leftMetadata.source?.trim()?.lowercase(Locale.ROOT)
            val rightSource = rightMetadata.source?.trim()?.lowercase(Locale.ROOT)
            if (leftSource == rightSource && leftSource != null) return leftId == rightId
            if (leftId == rightId && leftSource == rightSource) return true
        }

        val name = normalizeName(left.name)
        if (name.isBlank() || name == "dropped pin" || name != normalizeName(right.name)) return false
        val leftPoint = point(left) ?: return false
        val rightPoint = point(right) ?: return false
        return distanceMeters(leftPoint.first, leftPoint.second, rightPoint.first, rightPoint.second) <= maxDistanceMeters
    }

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
        return 6_371_000.0 * 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun diverseOrder(suggestions: List<ExploreSuggestion>, rainy: Boolean): List<ExploreSuggestion> {
        val groups = suggestions.groupBy { it.section }
        return sectionOrder.flatMap { section ->
            val candidates = groups[section].orEmpty()
            // Keep the provider's notability order for verified highlights.
            if (section == ExploreSection.HIGHLIGHTS) {
                return@flatMap candidates.sortedByDescending { rainy && it.indoor }
            }
            // Each successive item of a category pays the same diversity penalty.
            // Sorting within each category first avoids re-scanning all remaining places.
            val order = compareByDescending<Ranked> { it.score }.thenBy { it.name }.thenBy { it.item.key }
            candidates.groupBy { it.category }.values.flatMap { category ->
                category.map { Ranked(it, normalizeName(it.location.name), score(it, rainy)) }
                    .sortedWith(order)
                    .mapIndexed { index, ranked -> ranked.copy(score = ranked.score - index * 22.0) }
            }.sortedWith(order).map { it.item }
        }
    }

    private data class Ranked(val item: ExploreSuggestion, val name: String, val score: Double)

    fun normalizeName(name: String): String = Normalizer.normalize(name.trim(), Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    private fun score(suggestion: ExploreSuggestion, rainy: Boolean): Double {
        val foodBoost = if (suggestion.foodTip != null) 50.0 else 0.0
        val rainBoost = if (suggestion.indoor && rainy) 28.0 else 0.0
        val freeBoost = if (suggestion.free) 4.0 else 0.0
        val closedPenalty = if (suggestion.hoursStatus == ExploreHoursStatus.CLOSED) 100.0 else 0.0
        return foodBoost + rainBoost + freeBoost - closedPenalty -
            (suggestion.distanceMeters ?: 0.0) / 500.0 -
            (suggestion.detourMeters ?: 0.0) / 1_000.0
    }

    private fun coordinateToken(value: Double?): String = value?.let { "%.4f".format(Locale.ROOT, it) } ?: "unknown"

    private fun point(location: Location): Pair<Double, Double>? {
        val latitude = location.latitude?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
        val longitude = location.longitude?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
        return latitude to longitude
    }

    private fun digest(raw: String): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)))

    private fun String.hasAny(vararg tokens: String): Boolean = split('.', ';', ' ').any { it in tokens }
}
