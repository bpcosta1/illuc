package app.illuc.android.data.api

import app.illuc.android.BuildConfig
import app.illuc.android.data.local.TicketFileValidator
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.CreatedTripInvitation
import app.illuc.android.data.model.HealthInfo
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.RouteResponse
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripMembersInfo
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.data.model.UserSummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class ApiError(open val userMessage: String) {
    data class ConnectionFailed(
        override val userMessage: String,
        val cause: Throwable? = null,
    ) : ApiError(userMessage)

    data class Unauthorized(
        val code: String,
        override val userMessage: String,
    ) : ApiError(userMessage)

    data class Forbidden(
        val code: String,
        override val userMessage: String,
    ) : ApiError(userMessage)

    data class Validation(
        override val userMessage: String,
        val fieldErrors: Map<String, String>,
    ) : ApiError(userMessage)

    data class StaleRevision(
        override val userMessage: String,
        val expectedRevision: Long?,
        val currentRevision: Long?,
    ) : ApiError(userMessage)

    data class NotFound(
        override val userMessage: String,
    ) : ApiError(userMessage)

    data class ServerError(
        val statusCode: Int,
        val code: String,
        override val userMessage: String,
        val retryAfterSeconds: Long? = null,
    ) : ApiError(userMessage)
}

sealed class ApiResult<out T> {
    data class Success<T>(val data: T, val etag: String? = null) : ApiResult<T>()
    data class Failure(val error: ApiError) : ApiResult<Nothing>()
}

sealed class TripFetchResult {
    data class Updated(val snapshot: TripSnapshot, val etag: String?) : TripFetchResult()
    data class NotModified(val etag: String?) : TripFetchResult()
}

data class StopMutationResult(
    val stop: ItineraryStop,
    val snapshot: TripSnapshot,
)

data class DownloadedTicketFile(
    val bytes: ByteArray,
    val mediaType: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DownloadedTicketFile) return false
        return mediaType == other.mediaType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * bytes.contentHashCode() + mediaType.hashCode()
}

