package app.illuc.android.data.repository

import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.WriteBookingRequestDto
import app.illuc.android.data.api.WriteCollectionRequestDto
import app.illuc.android.data.api.WriteDayOriginRequest
import app.illuc.android.data.api.WriteStayRequest
import app.illuc.android.data.api.WriteTransportRequest
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.TripSnapshot
import java.time.Clock
import java.time.Instant

internal class TripContentRepository(
    private val apiClient: IllucApiClient,
    private val clock: Clock,
    private val sessions: RepositorySessions,
    private val tripCache: OfflineTripCache,
) {
    suspend fun createCollection(
        tripId: String,
        request: WriteCollectionRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.createCollection(session.serverUrl, session.token, tripId, request, now)) {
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

    suspend fun updateCollection(
        tripId: String,
        collectionId: String,
        request: WriteCollectionRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.updateCollection(session.serverUrl, session.token, tripId, collectionId, request, now)
        ) {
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

    suspend fun deleteCollection(
        tripId: String,
        collectionId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteCollection(
                session.serverUrl,
                session.token,
                tripId,
                collectionId,
                expectedRevision,
                now,
            )
        ) {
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

    suspend fun writeStay(tripId: String, stayId: String?, request: WriteStayRequest) =
        writeTripEvent { session, now -> apiClient.writeStay(session, tripId, stayId, request, now) }

    suspend fun writeTransport(tripId: String, transportId: String?, request: WriteTransportRequest) =
        writeTripEvent { session, now -> apiClient.writeTransport(session, tripId, transportId, request, now) }

    suspend fun writeDayOrigin(tripId: String, date: String, request: WriteDayOriginRequest) =
        writeTripEvent { session, now -> apiClient.writeDayOrigin(session, tripId, date, request, now) }

    suspend fun deleteTripEvent(tripId: String, collection: String, id: String, revision: Long) =
        writeTripEvent { session, now -> apiClient.deleteTripEvent(session, tripId, collection, id, revision, now) }

    private suspend fun writeTripEvent(block: suspend (ActiveSession, Instant) -> ApiResult<TripSnapshot>): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        val result = block(session, now)
        if (sessions.activeSession.value != session) return notSignedInFailure()
        when (result) {
            is ApiResult.Success -> tripCache.persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
            is ApiResult.Failure -> sessions.handleAuthFailureIfNeeded(session, result.error)
        }
        return result
    }

    suspend fun createBooking(
        tripId: String,
        request: WriteBookingRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.createBooking(session.serverUrl, session.token, tripId, request, now)) {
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

    suspend fun updateBooking(
        tripId: String,
        bookingId: String,
        request: WriteBookingRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.updateBooking(session.serverUrl, session.token, tripId, bookingId, request, now)
        ) {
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

    suspend fun deleteBooking(
        tripId: String,
        bookingId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteBooking(
                session.serverUrl,
                session.token,
                tripId,
                bookingId,
                expectedRevision,
                now,
            )
        ) {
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
}
