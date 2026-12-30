package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.data.repository.SignInResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class AccountController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
    private val tripMaps: TripMapsController,
) {
    // --- Sign in & Server Configuration ---

    fun updateServerUrl(value: String) {
        uiState.update {
            it.copy(
                signIn = it.signIn.copy(
                    serverUrl = value,
                    urlError = null,
                    connectionError = null,
                    verifiedServerInfo = null,
                ),
            )
        }
    }

    fun updateUsername(value: String) {
        uiState.update {
            it.copy(signIn = it.signIn.copy(username = value, authError = null))
        }
    }

    fun updatePassword(value: String) {
        uiState.update {
            it.copy(signIn = it.signIn.copy(password = value, authError = null))
        }
    }

    fun updateDeviceName(value: String) {
        uiState.update {
            it.copy(signIn = it.signIn.copy(deviceName = value))
        }
    }

    fun testServerConnection() {
        val rawUrl = uiState.value.signIn.serverUrl
        scope.launch {
            uiState.update {
                it.copy(
                    signIn = it.signIn.copy(
                        isTestingConnection = true,
                        urlError = null,
                        connectionError = null,
                        verifiedServerInfo = null,
                    ),
                )
            }
            when (val result = repository.probeServer(rawUrl)) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(
                                isTestingConnection = false,
                                verifiedServerInfo = result.data,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update { state ->
                        when (val err = result.error) {
                            is ApiError.Validation -> state.copy(
                                signIn = state.signIn.copy(
                                    isTestingConnection = false,
                                    urlError = err.userMessage,
                                ),
                            )
                            else -> state.copy(
                                signIn = state.signIn.copy(
                                    isTestingConnection = false,
                                    connectionError = err.userMessage,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun signIn() {
        val form = uiState.value.signIn
        scope.launch {
            uiState.update {
                it.copy(
                    signIn = it.signIn.copy(
                        isSigningIn = true,
                        urlError = null,
                        connectionError = null,
                        authError = null,
                    ),
                )
            }
            when (val result = repository.signIn(form.serverUrl, form.username, form.password, form.deviceName)) {
                is SignInResult.Success -> {
                    uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(isSigningIn = false, password = ""),
                            tripsError = result.initialSyncWarning,
                            toastMessage = if (result.initialSyncWarning == null) {
                                "Signed in and saved itineraries offline."
                            } else {
                                null
                            },
                        )
                    }
                }
                is SignInResult.UrlInvalid -> {
                    uiState.update {
                        it.copy(signIn = it.signIn.copy(isSigningIn = false, urlError = result.message))
                    }
                }
                is SignInResult.ConnectionError -> {
                    uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(
                                isSigningIn = false,
                                connectionError = result.message,
                            ),
                        )
                    }
                }
                is SignInResult.InvalidCredentials -> {
                    uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(
                                isSigningIn = false,
                                authError = result.message,
                            ),
                        )
                    }
                }
                is SignInResult.ServerProblem -> {
                    uiState.update {
                        it.copy(
                            signIn = it.signIn.copy(
                                isSigningIn = false,
                                connectionError = result.message,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun dismissSessionExpiredNotice() {
        repository.dismissSessionExpiredMessage()
    }

    // --- Account, Sessions & Settings ---

    fun openSettings() {
        uiState.update { it.copy(settings = it.settings.copy(isOpen = true)) }
        refreshSessions()
        tripMaps.refreshMapsConfig()
    }

    fun closeSettings() {
        uiState.update { it.copy(settings = it.settings.copy(isOpen = false)) }
    }

    fun refreshSessions() {
        scope.launch {
            uiState.update {
                it.copy(
                    settings = it.settings.copy(
                        isLoadingSessions = true,
                        sessionsError = null,
                    ),
                )
            }
            when (val result = repository.listSessions()) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            settings = it.settings.copy(
                                isLoadingSessions = false,
                                sessions = result.data,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update {
                        it.copy(
                            settings = it.settings.copy(
                                isLoadingSessions = false,
                                sessionsError = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun revokeSession(sessionId: String) {
        scope.launch {
            uiState.update {
                it.copy(settings = it.settings.copy(revokingSessionId = sessionId))
            }
            when (val result = repository.revokeSession(sessionId)) {
                is ApiResult.Success -> {
                    uiState.update {
                        it.copy(
                            settings = it.settings.copy(
                                revokingSessionId = null,
                                sessions = it.settings.sessions.filterNot { s -> s.sessionId == sessionId },
                            ),
                            toastMessage = "Session revoked.",
                        )
                    }
                }
                is ApiResult.Failure -> {
                    uiState.update {
                        it.copy(
                            settings = it.settings.copy(
                                revokingSessionId = null,
                                sessionsError = result.error.userMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun setMapAppearance(appearance: MapAppearance) = repository.setMapAppearance(appearance)

    fun setThemePreference(preference: ThemePreference) {
        repository.setThemePreference(preference)
    }

    fun setTemperatureUnitPreference(preference: TemperatureUnitPreference) {
        repository.setTemperatureUnitPreference(preference)
    }

    fun setReduceTransparency(enabled: Boolean) {
        repository.setReduceTransparency(enabled)
    }

    fun signOut() {
        scope.launch {
            repository.signOut()
            uiState.update { it.copy(toastMessage = "Signed out and cleared saved trips.") }
        }
    }
}
