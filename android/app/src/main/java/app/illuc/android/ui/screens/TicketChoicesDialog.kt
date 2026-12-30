package app.illuc.android.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TripMember
import app.illuc.android.util.FeaturedTicketItem

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TicketChoicesDialog(
    choices: List<FeaturedTicketItem>,
    members: List<TripMember>,
    isOnline: Boolean,
    onSelect: (FeaturedTicketItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val names = members.associate { it.user.id to it.user.displayName }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose ticket") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { choice ->
                    val state = choice.ticketState
                    val holders = state.ticket.holderIds.map { names[it] ?: "Traveler" }.joinToString(", ")
                    val event = choice.stop?.title ?: choice.booking.title
                    val source = when {
                        state.ticket.isIssuerOnly -> "Issuer link"
                        state.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE -> "Available offline"
                        else -> "Original file"
                    }
                    TextButton(
                        enabled = isOnline || state.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE,
                        onClick = { onSelect(choice) },
                    ) { Text(listOf(state.ticket.label, holders, event, source).filter { it.isNotBlank() }.joinToString(" · ")) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
