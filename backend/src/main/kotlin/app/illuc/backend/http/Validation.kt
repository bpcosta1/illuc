package app.illuc.backend.http

import io.ktor.server.application.ApplicationCall
import java.net.URI
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.UUID

object Validation {
    private val TIME_24H_REGEX = Regex("^\\d{2}:\\d{2}$")
    private val AVAILABLE_ZONES: Set<String> = ZoneId.getAvailableZoneIds()

    fun parseUuidPathParam(call: ApplicationCall, name: String): UUID {
        val raw = call.parameters[name]?.trim().orEmpty()
        return try {
            UUID.fromString(raw)
        } catch (_: IllegalArgumentException) {
            throw BadRequestException(
                code = "invalid_parameter",
                message = "Path parameter '$name' must be a valid UUID.",
            )
        }
    }

    fun parseLocalDatePathParam(call: ApplicationCall, name: String): LocalDate {
        val raw = call.parameters[name]?.trim().orEmpty()
        return try {
            LocalDate.parse(raw)
        } catch (_: DateTimeParseException) {
            throw BadRequestException(
                code = "invalid_parameter",
                message = "Path parameter '$name' must be an ISO calendar date (YYYY-MM-DD).",
            )
        }
    }

    fun parseOptionalUuid(
        raw: String?,
        field: String,
        errors: MutableList<FieldError>,
    ): UUID? {
        if (raw == null) return null
        return try {
            UUID.fromString(raw.trim())
        } catch (_: IllegalArgumentException) {
            errors.add(FieldError(field, "Must be a valid UUID."))
            null
        }
    }

    fun parseUuidList(
        rawIds: List<String>,
        field: String,
        maxSize: Int,
        errors: MutableList<FieldError>,
    ): List<UUID> {
        if (rawIds.size > maxSize) {
            errors.add(FieldError(field, "At most $maxSize items are allowed."))
            return emptyList()
        }
        val parsed = LinkedHashSet<UUID>()
        rawIds.forEachIndexed { index, raw ->
            try {
                parsed.add(UUID.fromString(raw.trim()))
            } catch (_: IllegalArgumentException) {
                errors.add(FieldError("$field[$index]", "Must be a valid UUID."))
            }
        }
        return parsed.toList()
    }

    fun parseExpectedRevisionFromDelete(call: ApplicationCall): Long {
        val queryParam = call.request.queryParameters["expectedRevision"]?.trim()
        if (!queryParam.isNullOrEmpty()) {
            val parsed = queryParam.toLongOrNull()
            if (parsed == null || parsed < 1L) {
                throw BadRequestException(
                    code = "invalid_parameter",
                    message = "Query parameter 'expectedRevision' must be an integer >= 1.",
                )
            }
            return parsed
        }

        val ifMatch = call.request.headers["If-Match"]?.trim()
        if (!ifMatch.isNullOrEmpty()) {
            val parsed = parseRevisionTag(ifMatch)
            if (parsed != null && parsed >= 1L) {
                return parsed
            }
            throw BadRequestException(
                code = "invalid_parameter",
                message = "Header 'If-Match' must be a valid revision tag such as \"rev-3\" or 3.",
            )
        }

        throw BadRequestException(
            code = "invalid_parameter",
            message = "Delete requires 'expectedRevision' query parameter or 'If-Match' header.",
        )
    }

    fun parseRevisionTag(raw: String): Long? {
        val trimmed = raw.trim().removePrefix("W/").trim().removeSurrounding("\"")
        val numeric = trimmed.removePrefix("rev-")
        return numeric.toLongOrNull()
    }

    fun formatRevisionEtag(revision: Long): String = "\"rev-$revision\""

    fun normalizeOptionalText(
        raw: String?,
        field: String,
        maxLength: Int,
        errors: MutableList<FieldError>,
    ): String? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.length > maxLength) {
            errors.add(FieldError(field, "Must be at most $maxLength characters."))
        }
        return trimmed
    }

    fun validateRequiredText(
        raw: String?,
        field: String,
        maxLength: Int,
        errors: MutableList<FieldError>,
    ): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            errors.add(FieldError(field, "Must not be blank."))
        } else if (trimmed.length > maxLength) {
            errors.add(FieldError(field, "Must be at most $maxLength characters."))
        }
        return trimmed
    }

    fun parseLocalDate(
        raw: String,
        field: String,
        errors: MutableList<FieldError>,
    ): LocalDate? =
        try {
            LocalDate.parse(raw.trim())
        } catch (_: DateTimeParseException) {
            errors.add(FieldError(field, "Must be an ISO calendar date (YYYY-MM-DD)."))
            null
        }

    fun parseLocalTime(
        raw: String,
        field: String,
        errors: MutableList<FieldError>,
    ): LocalTime? {
        val trimmed = raw.trim()
        if (!TIME_24H_REGEX.matches(trimmed)) {
            errors.add(FieldError(field, "Must be a 24-hour local time in HH:MM format."))
            return null
        }
        return try {
            LocalTime.parse(trimmed)
        } catch (_: DateTimeParseException) {
            errors.add(FieldError(field, "Must be a valid 24-hour local time in HH:MM format."))
            null
        }
    }

    fun validateTimeZone(
        raw: String?,
        field: String,
        errors: MutableList<FieldError>,
    ): String? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (!AVAILABLE_ZONES.contains(trimmed)) {
            errors.add(FieldError(field, "Must be a valid IANA time zone identifier (for example: Europe/Lisbon)."))
            return null
        }
        return trimmed
    }

    fun validateHttpUrl(
        raw: String?,
        field: String,
        maxLength: Int,
        errors: MutableList<FieldError>,
    ): String? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.length > maxLength) {
            errors.add(FieldError(field, "Must be at most $maxLength characters."))
            return null
        }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            errors.add(FieldError(field, "Must be a valid http or https URL."))
            return null
        }
        val scheme = uri.scheme?.lowercase()
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            errors.add(FieldError(field, "Must be a valid http or https URL."))
            return null
        }
        return trimmed
    }

    fun validateExpectedRevision(revision: Long, errors: MutableList<FieldError>) {
        if (revision < 1L) {
            errors.add(FieldError("expectedRevision", "Must be an integer >= 1."))
        }
    }
}
