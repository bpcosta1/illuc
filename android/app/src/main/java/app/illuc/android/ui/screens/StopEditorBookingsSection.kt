package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.ui.state.StopDraft
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

@Composable
internal fun StopEditorBookingsSection(
    linkedBookingIds: Set<String>,
    tripBookings: List<TripBooking>,
    tripTickets: List<TicketWithOfflineState>,
    isOnline: Boolean,
    onCreateNewTicket: () -> Unit,
    onUpdateDraft: ((StopDraft) -> StopDraft) -> Unit,
) {
    val colors = LocalIllucColors.current
    val ticketLabelsByBookingId = remember(tripTickets) {
        tripTickets.groupBy { it.ticket.bookingId }.mapValues { (_, list) ->
            list.mapNotNull { it.ticket.label.trim().takeIf { l -> l.isNotEmpty() } }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Link ticket",
            style = MaterialTheme.typography.titleMedium,
            color = colors.primaryText,
        )
        if (isOnline) {
            TextButton(
                onClick = onCreateNewTicket,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("New ticket")
            }
        }
    }

    if (tripBookings.isEmpty()) {
        Text(
            text = "No trip tickets yet. Upload tickets in Tickets or tap New ticket to associate one with this stop.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tripBookings.forEach { booking ->
                val linked = booking.id in linkedBookingIds
                val ticketLabels = ticketLabelsByBookingId[booking.id].orEmpty()
                val ticketSummary = when {
                    ticketLabels.isEmpty() -> null
                    ticketLabels.size == 1 -> "Ticket: ${ticketLabels.first()}"
                    else -> "${ticketLabels.size} tickets (${ticketLabels.take(2).joinToString(", ")}${if (ticketLabels.size > 2) "..." else ""})"
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, if (linked) colors.action else colors.divider),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdateDraft { prev ->
                                val next = if (linked) prev.linkedBookingIds - booking.id else prev.linkedBookingIds + booking.id
                                prev.copy(linkedBookingIds = next)
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = linked,
                            onCheckedChange = { checked ->
                                onUpdateDraft { prev ->
                                    val next = if (checked) prev.linkedBookingIds + booking.id else prev.linkedBookingIds - booking.id
                                    prev.copy(linkedBookingIds = next)
                                }
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = booking.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = colors.primaryText,
                            )
                            val subtitle = listOfNotNull(
                                ticketSummary,
                                booking.provider?.takeIf { it.isNotBlank() },
                                booking.referenceCode?.takeIf { it.isNotBlank() },
                                DateTimeFormatting.formatBookingDateRange(booking.start, booking.end),
                            ).joinToString(" · ")
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
