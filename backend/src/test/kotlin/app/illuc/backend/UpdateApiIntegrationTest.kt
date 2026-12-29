package app.illuc.backend

import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.updates.GitHubRelease
import app.illuc.backend.updates.GitHubReleaseAsset
import app.illuc.backend.updates.ReleaseFeedClient
import app.illuc.backend.updates.UpdateCheckStatus
import app.illuc.backend.updates.UpdateService
import app.illuc.backend.updates.UpdateStatus
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

class UpdateApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `updates endpoint requires authentication, defaults to disabled in tests, and serves cached release status`() = testApplication {
        // 1. Default test config has ILLUC_UPDATE_REPOSITORY unset -> disabled, no network calls.
        application {
            illucModule(config = config, database = database, passwordHasher = testPasswordHasher)
        }
        val client = createClient {
            install(ContentNegotiation) {
                json(AppJson)
            }
        }

        val unauth = client.get("/api/v1/updates")
        assertEquals(HttpStatusCode.Unauthorized, unauth.status)
        assertEquals("unauthorized", unauth.body<ApiErrorResponse>().code)

        val token = login(client, "Update Check Device").token
        val disabledResp = client.get("/api/v1/updates") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, disabledResp.status)
        assertEquals("no-store", disabledResp.headers[HttpHeaders.CacheControl])
        val disabledJson = AppJson.parseToJsonElement(disabledResp.bodyAsText()).jsonObject
        assertEquals(setOf("installedVersion", "status", "channel", "pinned"), disabledJson.keys)
        val disabledStatus = disabledResp.body<UpdateStatus>()
        assertEquals(UpdateCheckStatus.DISABLED, disabledStatus.status)
        assertEquals("unknown", disabledStatus.channel)
        assertTrue(disabledStatus.pinned)
        assertNull(disabledStatus.latestVersion)
        assertNull(disabledStatus.releaseUrl)
        assertNull(disabledStatus.checkedAt)
    }

    @Test
    fun `updates endpoint transitions from checking to cached available without per-request fetches`() = testApplication {
        val gate = CompletableDeferred<Unit>()
        val fetchCount = AtomicInteger(0)
        val fixedClock = Clock.fixed(Instant.parse("2026-12-23T12:00:00Z"), ZoneOffset.UTC)
        val fixtureClient = object : ReleaseFeedClient {
            override suspend fun fetchReleases(repository: String): List<GitHubRelease> {
                fetchCount.incrementAndGet()
                gate.await()
                return listOf(
                    GitHubRelease(
                        tagName = "v2.0.0",
                        publishedAt = "2026-12-22T09:00:00Z",
                        htmlUrl = "https://github.com/example/illuc/releases/tag/v2.0.0",
                        assets = listOf(GitHubReleaseAsset(name = UpdateService.VERSION_ASSET_NAME, state = "uploaded")),
                    ),
                    GitHubRelease(
                        tagName = "v1.3.2",
                        publishedAt = "2026-12-21T09:00:00Z",
                        htmlUrl = "https://github.com/example/illuc/releases/tag/v1.3.2",
                        assets = listOf(GitHubReleaseAsset(name = UpdateService.VERSION_ASSET_NAME, state = "uploaded")),
                    ),
                    GitHubRelease(
                        tagName = "v1.4.0",
                        publishedAt = "2026-12-23T09:00:00Z",
                        htmlUrl = "https://github.com/example/illuc/releases/tag/v1.4.0",
                        assets = emptyList(), // Not yet built (missing illuc-version.json)
                    ),
                )
            }
        }

        application {
            illucModule(
                config = config.copy(
                    appVersion = "1.2.0",
                    updateRepository = "example/illuc",
                    updateChecksEnabled = true,
                    imageReference = "ghcr.io/example/illuc:1",
                ),
                database = database,
                clock = fixedClock,
                releaseFeedClient = fixtureClient,
                updateCheckInterval = Duration.ofHours(24),
                passwordHasher = testPasswordHasher,
            )
        }
        val client = createClient {
            install(ContentNegotiation) {
                json(AppJson)
            }
        }
        val token = login(client, "Updater").token

        // While initial check is suspended, endpoint immediately returns checking without blocking.
        val checkingResp = client.get("/api/v1/updates") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, checkingResp.status)
        val checking = checkingResp.body<UpdateStatus>()
        assertEquals(UpdateCheckStatus.CHECKING, checking.status)
        assertEquals("1.2.0", checking.installedVersion)
        assertEquals("1", checking.channel)
        assertFalse(checking.pinned)
        assertNull(checking.latestVersion)
        assertNull(checking.checkedAt)

        // Release the fixture response and poll cached endpoint until startup check finishes.
        gate.complete(Unit)
        var resolved = checking
        val deadline = System.currentTimeMillis() + 2000
        while (resolved.status == UpdateCheckStatus.CHECKING && System.currentTimeMillis() < deadline) {
            delay(15)
            resolved = client.get("/api/v1/updates") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }.body()
        }

        assertEquals(UpdateCheckStatus.AVAILABLE, resolved.status)
        assertEquals("1.2.0", resolved.installedVersion)
        assertEquals("1.3.2", resolved.latestVersion)
        assertEquals("1", resolved.channel)
        assertFalse(resolved.pinned)
        assertEquals("https://github.com/example/illuc/releases/tag/v1.3.2", resolved.releaseUrl)
        assertEquals("2026-12-23T12:00:00Z", resolved.checkedAt)

        // Multiple user requests must serve cached state with zero extra feed fetches.
        repeat(3) {
            val cached = client.get("/api/v1/updates") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }.body<UpdateStatus>()
            assertEquals(resolved, cached)
        }
        assertEquals(1, fetchCount.get())
    }
}
