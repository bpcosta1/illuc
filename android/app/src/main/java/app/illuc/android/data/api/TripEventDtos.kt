package app.illuc.android.data.api

import app.illuc.android.data.model.DayOrigin
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.TransportMode
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import kotlinx.serialization.Serializable

@Serializable
data class WriteDayOriginRequest(
    val expectedRevision: Long,
    val origin: DayOrigin? = null,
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
    val location: PlaceLocation? = null,
    val savedPlaceId: String? = null,
    val notes: String? = null,
    val bookingChanges: StopBookingChangesDto? = null,
)

@Serializable
data class StayMutationResponse(
    val stay: TripStay,
    val snapshot: TripSnapshotDto,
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
    val departureLocation: PlaceLocation? = null,
    val arrivalLocation: PlaceLocation? = null,
    val notes: String? = null,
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
    val bookingChanges: StopBookingChangesDto? = null,
)

@Serializable
data class TransportMutationResponse(
    val transport: TripTransport,
    val snapshot: TripSnapshotDto,
)
