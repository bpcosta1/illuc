package app.illuc.backend.http

import app.illuc.backend.auth.AuthService
import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val status: String,
    val database: String,
    val version: String,
)

@Serializable
data class ServerInfoResponse(
    val name: String,
    val version: String,
    val apiVersions: List<String>,
    val authMode: String,
    val singleHousehold: Boolean,
    val needsSetup: Boolean,
    val registrationMode: String,
    val capabilities: List<String> = listOf("stays", "transports", "booking_categories", "day_origins"),
)

fun Route.healthRoutes(database: Database, appVersion: String = AppConfig.APP_VERSION) {
    get("/health") {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        if (database.isReady()) {
            call.respond(
                HttpStatusCode.OK,
                HealthResponse(
                    status = "ok",
                    database = "ok",
                    version = appVersion,
                ),
            )
        } else {
            call.respond(
                HttpStatusCode.ServiceUnavailable,
                HealthResponse(
                    status = "degraded",
                    database = "error",
                    version = appVersion,
                ),
            )
        }
    }
}

fun Route.infoRoute(
    authService: AuthService,
    appVersion: String = AppConfig.APP_VERSION,
) {
    get("/info") {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respond(
            HttpStatusCode.OK,
            ServerInfoResponse(
                name = "Illuc",
                version = appVersion,
                apiVersions = AppConfig.SUPPORTED_API_VERSIONS,
                authMode = "accounts",
                singleHousehold = false,
                needsSetup = authService.needsSetup(),
                registrationMode = "invite_only",
            ),
        )
    }
}
