package app.illuc.backend.weather

import app.illuc.backend.AppJson
import app.illuc.backend.maps.MapProviderHttp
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

internal class WeatherProviderHttp(
    private val clock: Clock,
    internal val forecastTimeoutMillis: Long = DEFAULT_FORECAST_TIMEOUT_MILLIS,
    internal val archiveTimeoutMillis: Long = DEFAULT_ARCHIVE_TIMEOUT_MILLIS,
    bucketCapacity: Int = DEFAULT_BUCKET_CAPACITY,
    bucketRefillMillis: Long = DEFAULT_BUCKET_REFILL_MILLIS,
) : AutoCloseable {
    private val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()
    private val concurrency = Semaphore(MAX_CONCURRENT_REQUESTS)
    private val requestBudget = WeatherTokenBucket(bucketCapacity, bucketRefillMillis, clock)
    private val cooldowns = mutableMapOf<String, Long>()

    suspend fun get(
        baseUrl: String,
        path: String,
        params: Map<String, String>,
        timeoutMillis: Long = forecastTimeoutMillis,
    ): JsonObject {
        val normalizedBase = baseUrl.trimEnd('/')
        synchronized(cooldowns) {
            val remaining = (cooldowns[normalizedBase] ?: 0L) - clock.millis()
            if (remaining > 0L) {
                throw weatherRateLimited(((remaining + 999L) / 1000L).toInt())
            }
        }
        if (!concurrency.tryAcquire()) {
            throw weatherRateLimited(1)
        }
        try {
            requestBudget.take()
            val query = encodeParams(params)
            val requestUri = URI.create(if (query.isEmpty()) "$normalizedBase$path" else "$normalizedBase$path?$query")
            val request = HttpRequest.newBuilder(requestUri)
                .GET()
                .timeout(Duration.ofMillis(timeoutMillis))
                .header("Accept", "application/json")
                .header("User-Agent", MapProviderHttp.USER_AGENT)
                .build()

            val response = try {
                withTimeoutOrNull(timeoutMillis) {
                    client.sendAsync(request) { info ->
                        if (info.statusCode() in 200..299) {
                            BoundedBody(MAX_RESPONSE_BYTES)
                        } else {
                            HttpResponse.BodySubscribers.replacing(ByteArray(0))
                        }
                    }.await()
                } ?: throw weatherUpstreamTimeout()
            } catch (_: HttpTimeoutException) {
                throw weatherUpstreamTimeout()
            } catch (_: IOException) {
                throw weatherUpstreamError()
            }

            when (response.statusCode()) {
                429 -> {
                    val retry = retryAfter(response)
                    synchronized(cooldowns) {
                        val until = clock.millis() + retry * 1000L
                        cooldowns.merge(normalizedBase, until, ::maxOf)
                    }
                    throw weatherRateLimited(retry)
                }

                408, 504 -> throw weatherUpstreamTimeout()
            }

            if (response.statusCode() !in 200..299) {
                throw weatherUpstreamError()
            }

            return try {
                AppJson.parseToJsonElement(response.body().toString(UTF_8)) as? JsonObject
                    ?: throw weatherUpstreamError()
            } catch (_: SerializationException) {
                throw weatherUpstreamError()
            }
        } finally {
            concurrency.release()
        }
    }

    private fun encodeParams(params: Map<String, String>): String = params.entries.joinToString("&") { (key, value) ->
        "${URLEncoder.encode(key, UTF_8)}=${URLEncoder.encode(value, UTF_8)}"
    }

    private fun retryAfter(response: HttpResponse<ByteArray>): Int {
        val raw = response.headers().firstValue("Retry-After").orElse("").trim()
        val seconds = raw.toLongOrNull() ?: secondsUntil(raw) ?: 15L
        return seconds.coerceIn(1L, 86_400L).toInt()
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
                body.onError(IOException("Weather provider response exceeded the size limit."))
            } else {
                body.onNext(item)
            }
        }

        override fun onError(throwable: Throwable) = body.onError(throwable)

        override fun onComplete() = body.onComplete()
    }

    companion object {
        const val DEFAULT_FORECAST_TIMEOUT_MILLIS = 5_000L
        const val DEFAULT_ARCHIVE_TIMEOUT_MILLIS = 7_000L
        private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
        private const val MAX_CONCURRENT_REQUESTS = 16
        private const val DEFAULT_BUCKET_CAPACITY = 24
        private const val DEFAULT_BUCKET_REFILL_MILLIS = 250L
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

internal class WeatherTokenBucket(
    private val capacity: Int,
    private val refillMillis: Long,
    private val clock: Clock,
) {
    private var tokens = capacity.toDouble()
    private var lastRefill = clock.millis()

    @Synchronized
    fun take() {
        val now = clock.millis()
        val elapsed = (now - lastRefill).coerceAtLeast(0L)
        tokens = (tokens + elapsed.toDouble() / refillMillis).coerceAtMost(capacity.toDouble())
        lastRefill = now
        if (tokens < 1.0) {
            throw weatherRateLimited(((refillMillis + 999L) / 1000L).toInt().coerceAtLeast(1))
        }
        tokens -= 1.0
    }
}
