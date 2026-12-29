package app.illuc.android.data.repository

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.ServerUrlNormalizer
import app.illuc.android.data.api.ServerUrlValidation
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.auth.SessionStore
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.TicketFileStore
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.TripSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed class SignInResult {
    data class Success(val session: ActiveSession, val initialSyncWarning: String? = null) : SignInResult()
    data class UrlInvalid(val message: String) : SignInResult()
    data class ConnectionError(val message: String) : SignInResult()
    data class InvalidCredentials(val message: String) : SignInResult()
    data class ServerProblem(val message: String) : SignInResult()
}

internal class RepositorySessions(
    private val apiClient: IllucApiClient,
    private val dao: IllucDao,
    private val sessionStore: SessionStore,
    private val cacheMutex: Mutex,
    private val ticketFileStore: TicketFileStore?,
    private val offlineMaps: RepositoryOfflineMaps,
    private val allowDebugLocalHttp: Boolean,
) {
    val activeSession: StateFlow<ActiveSession?> = sessionStore.activeSession

    private val _sessionExpiredMessage = MutableStateFlow<String?>(null)
    val sessionExpiredMessage: StateFlow<String?> = _sessionExpiredMessage.asStateFlow()

    fun dismissSessionExpiredMessage() {
        _sessionExpiredMessage.value = null
    }

    suspend fun probeServer(rawServerUrl: String): ApiResult<ServerInfo> {
        val normalized = when (val validation = ServerUrlNormalizer.normalize(rawServerUrl, allowDebugLocalHttp)) {
            is ServerUrlValidation.Invalid -> {
                return ApiResult.Failure(
                    ApiError.Validation(
                        userMessage = validation.message,
                        fieldErrors = mapOf("serverUrl" to validation.message),
                    ),
                )
            }
            is ServerUrlValidation.Valid -> validation.normalizedUrl
        }
        return apiClient.getServerInfo(normalized)
    }

    suspend fun signIn(
        rawServerUrl: String,
        username: String,
        password: String,
        deviceName: String?,
        refreshAllTrips: suspend () -> ApiResult<List<TripSnapshot>>,
    ): SignInResult {
        val normalizedUrl = when (val validation = ServerUrlNormalizer.normalize(rawServerUrl, allowDebugLocalHttp)) {
            is ServerUrlValidation.Invalid -> return SignInResult.UrlInvalid(validation.message)
            is ServerUrlValidation.Valid -> validation.normalizedUrl
        }

        val normalizedUsername = username.trim()
        if (normalizedUsername.isEmpty()) {
            return SignInResult.InvalidCredentials("Enter your username.")
        }

        if (password.isEmpty()) {
            return SignInResult.InvalidCredentials("Enter your password.")
        }

        // First confirm connectivity and Illuc API compatibility so connection errors are never confused with wrong credentials.
        when (val infoResult = apiClient.getServerInfo(normalizedUrl)) {
            is ApiResult.Failure -> return when (val err = infoResult.error) {
                is ApiError.ConnectionFailed -> SignInResult.ConnectionError(err.userMessage)
                else -> SignInResult.ConnectionError(
                    "Could not verify an Illuc server at $normalizedUrl (${err.userMessage}).",
                )
            }
            is ApiResult.Success -> {
                if ("v1" !in infoResult.data.apiVersions) {
                    return SignInResult.ServerProblem(
                        "Server at $normalizedUrl does not advertise API v1 (supported: ${infoResult.data.apiVersions.joinToString()}).",
                    )
                }
                if (infoResult.data.needsSetup) {
                    return SignInResult.ServerProblem(
                        "This Illuc server needs initial administrator setup. Open it in a web browser first to create the admin account.",
                    )
                }
            }
        }

        return when (val loginResult = apiClient.login(normalizedUrl, normalizedUsername, password, deviceName)) {
            is ApiResult.Failure -> when (val err = loginResult.error) {
                is ApiError.ConnectionFailed -> SignInResult.ConnectionError(err.userMessage)
                is ApiError.Unauthorized -> SignInResult.InvalidCredentials(
                    if (err.code == "account_disabled") {
                        err.userMessage
                    } else {
                        "Incorrect username or password. Check your credentials and try again."
                    },
                )
                is ApiError.Forbidden -> SignInResult.InvalidCredentials(err.userMessage)
                is ApiError.Validation -> SignInResult.InvalidCredentials(err.userMessage)
                else -> SignInResult.ServerProblem(err.userMessage)
            }
            is ApiResult.Success -> {
                val dto = loginResult.data
                val user = dto.user.toDomain()
                val namespaceKey = SecureSessionStore.computeNamespaceKey(normalizedUrl, dto.sessionId, user.id)
                val previous = sessionStore.activeSession.value

                val newSession = ActiveSession(
                    serverUrl = normalizedUrl,
                    sessionId = dto.sessionId,
                    token = dto.token,
                    deviceName = dto.deviceName,
                    createdAt = dto.createdAt,
                    expiresAt = dto.expiresAt,
                    namespaceKey = namespaceKey,
                    userId = user.id,
                    username = user.username,
                    displayName = user.displayName,
                    userRole = user.role,
                )
                _sessionExpiredMessage.value = null
                cacheMutex.withLock {
                    if (previous != null && previous.namespaceKey != namespaceKey) {
                        dao.clearNamespace(previous.namespaceKey)
                        ticketFileStore?.clearNamespace(previous.namespaceKey)
                    }
                    sessionStore.saveSession(newSession)
                }
                if (previous != null && previous.namespaceKey != namespaceKey) {
                    offlineMaps.clearOtherSessions(namespaceKey)
                }

                // Immediately cache an initial offline snapshot of all trips.
                val syncWarning = when (val snap = refreshAllTrips()) {
                    is ApiResult.Success -> null
                    is ApiResult.Failure -> snap.error.userMessage
                }
                SignInResult.Success(session = newSession, initialSyncWarning = syncWarning)
            }
        }
    }

    suspend fun signOut() {
        val current = sessionStore.activeSession.value
        if (current != null) {
            // Best-effort remote session revocation; sign-out must always succeed even when offline.
            apiClient.logout(current.serverUrl, current.token)
        }
        var cleared = false
        cacheMutex.withLock {
            if (activeSession.value != current) return@withLock
            sessionStore.clearSession()
            dao.clearAll()
            ticketFileStore?.clearAll()
            cleared = true
        }
        if (cleared) {
            offlineMaps.clearOtherSessions(activeSession.value?.namespaceKey)
        }
    }

    suspend fun listSessions(): ApiResult<List<SessionInfo>> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.listSessions(session.serverUrl, session.token)) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun revokeSession(sessionId: String): ApiResult<Unit> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.revokeSession(session.serverUrl, session.token, sessionId)) {
            is ApiResult.Success -> {
                if (sessionId == session.sessionId) {
                    var cleared = false
                    cacheMutex.withLock {
                        if (activeSession.value != session) return@withLock
                        sessionStore.clearSession()
                        dao.clearAll()
                        ticketFileStore?.clearAll()
                        cleared = true
                    }
                    if (cleared) {
                        offlineMaps.clearOtherSessions(activeSession.value?.namespaceKey)
                    }
                }
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    fun requireSession(): ActiveSession? = sessionStore.activeSession.value

    suspend fun handleAuthFailureIfNeeded(session: ActiveSession, error: ApiError) {
        if (error !is ApiError.Unauthorized) return
        var cleared = false
        cacheMutex.withLock {
            if (activeSession.value != session) return@withLock
            sessionStore.clearSession()
            dao.clearAll()
            ticketFileStore?.clearAll()
            _sessionExpiredMessage.value =
                "Your session expired or was revoked. Local cached trips, private passes and offline maps were cleared; sign in again to continue."
            cleared = true
        }
        if (cleared) {
            offlineMaps.clearOtherSessions(activeSession.value?.namespaceKey)
        }
    }
}

internal fun notSignedInFailure(): ApiResult.Failure =
    ApiResult.Failure(ApiError.Unauthorized("not_signed_in", "Sign in to continue."))
