package app.illuc.android.ui.maps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineMapsDialog(
    namespace: String,
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    initialDayDate: String?,
    viewport: MapBounds?,
    otherTripTitles: Map<String, String>,
    config: MapsConfig?,
    styleUrl: String?,
    isOnline: Boolean,
    onRegionsChanged: (List<OfflineRegionRecord>) -> Unit,
    onRetryMapsConfig: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val locale = LocalLocale.current.platformLocale
    val owner = LocalLifecycleOwner.current
    val colors = LocalIllucColors.current
    val store = remember(context) { OfflineTripStore(context) }
    val scope = rememberCoroutineScope()
    val tripId = snapshot.trip.id

    var job by remember { mutableStateOf<Job?>(null) }
    var regions by remember { mutableStateOf<List<StoredRegion>?>(null) }
    var progress by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var delete by remember { mutableStateOf<StoredRegion?>(null) }
    var selectedScope by remember(tripId) { mutableStateOf(OfflineAreaScope.DESTINATION) }
    var chosenDayDate by remember(tripId, initialDayDate, days) {
        mutableStateOf(
            initialDayDate
                ?: days.firstOrNull { d -> d.stops.any { it.location.point() != null || it.arrivalLocation.point() != null } }?.date
                ?: days.firstOrNull()?.date,
        )
    }

    val styleAvailability = remember(config, styleUrl, isOnline) {
        evaluateOfflineStyleAvailability(config, styleUrl, isOnline)
    }
    val permission = styleAvailability is OfflineStyleAvailability.Available
    val areaResult = remember(snapshot, selectedScope, chosenDayDate, viewport, locale) {
        planOfflineArea(
            snapshot = snapshot,
            scope = selectedScope,
            selectedDayDate = chosenDayDate,
            viewport = viewport,
            locale = locale,
        )
    }
    val currentRecords = remember(regions) { regions?.map { it.record }.orEmpty() }
    val compatibleTripRegions = remember(currentRecords, tripId, styleUrl) {
        if (styleUrl == null) emptyList()
        else currentRecords.filter { it.tripId == tripId && it.styleUrl == styleUrl }
    }
    val coverageReadiness = remember(snapshot, currentRecords, config, styleUrl, isOnline) {
        computeTripOfflineReadiness(
            snapshot = snapshot,
            tickets = emptyList(),
            storedRegions = currentRecords,
            config = config,
            styleUrl = styleUrl,
            isOnline = isOnline,
        ).mapCoverage
    }
    val readyPreview = (areaResult as? OfflineAreaPlanResult.Ready)?.preview
    val alreadyCovered = readyPreview != null && isAreaAlreadyCovered(readyPreview.plan.bounds, compatibleTripRegions)
    val packLimitReached = (regions?.size ?: 0) >= OFFLINE_MAX_PACKS

    suspend fun load() {
        try {
            val loaded = store.list(namespace).sortedWith(
                compareBy<StoredRegion> { it.tripId != tripId }
                    .thenBy { it.record.styleUrl != styleUrl }
                    .thenBy { it.record.areaLabel.orEmpty() },
            )
            regions = loaded
            onRegionsChanged(loaded.map { it.record })
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            error = "Offline map storage is unavailable."
        } catch (_: LinkageError) {
            error = "This device does not support offline maps."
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
        title = { Text("Offline map areas") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Current coverage summary
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = coverageReadiness.headline,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primaryText,
                        )
                        Text(
                            text = coverageReadiness.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }

                // Style availability / download controls
                when (styleAvailability) {
                    is OfflineStyleAvailability.Unavailable -> {
                        Text(
                            text = styleAvailability.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        if (styleAvailability.canRetryConfig && isOnline) {
                            TextButton(
                                onClick = onRetryMapsConfig,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text("Refresh map settings")
                            }
                        }
                    }

                    is OfflineStyleAvailability.Available -> {
                        Text(
                            text = "Choose area to download",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primaryText,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OfflineAreaScope.entries.forEach { areaScope ->
                                FilterChip(
                                    selected = selectedScope == areaScope,
                                    onClick = {
                                        selectedScope = areaScope
                                        error = null
                                    },
                                    enabled = job == null,
                                    label = { Text(areaScope.label) },
                                )
                            }
                        }

                        if (selectedScope == OfflineAreaScope.SELECTED_DAY && days.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(days, key = { it.date }) { day ->
                                    FilterChip(
                                        selected = chosenDayDate == day.date,
                                        onClick = {
                                            chosenDayDate = day.date
                                            error = null
                                        },
                                        enabled = job == null,
                                        label = { Text(DateTimeFormatting.formatMapDayPill(day.date)) },
                                    )
                                }
                            }
                        }

                        // Live preview box
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.divider),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                when (areaResult) {
                                    is OfflineAreaPlanResult.Unavailable -> {
                                        Text(
                                            text = areaResult.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                    }

                                    is OfflineAreaPlanResult.Ready -> {
                                        val preview = areaResult.preview
                                        Text(
                                            text = "${preview.areaLabel} · ${preview.dimensionsSummary}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.primaryText,
                                        )
                                        Text(
                                            text = "Bounds: ${preview.boundsSummary}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                        val estimate = preview.plan.estimatedBytes
                                        val low = formatStorageSize(estimate.first, locale)
                                        val high = formatStorageSize(estimate.last, locale)
                                        Text(
                                            text = "Estimated $low to $high (max 50 MB) · ${preview.plan.positionTiles} of $OFFLINE_MAX_POSITION_TILES tile positions · Zoom 0-$OFFLINE_MAX_ZOOM",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                        val includedSummary = buildList {
                                            val stopsCount = preview.includedStops.size
                                            add(if (stopsCount == 1) "1 stop" else "$stopsCount stops")
                                            val savedCount = preview.includedSavedPlaces.size
                                            if (savedCount > 0) {
                                                add(if (savedCount == 1) "1 saved place" else "$savedCount saved places")
                                            }
                                        }.joinToString(" and ")
                                        Text(
                                            text = "Includes: $includedSummary",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.primaryText,
                                        )
                                        if (preview.excludedPins.isNotEmpty()) {
                                            val grouped = preview.excludedPins
                                                .groupBy { it.reason }
                                                .entries
                                                .joinToString(" · ") { (reason, items) ->
                                                    val names = items.take(2).joinToString(", ") { it.pin.name }
                                                    val more = if (items.size > 2) " +${items.size - 2}" else ""
                                                    val prefix = when (reason) {
                                                        ExclusionReason.DISTANT_TRANSPORT -> "Distant transport"
                                                        ExclusionReason.DISTANT_SAVED_PLACE -> "Distant saved"
                                                        ExclusionReason.OUTSIDE_AREA -> "Outside area"
                                                    }
                                                    "$prefix ($names$more)"
                                                }
                                            Text(
                                                text = "Excludes: $grouped",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.secondaryText,
                                            )
                                        }
                                        if (alreadyCovered) {
                                            Text(
                                                text = "This area is already covered by a downloaded map for the current style.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.primaryText,
                                                fontWeight = FontWeight.Medium,
                                            )
                                        } else if (!isOnline) {
                                            Text(
                                                text = "Connect to the internet to download this area.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.secondaryText,
                                            )
                                        } else if (packLimitReached) {
                                            Text(
                                                text = "All $OFFLINE_MAX_PACKS offline map slots are in use. Remove an existing area below first.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        val usedCount = regions?.size ?: 0
                        Text(
                            text = "$usedCount of $OFFLINE_MAX_PACKS areas used on this device · Up to 3,000 resources and 50 MB each · Keep this screen open during downloads.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }

                // Stored areas list (preserved across upgrades and style changes)
                val stored = regions.orEmpty()
                if (stored.isNotEmpty()) {
                    HorizontalDivider(color = colors.divider)
                    Text(
                        text = "Downloaded areas on this device",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                    stored.forEach { region ->
                        val size = formatStorageSize(region.bytes, locale)
                        val title = when {
                            region.tripId != tripId -> {
                                val tripName = otherTripTitles[region.tripId] ?: "Another trip"
                                val area = region.record.areaLabel?.takeIf { it.isNotBlank() }
                                if (area != null) "$tripName · $area" else tripName
                            }
                            region.record.areaLabel != null -> region.record.areaLabel
                            region.record.isLegacy -> "Saved trip area"
                            else -> region.record.scope.label
                        }
                        val meta = buildList {
                            add(size)
                            if (region.tripId == tripId && region.record.styleUrl != styleUrl) {
                                add("Previous style")
                            }
                            region.record.bounds?.let { add(formatAreaDimensionsKm(it, locale)) }
                        }.joinToString(" · ")

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primaryText,
                                )
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                            TextButton(
                                onClick = { delete = region },
                                enabled = job == null,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) { Text("Delete") }
                        }
                    }
                }

                progress?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.primaryText)
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (job != null) {
                TextButton(onClick = { job?.cancel() }) { Text("Cancel download") }
            } else if (
                styleAvailability is OfflineStyleAvailability.Available &&
                config != null &&
                readyPreview != null &&
                regions != null &&
                !alreadyCovered &&
                !packLimitReached
            ) {
                TextButton(
                    enabled = isOnline,
                    onClick = {
                        error = null
                        progress = "Starting download..."
                        val downloadStyleUrl = styleAvailability.styleUrl
                        val preview = readyPreview
                        job = scope.launch {
                            try {
                                withTimeout(180_000) {
                                    store.download(
                                        namespace = namespace,
                                        tripId = tripId,
                                        style = config.style,
                                        styleUrl = downloadStyleUrl,
                                        plan = preview.plan,
                                        scope = preview.scope,
                                        areaLabel = preview.areaLabel,
                                    ) { done, total ->
                                        progress = "Downloaded $done of $total resources"
                                    }
                                }
                                load()
                            } catch (_: TimeoutCancellationException) {
                                error = "The map download timed out. Existing areas were kept."
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message ?: "The map download failed. Existing areas were kept."
                            } finally {
                                progress = null
                                job = null
                            }
                        }
                    },
                ) { Text("Download area") }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
    )

    delete?.let { region ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text("Delete downloaded map?") },
            text = { Text("The downloaded map area will be removed from this device. Your trip itinerary, saved places, and bookings will stay.") },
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
