package app.illuc.android.data.api

import app.illuc.android.data.model.TripSnapshot
import java.time.Instant

internal class TripContentEndpoints(
    private val http: ApiHttpTransport,
) {
    suspend fun createCollection(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: WriteCollectionRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(WriteCollectionRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "collections"))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .post(http.jsonBody(payload))
                .build(),
        ) { code, body, etag ->
            if (code == 200 || code == 201) {
                val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun updateCollection(
        serverUrl: String,
        token: String,
        tripId: String,
        collectionId: String,
        requestDto: WriteCollectionRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(WriteCollectionRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "collections", collectionId))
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

    suspend fun deleteCollection(
        serverUrl: String,
        token: String,
        tripId: String,
        collectionId: String,
        expectedRevision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> = http.execute(
        request = http.authorizedRequest(
            serverUrl,
            token,
            "${tripCollectionPath(tripId, "collections", collectionId)}?expectedRevision=$expectedRevision",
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

    suspend fun createBooking(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: WriteBookingRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(WriteBookingRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "bookings"))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .post(http.jsonBody(payload))
                .build(),
        ) { code, body, etag ->
            if (code == 200 || code == 201) {
                val dto = http.json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun updateBooking(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String,
        requestDto: WriteBookingRequestDto,
        now: Instant,
    ): ApiResult<TripSnapshot> {
        val payload = http.json.encodeToString(WriteBookingRequestDto.serializer(), requestDto)
        return http.execute(
            request = http.authorizedRequest(serverUrl, token, tripCollectionPath(tripId, "bookings", bookingId))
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

    suspend fun deleteBooking(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String,
        expectedRevision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> = http.execute(
        request = http.authorizedRequest(
            serverUrl,
            token,
            "${tripCollectionPath(tripId, "bookings", bookingId)}?expectedRevision=$expectedRevision",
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
}
