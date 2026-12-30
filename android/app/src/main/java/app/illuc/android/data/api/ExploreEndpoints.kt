package app.illuc.android.data.api

import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.ExploreResponse
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

internal class ExploreEndpoints(
    private val http: ApiHttpTransport,
) {
    suspend fun getTripExplore(
        session: ActiveSession,
        tripId: String,
        date: String? = null,
        afterStopId: String? = null,
        beforeStopId: String? = null,
        rainy: Boolean = false,
    ): ApiResult<ExploreResponse> {
        val path = "/api/v1/trips/$tripId/explore"
        val parameters = buildMap {
            date?.let { put("date", it) }
            afterStopId?.let { put("afterStopId", it) }
            beforeStopId?.let { put("beforeStopId", it) }
            put("rainy", rainy.toString())
        }
        val url = "${session.serverUrl.trimEnd('/')}$path".toHttpUrl().newBuilder().apply {
            parameters.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        val request = http.authorizedRequest(session.serverUrl, session.token, path)
            .url(url)
            .get()
            .build()
        return http.execute(request, cancellable = true) { code, body, etag ->
            if (code in 200..299) {
                ApiResult.Success(http.json.decodeFromString<ExploreResponse>(body), etag)
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun setDismissal(
        session: ActiveSession,
        tripId: String,
        key: String,
        dismissed: Boolean,
    ): ApiResult<Unit> {
        val path = "/api/v1/trips/$tripId/explore/dismissal"
        val request = http.authorizedRequest(session.serverUrl, session.token, path)
            .put(http.jsonBody(http.json.encodeToString(ExploreDismissalRequest(key, dismissed))))
            .build()
        return http.execute(request, cancellable = true) { code, body, etag ->
            if (code in 200..299) ApiResult.Success(Unit, etag) else http.parseError(code, body)
        }
    }
}

@Serializable
data class ExploreDismissalRequest(
    val key: String,
    val dismissed: Boolean,
)
