package app.illuc.android.data.model

import java.time.Instant

enum class StopCategory(val apiValue: String, val label: String) {
    ACTIVITY("activity", "Activity"),
    FLIGHT("flight", "Flight"),
    TRANSIT("transit", "Transit"),
    LODGING("lodging", "Lodging"),
    FOOD("food", "Food & drink"),
    OTHER("other", "Activity");

    companion object {
        fun fromApi(value: String): StopCategory =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: OTHER
    }
}

enum class TravelLegMode(val apiValue: String, val label: String) {
    WALKING("walking", "Walking"),
    CYCLING("cycling", "Cycling"),
    DRIVING("driving", "Driving"),
    TRANSIT("transit", "Public transport"),
    SKIP("skip", "Skip leg");

    fun toRouteModeOrNull(): RouteMode? = when (this) {
        WALKING -> RouteMode.WALKING
        CYCLING -> RouteMode.CYCLING
        DRIVING -> RouteMode.DRIVING
        TRANSIT, SKIP -> null
    }

    companion object {
        fun fromApi(value: String?): TravelLegMode =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: WALKING

        fun fromRouteMode(mode: RouteMode): TravelLegMode = when (mode) {
            RouteMode.WALKING -> WALKING
            RouteMode.CYCLING -> CYCLING
            RouteMode.DRIVING -> DRIVING
        }
    }
}

@kotlinx.serialization.Serializable
data class TravelLegPreference(
    val fromEndpoint: String,
    val toEndpoint: String,
    val mode: TravelLegMode,
    val manualDurationMinutes: Int? = null,
    val updatedAt: String? = null,
)

enum class ThemePreference(val storageValue: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromStorage(value: String?): ThemePreference =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

enum class InstanceRole(val apiValue: String, val label: String) {
    ADMIN("admin", "Admin"),
    USER("user", "User");

    companion object {
        fun fromApi(value: String?): InstanceRole =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: USER
    }
}

enum class TripRole(val apiValue: String, val label: String) {
    OWNER("owner", "Owner"),
    EDITOR("editor", "Editor"),
    VIEWER("viewer", "Viewer");

    val canEdit: Boolean
        get() = this == OWNER || this == EDITOR

    val isOwner: Boolean
        get() = this == OWNER

    companion object {
        fun fromApi(value: String?): TripRole =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: OWNER
    }
}

enum class TripCollaboratorRole(val apiValue: String, val label: String) {
    EDITOR("editor", "Editor"),
    VIEWER("viewer", "Viewer");

    companion object {
        fun fromApi(value: String?): TripCollaboratorRole =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: VIEWER
    }
}

@kotlinx.serialization.Serializable
data class UserSummary(
    val id: String,
    val username: String,
    val displayName: String,
)

data class UserProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val role: InstanceRole = InstanceRole.USER,
    val status: String = "active",
    val createdAt: String = "",
)

data class TripMember(
    val user: UserSummary,
    val role: TripRole,
    val joinedAt: String,
)

data class TripInvitationInfo(
    val id: String,
    val role: TripCollaboratorRole,
    val createdBy: UserSummary,
    val expiresAt: String,
    val createdAt: String,
    val usesCount: Int = 0,
    val note: String? = null,
    val revokedAt: String? = null,
    val lastUsedAt: String? = null,
)

data class CreatedTripInvitation(
    val invitation: TripInvitationInfo,
    val token: String,
    val invitePath: String,
)

data class TripMembersInfo(
    val tripId: String,
    val myRole: TripRole,
    val members: List<TripMember>,
    val tripInvitations: List<TripInvitationInfo> = emptyList(),
)

data class ServerInfo(
    val name: String,
    val version: String,
    val apiVersions: List<String>,
    val authMode: String,
    val singleHousehold: Boolean = false,
    val needsSetup: Boolean = false,
    val registrationMode: String = "invite_only",
)

data class HealthInfo(
    val status: String,
    val database: String,
    val version: String,
)

data class ActiveSession(
    val serverUrl: String,
    val sessionId: String,
    val token: String,
    val deviceName: String?,
    val createdAt: String,
    val expiresAt: String,
    val namespaceKey: String,
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val userRole: InstanceRole = InstanceRole.USER,
)

