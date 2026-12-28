package app.illuc.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.TransportMode
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.model.TripTransportSegment
import app.illuc.android.util.TripEventPlanning

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DayEventRows(
    snapshot: TripSnapshot,
    day: ItineraryDay,
    canEdit: Boolean,
    onStay: (TripStay) -> Unit,
    onTransport: (TripTransport) -> Unit,
    onChangeOrigin: (String) -> Unit,
    onNotice: (String) -> Unit,
) {
    val context = LocalContext.current
    val origin = TripEventPlanning.resolveDayOrigin(snapshot, day.date)
    val originLocation = origin.location
    val destination = day.stops.firstOrNull()?.let { it.location ?: it.arrivalLocation }
    val hasOverride = day.origin != null
    if (origin.label != null || (canEdit && (hasOverride || day.stops.isNotEmpty()))) {
        EventCard(origin.label?.let { "Start from · $it" } ?: "Day origin") {
            if (origin.tentative) Text("Tentative stay", style = MaterialTheme.typography.bodySmall)
            if (origin.overlappingStays.size > 1) Text("Overlapping stays", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canEdit) TextButton(onClick = { onChangeOrigin(day.date) }) { Text("Change") }
                if (originLocation != null && destination != null) {
                    TextButton(onClick = { openExternalDirections(context, destination, onNotice, originLocation) }) {
                        Text("Directions to stop 1")
                    }
                }
            }
        }
    }
    snapshot.stays.forEach { stay ->
        if (stay.checkInDate == day.date) {
            StayEventRow(stay, "Check-in · ${stay.title}", stay.checkInTime, onStay)
        }
        if (stay.checkOutDate == day.date) {
            StayEventRow(stay, "Checkout · ${stay.title}", stay.checkOutTime, onStay)
        }
    }
    TripEventPlanning.arrivals(snapshot, day.date).forEach { (journey, segment) ->
        EventCard("Arrival · ${journey.title}", onClick = { onTransport(journey) }) {
            Text(segmentEndpoint(segment.arrivalLocation?.name, segment.arrivalDate, segment.arrivalTime, segment.arrivalTimeZone))
        }
    }
    TripEventPlanning.visibleSegments(snapshot)
        .filter { it.segment.departureDate == day.date }
        .sortedBy { it.segment.departureTime ?: "99:99" }
        .forEach { (journey, segment) ->
            EventCard(journey.title, onClick = { onTransport(journey) }) { SegmentSummary(journey, segment) }
        }
}

@Composable
internal fun StayEventRow(stay: TripStay, onStay: (TripStay) -> Unit) =
    StayEventRow(stay, stay.title, listOfNotNull(stay.checkInDate, stay.checkOutDate).joinToString(" to "), onStay)

@Composable
private fun StayEventRow(stay: TripStay, title: String, dateOrTime: String?, onStay: (TripStay) -> Unit) {
    EventCard(title, onClick = { onStay(stay) }) {
        val detail = listOfNotNull(dateOrTime?.takeIf { it.isNotBlank() }, stay.timeZone, stay.location?.address,
            if (stay.tentative) "Tentative" else null,
            if (stay.needsReview) "Review dates" else null,
        ).joinToString(" · ")
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun JourneyEventRow(journey: TripTransport, onTransport: (TripTransport) -> Unit) {
    EventCard(journey.title, onClick = { onTransport(journey) }) {
        if (!journey.showOnItinerary) Text("Kept in Bookings", style = MaterialTheme.typography.bodySmall)
        journey.segments.sortedBy { it.position }.forEach { SegmentSummary(journey, it) }
    }
}

@Composable
private fun SegmentSummary(journey: TripTransport, segment: TripTransportSegment) {
    val mode = segment.mode ?: journey.mode
    val custom = if (segment.mode == null) journey.customModeLabel else segment.customModeLabel
    val label = if (mode == TransportMode.CUSTOM) custom ?: mode.label else mode.label
    Text(listOfNotNull(label, segment.carrier, segment.serviceNumber).joinToString(" · "), style = MaterialTheme.typography.labelMedium)
    val departure = segmentEndpoint(segment.departureLocation?.name, segment.departureDate, segment.departureTime, segment.departureTimeZone)
    val arrival = segmentEndpoint(segment.arrivalLocation?.name, segment.arrivalDate, segment.arrivalTime, segment.arrivalTimeZone)
    if (departure.isNotEmpty()) Text(departure, style = MaterialTheme.typography.bodySmall)
    if (arrival.isNotEmpty()) Text(arrival, style = MaterialTheme.typography.bodySmall)
}

private fun segmentEndpoint(name: String?, date: String?, time: String?, zone: String?) =
    listOfNotNull(name, date, time, zone).joinToString(" · ")

@Composable
private fun EventCard(title: String, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}
