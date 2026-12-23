package app.illuc.android.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.illuc.android.ui.screens.AccountSheet
import app.illuc.android.ui.screens.MoveStopDialog
import app.illuc.android.ui.screens.SignInScreen
import app.illuc.android.ui.screens.StopEditorScreen
import app.illuc.android.ui.screens.TripDetailScreen
import app.illuc.android.ui.screens.TripEditorScreen
import app.illuc.android.ui.screens.TripsScreen
import app.illuc.android.ui.state.IllucViewModel
import app.illuc.android.ui.theme.IllucTheme
import app.illuc.android.ui.theme.LocalIllucColors
import app.illuc.android.util.DateTimeFormatting

@Composable
fun IllucApp(
    viewModel: IllucViewModel,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvas),
        ) {
            val session = state.activeSession
            if (session == null) {
                SignInScreen(
                    state = state.signIn,
                    sessionExpiredNotice = state.sessionExpiredNotice,
                    onServerUrlChange = viewModel::updateServerUrl,
                    onPasswordChange = viewModel::updatePassword,
                    onDeviceNameChange = viewModel::updateDeviceName,
                    onTestConnection = viewModel::testServerConnection,
                    onSignIn = viewModel::signIn,
                    onDismissSessionNotice = viewModel::dismissSessionExpiredNotice,
                )
            } else {
                val tripEditor = state.tripEditor
                val stopEditor = state.stopEditor

                when {
                    tripEditor != null -> {
                        BackHandler(onBack = viewModel::closeTripEditor)
                        TripEditorScreen(
                            state = tripEditor,
                            isOnline = state.isOnline,
                            onUpdateDraft = viewModel::updateTripDraft,
                            onSave = viewModel::saveTripDraft,
                            onReloadConflict = viewModel::reloadTripConflict,
                            onClose = viewModel::closeTripEditor,
                        )
                    }
                    stopEditor != null -> {
                        BackHandler(onBack = viewModel::closeStopEditor)
                        val availableDays = remember(state.selectedTripSnapshot) {
                            state.selectedTripSnapshot?.let {
                                DateTimeFormatting.buildDisplayDays(it).map { d -> d.date }
                            }.orEmpty()
                        }
                        StopEditorScreen(
                            state = stopEditor,
                            availableDays = availableDays,
                            tripHomeTimeZone = state.selectedTripSnapshot?.trip?.homeTimeZone,
                            isOnline = state.isOnline,
                            onUpdateDraft = viewModel::updateStopDraft,
                            onSave = viewModel::saveStopDraft,
                            onReloadConflict = viewModel::reloadStopConflict,
                            onClose = viewModel::closeStopEditor,
                        )
                    }
                    else -> {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val isWide = maxWidth >= 720.dp
                            val selectedSnapshot = state.selectedTripSnapshot

                            if (isWide) {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    TripsScreen(
                                        trips = state.trips,
                                        selectedTripId = state.selectedTripId,
                                        isOnline = state.isOnline,
                                        lastRefreshedAt = state.lastAllTripsRefreshedAt,
                                        isRefreshing = state.isRefreshingTrips,
                                        errorText = state.tripsError,
                                        showHeaderIllustration = false,
                                        onSelectTrip = viewModel::selectTrip,
                                        onNewTrip = { viewModel.openNewTripEditor() },
                                        onRefresh = viewModel::refreshAllTrips,
                                        onOpenAccount = viewModel::openAccountSheet,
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
                                        if (selectedSnapshot != null) {
                                            TripDetailScreen(
                                                snapshot = selectedSnapshot,
                                                selectedDayFilter = state.selectedDayFilter,
                                                isOnline = state.isOnline,
                                                isRefreshing = state.isRefreshingSelectedTrip,
                                                isMutating = state.isMutatingTrip,
                                                errorText = state.tripDetailError,
                                                showBackButton = false,
                                                onBack = { viewModel.selectTrip(null) },
                                                onRefresh = viewModel::refreshSelectedTrip,
                                                onEditTrip = viewModel::openEditTripEditor,
                                                onDeleteTrip = viewModel::deleteTrip,
                                                onSelectDayFilter = viewModel::selectDayFilter,
                                                onAddStop = viewModel::openNewStopEditor,
                                                onEditStop = viewModel::openEditStopEditor,
                                                onDeleteStop = viewModel::deleteStop,
                                                onMoveStopUp = { day, stopId ->
                                                    viewModel.reorderStopWithinDay(day, stopId, moveUp = true)
                                                },
                                                onMoveStopDown = { day, stopId ->
                                                    viewModel.reorderStopWithinDay(day, stopId, moveUp = false)
                                                },
                                                onOpenMoveStopDialog = viewModel::openMoveStopDialog,
                                                onCopiedFeedback = viewModel::showNotice,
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
                                                            text = "Pick a trip on the left to inspect its offline itinerary, local times, and bookings.",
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
                                if (state.selectedTripId != null && selectedSnapshot != null) {
                                    BackHandler { viewModel.selectTrip(null) }
                                    TripDetailScreen(
                                        snapshot = selectedSnapshot,
                                        selectedDayFilter = state.selectedDayFilter,
                                        isOnline = state.isOnline,
                                        isRefreshing = state.isRefreshingSelectedTrip,
                                        isMutating = state.isMutatingTrip,
                                        errorText = state.tripDetailError,
                                        showBackButton = true,
                                        onBack = { viewModel.selectTrip(null) },
                                        onRefresh = viewModel::refreshSelectedTrip,
                                        onEditTrip = viewModel::openEditTripEditor,
                                        onDeleteTrip = viewModel::deleteTrip,
                                        onSelectDayFilter = viewModel::selectDayFilter,
                                        onAddStop = viewModel::openNewStopEditor,
                                        onEditStop = viewModel::openEditStopEditor,
                                        onDeleteStop = viewModel::deleteStop,
                                        onMoveStopUp = { day, stopId ->
                                            viewModel.reorderStopWithinDay(day, stopId, moveUp = true)
                                        },
                                        onMoveStopDown = { day, stopId ->
                                            viewModel.reorderStopWithinDay(day, stopId, moveUp = false)
                                        },
                                        onOpenMoveStopDialog = viewModel::openMoveStopDialog,
                                        onCopiedFeedback = viewModel::showNotice,
                                    )
                                } else {
                                    TripsScreen(
                                        trips = state.trips,
                                        selectedTripId = state.selectedTripId,
                                        isOnline = state.isOnline,
                                        lastRefreshedAt = state.lastAllTripsRefreshedAt,
                                        isRefreshing = state.isRefreshingTrips,
                                        errorText = state.tripsError,
                                        showHeaderIllustration = true,
                                        onSelectTrip = viewModel::selectTrip,
                                        onNewTrip = { viewModel.openNewTripEditor() },
                                        onRefresh = viewModel::refreshAllTrips,
                                        onOpenAccount = viewModel::openAccountSheet,
                                    )
                                }
                            }
                        }
                    }
                }

                state.moveStopDialog?.let { moveDialog ->
                    val availableDays = remember(state.selectedTripSnapshot) {
                        state.selectedTripSnapshot?.let {
                            DateTimeFormatting.buildDisplayDays(it).map { d -> d.date }
                        }.orEmpty()
                    }
                    MoveStopDialog(
                        state = moveDialog,
                        availableDays = availableDays,
                        onUpdateTarget = viewModel::updateMoveStopTarget,
                        onConfirm = viewModel::confirmMoveStop,
                        onReloadTrip = {
                            viewModel.refreshSelectedTrip()
                            viewModel.closeMoveStopDialog()
                        },
                        onDismiss = viewModel::closeMoveStopDialog,
                    )
                }

                if (state.accountSheet.isOpen) {
                    AccountSheet(
                        session = session,
                        sheetState = state.accountSheet,
                        themePreference = state.themePreference,
                        reduceTransparency = state.reduceTransparency,
                        onSelectTheme = viewModel::setThemePreference,
                        onToggleReduceTransparency = viewModel::setReduceTransparency,
                        onRefreshSessions = viewModel::refreshSessions,
                        onRevokeSession = viewModel::revokeSession,
                        onSignOut = viewModel::signOut,
                        onDismiss = viewModel::closeAccountSheet,
                    )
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
