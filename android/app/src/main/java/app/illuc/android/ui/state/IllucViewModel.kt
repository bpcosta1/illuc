package app.illuc.android.ui.state

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.illuc.android.data.api.AddSavedPlace
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.api.ReorderDayStopsRequestDto
import app.illuc.android.data.api.SaveRoute
import app.illuc.android.data.api.WriteSavedPlace
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.ui.maps.DayConnectionKey
import app.illuc.android.util.NetworkStatusMonitor
import app.illuc.android.util.TimeZoneCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class IllucViewModel(
    repository: IllucRepository,
    networkMonitor: NetworkStatusMonitor,
    defaultDeviceName: String = defaultAndroidDeviceName(),
) : ViewModel() {

    private val selectedTripIdFlow = MutableStateFlow<String?>(null)

    private val _uiState = MutableStateFlow(
        IllucUiState(
            activeSession = repository.activeSession.value,
            themePreference = repository.themePreference.value,
            temperatureUnitPreference = repository.temperatureUnitPreference.value,
            mapAppearance = repository.mapAppearance.value,
            reduceTransparency = repository.reduceTransparency.value,
            autoRoutingEnabled = repository.autoRoutingEnabled.value,
            signIn = SignInUiState(
                serverUrl = repository.lastServerUrl.value,
                deviceName = defaultDeviceName,
            ),
        ),
    )
    val uiState: StateFlow<IllucUiState> = _uiState.asStateFlow()

    private val dayRoutes = DayRoutesController(repository, _uiState, viewModelScope)
    private val tripWorkspace = TripWorkspaceController(
        repository,
        _uiState,
        viewModelScope,
        selectedTripIdFlow,
        dayRoutes,
    )
    private val tripMaps = TripMapsController(repository, _uiState, viewModelScope)
    private val tripExplore = TripExploreController(repository, _uiState, viewModelScope)
    internal val planner = TripPlannerController(repository, _uiState, viewModelScope)
    private val account = AccountController(repository, _uiState, viewModelScope, tripMaps)
    private val tripEditor = TripEditorController(repository, _uiState, viewModelScope, selectedTripIdFlow)
    private val stops = StopEditorController(repository, _uiState, viewModelScope)
    private val stopOrder = StopOrderController(repository, _uiState, viewModelScope)
    private val days = DayEditorController(repository, _uiState, viewModelScope)
    private val collections = CollectionEditorController(repository, _uiState, viewModelScope)
    private val bookings = BookingEditorController(repository, _uiState, viewModelScope, stops)
    private val sharing = TripSharingController(repository, _uiState, viewModelScope, selectedTripIdFlow)
    private val ticketFiles = TicketFilesController(repository, _uiState, viewModelScope, ::showNotice)
    private val tickets = TicketEditorController(
        repository,
        _uiState,
        viewModelScope,
        sharing,
        ticketFiles,
        ::showNotice,
    )
    private val tripEvents = TripEventEditorController(repository, _uiState, viewModelScope, ticketFiles)

    init {
        IllucStateObservers(
            repository,
            _uiState,
            viewModelScope,
            selectedTripIdFlow,
            networkMonitor,
            tripMaps,
            dayRoutes,
        ).start()
    }

    fun showNotice(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun cancelDayRoutes() = dayRoutes.cancelDayRoutes()

    fun setAutoRoutingEnabled(enabled: Boolean) = dayRoutes.setAutoRoutingEnabled(enabled)

    fun ensureDayRoutes(dayDate: String) = dayRoutes.ensureDayRoutes(dayDate)

    fun ensureDayRoutes(dates: List<String>) = dayRoutes.ensureDayRoutes(dates)

    fun setTravelLegPreference(
        key: DayConnectionKey,
        mode: TravelLegMode,
        manualDurationMinutes: Int? = null,
    ) =
        dayRoutes.setTravelLegPreference(key, mode, manualDurationMinutes)

    internal suspend fun estimateScheduleLegs(
        plan: app.illuc.android.ui.maps.DayRoutePlan,
    ): Map<Pair<String, String>, app.illuc.android.util.TravelLegSummary> =
        dayRoutes.estimateScheduleLegs(plan)

    fun keepScheduleConflict(issueId: String) = dayRoutes.keepScheduleConflict(issueId)

    fun selectTrip(tripId: String?) = tripWorkspace.selectTrip(tripId)

    fun selectWorkspaceTab(tab: TripWorkspaceTab) = tripWorkspace.selectWorkspaceTab(tab)

    fun setMapModeActive(active: Boolean) = tripWorkspace.setMapModeActive(active)

    fun openTripMap(stopId: String? = null) = tripWorkspace.openTripMap(stopId)

    fun closeTripMap() = tripWorkspace.closeTripMap()

    fun selectDayFilter(dayDate: String?) = tripWorkspace.selectDayFilter(dayDate)

    fun refreshAllTrips() = tripWorkspace.refreshAllTrips()

    fun refreshSelectedTrip() = tripWorkspace.refreshSelectedTrip()

    fun refreshSelectedTripWeather(force: Boolean = false) = tripWorkspace.refreshSelectedTripWeather(force)

    fun refreshMapsConfig() = tripMaps.refreshMapsConfig()

    fun loadTripExplore(key: TripExploreRequestKey, force: Boolean = false) = tripExplore.load(key, force)

    fun refreshTripExplore() {
        val key = _uiState.value.tripExplore.requestKey ?: return
        tripExplore.load(key, force = true)
    }

    fun setTripExploreDismissed(key: String, dismissed: Boolean) = tripExplore.setDismissed(key, dismissed)

    suspend fun mapLookup(type: MapLookup, parameters: Map<String, String>) = tripMaps.mapLookup(type, parameters)

    suspend fun mapPlaceDetail(
        sourceId: String? = null,
        name: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
    ) =
        tripMaps.mapPlaceDetail(sourceId, name, latitude, longitude)

    suspend fun calculateMapRoute(request: RouteRequest) = tripMaps.calculateMapRoute(request)

    suspend fun writeMapPlace(tripId: String, placeId: String?, request: WriteSavedPlace) =
        tripMaps.writeMapPlace(tripId, placeId, request)

    suspend fun addMapPlace(tripId: String, placeId: String, request: AddSavedPlace) =
        tripMaps.addMapPlace(tripId, placeId, request)

    suspend fun saveMapRoute(tripId: String, request: SaveRoute) = tripMaps.saveMapRoute(tripId, request)

    suspend fun deleteMapItem(tripId: String, id: String, revision: Long, route: Boolean) =
        tripMaps.deleteMapItem(tripId, id, revision, route)

    suspend fun applyMapOrder(tripId: String, request: ReorderDayStopsRequestDto) =
        tripMaps.applyMapOrder(tripId, request)

    fun updateServerUrl(value: String) = account.updateServerUrl(value)

    fun updateUsername(value: String) = account.updateUsername(value)

    fun updatePassword(value: String) = account.updatePassword(value)

    fun updateDeviceName(value: String) = account.updateDeviceName(value)

    fun testServerConnection() = account.testServerConnection()

    fun signIn() = account.signIn()

    fun dismissSessionExpiredNotice() = account.dismissSessionExpiredNotice()

    fun openSettings() = account.openSettings()

    fun closeSettings() = account.closeSettings()

    fun refreshSessions() = account.refreshSessions()

    fun revokeSession(sessionId: String) = account.revokeSession(sessionId)

    fun setMapAppearance(appearance: MapAppearance) = account.setMapAppearance(appearance)

    fun setThemePreference(preference: ThemePreference) = account.setThemePreference(preference)

    fun setTemperatureUnitPreference(preference: TemperatureUnitPreference) =
        account.setTemperatureUnitPreference(preference)

    fun setReduceTransparency(enabled: Boolean) = account.setReduceTransparency(enabled)

    fun signOut() = account.signOut()

    fun openNewTripEditor(defaultTimeZone: String = TimeZoneCatalog.defaultDeviceTimeZoneId()) =
        tripEditor.openNewTripEditor(defaultTimeZone)

    fun openEditTripEditor(trip: Trip) = tripEditor.openEditTripEditor(trip)

    fun closeTripEditor() = tripEditor.closeTripEditor()

    fun updateTripDraft(transform: (TripDraft) -> TripDraft) = tripEditor.updateTripDraft(transform)

    fun saveTripDraft() = tripEditor.saveTripDraft()

    fun reloadTripConflict(keepUserDraft: Boolean) = tripEditor.reloadTripConflict(keepUserDraft)

    fun deleteTrip(trip: Trip) = tripEditor.deleteTrip(trip)

    fun openNewStopEditor(dayDate: String? = null, category: StopCategory? = null) =
        stops.openNewStopEditor(dayDate, category)

    fun openNewStopEditorFromPlace(
        dayDate: String,
        category: StopCategory,
        place: PlaceLocation,
        savedPlaceId: String? = null,
        positionHint: Int? = null,
    ) = stops.openNewStopEditorFromPlace(dayDate, category, place, savedPlaceId, positionHint)

    internal fun openGapStopEditor(
        anchors: app.illuc.android.ui.maps.ExploreGapAnchors,
        category: StopCategory,
        place: PlaceLocation,
        savedPlaceId: String?,
        durationMinutes: Int,
        start: app.illuc.android.data.model.LocalMoment?,
        previewRevision: Long,
    ) = stops.openGapStopEditor(anchors, category, place, savedPlaceId, durationMinutes, start, previewRevision)

    fun openEditStopEditor(stop: ItineraryStop) = stops.openEditStopEditor(stop)

    fun closeStopEditor() = stops.closeStopEditor()

    fun updateStopDraft(transform: (StopDraft) -> StopDraft) = stops.updateStopDraft(transform)

    fun saveStopDraft() = stops.saveStopDraft()

    fun reloadStopConflict(keepUserDraft: Boolean) = stops.reloadStopConflict(keepUserDraft)

    fun deleteStop(stop: ItineraryStop) = stops.deleteStop(stop)

    fun openStopFromMap(dayDate: String, location: PlaceLocation, savedPlaceId: String? = null) =
        stops.openStopFromMap(dayDate, location, savedPlaceId)

    fun linkStopToSavedPlace(stop: ItineraryStop, savedPlaceId: String) = stops.linkStopToSavedPlace(stop, savedPlaceId)

    fun reorderStopWithinDay(dayDate: String, stopId: String, moveUp: Boolean) =
        stopOrder.reorderStopWithinDay(dayDate, stopId, moveUp)

    fun openMoveStopDialog(stop: ItineraryStop) = stopOrder.openMoveStopDialog(stop)

    fun updateMoveStopTarget(
        dayDate: String,
        position: Int?,
        clearTimes: Boolean? = null,
        bookingReviewed: Boolean? = null,
    ) =
        stopOrder.updateMoveStopTarget(dayDate, position, clearTimes, bookingReviewed)

    fun closeMoveStopDialog() = stopOrder.closeMoveStopDialog()

    fun confirmMoveStop() = stopOrder.confirmMoveStop()

    fun openDayEditor(day: ItineraryDay) = days.openDayEditor(day)

    fun updateDayEditor(transform: (DayEditorUiState) -> DayEditorUiState) = days.updateDayEditor(transform)

    fun closeDayEditor() = days.closeDayEditor()

    fun saveDayDetails() = days.saveDayDetails()

    fun reloadDayConflict(keepDraft: Boolean) = days.reloadDayConflict(keepDraft)

    fun openCollectionEditor(collection: PlaceCollection? = null, initialPlaceIds: Set<String> = emptySet()) =
        collections.openCollectionEditor(collection, initialPlaceIds)

    fun updateCollectionEditor(transform: (CollectionEditorUiState) -> CollectionEditorUiState) =
        collections.updateCollectionEditor(transform)

    fun closeCollectionEditor() = collections.closeCollectionEditor()

    fun saveCollection() = collections.saveCollection()

    fun reloadCollectionConflict() = collections.reloadCollectionConflict()

    fun deleteCollection(collection: PlaceCollection) = collections.deleteCollection(collection)

    fun setPlaceCollections(placeId: String, desiredCollectionIds: Set<String>) =
        collections.setPlaceCollections(placeId, desiredCollectionIds)

    fun removePlaceFromCollection(collection: PlaceCollection, placeId: String) =
        collections.removePlaceFromCollection(collection, placeId)

    fun reloadBookingConflict() = bookings.reloadBookingConflict()

    fun openBookingEditor(
        booking: TripBooking? = null,
        prelinkedStopId: String? = null,
        defaultCategory: StopCategory = StopCategory.ACTIVITY,
    ) =
        bookings.openBookingEditor(booking, prelinkedStopId, defaultCategory)

    fun updateBookingEditor(transform: (BookingEditorUiState) -> BookingEditorUiState) =
        bookings.updateBookingEditor(transform)

    fun closeBookingEditor() = bookings.closeBookingEditor()

    fun saveBooking() = bookings.saveBooking()

    fun deleteBooking(booking: TripBooking) = bookings.deleteBooking(booking)

    fun refreshTripMembersCache() = sharing.refreshTripMembersCache()

    fun openTripMembersSheet() = sharing.openTripMembersSheet()

    fun closeTripMembersSheet() = sharing.closeTripMembersSheet()

    fun refreshTripMembers() = sharing.refreshTripMembers()

    fun updateTripInviteRole(role: TripCollaboratorRole) = sharing.updateTripInviteRole(role)

    fun createTripInvitation() = sharing.createTripInvitation()

    fun revokeTripInvitation(invitationId: String) = sharing.revokeTripInvitation(invitationId)

    fun updateTripMemberRole(userId: String, role: TripCollaboratorRole) = sharing.updateTripMemberRole(userId, role)

    fun removeTripMember(userId: String, revokeInvitations: Boolean) =
        sharing.removeTripMember(userId, revokeInvitations)

    fun transferTripOwnership(newOwnerUserId: String) = sharing.transferTripOwnership(newOwnerUserId)

    fun leaveCurrentTrip() = sharing.leaveCurrentTrip()

    fun refreshSelectedTripTickets(autoDownloadPermitted: Boolean = true, retryFailed: Boolean = false) =
        ticketFiles.refreshSelectedTripTickets(autoDownloadPermitted, retryFailed)

    fun retryPendingAndFailedTickets(tripId: String? = _uiState.value.selectedTripId) =
        ticketFiles.retryPendingAndFailedTickets(tripId)

    fun ensurePermittedTicketsDownloaded(
        tripId: String? = _uiState.value.selectedTripId,
        includeFailed: Boolean = false,
    ) =
        ticketFiles.ensurePermittedTicketsDownloaded(tripId, includeFailed)

    fun downloadTicketFile(tripId: String, ticketId: String, silent: Boolean = false) =
        ticketFiles.downloadTicketFile(tripId, ticketId, silent)

    fun removeLocalTicketFile(tripId: String, ticketId: String) = ticketFiles.removeLocalTicketFile(tripId, ticketId)

    fun removeAllLocalTicketFilesForTrip(tripId: String) = ticketFiles.removeAllLocalTicketFilesForTrip(tripId)

    fun openTicketViewer(ticket: Ticket, booking: TripBooking) = ticketFiles.openTicketViewer(ticket, booking)

    fun closeTicketViewer() = ticketFiles.closeTicketViewer()

    fun reloadTicketConflict() = tickets.reloadTicketConflict()

    fun openTicketEditor(
        booking: TripBooking? = null,
        existingTicket: Ticket? = null,
        prelinkedStopId: String? = null,
    ) =
        tickets.openTicketEditor(booking, existingTicket, prelinkedStopId)

    fun updateTicketEditor(transform: (TicketEditorUiState) -> TicketEditorUiState) =
        tickets.updateTicketEditor(transform)

    fun closeTicketEditor() = tickets.closeTicketEditor()

    fun saveTicket() = tickets.saveTicket()

    fun archiveUnavailableTickets(bookingId: String) = tickets.archiveUnavailableTickets(bookingId)

    fun deleteTicket(ticket: Ticket) = tickets.deleteTicket(ticket)

    fun openStayEditor(dayDate: String? = null, stay: TripStay? = null) = tripEvents.openStayEditor(dayDate, stay)

    fun openTransportEditor(dayDate: String? = null, transport: TripTransport? = null, fromBookings: Boolean = false) =
        tripEvents.openTransportEditor(dayDate, transport, fromBookings)

    fun openDayOriginEditor(date: String) = tripEvents.openDayOriginEditor(date)

    fun updateTripEventDraft(draft: TripEventDraft) = tripEvents.updateTripEventDraft(draft)

    fun closeTripEventEditor() = tripEvents.closeTripEventEditor()

    fun saveTripEvent(delete: Boolean = false) = tripEvents.saveTripEvent(delete)

    companion object {
        fun defaultAndroidDeviceName(): String {
            val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
            val model = Build.MODEL?.trim().orEmpty()
            val combined = when {
                model.isBlank() -> "Android"
                manufacturer.isBlank() || model.startsWith(manufacturer, ignoreCase = true) -> model
                else -> "$manufacturer $model"
            }
            return combined.take(120)
        }

        fun factory(
            repository: IllucRepository,
            networkMonitor: NetworkStatusMonitor,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                IllucViewModel(repository = repository, networkMonitor = networkMonitor) as T
        }
    }
}
