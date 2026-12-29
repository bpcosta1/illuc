package app.illuc.android.ui.maps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.ui.state.IllucUiState

internal class TripMapOfflineState(
    regions: MutableState<List<OfflineRegionRecord>>,
    val readiness: TripOfflineReadiness,
) {
    var regions by regions
}

@Composable
internal fun rememberTripMapOfflineState(
    snapshot: TripSnapshot,
    session: ActiveSession,
    config: MapsConfig?,
    styleUrl: String?,
    isOnline: Boolean,
    uiState: IllucUiState,
): TripMapOfflineState {
    val context = LocalContext.current
    val regions = remember(session.namespaceKey) { mutableStateOf<List<OfflineRegionRecord>>(emptyList()) }
    LaunchedEffect(session.namespaceKey, snapshot.trip.id, styleUrl) {
        try {
            regions.value = OfflineTripStore(context.applicationContext).list(session.namespaceKey).map { it.record }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep existing offline readiness state if native offline storage is unavailable.
        } catch (_: LinkageError) {
            // Native MapLibre is unavailable on this device.
        }
    }
    val offlineReadiness = remember(
        snapshot,
        uiState.tripTickets,
        regions.value,
        config,
        styleUrl,
        isOnline,
        uiState.isRefreshingSelectedTrip,
        uiState.tripDetailError,
        uiState.isLoadingTickets,
        uiState.ticketsError,
        session.userId,
    ) {
        computeTripOfflineReadiness(
            snapshot = snapshot,
            tickets = uiState.tripTickets,
            storedRegions = regions.value,
            config = config,
            styleUrl = styleUrl,
            isOnline = isOnline,
            isRefreshingTrip = uiState.isRefreshingSelectedTrip,
            tripRefreshError = uiState.tripDetailError,
            isLoadingTickets = uiState.isLoadingTickets,
            ticketsError = uiState.ticketsError,
            currentUserId = session.userId,
        )
    }

    return TripMapOfflineState(regions, offlineReadiness)
}
