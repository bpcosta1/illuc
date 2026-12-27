package app.illuc.backend.itinerary

import app.illuc.backend.trips.TripSnapshot
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable(with = BookingCategorySerializer::class)
enum class BookingCategory(val dbValue: String) {
    STAY("stay"),
    TRANSPORT("transport"),
    ACTIVITY("activity"),
    FOOD("food"),
    OTHER("other"),
    ;

    companion object {
        fun fromWireOrDb(value: String): BookingCategory? = when (value.trim().lowercase()) {
            "stay", "lodging" -> STAY
            "transport", "flight", "transit" -> TRANSPORT
            "activity" -> ACTIVITY
            "food" -> FOOD
            "other" -> OTHER
            else -> null
        }

        fun fromDbValue(value: String): BookingCategory = fromWireOrDb(value) ?: OTHER

        fun fromStopCategory(category: StopCategory): BookingCategory = when (category) {
            StopCategory.LODGING -> STAY
            StopCategory.FLIGHT, StopCategory.TRANSIT -> TRANSPORT
            StopCategory.ACTIVITY -> ACTIVITY
            StopCategory.FOOD -> FOOD
            StopCategory.OTHER -> OTHER
        }
    }
}

object BookingCategorySerializer : KSerializer<BookingCategory> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("BookingCategory", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BookingCategory) {
        encoder.encodeString(value.dbValue)
    }

    override fun deserialize(decoder: Decoder): BookingCategory {
        val raw = decoder.decodeString()
        return BookingCategory.fromWireOrDb(raw)
            ?: throw SerializationException("Unknown booking category '$raw'.")
    }
}

@Serializable
enum class TransportMode(val dbValue: String) {
    @SerialName("plane")
    PLANE("plane"),

    @SerialName("train")
    TRAIN("train"),

    @SerialName("bus")
    BUS("bus"),

    @SerialName("boat")
    BOAT("boat"),

    @SerialName("car")
    CAR("car"),

    @SerialName("custom")
    CUSTOM("custom"),

    @SerialName("unspecified")
    UNSPECIFIED("unspecified"),
    ;

    companion object {
        fun fromDbValue(value: String): TransportMode = entries.firstOrNull { it.dbValue == value } ?: UNSPECIFIED
    }
}

@Serializable
enum class DayOriginMode(val dbValue: String) {
    @SerialName("stay")
    STAY("stay"),

    @SerialName("custom")
    CUSTOM("custom"),

    @SerialName("none")
    NONE("none"),
    ;

    companion object {
        fun fromDbValue(value: String?): DayOriginMode? = value?.let { raw ->
            entries.firstOrNull { it.dbValue == raw }
        }
    }
}

@Serializable
data class DayOrigin(
    val mode: DayOriginMode,
    val stayId: String? = null,
    val location: Location? = null,
)

@Serializable
data class WriteDayOriginRequest(
    val expectedRevision: Long,
    val origin: DayOrigin? = null,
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
    val location: Location? = null,
    val savedPlaceId: String? = null,
    val notes: String? = null,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class WriteStayRequest(
    val expectedRevision: Long,
    val title: String,
    val checkInDate: String? = null,
    val checkInTime: String? = null,
    val checkOutDate: String? = null,
    val checkOutTime: String? = null,
    val timeZone: String? = null,
    val tentative: Boolean = false,
    val location: Location? = null,
    val savedPlaceId: String? = null,
    val notes: String? = null,
    val bookingChanges: StopBookingChanges? = null,
)

@Serializable
data class StayMutationResponse(
    val stay: TripStay,
    val snapshot: TripSnapshot,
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
    val departureLocation: Location? = null,
    val arrivalLocation: Location? = null,
    val notes: String? = null,
)

@Serializable
data class WriteTransportSegmentRequest(
    val id: String? = null,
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
    val departureLocation: Location? = null,
    val arrivalLocation: Location? = null,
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

@Serializable
data class WriteTransportRequest(
    val expectedRevision: Long,
    val title: String,
    val mode: TransportMode,
    val customModeLabel: String? = null,
    val showOnItinerary: Boolean = true,
    val notes: String? = null,
    val segments: List<WriteTransportSegmentRequest> = emptyList(),
    val bookingChanges: StopBookingChanges? = null,
)

@Serializable
data class TransportMutationResponse(
    val transport: TripTransport,
    val snapshot: TripSnapshot,
)
