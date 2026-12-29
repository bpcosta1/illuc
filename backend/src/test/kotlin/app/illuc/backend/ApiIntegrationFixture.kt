package app.illuc.backend

import app.illuc.backend.auth.AdminCreateUserRequest
import app.illuc.backend.auth.AdminUserInfo
import app.illuc.backend.auth.InitialSetupRequest
import app.illuc.backend.auth.InstanceRole
import app.illuc.backend.auth.LoginRequest
import app.illuc.backend.auth.LoginResponse
import app.illuc.backend.auth.PasswordHasher
import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import app.illuc.backend.http.ServerInfoResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.testcontainers.postgresql.PostgreSQLContainer
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock

abstract class ApiIntegrationFixture {
    companion object {
        val postgres = PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("illuc_test")
            .withUsername("illuc")
            .withPassword("illuc_test_pw")

        lateinit var database: Database
        lateinit var webDir: Path
        lateinit var config: AppConfig

        @JvmStatic
        @BeforeAll
        fun setUpAll() {
            postgres.start()
            webDir = Files.createDirectory(Files.createTempDirectory("illuc-web-test").resolve("web"))
            Files.writeString(
                webDir.resolve("index.html"),
                "<!doctype html><html><body><div id=\"root\">Illuc SPA</div></body></html>",
            )
            Files.createDirectories(webDir.resolve("assets"))
            Files.writeString(
                webDir.resolve("assets/app-abc123.js"),
                "console.log('illuc');",
            )
            // Sibling file outside webDir to verify path traversal protection.
            Files.writeString(webDir.parent.resolve("illuc-outside-secret.txt"), "top-secret")

            config = AppConfig(
                host = "127.0.0.1",
                port = 8080,
                jdbcDatabaseUrl = postgres.jdbcUrl,
                dbUser = postgres.username,
                dbPassword = postgres.password,
                dbMaxPoolSize = 5,
                setupToken = "setup-token-correct-horse-battery",
                sessionTtlDays = 30,
                webDir = webDir,
                trustForwardedHeaders = false,
            )
            database = Database.connect(config)
            database.migrate()
        }

        val testPasswordHasher = PasswordHasher(iterations = 10_000)
        const val ADMIN_USERNAME = "admin"
        const val ADMIN_PASSWORD = "correct-horse-battery-staple"

        @JvmStatic
        @AfterAll
        fun tearDownAll() {
            if (::database.isInitialized) {
                database.close()
            }
            if (::webDir.isInitialized) {
                webDir.parent.toFile().deleteRecursively()
            }
            postgres.stop()
        }
    }

    @BeforeEach
    fun cleanDatabase() {
        database.inTransaction { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    "TRUNCATE TABLE invitations, trip_members, trip_booking_stops, trip_bookings, place_collection_items, place_collections, trip_days, saved_routes, saved_places, itinerary_stops, trips, sessions, users CASCADE",
                )
            }
        }
    }

    protected fun withIllucApp(
        appConfig: AppConfig = config,
        clock: Clock = Clock.systemUTC(),
        block: suspend ApplicationTestBuilder.(HttpClient) -> Unit,
    ) = testApplication {
        application {
            illucModule(
                config = appConfig,
                database = database,
                clock = clock,
                passwordHasher = testPasswordHasher,
            )
        }
        val client = createClient {
            install(ContentNegotiation) {
                json(AppJson)
            }
        }
        block(client)
    }

    protected suspend fun setupAdmin(
        client: HttpClient,
        username: String = ADMIN_USERNAME,
        displayName: String = "Instance Admin",
        password: String = ADMIN_PASSWORD,
        deviceName: String = "Test Laptop",
    ): LoginResponse {
        val response = client.post("/api/v1/auth/setup") {
            contentType(ContentType.Application.Json)
            setBody(
                InitialSetupRequest(
                    setupToken = config.setupToken!!,
                    username = username,
                    displayName = displayName,
                    password = password,
                    deviceName = deviceName,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    protected suspend fun login(
        client: HttpClient,
        deviceName: String = "Test Laptop",
        username: String = ADMIN_USERNAME,
        password: String = ADMIN_PASSWORD,
    ): LoginResponse {
        val info = client.get("/api/v1/info").body<ServerInfoResponse>()
        if (info.needsSetup && username == ADMIN_USERNAME) {
            return setupAdmin(client, username = username, password = password, deviceName = deviceName)
        }
        val response = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = username, password = password, deviceName = deviceName))
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return response.body()
    }

    protected suspend fun createUser(
        client: HttpClient,
        adminToken: String,
        username: String,
        password: String = "user-pass-1234",
        displayName: String? = null,
        role: InstanceRole = InstanceRole.USER,
    ): AdminUserInfo {
        val resp = client.post("/api/v1/admin/users") {
            header(HttpHeaders.Authorization, "Bearer $adminToken")
            contentType(ContentType.Application.Json)
            setBody(
                AdminCreateUserRequest(
                    username = username,
                    displayName = displayName,
                    password = password,
                    role = role,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, resp.status)
        return resp.body()
    }
}
