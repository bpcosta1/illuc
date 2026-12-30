package app.illuc.android.ui.maps

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.UserSummary
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.components.menuBackdrop
import app.illuc.android.ui.components.rememberGlassSource
import app.illuc.android.ui.components.rememberMenuBackdrop
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import com.kyant.backdrop.backdrops.LayerBackdrop

@Composable
internal fun TripWorkspaceLayout(
    uiState: IllucUiState,
    canEdit: Boolean,
    canSearch: Boolean,
    canRenderMap: Boolean,
    isUndatedTrip: Boolean,
    attribution: List<String>,
    activeSelectedMarkerId: String?,
    gapOpen: Boolean,
    workspace: TripWorkspaceState,
    mapState: TripMapState,
    sheets: TripWorkspaceSheetState,
    actions: TripWorkspaceActions,
    viewModel: IllucViewModel,
    listPane: @Composable (Modifier, Boolean, Dp, LayerBackdrop?, MenuBackdrop) -> Unit,
    mapPane: @Composable (Modifier, Boolean, Dp, Dp, LayerBackdrop?, MenuBackdrop) -> Unit,
    gapPane: @Composable (Modifier, Modifier, Boolean, Boolean) -> Unit,
) {
    val colors = LocalIllucColors.current
    val density = LocalDensity.current
    val reducedMotion = LocalReducedMotion.current
    val activeTab = uiState.activeWorkspaceTab
    val menuBackdrop = rememberMenuBackdrop()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .menuBackdrop(menuBackdrop)
            .background(colors.canvas),
    ) {
        val isSplitPane = (maxWidth >= 700.dp || (maxHeight < 480.dp && maxWidth >= 640.dp)) && activeTab.supportsMap
        val mapVisible = isSplitPane || (uiState.mapModeActive && activeTab.supportsMap)
        val mapBackdrop = if (mapVisible && canRenderMap) rememberGlassSource() else null
        val listBackdrop = if (isSplitPane || !mapVisible) rememberGlassSource() else null
        val lensBackdrop = if (mapVisible && !isSplitPane) mapBackdrop else listBackdrop
        BackHandler {
            when {
                sheets.showTripDetails -> sheets.showTripDetails = false
                sheets.selectedBookingDetailId != null -> sheets.selectedBookingDetailId = null
                mapState.droppingPin -> mapState.droppingPin = false
                gapOpen -> actions.backFromGap(mapVisible && !isSplitPane)
                mapVisible && activeSelectedMarkerId != null -> actions.clearMapSelection()
                !isSplitPane && activeTab.supportsMap && uiState.mapModeActive -> viewModel.setMapModeActive(false)
                workspace.tabBackStack.isNotEmpty() -> {
                    val (prev, rest) = TripWorkspaceNav.popTabHistory(workspace.tabBackStack)
                    workspace.tabBackStack = rest
                    if (prev != null) viewModel.selectWorkspaceTab(prev)
                }
                activeTab != TripWorkspaceTab.PLAN && !isUndatedTrip -> viewModel.selectWorkspaceTab(TripWorkspaceTab.PLAN)
                else -> viewModel.closeTripMap()
            }
        }

        val sheet = gapSheetLayout(workspace.gap, gapOpen, maxHeight, mapVisible && !isSplitPane) {
            actions.closeGapExplore()
        }
        val lensClearance = if (!gapOpen && activeTab.supportsMap && (!isSplitPane || canEdit)) 88.dp else 0.dp
        val creditsVisible = canRenderMap && attribution.isNotEmpty()
        val creditsClearance = if (!creditsVisible) 0.dp else if (density.fontScale >= 1.5f) 64.dp else 48.dp

        if (isSplitPane) {
            Row(modifier = Modifier.fillMaxSize()) {
                listPane(Modifier.weight(0.47f).fillMaxHeight().padding(bottom = sheet.height), true, lensClearance, listBackdrop, menuBackdrop)
                VerticalDivider(color = colors.divider)
                mapPane(Modifier.weight(0.53f).fillMaxHeight(), true, lensClearance, creditsClearance, mapBackdrop, menuBackdrop)
            }
        } else {
            AnimatedContent(
                targetState = mapVisible,
                modifier = Modifier.fillMaxSize().padding(bottom = sheet.height),
                transitionSpec = { IllucMotion.crossfadeTransition(reducedMotion) },
                label = "List and map mode",
            ) { showMap ->
                if (showMap) {
                    mapPane(Modifier.fillMaxSize(), false, lensClearance, creditsClearance, mapBackdrop, menuBackdrop)
                } else {
                    listPane(Modifier.fillMaxSize(), false, lensClearance, listBackdrop, menuBackdrop)
                }
            }
        }

        AnimatedVisibility(
            visible = activeTab.supportsMap && !gapOpen,
            enter = IllucMotion.dockEnter(reducedMotion),
            exit = IllucMotion.dockExit(reducedMotion),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(if (isSplitPane) 0.47f else 1f)
                .navigationBarsPadding()
                .padding(bottom = if (mapVisible && !isSplitPane) creditsClearance else 0.dp)
                .padding(12.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TripLens(
                    mapVisible = mapVisible,
                    split = isSplitPane,
                    backdrop = lensBackdrop,
                    canEdit = canEdit && activeTab != TripWorkspaceTab.EXPLORE,
                    saved = activeTab == TripWorkspaceTab.SAVED,
                    search = canSearch,
                    onMapChange = {
                        mapState.droppingPin = false
                        viewModel.setMapModeActive(it)
                    },
                    onAction = {
                        if (activeTab == TripWorkspaceTab.SAVED) actions.addPlace()
                        else actions.addTripEvent(workspace.selectedDayDate)
                    },
                )
            }
        }
        if (gapOpen) {
            gapPane(
                Modifier.align(Alignment.BottomStart).fillMaxWidth(if (isSplitPane) 0.47f else 1f).height(sheet.height),
                sheet.handle,
                mapVisible,
                isSplitPane,
            )
        }
    }
}


