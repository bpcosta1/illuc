package app.illuc.android.data.local

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalTicketFileStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun failedReplacementPreservesOfflineCopy() {
        val store = LocalTicketFileStore(folder.root)
        val original = "%PDF-1.4 sample".toByteArray()
        val saved = requireNotNull(store.saveVerifiedFile("session", "trip", "pass", "application/pdf", original))
        val file = File(saved.absolutePath)
        // Simulate a filesystem error while staging the replacement.
        assertTrue(File(file.parentFile, "pass.tmp").mkdir())
        val replacement = "%PDF-1.4 new".toByteArray()
        assertNull(store.saveVerifiedFile("session", "trip", "pass", "application/pdf", replacement))
        assertArrayEquals(original, file.readBytes())
        requireNotNull(store.saveVerifiedFile("session", "trip", "pass", "application/pdf", replacement))
        assertArrayEquals(replacement, file.readBytes())
    }
}