data class SessionInfo(
    val sessionId: String,
    val deviceName: String?,
    val createdAt: String,
    val lastUsedAt: String,
    val expiresAt: String,
    val current: Boolean,
    val user: UserProfile? = null,
)

@kotlinx.serialization.Serializable
data class LocalMoment(
    val date: String,
    val time: String,
    val timeZone: String? = null,
)

@kotlinx.serialization.Serializable
data class PlaceLocation(
    val name: String,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val metadata: LocationMetadata? = null,
)

@kotlinx.serialization.Serializable
data class PlaceCollection(
    val id: String,
    val name: String,
    val placeIds: List<String> = emptyList(),
)

data class TripBooking(
    val id: String,
    val title: String,
    val category: BookingCategory,
    val stopIds: List<String> = emptyList(),
    val provider: String? = null,
    val referenceCode: String? = null,
    val url: String? = null,
    val notes: String? = null,
    val start: LocalMoment? = null,
    val end: LocalMoment? = null,
    val stayIds: List<String> = emptyList(),
    val transportIds: List<String> = emptyList(),
)

data class Ticket(
    val id: String,
    val bookingId: String,
    val uploaderId: String,
    val label: String,
    val holderIds: List<String> = emptyList(),
    val recipientIds: List<String> = emptyList(),
    val url: String? = null,
    val mediaType: String? = null,
    val sizeBytes: Long? = null,
    val stopId: String? = null,
    val validFrom: String? = null,
    val validUntil: String? = null,
    val stayId: String? = null,
    val transportId: String? = null,
    val transportSegmentId: String? = null,
) {
    val hasFile: Boolean
        get() = !mediaType.isNullOrBlank()

    val isIssuerOnly: Boolean
        get() = !hasFile && !url.isNullOrBlank()
}

enum class TicketOfflineStatus {
    AVAILABLE_OFFLINE,
    NOT_DOWNLOADED,
    OUTDATED,
    ISSUER_ONLY,
    DOWNLOADING,
    ERROR,
}

data class TicketWithOfflineState(
    val ticket: Ticket,
    val offlineStatus: TicketOfflineStatus,
    val localFilePath: String? = null,
    val errorMessage: String? = null,
)

@kotlinx.serialization.Serializable
data class BookingReference(
    val id: String,
    val provider: String? = null,
    val referenceCode: String,
    val url: String? = null,
    val notes: String? = null,
)

@kotlinx.serialization.Serializable
data class BookingReferenceDraft(
    val id: String? = null,
    val provider: String = "",
    val referenceCode: String = "",
    val url: String = "",
    val notes: String = "",
)

@kotlinx.serialization.Serializable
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
    val location: PlaceLocation? = null,
    val arrivalLocation: PlaceLocation? = null,
    val notes: String? = null,
    val bookings: List<BookingReference> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
    val savedPlaceId: String? = null,
    val progress: PlannerProgress = PlannerProgress.PLANNED,
    val departureTime: String? = null,
)

data class ItineraryDay(
    val date: String,
    val stops: List<ItineraryStop>,
    val title: String? = null,
    val notes: String? = null,
    val origin: DayOrigin? = null,
)

@kotlinx.serialization.Serializable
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
    val destination: PlaceLocation? = null,
    val role: TripRole = TripRole.OWNER,
    val owner: UserSummary? = null,
    val memberCount: Int = 1,
)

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
    val lastRefreshedAt: Instant? = null,
    val destination: PlaceLocation? = null,
    val role: TripRole = TripRole.OWNER,
    val owner: UserSummary? = null,
    val memberCount: Int = 1,
)

data class TripSnapshot(
    val trip: Trip,
    val days: List<ItineraryDay>,
    val snapshotVersion: Int = 1,
    val generatedAt: String,
    val lastRefreshedAt: Instant? = null,
    val savedPlaces: List<SavedPlace> = emptyList(),
    val savedRoutes: List<SavedRoute> = emptyList(),
    val collections: List<PlaceCollection> = emptyList(),
    val bookings: List<TripBooking> = emptyList(),
    val travelLegPreferences: List<TravelLegPreference> = emptyList(),
    val stays: List<TripStay> = emptyList(),
    val transports: List<TripTransport> = emptyList(),
) {
    val allStops: List<ItineraryStop>
        get() = days.flatMap { it.stops }
}

data class SyncMetadata(
    val lastRefreshedAt: Instant?,
)
