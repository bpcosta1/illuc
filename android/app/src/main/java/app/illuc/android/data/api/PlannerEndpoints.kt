package app.illuc.android.data.api

import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.ApplyPlannerRequest
import app.illuc.android.data.model.PlannerPreview
import app.illuc.android.data.model.PlannerRequest
import app.illuc.android.data.model.TripSnapshot
import java.time.Instant

internal class PlannerEndpoints(private val http: ApiHttpTransport) {
    suspend fun preview(
        session: ActiveSession,
        tripId: String,
        request: PlannerRequest,
    ): ApiResult<PlannerPreview> = http.execute(
        request = http.authorizedRequest(session.serverUrl, session.token, "/api/v1/trips/$tripId/planner/preview")
            .post(http.jsonBody(http.json.encodeToString(request)))
            .build(),
        cancellable = true,
    ) { code, body, etag ->
        if (code == 200) ApiResult.Success(http.json.decodeFromString<PlannerPreview>(body), etag)
        else http.parseError(code, body)
    }

    suspend fun apply(
        session: ActiveSession,
        tripId: String,
        request: ApplyPlannerRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> = http.execute(
        request = http.authorizedRequest(session.serverUrl, session.token, "/api/v1/trips/$tripId/planner/apply")
            .header("If-Match", "\"rev-${request.expectedRevision}\"")
            .post(http.jsonBody(http.json.encodeToString(request)))
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val snapshot = http.json.decodeFromString<TripSnapshotDto>(body).toDomain(lastRefreshedAt = now)
            ApiResult.Success(snapshot, etag)
        } else http.parseError(code, body)
    }
}
