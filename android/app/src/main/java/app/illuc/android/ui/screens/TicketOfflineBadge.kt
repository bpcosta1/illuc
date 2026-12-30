package app.illuc.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.ui.components.destructiveColor
import app.illuc.android.ui.theme.LocalIllucColors

@Composable
internal fun TicketOfflineBadge(status: TicketOfflineStatus) {
    val colors = LocalIllucColors.current
    val (icon, label) = when (status) {
        TicketOfflineStatus.AVAILABLE_OFFLINE -> Icons.Rounded.CheckCircle to "Available offline"
        TicketOfflineStatus.NOT_DOWNLOADED -> Icons.Rounded.CloudDownload to "Not downloaded"
        TicketOfflineStatus.OUTDATED -> Icons.Rounded.WarningAmber to "Update available"
        TicketOfflineStatus.ISSUER_ONLY -> Icons.AutoMirrored.Rounded.OpenInNew to "Issuer app only"
        TicketOfflineStatus.DOWNLOADING -> Icons.Rounded.CloudDownload to "Downloading..."
        TicketOfflineStatus.ERROR -> Icons.Rounded.CloudOff to "Download failed"
    }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, null, Modifier.size(13.dp), tint = if (status == TicketOfflineStatus.ERROR) destructiveColor else colors.primaryText)
            Text(label, style = MaterialTheme.typography.labelSmall, color = if (status == TicketOfflineStatus.ERROR) destructiveColor else colors.primaryText)
        }
    }
}
