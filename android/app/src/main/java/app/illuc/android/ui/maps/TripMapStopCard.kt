package app.illuc.android.ui.maps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.RouteMode
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.screens.openExternalDirections
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripEventPlanning
import app.illuc.android.util.TripPlanningLogic

internal data class MapStopCardActions(
    val onEditStop: (ItineraryStop) -> Unit,
    val onMoveStopToDay: (ItineraryStop) -> Unit,
    val onMoveStopUp: (ItineraryStop) -> Unit,
    val onMoveStopDown: (ItineraryStop) -> Unit,
    val onLinkBookingForStop: (ItineraryStop) -> Unit,
    val onDeleteStop: (ItineraryStop) -> Unit,
    val onOpenTicketShortcut: (TripBooking, List<TicketWithOfflineState>, String) -> Unit,
)

@Composable
internal fun MapStopCardContent(
    snapshot: TripSnapshot,
    selectedStop: ItineraryStop,
    cardStopId: String?,
    selectedDayDate: String?,
    days: List<ItineraryDay>,
    dayRouteStates: Map<String, DayRouteState>,
    effectiveBookings: List<TripBooking>,
    ticketsByBookingId: Map<String, List<TicketWithOfflineState>>,
    canEdit: Boolean,
    isMutating: Boolean,
    menuBackdrop: MenuBackdrop,
    actions: MapStopCardActions,
    onClear: () -> Unit,
    onFitAll: () -> Unit,
    onCopiedFeedback: (String) -> Unit,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    var menuOpen by remember(selectedStop.id) { mutableStateOf(false) }
    val dayStops = days.firstOrNull { it.date == selectedStop.dayDate }?.stops.orEmpty()
    val stopIndex = dayStops.indexOfFirst { it.id == selectedStop.id }
    val stopNumber = (stopIndex + 1).coerceAtLeast(1)
    val stopBookings = remember(effectiveBookings, selectedStop.id) {
        effectiveBookings.filter { selectedStop.id in it.stopIds }
    }
    val primaryBooking = stopBookings.firstOrNull()
    val bookingTickets = primaryBooking?.let { ticketsByBookingId[it.id].orEmpty() }.orEmpty()
    val isArrivalPin = cardStopId?.startsWith("arrival/") == true
    val targetLocation = if (isArrivalPin) {
        selectedStop.arrivalLocation ?: selectedStop.location
    } else {
        selectedStop.location ?: selectedStop.arrivalLocation
    }
    val selectedDayArrivals = remember(snapshot, selectedStop.dayDate) {
        TripPlanningLogic.buildDayExtras(snapshot, selectedStop.dayDate).arrivals
    }
    val (precedingOrigin, precedingFromId) = if (!isArrivalPin && stopIndex == 0) {
        val origin = TripEventPlanning.resolveDayOrigin(snapshot, selectedStop.dayDate)
        origin.location to origin.key
    } else if (!isArrivalPin && stopIndex > 0) {
        TripPlanningLogic.resolvePrecedingOrigin(
            dayDate = selectedStop.dayDate,
            dayStops = dayStops,
            stopIndex = stopIndex,
            arrivalsOnDay = selectedDayArrivals,
        )
    } else {
        null to null
    }
    val plannedMode = precedingFromId?.let { fromId ->
        val dayRouteState = dayRouteStates[selectedStop.dayDate]
        val connKey = DayConnectionKey(fromId, selectedStop.id)
        dayRouteState?.legsByKey?.get(connKey)?.mode
            ?: dayRouteState?.modeByKey?.get(connKey)?.toRouteModeOrNull()
    } ?: RouteMode.WALKING
    val stopDirectionsHandoff = TripPlanningLogic.buildDirectionsHandoff(
        destination = targetLocation,
        origin = precedingOrigin,
        mode = plannedMode,
    )
    val timeRange = remember(selectedStop, snapshot.trip.homeTimeZone) {
        DateTimeFormatting.formatStopTimeRange(
            dayDate = selectedStop.dayDate,
            start = selectedStop.start,
            end = selectedStop.end,
            fallbackTimeZone = snapshot.trip.homeTimeZone,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = colors.action,
            modifier = Modifier.size(30.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = if (isArrivalPin) {
                        if (selectedDayDate != null && selectedDayDate != selectedStop.dayDate) "A" else "${stopNumber}A"
                    } else stopNumber.toString(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.onAction,
                )
            }
        }
        Text(
            text = selectedStop.title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = colors.primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, "Clear selection") }
        Box {
            IconButton(onClick = { menuOpen = true }, enabled = !isMutating) {
                Icon(Icons.Rounded.MoreHoriz, "Stop options", tint = colors.primaryText)
            }
            ActionMenu(menuOpen, menuBackdrop, { menuOpen = false }) {
                MenuAction("Fit all pins", Icons.Rounded.CenterFocusStrong) {
                    menuOpen = false
                    onFitAll()
                }
                if (canEdit) {
                    MenuAction("Edit stop", Icons.Outlined.Edit) {
                        menuOpen = false
                        actions.onEditStop(selectedStop)
                    }
                    MenuAction("Link booking", Icons.Rounded.Link) {
                        menuOpen = false
                        actions.onLinkBookingForStop(selectedStop)
                    }
                    MenuAction("Move to another day", Icons.Outlined.CalendarMonth) {
                        menuOpen = false
                        actions.onMoveStopToDay(selectedStop)
                    }
                    MenuAction("Move up", Icons.Rounded.ArrowUpward, enabled = stopIndex > 0) {
                        menuOpen = false
                        actions.onMoveStopUp(selectedStop)
                    }
                    MenuAction("Move down", Icons.Rounded.ArrowDownward, enabled = stopIndex in 0 until dayStops.lastIndex) {
                        menuOpen = false
                        actions.onMoveStopDown(selectedStop)
                    }
                    MenuAction("Delete stop", Icons.Rounded.DeleteOutline, destructive = true) {
                        menuOpen = false
                        actions.onDeleteStop(selectedStop)
                    }
                }
            }
        }
    }

    val subtitle = listOfNotNull(
        timeRange?.primary,
        targetLocation?.address?.takeIf { it.isNotBlank() }
            ?: targetLocation?.name?.takeIf { it.isNotBlank() && it != selectedStop.title },
    ).joinToString(" · ")
    if (subtitle.isNotBlank()) {
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (primaryBooking != null) {
            IllucActionButton(
                onClick = { actions.onOpenTicketShortcut(primaryBooking, bookingTickets, selectedStop.id) },
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ConfirmationNumber,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = if (bookingTickets.isNotEmpty()) "View ticket" else "View booking",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (targetLocation != null && stopDirectionsHandoff != null) {
            IllucActionButton(
                onClick = {
                    openExternalDirections(
                        context = context,
                        location = targetLocation,
                        onFallbackCopy = onCopiedFeedback,
                        origin = precedingOrigin,
                        mode = plannedMode,
                    )
                },
                secondary = true,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.NorthEast,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stopDirectionsHandoff.actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        } else if (canEdit) {
            IllucActionButton(
                onClick = { actions.onEditStop(selectedStop) },
                secondary = true,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
            ) {
                Icon(Icons.Rounded.Place, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Add location",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
