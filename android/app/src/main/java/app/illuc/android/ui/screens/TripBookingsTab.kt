package app.illuc.android.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.data.model.BookingCategory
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
import java.time.Instant
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import app.illuc.android.util.TripPlanningLogic
import java.time.LocalDate

enum class BookingsFilter(val label: String) {
    ALL("All"),
    MINE("Mine"),
    TRANSPORT("Transport"),
    STAYS("Stays"),
    ACTIVITIES("Activities"),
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
    onAddBooking: () -> Unit,
    onAddQuickTicket: () -> Unit,
    onAddTransport: () -> Unit,
    onAddStay: () -> Unit,
    onStay: (TripStay) -> Unit,
    onTransport: (TripTransport) -> Unit,
    onOpenBookingDetail: (TripBooking) -> Unit,
    onOpenTicket: (TripBooking, TicketWithOfflineState) -> Unit,
    onDownloadTicket: (String) -> Unit,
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

    val filteredBookings = remember(allBookings, ticketsByBookingId, activeFilter, currentUserId) {
        allBookings.filter { booking ->
            when (activeFilter) {
                BookingsFilter.ALL -> true
                BookingsFilter.MINE -> ticketsByBookingId[booking.id].orEmpty().any {
                    TripPlanningLogic.isTicketForUser(it.ticket, currentUserId)
                }
                BookingsFilter.TRANSPORT -> booking.category == BookingCategory.TRANSPORT
                BookingsFilter.STAYS -> booking.category == BookingCategory.STAY
                BookingsFilter.ACTIVITIES -> booking.category in setOf(BookingCategory.ACTIVITY, BookingCategory.FOOD, BookingCategory.OTHER)
            }
        }
    }

