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

    fun normalizeForVisit(): StopCategory = if (this == OTHER) ACTIVITY else this

    companion object {
        fun fromDbValue(value: String): StopCategory = entries.firstOrNull { it.dbValue == value } ?: ACTIVITY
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
enum class PlannerProgress {
    @SerialName("planned")
    PLANNED,

    @SerialName("completed")
    COMPLETED,

    @SerialName("skipped")
    SKIPPED,

    @SerialName("delayed")
    DELAYED,
}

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
    val durationMinutes: Int? = null,
    val location: Location? = null,
    val arrivalLocation: Location? = null,
    val notes: String? = null,
    val bookings: List<BookingReference> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
    val savedPlaceId: String? = null,
    val progress: PlannerProgress = PlannerProgress.PLANNED,
    val departureTime: String? = null,
)

@Serializable
data class ItineraryDay(
    val date: String,
    val stops: List<ItineraryStop>,
    val title: String? = null,
    val notes: String? = null,
    val origin: DayOrigin? = null,
)

@Serializable
data class WriteDayRequest(
    val expectedRevision: Long,
    val title: String? = null,
    val notes: String? = null,
)

@Serializable
data class InlineBooking(
    val provider: String? = null,
    val referenceCode: String? = null,
    val url: String? = null,
    val notes: String? = null,
)

@Serializable
data class StopBookingChanges(
    val link: List<String> = emptyList(),
    val unlink: List<String> = emptyList(),
    val create: List<InlineBooking> = emptyList(),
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
    val durationMinutes: Int? = null,
    val location: Location? = null,
    val arrivalLocation: Location? = null,
    val notes: String? = null,
    val bookings: List<BookingReferenceInput> = emptyList(),
    val savedPlaceId: String? = null,
    val bookingChanges: StopBookingChanges? = null,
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
    val durationMinutes: PatchValue<Int> = PatchValue.Unset,
    val location: PatchValue<Location> = PatchValue.Unset,
    val arrivalLocation: PatchValue<Location> = PatchValue.Unset,
    val notes: PatchValue<String> = PatchValue.Unset,
    val bookings: PatchValue<List<BookingReferenceInput>> = PatchValue.Unset,
    val savedPlaceId: PatchValue<String> = PatchValue.Unset,
    val bookingChanges: StopBookingChanges? = null,
)

@Serializable
data class MoveStopRequest(
    val expectedRevision: Long,
    val targetDayDate: String,
    val targetPosition: Int? = null,
    val clearTimes: Boolean = false,
)

@Serializable
data class ReorderDayStopsRequest(
    val expectedRevision: Long,
    val dayDate: String,
    val stopIds: List<String>,
)
