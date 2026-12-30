package app.illuc.backend.http

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable

@Serializable
data class FieldError(
    val field: String,
    val message: String,
)

@Serializable
data class ApiErrorResponse(
    val code: String,
    val message: String,
    val fields: List<FieldError>? = null,
    val expectedRevision: Long? = null,
    val currentRevision: Long? = null,
)

sealed class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String,
    val fields: List<FieldError>? = null,
    val expectedRevision: Long? = null,
    val currentRevision: Long? = null,
) : RuntimeException(message) {
    fun toResponse(): ApiErrorResponse = ApiErrorResponse(
        code = code,
        message = message,
        fields = fields,
        expectedRevision = expectedRevision,
        currentRevision = currentRevision,
    )
}

class ValidationException(
    fields: List<FieldError>,
    message: String = "Request validation failed.",
) : ApiException(
    status = HttpStatusCode.BadRequest,
    code = "validation_error",
    message = message,
    fields = fields,
)

class BadRequestException(
    code: String = "invalid_parameter",
    message: String,
) : ApiException(
    status = HttpStatusCode.BadRequest,
    code = code,
    message = message,
)

class UnauthorizedException(
    code: String = "unauthorized",
    message: String = "Authentication required.",
) : ApiException(
    status = HttpStatusCode.Unauthorized,
    code = code,
    message = message,
)

class ForbiddenException(
    code: String = "forbidden",
    message: String = "You do not have permission to perform this action.",
) : ApiException(
    status = HttpStatusCode.Forbidden,
    code = code,
    message = message,
)

class NotFoundException(
    message: String = "Resource not found.",
    code: String = "not_found",
) : ApiException(
    status = HttpStatusCode.NotFound,
    code = code,
    message = message,
)

class ConflictException(
    code: String = "conflict",
    message: String = "The request conflicts with the current state.",
) : ApiException(
    status = HttpStatusCode.Conflict,
    code = code,
    message = message,
)

class GoneException(
    code: String = "gone",
    message: String = "This resource is no longer available.",
) : ApiException(
    status = HttpStatusCode.Gone,
    code = code,
    message = message,
)

class StaleRevisionException(
    expectedRevision: Long,
    currentRevision: Long,
) : ApiException(
    status = HttpStatusCode.Conflict,
    code = "stale_revision",
    message = "Trip was modified since revision $expectedRevision (current revision is $currentRevision).",
    expectedRevision = expectedRevision,
    currentRevision = currentRevision,
)

class MapsException(
    status: HttpStatusCode,
    code: String,
    message: String,
    val retryAfter: Int? = null,
) : ApiException(status, code, message)

class WeatherException(
    status: HttpStatusCode,
    code: String,
    message: String,
    val retryAfter: Int? = null,
) : ApiException(status, code, message)
