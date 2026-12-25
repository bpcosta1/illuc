package app.illuc.android.data.local

import app.illuc.android.data.model.Ticket
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object TicketFileValidator {
    const val MAX_TICKET_FILE_BYTES: Int = 8 * 1024 * 1024

    val ALLOWED_MEDIA_TYPES: Set<String> = setOf(
        "application/pdf",
        "image/jpeg",
        "image/png",
    )

    fun normalizeMediaType(raw: String?): String? {
        val cleaned = raw?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return if (cleaned in ALLOWED_MEDIA_TYPES) cleaned else null
    }

    fun detectMediaType(header: ByteArray, length: Int = header.size): String? {
        if (length >= 5 &&
            header[0] == 0x25.toByte() && // %
            header[1] == 0x50.toByte() && // P
            header[2] == 0x44.toByte() && // D
            header[3] == 0x46.toByte() && // F
            header[4] == 0x2D.toByte()    // -
        ) {
            return "application/pdf"
        }
        if (length >= 3 &&
            (header[0].toInt() and 0xFF) == 0xFF &&
            (header[1].toInt() and 0xFF) == 0xD8 &&
            (header[2].toInt() and 0xFF) == 0xFF
        ) {
            return "image/jpeg"
        }
        if (length >= 8 &&
            (header[0].toInt() and 0xFF) == 0x89 &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) {
            return "image/png"
        }
        return null
    }

    fun validateBytes(bytes: ByteArray, declaredMediaType: String? = null): String? {
        if (bytes.isEmpty() || bytes.size > MAX_TICKET_FILE_BYTES) return null
        val detected = detectMediaType(bytes) ?: return null
        val declared = declaredMediaType?.let(::normalizeMediaType)
        if (declaredMediaType != null && declared == null) return null
        if (declared != null && declared != detected) return null
        return detected
    }

    fun extensionForMediaType(mediaType: String): String = when (normalizeMediaType(mediaType)) {
        "application/pdf" -> "pdf"
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        else -> "bin"
    }
}

data class VerifiedTicketFile(
    val fileName: String,
    val absolutePath: String,
    val mediaType: String,
    val sizeBytes: Long,
)

enum class LocalTicketCheckResult {
    VERIFIED,
    MISSING,
    OUTDATED,
}

data class LocalTicketInspection(
    val result: LocalTicketCheckResult,
    val file: File? = null,
)

interface TicketFileStore {
    fun saveVerifiedFile(
        namespaceKey: String,
        tripId: String,
        ticketId: String,
        declaredMediaType: String?,
        bytes: ByteArray,
    ): VerifiedTicketFile?

    fun inspectStoredFile(
        namespaceKey: String,
        tripId: String,
        ticket: Ticket,
        storedFileName: String?,
    ): LocalTicketInspection

    fun deleteTicketFile(namespaceKey: String, tripId: String, ticketId: String)
    fun reconcileTripFiles(namespaceKey: String, tripId: String, validTicketIds: Set<String>)
    fun clearTrip(namespaceKey: String, tripId: String)
    fun clearNamespace(namespaceKey: String)
    fun clearOtherNamespaces(activeNamespaceKey: String?)
    fun clearAll()
}

