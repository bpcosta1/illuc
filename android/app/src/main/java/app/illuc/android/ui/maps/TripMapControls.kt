package app.illuc.android.ui.maps

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.BackdropGlassSurface
import app.illuc.android.ui.components.GlassControlSurface
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.screens.SavedFilterSelection
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import com.kyant.backdrop.backdrops.LayerBackdrop
import org.maplibre.android.camera.CameraPosition

@Composable
internal fun TripMapControls(
    snapshot: TripSnapshot,
    activeTab: TripWorkspaceTab,
    planDates: List<String>,
    visibleDays: List<ItineraryDay>,
    selectedDayDate: String?,
    followsPlan: Boolean,
    savedFilter: SavedFilterSelection,
    savedCamera: CameraPosition?,
    canRenderMap: Boolean,
    canFit: Boolean,
    mapBackdrop: LayerBackdrop?,
    menuBackdrop: MenuBackdrop,
    onFollowPlanDay: (String?) -> Unit,
    onSavedFilterChange: (SavedFilterSelection) -> Unit,
    onPositionMap: (CameraPosition) -> Unit,
    onFitVisible: () -> Unit,
) {
    val colors = LocalIllucColors.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        // The context selector keeps the list filter available on the map.
        if (activeTab == TripWorkspaceTab.SAVED) {
            var collectionMenuOpen by remember { mutableStateOf(false) }
            val label = when (val f = savedFilter) {
                SavedFilterSelection.All -> "All saved (${snapshot.savedPlaces.size})"
                SavedFilterSelection.Planned -> "Planned"
                SavedFilterSelection.Unplanned -> "Unplanned"
                SavedFilterSelection.Unfiled -> "Unfiled"
                is SavedFilterSelection.CustomCollection ->
                    snapshot.collections.firstOrNull { it.id == f.collectionId }?.name ?: "Collection"
                is SavedFilterSelection.PlaceCategory -> f.category
            }
            Box(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 8.dp),
            ) {
                GlassControlSurface(
                    backdrop = mapBackdrop,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    onClick = { collectionMenuOpen = true },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkBorder,
                            contentDescription = null,
                            tint = colors.primaryText,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                ActionMenu(collectionMenuOpen, menuBackdrop, { collectionMenuOpen = false }) {
                    MenuAction(
                        label = "All saved (${snapshot.savedPlaces.size})",
                        icon = if (savedFilter == SavedFilterSelection.All) Icons.Rounded.Check else Icons.Outlined.BookmarkBorder,
                    ) {
                        onSavedFilterChange(SavedFilterSelection.All)
                        collectionMenuOpen = false
                    }
                    snapshot.collections.forEach { col ->
                        val isCurrent = savedFilter == SavedFilterSelection.CustomCollection(col.id)
                        MenuAction(
                            label = "${col.name} (${col.placeIds.size})",
                            icon = if (isCurrent) Icons.Rounded.Check else Icons.Rounded.CollectionsBookmark,
                        ) {
                            onSavedFilterChange(SavedFilterSelection.CustomCollection(col.id))
                            collectionMenuOpen = false
                        }
                    }
                    MenuAction(
                        label = "Planned",
                        icon = if (savedFilter == SavedFilterSelection.Planned) Icons.Rounded.Check else Icons.Outlined.BookmarkBorder,
                    ) {
                        onSavedFilterChange(SavedFilterSelection.Planned)
                        collectionMenuOpen = false
                    }
                    MenuAction(
                        label = "Unplanned",
                        icon = if (savedFilter == SavedFilterSelection.Unplanned) Icons.Rounded.Check else Icons.Outlined.BookmarkBorder,
                    ) {
                        onSavedFilterChange(SavedFilterSelection.Unplanned)
                        collectionMenuOpen = false
                    }
                }
            }
        } else if (activeTab == TripWorkspaceTab.PLAN && planDates.isNotEmpty()) {
            var dayMenuOpen by remember { mutableStateOf(false) }
            val dayLabel = when {
                visibleDays.size == 1 -> DateTimeFormatting.formatMapDayPill(visibleDays.first().date)
                visibleDays.size == planDates.size -> "All days"
                else -> "${visibleDays.size} days"
            }
            Box(Modifier.weight(1f, fill = false).padding(end = 8.dp)) {
                GlassControlSurface(
                    backdrop = mapBackdrop,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { dayMenuOpen = true },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(17.dp), tint = colors.primaryText)
                        Text(
                            dayLabel, style = MaterialTheme.typography.labelLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp), tint = colors.secondaryText)
                    }
                }
                ActionMenu(dayMenuOpen, menuBackdrop, { dayMenuOpen = false }) {
                    MenuAction("All days", if (selectedDayDate == null && followsPlan) Icons.Rounded.Check else Icons.Rounded.Layers) {
                        dayMenuOpen = false
                        onFollowPlanDay(null)
                    }
                    planDates.forEach { date ->
                        MenuAction(
                            DateTimeFormatting.formatMapDayPill(date),
                            if (date == selectedDayDate && followsPlan) Icons.Rounded.Check else Icons.Outlined.CalendarMonth,
                        ) {
                            dayMenuOpen = false
                            onFollowPlanDay(date)
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        if (canRenderMap) {
            BackdropGlassSurface(mapBackdrop, shape = RoundedCornerShape(24.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val position = savedCamera
                    val tilted = (position?.tilt ?: 0.0) >= 10.0
                    TextButton(
                        onClick = {
                            position?.let {
                                onPositionMap(CameraPosition.Builder(it).tilt(if (tilted) 0.0 else 52.0).build())
                            }
                        },
                        enabled = position != null,
                        modifier = Modifier.size(48.dp),
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(if (tilted) "2D" else "3D", fontWeight = FontWeight.Bold)
                    }
                    IconButton(
                        onClick = { position?.let { onPositionMap(CameraPosition.Builder(it).bearing(0.0).build()) } },
                        enabled = position != null,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Icons.Rounded.Navigation, "Reset map north", Modifier.size(20.dp)) }
                    IconButton(
                        onClick = onFitVisible,
                        enabled = canFit,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Icons.Rounded.CenterFocusStrong, "Fit pins and route", Modifier.size(20.dp)) }
                }
            }
        }
    }
}

