package app.illuc.android.ui.maps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.GlassControlSurface
import app.illuc.android.ui.components.GlassIcon
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import com.kyant.backdrop.backdrops.LayerBackdrop
import org.maplibre.android.camera.CameraPosition

internal data class MapToolsActions(
    val onSearch: () -> Unit,
    val onAppearance: () -> Unit,
    val onCompareDays: () -> Unit,
    val onToggleRoutes: () -> Unit,
    val onFitEntireTrip: () -> Unit,
    val onStartPin: () -> Unit,
    val onOfflineMaps: () -> Unit,
    val onCredits: () -> Unit,
    val onRetryMap: () -> Unit,
    val onPositionMap: (CameraPosition, Boolean) -> Unit,
)

@Composable
internal fun TripMapSearchBar(
    searchArea: String?,
    activeTab: TripWorkspaceTab,
    hasPlanDates: Boolean,
    followsPlan: Boolean,
    visibleDayCount: Int,
    showRoutes: Boolean,
    canFit: Boolean,
    canDrop: Boolean,
    canRenderMap: Boolean,
    canSearch: Boolean,
    isOnline: Boolean,
    isSplitPane: Boolean,
    hasCustomAppearance: Boolean,
    mapBackdrop: LayerBackdrop?,
    menuBackdrop: MenuBackdrop,
    actions: MapToolsActions,
) {
    val colors = LocalIllucColors.current
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (isSplitPane) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val searchLabel = if (searchArea.isNullOrBlank()) "Search map" else "Search near $searchArea"
        GlassControlSurface(
            backdrop = mapBackdrop,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            onClick = actions.onSearch.takeIf { canSearch },
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = colors.secondaryText)
                Text(
                    if (canSearch) searchLabel else "Map search unavailable",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        var toolsOpen by remember { mutableStateOf(false) }
        Box {
            GlassIcon(Icons.Rounded.Tune, "Map tools", mapBackdrop) { toolsOpen = true }
            ActionMenu(toolsOpen, menuBackdrop, { toolsOpen = false }) {
                Text(
                    "Map tools",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                if (activeTab == TripWorkspaceTab.PLAN && hasPlanDates) {
                    MenuAction(
                        if (followsPlan) "Visible days · Follow Plan" else "Visible days · $visibleDayCount selected",
                        Icons.Rounded.Layers,
                    ) {
                        toolsOpen = false
                        actions.onCompareDays()
                    }
                    MenuAction("Show routes", if (showRoutes) Icons.Rounded.Check else Icons.Rounded.Route) {
                        actions.onToggleRoutes()
                    }
                }
                if (canFit) {
                    MenuAction("Fit entire trip", Icons.Rounded.Public) {
                        toolsOpen = false
                        actions.onFitEntireTrip()
                    }
                }
                if (canDrop) {
                    MenuAction(if (canRenderMap) "Drop pin" else "Enter pin coordinates", Icons.Rounded.Place) {
                        toolsOpen = false
                        actions.onStartPin()
                    }
                }
                HorizontalDivider(color = colors.divider)
                MenuAction("Offline maps", Icons.Rounded.CloudDone) {
                    toolsOpen = false
                    actions.onOfflineMaps()
                }
                MenuAction("Map appearance", Icons.Outlined.Map) {
                    toolsOpen = false
                    actions.onAppearance()
                }
                MenuAction("Map attribution & licenses", Icons.Rounded.Info) {
                    toolsOpen = false
                    actions.onCredits()
                }
                if (isOnline) {
                    MenuAction("Refresh map settings", Icons.Rounded.Sync) {
                        toolsOpen = false
                        actions.onRetryMap()
                    }
                }
                if (app.illuc.android.BuildConfig.DEBUG && hasCustomAppearance) {
                    val catalog = remember(context) { MapAppearanceCatalog(context) }
                    MenuAction("Midtown test camera", Icons.Rounded.Place) {
                        toolsOpen = false
                        actions.onPositionMap(catalog.midtownCamera(close = false), false)
                    }
                    MenuAction("Midtown zoom in", Icons.Rounded.Place) {
                        toolsOpen = false
                        actions.onPositionMap(catalog.midtownCamera(close = true), true)
                    }
                }
            }
        }
    }
}
