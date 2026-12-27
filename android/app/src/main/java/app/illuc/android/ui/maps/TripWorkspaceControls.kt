package app.illuc.android.ui.maps

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PersonAddAlt
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.BackdropGlassSurface
import app.illuc.android.ui.components.GlassActionButton
import app.illuc.android.ui.components.GlassIcon
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.components.controlGlass
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import com.kyant.backdrop.backdrops.LayerBackdrop

@Composable
internal fun TripWorkspaceHeader(
    tripTitle: String,
    dates: String?,
    canEdit: Boolean,
    isOwner: Boolean,
    isOnline: Boolean,
    isRefreshing: Boolean,
    hasSyncedCopy: Boolean,
    showBackButton: Boolean,
    backdrop: LayerBackdrop?,
    menuBackdrop: MenuBackdrop,
    onBack: () -> Unit,
    onOpenTripInfo: () -> Unit,
    onEditTrip: () -> Unit,
    onOpenMembers: () -> Unit,
    onRefresh: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onDeleteTrip: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showBackButton) {
            GlassIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to trips", backdrop = backdrop, onClick = onBack)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenTripInfo)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalAlignment = if (showBackButton) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = tripTitle,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                color = colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val status = when {
                isRefreshing -> "Syncing..."
                !isOnline -> "Offline"
                !canEdit -> "View only"
                hasSyncedCopy -> "Saved offline"
                else -> null
            }
            val subtitle = listOfNotNull(dates, status).joinToString(" · ")
            if (subtitle.isNotBlank()) {
                Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.secondaryText,
                    fontSize = 12.sp, lineHeight = 16.sp)
            }
        }

        Box {
            BackdropGlassSurface(backdrop, shape = CircleShape) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenMembers) {
                        Icon(Icons.Rounded.Group, "Share and members", Modifier.size(19.dp))
                    }
                    VerticalDivider(Modifier.height(18.dp), color = colors.divider)
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreHoriz, "Trip options")
                    }
                }
            }
            ActionMenu(menuOpen, menuBackdrop, { menuOpen = false }) {
                MenuAction("Trip info & sync", Icons.Rounded.Info) {
                    menuOpen = false
                    onOpenTripInfo()
                }
                MenuAction(if (isOwner) "Share & members" else "Trip members", Icons.Rounded.PersonAddAlt) {
                    menuOpen = false
                    onOpenMembers()
                }
                if (canEdit) {
                    MenuAction("Edit trip", Icons.Outlined.Edit) {
                        menuOpen = false
                        onEditTrip()
                    }
                }
                MenuAction("Refresh trip", Icons.Rounded.Refresh) {
                    menuOpen = false
                    onRefresh()
                }
                MenuAction("Offline trip map", Icons.Rounded.CloudDone) {
                    menuOpen = false
                    onOpenOfflineMaps()
                }
                if (isOwner) {
                    MenuAction("Delete trip", Icons.Rounded.DeleteOutline, destructive = true) {
                        menuOpen = false
                        onDeleteTrip()
                    }
                }
            }
        }
    }
}

@Composable
internal fun TripTabs(
    active: TripWorkspaceTab,
    state: LazyListState,
    saved: Int,
    transports: Int,
    bookings: Int,
    backdrop: LayerBackdrop?,
    onSelect: (TripWorkspaceTab) -> Unit,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    LaunchedEffect(active) {
        val layout = state.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == active.ordinal }
        if (item == null || item.offset < 0 || item.offset + item.size > layout.viewportEndOffset) {
            if (reducedMotion) state.scrollToItem(active.ordinal)
            else state.animateScrollToItem(active.ordinal)
        }
    }
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), state = state,
        contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(TripWorkspaceTab.entries) { _, tab ->
            val (icon, count) = when (tab) {
                TripWorkspaceTab.ITINERARY -> Icons.AutoMirrored.Rounded.FormatListBulleted to 0
                TripWorkspaceTab.SAVED -> Icons.Outlined.BookmarkBorder to saved
                TripWorkspaceTab.TRANSPORTS -> Icons.Rounded.Flight to transports
                TripWorkspaceTab.BOOKINGS -> Icons.Outlined.ConfirmationNumber to bookings
                TripWorkspaceTab.DETAILS -> Icons.Rounded.Info to 0
            }
            val selected = active == tab
            val targetInk = if (selected) colors.onAction else if (backdrop != null) colors.primaryText else colors.secondaryText
            val ink by animateColorAsState(
                targetValue = targetInk,
                animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                label = "Trip tab ink",
            )
            val targetFill = if (selected) colors.action else MaterialTheme.colorScheme.surfaceContainerHigh
            val fill by animateColorAsState(
                targetValue = targetFill,
                animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                label = "Trip tab fill",
            )
            val glass = if (!selected && backdrop != null) Modifier.controlGlass(backdrop, CircleShape, colors.glassSurface) else null
            Box(Modifier.heightIn(min = 48.dp).clip(CircleShape)
                .selectable(selected, role = Role.Tab) { onSelect(tab) }, contentAlignment = Alignment.Center) {
                Row(Modifier.then(glass ?: Modifier.background(fill, CircleShape))
                    .heightIn(min = 34.dp).padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(icon, null, Modifier.size(15.dp), tint = ink)
                    Text(tab.label, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = ink)
                    if (count > 0) Text(count.toString(), Modifier.background(ink.copy(alpha = 0.16f), CircleShape)
                        .padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 11.sp, lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold, color = ink)
                }
            }
        }
    }
}

@Composable
internal fun TripLens(
    mapVisible: Boolean,
    split: Boolean,
    backdrop: LayerBackdrop?,
    canEdit: Boolean,
    saved: Boolean,
    search: Boolean,
    onMapChange: (Boolean) -> Unit,
    onAction: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (!split) {
            BackdropGlassSurface(backdrop, shape = CircleShape, modifier = Modifier.widthIn(max = 192.dp).weight(1f, fill = false)) {
                Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp).selectableGroup()) {
                    listOf(false, true).forEach { map ->
                        val active = mapVisible == map
                        val label = if (map) "Map" else "List"
                        val pillColor by animateColorAsState(
                            targetValue = if (active) colors.selected else Color.Transparent,
                            animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                            label = "Lens pill background",
                        )
                        val ink by animateColorAsState(
                            targetValue = if (active) colors.primaryText else colors.secondaryText,
                            animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                            label = "Lens pill ink",
                        )
                        Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
                            .selectable(active, role = Role.Tab) { onMapChange(map) }
                            .padding(vertical = 3.dp).background(pillColor, CircleShape)
                            .padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                            if (LocalDensity.current.fontScale < 1.5f) Icon(
                                if (map) Icons.Outlined.Map else Icons.AutoMirrored.Rounded.FormatListBulleted,
                                null, Modifier.size(17.dp), tint = ink)
                            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
                        }
                    }
                }
            }
        }
        if (canEdit) {
            GlassActionButton(onClick = onAction, backdrop = backdrop, modifier = Modifier.size(52.dp),
                contentPadding = PaddingValues(0.dp)) {
                AnimatedContent(
                    targetState = saved && search,
                    transitionSpec = { IllucMotion.crossfadeTransition(reducedMotion, IllucMotion.FastDurationMs) },
                    label = "Lens action icon",
                ) { isSearchAction ->
                    Icon(
                        if (isSearchAction) Icons.Rounded.Search else Icons.Rounded.Add,
                        if (!saved) "Add stop" else if (isSearchAction) "Search for a place" else "Save a place",
                    )
                }
            }
        }
    }
}
