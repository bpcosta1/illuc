package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.destructiveColor
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingDetailSheet(
    booking: TripBooking,
    snapshot: TripSnapshot,
    tickets: List<TicketWithOfflineState>,
    members: List<TripMember>,
    currentUserId: String,
    currentUserDisplayName: String,
    canEdit: Boolean,
    isOnline: Boolean,
    onJumpToStop: (ItineraryStop) -> Unit,
    onEditBooking: () -> Unit,
    onDeleteBooking: () -> Unit,
    onArchiveUnavailableTickets: () -> Unit,
    onAddTicket: () -> Unit,
    onOpenTicket: (TicketWithOfflineState) -> Unit,
    onDownloadTicket: (Ticket) -> Unit,
    onRemoveLocalTicket: (Ticket) -> Unit,
    onEditTicket: (Ticket) -> Unit,
    onDeleteTicket: (Ticket) -> Unit,
    onCopiedFeedback: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    val stopsById = remember(snapshot) { snapshot.allStops.associateBy { it.id } }
    val linkedStops = remember(booking.stopIds, stopsById) { booking.stopIds.mapNotNull { stopsById[it] } }
    val linkedStays = snapshot.stays.filter { it.id in booking.stayIds }
    val linkedJourneys = snapshot.transports.filter { it.id in booking.transportIds }
    val membersById = remember(members) { members.associateBy { it.user.id } }
    var confirmArchive by remember { mutableStateOf(false) }
    if (confirmArchive) {
        ConfirmDestructiveDialog(
            title = "Delete unavailable uploads?",
            body = "Permanently remove uploads from former members and viewers on this booking. Its itinerary links stay in place.",
            confirmLabel = "Delete uploads",
            onConfirm = { confirmArchive = false; onArchiveUnavailableTickets() },
            onDismiss = { confirmArchive = false },
        )
    }
    var confirmDeleteBooking by remember { mutableStateOf(false) }
    var pendingDeleteTicket by remember { mutableStateOf<Ticket?>(null) }

    fun displayNameFor(userId: String): String =
        membersById[userId]?.user?.displayName
            ?: if (userId == currentUserId && currentUserDisplayName.isNotBlank()) currentUserDisplayName else "Member"

    if (confirmDeleteBooking) {
        ConfirmDestructiveDialog(
            title = "Delete booking?",
            body = "Delete \"${booking.title}\"? Linked itinerary stops will remain on your schedule.",
            confirmLabel = "Delete booking",
            onConfirm = {
                confirmDeleteBooking = false
                onDismiss()
                onDeleteBooking()
            },
            onDismiss = { confirmDeleteBooking = false },
        )
    }

    pendingDeleteTicket?.let { ticket ->
        ConfirmDestructiveDialog(
            title = "Delete ticket?",
            body = "Remove \"${ticket.label}\" from this booking and delete its cached copy on this phone?",
            confirmLabel = "Delete ticket",
            onConfirm = {
                pendingDeleteTicket = null
                onDeleteTicket(ticket)
            },
            onDismiss = { pendingDeleteTicket = null },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(46.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = bookingCategoryIcon(booking.category, booking.title),
                            contentDescription = null,
                            tint = colors.primaryText,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(booking.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    val meta = listOfNotNull(
                        booking.category.label,
                        booking.provider?.takeIf { it.isNotBlank() },
                        DateTimeFormatting.formatBookingDateRange(booking.start, booking.end),
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                }
            }

            if (!booking.referenceCode.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Booking reference (shared with trip)", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                            Text(
                                text = booking.referenceCode,
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        IconButton(
                            onClick = {
                                copyTextToClipboard(context, "Booking reference", booking.referenceCode)
                                onCopiedFeedback("Booking reference copied.")
                            },
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy reference")
                        }
                    }
                }
            }

            if (!booking.url.isNullOrBlank()) {
                TextButton(
                    onClick = { openExternalWebUrl(context, booking.url) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open booking link", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (!booking.notes.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.canvas,
                    border = BorderStroke(1.dp, colors.divider),
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Notes", style = MaterialTheme.typography.labelMedium, color = colors.secondaryText)
                        Text(booking.notes, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Linked itinerary stops + discrepancy warnings
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Linked events",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (canEdit && isOnline) {
                        TextButton(onClick = { onDismiss(); onEditBooking() }) {
                            Text("Edit links")
                        }
                    }
                }
                if (linkedStops.isEmpty() && linkedStays.isEmpty() && linkedJourneys.isEmpty()) {
                    Text(
                        text = "No linked events yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                } else {
                    linkedStays.forEach { stay -> Text("Stay · ${stay.title}", style = MaterialTheme.typography.bodyMedium) }
                    linkedJourneys.forEach { journey ->
                        Text("Transportation · ${journey.title}", style = MaterialTheme.typography.bodyMedium)
                    }
                    val sortedLinkedStops = remember(linkedStops) {
                        linkedStops.sortedWith(
                            compareBy<ItineraryStop>(
                                { it.dayDate },
                                { it.start?.time ?: "99:99" },
                                { it.position },
                            ),
                        )
                    }
                    sortedLinkedStops.forEachIndexed { index, stop ->
                        val legLabel = when {
                            sortedLinkedStops.size == 2 && index == 0 -> "Outbound"
                            sortedLinkedStops.size == 2 && index == 1 -> "Return"
                            sortedLinkedStops.size > 2 -> "Leg ${index + 1} of ${sortedLinkedStops.size}"
                            else -> null
                        }
                        val stopSchedule = DateTimeFormatting.formatStopTimeRange(
                            stop.dayDate,
                            stop.start,
                            stop.end,
                            snapshot.trip.homeTimeZone,
                        )
                        val stopWhen = listOfNotNull(
                            legLabel,
                            DateTimeFormatting.formatMapDayPill(stop.dayDate),
                            stopSchedule?.primary,
                            DateTimeFormatting.shortZoneLabel(stop.start?.timeZone ?: snapshot.trip.homeTimeZone),
                        ).joinToString(" · ")
                        val discrepancy = TripPlanningLogic.bookingTimeDiscrepancy(booking, stop)
                        Surface(
                            onClick = { onDismiss(); onJumpToStop(stop) },
                            shape = RoundedCornerShape(14.dp),
                            color = colors.canvas,
                            border = BorderStroke(1.dp, colors.divider),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(stop.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = stopWhen,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.secondaryText,
                                )
                                if (discrepancy != null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Rounded.WarningAmber, null, Modifier.size(15.dp), tint = destructiveColor)
                                        Text(discrepancy, style = MaterialTheme.typography.bodySmall, color = destructiveColor)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.divider)

            // Private tickets section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Tickets & passes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Only tickets shared with you appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                if (canEdit && isOnline) {
                    TextButton(onClick = { onDismiss(); onAddTicket() }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add ticket")
                    }
                }
            }

            if (snapshot.trip.role.isOwner && isOnline) {
                TextButton(onClick = { confirmArchive = true }) { Text("Delete unavailable uploads") }
            }

            if (tickets.isEmpty()) {
                Text(
                    text = "No tickets attached that you have access to. A booking reference alone is not a boarding pass.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            } else {
                tickets.forEach { state ->
                    val ticket = state.ticket
                    val isUploader = currentUserId.isNotBlank() && ticket.uploaderId == currentUserId
                    val holdersText = ticket.holderIds.map(::displayNameFor).ifEmpty { listOf("Unassigned") }.joinToString(", ")
                    val recipientsText = (ticket.recipientIds + ticket.uploaderId).distinct().map(::displayNameFor).joinToString(", ")
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.canvas,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(ticket.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                TicketOfflineBadge(state.offlineStatus)
                            }
                            Text(
                                text = "Holder: $holdersText",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText,
                            )
                            val eventTitle = when {
                                ticket.stayId != null -> snapshot.stays.firstOrNull { it.id == ticket.stayId }?.title
                                ticket.transportId != null -> snapshot.transports.firstOrNull { it.id == ticket.transportId }?.let { journey ->
                                    val segment = journey.segments.firstOrNull { it.id == ticket.transportSegmentId }
                                    if (segment == null) journey.title else "${journey.title} · Segment ${segment.position + 1}"
                                }
                                else -> stopsById[ticket.stopId]?.title
                            }
                            eventTitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Lock, null, Modifier.size(13.dp), tint = colors.secondaryText)
                                Text(
                                    text = "Can open: $recipientsText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                            state.errorMessage?.let { err ->
                                Text(err, style = MaterialTheme.typography.bodySmall, color = destructiveColor)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when {
                                    ticket.isIssuerOnly -> {
                                        IllucActionButton(
                                            onClick = { ticket.url?.let { openExternalWebUrl(context, it) } },
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Open in issuer app")
                                        }
                                    }
                                    state.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE -> {
                                        IllucActionButton(onClick = { onOpenTicket(state) }) {
                                            Icon(Icons.Rounded.ConfirmationNumber, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Open ticket")
                                        }
                                        TextButton(onClick = { onRemoveLocalTicket(ticket) }) {
                                            Text("Remove offline copy")
                                        }
                                    }
                                    state.offlineStatus == TicketOfflineStatus.DOWNLOADING -> {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                            Text("Downloading...", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    else -> {
                                        IllucActionButton(
                                            enabled = isOnline,
                                            onClick = { onDownloadTicket(ticket) },
                                        ) {
                                            Icon(Icons.Rounded.CloudDownload, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (state.offlineStatus == TicketOfflineStatus.OUTDATED) "Update offline copy" else "Download offline")
                                        }
                                    }
                                }
                                if (isUploader && isOnline) {
                                    if (canEdit) TextButton(onClick = { onDismiss(); onEditTicket(ticket) }) {
                                        Text("Edit & sharing")
                                    }
                                    TextButton(onClick = { pendingDeleteTicket = ticket }) {
                                        Text("Delete", color = destructiveColor)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (canEdit) {
                HorizontalDivider(color = colors.divider)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        enabled = isOnline && tickets.isEmpty(),
                        onClick = { confirmDeleteBooking = true },
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp), tint = if (tickets.isEmpty()) destructiveColor else colors.secondaryText)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (tickets.isEmpty()) "Delete booking" else "Remove tickets first",
                            color = if (tickets.isEmpty()) destructiveColor else colors.secondaryText,
                        )
                    }
                    IllucActionButton(
                        secondary = true,
                        enabled = isOnline,
                        onClick = { onDismiss(); onEditBooking() },
                    ) {
                        Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit booking")
                    }
                }
            }
        }
    }
}
