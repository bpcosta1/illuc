package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.TripSummary
import app.illuc.android.ui.components.GlassActionButton
import app.illuc.android.ui.components.GlassControlSurface
import app.illuc.android.ui.components.IllucBrandMark
import app.illuc.android.ui.components.OfflineAndSyncStrip
import app.illuc.android.ui.components.TravelPhoto
import app.illuc.android.ui.components.controlGlass
import app.illuc.android.ui.components.coverPhoto
import app.illuc.android.ui.components.fadeBehindControls
import app.illuc.android.ui.components.rememberGlassSource
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import com.kyant.backdrop.backdrops.layerBackdrop
import java.time.Instant
import java.time.LocalDate

@Composable
fun TripsScreen(
    accountName: String,
    trips: List<TripSummary>,
    selectedTripId: String?,
    isOnline: Boolean,
    lastRefreshedAt: Instant?,
    isRefreshing: Boolean,
    errorText: String?,
    onSelectTrip: (String) -> Unit,
    onNewTrip: () -> Unit,
    onRefresh: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val today = LocalDate.now().toString()
    val (past, upcoming) = remember(trips, today) {
        val (past, upcoming) = trips.partition { it.endDate != null && it.endDate < today }
        past.sortedByDescending { it.endDate } to upcoming.sortedBy { it.startDate ?: "9999" }
    }
    var pastFilter by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val showPast = pastFilter ?: upcoming.isEmpty()
    val visible = if (showPast) past else upcoming

    val listBackdrop = rememberGlassSource()
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.canvas,
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IllucBrandMark(iconSize = 34.dp, textColor = colors.primaryText)
                    Spacer(Modifier.weight(1f))
                    GlassActionButton(
                        onClick = onOpenAccount, contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(48.dp).semantics {
                            contentDescription = "Server, sessions and settings"
                        },
                    ) {
                        val initials = accountName.trim().split(' ').filter(String::isNotEmpty).take(2)
                            .joinToString("") { it.take(1) }.uppercase()
                        if (initials.isBlank()) {
                            Icon(Icons.Rounded.Person, contentDescription = null)
                        } else {
                            Text(initials, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                HorizontalDivider()
            }
        },
        bottomBar = {
            GlassActionButton(onClick = onNewTrip, backdrop = listBackdrop, modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 54.dp)) {
                Icon(Icons.Rounded.Add, null)
                Spacer(Modifier.width(8.dp))
                Text("New trip")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())
                .fadeBehindControls(96.dp)
                .then(listBackdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier).background(colors.canvas),
            contentPadding = PaddingValues(start = 20.dp, top = 20.dp, end = 20.dp,
                bottom = padding.calculateBottomPadding() + 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (trips.isEmpty()) "Where to next?" else "My trips",
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    if (isOnline && errorText == null) {
                        GlassControlSurface(
                            modifier = Modifier.size(48.dp),
                            contentPadding = PaddingValues(0.dp),
                            onClick = if (isRefreshing) null else onRefresh,
                        ) {
                            if (isRefreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Rounded.Refresh, "Refresh trips")
                        }
                    }
                }
                if (!isOnline || errorText != null) {
                    OfflineAndSyncStrip(isOnline, DateTimeFormatting.formatLastRefreshed(lastRefreshedAt),
                        isRefreshing, onRefresh, errorText = errorText)
                }
                if (trips.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)) {
                        listOf(false, true).forEach { isPast ->
                            val active = showPast == isPast
                            val selection = if (active) Modifier.controlGlass(null, CircleShape, colors.glassSurface) else null
                            Surface(onClick = { pastFilter = isPast },
                                modifier = Modifier.weight(1f).semantics { selected = active }.then(selection ?: Modifier),
                                shape = CircleShape, shadowElevation = if (active) 2.dp else 0.dp,
                                color = if (active && selection == null) colors.surface else androidx.compose.ui.graphics.Color.Transparent) {
                                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                    Text(if (isPast) "Past ${past.size}" else "Upcoming ${upcoming.size}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) colors.primaryText else colors.secondaryText)
                                }
                            }
                        }
                    }
                }
            }
            if (trips.isEmpty()) {
                item {
                    TravelPhoto(app.illuc.android.R.drawable.travel_beach,
                        Modifier.fillMaxWidth().height(192.dp).clip(RoundedCornerShape(20.dp)))
                    Spacer(Modifier.height(16.dp))
                    Text("Create a trip to keep stops, travel times and bookings together, even offline.",
                        color = colors.secondaryText)
                }
            } else if (visible.isEmpty()) {
                item { Text(if (showPast) "No past trips." else "No upcoming trips.", color = colors.secondaryText) }
            }
            itemsIndexed(visible, key = { _, trip -> trip.id }) { index, trip ->
                TripSummaryCard(trip, trip.id == selectedTripId, !showPast && index == 0, today) { onSelectTrip(trip.id) }
            }
        }
    }
}

@Composable
private fun TripSummaryCard(trip: TripSummary, selected: Boolean, featured: Boolean, today: String, onClick: () -> Unit) {
    val colors = LocalIllucColors.current
    val dates = DateTimeFormatting.formatDateRange(trip.startDate, trip.endDate) ?: "Dates to be planned"
    val access = when {
        trip.role == TripRole.VIEWER -> "View only"
        trip.role == TripRole.EDITOR -> "Shared · Editor"
        trip.memberCount > 1 -> "${trip.memberCount} travelers"
        else -> null
    }
    val stops = if (trip.stopCount == 1) "1 stop" else "${trip.stopCount} stops"
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (featured) 22.dp else 12.dp),
        color = if (selected) colors.selected else if (featured) colors.surface else colors.canvas,
        border = if (featured) BorderStroke(1.dp, colors.divider) else null,
    ) {
        Column {
            if (featured) {
                val backdrop = rememberGlassSource()
                Box {
                    TravelPhoto(trip.coverPhoto(), Modifier.fillMaxWidth().height(188.dp)
                        .then(backdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier))
                    Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        GlassControlSurface(backdrop = backdrop) {
                            Text(when {
                                trip.startDate == null -> "Planning"
                                trip.startDate <= today -> "In progress"
                                else -> "Next trip"
                            }, style = MaterialTheme.typography.labelLarge)
                        }
                        GlassControlSurface(Modifier.size(42.dp), contentPadding = PaddingValues(0.dp), backdrop = backdrop) {
                            Icon(Icons.Rounded.NorthEast, null)
                        }
                    }
                }
            }
            Row(Modifier.padding(horizontal = if (featured) 20.dp else 0.dp, vertical = if (featured) 18.dp else 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!featured) TravelPhoto(trip.coverPhoto(), Modifier.size(78.dp, 66.dp).clip(RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(trip.title, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        style = if (featured) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleMedium)
                    Text(dates, style = MaterialTheme.typography.bodyMedium, color = colors.secondaryText)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(listOfNotNull(stops, access).joinToString(" · "), modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                }
                if (!featured) Icon(Icons.Rounded.ChevronRight, null)
            }
        }
    }
    if (!featured) HorizontalDivider()
}
