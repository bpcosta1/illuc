package app.illuc.android.data.api

import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import java.time.Instant

internal class TripEndpoints(
    private val http: ApiHttpTransport,
) {
    suspend fun getAllTripsSnapshot(
        serverUrl: String,
        token: String,
        now: Instant,
    ): ApiResult<List<TripSnapshot>> = http.execute(
        request = http.authorizedRequest(serverUrl, token, "/api/v1/snapshot")
            .get()
            .build(),
    ) { code, body, _ ->
        if (code == 200) {
            val dto = http.json.decodeFromString(AllTripsSnapshotResponseDto.serializer(), body)
            ApiResult.Success(dto.trips.map { it.toDomain(lastRefreshedAt = now) })
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun listTrips(
        serverUrl: String,
        token: String,
        now: Instant,
    ): ApiResult<List<TripSummary>> = http.execute(
        request = http.authorizedRequest(serverUrl, token, "/api/v1/trips")
            .get()
            .build(),
    ) { code, body, _ ->
        if (code == 200) {
            val dto = http.json.decodeFromString(TripListResponseDto.serializer(), body)
            ApiResult.Success(dto.trips.map { it.toDomain(lastRefreshedAt = now) })
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun getTripSnapshot(
        serverUrl: String,
        token: String,
        tripId: String,
        ifNoneMatch: String?,
        now: Instant,
    ): ApiResult<TripFetchResult> {
        val builder = http.authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId").get()
        if (!ifNoneMatch.isNullOrBlank()) {
            builder.header("If-None-Match", ifNoneMatch)
        }
        return http.execute(request = builder.build()) { code, body, etag ->
            when (code) {
                200 -> {
                    val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
                    ApiResult.Success(
                        TripFetchResult.Updated(
                            snapshot = dto.toDomain(lastRefreshedAt = now),
                            etag = etag,
                        ),
                        etag = etag,
                    )
                }
                304 -> ApiResult.Success(TripFetchResult.NotModified(etag = etag), etag = etag)
                else -> http.parseError(code, body)
            }
        }
    }

    suspend fun createTrip(
        serverUrl: String,
        token: String,
        requestDto: CreateTripRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(CreateTripRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/trips")
                .post(http.jsonBody(payload))
                .build(),
        ) { code, body, etag ->
            if (code == 201 || code == 200) {
                val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun updateTrip(
        serverUrl: String,
        token: String,
        tripId: String,
        payload: UpdateTripPayload,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val rawJson = payload.toJsonObject(http.json).toString()
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId")
                .patch(http.jsonBody(rawJson))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun deleteTrip(
        serverUrl: String,
        token: String,
        tripId: String,
        expectedRevision: Long,
    ): ApiResult<Unit> = http.execute(
        request = http.authorizedRequest(
            serverUrl,
            token,
            "/api/v1/trips/$tripId?expectedRevision=$expectedRevision",
        )
            .header("If-Match", "\"rev-$expectedRevision\"")
            .delete()
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            http.parseError(code, body)
        }
    }
}
