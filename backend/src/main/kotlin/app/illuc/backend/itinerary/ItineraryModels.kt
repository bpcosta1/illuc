package app.illuc.backend.itinerary

import app.illuc.backend.http.PatchValue
import app.illuc.backend.maps.LocationMetadata
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class StopCategory(val dbValue: String) {
    @SerialName("activity")
    ACTIVITY("activity"),

    @SerialName("flight")
    FLIGHT("flight"),

    @SerialName("transit")
    TRANSIT("transit"),

    @SerialName("lodging")
    LODGING("lodging"),

    @SerialName("food")
    FOOD("food"),

    @SerialName("other")
    OTHER("other"),
    ;

    companion object {
        fun fromDbValue(value: String): StopCategory =
            entries.firstOrNull { it.dbValue == value } ?: OTHER
    }
}

@Serializable
data class LocalMoment(
    val date: String,
    val time: String,
    val timeZone: String? = null,
)

@Serializable
data class Location(
    val name: String,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val metadata: LocationMetadata? = null,
)

@Serializable
data class BookingReferenceInput(
    val id: String? = null,
    val provider: String? = null,
    val referenceCode: String,
    val url: String? = null,
    val notes: String? = null,
)

@Serializable
data class BookingReference(
    val id: String,
    val provider: String? = null,
    val referenceCode: String,
    val url: String? = null,
    val notes: String? = null,
)

@Serializable
data class ItineraryStop(
    val id: String,
    val tripId: String,
    val dayDate: String,
    val position: Int,
    val category: StopCategory,
    val title: String,
    val start: LocalMoment? = null,
    val end: LocalMoment? = null,
    val location: Location? = null,
    val arrivalLocation: Location? = null,
    val notes: String? = null,
    val bookings: List<BookingReference> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class ItineraryDay(
    val date: String,
    val stops: List<ItineraryStop>,
)

@Serializable
data class CreateStopRequest(
    val expectedRevision: Long,
    val dayDate: String,
    val position: Int? = null,
    val category: StopCategory = StopCategory.ACTIVITY,
    val title: String,
    val start: LocalMoment? = null,
    val end: LocalMoment? = null,
    val location: Location? = null,
    val arrivalLocation: Location? = null,
    val notes: String? = null,
    val bookings: List<BookingReferenceInput> = emptyList(),
)

@Serializable
data class UpdateStopRequest(
    val expectedRevision: Long,
    val dayDate: PatchValue<String> = PatchValue.Unset,
    val position: PatchValue<Int> = PatchValue.Unset,
    val category: PatchValue<StopCategory> = PatchValue.Unset,
    val title: PatchValue<String> = PatchValue.Unset,
    val start: PatchValue<LocalMoment> = PatchValue.Unset,
    val end: PatchValue<LocalMoment> = PatchValue.Unset,
    val location: PatchValue<Location> = PatchValue.Unset,
    val arrivalLocation: PatchValue<Location> = PatchValue.Unset,
    val notes: PatchValue<String> = PatchValue.Unset,
    val bookings: PatchValue<List<BookingReferenceInput>> = PatchValue.Unset,
)

@Serializable
data class MoveStopRequest(
    val expectedRevision: Long,
    val targetDayDate: String,
    val targetPosition: Int? = null,
)

@Serializable
data class ReorderDayStopsRequest(
    val expectedRevision: Long,
    val dayDate: String,
    val stopIds: List<String>,
)
