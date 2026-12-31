package app.illuc.backend

import app.illuc.backend.auth.AuthService
import app.illuc.backend.auth.PasswordHasher
import app.illuc.backend.auth.accountAndAdminRoutes
import app.illuc.backend.auth.authRoutes
import app.illuc.backend.auth.authenticated
import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import app.illuc.backend.explore.ExploreService
import app.illuc.backend.explore.exploreRoutes
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.http.ApiException
import app.illuc.backend.http.MapsException
import app.illuc.backend.http.WeatherException
import app.illuc.backend.http.healthRoutes
import app.illuc.backend.http.infoRoute
import app.illuc.backend.http.spaRoutes
import app.illuc.backend.maps.MapService
import app.illuc.backend.maps.SavedMapsService
import app.illuc.backend.maps.mapRoutes
import app.illuc.backend.planner.PlannerService
import app.illuc.backend.planner.plannerRoutes
import app.illuc.backend.tickets.TicketService
import app.illuc.backend.tickets.ticketRoutes
import app.illuc.backend.trips.TripEventService
import app.illuc.backend.trips.TripService
import app.illuc.backend.trips.tripRoutes
import app.illuc.backend.updates.GitHubReleaseFeedClient
import app.illuc.backend.updates.ReleaseFeedClient
import app.illuc.backend.updates.UpdateService
import app.illuc.backend.updates.updateRoutes
import app.illuc.backend.weather.WeatherService
import app.illuc.backend.weather.weatherRoutes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStarted
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.plugins.autohead.AutoHeadResponse
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import java.time.Clock
import java.time.Duration

val AppJson = Json {
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}

fun main() {
    val logger = LoggerFactory.getLogger("app.illuc.backend.Application")
    val config = AppConfig.fromEnv()
    val database = Database.connect(config)
    database.migrate()

    logger.info(
        "Starting Illuc backend v{} on {}:{} (webDir={})",
        config.appVersion,
        config.host,
        config.port,
        config.webDir,
    )

    embeddedServer(
        factory = Netty,
        port = config.port,
        host = config.host,
    ) {
        illucModule(config = config, database = database, closeDatabaseOnStop = true)
    }.start(wait = true)
}

