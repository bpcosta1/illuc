package app.illuc.android.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripRole
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.state.TripMembersSheetUiState
import app.illuc.android.ui.theme.LocalIllucColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TripMembersSheet(
    state: TripMembersSheetUiState,
    currentUserId: String,
    serverUrl: String,
    isOnline: Boolean,
    onRefresh: () -> Unit,
    onSelectInviteRole: (TripCollaboratorRole) -> Unit,
    onCreateInviteLink: () -> Unit,
    onRevokeInviteLink: (invitationId: String) -> Unit,
    onCopiedFeedback: (String) -> Unit,
    onChangeRole: (userId: String, role: TripCollaboratorRole) -> Unit,
    onRemoveMember: (userId: String, revokeInvitations: Boolean) -> Unit,
    onTransferOwnership: (userId: String) -> Unit,
    onLeaveTrip: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var pendingRemove by remember { mutableStateOf<TripMember?>(null) }
    var pendingTransfer by remember { mutableStateOf<TripMember?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }

    pendingRemove?.let { member ->
        var revokeInvitations by remember(member.user.id) { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text("Remove member?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Remove ${member.user.displayName} from ${state.tripTitle}? Their offline copies will be cleared on their next successful sync.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = revokeInvitations, onCheckedChange = { revokeInvitations = it })
                        Text("Revoke all current trip-join links")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRemove = null
                    onRemoveMember(member.user.id, revokeInvitations)
                }) { Text("Remove", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { pendingRemove = null }) { Text("Cancel") } },
        )
    }

    pendingTransfer?.let { member ->
        ConfirmDestructiveDialog(
            title = "Transfer ownership?",
            body = "Make ${member.user.displayName} (@${member.user.username}) the owner of \"${state.tripTitle}\"? You will become an editor on this trip.",
            confirmLabel = "Transfer",
            onConfirm = {
                pendingTransfer = null
                onTransferOwnership(member.user.id)
            },
            onDismiss = { pendingTransfer = null },
        )
    }

    if (confirmLeave) {
        ConfirmDestructiveDialog(
            title = "Leave trip?",
            body = "Leave \"${state.tripTitle}\"? This trip will be removed from this device and you will need a new invite link to join again.",
            confirmLabel = "Leave trip",
            onConfirm = {
                confirmLeave = false
                onLeaveTrip()
            },
            onDismiss = { confirmLeave = false },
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.myRole.isOwner) "Share & members" else "Trip members",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.primaryText,
                    )
                    Text(
                        text = "${state.tripTitle} · Your role: ${state.myRole.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                TextButton(
                    onClick = onRefresh,
                    enabled = isOnline && !state.isLoading && !state.isSubmitting,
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

            if (!isOnline) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, colors.divider),
                ) {
                    Text(
                        text = "Connect to the server to view or update trip membership.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                    )
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.errorContainer,
                    border = BorderStroke(1.dp, colors.error.copy(alpha = 0.35f)),
                ) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                    )
                }
            }

            if (state.myRole.isOwner && isOnline) {
                val createdInvite = state.createdInvitation
                val fullInviteUrl = createdInvite?.let { invite ->
                    "${serverUrl.trimEnd('/')}${invite.invitePath}"
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, colors.divider),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Share invite link",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.primaryText,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TripCollaboratorRole.entries.forEach { role ->
                                val selected = state.inviteRole == role
                                Surface(
                                    shape = CircleShape,
                                    color = if (selected) colors.action else colors.surface,
                                    border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clickable { onSelectInviteRole(role) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 10.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = role.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (selected) colors.onAction else colors.primaryText,
                                        )
                                    }
                                }
                            }
                        }

                        if (fullInviteUrl != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.divider),
                            ) {
                                Text(
                                    text = fullInviteUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IllucActionButton(
                                    secondary = true,
                                    onClick = {
                                        clipboard.setText(AnnotatedString(fullInviteUrl))
                                        onCopiedFeedback("Invite link copied.")
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy link")
                                }
                                IllucActionButton(
                                    onClick = {
                                        val shareText = "Join my \"${state.tripTitle}\" trip on Illuc: $fullInviteUrl"
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, shareText)
                                        }
                                        context.startActivity(Intent.createChooser(sendIntent, "Share trip invite link"))
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share")
                                }
                            }
                        } else {
                            IllucActionButton(
                                onClick = onCreateInviteLink,
                                enabled = !state.isSubmitting,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (state.isSubmitting) "Creating link..." else "Create invite link")
                            }
                        }

                        Text(
                            text = "Existing Illuc users can open this link to join as ${state.inviteRole.label.lowercase()}. It does not allow new account registration; create account invites from global Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )

                        if (state.invitations.isNotEmpty()) {
                            HorizontalDivider(color = colors.divider)
                            Text(
                                text = "Active links (${state.invitations.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.primaryText,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.invitations.forEach { invite ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${invite.role.label} link",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = colors.primaryText,
                                            )
                                            Text(
                                                text = "${invite.usesCount} ${if (invite.usesCount == 1) "join" else "joins"}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.secondaryText,
                                            )
                                        }
                                        TextButton(
                                            onClick = { onRevokeInviteLink(invite.id) },
                                            enabled = !state.isSubmitting,
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                                        ) {
                                            Text("Revoke", color = colors.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.divider)

            Text(
                text = "People with access",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryText,
            )

            if (state.isLoading && state.members.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Loading members...",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            } else if (state.members.isEmpty()) {
                Text(
                    text = "No member details loaded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.members.forEach { member ->
                        val isSelf = member.user.id == currentUserId
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.canvas,
                            border = BorderStroke(
                                1.dp,
                                if (member.role == TripRole.OWNER) colors.action.copy(alpha = 0.45f) else colors.divider,
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Group,
                                            contentDescription = null,
                                            tint = if (member.role == TripRole.OWNER) colors.action else colors.secondaryText,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Column {
                                            Text(
                                                text = buildString {
                                                    append(member.user.displayName)
                                                    if (isSelf) append(" (you)")
                                                },
                                                style = MaterialTheme.typography.labelLarge,
                                                color = colors.primaryText,
                                            )
                                            Text(
                                                text = "@${member.user.username}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.secondaryText,
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = if (member.role == TripRole.OWNER) colors.selected else colors.surface,
                                        border = BorderStroke(1.dp, colors.divider),
                                    ) {
                                        Text(
                                            text = member.role.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.primaryText,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }

                                if (state.myRole.isOwner && isOnline && member.role != TripRole.OWNER) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        val nextRole = if (member.role == TripRole.EDITOR) {
                                            TripCollaboratorRole.VIEWER
                                        } else {
                                            TripCollaboratorRole.EDITOR
                                        }
                                        IllucActionButton(
                                            secondary = true,
                                            onClick = { onChangeRole(member.user.id, nextRole) },
                                            enabled = !state.isSubmitting,
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                                        ) {
                                            Text("Make ${nextRole.label.lowercase()}")
                                        }
                                        TextButton(
                                            onClick = { pendingTransfer = member },
                                            enabled = !state.isSubmitting,
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                                        ) {
                                            Text("Make owner")
                                        }
                                        TextButton(
                                            onClick = { pendingRemove = member },
                                            enabled = !state.isSubmitting,
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                                        ) {
                                            Text("Remove", color = colors.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!state.myRole.isOwner) {
                Button(
                    onClick = { confirmLeave = true },
                    enabled = isOnline && !state.isSubmitting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.error,
                        contentColor = if (colors.isDark) colors.canvas else Color.White,
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ExitToApp, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Leave trip")
                }
            }
        }
    }
}
