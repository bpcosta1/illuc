package app.illuc.android.ui.maps

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Public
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.BackdropGlassSurface
import app.illuc.android.ui.components.IllucActionButton
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.screens.openExternalDirections
import app.illuc.android.ui.screens.savedPlaceCategoryIcon
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic
import com.kyant.backdrop.backdrops.LayerBackdrop

@Composable
private fun MapSummary(title: String, count: Int, noun: String, onFit: () -> Unit, onFullJourney: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("$count $noun${if (count == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall,
                color = LocalIllucColors.current.secondaryText)
        }
        if (onFullJourney != null) {
            IconButton(onClick = onFullJourney) { Icon(Icons.Rounded.Public, "Show full journey") }
        }
        IconButton(onClick = onFit) { Icon(Icons.Rounded.CenterFocusStrong, "Fit pins and route") }
    }
}

internal data class MapSavedPlaceCardActions(
    val onAddSavedPlaceToDay: (SavedPlace) -> Unit,
    val onEditSavedPlace: (SavedPlace) -> Unit,
    val onManagePlaceCollections: (SavedPlace) -> Unit,
    val onUnsavePlace: (SavedPlace) -> Unit,
)

@Composable
internal fun MapSelectedItemCard(
    activeTab: TripWorkspaceTab,
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    selectedDayDate: String?,
    visibleDayCount: Int,
    shownStops: List<ItineraryStop>,
    selectedStopId: String?,
    dayRouteStates: Map<String, DayRouteState>,
    filteredSavedPlaces: List<SavedPlace>,
    selectedSavedPlaceId: String?,
    effectiveBookings: List<TripBooking>,
    ticketsByBookingId: Map<String, List<TicketWithOfflineState>>,
    canEdit: Boolean,
    isMutating: Boolean,
    bottomPadding: Dp,
    menuBackdrop: MenuBackdrop,
    backdropSource: LayerBackdrop? = null,
    stopActions: MapStopCardActions,
    savedPlaceActions: MapSavedPlaceCardActions,
    onClear: () -> Unit,
    onFitAll: () -> Unit,
    onFullJourney: (() -> Unit)?,
    onCopiedFeedback: (String) -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val selectionKey = Triple(
        activeTab,
        if (activeTab == TripWorkspaceTab.SAVED) null else selectedStopId,
        if (activeTab == TripWorkspaceTab.SAVED) selectedSavedPlaceId else null,
    )

    BackdropGlassSurface(
        backdropSource,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(bottom = bottomPadding)
            .then(if (reducedMotion) Modifier else Modifier.animateContentSize(IllucMotion.sizeSpring())),
        shape = RoundedCornerShape(24.dp),
    ) {
        AnimatedContent(
            targetState = selectionKey,
            transitionSpec = { IllucMotion.crossfadeTransition(reducedMotion, IllucMotion.FastDurationMs) },
            label = "Map selection card",
        ) { (cardTab, cardStopId, cardSavedId) ->
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 216.dp).verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (cardTab == TripWorkspaceTab.SAVED) {
                    val place = filteredSavedPlaces.firstOrNull { it.id == cardSavedId }
                    if (place == null) {
                        MapSummary("Saved places", filteredSavedPlaces.size, "place", onFitAll)
                    } else {
                        MapSavedPlaceCardContent(
                            snapshot, place, canEdit, menuBackdrop, savedPlaceActions, onClear, onCopiedFeedback,
                        )
                    }
                } else {
                    val cleanSelectedId = cardStopId?.removePrefix("arrival/")
                    val selectedStop = shownStops.firstOrNull { it.id == cleanSelectedId }
                        ?: if (cardStopId?.startsWith("arrival/") == true) {
                            snapshot.allStops.firstOrNull { it.id == cleanSelectedId }
                        } else null
                    if (selectedStop == null) {
                        val summary = selectedDayDate?.let(DateTimeFormatting::formatDayHeader)
                            ?: if (visibleDayCount == days.size) "All days" else "$visibleDayCount days"
                        MapSummary(summary, shownStops.size, "stop", onFitAll, onFullJourney)
                    } else {
                        MapStopCardContent(
                            snapshot = snapshot,
                            selectedStop = selectedStop,
                            cardStopId = cardStopId,
                            selectedDayDate = selectedDayDate,
                            days = days,
                            dayRouteStates = dayRouteStates,
                            effectiveBookings = effectiveBookings,
                            ticketsByBookingId = ticketsByBookingId,
                            canEdit = canEdit,
                            isMutating = isMutating,
                            menuBackdrop = menuBackdrop,
                            actions = stopActions,
                            onClear = onClear,
                            onFitAll = onFitAll,
                            onCopiedFeedback = onCopiedFeedback,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MapSavedPlaceCardContent(
    snapshot: TripSnapshot,
    place: SavedPlace,
    canEdit: Boolean,
    menuBackdrop: MenuBackdrop,
    actions: MapSavedPlaceCardActions,
    onClear: () -> Unit,
    onCopiedFeedback: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalIllucColors.current
    var menuOpen by remember(place.id) { mutableStateOf(false) }
    val plannedStops = remember(snapshot, place.id) {
        TripPlanningLogic.visitsForSavedPlace(snapshot, place.id)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(36.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = savedPlaceCategoryIcon(place.location),
                    contentDescription = null,
                    tint = colors.primaryText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Text(
            text = place.location.name,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = colors.primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, "Clear selection") }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Rounded.MoreHoriz, "Saved place options", tint = colors.primaryText)
            }
            ActionMenu(menuOpen, menuBackdrop, { menuOpen = false }) {
                if (canEdit) {
                    MenuAction("Edit saved place", Icons.Outlined.Edit) {
                        menuOpen = false
                        actions.onEditSavedPlace(place)
                    }
                    MenuAction("Collections", Icons.Rounded.CollectionsBookmark) {
                        menuOpen = false
                        actions.onManagePlaceCollections(place)
                    }
                    MenuAction("Unsave from trip", Icons.Rounded.DeleteOutline, destructive = true) {
                        menuOpen = false
                        actions.onUnsavePlace(place)
                    }
                }
            }
        }
    }

    val subtitle = listOfNotNull(
        place.location.metadata?.category?.takeIf { it.isNotBlank() },
        place.location.address?.takeIf { it.isNotBlank() && it != place.location.name },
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
        if (canEdit) {
            IllucActionButton(
                onClick = { actions.onAddSavedPlaceToDay(place) },
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
            ) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (plannedStops.isEmpty()) "Add to day" else "Visit again",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        IllucActionButton(
            onClick = { openExternalDirections(context, place.location, onCopiedFeedback) },
            secondary = true,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
        ) {
            Icon(Icons.Rounded.NorthEast, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Open destination",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
