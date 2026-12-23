package app.illuc.backend.auth

import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

@Serializable
data class LoginRequest(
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
)

@Serializable
data class SessionInfo(
    val sessionId: String,
    val deviceName: String? = null,
    val createdAt: String,
    val lastUsedAt: String,
    val expiresAt: String,
    val current: Boolean,
)

@Serializable
data class SessionListResponse(
    val sessions: List<SessionInfo>,
)

data class AuthenticatedSession(
    val id: UUID,
    val deviceName: String?,
    val createdAt: Instant,
    val lastUsedAt: Instant,
    val expiresAt: Instant,
)
