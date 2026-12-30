package app.illuc.android.ui.screens

import androidx.compose.foundation.ScrollState
import app.illuc.android.ui.components.tripCover
import app.illuc.android.ui.maps.OfflineReadinessPanel
import app.illuc.android.ui.maps.TripOfflineReadiness
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TimeZoneCatalog

@Composable
internal fun TripDetailsTab(
    scroll: ScrollState,
    snapshot: TripSnapshot,
    offlineReadiness: TripOfflineReadiness,
    isOnline: Boolean,
    isRefreshing: Boolean,
    autoRoutingEnabled: Boolean,
    routingSupportedByServer: Boolean,
    onToggleAutoRouting: (Boolean) -> Unit,
    onEditTrip: () -> Unit,
    onOpenMembers: () -> Unit,
    onShareItinerary: () -> Unit = {},
    onOpenOfflineMaps: () -> Unit,
    onRetrySync: () -> Unit,
    onRetryPasses: () -> Unit,
    onRetryMapsConfig: () -> Unit,
    onReclaimPassFiles: () -> Unit,
    onReclaimMapDownloads: () -> Unit,
    onDelete: () -> Unit,
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val colors = LocalIllucColors.current
    val trip = snapshot.trip
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp)
            .padding(top = topInset + 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TripPostcard(
            photo = tripCover(trip.id, trip.destination?.name?.ifBlank { trip.title } ?: trip.title),
            title = trip.title,
            subtitle = listOfNotNull(trip.destination?.name?.takeUnless { it == trip.title },
                DateTimeFormatting.formatDateRange(trip.startDate, trip.endDate) ?: "Dates not set").joinToString(" · "),
            details = true,
            onEdit = onEditTrip.takeIf { trip.role.canEdit },
        )
        SettingsGroup {
            SettingsRow("Time zone", TimeZoneCatalog.formatDisplayLabel(trip.homeTimeZone), Icons.Rounded.Explore,
                onEditTrip.takeIf { trip.role.canEdit })
            SettingsDivider()
            SettingsRow(if (trip.role.isOwner) "Share & members" else "Members",
                "${trip.memberCount} · ${trip.role.label}", Icons.Rounded.Group, onOpenMembers)
            SettingsDivider()
            SettingsRow(
                label = "Share & export itinerary",
                value = "PDF for WhatsApp, email",
                icon = Icons.Rounded.Share,
                onClick = onShareItinerary,
            )
            SettingsDivider()
            SettingsRow(
                label = "Offline map",
                value = offlineReadiness.mapCoverage.headline,
                icon = Icons.Rounded.CloudDownload,
                onClick = onOpenOfflineMaps,
            )
        }
        if (!trip.description.isNullOrBlank()) {
            SettingsSection("Notes") {
                Text(trip.description, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        OfflineReadinessPanel(
            readiness = offlineReadiness,
            isOnline = isOnline,
            isRefreshing = isRefreshing,
            onRetrySync = onRetrySync,
            onRetryPasses = onRetryPasses,
            onRetryMapsConfig = onRetryMapsConfig,
            onOpenOfflineMaps = onOpenOfflineMaps,
            onReclaimPassFiles = onReclaimPassFiles,
            onReclaimMapDownloads = onReclaimMapDownloads,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Automatic travel estimates", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    text = if (routingSupportedByServer) {
                        "Sends stop coordinates to the server's routing provider to show walking times and map paths. Titles, notes, and bookings are never sent."
                    } else {
                        "Routing is disabled on this server. Numbered pins, copyable addresses, and external Directions remain available."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            Switch(
                checked = autoRoutingEnabled,
                onCheckedChange = onToggleAutoRouting,
            )
        }
        if (trip.role.isOwner) {
            TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Text("Delete trip", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
