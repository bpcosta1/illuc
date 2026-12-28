package app.illuc.android.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.ui.components.IllucMotion
import app.illuc.android.ui.maps.OfflineTripStore
import app.illuc.android.ui.maps.TripMapScreen
import app.illuc.android.ui.maps.TripPlanLoadingScreen
import app.illuc.android.ui.screens.SettingsScreen
import app.illuc.android.ui.screens.BookingEditorSheet
import app.illuc.android.ui.screens.CollectionEditorSheet
import app.illuc.android.ui.screens.DayEditorSheet
import app.illuc.android.ui.screens.CandidateSchedulePreview
import app.illuc.android.ui.screens.scheduleCandidate
import app.illuc.android.ui.screens.PlanningMoveStopDialog
import app.illuc.android.ui.screens.SignInScreen
import app.illuc.android.ui.screens.StopEditorScreen
import app.illuc.android.ui.screens.TicketEditorSheet
import app.illuc.android.ui.screens.TicketViewerScreen
import app.illuc.android.ui.screens.TripEditorScreen
import app.illuc.android.ui.screens.TripMembersSheet
import app.illuc.android.ui.screens.TripsScreen
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.state.TicketViewerState
import app.illuc.android.ui.theme.IllucTheme
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.ui.theme.LocalReducedMotion
import app.illuc.android.util.DateTimeFormatting

private enum class AppRootRoute { SIGN_IN, MAIN, SETTINGS }
private data class NarrowWorkspaceTarget(val key: String, val snapshot: TripSnapshot?, val summary: TripSummary?)

