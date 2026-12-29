package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.MoveStopRequestDto
import app.illuc.android.data.api.ReorderDayStopsRequestDto
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class StopOrderController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
) {
    fun reorderStopWithinDay(dayDate: String, stopId: String, moveUp: Boolean) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val dayStops = snapshot.days.firstOrNull { it.date == dayDate }?.stops ?: return
        val index = dayStops.indexOfFirst { it.id == stopId }
        if (index < 0) return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in dayStops.indices) return

        val reordered = dayStops.map { it.id }.toMutableList()
        val moved = reordered.removeAt(index)
        reordered.add(targetIndex, moved)

        scope.launch {
            uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            val result = repository.reorderDayStops(
                tripId = snapshot.trip.id,
                request = ReorderDayStopsRequestDto(
                    expectedRevision = snapshot.trip.revision,
                    dayDate = dayDate,
                    stopIds = reordered,
                ),
            )
            when (result) {
                is ApiResult.Success -> {
                    uiState.update { it.copy(isMutatingTrip = false) }
                }
                is ApiResult.Failure -> {
                    uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            tripDetailError = result.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    fun openMoveStopDialog(stop: ItineraryStop) {
        uiState.update {
            it.copy(
                moveStopDialog = MoveStopDialogState(
                    stop = stop,
                    targetDayDate = stop.dayDate,
                    targetPosition = null,
                ),
            )
        }
    }

    fun updateMoveStopTarget(
        dayDate: String,
        position: Int?,
        clearTimes: Boolean? = null,
        bookingReviewed: Boolean? = null,
    ) {
        uiState.update { state ->
            val dialog = state.moveStopDialog ?: return@update state
            state.copy(
                moveStopDialog = dialog.copy(
                    targetDayDate = dayDate,
                    targetPosition = position,
                    clearTimes = clearTimes ?: dialog.clearTimes,
                    bookingReviewed = bookingReviewed ?: (dayDate == dialog.targetDayDate && dialog.bookingReviewed),
                    errorMessage = null,
                ),
            )
        }
    }

    fun closeMoveStopDialog() {
        uiState.update { it.copy(moveStopDialog = null) }
    }

    fun confirmMoveStop() {
        if (uiState.value.isMutatingTrip) return
        val dialog = uiState.value.moveStopDialog ?: return
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val targetDate = dialog.targetDayDate.trim()
        if (!DateTimeFormatting.isValidIsoDate(targetDate)) {
            uiState.update {
                it.copy(
                    moveStopDialog = dialog.copy(
                        errorMessage = "Choose a valid date.",
                    ),
                )
            }
            return
        }
        val linkedBookings = TripPlanningLogic.bookingsForStop(snapshot, dialog.stop.id)
        val preview = TripPlanningLogic.previewMoveStop(dialog.stop, targetDate, dialog.clearTimes, linkedBookings)
        if (preview.elapsedTimeError != null) {
            uiState.update {
                it.copy(moveStopDialog = dialog.copy(errorMessage = preview.elapsedTimeError))
            }
            return
        }
        if (preview.requiresBookingReview && targetDate != dialog.stop.dayDate && !dialog.bookingReviewed) {
            uiState.update {
                it.copy(
                    moveStopDialog = dialog.copy(
                        errorMessage = "Confirm that moving this itinerary item does not change your reservation.",
                    ),
                )
            }
            return
        }

        scope.launch {
            uiState.update {
                it.copy(moveStopDialog = dialog.copy(isMoving = true, errorMessage = null, conflict = null))
            }
            val result = repository.moveStop(
                tripId = snapshot.trip.id,
                stopId = dialog.stop.id,
                request = MoveStopRequestDto(
                    expectedRevision = snapshot.trip.revision,
                    targetDayDate = targetDate,
                    targetPosition = dialog.targetPosition,
                    clearTimes = dialog.clearTimes,
                ),
            )
            when (result) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            moveStopDialog = null,
                            toastMessage = "Moved stop to ${DateTimeFormatting.formatDayHeader(targetDate)}.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.moveStopDialog ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                moveStopDialog = cur.copy(
                                    isMoving = false,
                                    conflict = ConflictNotice(
                                        message = err.userMessage,
                                        expectedRevision = err.expectedRevision,
                                        currentRevision = err.currentRevision,
                                    ),
                                ),
                            )
                            else -> state.copy(
                                moveStopDialog = cur.copy(
                                    isMoving = false,
                                    errorMessage = err.userMessage,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}
