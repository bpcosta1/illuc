package app.illuc.android.ui.state

import app.illuc.android.data.api.AddSavedPlace
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.api.ReorderDayStopsRequestDto
import app.illuc.android.data.api.SaveRoute
import app.illuc.android.data.api.WriteSavedPlace
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.repository.IllucRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TripMapsController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
) {
    private var mapsConfigRefresh: Job? = null

    fun cancelMapsConfigRefresh() {
        mapsConfigRefresh?.cancel()
    }

    fun refreshMapsConfig() {
        if (!uiState.value.isOnline || mapsConfigRefresh?.isActive == true) return
        val owner = uiState.value.activeSession?.namespaceKey ?: return
        mapsConfigRefresh = scope.launch {
            val result = repository.refreshMapsConfig()
            uiState.update {
                if (it.activeSession?.namespaceKey != owner) it
                else it.copy(mapsConfigError = (result as? ApiResult.Failure)?.error?.userMessage)
            }
        }
    }

    suspend fun mapLookup(type: MapLookup, parameters: Map<String, String>) = repository.lookupLocations(type, parameters)

    suspend fun mapPlaceDetail(
        sourceId: String? = null,
        name: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
    ) = repository.getPlaceDetail(sourceId = sourceId, name = name, latitude = latitude, longitude = longitude)

    suspend fun calculateMapRoute(request: RouteRequest) = repository.calculateRoute(request)

    suspend fun writeMapPlace(tripId: String, placeId: String?, request: WriteSavedPlace) =
        completeMapWrite { repository.writeSavedPlace(tripId, placeId, request) }

    suspend fun addMapPlace(tripId: String, placeId: String, request: AddSavedPlace) =
        completeMapWrite { repository.addSavedPlace(tripId, placeId, request) }

    suspend fun saveMapRoute(tripId: String, request: SaveRoute) =
        completeMapWrite { repository.saveMapRoute(tripId, request) }

    suspend fun deleteMapItem(tripId: String, id: String, revision: Long, route: Boolean) =
        completeMapWrite { repository.deleteMapItem(tripId, id, revision, route) }

    suspend fun applyMapOrder(tripId: String, request: ReorderDayStopsRequestDto) =
        completeMapWrite { repository.reorderDayStops(tripId, request) }

    private suspend fun <T> completeMapWrite(action: suspend () -> ApiResult<T>): ApiResult<T> =
        scope.async { action() }.await()
}
