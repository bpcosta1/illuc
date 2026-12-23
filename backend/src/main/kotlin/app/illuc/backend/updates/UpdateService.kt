package app.illuc.backend.updates

import app.illuc.backend.config.AppConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

class UpdateService(
    private val config: AppConfig,
    private val releaseFeedClient: ReleaseFeedClient? = null,
    private val ownsClient: Boolean = false,
    private val clock: Clock = Clock.systemUTC(),
    private val checkInterval: Duration = DEFAULT_CHECK_INTERVAL,
    private val checkTimeout: Duration = DEFAULT_CHECK_TIMEOUT,
) : AutoCloseable {
    private val logger = LoggerFactory.getLogger(UpdateService::class.java)
    private val installedVersionNormalized = InstalledVersion.normalize(config.appVersion)
    private val installedVersionParsed = InstalledVersion.parse(config.appVersion)
    private val channelSpec = ImageChannelParser.parse(config.imageReference)
    private val enabled = config.isUpdateCheckingEnabled && releaseFeedClient != null

    private val statusRef = AtomicReference(
        UpdateStatus(
            installedVersion = installedVersionNormalized,
            latestVersion = null,
            status = if (enabled) UpdateCheckStatus.CHECKING else UpdateCheckStatus.DISABLED,
            channel = channelSpec.channel,
            pinned = channelSpec.pinned,
            releaseUrl = null,
            checkedAt = null,
        ),
    )

    private val backgroundJob = AtomicReference<Job?>(null)

    fun currentStatus(): UpdateStatus = statusRef.get()

    fun start(scope: CoroutineScope) {
        if (!enabled) return
        val intervalMs = checkInterval.toMillis().coerceAtLeast(1L)
        synchronized(this) {
            if (backgroundJob.get()?.isActive == true) return
            val job = scope.launch(CoroutineName("illuc-update-checker")) {
                while (isActive) {
                    checkNow()
                    delay(intervalMs)
                }
            }
            backgroundJob.set(job)
        }
    }

    suspend fun checkNow(): UpdateStatus {
        val repository = config.updateRepository
        val client = releaseFeedClient
        if (!enabled || repository.isNullOrBlank() || client == null) {
            return statusRef.get()
        }

        val nextStatus = try {
            val releases = withTimeout(checkTimeout.toMillis().coerceAtLeast(1L)) {
                client.fetchReleases(repository)
            }
            evaluateReleases(
                releases = releases,
                repository = repository,
                checkedAt = clock.instant().toString(),
            )
        } catch (e: TimeoutCancellationException) {
            logger.warn("Release update check timed out for {}: {}", repository, e.message)
            unavailableStatus(clock.instant().toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Release update check failed for {}: {}", repository, e.message)
            unavailableStatus(clock.instant().toString())
        }

        statusRef.set(nextStatus)
        return nextStatus
    }

    fun stop() {
        backgroundJob.getAndSet(null)?.cancel()
    }

    override fun close() {
        stop()
        if (ownsClient) {
            runCatching { releaseFeedClient?.close() }
        }
    }

    internal fun evaluateReleases(
        releases: List<GitHubRelease>,
        repository: String,
        checkedAt: String,
    ): UpdateStatus {
        val highest = selectHighestEligibleRelease(
            releases = releases,
            track = channelSpec.track,
            repository = repository,
        )

        if (highest == null) {
            return UpdateStatus(
                installedVersion = installedVersionNormalized,
                latestVersion = null,
                status = UpdateCheckStatus.CURRENT,
                channel = channelSpec.channel,
                pinned = channelSpec.pinned,
                releaseUrl = null,
                checkedAt = checkedAt,
            )
        }

        val status = if (installedVersionParsed == null) {
            UpdateCheckStatus.UNAVAILABLE
        } else if (installedVersionParsed.isNewerStable(highest.version)) {
            UpdateCheckStatus.AVAILABLE
        } else {
            UpdateCheckStatus.CURRENT
        }

        return UpdateStatus(
            installedVersion = installedVersionNormalized,
            latestVersion = highest.version.toString(),
            status = status,
            channel = channelSpec.channel,
            pinned = channelSpec.pinned,
            releaseUrl = highest.releaseUrl,
            checkedAt = checkedAt,
        )
    }

    private fun unavailableStatus(checkedAt: String): UpdateStatus =
        UpdateStatus(
            installedVersion = installedVersionNormalized,
            latestVersion = null,
            status = UpdateCheckStatus.UNAVAILABLE,
            channel = channelSpec.channel,
            pinned = channelSpec.pinned,
            releaseUrl = null,
            checkedAt = checkedAt,
        )

    internal data class EligibleRelease(
        val version: SemVer,
        val publishedAt: String,
        val releaseUrl: String,
    )

    companion object {
        const val VERSION_ASSET_NAME = "illuc-version.json"
        val DEFAULT_CHECK_INTERVAL: Duration = Duration.ofHours(24)
        val DEFAULT_CHECK_TIMEOUT: Duration = Duration.ofSeconds(15)

        internal fun selectHighestEligibleRelease(
            releases: List<GitHubRelease>,
            track: ReleaseChannelTrack,
            repository: String,
        ): EligibleRelease? {
            return releases
                .asSequence()
                .filter { !it.draft && !it.prerelease }
                .filter { !it.publishedAt.isNullOrBlank() }
                .filter { hasPublishedVersionAsset(it) }
                .mapNotNull { release ->
                    val semVer = SemVer.parseStrictStable(release.tagName) ?: return@mapNotNull null
                    if (!track.matches(semVer)) return@mapNotNull null
                    EligibleRelease(
                        version = semVer,
                        publishedAt = release.publishedAt!!.trim(),
                        releaseUrl = resolveReleaseUrl(release.htmlUrl, repository, release.tagName),
                    )
                }
                .maxWithOrNull(compareBy<EligibleRelease> { it.version }.thenBy { it.publishedAt })
        }

        private fun hasPublishedVersionAsset(release: GitHubRelease): Boolean =
            release.assets.any { asset ->
                asset.name == VERSION_ASSET_NAME &&
                    (asset.state == null || asset.state.equals("uploaded", ignoreCase = true))
            }

        private fun resolveReleaseUrl(htmlUrl: String?, repository: String, tagName: String): String {
            val candidate = htmlUrl?.trim().orEmpty()
            if (candidate.isNotEmpty()) {
                val parsed = runCatching { URI.create(candidate) }.getOrNull()
                if (parsed != null &&
                    parsed.scheme.equals("https", ignoreCase = true) &&
                    !parsed.host.isNullOrBlank()
                ) {
                    return candidate
                }
            }
            val encodedTag = URLEncoder.encode(tagName.trim(), StandardCharsets.UTF_8)
            return "https://github.com/$repository/releases/tag/$encodedTag"
        }
    }
}
