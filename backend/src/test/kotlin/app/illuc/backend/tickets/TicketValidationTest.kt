package app.illuc.backend.tickets

import app.illuc.backend.http.ValidationException
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class TicketValidationTest {
    private val request = WriteTicketRequest(1, "Museum", emptyList(), emptyList())

    @Test
    fun `retain source only on permission edits and require exactly one source on upload`() {
        assertNull(request.validate(replacing = true))
        assertFailsWith<ValidationException> { request.validate(false) }
        val link = request.copy(url = "https://example.org/admission")
        assertEquals(link.url, link.validate(false)?.url)
        assertFailsWith<ValidationException> { link.copy(url = "file:///tmp/receipt").validate(false) }
        assertFailsWith<ValidationException> { link.copy(url = "https://user:pass@example.org").validate(false) }
        assertFailsWith<ValidationException> { link.copy(contentBase64 = "AAAA").validate(true) }
    }

    @Test
    fun `retain the exact uploaded bytes and check image format and completeness`() {
        for (format in listOf("png", "jpeg")) {
            val stream = ByteArrayOutputStream()
            ImageIO.write(BufferedImage(5, 5, BufferedImage.TYPE_INT_RGB), format, stream)
            val bytes = stream.toByteArray()
            val image = request.copy(mediaType = "image/$format", contentBase64 = Base64.getEncoder().encodeToString(bytes))
            assertContentEquals(bytes, image.validate(false)?.content)
            assertFailsWith<ValidationException> { image.copy(mediaType = "application/pdf").validate(false) }
            val partial = Base64.getEncoder().encodeToString(bytes.copyOf(bytes.size - 1))
            assertFailsWith<ValidationException> { image.copy(contentBase64 = partial).validate(false) }
        }
    }

    @Test
    fun `reject damaged or oversize documents`() {
        val pdf = request.copy(mediaType = "application/pdf")
        for (content in listOf(
            "!!!",
            Base64.getEncoder().encodeToString("%PDF-1.6\n".toByteArray()),
            Base64.getEncoder().encodeToString(ByteArray(8 * 1024 * 1024 + 1)),
        )) {
            assertFailsWith<ValidationException> { pdf.copy(contentBase64 = content).validate(false) }
        }
    }

    @Test
    fun `validate ticket validity windows with UTC and offset timestamps`() {
        val link = request.copy(url = "https://example.org/boarding")
        assertEquals(
            link.url,
            link.copy(
                relevance = TicketRelevance(
                    validFrom = "2027-05-14T08:00:00Z",
                    validUntil = "2027-05-14T11:30:00+01:00",
                ),
            ).validate(false)?.url,
        )
        assertFailsWith<ValidationException> {
            link.copy(
                relevance = TicketRelevance(
                    validFrom = "2027-05-14T10:00:00Z",
                    validUntil = "2027-05-14T10:00:00Z",
                ),
            ).validate(false)
        }
        assertFailsWith<ValidationException> {
            link.copy(
                relevance = TicketRelevance(
                    validFrom = "2027-05-14T10:00:00+02:00",
                    validUntil = "2027-05-14T07:30:00Z",
                ),
            ).validate(false)
        }
        assertFailsWith<ValidationException> {
            link.copy(relevance = TicketRelevance(validFrom = "2027-05-14 10:00")).validate(false)
        }
    }
}
