package app.illuc.android.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class BookingCategory(val apiValue: String, val label: String) {
    ACTIVITY("activity", "Activity"),
    FOOD("food", "Food & drink"),
    STAY("stay", "Stay"),
    TRANSPORT("transport", "Transportation"),
    OTHER("other", "Other");

    companion object {
        fun fromApi(value: String): BookingCategory = when (value.lowercase()) {
            "lodging", "stay" -> STAY
            "flight", "transit", "transport" -> TRANSPORT
            "activity" -> ACTIVITY
            "food" -> FOOD
            else -> OTHER
        }
    }
}

@Serializable
internal data class CachedTripEvents(
    val stays: List<TripStay> = emptyList(),
    val transports: List<TripTransport> = emptyList(),
)

@Serializable
enum class TransportMode(val label: String) {
    @SerialName("plane")
    PLANE("Plane"),

    @SerialName("train")
    TRAIN("Train"),

    @SerialName("bus")
    BUS("Bus"),

    @SerialName("boat")
    BOAT("Ferry / boat"),

    @SerialName("car")
    CAR("Car"),

    @SerialName("custom")
    CUSTOM("Custom"),

    @SerialName("unspecified")
    UNSPECIFIED("Unspecified"),
}

@Serializable
enum class DayOriginMode {
    @SerialName("stay")
    STAY,

    @SerialName("custom")
    CUSTOM,

    @SerialName("none")
    NONE,
}

@Serializable
data class DayOrigin(
    val mode: DayOriginMode,
    val stayId: String? = null,
    val location: PlaceLocation? = null,
)

@Serializable
data class TripStay(
    val id: String,
    val tripId: String,
    val title: String,
    val checkInDate: String? = null,
    val checkInTime: String? = null,
    val checkOutDate: String? = null,
    val checkOutTime: String? = null,
    val timeZone: String? = null,
    val tentative: Boolean = false,
    val needsReview: Boolean = false,
    val location: PlaceLocation? = null,
    val savedPlaceId: String? = null,
    val notes: String? = null,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class TripTransportSegment(
    val id: String,
    val position: Int,
    val mode: TransportMode? = null,
    val customModeLabel: String? = null,
    val carrier: String? = null,
    val serviceNumber: String? = null,
    val departureDate: String? = null,
    val departureTime: String? = null,
    val departureTimeZone: String? = null,
    val arrivalDate: String? = null,
    val arrivalTime: String? = null,
    val arrivalTimeZone: String? = null,
    val departureLocation: PlaceLocation? = null,
    val arrivalLocation: PlaceLocation? = null,
    val notes: String? = null,
)

@Serializable
data class TripTransport(
    val id: String,
    val tripId: String,
    val title: String,
    val mode: TransportMode,
    val customModeLabel: String? = null,
    val showOnItinerary: Boolean = true,
    val notes: String? = null,
    val segments: List<TripTransportSegment> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)
