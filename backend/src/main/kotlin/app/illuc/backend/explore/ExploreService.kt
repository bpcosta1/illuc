package app.illuc.backend.explore

import app.illuc.backend.db.Database
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.Location
import app.illuc.backend.maps.ExplorePlaceDiscovery
import app.illuc.backend.maps.MapService
import app.illuc.backend.trips.TripService
import app.illuc.backend.trips.TripSnapshot
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal class ExploreService(
    database: Database,
    private val trips: TripService,
    private val maps: MapService,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dismissals = ExploreDismissalRepository(database)

    suspend fun get(
        tripId: UUID,
        userId: UUID,
        sessionId: UUID,
        date: LocalDate?,
        afterStopId: UUID?,
        beforeStopId: UUID?,
        rainy: Boolean,
    ): ExploreResponse {
        val snapshot = trips.getTripSnapshot(tripId, userId)
        val context = ExploreContextResolver.resolve(snapshot, date, afterStopId, beforeStopId)
        val discovery = context.center?.let { maps.discoverExplorePlaces(it, sessionId) }
        val partial = discovery?.partial ?: maps.config.capabilities.places

        val saved = snapshot.savedPlaces.map { place ->
            ExploreCandidate(place.location, savedPlaceId = place.id, isLandmark = false)
        }
        val plannedLocations = plannedLocations(snapshot)
        val plannedSavedIds = snapshot.days.flatMap { it.stops }.mapNotNull { it.savedPlaceId }.toSet() +
            snapshot.stays.mapNotNull { it.savedPlaceId }
        val unplannedSaved = saved.filterNot { candidate ->
            candidate.savedPlaceId in plannedSavedIds || plannedLocations.any { planned -> ExploreRanking.samePlace(candidate.location, planned) }
        }

        val providerCandidates = deduplicateProviderCandidates(discovery, unplannedSaved, plannedLocations)
        val allCandidates = unplannedSaved + providerCandidates
        val suggestions = allCandidates.mapNotNull { candidate ->
            toSuggestion(candidate, context)
        }
        val dismissedByKey = dismissals.list(tripId, userId)
        val withDismissalState = suggestions.map { suggestion ->
            suggestion.copy(dismissed = dismissedByKey[suggestion.key] ?: false)
        }
        return ExploreResponse(
            results = ExploreRanking.diverseOrder(withDismissalState, rainy),
            partial = partial,
        )
    }

    fun setDismissal(tripId: UUID, userId: UUID, request: ExploreDismissal) {
        if (!EXPLORE_KEY_REGEX.matches(request.key)) {
            throw ValidationException(
                fields = listOf(FieldError("key", "Must be an Explore key returned by this endpoint.")),
            )
        }
        dismissals.set(tripId, userId, request.key, request.dismissed, Instant.now(clock))
    }

    private fun deduplicateProviderCandidates(
        discovery: ExplorePlaceDiscovery?,
        savedCandidates: List<ExploreCandidate>,
        plannedLocations: List<Location>,
    ): List<ExploreCandidate> {
        val result = mutableListOf<ExploreCandidate>()
        if (discovery == null) return emptyList()
        for ((index, location) in discovery.places.withIndex()) {
            if (savedCandidates.any { ExploreRanking.samePlace(it.location, location) }) continue
            if (plannedLocations.any { ExploreRanking.samePlace(location, it) }) continue
            if (result.any { ExploreRanking.samePlace(it.location, location) }) continue
            result += ExploreCandidate(location, savedPlaceId = null, isLandmark = index < discovery.landmarkCount)
        }
        return result
    }

    private fun plannedLocations(snapshot: TripSnapshot): List<Location> = buildList {
        snapshot.days.flatMap { it.stops }.forEach { stop ->
            stop.location?.let(::add)
            stop.arrivalLocation?.let(::add)
        }
        snapshot.stays.forEach { stay -> stay.location?.let(::add) }
        snapshot.transports.filter { it.showOnItinerary }.flatMap { it.segments }.forEach { segment ->
            segment.departureLocation?.let(::add)
            segment.arrivalLocation?.let(::add)
        }
    }

    private companion object {
        val EXPLORE_KEY_REGEX = Regex("^[A-Za-z0-9_-]{43}$")
    }
}
