package app.illuc.android.ui.maps

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.screens.BookingsFilter
import app.illuc.android.ui.screens.SavedFilterSelection
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.state.TripWorkspaceTab
import java.time.LocalDate

internal class TripWorkspaceState(
    selectedDayDate: MutableState<String?>,
    selectedStopId: MutableState<String?>,
    selectedSavedPlaceId: MutableState<String?>,
    savedFilter: MutableState<SavedFilterSelection>,
    savedSearchQuery: MutableState<String>,
    bookingsFilter: MutableState<BookingsFilter>,
    exploreDate: MutableState<String?>,
    exploreAfterStopId: MutableState<String?>,
    exploreBeforeStopId: MutableState<String?>,
    selectedExploreKey: MutableState<String?>,
    exploreFilters: MutableState<Set<ExploreFilter>>,
    val gap: ExploreGapState,
    tabBackStack: MutableState<List<TripWorkspaceTab>>,
    visibleMapDates: MutableState<List<String>?>,
    showRoutes: MutableState<Boolean>,
    val itineraryListState: LazyListState,
    val planDateStripState: LazyListState,
    val savedListState: LazyListState,
    val bookingsListState: LazyListState,
    val exploreListState: LazyListState,
) {
    var selectedDayDate by selectedDayDate
    var selectedStopId by selectedStopId
    var selectedSavedPlaceId by selectedSavedPlaceId
    var savedFilter by savedFilter
    var savedSearchQuery by savedSearchQuery
    var bookingsFilter by bookingsFilter
    var exploreDate by exploreDate
    var exploreAfterStopId by exploreAfterStopId
    var exploreBeforeStopId by exploreBeforeStopId
    var selectedExploreKey by selectedExploreKey
    var exploreFilters by exploreFilters
    var tabBackStack by tabBackStack
    var visibleMapDates by visibleMapDates
    var showRoutes by showRoutes
}

@Composable
internal fun rememberTripWorkspaceState(
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    initialDay: String?,
    initialStopId: String?,
): TripWorkspaceState {
    val tabBackStack = remember(snapshot.trip.id) { mutableStateOf<List<TripWorkspaceTab>>(emptyList()) }
    val selectedDayDate = rememberSaveable(snapshot.trip.id) {
        val today = LocalDate.now().toString()
        mutableStateOf(
            initialDay
                ?: days.find { it.date == today }?.date
                ?: days.find { it.stops.isNotEmpty() }?.date
                ?: days.firstOrNull()?.date,
        )
    }
    val selectedStopId = rememberSaveable(snapshot.trip.id) { mutableStateOf(initialStopId) }
    val selectedSavedPlaceId = rememberSaveable(snapshot.trip.id) { mutableStateOf<String?>(null) }
    val savedFilter = remember(snapshot.trip.id) { mutableStateOf<SavedFilterSelection>(SavedFilterSelection.All) }
    val savedSearchQuery = rememberSaveable(snapshot.trip.id) { mutableStateOf("") }
    val bookingsFilter = rememberSaveable(snapshot.trip.id) { mutableStateOf(BookingsFilter.ALL) }
    val visibleMapDates = rememberSaveable(
        snapshot.trip.id,
        stateSaver = Saver(save = { it?.let { dates -> ArrayList(dates) } }, restore = { it.toList() }),
    ) { mutableStateOf<List<String>?>(null) }
    val showRoutes = rememberSaveable(snapshot.trip.id) { mutableStateOf(true) }

    // Hoisted list states preserve scroll positions across List <-> Map and tab switches.
    val itineraryListState = rememberLazyListState()
    val planDateStripState = rememberLazyListState()
    val savedListState = rememberLazyListState()
    val bookingsListState = rememberLazyListState()
    val exploreListState = rememberLazyListState()
    val exploreDate = rememberSaveable(snapshot.trip.id) { mutableStateOf<String?>(null) }
    val exploreAfterStopId = rememberSaveable(snapshot.trip.id) { mutableStateOf<String?>(null) }
    val exploreBeforeStopId = rememberSaveable(snapshot.trip.id) { mutableStateOf<String?>(null) }
    val selectedExploreKey = rememberSaveable(snapshot.trip.id) { mutableStateOf<String?>(null) }
    val exploreFilters = remember(snapshot.trip.id) { mutableStateOf<Set<ExploreFilter>>(emptySet()) }
    val gap = rememberExploreGapState(snapshot.trip.id)

    return TripWorkspaceState(
        selectedDayDate = selectedDayDate,
        selectedStopId = selectedStopId,
        selectedSavedPlaceId = selectedSavedPlaceId,
        savedFilter = savedFilter,
        savedSearchQuery = savedSearchQuery,
        bookingsFilter = bookingsFilter,
        exploreDate = exploreDate,
        exploreAfterStopId = exploreAfterStopId,
        exploreBeforeStopId = exploreBeforeStopId,
        selectedExploreKey = selectedExploreKey,
        exploreFilters = exploreFilters,
        gap = gap,
        tabBackStack = tabBackStack,
        visibleMapDates = visibleMapDates,
        showRoutes = showRoutes,
        itineraryListState = itineraryListState,
        planDateStripState = planDateStripState,
        savedListState = savedListState,
        bookingsListState = bookingsListState,
        exploreListState = exploreListState,
    )
}

