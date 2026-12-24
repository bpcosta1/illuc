package app.illuc.android.ui.screens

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
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.UserSummary
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.GlassActionButton
import app.illuc.android.ui.components.IllucLabeledTextField
import app.illuc.android.ui.state.TripMembersSheetUiState
import app.illuc.android.ui.theme.LocalIllucColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TripMembersSheet(
    state: TripMembersSheetUiState,
    currentUserId: String,
    isOnline: Boolean,
    onRefresh: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectCandidate: (UserSummary) -> Unit,
    onSelectAddRole: (TripCollaboratorRole) -> Unit,
    onAddMember: () -> Unit,
    onChangeRole: (userId: String, role: TripCollaboratorRole) -> Unit,
    onRemoveMember: (userId: String) -> Unit,
    onTransferOwnership: (userId: String) -> Unit,
    onLeaveTrip: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var pendingRemove by remember { mutableStateOf<TripMember?>(null) }
    var pendingTransfer by remember { mutableStateOf<TripMember?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }

    pendingRemove?.let { member ->
        ConfirmDestructiveDialog(
            title = "Remove member?",
            body = "Remove ${member.user.displayName} (@${member.user.username}) from \"${state.tripTitle}\"? Their saved offline copy will be cleared on their next sync.",
            confirmLabel = "Remove",
            onConfirm = {
                pendingRemove = null
                onRemoveMember(member.user.id)
            },
            onDismiss = { pendingRemove = null },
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
            body = "Leave \"${state.tripTitle}\"? This trip will be removed from this device and you will need to be re-invited to view it again.",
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
                val existingIds = remember(state.members) { state.members.mapTo(mutableSetOf()) { it.user.id } }
                val candidates = remember(state.searchResults, existingIds) {
                    state.searchResults.filterNot { it.id in existingIds }.take(6)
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
                            text = "Add existing user",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.primaryText,
                        )
                        IllucLabeledTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchQueryChange,
                            label = "Username or name",
                            placeholder = { Text("Search people on this server") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (candidates.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                candidates.forEach { user ->
                                    val selected = state.addUsername.equals(user.username, ignoreCase = true)
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) colors.action else colors.surface,
                                        border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 40.dp)
                                            .clickable { onSelectCandidate(user) },
                                    ) {
                                        Text(
                                            text = "${user.displayName} (@${user.username})",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) colors.onAction else colors.primaryText,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TripCollaboratorRole.entries.forEach { role ->
                                val selected = state.addRole == role
                                Surface(
                                    shape = CircleShape,
                                    color = if (selected) colors.action else colors.surface,
                                    border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clickable { onSelectAddRole(role) },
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

                        GlassActionButton(
                            onClick = onAddMember,
                            enabled = !state.isSubmitting && state.addUsername.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (state.isSubmitting) "Adding..." else "Add to trip")
                        }

                        Text(
                            text = "Need to invite someone without an account? Create an invite link from the web app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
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
                                        GlassActionButton(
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
