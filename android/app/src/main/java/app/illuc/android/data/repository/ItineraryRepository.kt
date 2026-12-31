package app.illuc.android.data.repository

import app.illuc.android.data.model.PlannerRequest
import app.illuc.android.data.model.PlannerPreview
import app.illuc.android.data.model.ApplyPlannerRequest
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.CreateStopRequestDto
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.MoveStopRequestDto
import app.illuc.android.data.api.ReorderDayStopsRequestDto
import app.illuc.android.data.api.StopMutationResult
import app.illuc.android.data.api.UpdateStopPayload
import app.illuc.android.data.api.WriteDayRequestDto
import app.illuc.android.data.api.WriteTravelLegPreferenceRequestDto
import app.illuc.android.data.model.TripSnapshot
import java.time.Clock

internal class ItineraryRepository(
    private val apiClient: IllucApiClient,
    private val clock: Clock,
    private val sessions: RepositorySessions,
    private val tripCache: OfflineTripCache,
) {
    suspend fun previewPlan(tripId: String, request: PlannerRequest): ApiResult<PlannerPreview> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val result = apiClient.planner.preview(session, tripId, request)
        if (result is ApiResult.Failure) sessions.handleAuthFailureIfNeeded(session, result.error)
        return result
    }

    suspend fun applyPlan(tripId: String, request: ApplyPlannerRequest): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.planner.apply(session, tripId, request, now)) {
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

    suspend fun createStop(tripId: String, request: CreateStopRequestDto): ApiResult<StopMutationResult> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.createStop(session.serverUrl, session.token, tripId, request, now)) {
            is ApiResult.Success -> {
                tripCache.persistSingleSnapshot(session.namespaceKey, result.data.snapshot, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun updateStop(
        tripId: String,
        stopId: String,
        payload: UpdateStopPayload,
    ): ApiResult<StopMutationResult> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.updateStop(session.serverUrl, session.token, tripId, stopId, payload, now)) {
            is ApiResult.Success -> {
                tripCache.persistSingleSnapshot(session.namespaceKey, result.data.snapshot, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                sessions.handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun deleteStop(
        tripId: String,
        stopId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteStop(
                session.serverUrl,
                session.token,
                tripId,
                stopId,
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

    suspend fun moveStop(
        tripId: String,
        stopId: String,
        request: MoveStopRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.moveStop(session.serverUrl, session.token, tripId, stopId, request, now)) {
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

    suspend fun reorderDayStops(
        tripId: String,
        request: ReorderDayStopsRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.reorderDayStops(session.serverUrl, session.token, tripId, request, now)) {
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

    suspend fun upsertTravelLegPreference(
        tripId: String,
        request: WriteTravelLegPreferenceRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.upsertTravelLegPreference(session.serverUrl, session.token, tripId, request, now)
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

    suspend fun deleteTravelLegPreference(
        tripId: String,
        fromEndpoint: String,
        toEndpoint: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteTravelLegPreference(
                session.serverUrl,
                session.token,
                tripId,
                fromEndpoint,
                toEndpoint,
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

    suspend fun updateDay(
        tripId: String,
        date: String,
        request: WriteDayRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = sessions.requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.updateDay(session.serverUrl, session.token, tripId, date, request, now)) {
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
