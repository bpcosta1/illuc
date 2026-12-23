package app.illuc.android.ui.maps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.illuc.android.data.model.BasemapStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException

@Composable
internal fun OfflineMapsDialog(
    namespace: String,
    tripId: String,
    otherTripTitles: Map<String, String>,
    style: BasemapStyle?,
    styleUrl: String?,
    plan: OfflinePlan?,
    isOnline: Boolean,
    onClose: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val locale = LocalLocale.current.platformLocale
    val owner = LocalLifecycleOwner.current
    val store = remember(context) { OfflineTripStore(context) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var regions by remember { mutableStateOf<List<StoredRegion>?>(null) }
    var progress by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var delete by remember { mutableStateOf<StoredRegion?>(null) }
    val permission = style?.allowsOffline(styleUrl) == true
    val currentRegion = regions?.any {
        it.tripId == tripId && it.native.definition.styleURL == styleUrl
    } == true

    suspend fun load() {
        try {
            regions = store.list(namespace).sortedBy { it.tripId != tripId }
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            error = "Offline map storage is unavailable."
        } catch (_: LinkageError) {
            error = "The device does not support offline maps."
        } catch (_: java.io.IOException) {
            error = "Offline map storage could not be read."
        }
    }

    LaunchedEffect(namespace, tripId) { load() }
    LaunchedEffect(styleUrl, permission, isOnline) {
        if (!permission || !isOnline) job?.cancel()
    }
    DisposableEffect(owner) {
        val observer = object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { job?.cancel() }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Offline trip map") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your synced itinerary, saved places and saved routes are available offline.")
                Text("Map downloads cover a compact area around trip pins, through zoom $OFFLINE_MAX_ZOOM. Each uses up to 3,000 resources and 50 MB. Keep this screen open during the download.")
                Text("This device can hold $OFFLINE_MAX_PACKS downloaded trip maps.")
                when {
                    !permission -> Text("The current tile provider has no approved offline download configuration.")
                    plan == null -> Text("The trip needs at least one pin, and the pins must fit in a compact area.")
                    !isOnline -> Text("Connect to the internet to download map tiles.")
                    currentRegion -> Text("Map tiles for the downloaded area are available offline.")
                    else -> Text("The map area covers about ${plan.positionTiles} tile positions.")
                }
                regions.orEmpty().forEach { region ->
                    val size = String.format(locale, "%.1f MB", region.bytes / 1_000_000.0)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val label = when {
                            region.tripId != tripId -> otherTripTitles[region.tripId] ?: "Another trip"
                            region.native.definition.styleURL != styleUrl -> "Previous style"
                            else -> "Downloaded"
                        }
                        Text("$label · $size", modifier = Modifier.weight(1f))
                        TextButton(onClick = { delete = region }, enabled = job == null) { Text("Delete") }
                    }
                }
                progress?.let { Text(it) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (job != null) {
                TextButton(onClick = { job?.cancel() }) { Text("Cancel download") }
            } else if (permission && plan != null && styleUrl != null && regions != null && !currentRegion) {
                TextButton(
                    enabled = isOnline,
                    onClick = {
                        error = null
                        progress = "Starting download…"
                        job = scope.launch {
                            try {
                                withTimeout(180_000) {
                                    store.download(namespace, tripId, style, styleUrl, plan) { done, total ->
                                        progress = "Downloaded $done of $total resources"
                                    }
                                }
                                load()
                            } catch (_: TimeoutCancellationException) {
                                error = "The map download timed out."
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message ?: "The map download failed."
                            } finally {
                                progress = null
                                job = null
                            }
                        }
                    },
                ) { Text("Download map") }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
    delete?.let { region ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text("Delete downloaded map?") },
            text = { Text("The downloaded map region will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    delete = null
                    scope.launch {
                        try {
                            store.delete(region.native)
                            load()
                        } catch (_: java.io.IOException) {
                            error = "The downloaded map could not be deleted."
                        }
                    }
                }) { Text("Delete map") }
            },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("Cancel") } },
        )
    }
}
