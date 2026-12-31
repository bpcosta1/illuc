package app.illuc.backend.explore

import app.illuc.backend.itinerary.Location
import app.illuc.backend.maps.Coordinates

internal fun toSuggestion(candidate: ExploreCandidate, context: ExploreContext): ExploreSuggestion? {
    val location = candidate.location
    val latitude = location.latitude?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
    val longitude = location.longitude?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
    val guide = localFoodEntry(location)
    val category = if (guide != null) ExploreCategory.FOOD else ExploreRanking.category(location)
    val metadata = location.metadata.withFoodSource(guide)
    val landmark = candidate.isLandmark || ExploreRanking.isLandmark(location)
    val section = when {
        candidate.savedPlaceId != null -> ExploreSection.SAVED
        guide != null -> ExploreSection.LOCAL_FOOD
        landmark -> ExploreSection.HIGHLIGHTS
        category == ExploreCategory.OUTDOORS -> ExploreSection.HIDDEN_GEMS
        else -> ExploreSection.NEARBY
    }
    val indoor = ExploreRanking.isIndoor(location, category)
    val distance = context.center?.let { center ->
        ExploreRanking.distanceMeters(center.latitude, center.longitude, latitude, longitude)
    }
    val detour = detourMeters(context.afterStop?.arrivalLocation ?: context.afterStop?.location, context.beforeStop?.location, latitude, longitude)
    val venueZone = metadata?.timeZone
    val localHours = context.timeZoneId != null && (venueZone == null || venueZone == context.timeZoneId)
    val hoursStatus = if (localHours) {
        OpeningHoursEvaluator.evaluate(metadata?.enrichment?.openingHours, context.date, context.targetTime)
    } else {
        null
    }
    val reason = when {
        section == ExploreSection.SAVED -> "Saved in this trip."
        guide != null -> "Featured in the local food guide."
        landmark -> "A notable local landmark."
        section == ExploreSection.HIDDEN_GEMS -> "A nearby outdoor option to add variety."
        else -> "Nearby ${categoryLabel(location, category)}."
    }
    return ExploreSuggestion(
        key = ExploreRanking.identity(location, candidate.savedPlaceId),
        location = PinnedLocation(
            name = location.name,
            address = location.address,
            latitude = latitude,
            longitude = longitude,
            metadata = metadata,
        ),
        category = category,
        section = section,
        reason = reason,
        indoor = indoor,
        free = ExploreRanking.isFree(location),
        dismissed = false,
        savedPlaceId = candidate.savedPlaceId,
        distanceMeters = distance?.coerceAtLeast(0.0),
        detourMeters = detour,
        foodTip = guide?.tip,
        hoursStatus = hoursStatus,
        openingIntervals = if (localHours) OpeningHoursEvaluator.intervals(metadata?.enrichment?.openingHours, context.date) else null,
    )
}

private fun Location.coordinates(): Coordinates? {
    val lat = latitude?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
    val lon = longitude?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
    return Coordinates(lat, lon)
}

private fun detourMeters(
    after: Location?,
    before: Location?,
    latitude: Double,
    longitude: Double,
): Double? {
    val from = after?.coordinates() ?: return null
    val to = before?.coordinates() ?: return null
    val via = ExploreRanking.distanceMeters(from.latitude, from.longitude, latitude, longitude) +
        ExploreRanking.distanceMeters(latitude, longitude, to.latitude, to.longitude)
    val direct = ExploreRanking.distanceMeters(from.latitude, from.longitude, to.latitude, to.longitude)
    return (via - direct).coerceAtLeast(0.0)
}

private fun categoryLabel(location: Location, category: ExploreCategory): String {
    val raw = location.metadata?.category?.substringAfterLast('.')?.replace('_', ' ')?.trim()
    if (!raw.isNullOrEmpty() && raw.length <= 60) return raw
    return when (category) {
        ExploreCategory.FOOD -> "food spot"
        ExploreCategory.SIGHTS -> "sight"
        ExploreCategory.OUTDOORS -> "outdoor place"
        ExploreCategory.SHOPPING -> "shop"
        ExploreCategory.OTHER -> "place"
    }
}

internal data class ExploreCandidate(
    val location: Location,
    val savedPlaceId: String?,
    val isLandmark: Boolean,
)
