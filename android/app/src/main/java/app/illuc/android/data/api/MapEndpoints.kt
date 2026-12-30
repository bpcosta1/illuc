package app.illuc.android.data.api

import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.RouteResponse
import app.illuc.android.data.model.TripSnapshot
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

internal class MapEndpoints(
    private val http: ApiHttpTransport,
) {
    suspend fun getMapsConfig(session: ActiveSession): ApiResult<MapsConfig> =
        mapsRequest(session, "/api/v1/maps/config")

    suspend fun lookupLocations(
        session: ActiveSession,
        lookup: MapLookup,
        parameters: Map<String, String>,
    ): ApiResult<List<PlaceLocation>> = when (
        val response = mapsRequest<LocationResults>(session, lookup.path, parameters)
    ) {
        is ApiResult.Success -> ApiResult.Success(response.data.results, response.etag)
        is ApiResult.Failure -> response
    }

    suspend fun getPlaceDetail(
        session: ActiveSession,
        sourceId: String?,
        name: String?,
        latitude: Double?,
        longitude: Double?,
    ): ApiResult<PlaceLocation> {
        val params = buildMap {
            sourceId?.takeIf(String::isNotBlank)?.let { put("sourceId", it) }
            if (sourceId.isNullOrBlank()) {
                name?.takeIf(String::isNotBlank)?.let { put("name", it) }
                if (latitude != null && longitude != null) {
                    put("latitude", latitude.toString())
                    put("longitude", longitude.toString())
                }
            }
        }
        return mapsRequest(session, "/api/v1/maps/places/detail", params)
    }

    suspend fun calculateRoute(session: ActiveSession, request: RouteRequest): ApiResult<RouteResponse> =
        mapsRequest(session, "/api/v1/routes", method = "POST", payload = http.json.encodeToString(request))

    suspend fun writeSavedPlace(
        session: ActiveSession,
        tripId: String,
        placeId: String?,
        request: WriteSavedPlace,
    ): ApiResult<TripSnapshot> = mapsMutation(
        session,
        path = tripCollectionPath(tripId, "saved-places", placeId),
        method = if (placeId == null) "POST" else "PUT",
        payload = http.json.encodeToString(request),
    )

    suspend fun addSavedPlaceToItinerary(
        session: ActiveSession,
        tripId: String,
        placeId: String,
        request: AddSavedPlace,
    ): ApiResult<TripSnapshot> = mapsMutation(
        session,
        path = "${tripCollectionPath(tripId, "saved-places", placeId)}/add-to-itinerary",
        method = "POST",
        payload = http.json.encodeToString(request),
    )

    suspend fun saveRoute(session: ActiveSession, tripId: String, request: SaveRoute): ApiResult<TripSnapshot> =
        mapsMutation(session, tripCollectionPath(tripId, "saved-routes"), "POST", http.json.encodeToString(request))

    suspend fun deleteMapItem(
        session: ActiveSession,
        tripId: String,
        itemId: String,
        revision: Long,
        route: Boolean,
    ): ApiResult<TripSnapshot> = when (
        val response = mapsRequest<TripSnapshotDto>(
            session,
            path = tripCollectionPath(tripId, if (route) "saved-routes" else "saved-places", itemId),
            parameters = mapOf("expectedRevision" to revision.toString()),
            method = "DELETE",
        )
    ) {
        is ApiResult.Success -> ApiResult.Success(response.data.toDomain(), response.etag)
        is ApiResult.Failure -> response
    }

    private suspend fun mapsMutation(
        session: ActiveSession,
        path: String,
        method: String,
        payload: String,
    ): ApiResult<TripSnapshot> = when (
        val response = mapsRequest<MapSnapshotMutation>(session, path, method = method, payload = payload)
    ) {
        is ApiResult.Success -> ApiResult.Success(response.data.snapshot.toDomain(), response.etag)
        is ApiResult.Failure -> response
    }

    private suspend inline fun <reified T> mapsRequest(
        session: ActiveSession,
        path: String,
        parameters: Map<String, String> = emptyMap(),
        method: String = "GET",
        payload: String? = null,
    ): ApiResult<T> {
        val url = "${session.serverUrl.trimEnd('/')}$path".toHttpUrl().newBuilder().apply {
            parameters.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        val request = http.authorizedRequest(session.serverUrl, session.token, path)
            .url(url)
            .method(method, payload?.let(http::jsonBody))
            .build()
        return http.execute(request, cancellable = true) { code, body, etag ->
            if (code in 200..299) ApiResult.Success(http.json.decodeFromString<T>(body), etag)
            else http.parseError(code, body)
        }
    }
}

enum class MapLookup(val path: String) {
    AUTOCOMPLETE("/api/v1/maps/autocomplete"),
    GEOCODE("/api/v1/maps/geocode"),
    REVERSE("/api/v1/maps/reverse"),
    EXPLORE("/api/v1/maps/places"),
}

@Serializable
private data class LocationResults(val results: List<PlaceLocation>)

@Serializable
private data class MapSnapshotMutation(val snapshot: TripSnapshotDto)

@Serializable
data class WriteSavedPlace(val expectedRevision: Long, val location: PlaceLocation, val notes: String? = null)

@Serializable
data class AddSavedPlace(
    val expectedRevision: Long,
    val dayDate: String,
    val category: String? = null,
    val copyNotes: Boolean = false,
    val position: Int? = null,
)

@Serializable
data class SaveRoute(val name: String, val expectedRevision: Long, val route: RouteRequest)