class LocalTicketFileStore(
    private val rootDir: File,
) : TicketFileStore {

    override fun saveVerifiedFile(
        namespaceKey: String,
        tripId: String,
        ticketId: String,
        declaredMediaType: String?,
        bytes: ByteArray,
    ): VerifiedTicketFile? {
        val validatedType = TicketFileValidator.validateBytes(bytes, declaredMediaType) ?: return null
        val dir = tripDir(namespaceKey, tripId) ?: return null
        if (!dir.exists() && !dir.mkdirs()) return null
        val safeId = sanitizeSegment(ticketId) ?: return null
        val ext = TicketFileValidator.extensionForMediaType(validatedType)
        val fileName = "$safeId.$ext"
        val target = File(dir, fileName)
        val temp = File(dir, "$safeId.tmp")

        // Keep the previous offline copy until a verified replacement is ready in the same directory.
        return try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            val length = temp.length()
            if (length != bytes.size.toLong() || !verifyFileHeader(temp, validatedType)) return null
            if (!temp.renameTo(target)) return null
            dir.listFiles()?.forEach { file ->
                if (file != target && file.name.startsWith("$safeId.")) file.delete()
            }
            VerifiedTicketFile(
                fileName = fileName,
                absolutePath = target.absolutePath,
                mediaType = validatedType,
                sizeBytes = length,
            )
        } catch (_: Exception) {
            null
        } finally {
            temp.delete()
        }
    }

    override fun inspectStoredFile(
        namespaceKey: String,
        tripId: String,
        ticket: Ticket,
        storedFileName: String?,
    ): LocalTicketInspection {
        val expectedMediaType = TicketFileValidator.normalizeMediaType(ticket.mediaType)
            ?: return LocalTicketInspection(LocalTicketCheckResult.MISSING)
        val dir = tripDir(namespaceKey, tripId) ?: return LocalTicketInspection(LocalTicketCheckResult.MISSING)
        val safeId = sanitizeSegment(ticket.id) ?: return LocalTicketInspection(LocalTicketCheckResult.MISSING)

        val candidate = storedFileName
            ?.takeIf { !it.contains('/') && !it.contains('\\') && !it.contains("..") }
            ?.let { File(dir, it) }
            ?.takeIf { it.isFile }
            ?: findTicketFile(dir, safeId)
            ?: return LocalTicketInspection(LocalTicketCheckResult.MISSING)

        val length = candidate.length()
        if (length <= 0L || length > TicketFileValidator.MAX_TICKET_FILE_BYTES) {
            candidate.delete()
            return LocalTicketInspection(LocalTicketCheckResult.MISSING)
        }
        val headerMatches = verifyFileHeader(candidate, expectedMediaType)
        val sizeMatches = ticket.sizeBytes == null || ticket.sizeBytes == length
        return if (headerMatches && sizeMatches) {
            LocalTicketInspection(LocalTicketCheckResult.VERIFIED, candidate)
        } else {
            LocalTicketInspection(LocalTicketCheckResult.OUTDATED, candidate)
        }
    }

    override fun deleteTicketFile(namespaceKey: String, tripId: String, ticketId: String) {
        val dir = tripDir(namespaceKey, tripId) ?: return
        val safeId = sanitizeSegment(ticketId) ?: return
        dir.listFiles()?.forEach { file ->
            if (file.name == safeId || file.name.startsWith("$safeId.")) {
                file.delete()
            }
        }
    }

    override fun reconcileTripFiles(namespaceKey: String, tripId: String, validTicketIds: Set<String>) {
        val dir = tripDir(namespaceKey, tripId) ?: return
        if (!dir.exists()) return
        val validSafeIds = validTicketIds.mapNotNullTo(mutableSetOf()) { sanitizeSegment(it) }
        dir.listFiles()?.forEach { file ->
            val stem = file.name.substringBefore('.')
            if (stem !in validSafeIds) {
                file.delete()
            }
        }
    }

    override fun clearTrip(namespaceKey: String, tripId: String) {
        tripDir(namespaceKey, tripId)?.deleteRecursively()
    }

    override fun clearNamespace(namespaceKey: String) {
        namespaceDir(namespaceKey)?.deleteRecursively()
    }

    override fun clearOtherNamespaces(activeNamespaceKey: String?) {
        if (!rootDir.exists()) return
        val keep = activeNamespaceKey?.let(::sanitizeSegment)
        rootDir.listFiles()?.forEach { entry ->
            if (keep == null || entry.name != keep) {
                entry.deleteRecursively()
            }
        }
    }

    override fun clearAll() {
        if (!rootDir.exists()) return
        rootDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun findTicketFile(dir: File, safeId: String): File? {
        if (!dir.exists()) return null
        return dir.listFiles()?.firstOrNull { file ->
            file.isFile && (file.name.startsWith("$safeId.") && !file.name.endsWith(".tmp"))
        }
    }

    private fun verifyFileHeader(file: File, expectedMediaType: String): Boolean = try {
        val buffer = ByteArray(16)
        val read = FileInputStream(file).use { it.read(buffer) }
        read > 0 && TicketFileValidator.detectMediaType(buffer, read) == expectedMediaType
    } catch (_: Exception) {
        false
    }

    private fun namespaceDir(namespaceKey: String): File? {
        val safeNs = sanitizeSegment(namespaceKey) ?: return null
        return File(rootDir, safeNs)
    }

    private fun tripDir(namespaceKey: String, tripId: String): File? {
        val nsDir = namespaceDir(namespaceKey) ?: return null
        val safeTrip = sanitizeSegment(tripId) ?: return null
        return File(nsDir, safeTrip)
    }

    private fun sanitizeSegment(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val cleaned = trimmed.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (cleaned == "." || cleaned == ".." || cleaned.contains("..")) return null
        return cleaned
    }
}
