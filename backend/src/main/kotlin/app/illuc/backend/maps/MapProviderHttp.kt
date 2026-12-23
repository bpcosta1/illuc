package app.illuc.backend.maps

import app.illuc.backend.AppJson
import app.illuc.backend.http.ApiException
import app.illuc.backend.http.MapsException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Clock
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.Flow
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun upstreamError() = MapsException(HttpStatusCode.BadGateway, "maps_upstream_error", "The map provider did not return a usable response.")
internal fun mapsUnavailable() = MapsException(HttpStatusCode.ServiceUnavailable, "maps_unavailable", "This maps capability is unavailable.")
internal fun routeNotFound() = MapsException(HttpStatusCode.UnprocessableEntity, "route_not_found", "No route was found for these waypoints.")
internal fun rateLimited(seconds: Int) = MapsException(HttpStatusCode.TooManyRequests, "maps_rate_limited", "The map request budget is temporarily exhausted.", seconds)
private fun upstreamTimeout() = MapsException(HttpStatusCode.GatewayTimeout, "maps_timeout", "The map provider timed out.")

internal class MapProviderHttp(
    private val clock: Clock,
    private val timeoutMillis: Long = 4_000,
) : AutoCloseable {
    private val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()
    private val concurrency = Semaphore(4)
    private val requestBudget = MapTokenBucket(capacity = 4, refillMillis = 250, clock)
    private val cache = LinkedHashMap<String, CacheEntry>(16, 0.75f, true)
    private val cooldowns = mutableMapOf<String, Long>()
    private data class CacheEntry(val value: JsonObject, val expiresAt: Long)

    suspend fun get(
        endpoint: ProviderEndpoint,
        path: String,
        params: Map<String, String>,
        cacheable: Boolean,
        missing: (() -> ApiException)? = null,
        missingStatuses: Set<Int> = setOf(404, 422),
    ): JsonObject {
        val query = params.entries.joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, UTF_8)}" }
        val cacheKey = "${endpoint.baseUrl}$path?$query"
        val useCache = cacheable && endpoint.apiKey != null
        if (useCache) {
            synchronized(cache) {
                val now = clock.millis()
                cache.values.removeIf { it.expiresAt <= now }
                cache[cacheKey]?.let { return it.value }
            }
        }

        synchronized(cooldowns) {
            val remaining = (cooldowns[endpoint.baseUrl] ?: 0) - clock.millis()
            if (remaining > 0) throw rateLimited(((remaining + 999) / 1000).toInt())
        }
        if (!concurrency.tryAcquire()) throw rateLimited(1)
        try {
            requestBudget.take()
            val key = endpoint.apiKey?.let { "&apiKey=${URLEncoder.encode(it, UTF_8)}" }.orEmpty()
            val request = HttpRequest.newBuilder(URI.create("$cacheKey$key"))
                .timeout(Duration.ofMillis(timeoutMillis))
                .header("Accept", "application/json, application/geo+json")
                .header("User-Agent", "Illuc")
                .GET()
                .build()

            val response = try {
                withTimeoutOrNull(timeoutMillis) {
                    client.sendAsync(request) { info ->
                        if (info.statusCode() in 200..299) {
                            BoundedBody(if (cacheable) 512 * 1024 else 2 * 1024 * 1024)
                        } else {
                            HttpResponse.BodySubscribers.replacing(ByteArray(0))
                        }
                    }.await()
                } ?: throw upstreamTimeout()
            } catch (_: HttpTimeoutException) {
                throw upstreamTimeout()
            } catch (_: IOException) {
                throw upstreamError()
            }

            when (response.statusCode()) {
                429 -> {
                    val retry = retryAfter(response)
                    synchronized(cooldowns) {
                        val until = clock.millis() + retry * 1000L
                        cooldowns.merge(endpoint.baseUrl, until, ::maxOf)
                    }
                    throw rateLimited(retry)
                }
                408, 504 -> throw upstreamTimeout()
            }
            if (missing != null && response.statusCode() in missingStatuses) throw missing()
            if (response.statusCode() !in 200..299) throw upstreamError()
            val value = try {
                AppJson.parseToJsonElement(response.body().toString(UTF_8)) as? JsonObject ?: throw upstreamError()
            } catch (_: SerializationException) {
                throw upstreamError()
            }
            if (useCache) cacheLifetime(response)?.let { seconds ->
                synchronized(cache) {
                    cache[cacheKey] = CacheEntry(value, clock.millis() + seconds * 1000L)
                    if (cache.size > 64) cache.remove(cache.keys.first())
                }
            }
            return value
        } finally {
            concurrency.release()
        }
    }

    private fun cacheLifetime(response: HttpResponse<ByteArray>): Long? {
        val headers = response.headers()
        val directives = headers.allValues("Cache-Control").flatMap { it.lowercase().split(',') }.map { it.trim() }
        val varyingHeaders = headers.allValues("Vary").flatMap { it.lowercase().split(',') }.map { it.trim() }
        if (directives.any { it.substringBefore('=') in setOf("no-store", "no-cache", "private") } ||
            varyingHeaders.any { it !in setOf("accept", "accept-encoding") }
        ) return null
        val maxAge = listOf("max-age=", "s-maxage=").mapNotNull { directive ->
            directives.firstOrNull { it.startsWith(directive) }
                ?.substringAfter('=')?.trim('"')?.toLongOrNull()
        }.minOrNull() ?: 60
        val age = headers.firstValue("Age").orElse("0").toLongOrNull()?.coerceAtLeast(0) ?: 0
        val expiry = headers.firstValue("Expires").orElse(null)?.let { secondsUntil(it) } ?: 60
        return minOf(maxAge.coerceAtLeast(0) - age, expiry, 60).takeIf { it > 0 }
    }

    private fun retryAfter(response: HttpResponse<ByteArray>): Int {
        val raw = response.headers().firstValue("Retry-After").orElse("").trim()
        val seconds = raw.toLongOrNull() ?: secondsUntil(raw) ?: 15
        return seconds.coerceIn(1, 86_400).toInt()
    }

    private fun secondsUntil(raw: String): Long? = runCatching {
        val until = ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        Duration.between(clock.instant(), until).seconds
    }.getOrNull()

    override fun close() = client.shutdownNow()

    private class BoundedBody(private val maxBytes: Int) : HttpResponse.BodySubscriber<ByteArray> {
        private val body = HttpResponse.BodySubscribers.ofByteArray()
        private lateinit var subscription: Flow.Subscription
        private var size = 0

        override fun getBody() = body.body

        override fun onSubscribe(subscription: Flow.Subscription) {
            this.subscription = subscription
            body.onSubscribe(subscription)
        }

        override fun onNext(item: List<ByteBuffer>) {
            size += item.sumOf { it.remaining() }
            if (size > maxBytes) {
                subscription.cancel()
                body.onError(IOException("Map provider response exceeded the size limit."))
            } else {
                body.onNext(item)
            }
        }

        override fun onError(throwable: Throwable) = body.onError(throwable)
        override fun onComplete() = body.onComplete()
    }
}

private suspend fun <T> CompletableFuture<T>.await(): T = suspendCancellableCoroutine { continuation ->
    whenComplete { value, error ->
        when (error) {
            null -> continuation.resume(value)
            is CompletionException -> continuation.resumeWithException(error.cause ?: error)
            else -> continuation.resumeWithException(error)
        }
    }
    continuation.invokeOnCancellation { cancel(true) }
}

internal class MapTokenBucket(private val capacity: Int, private val refillMillis: Long, private val clock: Clock) {
    private var tokens = capacity.toDouble()
    private var lastRefill = clock.millis()

    @Synchronized
    fun take() {
        val now = clock.millis()
        val elapsed = (now - lastRefill).coerceAtLeast(0)
        tokens = (tokens + elapsed.toDouble() / refillMillis).coerceAtMost(capacity.toDouble())
        lastRefill = now
        if (tokens < 1) throw rateLimited(1)
        tokens -= 1
    }
}