class IllucApiClient(
    private val httpClient: OkHttpClient = defaultOkHttpClient(),
    private val json: Json = defaultJson(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val allowDebugLocalHttp: Boolean = BuildConfig.DEBUG,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun getHealth(serverUrl: String): ApiResult<HealthInfo> = execute(
        request = Request.Builder()
            .url("${serverUrl.trimEnd('/')}/health")
            .get()
            .build(),
    ) { code, body, _ ->
        when (code) {
            200, 503 -> {
                val dto = json.decodeFromString<HealthResponseDto>(body)
                ApiResult.Success(dto.toDomain())
            }
            else -> parseError(code, body)
        }
    }

    suspend fun getServerInfo(serverUrl: String): ApiResult<ServerInfo> = execute(
        request = Request.Builder()
            .url("${serverUrl.trimEnd('/')}/api/v1/info")
            .get()
            .build(),
    ) { code, body, _ ->
        if (code == 200) {
            val dto = json.decodeFromString<ServerInfoResponseDto>(body)
            ApiResult.Success(dto.toDomain())
        } else {
            parseError(code, body)
        }
    }

    suspend fun login(
        serverUrl: String,
        username: String,
        password: String,
        deviceName: String?,
    ): ApiResult<LoginResponseDto> {
        val payload = json.encodeToString(
            LoginRequestDto.serializer(),
            LoginRequestDto(
                username = username.trim(),
                password = password,
                deviceName = deviceName?.takeIf { it.isNotBlank() },
            ),
        )
        return execute(
            request = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/api/v1/auth/login")
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                ApiResult.Success(json.decodeFromString(LoginResponseDto.serializer(), body))
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun searchUsers(
        serverUrl: String,
        token: String,
        query: String? = null,
    ): ApiResult<List<UserSummary>> {
        val urlBuilder = "${serverUrl.trimEnd('/')}/api/v1/users".toHttpUrl().newBuilder()
        val trimmed = query?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            urlBuilder.addQueryParameter("q", trimmed)
        }
        return execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/users")
                .url(urlBuilder.build())
                .get()
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = json.decodeFromString(UserDirectoryResponseDto.serializer(), body)
                ApiResult.Success(dto.users.map { it.toDomain() })
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun listTripMembers(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<TripMembersInfo> = execute(
        request = authorizedRequest(serverUrl, token, savedPath(tripId, "members"))
            .get()
            .build(),
    ) { code, body, _ ->
        if (code == 200) {
            val dto = json.decodeFromString(TripMembersResponseDto.serializer(), body)
            ApiResult.Success(dto.toDomain())
        } else {
            parseError(code, body)
        }
    }

    suspend fun createTripInvitation(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: CreateTripInvitationRequestDto,
    ): ApiResult<CreatedTripInvitation> {
        val payload = json.encodeToString(CreateTripInvitationRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, savedPath(tripId, "invitations"))
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, _ ->
            if (code == 201 || code == 200) {
                val dto = json.decodeFromString(CreatedTripInvitationResponseDto.serializer(), body)
                ApiResult.Success(dto.toDomain())
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun revokeTripInvitation(
        serverUrl: String,
        token: String,
        tripId: String,
        invitationId: String,
    ): ApiResult<Unit> = execute(
        request = authorizedRequest(serverUrl, token, savedPath(tripId, "invitations", invitationId))
            .delete()
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            parseError(code, body)
        }
    }

    suspend fun updateTripMemberRole(
        serverUrl: String,
        token: String,
        tripId: String,
        userId: String,
        requestDto: UpdateTripMemberRequestDto,
    ): ApiResult<TripMember> {
        val payload = json.encodeToString(UpdateTripMemberRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, savedPath(tripId, "members", userId))
                .patch(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = json.decodeFromString(TripMemberDto.serializer(), body)
                ApiResult.Success(dto.toDomain())
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun removeTripMember(
        serverUrl: String,
        token: String,
        tripId: String,
        userId: String,
        revokeInvitations: Boolean = false,
    ): ApiResult<Unit> = execute(
        request = authorizedRequest(serverUrl, token, savedPath(tripId, "members", userId) + "?revokeInvitations=$revokeInvitations")
            .delete()
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            parseError(code, body)
        }
    }

    suspend fun transferTripOwnership(
        serverUrl: String,
        token: String,
        tripId: String,
        newOwnerUserId: String,
    ): ApiResult<TripMembersInfo> {
        val payload = json.encodeToString(
            TransferTripOwnershipRequestDto.serializer(),
            TransferTripOwnershipRequestDto(newOwnerUserId = newOwnerUserId),
        )
        return execute(
            request = authorizedRequest(serverUrl, token, savedPath(tripId, "transfer-ownership"))
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = json.decodeFromString(TripMembersResponseDto.serializer(), body)
                ApiResult.Success(dto.toDomain())
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun leaveTrip(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<Unit> = execute(
        request = authorizedRequest(serverUrl, token, savedPath(tripId, "leave"))
            .post("".toRequestBody(null))
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            parseError(code, body)
        }
    }

    suspend fun getCurrentSession(serverUrl: String, token: String): ApiResult<SessionInfo> =
        execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/auth/session")
                .get()
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = json.decodeFromString(SessionInfoDto.serializer(), body)
                ApiResult.Success(dto.toDomain())
            } else {
                parseError(code, body)
            }
        }

    suspend fun listSessions(serverUrl: String, token: String): ApiResult<List<SessionInfo>> =
        execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/auth/sessions")
                .get()
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = json.decodeFromString(SessionListResponseDto.serializer(), body)
                ApiResult.Success(dto.sessions.map { it.toDomain() })
            } else {
                parseError(code, body)
            }
        }

    suspend fun logout(serverUrl: String, token: String): ApiResult<Unit> = execute(
        request = authorizedRequest(serverUrl, token, "/api/v1/auth/logout")
            .post("".toRequestBody(null))
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            parseError(code, body)
        }
    }

    suspend fun revokeSession(
        serverUrl: String,
        token: String,
        sessionId: String,
    ): ApiResult<Unit> = execute(
        request = authorizedRequest(serverUrl, token, "/api/v1/auth/sessions/$sessionId")
            .delete()
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            parseError(code, body)
        }
    }

    suspend fun getAllTripsSnapshot(
        serverUrl: String,
        token: String,
        now: Instant = Instant.now(),
    ): ApiResult<List<TripSnapshot>> = execute(
        request = authorizedRequest(serverUrl, token, "/api/v1/snapshot")
            .get()
            .build(),
    ) { code, body, _ ->
        if (code == 200) {
            val dto = json.decodeFromString(AllTripsSnapshotResponseDto.serializer(), body)
            ApiResult.Success(dto.trips.map { it.toDomain(lastRefreshedAt = now) })
        } else {
            parseError(code, body)
        }
    }

    suspend fun listTrips(
        serverUrl: String,
        token: String,
        now: Instant = Instant.now(),
    ): ApiResult<List<TripSummary>> = execute(
        request = authorizedRequest(serverUrl, token, "/api/v1/trips")
            .get()
            .build(),
    ) { code, body, _ ->
        if (code == 200) {
            val dto = json.decodeFromString(TripListResponseDto.serializer(), body)
            ApiResult.Success(dto.trips.map { it.toDomain(lastRefreshedAt = now) })
        } else {
            parseError(code, body)
        }
    }

    suspend fun getTripSnapshot(
        serverUrl: String,
        token: String,
        tripId: String,
        ifNoneMatch: String? = null,
        now: Instant = Instant.now(),
    ): ApiResult<TripFetchResult> {
        val builder = authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId").get()
        if (!ifNoneMatch.isNullOrBlank()) {
            builder.header("If-None-Match", ifNoneMatch)
        }
        return execute(request = builder.build()) { code, body, etag ->
            when (code) {
                200 -> {
                    val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                    ApiResult.Success(
                        TripFetchResult.Updated(
                            snapshot = dto.toDomain(lastRefreshedAt = now),
                            etag = etag,
                        ),
                        etag = etag,
                    )
                }
                304 -> ApiResult.Success(TripFetchResult.NotModified(etag = etag), etag = etag)
                else -> parseError(code, body)
            }
        }
    }

    suspend fun createTrip(
        serverUrl: String,
        token: String,
        requestDto: CreateTripRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(CreateTripRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/trips")
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 201 || code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun updateTrip(
        serverUrl: String,
        token: String,
        tripId: String,
        payload: UpdateTripPayload,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val rawJson = payload.toJsonObject(json).toString()
        return execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId")
                .patch(rawJson.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun deleteTrip(
        serverUrl: String,
        token: String,
        tripId: String,
        expectedRevision: Long,
    ): ApiResult<Unit> = execute(
        request = authorizedRequest(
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
            parseError(code, body)
        }
    }

    suspend fun createStop(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: CreateStopRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<StopMutationResult> {
        val payload = json.encodeToString(CreateStopRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/stops")
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 201 || code == 200) {
                val dto = json.decodeFromString(StopMutationResponseDto.serializer(), body)
                ApiResult.Success(
                    StopMutationResult(
                        stop = dto.stop.toDomain(),
                        snapshot = dto.snapshot.toDomain(lastRefreshedAt = now),
                    ),
                    etag = etag,
                )
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun updateStop(
        serverUrl: String,
        token: String,
        tripId: String,
        stopId: String,
        payload: UpdateStopPayload,
        now: Instant = Instant.now(),
    ): ApiResult<StopMutationResult> {
        val rawJson = payload.toJsonObject(json).toString()
        return execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/stops/$stopId")
                .patch(rawJson.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(StopMutationResponseDto.serializer(), body)
                ApiResult.Success(
                    StopMutationResult(
                        stop = dto.stop.toDomain(),
                        snapshot = dto.snapshot.toDomain(lastRefreshedAt = now),
                    ),
                    etag = etag,
                )
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun deleteStop(
        serverUrl: String,
        token: String,
        tripId: String,
        stopId: String,
        expectedRevision: Long,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> = execute(
        request = authorizedRequest(
            serverUrl,
            token,
            "/api/v1/trips/$tripId/stops/$stopId?expectedRevision=$expectedRevision",
        )
            .header("If-Match", "\"rev-$expectedRevision\"")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
            ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
        } else {
            parseError(code, body)
        }
    }

    suspend fun moveStop(
        serverUrl: String,
        token: String,
        tripId: String,
        stopId: String,
        requestDto: MoveStopRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(MoveStopRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/stops/$stopId/move")
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun reorderDayStops(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: ReorderDayStopsRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(ReorderDayStopsRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/stops/reorder")
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun upsertTravelLegPreference(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: WriteTravelLegPreferenceRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(WriteTravelLegPreferenceRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/travel-legs")
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .put(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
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
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val url = "${serverUrl.trimEnd('/')}/api/v1/trips/$tripId/travel-legs".toHttpUrl().newBuilder()
            .addQueryParameter("fromEndpoint", fromEndpoint)
            .addQueryParameter("toEndpoint", toEndpoint)
            .addQueryParameter("expectedRevision", expectedRevision.toString())
            .build()
        return execute(
            request = authorizedRequest(serverUrl, token, "/api/v1/trips/$tripId/travel-legs")
                .url(url)
                .header("If-Match", "\"rev-$expectedRevision\"")
                .delete()
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun updateDay(
        serverUrl: String,
        token: String,
        tripId: String,
        date: String,
        requestDto: WriteDayRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(WriteDayRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, savedPath(tripId, "days", date))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .put(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun createCollection(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: WriteCollectionRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(WriteCollectionRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, savedPath(tripId, "collections"))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200 || code == 201) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun updateCollection(
        serverUrl: String,
        token: String,
        tripId: String,
        collectionId: String,
        requestDto: WriteCollectionRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(WriteCollectionRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, savedPath(tripId, "collections", collectionId))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .put(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun deleteCollection(
        serverUrl: String,
        token: String,
        tripId: String,
        collectionId: String,
        expectedRevision: Long,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> = execute(
        request = authorizedRequest(
            serverUrl,
            token,
            "${savedPath(tripId, "collections", collectionId)}?expectedRevision=$expectedRevision",
        )
            .header("If-Match", "\"rev-$expectedRevision\"")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
            ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
        } else {
            parseError(code, body)
        }
    }

    suspend fun writeStay(
        session: ActiveSession,
        tripId: String,
        stayId: String?,
        request: WriteStayRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> = writeTripEvent(
        session, savedPath(tripId, "stays", stayId), stayId == null, json.encodeToString(request), now,
    ) { json.decodeFromString<StayMutationResponse>(it).snapshot }

    suspend fun writeTransport(
        session: ActiveSession,
        tripId: String,
        transportId: String?,
        request: WriteTransportRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> = writeTripEvent(
        session, savedPath(tripId, "transports", transportId), transportId == null, json.encodeToString(request), now,
    ) { json.decodeFromString<TransportMutationResponse>(it).snapshot }

    suspend fun writeDayOrigin(
        session: ActiveSession,
        tripId: String,
        date: String,
        request: WriteDayOriginRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> = writeTripEvent(
        session, "${savedPath(tripId, "days", date)}/origin", false, json.encodeToString(request), now,
    ) { json.decodeFromString<TripSnapshotDto>(it) }

    private suspend fun writeTripEvent(
        session: ActiveSession,
        path: String,
        create: Boolean,
        payload: String,
        now: Instant,
        decode: (String) -> TripSnapshotDto,
    ): ApiResult<TripSnapshot> = execute(
        authorizedRequest(session.serverUrl, session.token, path)
            .method(if (create) "POST" else "PUT", payload.toRequestBody(jsonMediaType))
            .build(),
    ) { code, body, etag ->
        if (code == 200 || code == 201) ApiResult.Success(decode(body).toDomain(now), etag = etag)
        else parseError(code, body)
    }

    suspend fun deleteTripEvent(
        session: ActiveSession,
        tripId: String,
        collection: String,
        id: String,
        revision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> = execute(
        authorizedRequest(session.serverUrl, session.token, "${savedPath(tripId, collection, id)}?expectedRevision=$revision")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) ApiResult.Success(json.decodeFromString<TripSnapshotDto>(body).toDomain(now), etag = etag)
        else parseError(code, body)
    }

    suspend fun createBooking(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: WriteBookingRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(WriteBookingRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, savedPath(tripId, "bookings"))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200 || code == 201) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun updateBooking(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String,
        requestDto: WriteBookingRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(WriteBookingRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, savedPath(tripId, "bookings", bookingId))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .put(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun deleteBooking(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String,
        expectedRevision: Long,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> = execute(
        request = authorizedRequest(
            serverUrl,
            token,
            "${savedPath(tripId, "bookings", bookingId)}?expectedRevision=$expectedRevision",
        )
            .header("If-Match", "\"rev-$expectedRevision\"")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
            ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
        } else {
            parseError(code, body)
        }
    }

    suspend fun listTickets(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<List<Ticket>> = execute(
        request = authorizedRequest(serverUrl, token, savedPath(tripId, "tickets"))
            .header("Cache-Control", "no-store")
            .get()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = json.decodeFromString(TicketListResponseDto.serializer(), body)
            ApiResult.Success(dto.tickets.map { it.toDomain() }, etag = etag)
        } else {
            parseError(code, body)
        }
    }

    suspend fun createTicket(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String?,
        requestDto: WriteTicketRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(WriteTicketRequestDto.serializer(), requestDto)
        val path = if (bookingId == null) savedPath(tripId, "tickets") else "${savedPath(tripId, "bookings", bookingId)}/tickets"
        return execute(
            request = authorizedRequest(serverUrl, token, path)
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .post(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200 || code == 201) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun updateTicket(
        serverUrl: String,
        token: String,
        tripId: String,
        ticketId: String,
        requestDto: WriteTicketRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> {
        val payload = json.encodeToString(WriteTicketRequestDto.serializer(), requestDto)
        return execute(
            request = authorizedRequest(serverUrl, token, savedPath(tripId, "tickets", ticketId))
                .header("If-Match", "\"rev-${requestDto.expectedRevision}\"")
                .put(payload.toRequestBody(jsonMediaType))
                .build(),
        ) { code, body, etag ->
            if (code == 200) {
                val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
                ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
            } else {
                parseError(code, body)
            }
        }
    }

    suspend fun deleteTicket(
        serverUrl: String,
        token: String,
        tripId: String,
        ticketId: String,
        expectedRevision: Long,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> = execute(
        request = authorizedRequest(
            serverUrl,
            token,
            "${savedPath(tripId, "tickets", ticketId)}?expectedRevision=$expectedRevision",
        )
            .header("If-Match", "\"rev-$expectedRevision\"")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
            ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
        } else {
            parseError(code, body)
        }
    }

    suspend fun archiveUnavailableTickets(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String,
        revision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> = execute(
        request = authorizedRequest(serverUrl, token, "${savedPath(tripId, "bookings", bookingId)}/tickets/unavailable?expectedRevision=$revision")
            .delete()
            .build(),
    ) { code, body, etag ->
        if (code == 200) {
            val dto = json.decodeFromString(TripSnapshotDto.serializer(), body)
            ApiResult.Success(dto.toDomain(lastRefreshedAt = now), etag = etag)
        } else {
            parseError(code, body)
        }
    }

    suspend fun downloadTicketFile(
        serverUrl: String,
        token: String,
        tripId: String,
        ticketId: String,
    ): ApiResult<DownloadedTicketFile> = withContext(ioDispatcher) {
        val path = "${savedPath(tripId, "tickets", ticketId)}/file"
        val request = Request.Builder()
            .url("${serverUrl.trimEnd('/')}$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/pdf, image/jpeg, image/png")
            .header("Cache-Control", "no-store")
            .get()
            .build()
        val scheme = request.url.scheme.lowercase()
        if (scheme != "https" && !(scheme == "http" && ServerUrlNormalizer.isCleartextPermitted(request.url.host, allowDebugLocalHttp))) {
            val message = if (allowDebugLocalHttp) {
                "Refused insecure HTTP request to ${request.url.host}. Use https:// (debug builds allow http:// only for localhost, 127.0.0.1, [::1], or 10.0.2.2)."
            } else {
                "Server URL must use https:// so credentials are not sent in plaintext."
            }
            return@withContext ApiResult.Failure(ApiError.ConnectionFailed(message))
        }
        try {
            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                if (code != 200) {
                    val errorBody = try {
                        response.body.string()
                    } catch (_: Exception) {
                        ""
                    }
                    return@withContext parseError(code, errorBody)
                }
                val declaredType = response.header("Content-Type")
                val normalizedType = TicketFileValidator.normalizeMediaType(declaredType)
                    ?: return@withContext ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = code,
                            code = "unsupported_ticket_media_type",
                            userMessage = "Ticket file has an unsupported format. Only PDF, JPEG, and PNG files are allowed.",
                        ),
                    )
                val contentLength = response.body.contentLength()
                if (contentLength > TicketFileValidator.MAX_TICKET_FILE_BYTES) {
                    return@withContext ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = code,
                            code = "ticket_too_large",
                            userMessage = "Ticket file exceeds the 8 MiB safety limit.",
                        ),
                    )
                }
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                response.body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > TicketFileValidator.MAX_TICKET_FILE_BYTES) {
                            return@withContext ApiResult.Failure(
                                ApiError.ServerError(
                                    statusCode = code,
                                    code = "ticket_too_large",
                                    userMessage = "Ticket file exceeds the 8 MiB safety limit.",
                                ),
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
                val bytes = output.toByteArray()
                val verifiedType = TicketFileValidator.validateBytes(bytes, normalizedType)
                    ?: return@withContext ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = code,
                            code = "invalid_ticket_file",
                            userMessage = "Downloaded ticket file failed format verification.",
                        ),
                    )
                ApiResult.Success(DownloadedTicketFile(bytes = bytes, mediaType = verifiedType))
            }
        } catch (e: UnknownHostException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Could not reach server. Check the URL and your network connection.", e))
        } catch (e: ConnectException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Connection refused by server. Verify the server is running and reachable.", e))
        } catch (e: SocketTimeoutException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Server timed out while downloading ticket.", e))
        } catch (e: SSLException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Secure HTTPS connection failed while downloading ticket.", e))
        } catch (e: IOException) {
            ApiResult.Failure(ApiError.ConnectionFailed("Network error while downloading ticket.", e))
        }
    }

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
        sourceId: String? = null,
        name: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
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
        mapsRequest(session, "/api/v1/routes", method = "POST", payload = json.encodeToString(request))

    suspend fun writeSavedPlace(
        session: ActiveSession,
        tripId: String,
        placeId: String?,
        request: WriteSavedPlace,
    ): ApiResult<TripSnapshot> = mapsMutation(
        session,
        path = savedPath(tripId, "saved-places", placeId),
        method = if (placeId == null) "POST" else "PUT",
        payload = json.encodeToString(request),
    )

    suspend fun addSavedPlaceToItinerary(
        session: ActiveSession,
        tripId: String,
        placeId: String,
        request: AddSavedPlace,
    ): ApiResult<TripSnapshot> = mapsMutation(
        session,
        path = "${savedPath(tripId, "saved-places", placeId)}/add-to-itinerary",
        method = "POST",
        payload = json.encodeToString(request),
    )

    suspend fun saveRoute(session: ActiveSession, tripId: String, request: SaveRoute): ApiResult<TripSnapshot> =
        mapsMutation(session, savedPath(tripId, "saved-routes"), "POST", json.encodeToString(request))

    suspend fun deleteMapItem(
        session: ActiveSession,
        tripId: String,
        itemId: String,
        revision: Long,
        route: Boolean,
    ): ApiResult<TripSnapshot> = when (
        val response = mapsRequest<TripSnapshotDto>(
            session,
            path = savedPath(tripId, if (route) "saved-routes" else "saved-places", itemId),
            parameters = mapOf("expectedRevision" to revision.toString()),
            method = "DELETE",
        )
    ) {
        is ApiResult.Success -> ApiResult.Success(response.data.toDomain(), response.etag)
        is ApiResult.Failure -> response
    }

    private fun savedPath(tripId: String, collection: String, itemId: String? = null): String {
        // IDs come from snapshots. Encode them as path segments even if a server sends a malformed ID.
        val path = "https://placeholder.invalid/api/v1/trips".toHttpUrl().newBuilder()
            .addPathSegment(tripId)
            .addPathSegment(collection)
        itemId?.let(path::addPathSegment)
        return path.build().encodedPath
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
        val request = authorizedRequest(session.serverUrl, session.token, path)
            .url(url)
            .method(method, payload?.toRequestBody(jsonMediaType))
            .build()
        return execute(request, cancellable = true) { code, body, etag ->
            if (code in 200..299) ApiResult.Success(json.decodeFromString<T>(body), etag)
            else parseError(code, body)
        }
    }

    private fun authorizedRequest(
        serverUrl: String,
        token: String,
        path: String,
    ): Request.Builder = Request.Builder()
        .url("${serverUrl.trimEnd('/')}$path")
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")

    private suspend fun <T> execute(
        request: Request,
        cancellable: Boolean = false,
        parser: (code: Int, body: String, etag: String?) -> ApiResult<T>,
    ): ApiResult<T> = withContext(ioDispatcher) {
        val scheme = request.url.scheme.lowercase()
        if (scheme != "https" && !(scheme == "http" && ServerUrlNormalizer.isCleartextPermitted(request.url.host, allowDebugLocalHttp))) {
            val message = if (allowDebugLocalHttp) {
                "Refused insecure HTTP request to ${request.url.host}. Use https:// (debug builds allow http:// only for localhost, 127.0.0.1, [::1], or 10.0.2.2)."
            } else {
                "Server URL must use https:// so credentials are not sent in plaintext."
            }
            return@withContext ApiResult.Failure(ApiError.ConnectionFailed(message))
        }
        try {
            val response = if (cancellable) awaitResponse(request) else httpClient.newCall(request).execute().use(::readResponse)
            with(response) {
                try {
                    val result = parser(code, body, etag)
                    val error = (result as? ApiResult.Failure)?.error as? ApiError.ServerError
                    val retry = retryAfter?.toLongOrNull()?.takeIf { it > 0 }
                    if (code == 429 && error != null && retry != null) {
                        ApiResult.Failure(error.copy(
                            retryAfterSeconds = retry,
                            userMessage = "${error.userMessage} Try again in $retry seconds.",
                        ))
                    } else result
                } catch (_: Exception) {
                    ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = response.code,
                            code = "unexpected_response",
                            userMessage = "Unexpected response from server (HTTP ${response.code}). Verify the server URL points to an Illuc instance.",
                        ),
                    )
                }
            }
        } catch (e: UnknownHostException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Could not reach server. Check the URL and your network connection.",
                    e,
                ),
            )
        } catch (e: ConnectException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Connection refused by server. Verify the server is running and reachable.",
                    e,
                ),
            )
        } catch (e: SocketTimeoutException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Server timed out. Check your connection and try again.",
                    e,
                ),
            )
        } catch (e: SSLException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Secure HTTPS connection failed. Verify the server's TLS certificate and try again.",
                    e,
                ),
            )
        } catch (e: IOException) {
            ApiResult.Failure(
                ApiError.ConnectionFailed(
                    "Network error while contacting server. Saved itineraries remain available offline.",
                    e,
                ),
            )
        }
    }

    private suspend fun awaitResponse(request: Request): HttpReply = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val reply = try {
                        readResponse(it)
                    } catch (e: IOException) {
                        continuation.resumeWithException(e)
                        return
                    }
                    continuation.resume(reply)
                }
            }
        })
    }

    private fun readResponse(response: Response) = HttpReply(
        response.code, response.body.string(), response.header("ETag"), response.header("Retry-After"),
    )

    private data class HttpReply(val code: Int, val body: String, val etag: String?, val retryAfter: String?)

    private fun parseError(code: Int, body: String): ApiResult.Failure {
        val parsed = try {
            if (body.isNotBlank()) json.decodeFromString<ApiErrorResponseDto>(body) else null
        } catch (_: Exception) {
            null
        }

        val error: ApiError = when (code) {
            401 -> ApiError.Unauthorized(
                code = parsed?.code ?: "unauthorized",
                userMessage = parsed?.message ?: "Authentication failed.",
            )
            403 -> ApiError.Forbidden(
                code = parsed?.code ?: "forbidden",
                userMessage = parsed?.message ?: "You do not have permission to perform this action.",
            )
            400 -> ApiError.Validation(
                userMessage = parsed?.message ?: "Please check the highlighted fields.",
                fieldErrors = parsed?.fields.orEmpty().associate { it.field to it.message },
            )
            404 -> ApiError.NotFound(
                userMessage = parsed?.message ?: "The requested item was not found on the server.",
            )
            409 -> if (
                parsed?.code == "stale_revision" ||
                parsed?.expectedRevision != null ||
                parsed?.currentRevision != null
            ) {
                ApiError.StaleRevision(
                    userMessage = parsed.message,
                    expectedRevision = parsed.expectedRevision,
                    currentRevision = parsed.currentRevision,
                )
            } else {
                ApiError.ServerError(
                    statusCode = code,
                    code = parsed?.code ?: "conflict",
                    userMessage = parsed?.message ?: "That action conflicts with the current server state.",
                )
            }
            else -> ApiError.ServerError(
                statusCode = code,
                code = parsed?.code ?: "http_$code",
                userMessage = parsed?.message ?: "Server returned HTTP $code.",
            )
        }
        return ApiResult.Failure(error)
    }

    companion object {
        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()

        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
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
