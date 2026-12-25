package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.InstanceRole
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.state.AccountSheetUiState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(
    session: ActiveSession,
    sheetState: AccountSheetUiState,
    themePreference: ThemePreference,
    reduceTransparency: Boolean,
    autoRoutingEnabled: Boolean = true,
    onSelectTheme: (ThemePreference) -> Unit,
    onToggleReduceTransparency: (Boolean) -> Unit,
    onToggleAutoRouting: (Boolean) -> Unit = {},
    onRefreshSessions: () -> Unit,
    onRevokeSession: (String) -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var showSignOutConfirm by remember { mutableStateOf(false) }

    if (showSignOutConfirm) {
        ConfirmDestructiveDialog(
            title = "Sign out and clear cache?",
            body = "Signing out revokes this device's session when online and removes all locally saved trips and booking references from this phone.",
            confirmLabel = "Sign out",
            onConfirm = {
                showSignOutConfirm = false
                onSignOut()
            },
            onDismiss = { showSignOutConfirm = false },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Account & settings",
                style = MaterialTheme.typography.titleLarge,
                color = colors.primaryText,
            )

            if (session.username.isNotBlank() || session.displayName.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, colors.divider),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = colors.action,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.displayName.ifBlank { session.username },
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.primaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (session.username.isNotBlank()) {
                                Text(
                                    text = "@${session.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                        }
                        if (session.userRole == InstanceRole.ADMIN) {
                            Surface(
                                shape = CircleShape,
                                color = colors.selected,
                            ) {
                                Text(
                                    text = "Admin",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.primaryText,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Server connection info
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.canvas,
                border = BorderStroke(1.dp, colors.divider),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = colors.action,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Connected server",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.secondaryText,
                        )
                        Text(
                            text = session.serverUrl,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.primaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!session.deviceName.isNullOrBlank()) {
                            Text(
                                text = "Device: ${session.deviceName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                        }
                    }
                }
            }

            // Appearance selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.secondaryText,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemePreference.entries.forEach { pref ->
                        val selected = themePreference == pref
                        Surface(
                            shape = CircleShape,
                            color = if (selected) colors.action else colors.canvas,
                            border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { onSelectTheme(pref) },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(vertical = 12.dp),
                            ) {
                                Text(
                                    text = pref.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) colors.onAction else colors.primaryText,
                                )
                            }
                        }
                    }
                }
            }

            // Reduce transparency toggle for solid fallback over imagery
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reduce transparency",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.primaryText,
                    )
                    Text(
                        text = "Use solid buttons over header artwork",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = reduceTransparency,
                    onCheckedChange = onToggleReduceTransparency,
                )
            }

            // Automatic travel estimates toggle with coordinate-sharing disclosure
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Automatic travel estimates",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.primaryText,
                    )
                    Text(
                        text = "Sends stop coordinates only to your server's routing provider to show walking estimates and map routes. Titles, notes, and bookings are never sent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = autoRoutingEnabled,
                    onCheckedChange = onToggleAutoRouting,
                )
            }

            HorizontalDivider(color = colors.divider)

            // Active sessions list
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Active sessions",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText,
                )
                TextButton(
                    onClick = onRefreshSessions,
                    enabled = !sheetState.isLoadingSessions,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Refresh")
                }
            }

            if (sheetState.isLoadingSessions && sheetState.sessions.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Loading active sessions...",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            } else if (!sheetState.sessionsError.isNullOrBlank()) {
                Text(
                    text = sheetState.sessionsError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sheetState.sessions.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.canvas,
                            border = BorderStroke(
                                1.dp,
                                if (item.current) colors.action else colors.divider,
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Devices,
                                    contentDescription = null,
                                    tint = if (item.current) colors.action else colors.secondaryText,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = buildString {
                                            append(item.deviceName?.takeIf { it.isNotBlank() } ?: "Unnamed device")
                                            if (item.current) append(" (this phone)")
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.primaryText,
                                    )
                                    val expiryDate = item.expiresAt.take(10)
                                    val expiryLabel = DateTimeFormatting.formatFullDate(expiryDate) ?: expiryDate
                                    Text(
                                        text = "Expires $expiryLabel",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                    )
                                }
                                if (!item.current) {
                                    TextButton(
                                        onClick = { onRevokeSession(item.sessionId) },
                                        enabled = sheetState.revokingSessionId != item.sessionId,
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    ) {
                                        Text(
                                            text = if (sheetState.revokingSessionId == item.sessionId) {
                                                "Revoking..."
                                            } else {
                                                "Revoke"
                                            },
                                            color = colors.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = { showSignOutConfirm = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.error,
                    contentColor = if (colors.isDark) colors.canvas else Color.White,
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
            ) {
                Icon(imageVector = Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Sign out")
            }
        }
    }
}
