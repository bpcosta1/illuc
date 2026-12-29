package app.illuc.android.data.repository

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.CreateTripRequestDto
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.api.UpdateTripPayload
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.SyncMetadataEntity
import app.illuc.android.data.model.TripSnapshot
import java.time.Clock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class TripSyncRepository(
    private val apiClient: IllucApiClient,
    private val dao: IllucDao,
    private val clock: Clock,
    private val sessions: RepositorySessions,
    private val tripCache: OfflineTripCache,
    private val cacheMutex: Mutex,
    private val tickets: PrivateTicketRepository,
) {
    suspend fun refreshAllTrips(): ApiResult<List<TripSnapshot>> {
        val session = sessions.requireSession() ?: return ApiResult.Failure(
            ApiError.Unauthorized("not_signed_in", "Sign in to sync trips."),
        )
        val now = clock.instant()
        return when (val result = apiClient.getAllTripsSnapshot(session.serverUrl, session.token, now)) {
            is ApiResult.Success -> {
                tripCache.persistAllSnapshots(session.namespaceKey, result.data, now.toEpochMilli())
                for (id in dao.getTripsWithPrivateTickets(session.namespaceKey)) {
                    if (sessions.activeSession.value != session) break
                    tickets.refreshTripTickets(id)
                }
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun refreshTrip(tripId: String, forceFullFetch: Boolean = false): ApiResult<TripFetchResult> {
        val session = sessions.requireSession() ?: return ApiResult.Failure(
            ApiError.Unauthorized("not_signed_in", "Sign in to refresh this trip."),
        )
        val cached = dao.getTrip(session.namespaceKey, tripId)
        // After a cache upgrade or membership update, refresh without an ETag to backfill newly supported fields.
        val ifNoneMatch = if (forceFullFetch) null else cached?.takeIf { it.mapsSynced }?.let { "\"rev-${it.revision}\"" }
        val now = clock.instant()

        return when (
            val result = apiClient.getTripSnapshot(
                serverUrl = session.serverUrl,
                token = session.token,
                tripId = tripId,
                ifNoneMatch = ifNoneMatch,
                now = now,
            )
        ) {
            is ApiResult.Success -> {
                when (val payload = result.data) {
                    is TripFetchResult.Updated -> {
                        tripCache.persistSingleSnapshot(session.namespaceKey, payload.snapshot, now.toEpochMilli())
                    }
                    is TripFetchResult.NotModified -> cacheMutex.withLock {
                        if (sessions.activeSession.value != session) return@withLock
                        dao.touchTripRefreshedAt(session.namespaceKey, tripId, now.toEpochMilli())
                        dao.upsertSyncMetadata(
                            SyncMetadataEntity(
                                namespaceKey = session.namespaceKey,
                                lastRefreshedAtEpochMillis = now.toEpochMilli(),
                            ),
                        )
                    }
                }
                if (sessions.activeSession.value == session && dao.getPrivateTickets(session.namespaceKey, tripId).isNotEmpty()) {
                    tickets.refreshTripTickets(tripId)
                }
                result
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.NotFound || result.error is ApiError.Forbidden) {
                    tripCache.purgeTrip(session, tripId)
                }
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun createTrip(request: CreateTripRequestDto): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.createTrip(session.serverUrl, session.token, request, now)) {
            is ApiResult.Success -> {
                tripCache.persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun updateTrip(tripId: String, payload: UpdateTripPayload): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.updateTrip(session.serverUrl, session.token, tripId, payload, now)) {
            is ApiResult.Success -> {
                tripCache.persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun deleteTrip(tripId: String, expectedRevision: Long): ApiResult<Unit> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.deleteTrip(session.serverUrl, session.token, tripId, expectedRevision)) {
            is ApiResult.Success -> {
                tripCache.purgeTrip(session, tripId)
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }
}
