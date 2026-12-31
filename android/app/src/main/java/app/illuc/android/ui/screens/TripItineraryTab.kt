package app.illuc.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FlightLand
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.ui.state.plannerRainHours
import app.illuc.android.data.model.DayWeather
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripWeather
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.DayWeatherPill
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.components.StopWeatherCueBadge
import app.illuc.android.ui.maps.DayConnectionKey
import app.illuc.android.ui.maps.ExploreGapContent
import app.illuc.android.ui.maps.formatExploreDuration
import app.illuc.android.ui.maps.freeMinutesBetween
import app.illuc.android.ui.maps.itineraryTravelKey
import app.illuc.android.ui.maps.dayColor
import app.illuc.android.ui.maps.DayRouteState
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.util.SchedulePlanningEngine
import app.illuc.android.ui.maps.point
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.ui.theme.TabularTimeStyle
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripEventPlanning
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.util.TripPlanningLogic
import app.illuc.android.util.TravelLegSummary
import app.illuc.android.util.NeighborIssueSeverity
import app.illuc.android.util.NeighborScheduleIssue
import app.illuc.android.util.TravelLegEstimateStatus
import app.illuc.android.util.WeatherFormatting

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripItineraryTab(
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    selectedDayDate: String?,
    isUndated: Boolean,
    selectedStopId: String?,
    dayRouteStates: Map<String, DayRouteState>,
    routingNotice: String?,
    tickets: List<TicketWithOfflineState>,
    canEdit: Boolean,
    isMutating: Boolean,
    listState: LazyListState,
    bottomInset: Dp,
    menuBackdrop: MenuBackdrop,
    onOpenMap: (String?) -> Unit,
    onAddStop: (String?) -> Unit,
    onSetDates: () -> Unit,
    onGoToSaved: () -> Unit,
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
    onSetTravelMode: (DayConnectionKey, TravelLegMode, Int?) -> Unit,
    keptConflictIds: Set<String>,
    onKeepConflict: (String) -> Unit,
    canChangeTravelMode: Boolean,
    onCopiedFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    topInset: Dp = 0.dp,
    tripWeather: TripWeather? = null,
    temperatureUnitPreference: TemperatureUnitPreference = TemperatureUnitPreference.AUTO,
    onOpenDayWeather: (DayWeather) -> Unit = {},
    onExploreNearby: (String, String) -> Unit = { _, _ -> },
    onPlanDay: (String, String?) -> Unit,
    onExploreGap: (String, String, String) -> Unit = { _, _, _ -> },
    gapPreview: ExploreGapContent? = null,
    onGapPreviewDurationChange: (Int) -> Unit = {},
    onShareDay: (ItineraryDay) -> Unit = {},
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    val context = LocalContext.current
    val effectiveBookings = remember(snapshot) { TripPlanningLogic.effectiveBookingsForTrip(snapshot) }
    val ticketsByBookingId = remember(tickets) { tickets.groupBy { it.ticket.bookingId } }
    val weatherByDate = remember(tripWeather) {
        val freshWeather = tripWeather?.takeUnless { WeatherFormatting.isWeatherTooStale(it) }
        freshWeather?.days?.associateBy { it.date }.orEmpty()
    }
    val destinationName = snapshot.trip.destination?.name

    val allDays = selectedDayDate == null
    val focusedDays = if (allDays) days else days.filter { it.date == selectedDayDate }
    var collapsedDates by rememberSaveable(
        snapshot.trip.id,
        stateSaver = Saver(save = { ArrayList(it) }, restore = { it.toList() }),
    ) { mutableStateOf(emptyList<String>()) }
    val bookedIds = remember(effectiveBookings) { effectiveBookings.flatMap { it.stopIds }.toSet() }
    val issuesByDay = remember(days, dayRouteStates, bookedIds, snapshot.trip.homeTimeZone) {
        days.associate { day ->
            val route = dayRouteStates[day.date]
            day.date to SchedulePlanningEngine.evaluateDaySchedule(
                day.date, day.stops, route?.dayOrigin, route?.legSummariesByEndpoint.orEmpty(),
                bookedIds, snapshot.trip.homeTimeZone,
            ).issuesByStopId
        }
    }
    @Composable
    fun TravelBefore(day: ItineraryDay, index: Int, stop: ItineraryStop) {
        val route = dayRouteStates[day.date]
        val origin = route?.dayOrigin
        if (stop.progress == PlannerProgress.SKIPPED) return
        val previous = day.stops.subList(0, index).lastOrNull { it.progress != PlannerProgress.SKIPPED }
        val activeGap = gapPreview?.takeIf { it.gap.anchors.afterId == previous?.id && it.gap.anchors.beforeId == stop.id }
        if (activeGap?.selected != null) {
            ExploreGapPreviewRow(activeGap, onGapPreviewDurationChange)
            return
        }
        val fromId = previous?.id ?: origin?.sourceId
        val connection = fromId?.let { DayConnectionKey(it, stop.id) }
        val summary = connection?.let { route?.legSummariesByEndpoint?.get(it.toEndpointPair()) }
        var showModes by remember(connection) { mutableStateOf(false) }
        val changeMode = canChangeTravelMode && !isMutating && summary != null
        val issues = issuesByDay[day.date]?.get(stop.id).orEmpty()
        val (notices, conflicts) = issues.partition { it.severity == NeighborIssueSeverity.UNKNOWN }

        @Composable
        fun ScheduleNotice(issue: NeighborScheduleIssue) {
            key(issue.id) {
                LegConflictBanner(
                    issue = issue,
                    kept = issue.id in keptConflictIds,
                    canEdit = canEdit && !isMutating,
                    onEdit = { onEditStop(stop) },
                    onMove = { onMoveStopToDay(stop) },
                    onChangeMode = if (changeMode) ({ showModes = true }) else null,
                    onKeepConflict = if (issue.severity == NeighborIssueSeverity.CONFLICT) {
                        { onKeepConflict(issue.id) }
                    } else null,
                )
            }
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            if (summary != null) {
                val fromLocation = previous?.let { TripPlanningLogic.stopExitLocation(it, day.date) } ?: origin?.location
                val routeMode = summary.mode.toRouteModeOrNull()
                val handoff = TripPlanningLogic.buildDirectionsHandoff(
                    stop.location, fromLocation.takeIf { routeMode != null }, routeMode ?: RouteMode.WALKING,
                )
                val directions = if (handoff != null && stop.location != null) {
                    {
                        openExternalDirections(context, stop.location, onCopiedFeedback,
                            origin = fromLocation.takeIf { routeMode != null }, mode = routeMode ?: RouteMode.WALKING)
                    }
                } else null
                val hideDisabledEstimate = routingNotice != null && summary.status == TravelLegEstimateStatus.DISABLED
                val estimate = if (summary.durationSeconds != null) {
                    listOfNotNull(
                        SchedulePlanningEngine.formatTravelDuration(summary.durationSeconds),
                        summary.distanceMeters?.let { SchedulePlanningEngine.formatTravelDistance(it) },
                    ).joinToString(" · ")
                } else travelEstimateLabel(summary)
                val canOpen = changeMode || directions != null
                if (!hideDisabledEstimate || canOpen || notices.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (index > 0) {
                        Spacer(
                            Modifier.width(30.dp).height(48.dp).drawBehind {
                                drawLine(
                                    color = colors.divider,
                                    start = Offset(center.x, 0f),
                                    end = Offset(center.x, size.height),
                                    strokeWidth = 2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
                                )
                            },
                        )
                    }
                    Column(Modifier.padding(start = if (index > 0) 8.dp else 0.dp)) {
                        if (previous == null && origin != null) {
                            Text("From ${origin.title}", style = MaterialTheme.typography.labelMedium, color = colors.secondaryText)
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (hideDisabledEstimate) {
                                if (canOpen) {
                                    IconButton(onClick = { showModes = true }) {
                                        Icon(Icons.Rounded.Route, "Travel options", Modifier.size(18.dp), tint = colors.secondaryText)
                                    }
                                }
                            } else {
                                Box(
                                    Modifier.heightIn(min = if (canOpen) 48.dp else 32.dp)
                                        .then(if (canOpen) Modifier.clickable(role = Role.Button, onClickLabel = "Travel options") { showModes = true } else Modifier),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Row(
                                        Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(travelLegModeIcon(summary.mode), summary.mode.label, Modifier.size(15.dp), tint = colors.secondaryText)
                                        Text(estimate, style = MaterialTheme.typography.labelMedium, color = colors.primaryText)
                                        if (canOpen) Icon(Icons.Rounded.ExpandMore, null, Modifier.size(15.dp), tint = colors.secondaryText)
                                    }
                                }
                            }
                            notices.forEach { ScheduleNotice(it) }
                        }
                    }
                }
                if (showModes && (changeMode || directions != null)) {
                    TravelModeDialog(
                        currentMode = summary.mode,
                        currentMinutes = summary.manualDurationMinutes,
                        fromTitle = previous?.title ?: origin?.title.orEmpty(),
                        toTitle = stop.title,
                        onChoose = { mode, minutes ->
                            showModes = false
                            if (changeMode) onSetTravelMode(connection, mode, minutes)
                        },
                        onDismiss = { showModes = false },
                        showModeChoices = changeMode,
                        estimate = estimate,
                        directionsLabel = handoff?.actionLabel,
                        onDirections = directions,
                    )
                }
            } else {
                notices.forEach { ScheduleNotice(it) }
            }
            conflicts.forEach { ScheduleNotice(it) }
            previous?.takeIf { activeGap == null && day.stops.getOrNull(index - 1) == it }?.let { prior ->
                freeMinutesBetween(prior, stop, summary?.durationSeconds)?.let { minutes ->
                    TextButton(onClick = { onExploreGap(day.date, prior.id, stop.id) }) {
                        Icon(Icons.Rounded.Explore, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Explore gap · about ${formatExploreDuration(minutes)} free")
                    }
                }
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topInset + 6.dp, bottom = bottomInset + 24.dp),
    ) {
        if (days.isEmpty()) {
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
            item(key = "no_days_trip") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (isUndated) "No dates set yet" else "No stops yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (isUndated) {
                                "Collect ideas in Saved while dates are open, or set trip dates when you are ready to plan day by day."
                            } else {
                                "Add your first stop to start building the itinerary."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (canEdit && isUndated) {
                                TextButton(onClick = onSetDates) { Text("Set dates") }
                            }
                            if (isUndated) {
                                TextButton(onClick = onGoToSaved) { Text("Go to Saved") }
                            }
                            if (canEdit) {
                                TextButton(onClick = { onAddStop(null) }) { Text("+ Add stop") }
                            }
                        }
                    }
                }
            }
        }
        focusedDays.forEachIndexed { index, day ->
            val dayTint = Color(dayColor(days.indexOf(day)))
            val collapsed = allDays && day.date in collapsedDates
            item(key = "day_meta_${day.date}") {
                if (index > 0) {
                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        color = colors.divider,
                    )
                }
                if (gapPreview?.gap?.anchors?.date == day.date) {
                    GapDayHeading(days.indexOf(day) + 1, day.date)
                    return@item
                }
                DayMetadataHeader(
                    day = day,
                    legs = dayRouteStates[day.date]?.orderedLegSummaries.orEmpty(),
                    dayWeather = weatherByDate[day.date],
                    destinationName = destinationName,
                    temperatureUnitPreference = temperatureUnitPreference,
                    onOpenDayWeather = onOpenDayWeather,
                    dateTint = dayTint.takeIf { allDays },
                    collapsed = collapsed,
                    routingNotice = routingNotice,
                    menuBackdrop = menuBackdrop,
                    onSetOrigin = if (canEdit && snapshot.snapshotVersion >= 2 && !allDays) {
                        { onChangeOrigin(day.date) }
                    } else null,
                    onToggle = if (allDays) {
                        {
                            collapsedDates = if (collapsed) collapsedDates - day.date else collapsedDates + day.date
                        }
                    } else null,
                    canEdit = canEdit,
                    onEditDay = { onEditDay(day) },
                    onShareDay = { onShareDay(day) },
                )
            }
            if (collapsed) return@forEachIndexed

            if (gapPreview == null && canEdit && day.stops.isNotEmpty()) item(key = "planner_${day.date}") {
                val conflict = issuesByDay[day.date].orEmpty().values.any { issues ->
                    issues.any { it.severity == NeighborIssueSeverity.CONFLICT && it.id !in keptConflictIds }
                }
                val rain = weatherByDate[day.date].plannerRainHours().isNotEmpty()
                TextButton(
                    onClick = { onPlanDay(day.date, null) },
                    enabled = !isMutating,
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    Icon(Icons.Rounded.Route, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(when {
                        conflict -> "Review schedule fixes"
                        rain -> "Plan around the rain"
                        else -> "Optimize day"
                    })
                }
            }

            item(key = "events_${day.date}") {
                DayEventRows(snapshot, day, canEdit && snapshot.snapshotVersion >= 2, onStay, onTransport, onChangeOrigin)
            }
            val extras = TripPlanningLogic.buildDayExtras(snapshot, day.date)
            extras.arrivals.forEach { arrival ->
                item(key = "arrival_${day.date}_${arrival.id}") {
                    LinkedDayBannerCard(
                        icon = Icons.Rounded.FlightLand,
                        title = "Arrives ${arrival.end?.time.orEmpty()} · ${arrival.title}",
                        subtitle = arrival.arrivalLocation?.name
                            ?: arrival.arrivalLocation?.address
                            ?: "From ${DateTimeFormatting.formatMapDayPill(arrival.dayDate)}",
                        onClick = { onEditStop(arrival) },
                    )
                }
            }
            extras.checkouts.forEach { checkout ->
                item(key = "checkout_${day.date}_${checkout.id}") {
                    LinkedDayBannerCard(
                        icon = Icons.Rounded.Bed,
                        title = "Check-out · ${checkout.title}",
                        subtitle = listOfNotNull(checkout.end?.time, checkout.location?.address ?: checkout.location?.name)
                            .joinToString(" · "),
                        onClick = { onEditStop(checkout) },
                    )
                }
            }

            val resolvedOrigin = TripEventPlanning.resolveDayOrigin(snapshot, day.date)
            if (day.stops.isEmpty()) {
                item(key = "empty_day_${day.date}") {
                    if (allDays) {
                        Text(
                            "No stops scheduled",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            color = colors.secondaryText,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("No stops scheduled", style = MaterialTheme.typography.titleMedium)
                                if (canEdit) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = { onAddStop(day.date) }) { Text("Add to day") }
                                        TextButton(onClick = { onEditDay(day) }) { Text("Edit day title and note") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val active = day.stops.filterNot { it.progress == PlannerProgress.SKIPPED }
            day.stops.forEachIndexed { stopIndex, stop ->
                item(key = itineraryTravelKey(stop.id)) { TravelBefore(day, stopIndex, stop) }
                item(key = stop.id) {
                    val stopBookings = effectiveBookings.filter { stop.id in it.stopIds }
                    val activeIndex = active.indexOf(stop)
                    val (previousOrigin, previousId) = TripPlanningLogic.resolvePrecedingOrigin(
                        dayDate = day.date,
                        dayStops = if (activeIndex == -1) day.stops else active,
                        stopIndex = if (activeIndex == -1) stopIndex else activeIndex,
                        arrivalsOnDay = extras.arrivals,
                    )
                    val precedingOrigin = if (activeIndex == 0) resolvedOrigin.location else previousOrigin
                    val precedingId = if (activeIndex == 0) resolvedOrigin.key else previousId
                    val incomingMode = precedingId?.let { fromId ->
                        val key = DayConnectionKey(fromId, stop.id)
                        val state = dayRouteStates[day.date]
                        state?.legsByKey?.get(key)?.mode ?: state?.modeByKey?.get(key)?.toRouteModeOrNull()
                    } ?: RouteMode.WALKING
                    val handoff = TripPlanningLogic.buildDirectionsHandoff(
                        destination = stop.location ?: stop.arrivalLocation,
                        origin = precedingOrigin,
                        mode = incomingMode,
                    )
                    TimelineStopItem(
                        stop = stop,
                        number = stopIndex + 1,
                        dayTint = dayTint,
                        selected = selectedStopId == stop.id,
                        linkedBookings = stopBookings,
                        ticketsByBookingId = ticketsByBookingId,
                        tripHomeTimeZone = snapshot.trip.homeTimeZone,
                        canEdit = canEdit,
                        canMoveUp = stopIndex > 0 && !isMutating,
                        canMoveDown = stopIndex < day.stops.lastIndex && !isMutating,
                        actionsEnabled = !isMutating,
                        menuBackdrop = menuBackdrop,
                        onSelect = { onSelectStop(stop) },
                        onExploreNearby = { onExploreNearby(day.date, stop.id) },
                        onUpdateProgress = if (canEdit && gapPreview == null) ({ onPlanDay(day.date, stop.id) }) else null,
                        onShowOnMap = { onOpenMap(stop.id) },
                        directionsLabel = handoff?.actionLabel ?: "Open destination",
                        onDirections = { location ->
                            openExternalDirections(context, location, onCopiedFeedback, origin = precedingOrigin, mode = incomingMode)
                        },
                        onCopyAddress = { address ->
                            copyTextToClipboard(context, "Address", address)
                            onCopiedFeedback("Address copied.")
                        },
                        onOpenTicketShortcut = onOpenTicketShortcut,
                        onEdit = { onEditStop(stop) },
                        onMoveUp = { onMoveStopUp(day.date, stop.id) },
                        onMoveDown = { onMoveStopDown(day.date, stop.id) },
                        onMoveToDay = { onMoveStopToDay(stop) },
                        onLinkBooking = { onLinkBookingForStop(stop) },
                        onDelete = { onDeleteStop(stop) },
                        dayWeather = weatherByDate[day.date],
                        onOpenDayWeather = onOpenDayWeather,
                    )
                }
            }
            extras.stayingNights.forEach { stay ->
                item(key = "stay_${day.date}_${stay.id}") {
                    LinkedDayBannerCard(
                        icon = Icons.Rounded.Bed,
                        title = "Staying tonight · ${stay.title}",
                        subtitle = stay.location?.address ?: stay.location?.name ?: "Tap to view stay",
                        onClick = { onEditStop(stay) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayMetadataHeader(
    day: ItineraryDay,
    legs: List<TravelLegSummary>,
    dayWeather: DayWeather?,
    destinationName: String?,
    temperatureUnitPreference: TemperatureUnitPreference,
    onOpenDayWeather: (DayWeather) -> Unit,
    dateTint: Color?,
    collapsed: Boolean,
    routingNotice: String?,
    menuBackdrop: MenuBackdrop,
    onSetOrigin: (() -> Unit)?,
    onToggle: (() -> Unit)?,
    canEdit: Boolean,
    onEditDay: () -> Unit,
    onShareDay: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val totals = remember(legs) { SchedulePlanningEngine.summarizeTravelTotals(legs) }
    val durationsByMode = remember(legs) {
        legs.filter { it.status == TravelLegEstimateStatus.ESTIMATED || it.status == TravelLegEstimateStatus.MANUAL }
            .groupBy { it.mode }
            .mapValues { (_, legsForMode) -> legsForMode.mapNotNull { it.durationSeconds }.sum() }
    }
    var showTravelDetails by remember(day.date) { mutableStateOf(false) }
    var dayMenuOpen by remember(day.date) { mutableStateOf(false) }
    val hasTravelDetails = routingNotice != null || totals.missingEstimateCount > 0 || totals.estimatedLegCount > 0
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (dateTint != null) {
                val (weekday, number) = DateTimeFormatting.formatDayChipWeekdayAndNumber(day.date)
                Text(
                    "$weekday $number",
                    Modifier.background(dateTint, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp)
                        .semantics { contentDescription = DateTimeFormatting.formatDayHeader(day.date) },
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .then(
                        if (hasTravelDetails) Modifier.clickable(role = Role.Button, onClickLabel = "Travel summary") {
                            showTravelDetails = true
                        } else Modifier,
                    ),
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Text(
                    text = day.title?.takeIf { it.isNotBlank() } ?: "Day plan",
                    style = if (dateTint == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.primaryText,
                    modifier = Modifier.semantics { heading() },
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (day.stops.size == 1) "1 stop" else "${day.stops.size} stops",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.secondaryText,
                    )
                    durationsByMode.forEach { (mode, duration) ->
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(travelLegModeIcon(mode), mode.label, Modifier.size(15.dp), tint = colors.secondaryText)
                            Text(SchedulePlanningEngine.formatTravelDuration(duration),
                                style = MaterialTheme.typography.labelMedium, color = colors.secondaryText)
                        }
                    }
                    if (totals.loadingCount > 0 && durationsByMode.isEmpty()) {
                        Text("Calculating", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                    } else if (totals.missingEstimateCount > 0 && durationsByMode.isNotEmpty()) {
                        Text("Partial estimates", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                    }
                    if (hasTravelDetails) {
                        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp), tint = colors.secondaryText)
                    }
                }
            }
            IconButton(onClick = onShareDay) {
                Icon(
                    Icons.Rounded.Share,
                    "Share itinerary for ${DateTimeFormatting.formatDayHeader(day.date)}",
                    Modifier.size(20.dp),
                    tint = colors.primaryText,
                )
            }
            if (onToggle != null) {
                IconButton(onClick = onToggle) {
                    Icon(
                        if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                        if (collapsed) "Expand day" else "Collapse day",
                        tint = colors.secondaryText,
                    )
                }
            } else if (canEdit) {
                Box {
                    IconButton(onClick = { if (onSetOrigin == null) onEditDay() else dayMenuOpen = true }) {
                        Icon(
                            Icons.Outlined.Edit,
                            if (onSetOrigin == null) "Edit day title and note" else "Day options",
                            Modifier.size(20.dp),
                            tint = colors.primaryText,
                        )
                    }
                    if (onSetOrigin != null) {
                        ActionMenu(dayMenuOpen, menuBackdrop, { dayMenuOpen = false }) {
                            MenuAction("Edit day title and note", Icons.Outlined.Edit) {
                                dayMenuOpen = false
                                onEditDay()
                            }
                            MenuAction("Set day origin", Icons.Rounded.Place) {
                                dayMenuOpen = false
                                onSetOrigin()
                            }
                        }
                    }
                }
            }
        }
        if (dayWeather != null) {
            DayWeatherPill(
                dayWeather = dayWeather,
                destinationName = destinationName,
                unitPreference = temperatureUnitPreference,
                onClick = { onOpenDayWeather(dayWeather) },
            )
        }
        if (!collapsed && !day.notes.isNullOrBlank()) {
            Text(day.notes, style = MaterialTheme.typography.bodyMedium, color = colors.secondaryText)
        }
    }
    if (showTravelDetails) {
        AlertDialog(
            onDismissRequest = { showTravelDetails = false },
            title = { Text("Travel summary") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    routingNotice?.let { Text(it) }
                    SchedulePlanningEngine.formatTravelTotalsSummary(totals)?.let { Text(it) }
                }
            },
            confirmButton = { TextButton(onClick = { showTravelDetails = false }) { Text("Done") } },
        )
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
    selected: Boolean,
    linkedBookings: List<TripBooking>,
    ticketsByBookingId: Map<String, List<TicketWithOfflineState>>,
    tripHomeTimeZone: String?,
    canEdit: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    actionsEnabled: Boolean,
    menuBackdrop: MenuBackdrop,
    onSelect: () -> Unit,
    onExploreNearby: () -> Unit,
    onUpdateProgress: (() -> Unit)?,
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
    dayTint: Color,
    dayWeather: DayWeather? = null,
    onOpenDayWeather: (DayWeather) -> Unit = {},
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    var menuOpen by remember(stop.id) { mutableStateOf(false) }

    val schedule = remember(stop, tripHomeTimeZone) {
        DateTimeFormatting.formatStopTimeRange(stop.dayDate, stop.start, stop.end, tripHomeTimeZone)
    }
    val timeText = stop.start?.time
    val noteTime = buildList {
        val startZone = stop.start?.timeZone ?: tripHomeTimeZone
        DateTimeFormatting.shortZoneLabel(startZone.takeIf { it != tripHomeTimeZone })?.let(::add)
        val end = stop.end
        if (end != null) {
            val endZone = end.timeZone ?: startZone
            add(listOfNotNull(
                "Until ${end.time}",
                DateTimeFormatting.shortZoneLabel(endZone.takeIf { it != tripHomeTimeZone || it != startZone }),
                schedule?.dayOffsetBadge,
            ).joinToString(" "))
        } else {
            stop.durationMinutes?.let(SchedulePlanningEngine::formatVisitDuration)?.takeIf(String::isNotBlank)?.let(::add)
        }
    }.joinToString(" · ")
    val inlineTime = LocalDensity.current.fontScale < 1.25f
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

    val cardBg by animateColorAsState(
        targetValue = if (selected) colors.selected else Color.Transparent,
        animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
        label = "Stop selection",
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(14.dp)).background(cardBg)
            .clickable(onClick = onSelect)
            .padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.padding(top = 5.dp).size(30.dp).background(dayTint, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (stop.progress == PlannerProgress.COMPLETED) {
                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
            } else Text(number.toString(), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        if (inlineTime) {
            Text(
                timeText.orEmpty(),
                Modifier.padding(top = 10.dp).width(43.dp),
                style = TabularTimeStyle.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold),
                color = colors.primaryText,
                maxLines = 1,
            )
        }
        Column(
            modifier = Modifier.weight(1f).padding(vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!inlineTime && timeText != null) {
                Text(timeText, style = TabularTimeStyle, color = colors.secondaryText)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stop.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.primaryText,
                )
                if (primaryBooking != null) {
                    Row(
                        Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Outlined.ConfirmationNumber, null, Modifier.size(12.dp), tint = colors.primaryText)
                        Text("Booked", style = MaterialTheme.typography.labelSmall, color = colors.primaryText)
                    }
                }
            }
            if (stop.progress != PlannerProgress.PLANNED) {
                Text(
                    listOfNotNull(stop.progress.label, stop.departureTime?.let { "Leave at $it" }).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (!addressLine.isNullOrBlank()) {
                Text(
                    addressLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = if (selected) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (stop.progress != PlannerProgress.DELAYED && noteTime.isNotBlank() && noteTime != timeText) {
                Text(noteTime, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
            }
            val weatherCue = remember(stop, dayWeather) {
                WeatherFormatting.findStopWeatherCue(stop, dayWeather)
            }
            if (weatherCue != null && dayWeather != null) {
                StopWeatherCueBadge(
                    cue = weatherCue,
                    onClick = { onOpenDayWeather(dayWeather) },
                )
            }
            if (!stop.notes.isNullOrBlank()) {
                Text(
                    stop.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = if (selected) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Expanded quick actions when row is tapped
            AnimatedVisibility(
                visible = selected && (directionsTarget != null || primaryBooking != null || onUpdateProgress != null),
                enter = IllucMotion.expandEnter(reducedMotion),
                exit = IllucMotion.collapseExit(reducedMotion),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onUpdateProgress != null) {
                        TextButton(onClick = onUpdateProgress) { Text("Update progress") }
                    }
                    if (primaryBooking != null) {
                        TextButton(onClick = { onOpenTicketShortcut(primaryBooking, primaryBookingTickets, stop.id) }) {
                            Text(if (primaryBookingTickets.isNotEmpty()) "View ticket" else "Open booking")
                        }
                    }
                    if (directionsTarget != null) {
                        TextButton(onClick = { onDirections(directionsTarget) }) { Text(directionsLabel) }
                        if (directionsTarget.point() != null) {
                            TextButton(onClick = onShowOnMap) { Text("Show on map") }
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
                if (onUpdateProgress != null) {
                    MenuAction("Update progress", Icons.Rounded.Schedule) { menuOpen = false; onUpdateProgress() }
                }
                MenuAction("Explore nearby", Icons.Rounded.Explore) { menuOpen = false; onExploreNearby() }
                if (stop.location.point() != null || stop.arrivalLocation.point() != null) {
                    MenuAction("Show on map", Icons.Outlined.Map) { menuOpen = false; onShowOnMap() }
                }
                if (primaryBooking != null) {
                    MenuAction("Open booking", Icons.Outlined.ConfirmationNumber) {
                        menuOpen = false
                        onOpenTicketShortcut(primaryBooking, primaryBookingTickets, stop.id)
                    }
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
}
