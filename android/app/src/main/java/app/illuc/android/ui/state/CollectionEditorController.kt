package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.api.WriteCollectionRequestDto
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class CollectionEditorController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
) {
    // --- Saved Place Collections ---

    fun openCollectionEditor(collection: PlaceCollection? = null, initialPlaceIds: Set<String> = emptySet()) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val editor = if (collection != null) {
            CollectionEditorUiState.fromCollection(snapshot.trip.id, collection, snapshot.trip.revision)
        } else {
            CollectionEditorUiState(
                tripId = snapshot.trip.id,
                baseRevision = snapshot.trip.revision,
                placeIds = initialPlaceIds,
            )
        }
        uiState.update { it.copy(collectionEditor = editor) }
    }

    fun updateCollectionEditor(transform: (CollectionEditorUiState) -> CollectionEditorUiState) {
        uiState.update { state ->
            val cur = state.collectionEditor ?: return@update state
            state.copy(collectionEditor = transform(cur).copy(errorMessage = null))
        }
    }

    fun closeCollectionEditor() {
        uiState.update { it.copy(collectionEditor = null) }
    }

    fun saveCollection() {
        val editor = uiState.value.collectionEditor ?: return
        if (editor.name.trim().isEmpty()) {
            uiState.update {
                it.copy(collectionEditor = editor.copy(errorMessage = "Enter a collection name."))
            }
            return
        }
        scope.launch {
            uiState.update {
                it.copy(collectionEditor = editor.copy(isSaving = true, errorMessage = null, conflict = null))
            }
            val result = if (editor.isEditing) {
                repository.updateCollection(editor.tripId, editor.collectionId!!, editor.toRequest())
            } else {
                repository.createCollection(editor.tripId, editor.toRequest())
            }
            when (result) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            collectionEditor = null,
                            toastMessage = if (editor.isEditing) "Collection updated." else "Collection created.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        val cur = state.collectionEditor ?: return@update state
                        when (val err = result.error) {
                            is ApiError.StaleRevision -> state.copy(
                                collectionEditor = cur.copy(
                                    isSaving = false,
                                    conflict = ConflictNotice(err.userMessage, err.expectedRevision, err.currentRevision),
                                ),
                            )
                            else -> state.copy(
                                collectionEditor = cur.copy(isSaving = false, errorMessage = err.userMessage),
                            )
                        }
                    }
                }
            }
        }
    }

    fun reloadCollectionConflict() {
        val editor = uiState.value.collectionEditor ?: return
        scope.launch {
            when (val refreshed = repository.refreshTrip(editor.tripId)) {
                is ApiResult.Success -> {
                    val snap = when (val data = refreshed.data) {
                        is TripFetchResult.Updated -> data.snapshot
                        is TripFetchResult.NotModified -> uiState.value.selectedTripSnapshot
                    } ?: return@launch
                    uiState.update { state ->
                        val cur = state.collectionEditor ?: return@update state
                        state.copy(
                            collectionEditor = cur.copy(
                                baseRevision = snap.trip.revision,
                                conflict = null,
                                errorMessage = null,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> uiState.update { state ->
                    state.copy(collectionEditor = state.collectionEditor?.copy(errorMessage = refreshed.error.userMessage))
                }
            }
        }
    }

    fun deleteCollection(collection: PlaceCollection) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        scope.launch {
            uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (val res = repository.deleteCollection(snapshot.trip.id, collection.id, snapshot.trip.revision)) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            toastMessage = "Removed collection \"${collection.name}\". Saved places were kept.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage) }
                }
            }
        }
    }

    fun setPlaceCollections(placeId: String, desiredCollectionIds: Set<String>) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        scope.launch {
            uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            var currentSnapshot = snapshot
            for (collection in snapshot.collections) {
                val latest = currentSnapshot.collections.firstOrNull { it.id == collection.id } ?: continue
                val currentlyMember = placeId in latest.placeIds
                val shouldBeMember = latest.id in desiredCollectionIds
                if (currentlyMember == shouldBeMember) continue
                val nextIds = if (shouldBeMember) {
                    (latest.placeIds + placeId).distinct()
                } else {
                    latest.placeIds.filterNot { it == placeId }
                }
                when (
                    val res = repository.updateCollection(
                        tripId = currentSnapshot.trip.id,
                        collectionId = latest.id,
                        request = WriteCollectionRequestDto(
                            expectedRevision = currentSnapshot.trip.revision,
                            name = latest.name,
                            placeIds = nextIds,
                        ),
                    )
                ) {
                    is ApiResult.Success -> currentSnapshot = res.data
                    is ApiResult.Failure -> {
                        uiState.update {
                            it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage)
                        }
                        return@launch
                    }
                }
            }
            uiState.update { it.copy(isMutatingTrip = false, toastMessage = "Collections updated.") }
        }
    }

    fun removePlaceFromCollection(collection: PlaceCollection, placeId: String) {
        val snapshot = uiState.value.selectedTripSnapshot ?: return
        val nextIds = collection.placeIds.filterNot { it == placeId }
        scope.launch {
            uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
            when (
                val res = repository.updateCollection(
                    tripId = snapshot.trip.id,
                    collectionId = collection.id,
                    request = WriteCollectionRequestDto(
                        expectedRevision = snapshot.trip.revision,
                        name = collection.name,
                        placeIds = nextIds,
                    ),
                )
            ) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            isMutatingTrip = false,
                            toastMessage = "Removed from ${collection.name}. Place remains saved.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { it.copy(isMutatingTrip = false, tripDetailError = res.error.userMessage) }
                }
            }
        }
    }
}
