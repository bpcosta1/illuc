package app.illuc.android.ui.maps

import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.TripSnapshot

internal fun unplannedExplorePlaces(snapshot: TripSnapshot): List<SavedPlace> {
    val plannedIds = mutableSetOf<String>()
    val locations = buildList {
        snapshot.allStops.forEach { stop ->
            stop.savedPlaceId?.let(plannedIds::add)
            stop.location?.let(::add)
            stop.arrivalLocation?.let(::add)
        }
        snapshot.stays.forEach { stay ->
            stay.savedPlaceId?.let(plannedIds::add)
            stay.location?.let(::add)
        }
        snapshot.transports.filter { it.showOnItinerary }.flatMap { it.segments }.forEach { segment ->
            segment.arrivalLocation?.let(::add)
            segment.departureLocation?.let(::add)
        }
    }
    return snapshot.savedPlaces.filterNot { saved ->
        saved.id in plannedIds || locations.any { it.matchesExplorePlace(saved.location) }
    }
}

private fun PlaceLocation.matchesExplorePlace(other: PlaceLocation): Boolean {
    val sourceId = metadata?.sourceId
    val otherId = other.metadata?.sourceId
    if (!sourceId.isNullOrBlank() && !otherId.isNullOrBlank() &&
        metadata.source.equals(other.metadata.source, ignoreCase = true)
    ) {
        if (metadata.source != null || sourceId == otherId) return sourceId == otherId
    }
    val name = name.trim()
    if (name.isBlank() || name.equals("Dropped pin", true) || !name.equals(other.name.trim(), true)) return false
    val point = point() ?: return false
    return nearbyDistanceMeters(point, other.point() ?: return false) <= 60.0
}
