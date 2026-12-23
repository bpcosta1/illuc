package app.illuc.android.data.api

import app.illuc.android.BuildConfig
import app.illuc.android.data.model.HealthInfo
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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

sealed class ApiError(open val userMessage: String) {
    data class ConnectionFailed(
        override val userMessage: String,
        val cause: Throwable? = null,
    ) : ApiError(userMessage)

    data class Unauthorized(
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
        password: String,
        deviceName: String?,
    ): ApiResult<LoginResponseDto> {
        val payload = json.encodeToString(
            LoginRequestDto.serializer(),
            LoginRequestDto(password = password, deviceName = deviceName?.takeIf { it.isNotBlank() }),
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
        val rawJson = payload.toJsonObject().toString()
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
            httpClient.newCall(request).execute().use { response ->
                val body = response.body.string()
                val etag = response.header("ETag")
                try {
                    parser(response.code, body, etag)
                } catch (e: Exception) {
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
            400 -> ApiError.Validation(
                userMessage = parsed?.message ?: "Please check the highlighted fields.",
                fieldErrors = parsed?.fields.orEmpty().associate { it.field to it.message },
            )
            404 -> ApiError.NotFound(
                userMessage = parsed?.message ?: "The requested item was not found on the server.",
            )
            409 -> ApiError.StaleRevision(
                userMessage = parsed?.message
                    ?: "This trip was updated elsewhere. Reload the latest version before saving.",
                expectedRevision = parsed?.expectedRevision,
                currentRevision = parsed?.currentRevision,
            )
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
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()

        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }
    }
}
