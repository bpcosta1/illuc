package app.illuc.android.data.api

import app.illuc.android.data.model.HealthInfo
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal class AccountEndpoints(
    private val http: ApiHttpTransport,
) {
    suspend fun getHealth(serverUrl: String): ApiResult<HealthInfo> = http.execute(
        request = Request.Builder()
            .url("${serverUrl.trimEnd('/')}/health")
            .get()
            .build(),
    ) { code, body, _ ->
        when (code) {
            200, 503 -> {
                val dto = http.json.decodeFromString<HealthResponseDto>(body)
                ApiResult.Success(dto.toDomain())
            }
            else -> http.parseError(code, body)
        }
    }

    suspend fun getServerInfo(serverUrl: String): ApiResult<ServerInfo> = http.execute(
        request = Request.Builder()
            .url("${serverUrl.trimEnd('/')}/api/v1/info")
            .get()
            .build(),
    ) { code, body, _ ->
        if (code == 200) {
            val dto = http.json.decodeFromString<ServerInfoResponseDto>(body)
            ApiResult.Success(dto.toDomain())
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun login(
        serverUrl: String,
        username: String,
        password: String,
        deviceName: String?,
    ): ApiResult<LoginResponseDto> {
        val payload = http.json.encodeToString(
            LoginRequestDto.serializer(),
            LoginRequestDto(
                username = username.trim(),
                password = password,
                deviceName = deviceName?.takeIf { it.isNotBlank() },
            ),
        )
        return http.execute(
            request = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/api/v1/auth/login")
                .post(http.jsonBody(payload))
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                ApiResult.Success(http.json.decodeFromString(LoginResponseDto.serializer(), body))
            } else {
                http.parseError(code, body)
            }
        }
    }

    suspend fun getCurrentSession(serverUrl: String, token: String): ApiResult<SessionInfo> =
        http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/auth/session")
                .get()
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = http.json.decodeFromString(SessionInfoDto.serializer(), body)
                ApiResult.Success(dto.toDomain())
            } else {
                http.parseError(code, body)
            }
        }

    suspend fun listSessions(serverUrl: String, token: String): ApiResult<List<SessionInfo>> =
        http.execute(
            request = http.authorizedRequest(serverUrl, token, "/api/v1/auth/sessions")
                .get()
                .build(),
        ) { code, body, _ ->
            if (code == 200) {
                val dto = http.json.decodeFromString(SessionListResponseDto.serializer(), body)
                ApiResult.Success(dto.sessions.map { it.toDomain() })
            } else {
                http.parseError(code, body)
            }
        }

    suspend fun logout(serverUrl: String, token: String): ApiResult<Unit> = http.execute(
        request = http.authorizedRequest(serverUrl, token, "/api/v1/auth/logout")
            .post("".toRequestBody(null))
            .build(),
    ) { code, body, _ ->
        if (code == 204 || code == 200) {
            ApiResult.Success(Unit)
        } else {
            http.parseError(code, body)
        }
    }

    suspend fun revokeSession(
        serverUrl: String,
        token: String,
        sessionId: String,
    ): ApiResult<Unit> = http.execute(
        request = http.authorizedRequest(serverUrl, token, "/api/v1/auth/sessions/$sessionId")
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
