package app.illuc.android.ui.maps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.MenuBackdrop
import app.illuc.android.ui.screens.filterSavedPlaces
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic
import com.kyant.backdrop.backdrops.LayerBackdrop

@Composable
internal fun TripMapScreen(
    snapshot: TripSnapshot,
    session: ActiveSession,
    config: MapsConfig?,
    configError: String?,
    initialDay: String?,
    initialStopId: String?,
    tripTitles: Map<String, String>,
    isOnline: Boolean,
    viewModel: IllucViewModel,
    showBackButton: Boolean = true,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeTab = uiState.activeWorkspaceTab
    val canEdit = snapshot.trip.role.canEdit
    val capabilities = config?.capabilities ?: MapCapabilities()
    val canSearch = isOnline && (capabilities.places || capabilities.autocomplete || capabilities.geocoding)
    val styleUrl = config?.style?.resolveUrl(session.serverUrl)

    val days = remember(snapshot) { DateTimeFormatting.buildDisplayDays(snapshot) }
    val isUndatedTrip = remember(snapshot.trip, days.size) {
        TripWorkspaceNav.isUndatedEmptyTrip(snapshot.trip, days.size)
    }
    val workspace = rememberTripWorkspaceState(snapshot, days, initialDay, initialStopId)
    val sheets = rememberTripWorkspaceSheetState(snapshot.trip.id)
    val mapState = rememberTripMapState(snapshot.trip.id, config, styleUrl, uiState.mapAppearance, isOnline)
    val mapAppearance = uiState.mapAppearance.takeIf { !mapState.fallbackStyle && config?.style?.mode == "openfreemap" }
    val offline = rememberTripMapOfflineState(snapshot, session, config, styleUrl, isOnline, uiState)
    val selectedDayDate = workspace.selectedDayDate
    val visibleMapDates = workspace.visibleMapDates
    val visibleDays = remember(days, selectedDayDate, visibleMapDates) { mapDays(days, selectedDayDate, visibleMapDates) }
    val visibleDates = visibleDays.map { it.date }
    TripWorkspaceEffects(snapshot, days, isUndatedTrip, workspace, uiState, viewModel, config, isOnline, visibleDates)

    val effectiveBookings = remember(snapshot) { TripPlanningLogic.effectiveBookingsForTrip(snapshot) }
    val ticketsByBookingId = remember(uiState.tripTickets) { uiState.tripTickets.groupBy { it.ticket.bookingId } }
    val savedFilter = workspace.savedFilter
    val savedSearchQuery = workspace.savedSearchQuery
    val filteredSavedPlaces = remember(snapshot, savedFilter, savedSearchQuery) {
        filterSavedPlaces(snapshot, savedFilter, savedSearchQuery)
    }
    val content = rememberTripMapContent(
        snapshot, config, activeTab, uiState.dayRouteStates, days, visibleDays,
        filteredSavedPlaces, workspace, mapState.exploreResults, sheets.placeEditor,
    )
    val camera = TripMapCamera(mapState, content, LocalReducedMotion.current)
    val actions = TripWorkspaceActions(snapshot, workspace, sheets, mapState, content, camera, scope, viewModel, activeTab, canSearch)
    val tickets = TripWorkspaceTickets(context, snapshot, session, isOnline, sheets, viewModel)
    tickets.TicketChoiceDialog(ticketsByBookingId, uiState)
    KeepMapCameraInSync(activeTab, visibleDates, savedFilter, mapState, content, camera)

    val planDates = remember(days) { days.map { it.date } }
    val workspaceHeader: @Composable (LayerBackdrop?, MenuBackdrop) -> Unit = { backdrop, menuBackdrop ->
        TripMapWorkspaceHeader(
            snapshot, session, uiState, planDates, offline.readiness, isOnline,
            showBackButton, backdrop, menuBackdrop, sheets, viewModel, actions::selectTab,
        )
    }

    TripWorkspaceLayout(
        uiState = uiState,
        canEdit = canEdit,
        canSearch = canSearch,
        canRenderMap = styleUrl != null && mapState.renderedError == null,
        isUndatedTrip = isUndatedTrip,
        attribution = content.attribution,
        activeSelectedMarkerId = content.activeSelectedMarkerId,
        workspace = workspace,
        mapState = mapState,
        sheets = sheets,
        actions = actions,
        viewModel = viewModel,
        listPane = { modifier, split, lensClearance, backdrop, menuBackdrop ->
            TripWorkspaceListPane(
                modifier = modifier,
                snapshot = snapshot,
                session = session,
                uiState = uiState,
                config = config,
                days = days,
                planDates = planDates,
                isUndatedTrip = isUndatedTrip,
                isOnline = isOnline,
                isSplitPane = split,
                lensClearance = lensClearance,
                menuBackdrop = menuBackdrop,
                listBackdrop = backdrop,
                workspace = workspace,
                sheets = sheets,
                actions = actions,
                camera = camera,
                tickets = tickets,
                viewModel = viewModel,
                header = { workspaceHeader(backdrop, menuBackdrop) },
            )
        },
        mapPane = { modifier, split, lensClearance, creditsClearance, backdrop, menuBackdrop ->
            TripMapWorkspacePane(
                modifier = modifier,
                isSplitPane = split,
                lensClearance = lensClearance,
                creditsClearance = creditsClearance,
                mapBackdrop = backdrop,
                menuBackdrop = menuBackdrop,
                snapshot = snapshot,
                uiState = uiState,
                config = config,
                configError = configError,
                styleUrl = styleUrl,
                mapAppearance = mapAppearance,
                capabilities = capabilities,
                isOnline = isOnline,
                canSearch = canSearch,
                days = days,
                planDates = planDates,
                visibleDays = visibleDays,
                filteredSavedPlaces = filteredSavedPlaces,
                effectiveBookings = effectiveBookings,
                ticketsByBookingId = ticketsByBookingId,
                offlineReadiness = offline.readiness,
                workspace = workspace,
                mapState = mapState,
                sheets = sheets,
                content = content,
                actions = actions,
                camera = camera,
                tickets = tickets,
                viewModel = viewModel,
                header = { workspaceHeader(backdrop, menuBackdrop) },
            )
        },
    )

    TripWorkspaceSheets(
        snapshot, session, uiState, days, capabilities, isOnline, isUndatedTrip, workspace, sheets,
        offline, effectiveBookings, ticketsByBookingId, tickets, scope, viewModel,
    )
    TripMapSheets(
        snapshot, session, uiState, config, styleUrl, mapAppearance, capabilities, isOnline, days,
        planDates, visibleDates, tripTitles, workspace, sheets, mapState, content, offline, actions, viewModel,
    )
}
