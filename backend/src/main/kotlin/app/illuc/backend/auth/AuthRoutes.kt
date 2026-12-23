package app.illuc.backend.auth

import app.illuc.backend.http.UnauthorizedException
import app.illuc.backend.http.Validation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.AttributeKey

val SessionAttributeKey = AttributeKey<AuthenticatedSession>("illuc.session")

fun ApplicationCall.currentSession(): AuthenticatedSession =
    attributes.getOrNull(SessionAttributeKey) ?: throw UnauthorizedException()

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
        post("/login") {
            val request = call.receive<LoginRequest>()
            val response = authService.login(request)
            call.respond(HttpStatusCode.OK, response)
        }

        authenticated(authService) {
            get("/session") {
                val session = call.currentSession()
                call.respond(
                    HttpStatusCode.OK,
                    SessionInfo(
                        sessionId = session.id.toString(),
                        deviceName = session.deviceName,
                        createdAt = session.createdAt.toString(),
                        lastUsedAt = session.lastUsedAt.toString(),
                        expiresAt = session.expiresAt.toString(),
                        current = true,
                    ),
                )
            }

            get("/sessions") {
                val session = call.currentSession()
                call.respond(HttpStatusCode.OK, authService.listActiveSessions(session.id))
            }

            post("/logout") {
                val session = call.currentSession()
                authService.revokeSession(session.id)
                call.respond(HttpStatusCode.NoContent)
            }

            delete("/sessions/{sessionId}") {
                val sessionId = Validation.parseUuidPathParam(call, "sessionId")
                authService.revokeSessionOrThrow(sessionId)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
