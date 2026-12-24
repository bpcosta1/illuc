package app.illuc.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.illuc.android.data.model.BookingReference
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.CoastalHeroBanner
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.DatePickerField
import app.illuc.android.ui.components.GlassActionButton
import app.illuc.android.ui.components.GlassControlSurface
import app.illuc.android.ui.components.IllucDatePickerDialog
import app.illuc.android.ui.components.OfflineAndSyncStrip
import app.illuc.android.ui.components.rememberGlassSource
import app.illuc.android.ui.components.stopCategoryIcon
import app.illuc.android.ui.maps.LocationProvenance
import app.illuc.android.ui.state.MoveStopDialogState
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.TabularTimeStyle
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TimeZoneCatalog
import com.kyant.backdrop.backdrops.layerBackdrop

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TripDetailScreen(
    snapshot: TripSnapshot,
    selectedDayFilter: String?,
    isOnline: Boolean,
    isRefreshing: Boolean,
    isMutating: Boolean,
    errorText: String?,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onEditTrip: (Trip) -> Unit,
    onOpenTripMap: (String?) -> Unit,
    onOpenMembers: () -> Unit,
    onDeleteTrip: (Trip) -> Unit,
    onSelectDayFilter: (String?) -> Unit,
    onAddStop: (dayDate: String?) -> Unit,
    onEditStop: (ItineraryStop) -> Unit,
    onDeleteStop: (ItineraryStop) -> Unit,
    onMoveStopUp: (dayDate: String, stopId: String) -> Unit,
    onMoveStopDown: (dayDate: String, stopId: String) -> Unit,
    onOpenMoveStopDialog: (ItineraryStop) -> Unit,
    onCopiedFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    val canEdit = snapshot.trip.role.canEdit
    val isOwner = snapshot.trip.role.isOwner
    val displayDays = remember(snapshot) { DateTimeFormatting.buildDisplayDays(snapshot) }
    val visibleDays = remember(displayDays, selectedDayFilter) {
        if (selectedDayFilter == null) displayDays else displayDays.filter { it.date == selectedDayFilter }
    }

    var pendingDeleteTrip by remember { mutableStateOf(false) }
    var pendingDeleteStop by remember { mutableStateOf<ItineraryStop?>(null) }

    if (pendingDeleteTrip) {
        ConfirmDestructiveDialog(
            title = "Delete trip?",
            body = "Delete \"${snapshot.trip.title}\" and all of its stops and booking references on the server?",
            confirmLabel = "Delete trip",
            onConfirm = {
                pendingDeleteTrip = false
                onDeleteTrip(snapshot.trip)
            },
            onDismiss = { pendingDeleteTrip = false },
        )
    }

    pendingDeleteStop?.let { stop ->
        ConfirmDestructiveDialog(
            title = "Delete stop?",
            body = "Remove \"${stop.title}\" and its booking references from ${DateTimeFormatting.formatDayHeader(stop.dayDate)}?",
            confirmLabel = "Delete stop",
            onConfirm = {
                pendingDeleteStop = null
                onDeleteStop(stop)
            },
            onDismiss = { pendingDeleteStop = null },
        )
    }

    val listBackdrop = rememberGlassSource()
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.canvas,
        floatingActionButton = {
            if (canEdit) {
                GlassActionButton(
                    onClick = { onAddStop(selectedDayFilter) },
                    backdrop = listBackdrop,
                    modifier = Modifier.navigationBarsPadding().defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Add stop")
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
                .then(listBackdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier).background(colors.canvas),
            contentPadding = PaddingValues(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "hero") {
                val heroBackdrop = rememberGlassSource()
                CoastalHeroBanner(height = 152.dp, backdrop = heroBackdrop) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showBackButton) {
                            GlassControlSurface(
                                backdrop = heroBackdrop,
                                shape = CircleShape,
                                contentPadding = PaddingValues(10.dp),
                                onClick = onBack,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back to trips",
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.width(8.dp))
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassControlSurface(
                                backdrop = heroBackdrop,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                onClick = onOpenMembers,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Group,
                                        contentDescription = null,
                                        tint = colors.primaryText,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = if (isOwner) "Share" else "Members",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.primaryText,
                                    )
                                }
                            }

                            if (canEdit) {
                                GlassControlSurface(
                                    backdrop = heroBackdrop,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    onClick = { onEditTrip(snapshot.trip) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = null,
                                            tint = colors.primaryText,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Edit trip",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.primaryText,
                                        )
                                    }
                                }
                            }

                            if (isOwner) {
                                GlassControlSurface(
                                    backdrop = heroBackdrop,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(10.dp),
                                    onClick = { pendingDeleteTrip = true },
                                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete trip",
                                        tint = colors.error,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "trip_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = snapshot.trip.title,
                        style = MaterialTheme.typography.headlineLarge,
                        color = colors.primaryText,
                        modifier = Modifier.semantics { heading() },
                    )

                    val dateRange = DateTimeFormatting.formatDateRange(
                        snapshot.trip.startDate,
                        snapshot.trip.endDate,
                    )
                    val homeZoneLabel = TimeZoneCatalog.formatDisplayLabel(snapshot.trip.homeTimeZone)
                    if (dateRange != null || !homeZoneLabel.isNullOrBlank()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (dateRange != null) {
                                Text(
                                    text = dateRange,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.action,
                                )
                            }
                            if (!homeZoneLabel.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = null,
                                        tint = colors.secondaryText,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = homeZoneLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                    )
                                }
                            }
                        }
                    }

                    if (!canEdit || snapshot.trip.memberCount > 1) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (!canEdit) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.selected,
                                ) {
                                    Text(
                                        text = "View only",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.primaryText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            if (snapshot.trip.memberCount > 1) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.surface,
                                    border = BorderStroke(1.dp, colors.divider),
                                ) {
                                    Text(
                                        text = "${snapshot.trip.memberCount} members",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.secondaryText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (!snapshot.trip.description.isNullOrBlank()) {
                        Text(
                            text = snapshot.trip.description,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.secondaryText,
                        )
                    }

                    GlassActionButton(secondary = true, onClick = { onOpenTripMap(null) }) {
                        Icon(Icons.Rounded.Place, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open trip map")
                    }

                    OfflineAndSyncStrip(
                        isOnline = isOnline,
                        lastRefreshedLabel = DateTimeFormatting.formatLastRefreshed(snapshot.lastRefreshedAt),
                        isRefreshing = isRefreshing || isMutating,
                        onRefresh = onRefresh,
                        errorText = errorText,
                    )
                }
            }

            if (displayDays.isNotEmpty()) {
                item(key = "day_selector") {
                    CompactDaySelector(
                        days = displayDays,
                        selectedDay = selectedDayFilter,
                        onSelectDay = onSelectDayFilter,
                    )
                }
            }

            if (visibleDays.isEmpty()) {
                item(key = "no_days") {
                    EmptyDayCard(
                        title = "No stops planned yet",
                        subtitle = if (canEdit) {
                            "Add your first flight, hotel, meal, or activity to build this itinerary."
                        } else {
                            "No stops have been added to this itinerary yet."
                        },
                        canEdit = canEdit,
                        onAddStop = { onAddStop(null) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            } else {
                for (day in visibleDays) {
                    item(key = "day_header_${day.date}") {
                        DaySectionHeader(
                            day = day,
                            canEdit = canEdit,
                            onAddStopForDay = { onAddStop(day.date) },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }

                    if (day.stops.isEmpty()) {
                        item(key = "empty_${day.date}") {
                            EmptyDayCard(
                                title = "Open day",
                                subtitle = "Nothing scheduled on ${DateTimeFormatting.formatDayHeader(day.date)} yet.",
                                canEdit = canEdit,
                                onAddStop = { onAddStop(day.date) },
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    } else {
                        items(
                            items = day.stops,
                            key = { it.id },
                        ) { stop ->
                            val index = day.stops.indexOfFirst { it.id == stop.id }
                            StopTimelineCard(
                                stop = stop,
                                tripHomeTimeZone = snapshot.trip.homeTimeZone,
                                canEdit = canEdit,
                                canMoveUp = index > 0 && !isMutating,
                                canMoveDown = index in 0 until day.stops.lastIndex && !isMutating,
                                actionsEnabled = !isMutating,
                                onEdit = { onEditStop(stop) },
                                onMoveUp = { onMoveStopUp(day.date, stop.id) },
                                onMoveDown = { onMoveStopDown(day.date, stop.id) },
                                onMoveToDay = { onOpenMoveStopDialog(stop) },
                                onDelete = { pendingDeleteStop = stop },
                                onCopyText = { label, value ->
                                    copyToClipboard(context, label, value)
                                    onCopiedFeedback("$label copied.")
                                },
                                onOpenMap = { location ->
                                    val arrival = stop.arrivalLocation
                                    val departure = stop.location
                                    val arrivalPin = location === arrival && arrival.latitude != null && arrival.longitude != null &&
                                        departure?.latitude != null && departure.longitude != null &&
                                        (arrival.latitude != departure.latitude || arrival.longitude != departure.longitude)
                                    onOpenTripMap(if (arrivalPin) "arrival/${stop.id}" else stop.id)
                                },
                                onOpenUrl = { url -> openExternalUrl(context, url) },
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactDaySelector(
    days: List<ItineraryDay>,
    selectedDay: String?,
    onSelectDay: (String?) -> Unit,
) {
    val colors = LocalIllucColors.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all_days") {
            val selected = selectedDay == null
            Surface(
                shape = CircleShape,
                color = if (selected) colors.action else colors.surface,
                border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable { onSelectDay(null) },
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "All days (${days.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) colors.onAction else colors.primaryText,
                    )
                }
            }
        }

        items(days, key = { it.date }) { day ->
            val selected = selectedDay == day.date
            val (weekday, shortDate) = DateTimeFormatting.formatDayChipParts(day.date)
            Surface(
                shape = CircleShape,
                color = if (selected) colors.action else colors.surface,
                border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable { onSelectDay(day.date) },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "$weekday $shortDate",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) colors.onAction else colors.primaryText,
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (selected) {
                            colors.onAction.copy(alpha = 0.20f)
                        } else {
                            colors.selected
                        },
                    ) {
                        Text(
                            text = day.stops.size.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) colors.onAction else colors.primaryText,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DaySectionHeader(
    day: ItineraryDay,
    canEdit: Boolean,
    onAddStopForDay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = DateTimeFormatting.formatDayHeader(day.date),
                style = MaterialTheme.typography.titleLarge,
                color = colors.primaryText,
                modifier = Modifier.semantics { heading() },
            )
            DateTimeFormatting.parseLocalDate(day.date)?.year?.let { year ->
                Text(
                    text = year.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
        if (canEdit) {
            TextButton(
                onClick = onAddStopForDay,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add stop")
            }
        }
    }
}

@Composable
private fun EmptyDayCard(
    title: String,
    subtitle: String,
    canEdit: Boolean,
    onAddStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.primaryText,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            if (canEdit) {
                Spacer(modifier = Modifier.width(12.dp))
                GlassActionButton(
                    secondary = true,
                    onClick = onAddStop,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Add stop")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StopTimelineCard(
    stop: ItineraryStop,
    tripHomeTimeZone: String?,
    canEdit: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    actionsEnabled: Boolean,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToDay: () -> Unit,
    onDelete: () -> Unit,
    onCopyText: (label: String, value: String) -> Unit,
    onOpenMap: (PlaceLocation) -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val timeRange = remember(stop, tripHomeTimeZone) {
        DateTimeFormatting.formatStopTimeRange(
            dayDate = stop.dayDate,
            start = stop.start,
            end = stop.end,
            fallbackTimeZone = tripHomeTimeZone,
        )
    }

    // Opaque solid surface for itinerary details and booking references
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.divider),
        shadowElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top row: category badge + tabular local time + overnight badge (wraps cleanly on narrow screens)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.selected,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = stopCategoryIcon(stop.category),
                            contentDescription = stop.category.label,
                            tint = colors.action,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = stop.category.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.primaryText,
                        )
                    }
                }

                if (timeRange != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = colors.secondaryText,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = timeRange.primary,
                            style = TabularTimeStyle,
                            color = colors.primaryText,
                        )
                        if (timeRange.dayOffsetBadge != null) {
                            Surface(
                                shape = CircleShape,
                                color = colors.sunsetAccent,
                            ) {
                                Text(
                                    text = timeRange.dayOffsetBadge,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (colors.isDark) colors.canvas else colors.primaryText,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stop.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText,
                )
                if (timeRange?.secondaryDetail != null) {
                    Text(
                        text = timeRange.secondaryDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }

            if (stop.location != null) {
                LocationDetailBlock(
                    label = if (stop.arrivalLocation != null) "Departure / Origin" else "Location",
                    location = stop.location,
                    onCopy = { onCopyText("Address", stop.location.address ?: stop.location.name) },
                    onOpenMap = { onOpenMap(stop.location) },
                )
            }

            if (stop.arrivalLocation != null) {
                LocationDetailBlock(
                    label = "Arrival",
                    location = stop.arrivalLocation,
                    onCopy = {
                        onCopyText(
                            "Arrival address",
                            stop.arrivalLocation.address ?: stop.arrivalLocation.name,
                        )
                    },
                    onOpenMap = { onOpenMap(stop.arrivalLocation) },
                )
            }

            if (!stop.notes.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.canvas,
                ) {
                    Text(
                        text = stop.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primaryText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                    )
                }
            }

            if (stop.bookings.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Bookings",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.secondaryText,
                    )
                    for (booking in stop.bookings) {
                        BookingRow(
                            booking = booking,
                            onCopyCode = { onCopyText("Booking code", booking.referenceCode) },
                            onOpenUrl = booking.url?.let { url -> { onOpenUrl(url) } },
                        )
                    }
                }
            }

            if (canEdit) {
                HorizontalDivider(color = colors.divider)

                // Non-gesture accessible controls for reordering, moving across days, editing, and removing
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(
                            onClick = onMoveUp,
                            enabled = canMoveUp,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = "Move stop earlier",
                            )
                        }
                        IconButton(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = "Move stop later",
                            )
                        }
                        IconButton(
                            onClick = onMoveToDay,
                            enabled = actionsEnabled,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                                contentDescription = "Move stop to another day",
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(
                            onClick = onEdit,
                            enabled = actionsEnabled,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Edit")
                        }
                        IconButton(
                            onClick = onDelete,
                            enabled = actionsEnabled,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete stop",
                                tint = colors.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationDetailBlock(
    label: String,
    location: PlaceLocation,
    onCopy: () -> Unit,
    onOpenMap: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.LocationOn,
            contentDescription = label,
            tint = colors.action,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = location.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.primaryText,
            )
            if (!location.address.isNullOrBlank()) {
                Text(
                    text = location.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            if (location.latitude != null && location.longitude != null) {
                Text(
                    text = "${"%.5f".format(location.latitude)}, ${"%.5f".format(location.longitude)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            LocationProvenance(location)
        }
        Row {
            IconButton(
                onClick = onCopy,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy address",
                    tint = colors.secondaryText,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onOpenMap,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Map,
                    contentDescription = "Show on trip map",
                    tint = colors.action,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun BookingRow(
    booking: BookingReference,
    onCopyCode: () -> Unit,
    onOpenUrl: (() -> Unit)?,
) {
    val colors = LocalIllucColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.canvas,
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ConfirmationNumber,
                contentDescription = "Booking reference",
                tint = colors.action,
                modifier = Modifier.size(18.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (!booking.provider.isNullOrBlank()) {
                    Text(
                        text = booking.provider,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = booking.referenceCode,
                    style = TabularTimeStyle,
                    color = colors.primaryText,
                )
                if (!booking.notes.isNullOrBlank()) {
                    Text(
                        text = booking.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
            IconButton(
                onClick = onCopyCode,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy booking reference",
                    tint = colors.action,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (onOpenUrl != null) {
                IconButton(
                    onClick = onOpenUrl,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Open booking link",
                        tint = colors.action,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun MoveStopDialog(
    state: MoveStopDialogState,
    availableDays: List<String>,
    onUpdateTarget: (dayDate: String, position: Int?) -> Unit,
    onConfirm: () -> Unit,
    onReloadTrip: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        IllucDatePickerDialog(
            initialIsoDate = state.targetDayDate,
            onSelect = { date ->
                onUpdateTarget(date, state.targetPosition)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "Move \"${state.stop.title}\"",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.conflict != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.errorContainer,
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = state.conflict.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.error,
                            )
                            TextButton(onClick = onReloadTrip) {
                                Text("Reload latest trip")
                            }
                        }
                    }
                }

                if (availableDays.isNotEmpty()) {
                    Text(
                        text = "Choose a day",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.secondaryText,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableDays, key = { it }) { date ->
                            val selected = state.targetDayDate == date
                            Surface(
                                shape = CircleShape,
                                color = if (selected) colors.action else colors.canvas,
                                border = BorderStroke(1.dp, if (selected) colors.action else colors.divider),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable {
                                        onUpdateTarget(date, state.targetPosition)
                                    },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = DateTimeFormatting.formatDayHeader(date),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) colors.onAction else colors.primaryText,
                                    )
                                }
                            }
                        }
                    }
                }

                DatePickerField(
                    label = "Target day",
                    isoDate = state.targetDayDate,
                    placeholder = "Select date",
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val atTop = state.targetPosition == 0
                    val atEnd = state.targetPosition == null
                    Surface(
                        shape = CircleShape,
                        color = if (atEnd) colors.selected else colors.canvas,
                        border = BorderStroke(1.dp, if (atEnd) colors.action else colors.divider),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onUpdateTarget(state.targetDayDate, null) },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = "End of day",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primaryText,
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (atTop) colors.selected else colors.canvas,
                        border = BorderStroke(1.dp, if (atTop) colors.action else colors.divider),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onUpdateTarget(state.targetDayDate, 0) },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = "Start of day",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primaryText,
                            )
                        }
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                    )
                }
            }
        },
        confirmButton = {
            GlassActionButton(
                onClick = onConfirm,
                enabled = !state.isMoving,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (state.isMoving) "Moving..." else "Move")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private fun copyToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
}

private fun openExternalUrl(context: Context, url: String) {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, trimmed.toUri()))
    } catch (_: Exception) {
        // Ignore if no browser handler is installed.
    }
}
