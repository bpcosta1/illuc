package app.illuc.backend.auth

import app.illuc.backend.db.Database
import app.illuc.backend.http.BadRequestException
import app.illuc.backend.http.ConflictException
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.ForbiddenException
import app.illuc.backend.http.GoneException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.UnauthorizedException
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Timestamp
import java.sql.Types
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

class AuthService(
    private val database: Database,
    setupToken: String?,
    private val sessionTtlDays: Long,
    private val clock: Clock = Clock.systemUTC(),
    private val passwordHasher: PasswordHasher = PasswordHasher(),
) {
    private val expectedSetupTokenDigest: ByteArray? =
        setupToken?.trim()?.takeIf { it.isNotEmpty() }?.let(::sha256Bytes)
    private val secureRandom = SecureRandom()

    fun needsSetup(): Boolean = database.withConnection { conn ->
        !hasAnyUsers(conn)
    }

    fun completeInitialSetup(request: InitialSetupRequest): LoginResponse {
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            acquireSetupLock(conn)
            if (hasAnyUsers(conn)) {
                throw ConflictException(
                    code = "setup_already_completed",
                    message = "Initial administrator setup has already been completed.",
                )
            }

            val errors = mutableListOf<FieldError>()
            if (request.setupToken.trim().isEmpty()) {
                errors.add(FieldError("setupToken", "Must not be blank."))
            }
            val username = validateUsername(request.username, "username", errors)
            val displayName = validateOptionalDisplayName(request.displayName, username, "displayName", errors)
            validateNewPassword(request.password, "password", errors)
            val deviceName = Validation.normalizeOptionalText(request.deviceName, "deviceName", 120, errors)
            if (errors.isNotEmpty()) {
                throw ValidationException(errors)
            }

            val expectedDigest = expectedSetupTokenDigest ?: throw ConflictException(
                code = "setup_token_not_configured",
                message = "Initial setup requires ILLUC_SETUP_TOKEN to be configured on the server.",
            )

            val providedDigest = sha256Bytes(request.setupToken.trim())
            if (!MessageDigest.isEqual(expectedDigest, providedDigest)) {
                throw UnauthorizedException(
                    code = "invalid_setup_token",
                    message = "Invalid setup token.",
                )
            }

            val userId = UUID.randomUUID()
            val passwordHash = passwordHasher.hash(request.password)
            val user = insertUser(
                conn = conn,
                id = userId,
                username = username,
                displayName = displayName,
                passwordHash = passwordHash,
                role = InstanceRole.ADMIN,
                now = now,
            )

            // Claim any trips migrated from an older single-password installation.
            conn.prepareStatement("UPDATE trips SET owner_id = ? WHERE owner_id IS NULL").use { stmt ->
                stmt.setObject(1, userId)
                stmt.executeUpdate()
            }

            createSessionForUser(conn, user, deviceName, now)
        }
    }

    fun login(request: LoginRequest): LoginResponse {
        val errors = mutableListOf<FieldError>()
        val normalizedUsername = request.username.trim().lowercase()
        if (normalizedUsername.isEmpty()) {
            errors.add(FieldError("username", "Must not be blank."))
        }
        if (request.password.isEmpty()) {
            errors.add(FieldError("password", "Must not be empty."))
        }
        val deviceName = Validation.normalizeOptionalText(request.deviceName, "deviceName", 120, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        val user = database.withConnection { conn ->
            findUserByUsername(conn, normalizedUsername)
        }

        if (user == null) {
            passwordHasher.verifyDummy(request.password)
            throw UnauthorizedException(
                code = "invalid_credentials",
                message = "Invalid username or password.",
            )
        }

        if (!passwordHasher.verify(request.password, user.passwordHash)) {
            throw UnauthorizedException(
                code = "invalid_credentials",
                message = "Invalid username or password.",
            )
        }

        if (user.status != UserStatus.ACTIVE) {
            throw UnauthorizedException(
                code = "account_disabled",
                message = "This account has been disabled by an administrator.",
            )
        }

        return database.inTransaction { conn ->
            createSessionForUser(conn, user.toProfile(), deviceName, now)
        }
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
                SELECT
                    s.id,
                    s.user_id,
                    s.device_name,
                    s.created_at,
                    s.last_used_at,
                    s.expires_at,
                    u.username,
                    u.display_name,
                    u.role,
                    u.status,
                    u.created_at AS user_created_at
                FROM sessions s
                JOIN users u ON u.id = s.user_id
                WHERE s.token_hash = ?
                  AND s.revoked_at IS NULL
                  AND s.expires_at > ?
                  AND u.status = 'active'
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
                            userId = rs.getObject("user_id", UUID::class.java),
                            username = rs.getString("username"),
                            displayName = rs.getString("display_name"),
                            userRole = InstanceRole.fromDbValue(rs.getString("role")),
                            userStatus = UserStatus.fromDbValue(rs.getString("status")),
                            userCreatedAt = rs.getTimestamp("user_created_at").toInstant(),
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

    fun listActiveSessions(userId: UUID, currentSessionId: UUID): SessionListResponse {
        val now = Instant.now(clock)
        val sessions = database.withConnection { conn ->
            conn.prepareStatement(
                """
                SELECT id, device_name, created_at, last_used_at, expires_at
                FROM sessions
                WHERE user_id = ?
                  AND revoked_at IS NULL
                  AND expires_at > ?
                ORDER BY created_at DESC
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, userId)
                stmt.setTimestamp(2, Timestamp.from(now))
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

    fun revokeSession(userId: UUID, sessionId: UUID): Boolean {
        val now = Instant.now(clock)
        val updated = database.inTransaction { conn ->
            conn.prepareStatement(
                """
                UPDATE sessions
                SET revoked_at = ?
                WHERE id = ? AND user_id = ? AND revoked_at IS NULL
                """.trimIndent(),
            ).use { stmt ->
                stmt.setTimestamp(1, Timestamp.from(now))
                stmt.setObject(2, sessionId)
                stmt.setObject(3, userId)
                stmt.executeUpdate()
            }
        }
        return updated > 0
    }

    fun revokeSessionOrThrow(userId: UUID, sessionId: UUID) {
        if (!revokeSession(userId, sessionId)) {
            throw NotFoundException("Active session not found.")
        }
    }

    fun updateOwnAccount(userId: UUID, request: UpdateAccountRequest): UserProfile {
        val errors = mutableListOf<FieldError>()
        val displayName = Validation.validateRequiredText(request.displayName, "displayName", 80, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            conn.prepareStatement(
                """
                UPDATE users
                SET display_name = ?, updated_at = ?
                WHERE id = ? AND status = 'active'
                RETURNING id, username, display_name, role, status, created_at
                """.trimIndent(),
            ).use { stmt ->
                stmt.setString(1, displayName)
                stmt.setTimestamp(2, Timestamp.from(now))
                stmt.setObject(3, userId)
                stmt.executeQuery().use { rs ->
                    if (!rs.next()) {
                        throw UnauthorizedException()
                    }
                    UserProfile(
                        id = rs.getObject("id", UUID::class.java).toString(),
                        username = rs.getString("username"),
                        displayName = rs.getString("display_name"),
                        role = InstanceRole.fromDbValue(rs.getString("role")),
                        status = UserStatus.fromDbValue(rs.getString("status")),
                        createdAt = rs.getTimestamp("created_at").toInstant().toString(),
                    )
                }
            }
        }
    }

    fun changeOwnPassword(userId: UUID, currentSessionId: UUID, request: ChangePasswordRequest) {
        val errors = mutableListOf<FieldError>()
        if (request.currentPassword.isEmpty()) {
            errors.add(FieldError("currentPassword", "Must not be empty."))
        }
        validateNewPassword(request.newPassword, "newPassword", errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        database.inTransaction { conn ->
            val user = findUserById(conn, userId) ?: throw UnauthorizedException()
            if (!passwordHasher.verify(request.currentPassword, user.passwordHash)) {
                throw UnauthorizedException(
                    code = "invalid_credentials",
                    message = "Current password is incorrect.",
                )
            }
            val newHash = passwordHasher.hash(request.newPassword)
            conn.prepareStatement(
                """
                UPDATE users
                SET password_hash = ?, updated_at = ?
                WHERE id = ?
                """.trimIndent(),
            ).use { stmt ->
                stmt.setString(1, newHash)
                stmt.setTimestamp(2, Timestamp.from(now))
                stmt.setObject(3, userId)
                stmt.executeUpdate()
            }
            // Revoke all other active sessions on password change; keep the current session active.
            conn.prepareStatement(
                """
                UPDATE sessions
                SET revoked_at = ?
                WHERE user_id = ? AND id <> ? AND revoked_at IS NULL
                """.trimIndent(),
            ).use { stmt ->
                stmt.setTimestamp(1, Timestamp.from(now))
                stmt.setObject(2, userId)
                stmt.setObject(3, currentSessionId)
                stmt.executeUpdate()
            }
        }
    }

    fun searchActiveUsers(query: String?): UserDirectoryResponse {
        val trimmed = query?.trim().orEmpty()
        val users = database.withConnection { conn ->
            if (trimmed.isEmpty()) {
                conn.prepareStatement(
                    """
                    SELECT id, username, display_name
                    FROM users
                    WHERE status = 'active'
                    ORDER BY username ASC
                    LIMIT 50
                    """.trimIndent(),
                ).use { stmt ->
                    stmt.executeQuery().use { rs -> readUserSummaries(rs) }
                }
            } else {
                val escaped = escapeLike(trimmed)
                val pattern = "%$escaped%"
                conn.prepareStatement(
                    """
                    SELECT id, username, display_name
                    FROM users
                    WHERE status = 'active'
                      AND (username ILIKE ? ESCAPE '\' OR display_name ILIKE ? ESCAPE '\')
                    ORDER BY
                        CASE WHEN LOWER(username) = LOWER(?) THEN 0
                             WHEN username ILIKE ? ESCAPE '\' THEN 1
                             ELSE 2 END,
                        username ASC
                    LIMIT 50
                    """.trimIndent(),
                ).use { stmt ->
                    stmt.setString(1, pattern)
                    stmt.setString(2, pattern)
                    stmt.setString(3, trimmed)
                    stmt.setString(4, "$escaped%")
                    stmt.executeQuery().use { rs -> readUserSummaries(rs) }
                }
            }
        }
        return UserDirectoryResponse(users = users)
    }

    // --- Admin user management ---

    fun listUsersAdmin(): AdminUserListResponse {
        val now = Instant.now(clock)
        val users = database.withConnection { conn ->
            conn.prepareStatement(
                """
                SELECT
                    u.id,
                    u.username,
                    u.display_name,
                    u.role,
                    u.status,
                    u.created_at,
                    u.updated_at,
                    u.disabled_at,
                    COUNT(s.id) AS active_session_count
                FROM users u
                LEFT JOIN sessions s
                    ON s.user_id = u.id
                   AND s.revoked_at IS NULL
                   AND s.expires_at > ?
                GROUP BY u.id
                ORDER BY
                    CASE WHEN u.role = 'admin' THEN 0 ELSE 1 END,
                    u.username ASC
                """.trimIndent(),
            ).use { stmt ->
                stmt.setTimestamp(1, Timestamp.from(now))
                stmt.executeQuery().use { rs ->
                    buildList {
                        while (rs.next()) {
                            add(readAdminUserInfo(rs))
                        }
                    }
                }
            }
        }
        return AdminUserListResponse(users = users)
    }

    fun createUserAdmin(request: AdminCreateUserRequest): AdminUserInfo {
        val errors = mutableListOf<FieldError>()
        val username = validateUsername(request.username, "username", errors)
        val displayName = validateOptionalDisplayName(request.displayName, username, "displayName", errors)
        validateNewPassword(request.password, "password", errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        val id = UUID.randomUUID()
        val passwordHash = passwordHasher.hash(request.password)

        return database.inTransaction { conn ->
            insertUser(
                conn = conn,
                id = id,
                username = username,
                displayName = displayName,
                passwordHash = passwordHash,
                role = request.role,
                now = now,
            )
            AdminUserInfo(
                id = id.toString(),
                username = username,
                displayName = displayName,
                role = request.role,
                status = UserStatus.ACTIVE,
                createdAt = now.toString(),
                updatedAt = now.toString(),
                disabledAt = null,
                activeSessionCount = 0,
            )
        }
    }

    fun updateUserAdmin(
        actingAdminId: UUID,
        targetUserId: UUID,
        request: AdminUpdateUserRequest,
    ): AdminUserInfo {
        if (request.displayName == null && request.role == null && request.status == null) {
            throw BadRequestException(
                code = "empty_update",
                message = "Provide at least one field to update (displayName, role, or status).",
            )
        }
        val errors = mutableListOf<FieldError>()
        val nextDisplayName = request.displayName?.let {
            Validation.validateRequiredText(it, "displayName", 80, errors)
        }
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            // Lock active admin rows to serialize role/status transitions safely.
            val activeAdminIds = conn.prepareStatement(
                "SELECT id FROM users WHERE role = 'admin' AND status = 'active' FOR UPDATE",
            ).use { stmt ->
                stmt.executeQuery().use { rs ->
                    buildSet {
                        while (rs.next()) add(rs.getObject("id", UUID::class.java))
                    }
                }
            }

            val existing = findUserByIdForUpdate(conn, targetUserId)
                ?: throw NotFoundException("User '$targetUserId' was not found.")

            val targetRole = request.role ?: existing.role
            val targetStatus = request.status ?: existing.status

            if (targetUserId == actingAdminId && targetStatus == UserStatus.DISABLED) {
                throw ConflictException(
                    code = "cannot_disable_self",
                    message = "You cannot disable your own administrator account.",
                )
            }

            val wasActiveAdmin = existing.role == InstanceRole.ADMIN && existing.status == UserStatus.ACTIVE
            val willBeActiveAdmin = targetRole == InstanceRole.ADMIN && targetStatus == UserStatus.ACTIVE
            if (wasActiveAdmin && !willBeActiveAdmin && activeAdminIds.size <= 1) {
                throw ConflictException(
                    code = "last_admin_required",
                    message = "At least one active administrator account is required.",
                )
            }

            val finalDisplayName = nextDisplayName ?: existing.displayName
            val finalDisabledAt = when {
                targetStatus == UserStatus.DISABLED && existing.status != UserStatus.DISABLED -> now
                targetStatus == UserStatus.ACTIVE -> null
                else -> existing.disabledAt
            }

            conn.prepareStatement(
                """
                UPDATE users
                SET display_name = ?,
                    role = ?,
                    status = ?,
                    disabled_at = ?,
                    updated_at = ?
                WHERE id = ?
                """.trimIndent(),
            ).use { stmt ->
                stmt.setString(1, finalDisplayName)
                stmt.setString(2, targetRole.dbValue)
                stmt.setString(3, targetStatus.dbValue)
                if (finalDisabledAt == null) stmt.setNull(4, Types.TIMESTAMP_WITH_TIMEZONE)
                else stmt.setTimestamp(4, Timestamp.from(finalDisabledAt))
                stmt.setTimestamp(5, Timestamp.from(now))
                stmt.setObject(6, targetUserId)
                stmt.executeUpdate()
            }

            if (targetStatus == UserStatus.DISABLED) {
                revokeAllUserSessions(conn, targetUserId, now)
            }

            val activeSessions = countActiveUserSessions(conn, targetUserId, now)
            AdminUserInfo(
                id = targetUserId.toString(),
                username = existing.username,
                displayName = finalDisplayName,
                role = targetRole,
                status = targetStatus,
                createdAt = existing.createdAt.toString(),
                updatedAt = now.toString(),
                disabledAt = finalDisabledAt?.toString(),
                activeSessionCount = activeSessions,
            )
        }
    }

    fun resetUserPasswordAdmin(targetUserId: UUID, request: AdminResetPasswordRequest) {
        val errors = mutableListOf<FieldError>()
        validateNewPassword(request.newPassword, "newPassword", errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        val newHash = passwordHasher.hash(request.newPassword)
        database.inTransaction { conn ->
            val updated = conn.prepareStatement(
                """
                UPDATE users
                SET password_hash = ?, updated_at = ?
                WHERE id = ?
                """.trimIndent(),
            ).use { stmt ->
                stmt.setString(1, newHash)
                stmt.setTimestamp(2, Timestamp.from(now))
                stmt.setObject(3, targetUserId)
                stmt.executeUpdate()
            }
            if (updated == 0) {
                throw NotFoundException("User '$targetUserId' was not found.")
            }
            revokeAllUserSessions(conn, targetUserId, now)
        }
    }

    // --- Invitations ---

    fun createInvitation(
        actingAdminId: UUID,
        request: CreateInvitationRequest,
    ): CreatedInvitationResponse {
        val errors = mutableListOf<FieldError>()
        val tripId = request.tripId?.trim()?.ifEmpty { null }?.let { raw ->
            try {
                UUID.fromString(raw)
            } catch (_: IllegalArgumentException) {
                errors.add(FieldError("tripId", "Must be a valid UUID."))
                null
            }
        }
        if (tripId != null && request.tripRole == null) {
            errors.add(FieldError("tripRole", "Must be provided when tripId is set."))
        }
        if (tripId == null && request.tripRole != null) {
            errors.add(FieldError("tripRole", "Cannot be set without tripId."))
        }
        val expiresInDays = request.expiresInDays ?: DEFAULT_INVITATION_EXPIRY_DAYS
        if (expiresInDays !in 1..MAX_INVITATION_EXPIRY_DAYS) {
            errors.add(FieldError("expiresInDays", "Must be between 1 and $MAX_INVITATION_EXPIRY_DAYS days."))
        }
        val note = Validation.normalizeOptionalText(request.note, "note", 200, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        val expiresAt = now.plus(expiresInDays.toLong(), ChronoUnit.DAYS)
        val invitationId = UUID.randomUUID()
        val token = generateOpaqueToken(prefix = "illuc_inv_")
        val tokenHash = sha256Hex(token)

        val info = database.inTransaction { conn ->
            val creator = findUserById(conn, actingAdminId) ?: throw UnauthorizedException()
            val tripSummary = if (tripId != null) {
                val tripInfo = findTripOwnershipForInvitation(conn, tripId, actingAdminId)
                when {
                    tripInfo == null -> throw NotFoundException("Trip '$tripId' was not found.")
                    !tripInfo.isOwner -> throw ForbiddenException(
                        message = "Only the trip owner can create invitation links for this trip.",
                    )
                    else -> InvitationTripSummary(id = tripId.toString(), title = tripInfo.title)
                }
            } else {
                null
            }

            conn.prepareStatement(
                """
                INSERT INTO invitations (
                    id, token_hash, created_by_user_id, trip_id, trip_role, note, expires_at, created_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, invitationId)
                stmt.setString(2, tokenHash)
                stmt.setObject(3, actingAdminId)
                if (tripId == null) stmt.setNull(4, Types.OTHER) else stmt.setObject(4, tripId)
                stmt.setString(5, request.tripRole?.dbValue)
                stmt.setString(6, note)
                stmt.setTimestamp(7, Timestamp.from(expiresAt))
                stmt.setTimestamp(8, Timestamp.from(now))
                stmt.executeUpdate()
            }

            InvitationInfo(
                id = invitationId.toString(),
                status = InvitationStatus.PENDING,
                createdBy = creator.toSummary(),
                trip = tripSummary,
                tripRole = request.tripRole,
                note = note,
                expiresAt = expiresAt.toString(),
                acceptedAt = null,
                acceptedBy = null,
                revokedAt = null,
                createdAt = now.toString(),
            )
        }

        return CreatedInvitationResponse(
            invitation = info,
            token = token,
            invitePath = "/invite/$token",
        )
    }

    fun listInvitationsAdmin(
        actingAdminId: UUID,
        tripId: UUID? = null,
    ): InvitationListResponse {
        val now = Instant.now(clock)
        val invitations = database.withConnection { conn ->
            if (tripId != null) {
                val tripInfo = findTripOwnershipForInvitation(conn, tripId, actingAdminId)
                when {
                    tripInfo == null -> throw NotFoundException("Trip '$tripId' was not found.")
                    !tripInfo.isOwner -> throw ForbiddenException(
                        message = "Only the trip owner can view invitations for this trip.",
                    )
                }
            }
            queryInvitations(conn, actingAdminId, tripId, pendingOnly = false, now = now)
        }
        return InvitationListResponse(invitations = invitations)
    }

    internal fun listPendingTripInvitationsForOwner(
        conn: Connection,
        ownerId: UUID,
        tripId: UUID,
        now: Instant,
    ): List<InvitationInfo> = queryInvitations(conn, ownerId, tripId, pendingOnly = true, now = now)

    fun revokeInvitationAdmin(invitationId: UUID) {
        val now = Instant.now(clock)
        database.inTransaction { conn ->
            val state = conn.prepareStatement(
                """
                SELECT accepted_at, revoked_at
                FROM invitations
                WHERE id = ?
                FOR UPDATE
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, invitationId)
                stmt.executeQuery().use { rs ->
                    if (!rs.next()) null
                    else (rs.getTimestamp("accepted_at") != null) to (rs.getTimestamp("revoked_at") != null)
                }
            } ?: throw NotFoundException("Invitation '$invitationId' was not found.")

            val (alreadyAccepted, alreadyRevoked) = state
            if (alreadyAccepted) {
                throw ConflictException(
                    code = "invitation_already_used",
                    message = "This invitation has already been used.",
                )
            }
            if (alreadyRevoked) {
                throw ConflictException(
                    code = "invitation_already_revoked",
                    message = "This invitation has already been revoked.",
                )
            }

            conn.prepareStatement(
                "UPDATE invitations SET revoked_at = ? WHERE id = ?",
            ).use { stmt ->
                stmt.setTimestamp(1, Timestamp.from(now))
                stmt.setObject(2, invitationId)
                stmt.executeUpdate()
            }
        }
    }

    fun previewInvitation(token: String): InvitationPreview {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            throw NotFoundException("Invitation was not found.", code = "invitation_not_found")
        }
        val tokenHash = sha256Hex(trimmed)
        val now = Instant.now(clock)

        return database.withConnection { conn ->
            val row = findInvitationByHash(conn, tokenHash, forUpdate = false)
                ?: throw NotFoundException("Invitation was not found.", code = "invitation_not_found")
            ensureInvitationUsable(row, now)
            InvitationPreview(
                valid = true,
                expiresAt = row.expiresAt.toString(),
                invitedBy = row.createdBy,
                trip = if (row.tripId != null && row.tripTitle != null) {
                    InvitationTripSummary(id = row.tripId.toString(), title = row.tripTitle)
                } else {
                    null
                },
                tripRole = row.tripRole,
            )
        }
    }

    fun acceptInvitation(token: String, request: AcceptInvitationRequest): AcceptInvitationResponse {
        val trimmedToken = token.trim()
        if (trimmedToken.isEmpty()) {
            throw NotFoundException("Invitation was not found.", code = "invitation_not_found")
        }

        val errors = mutableListOf<FieldError>()
        val username = validateUsername(request.username, "username", errors)
        val displayName = validateOptionalDisplayName(request.displayName, username, "displayName", errors)
        validateNewPassword(request.password, "password", errors)
        val deviceName = Validation.normalizeOptionalText(request.deviceName, "deviceName", 120, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val tokenHash = sha256Hex(trimmedToken)
        val now = Instant.now(clock)
        val passwordHash = passwordHasher.hash(request.password)

        return database.inTransaction { conn ->
            val invitation = findInvitationByHash(conn, tokenHash, forUpdate = true)
                ?: throw NotFoundException("Invitation was not found.", code = "invitation_not_found")
            ensureInvitationUsable(invitation, now)

            val userId = UUID.randomUUID()
            val user = insertUser(
                conn = conn,
                id = userId,
                username = username,
                displayName = displayName,
                passwordHash = passwordHash,
                role = InstanceRole.USER,
                now = now,
            )

            conn.prepareStatement(
                """
                UPDATE invitations
                SET accepted_at = ?, accepted_by_user_id = ?
                WHERE id = ?
                """.trimIndent(),
            ).use { stmt ->
                stmt.setTimestamp(1, Timestamp.from(now))
                stmt.setObject(2, userId)
                stmt.setObject(3, invitation.id)
                stmt.executeUpdate()
            }

            if (invitation.tripId != null && invitation.tripRole != null) {
                conn.prepareStatement(
                    """
                    INSERT INTO trip_members (trip_id, user_id, role, added_by_user_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT (trip_id, user_id) DO NOTHING
                    """.trimIndent(),
                ).use { stmt ->
                    stmt.setObject(1, invitation.tripId)
                    stmt.setObject(2, userId)
                    stmt.setString(3, invitation.tripRole.dbValue)
                    stmt.setObject(4, invitation.createdByUserId)
                    stmt.setTimestamp(5, Timestamp.from(now))
                    stmt.setTimestamp(6, Timestamp.from(now))
                    stmt.executeUpdate()
                }
                conn.prepareStatement(
                    "UPDATE trips SET revision = revision + 1, updated_at = ? WHERE id = ?",
                ).use { stmt ->
                    stmt.setTimestamp(1, Timestamp.from(now))
                    stmt.setObject(2, invitation.tripId)
                    stmt.executeUpdate()
                }
            }

            val login = createSessionForUser(conn, user, deviceName, now)
            AcceptInvitationResponse(
                token = login.token,
                sessionId = login.sessionId,
                deviceName = login.deviceName,
                createdAt = login.createdAt,
                expiresAt = login.expiresAt,
                user = login.user,
                joinedTripId = invitation.tripId?.toString(),
            )
        }
    }

    // --- Internal helpers ---

    private fun acquireSetupLock(conn: Connection) {
        conn.prepareStatement("SELECT pg_advisory_xact_lock(?)").use { stmt ->
            stmt.setLong(1, SETUP_ADVISORY_LOCK_KEY)
            stmt.execute()
        }
    }

    private fun hasAnyUsers(conn: Connection): Boolean =
        conn.prepareStatement("SELECT EXISTS (SELECT 1 FROM users)").use { stmt ->
            stmt.executeQuery().use { rs ->
                rs.next() && rs.getBoolean(1)
            }
        }

    private fun insertUser(
        conn: Connection,
        id: UUID,
        username: String,
        displayName: String,
        passwordHash: String,
        role: InstanceRole,
        now: Instant,
    ): UserProfile {
        try {
            conn.prepareStatement(
                """
                INSERT INTO users (id, username, display_name, password_hash, role, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'active', ?, ?)
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, id)
                stmt.setString(2, username)
                stmt.setString(3, displayName)
                stmt.setString(4, passwordHash)
                stmt.setString(5, role.dbValue)
                stmt.setTimestamp(6, Timestamp.from(now))
                stmt.setTimestamp(7, Timestamp.from(now))
                stmt.executeUpdate()
            }
        } catch (ex: SQLException) {
            if (ex.sqlState == POSTGRES_UNIQUE_VIOLATION) {
                throw ConflictException(
                    code = "username_taken",
                    message = "Username '$username' is already taken.",
                )
            }
            throw ex
        }
        return UserProfile(
            id = id.toString(),
            username = username,
            displayName = displayName,
            role = role,
            status = UserStatus.ACTIVE,
            createdAt = now.toString(),
        )
    }

    private fun createSessionForUser(
        conn: Connection,
        user: UserProfile,
        deviceName: String?,
        now: Instant,
    ): LoginResponse {
        val sessionId = UUID.randomUUID()
        val token = generateOpaqueToken(prefix = "illuc_")
        val tokenHash = sha256Hex(token)
        val expiresAt = now.plus(sessionTtlDays, ChronoUnit.DAYS)

        conn.prepareStatement(
            """
            INSERT INTO sessions (id, user_id, token_hash, device_name, created_at, last_used_at, expires_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, sessionId)
            stmt.setObject(2, UUID.fromString(user.id))
            stmt.setString(3, tokenHash)
            stmt.setString(4, deviceName)
            stmt.setTimestamp(5, Timestamp.from(now))
            stmt.setTimestamp(6, Timestamp.from(now))
            stmt.setTimestamp(7, Timestamp.from(expiresAt))
            stmt.executeUpdate()
        }

        return LoginResponse(
            token = token,
            sessionId = sessionId.toString(),
            deviceName = deviceName,
            createdAt = now.toString(),
            expiresAt = expiresAt.toString(),
            user = user,
        )
    }

    private fun revokeAllUserSessions(conn: Connection, userId: UUID, now: Instant) {
        conn.prepareStatement(
            "UPDATE sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL",
        ).use { stmt ->
            stmt.setTimestamp(1, Timestamp.from(now))
            stmt.setObject(2, userId)
            stmt.executeUpdate()
        }
    }

    private fun countActiveUserSessions(conn: Connection, userId: UUID, now: Instant): Int =
        conn.prepareStatement(
            """
            SELECT COUNT(*)
            FROM sessions
            WHERE user_id = ? AND revoked_at IS NULL AND expires_at > ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setTimestamp(2, Timestamp.from(now))
            stmt.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }

    private data class UserRecord(
        val id: UUID,
        val username: String,
        val displayName: String,
        val passwordHash: String,
        val role: InstanceRole,
        val status: UserStatus,
        val createdAt: Instant,
        val updatedAt: Instant,
        val disabledAt: Instant?,
    ) {
        fun toProfile() = UserProfile(
            id = id.toString(),
            username = username,
            displayName = displayName,
            role = role,
            status = status,
            createdAt = createdAt.toString(),
        )

        fun toSummary() = UserSummary(
            id = id.toString(),
            username = username,
            displayName = displayName,
        )
    }

    private fun findUserByUsername(conn: Connection, username: String): UserRecord? =
        conn.prepareStatement(
            """
            SELECT id, username, display_name, password_hash, role, status, created_at, updated_at, disabled_at
            FROM users
            WHERE username = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, username)
            stmt.executeQuery().use { rs -> if (rs.next()) readUserRecord(rs) else null }
        }

    private fun findUserById(conn: Connection, userId: UUID): UserRecord? =
        conn.prepareStatement(
            """
            SELECT id, username, display_name, password_hash, role, status, created_at, updated_at, disabled_at
            FROM users
            WHERE id = ?
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs -> if (rs.next()) readUserRecord(rs) else null }
        }

    private fun findUserByIdForUpdate(conn: Connection, userId: UUID): UserRecord? =
        conn.prepareStatement(
            """
            SELECT id, username, display_name, password_hash, role, status, created_at, updated_at, disabled_at
            FROM users
            WHERE id = ?
            FOR UPDATE
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs -> if (rs.next()) readUserRecord(rs) else null }
        }

    private fun readUserRecord(rs: ResultSet): UserRecord = UserRecord(
        id = rs.getObject("id", UUID::class.java),
        username = rs.getString("username"),
        displayName = rs.getString("display_name"),
        passwordHash = rs.getString("password_hash"),
        role = InstanceRole.fromDbValue(rs.getString("role")),
        status = UserStatus.fromDbValue(rs.getString("status")),
        createdAt = rs.getTimestamp("created_at").toInstant(),
        updatedAt = rs.getTimestamp("updated_at").toInstant(),
        disabledAt = rs.getTimestamp("disabled_at")?.toInstant(),
    )

    private fun readUserSummaries(rs: ResultSet): List<UserSummary> = buildList {
        while (rs.next()) {
            add(
                UserSummary(
                    id = rs.getObject("id", UUID::class.java).toString(),
                    username = rs.getString("username"),
                    displayName = rs.getString("display_name"),
                ),
            )
        }
    }

    private fun readAdminUserInfo(rs: ResultSet): AdminUserInfo = AdminUserInfo(
        id = rs.getObject("id", UUID::class.java).toString(),
        username = rs.getString("username"),
        displayName = rs.getString("display_name"),
        role = InstanceRole.fromDbValue(rs.getString("role")),
        status = UserStatus.fromDbValue(rs.getString("status")),
        createdAt = rs.getTimestamp("created_at").toInstant().toString(),
        updatedAt = rs.getTimestamp("updated_at").toInstant().toString(),
        disabledAt = rs.getTimestamp("disabled_at")?.toInstant()?.toString(),
        activeSessionCount = rs.getInt("active_session_count"),
    )

    private data class TripOwnershipCheck(val title: String, val isOwner: Boolean)

    private fun findTripOwnershipForInvitation(
        conn: Connection,
        tripId: UUID,
        userId: UUID,
    ): TripOwnershipCheck? =
        conn.prepareStatement(
            """
            SELECT t.title, (t.owner_id = ?) AS is_owner
            FROM trips t
            LEFT JOIN trip_members tm ON tm.trip_id = t.id AND tm.user_id = ?
            WHERE t.id = ?
              AND (t.owner_id = ? OR tm.user_id IS NOT NULL)
            """.trimIndent(),
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, userId)
            stmt.setObject(3, tripId)
            stmt.setObject(4, userId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) null
                else TripOwnershipCheck(
                    title = rs.getString("title"),
                    isOwner = rs.getBoolean("is_owner"),
                )
            }
        }

    private data class InvitationRecord(
        val id: UUID,
        val createdByUserId: UUID,
        val createdBy: UserSummary,
        val tripId: UUID?,
        val tripTitle: String?,
        val tripRole: TripCollaboratorRole?,
        val expiresAt: Instant,
        val acceptedAt: Instant?,
        val revokedAt: Instant?,
    )

    private fun findInvitationByHash(
        conn: Connection,
        tokenHash: String,
        forUpdate: Boolean,
    ): InvitationRecord? {
        val lockClause = if (forUpdate) " FOR UPDATE OF i" else ""
        return conn.prepareStatement(
            """
            SELECT
                i.id,
                i.created_by_user_id,
                i.trip_id,
                i.trip_role,
                i.expires_at,
                i.accepted_at,
                i.revoked_at,
                cu.username AS creator_username,
                cu.display_name AS creator_display_name,
                t.title AS trip_title
            FROM invitations i
            JOIN users cu ON cu.id = i.created_by_user_id
            LEFT JOIN trips t ON t.id = i.trip_id
            WHERE i.token_hash = ?$lockClause
            """.trimIndent(),
        ).use { stmt ->
            stmt.setString(1, tokenHash)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) {
                    null
                } else {
                    val createdById = rs.getObject("created_by_user_id", UUID::class.java)
                    InvitationRecord(
                        id = rs.getObject("id", UUID::class.java),
                        createdByUserId = createdById,
                        createdBy = UserSummary(
                            id = createdById.toString(),
                            username = rs.getString("creator_username"),
                            displayName = rs.getString("creator_display_name"),
                        ),
                        tripId = rs.getObject("trip_id", UUID::class.java),
                        tripTitle = rs.getString("trip_title"),
                        tripRole = rs.getString("trip_role")?.let(TripCollaboratorRole::fromDbValue),
                        expiresAt = rs.getTimestamp("expires_at").toInstant(),
                        acceptedAt = rs.getTimestamp("accepted_at")?.toInstant(),
                        revokedAt = rs.getTimestamp("revoked_at")?.toInstant(),
                    )
                }
            }
        }
    }

    private fun ensureInvitationUsable(row: InvitationRecord, now: Instant) {
        if (row.revokedAt != null) {
            throw GoneException(
                code = "invitation_revoked",
                message = "This invitation has been revoked.",
            )
        }
        if (row.acceptedAt != null) {
            throw GoneException(
                code = "invitation_used",
                message = "This invitation has already been used.",
            )
        }
        if (!row.expiresAt.isAfter(now)) {
            throw GoneException(
                code = "invitation_expired",
                message = "This invitation has expired.",
            )
        }
    }

    private fun queryInvitations(
        conn: Connection,
        viewerUserId: UUID,
        tripId: UUID?,
        pendingOnly: Boolean,
        now: Instant,
    ): List<InvitationInfo> {
        val conditions = mutableListOf<String>()
        if (tripId != null) {
            conditions.add("i.trip_id = ?")
        }
        if (pendingOnly) {
            conditions.add("i.accepted_at IS NULL AND i.revoked_at IS NULL AND i.expires_at > ?")
        }
        val whereClause = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        return conn.prepareStatement(
            """
            SELECT
                i.id,
                i.trip_id,
                i.trip_role,
                i.note,
                i.expires_at,
                i.accepted_at,
                i.revoked_at,
                i.created_at,
                cu.id AS creator_id,
                cu.username AS creator_username,
                cu.display_name AS creator_display_name,
                au.id AS accepted_by_id,
                au.username AS accepted_by_username,
                au.display_name AS accepted_by_display_name,
                CASE
                    WHEN t.id IS NOT NULL AND (t.owner_id = ? OR tm.user_id IS NOT NULL)
                    THEN t.title
                    ELSE NULL
                END AS visible_trip_title
            FROM invitations i
            JOIN users cu ON cu.id = i.created_by_user_id
            LEFT JOIN users au ON au.id = i.accepted_by_user_id
            LEFT JOIN trips t ON t.id = i.trip_id
            LEFT JOIN trip_members tm ON tm.trip_id = i.trip_id AND tm.user_id = ?
            $whereClause
            ORDER BY i.created_at DESC
            LIMIT 200
            """.trimIndent(),
        ).use { stmt ->
            var idx = 1
            stmt.setObject(idx++, viewerUserId)
            stmt.setObject(idx++, viewerUserId)
            if (tripId != null) {
                stmt.setObject(idx++, tripId)
            }
            if (pendingOnly) {
                stmt.setTimestamp(idx++, Timestamp.from(now))
            }
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        val acceptedAt = rs.getTimestamp("accepted_at")?.toInstant()
                        val revokedAt = rs.getTimestamp("revoked_at")?.toInstant()
                        val expiresAt = rs.getTimestamp("expires_at").toInstant()
                        val status = when {
                            revokedAt != null -> InvitationStatus.REVOKED
                            acceptedAt != null -> InvitationStatus.ACCEPTED
                            !expiresAt.isAfter(now) -> InvitationStatus.EXPIRED
                            else -> InvitationStatus.PENDING
                        }
                        val rowTripId = rs.getObject("trip_id", UUID::class.java)
                        val visibleTripTitle = rs.getString("visible_trip_title")
                        val acceptedById = rs.getObject("accepted_by_id", UUID::class.java)
                        add(
                            InvitationInfo(
                                id = rs.getObject("id", UUID::class.java).toString(),
                                status = status,
                                createdBy = UserSummary(
                                    id = rs.getObject("creator_id", UUID::class.java).toString(),
                                    username = rs.getString("creator_username"),
                                    displayName = rs.getString("creator_display_name"),
                                ),
                                trip = if (rowTripId != null && visibleTripTitle != null) {
                                    InvitationTripSummary(id = rowTripId.toString(), title = visibleTripTitle)
                                } else {
                                    null
                                },
                                tripRole = rs.getString("trip_role")?.let(TripCollaboratorRole::fromDbValue),
                                note = rs.getString("note"),
                                expiresAt = expiresAt.toString(),
                                acceptedAt = acceptedAt?.toString(),
                                acceptedBy = acceptedById?.let {
                                    UserSummary(
                                        id = it.toString(),
                                        username = rs.getString("accepted_by_username"),
                                        displayName = rs.getString("accepted_by_display_name"),
                                    )
                                },
                                revokedAt = revokedAt?.toString(),
                                createdAt = rs.getTimestamp("created_at").toInstant().toString(),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun generateOpaqueToken(prefix: String): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return "$prefix$encoded"
    }

    companion object {
        private const val SETUP_ADVISORY_LOCK_KEY = 735491827361L
        private const val POSTGRES_UNIQUE_VIOLATION = "23505"
        private const val DEFAULT_INVITATION_EXPIRY_DAYS = 7
        private const val MAX_INVITATION_EXPIRY_DAYS = 90
        private const val MIN_PASSWORD_LENGTH = 8
        private const val MAX_PASSWORD_LENGTH = 128
        private val USERNAME_REGEX = Regex("^[a-z0-9][a-z0-9._-]{1,31}$")

        fun validateUsername(
            raw: String?,
            field: String,
            errors: MutableList<FieldError>,
        ): String {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            when {
                normalized.isEmpty() -> errors.add(FieldError(field, "Must not be blank."))
                normalized.length < 2 || normalized.length > 32 ->
                    errors.add(FieldError(field, "Must be between 2 and 32 characters."))
                !USERNAME_REGEX.matches(normalized) ->
                    errors.add(
                        FieldError(
                            field,
                            "Must start with a letter or digit and use only lowercase letters, digits, '.', '_' or '-'.",
                        ),
                    )
            }
            return normalized
        }

        fun validateOptionalDisplayName(
            raw: String?,
            fallbackUsername: String,
            field: String,
            errors: MutableList<FieldError>,
        ): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return fallbackUsername
            if (trimmed.length > 80) {
                errors.add(FieldError(field, "Must be at most 80 characters."))
            }
            return trimmed
        }

        fun validateNewPassword(
            raw: String,
            field: String,
            errors: MutableList<FieldError>,
        ) {
            if (raw.length < MIN_PASSWORD_LENGTH) {
                errors.add(FieldError(field, "Must be at least $MIN_PASSWORD_LENGTH characters."))
            } else if (raw.length > MAX_PASSWORD_LENGTH) {
                errors.add(FieldError(field, "Must be at most $MAX_PASSWORD_LENGTH characters."))
            }
        }

        private fun escapeLike(value: String): String =
            value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

        private fun sha256Bytes(value: String): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))

        fun sha256Hex(value: String): String =
            sha256Bytes(value).joinToString("") { "%02x".format(it) }
    }
}
