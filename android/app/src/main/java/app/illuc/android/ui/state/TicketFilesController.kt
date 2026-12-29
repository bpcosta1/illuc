package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TicketFilesController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
    private val showNotice: (String) -> Unit,
) {
    // --- Private Tickets (Permission-aware downloads, CRUD, offline viewer) ---

    fun refreshSelectedTripTickets(autoDownloadPermitted: Boolean = true, retryFailed: Boolean = false) {
        val tripId = uiState.value.selectedTripId ?: return
        if (uiState.value.activeSession == null || !uiState.value.isOnline) return
        scope.launch {
            uiState.update { it.copy(isLoadingTickets = true, ticketsError = null) }
            when (val result = repository.refreshTripTickets(tripId)) {
                is ApiResult.Success -> {
                    uiState.update { it.copy(isLoadingTickets = false, ticketsError = null) }
                    if (autoDownloadPermitted) {
                        ensurePermittedTicketsDownloaded(tripId, includeFailed = retryFailed)
                    }
                }
                is ApiResult.Failure -> {
                    val revoked = result.error is ApiError.NotFound || result.error is ApiError.Forbidden
                    uiState.update {
                        it.copy(
                            isLoadingTickets = false,
                            ticketsError = if (revoked) null else result.error.userMessage,
                            ticketDownloadErrors = if (revoked) emptyMap() else it.ticketDownloadErrors,
                        )
                    }
                }
            }
        }
    }

    fun retryPendingAndFailedTickets(tripId: String? = uiState.value.selectedTripId) {
        val id = tripId ?: return
        if (!uiState.value.isOnline) {
            showNotice("Connect to the internet to retry pass downloads.")
            return
        }
        uiState.update { it.copy(ticketDownloadErrors = emptyMap(), ticketsError = null) }
        refreshSelectedTripTickets(autoDownloadPermitted = true, retryFailed = true)
    }

    fun ensurePermittedTicketsDownloaded(
        tripId: String? = uiState.value.selectedTripId,
        includeFailed: Boolean = false,
    ) {
        val id = tripId ?: return
        if (!uiState.value.isOnline) return
        scope.launch {
            val latestTickets = repository.observeTripTickets(id).first()
            val pending = latestTickets.filter { state ->
                state.ticket.hasFile &&
                    (state.offlineStatus == TicketOfflineStatus.NOT_DOWNLOADED ||
                        state.offlineStatus == TicketOfflineStatus.OUTDATED ||
                        (includeFailed && state.offlineStatus == TicketOfflineStatus.ERROR)) &&
                    state.ticket.id !in uiState.value.downloadingTicketIds
            }
            pending.forEach { item ->
                downloadTicketFile(id, item.ticket.id, silent = true)
            }
        }
    }

    fun downloadTicketFile(tripId: String, ticketId: String, silent: Boolean = false) {
        if (!uiState.value.isOnline) {
            if (!silent) showNotice("Connect to the internet to download this ticket.")
            return
        }
        if (ticketId in uiState.value.downloadingTicketIds) return
        scope.launch {
            uiState.update { state ->
                val nextDownloading = state.downloadingTicketIds + ticketId
                val nextErrors = state.ticketDownloadErrors - ticketId
                state.copy(
                    downloadingTicketIds = nextDownloading,
                    ticketDownloadErrors = nextErrors,
                    tripTickets = state.tripTickets.map {
                        if (it.ticket.id == ticketId) it.copy(offlineStatus = TicketOfflineStatus.DOWNLOADING, errorMessage = null) else it
                    },
                )
            }
            when (val res = repository.downloadTicketFile(tripId, ticketId)) {
                is ApiResult.Success -> {
                    uiState.update { state ->
                        state.copy(
                            downloadingTicketIds = state.downloadingTicketIds - ticketId,
                            ticketDownloadErrors = state.ticketDownloadErrors - ticketId,
                            tripTickets = state.tripTickets.map {
                                if (it.ticket.id == ticketId) it.copy(
                                    offlineStatus = TicketOfflineStatus.AVAILABLE_OFFLINE,
                                    localFilePath = res.data.absolutePath,
                                    errorMessage = null,
                                ) else it
                            },
                            toastMessage = if (silent) state.toastMessage else "Ticket saved for offline viewing.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val nextErrors = state.ticketDownloadErrors + (ticketId to res.error.userMessage)
                        state.copy(
                            downloadingTicketIds = state.downloadingTicketIds - ticketId,
                            ticketDownloadErrors = nextErrors,
                            tripTickets = state.tripTickets.map {
                                if (it.ticket.id == ticketId) {
                                    it.copy(offlineStatus = TicketOfflineStatus.ERROR, errorMessage = res.error.userMessage)
                                } else {
                                    it
                                }
                            },
                            toastMessage = if (silent) state.toastMessage else res.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    fun removeLocalTicketFile(tripId: String, ticketId: String) {
        scope.launch {
            repository.removeLocalTicketFile(tripId, ticketId)
            showNotice("Removed local offline copy.")
        }
    }

    fun removeAllLocalTicketFilesForTrip(tripId: String) {
        scope.launch {
            repository.removeAllLocalTicketFiles(tripId)
            showNotice("Removed downloaded pass files. Trip data was kept.")
        }
    }

    fun openTicketViewer(ticket: Ticket, booking: TripBooking) {
        val tripId = uiState.value.selectedTripId ?: return
        val membersById = uiState.value.tripMembersCache.associateBy { it.user.id }
        val currentUser = uiState.value.activeSession
        val holderNames = ticket.holderIds.map { id ->
            membersById[id]?.user?.displayName
                ?: if (currentUser != null && id == currentUser.userId) {
                    currentUser.displayName.ifBlank { currentUser.username }
                } else {
                    "Traveler"
                }
        }
        scope.launch {
            val verifiedFile = repository.verifyLocalTicketFile(tripId, ticket.id)
            if (verifiedFile != null) {
                uiState.update {
                    it.copy(
                        ticketViewer = TicketViewerState(
                            ticket = ticket,
                            bookingTitle = booking.title,
                            referenceCode = booking.referenceCode,
                            holderNames = holderNames,
                            localFilePath = verifiedFile.absolutePath,
                        ),
                    )
                }
            } else if (uiState.value.isOnline && ticket.hasFile) {
                // Download and verify on demand, then open.
                when (val downloaded = repository.downloadTicketFile(tripId, ticket.id)) {
                    is ApiResult.Success -> {
                        uiState.update {
                            it.copy(
                                ticketViewer = TicketViewerState(
                                    ticket = ticket,
                                    bookingTitle = booking.title,
                                    referenceCode = booking.referenceCode,
                                    holderNames = holderNames,
                                    localFilePath = downloaded.data.absolutePath,
                                ),
                            )
                        }
                    }
                    is ApiResult.Failure -> showNotice(downloaded.error.userMessage)
                }
            } else {
                showNotice("Ticket is not downloaded for offline viewing yet.")
            }
        }
    }

    fun closeTicketViewer() {
        uiState.update { it.copy(ticketViewer = null) }
    }
}
