package app.illuc.backend.explore

import app.illuc.backend.maps.LocationMetadata
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ExploreCategory {
    @SerialName("food")
    FOOD,

    @SerialName("sights")
    SIGHTS,

    @SerialName("outdoors")
    OUTDOORS,

    @SerialName("shopping")
    SHOPPING,

    @SerialName("other")
    OTHER,
}

@Serializable
enum class ExploreSection {
    @SerialName("saved")
    SAVED,

    @SerialName("highlights")
    HIGHLIGHTS,

    @SerialName("local_food")
    LOCAL_FOOD,

    @SerialName("nearby")
    NEARBY,

    @SerialName("hidden_gems")
    HIDDEN_GEMS,
}

@Serializable
enum class ExploreHoursStatus {
    @SerialName("open")
    OPEN,

    @SerialName("closed")
    CLOSED,
}

@Serializable
data class PinnedLocation(
    val name: String,
    val address: String? = null,
    val latitude: Double,
    val longitude: Double,
    val metadata: LocationMetadata? = null,
)

@Serializable
data class OpeningInterval(val startMinute: Int, val endMinute: Int)

@Serializable
data class ExploreSuggestion(
    val key: String,
    val location: PinnedLocation,
    val category: ExploreCategory,
    val section: ExploreSection,
    val reason: String,
    val indoor: Boolean,
    val free: Boolean,
    val dismissed: Boolean,
    val savedPlaceId: String? = null,
    val distanceMeters: Double? = null,
    val detourMeters: Double? = null,
    val foodTip: String? = null,
    val hoursStatus: ExploreHoursStatus? = null,
    val openingIntervals: List<OpeningInterval>? = null,
)

@Serializable
data class ExploreResponse(
    val results: List<ExploreSuggestion>,
    val partial: Boolean,
)

@Serializable
data class ExploreDismissal(
    val key: String,
    val dismissed: Boolean,
)
