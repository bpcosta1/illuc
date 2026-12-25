package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.FlightLand
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.GlassActionButton
import app.illuc.android.ui.components.GlassControlSurface
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.components.controlGlass
import app.illuc.android.ui.maps.DayConnectionKey
import app.illuc.android.ui.maps.DayRouteState
import app.illuc.android.ui.maps.DayRoutingEngine
import app.illuc.android.ui.maps.point
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.TabularTimeStyle
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripItineraryTab(
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    selectedDayDate: String?,
    transportOnly: Boolean,
    selectedStopId: String?,
    dayRouteState: DayRouteState?,
    tickets: List<TicketWithOfflineState>,
    canEdit: Boolean,
    isMutating: Boolean,
    showMapButton: Boolean,
    listState: LazyListState,
    bottomInset: Dp,
    menuBackdrop: MenuBackdrop,
    onSelectDay: (String?) -> Unit,
    onToggleTransportOnly: (Boolean) -> Unit,
    onOpenMap: (String?) -> Unit,
    onAddStop: (String?) -> Unit,
    onEditDay: (ItineraryDay) -> Unit,
    onSelectStop: (ItineraryStop) -> Unit,
    onEditStop: (ItineraryStop) -> Unit,
    onMoveStopUp: (String, String) -> Unit,
    onMoveStopDown: (String, String) -> Unit,
    onMoveStopToDay: (ItineraryStop) -> Unit,
    onDeleteStop: (ItineraryStop) -> Unit,
    onLinkBookingForStop: (ItineraryStop) -> Unit,
    onOpenTicketShortcut: (TripBooking, List<TicketWithOfflineState>) -> Unit,
    onChangeConnectionMode: (String, DayConnectionKey, RouteMode) -> Unit,
    onToggleConnectionSkip: (String, DayConnectionKey, Boolean) -> Unit,
    onCopiedFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    val effectiveBookings = remember(snapshot) { TripPlanningLogic.effectiveBookingsForTrip(snapshot) }
    val ticketsByBookingId = remember(tickets) { tickets.groupBy { it.ticket.bookingId } }

    val activeDay = remember(days, selectedDayDate) {
        if (selectedDayDate == null) null else days.firstOrNull { it.date == selectedDayDate }
    }
    val dayExtras = remember(snapshot, activeDay?.date) {
        activeDay?.date?.let { TripPlanningLogic.buildDayExtras(snapshot, it) }
    }
    val timeConflicts = remember(activeDay?.stops) {
        activeDay?.stops?.let { TripPlanningLogic.findSameDayTimeConflicts(it) }.orEmpty()
    }
    val transportStops = remember(snapshot) {
        snapshot.allStops.filter { it.category == StopCategory.FLIGHT || it.category == StopCategory.TRANSIT }
    }

    val dayRowState = rememberLazyListState()
    LaunchedEffect(selectedDayDate, days) {
        val idx = days.indexOfFirst { it.date == selectedDayDate }
        if (idx >= 0 && dayRowState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
            dayRowState.scrollToItem(idx)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = bottomInset + 24.dp),
    ) {
        // Section header: Itinerary   [Map]  [+ Add stop]
        item(key = "itinerary_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Itinerary",
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.primaryText,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showMapButton) {
                    GlassControlSurface(
                        onClick = { onOpenMap(selectedStopId) },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Map,
                                contentDescription = null,
                                tint = colors.primaryText,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Map",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primaryText,
                            )
                        }
                    }
                }
                if (canEdit) {
                    GlassActionButton(
                        onClick = { onAddStop(activeDay?.date) },
                        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 9.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Add stop",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // Day selector cards matching android-itinerary.png (+ Transport & All filters)
        if (days.isNotEmpty()) {
            item(key = "day_cards") {
                LazyRow(
                    state = dayRowState,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(days, key = { it.date }) { day ->
                        val active = !transportOnly && selectedDayDate == day.date
                        val (weekday, dayNum) = DateTimeFormatting.formatDayChipWeekdayAndNumber(day.date)
                        val shape = RoundedCornerShape(18.dp)
                        val glass = if (active) Modifier.controlGlass(null, shape, colors.action.copy(alpha = 0.93f)) else null
                        Surface(
                            onClick = {
                                onToggleTransportOnly(false)
                                onSelectDay(day.date)
                            },
                            shape = shape,
                            color = if (active) {
                                if (glass == null) colors.action else Color.Transparent
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (active) colors.onAction else colors.primaryText,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 64.dp, minHeight = 72.dp)
                                .semantics { selected = active }
                                .then(glass ?: Modifier),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = weekday,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) colors.onAction.copy(alpha = 0.88f) else colors.secondaryText,
                                )
                                Text(
                                    text = dayNum,
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = 21.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = if (active) colors.onAction else colors.primaryText,
                                )
                            }
                        }
                    }
                    item(key = "all_days_card") {
                        val active = !transportOnly && selectedDayDate == null
                        val shape = RoundedCornerShape(18.dp)
                        val glass = if (active) Modifier.controlGlass(null, shape, colors.action.copy(alpha = 0.93f)) else null
                        Surface(
                            onClick = {
                                onToggleTransportOnly(false)
                                onSelectDay(null)
                            },
                            shape = shape,
                            color = if (active) {
                                if (glass == null) colors.action else Color.Transparent
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (active) colors.onAction else colors.primaryText,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 64.dp, minHeight = 72.dp)
                                .semantics { selected = active }
                                .then(glass ?: Modifier),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = "All",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) colors.onAction.copy(alpha = 0.88f) else colors.secondaryText,
                                )
                                Text(
                                    text = "${days.size}d",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    item(key = "transport_filter_card") {
                        val shape = RoundedCornerShape(18.dp)
                        val glass = if (transportOnly) Modifier.controlGlass(null, shape, colors.action.copy(alpha = 0.93f)) else null
                        Surface(
                            onClick = { onToggleTransportOnly(!transportOnly) },
                            shape = shape,
                            color = if (transportOnly) {
                                if (glass == null) colors.action else Color.Transparent
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (transportOnly) colors.onAction else colors.primaryText,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 76.dp, minHeight = 72.dp)
                                .semantics { selected = transportOnly }
                                .then(glass ?: Modifier),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.DirectionsTransit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(
                                    text = if (transportStops.isNotEmpty()) "Transit ${transportStops.size}" else "Transit",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (transportOnly) {
            item(key = "transport_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "All journeys",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Planned flights and transit across the trip",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                    TextButton(onClick = { onToggleTransportOnly(false) }) { Text("Show day") }
                }
            }
            if (transportStops.isEmpty()) {
                item(key = "transport_empty") {
                    Text(
                        text = "No flights or transit legs planned yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                }
            } else {
                itemsIndexed(transportStops, key = { _, stop -> "tr_${stop.id}" }) { index, stop ->
                    val stopBookings = effectiveBookings.filter { stop.id in it.stopIds }
                    TimelineStopItem(
                        stop = stop,
                        number = index + 1,
                        showDateTag = true,
                        showDottedLineBelow = index < transportStops.lastIndex,
                        selected = selectedStopId == stop.id,
                        conflictNote = null,
                        linkedBookings = stopBookings,
                        ticketsByBookingId = ticketsByBookingId,
                        tripHomeTimeZone = snapshot.trip.homeTimeZone,
                        canEdit = canEdit,
                        canMoveUp = false,
                        canMoveDown = false,
                        actionsEnabled = !isMutating,
                        menuBackdrop = menuBackdrop,
                        onSelect = { onSelectStop(stop) },
                        onShowOnMap = { onOpenMap(stop.id) },
                        onDirections = { loc -> openExternalDirections(context, loc, onCopiedFeedback) },
                        onCopyAddress = { addr ->
                            copyTextToClipboard(context, "Address", addr)
                            onCopiedFeedback("Address copied.")
                        },
                        onOpenTicketShortcut = onOpenTicketShortcut,
                        onEdit = { onEditStop(stop) },
                        onMoveUp = {},
                        onMoveDown = {},
                        onMoveToDay = { onMoveStopToDay(stop) },
                        onLinkBooking = { onLinkBookingForStop(stop) },
                        onDelete = { onDeleteStop(stop) },
                    )
                }
            }
        } else if (activeDay != null) {
            // Single selected day (primary mockup view!)
            item(key = "day_meta_${activeDay.date}") {
                DayMetadataHeader(
                    day = activeDay,
                    canEdit = canEdit,
                    onEditDay = { onEditDay(activeDay) },
                )
            }

            // Cross-day arrivals landing today
            val arrivals = dayExtras?.arrivals.orEmpty()
            arrivals.forEach { arrivalStop ->
                item(key = "arrival_${arrivalStop.id}") {
                    LinkedDayBannerCard(
                        icon = Icons.Rounded.FlightLand,
                        title = "Arrives ${arrivalStop.end?.time.orEmpty()} · ${arrivalStop.title}".trim(),
                        subtitle = arrivalStop.arrivalLocation?.name
                            ?: arrivalStop.arrivalLocation?.address
                            ?: "From ${DateTimeFormatting.formatMapDayPill(arrivalStop.dayDate)}",
                        onClick = { onEditStop(arrivalStop) },
                    )
                    val firstStop = activeDay.stops.firstOrNull()
                    if (firstStop != null) {
                        val arrivalKey = DayConnectionKey("arrival/${arrivalStop.id}", firstStop.id)
                        InlineTravelConnectorRow(
                            dayDate = activeDay.date,
                            connectionKey = arrivalKey,
                            dayRouteState = dayRouteState,
                            destinationLocation = firstStop.location,
                            menuBackdrop = menuBackdrop,
                            onChangeMode = onChangeConnectionMode,
                            onToggleSkip = onToggleConnectionSkip,
                            onDirections = { loc -> openExternalDirections(context, loc, onCopiedFeedback) },
                        )
                    }
                }
            }

            // Checkout reminders for stays ending today
            dayExtras?.checkouts.orEmpty().forEach { checkoutStop ->
                item(key = "checkout_${checkoutStop.id}") {
                    LinkedDayBannerCard(
                        icon = Icons.Rounded.Bed,
                        title = "Check-out · ${checkoutStop.title}",
                        subtitle = listOfNotNull(
                            checkoutStop.end?.time,
                            checkoutStop.location?.address ?: checkoutStop.location?.name,
                        ).joinToString(" · "),
                        onClick = { onEditStop(checkoutStop) },
                    )
                }
            }

            if (activeDay.stops.isEmpty()) {
                item(key = "empty_day_${activeDay.date}") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (!activeDay.title.isNullOrBlank()) "Open day" else "Nothing scheduled yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (canEdit) {
                                    "Add a stop, or keep this as a named rest day with notes."
                                } else {
                                    "No stops scheduled for ${DateTimeFormatting.formatMapDayPill(activeDay.date)}."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                            if (canEdit) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { onAddStop(activeDay.date) }) { Text("+ Add stop") }
                                    TextButton(onClick = { onEditDay(activeDay) }) { Text("Edit day title & note") }
                                }
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(activeDay.stops, key = { _, stop -> stop.id }) { index, stop ->
                    val stopBookings = effectiveBookings.filter { stop.id in it.stopIds }
                    val nextStop = activeDay.stops.getOrNull(index + 1)
                    val showDottedLine = index < activeDay.stops.lastIndex
                    val connectorSlot: (@Composable () -> Unit)? = if (nextStop != null) {
                        val connKey = DayConnectionKey(stop.id, nextStop.id)
                        val exitPoint = DayRoutingEngine.stopExitPoint(stop, activeDay.date)
                        val nextEntrance = DayRoutingEngine.stopEntrancePoint(nextStop)
                        if (exitPoint != null && nextEntrance != null) {
                            {
                                InlineTravelConnectorRow(
                                    dayDate = activeDay.date,
                                    connectionKey = connKey,
                                    dayRouteState = dayRouteState,
                                    destinationLocation = nextStop.location,
                                    menuBackdrop = menuBackdrop,
                                    onChangeMode = onChangeConnectionMode,
                                    onToggleSkip = onToggleConnectionSkip,
                                    onDirections = { loc -> openExternalDirections(context, loc, onCopiedFeedback) },
                                )
                            }
                        } else {
                            null
                        }
                    } else {
                        null
                    }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        TimelineStopItem(
                            stop = stop,
                            number = index + 1,
                            showDateTag = false,
                            showDottedLineBelow = showDottedLine,
                            selected = selectedStopId == stop.id,
                            conflictNote = timeConflicts[stop.id],
                            linkedBookings = stopBookings,
                            ticketsByBookingId = ticketsByBookingId,
                            tripHomeTimeZone = snapshot.trip.homeTimeZone,
                            canEdit = canEdit,
                            canMoveUp = index > 0 && !isMutating,
                            canMoveDown = index < activeDay.stops.lastIndex && !isMutating,
                            actionsEnabled = !isMutating,
                            menuBackdrop = menuBackdrop,
                            onSelect = { onSelectStop(stop) },
                            onShowOnMap = { onOpenMap(stop.id) },
                            onDirections = { loc -> openExternalDirections(context, loc, onCopiedFeedback) },
                            onCopyAddress = { addr ->
                                copyTextToClipboard(context, "Address", addr)
                                onCopiedFeedback("Address copied.")
                            },
                            onOpenTicketShortcut = onOpenTicketShortcut,
                            onEdit = { onEditStop(stop) },
                            onMoveUp = { onMoveStopUp(activeDay.date, stop.id) },
                            onMoveDown = { onMoveStopDown(activeDay.date, stop.id) },
                            onMoveToDay = { onMoveStopToDay(stop) },
                            onLinkBooking = { onLinkBookingForStop(stop) },
                            onDelete = { onDeleteStop(stop) },
                            inlineConnector = connectorSlot,
                        )
                    }
                }
            }

            // Where the traveler is staying tonight (without duplicating hotel stops or adding route points)
            dayExtras?.stayingNights.orEmpty().forEach { lodgingStop ->
                item(key = "stay_${lodgingStop.id}") {
                    LinkedDayBannerCard(
                        icon = Icons.Rounded.Bed,
                        title = "Staying tonight · ${lodgingStop.title}",
                        subtitle = lodgingStop.location?.address ?: lodgingStop.location?.name ?: "Tap to view stay",
                        onClick = { onEditStop(lodgingStop) },
                    )
                }
            }
        } else {
            // All days overview
            if (days.isEmpty()) {
                item(key = "no_days_trip") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("No days planned yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Set trip dates or add your first stop to start building the itinerary.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                        }
                    }
                }
            } else {
                days.forEach { day ->
                    item(key = "all_header_${day.date}") {
                        DayMetadataHeader(
                            day = day,
                            canEdit = canEdit,
                            onEditDay = { onEditDay(day) },
                        )
                    }
                    if (day.stops.isEmpty()) {
                        item(key = "all_empty_${day.date}") {
                            Text(
                                text = "Open day · no stops scheduled",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                            )
                        }
                    } else {
                        itemsIndexed(day.stops, key = { _, stop -> "all_${stop.id}" }) { idx, stop ->
                            val stopBookings = effectiveBookings.filter { stop.id in it.stopIds }
                            TimelineStopItem(
                                stop = stop,
                                number = idx + 1,
                                showDateTag = false,
                                showDottedLineBelow = idx < day.stops.lastIndex,
                                selected = selectedStopId == stop.id,
                                conflictNote = null,
                                linkedBookings = stopBookings,
                                ticketsByBookingId = ticketsByBookingId,
                                tripHomeTimeZone = snapshot.trip.homeTimeZone,
                                canEdit = canEdit,
                                canMoveUp = idx > 0 && !isMutating,
                                canMoveDown = idx < day.stops.lastIndex && !isMutating,
                                actionsEnabled = !isMutating,
                                menuBackdrop = menuBackdrop,
                                onSelect = { onSelectStop(stop) },
                                onShowOnMap = { onOpenMap(stop.id) },
                                onDirections = { loc -> openExternalDirections(context, loc, onCopiedFeedback) },
                                onCopyAddress = { addr ->
                                    copyTextToClipboard(context, "Address", addr)
                                    onCopiedFeedback("Address copied.")
                                },
                                onOpenTicketShortcut = onOpenTicketShortcut,
                                onEdit = { onEditStop(stop) },
                                onMoveUp = { onMoveStopUp(day.date, stop.id) },
                                onMoveDown = { onMoveStopDown(day.date, stop.id) },
                                onMoveToDay = { onMoveStopToDay(stop) },
                                onLinkBooking = { onLinkBookingForStop(stop) },
                                onDelete = { onDeleteStop(stop) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayMetadataHeader(
    day: ItineraryDay,
    canEdit: Boolean,
    onEditDay: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = day.title?.takeIf { it.isNotBlank() } ?: DateTimeFormatting.formatMapDayPill(day.date),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.primaryText,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            if (canEdit) {
                IconButton(
                    onClick = onEditDay,
                    modifier = Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "Edit day title and note",
                        tint = colors.primaryText,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (!day.notes.isNullOrBlank()) {
            Text(
                text = day.notes,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText,
                modifier = Modifier.padding(end = 8.dp),
            )
        } else if (canEdit && day.title.isNullOrBlank()) {
            Text(
                text = "Tap the pencil to name this day or add a reminder.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }
    }
}

@Composable
private fun LinkedDayBannerCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = colors.primaryText, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = colors.primaryText)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimelineStopItem(
    stop: ItineraryStop,
    number: Int,
    showDateTag: Boolean,
    showDottedLineBelow: Boolean,
    selected: Boolean,
    conflictNote: String?,
    linkedBookings: List<TripBooking>,
    ticketsByBookingId: Map<String, List<TicketWithOfflineState>>,
    tripHomeTimeZone: String?,
    canEdit: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    actionsEnabled: Boolean,
    menuBackdrop: MenuBackdrop,
    onSelect: () -> Unit,
    onShowOnMap: () -> Unit,
    onDirections: (PlaceLocation) -> Unit,
    onCopyAddress: (String) -> Unit,
    onOpenTicketShortcut: (TripBooking, List<TicketWithOfflineState>) -> Unit,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToDay: () -> Unit,
    onLinkBooking: () -> Unit,
    onDelete: () -> Unit,
    inlineConnector: (@Composable () -> Unit)? = null,
) {
    val colors = LocalIllucColors.current
    val dividerColor = colors.divider
    var menuOpen by remember(stop.id) { mutableStateOf(false) }

    val schedule = remember(stop, tripHomeTimeZone) {
        DateTimeFormatting.formatStopTimeRange(stop.dayDate, stop.start, stop.end, tripHomeTimeZone)
    }
    val timeText = remember(stop, schedule, showDateTag) {
        val base = when {
            stop.start != null && stop.end == null -> stop.start.time
            schedule != null -> listOfNotNull(schedule.primary, schedule.dayOffsetBadge).joinToString(" ")
            else -> stop.category.label
        }
        if (showDateTag) "${DateTimeFormatting.formatMapDayPill(stop.dayDate)} · $base" else base
    }
    val primaryBooking = remember(linkedBookings, ticketsByBookingId) {
        linkedBookings.firstOrNull { !ticketsByBookingId[it.id].isNullOrEmpty() } ?: linkedBookings.firstOrNull()
    }
    val primaryBookingTickets = primaryBooking?.let { ticketsByBookingId[it.id].orEmpty() }.orEmpty()
    val addressLine = remember(stop) {
        when {
            stop.arrivalLocation != null && stop.location != null ->
                "${stop.location.name} -> ${stop.arrivalLocation.name}"
            else -> stop.location?.address?.takeIf { it.isNotBlank() }
                ?: stop.location?.name?.takeIf { it.isNotBlank() && it != stop.title }
                ?: stop.arrivalLocation?.address?.takeIf { it.isNotBlank() }
        }
    }
    val directionsTarget = stop.location ?: stop.arrivalLocation

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .drawBehind {
                if (showDottedLineBelow) {
                    val lineX = 36.dp.toPx()
                    val startY = 44.dp.toPx()
                    val endY = size.height
                    if (endY > startY) {
                        drawLine(
                            color = dividerColor,
                            start = Offset(lineX, startY),
                            end = Offset(lineX, endY),
                            strokeWidth = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())),
                        )
                    }
                }
            }
            .padding(start = 20.dp, end = 10.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Numbered circular stop badge
        Surface(
            shape = CircleShape,
            color = colors.action,
            contentColor = colors.onAction,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(32.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = number.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            // Top metadata row: Time + optional [View ticket] pill + [...] menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = timeText,
                        style = TabularTimeStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.primaryText,
                    )
                    if (primaryBooking != null) {
                        val hasTicket = primaryBookingTickets.isNotEmpty()
                        Surface(
                            onClick = { onOpenTicketShortcut(primaryBooking, primaryBookingTickets) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, colors.divider),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ConfirmationNumber,
                                    contentDescription = null,
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (hasTicket) "View ticket" else "Booking",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primaryText,
                                )
                            }
                        }
                    }
                }
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        enabled = actionsEnabled,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreHoriz,
                            contentDescription = "Stop options for ${stop.title}",
                            tint = colors.primaryText,
                        )
                    }
                    ActionMenu(menuOpen, menuBackdrop, { menuOpen = false }) {
                        if (stop.location.point() != null || stop.arrivalLocation.point() != null) {
                            MenuAction("Show on map", Icons.Outlined.Map) { menuOpen = false; onShowOnMap() }
                        }
                        if (directionsTarget != null) {
                            MenuAction("Directions", Icons.Rounded.Navigation) {
                                menuOpen = false
                                onDirections(directionsTarget)
                            }
                            val copyable = directionsTarget.address?.takeIf { it.isNotBlank() } ?: directionsTarget.name
                            if (copyable.isNotBlank()) {
                                MenuAction("Copy address", Icons.Rounded.ContentCopy) {
                                    menuOpen = false
                                    onCopyAddress(copyable)
                                }
                            }
                        }
                        if (canEdit) {
                            MenuAction("Edit stop", Icons.Outlined.Edit) { menuOpen = false; onEdit() }
                            MenuAction("Link booking", Icons.Rounded.Link) { menuOpen = false; onLinkBooking() }
                            MenuAction("Move to another day", Icons.Outlined.CalendarMonth) { menuOpen = false; onMoveToDay() }
                            MenuAction("Move up", Icons.Rounded.ArrowUpward, canMoveUp) { menuOpen = false; onMoveUp() }
                            MenuAction("Move down", Icons.Rounded.ArrowDownward, canMoveDown) { menuOpen = false; onMoveDown() }
                            MenuAction("Delete stop", Icons.Rounded.DeleteOutline, destructive = true) { menuOpen = false; onDelete() }
                        }
                    }
                }
            }

            // Title (no random stock photo!)
            Text(
                text = stop.title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                color = colors.primaryText,
            )

            // Address / route subtitle
            if (!addressLine.isNullOrBlank()) {
                Text(
                    text = addressLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                    maxLines = if (selected) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Visit note inline (matching android-itinerary.png: pencil icon + note)
            if (!stop.notes.isNullOrBlank()) {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        tint = colors.primaryText,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(14.dp),
                    )
                    Text(
                        text = stop.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primaryText,
                    )
                }
            }

            // Same-day manual time-order conflict warning
            if (conflictNote != null) {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.WarningAmber, null, Modifier.size(15.dp), tint = colors.primaryText)
                    Text(
                        text = conflictNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }

            // Expanded quick actions when row is tapped
            if (selected && directionsTarget != null) {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = { onDirections(directionsTarget) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Rounded.Navigation, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Directions")
                    }
                    if (directionsTarget.point() != null) {
                        TextButton(
                            onClick = onShowOnMap,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Show on map")
                        }
                    }
                }
            }

            // Inline travel estimate row between stops
            if (inlineConnector != null) {
                Spacer(Modifier.height(6.dp))
                inlineConnector()
            }
        }
    }
}

@Composable
private fun InlineTravelConnectorRow(
    dayDate: String,
    connectionKey: DayConnectionKey,
    dayRouteState: DayRouteState?,
    destinationLocation: PlaceLocation?,
    menuBackdrop: MenuBackdrop,
    onChangeMode: (String, DayConnectionKey, RouteMode) -> Unit,
    onToggleSkip: (String, DayConnectionKey, Boolean) -> Unit,
    onDirections: (PlaceLocation) -> Unit,
) {
    val colors = LocalIllucColors.current
    var pickerOpen by remember(connectionKey) { mutableStateOf(false) }

    val leg = dayRouteState?.legsByKey?.get(connectionKey)
    val isLoading = dayRouteState?.loadingKeys?.contains(connectionKey) == true
    val isSkipped = dayRouteState?.skippedKeys?.contains(connectionKey) == true
    val isFailed = dayRouteState?.failedKeys?.contains(connectionKey) == true
    val mode = leg?.mode ?: dayRouteState?.modeOverrides?.get(connectionKey) ?: RouteMode.WALKING

    val modeIcon = when (mode) {
        RouteMode.WALKING -> Icons.AutoMirrored.Rounded.DirectionsWalk
        RouteMode.CYCLING -> Icons.AutoMirrored.Rounded.DirectionsBike
        RouteMode.DRIVING -> Icons.Rounded.DirectionsCar
    }

    Box {
        when {
            leg != null -> {
                Row(
                    modifier = Modifier
                        .clickable { pickerOpen = true }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(modeIcon, contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(16.dp))
                    Text(
                        text = DayRoutingEngine.formatInlineEstimate(leg),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText,
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Change travel mode",
                        tint = colors.secondaryText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            isLoading -> {
                Row(
                    modifier = Modifier.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(modeIcon, contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(16.dp))
                    Text("Calculating route...", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
            }
            isSkipped -> {
                Row(
                    modifier = Modifier
                        .clickable { pickerOpen = true }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.VisibilityOff, contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(14.dp))
                    Text("Route skipped · Tap to restore", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
            }
            destinationLocation != null -> {
                // No invented minutes or straight lines when routing is off/failed; offer external Directions cleanly.
                Row(
                    modifier = Modifier
                        .clickable {
                            if (isFailed) pickerOpen = true else onDirections(destinationLocation)
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.Navigation, contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(14.dp))
                    Text(
                        text = if (isFailed) "Route unavailable · Directions" else "Directions",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
        }

        ActionMenu(pickerOpen, menuBackdrop, { pickerOpen = false }) {
            RouteMode.entries.forEach { option ->
                val optionIcon = when (option) {
                    RouteMode.WALKING -> Icons.AutoMirrored.Rounded.DirectionsWalk
                    RouteMode.CYCLING -> Icons.AutoMirrored.Rounded.DirectionsBike
                    RouteMode.DRIVING -> Icons.Rounded.DirectionsCar
                }
                MenuAction(
                    label = if (!isSkipped && option == mode) "${option.label} (current)" else option.label,
                    icon = optionIcon,
                ) {
                    pickerOpen = false
                    onChangeMode(dayDate, connectionKey, option)
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            MenuAction(
                label = if (isSkipped) "Show travel estimate" else "Skip this leg",
                icon = if (isSkipped) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
            ) {
                pickerOpen = false
                onToggleSkip(dayDate, connectionKey, !isSkipped)
            }
            if (destinationLocation != null) {
                MenuAction(
                    label = "Open external directions",
                    icon = Icons.Rounded.Navigation,
                ) {
                    pickerOpen = false
                    onDirections(destinationLocation)
                }
            }
        }
    }
}
