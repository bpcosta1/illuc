package app.illuc.android.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.TripSummary
import app.illuc.android.ui.components.CoastalHeroBanner
import app.illuc.android.ui.components.GlassControlSurface
import app.illuc.android.ui.components.IllucBrandMark
import app.illuc.android.ui.components.OfflineAndSyncStrip
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TimeZoneCatalog
import java.time.Instant

@Composable
fun TripsScreen(
    trips: List<TripSummary>,
    selectedTripId: String?,
    isOnline: Boolean,
    lastRefreshedAt: Instant?,
    isRefreshing: Boolean,
    errorText: String?,
    showHeaderIllustration: Boolean,
    onSelectTrip: (String) -> Unit,
    onNewTrip: () -> Unit,
    onRefresh: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.canvas,
        floatingActionButton = {
            if (trips.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onNewTrip,
                    containerColor = colors.action,
                    contentColor = colors.onAction,
                    shape = RoundedCornerShape(16.dp),
                    icon = { Icon(imageVector = Icons.Rounded.Add, contentDescription = null) },
                    text = { Text("New trip") },
                    modifier = Modifier.navigationBarsPadding(),
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding()),
            contentPadding = PaddingValues(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                if (showHeaderIllustration) {
                    CoastalHeroBanner(height = 172.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GlassControlSurface(
                                shape = RoundedCornerShape(20.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                IllucBrandMark(
                                    iconSize = 28.dp,
                                    textColor = colors.primaryText,
                                )
                            }

                            GlassControlSurface(
                                shape = CircleShape,
                                contentPadding = PaddingValues(10.dp),
                                onClick = onOpenAccount,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "Server, sessions and settings",
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IllucBrandMark(iconSize = 28.dp, textColor = colors.primaryText)
                        Surface(
                            shape = CircleShape,
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.divider),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clickable(onClick = onOpenAccount),
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "Server, sessions and settings",
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "title_and_sync") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Trips",
                        style = MaterialTheme.typography.headlineLarge,
                        color = colors.primaryText,
                        modifier = Modifier.semantics { heading() },
                    )

                    OfflineAndSyncStrip(
                        isOnline = isOnline,
                        lastRefreshedLabel = DateTimeFormatting.formatLastRefreshed(lastRefreshedAt),
                        isRefreshing = isRefreshing,
                        onRefresh = onRefresh,
                        errorText = errorText,
                    )
                }
            }

            if (trips.isEmpty()) {
                item(key = "empty_state") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.divider),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = colors.selected,
                                modifier = Modifier.size(56.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Explore,
                                        contentDescription = null,
                                        tint = colors.action,
                                        modifier = Modifier.size(28.dp),
                                    )
                                }
                            }
                            Text(
                                text = "Where to next?",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.primaryText,
                            )
                            Text(
                                text = "Plan your itinerary here and keep every flight, address, and booking code ready offline.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Button(
                                onClick = onNewTrip,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("New trip")
                            }
                        }
                    }
                }
            } else {
                items(trips, key = { it.id }) { trip ->
                    TripSummaryCard(
                        trip = trip,
                        isSelected = trip.id == selectedTripId,
                        onClick = { onSelectTrip(trip.id) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TripSummaryCard(
    trip: TripSummary,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalIllucColors.current
    val dateRange = DateTimeFormatting.formatDateRange(trip.startDate, trip.endDate)
    val homeZoneLabel = TimeZoneCatalog.formatDisplayLabel(trip.homeTimeZone)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        color = if (isSelected) colors.selected else colors.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) colors.action else colors.divider,
        ),
        shadowElevation = if (isSelected) 2.dp else 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = trip.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                if (!trip.description.isNullOrBlank()) {
                    Text(
                        text = trip.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (dateRange != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = null,
                                tint = colors.action,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = dateRange,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primaryText,
                            )
                        }
                    }

                    Text(
                        text = if (trip.stopCount == 1) "1 stop" else "${trip.stopCount} stops",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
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
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = homeZoneLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Open trip",
                tint = colors.secondaryText,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
