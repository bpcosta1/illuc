package app.illuc.backend.trips

import app.illuc.backend.http.PatchValue
import app.illuc.backend.itinerary.ItineraryDay
import app.illuc.backend.itinerary.ItineraryStop
import kotlinx.serialization.Serializable

@Serializable
data class Trip(
    val id: String,
    val title: String,
    val description: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val homeTimeZone: String? = null,
    val revision: Long,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class TripSummary(
    val id: String,
    val title: String,
    val description: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val homeTimeZone: String? = null,
    val stopCount: Int,
    val revision: Long,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class TripListResponse(
    val trips: List<TripSummary>,
)

@Serializable
data class TripSnapshot(
    val trip: Trip,
    val days: List<ItineraryDay>,
    val snapshotVersion: Int = 1,
    val generatedAt: String,
)

@Serializable
data class AllTripsSnapshotResponse(
    val snapshotVersion: Int = 1,
    val generatedAt: String,
    val trips: List<TripSnapshot>,
)

@Serializable
data class StopMutationResponse(
    val stop: ItineraryStop,
    val snapshot: TripSnapshot,
)

@Serializable
data class CreateTripRequest(
    val title: String,
    val description: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val homeTimeZone: String? = null,
)

@Serializable
data class UpdateTripRequest(
    val expectedRevision: Long,
    val title: PatchValue<String> = PatchValue.Unset,
    val description: PatchValue<String> = PatchValue.Unset,
    val startDate: PatchValue<String> = PatchValue.Unset,
    val endDate: PatchValue<String> = PatchValue.Unset,
    val homeTimeZone: PatchValue<String> = PatchValue.Unset,
)
