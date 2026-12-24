package app.illuc.backend.auth

import app.illuc.backend.http.BadRequestException
import app.illuc.backend.http.ForbiddenException
import app.illuc.backend.http.UnauthorizedException
import app.illuc.backend.http.Validation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.AttributeKey
import java.util.UUID

val SessionAttributeKey = AttributeKey<AuthenticatedSession>("illuc.session")

fun ApplicationCall.currentSession(): AuthenticatedSession =
    attributes.getOrNull(SessionAttributeKey) ?: throw UnauthorizedException()

fun ApplicationCall.requireAdmin(): AuthenticatedSession {
    val session = currentSession()
    if (session.userRole != InstanceRole.ADMIN) {
        throw ForbiddenException(message = "Administrator privileges are required.")
    }
    return session
}

class BearerAuthPluginConfig {
    lateinit var authService: AuthService
}

val BearerSessionAuth = createRouteScopedPlugin(
    name = "BearerSessionAuth",
    createConfiguration = ::BearerAuthPluginConfig,
) {
    val authService = pluginConfig.authService

    onCall { call ->
        val header = call.request.headers[HttpHeaders.Authorization]
        if (header.isNullOrBlank()) {
            throw UnauthorizedException(message = "Missing Authorization header.")
        }
        val parts = header.trim().split(' ', limit = 2)
        if (parts.size != 2 || !parts[0].equals("Bearer", ignoreCase = true) || parts[1].isBlank()) {
            throw UnauthorizedException(message = "Authorization header must use Bearer token format.")
        }
        val session = authService.authenticateBearerToken(parts[1])
        call.attributes.put(SessionAttributeKey, session)
    }
}

fun Route.authenticated(authService: AuthService, build: Route.() -> Unit): Route {
    val secured = createChild(object : io.ktor.server.routing.RouteSelector() {
        override suspend fun evaluate(
            context: io.ktor.server.routing.RoutingResolveContext,
            segmentIndex: Int,
        ) = io.ktor.server.routing.RouteSelectorEvaluation.Transparent
    })
    secured.install(BearerSessionAuth) {
        this.authService = authService
    }
    secured.build()
    return secured
}

fun Route.authRoutes(authService: AuthService) {
    route("/auth") {
        post("/setup") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            val request = call.receive<InitialSetupRequest>()
            val response = authService.completeInitialSetup(request)
            call.respond(HttpStatusCode.Created, response)
        }

        post("/login") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            val request = call.receive<LoginRequest>()
            val response = authService.login(request)
            call.respond(HttpStatusCode.OK, response)
        }

        authenticated(authService) {
            get("/session") {
                val session = call.currentSession()
                call.response.header(HttpHeaders.CacheControl, "private, no-store")
                call.respond(
                    HttpStatusCode.OK,
                    SessionInfo(
                        sessionId = session.id.toString(),
                        deviceName = session.deviceName,
                        createdAt = session.createdAt.toString(),
                        lastUsedAt = session.lastUsedAt.toString(),
                        expiresAt = session.expiresAt.toString(),
                        current = true,
                        user = session.toUserProfile(),
                    ),
                )
            }

            get("/sessions") {
                val session = call.currentSession()
                call.response.header(HttpHeaders.CacheControl, "private, no-store")
                call.respond(HttpStatusCode.OK, authService.listActiveSessions(session.userId, session.id))
            }

            post("/logout") {
                val session = call.currentSession()
                authService.revokeSession(session.userId, session.id)
                call.respond(HttpStatusCode.NoContent)
            }

            delete("/sessions/{sessionId}") {
                val session = call.currentSession()
                val sessionId = Validation.parseUuidPathParam(call, "sessionId")
                authService.revokeSessionOrThrow(session.userId, sessionId)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }

    route("/invitations/{token}") {
        get {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            val token = call.parameters["token"].orEmpty()
            call.respond(HttpStatusCode.OK, authService.previewInvitation(token))
        }

        post("/accept") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            val token = call.parameters["token"].orEmpty()
            val request = call.receive<AcceptInvitationRequest>()
            val response = authService.acceptInvitation(token, request)
            call.respond(HttpStatusCode.Created, response)
        }
    }
}

fun Route.accountAndAdminRoutes(authService: AuthService) {
    route("/account") {
        patch {
            val session = call.currentSession()
            val request = call.receive<UpdateAccountRequest>()
            call.respond(HttpStatusCode.OK, authService.updateOwnAccount(session.userId, request))
        }

        post("/password") {
            val session = call.currentSession()
            val request = call.receive<ChangePasswordRequest>()
            authService.changeOwnPassword(session.userId, session.id, request)
            call.respond(HttpStatusCode.NoContent)
        }
    }

    get("/users") {
        call.response.header(HttpHeaders.CacheControl, "private, no-store")
        val query = call.request.queryParameters["q"]
        call.respond(HttpStatusCode.OK, authService.searchActiveUsers(query))
    }

    route("/admin") {
        route("/users") {
            get {
                call.requireAdmin()
                call.response.header(HttpHeaders.CacheControl, "private, no-store")
                call.respond(HttpStatusCode.OK, authService.listUsersAdmin())
            }

            post {
                call.requireAdmin()
                val request = call.receive<AdminCreateUserRequest>()
                val created = authService.createUserAdmin(request)
                call.respond(HttpStatusCode.Created, created)
            }

            route("/{userId}") {
                patch {
                    val admin = call.requireAdmin()
                    val userId = Validation.parseUuidPathParam(call, "userId")
                    val request = call.receive<AdminUpdateUserRequest>()
                    call.respond(HttpStatusCode.OK, authService.updateUserAdmin(admin.userId, userId, request))
                }

                post("/reset-password") {
                    call.requireAdmin()
                    val userId = Validation.parseUuidPathParam(call, "userId")
                    val request = call.receive<AdminResetPasswordRequest>()
                    authService.resetUserPasswordAdmin(userId, request)
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }

        route("/invitations") {
            get {
                val admin = call.requireAdmin()
                call.response.header(HttpHeaders.CacheControl, "private, no-store")
                val tripId = call.request.queryParameters["tripId"]?.trim()?.ifEmpty { null }?.let { raw ->
                    try {
                        UUID.fromString(raw)
                    } catch (_: IllegalArgumentException) {
                        throw BadRequestException(
                            code = "invalid_parameter",
                            message = "Query parameter 'tripId' must be a valid UUID.",
                        )
                    }
                }
                call.respond(HttpStatusCode.OK, authService.listInvitationsAdmin(admin.userId, tripId))
            }

            post {
                val admin = call.requireAdmin()
                call.response.header(HttpHeaders.CacheControl, "no-store")
                val request = call.receive<CreateInvitationRequest>()
                val created = authService.createInvitation(admin.userId, request)
                call.respond(HttpStatusCode.Created, created)
            }

            delete("/{invitationId}") {
                call.requireAdmin()
                val invitationId = Validation.parseUuidPathParam(call, "invitationId")
                authService.revokeInvitationAdmin(invitationId)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
