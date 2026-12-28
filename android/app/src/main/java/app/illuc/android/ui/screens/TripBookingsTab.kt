package app.illuc.android.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.FeaturedTicketItem
import app.illuc.android.util.TripPlanningLogic
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.delay

enum class BookingsFilter(val label: String) {
    ALL("All"),
    MINE("Mine"),
}

@Composable
internal fun TripBookingsTab(
    snapshot: TripSnapshot,
    tickets: List<TicketWithOfflineState>,
    members: List<TripMember>,
    currentUserId: String,
    currentUserDisplayName: String,
    activeFilter: BookingsFilter,
    canEdit: Boolean,
    isOnline: Boolean,
    ticketsError: String?,
    listState: LazyListState,
    bottomInset: Dp,
    menuBackdrop: MenuBackdrop,
    onSelectFilter: (BookingsFilter) -> Unit,
    addHandlers: BookingAddHandlers,
    onStay: (TripStay) -> Unit,
    onTransport: (TripTransport) -> Unit,
    onOpenBookingDetail: (TripBooking) -> Unit,
    onOpenTicket: (TripBooking, TicketWithOfflineState) -> Unit,
    onDownloadTicket: (String) -> Unit,
    onCopiedFeedback: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    topInset: Dp = 0.dp,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    val context = LocalContext.current
    val today = remember { LocalDate.now() }
    val allBookings = remember(snapshot) { TripPlanningLogic.effectiveBookingsForTrip(snapshot) }
    val stopsById = remember(snapshot) { snapshot.allStops.associateBy { it.id } }
    val ticketsByBookingId = remember(tickets) { tickets.groupBy { it.ticket.bookingId } }
    val membersById = remember(members) { members.associateBy { it.user.id } }
    var pastExpanded by rememberSaveable { mutableStateOf(false) }
    var addMenuOpen by remember { mutableStateOf(false) }

    val showMineFilter = remember(tickets, members, currentUserId, snapshot.trip.memberCount, allBookings.size) {
        BookingsTimeline.shouldOfferMineFilter(
            tickets = tickets,
            members = members,
            currentUserId = currentUserId,
            tripMemberCount = snapshot.trip.memberCount,
            totalBookings = allBookings.size,
        )
    }
    val effectiveFilter = if (showMineFilter) activeFilter else BookingsFilter.ALL

    val filteredBookings = remember(allBookings, ticketsByBookingId, effectiveFilter, currentUserId) {
        allBookings.filter { booking ->
            when (effectiveFilter) {
                BookingsFilter.ALL -> true
                BookingsFilter.MINE -> ticketsByBookingId[booking.id].orEmpty().any {
                    TripPlanningLogic.isTicketForUser(it.ticket, currentUserId)
                }
            }
        }
    }

    val (pastEvents, upcomingEvents) = remember(filteredBookings, stopsById, snapshot.trip.homeTimeZone, today) {
        BookingsTimeline.buildEvents(
            bookings = filteredBookings,
            stopsById = stopsById,
            tripHomeTimeZone = snapshot.trip.homeTimeZone,
            today = today,
        )
    }

    var ticketClock by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            ticketClock = Instant.now()
        }
    }
    val featuredTickets = remember(snapshot, tickets, currentUserId, filteredBookings, ticketClock) {
        val bookingIds = filteredBookings.mapTo(mutableSetOf()) { it.id }
        TripPlanningLogic.selectRelevantTickets(
            snapshot = snapshot,
            tickets = tickets.filter { it.ticket.bookingId in bookingIds },
            currentUserId = currentUserId,
            now = ticketClock,
        )
    }
    val inlineNextPassEventId = remember(upcomingEvents, pastEvents, featuredTickets) {
        BookingsTimeline.findInlineNextPassEventId(upcomingEvents + pastEvents, featuredTickets)
    }

    var choosingTicket by remember { mutableStateOf(false) }
    if (choosingTicket && featuredTickets.isNotEmpty()) {
        TicketChoicesDialog(
            choices = featuredTickets,
            members = members,
            isOnline = isOnline,
            onSelect = { item ->
                choosingTicket = false
                onOpenTicket(item.booking, item.ticketState)
            },
            onDismiss = { choosingTicket = false },
        )
    }

    fun holderSummary(ids: List<String>): String {
        val names = ids.mapNotNull { id ->
            membersById[id]?.user?.displayName
                ?: if (id == currentUserId && currentUserDisplayName.isNotBlank()) currentUserDisplayName else null
        }
        return if (names.isNotEmpty()) {
            names.joinToString(", ")
        } else {
            currentUserDisplayName.ifBlank { "My pass" }
        }
    }

    fun triggerPassAction(item: FeaturedTicketItem) {
        val st = item.ticketState
        when {
            st.ticket.isIssuerOnly -> st.ticket.url?.let { openExternalWebUrl(context, it) }
            st.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE -> onOpenTicket(item.booking, st)
            else -> onDownloadTicket(st.ticket.id)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topInset + 6.dp, bottom = bottomInset + 24.dp),
    ) {
        if (showMineFilter || canEdit) {
            item(key = "bookings_toolbar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (showMineFilter) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BookingsFilter.entries.forEach { filter ->
                                val active = effectiveFilter == filter
                                val pillBg by animateColorAsState(
                                    targetValue = if (active) colors.action else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                                    label = "Booking filter bg",
                                )
                                val pillInk by animateColorAsState(
                                    targetValue = if (active) colors.onAction else colors.primaryText,
                                    animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                                    label = "Booking filter ink",
                                )
                                Surface(
                                    onClick = { onSelectFilter(filter) },
                                    shape = CircleShape,
                                    color = pillBg,
                                    contentColor = pillInk,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 44.dp)
                                        .semantics { selected = active },
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = filter.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    if (canEdit) {
                        Box {
                            IllucActionButton(
                                onClick = { addMenuOpen = true },
                                contentPadding = PaddingValues(horizontal = 15.dp, vertical = 10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Add", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            }
                            ActionMenu(addMenuOpen, menuBackdrop, { addMenuOpen = false }) {
                                BookingAddOption.entries.forEach { option ->
                                    val icon = when (option) {
                                        BookingAddOption.RESERVATION -> Icons.AutoMirrored.Rounded.ReceiptLong
                                        BookingAddOption.STAY -> Icons.Rounded.Bed
                                        BookingAddOption.TRANSPORTATION -> Icons.Rounded.Flight
                                        BookingAddOption.FILE_LINK -> Icons.Outlined.ConfirmationNumber
                                    }
                                    MenuAction(option.label, icon) {
                                        addMenuOpen = false
                                        dispatchBookingAddOption(option, addHandlers)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (canEdit && snapshot.snapshotVersion >= 2) {
            item(key = "add_trip_events") {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                }
            }
        }
        if (activeFilter == BookingsFilter.ALL || activeFilter == BookingsFilter.STAYS) {
            snapshot.stays.forEach { stay ->
                item(key = "booking_stay_${stay.id}") { StayEventRow(stay, onStay) }
            }
        }
        if (activeFilter == BookingsFilter.ALL || activeFilter == BookingsFilter.TRANSPORT) {
            snapshot.transports.forEach { journey ->
                item(key = "booking_journey_${journey.id}") { JourneyEventRow(journey, onTransport) }
            }
        }

        if (!ticketsError.isNullOrBlank()) {
            item(key = "tickets_error") {
                Text(
                    text = ticketsError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }

        if (upcomingEvents.isEmpty() && pastEvents.isEmpty()) {
            item(key = "bookings_empty") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (effectiveFilter == BookingsFilter.MINE) "No passes shared with you yet" else "No bookings yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (effectiveFilter == BookingsFilter.MINE) {
                                "Switch to All to see shared confirmations, or add your own file or link."
                            } else {
                                "Keep reservations, stays, transportation confirmations, and files or links together in chronological order."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        if (effectiveFilter == BookingsFilter.MINE) {
                            TextButton(onClick = { onSelectFilter(BookingsFilter.ALL) }) {
                                Text("Show all")
                            }
                        }
                    }
                }
            }
        } else {
            items(upcomingEvents, key = { it.id }) { event ->
                val bookingTickets = ticketsByBookingId[event.booking.id].orEmpty()
                val hasDiscrepancy = event.stop != null &&
                    TripPlanningLogic.bookingTimeDiscrepancy(event.booking, event.stop) != null
                val inlinePasses = if (event.id == inlineNextPassEventId) featuredTickets else emptyList()

                BookingTimelineRow(
                    event = event,
                    today = today,
                    ticketCount = bookingTickets.size,
                    offlineReadyCount = bookingTickets.count { it.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE },
                    hasDiscrepancy = hasDiscrepancy,
                    inlineNextPasses = inlinePasses,
                    holderSummary = ::holderSummary,
                    isOnline = isOnline,
                    onOpenDetail = { onOpenBookingDetail(event.booking) },
                    onOpenNextPass = {
                        if (inlinePasses.size > 1) choosingTicket = true
                        else inlinePasses.singleOrNull()?.let(::triggerPassAction)
                    },
                    onCopiedReference = { code ->
                        copyTextToClipboard(context, "Booking reference", code)
                        onCopiedFeedback("Booking reference copied.")
                    },
                )
            }
        }

        if (pastEvents.isNotEmpty()) {
            item(key = "past_bookings_toggle") {
                val chevronRotation by animateFloatAsState(
                    targetValue = if (pastExpanded) 180f else 0f,
                    animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.contentTween(),
                    label = "Past bookings chevron",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable { pastExpanded = !pastExpanded }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Past bookings",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.secondaryText,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (pastExpanded) "Collapse past bookings" else "Expand past bookings",
                        tint = colors.secondaryText,
                        modifier = Modifier.rotate(chevronRotation),
                    )
                }
            }
            if (pastExpanded) {
                items(pastEvents, key = { "past_${it.id}" }) { event ->
                    val bookingTickets = ticketsByBookingId[event.booking.id].orEmpty()
                    val inlinePasses = if (event.id == inlineNextPassEventId) featuredTickets else emptyList()
                    Box(modifier = if (reducedMotion) Modifier else Modifier.animateItem()) {
                        BookingTimelineRow(
                            event = event,
                            today = today,
                            ticketCount = bookingTickets.size,
                            offlineReadyCount = bookingTickets.count { it.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE },
                            hasDiscrepancy = false,
                            inlineNextPasses = inlinePasses,
                            holderSummary = ::holderSummary,
                            isOnline = isOnline,
                            onOpenDetail = { onOpenBookingDetail(event.booking) },
                            onOpenNextPass = {
                                if (inlinePasses.size > 1) choosingTicket = true
                                else inlinePasses.singleOrNull()?.let(::triggerPassAction)
                            },
                            onCopiedReference = { code ->
                                copyTextToClipboard(context, "Booking reference", code)
                                onCopiedFeedback("Booking reference copied.")
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BookingTimelineRow(
    event: BookingTimelineEvent,
    today: LocalDate,
    ticketCount: Int,
    offlineReadyCount: Int,
    hasDiscrepancy: Boolean,
    inlineNextPasses: List<FeaturedTicketItem>,
    holderSummary: (List<String>) -> String,
    isOnline: Boolean,
    onOpenDetail: () -> Unit,
    onOpenNextPass: () -> Unit,
    onCopiedReference: (String) -> Unit,
) {
    val colors = LocalIllucColors.current
    val booking = event.booking
    val dateLabel = remember(event.localDate, today) {
        val parsed = DateTimeFormatting.parseLocalDate(event.localDate)
        when {
            parsed == null -> "Date not set"
            parsed == today -> "Today"
            else -> DateTimeFormatting.formatMapDayPill(event.localDate!!)
        }
    }
    val whenLine = listOfNotNull(
        event.legLabel,
        dateLabel,
        event.localTimeRange,
        event.localTimeZone,
    ).joinToString(" · ")

    val providerLine = listOfNotNull(
        booking.provider?.takeIf { it.isNotBlank() },
        booking.title.takeIf { event.legLabel != null && it != event.title },
    ).joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onOpenDetail)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.surface,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = bookingCategoryIcon(booking.category, event.title),
                        contentDescription = null,
                        tint = colors.primaryText,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = colors.primaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = whenLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (providerLine.isNotBlank()) {
                    Text(
                        text = providerLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val secondaryMeta = when {
                    ticketCount > 0 && offlineReadyCount == ticketCount -> "$ticketCount offline ${if (ticketCount == 1) "pass" else "passes"}"
                    ticketCount > 0 -> "$ticketCount ${if (ticketCount == 1) "pass" else "passes"}"
                    else -> ""
                }
                if (secondaryMeta.isNotBlank() || hasDiscrepancy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (hasDiscrepancy) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = "Time mismatch", modifier = Modifier.size(14.dp), tint = colors.primaryText)
                        }
                        Text(
                            text = if (hasDiscrepancy && secondaryMeta.isBlank()) "Schedule mismatch with plan" else secondaryMeta,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Open booking details",
                tint = colors.secondaryText,
                modifier = Modifier.size(22.dp),
            )
        }

        booking.referenceCode?.takeIf { it.isNotBlank() }?.let { code ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(12.dp))
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = code,
                    modifier = Modifier.weight(1f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(
                    onClick = { onCopiedReference(code) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy")
                }
            }
        }

        if (inlineNextPasses.isNotEmpty()) {
            HorizontalDivider(color = colors.divider)
            InlineNextPassStrip(
                passes = inlineNextPasses,
                holderSummary = holderSummary,
                isOnline = isOnline,
                onAction = onOpenNextPass,
            )
        }
    }
}

@Composable
private fun InlineNextPassStrip(
    passes: List<FeaturedTicketItem>,
    holderSummary: (List<String>) -> String,
    isOnline: Boolean,
    onAction: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val lead = passes.first()
    val ticket = lead.ticketState.ticket
    val status = lead.ticketState.offlineStatus

    val statusText = when {
        passes.size > 1 -> "${passes.size} passes ready"
        status == TicketOfflineStatus.AVAILABLE_OFFLINE -> "Available offline"
        status == TicketOfflineStatus.NOT_DOWNLOADED -> "Not downloaded"
        status == TicketOfflineStatus.OUTDATED -> "Update available"
        status == TicketOfflineStatus.ISSUER_ONLY -> if (isOnline) "Issuer link · online" else "Issuer link · offline"
        status == TicketOfflineStatus.DOWNLOADING -> "Downloading..."
        else -> "Retry download"
    }

    val buttonLabel = when {
        passes.size > 1 -> "Choose pass"
        ticket.isIssuerOnly -> if (isOnline) "Open issuer link" else "Offline"
        status == TicketOfflineStatus.AVAILABLE_OFFLINE -> "Open pass"
        status == TicketOfflineStatus.DOWNLOADING -> "Downloading..."
        else -> "Download pass"
    }

    val buttonEnabled = passes.size > 1 ||
        (ticket.isIssuerOnly && isOnline) ||
        status == TicketOfflineStatus.AVAILABLE_OFFLINE ||
        (isOnline && status != TicketOfflineStatus.DOWNLOADING)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.divider),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ConfirmationNumber,
                        contentDescription = null,
                        tint = colors.primaryText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Next pass",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.primaryText,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (passes.size == 1 && status == TicketOfflineStatus.AVAILABLE_OFFLINE) {
                        Icon(Icons.Rounded.Check, null, tint = colors.primaryText, modifier = Modifier.size(14.dp))
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.secondaryText,
                    )
                }
            }
            Text(
                text = if (passes.size > 1) {
                    "${lead.ticketState.ticket.label} and ${passes.size - 1} more"
                } else {
                    listOfNotNull(
                        ticket.label.takeIf { it.isNotBlank() },
                        holderSummary(ticket.holderIds),
                    ).joinToString(" · ")
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            IllucActionButton(
                onClick = { if (buttonEnabled) onAction() },
                enabled = buttonEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = when {
                        passes.size > 1 -> Icons.Outlined.ConfirmationNumber
                        ticket.isIssuerOnly -> Icons.AutoMirrored.Rounded.OpenInNew
                        status == TicketOfflineStatus.AVAILABLE_OFFLINE -> Icons.Outlined.ConfirmationNumber
                        else -> Icons.Rounded.CloudDownload
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(buttonLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
