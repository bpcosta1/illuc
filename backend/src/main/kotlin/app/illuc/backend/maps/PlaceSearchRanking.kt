package app.illuc.backend.maps

import app.illuc.backend.itinerary.Location
import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal object PlaceSearchRanking {
    private const val EARTH_RADIUS_KM = 6371.0
    private const val DEDUPE_DISTANCE_KM = 0.12
    private const val LOCAL_RADIUS_KM = 60.0
    private const val METRO_RADIUS_KM = 160.0
    private const val DEFAULT_LOCAL_HALF_LAT = 0.35
    private const val DEFAULT_LOCAL_HALF_LON = 0.45

    private val DIACRITICS_REGEX = Regex("\\p{Mn}+")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val IATA_CODE_REGEX = Regex("^[A-Za-z]{3}$")
    private val ICAO_CODE_REGEX = Regex("^[A-Z]{4}$")
    private val AIRPORT_KEYWORDS = setOf("airport", "aeroporto", "aerodrome", "terminal", "station", "intl", "international")
    private val AIRPORT_CATEGORIES = setOf("aerodrome", "airport", "terminal", "aeroway")
    private val PLACE_LEVEL_CATEGORIES = setOf("city", "town", "village", "municipality", "country", "state", "region", "island", "administrative", "place")

    fun normalizeText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFKD)
        val stripped = DIACRITICS_REGEX.replace(decomposed, "")
        return NON_ALNUM_REGEX.replace(stripped.lowercase(Locale.ROOT), " ").trim()
    }

    fun tokenize(raw: String?): List<String> = normalizeText(raw).split(' ').filter { it.isNotEmpty() }

    fun isLikelyAirportCodeQuery(rawQuery: String): Boolean {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return false
        if (IATA_CODE_REGEX.matches(trimmed) && trimmed == trimmed.uppercase(Locale.ROOT)) return true
        if (ICAO_CODE_REGEX.matches(trimmed)) return true
        val tokens = tokenize(trimmed)
        if (tokens.size == 1 && tokens[0].length == 3 && tokens[0].all { it.isLetter() }) {
            // Ambiguous 3-letter lowercase queries like "lis" or "jfk" might be airport codes or common words;
            // we still allow global fallback when local results are sparse, and boost airport matches if matched.
            return false
        }
        val hasCodeToken = trimmed.split(Regex("[\\s,()/-]+")).any { token ->
            token.length == 3 && token.all { it.isUpperCase() }
        }
        return hasCodeToken && tokens.any { it in AIRPORT_KEYWORDS }
    }

    fun hasPotentialAirportCodeToken(rawQuery: String): Boolean {
        val tokens = tokenize(rawQuery)
        if (tokens.isEmpty()) return false
        if (tokens.size == 1 && tokens[0].length in 3..4 && tokens[0].all { it.isLetter() }) return true
        return tokens.any { it in AIRPORT_KEYWORDS } && tokens.any { it.length in 3..4 && it.all { ch -> ch.isLetter() } }
    }

    fun looksExplicitlyQualified(rawQuery: String): Boolean {
        if (',' in rawQuery) return true
        val tokens = tokenize(rawQuery)
        return tokens.size >= 3
    }

    fun defaultLocalBounds(center: Coordinates): PlaceArea.Bounds {
        val cosLat = cos(center.latitude * PI / 180.0).coerceAtLeast(0.25)
        val halfLon = min(DEFAULT_LOCAL_HALF_LON / cosLat, 2.2)
        val south = max(-89.5, center.latitude - DEFAULT_LOCAL_HALF_LAT)
        val north = min(89.5, center.latitude + DEFAULT_LOCAL_HALF_LAT)
        val west = max(-180.0, center.longitude - halfLon)
        val east = min(180.0, center.longitude + halfLon)
        return PlaceArea.Bounds(west = west, south = south, east = east, north = north)
    }

    fun boundsCenter(bounds: PlaceArea.Bounds): Coordinates = Coordinates(
        latitude = (bounds.south + bounds.north) / 2.0,
        longitude = (bounds.west + bounds.east) / 2.0,
    )

    fun haversineKm(a: Coordinates, b: Coordinates): Double {
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * EARTH_RADIUS_KM * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
    }

    fun isInsideBounds(point: Coordinates, bounds: PlaceArea.Bounds): Boolean = point.latitude in bounds.south..bounds.north &&
        point.longitude in bounds.west..bounds.east

    fun countStrongLocalMatches(
        candidates: List<Location>,
        query: String,
        center: Coordinates?,
        bounds: PlaceArea.Bounds?,
    ): Int {
        val queryNorm = normalizeText(query)
        val queryTokens = tokenize(query)
        if (queryNorm.isEmpty()) return 0
        return candidates.count { loc ->
            val point = loc.coordinatesOrNull() ?: return@count false
            val isLocal = (bounds != null && isInsideBounds(point, bounds)) ||
                (center != null && haversineKm(center, point) <= LOCAL_RADIUS_KM)
            if (!isLocal) return@count false
            textMatchScore(loc, queryNorm, queryTokens, rawQuery = query) >= 40
        }
    }

    fun rankAndDeduplicate(
        candidates: List<Location>,
        query: String,
        bias: Coordinates?,
        bounds: PlaceArea.Bounds?,
        limit: Int,
    ): List<Location> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()
        val effectiveCenter = bias ?: bounds?.let(::boundsCenter)
        val queryNorm = normalizeText(query)
        val queryTokens = tokenize(query)
        val airportQuery = isLikelyAirportCodeQuery(query) || hasPotentialAirportCodeToken(query)

        val scored = candidates.mapIndexed { index, loc ->
            val point = loc.coordinatesOrNull()
            val distanceKm = if (effectiveCenter != null && point != null) {
                haversineKm(effectiveCenter, point)
            } else {
                null
            }
            val inBounds = bounds != null && point != null && isInsideBounds(point, bounds)
            val isLocal = inBounds || (distanceKm != null && distanceKm <= LOCAL_RADIUS_KM)
            val isMetro = !isLocal && distanceKm != null && distanceKm <= METRO_RADIUS_KM

            val textScore = textMatchScore(loc, queryNorm, queryTokens, query)
            val explicitDistantBoost = explicitDistantBoost(loc, queryNorm, queryTokens, airportQuery, isLocal)
            val localBoost = when {
                effectiveCenter == null && bounds == null -> 0
                isLocal && textScore >= 30 -> 55
                isLocal -> 25
                isMetro && textScore >= 30 -> 25
                isMetro -> 10
                else -> 0
            }
            val totalScore = textScore + localBoost + explicitDistantBoost

            ScoredCandidate(
                location = loc,
                score = totalScore,
                distanceKm = distanceKm ?: Double.MAX_VALUE,
                originalIndex = index,
            )
        }.sortedWith(
            compareByDescending<ScoredCandidate> { it.score }
                .thenBy { it.distanceKm }
                .thenBy { it.originalIndex },
        )

        return deduplicate(scored.map { it.location }).take(limit)
    }

    fun deduplicate(candidates: List<Location>): List<Location> {
        val kept = mutableListOf<Location>()
        val seenIds = HashSet<String>()

        for (candidate in candidates) {
            val sourceIdKey = candidate.metadata?.sourceId?.takeIf { it.isNotBlank() }?.let { id ->
                val src = candidate.metadata.source?.lowercase(Locale.ROOT).orEmpty()
                "$src::$id"
            }
            if (sourceIdKey != null && !seenIds.add(sourceIdKey)) {
                continue
            }

            val normName = normalizeText(candidate.name)
            val point = candidate.coordinatesOrNull()
            val duplicateIndex = kept.indexOfFirst { existing ->
                val existingName = normalizeText(existing.name)
                if (normName.isEmpty() || existingName != normName) return@indexOfFirst false
                val existingPoint = existing.coordinatesOrNull()
                if (point != null && existingPoint != null) {
                    haversineKm(point, existingPoint) <= DEDUPE_DISTANCE_KM
                } else {
                    normalizeText(existing.address) == normalizeText(candidate.address)
                }
            }
            if (duplicateIndex >= 0) {
                val existing = kept[duplicateIndex]
                if (richness(candidate) > richness(existing)) {
                    kept[duplicateIndex] = mergeLocationDetails(existing, candidate)
                }
            } else {
                kept.add(candidate)
            }
        }
        return kept
    }

    private fun textMatchScore(
        location: Location,
        queryNorm: String,
        queryTokens: List<String>,
        rawQuery: String,
    ): Int {
        if (queryNorm.isEmpty()) return 0
        val nameNorm = normalizeText(location.name)
        val addressNorm = normalizeText(location.address)
        val combinedNorm = listOf(nameNorm, addressNorm).filter { it.isNotEmpty() }.joinToString(" ")
        val nameTokens = nameNorm.split(' ').filter { it.isNotEmpty() }
        val combinedTokens = combinedNorm.split(' ').filter { it.isNotEmpty() }

        if (nameNorm == queryNorm) return 100

        // Airport code exact match in name or address (e.g., "Humberto Delgado Airport (LIS)" for "LIS")
        if (queryTokens.size == 1 && queryTokens[0].length in 3..4) {
            val code = queryTokens[0]
            val codeTokenMatch = nameTokens.any { it == code } ||
                (
                    rawQuery.trim().length == 3 && (
                        location.name.contains("(${rawQuery.trim().uppercase(Locale.ROOT)})") ||
                            location.address?.contains("(${rawQuery.trim().uppercase(Locale.ROOT)})") == true
                        )
                    )
            if (codeTokenMatch) return 92
        }

        if (nameNorm.startsWith(queryNorm)) return 85

        val allInNameWordPrefix = queryTokens.all { qt -> nameTokens.any { nt -> nt.startsWith(qt) } }
        if (allInNameWordPrefix) return 75

        val allInNameSubstring = queryTokens.all { qt -> nameNorm.contains(qt) }
        if (allInNameSubstring) return 65

        val allInCombinedWordPrefix = queryTokens.all { qt -> combinedTokens.any { ct -> ct.startsWith(qt) } }
        if (allInCombinedWordPrefix) return 60

        val allInCombinedSubstring = queryTokens.all { qt -> combinedNorm.contains(qt) }
        if (allInCombinedSubstring) return 50

        val matchedTokens = queryTokens.count { qt -> combinedTokens.any { ct -> ct.startsWith(qt) || ct.contains(qt) } }
        if (matchedTokens > 0) {
            return 20 + (matchedTokens * 25) / queryTokens.size
        }

        // Provider returned it via alias / phonetic / alternate name.
        return 10
    }

    private fun explicitDistantBoost(
        location: Location,
        queryNorm: String,
        queryTokens: List<String>,
        airportQuery: Boolean,
        isLocal: Boolean,
    ): Int {
        if (isLocal) return 0
        val nameNorm = normalizeText(location.name)
        val addressNorm = normalizeText(location.address)
        val categoryNorm = location.metadata?.category?.lowercase(Locale.ROOT).orEmpty()

        // 1. Airport code search (e.g., "LIS", "JFK", "LIS airport"): preserve airport results even when scoped to another city.
        val isAirport = AIRPORT_CATEGORIES.any { it in categoryNorm } ||
            nameNorm.contains("airport") || nameNorm.contains("aeroporto") || nameNorm.contains("aerodrome")
        if (airportQuery && isAirport) {
            val codeMatch = queryTokens.any { qt ->
                qt.length in 3..4 && (nameNorm.split(' ').contains(qt) || addressNorm.split(' ').contains(qt))
            }
            if (codeMatch) return 75
        }

        // 2. Explicit distant city/country/place query (e.g., typing "Lisbon" while in a New York trip).
        if (nameNorm == queryNorm && PLACE_LEVEL_CATEGORIES.any { it in categoryNorm }) {
            return 65
        }

        // 3. Multi-word query that matches BOTH the place name AND a geographic qualifier in its address
        // (e.g., "Eiffel Tower Paris" matching name "Eiffel Tower" + address "Paris, France").
        if (queryTokens.size >= 2 && addressNorm.isNotEmpty()) {
            val nameTokens = nameNorm.split(' ').filter { it.isNotEmpty() }.toSet()
            val addressTokens = addressNorm.split(' ').filter { it.isNotEmpty() }.toSet()
            val matchedName = queryTokens.any { qt -> nameTokens.any { nt -> nt.startsWith(qt) } }
            val matchedAddressOnly = queryTokens.any { qt ->
                !nameTokens.any { nt -> nt.startsWith(qt) } && addressTokens.any { at -> at.startsWith(qt) }
            }
            val allMatched = queryTokens.all { qt ->
                nameTokens.any { nt -> nt.startsWith(qt) } || addressTokens.any { at -> at.startsWith(qt) }
            }
            if (matchedName && matchedAddressOnly && allMatched) {
                return 70
            }
        }

        return 0
    }

    private fun richness(location: Location): Int {
        var score = 0
        if (!location.address.isNullOrBlank()) score += 2
        if (location.metadata?.timeZone != null) score += 2
        if (location.metadata?.sourceId != null) score += 1
        if (location.metadata?.category != null) score += 1
        if (!location.metadata?.attribution.isNullOrEmpty()) score += 1
        return score
    }

    private fun mergeLocationDetails(primary: Location, richer: Location): Location {
        val mergedMeta = when {
            primary.metadata == null -> richer.metadata

            richer.metadata == null -> primary.metadata

            else -> primary.metadata.copy(
                category = primary.metadata.category ?: richer.metadata.category,
                timeZone = primary.metadata.timeZone ?: richer.metadata.timeZone,
                source = primary.metadata.source ?: richer.metadata.source,
                sourceId = primary.metadata.sourceId ?: richer.metadata.sourceId,
                attribution = (primary.metadata.attribution + richer.metadata.attribution).distinct(),
            )
        }
        return primary.copy(
            address = primary.address?.takeIf { it.isNotBlank() } ?: richer.address,
            metadata = mergedMeta,
        )
    }

    private fun Location.coordinatesOrNull(): Coordinates? {
        val lat = latitude ?: return null
        val lon = longitude ?: return null
        return Coordinates(lat, lon).takeIf { it.isValid() }
    }

    private data class ScoredCandidate(
        val location: Location,
        val score: Int,
        val distanceKm: Double,
        val originalIndex: Int,
    )
}
