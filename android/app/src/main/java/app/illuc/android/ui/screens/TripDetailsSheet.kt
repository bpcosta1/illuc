package app.illuc.android.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.maps.TripOfflineReadiness
import app.illuc.android.ui.theme.LocalIllucColors

/**
 * Modal bottom sheet hosting trip details, notes, sync, and #7 offline readiness.
 * Opened from tapping the trip title or "Trip details" in More (issue #6).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripDetailsSheet(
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
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val scroll = rememberScrollState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Text(
                text = "Trip details",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.primaryText,
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .semantics { heading() },
            )
            TripDetailsTab(
                snapshot = snapshot,
                offlineReadiness = offlineReadiness,
                scroll = scroll,
                isOnline = isOnline,
                isRefreshing = isRefreshing,
                autoRoutingEnabled = autoRoutingEnabled,
                routingSupportedByServer = routingSupportedByServer,
                onToggleAutoRouting = onToggleAutoRouting,
                onEditTrip = {
                    onDismiss()
                    onEditTrip()
                },
                onOpenMembers = {
                    onDismiss()
                    onOpenMembers()
                },
                onShareItinerary = {
                    onDismiss()
                    onShareItinerary()
                },
                onOpenOfflineMaps = {
                    onDismiss()
                    onOpenOfflineMaps()
                },
                onRetrySync = onRetrySync,
                onRetryPasses = onRetryPasses,
                onRetryMapsConfig = onRetryMapsConfig,
                onReclaimPassFiles = onReclaimPassFiles,
                onReclaimMapDownloads = onReclaimMapDownloads,
                onDelete = {
                    onDismiss()
                    onDelete()
                },
                topInset = 0.dp,
            )
        }
    }
}
