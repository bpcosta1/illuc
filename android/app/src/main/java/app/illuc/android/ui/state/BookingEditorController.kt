package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class BookingEditorController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
    private val stops: StopEditorController,
) {
    // --- Trip Bookings CRUD ---

    fun reloadBookingConflict() {
        val editor = uiState.value.bookingEditor ?: return
        scope.launch {
            when (val refreshed = repository.refreshTrip(editor.tripId)) {
                is ApiResult.Success -> {
                    val snap = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> uiState.value.selectedTripSnapshot
                    } ?: return@launch
                    uiState.update { state ->
                        val cur = state.bookingEditor ?: return@update state
                        state.copy(
                            bookingEditor = cur.copy(
                                baseRevision = snap.trip.revision,
                                conflict = null,
                                errorMessage = null,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> uiState.update { state ->
                    state.copy(bookingEditor = state.bookingEditor?.copy(errorMessage = refreshed.error.userMessage))
                }
            }
        }
    }

    fun openBookingEditor(
        booking: TripBooking? = null,
        prelinkedStopId: String? = null,
        defaultCategory: StopCategory = StopCategory.ACTIVITY,
    ) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val editor = if (booking != null) {
            BookingEditorUiState.fromBooking(snapshot.trip.id, booking, snapshot.trip.revision)
        } else {
            BookingEditorUiState(
                tripId = snapshot.trip.id,
                baseRevision = snapshot.trip.revision,
                category = BookingCategory.fromApi(defaultCategory.apiValue),
                stopIds = setOfNotNull(prelinkedStopId),
                startTimeZone = snapshot.trip.homeTimeZone.orEmpty(),
                endTimeZone = snapshot.trip.homeTimeZone.orEmpty(),
            )
        }
        uiState.update { it.copy(bookingEditor = editor) }
    }

    fun updateBookingEditor(transform: (BookingEditorUiState) -> BookingEditorUiState) {
        uiState.update { state ->
            val cur = state.bookingEditor ?: return@update state
            state.copy(bookingEditor = transform(cur).copy(errorMessage = null))
        }
    }

    fun closeBookingEditor() {
        uiState.update { it.copy(bookingEditor = null) }
    }

    fun saveBooking() {
        val editor = uiState.value.bookingEditor ?: return
        if (editor.title.trim().isEmpty()) {
            uiState.update { it.copy(bookingEditor = editor.copy(errorMessage = "Enter a booking title.")) }
            return
        }
        val url = editor.url.trim()
        if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
            uiState.update {
                it.copy(bookingEditor = editor.copy(errorMessage = "Booking link must start with http:// or https://."))
            }
            return
        }
        scope.launch {
            uiState.update {
                it.copy(bookingEditor = editor.copy(isSaving = true, errorMessage = null, conflict = null))
            }
            val previousBookingIds = uiState.value.selectedTripSnapshot?.bookings.orEmpty().mapTo(mutableSetOf()) { it.id }
            val result = if (editor.isEditing) {
                repository.updateBooking(editor.tripId, editor.bookingId!!, editor.toRequest())
            } else {
                repository.createBooking(editor.tripId, editor.toRequest())
            }
            when (result) {
                is ApiResult.Success -> {
                    val createdBookingId = if (!editor.isEditing) {
                        result.data.bookings.firstOrNull { it.id !in previousBookingIds }?.id
                    } else {
                        null
                    }
                    uiState.update { state ->
                        val updatedStopEditor = state.stopEditor?.let { se ->
                            if (se.draft.tripId != editor.tripId) return@let se
                            val nextRevision = if (se.draft.baseRevision == editor.baseRevision) result.data.trip.revision else se.draft.baseRevision
                            if (createdBookingId != null) {
                                se.copy(
                                    draft = se.draft.copy(
                                        baseRevision = nextRevision,
                                        linkedBookingIds = se.draft.linkedBookingIds + createdBookingId,
                                    ),
                                )
                            } else {
                                se.copy(draft = se.draft.copy(baseRevision = nextRevision))
                            }
                        }
                        state.copy(
                            bookingEditor = null,
                            stopEditor = updatedStopEditor,
                            toastMessage = if (editor.isEditing) "Booking updated." else "Booking added.",
                        )
                    }
                    stops.persistStopDraft()
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.bookingEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                bookingEditor = cur.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(err.userMessage, err.expectedRevision, err.currentRevision),
                                ),
                            )
                            else -> state.copy(
                                bookingEditor = cur.copy(isSaving = false, errorMessage = err.userMessage),
                            )
                        }
                    }
                }
            }
        }
    }

    fun deleteBooking(booking: TripBooking) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val hasTickets = uiState.value.tripTickets.any { it.ticket.bookingId == booking.id }
        if (hasTickets) {
            uiState.update {
                it.copy(tripDetailError = "Remove attached tickets from \"${booking.title}\" before deleting the booking.")
            }
            return
        }
        scope.launch {
            uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (val res = repository.deleteBooking(snapshot.trip.id, booking.id, snapshot.trip.revision)) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(isMutatingTrip = false, toastMessage = "Deleted booking \"${booking.title}\".")
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage) }
                }
            }
        }
    }
}
