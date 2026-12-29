package app.illuc.android.data.api

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

internal class ApiHttpTransport(
    private val httpClient: OkHttpClient,
    val json: Json,
    private val ioDispatcher: CoroutineDispatcher,
    private val allowDebugLocalHttp: Boolean,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun jsonBody(payload: String) = payload.toRequestBody(jsonMediaType)

    fun authorizedRequest(
        serverUrl: String,
        token: String,
        path: String,
    ): Request.Builder = Request.Builder()
        .url("${serverUrl.trimEnd('/')}$path")
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")

    suspend fun <T> execute(
        request: Request,
        cancellable: Boolean = false,
        parser: (code: Int, body: String, etag: String?) -> ApiResult<T>,
    ): ApiResult<T> = withContext(ioDispatcher) {
        insecureRequestFailure(request)?.let { return@withContext it }
        try {
            val response = if (cancellable) awaitResponse(request) else httpClient.newCall(request).execute().use(::readResponse)
            with(response) {
                try {
                    val result = parser(code, body, etag)
                    val error = (result as? ApiResult.Failure)?.error as? ApiError.ServerError
                    val retry = retryAfter?.toLongOrNull()?.takeIf { it > 0 }
                    if (code == 429 && error != null && retry != null) {
                        ApiResult.Failure(error.copy(
                            retryAfterSeconds = retry,
                            userMessage = "${error.userMessage} Try again in $retry seconds.",
                        ))
                    } else result
                } catch (_: Exception) {
                    ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = response.code,
                            code = "unexpected_response",
                            userMessage = "Unexpected response from server (HTTP ${response.code}). Verify the server URL points to an Illuc instance.",
                        ),
                    )
                }
            }
        } catch (e: UnknownHostException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Could not reach server. Check the URL and your network connection.",
                    e,
                ),
            )
        } catch (e: ConnectException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Connection refused by server. Verify the server is running and reachable.",
                    e,
                ),
            )
        } catch (e: SocketTimeoutException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Server timed out. Check your connection and try again.",
                    e,
                ),
            )
        } catch (e: SSLException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Secure HTTPS connection failed. Verify the server's TLS certificate and try again.",
                    e,
                ),
            )
        } catch (e: IOException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Network error while contacting server. Saved itineraries remain available offline.",
                    e,
                ),
            )
        }
    }

    fun insecureRequestFailure(request: Request): ApiResult.Failure? {
        val scheme = request.url.scheme.lowercase()
        if (scheme != "https" && !(scheme == "http" && ServerUrlNormalizer.isCleartextPermitted(request.url.host, allowDebugLocalHttp))) {
            val message = if (allowDebugLocalHttp) {
                "Refused insecure HTTP request to ${request.url.host}. Use https:// (debug builds allow http:// only for localhost, 127.0.0.1, [::1], or 10.0.2.2)."
            } else {
                "Server URL must use https:// so credentials are not sent in plaintext."
            }
            return ApiResult.Failure(ApiError.ConnectionFailed(message))
        }
        return null
    }

    private suspend fun awaitResponse(request: Request): HttpReply = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val reply = try {
                        readResponse(it)
                    } catch (e: IOException) {
                        continuation.resumeWithException(e)
                        return
                    }
                    continuation.resume(reply)
                }
            }
        })
    }

    private fun readResponse(response: Response) = HttpReply(
        response.code, response.body.string(), response.header("ETag"), response.header("Retry-After"),
    )

    private data class HttpReply(val code: Int, val body: String, val etag: String?, val retryAfter: String?)

    fun parseError(code: Int, body: String): ApiResult.Failure {
        val parsed = try {
            if (body.isNotBlank()) json.decodeFromString<ApiErrorResponseDto>(body) else null
        } catch (_: Exception) {
            null
        }

        val error: ApiError = when (code) {
            401 -> ApiError.Unauthorized(
                code = parsed?.code ?: "unauthorized",
                userMessage = parsed?.message ?: "Authentication failed.",
            )
            403 -> ApiError.Forbidden(
                code = parsed?.code ?: "forbidden",
                userMessage = parsed?.message ?: "You do not have permission to perform this action.",
            )
            400 -> ApiError.Validation(
                userMessage = parsed?.message ?: "Please check the highlighted fields.",
                fieldErrors = parsed?.fields.orEmpty().associate { it.field to it.message },
            )
            404 -> ApiError.NotFound(
                userMessage = parsed?.message ?: "The requested item was not found on the server.",
            )
            409 -> if (
                parsed?.code == "stale_revision" ||
                parsed?.expectedRevision != null ||
                parsed?.currentRevision != null
            ) {
                ApiError.StaleRevision(
                    userMessage = parsed.message,
                    expectedRevision = parsed.expectedRevision,
                    currentRevision = parsed.currentRevision,
                )
            } else {
                ApiError.ServerError(
                    statusCode = code,
                    code = parsed?.code ?: "conflict",
                    userMessage = parsed?.message ?: "That action conflicts with the current server state.",
                )
            }
            else -> ApiError.ServerError(
                statusCode = code,
                code = parsed?.code ?: "http_$code",
                userMessage = parsed?.message ?: "Server returned HTTP $code.",
            )
        }
        return ApiResult.Failure(error)
    }
}

internal fun tripCollectionPath(tripId: String, collection: String, itemId: String? = null): String {
    // IDs come from snapshots. Encode them as path segments even if a server sends a malformed ID.
    val path = "https://placeholder.invalid/api/v1/trips".toHttpUrl().newBuilder()
        .addPathSegment(tripId)
        .addPathSegment(collection)
    itemId?.let(path::addPathSegment)
    return path.build().encodedPath
}