    val (pastBookings, upcomingBookings) = remember(filteredBookings, stopsById, today, snapshot) {
        val (past, upcoming) = filteredBookings.partition { TripPlanningLogic.isBookingPast(it, stopsById, today, snapshot) }
        val sortedUpcoming = upcoming.sortedWith(
            compareBy(
                { TripPlanningLogic.bookingEffectiveDate(it, stopsById, snapshot) ?: "9999-99-99" },
                { TripPlanningLogic.bookingEffectiveTime(it, stopsById, snapshot) ?: "99:99" },
                { it.title.lowercase() },
            ),
        )
        val sortedPast = past.sortedByDescending { TripPlanningLogic.bookingEffectiveDate(it, stopsById, snapshot) ?: "" }
        sortedPast to sortedUpcoming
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
        TripPlanningLogic.selectRelevantTickets(snapshot, tickets.filter { it.ticket.bookingId in bookingIds }, currentUserId, ticketClock)
    }
    val featuredTicket = featuredTickets.singleOrNull()
    var choosingTicket by remember { mutableStateOf(false) }
    if (choosingTicket && featuredTickets.isNotEmpty()) {
        TicketChoicesDialog(
            choices = featuredTickets,
            members = members,
            isOnline = isOnline,
            onSelect = { item -> choosingTicket = false; onOpenTicket(item.booking, item.ticketState) },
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

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topInset + 6.dp, bottom = bottomInset + 24.dp),
    ) {
        // Section header: Bookings & tickets   [+ Add]
        item(key = "bookings_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Bookings & tickets",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.primaryText,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (canEdit) {
                    Box {
                        IllucActionButton(
                            onClick = { addMenuOpen = true },
                            contentPadding = PaddingValues(horizontal = 15.dp, vertical = 9.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Add", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                        ActionMenu(addMenuOpen, menuBackdrop, { addMenuOpen = false }) {
                            MenuAction("Add ticket or pass (creates booking)", Icons.Outlined.ConfirmationNumber) {
                                addMenuOpen = false
                                onAddQuickTicket()
                            }
                            MenuAction("Add booking / reservation", Icons.Rounded.Add) {
                                addMenuOpen = false
                                onAddBooking()
                            }
                        }
                    }
                }
            }
        }

        // Filter pills: All, Mine, Transport, Stays, Activities
        item(key = "booking_filters") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(BookingsFilter.entries, key = { it.name }) { filter ->
                    val active = activeFilter == filter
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
                            .defaultMinSize(minHeight = 38.dp)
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
        }

        if (canEdit && snapshot.snapshotVersion >= 2) {
            item(key = "add_trip_events") {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onAddStay, enabled = isOnline) { Text("Add stay") }
                    TextButton(onClick = onAddTransport, enabled = isOnline) { Text("Add transportation") }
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

        if (featuredTickets.size > 1) {
            val lead = featuredTickets.first()
            item(key = "featured_ticket_choices") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = if (colors.isDark) Color(0xFF1F232A) else Color(0xFF1A1B1E),
                    contentColor = Color.White,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ConfirmationNumber,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "My next ticket",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                )
                            }
                            Text(
                                text = "${featuredTickets.size} matching tickets",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.78f),
                            )
                        }
                        Text(
                            text = lead.stop?.title ?: lead.booking.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Surface(
                            onClick = { choosingTicket = true },
                            shape = CircleShape,
                            color = Color.White,
                            contentColor = Color(0xFF111111),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Choose ticket", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        // Featured dark notched ticket card matching android-bookings.png
        if (featuredTicket != null) {
            item(key = "featured_ticket_${featuredTicket.ticketState.ticket.id}") {
                MyNextTicketCard(
                    item = featuredTicket,
                    holderName = holderSummary(featuredTicket.ticketState.ticket.holderIds),
                    today = today,
                    isOnline = isOnline,
                    onOpenBooking = { onOpenBookingDetail(featuredTicket.booking) },
                    onPrimaryAction = {
                        val st = featuredTicket.ticketState
                        when {
                            st.ticket.isIssuerOnly -> st.ticket.url?.let { openExternalWebUrl(context, it) }
                            st.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE -> onOpenTicket(featuredTicket.booking, st)
                            else -> onDownloadTicket(st.ticket.id)
                        }
                    },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }

        // All bookings heading + count
        item(key = "all_bookings_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (activeFilter == BookingsFilter.ALL) "All bookings" else activeFilter.label,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                val count = upcomingBookings.size
                Text(
                    text = if (count == 1) "1 booking" else "$count bookings",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                )
            }
        }

        if (upcomingBookings.isEmpty() && pastBookings.isEmpty()) {
            item(key = "bookings_empty") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("No bookings yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "File hotel confirmations, train references, museum tickets, and boarding passes here - even before assigning them to a day.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        if (canEdit) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onAddQuickTicket) { Text("+ Add ticket") }
                                TextButton(onClick = onAddBooking) { Text("+ Add booking") }
                            }
                        }
                    }
                }
            }
        } else {
            items(upcomingBookings, key = { it.id }) { booking ->
                val bookingTickets = ticketsByBookingId[booking.id].orEmpty()
                val linkedStops = booking.stopIds.mapNotNull { stopsById[it] }
                val hasDiscrepancy = linkedStops.any { TripPlanningLogic.bookingTimeDiscrepancy(booking, it) != null }
                BookingListRow(
                    booking = booking,
                    subtitle = formatBookingRowSubtitle(booking, linkedStops, today),
                    ticketCount = bookingTickets.size,
                    offlineReadyCount = bookingTickets.count { it.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE },
                    hasDiscrepancy = hasDiscrepancy,
                    onClick = { onOpenBookingDetail(booking) },
                )
            }
        }

        if (pastBookings.isNotEmpty()) {
            item(key = "past_bookings_toggle") {
                val chevronRotation by animateFloatAsState(
                    targetValue = if (pastExpanded) 180f else 0f,
                    animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.contentTween(),
                    label = "Past bookings chevron",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { pastExpanded = !pastExpanded }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Past bookings (${pastBookings.size})",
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
                items(pastBookings, key = { "past_${it.id}" }) { booking ->
                    val bookingTickets = ticketsByBookingId[booking.id].orEmpty()
                    val linkedStops = booking.stopIds.mapNotNull { stopsById[it] }
                    Box(modifier = if (reducedMotion) Modifier else Modifier.animateItem()) {
                        BookingListRow(
                            booking = booking,
                            subtitle = formatBookingRowSubtitle(booking, linkedStops, today),
                            ticketCount = bookingTickets.size,
                            offlineReadyCount = bookingTickets.count { it.offlineStatus == TicketOfflineStatus.AVAILABLE_OFFLINE },
                            hasDiscrepancy = false,
                            onClick = { onOpenBookingDetail(booking) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MyNextTicketCard(
    item: FeaturedTicketItem,
    holderName: String,
    today: LocalDate,
    isOnline: Boolean,
    onOpenBooking: () -> Unit,
    onPrimaryAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val canvasColor = colors.canvas
    val cardBg = if (colors.isDark) Color(0xFF202022) else Color(0xFF141414)
    val ticket = item.ticketState.ticket
    val status = item.ticketState.offlineStatus

    val dateLine = remember(item, today) {
        val parsedDate = DateTimeFormatting.parseLocalDate(item.relevantDate)
        val dateText = when {
            parsedDate == null -> null
            parsedDate == today -> "Today"
            else -> DateTimeFormatting.formatMapDayPill(item.relevantDate!!)
        }
        val whenPart = listOfNotNull(dateText, item.relevantTime?.takeIf { it.isNotBlank() }).joinToString(", ")
        listOfNotNull(
            item.stop?.title?.takeIf { it.isNotBlank() && it != item.booking.title },
            whenPart.takeIf { it.isNotBlank() },
            ticket.label.takeIf { it.isNotBlank() && it != item.booking.title },
        ).joinToString(" · ")
    }

    val statusText = when (status) {
        TicketOfflineStatus.AVAILABLE_OFFLINE -> "Available offline"
        TicketOfflineStatus.NOT_DOWNLOADED -> "Not downloaded"
        TicketOfflineStatus.OUTDATED -> "Update available"
        TicketOfflineStatus.ISSUER_ONLY -> if (isOnline) "Issuer link · online" else "Issuer link · offline"
        TicketOfflineStatus.DOWNLOADING -> "Downloading..."
        TicketOfflineStatus.ERROR -> "Retry download"
    }

    val buttonLabel = when {
        ticket.isIssuerOnly -> if (isOnline) "Open issuer link" else "Reconnect for issuer link"
        status == TicketOfflineStatus.AVAILABLE_OFFLINE -> "Open my ticket"
        status == TicketOfflineStatus.DOWNLOADING -> "Downloading..."
        else -> "Download ticket"
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cardBg,
        contentColor = Color.White,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ConfirmationNumber,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "My next ticket",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                        )
                    }
                    IconButton(onClick = onOpenBooking) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "Open booking details", tint = Color.White)
                    }
                }

                Text(
                    text = item.booking.title,
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (dateLine.isNotBlank()) {
                    Text(
                        text = dateLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.74f),
                    )
                }
            }

            // Ticket perforation with circular edge notches matching android-bookings.png
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp),
            ) {
                val centerY = size.height / 2f
                val notchRadius = 10.dp.toPx()
                drawLine(
                    color = Color.White.copy(alpha = 0.28f),
                    start = Offset(notchRadius + 10.dp.toPx(), centerY),
                    end = Offset(size.width - notchRadius - 10.dp.toPx(), centerY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx())),
                )
                drawCircle(color = canvasColor, radius = notchRadius, center = Offset(0f, centerY))
                drawCircle(color = canvasColor, radius = notchRadius, center = Offset(size.width, centerY))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = holderName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (status == TicketOfflineStatus.AVAILABLE_OFFLINE) {
                            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.88f),
                        )
                    }
                }

                val buttonEnabled = (ticket.isIssuerOnly && isOnline) ||
                    status == TicketOfflineStatus.AVAILABLE_OFFLINE ||
                    (isOnline && status != TicketOfflineStatus.DOWNLOADING)

                Surface(
                    onClick = { if (buttonEnabled) onPrimaryAction() },
                    shape = CircleShape,
                    color = Color.White,
                    contentColor = Color(0xFF111111),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 13.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = when {
                                ticket.isIssuerOnly -> Icons.AutoMirrored.Rounded.OpenInNew
                                status == TicketOfflineStatus.AVAILABLE_OFFLINE -> Icons.Outlined.ConfirmationNumber
                                else -> Icons.Rounded.CloudDownload
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = buttonLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BookingListRow(
    booking: TripBooking,
    subtitle: String,
    ticketCount: Int,
    offlineReadyCount: Int,
    hasDiscrepancy: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        imageVector = bookingCategoryIcon(booking.category, booking.title),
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
                    text = booking.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = colors.primaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val secondaryMeta = when {
                    ticketCount > 0 && offlineReadyCount == ticketCount -> "$ticketCount offline ${if (ticketCount == 1) "ticket" else "tickets"}"
                    ticketCount > 0 -> "$ticketCount ${if (ticketCount == 1) "ticket" else "tickets"}"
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
                contentDescription = null,
                tint = colors.secondaryText,
                modifier = Modifier.size(22.dp),
            )
        }
        booking.referenceCode?.takeIf { it.isNotBlank() }?.let { code ->
            Row(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(12.dp))
                .padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(code, Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                TextButton(onClick = { copyTextToClipboard(context, "Booking reference", code) }) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy")
                }
            }
        }
    }
}

private fun formatBookingRowSubtitle(
    booking: TripBooking,
    linkedStops: List<app.illuc.android.data.model.ItineraryStop>,
    today: LocalDate,
): String {
    DateTimeFormatting.formatBookingDateRange(booking.start, booking.end, today)?.let { return it }
    val firstStop = linkedStops.minByOrNull { it.dayDate }
    if (firstStop != null) {
        val dateLabel = DateTimeFormatting.formatMapDayPill(firstStop.dayDate)
        val time = firstStop.start?.time?.takeIf { it.isNotBlank() }
        return if (time != null) "$dateLabel · $time" else dateLabel
    }
    return booking.provider?.takeIf { it.isNotBlank() } ?: "Unscheduled"
}