@Composable
fun IllucApp(
    viewModel: IllucViewModel,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current.applicationContext
    val workspaceStateHolder = rememberSaveableStateHolder()
    val workspaceKey = if (state.activeSession != null && state.selectedTripId != null) {
        "${state.activeSession?.namespaceKey}/${state.selectedTripId}"
    } else {
        null
    }
    var lastWorkspaceKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(workspaceKey) {
        lastWorkspaceKey?.takeIf { it != workspaceKey }?.let(workspaceStateHolder::removeState)
        lastWorkspaceKey = workspaceKey
    }

    LaunchedEffect(state.activeSession?.namespaceKey) {
        try {
            OfflineTripStore(context).clearOtherSessions(state.activeSession?.namespaceKey)
        } catch (_: java.io.IOException) {
            viewModel.showNotice("Old offline map downloads could not be removed.")
        } catch (_: LinkageError) {
            // The accessible itinerary remains available if MapLibre cannot initialize.
        } catch (e: RuntimeException) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            viewModel.showNotice("Offline map storage is unavailable.")
        }
    }

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    IllucTheme(
        themePreference = state.themePreference,
        reduceTransparency = state.reduceTransparency,
    ) {
        val colors = LocalIllucColors.current
        val reducedMotion = LocalReducedMotion.current
        val session = state.activeSession
        val rootRoute = when {
            session == null -> AppRootRoute.SIGN_IN
            state.settings.isOpen -> AppRootRoute.SETTINGS
            else -> AppRootRoute.MAIN
        }
        var lastTicketViewer by remember { mutableStateOf<TicketViewerState?>(null) }
        if (state.ticketViewer != null) {
            lastTicketViewer = state.ticketViewer
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvas),
        ) {
            AnimatedContent(
                targetState = rootRoute,
                transitionSpec = {
                    when {
                        initialState == AppRootRoute.SIGN_IN || targetState == AppRootRoute.SIGN_IN ->
                            IllucMotion.fadeScaleTransition(reducedMotion)
                        targetState == AppRootRoute.SETTINGS ->
                            IllucMotion.pushTransition(forward = true, reducedMotion = reducedMotion)
                        else ->
                            IllucMotion.pushTransition(forward = false, reducedMotion = reducedMotion)
                    }
                },
                label = "App root route",
            ) { route ->
                when (route) {
                    AppRootRoute.SIGN_IN -> SignInScreen(
                        state = state.signIn,
                        sessionExpiredNotice = state.sessionExpiredNotice,
                        onServerUrlChange = viewModel::updateServerUrl,
                        onUsernameChange = viewModel::updateUsername,
                        onPasswordChange = viewModel::updatePassword,
                        onDeviceNameChange = viewModel::updateDeviceName,
                        onTestConnection = viewModel::testServerConnection,
                        onSignIn = viewModel::signIn,
                        onDismissSessionNotice = viewModel::dismissSessionExpiredNotice,
                    )
                    AppRootRoute.SETTINGS -> {
                        if (session != null) {
                            SettingsScreen(session, state, viewModel)
                        }
                    }
                    AppRootRoute.MAIN -> {
                        if (session != null) {
                            val selectedSnapshot = state.selectedTripSnapshot
                            val selectedTrip = state.trips.firstOrNull { it.id == state.selectedTripId }
                            val tripTitles = remember(state.trips) { state.trips.associate { it.id to it.title } }

                            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                val isMasterDetailWide = maxWidth >= 1120.dp
                                val showTripListBesideWorkspace = isMasterDetailWide || (maxWidth >= 720.dp && workspaceKey == null)

                                if (showTripListBesideWorkspace) {
                                    Row(modifier = Modifier.fillMaxSize()) {
                                        TripsScreen(
                                            trips = state.trips,
                                            selectedTripId = state.selectedTripId,
                                            isOnline = state.isOnline,
                                            lastRefreshedAt = state.lastAllTripsRefreshedAt,
                                            isRefreshing = state.isRefreshingTrips,
                                            errorText = state.tripsError,
                                            onSelectTrip = viewModel::selectTrip,
                                            onNewTrip = { viewModel.openNewTripEditor() },
                                            onRefresh = viewModel::refreshAllTrips,
                                            onOpenSettings = viewModel::openSettings,
                                            modifier = Modifier
                                                .width(340.dp)
                                                .fillMaxHeight(),
                                        )
                                        VerticalDivider(color = colors.divider)
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight(),
                                        ) {
                                            if (workspaceKey != null && selectedSnapshot != null) {
                                                workspaceStateHolder.SaveableStateProvider(workspaceKey) {
                                                    TripMapScreen(
                                                        snapshot = selectedSnapshot,
                                                        session = session,
                                                        config = state.mapsConfig,
                                                        configError = state.mapsConfigError,
                                                        initialDay = state.selectedDayFilter,
                                                        initialStopId = state.mapSelectedStopId,
                                                        tripTitles = tripTitles,
                                                        isOnline = state.isOnline,
                                                        viewModel = viewModel,
                                                        showBackButton = false,
                                                    )
                                                }
                                            } else if (workspaceKey != null) {
                                                TripPlanLoadingScreen(
                                                    selectedTrip, state.isOnline, state.tripDetailError,
                                                    onBack = viewModel::closeTripMap,
                                                    onRetry = viewModel::refreshSelectedTrip,
                                                    showBackButton = false,
                                                )
                                            } else {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .padding(32.dp),
                                                    verticalArrangement = Arrangement.Center,
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                ) {
                                                    Surface(
                                                        shape = RoundedCornerShape(24.dp),
                                                        color = colors.surface,
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(24.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                                        ) {
                                                            Text(
                                                                text = "Select a trip",
                                                                style = MaterialTheme.typography.titleLarge,
                                                                color = colors.primaryText,
                                                            )
                                                            Text(
                                                                text = "Pick a trip on the left to inspect its offline itinerary, saved places, and bookings.",
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                color = colors.secondaryText,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    val narrowTarget = if (workspaceKey != null) {
                                        NarrowWorkspaceTarget(workspaceKey, selectedSnapshot, selectedTrip)
                                    } else {
                                        null
                                    }
                                    AnimatedContent(
                                        targetState = narrowTarget,
                                        contentKey = { it?.key },
                                        transitionSpec = {
                                            when {
                                                initialState == null && targetState != null ->
                                                    IllucMotion.pushTransition(forward = true, reducedMotion = reducedMotion)
                                                initialState != null && targetState == null ->
                                                    IllucMotion.pushTransition(forward = false, reducedMotion = reducedMotion)
                                                else ->
                                                    IllucMotion.crossfadeTransition(reducedMotion)
                                            }
                                        },
                                        label = "Trips and workspace",
                                    ) { target ->
                                        if (target?.snapshot != null) {
                                            workspaceStateHolder.SaveableStateProvider(target.key) {
                                                TripMapScreen(
                                                    snapshot = target.snapshot,
                                                    session = session,
                                                    config = state.mapsConfig,
                                                    configError = state.mapsConfigError,
                                                    initialDay = state.selectedDayFilter,
                                                    initialStopId = state.mapSelectedStopId,
                                                    tripTitles = tripTitles,
                                                    isOnline = state.isOnline,
                                                    viewModel = viewModel,
                                                    showBackButton = true,
                                                )
                                            }
                                        } else if (target != null) {
                                            TripPlanLoadingScreen(
                                                target.summary, state.isOnline, state.tripDetailError,
                                                onBack = viewModel::closeTripMap,
                                                onRetry = viewModel::refreshSelectedTrip,
                                            )
                                        } else {
                                            TripsScreen(
                                                trips = state.trips,
                                                selectedTripId = state.selectedTripId,
                                                isOnline = state.isOnline,
                                                lastRefreshedAt = state.lastAllTripsRefreshedAt,
                                                isRefreshing = state.isRefreshingTrips,
                                                errorText = state.tripsError,
                                                onSelectTrip = viewModel::selectTrip,
                                                onNewTrip = { viewModel.openNewTripEditor() },
                                                onRefresh = viewModel::refreshAllTrips,
                                                onOpenSettings = viewModel::openSettings,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (session != null && !state.settings.isOpen) {
                val selectedSnapshot = state.selectedTripSnapshot

                state.tripEditor?.let { tripEditor ->
                    LaunchedEffect(state.isOnline) {
                        if (state.isOnline) viewModel.refreshMapsConfig()
                    }
                    TripEditorScreen(
                        state = tripEditor,
                        snapshot = selectedSnapshot,
                        isOnline = state.isOnline,
                        mapsCapabilities = state.mapsConfig?.capabilities,
                        onLocationLookup = viewModel::mapLookup,
                        onUpdateDraft = viewModel::updateTripDraft,
                        onSave = viewModel::saveTripDraft,
                        onReloadConflict = viewModel::reloadTripConflict,
                        onClose = viewModel::closeTripEditor,
                    )
                }

                state.stopEditor?.let { stopEditor ->
                    LaunchedEffect(state.isOnline) {
                        if (state.isOnline) viewModel.refreshMapsConfig()
                    }
                    val stopSearchScope = remember(selectedSnapshot, stopEditor.draft.dayDate) {
                        selectedSnapshot?.let { snap ->
                            val displayDays = app.illuc.android.util.DateTimeFormatting.buildDisplayDays(snap)
                            app.illuc.android.ui.maps.SearchScopeResolver.resolve(
                                snapshot = snap,
                                days = displayDays,
                                selectedDayDate = stopEditor.draft.dayDate.takeIf { it.isNotBlank() },
                            )
                        }
                    }
                    StopEditorScreen(
                        state = stopEditor,
                        savedPlaces = selectedSnapshot?.savedPlaces.orEmpty(),
                        tripBookings = selectedSnapshot?.bookings.orEmpty(),
                        tripTickets = state.tripTickets,
                        tripHomeTimeZone = selectedSnapshot?.trip?.homeTimeZone,
                        tripDestination = selectedSnapshot?.trip?.destination,
                        searchScope = stopSearchScope,
                        isOnline = state.isOnline,
                        onUpdateDraft = viewModel::updateStopDraft,
                        onSave = viewModel::saveStopDraft,
                        onCreateNewTicket = {
                            viewModel.openTicketEditor(
                                prelinkedStopId = stopEditor.draft.stopId,
                            )
                        },
                        mapsCapabilities = state.mapsConfig?.capabilities,
                        onLocationLookup = viewModel::mapLookup,
                        onReloadConflict = viewModel::reloadStopConflict,
                        onClose = viewModel::closeStopEditor,
                        schedulePreviewContent = selectedSnapshot?.let { snapshot ->
                            { adjustTime, moveDay ->
                                val draft = stopEditor.draft
                                val candidate = draft.scheduleCandidate()
                                val original = draft.original
                                val position = original?.position?.takeIf {
                                    original.dayDate == candidate.dayDate &&
                                        (candidate.start == null || original.start == candidate.start)
                                }
                                CandidateSchedulePreview(
                                    candidate = candidate,
                                    snapshot = snapshot,
                                    explicitPosition = position,
                                    estimateKey = state.isOnline && state.autoRoutingEnabled &&
                                        state.mapsConfig?.capabilities?.routing == true,
                                    estimate = viewModel::estimateScheduleLegs,
                                    isBooked = draft.linkedBookingIds.isNotEmpty(),
                                    onAdjustTime = adjustTime,
                                    onMove = moveDay,
                                    onSetTravelMode = if (original != null && state.isOnline &&
                                        snapshot.trip.role.canEdit && !state.isMutatingTrip && !stopEditor.isSaving
                                    ) viewModel::setTravelLegPreference else null,
                                )
                            }
                        },
                    )
                }

                state.dayEditor?.let { dayEditor ->
                    DayEditorSheet(
                        state = dayEditor,
                        isOnline = state.isOnline,
                        onUpdate = viewModel::updateDayEditor,
                        onSave = viewModel::saveDayDetails,
                        onReloadConflict = viewModel::reloadDayConflict,
                        onClose = viewModel::closeDayEditor,
                    )
                }

                state.collectionEditor?.let { collectionEditor ->
                    CollectionEditorSheet(
                        state = collectionEditor,
                        savedPlaces = selectedSnapshot?.savedPlaces.orEmpty(),
                        isOnline = state.isOnline,
                        onUpdate = viewModel::updateCollectionEditor,
                        onSave = viewModel::saveCollection,
                        onReloadConflict = viewModel::reloadCollectionConflict,
                        onClose = viewModel::closeCollectionEditor,
                    )
                }

                state.bookingEditor?.let { bookingEditor ->
                    BookingEditorSheet(
                        state = bookingEditor,
                        allStops = selectedSnapshot?.allStops.orEmpty(),
                        stays = selectedSnapshot?.stays.orEmpty(),
                        transports = selectedSnapshot?.transports.orEmpty(),
                        isOnline = state.isOnline,
                        onUpdate = viewModel::updateBookingEditor,
                        onSave = viewModel::saveBooking,
                        onReloadConflict = viewModel::reloadBookingConflict,
                        onClose = viewModel::closeBookingEditor,
                    )
                }

                state.ticketEditor?.let { ticketEditor ->
                    TicketEditorSheet(
                        state = ticketEditor,
                        allStops = selectedSnapshot?.allStops.orEmpty(),
                        stays = selectedSnapshot?.stays.orEmpty(),
                        transports = selectedSnapshot?.transports.orEmpty(),
                        members = state.tripMembersCache,
                        currentUserId = session.userId,
                        currentUserDisplayName = session.displayName.ifBlank { session.username },
                        isOnline = state.isOnline,
                        onUpdate = viewModel::updateTicketEditor,
                        onSave = viewModel::saveTicket,
                        onReloadConflict = viewModel::reloadTicketConflict,
                        onClose = viewModel::closeTicketEditor,
                    )
                }

                state.moveStopDialog?.let { moveDialog ->
                    if (selectedSnapshot != null) {
                        val availableDays = remember(selectedSnapshot) {
                            DateTimeFormatting.buildDisplayDays(selectedSnapshot).map { d -> d.date }
                        }
                        PlanningMoveStopDialog(
                            state = moveDialog,
                            snapshot = selectedSnapshot,
                            availableDays = availableDays,
                            onUpdateTarget = viewModel::updateMoveStopTarget,
                            onConfirm = viewModel::confirmMoveStop,
                            onReloadTrip = {
                                viewModel.refreshSelectedTrip()
                                viewModel.closeMoveStopDialog()
                            },
                            onDismiss = viewModel::closeMoveStopDialog,
                            schedulePreviewContent = { candidate, position ->
                                CandidateSchedulePreview(
                                    candidate = candidate,
                                    snapshot = selectedSnapshot,
                                    explicitPosition = position,
                                    estimateKey = state.isOnline && state.autoRoutingEnabled &&
                                        state.mapsConfig?.capabilities?.routing == true,
                                    estimate = viewModel::estimateScheduleLegs,
                                    onSetTravelMode = if (state.isOnline && selectedSnapshot.trip.role.canEdit &&
                                        !state.isMutatingTrip && !moveDialog.isMoving
                                    ) viewModel::setTravelLegPreference else null,
                                )
                            },
                        )
                    }
                }

                state.tripMembersSheet?.let { membersSheet ->
                    TripMembersSheet(
                        state = membersSheet,
                        currentUserId = session.userId,
                        serverUrl = session.serverUrl,
                        isOnline = state.isOnline,
                        onRefresh = viewModel::refreshTripMembers,
                        onSelectInviteRole = viewModel::updateTripInviteRole,
                        onCreateInviteLink = viewModel::createTripInvitation,
                        onRevokeInviteLink = viewModel::revokeTripInvitation,
                        onCopiedFeedback = viewModel::showNotice,
                        onChangeRole = viewModel::updateTripMemberRole,
                        onRemoveMember = viewModel::removeTripMember,
                        onTransferOwnership = viewModel::transferTripOwnership,
                        onLeaveTrip = viewModel::leaveCurrentTrip,
                        onDismiss = viewModel::closeTripMembersSheet,
                    )
                }

                AnimatedVisibility(
                    visible = state.ticketViewer != null,
                    enter = IllucMotion.modalEnter(reducedMotion),
                    exit = IllucMotion.modalExit(reducedMotion),
                ) {
                    lastTicketViewer?.let { viewer ->
                        TicketViewerScreen(
                            state = viewer,
                            onCopiedFeedback = viewModel::showNotice,
                            onClose = viewModel::closeTicketViewer,
                        )
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
            )
        }
    }
}
