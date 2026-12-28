package app.illuc.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.maps.DayConnectionKey
import app.illuc.android.ui.maps.dayColor
import app.illuc.android.ui.maps.DayRouteState
import app.illuc.android.ui.maps.DayRoutingEngine
import app.illuc.android.ui.maps.point
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.ui.theme.TabularTimeStyle
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripEventPlanning
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.util.TripPlanningLogic

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripItineraryTab(
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    selectedDayDate: String?,
    transportStops: List<ItineraryStop>?,
    selectedStopId: String?,
    dayRouteStates: Map<String, DayRouteState>,
    routingNotice: String?,
    tickets: List<TicketWithOfflineState>,
    canEdit: Boolean,
    isMutating: Boolean,
    listState: LazyListState,
    bottomInset: Dp,
    menuBackdrop: MenuBackdrop,
    onSelectDay: (String?) -> Unit,
    onOpenMap: (String?) -> Unit,
    onAddStop: (String?) -> Unit,
    onStay: (TripStay) -> Unit,
    onTransport: (TripTransport) -> Unit,
    onChangeOrigin: (String) -> Unit,
    onEditDay: (ItineraryDay) -> Unit,
    onSelectStop: (ItineraryStop) -> Unit,
    onEditStop: (ItineraryStop) -> Unit,
    onMoveStopUp: (String, String) -> Unit,
    onMoveStopDown: (String, String) -> Unit,
    onMoveStopToDay: (ItineraryStop) -> Unit,
    onDeleteStop: (ItineraryStop) -> Unit,
    onLinkBookingForStop: (ItineraryStop) -> Unit,
    onOpenTicketShortcut: (TripBooking, List<TicketWithOfflineState>, String) -> Unit,
    onChangeConnectionMode: (String, DayConnectionKey, RouteMode) -> Unit,
    onToggleConnectionSkip: (String, DayConnectionKey, Boolean) -> Unit,
    onCopiedFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    topInset: Dp = 0.dp,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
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
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topInset + 6.dp, bottom = bottomInset + 24.dp),
    ) {
        if (transportStops == null && days.isNotEmpty()) {
            item(key = "day_cards") {
                val dayRowState = rememberLazyListState()
                LaunchedEffect(selectedDayDate, days) {
                    val idx = days.indexOfFirst { it.date == selectedDayDate } + 1
                    if (dayRowState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                        if (reducedMotion) dayRowState.scrollToItem(idx)
                        else dayRowState.animateScrollToItem(idx)
                    }
                }

                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp)).padding(4.dp)) {
                    val width = ((maxWidth - 10.dp) / 6).coerceAtLeast(48.dp)
                    LazyRow(state = dayRowState, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(days.size + 1) { index ->
                            val date = days.getOrNull(index - 1)?.date
                            val active = selectedDayDate == date
                            val color = date?.let { Color(dayColor(index - 1)) }
                            val (weekday, number) = if (date == null) "All" to "${days.size}d"
                                else DateTimeFormatting.formatDayChipWeekdayAndNumber(date)
                            val bgColor by animateColorAsState(
                                targetValue = if (active) color ?: colors.action else Color.Transparent,
                                animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                                label = "Day chip bg",
                            )
                            val ink by animateColorAsState(
                                targetValue = if (active && color != null) Color.White else if (active) colors.onAction else colors.primaryText,
                                animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                                label = "Day chip ink",
                            )
                            Column(Modifier.defaultMinSize(minWidth = width, minHeight = 56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(bgColor)
                                .clickable { onSelectDay(date) }.semantics { selected = active }.padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center) {
                                Text(weekday, fontSize = 12.sp, lineHeight = 16.sp,
                                    color = if (active) ink else colors.secondaryText)
                                Text(number, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = ink)
                                if (!active && color != null) Spacer(Modifier.size(14.dp, 3.dp).background(color, CircleShape))
                            }
                        }
                    }
                }
            }
        }
        if (transportStops == null && routingNotice != null) item(key = "routing_notice") {
            Text(routingNotice, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                color = colors.secondaryText, style = MaterialTheme.typography.bodySmall)
        }
        if (transportStops != null) {
            snapshot.transports.forEach { journey ->
                item(key = "journey_${journey.id}") { JourneyEventRow(journey, onTransport) }
            }
            if (transportStops.isEmpty() && snapshot.transports.isEmpty()) {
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
                        directionsLabel = "Open destination",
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

            item(key = "events_${activeDay.date}") {
                DayEventRows(snapshot, activeDay, canEdit && snapshot.snapshotVersion >= 2, onStay, onTransport, onChangeOrigin, onCopiedFeedback)
            }
            val resolvedOrigin = TripEventPlanning.resolveDayOrigin(snapshot, activeDay.date)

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
                        val arrivalOrigin = arrivalStop.arrivalLocation
                        val firstDestination = firstStop.location ?: firstStop.arrivalLocation
                        InlineTravelConnectorRow(
                            dayDate = activeDay.date,
                            connectionKey = arrivalKey,
                            dayRouteState = dayRouteStates[activeDay.date],
                            originLocation = arrivalOrigin,
                            destinationLocation = firstDestination,
                            menuBackdrop = menuBackdrop,
                            onChangeMode = onChangeConnectionMode,
                            onToggleSkip = onToggleConnectionSkip,
                            onDirections = { loc, origin, mode ->
                                openExternalDirections(context, loc, onCopiedFeedback, origin = origin, mode = mode)
                            },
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
                                    TextButton(onClick = { onAddStop(activeDay.date) }) { Text("+ Add to day") }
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
                    val (legacyOrigin, legacyFromId) = TripPlanningLogic.resolvePrecedingOrigin(
                        dayDate = activeDay.date,
                        dayStops = activeDay.stops,
                        stopIndex = index,
                        arrivalsOnDay = arrivals,
                    )
                    val precedingOrigin = if (index == 0) resolvedOrigin.location else legacyOrigin
                    val precedingFromId = if (index == 0) resolvedOrigin.key else legacyFromId
                    val incomingMode = precedingFromId?.let { fromId ->
                        val dayRouteState = dayRouteStates[activeDay.date]
                        val inKey = DayConnectionKey(fromId, stop.id)
                        dayRouteState?.legsByKey?.get(inKey)?.mode
                            ?: dayRouteState?.modeOverrides?.get(inKey)
                    } ?: RouteMode.WALKING
                    val stopDirectionsHandoff = TripPlanningLogic.buildDirectionsHandoff(
                        destination = stop.location ?: stop.arrivalLocation,
                        origin = precedingOrigin,
                        mode = incomingMode,
                    )
                    val connectorSlot: (@Composable () -> Unit)? = if (nextStop != null) {
                        val connKey = DayConnectionKey(stop.id, nextStop.id)
                        val exitLoc = TripPlanningLogic.stopExitLocation(stop, activeDay.date)
                        val nextDestLoc = nextStop.location ?: nextStop.arrivalLocation
                        if (exitLoc != null && nextDestLoc != null) {
                            {
                                InlineTravelConnectorRow(
                                    dayDate = activeDay.date,
                                    connectionKey = connKey,
                                    dayRouteState = dayRouteStates[activeDay.date],
                                    originLocation = exitLoc,
                                    destinationLocation = nextDestLoc,
                                    menuBackdrop = menuBackdrop,
                                    onChangeMode = onChangeConnectionMode,
                                    onToggleSkip = onToggleConnectionSkip,
                                    onDirections = { loc, origin, mode ->
                                        openExternalDirections(context, loc, onCopiedFeedback, origin = origin, mode = mode)
                                    },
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
                            dayTint = Color(dayColor(days.indexOf(activeDay))),
                            showDateTag = false,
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
                            directionsLabel = stopDirectionsHandoff?.actionLabel ?: "Open destination",
                            onDirections = { loc ->
                                openExternalDirections(
                                    context = context,
                                    location = loc,
                                    onFallbackCopy = onCopiedFeedback,
                                    origin = precedingOrigin,
                                    mode = incomingMode,
                                )
                            },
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
            val undatedStays = snapshot.stays.filter { it.checkInDate == null && it.checkOutDate == null }
            undatedStays.forEach { stay ->
                item(key = "undated_stay_${stay.id}") { StayEventRow(stay, onStay) }
            }
            val unscheduledJourneys = snapshot.transports.filter { journey ->
                journey.showOnItinerary && journey.segments.none { it.departureDate != null || it.arrivalDate != null }
            }
            unscheduledJourneys.forEach { journey ->
                item(key = "unscheduled_journey_${journey.id}") { JourneyEventRow(journey, onTransport) }
            }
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
                days.forEachIndexed { dayIndex, day ->
                    item(key = "all_header_${day.date}") {
                        DayMetadataHeader(
                            day = day,
                            canEdit = canEdit,
                            onEditDay = { onEditDay(day) },
                        )
                    }
                    item(key = "all_events_${day.date}") {
                        DayEventRows(snapshot, day, canEdit && snapshot.snapshotVersion >= 2, onStay, onTransport, onChangeOrigin, onCopiedFeedback)
                    }
                    val resolvedOrigin = TripEventPlanning.resolveDayOrigin(snapshot, day.date)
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
                            val dayArrivals = TripPlanningLogic.buildDayExtras(snapshot, day.date).arrivals
                            val (legacyOrigin, legacyFromId) = TripPlanningLogic.resolvePrecedingOrigin(
                                dayDate = day.date,
                                dayStops = day.stops,
                                stopIndex = idx,
                                arrivalsOnDay = dayArrivals,
                            )
                            val precedingOrigin = if (idx == 0) resolvedOrigin.location else legacyOrigin
                            val precedingFromId = if (idx == 0) resolvedOrigin.key else legacyFromId
                            val incomingMode = precedingFromId?.let { fromId ->
                                val key = DayConnectionKey(fromId, stop.id)
                                val state = dayRouteStates[day.date]
                                state?.legsByKey?.get(key)?.mode ?: state?.modeOverrides?.get(key)
                            } ?: RouteMode.WALKING
                            val handoff = TripPlanningLogic.buildDirectionsHandoff(
                                destination = stop.location ?: stop.arrivalLocation,
                                origin = precedingOrigin,
                                mode = incomingMode,
                            )
                            TimelineStopItem(
                                stop = stop,
                                number = idx + 1,
                                dayTint = Color(dayColor(dayIndex)),
                                showDateTag = false,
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
                                directionsLabel = handoff?.actionLabel ?: "Open destination",
                                onDirections = { loc ->
                                    openExternalDirections(
                                        context = context,
                                        location = loc,
                                        onFallbackCopy = onCopiedFeedback,
                                        origin = precedingOrigin,
                                        mode = incomingMode,
                                    )
                                },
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
                                inlineConnector = day.stops.getOrNull(idx + 1)?.takeIf { next ->
                                    DayRoutingEngine.stopExitPoint(stop, day.date) != null && DayRoutingEngine.stopEntrancePoint(next) != null
                                }?.let { next ->
                                    {
                                        InlineTravelConnectorRow(
                                            dayDate = day.date,
                                            connectionKey = DayConnectionKey(stop.id, next.id),
                                            dayRouteState = dayRouteStates[day.date],
                                            originLocation = TripPlanningLogic.stopExitLocation(stop, day.date),
                                            destinationLocation = next.location ?: next.arrivalLocation,
                                            menuBackdrop = menuBackdrop,
                                            onChangeMode = onChangeConnectionMode,
                                            onToggleSkip = onToggleConnectionSkip,
                                            onDirections = { loc, origin, mode ->
                                                openExternalDirections(context, loc, onCopiedFeedback, origin = origin, mode = mode)
                                            },
                                        )
                                    }
                                },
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
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = day.title?.takeIf { it.isNotBlank() } ?: DateTimeFormatting.formatDayHeader(day.date),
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
        }
        Text(listOfNotNull(
            DateTimeFormatting.formatDayHeader(day.date).takeIf { !day.title.isNullOrBlank() },
            if (day.stops.size == 1) "1 stop" else "${day.stops.size} stops",
        ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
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
    directionsLabel: String = "Directions",
    onDirections: (PlaceLocation) -> Unit,
    onCopyAddress: (String) -> Unit,
    onOpenTicketShortcut: (TripBooking, List<TicketWithOfflineState>, String) -> Unit,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToDay: () -> Unit,
    onLinkBooking: () -> Unit,
    onDelete: () -> Unit,
    inlineConnector: (@Composable () -> Unit)? = null,
    dayTint: Color? = null,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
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
        if (showDateTag) DateTimeFormatting.formatFullDayHeader(stop.dayDate) ?: stop.dayDate else base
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

    val shape = RoundedCornerShape(18.dp)
    val cardBg by animateColorAsState(
        targetValue = if (selected) colors.selected else colors.surface,
        animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
        label = "Stop card bg",
    )
    val cardBorder by animateColorAsState(
        targetValue = if (selected) colors.primaryText else colors.divider,
        animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
        label = "Stop card border",
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(shape).background(cardBg)
            .border(1.dp, cardBorder, shape)
            .clickable(onClick = onSelect).padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!showDateTag) Surface(
            shape = CircleShape,
            color = dayTint ?: colors.action,
            contentColor = if (dayTint == null) colors.onAction else Color.White,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(26.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = number.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        if (!showDateTag) Spacer(Modifier.width(11.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            // Keep the overflow menu centered alongside the full card.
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
                        style = TabularTimeStyle.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.primaryText,
                    )
                    if (primaryBooking != null) {
                        val hasTicket = primaryBookingTickets.isNotEmpty()
                        Surface(
                            onClick = { onOpenTicketShortcut(primaryBooking, primaryBookingTickets, stop.id) },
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
            }

            if (showDateTag) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(stop.start to stop.location, stop.end to stop.arrivalLocation).forEachIndexed { index, (moment, location) ->
                        if (index == 1) Text("→", color = colors.secondaryText)
                        Column(Modifier.weight(1f), horizontalAlignment = if (index == 0) Alignment.Start else Alignment.End) {
                            Text(moment?.time ?: "TBD", style = TabularTimeStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold))
                            Text(location?.name ?: if (index == 0) "Departure" else "Arrival",
                                style = MaterialTheme.typography.labelLarge)
                            moment?.let {
                                Text(listOfNotNull(DateTimeFormatting.formatDayHeader(it.date), it.timeZone ?: tripHomeTimeZone)
                                    .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            }
                        }
                    }
                }
            }
            Text(
                text = stop.title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                color = colors.primaryText,
            )

            // Address / route subtitle
            if (!showDateTag && !addressLine.isNullOrBlank()) {
                Text(
                    text = addressLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                    maxLines = if (selected) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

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
            AnimatedVisibility(
                visible = selected && directionsTarget != null,
                enter = IllucMotion.expandEnter(reducedMotion),
                exit = IllucMotion.collapseExit(reducedMotion),
            ) {
                directionsTarget?.let { target ->
                    FlowRow(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            onClick = { onDirections(target) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Rounded.Navigation, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(directionsLabel)
                        }
                        if (target.point() != null) {
                            TextButton(
                                onClick = onShowOnMap,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Show on map")
                            }
                        }
                    }
                }
            }

        }
        Box {
            IconButton(
                onClick = { menuOpen = true },
                enabled = actionsEnabled,
                modifier = Modifier.size(48.dp),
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
                    MenuAction(directionsLabel, Icons.Rounded.Navigation) {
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
    if (inlineConnector != null) {
        Box(Modifier.padding(start = 54.dp, end = 16.dp)) { inlineConnector() }
    }
}

@Composable
private fun InlineTravelConnectorRow(
    dayDate: String,
    connectionKey: DayConnectionKey,
    dayRouteState: DayRouteState?,
    originLocation: PlaceLocation? = null,
    destinationLocation: PlaceLocation?,
    menuBackdrop: MenuBackdrop,
    onChangeMode: (String, DayConnectionKey, RouteMode) -> Unit,
    onToggleSkip: (String, DayConnectionKey, Boolean) -> Unit,
    onDirections: (PlaceLocation, PlaceLocation?, RouteMode) -> Unit,
) {
    val colors = LocalIllucColors.current
    var pickerOpen by remember(connectionKey) { mutableStateOf(false) }

    val leg = dayRouteState?.legsByKey?.get(connectionKey)
    val isLoading = dayRouteState?.loadingKeys?.contains(connectionKey) == true
    val isSkipped = dayRouteState?.skippedKeys?.contains(connectionKey) == true
    val isFailed = dayRouteState?.failedKeys?.contains(connectionKey) == true
    val mode = leg?.mode ?: dayRouteState?.modeOverrides?.get(connectionKey) ?: RouteMode.WALKING
    val handoff = TripPlanningLogic.buildDirectionsHandoff(destinationLocation, originLocation, mode)
    val directionsActionLabel = handoff?.actionLabel ?: "Open destination"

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
            destinationLocation != null && handoff != null -> {
                // No invented minutes or straight lines when routing is off/failed; offer external Directions cleanly.
                Row(
                    modifier = Modifier
                        .clickable {
                            if (isFailed) pickerOpen = true else onDirections(destinationLocation, originLocation, mode)
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.Navigation, contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(14.dp))
                    Text(
                        text = if (isFailed) "Route unavailable · $directionsActionLabel" else directionsActionLabel,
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
            if (destinationLocation != null && handoff != null) {
                MenuAction(
                    label = if (handoff.includesOrigin) "Open external directions" else "Open destination",
                    icon = Icons.Rounded.Navigation,
                ) {
                    pickerOpen = false
                    onDirections(destinationLocation, originLocation, mode)
                }
            }
        }
    }
}
