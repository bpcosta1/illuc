package app.illuc.android.data.api

import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.TripSnapshot

sealed class ApiError(open val userMessage: String) {
    data class ConnectionFailed(
        override val userMessage: String,
        val cause: Throwable? = null,
    ) : ApiError(userMessage)

    data class Unauthorized(
        val code: String,
        override val userMessage: String,
    ) : ApiError(userMessage)

    data class Forbidden(
        val code: String,
        override val userMessage: String,
    ) : ApiError(userMessage)

    data class Validation(
        override val userMessage: String,
        val fieldErrors: Map<String, String>,
    ) : ApiError(userMessage)

    data class StaleRevision(
        override val userMessage: String,
        val expectedRevision: Long?,
        val currentRevision: Long?,
    ) : ApiError(userMessage)

    data class NotFound(
        override val userMessage: String,
    ) : ApiError(userMessage)

    data class ServerError(
        val statusCode: Int,
        val code: String,
        override val userMessage: String,
        val retryAfterSeconds: Long? = null,
    ) : ApiError(userMessage)
}

sealed class ApiResult<out T> {
    data class Success<T>(val data: T, val etag: String? = null) : ApiResult<T>()
    data class Failure(val error: ApiError) : ApiResult<Nothing>()
}

sealed class TripFetchResult {
    data class Updated(val snapshot: TripSnapshot, val etag: String?) : TripFetchResult()
    data class NotModified(val etag: String?) : TripFetchResult()
}

data class StopMutationResult(
    val stop: ItineraryStop,
    val snapshot: TripSnapshot,
)

data class DownloadedTicketFile(
    val bytes: ByteArray,
    val mediaType: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DownloadedTicketFile) return false
        return mediaType == other.mediaType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * bytes.contentHashCode() + mediaType.hashCode()
}
