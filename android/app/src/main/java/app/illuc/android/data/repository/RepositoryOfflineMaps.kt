package app.illuc.android.data.repository

import app.illuc.android.ui.maps.OfflineMapCleaner
import java.io.IOException
import kotlinx.coroutines.CancellationException

internal class RepositoryOfflineMaps(
    private val offlineMapCleaner: OfflineMapCleaner?,
) {
    suspend fun clearTrip(namespaceKey: String, tripId: String) {
        bestEffortClearMaps { it.clearTrip(namespaceKey, tripId) }
    }

    suspend fun clearOtherSessions(namespaceKey: String?) {
        bestEffortClearMaps { it.clearOtherSessions(namespaceKey) }
    }

    private suspend fun bestEffortClearMaps(action: suspend (OfflineMapCleaner) -> Unit) {
        val cleaner = offlineMapCleaner ?: return
        try {
            action(cleaner)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            // Map cleanup is best-effort and will retry on next session check.
        } catch (_: LinkageError) {
            // Devices without native MapLibre support have no MapLibre offline packs.
        } catch (_: RuntimeException) {
            // Keep auth and cache cleanup resilient if MapLibre fails to initialize.
        }
    }
}
