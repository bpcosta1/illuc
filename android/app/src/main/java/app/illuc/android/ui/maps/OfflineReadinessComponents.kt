package app.illuc.android.ui.maps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.ui.components.BackdropGlassSurface
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import com.kyant.backdrop.backdrops.LayerBackdrop
import java.util.Locale

internal fun formatStorageSize(bytes: Long, locale: Locale = Locale.US): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1_000L -> "$safe B"
        safe < 1_000_000L -> String.format(locale, "%.0f KB", safe / 1_000.0)
        else -> String.format(locale, "%.1f MB", safe / 1_000_000.0)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineReadinessPanel(
    readiness: TripOfflineReadiness,
    isOnline: Boolean,
    isRefreshing: Boolean,
    onRetrySync: () -> Unit,
    onRetryPasses: () -> Unit,
    onRetryMapsConfig: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onReclaimPassFiles: () -> Unit,
    onReclaimMapDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val locale = LocalLocale.current.platformLocale
    var confirmReclaimPasses by remember { mutableStateOf(false) }
    var confirmReclaimMaps by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Available offline",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                        modifier = Modifier.semantics { heading() },
                    )
                    val refreshText = DateTimeFormatting.formatLastRefreshed(readiness.lastSuccessfulRefreshAt)
                    val subtitle = if (!isOnline) "Offline · $refreshText" else refreshText
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onRetrySync,
                    enabled = isOnline && !isRefreshing,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = if (isRefreshing) Icons.Rounded.Sync else Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isRefreshing) "Syncing" else "Refresh")
                }
            }

            HorizontalDivider(color = colors.divider)

            // 1. Itinerary readiness
            ReadinessCategoryRow(
                icon = Icons.AutoMirrored.Outlined.EventNote,
                title = "Itinerary",
                headline = readiness.itinerary.headline,
                detail = readiness.itinerary.detail,
                level = readiness.itinerary.level,
                actionLabel = if (readiness.itinerary.lastError != null && isOnline) "Retry" else null,
                onAction = onRetrySync,
            )

            HorizontalDivider(color = colors.divider)

            // 2. Authorized pass files readiness
            val passActionLabel = when {
                !isOnline -> null
                readiness.passes.failedCount > 0 || readiness.passes.refreshError != null -> "Retry"
                readiness.passes.pendingCount > 0 -> "Download"
                else -> null
            }
            ReadinessCategoryRow(
                icon = Icons.Outlined.ConfirmationNumber,
                title = "Authorized passes",
                headline = readiness.passes.headline,
                detail = readiness.passes.detail,
                level = readiness.passes.level,
                actionLabel = passActionLabel,
                onAction = onRetryPasses,
            )

            HorizontalDivider(color = colors.divider)

            // 3. Map coverage readiness
            val styleUnavailable = readiness.mapCoverage.styleAvailability as? OfflineStyleAvailability.Unavailable
            val mapActionLabel = when {
                styleUnavailable != null && styleUnavailable.canRetryConfig && isOnline -> "Retry"
                else -> null
            }
            ReadinessCategoryRow(
                icon = Icons.Outlined.Map,
                title = "Map coverage",
                headline = readiness.mapCoverage.headline,
                detail = readiness.mapCoverage.detail,
                level = readiness.mapCoverage.level,
                actionLabel = mapActionLabel,
                onAction = onRetryMapsConfig,
                onClickRow = onOpenOfflineMaps,
            )

            HorizontalDivider(color = colors.divider)

            // Connectivity requirements notice
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = colors.secondaryText,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(16.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    readiness.connectivityNotes.forEach { note ->
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            }

            // Reclaim offline downloads without deleting trip data
            if (readiness.hasReclaimableDownloads) {
                HorizontalDivider(color = colors.divider)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Reclaim offline downloads",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                    Text(
                        text = "Remove downloaded map tiles or pass copies from this device without deleting your trip, stops, or bookings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val mapPackCount = readiness.mapCoverage.compatibleRegions.size +
                            readiness.mapCoverage.incompatibleRegions.size
                        if (mapPackCount > 0) {
                            IllucActionButton(
                                onClick = { confirmReclaimMaps = true },
                                secondary = true,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Clear map tiles (${formatStorageSize(readiness.reclaimableMapBytes, locale)})",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                        if (readiness.passes.downloadedCount > 0) {
                            IllucActionButton(
                                onClick = { confirmReclaimPasses = true },
                                secondary = true,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                val sizeSuffix = if (readiness.reclaimablePassBytes > 0L) {
                                    " (${formatStorageSize(readiness.reclaimablePassBytes, locale)})"
                                } else {
                                    " (${readiness.passes.downloadedCount})"
                                }
                                Text(
                                    text = "Clear pass copies$sizeSuffix",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmReclaimMaps) {
        ConfirmDestructiveDialog(
            title = "Remove offline map downloads?",
            body = "Removes downloaded map tiles for this trip from this device. Your trip itinerary, saved places, and bookings will stay.",
            confirmLabel = "Remove maps",
            onConfirm = {
                confirmReclaimMaps = false
                onReclaimMapDownloads()
            },
            onDismiss = { confirmReclaimMaps = false },
        )
    }

    if (confirmReclaimPasses) {
        ConfirmDestructiveDialog(
            title = "Clear local pass copies?",
            body = "Removes downloaded pass files for this trip from this device. Your trip, bookings, and server files will stay so you can download them again while online.",
            confirmLabel = "Clear copies",
            onConfirm = {
                confirmReclaimPasses = false
                onReclaimPassFiles()
            },
            onDismiss = { confirmReclaimPasses = false },
        )
    }
}

@Composable
private fun ReadinessCategoryRow(
    icon: ImageVector,
    title: String,
    headline: String,
    detail: String,
    level: ReadinessLevel,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onClickRow: (() -> Unit)? = null,
) {
    val colors = LocalIllucColors.current
    val statusIcon = when (level) {
        ReadinessLevel.READY -> Icons.Rounded.CheckCircle
        ReadinessLevel.IN_PROGRESS -> Icons.Rounded.Sync
        ReadinessLevel.PARTIAL -> Icons.Rounded.Info
        ReadinessLevel.ATTENTION -> Icons.Rounded.WarningAmber
        ReadinessLevel.UNAVAILABLE -> Icons.Rounded.CloudOff
    }
    val statusTint = when (level) {
        ReadinessLevel.READY -> colors.primaryText
        ReadinessLevel.ATTENTION -> colors.error
        else -> colors.secondaryText
    }
    val rowModifier = if (onClickRow != null) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClickRow)
            .padding(vertical = 4.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.primaryText,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                Icon(
                    imageVector = statusIcon,
                    contentDescription = when (level) {
                        ReadinessLevel.READY -> "Ready offline"
                        ReadinessLevel.PARTIAL -> "Partially ready offline"
                        ReadinessLevel.IN_PROGRESS -> "Updating"
                        ReadinessLevel.ATTENTION -> "Needs attention"
                        ReadinessLevel.UNAVAILABLE -> "Unavailable offline"
                    },
                    tint = statusTint,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = headline,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.primaryText,
            )
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (level == ReadinessLevel.ATTENTION) colors.error else colors.secondaryText,
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(actionLabel)
            }
        } else if (onClickRow != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Manage $title",
                tint = colors.secondaryText,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun OfflineMapCoverageBanner(
    status: ViewportCoverageStatus,
    backdrop: LayerBackdrop?,
    onReturnToDownloadedArea: (() -> Unit)?,
    onOpenOfflineMaps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (status != ViewportCoverageStatus.OUTSIDE && status != ViewportCoverageStatus.NO_PACKS) return
    BackdropGlassSurface(
        backdrop = backdrop,
        shape = CircleShape,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (status == ViewportCoverageStatus.OUTSIDE) {
                    "Outside downloaded map"
                } else {
                    "Map area not downloaded"
                },
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (status == ViewportCoverageStatus.OUTSIDE && onReturnToDownloadedArea != null) {
                TextButton(onClick = onReturnToDownloadedArea) { Text("Return") }
            } else {
                TextButton(onClick = onOpenOfflineMaps) { Text("Details") }
            }
        }
    }
}
