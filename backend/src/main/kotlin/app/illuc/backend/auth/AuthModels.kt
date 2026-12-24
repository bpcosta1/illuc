package app.illuc.backend.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

@Serializable
enum class InstanceRole(val dbValue: String) {
    @SerialName("admin")
    ADMIN("admin"),

    @SerialName("user")
    USER("user");

    companion object {
        fun fromDbValue(value: String): InstanceRole =
            entries.firstOrNull { it.dbValue == value }
                ?: throw IllegalArgumentException("Unknown instance role: $value")
    }
}

@Serializable
enum class UserStatus(val dbValue: String) {
    @SerialName("active")
    ACTIVE("active"),

    @SerialName("disabled")
    DISABLED("disabled");

    companion object {
        fun fromDbValue(value: String): UserStatus =
            entries.firstOrNull { it.dbValue == value }
                ?: throw IllegalArgumentException("Unknown user status: $value")
    }
}

@Serializable
enum class TripRole(val dbValue: String) {
    @SerialName("owner")
    OWNER("owner"),

    @SerialName("editor")
    EDITOR("editor"),

    @SerialName("viewer")
    VIEWER("viewer");

    val canEdit: Boolean
        get() = this == OWNER || this == EDITOR

    val isOwner: Boolean
        get() = this == OWNER

    companion object {
        fun fromDbValue(value: String): TripRole =
            entries.firstOrNull { it.dbValue == value }
                ?: throw IllegalArgumentException("Unknown trip role: $value")
    }
}

@Serializable
enum class TripCollaboratorRole(val dbValue: String) {
    @SerialName("editor")
    EDITOR("editor"),

    @SerialName("viewer")
    VIEWER("viewer");

    fun toTripRole(): TripRole = when (this) {
        EDITOR -> TripRole.EDITOR
        VIEWER -> TripRole.VIEWER
    }

    companion object {
        fun fromDbValue(value: String): TripCollaboratorRole =
            entries.firstOrNull { it.dbValue == value }
                ?: throw IllegalArgumentException("Unknown trip collaborator role: $value")
    }
}

@Serializable
enum class InvitationStatus {
    @SerialName("pending")
    PENDING,

    @SerialName("accepted")
    ACCEPTED,

    @SerialName("revoked")
    REVOKED,

    @SerialName("expired")
    EXPIRED,
}

@Serializable
data class UserSummary(
    val id: String,
    val username: String,
    val displayName: String,
)

@Serializable
data class UserProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val role: InstanceRole,
    val status: UserStatus,
    val createdAt: String,
)

@Serializable
data class AdminUserInfo(
    val id: String,
    val username: String,
    val displayName: String,
    val role: InstanceRole,
    val status: UserStatus,
    val createdAt: String,
    val updatedAt: String,
    val disabledAt: String? = null,
    val activeSessionCount: Int,
)

@Serializable
data class AdminUserListResponse(
    val users: List<AdminUserInfo>,
)

@Serializable
data class UserDirectoryResponse(
    val users: List<UserSummary>,
)

@Serializable
data class InitialSetupRequest(
    val setupToken: String,
    val username: String,
    val displayName: String? = null,
    val password: String,
    val deviceName: String? = null,
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
    val deviceName: String? = null,
)

@Serializable
data class LoginResponse(
    val token: String,
    val sessionId: String,
    val deviceName: String? = null,
    val createdAt: String,
    val expiresAt: String,
    val user: UserProfile,
)

@Serializable
data class SessionInfo(
    val sessionId: String,
    val deviceName: String? = null,
    val createdAt: String,
    val lastUsedAt: String,
    val expiresAt: String,
    val current: Boolean,
    val user: UserProfile? = null,
)

@Serializable
data class SessionListResponse(
    val sessions: List<SessionInfo>,
)

@Serializable
data class UpdateAccountRequest(
    val displayName: String,
)

@Serializable
data class ChangePasswordRequest(
    val currentPassword: String,
    val newPassword: String,
)

@Serializable
data class AdminCreateUserRequest(
    val username: String,
    val displayName: String? = null,
    val password: String,
    val role: InstanceRole = InstanceRole.USER,
)

@Serializable
data class AdminUpdateUserRequest(
    val displayName: String? = null,
    val role: InstanceRole? = null,
    val status: UserStatus? = null,
)

@Serializable
data class AdminResetPasswordRequest(
    val newPassword: String,
)

@Serializable
data class InvitationTripSummary(
    val id: String,
    val title: String,
)

@Serializable
data class InvitationInfo(
    val id: String,
    val status: InvitationStatus,
    val createdBy: UserSummary,
    val trip: InvitationTripSummary? = null,
    val tripRole: TripCollaboratorRole? = null,
    val note: String? = null,
    val expiresAt: String,
    val acceptedAt: String? = null,
    val acceptedBy: UserSummary? = null,
    val revokedAt: String? = null,
    val createdAt: String,
)

@Serializable
data class InvitationListResponse(
    val invitations: List<InvitationInfo>,
)

@Serializable
data class CreateInvitationRequest(
    val tripId: String? = null,
    val tripRole: TripCollaboratorRole? = null,
    val expiresInDays: Int? = null,
    val note: String? = null,
)

@Serializable
data class CreatedInvitationResponse(
    val invitation: InvitationInfo,
    val token: String,
    val invitePath: String,
)

@Serializable
data class InvitationPreview(
    val valid: Boolean = true,
    val expiresAt: String,
    val invitedBy: UserSummary,
    val trip: InvitationTripSummary? = null,
    val tripRole: TripCollaboratorRole? = null,
)

@Serializable
data class AcceptInvitationRequest(
    val username: String,
    val displayName: String? = null,
    val password: String,
    val deviceName: String? = null,
)

@Serializable
data class AcceptInvitationResponse(
    val token: String,
    val sessionId: String,
    val deviceName: String? = null,
    val createdAt: String,
    val expiresAt: String,
    val user: UserProfile,
    val joinedTripId: String? = null,
)

data class AuthenticatedSession(
    val id: UUID,
    val userId: UUID,
    val username: String,
    val displayName: String,
    val userRole: InstanceRole,
    val userStatus: UserStatus,
    val userCreatedAt: Instant,
    val deviceName: String?,
    val createdAt: Instant,
    val lastUsedAt: Instant,
    val expiresAt: Instant,
) {
    fun toUserProfile(): UserProfile = UserProfile(
        id = userId.toString(),
        username = username,
        displayName = displayName,
        role = userRole,
        status = userStatus,
        createdAt = userCreatedAt.toString(),
    )
}
