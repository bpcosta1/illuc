package app.illuc.android.data.model

import kotlinx.serialization.Serializable

@Serializable
data class ExploreSuggestion(
    val key: String,
    val location: PlaceLocation,
    val category: String,
    val section: String,
    val reason: String,
    val indoor: Boolean,
    val free: Boolean,
    val dismissed: Boolean,
    val savedPlaceId: String? = null,
    val distanceMeters: Double? = null,
    val detourMeters: Double? = null,
    val foodTip: String? = null,
    val hoursStatus: String? = null,
    val openingIntervals: List<OpeningInterval>? = null,
)

@Serializable
data class OpeningInterval(val startMinute: Int, val endMinute: Int)

@Serializable
data class ExploreResponse(
    val results: List<ExploreSuggestion>,
    val partial: Boolean,
)
