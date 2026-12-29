package app.illuc.backend

import app.illuc.backend.auth.AcceptInvitationRequest
import app.illuc.backend.auth.AcceptInvitationResponse
import app.illuc.backend.auth.AdminCreateUserRequest
import app.illuc.backend.auth.AdminResetPasswordRequest
import app.illuc.backend.auth.AdminUpdateUserRequest
import app.illuc.backend.auth.AdminUserInfo
import app.illuc.backend.auth.AdminUserListResponse
import app.illuc.backend.auth.AuthService
import app.illuc.backend.auth.ChangePasswordRequest
import app.illuc.backend.auth.CreateInvitationRequest
import app.illuc.backend.auth.CreatedInvitationResponse
import app.illuc.backend.auth.InitialSetupRequest
import app.illuc.backend.auth.InstanceRole
import app.illuc.backend.auth.InvitationListResponse
import app.illuc.backend.auth.InvitationPreview
import app.illuc.backend.auth.InvitationStatus
import app.illuc.backend.auth.LoginRequest
import app.illuc.backend.auth.SessionInfo
import app.illuc.backend.auth.SessionListResponse
import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.auth.UpdateAccountRequest
import app.illuc.backend.auth.UserProfile
import app.illuc.backend.auth.UserStatus
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.http.ServerInfoResponse
import app.illuc.backend.trips.AcceptTripInvitationResponse
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.CreatedTripInvitationResponse
import app.illuc.backend.trips.TripListResponse
import app.illuc.backend.trips.TripMembersResponse
import app.illuc.backend.trips.TripSnapshot
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class AuthApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `login issues hashed bearer token, supports session listing, and revokes on logout or delete`() = withIllucApp { client ->
        // Unauthenticated request rejected.
        val unauth = client.get("/api/v1/trips")
        assertEquals(HttpStatusCode.Unauthorized, unauth.status)
        assertEquals("unauthorized", unauth.body<ApiErrorResponse>().code)

        // Complete initial admin setup first.
        val laptop = setupAdmin(client, deviceName = "ThinkPad")
        assertEquals(ADMIN_USERNAME, laptop.user.username)
        assertEquals(InstanceRole.ADMIN, laptop.user.role)

        // Wrong password rejected.
        val badLogin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = ADMIN_USERNAME, password = "wrong-password"))
        }
        assertEquals(HttpStatusCode.Unauthorized, badLogin.status)
        assertEquals("invalid_credentials", badLogin.body<ApiErrorResponse>().code)

        // Second valid login on another device.
        val phone = login(client, "Pixel 9")
        assertTrue(laptop.token.startsWith("illuc_"))
        assertNotEquals(laptop.token, phone.token)

        // Verify database stores SHA-256 hash only, never plaintext token.
        val storedHash = database.withConnection { conn ->
            conn.prepareStatement("SELECT token_hash FROM sessions WHERE id = ?").use { stmt ->
                stmt.setObject(1, UUID.fromString(laptop.sessionId))
                stmt.executeQuery().use { rs ->
                    assertTrue(rs.next())
                    rs.getString("token_hash")
                }
            }
        }
        assertEquals(AuthService.sha256Hex(laptop.token), storedHash)
        assertNotEquals(laptop.token, storedHash)

        // Inspect current session and list all sessions.
        val currentResp = client.get("/api/v1/auth/session") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.OK, currentResp.status)
        val current = currentResp.body<SessionInfo>()
        assertEquals(laptop.sessionId, current.sessionId)
        assertEquals("ThinkPad", current.deviceName)
        assertTrue(current.current)
        assertEquals(ADMIN_USERNAME, current.user?.username)

        val sessionsResp = client.get("/api/v1/auth/sessions") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.OK, sessionsResp.status)
        val sessions = sessionsResp.body<SessionListResponse>().sessions
        assertEquals(2, sessions.size)

        // Revoke phone session remotely from laptop.
        val revokePhone = client.delete("/api/v1/auth/sessions/${phone.sessionId}") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.NoContent, revokePhone.status)

        val phoneAfterRevoke = client.get("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer ${phone.token}")
        }
        assertEquals(HttpStatusCode.Unauthorized, phoneAfterRevoke.status)

        // Logout laptop session and verify it stops working immediately.
        val logoutResp = client.post("/api/v1/auth/logout") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.NoContent, logoutResp.status)

        val laptopAfterLogout = client.get("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer ${laptop.token}")
        }
        assertEquals(HttpStatusCode.Unauthorized, laptopAfterLogout.status)
    }

    @Test
    fun `initial setup claims legacy unowned trips, blocks replay, and rejects invalid setup token`() = withIllucApp { client ->
        // Simulate a legacy trip present from a pre-accounts database (owner_id IS NULL).
        val legacyTripId = UUID.randomUUID()
        database.inTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO trips (id, title, description, revision, owner_id)
                VALUES (?, 'Legacy Family Holiday', 'Migrated trip', 1, NULL)
                """.trimIndent(),
            ).use { stmt ->
                stmt.setObject(1, legacyTripId)
                stmt.executeUpdate()
            }
        }

        // Wrong setup token is rejected with 401 and leaves needsSetup = true.
        val wrongToken = client.post("/api/v1/auth/setup") {
            contentType(ContentType.Application.Json)
            setBody(
                InitialSetupRequest(
                    setupToken = "wrong-setup-token",
                    username = "admin",
                    password = "admin-password-123",
                ),
            )
        }
        assertEquals(HttpStatusCode.Unauthorized, wrongToken.status)
        assertEquals("invalid_setup_token", wrongToken.body<ApiErrorResponse>().code)
        assertTrue(client.get("/api/v1/info").body<ServerInfoResponse>().needsSetup)

        // Valid setup token creates the initial admin and claims legacy trips.
        val admin = setupAdmin(client, username = "bruno", displayName = "Bruno")
        assertEquals("bruno", admin.user.username)
        assertEquals("Bruno", admin.user.displayName)
        assertEquals(InstanceRole.ADMIN, admin.user.role)
        assertFalse(client.get("/api/v1/info").body<ServerInfoResponse>().needsSetup)

        // Legacy trip is now owned by Bruno.
        val trips = client.get("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
        }.body<TripListResponse>().trips
        assertEquals(1, trips.size)
        assertEquals(legacyTripId.toString(), trips.single().id)
        assertEquals(TripRole.OWNER, trips.single().role)
        assertEquals("bruno", trips.single().owner?.username)

        // Second setup attempt fails with 409 setup_already_completed even with valid token.
        val secondSetup = client.post("/api/v1/auth/setup") {
            contentType(ContentType.Application.Json)
            setBody(
                InitialSetupRequest(
                    setupToken = config.setupToken!!,
                    username = "attacker",
                    password = "attacker-password-123",
                ),
            )
        }
        assertEquals(HttpStatusCode.Conflict, secondSetup.status)
        assertEquals("setup_already_completed", secondSetup.body<ApiErrorResponse>().code)
    }

    @Test
    fun `per-user sessions are isolated and self-service account and password changes work`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "admin", deviceName = "Admin Desk")
        createUser(client, admin.token, username = "joao", displayName = "Joao", password = "joao-password-1")

        val joaoLaptop = login(client, deviceName = "Joao Laptop", username = "joao", password = "joao-password-1")
        val joaoPhone = login(client, deviceName = "Joao Phone", username = "joao", password = "joao-password-1")

        // Admin only sees Admin's own session; Joao only sees Joao's 2 sessions.
        val adminSessions = client.get("/api/v1/auth/sessions") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
        }.body<SessionListResponse>().sessions
        assertEquals(listOf(admin.sessionId), adminSessions.map { it.sessionId })

        val joaoSessions = client.get("/api/v1/auth/sessions") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
        }.body<SessionListResponse>().sessions
        assertEquals(setOf(joaoLaptop.sessionId, joaoPhone.sessionId), joaoSessions.map { it.sessionId }.toSet())

        // Joao cannot revoke Admin's session, and Admin cannot revoke Joao's session via /auth/sessions.
        val crossRevoke1 = client.delete("/api/v1/auth/sessions/${admin.sessionId}") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
        }
        assertEquals(HttpStatusCode.NotFound, crossRevoke1.status)

        val crossRevoke2 = client.delete("/api/v1/auth/sessions/${joaoPhone.sessionId}") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
        }
        assertEquals(HttpStatusCode.NotFound, crossRevoke2.status)

        // Self-service display name update.
        val updatedProfile = client.patch("/api/v1/account") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
            contentType(ContentType.Application.Json)
            setBody(UpdateAccountRequest(displayName = "Joao Silva"))
        }
        assertEquals(HttpStatusCode.OK, updatedProfile.status)
        assertEquals("Joao Silva", updatedProfile.body<UserProfile>().displayName)

        // Wrong current password rejected.
        val badPwChange = client.post("/api/v1/account/password") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
            contentType(ContentType.Application.Json)
            setBody(ChangePasswordRequest(currentPassword = "wrong-pw", newPassword = "new-joao-password-2"))
        }
        assertEquals(HttpStatusCode.Unauthorized, badPwChange.status)

        // Valid password change revokes other sessions (phone) while keeping current session (laptop).
        val okPwChange = client.post("/api/v1/account/password") {
            header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
            contentType(ContentType.Application.Json)
            setBody(ChangePasswordRequest(currentPassword = "joao-password-1", newPassword = "new-joao-password-2"))
        }
        assertEquals(HttpStatusCode.NoContent, okPwChange.status)

        assertEquals(
            HttpStatusCode.OK,
            client.get("/api/v1/auth/session") {
                header(HttpHeaders.Authorization, "Bearer ${joaoLaptop.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/v1/auth/session") {
                header(HttpHeaders.Authorization, "Bearer ${joaoPhone.token}")
            }.status,
        )

        // Old password no longer works; new password works.
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.post("/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(LoginRequest(username = "joao", password = "joao-password-1"))
            }.status,
        )
        val relogin = login(client, username = "joao", password = "new-joao-password-2")
        assertEquals("Joao Silva", relogin.user.displayName)
    }

    @Test
    fun `admin user lifecycle, session revocation, safety guards, and non-admin 403 enforcement`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "admin")
        val maria = createUser(client, admin.token, username = "maria", displayName = "Maria", password = "maria-password-1")
        val mariaSession = login(client, username = "maria", password = "maria-password-1")

        // Regular user is forbidden from all /admin endpoints.
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/api/v1/admin/users") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/admin/users") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession.token}")
                contentType(ContentType.Application.Json)
                setBody(AdminCreateUserRequest(username = "other", password = "password-1234"))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateInvitationRequest())
            }.status,
        )

        // Admin cannot disable self or demote the last active admin.
        assertEquals(
            HttpStatusCode.Conflict,
            client.patch("/api/v1/admin/users/${admin.user.id}") {
                header(HttpHeaders.Authorization, "Bearer ${admin.token}")
                contentType(ContentType.Application.Json)
                setBody(AdminUpdateUserRequest(status = UserStatus.DISABLED))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Conflict,
            client.patch("/api/v1/admin/users/${admin.user.id}") {
                header(HttpHeaders.Authorization, "Bearer ${admin.token}")
                contentType(ContentType.Application.Json)
                setBody(AdminUpdateUserRequest(role = InstanceRole.USER))
            }.status,
        )

        // Duplicate username returns 409 username_taken.
        val dup = client.post("/api/v1/admin/users") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
            contentType(ContentType.Application.Json)
            setBody(AdminCreateUserRequest(username = "MARIA", password = "password-1234"))
        }
        assertEquals(HttpStatusCode.Conflict, dup.status)
        assertEquals("username_taken", dup.body<ApiErrorResponse>().code)

        // Disabling Maria immediately revokes her sessions and blocks login with account_disabled.
        val disabled = client.patch("/api/v1/admin/users/${maria.id}") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
            contentType(ContentType.Application.Json)
            setBody(AdminUpdateUserRequest(status = UserStatus.DISABLED))
        }
        assertEquals(HttpStatusCode.OK, disabled.status)
        assertEquals(UserStatus.DISABLED, disabled.body<AdminUserInfo>().status)
        assertEquals(0, disabled.body<AdminUserInfo>().activeSessionCount)

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/v1/trips") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession.token}")
            }.status,
        )
        val disabledLogin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = "maria", password = "maria-password-1"))
        }
        assertEquals(HttpStatusCode.Unauthorized, disabledLogin.status)
        assertEquals("account_disabled", disabledLogin.body<ApiErrorResponse>().code)

        // Re-enable Maria, sign in, then admin resets password -> immediately revokes active sessions.
        assertEquals(
            HttpStatusCode.OK,
            client.patch("/api/v1/admin/users/${maria.id}") {
                header(HttpHeaders.Authorization, "Bearer ${admin.token}")
                contentType(ContentType.Application.Json)
                setBody(AdminUpdateUserRequest(status = UserStatus.ACTIVE))
            }.status,
        )
        val mariaSession2 = login(client, username = "maria", password = "maria-password-1")
        val resetResp = client.post("/api/v1/admin/users/${maria.id}/reset-password") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
            contentType(ContentType.Application.Json)
            setBody(AdminResetPasswordRequest(newPassword = "maria-reset-999"))
        }
        assertEquals(HttpStatusCode.NoContent, resetResp.status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/v1/auth/session") {
                header(HttpHeaders.Authorization, "Bearer ${mariaSession2.token}")
            }.status,
        )
        login(client, username = "maria", password = "maria-reset-999")

        // Admin user listing reflects both users.
        val allUsers = client.get("/api/v1/admin/users") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
        }.body<AdminUserListResponse>().users
        assertEquals(setOf("admin", "maria"), allUsers.map { it.username }.toSet())
    }

    @Test
    fun `registration invitations support standalone and trip-scoped signup, single-use, revocation, expiry, and privacy`() {
        var currentTime = Instant.parse("2026-12-23T12:00:00Z")
        val mutableClock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId?) = this
            override fun instant() = currentTime
        }

        withIllucApp(clock = mutableClock) { client ->
            val admin1 = setupAdmin(client, username = "admin1", displayName = "Admin One")
            createUser(
                client,
                admin1.token,
                username = "admin2",
                displayName = "Admin Two",
                password = "admin2-password-1",
                role = InstanceRole.ADMIN,
            )
            val admin2 = login(client, username = "admin2", password = "admin2-password-1")

            // Admin1 creates a private Madeira trip.
            val madeira = client.post("/api/v1/trips") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateTripRequest(title = "Madeira Weekend"))
            }.body<TripSnapshot>()

            // Registration invitations cannot be scoped to a trip (400 validation_error).
            assertEquals(
                HttpStatusCode.BadRequest,
                client.post("/api/v1/admin/invitations") {
                    header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateInvitationRequest(
                            tripId = madeira.trip.id,
                            tripRole = TripCollaboratorRole.EDITOR,
                        ),
                    )
                }.status,
            )

            // Admin1 creates a global account registration invitation for Joao.
            val regInviteResp = client.post("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(
                    CreateInvitationRequest(
                        expiresInDays = 7,
                        note = "Invite for Joao",
                    ),
                )
            }
            assertEquals(HttpStatusCode.Created, regInviteResp.status)
            val tripInvite = regInviteResp.body<CreatedInvitationResponse>()
            assertTrue(tripInvite.token.startsWith("illuc_inv_"))
            assertEquals("/invite/${tripInvite.token}", tripInvite.invitePath)
            assertEquals(InvitationStatus.PENDING, tripInvite.invitation.status)
            assertNull(tripInvite.invitation.trip)

            // Admin2 listing /admin/invitations sees the global registration invitation exists.
            val admin2Invites = client.get("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin2.token}")
            }.body<InvitationListResponse>().invitations
            val seenByAdmin2 = admin2Invites.single { it.id == tripInvite.invitation.id }
            assertNull(seenByAdmin2.trip)

            // Public preview returns inviter info without auth and never exposes a trip.
            val preview = client.get("/api/v1/invitations/${tripInvite.token}").body<InvitationPreview>()
            assertTrue(preview.valid)
            assertEquals("admin1", preview.invitedBy.username)
            assertNull(preview.trip)
            assertNull(preview.tripRole)

            // Unknown token returns 404.
            assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/invitations/illuc_inv_unknown").status)

            // Duplicate username on accept returns 409 and does NOT consume the invitation.
            val dupAccept = client.post("/api/v1/invitations/${tripInvite.token}/accept") {
                contentType(ContentType.Application.Json)
                setBody(AcceptInvitationRequest(username = "admin1", password = "joao-password-123"))
            }
            assertEquals(HttpStatusCode.Conflict, dupAccept.status)
            assertEquals("username_taken", dupAccept.body<ApiErrorResponse>().code)

            // Valid accept creates Joao (no trip joined yet).
            val acceptedResp = client.post("/api/v1/invitations/${tripInvite.token}/accept") {
                contentType(ContentType.Application.Json)
                setBody(
                    AcceptInvitationRequest(
                        username = "joao",
                        displayName = "Joao",
                        password = "joao-password-123",
                        deviceName = "Joao Browser",
                    ),
                )
            }
            assertEquals(HttpStatusCode.Created, acceptedResp.status)
            val accepted = acceptedResp.body<AcceptInvitationResponse>()
            assertEquals("joao", accepted.user.username)
            assertEquals(InstanceRole.USER, accepted.user.role)
            assertNull(accepted.joinedTripId)

            // Now Admin1 shares Madeira via a trip-join link; Joao (existing user) accepts it to join as Editor.
            val joinLink = client.post("/api/v1/trips/${madeira.trip.id}/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.EDITOR, expiresInDays = 7))
            }.body<CreatedTripInvitationResponse>()
            val membersBeforeJoin = client.get("/api/v1/trips/${madeira.trip.id}/members") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
            }.body<TripMembersResponse>()
            assertEquals(listOf(joinLink.invitation.id), membersBeforeJoin.tripInvitations.map { it.id })

            val joaoJoined = client.post("/api/v1/trip-invitations/${joinLink.token}/accept") {
                header(HttpHeaders.Authorization, "Bearer ${accepted.token}")
            }.body<AcceptTripInvitationResponse>()
            assertEquals(madeira.trip.id, joaoJoined.tripId)
            assertEquals(TripRole.EDITOR, joaoJoined.role)

            // Joao immediately has editor access to Madeira.
            val joaoTrip = client.get("/api/v1/trips/${madeira.trip.id}") {
                header(HttpHeaders.Authorization, "Bearer ${accepted.token}")
            }.body<TripSnapshot>()
            assertEquals(TripRole.EDITOR, joaoTrip.trip.role)
            assertEquals(2, joaoTrip.trip.memberCount)
            assertEquals(2L, joaoTrip.trip.revision)

            // Reusing the same token returns 410 invitation_used.
            val reusedPreview = client.get("/api/v1/invitations/${tripInvite.token}")
            assertEquals(HttpStatusCode.Gone, reusedPreview.status)
            assertEquals("invitation_used", reusedPreview.body<ApiErrorResponse>().code)

            val reusedAccept = client.post("/api/v1/invitations/${tripInvite.token}/accept") {
                contentType(ContentType.Application.Json)
                setBody(AcceptInvitationRequest(username = "other", password = "other-password-123"))
            }
            assertEquals(HttpStatusCode.Gone, reusedAccept.status)
            assertEquals("invitation_used", reusedAccept.body<ApiErrorResponse>().code)

            // Standalone invitation revoked before acceptance returns 410 invitation_revoked.
            val revocable = client.post("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateInvitationRequest(expiresInDays = 2, note = "Revoke test"))
            }.body<CreatedInvitationResponse>()
            assertEquals(
                HttpStatusCode.NoContent,
                client.delete("/api/v1/admin/invitations/${revocable.invitation.id}") {
                    header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                }.status,
            )
            val revokedPreview = client.get("/api/v1/invitations/${revocable.token}")
            assertEquals(HttpStatusCode.Gone, revokedPreview.status)
            assertEquals("invitation_revoked", revokedPreview.body<ApiErrorResponse>().code)

            // Expiring invitation returns 410 invitation_expired after clock advances.
            val expiring = client.post("/api/v1/admin/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${admin1.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateInvitationRequest(expiresInDays = 1))
            }.body<CreatedInvitationResponse>()
            currentTime = currentTime.plus(Duration.ofDays(2))
            val expiredPreview = client.get("/api/v1/invitations/${expiring.token}")
            assertEquals(HttpStatusCode.Gone, expiredPreview.status)
            assertEquals("invitation_expired", expiredPreview.body<ApiErrorResponse>().code)
        }
    }
}
