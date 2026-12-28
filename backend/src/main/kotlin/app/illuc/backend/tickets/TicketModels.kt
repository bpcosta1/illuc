package app.illuc.backend.tickets

import app.illuc.backend.http.FieldError
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.BookingCategory
import kotlinx.serialization.Serializable
import java.net.URI
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.Base64
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream

@Serializable
internal data class Ticket(
    val id: String,
    val bookingId: String,
    val label: String,
    val uploaderId: String,
    val holderIds: List<String>,
    val recipientIds: List<String>,
    val url: String?,
    val mediaType: String?,
    val sizeBytes: Int?,
    val stopId: String? = null,
    val stayId: String? = null,
    val transportId: String? = null,
    val transportSegmentId: String? = null,
    val validFrom: String? = null,
    val validUntil: String? = null,
)

@Serializable
internal data class TicketListResponse(val tickets: List<Ticket>)

@Serializable
internal data class NewTicketBooking(
    val title: String,
    val category: BookingCategory,
    val stopIds: List<String> = emptyList(),
    val stayIds: List<String> = emptyList(),
    val transportIds: List<String> = emptyList(),
)

@Serializable
internal data class TicketRelevance(
    val stopId: String? = null,
    val stayId: String? = null,
    val transportId: String? = null,
    val transportSegmentId: String? = null,
    val validFrom: String? = null,
    val validUntil: String? = null,
    val replaceEventLink: Boolean = false,
)

@Serializable
internal data class WriteTicketRequest(
    val expectedRevision: Long,
    val label: String,
    val holderIds: List<String>,
    val recipientIds: List<String>,
    val url: String? = null,
    val mediaType: String? = null,
    val contentBase64: String? = null,
    val relevance: TicketRelevance? = null,
    val newBooking: NewTicketBooking? = null,
) {
    fun validate(replacing: Boolean): TicketSource? {
        val fields = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, fields)
        Validation.validateRequiredText(label, "label", 200, fields)
        if (label.any(Char::isISOControl)) fields.add(FieldError("label", "Use a single line of text."))
        val link = Validation.validateHttpUrl(url, "url", 2048, fields)
        val from = ticketInstant(relevance?.validFrom, "validFrom")
        val until = ticketInstant(relevance?.validUntil, "validUntil")
        if (from != null && until != null && !until.isAfter(from)) {
            fields.add(FieldError("validUntil", "Must be later than the start of validity."))
        }
        if (fields.isNotEmpty()) throw ValidationException(fields)
        if (link != null) {
            if (contentBase64 != null || mediaType != null || URI(link).userInfo != null) {
                invalidTicket("url", "Provide a link without credentials or a file.")
            }
            return TicketSource(link, null, null)
        }
        if (replacing && contentBase64 == null && mediaType == null) return null
        if (contentBase64.isNullOrEmpty() || mediaType !in setOf("image/jpeg", "image/png", "application/pdf")) {
            invalidTicket("mediaType", "Choose a PDF, JPEG, PNG or issuer link.")
        }
        val bytes = try {
            Base64.getDecoder().decode(contentBase64)
        } catch (_: IllegalArgumentException) {
            invalidTicket("contentBase64", "Invalid file encoding.")
        }
        if (bytes.size !in 1..8 * 1024 * 1024) invalidTicket("contentBase64", "File must be at most 8 MiB.")
        if (!matchesFormat(bytes, mediaType)) invalidTicket("contentBase64", "File does not match the selected format or is damaged.")
        return TicketSource(null, mediaType, bytes)
    }
}

internal fun ticketInstant(value: String?, field: String): Instant? = value?.let {
    try {
        OffsetDateTime.parse(it).toInstant().also { instant ->
            if (instant < Instant.parse("0001-01-01T00:00:00Z") || instant >= Instant.parse("+10000-01-01T00:00:00Z")) {
                invalidTicket(field, "Choose a year between 1 and 9999.")
            }
        }
    } catch (_: DateTimeParseException) {
        invalidTicket(field, "Use an ISO date and time with a UTC offset.")
    }
}

internal data class TicketSource(val url: String?, val mediaType: String?, val content: ByteArray?)

internal fun invalidTicket(field: String, message: String): Nothing = throw ValidationException(listOf(FieldError(field, message)))

// Check the document envelope, not just the client MIME type. Never execute or render PDFs on the server.
private fun matchesFormat(bytes: ByteArray, mediaType: String?): Boolean {
    if (bytes.size < 12) return false
    if (mediaType == "application/pdf") {
        val prefix = bytes.decodeToString(0, 8)
        val trailer = bytes.decodeToString((bytes.size - 1024).coerceAtLeast(0))
        return prefix.matches(Regex("%PDF-[12][.][0-9]")) && trailer.contains("startxref") && trailer.trimEnd().endsWith("%%EOF")
    }
    val suffix = if (mediaType == "image/png") {
        byteArrayOf(73, 69, 78, 68, 0xAE.toByte(), 66, 96, 0x82.toByte())
    } else {
        byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    }
    if (!bytes.copyOfRange(bytes.size - suffix.size, bytes.size).contentEquals(suffix)) return false
    return try {
        MemoryCacheImageInputStream(bytes.inputStream()).use { stream ->
            val reader = ImageIO.getImageReaders(stream).asSequence().firstOrNull() ?: return false
            try {
                reader.input = stream
                "image/" + reader.formatName.lowercase() == mediaType &&
                    reader.getWidth(0).toLong() * reader.getHeight(0) in 1..40_000_000L
            } finally {
                reader.dispose()
            }
        }
    } catch (_: java.io.IOException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}
