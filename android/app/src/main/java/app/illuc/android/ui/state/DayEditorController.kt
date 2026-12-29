package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class DayEditorController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
) {
    // --- Day Metadata (Title & Notes) ---

    fun openDayEditor(day: ItineraryDay) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        uiState.update {
            it.copy(dayEditor = DayEditorUiState.fromDay(snapshot.trip.id, day, snapshot.trip.revision))
        }
    }

    fun updateDayEditor(transform: (DayEditorUiState) -> DayEditorUiState) {
        uiState.update { state ->
            val cur = state.dayEditor ?: return@update state
            state.copy(dayEditor = transform(cur).copy(errorMessage = null))
        }
    }

    fun closeDayEditor() {
        uiState.update { it.copy(dayEditor = null) }
    }

    fun saveDayDetails() {
        val editor = uiState.value.dayEditor ?: return
        scope.launch {
            uiState.update {
                it.copy(dayEditor = editor.copy(isSaving = true, errorMessage = null, conflict = null))
            }
            when (val result = repository.updateDay(editor.tripId, editor.date, editor.toRequest())) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            dayEditor = null,
                            toastMessage = "Day details saved.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.dayEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                dayEditor = cur.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(err.userMessage, err.expectedRevision, err.currentRevision),
                                ),
                            )
                            else -> state.copy(
                                dayEditor = cur.copy(isSaving = false, errorMessage = err.userMessage),
                            )
                        }
                    }
                }
            }
        }
    }

    fun reloadDayConflict(keepDraft: Boolean) {
        val editor = uiState.value.dayEditor ?: return
        scope.launch {
            when (val refreshed = repository.refreshTrip(editor.tripId)) {
                is ApiResult.Success -> {
                    val snap = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> uiState.value.selectedTripSnapshot
                    } ?: return@launch
                    val latestDay = snap.days.firstOrNull { it.date == editor.date }
                        ?: ItineraryDay(editor.date, emptyList())
                    uiState.update { state ->
                        val cur = state.dayEditor ?: return@update state
                        state.copy(
                            dayEditor = if (keepDraft) {
                                cur.copy(baseRevision = snap.trip.revision, conflict = null, errorMessage = null)
                            } else {
                                DayEditorUiState.fromDay(editor.tripId, latestDay, snap.trip.revision)
                            },
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.dayEditor ?: return@update state
                        state.copy(dayEditor = cur.copy(errorMessage = refreshed.error.userMessage))
                    }
                }
            }
        }
    }
}
