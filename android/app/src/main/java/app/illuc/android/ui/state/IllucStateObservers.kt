package app.illuc.android.ui.state

import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.NetworkStatusMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
internal class IllucStateObservers(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
    private val selectedTripIdFlow: MutableStateFlow<String?>,
    private val networkMonitor: NetworkStatusMonitor,
    private val tripMaps: TripMapsController,
    private val dayRoutes: DayRoutesController,
) {
    fun start() {
        scope.launch {
            repository.activeSession.collect { session ->
                uiState.update { state ->
                    if (session?.namespaceKey != state.activeSession?.namespaceKey) {
                        tripMaps.cancelMapsConfigRefresh()
                        dayRoutes.clearRouteState()
                        selectedTripIdFlow.value = null
                        state.copy(
                            activeSession = session,
                            trips = emptyList(),
                            selectedTripId = null,
                            selectedTripSnapshot = null,
                            tripWeather = null,
                            tripExplore = TripExploreUiState(),
                            planner = null,
                            selectedDayFilter = null,
                            activeWorkspaceTab = TripWorkspaceTab.PLAN,
                            mapModeActive = false,
                            tripMapOpen = false,
                            mapSelectedStopId = null,
                            mapsConfig = null,
                            mapsConfigError = null,
                            tripTickets = emptyList(),
                            isLoadingTickets = false,
                            ticketsError = null,
                            downloadingTicketIds = emptySet(),
                            ticketDownloadErrors = emptyMap(),
                            tripMembersCache = emptyList(),
                            dayRouteStates = emptyMap(),
                            tripEditor = null,
                            stopEditor = null,
                            moveStopDialog = null,
                            dayEditor = null,
                            collectionEditor = null,
                            bookingEditor = null,
                            ticketEditor = null,
                            ticketViewer = null,
                            settings = SettingsUiState(),
                            tripMembersSheet = null,
                            tripsError = null,
                            tripDetailError = null,
                            signIn = state.signIn.copy(
                                serverUrl = state.signIn.serverUrl.ifBlank { repository.lastServerUrl.value },
                                password = "",
                                isSigningIn = false,
                            ),
                        )
                    } else {
                        state.copy(activeSession = session)
                    }
                }
            }
        }

        scope.launch {
            repository.observeMapsConfig().collect { config -> uiState.update { it.copy(mapsConfig = config) } }
        }

        scope.launch {
            repository.themePreference.collect { pref ->
                uiState.update { it.copy(themePreference = pref) }
            }
        }

        scope.launch {
            repository.temperatureUnitPreference.collect { pref ->
                uiState.update { it.copy(temperatureUnitPreference = pref) }
            }
        }

        scope.launch {
            repository.mapAppearance.collect { appearance ->
                uiState.update { it.copy(mapAppearance = appearance) }
            }
        }
        scope.launch {
            repository.reduceTransparency.collect { reduced ->
                uiState.update { it.copy(reduceTransparency = reduced) }
            }
        }

        scope.launch {
            repository.autoRoutingEnabled.collect { enabled ->
                uiState.update { it.copy(autoRoutingEnabled = enabled) }
            }
        }

        scope.launch {
            repository.sessionExpiredMessage.collect { msg ->
                uiState.update { it.copy(sessionExpiredNotice = msg) }
            }
        }

        scope.launch {
            networkMonitor.isOnline.collect { online ->
                uiState.update { it.copy(isOnline = online) }
            }
        }

        scope.launch {
            repository.observeTrips().collect { trips ->
                uiState.update { it.copy(trips = trips) }
            }
        }

        scope.launch {
            repository.observeSyncMetadata().collect { meta ->
                uiState.update { it.copy(lastAllTripsRefreshedAt = meta.lastRefreshedAt) }
            }
        }

        scope.launch {
            selectedTripIdFlow
                .flatMapLatest { tripId ->
                    if (tripId == null) flowOf(null) else repository.observeTripSnapshot(tripId)
                }
                .collect { snapshot ->
                    uiState.update { state ->
                        val days = snapshot?.let { DateTimeFormatting.buildDisplayDays(it) }.orEmpty()
                        val currentFilter = state.selectedDayFilter
                        val validFilter = if (currentFilter != null && days.any { it.date == currentFilter }) {
                            currentFilter
                        } else {
                            null
                        }
                        state.copy(
                            selectedTripSnapshot = snapshot,
                            dayRouteStates = state.dayRouteStates.takeIf {
                                state.selectedTripSnapshot?.trip == snapshot?.trip &&
                                    state.selectedTripSnapshot?.travelLegPreferences == snapshot?.travelLegPreferences
                            }.orEmpty(),
                            selectedDayFilter = validFilter,
                        )
                    }
                }
        }

        scope.launch {
            selectedTripIdFlow
                .flatMapLatest { tripId ->
                    if (tripId == null) flowOf(emptyList()) else repository.observeTripTickets(tripId)
                }
                .collect { tickets ->
                    uiState.update { state ->
                        val merged = tickets.map { item ->
                            val id = item.ticket.id
                            when {
                                id in state.downloadingTicketIds -> item.copy(offlineStatus = TicketOfflineStatus.DOWNLOADING)
                                state.ticketDownloadErrors[id] != null && item.offlineStatus != TicketOfflineStatus.AVAILABLE_OFFLINE ->
                                    item.copy(
                                        offlineStatus = TicketOfflineStatus.ERROR,
                                        errorMessage = state.ticketDownloadErrors[id],
                                    )
                                else -> item
                            }
                        }
                        state.copy(
                            tripTickets = merged,
                            ticketViewer = state.ticketViewer?.takeIf { viewer ->
                                merged.any { it.ticket.id == viewer.ticket.id }
                            },
                        )
                    }
                }
        }

        scope.launch {
            selectedTripIdFlow
                .flatMapLatest { tripId ->
                    val members = if (tripId == null) flowOf(emptyList()) else repository.observeTripMembersCache(tripId)
                    members.map { tripId to it }
                }
                .collect { (tripId, members) ->
                    uiState.update { state ->
                        if (state.selectedTripId == tripId) state.copy(tripMembersCache = members) else state
                    }
                }
        }

        scope.launch {
            selectedTripIdFlow
                .flatMapLatest { tripId ->
                    if (tripId == null) flowOf(null to null)
                    else repository.observeTripWeather(tripId).map { tripId to it }
                }
                .collect { (tripId, weather) ->
                    uiState.update { state ->
                        if (state.selectedTripId == tripId) state.copy(tripWeather = weather) else state
                    }
                }
        }
    }
}
