package app.illuc.android.ui.maps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import app.illuc.android.data.api.AddSavedPlace
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.MapCapabilities
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.components.ConfirmDestructiveDialog
import app.illuc.android.ui.components.DayWeatherSheet
import app.illuc.android.ui.screens.AddSavedPlaceToDayDialog
import app.illuc.android.ui.screens.AddTripEventDialog
import app.illuc.android.ui.screens.BookingDetailSheet
import app.illuc.android.ui.screens.PlaceCollectionsSheet
import app.illuc.android.ui.screens.PlannerSheet
import app.illuc.android.ui.screens.ShareItinerarySheet
import app.illuc.android.ui.screens.TripDetailsSheet
import app.illuc.android.ui.screens.TripEventEditorSheet
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.state.TripWorkspaceTab
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun TripWorkspaceSheets(
    snapshot: TripSnapshot,
    session: ActiveSession,
    uiState: IllucUiState,
    days: List<ItineraryDay>,
    capabilities: MapCapabilities,
    isOnline: Boolean,
    isUndatedTrip: Boolean,
    workspace: TripWorkspaceState,
    sheets: TripWorkspaceSheetState,
    offline: TripMapOfflineState,
    effectiveBookings: List<TripBooking>,
    ticketsByBookingId: Map<String, List<TicketWithOfflineState>>,
    tickets: TripWorkspaceTickets,
    scope: CoroutineScope,
    viewModel: IllucViewModel,
) {
    val context = LocalContext.current
    val canEdit = snapshot.trip.role.canEdit
    uiState.planner?.takeIf { it.tripId == snapshot.trip.id }?.let { planner ->
        PlannerSheet(
            state = planner,
            isOnline = isOnline,
            stale = planner.stale || planner.revision != snapshot.trip.revision || !canEdit,
            onEdit = viewModel.planner::edit,
            onPreview = viewModel.planner::preview,
            onApply = viewModel.planner::apply,
            onIndoor = {
                viewModel.planner.close()
                workspace.exploreDate = planner.day.date
                workspace.selectedDayDate = planner.day.date
                workspace.exploreAfterStopId = null
                workspace.exploreBeforeStopId = null
                workspace.selectedExploreKey = null
                workspace.exploreFilters = setOf(ExploreFilter.INDOOR)
                workspace.tabBackStack = TripWorkspaceNav.pushTabHistory(
                    workspace.tabBackStack, TripWorkspaceTab.PLAN, TripWorkspaceTab.EXPLORE,
                )
                viewModel.selectWorkspaceTab(TripWorkspaceTab.EXPLORE)
                viewModel.setMapModeActive(false)
            },
            onRefresh = {
                viewModel.planner.close()
                viewModel.refreshSelectedTrip()
            },
            onClose = viewModel.planner::close,
        )
    }

    if (sheets.chooseTripEvent) {
        AddTripEventDialog(
            onVisit = {
                sheets.chooseTripEvent = false
                viewModel.openNewStopEditor(sheets.addEventDate, it)
            },
            onStay = {
                sheets.chooseTripEvent = false
                viewModel.openStayEditor(sheets.addEventDate)
            },
            onTransport = {
                sheets.chooseTripEvent = false
                viewModel.openTransportEditor(sheets.addEventDate)
            },
            supportsTripEvents = snapshot.snapshotVersion >= 2,
            onClose = { sheets.chooseTripEvent = false },
        )
    }

    uiState.tripEventEditor?.takeIf { it.tripId == snapshot.trip.id }?.let { editor ->
        TripEventEditorSheet(
            state = editor,
            snapshot = snapshot,
            canEdit = canEdit,
            isOnline = isOnline,
            onChange = viewModel::updateTripEventDraft,
            onSave = viewModel::saveTripEvent,
            onClose = viewModel::closeTripEventEditor,
        )
    }

    // --- Confirmation Dialogs & Auxiliary Sheets ---

    if (sheets.confirmTripDelete) {
        ConfirmDestructiveDialog(
            title = "Delete trip?",
            body = "Delete \"${snapshot.trip.title}\" and all of its stops, bookings, and cached tickets on this phone?",
            confirmLabel = "Delete trip",
            onConfirm = {
                sheets.confirmTripDelete = false
                viewModel.deleteTrip(snapshot.trip)
            },
            onDismiss = { sheets.confirmTripDelete = false },
        )
    }

    sheets.pendingStopDelete?.let { stop ->
        val linkedCount = TripPlanningLogic.bookingsForStop(snapshot, stop.id).size
        ConfirmDestructiveDialog(
            title = "Delete stop?",
            body = buildString {
                append("\"${stop.title}\" will be removed from ${DateTimeFormatting.formatDayHeader(stop.dayDate)}.")
                if (linkedCount > 0) {
                    append(" Its linked booking${if (linkedCount == 1) "" else "s"} will remain in Bookings.")
                }
            },
            confirmLabel = "Delete stop",
            onConfirm = {
                sheets.pendingStopDelete = null
                viewModel.deleteStop(stop)
            },
            onDismiss = { sheets.pendingStopDelete = null },
        )
    }

    sheets.pendingUnsavePlace?.let { place ->
        ConfirmDestructiveDialog(
            title = "Unsave from trip?",
            body = "Remove \"${place.location.name}\" from Saved places and all collections? Any stops already on your itinerary will stay.",
            confirmLabel = "Unsave",
            onConfirm = {
                val target = place
                sheets.pendingUnsavePlace = null
                scope.launch {
                    when (val res = viewModel.deleteMapItem(snapshot.trip.id, target.id, snapshot.trip.revision, route = false)) {
                        is ApiResult.Success -> viewModel.showNotice("Removed \"${target.location.name}\" from Saved.")
                        is ApiResult.Failure -> viewModel.showNotice(res.error.userMessage)
                    }
                }
            },
            onDismiss = { sheets.pendingUnsavePlace = null },
        )
    }

    sheets.placeEditor?.let { draft ->
        key(draft) {
            MapPlaceDialog(
                initial = draft,
                snapshot = snapshot,
                days = days.map { it.date },
                selectedDay = workspace.selectedDayDate,
                capabilities = capabilities,
                online = isOnline,
                canEdit = canEdit,
                viewModel = viewModel,
                onClose = { sheets.placeEditor = null },
            )
        }
    }

    if (sheets.showTripDetails) {
        TripDetailsSheet(
            snapshot = snapshot,
            offlineReadiness = offline.readiness,
            isOnline = isOnline,
            isRefreshing = uiState.isRefreshingSelectedTrip || uiState.isLoadingTickets,
            autoRoutingEnabled = uiState.autoRoutingEnabled,
            routingSupportedByServer = capabilities.routing,
            onToggleAutoRouting = viewModel::setAutoRoutingEnabled,
            onEditTrip = { viewModel.openEditTripEditor(snapshot.trip) },
            onOpenMembers = viewModel::openTripMembersSheet,
            onShareItinerary = { sheets.shareItineraryDate = workspace.selectedDayDate ?: "" },
            onOpenOfflineMaps = { sheets.showOfflineMaps = true },
            onRetrySync = {
                viewModel.refreshSelectedTrip()
                if (isOnline) {
                    viewModel.refreshSelectedTripTickets(autoDownloadPermitted = true, retryFailed = true)
                    viewModel.refreshTripMembersCache()
                    viewModel.refreshMapsConfig()
                }
            },
            onRetryPasses = { viewModel.retryPendingAndFailedTickets(snapshot.trip.id) },
            onRetryMapsConfig = viewModel::refreshMapsConfig,
            onReclaimPassFiles = { viewModel.removeAllLocalTicketFilesForTrip(snapshot.trip.id) },
            onReclaimMapDownloads = {
                scope.launch {
                    try {
                        val store = OfflineTripStore(context.applicationContext)
                        store.clearTrip(session.namespaceKey, snapshot.trip.id)
                        offline.regions = store.list(session.namespaceKey).map { it.record }
                        viewModel.showNotice("Removed offline map downloads. Trip data was kept.")
                    } catch (_: Exception) {
                        viewModel.showNotice("Offline map downloads could not be removed.")
                    } catch (_: LinkageError) {
                        viewModel.showNotice("Offline map storage is unavailable.")
                    }
                }
            },
            onDelete = { sheets.confirmTripDelete = true },
            onDismiss = { sheets.showTripDetails = false },
        )
    }

    sheets.addPlaceToDayTarget?.let { place ->
        AddSavedPlaceToDayDialog(
            place = place,
            availableDays = days.map { it.date },
            defaultDay = workspace.selectedDayDate ?: days.firstOrNull()?.date ?: DateTimeFormatting.defaultStopDayDate(snapshot, null),
            isOnline = isOnline,
            onSetDates = if (canEdit && isUndatedTrip) {
                {
                    sheets.addPlaceToDayTarget = null
                    viewModel.openEditTripEditor(snapshot.trip)
                }
            } else {
                null
            },
            onConfirm = { dayDate, category, copyNotes ->
                val target = place
                sheets.addPlaceToDayTarget = null
                scope.launch {
                    val res = viewModel.addMapPlace(
                        snapshot.trip.id,
                        target.id,
                        AddSavedPlace(
                            expectedRevision = snapshot.trip.revision,
                            dayDate = dayDate,
                            category = category.apiValue,
                            copyNotes = copyNotes,
                        ),
                    )
                    when (res) {
                        is ApiResult.Success -> viewModel.showNotice("Added \"${target.location.name}\" to ${DateTimeFormatting.formatMapDayPill(dayDate)}.")
                        is ApiResult.Failure -> viewModel.showNotice(res.error.userMessage)
                    }
                }
            },
            onDismiss = { sheets.addPlaceToDayTarget = null },
        )
    }

    sheets.manageCollectionsPlace?.let { place ->
        PlaceCollectionsSheet(
            place = place,
            collections = snapshot.collections,
            canEdit = canEdit,
            isOnline = isOnline,
            onSaveMemberships = { desiredIds -> viewModel.setPlaceCollections(place.id, desiredIds) },
            onCreateCollection = { viewModel.openCollectionEditor(initialPlaceIds = setOf(place.id)) },
            onDismiss = { sheets.manageCollectionsPlace = null },
        )
    }

    sheets.selectedBookingDetailId?.let { bookingId ->
        val booking = effectiveBookings.firstOrNull { it.id == bookingId }
        if (booking == null) {
            sheets.selectedBookingDetailId = null
        } else {
            BookingDetailSheet(
                booking = booking,
                snapshot = snapshot,
                tickets = ticketsByBookingId[booking.id].orEmpty(),
                members = uiState.tripMembersCache,
                currentUserId = session.userId,
                currentUserDisplayName = session.displayName.ifBlank { session.username },
                canEdit = canEdit,
                isOnline = isOnline,
                onJumpToStop = { stop ->
                    workspace.selectedDayDate = stop.dayDate
                    workspace.selectedStopId = stop.id
                    viewModel.selectWorkspaceTab(TripWorkspaceTab.PLAN)
                    viewModel.setMapModeActive(false)
                },
                onEditBooking = { viewModel.openBookingEditor(booking = booking) },
                onDeleteBooking = { viewModel.deleteBooking(booking) },
                onAddTicket = { viewModel.openTicketEditor(booking = booking) },
                onArchiveUnavailableTickets = { viewModel.archiveUnavailableTickets(booking.id) },
                onOpenTicket = { ticketState -> tickets.openTicket(booking, ticketState) },
                onDownloadTicket = { ticket ->
                    viewModel.downloadTicketFile(snapshot.trip.id, ticket.id, silent = false)
                },
                onRemoveLocalTicket = { ticket ->
                    viewModel.removeLocalTicketFile(snapshot.trip.id, ticket.id)
                },
                onEditTicket = { ticket -> viewModel.openTicketEditor(booking = booking, existingTicket = ticket) },
                onDeleteTicket = { ticket -> viewModel.deleteTicket(ticket) },
                onCopiedFeedback = viewModel::showNotice,
                onDismiss = { sheets.selectedBookingDetailId = null },
            )
        }
    }

    sheets.selectedWeatherDate?.let { weatherDate ->
        val tripWeather = uiState.tripWeather?.takeIf { it.tripId == snapshot.trip.id }
        val dayWeather = tripWeather?.days?.firstOrNull { it.date == weatherDate }
        if (tripWeather == null || dayWeather == null) {
            sheets.selectedWeatherDate = null
        } else {
            DayWeatherSheet(
                dayWeather = dayWeather,
                tripWeather = tripWeather,
                unitPreference = uiState.temperatureUnitPreference,
                onDismiss = { sheets.selectedWeatherDate = null },
            )
        }
    }

    sheets.shareItineraryDate?.let { targetDate ->
        ShareItinerarySheet(
            snapshot = snapshot,
            days = days,
            initialDayDate = targetDate.takeIf { it.isNotBlank() },
            allowDaySwitch = targetDate.isBlank(),
            onFeedback = viewModel::showNotice,
            onDismiss = { sheets.shareItineraryDate = null },
        )
    }
}
