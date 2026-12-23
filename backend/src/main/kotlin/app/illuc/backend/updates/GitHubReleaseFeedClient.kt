package app.illuc.backend.updates

import app.illuc.backend.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
data class GitHubReleaseAsset(
    val name: String = "",
    val state: String? = null,
)

@Serializable
data class GitHubRelease(
    @SerialName("tag_name")
    val tagName: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("published_at")
    val publishedAt: String? = null,
    @SerialName("html_url")
    val htmlUrl: String? = null,
    val assets: List<GitHubReleaseAsset> = emptyList(),
)

interface ReleaseFeedClient : AutoCloseable {
    suspend fun fetchReleases(repository: String): List<GitHubRelease>

    override fun close() {}
}

class GitHubReleaseFeedClient(
    apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val perPage: Int = DEFAULT_PER_PAGE,
    private val maxPages: Int = DEFAULT_MAX_PAGES,
    private val connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
    private val requestTimeout: Duration = DEFAULT_REQUEST_TIMEOUT,
    private val maxResponseBytes: Int = DEFAULT_MAX_RESPONSE_BYTES,
) : ReleaseFeedClient {
    private val normalizedBaseUrl = apiBaseUrl.trimEnd('/')
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(connectTimeout)
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    override suspend fun fetchReleases(repository: String): List<GitHubRelease> {
        val allReleases = mutableListOf<GitHubRelease>()
        var page = 1

        while (page <= maxPages) {
            val uri = URI.create("$normalizedBaseUrl/repos/$repository/releases?per_page=$perPage&page=$page")
            val request = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(requestTimeout)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .header("User-Agent", USER_AGENT)
                .build()

            val response = httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream()).awaitCancellable()
            val body = withContext(Dispatchers.IO) {
                response.body().use { input ->
                    readBoundedUtf8(input, maxResponseBytes)
                }
            }

            if (response.statusCode() !in 200..299) {
                throw IOException("GitHub releases API returned HTTP ${response.statusCode()}.")
            }

            val pageReleases = AppJson.decodeFromString<List<GitHubRelease>>(body)
            allReleases.addAll(pageReleases)

            val linkHeaders = response.headers().allValues("Link")
            if (pageReleases.isEmpty() || !hasNextPage(linkHeaders)) {
                break
            }
            page++
        }

        return allReleases
    }

    override fun close() {
        httpClient.close()
    }

    private suspend fun <T> CompletableFuture<T>.awaitCancellable(): T =
        suspendCancellableCoroutine { cont ->
            whenComplete { result, error ->
                if (error != null) {
                    val cause = if (error is CompletionException && error.cause != null) error.cause!! else error
                    if (cont.isActive) {
                        cont.resumeWithException(cause)
                    }
                } else if (cont.isActive) {
                    cont.resume(result)
                }
            }
            cont.invokeOnCancellation {
                cancel(true)
            }
        }

    companion object {
        const val DEFAULT_API_BASE_URL = "https://api.github.com"
        const val DEFAULT_PER_PAGE = 100
        const val DEFAULT_MAX_PAGES = 5
        const val DEFAULT_MAX_RESPONSE_BYTES = 5 * 1024 * 1024
        const val GITHUB_API_VERSION = "2022-11-28"
        const val USER_AGENT = "Illuc"

        val DEFAULT_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(5)
        val DEFAULT_REQUEST_TIMEOUT: Duration = Duration.ofSeconds(10)

        private val NEXT_LINK_REGEX = Regex("""<[^>]+>\s*;\s*[^,]*\brel="?next"?""", RegexOption.IGNORE_CASE)

        internal fun hasNextPage(linkHeaders: List<String>): Boolean =
            linkHeaders.any { header -> NEXT_LINK_REGEX.containsMatchIn(header) }

        internal fun readBoundedUtf8(input: InputStream, maxBytes: Int): String {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IOException("GitHub releases response exceeded $maxBytes bytes.")
                }
                out.write(buffer, 0, read)
            }
            return out.toString(StandardCharsets.UTF_8)
        }
    }
}