fun Application.illucModule(
    config: AppConfig,
    database: Database,
    clock: Clock = Clock.systemUTC(),
    closeDatabaseOnStop: Boolean = false,
    releaseFeedClient: ReleaseFeedClient? = null,
    updateCheckInterval: Duration = UpdateService.DEFAULT_CHECK_INTERVAL,
    updateCheckTimeout: Duration = UpdateService.DEFAULT_CHECK_TIMEOUT,
    passwordHasher: PasswordHasher = PasswordHasher(),
) {
    val logger = LoggerFactory.getLogger("app.illuc.backend.Application")
    if (config.legacyInstancePasswordPresent) {
        logger.warn("ILLUC_PASSWORD is ignored; Illuc now uses individual user accounts. Remove ILLUC_PASSWORD from your environment.")
    }
    val authService = AuthService(
        database = database,
        setupToken = config.setupToken,
        sessionTtlDays = config.sessionTtlDays,
        clock = clock,
        passwordHasher = passwordHasher,
    )
    if (runCatching { authService.needsSetup() }.getOrDefault(false) && config.setupToken.isNullOrBlank()) {
        logger.warn("No accounts exist yet and ILLUC_SETUP_TOKEN is not set. Set ILLUC_SETUP_TOKEN or start via Docker Compose to run initial setup.")
    }
    val tripService = TripService(
        database = database,
        authService = authService,
        clock = clock,
    )
    val tripEventService = TripEventService(
        database = database,
        clock = clock,
    )
    val mapService = MapService(config.maps, tripService, clock, weatherEnabled = config.weather.isEnabled)
    val savedMapsService = SavedMapsService(database, clock, mapService)
    val weatherService = WeatherService(config.weather, tripService, clock)
    val exploreService = ExploreService(database, tripService, mapService, clock)
    val ownedReleaseClient = if (releaseFeedClient == null && config.isUpdateCheckingEnabled) {
        GitHubReleaseFeedClient()
    } else {
        null
    }
    val updateService = UpdateService(
        config = config,
        releaseFeedClient = releaseFeedClient ?: ownedReleaseClient,
        ownsClient = ownedReleaseClient != null,
        clock = clock,
        checkInterval = updateCheckInterval,
        checkTimeout = updateCheckTimeout,
    )

    if (config.isUpdateCheckingEnabled) {
        monitor.subscribe(ApplicationStarted) {
            updateService.start(this)
        }
    }
    monitor.subscribe(ApplicationStopping) {
        updateService.stop()
    }
    monitor.subscribe(ApplicationStopped) {
        updateService.close()
        mapService.close()
        weatherService.close()
        if (closeDatabaseOnStop) {
            runCatching { database.close() }
        }
    }

    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header("Referrer-Policy", "same-origin")
    }
    install(AutoHeadResponse)
    if (config.trustForwardedHeaders) {
        install(XForwardedHeaders)
    }
    install(CallLogging) {
        level = Level.INFO
        filter { call -> call.request.path() != "/health" }
        format { call -> "${call.response.status()} ${call.request.httpMethod.value} ${call.request.path()}" }
    }
    install(ContentNegotiation) {
        json(AppJson)
    }
    install(StatusPages) {
        exception<ApiException> { call, cause ->
            when (cause) {
                is MapsException -> cause.retryAfter
                is WeatherException -> cause.retryAfter
                else -> null
            }?.let { call.response.header(HttpHeaders.RetryAfter, it.toString()) }
            call.respond(cause.status, cause.toResponse())
        }
        exception<BadRequestException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse(
                    code = "invalid_json",
                    message = "Malformed or invalid JSON request body.",
                ),
            )
        }
        exception<ContentTransformationException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse(
                    code = "invalid_json",
                    message = "Malformed or invalid JSON request body.",
                ),
            )
        }
        exception<SerializationException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse(
                    code = "invalid_json",
                    message = "Malformed or invalid JSON request body.",
                ),
            )
        }
        exception<UnsupportedMediaTypeException> { call, _ ->
            call.respond(
                HttpStatusCode.UnsupportedMediaType,
                ApiErrorResponse(
                    code = "unsupported_media_type",
                    message = "Content-Type must be application/json.",
                ),
            )
        }
        exception<Throwable> { call, cause ->
            if (cause is CancellationException) throw cause
            logger.error("Unhandled exception on {}", call.request.path(), cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiErrorResponse(
                    code = "internal_error",
                    message = "Internal server error.",
                ),
            )
        }
        status(HttpStatusCode.NotFound) { call, status ->
            if (call.request.path() == "/api" || call.request.path().startsWith("/api/")) {
                call.respond(
                    status,
                    ApiErrorResponse(
                        code = "not_found",
                        message = "API endpoint not found.",
                    ),
                )
            }
        }
        status(HttpStatusCode.MethodNotAllowed) { call, status ->
            if (call.request.path() == "/api" || call.request.path().startsWith("/api/")) {
                call.respond(
                    status,
                    ApiErrorResponse(
                        code = "method_not_allowed",
                        message = "HTTP method is not allowed for this API endpoint.",
                    ),
                )
            }
        }
    }

    routing {
        healthRoutes(database, appVersion = config.appVersion)

        route("/api") {
            route("/v1") {
                infoRoute(authService = authService, appVersion = config.appVersion)
                authRoutes(authService)
                authenticated(authService) {
                    accountAndAdminRoutes(authService)
                    updateRoutes(updateService)
                    tripRoutes(tripService, tripEventService)
                    ticketRoutes(TicketService(database, clock))
                    mapRoutes(mapService, savedMapsService, tripService)
                    exploreRoutes(exploreService)
                    plannerRoutes(PlannerService(database, mapService, clock))
                    weatherRoutes(weatherService)
                }
            }
        }

        spaRoutes(config.webDir)
    }
}
