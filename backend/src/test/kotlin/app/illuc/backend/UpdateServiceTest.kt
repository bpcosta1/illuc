package app.illuc.backend

import app.illuc.backend.config.AppConfig
import app.illuc.backend.updates.GitHubRelease
import app.illuc.backend.updates.GitHubReleaseAsset
import app.illuc.backend.updates.GitHubReleaseFeedClient
import app.illuc.backend.updates.ImageChannelParser
import app.illuc.backend.updates.ReleaseChannelTrack
import app.illuc.backend.updates.ReleaseFeedClient
import app.illuc.backend.updates.SemVer
import app.illuc.backend.updates.UpdateCheckStatus
import app.illuc.backend.updates.UpdateService
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class UpdateServiceTest {
    private val fixedInstant = Instant.parse("2026-12-23T12:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    private fun testConfig(
        appVersion: String = "1.2.0",
        updateRepository: String? = "example/illuc",
        updateChecksEnabled: Boolean = true,
        imageReference: String? = "ghcr.io/example/illuc:1",
    ): AppConfig = AppConfig(
        host = "127.0.0.1",
        port = 8080,
        jdbcDatabaseUrl = "jdbc:postgresql://localhost:5432/illuc",
        dbUser = "illuc",
        dbPassword = "secret",
        dbMaxPoolSize = 5,
        setupToken = "test-setup-token",
        sessionTtlDays = 30,
        webDir = Path.of("/tmp/illuc-web"),
        trustForwardedHeaders = false,
        appVersion = appVersion,
        updateRepository = updateRepository,
        updateChecksEnabled = updateChecksEnabled,
        imageReference = imageReference,
    )

    private fun release(
        tag: String,
        draft: Boolean = false,
        prerelease: Boolean = false,
        publishedAt: String? = "2026-12-20T10:00:00Z",
        htmlUrl: String? = "https://github.com/example/illuc/releases/tag/$tag",
        hasVersionAsset: Boolean = true,
        assetState: String? = "uploaded",
    ): GitHubRelease = GitHubRelease(
        tagName = tag,
        draft = draft,
        prerelease = prerelease,
        publishedAt = publishedAt,
        htmlUrl = htmlUrl,
        assets = if (hasVersionAsset) {
            listOf(
                GitHubReleaseAsset(name = "compose.yaml", state = "uploaded"),
                GitHubReleaseAsset(name = UpdateService.VERSION_ASSET_NAME, state = assetState),
            )
        } else {
            listOf(GitHubReleaseAsset(name = "compose.yaml", state = "uploaded"))
        },
    )

    @Test
    fun `ImageChannelParser extracts channel, pinning, and track for all image reference forms`() {
        val latest = ImageChannelParser.parse("ghcr.io/example/illuc:latest")
        assertEquals("latest", latest.channel)
        assertFalse(latest.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, latest.track)

        val edge = ImageChannelParser.parse("ghcr.io/example/illuc:edge")
        assertEquals("edge", edge.channel)
        assertFalse(edge.pinned)
        assertTrue(ImageChannelParser.parse("ghcr.io/example/illuc:edge@sha256:abcde").pinned)
        assertTrue(ImageChannelParser.parse("ghcr.io/example/illuc:sha-105e6e9").pinned)

        val implicitLatest = ImageChannelParser.parse("ghcr.io/example/illuc")
        assertEquals("latest", implicitLatest.channel)
        assertFalse(implicitLatest.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, implicitLatest.track)

        val portNoTag = ImageChannelParser.parse("localhost:5000/illuc")
        assertEquals("latest", portNoTag.channel)
        assertFalse(portNoTag.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, portNoTag.track)

        val portWithMinor = ImageChannelParser.parse("localhost:5000/illuc:v1.2")
        assertEquals("1.2", portWithMinor.channel)
        assertFalse(portWithMinor.pinned)
        assertEquals(ReleaseChannelTrack.Minor(1, 2), portWithMinor.track)

        val majorZero = ImageChannelParser.parse("ghcr.io/example/illuc:0")
        assertEquals("0", majorZero.channel)
        assertFalse(majorZero.pinned)
        assertEquals(ReleaseChannelTrack.Major(0), majorZero.track)

        val majorNumeric = ImageChannelParser.parse("ghcr.io/example/illuc:1")
        assertEquals("1", majorNumeric.channel)
        assertFalse(majorNumeric.pinned)
        assertEquals(ReleaseChannelTrack.Major(1), majorNumeric.track)

        val majorWithV = ImageChannelParser.parse("ghcr.io/example/illuc:v2")
        assertEquals("2", majorWithV.channel)
        assertFalse(majorWithV.pinned)
        assertEquals(ReleaseChannelTrack.Major(2), majorWithV.track)

        val majorDigestPinned = ImageChannelParser.parse("ghcr.io/example/illuc:1@sha256:abcdef012345")
        assertEquals("1", majorDigestPinned.channel)
        assertTrue(majorDigestPinned.pinned)
        assertEquals(ReleaseChannelTrack.Major(1), majorDigestPinned.track)

        val minorDigestPinned = ImageChannelParser.parse("ghcr.io/example/illuc:1.2@sha256:abcdef012345")
        assertEquals("1.2", minorDigestPinned.channel)
        assertTrue(minorDigestPinned.pinned)
        assertEquals(ReleaseChannelTrack.Minor(1, 2), minorDigestPinned.track)

        val latestDigestPinned = ImageChannelParser.parse("ghcr.io/example/illuc:latest@sha256:abcdef012345")
        assertEquals("latest", latestDigestPinned.channel)
        assertTrue(latestDigestPinned.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, latestDigestPinned.track)

        val fullVersion = ImageChannelParser.parse("ghcr.io/example/illuc:v1.2.3")
        assertEquals("1.2.3", fullVersion.channel)
        assertTrue(fullVersion.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, fullVersion.track)

        val fullVersionWithDigest = ImageChannelParser.parse("ghcr.io/example/illuc:v1.2.3@sha256:abcdef012345")
        assertEquals("1.2.3", fullVersionWithDigest.channel)
        assertTrue(fullVersionWithDigest.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, fullVersionWithDigest.track)

        val digestOnly = ImageChannelParser.parse("ghcr.io/example/illuc@sha256:abcdef012345")
        assertEquals("digest", digestOnly.channel)
        assertTrue(digestOnly.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, digestOnly.track)

        val localCustom = ImageChannelParser.parse("illuc:local")
        assertEquals("local", localCustom.channel)
        assertTrue(localCustom.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, localCustom.track)

        val prereleaseTag = ImageChannelParser.parse("ghcr.io/example/illuc:v1.2.3-rc.1")
        assertEquals("v1.2.3-rc.1", prereleaseTag.channel)
        assertTrue(prereleaseTag.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, prereleaseTag.track)

        val unset = ImageChannelParser.parse(null)
        assertEquals("unknown", unset.channel)
        assertTrue(unset.pinned)
        assertEquals(ReleaseChannelTrack.AnyStable, unset.track)
    }

    @Test
    fun `SemVer filters non-strict versions and compares numerically`() {
        assertEquals(SemVer(1, 2, 3), SemVer.parseStrictStable("v1.2.3"))
        assertEquals(SemVer(1, 10, 0), SemVer.parseStrictStable("1.10.0"))
        assertNull(SemVer.parseStrictStable("v1.2.3-rc.1"))
        assertNull(SemVer.parseStrictStable("v1.2.3+meta"))
        assertNull(SemVer.parseStrictStable("v01.2.3"))
        assertNull(SemVer.parseStrictStable("v1.2"))
        assertNull(SemVer.parseStrictStable("latest"))

        assertTrue(SemVer(1, 10, 0) > SemVer(1, 9, 9))
        assertTrue(SemVer(10, 0, 0) > SemVer(2, 9, 9))
    }

    @Test
    fun `selectHighestEligibleRelease filters drafts, prereleases, unpublished, unbuilt, and respects channels`() {
        val releases = listOf(
            release(tag = "v3.0.0", draft = true),
            release(tag = "v2.5.0", prerelease = true),
            release(tag = "v2.4.0", publishedAt = null),
            release(tag = "v2.3.0", hasVersionAsset = false),
            release(tag = "v2.2.0", assetState = "starter"),
            release(tag = "v2.1.0-rc.1"),
            release(tag = "v2.0.0"),
            release(tag = "v1.10.0"),
            release(tag = "v1.9.5"),
            release(tag = "v1.2.10"),
            release(tag = "v1.2.2"),
        )

        val latest = UpdateService.selectHighestEligibleRelease(releases, ReleaseChannelTrack.AnyStable, "example/illuc")
        assertEquals(SemVer(2, 0, 0), latest?.version)

        val major1 = UpdateService.selectHighestEligibleRelease(releases, ReleaseChannelTrack.Major(1), "example/illuc")
        assertEquals(SemVer(1, 10, 0), major1?.version)

        val minor12 = UpdateService.selectHighestEligibleRelease(releases, ReleaseChannelTrack.Minor(1, 2), "example/illuc")
        assertEquals(SemVer(1, 2, 10), minor12?.version)

        val minor13 = UpdateService.selectHighestEligibleRelease(releases, ReleaseChannelTrack.Minor(1, 3), "example/illuc")
        assertNull(minor13)
    }

    @Test
    fun `UpdateService respects major, minor, pinned versions, prerelease installs, and safe release URLs`() = runBlocking {
        val feed = object : ReleaseFeedClient {
            override suspend fun fetchReleases(repository: String): List<GitHubRelease> = listOf(
                release(tag = "v2.0.0", htmlUrl = "https://github.com/example/illuc/releases/tag/v2.0.0"),
                release(tag = "v1.3.0", htmlUrl = "javascript:alert(1)"),
                release(tag = "v1.2.4", htmlUrl = "https://github.com/example/illuc/releases/tag/v1.2.4"),
                release(tag = "v1.2.0", htmlUrl = "https://github.com/example/illuc/releases/tag/v1.2.0"),
            )
        }

        // Major channel 0 stays within 0.x (sees 0.2.0, ignores 1.0.0) and is unpinned.
        val zeroFeed = object : ReleaseFeedClient {
            override suspend fun fetchReleases(repository: String): List<GitHubRelease> = listOf(
                release(tag = "v1.0.0", htmlUrl = "https://github.com/example/illuc/releases/tag/v1.0.0"),
                release(tag = "v0.3.0", hasVersionAsset = false),
                release(tag = "v0.2.0", htmlUrl = "https://github.com/example/illuc/releases/tag/v0.2.0"),
                release(tag = "v0.1.0", htmlUrl = "https://github.com/example/illuc/releases/tag/v0.1.0"),
            )
        }
        val majorZeroService = UpdateService(
            config = testConfig(appVersion = "0.1.0", imageReference = "ghcr.io/example/illuc:0"),
            releaseFeedClient = zeroFeed,
            clock = fixedClock,
        )
        val majorZeroStatus = majorZeroService.checkNow()
        assertEquals("0.1.0", majorZeroStatus.installedVersion)
        assertEquals("0.2.0", majorZeroStatus.latestVersion)
        assertEquals(UpdateCheckStatus.AVAILABLE, majorZeroStatus.status)
        assertEquals("0", majorZeroStatus.channel)
        assertFalse(majorZeroStatus.pinned)
        assertEquals("https://github.com/example/illuc/releases/tag/v0.2.0", majorZeroStatus.releaseUrl)

        // Major channel 1 sees 1.3.0 (not 2.0.0) and replaces unsafe htmlUrl with canonical GitHub URL.
        val majorService = UpdateService(
            config = testConfig(appVersion = "v1.2.0", imageReference = "ghcr.io/example/illuc:1"),
            releaseFeedClient = feed,
            clock = fixedClock,
        )
        val majorStatus = majorService.checkNow()
        assertEquals("1.2.0", majorStatus.installedVersion)
        assertEquals("1.3.0", majorStatus.latestVersion)
        assertEquals(UpdateCheckStatus.AVAILABLE, majorStatus.status)
        assertEquals("1", majorStatus.channel)
        assertFalse(majorStatus.pinned)
        assertEquals("https://github.com/example/illuc/releases/tag/v1.3.0", majorStatus.releaseUrl)
        assertEquals(fixedInstant.toString(), majorStatus.checkedAt)

        // Minor channel 1.2 sees 1.2.4 (not 1.3.0 or 2.0.0).
        val minorService = UpdateService(
            config = testConfig(appVersion = "1.2.4", imageReference = "ghcr.io/example/illuc:1.2"),
            releaseFeedClient = feed,
            clock = fixedClock,
        )
        val minorStatus = minorService.checkNow()
        assertEquals("1.2.4", minorStatus.installedVersion)
        assertEquals("1.2.4", minorStatus.latestVersion)
        assertEquals(UpdateCheckStatus.CURRENT, minorStatus.status)
        assertEquals("1.2", minorStatus.channel)
        assertFalse(minorStatus.pinned)

        // Pinned full version shows newer stable 2.0.0 with pinned=true.
        val pinnedService = UpdateService(
            config = testConfig(appVersion = "1.2.0", imageReference = "ghcr.io/example/illuc:v1.2.0@sha256:abc123"),
            releaseFeedClient = feed,
            clock = fixedClock,
        )
        val pinnedStatus = pinnedService.checkNow()
        assertEquals("1.2.0", pinnedStatus.installedVersion)
        assertEquals("2.0.0", pinnedStatus.latestVersion)
        assertEquals(UpdateCheckStatus.AVAILABLE, pinnedStatus.status)
        assertEquals("1.2.0", pinnedStatus.channel)
        assertTrue(pinnedStatus.pinned)
        assertEquals("https://github.com/example/illuc/releases/tag/v2.0.0", pinnedStatus.releaseUrl)

        // Installed prerelease 2.0.0-rc.1 sees stable 2.0.0 as available.
        val prereleaseService = UpdateService(
            config = testConfig(appVersion = "2.0.0-rc.1", imageReference = "ghcr.io/example/illuc:latest"),
            releaseFeedClient = feed,
            clock = fixedClock,
        )
        assertEquals(UpdateCheckStatus.AVAILABLE, prereleaseService.checkNow().status)

        // Installed newer dev 2.1.0-dev sees 2.0.0 as current.
        val aheadDevService = UpdateService(
            config = testConfig(appVersion = "2.1.0-dev", imageReference = "ghcr.io/example/illuc:latest"),
            releaseFeedClient = feed,
            clock = fixedClock,
        )
        assertEquals(UpdateCheckStatus.CURRENT, aheadDevService.checkNow().status)
    }

    @Test
    fun `disabled update checks never invoke client and omit nullable fields in JSON`() = runBlocking {
        val calls = AtomicInteger(0)
        val countingClient = object : ReleaseFeedClient {
            override suspend fun fetchReleases(repository: String): List<GitHubRelease> {
                calls.incrementAndGet()
                return emptyList()
            }
        }

        val unsetRepoService = UpdateService(
            config = testConfig(updateRepository = null, imageReference = "illuc:local"),
            releaseFeedClient = countingClient,
            clock = fixedClock,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            unsetRepoService.start(scope)
            val status = unsetRepoService.checkNow()
            assertEquals(UpdateCheckStatus.DISABLED, status.status)
            assertEquals("local", status.channel)
            assertTrue(status.pinned)
            assertNull(status.latestVersion)
            assertNull(status.releaseUrl)
            assertNull(status.checkedAt)
            assertEquals(0, calls.get())

            val jsonObj = AppJson.parseToJsonElement(AppJson.encodeToString(status)).jsonObject
            assertEquals(setOf("installedVersion", "status", "channel", "pinned"), jsonObj.keys)
        } finally {
            unsetRepoService.close()
            scope.cancel()
        }
    }

    @Test
    fun `background job runs on startup, handles timeouts and failures safely, recovers, and cancels on stop`() = runBlocking {
        val attempts = AtomicInteger(0)
        val thirdCheckDone = CompletableDeferred<Unit>()
        val flakyClient = object : ReleaseFeedClient {
            override suspend fun fetchReleases(repository: String): List<GitHubRelease> = when (attempts.incrementAndGet()) {
                1 -> {
                    delay(500) // triggers timeout
                    emptyList()
                }

                2 -> throw IOException("simulated outage")

                else -> {
                    thirdCheckDone.complete(Unit)
                    listOf(release(tag = "v1.4.0"))
                }
            }
        }

        val service = UpdateService(
            config = testConfig(appVersion = "1.2.0", imageReference = "ghcr.io/example/illuc:1"),
            releaseFeedClient = flakyClient,
            clock = fixedClock,
            checkInterval = Duration.ofMillis(25),
            checkTimeout = Duration.ofMillis(60),
        )
        assertEquals(UpdateCheckStatus.CHECKING, service.currentStatus().status)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            service.start(scope)
            thirdCheckDone.await()
            // Wait briefly for atomic reference update after fetch returns.
            var recovered = service.currentStatus()
            val deadline = System.currentTimeMillis() + 1000
            while (recovered.status != UpdateCheckStatus.AVAILABLE && System.currentTimeMillis() < deadline) {
                delay(10)
                recovered = service.currentStatus()
            }
            assertEquals(UpdateCheckStatus.AVAILABLE, recovered.status)
            assertEquals("1.4.0", recovered.latestVersion)
            assertEquals(fixedInstant.toString(), recovered.checkedAt)

            service.stop()
            val countAfterStop = attempts.get()
            delay(100)
            assertTrue(attempts.get() <= countAfterStop + 1, "Background job should stop making calls after stop()")
        } finally {
            service.close()
            scope.cancel()
        }
    }

    @Test
    fun `GitHubReleaseFeedClient fetches paginated fixtures over local HTTP without telemetry headers`() = runBlocking {
        val recordedHeaders = CopyOnWriteArrayList<Map<String, List<String>>>()
        val recordedPaths = CopyOnWriteArrayList<String>()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val port = server.address.port
            server.createContext("/repos/example/illuc/releases") { exchange ->
                recordedPaths.add(exchange.requestURI.toString())
                recordedHeaders.add(exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.toList() })

                val query = exchange.requestURI.rawQuery.orEmpty()
                val body: String
                if (query.contains("page=2")) {
                    body = """
                        [
                          {
                            "tag_name": "v1.2.9",
                            "draft": false,
                            "prerelease": false,
                            "published_at": "2026-11-01T12:00:00Z",
                            "html_url": "https://github.com/example/illuc/releases/tag/v1.2.9",
                            "assets": [
                              {"name": "illuc-version.json", "state": "uploaded"}
                            ]
                          }
                        ]
                    """.trimIndent()
                } else {
                    exchange.responseHeaders.add(
                        "Link",
                        """<http://127.0.0.1:$port/repos/example/illuc/releases?per_page=1&page=2>; rel="next"""",
                    )
                    body = """
                        [
                          {
                            "tag_name": "v2.0.0",
                            "draft": false,
                            "prerelease": false,
                            "published_at": "2026-12-01T12:00:00Z",
                            "html_url": "https://github.com/example/illuc/releases/tag/v2.0.0",
                            "assets": [
                              {"name": "illuc-version.json", "state": "uploaded"}
                            ]
                          }
                        ]
                    """.trimIndent()
                }

                val bytes = body.toByteArray(StandardCharsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()

            GitHubReleaseFeedClient(
                apiBaseUrl = "http://127.0.0.1:$port",
                perPage = 1,
                maxPages = 5,
            ).use { client ->
                val service = UpdateService(
                    config = testConfig(appVersion = "1.2.0", imageReference = "ghcr.io/example/illuc:1.2"),
                    releaseFeedClient = client,
                    clock = fixedClock,
                )
                val status = service.checkNow()
                assertEquals(UpdateCheckStatus.AVAILABLE, status.status)
                assertEquals("1.2.9", status.latestVersion)
                assertEquals("https://github.com/example/illuc/releases/tag/v1.2.9", status.releaseUrl)
            }

            assertEquals(
                listOf(
                    "/repos/example/illuc/releases?per_page=1&page=1",
                    "/repos/example/illuc/releases?per_page=1&page=2",
                ),
                recordedPaths,
            )
            assertEquals(2, recordedHeaders.size)
            for (headers in recordedHeaders) {
                assertEquals(listOf("application/vnd.github+json"), headers["accept"])
                assertEquals(listOf(GitHubReleaseFeedClient.GITHUB_API_VERSION), headers["x-github-api-version"])
                assertEquals(listOf("Illuc"), headers["user-agent"])
                assertNull(headers["authorization"])
                assertNull(headers["cookie"])
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `GitHubReleaseFeedClient safely surfaces HTTP errors and malformed JSON as unavailable`() = runBlocking {
        val mode = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val port = server.address.port
            server.createContext("/repos/example/illuc/releases") { exchange ->
                when (mode.get()) {
                    0 -> {
                        val bytes = """{"message":"API rate limit exceeded"}""".toByteArray(StandardCharsets.UTF_8)
                        exchange.sendResponseHeaders(403, bytes.size.toLong())
                        exchange.responseBody.use { it.write(bytes) }
                    }

                    1 -> {
                        val bytes = "{not-valid-json".toByteArray(StandardCharsets.UTF_8)
                        exchange.sendResponseHeaders(200, bytes.size.toLong())
                        exchange.responseBody.use { it.write(bytes) }
                    }

                    else -> {
                        val bytes = "x".repeat(2048).toByteArray(StandardCharsets.UTF_8)
                        exchange.sendResponseHeaders(200, bytes.size.toLong())
                        exchange.responseBody.use { it.write(bytes) }
                    }
                }
            }
            server.start()

            GitHubReleaseFeedClient(
                apiBaseUrl = "http://127.0.0.1:$port",
                maxResponseBytes = 1024,
            ).use { client ->
                val service = UpdateService(
                    config = testConfig(appVersion = "1.2.0", imageReference = "ghcr.io/example/illuc:latest"),
                    releaseFeedClient = client,
                    clock = fixedClock,
                )

                mode.set(0) // HTTP 403
                val rateLimited = service.checkNow()
                assertEquals(UpdateCheckStatus.UNAVAILABLE, rateLimited.status)
                assertNull(rateLimited.latestVersion)
                assertNotNull(rateLimited.checkedAt)

                mode.set(1) // Malformed JSON
                val badJson = service.checkNow()
                assertEquals(UpdateCheckStatus.UNAVAILABLE, badJson.status)

                mode.set(2) // Oversized response
                val oversized = service.checkNow()
                assertEquals(UpdateCheckStatus.UNAVAILABLE, oversized.status)
            }
        } finally {
            server.stop(0)
        }
    }
}
