package app.illuc.backend.maps

import app.illuc.backend.http.MapsException
import java.time.Clock
import java.util.UUID

internal class ExploreDiscovery(
    private val places: PlacesProvider?,
    private val enricher: WikimediaPlaceEnricher?,
    private val clock: Clock,
    private val checkBudget: (UUID) -> Unit,
) {
    private val exploreCache = LinkedHashMap<ExploreCacheKey, ExploreCacheEntry>(16, 0.75f, true)
    private data class ExploreCacheKey(val sessionId: UUID, val latitude: Double, val longitude: Double)
    private data class ExploreCacheEntry(val result: ExplorePlaceDiscovery, val expiresAt: Long)

    suspend fun discover(center: Coordinates, sessionId: UUID): ExplorePlaceDiscovery {
        val provider = places ?: return ExplorePlaceDiscovery(emptyList(), partial = true)
        val searchCenter = Coordinates(
            latitude = (center.latitude * 1_000.0).toInt() / 1_000.0,
            longitude = (center.longitude * 1_000.0).toInt() / 1_000.0,
        )
        val cacheKey = ExploreCacheKey(sessionId, searchCenter.latitude, searchCenter.longitude)
        exploreCacheLookup(cacheKey)?.let { return it }
        try {
            checkBudget(sessionId)
        } catch (_: MapsException) {
            return ExplorePlaceDiscovery(emptyList(), partial = true)
        }
        var partial: Boolean
        val area = PlaceArea.Circle(searchCenter, radiusMeters = 5_000)
        val nearby = try {
            provider.explore(area).also { partial = it.partial }.places
        } catch (_: MapsException) {
            partial = true
            emptyList()
        }
        val landmarks = if (enricher == null) {
            emptyList()
        } else {
            try {
                enricher.discoverLandmarks(
                    bounds = landmarkBounds(searchCenter),
                    limit = 12,
                    fetchCandidates = { bounds -> provider.discoverLandmarkCandidates(bounds) },
                )
            } catch (_: MapsException) {
                partial = true
                emptyList()
            }
        }
        return ExplorePlaceDiscovery(landmarks + nearby, partial, landmarkCount = landmarks.size).also { result ->
            if (!result.partial) exploreCacheStore(cacheKey, result)
        }
    }

    private fun exploreCacheLookup(key: ExploreCacheKey): ExplorePlaceDiscovery? = synchronized(exploreCache) {
        val now = clock.millis()
        exploreCache.values.removeIf { it.expiresAt <= now }
        exploreCache[key]?.result
    }

    private fun exploreCacheStore(key: ExploreCacheKey, result: ExplorePlaceDiscovery) = synchronized(exploreCache) {
        exploreCache[key] = ExploreCacheEntry(result, clock.millis() + EXPLORE_CACHE_TTL_MILLIS)
        if (exploreCache.size > MAX_EXPLORE_CACHE_ENTRIES) exploreCache.remove(exploreCache.keys.first())
    }

    private fun landmarkBounds(center: Coordinates): PlaceArea.Bounds = PlaceArea.Bounds(
        west = (center.longitude - 0.1).coerceAtLeast(-180.0),
        south = (center.latitude - 0.1).coerceAtLeast(-90.0),
        east = (center.longitude + 0.1).coerceAtMost(180.0),
        north = (center.latitude + 0.1).coerceAtMost(90.0),
    )

    private companion object {
        const val EXPLORE_CACHE_TTL_MILLIS = 60_000L
        const val MAX_EXPLORE_CACHE_ENTRIES = 256
    }
}
