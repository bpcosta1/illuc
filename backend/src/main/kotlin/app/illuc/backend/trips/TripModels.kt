package app.illuc.backend.trips

import app.illuc.backend.auth.InvitationInfo
import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.auth.UserSummary
import app.illuc.backend.http.PatchValue
import app.illuc.backend.itinerary.ItineraryDay
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.Location
import app.illuc.backend.maps.SavedPlace
import app.illuc.backend.maps.SavedRoute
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
    val destination: Location? = null,
    val role: TripRole = TripRole.OWNER,
    val owner: UserSummary? = null,
    val memberCount: Int = 1,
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
    val destination: Location? = null,
    val role: TripRole = TripRole.OWNER,
    val owner: UserSummary? = null,
    val memberCount: Int = 1,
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
    val savedPlaces: List<SavedPlace> = emptyList(),
    val savedRoutes: List<SavedRoute> = emptyList(),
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
    val destination: Location? = null,
)

@Serializable
data class UpdateTripRequest(
    val expectedRevision: Long,
    val title: PatchValue<String> = PatchValue.Unset,
    val description: PatchValue<String> = PatchValue.Unset,
    val startDate: PatchValue<String> = PatchValue.Unset,
    val endDate: PatchValue<String> = PatchValue.Unset,
    val homeTimeZone: PatchValue<String> = PatchValue.Unset,
    val destination: PatchValue<Location> = PatchValue.Unset,
)

@Serializable
data class TripMember(
    val user: UserSummary,
    val role: TripRole,
    val joinedAt: String,
)

@Serializable
data class TripMembersResponse(
    val tripId: String,
    val myRole: TripRole,
    val members: List<TripMember>,
    val pendingInvitations: List<InvitationInfo> = emptyList(),
)

@Serializable
data class AddTripMemberRequest(
    val username: String,
    val role: TripCollaboratorRole,
)

@Serializable
data class UpdateTripMemberRequest(
    val role: TripCollaboratorRole,
)

@Serializable
data class TransferTripOwnershipRequest(
    val newOwnerUserId: String,
)