@Composable
internal fun ColumnScope.TripMapBanners(
    droppingPin: Boolean,
    isOnline: Boolean,
    canRenderMap: Boolean,
    viewportCoverage: ViewportCoverageStatus,
    offlineReadiness: TripOfflineReadiness,
    exploreResultCount: Int,
    mapBackdrop: LayerBackdrop?,
    onCancelPin: () -> Unit,
    onFocusPoints: (List<MapPoint>) -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onClearExploreResults: () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    // Drop-pin banner if active
    AnimatedVisibility(
        visible = droppingPin,
        enter = IllucMotion.expandEnter(reducedMotion),
        exit = IllucMotion.collapseExit(reducedMotion),
        modifier = Modifier.align(Alignment.CenterHorizontally),
    ) {
        BackdropGlassSurface(
            backdrop = mapBackdrop,
            shape = CircleShape,
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Tap the map to drop a pin", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { onCancelPin() }) { Text("Cancel") }
            }
        }
    }

    // Offline coverage banner when panning outside downloaded area
    AnimatedVisibility(
        visible = !isOnline && canRenderMap &&
            (viewportCoverage == ViewportCoverageStatus.OUTSIDE || viewportCoverage == ViewportCoverageStatus.NO_PACKS),
        enter = IllucMotion.expandEnter(reducedMotion),
        exit = IllucMotion.collapseExit(reducedMotion),
        modifier = Modifier.align(Alignment.CenterHorizontally),
    ) {
        val firstPackBounds = offlineReadiness.mapCoverage.compatibleRegions
            .firstOrNull { it.bounds != null }?.bounds
        OfflineMapCoverageBanner(
            status = viewportCoverage,
            backdrop = mapBackdrop,
            onReturnToDownloadedArea = firstPackBounds?.let { b ->
                { onFocusPoints(listOf(MapPoint(b.north, b.east), MapPoint(b.south, b.west))) }
            },
            onOpenOfflineMaps = onOpenOfflineMaps,
        )
    }

    // Explore results dismissal banner
    AnimatedVisibility(
        visible = exploreResultCount > 0,
        enter = IllucMotion.expandEnter(reducedMotion),
        exit = IllucMotion.collapseExit(reducedMotion),
        modifier = Modifier.align(Alignment.CenterHorizontally),
    ) {
        BackdropGlassSurface(
            backdrop = mapBackdrop,
            shape = CircleShape,
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("$exploreResultCount explore results", style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = { onClearExploreResults() }) { Text("Clear") }
            }
        }
    }
}

@Composable
internal fun MapAttributionBar(attribution: List<String>, creditsClearance: Dp, onOpenCredits: () -> Unit) {
    val colors = LocalIllucColors.current
    Box(
        Modifier.fillMaxWidth().height(creditsClearance).background(colors.surface)
            .clickable(onClickLabel = "Map credits", onClick = onOpenCredits)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            attribution.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = colors.secondaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
