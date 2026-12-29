package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.model.Trip
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.util.TimeZoneCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

internal class TripEditorController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
    private val selectedTripIdFlow: MutableStateFlow<String?>,
) {
    // --- Trip CRUD + Conflict Drafts ---

    private fun tripDraftKey(tripId: String?) = "trip.${tripId ?: "new"}"

    fun openNewTripEditor(defaultTimeZone: String = TimeZoneCatalog.defaultDeviceTimeZoneId()) {
        uiState.update {
            it.copy(tripEditor = TripEditorUiState(
                draft = repository.restoreDraft<TripDraft>(tripDraftKey(null)) ?: TripDraft(homeTimeZone = defaultTimeZone),
            ))
        }
    }

    fun openEditTripEditor(trip: Trip) {
        uiState.update {
            val draft = repository.restoreDraft<TripDraft>(tripDraftKey(trip.id)) ?: TripDraft.fromTrip(trip)
            val conflict = draftConflict(draft.baseRevision, trip.revision)
            it.copy(tripEditor = TripEditorUiState(draft = draft, conflict = conflict, latestTrip = trip.takeIf { conflict != null }))
        }
    }

    fun closeTripEditor() {
        uiState.update { it.copy(tripEditor = null) }
    }

    fun updateTripDraft(transform: (TripDraft) -> TripDraft) {
        uiState.update { state ->
            val editor = state.tripEditor ?: return@update state
            state.copy(
                tripEditor = editor.copy(
                    draft = transform(editor.draft),
                    fieldErrors = emptyMap(),
                    errorMessage = null,
                ),
            )
        }
        uiState.value.tripEditor?.draft?.let { draft ->
            repository.savePlanningDraft(tripDraftKey(draft.tripId), Json.encodeToString(TripDraft.serializer(), draft))
        }
    }

    fun saveTripDraft() {
        val editor = uiState.value.tripEditor ?: return
        if (editor.isSaving || editor.isReloading || editor.conflict != null) return
        val validationErrors = validateTripDraft(editor.draft)
        if (validationErrors.isNotEmpty()) {
            uiState.update {
                it.copy(
                    tripEditor = editor.copy(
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
                    tripEditor = editor.copy(
                        isSaving = true,
                        fieldErrors = emptyMap(),
                        errorMessage = null,
                    ),
                )
            }

            val result = if (editor.draft.isEditing) {
                repository.updateTrip(editor.draft.tripId!!, editor.draft.toUpdatePayload())
            } else {
                repository.createTrip(editor.draft.toCreateRequest())
            }

            when (result) {
                is ApiResult.Success -> {
                    if (sessionKey != uiState.value.activeSession?.namespaceKey) return@launch
                    repository.savePlanningDraft(tripDraftKey(editor.draft.tripId), null)
                    val savedId = result.data.trip.id
                    selectedTripIdFlow.value = savedId
                    uiState.update {
                        it.copy(
                            selectedTripId = savedId,
                            tripEditor = null,
                            toastMessage = if (editor.draft.isEditing) "Trip updated." else "Trip created.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val currentEditor = state.tripEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                tripEditor = currentEditor.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(
                                        message = err.userMessage,
                                        expectedRevision = err.expectedRevision,
                                        currentRevision = err.currentRevision,
                                    ),
                                ),
                            )
                            is ApiError.Validation -> state.copy(
                                tripEditor = currentEditor.copy(
                                    isSaving = false,
                                    fieldErrors = err.fieldErrors,
                                    errorMessage = err.userMessage,
                                ),
                            )
                            else -> state.copy(
                                tripEditor = currentEditor.copy(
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

    fun reloadTripConflict(keepUserDraft: Boolean) {
        val editor = uiState.value.tripEditor ?: return
        val tripId = editor.draft.tripId ?: return
        scope.launch {
            uiState.update {
                it.copy(tripEditor = editor.copy(isReloading = true, errorMessage = null))
            }
            when (val refreshed = repository.refreshTrip(tripId, forceFullFetch = true)) {
                is ApiResult.Success -> {
                    val latestTrip = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot.trip
                        is TripFetchResult.NotModified -> uiState.value.selectedTripSnapshot?.trip
                    }
                    uiState.update { state ->
                        val cur = state.tripEditor ?: return@update state
                        if (latestTrip == null) {
                            state.copy(
                                tripEditor = cur.copy(
                                    isReloading = false,
                                    errorMessage = "Could not load the latest trip version.",
                                ),
                            )
                        } else {
                            val updatedDraft = if (keepUserDraft) {
                                cur.draft.copy(baseRevision = latestTrip.revision)
                            } else {
                                TripDraft.fromTrip(latestTrip)
                            }
                            state.copy(
                                tripEditor = cur.copy(
                                    draft = updatedDraft,
                                    latestTrip = latestTrip.takeIf { keepUserDraft },
                                    isReloading = false,
                                    conflict = null,
                                    errorMessage = null,
                                ),
                                toastMessage = if (keepUserDraft) {
                                    "Reloaded latest version. Your draft is ready to save."
                                } else {
                                    "Loaded latest saved copy."
                                },
                            )
                        }
                    }
                    if (keepUserDraft) {
                        uiState.value.tripEditor?.takeIf { it.draft.tripId == tripId }?.draft?.let { draft ->
                            repository.savePlanningDraft(tripDraftKey(tripId), Json.encodeToString(TripDraft.serializer(), draft))
                        }
                    } else {
                        repository.savePlanningDraft(tripDraftKey(tripId), null)
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.tripEditor ?: return@update state
                        state.copy(
                            tripEditor = cur.copy(
                                isReloading = false,
                                errorMessage = refreshed.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun deleteTrip(trip: Trip) {
        scope.launch {
            uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (val result = repository.deleteTrip(trip.id, trip.revision)) {
                is ApiResult.Success -> {
                    if (selectedTripIdFlow.value == trip.id) {
                        selectedTripIdFlow.value = null
                    }
                    uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            selectedTripId = if (it.selectedTripId == trip.id) null else it.selectedTripId,
                            selectedTripSnapshot = if (it.selectedTripId == trip.id) null else it.selectedTripSnapshot,
                            tripEditor = null,
                            toastMessage = "Deleted \"${trip.title}\".",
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
}
