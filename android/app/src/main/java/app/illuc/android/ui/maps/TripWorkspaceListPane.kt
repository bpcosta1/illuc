package app.illuc.android.ui.maps

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.components.fadeBehindControls
import app.illuc.android.ui.components.fadeBehindTopControls
import app.illuc.android.ui.screens.BookingAddHandlers
import app.illuc.android.ui.screens.TripBookingsTab
import app.illuc.android.ui.screens.TripExploreTab
import app.illuc.android.ui.screens.TripItineraryTab
import app.illuc.android.ui.screens.TripSavedTab
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop

@Composable
internal fun TripWorkspaceListPane(
    modifier: Modifier,
    snapshot: TripSnapshot,
    session: ActiveSession,
    uiState: IllucUiState,
    config: MapsConfig?,
    days: List<ItineraryDay>,
    planDates: List<String>,
    isUndatedTrip: Boolean,
    isOnline: Boolean,
    isSplitPane: Boolean,
    lensClearance: Dp,
    menuBackdrop: MenuBackdrop,
    listBackdrop: LayerBackdrop?,
    workspace: TripWorkspaceState,
    gapPreview: ExploreGapContent?,
    sheets: TripWorkspaceSheetState,
    actions: TripWorkspaceActions,
    camera: TripMapCamera,
    tickets: TripWorkspaceTickets,
    viewModel: IllucViewModel,
    header: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val reducedMotion = LocalReducedMotion.current
    val colors = LocalIllucColors.current
    val activeTab = uiState.activeWorkspaceTab
    val canEdit = snapshot.trip.role.canEdit
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var listHeaderHeightPx by remember { mutableIntStateOf(0) }
    val listHeaderHeight = if (listHeaderHeightPx > 0) {
        with(density) { listHeaderHeightPx.toDp() }
    } else {
        statusBarTop + 114.dp
    }
    val topFadeHeight = (listHeaderHeight - statusBarTop + 10.dp).coerceAtLeast(112.dp)

    Box(modifier = modifier.background(colors.canvas)) {
        AnimatedContent(
            targetState = activeTab,
            modifier = Modifier
                .fillMaxSize()
                .fadeBehindTopControls(topFadeHeight)
                .then(if (lensClearance > 0.dp) Modifier.fadeBehindControls(96.dp) else Modifier)
                .then(if (gapPreview == null) Modifier.navigationBarsPadding() else Modifier)
                .then(listBackdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier)
                .background(colors.canvas),
            transitionSpec = {
                val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                IllucMotion.tabTransition(direction = direction, reducedMotion = reducedMotion)
            },
            label = "Workspace tab content",
        ) { tab ->
            when (tab) {
                TripWorkspaceTab.PLAN -> TripItineraryTab(
                    snapshot = snapshot,
                    days = days,
                    selectedDayDate = workspace.selectedDayDate,
                    isUndated = isUndatedTrip,
                    selectedStopId = workspace.selectedStopId,
                    dayRouteStates = uiState.dayRouteStates,
                    routingNotice = when {
                        !uiState.autoRoutingEnabled -> "Automatic travel estimates are off. Open Directions from any stop."
                        config?.capabilities?.routing == false -> "Travel estimates are unavailable. Open Directions from any stop."
                        !isOnline -> "New travel estimates require a connection."
                        else -> null
                    },
                    tickets = uiState.tripTickets,
                    canEdit = canEdit,
                    isMutating = uiState.isMutatingTrip,
                    listState = workspace.itineraryListState,
                    topInset = listHeaderHeight,
                    bottomInset = lensClearance,
                    menuBackdrop = menuBackdrop,
                    onOpenMap = actions::openStopOnMap,
                    onSetDates = { viewModel.openEditTripEditor(snapshot.trip) },
                    onGoToSaved = { actions.selectTab(TripWorkspaceTab.SAVED) },
                    onAddStop = actions::addTripEvent,
                    onStay = { viewModel.openStayEditor(stay = it) },
                    onTransport = { viewModel.openTransportEditor(transport = it) },
                    onChangeOrigin = viewModel::openDayOriginEditor,
                    onEditDay = { day -> viewModel.openDayEditor(day) },
                    onShareDay = { day -> sheets.shareItineraryDate = day.date },
                    onSelectStop = { stop ->
                        workspace.selectedStopId = if (workspace.selectedStopId == stop.id && !isSplitPane) null else stop.id
                        if (isSplitPane) {
                            (stop.location.point() ?: stop.arrivalLocation.point())?.let { camera.focusPoints(listOf(it)) }
                        }
                    },
                    onEditStop = viewModel::openEditStopEditor,
                    onMoveStopUp = { dayDate, stopId -> viewModel.reorderStopWithinDay(dayDate, stopId, moveUp = true) },
                    onMoveStopDown = { dayDate, stopId -> viewModel.reorderStopWithinDay(dayDate, stopId, moveUp = false) },
                    onMoveStopToDay = viewModel::openMoveStopDialog,
                    onDeleteStop = { stop -> sheets.pendingStopDelete = stop },
                    onLinkBookingForStop = actions::linkBooking,
                    onOpenTicketShortcut = tickets::openTicketShortcut,
                    onSetTravelMode = viewModel::setTravelLegPreference,
                    canChangeTravelMode = canEdit && isOnline,
                    keptConflictIds = uiState.keptConflictIds,
                    onKeepConflict = viewModel::keepScheduleConflict,
                    onCopiedFeedback = viewModel::showNotice,
                    onExploreNearby = actions::openExploreNearby,
                    onExploreGap = actions::openExploreGap,
                    onPlanDay = viewModel.planner::open,
                    gapPreview = gapPreview,
                    onGapPreviewDurationChange = { workspace.gap.duration = it.coerceIn(GAP_VISIT_STEP_MINUTES, MAX_GAP_VISIT_MINUTES) },
                    tripWeather = uiState.tripWeather?.takeIf { it.tripId == snapshot.trip.id },
                    temperatureUnitPreference = uiState.temperatureUnitPreference,
                    onOpenDayWeather = { dayWeather -> sheets.selectedWeatherDate = dayWeather.date },
                    modifier = Modifier.fillMaxSize(),
                )

                TripWorkspaceTab.SAVED -> TripSavedTab(
                    snapshot = snapshot,
                    days = days,
                    isUndated = isUndatedTrip,
                    activeFilter = workspace.savedFilter,
                    searchQuery = workspace.savedSearchQuery,
                    canEdit = canEdit,
                    isOnline = isOnline,
                    listState = workspace.savedListState,
                    topInset = listHeaderHeight,
                    bottomInset = lensClearance,
                    menuBackdrop = menuBackdrop,
                    onSetDates = { viewModel.openEditTripEditor(snapshot.trip) },
                    onFilterChange = { workspace.savedFilter = it },
                    onSearchQueryChange = { workspace.savedSearchQuery = it },
                    onOpenMap = actions::openSavedPlaceOnMap,
                    onAddSavedPlace = actions::addPlace,
                    onEditSavedPlace = { place -> actions.openPlaceEditor(place.location, saved = place) },
                    onAddPlaceToDay = { place -> sheets.addPlaceToDayTarget = place },
                    onJumpToStop = { stop ->
                        workspace.selectedDayDate = stop.dayDate
                        workspace.selectedStopId = stop.id
                        actions.selectTab(TripWorkspaceTab.PLAN)
                        viewModel.setMapModeActive(false)
                    },
                    onLinkSuggestedStop = { stop, place ->
                        viewModel.linkStopToSavedPlace(stop, place.id)
                    },
                    onManagePlaceCollections = { place -> sheets.manageCollectionsPlace = place },
                    onRemoveFromCollection = { collection, place ->
                        viewModel.removePlaceFromCollection(collection, place.id)
                    },
                    onUnsavePlace = { place -> sheets.pendingUnsavePlace = place },
                    onCreateCollection = { viewModel.openCollectionEditor() },
                    onEditCollection = { collection -> viewModel.openCollectionEditor(collection) },
                    onDeleteCollection = { collection -> viewModel.deleteCollection(collection) },
                    onCopiedFeedback = viewModel::showNotice,
                    modifier = Modifier.fillMaxSize(),
                )

                TripWorkspaceTab.EXPLORE -> TripExploreTab(
                    snapshot = snapshot,
                    results = filterExploreSuggestions(uiState.tripExplore.results, workspace.exploreFilters),
                    isLoading = uiState.tripExplore.isLoading,
                    partial = uiState.tripExplore.partial,
                    rainyForecast = uiState.tripExplore.requestKey?.rainy == true,
                    errorMessage = uiState.tripExplore.errorMessage,
                    actionErrorMessage = uiState.tripExplore.actionErrorMessage,
                    pendingDismissalKeys = uiState.tripExplore.pendingDismissalKeys,
                    canEdit = canEdit,
                    isUndated = isUndatedTrip,
                    planDates = planDates,
                    scopeDate = workspace.exploreDate,
                    afterStopId = workspace.exploreAfterStopId,
                    beforeStopId = workspace.exploreBeforeStopId,
                    selectedDayDate = workspace.exploreDate ?: workspace.selectedDayDate,
                    activeFilters = workspace.exploreFilters,
                    selectedKey = workspace.selectedExploreKey,
                    listState = workspace.exploreListState,
                    topInset = listHeaderHeight,
                    bottomInset = lensClearance,
                    onScopeChange = { date ->
                        workspace.exploreDate = date
                        workspace.exploreAfterStopId = null
                        workspace.exploreBeforeStopId = null
                        workspace.selectedExploreKey = null
                        if (date != null) workspace.selectedDayDate = date
                    },
                    onToggleFilter = { filter ->
                        workspace.exploreFilters = if (filter in workspace.exploreFilters) {
                            workspace.exploreFilters - filter
                        } else {
                            workspace.exploreFilters + filter
                        }
                    },
                    onRetry = viewModel::refreshTripExplore,
                    onSelect = { suggestion ->
                        actions.selectExploreSuggestion(suggestion)
                        if (!isSplitPane) viewModel.setMapModeActive(true)
                    },
                    onSave = actions::saveExploreSuggestion,
                    onAddToDay = actions::addExploreSuggestionToDay,
                    onSetDates = { viewModel.openEditTripEditor(snapshot.trip) },
                    onDismiss = actions::setExploreDismissed,
                    onOpenSaved = { actions.selectTab(TripWorkspaceTab.SAVED) },
                    modifier = Modifier.fillMaxSize(),
                )

                TripWorkspaceTab.BOOKINGS -> TripBookingsTab(
                    snapshot = snapshot,
                    tickets = uiState.tripTickets,
                    members = uiState.tripMembersCache,
                    currentUserId = session.userId,
                    currentUserDisplayName = session.displayName.ifBlank { session.username },
                    activeFilter = workspace.bookingsFilter,
                    canEdit = canEdit,
                    isOnline = isOnline,
                    ticketsError = uiState.ticketsError,
                    listState = workspace.bookingsListState,
                    topInset = listHeaderHeight,
                    bottomInset = lensClearance,
                    menuBackdrop = menuBackdrop,
                    onSelectFilter = { workspace.bookingsFilter = it },
                    addHandlers = BookingAddHandlers(
                        openReservationEditor = {
                            viewModel.openBookingEditor(defaultCategory = StopCategory.ACTIVITY)
                        },
                        openStayEditor = {
                            viewModel.openStayEditor()
                        },
                        openTransportationEditor = {
                            viewModel.openTransportEditor(fromBookings = true)
                        },
                        openFileOrLinkEditor = {
                            viewModel.openTicketEditor()
                        },
                    ),
                    onStay = { viewModel.openStayEditor(stay = it) },
                    onTransport = { viewModel.openTransportEditor(transport = it) },
                    onOpenBookingDetail = { booking -> sheets.selectedBookingDetailId = booking.id },
                    onOpenTicket = tickets::openTicket,
                    onDownloadTicket = { ticketId ->
                        viewModel.downloadTicketFile(snapshot.trip.id, ticketId, silent = false)
                    },
                    onCopiedFeedback = viewModel::showNotice,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { listHeaderHeightPx = it.height },
        ) {
            header()
            if (activeTab == TripWorkspaceTab.PLAN && gapPreview == null) {
                PlanDateStrip(planDates, workspace.selectedDayDate, workspace.planDateStripState, actions::selectPlanDay)
            }
            uiState.tripDetailError?.let { error ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}
