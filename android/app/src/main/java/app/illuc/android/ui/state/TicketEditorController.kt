package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.repository.IllucRepository
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TicketEditorController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
    private val sharing: TripSharingController,
    private val ticketFiles: TicketFilesController,
    private val showNotice: (String) -> Unit,
) {
    fun reloadTicketConflict() {
        val editor = uiState.value.ticketEditor ?: return
        scope.launch {
            when (val refreshed = repository.refreshTrip(editor.tripId)) {
                is ApiResult.Success -> {
                    val snap = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> uiState.value.selectedTripSnapshot
                    } ?: return@launch
                    uiState.update { state ->
                        val cur = state.ticketEditor ?: return@update state
                        state.copy(
                            ticketEditor = cur.copy(
                                baseRevision = snap.trip.revision,
                                conflict = null,
                                errorMessage = null,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> uiState.update { state ->
                    state.copy(ticketEditor = state.ticketEditor?.copy(errorMessage = refreshed.error.userMessage))
                }
            }
        }
    }

    fun openTicketEditor(
        booking: TripBooking? = null,
        existingTicket: Ticket? = null,
        prelinkedStopId: String? = null,
    ) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val currentUserId = uiState.value.activeSession?.userId.orEmpty()
        val parentBooking = booking
            ?: existingTicket?.let { ticket -> snapshot.bookings.firstOrNull { it.id == ticket.bookingId } }
        val existingStops = parentBooking?.stopIds?.toSet().orEmpty()
        val editor = if (existingTicket != null) {
            TicketEditorUiState.fromTicket(
                tripId = snapshot.trip.id,
                ticket = existingTicket,
                revision = snapshot.trip.revision,
                bookingStopIds = existingStops,
            )
        } else {
            val defaultUsers = if (currentUserId.isNotBlank()) setOf(currentUserId) else emptySet()
            TicketEditorUiState(
                tripId = snapshot.trip.id,
                bookingId = booking?.id,
                baseRevision = snapshot.trip.revision,
                bookingTitle = booking?.title.orEmpty(),
                bookingCategory = booking?.category ?: BookingCategory.ACTIVITY,
                bookingStopIds = existingStops + setOfNotNull(prelinkedStopId),
                stopId = prelinkedStopId,
                holderIds = defaultUsers,
                recipientIds = defaultUsers,
            )
        }
        uiState.update { it.copy(ticketEditor = editor) }
        if (uiState.value.tripMembersCache.isEmpty() && uiState.value.isOnline) {
            sharing.refreshTripMembersCache()
        }
    }

    fun updateTicketEditor(transform: (TicketEditorUiState) -> TicketEditorUiState) {
        uiState.update { state ->
            val cur = state.ticketEditor ?: return@update state
            state.copy(ticketEditor = transform(cur.copy(errorMessage = null)))
        }
    }

    fun closeTicketEditor() {
        uiState.update { it.copy(ticketEditor = null) }
    }

    fun saveTicket() {
        val editor = uiState.value.ticketEditor ?: return
        if (editor.createsBooking && editor.bookingTitle.trim().isEmpty()) {
            uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Enter a title for this booking and ticket.")) }
            return
        }
        val effectiveLabel = editor.label.trim().ifEmpty { editor.bookingTitle.trim() }
        if (effectiveLabel.isEmpty()) {
            uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Enter a ticket label.")) }
            return
        }
        val url = editor.url.trim()
        if (editor.useIssuerLink) {
            if (!editor.isEditing && url.isEmpty()) {
                uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Enter an issuer link starting with https://.")) }
                return
            }
            if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
                uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Issuer link must start with http:// or https://.")) }
                return
            }
        } else if (!editor.isEditing && editor.selectedFileBytes == null) {
            uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Choose a PDF, JPEG, or PNG ticket file, or switch to issuer link.")) }
            return
        }

        val zone = ZoneId.systemDefault()
        fun parseValidity(text: String): java.time.Instant? {
            if (text.isBlank()) return null
            val local = LocalDateTime.parse(text.trim().replace(' ', 'T'))
            val offset = zone.rules.getValidOffsets(local).firstOrNull()
                ?: throw java.time.DateTimeException("Invalid local time")
            return local.toInstant(offset)
        }
        val validity = runCatching { parseValidity(editor.validFrom) to parseValidity(editor.validUntil) }.getOrNull()
        if (validity == null || (validity.first != null && validity.second != null && validity.first!! >= validity.second!!)) {
            uiState.update { it.copy(ticketEditor = editor.copy(errorMessage = "Use valid local dates and times, with the end later than the start.")) }
            return
        }

        val normalizedEditor = editor.copy(label = effectiveLabel)
        val request = normalizedEditor.toRequest(validity.first?.toString(), validity.second?.toString())
        scope.launch {
            uiState.update {
                it.copy(ticketEditor = normalizedEditor.copy(isSaving = true, errorMessage = null, conflict = null))
            }
            val result = if (normalizedEditor.isEditing) {
                repository.updateTicket(normalizedEditor.tripId, requireNotNull(normalizedEditor.ticketId), request)
            } else {
                repository.createTicket(normalizedEditor.tripId, normalizedEditor.bookingId, request)
            }
            when (result) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            ticketEditor = null,
                            toastMessage = if (normalizedEditor.isEditing) "Ticket updated." else "Ticket saved.",
                        )
                    }
                    ticketFiles.ensurePermittedTicketsDownloaded(normalizedEditor.tripId)
                }
                is ApiResult.Failure -> handleTicketEditorError(result.error)
            }
        }
    }

    private fun handleTicketEditorError(err: ApiError) {
        uiState.update { state ->
            val cur = state.ticketEditor ?: return@update state
            when (err) {
                is ApiError.StaleRevision -> state.copy(
                    ticketEditor = cur.copy(
                        isSaving = false,
                        conflict = ConflictNotice(err.userMessage, err.expectedRevision, err.currentRevision),
                    ),
                )
                else -> state.copy(
                    ticketEditor = cur.copy(isSaving = false, errorMessage = err.userMessage),
                )
            }
        }
    }

    fun archiveUnavailableTickets(bookingId: String) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        scope.launch {
            when (val result = repository.archiveUnavailableTickets(snapshot.trip.id, bookingId, snapshot.trip.revision)) {
                is ApiResult.Success -> showNotice("Unavailable uploads deleted.")
                is ApiResult.Failure -> showNotice(result.error.userMessage)
            }
        }
    }

    fun deleteTicket(ticket: Ticket) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        scope.launch {
            uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (val res = repository.deleteTicket(snapshot.trip.id, ticket.id, snapshot.trip.revision)) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(isMutatingTrip = false, toastMessage = "Removed ticket \"${ticket.label}\".")
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage) }
                }
            }
        }
    }
}
