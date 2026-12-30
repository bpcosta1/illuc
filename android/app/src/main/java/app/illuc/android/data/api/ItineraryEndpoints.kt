package app.illuc.android.data.api

import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.TripSnapshot
import java.time.Instant
import okhttp3.HttpUrl.Companion.toHttpUrl

internal class ItineraryEndpoints(
    private val http: ApiHttpTransport,
) {
    suspend fun createStop(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: CreateStopRequestDto,
        now: Instant,
    ): ApiResult<StopMutationResult> {
        val payload = http.json.encodeToString(CreateStopRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/stops")
                .post(http.jsonBody(payload))
                .build(),
        ) { code, body, etag ->
            if (code == 201 || code == 200) {
                val dto = http.json.decodeFromString(StopMutationResponseDto.serializer(), body)
                ApiResult.Success(
                    StopMutationResult(
                        stop = dto.stop.toDomain(),
                        snapshot = dto.snapshot.toDomain(lastRefreshedAt = now),
                    ),
                    etag = etag,
                )
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun updateStop(
        serverUrl: String,
        token: String,
        tripId: String,
        stopId: String,
        payload: UpdateStopPayload,
        now: Instant,
    ): ApiResult<StopMutationResult> {
        val rawJson = payload.toJsonObject(http.json).toString()
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/stops/$stopId")
                .patch(http.jsonBody(rawJson))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = http.json.decodeFromString(StopMutationResponseDto.serializer(), body)
                ApiResult.Success(
                    StopMutationResult(
                        stop = dto.stop.toDomain(),
                        snapshot = dto.snapshot.toDomain(lastRefreshedAt = now),
                    ),
                    etag = etag,
                )
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun deleteStop(
        serverUrl: String,
        token: String,
        tripId: String,
        stopId: String,
        expectedRevision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> = http.execute(
        request = http.authorizedRequest(
            serverUrl,
            token,
            "/api/v1/trips/$tripId/stops/$stopId?expectedRevision=$expectedRevision",
        )
            .header("If-Match", "\"rev-$expectedRevision\"")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
            ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun moveStop(
        serverUrl: String,
        token: String,
        tripId: String,
        stopId: String,
        requestDto: MoveStopRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(MoveStopRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/stops/$stopId/move")
                .post(http.jsonBody(payload))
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

    suspend fun reorderDayStops(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: ReorderDayStopsRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(ReorderDayStopsRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/stops/reorder")
                .post(http.jsonBody(payload))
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

    suspend fun upsertTravelLegPreference(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: WriteTravelLegPreferenceRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(WriteTravelLegPreferenceRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/travel-legs")
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .put(http.jsonBody(payload))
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

    suspend fun deleteTravelLegPreference(
        serverUrl: String,
        token: String,
        tripId: String,
        fromEndpoint: String,
        toEndpoint: String,
        expectedRevision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val url = "${serverUrl.trimEnd('/')}/api/v1/trips/$tripId/travel-legs".toHttpUrl().newBuilder()
            .addQueryParameter("fromEndpoint", fromEndpoint)
            .addQueryParameter("toEndpoint", toEndpoint)
            .addQueryParameter("expectedRevision", expectedRevision.toString())
            .build()
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/travel-legs")
                .url(url)
                .header("If-Match", "\"rev-$expectedRevision\"")
                .delete()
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

    suspend fun updateDay(
        serverUrl: String,
        token: String,
        tripId: String,
        date: String,
        requestDto: WriteDayRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(WriteDayRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "days", date))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .put(http.jsonBody(payload))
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

    suspend fun writeStay(
        session: ActiveSession,
        tripId: String,
        stayId: String?,
        request: WriteStayRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> = writeTripEvent(
        session, tripCollectionPath(tripId, "stays", stayId), stayId == null, http.json.encodeToString(request), now,
    ) { http.json.decodeFromString<StayMutationResponse>(it).snapshot }

    suspend fun writeTransport(
        session: ActiveSession,
        tripId: String,
        transportId: String?,
        request: WriteTransportRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> = writeTripEvent(
        session, tripCollectionPath(tripId, "transports", transportId), transportId == null, http.json.encodeToString(request), now,
    ) { http.json.decodeFromString<TransportMutationResponse>(it).snapshot }

    suspend fun writeDayOrigin(
        session: ActiveSession,
        tripId: String,
        date: String,
        request: WriteDayOriginRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> = writeTripEvent(
        session, "${tripCollectionPath(tripId, "days", date)}/origin", false, http.json.encodeToString(request), now,
    ) { http.json.decodeFromString<TripSnapshotDto>(it) }

    private suspend fun writeTripEvent(
        session: ActiveSession,
        path: String,
        create: Boolean,
        payload: String,
        now: Instant,
        decode: (String) -> TripSnapshotDto,
    ): ApiResult<TripSnapshot> = http.execute(
        http.authorizedRequest(session.serverUrl, session.token, path)
            .method(if (create) "POST" else "PUT", http.jsonBody(payload))
            .build(),
    ) { code, body, etag ->
        if (code == 200 || code == 201) ApiResult.Success(decode(body).toDomain(now), etag = etag)
        else http.parseError(code, body)
    }

    suspend fun deleteTripEvent(
        session: ActiveSession,
        tripId: String,
        collection: String,
        id: String,
        revision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> = http.execute(
        http.authorizedRequest(session.serverUrl, session.token, "${tripCollectionPath(tripId, collection, id)}?expectedRevision=$revision")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) ApiResult.Success(http.json.decodeFromString<TripSnapshotDto>(body).toDomain(now), etag = etag)
        else http.parseError(code, body)
    }
}
