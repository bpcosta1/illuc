package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.WriteDayOriginRequest
import app.illuc.android.data.api.WriteStayRequest
import app.illuc.android.data.api.WriteTransportRequest
import app.illuc.android.data.api.WriteTransportSegmentRequest
import app.illuc.android.data.model.TransportMode
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TripEventEditorController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
    private val ticketFiles: TicketFilesController,
) {
    fun openStayEditor(dayDate: String? = null, stay: TripStay? = null) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val request = WriteStayRequest(
            expectedRevision = snapshot.trip.revision,
            title = stay?.title.orEmpty(),
            checkInDate = if (stay == null) dayDate else stay.checkInDate,
            checkInTime = stay?.checkInTime,
            checkOutDate = stay?.checkOutDate,
            checkOutTime = stay?.checkOutTime,
            timeZone = if (stay == null) snapshot.trip.homeTimeZone else stay.timeZone,
            tentative = stay?.tentative ?: false,
            location = stay?.location,
            savedPlaceId = stay?.savedPlaceId,
            notes = stay?.notes,
        )
        uiState.update {
            it.copy(tripEventEditor = TripEventEditorState(
                snapshot.trip.id, TripEventDraft.Stay(stay?.id, request, stay?.needsReview == true),
            ))
        }
    }

    fun openTransportEditor(dayDate: String? = null, transport: TripTransport? = null, fromBookings: Boolean = false) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val request = WriteTransportRequest(
            expectedRevision = snapshot.trip.revision,
            title = transport?.title.orEmpty(),
            mode = transport?.mode ?: TransportMode.PLANE,
            customModeLabel = transport?.customModeLabel,
            showOnItinerary = transport?.showOnItinerary ?: !fromBookings,
            notes = transport?.notes,
            segments = transport?.segments?.sortedBy { it.position }?.map { segment ->
                WriteTransportSegmentRequest(
                    id = segment.id,
                    mode = segment.mode,
                    customModeLabel = segment.customModeLabel,
                    carrier = segment.carrier,
                    serviceNumber = segment.serviceNumber,
                    departureDate = segment.departureDate,
                    departureTime = segment.departureTime,
                    departureTimeZone = segment.departureTimeZone,
                    arrivalDate = segment.arrivalDate,
                    arrivalTime = segment.arrivalTime,
                    arrivalTimeZone = segment.arrivalTimeZone,
                    departureLocation = segment.departureLocation,
                    arrivalLocation = segment.arrivalLocation,
                    notes = segment.notes,
                )
            } ?: listOf(WriteTransportSegmentRequest(departureDate = dayDate)),
        )
        uiState.update {
            it.copy(tripEventEditor = TripEventEditorState(
                snapshot.trip.id, TripEventDraft.Transport(transport?.id, request),
            ))
        }
    }

    fun openDayOriginEditor(date: String) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val request = WriteDayOriginRequest(snapshot.trip.revision, snapshot.days.firstOrNull { it.date == date }?.origin)
        uiState.update { it.copy(tripEventEditor = TripEventEditorState(snapshot.trip.id, TripEventDraft.Origin(date, request))) }
    }

    fun updateTripEventDraft(draft: TripEventDraft) {
        uiState.update { state ->
            val editor = state.tripEventEditor ?: return@update state
            if (editor.saving) state else state.copy(tripEventEditor = editor.copy(draft = draft))
        }
    }

    fun closeTripEventEditor() {
        uiState.update { if (it.tripEventEditor?.saving == true) it else it.copy(tripEventEditor = null) }
    }

    fun saveTripEvent(delete: Boolean = false) {
        val editor = uiState.value.tripEventEditor ?: return
        if (editor.saving || editor.tripId != uiState.value.selectedTripId) return
        val pending = editor.copy(saving = true, error = null)
        uiState.update { it.copy(tripEventEditor = pending) }
        scope.launch {
            val result = when (val draft = pending.draft) {
                is TripEventDraft.Stay -> if (delete && draft.id != null) {
                    repository.deleteTripEvent(editor.tripId, "stays", draft.id, draft.request.expectedRevision)
                } else {
                    repository.writeStay(editor.tripId, draft.id, draft.request)
                }
                is TripEventDraft.Transport -> if (delete && draft.id != null) {
                    repository.deleteTripEvent(editor.tripId, "transports", draft.id, draft.request.expectedRevision)
                } else {
                    repository.writeTransport(editor.tripId, draft.id, draft.request)
                }
                is TripEventDraft.Origin -> repository.writeDayOrigin(editor.tripId, draft.date, draft.request)
            }
            uiState.update { state ->
                if (state.tripEventEditor !== pending) return@update state
                when (result) {
                    is ApiResult.Success -> state.copy(tripEventEditor = null)
                    is ApiResult.Failure -> {
                        val error = result.error
                        val message = (error as? ApiError.Validation)?.fieldErrors?.values?.firstOrNull()
                            ?: error.userMessage
                        state.copy(tripEventEditor = editor.copy(error = message))
                    }
                }
            }
            if (result is ApiResult.Success && delete) ticketFiles.refreshSelectedTripTickets()
        }
    }
}
