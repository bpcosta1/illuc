package app.illuc.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.OfflineAndSyncStrip
import app.illuc.android.ui.components.TravelPhoto
import app.illuc.android.ui.components.controlGlass
import app.illuc.android.ui.components.coverPhoto
import app.illuc.android.ui.components.fadeBehindControls
import app.illuc.android.ui.components.fadeBehindTopControls
import app.illuc.android.ui.components.rememberGlassSource
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import com.kyant.backdrop.backdrops.layerBackdrop
import java.time.Instant
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsScreen(
    trips: List<TripSummary>,
    selectedTripId: String?,
    isOnline: Boolean,
    lastRefreshedAt: Instant?,
    isRefreshing: Boolean,
    errorText: String?,
    onSelectTrip: (String) -> Unit,
    onNewTrip: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    val today = LocalDate.now().toString()
    val (past, upcoming) = remember(trips, today) {
        val (past, upcoming) = trips.partition { it.endDate != null && it.endDate < today }
        past.sortedByDescending { it.endDate } to upcoming.sortedBy { it.startDate ?: "9999" }
    }
    var pastFilter by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val showPast = upcoming.isEmpty() || (past.isNotEmpty() && pastFilter == true)
    val visible = if (showPast) past else upcoming

    val listBackdrop = rememberGlassSource()
    val pullState = rememberPullToRefreshState()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(modifier = modifier.fillMaxSize().background(colors.canvas)) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = statusBarTop + 64.dp),
                    containerColor = colors.surface,
                    color = colors.action,
                )
            },
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .fadeBehindTopControls(72.dp)
                    .fadeBehindControls(96.dp)
                    .then(listBackdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier)
                    .background(colors.canvas),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = statusBarTop + 68.dp,
                    end = 16.dp,
                    bottom = navBarBottom + 92.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "trips_header") {
                    Text(
                        text = if (trips.isEmpty()) "Where to next?" else "My trips",
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.fillMaxWidth().semantics { heading() },
                    )
                    AnimatedVisibility(
                        visible = !isOnline || errorText != null,
                        enter = IllucMotion.expandEnter(reducedMotion),
                        exit = IllucMotion.collapseExit(reducedMotion),
                    ) {
                        OfflineAndSyncStrip(
                            isOnline = isOnline,
                            lastRefreshedLabel = DateTimeFormatting.formatLastRefreshed(lastRefreshedAt),
                            isRefreshing = isRefreshing,
                            onRefresh = onRefresh,
                            errorText = errorText,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    if (past.isNotEmpty() && upcoming.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(3.dp),
                        ) {
                            listOf(false, true).forEach { isPast ->
                                val active = showPast == isPast
                                val containerColor by animateColorAsState(
                                    targetValue = if (active) colors.surface else Color.Transparent,
                                    animationSpec = IllucMotion.fastTween(),
                                    label = "Trips segment background",
                                )
                                val contentColor by animateColorAsState(
                                    targetValue = if (active) colors.primaryText else colors.secondaryText,
                                    animationSpec = IllucMotion.fastTween(),
                                    label = "Trips segment ink",
                                )
                                Surface(
                                    onClick = { pastFilter = isPast },
                                    modifier = Modifier.weight(1f).semantics { selected = active },
                                    shape = CircleShape,
                                    shadowElevation = if (active) 2.dp else 0.dp,
                                    color = containerColor,
                                ) {
                                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (isPast) "Past ${past.size}" else "Upcoming ${upcoming.size}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = contentColor,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (trips.isEmpty()) {
                    item(key = "trips_empty") {
                        TravelPhoto(
                            app.illuc.android.R.drawable.travel_beach,
                            Modifier.fillMaxWidth().height(192.dp).clip(RoundedCornerShape(20.dp)),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Create a trip to keep stops, travel times and bookings together, even offline.",
                            color = colors.secondaryText,
                        )
                    }
                } else if (visible.isEmpty()) {
                    item(key = "trips_filtered_empty") {
                        Text(
                            if (showPast) "No past trips." else "No upcoming trips.",
                            color = colors.secondaryText,
                        )
                    }
                }
                itemsIndexed(visible, key = { _, trip -> trip.id }) { index, trip ->
                    TripSummaryCard(
                        trip = trip,
                        selected = trip.id == selectedTripId,
                        featured = !showPast && index == 0,
                        today = today,
                        modifier = if (reducedMotion) Modifier else Modifier.animateItem(),
                    ) { onSelectTrip(trip.id) }
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IllucBrandMark(iconSize = 34.dp, textColor = colors.primaryText)
            Spacer(Modifier.weight(1f))
            GlassControlSurface(
                onClick = onOpenSettings,
                backdrop = listBackdrop,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.Settings, null, Modifier.size(18.dp))
                    Text("Settings", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        GlassActionButton(
            onClick = onNewTrip,
            backdrop = listBackdrop,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .heightIn(min = 48.dp),
        ) {
            Icon(Icons.Rounded.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("New trip")
        }
    }
}

@Composable
private fun TripSummaryCard(
    trip: TripSummary,
    selected: Boolean,
    featured: Boolean,
    today: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val dates = DateTimeFormatting.formatDateRange(trip.startDate, trip.endDate) ?: "Dates to be planned"
    val access = when {
        trip.role == TripRole.VIEWER -> "View only"
        trip.role == TripRole.EDITOR -> "Shared · Editor"
        trip.memberCount > 1 -> "${trip.memberCount} travelers"
        else -> null
    }
    val stops = if (trip.stopCount == 1) "1 stop" else "${trip.stopCount} stops"
    val tag = if (!featured) null else when {
        trip.startDate == null -> "Planning"
        trip.startDate <= today -> "In progress"
        else -> "Next trip"
    }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = if (selected) BorderStroke(3.dp, colors.primaryText) else null,
    ) {
        TripPostcard(trip.coverPhoto(), trip.title, listOfNotNull(dates, stops, access).joinToString(" · "), tag)
    }
}

@Composable
internal fun TripPostcard(
    photo: Int,
    title: String,
    subtitle: String,
    tag: String? = null,
    details: Boolean = false,
    onEdit: (() -> Unit)? = null,
) {
    val backdrop = rememberGlassSource()
    Box(Modifier.fillMaxWidth().heightIn(min = if (details) 176.dp else 208.dp).clip(RoundedCornerShape(24.dp))) {
        TravelPhoto(photo, Modifier.matchParentSize().then(backdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier))
        Column(Modifier.fillMaxWidth().heightIn(min = if (details) 176.dp else 208.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (tag != null) {
                    GlassControlSurface(backdrop = backdrop) { Text(tag, style = MaterialTheme.typography.labelMedium) }
                }
                Spacer(Modifier.weight(1f))
                if (!details) {
                    GlassControlSurface(Modifier.size(42.dp), contentPadding = PaddingValues(0.dp), backdrop = backdrop) {
                        Icon(Icons.Rounded.NorthEast, null, Modifier.size(19.dp))
                    }
                } else if (onEdit != null) {
                    GlassControlSurface(Modifier.heightIn(min = 48.dp), onClick = onEdit, backdrop = backdrop) {
                        Text("Edit trip", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            val shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
            val footer = Modifier.controlGlass(backdrop, shape, Color.Black.copy(alpha = 0.62f))
            Column(Modifier.fillMaxWidth().then(footer ?: Modifier.background(Color(0xFF202020)))
                .padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(title, maxLines = 3, overflow = TextOverflow.Ellipsis, color = Color.White,
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.White)
            }
        }
    }
}