@Composable
internal fun TripMapWorkspaceHeader(
    snapshot: TripSnapshot,
    session: ActiveSession,
    uiState: IllucUiState,
    planDates: List<String>,
    offlineReadiness: TripOfflineReadiness,
    isOnline: Boolean,
    showBackButton: Boolean,
    headerBackdrop: LayerBackdrop?,
    menuBackdrop: MenuBackdrop,
    sheets: TripWorkspaceSheetState,
    viewModel: IllucViewModel,
    onSelectTab: (TripWorkspaceTab) -> Unit,
    onBack: () -> Unit,
) {
    val canEdit = snapshot.trip.role.canEdit
    val isOwner = snapshot.trip.role.isOwner
    val activeTab = uiState.activeWorkspaceTab
    val memberNames = remember(uiState.tripMembersCache, snapshot.trip.owner, session) {
        val members = uiState.tripMembersCache.map { it.user }.ifEmpty {
            listOfNotNull(snapshot.trip.owner, UserSummary(session.userId, session.username, session.displayName))
                .distinctBy { it.id }
        }
        members.map { it.displayName.ifBlank { it.username } }.filter(String::isNotBlank)
    }

    TripWorkspaceHeader(
        tripTitle = snapshot.trip.title,
        tripDates = DateTimeFormatting.formatCompactRange(snapshot.trip.startDate, snapshot.trip.endDate)
            ?: DateTimeFormatting.formatCompactRange(planDates.firstOrNull(), planDates.lastOrNull()),
        memberNames = memberNames,
        memberCount = snapshot.trip.memberCount,
        canEdit = canEdit,
        isOwner = isOwner,
        isOnline = isOnline,
        isRefreshing = uiState.isRefreshingSelectedTrip || uiState.isMutatingTrip,
        offlineStatusLabel = offlineReadiness.headerStatusLabel?.takeUnless {
            it == "Itinerary saved" || it == "Itinerary & passes saved"
        },
        showBackButton = showBackButton,
        backdrop = headerBackdrop,
        menuBackdrop = menuBackdrop,
        onBack = onBack,
        onOpenTripInfo = { sheets.showTripDetails = true },
        onEditTrip = { viewModel.openEditTripEditor(snapshot.trip) },
        onOpenMembers = viewModel::openTripMembersSheet,
        onShareItinerary = { sheets.shareItineraryDate = "" },
        onRefresh = {
            viewModel.refreshSelectedTrip()
            if (isOnline) {
                viewModel.refreshSelectedTripTickets(autoDownloadPermitted = true)
                viewModel.refreshTripMembersCache()
            }
        },
        onOpenOfflineMaps = { sheets.showOfflineMaps = true },
        onDeleteTrip = { sheets.confirmTripDelete = true },
    )
    TripTabs(
        active = activeTab,
        onSelect = onSelectTab,
    )
}
