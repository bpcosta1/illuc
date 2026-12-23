package app.illuc.backend.auth

import app.illuc.backend.db.Database
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.UnauthorizedException
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

class AuthService(
    private val database: Database,
    instancePassword: String,
    private val sessionTtlDays: Long,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val expectedPasswordDigest: ByteArray = sha256Bytes(instancePassword)
    private val secureRandom = SecureRandom()

    fun login(request: LoginRequest): LoginResponse {
        val errors = mutableListOf<FieldError>()
        if (request.password.isEmpty()) {
            errors.add(FieldError("password", "Must not be empty."))
        }
        val deviceName = Validation.normalizeOptionalText(request.deviceName, "deviceName", 120, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val providedDigest = sha256Bytes(request.password)
        if (!MessageDigest.isEqual(expectedPasswordDigest, providedDigest)) {
            throw UnauthorizedException(
                code = "invalid_credentials",
                message = "Invalid instance password.",
            )
        }

        val sessionId = UUID.randomUUID()
        val token = generateOpaqueToken()
        val tokenHash = sha256Hex(token)
        val now = Instant.now(clock)
        val expiresAt = now.plus(sessionTtlDays, ChronoUnit.DAYS)

        database.inTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO sessions (id, token_hash, device_name, created_at, last_used_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, sessionId)
                stmt.setString(2, tokenHash)
                stmt.setString(3, deviceName)
                stmt.setTimestamp(4, Timestamp.from(now))
                stmt.setTimestamp(5, Timestamp.from(now))
                stmt.setTimestamp(6, Timestamp.from(expiresAt))
                stmt.executeUpdate()
            }
        }

        return LoginResponse(
            token = token,
            sessionId = sessionId.toString(),
            deviceName = deviceName,
            createdAt = now.toString(),
            expiresAt = expiresAt.toString(),
        )
    }

    fun authenticateBearerToken(token: String): AuthenticatedSession {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            throw UnauthorizedException()
        }
        val tokenHash = sha256Hex(trimmed)
        val now = Instant.now(clock)

        val session = database.withConnection { conn ->
            conn.prepareStatement(
                """
                SELECT id, device_name, created_at, last_used_at, expires_at
                FROM sessions
                WHERE token_hash = ?
                  AND revoked_at IS NULL
                  AND expires_at > ?
                """.trimIndent(),
            ).use { stmt ->
                stmt.setString(1, tokenHash)
                stmt.setTimestamp(2, Timestamp.from(now))
                stmt.executeQuery().use { rs ->
                    if (!rs.next()) {
                        null
                    } else {
                        AuthenticatedSession(
                            id = rs.getObject("id", UUID::class.java),
                            deviceName = rs.getString("device_name"),
                            createdAt = rs.getTimestamp("created_at").toInstant(),
                            lastUsedAt = rs.getTimestamp("last_used_at").toInstant(),
                            expiresAt = rs.getTimestamp("expires_at").toInstant(),
                        )
                    }
                }
            }
        } ?: throw UnauthorizedException(
            code = "unauthorized",
            message = "Session token is invalid, expired, or revoked.",
        )

        if (session.lastUsedAt.isBefore(now.minusSeconds(60))) {
            database.withConnection { conn ->
                conn.prepareStatement(
                    """
                    UPDATE sessions
                    SET last_used_at = ?
                    WHERE id = ? AND revoked_at IS NULL
                    """.trimIndent(),
                ).use { stmt ->
                    stmt.setTimestamp(1, Timestamp.from(now))
                    stmt.setObject(2, session.id)
                    stmt.executeUpdate()
                }
            }
            return session.copy(lastUsedAt = now)
        }

        return session
    }

    fun listActiveSessions(currentSessionId: UUID): SessionListResponse {
        val now = Instant.now(clock)
        val sessions = database.withConnection { conn ->
            conn.prepareStatement(
                """
                SELECT id, device_name, created_at, last_used_at, expires_at
                FROM sessions
                WHERE revoked_at IS NULL
                  AND expires_at > ?
                ORDER BY created_at DESC
                """.trimIndent(),
            ).use { stmt ->
                stmt.setTimestamp(1, Timestamp.from(now))
                stmt.executeQuery().use { rs ->
                    buildList {
                        while (rs.next()) {
                            val id = rs.getObject("id", UUID::class.java)
                            add(
                                SessionInfo(
                                    sessionId = id.toString(),
                                    deviceName = rs.getString("device_name"),
                                    createdAt = rs.getTimestamp("created_at").toInstant().toString(),
                                    lastUsedAt = rs.getTimestamp("last_used_at").toInstant().toString(),
                                    expiresAt = rs.getTimestamp("expires_at").toInstant().toString(),
                                    current = id == currentSessionId,
                                ),
                            )
                        }
                    }
                }
            }
        }
        return SessionListResponse(sessions = sessions)
    }

    fun revokeSession(sessionId: UUID): Boolean {
        val now = Instant.now(clock)
        val updated = database.inTransaction { conn ->
            conn.prepareStatement(
                """
                UPDATE sessions
                SET revoked_at = ?
                WHERE id = ? AND revoked_at IS NULL
                """.trimIndent(),
            ).use { stmt ->
                stmt.setTimestamp(1, Timestamp.from(now))
                stmt.setObject(2, sessionId)
                stmt.executeUpdate()
            }
        }
        return updated > 0
    }

    fun revokeSessionOrThrow(sessionId: UUID) {
        if (!revokeSession(sessionId)) {
            throw NotFoundException("Active session not found.")
        }
    }

    private fun generateOpaqueToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return "illuc_$encoded"
    }

    companion object {
        private fun sha256Bytes(value: String): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))

        fun sha256Hex(value: String): String =
            sha256Bytes(value).joinToString("") { "%02x".format(it) }
    }
}
