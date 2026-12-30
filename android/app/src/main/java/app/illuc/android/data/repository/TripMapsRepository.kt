package app.illuc.android.data.repository

import app.illuc.android.data.api.AddSavedPlace
import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.api.SaveRoute
import app.illuc.android.data.api.WriteSavedPlace
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.MapsConfigEntity
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.ExploreResponse
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.TripSnapshot
import java.time.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
internal class TripMapsRepository(
    private val apiClient: IllucApiClient,
    private val dao: IllucDao,
    private val clock: Clock,
    private val sessions: RepositorySessions,
    private val tripCache: OfflineTripCache,
    private val cacheMutex: Mutex,
    private val cacheJson: Json,
) {
    private val providerBackoff = MutableStateFlow<ProviderBackoff?>(null)

    fun observeMapsConfig(): Flow<MapsConfig?> = sessions.activeSession.flatMapLatest { session ->
        if (session == null) flowOf(null)
        else dao.observeMapsConfig(session.namespaceKey).map { row ->
            row?.let { cacheJson.decodeFromString<MapsConfig>(it.payload) }
        }
    }

    suspend fun refreshMapsConfig(): ApiResult<MapsConfig> = mapsCall { session ->
        apiClient.getMapsConfig(session).also { response ->
            cacheMutex.withLock {
                if (sessions.activeSession.value != session) return@withLock
                when (response) {
                    is ApiResult.Success -> dao.upsertMapsConfig(
                        MapsConfigEntity(session.namespaceKey, cacheJson.encodeToString(response.data)),
                    )
                    is ApiResult.Failure -> if (response.error is ApiError.NotFound) {
                        dao.deleteMapsConfig(session.namespaceKey)
                    }
                }
            }
        }
    }

    suspend fun lookupLocations(lookup: MapLookup, parameters: Map<String, String>) = providerCall {
        apiClient.lookupLocations(it, lookup, parameters)
    }

    suspend fun getTripExplore(
        tripId: String,
        date: String? = null,
        afterStopId: String? = null,
        beforeStopId: String? = null,
        rainy: Boolean = false,
    ): ApiResult<ExploreResponse> = mapsCall {
        apiClient.getTripExplore(it, tripId, date, afterStopId, beforeStopId, rainy)
    }

    suspend fun setTripExploreDismissal(tripId: String, key: String, dismissed: Boolean): ApiResult<Unit> = mapsCall {
        apiClient.setTripExploreDismissal(it, tripId, key, dismissed)
    }

    suspend fun getPlaceDetail(
        sourceId: String? = null,
        name: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
    ) = providerCall {
        apiClient.getPlaceDetail(it, sourceId = sourceId, name = name, latitude = latitude, longitude = longitude)
    }

    suspend fun calculateRoute(request: RouteRequest) = providerCall { apiClient.calculateRoute(it, request) }

    suspend fun writeSavedPlace(tripId: String, placeId: String?, request: WriteSavedPlace) =
        mapsWrite { apiClient.writeSavedPlace(it, tripId, placeId, request) }

    suspend fun addSavedPlace(tripId: String, placeId: String, request: AddSavedPlace) =
        mapsWrite { apiClient.addSavedPlaceToItinerary(it, tripId, placeId, request) }

    suspend fun saveMapRoute(tripId: String, request: SaveRoute) =
        mapsWrite(provider = true) { apiClient.saveRoute(it, tripId, request) }

    suspend fun deleteMapItem(tripId: String, itemId: String, revision: Long, route: Boolean) =
        mapsWrite { apiClient.deleteMapItem(it, tripId, itemId, revision, route) }

    private suspend fun <T> mapsCall(block: suspend (ActiveSession) -> ApiResult<T>): ApiResult<T> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val result = block(session)
        if (sessions.activeSession.value != session) return notSignedInFailure()
        if (result is ApiResult.Failure) sessions.handleAuthFailureIfNeeded(session, result.error)
        return result
    }

    private suspend fun <T> providerCall(block: suspend (ActiveSession) -> ApiResult<T>): ApiResult<T> =
        mapsCall { session -> withProviderBudget(session, block) }

    private suspend fun <T> withProviderBudget(
        session: ActiveSession,
        block: suspend (ActiveSession) -> ApiResult<T>,
    ): ApiResult<T> {
        val backoff = providerBackoff.value?.takeIf { it.namespace == session.namespaceKey }
        val remaining = backoff?.untilMillis?.minus(clock.millis()) ?: 0L
        if (remaining > 0) {
            val seconds = (remaining + 999) / 1000
            return ApiResult.Failure(ApiError.ServerError(
                429, "maps_rate_limited", "Map provider requests are paused. Try again in $seconds seconds.", seconds,
            ))
        }

        return block(session).also { result ->
            val error = (result as? ApiResult.Failure)?.error as? ApiError.ServerError
            val retry = error?.retryAfterSeconds
            if (retry != null && sessions.activeSession.value == session) {
                val next = ProviderBackoff(session.namespaceKey, clock.millis() + retry.coerceAtMost(86_400) * 1000)
                providerBackoff.update { old ->
                    if (old?.namespace == next.namespace && old.untilMillis > next.untilMillis) old else next
                }
            }
        }
    }

    private suspend fun mapsWrite(
        provider: Boolean = false,
        block: suspend (ActiveSession) -> ApiResult<TripSnapshot>,
    ): ApiResult<TripSnapshot> = mapsCall { session ->
        val startedAt = clock.millis()
        val result = if (provider) withProviderBudget(session, block) else block(session)
        if (result is ApiResult.Success) tripCache.persistSingleSnapshot(session.namespaceKey, result.data, startedAt)
        result
    }

    private data class ProviderBackoff(val namespace: String, val untilMillis: Long)
}
