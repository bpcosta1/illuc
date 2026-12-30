package app.illuc.android.ui.maps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.screens.ExploreSuggestionCard
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import com.kyant.backdrop.backdrops.LayerBackdrop

@Composable
internal fun TripMapWorkspacePane(
    modifier: Modifier,
    isSplitPane: Boolean,
    lensClearance: Dp,
    creditsClearance: Dp,
    mapBackdrop: LayerBackdrop?,
    menuBackdrop: MenuBackdrop,
    snapshot: TripSnapshot,
    uiState: IllucUiState,
    config: MapsConfig?,
    configError: String?,
    styleUrl: String?,
    mapAppearance: MapAppearance?,
    capabilities: MapCapabilities,
    isOnline: Boolean,
    canSearch: Boolean,
    days: List<ItineraryDay>,
    planDates: List<String>,
    visibleDays: List<ItineraryDay>,
    filteredSavedPlaces: List<SavedPlace>,
    effectiveBookings: List<TripBooking>,
    ticketsByBookingId: Map<String, List<TicketWithOfflineState>>,
    offlineReadiness: TripOfflineReadiness,
    workspace: TripWorkspaceState,
    mapState: TripMapState,
    sheets: TripWorkspaceSheetState,
    content: TripMapContent,
    actions: TripWorkspaceActions,
    camera: TripMapCamera,
    tickets: TripWorkspaceTickets,
    viewModel: IllucViewModel,
    header: @Composable () -> Unit,
) {
    val colors = LocalIllucColors.current
    val activeTab = uiState.activeWorkspaceTab
    val canEdit = snapshot.trip.role.canEdit
    val canRenderMap = styleUrl != null && mapState.renderedError == null
    val showSelectionCard = workspace.gap.anchors == null && (activeTab == TripWorkspaceTab.SAVED || workspace.selectedStopId != null)
    val viewport = mapState.viewport
    val viewportCoverage = remember(viewport, offlineReadiness.mapCoverage.compatibleRegions) {
        evaluateViewportCoverage(viewport, offlineReadiness.mapCoverage.compatibleRegions)
    }

    TripMapPane(
        modifier = modifier,
        isSplitPane = isSplitPane,
        showSelectionCard = showSelectionCard,
        lensClearance = lensClearance,
        creditsClearance = creditsClearance,
        canvas = { topInset, bottomInset ->
            TripMapCanvas(
                config = config,
                configError = configError,
                styleUrl = styleUrl,
                mapAppearance = mapAppearance,
                isOnline = isOnline,
                canEdit = canEdit,
                allowsManualPins = capabilities.manualPins,
                mapState = mapState,
                content = content,
                backdrop = mapBackdrop,
                topInset = topInset,
                bottomInset = bottomInset,
                onSelectMarker = actions::selectMarker,
                onSelectPoi = { actions.openPlaceEditor(it) },
                onDropPin = { point ->
                    actions.openPlaceEditor(
                        PlaceLocation("", latitude = point.latitude, longitude = point.longitude),
                        manual = true,
                    )
                },
                onRetry = actions::retryMap,
            )
        },
        topOverlays = { onChromeSizeChanged ->
            Column(Modifier.fillMaxWidth().onSizeChanged { onChromeSizeChanged(it.height) }) {
                if (!isSplitPane) {
                    Column(Modifier.background(Brush.verticalGradient(listOf(
                        colors.canvas.copy(alpha = 0.96f), colors.canvas.copy(alpha = 0.78f), Color.Transparent,
                    )))) { header() }
                }
                TripMapSearchBar(
                    searchArea = content.searchScope.defaultArea?.label
                        ?.takeUnless { it == "Day area" || it == "Trip area" }
                        ?: snapshot.trip.destination?.name,
                    activeTab = activeTab,
                    hasPlanDates = planDates.isNotEmpty(),
                    followsPlan = workspace.visibleMapDates == null,
                    visibleDayCount = visibleDays.size,
                    showRoutes = workspace.showRoutes,
                    canFit = content.fitPoints.isNotEmpty(),
                    canDrop = canEdit && capabilities.manualPins,
                    canRenderMap = canRenderMap,
                    canSearch = canSearch,
                    isOnline = isOnline,
                    isSplitPane = isSplitPane,
                    hasCustomAppearance = mapAppearance != null,
                    mapBackdrop = mapBackdrop,
                    menuBackdrop = menuBackdrop,
                    actions = MapToolsActions(
                        onSearch = { sheets.mapSheet = MapSheet.SEARCH },
                        onAppearance = { sheets.mapSheet = MapSheet.APPEARANCE },
                        onCompareDays = { sheets.compareMapDays = true },
                        onToggleRoutes = { workspace.showRoutes = !workspace.showRoutes },
                        onFitEntireTrip = { camera.fitEntireTrip(snapshot, activeTab) },
                        onStartPin = {
                            if (canRenderMap) mapState.droppingPin = true
                            else actions.openPlaceEditor(PlaceLocation(""), manual = true)
                        },
                        onOfflineMaps = { sheets.showOfflineMaps = true },
                        onCredits = { sheets.showCreditsDialog = true },
                        onRetryMap = actions::retryMap,
                        onPositionMap = camera::positionMap,
                    ),
                )
            }
            TripMapControls(
                snapshot = snapshot,
                activeTab = activeTab,
                planDates = planDates,
                visibleDays = visibleDays,
                selectedDayDate = workspace.selectedDayDate,
                followsPlan = workspace.visibleMapDates == null,
                savedFilter = workspace.savedFilter,
                savedCamera = mapState.savedCamera,
                canRenderMap = canRenderMap,
                canFit = content.fitPoints.isNotEmpty(),
                mapBackdrop = mapBackdrop,
                menuBackdrop = menuBackdrop,
                onFollowPlanDay = {
                    workspace.visibleMapDates = null
                    actions.selectPlanDay(it)
                },
                onSavedFilterChange = { workspace.savedFilter = it },
                onPositionMap = { camera.positionMap(it) },
                onFitVisible = camera::fitVisible,
            )
            TripMapBanners(
                droppingPin = mapState.droppingPin,
                isOnline = isOnline,
                canRenderMap = canRenderMap,
                viewportCoverage = viewportCoverage,
                offlineReadiness = offlineReadiness,
                exploreResultCount = if (activeTab == TripWorkspaceTab.EXPLORE) 0 else mapState.exploreResults.size,
                mapBackdrop = mapBackdrop,
                onCancelPin = { mapState.droppingPin = false },
                onFocusPoints = camera::focusPoints,
                onOpenOfflineMaps = { sheets.showOfflineMaps = true },
                onClearExploreResults = { mapState.exploreResults = emptyList() },
            )
        },
        bottomOverlays = {
            if (activeTab == TripWorkspaceTab.EXPLORE) {
                content.exploreSuggestions.withIndex().firstOrNull { it.value.key == workspace.selectedExploreKey }?.let { (index, suggestion) ->
                    ExploreSuggestionCard(
                        suggestion = suggestion,
                        pinNumber = index + 1,
                        selected = true,
                        canEdit = canEdit,
                        isPending = suggestion.key in uiState.tripExplore.pendingDismissalKeys,
                        scheduleDate = workspace.exploreDate ?: workspace.selectedDayDate,
                        isUndated = planDates.isEmpty(),
                        onSelect = { actions.selectExploreSuggestion(suggestion) },
                        onSave = { actions.saveExploreSuggestion(suggestion) },
                        onAddToDay = { actions.addExploreSuggestionToDay(suggestion) },
                        onSetDates = { viewModel.openEditTripEditor(snapshot.trip) },
                        onDismiss = { actions.setExploreDismissed(suggestion, !suggestion.dismissed) },
                        modifier = Modifier.fillMaxWidth()
                            .padding(bottom = if (isSplitPane) 8.dp else lensClearance)
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            } else if (showSelectionCard) MapSelectedItemCard(
                activeTab = activeTab,
                snapshot = snapshot,
                days = days,
                selectedDayDate = visibleDays.singleOrNull()?.date,
                visibleDayCount = visibleDays.size,
                shownStops = content.shownStops,
                selectedStopId = workspace.selectedStopId,
                dayRouteStates = uiState.dayRouteStates,
                filteredSavedPlaces = filteredSavedPlaces,
                selectedSavedPlaceId = workspace.selectedSavedPlaceId,
                effectiveBookings = effectiveBookings,
                ticketsByBookingId = ticketsByBookingId,
                canEdit = canEdit,
                isMutating = uiState.isMutatingTrip,
                bottomPadding = if (isSplitPane) 8.dp else lensClearance,
                menuBackdrop = menuBackdrop,
                backdropSource = mapBackdrop,
                stopActions = MapStopCardActions(
                    onEditStop = viewModel::openEditStopEditor,
                    onMoveStopToDay = viewModel::openMoveStopDialog,
                    onMoveStopUp = { stop -> viewModel.reorderStopWithinDay(stop.dayDate, stop.id, moveUp = true) },
                    onMoveStopDown = { stop -> viewModel.reorderStopWithinDay(stop.dayDate, stop.id, moveUp = false) },
                    onLinkBookingForStop = actions::linkBooking,
                    onDeleteStop = { stop -> sheets.pendingStopDelete = stop },
                    onOpenTicketShortcut = tickets::openTicketShortcut,
                ),
                onClear = actions::clearMapSelection,
                savedPlaceActions = MapSavedPlaceCardActions(
                    onAddSavedPlaceToDay = { place -> sheets.addPlaceToDayTarget = place },
                    onEditSavedPlace = { place -> actions.openPlaceEditor(place.location, saved = place) },
                    onManagePlaceCollections = { place -> sheets.manageCollectionsPlace = place },
                    onUnsavePlace = { place -> sheets.pendingUnsavePlace = place },
                ),
                onFitAll = camera::fitVisible,
                onFullJourney = if (content.cameraFitPlan.hasDistantEndpoints && mapState.exploreResults.isEmpty() && !mapState.droppingPin) {
                    camera::fitFullJourney
                } else null,
                onCopiedFeedback = viewModel::showNotice,
            )
            if (creditsClearance > 0.dp) {
                MapAttributionBar(content.attribution, creditsClearance) { sheets.showCreditsDialog = true }
            }
        },
    )
}