@Composable
internal fun TripWorkspaceEffects(
    snapshot: TripSnapshot,
    days: List<ItineraryDay>,
    isUndatedTrip: Boolean,
    workspace: TripWorkspaceState,
    uiState: IllucUiState,
    viewModel: IllucViewModel,
    config: MapsConfig?,
    isOnline: Boolean,
    visibleDates: List<String>,
) {
    val activeTab = uiState.activeWorkspaceTab
    var initialDestinationApplied by rememberSaveable(snapshot.trip.id) { mutableStateOf(false) }
    LaunchedEffect(snapshot.trip.id, isUndatedTrip) {
        if (!initialDestinationApplied) {
            initialDestinationApplied = true
            val initialDest = TripWorkspaceNav.resolveInitialDestination(snapshot, days.size)
            if (initialDest != activeTab) {
                viewModel.selectWorkspaceTab(initialDest)
            }
        }
    }

    // Keep day & saved collection filters valid if the trip snapshot changes.
    LaunchedEffect(days) {
        if (workspace.selectedDayDate != null && days.none { it.date == workspace.selectedDayDate }) {
            workspace.selectedDayDate = days.firstOrNull()?.date
        }
    }
    LaunchedEffect(workspace.selectedDayDate) {
        viewModel.selectDayFilter(workspace.selectedDayDate)
    }
    LaunchedEffect(snapshot.collections) {
        val current = workspace.savedFilter
        if (current is SavedFilterSelection.CustomCollection &&
            snapshot.collections.none { it.id == current.collectionId }
        ) {
            workspace.savedFilter = SavedFilterSelection.All
        }
    }
    LaunchedEffect(snapshot.trip.startDate, snapshot.trip.endDate, days) {
        val scopedDay = days.find { it.date == workspace.exploreDate }
        if (scopedDay == null) workspace.exploreDate = null
        val stops = scopedDay?.stops.orEmpty()
        val afterIndex = stops.indexOfFirst { it.id == workspace.exploreAfterStopId }
        val beforeIndex = stops.indexOfFirst { it.id == workspace.exploreBeforeStopId }
        if (afterIndex < 0 || (workspace.exploreBeforeStopId != null && beforeIndex != afterIndex + 1)) {
            workspace.exploreAfterStopId = null
            workspace.exploreBeforeStopId = null
        }
    }
    LaunchedEffect(uiState.mapSelectedStopId) {
        val requested = uiState.mapSelectedStopId
        if (!requested.isNullOrBlank()) {
            workspace.selectedStopId = requested
            val cleanId = requested.removePrefix("arrival/")
            snapshot.allStops.firstOrNull { it.id == cleanId }?.let { stop ->
                workspace.selectedDayDate = if (requested.startsWith("arrival/")) stop.end?.date ?: stop.dayDate else stop.dayDate
            }
        }
    }

    // Background refreshes triggered safely from UI (keeps ViewModel unit tests deterministic).
    LaunchedEffect(isOnline) {
        if (isOnline) viewModel.refreshMapsConfig()
    }
    LaunchedEffect(snapshot.trip.id, isOnline) {
        if (isOnline) {
            viewModel.refreshSelectedTripTickets(autoDownloadPermitted = true)
            viewModel.refreshTripMembersCache()
        }
    }
    var lastWeatherDates by remember(snapshot.trip.id) { mutableStateOf<Pair<String?, String?>?>(null) }
    LaunchedEffect(
        snapshot.trip.id,
        snapshot.trip.startDate,
        snapshot.trip.endDate,
        config?.capabilities?.weather,
        isOnline,
    ) {
        if (isOnline && config?.capabilities?.weather == true) {
            val currentDates = snapshot.trip.startDate to snapshot.trip.endDate
            val datesChanged = lastWeatherDates != null && lastWeatherDates != currentDates
            lastWeatherDates = currentDates
            viewModel.refreshSelectedTripWeather(force = datesChanged)
        }
    }
    val exploreKey = currentExploreRequestKey(snapshot, workspace, uiState)
    LaunchedEffect(
        snapshot.trip.id,
        snapshot.trip.revision,
        activeTab,
        workspace.gap.anchors,
        exploreKey,
        isOnline,
    ) {
        if (activeTab == TripWorkspaceTab.EXPLORE || workspace.gap.anchors?.resolve(snapshot.days) != null) {
            viewModel.loadTripExplore(
                exploreKey,
            )
        }
    }

    val routingDates = (listOfNotNull(workspace.selectedDayDate) + visibleDates +
        if (workspace.selectedDayDate == null) days.map { it.date } else emptyList()).distinct()
    LaunchedEffect(snapshot.trip.id, snapshot.trip.revision, snapshot.travelLegPreferences, routingDates, activeTab, config?.capabilities?.routing,
        isOnline, uiState.autoRoutingEnabled) {
        if (activeTab == TripWorkspaceTab.PLAN) viewModel.ensureDayRoutes(routingDates)
        else viewModel.cancelDayRoutes()
    }
    DisposableEffect(viewModel) {
        onDispose { viewModel.cancelDayRoutes() }
    }
}


