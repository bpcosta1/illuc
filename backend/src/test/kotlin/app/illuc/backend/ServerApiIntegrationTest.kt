package app.illuc.backend

import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.http.HealthResponse
import app.illuc.backend.http.ServerInfoResponse
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServerApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `health and discovery info endpoints work without authentication`() = withIllucApp { client ->
        val healthResp = client.get("/health")
        assertEquals(HttpStatusCode.OK, healthResp.status)
        val health = healthResp.body<HealthResponse>()
        assertEquals("ok", health.status)
        assertEquals("ok", health.database)
        assertEquals(AppConfig.APP_VERSION, health.version)

        val infoResp = client.get("/api/v1/info")
        assertEquals(HttpStatusCode.OK, infoResp.status)
        val info = infoResp.body<ServerInfoResponse>()
        assertEquals("Illuc", info.name)
        assertEquals(listOf("v1"), info.apiVersions)
        assertEquals("accounts", info.authMode)
        assertFalse(info.singleHousehold)
        assertTrue(info.needsSetup)
        assertEquals("invite_only", info.registrationMode)

        setupAdmin(client)
        val afterSetup = client.get("/api/v1/info").body<ServerInfoResponse>()
        assertFalse(afterSetup.needsSetup)
    }

    @Test
    fun `SPA serves index for deep links, serves static assets, blocks traversal, and returns JSON 404 for unknown API paths`() = withIllucApp { client ->
        // Root serves index.html.
        val root = client.get("/")
        assertEquals(HttpStatusCode.OK, root.status)
        assertTrue(root.bodyAsText().contains("Illuc SPA"))
        assertEquals("no-cache", root.headers[HttpHeaders.CacheControl])

        // Deep link serves index.html.
        val deepLink = client.get("/trips/12345/itinerary")
        assertEquals(HttpStatusCode.OK, deepLink.status)
        assertTrue(deepLink.bodyAsText().contains("Illuc SPA"))

        // Existing static asset served directly with immutable cache header.
        val asset = client.get("/assets/app-abc123.js")
        assertEquals(HttpStatusCode.OK, asset.status)
        assertTrue(asset.bodyAsText().contains("console.log('illuc')"))
        assertTrue(asset.headers[HttpHeaders.CacheControl]?.contains("immutable") == true)

        // Missing asset under /assets/ returns 404 (not index.html).
        val missingAsset = client.get("/assets/missing-bundle.js")
        assertEquals(HttpStatusCode.NotFound, missingAsset.status)
        assertFalse(missingAsset.bodyAsText().contains("Illuc SPA"))

        // Traversal attempt never serves files outside WEB_DIR.
        val traversal = client.get("/../illuc-outside-secret.txt")
        assertFalse(traversal.bodyAsText().contains("top-secret"))

        // Unknown API routes return JSON 404 across methods, never index.html.
        for (path in listOf("/api", "/api/v1/does-not-exist", "/api/v2/trips")) {
            val getResp = client.get(path)
            assertEquals(HttpStatusCode.NotFound, getResp.status, "Expected 404 for GET $path")
            assertEquals("not_found", getResp.body<ApiErrorResponse>().code)
            assertFalse(getResp.bodyAsText().contains("Illuc SPA"))
        }

        val postUnknown = client.post("/api/v1/does-not-exist") {
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        assertEquals(HttpStatusCode.NotFound, postUnknown.status)
        assertEquals("not_found", postUnknown.body<ApiErrorResponse>().code)

        // Wrong HTTP method on an existing API path returns JSON 405.
        val wrongMethod = client.put("/api/v1/info")
        assertEquals(HttpStatusCode.MethodNotAllowed, wrongMethod.status)
        assertEquals("method_not_allowed", wrongMethod.body<ApiErrorResponse>().code)
    }

    @Test
    fun `malformed JSON, invalid UUIDs, missing WEB_DIR, and degraded health behave predictably`() = withIllucApp { client ->
        val token = login(client).token

        val badJson = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("{invalid-json")
        }
        assertEquals(HttpStatusCode.BadRequest, badJson.status)
        assertEquals("invalid_json", badJson.body<ApiErrorResponse>().code)

        val badUuid = client.get("/api/v1/trips/not-a-uuid") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.BadRequest, badUuid.status)
        assertEquals("invalid_parameter", badUuid.body<ApiErrorResponse>().code)

        // Verify degraded /health returns 503 and missing WEB_DIR returns clean 404.
        val closedDb = Database.connect(config)
        closedDb.close()
        testApplication {
            application {
                illucModule(
                    config = config.copy(webDir = webDir.resolve("does-not-exist")),
                    database = closedDb,
                )
            }
            val degradedClient = createClient {
                install(ContentNegotiation) {
                    json(AppJson)
                }
            }
            val degradedHealth = degradedClient.get("/health")
            assertEquals(HttpStatusCode.ServiceUnavailable, degradedHealth.status)
            val healthBody = degradedHealth.body<HealthResponse>()
            assertEquals("degraded", healthBody.status)
            assertEquals("error", healthBody.database)

            val missingSpa = degradedClient.get("/")
            assertEquals(HttpStatusCode.NotFound, missingSpa.status)
            assertEquals("web_assets_unavailable", missingSpa.body<ApiErrorResponse>().code)
        }
    }
}
