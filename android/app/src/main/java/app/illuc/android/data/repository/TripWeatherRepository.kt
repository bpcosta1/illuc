package app.illuc.android.data.repository

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.TripWeatherResponseDto
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.TripWeatherEntity
import app.illuc.android.data.model.TripWeather
import java.time.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
internal class TripWeatherRepository(
    private val apiClient: IllucApiClient,
    private val dao: IllucDao,
    private val clock: Clock,
    private val sessions: RepositorySessions,
    private val cacheMutex: Mutex,
    private val cacheJson: Json,
) {
    fun observeTripWeather(tripId: String): Flow<TripWeather?> = sessions.activeSession.flatMapLatest { session ->
        if (session == null) {
            flowOf(null)
        } else {
            dao.observeTripWeather(session.namespaceKey, tripId).map { entity ->
                entity?.let(::decodeEntity)
            }
        }
    }

    suspend fun refreshTripWeather(tripId: String, force: Boolean = false): ApiResult<TripWeather> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val nowMillis = clock.millis()
        if (!force) {
            val cached = dao.getTripWeather(session.namespaceKey, tripId)
            if (cached != null &&
                nowMillis >= cached.fetchedAtEpochMillis &&
                nowMillis - cached.fetchedAtEpochMillis < WEATHER_FRESHNESS_WINDOW_MILLIS
            ) {
                decodeEntity(cached)?.let { return ApiResult.Success(it) }
            }
        }

        return when (val result = apiClient.getTripWeather(session.serverUrl, session.token, tripId)) {
            is ApiResult.Success -> {
                val persistedAtMillis = clock.millis()
                val dto = TripWeatherResponseDto.fromDomain(result.data)
                val payloadJson = cacheJson.encodeToString(TripWeatherResponseDto.serializer(), dto)
                val persisted = cacheMutex.withLock {
                    if (sessions.activeSession.value != session) return@withLock false
                    dao.upsertTripWeather(
                        TripWeatherEntity(
                            namespaceKey = session.namespaceKey,
                            tripId = tripId,
                            payloadJson = payloadJson,
                            fetchedAtEpochMillis = persistedAtMillis,
                        ),
                    )
                    true
                }
                if (!persisted) return notSignedInFailure()
                ApiResult.Success(result.data.copy(cachedAtEpochMillis = persistedAtMillis), result.etag)
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.NotFound || result.error is ApiError.Forbidden) {
                    cacheMutex.withLock {
                        if (sessions.activeSession.value == session) {
                            dao.deleteTripWeatherForTrip(session.namespaceKey, tripId)
                        }
                    }
                }
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    private fun decodeEntity(entity: TripWeatherEntity): TripWeather? = runCatching {
        cacheJson.decodeFromString(TripWeatherResponseDto.serializer(), entity.payloadJson)
            .toDomain(cachedAtEpochMillis = entity.fetchedAtEpochMillis)
    }.getOrNull()

    companion object {
        const val WEATHER_FRESHNESS_WINDOW_MILLIS = 3_600_000L
    }
}
