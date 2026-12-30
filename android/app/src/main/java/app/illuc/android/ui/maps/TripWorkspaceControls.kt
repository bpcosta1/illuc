package app.illuc.android.ui.maps

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.ui.components.ActionMenu
import app.illuc.android.ui.components.BackdropGlassSurface
import app.illuc.android.ui.components.GlassActionButton
import app.illuc.android.ui.components.GlassIcon
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuAction
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import com.kyant.backdrop.backdrops.LayerBackdrop

@Composable
internal fun TripWorkspaceHeader(
    tripTitle: String,
    tripDates: String?,
    memberNames: List<String>,
    memberCount: Int,
    canEdit: Boolean,
    isOwner: Boolean,
    isOnline: Boolean,
    isRefreshing: Boolean,
    offlineStatusLabel: String?,
    showBackButton: Boolean,
    backdrop: LayerBackdrop?,
    menuBackdrop: MenuBackdrop,
    enabled: Boolean = true,
    onBack: () -> Unit,
    onOpenTripInfo: () -> Unit,
    onEditTrip: () -> Unit,
    onOpenMembers: () -> Unit,
    onShareItinerary: () -> Unit = {},
    onRefresh: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onDeleteTrip: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var menuOpen by remember { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp)) {
        val compactMembers = maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.4f
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showBackButton) {
                GlassIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to trips", backdrop, onBack)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Open trip details", onClick = onOpenTripInfo)
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = tripTitle,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (enabled) Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp), tint = colors.secondaryText)
                }
                val status = when {
                    isRefreshing -> "Syncing…"
                    !isOnline -> "Offline"
                    !canEdit -> "View only"
                    else -> offlineStatusLabel
                }
                listOfNotNull(tripDates, status).forEach { text ->
                    Text(
                        text,
                        color = colors.secondaryText,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            WorkspaceMembers(memberNames, memberCount, isOwner, compactMembers, enabled, onOpenMembers)

            Box {
                if (enabled) {
                    GlassIcon(Icons.Rounded.MoreHoriz, "Trip options", backdrop) { menuOpen = true }
                } else {
                    IconButton(onClick = {}, enabled = false) { Icon(Icons.Rounded.MoreHoriz, "Trip options") }
                }
                ActionMenu(menuOpen, menuBackdrop, { menuOpen = false }) {
                    MenuAction("Trip details", Icons.Rounded.Info) {
                        menuOpen = false
                        onOpenTripInfo()
                    }
                    MenuAction("Share & export", Icons.Rounded.Share) {
                        menuOpen = false
                        onShareItinerary()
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
}

@Composable
private fun WorkspaceMembers(
    names: List<String>,
    memberCount: Int,
    canInvite: Boolean,
    compact: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val label = if (memberCount == 1) "1 trip member" else "$memberCount trip members"
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = if (canInvite) "Manage members and invitations" else "View members",
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy((-6).dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (compact || names.isEmpty()) {
            Icon(Icons.Rounded.Group, null, Modifier.size(22.dp), tint = colors.primaryText)
        } else {
            names.take(3).forEachIndexed { index, name ->
                val initials = name.trim().split(Regex("""\s+""")).take(2).joinToString("") { it.take(1) }.uppercase()
                Box(
                    Modifier.size(30.dp).border(2.dp, colors.canvas, CircleShape)
                        .background(if (index == 0) colors.action else colors.selected, CircleShape)
                        .clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        initials,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (index == 0) colors.onAction else colors.primaryText,
                        maxLines = 1,
                    )
                }
            }
        }
        if (canInvite && !compact) {
            Box(
                Modifier.size(30.dp).background(colors.canvas, CircleShape).drawBehind {
                    drawCircle(
                        color = colors.secondaryText,
                        radius = size.minDimension / 2 - 2.dp.toPx(),
                        style = Stroke(
                            width = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())),
                        ),
                    )
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, null, Modifier.size(16.dp), tint = colors.primaryText)
            }
        }
    }
}

@Composable
internal fun TripTabs(
    active: TripWorkspaceTab,
    onSelect: ((TripWorkspaceTab) -> Unit)?,
) {
    val colors = LocalIllucColors.current
    Column(Modifier.fillMaxWidth().background(colors.canvas)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 16.dp).selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TripWorkspaceTab.entries.forEach { tab ->
                val selected = active == tab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp)
                        .selectable(selected, enabled = onSelect != null, role = Role.Tab) { onSelect?.invoke(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text(
                        text = tab.label,
                        modifier = Modifier.padding(vertical = 10.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) colors.primaryText else colors.secondaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Box(
                        Modifier.size(width = 44.dp, height = 3.dp)
                            .background(if (selected) colors.primaryText else Color.Transparent, CircleShape),
                    )
                }
            }
        }
        HorizontalDivider(color = colors.divider)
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
    enabled: Boolean = true,
    onMapChange: (Boolean) -> Unit,
    onAction: () -> Unit,
) {
    val colors = LocalIllucColors.current
    val reducedMotion = LocalReducedMotion.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!split) {
            BackdropGlassSurface(backdrop, shape = CircleShape, modifier = Modifier.widthIn(max = 204.dp).weight(1f, fill = false)) {
                Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp).selectableGroup()) {
                    listOf(false, true).forEach { map ->
                        val active = mapVisible == map
                        val label = if (map) "Map" else "List"
                        val pillColor by animateColorAsState(
                            targetValue = if (active) colors.surface else Color.Transparent,
                            animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                            label = "Lens pill background",
                        )
                        val ink by animateColorAsState(
                            targetValue = if (active) colors.primaryText else colors.secondaryText,
                            animationSpec = if (reducedMotion) IllucMotion.contentTween(0) else IllucMotion.fastTween(),
                            label = "Lens pill ink",
                        )
                        Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
                            .selectable(active, enabled = enabled, role = Role.Tab) { onMapChange(map) }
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
            GlassActionButton(onClick = onAction, backdrop = backdrop, enabled = enabled, modifier = Modifier.size(56.dp),
                contentPadding = PaddingValues(0.dp)) {
                AnimatedContent(
                    targetState = saved && search,
                    transitionSpec = { IllucMotion.crossfadeTransition(reducedMotion, IllucMotion.FastDurationMs) },
                    label = "Lens action icon",
                ) { isSearchAction ->
                    Icon(
                        if (isSearchAction) Icons.Rounded.Search else Icons.Rounded.Add,
                        if (!saved) "Add stop" else if (isSearchAction) "Search for a place" else "Save a place",
                        Modifier.size(25.dp),
                    )
                }
            }
        }
    }
}