internal enum class MapSheet(val title: String) {
    APPEARANCE("Map appearance"),
    SEARCH("Search map"),
}

internal class TripWorkspaceSheetState(
    showTripDetails: MutableState<Boolean>,
    chooseTripEvent: MutableState<Boolean>,
    addEventDate: MutableState<String?>,
    placeEditor: MutableState<PlaceDraft?>,
    addPlaceToDayTarget: MutableState<SavedPlace?>,
    manageCollectionsPlace: MutableState<SavedPlace?>,
    selectedBookingDetailId: MutableState<String?>,
    mapSheet: MutableState<MapSheet?>,
    compareMapDays: MutableState<Boolean>,
    showOfflineMaps: MutableState<Boolean>,
    showCreditsDialog: MutableState<Boolean>,
    confirmTripDelete: MutableState<Boolean>,
    pendingStopDelete: MutableState<ItineraryStop?>,
    pendingUnsavePlace: MutableState<SavedPlace?>,
    ticketChoiceTarget: MutableState<Pair<String, String>?>,
    selectedWeatherDate: MutableState<String?>,
    shareItineraryDate: MutableState<String?>,
) {
    var showTripDetails by showTripDetails
    var chooseTripEvent by chooseTripEvent
    var addEventDate by addEventDate
    var placeEditor by placeEditor
    var addPlaceToDayTarget by addPlaceToDayTarget
    var manageCollectionsPlace by manageCollectionsPlace
    var selectedBookingDetailId by selectedBookingDetailId
    var mapSheet by mapSheet
    var compareMapDays by compareMapDays
    var showOfflineMaps by showOfflineMaps
    var showCreditsDialog by showCreditsDialog
    var confirmTripDelete by confirmTripDelete
    var pendingStopDelete by pendingStopDelete
    var pendingUnsavePlace by pendingUnsavePlace
    var ticketChoiceTarget by ticketChoiceTarget
    var selectedWeatherDate by selectedWeatherDate
    var shareItineraryDate by shareItineraryDate
}

@Composable
internal fun rememberTripWorkspaceSheetState(tripId: String): TripWorkspaceSheetState {
    val showTripDetails = rememberSaveable(tripId) { mutableStateOf(false) }
    val chooseTripEvent = rememberSaveable(tripId) { mutableStateOf(false) }
    val addEventDate = rememberSaveable(tripId) { mutableStateOf<String?>(null) }

    // Local sheets & dialogs
    val placeEditor = remember { mutableStateOf<PlaceDraft?>(null) }
    val addPlaceToDayTarget = remember { mutableStateOf<SavedPlace?>(null) }
    val manageCollectionsPlace = remember { mutableStateOf<SavedPlace?>(null) }
    val selectedBookingDetailId = remember { mutableStateOf<String?>(null) }
    val mapSheet = remember { mutableStateOf<MapSheet?>(null) }
    val compareMapDays = remember { mutableStateOf(false) }
    val showOfflineMaps = remember { mutableStateOf(false) }
    val showCreditsDialog = remember { mutableStateOf(false) }
    val confirmTripDelete = remember { mutableStateOf(false) }
    val pendingStopDelete = remember { mutableStateOf<ItineraryStop?>(null) }
    val pendingUnsavePlace = remember { mutableStateOf<SavedPlace?>(null) }
    val ticketChoiceTarget = remember(tripId) { mutableStateOf<Pair<String, String>?>(null) }
    val selectedWeatherDate = rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    val shareItineraryDate = rememberSaveable(tripId) { mutableStateOf<String?>(null) }

    return TripWorkspaceSheetState(
        showTripDetails = showTripDetails,
        chooseTripEvent = chooseTripEvent,
        addEventDate = addEventDate,
        placeEditor = placeEditor,
        addPlaceToDayTarget = addPlaceToDayTarget,
        manageCollectionsPlace = manageCollectionsPlace,
        selectedBookingDetailId = selectedBookingDetailId,
        mapSheet = mapSheet,
        compareMapDays = compareMapDays,
        showOfflineMaps = showOfflineMaps,
        showCreditsDialog = showCreditsDialog,
        confirmTripDelete = confirmTripDelete,
        pendingStopDelete = pendingStopDelete,
        pendingUnsavePlace = pendingUnsavePlace,
        ticketChoiceTarget = ticketChoiceTarget,
        selectedWeatherDate = selectedWeatherDate,
        shareItineraryDate = shareItineraryDate,
    )
}
