package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.PatchValue
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.ui.maps.ExploreGapAnchors
import app.illuc.android.ui.maps.gapInterval
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.TripPlanningLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

internal class StopEditorController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
) {
    // --- Stop CRUD, Reorder, Move + Conflict Drafts ---

    private fun stopDraftKey(tripId: String, stopId: String?) = "stop.$tripId.${stopId ?: "new"}"

    fun openNewStopEditor(dayDate: String? = null, category: StopCategory? = null) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val resolvedDate = dayDate ?: DateTimeFormatting.defaultStopDayDate(
            snapshot,
            uiState.value.selectedDayFilter,
        )
        val draft = repository.restoreDraft<StopDraft>(stopDraftKey(snapshot.trip.id, null)) ?: StopDraft.forNew(
            tripId = snapshot.trip.id,
            revision = snapshot.trip.revision,
            dayDate = resolvedDate,
            defaultTimeZone = snapshot.trip.homeTimeZone,
        )
        val selected = category?.let { draft.copy(category = it) } ?: draft
        uiState.update {
            it.copy(stopEditor = StopEditorUiState(draft = selected, conflict = draftConflict(draft.baseRevision, snapshot.trip.revision)))
        }
    }

    fun openNewStopEditorFromPlace(
        dayDate: String,
        category: StopCategory,
        place: PlaceLocation,
        savedPlaceId: String? = null,
        positionHint: Int? = null,
    ) {
        openNewStopEditor(dayDate, category)
        updateStopDraft { draft ->
            draft.withSelectedLocation(place, savedPlaceId).copy(
                positionHint = positionHint.takeIf { draft.dayDate == dayDate },
                gapAfterStopId = null,
                gapBeforeStopId = null,
            )
        }
    }

    fun openGapStopEditor(
        anchors: ExploreGapAnchors,
        category: StopCategory,
        place: PlaceLocation,
        savedPlaceId: String?,
        durationMinutes: Int,
        start: LocalMoment?,
        previewRevision: Long,
    ): Boolean {
        val state = uiState.value
        val snapshot = state.selectedTripSnapshot ?: return false
        val gap = anchors.resolve(snapshot.days) ?: return false
        if (!snapshot.trip.role.canEdit || !state.isOnline || state.isMutatingTrip ||
            snapshot.trip.revision != previewRevision || gapInterval(gap.after, gap.before) == null
        ) return false
        val draft = StopDraft.forNew(snapshot.trip.id, snapshot.trip.revision, anchors.date, snapshot.trip.homeTimeZone)
            .withSelectedLocation(place, savedPlaceId?.takeIf { id -> snapshot.savedPlaces.any { it.id == id } })
            .copy(
                category = category,
                gapAfterStopId = anchors.afterId,
                gapBeforeStopId = anchors.beforeId,
                startDate = start?.date ?: anchors.date,
                startTime = start?.time.orEmpty(),
                startTimeZone = if (start == null) snapshot.trip.homeTimeZone.orEmpty() else start.timeZone.orEmpty(),
                durationMinutes = durationMinutes.toString(),
            )
        uiState.update { it.copy(stopEditor = StopEditorUiState(draft = draft)) }
        return true
    }

    fun openEditStopEditor(stop: ItineraryStop) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val linkedIds = snapshot.bookings
            .filter { stop.id in it.stopIds }
            .mapTo(mutableSetOf()) { it.id }
        val draft = repository.restoreDraft<StopDraft>(stopDraftKey(snapshot.trip.id, stop.id))
            ?: StopDraft.fromStop(stop, snapshot.trip.revision, linkedIds)
        val conflict = draftConflict(draft.baseRevision, snapshot.trip.revision)
        uiState.update {
            it.copy(stopEditor = StopEditorUiState(
                draft = draft,
                backupStopId = stop.id,
                conflict = conflict,
                latestStop = stop.takeIf { conflict != null },
            ))
        }
    }

    fun closeStopEditor() {
        uiState.update { it.copy(stopEditor = null) }
    }

    fun updateStopDraft(transform: (StopDraft) -> StopDraft) {
        uiState.update { state ->
            val editor = state.stopEditor ?: return@update state
            val updated = transform(editor.draft)
            state.copy(
                stopEditor = editor.copy(
                    draft = if (updated.dayDate == editor.draft.dayDate) updated else updated.copy(
                        positionHint = null, gapAfterStopId = null, gapBeforeStopId = null,
                    ),
                    fieldErrors = emptyMap(),
                    errorMessage = null,
                ),
            )
        }
        persistStopDraft()
    }

    fun persistStopDraft() {
        val editor = uiState.value.stopEditor ?: return
        repository.savePlanningDraft(
            stopDraftKey(editor.draft.tripId, editor.backupStopId),
            Json.encodeToString(StopDraft.serializer(), editor.draft),
        )
    }

    fun saveStopDraft() {
        val editor = uiState.value.stopEditor ?: return
        if (editor.isSaving || editor.isReloading || editor.conflict != null || uiState.value.isMutatingTrip) return
        val validationErrors = validateStopDraft(editor.draft)
        if (validationErrors.isNotEmpty()) {
            uiState.update {
                it.copy(
                    stopEditor = editor.copy(
                        fieldErrors = validationErrors,
                        errorMessage = "Please fix the highlighted fields.",
                    ),
                )
            }
            return
        }

        val sessionKey = uiState.value.activeSession?.namespaceKey
        scope.launch {
            uiState.update {
                it.copy(
                    stopEditor = editor.copy(
                        isSaving = true,
                        fieldErrors = emptyMap(),
                        errorMessage = null,
                    ),
                )
            }

            val draft = editor.draft
            val latestSnapshot = uiState.value.selectedTripSnapshot
            val anchors = draft.gapAnchors()
            val gapPosition = anchors?.resolve(latestSnapshot?.days.orEmpty())?.position
            if (anchors != null && gapPosition == null) {
                uiState.update {
                    it.copy(stopEditor = editor.copy(errorMessage = gapChangedError))
                }
                return@launch
            }
            val targetDayStops = latestSnapshot?.days
                ?.firstOrNull { it.date == draft.dayDate.trim() }
                ?.stops
                ?.filterNot { draft.isEditing && it.id == draft.stopId }
                .orEmpty()
            val startMoment = draft.buildStartMoment()
            val result = if (draft.isEditing) {
                val orig = draft.original
                val timeOrDayChanged = orig == null || orig.dayDate != draft.dayDate.trim() || orig.start != startMoment
                val positionPatch = if (startMoment != null && timeOrDayChanged) {
                    PatchValue.Set(TripPlanningLogic.chronologicalInsertIndex(targetDayStops, startMoment))
                } else {
                    PatchValue.Unchanged
                }
                repository.updateStop(
                    tripId = draft.tripId,
                    stopId = draft.stopId!!,
                    payload = draft.toUpdatePayload(position = positionPatch),
                )
            } else {
                val targetPosition = gapPosition ?: startMoment?.let {
                    TripPlanningLogic.chronologicalInsertIndex(targetDayStops, it)
                } ?: draft.positionHint
                repository.createStop(
                    tripId = draft.tripId,
                    request = draft.toCreateRequest(position = targetPosition),
                )
            }

            when (result) {
                is ApiResult.Success -> {
                    if (sessionKey != uiState.value.activeSession?.namespaceKey) return@launch
                    repository.savePlanningDraft(stopDraftKey(draft.tripId, editor.backupStopId), null)
                    uiState.update {
                        it.copy(
                            stopEditor = null,
                            toastMessage = if (editor.draft.isEditing) "Stop updated." else "Stop added.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.stopEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                stopEditor = cur.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(
                                        message = err.userMessage,
                                        expectedRevision = err.expectedRevision,
                                        currentRevision = err.currentRevision,
                                    ),
                                ),
                            )
                            is ApiError.Validation -> state.copy(
                                stopEditor = cur.copy(
                                    isSaving = false,
                                    fieldErrors = err.fieldErrors,
                                    errorMessage = err.userMessage,
                                ),
                            )
                            else -> state.copy(
                                stopEditor = cur.copy(
                                    isSaving = false,
                                    errorMessage = err.userMessage,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun reloadStopConflict(keepUserDraft: Boolean) {
        val editor = uiState.value.stopEditor ?: return
        val tripId = editor.draft.tripId
        scope.launch {
            uiState.update {
                it.copy(stopEditor = editor.copy(isReloading = true, errorMessage = null))
            }
            when (val refreshed = repository.refreshTrip(tripId, forceFullFetch = true)) {
                is ApiResult.Success -> {
                    val latestSnapshot = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> uiState.value.selectedTripSnapshot
                    }
                    uiState.update { state ->
                        val cur = state.stopEditor ?: return@update state
                        if (latestSnapshot == null) {
                            state.copy(
                                stopEditor = cur.copy(
                                    isReloading = false,
                                    errorMessage = "Could not load the latest trip version.",
                                ),
                            )
                        } else {
                            val latestStop = cur.draft.stopId?.let { id ->
                                latestSnapshot.allStops.firstOrNull { it.id == id }
                            }
                            val latestLinks = latestSnapshot.bookings.filter { latestStop?.id in it.stopIds }.mapTo(mutableSetOf()) { it.id }
                            if (cur.draft.isEditing && latestStop == null && !keepUserDraft) {
                                repository.savePlanningDraft(stopDraftKey(tripId, cur.backupStopId), null)
                                state.copy(stopEditor = null)
                            } else if (cur.draft.isEditing && latestStop == null) {
                                state.copy(
                                    stopEditor = cur.copy(
                                        draft = cur.draft.copy(
                                            stopId = null,
                                            baseRevision = latestSnapshot.trip.revision,
                                            original = null,
                                            linkedBookingIds = cur.draft.linkedBookingIds.intersect(latestSnapshot.bookings.map { it.id }.toSet()),
                                        ),
                                        isReloading = false,
                                        conflict = null,
                                        errorMessage = "This stop was deleted on another device. Saving will add your draft as a new stop.",
                                    ),
                                )
                            } else {
                                val nextDraft = when {
                                    keepUserDraft -> cur.draft.copy(baseRevision = latestSnapshot.trip.revision)
                                    latestStop != null -> StopDraft.fromStop(latestStop, latestSnapshot.trip.revision, latestLinks)
                                    else -> StopDraft.forNew(tripId, latestSnapshot.trip.revision, cur.draft.dayDate, latestSnapshot.trip.homeTimeZone)
                                }
                                val additions = nextDraft.linkedBookingIds - nextDraft.originalLinkedBookingIds
                                val removals = nextDraft.originalLinkedBookingIds - nextDraft.linkedBookingIds
                                val rebasedDraft = if (keepUserDraft && latestStop != null) nextDraft.copy(
                                    linkedBookingIds = (latestLinks + additions) - removals,
                                    originalLinkedBookingIds = latestLinks,
                                ) else nextDraft
                                val anchors = rebasedDraft.gapAnchors()
                                val gapChanged = anchors != null && anchors.resolve(latestSnapshot.days) == null
                                state.copy(
                                    stopEditor = cur.copy(
                                        draft = rebasedDraft,
                                        latestStop = latestStop.takeIf { keepUserDraft },
                                        isReloading = false,
                                        conflict = null,
                                        errorMessage = gapChangedError.takeIf { gapChanged },
                                    ),
                                    toastMessage = when {
                                        gapChanged -> null
                                        keepUserDraft -> "Reloaded latest version. Your draft is ready to save."
                                        else -> "Loaded latest saved copy."
                                    },
                                )
                            }
                        }
                    }
                    if (keepUserDraft) {
                        persistStopDraft()
                    } else {
                        repository.savePlanningDraft(stopDraftKey(tripId, editor.backupStopId), null)
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.stopEditor ?: return@update state
                        state.copy(
                            stopEditor = cur.copy(
                                isReloading = false,
                                errorMessage = refreshed.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun deleteStop(stop: ItineraryStop) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        scope.launch {
            uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (
                val result = repository.deleteStop(
                    tripId = snapshot.trip.id,
                    stopId = stop.id,
                    expectedRevision = snapshot.trip.revision,
                )
            ) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            toastMessage = "Removed \"${stop.title}\".",
                        )
                    }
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

    fun openStopFromMap(dayDate: String, location: PlaceLocation, savedPlaceId: String? = null) {
        openNewStopEditor(dayDate)
        updateStopDraft {
            it.copy(
                title = location.name.take(200),
                locationName = location.name,
                locationAddress = location.address.orEmpty(),
                locationLatitude = location.latitude?.toString().orEmpty(),
                locationLongitude = location.longitude?.toString().orEmpty(),
                locationMetadata = location.metadata,
                savedPlaceId = savedPlaceId,
                gapAfterStopId = null,
                gapBeforeStopId = null,
            )
        }
    }

    fun linkStopToSavedPlace(stop: ItineraryStop, savedPlaceId: String) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        scope.launch {
            uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            val payload = app.illuc.android.data.api.UpdateStopPayload(
                expectedRevision = snapshot.trip.revision,
                savedPlaceId = app.illuc.android.data.api.PatchValue.Set(savedPlaceId),
            )
            when (val res = repository.updateStop(snapshot.trip.id, stop.id, payload)) {
                is ApiResult.Success -> uiState.update {
                    it.copy(isMutatingTrip = false, toastMessage = "Linked \"${stop.title}\" to saved place.")
                }
                is ApiResult.Failure -> uiState.update {
                    it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage)
                }
            }
        }
    }
}

private const val gapChangedError = "The stops around this gap changed. Reopen Explore gap or choose another day for this draft."

private fun StopDraft.gapAnchors(): ExploreGapAnchors? {
    val after = gapAfterStopId ?: return null
    val before = gapBeforeStopId ?: return null
    return ExploreGapAnchors(dayDate, after, before)
}
