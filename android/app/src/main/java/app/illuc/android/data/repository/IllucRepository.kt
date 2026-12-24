package app.illuc.android.data.repository

import app.illuc.android.BuildConfig
import app.illuc.android.data.api.AddSavedPlace
import app.illuc.android.data.api.AddTripMemberRequestDto
import app.illuc.android.data.api.SaveRoute
import app.illuc.android.data.api.WriteSavedPlace
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.CreateStopRequestDto
import app.illuc.android.data.api.CreateTripRequestDto
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.MoveStopRequestDto
import app.illuc.android.data.api.ReorderDayStopsRequestDto
import app.illuc.android.data.api.ServerUrlNormalizer
import app.illuc.android.data.api.ServerUrlValidation
import app.illuc.android.data.api.StopMutationResult
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.api.UpdateStopPayload
import app.illuc.android.data.api.UpdateTripMemberRequestDto
import app.illuc.android.data.api.UpdateTripPayload
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.auth.SessionStore
import app.illuc.android.data.local.BookingEntity
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.StopEntity
import app.illuc.android.data.local.MapItemEntity
import app.illuc.android.data.local.MapsConfigEntity
import app.illuc.android.data.local.SyncMetadataEntity
import app.illuc.android.data.local.TripEntity
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.BookingReference
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.SavedRoute
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.SyncMetadata
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripMembersInfo
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.data.model.UserSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant

sealed class SignInResult {
    data class Success(val session: ActiveSession, val initialSyncWarning: String? = null) : SignInResult()
    data class UrlInvalid(val message: String) : SignInResult()
    data class ConnectionError(val message: String) : SignInResult()
    data class InvalidCredentials(val message: String) : SignInResult()
    data class ServerProblem(val message: String) : SignInResult()
}

@OptIn(ExperimentalCoroutinesApi::class)
class IllucRepository(
    private val apiClient: IllucApiClient,
    private val dao: IllucDao,
    private val sessionStore: SessionStore,
    private val clock: Clock = Clock.systemUTC(),
    private val allowDebugLocalHttp: Boolean = BuildConfig.DEBUG,
) {
    private val cacheJson = IllucApiClient.defaultJson()
    private val cacheMutex = Mutex()
    private val providerBackoff = MutableStateFlow<ProviderBackoff?>(null)

    val activeSession: StateFlow<ActiveSession?> = sessionStore.activeSession
    val themePreference: StateFlow<ThemePreference> = sessionStore.themePreference
    val reduceTransparency: StateFlow<Boolean> = sessionStore.reduceTransparency
    val lastServerUrl: StateFlow<String> = sessionStore.lastServerUrl

    private val _sessionExpiredMessage = MutableStateFlow<String?>(null)
    val sessionExpiredMessage: StateFlow<String?> = _sessionExpiredMessage.asStateFlow()

    fun dismissSessionExpiredMessage() {
        _sessionExpiredMessage.value = null
    }

    fun setThemePreference(preference: ThemePreference) {
        sessionStore.setThemePreference(preference)
    }

    fun setReduceTransparency(enabled: Boolean) {
        sessionStore.setReduceTransparency(enabled)
    }

    fun observeTrips(): Flow<List<TripSummary>> = activeSession.flatMapLatest { session ->
        if (session == null) {
            flowOf(emptyList())
        } else {
            dao.observeTripSummaries(session.namespaceKey).map { rows ->
                rows.map { row ->
                    TripSummary(
                        id = row.id,
                        title = row.title,
                        description = row.description,
                        startDate = row.startDate,
                        endDate = row.endDate,
                        homeTimeZone = row.homeTimeZone,
                        stopCount = row.stopCount,
                        revision = row.revision,
                        createdAt = row.createdAt,
                        updatedAt = row.updatedAt,
                        lastRefreshedAt = Instant.ofEpochMilli(row.lastRefreshedAtEpochMillis),
                        destination = row.destinationJson?.let { cacheJson.decodeFromString<PlaceLocation>(it) },
                        role = TripRole.fromApi(row.role),
                        owner = row.ownerJson?.let { cacheJson.decodeFromString<UserSummary>(it) },
                        memberCount = row.memberCount.coerceAtLeast(1),
                    )
                }
            }
        }
    }

    fun observeSyncMetadata(): Flow<SyncMetadata> = activeSession.flatMapLatest { session ->
        if (session == null) {
            flowOf(SyncMetadata(lastRefreshedAt = null))
        } else {
            dao.observeSyncMetadata(session.namespaceKey).map { entity ->
                SyncMetadata(
                    lastRefreshedAt = entity?.let { Instant.ofEpochMilli(it.lastRefreshedAtEpochMillis) },
                )
            }
        }
    }

    fun observeTripSnapshot(tripId: String): Flow<TripSnapshot?> =
        activeSession.flatMapLatest { session ->
            if (session == null) {
                flowOf(null)
            } else {
                combine(
                    dao.observeTrip(session.namespaceKey, tripId),
                    dao.observeStopsForTrip(session.namespaceKey, tripId),
                    dao.observeBookingsForTrip(session.namespaceKey, tripId),
                    dao.observeMapItems(session.namespaceKey, tripId),
                ) { tripEntity, stopEntities, bookingEntities, mapItems ->
                    if (tripEntity == null) {
                        null
                    } else {
                        assembleSnapshot(tripEntity, stopEntities, bookingEntities, mapItems)
                    }
                }
            }
        }

    fun observeMapsConfig(): Flow<MapsConfig?> = activeSession.flatMapLatest { session ->
        if (session == null) flowOf(null)
        else dao.observeMapsConfig(session.namespaceKey).map { row ->
            row?.let { cacheJson.decodeFromString<MapsConfig>(it.payload) }
        }
    }

    suspend fun refreshMapsConfig(): ApiResult<MapsConfig> = mapsCall { session ->
        apiClient.getMapsConfig(session).also { response ->
            cacheMutex.withLock {
                if (activeSession.value != session) return@withLock
                when (response) {
                    is ApiResult.Success -> dao.upsertMapsConfig(
                        MapsConfigEntity(session.namespaceKey, cacheJson.encodeToString(response.data)),
                    )
                    is ApiResult.Failure -> if (response.error is ApiError.NotFound) {
                        dao.deleteMapsConfig(session.namespaceKey)
                    }
                }
            }
        }
    }

    suspend fun lookupLocations(lookup: MapLookup, parameters: Map<String, String>) = providerCall {
        apiClient.lookupLocations(it, lookup, parameters)
    }

    suspend fun getPlaceDetail(sourceId: String) = providerCall { apiClient.getPlaceDetail(it, sourceId) }

    suspend fun calculateRoute(request: RouteRequest) = providerCall { apiClient.calculateRoute(it, request) }

    suspend fun writeSavedPlace(tripId: String, placeId: String?, request: WriteSavedPlace) =
        mapsWrite { apiClient.writeSavedPlace(it, tripId, placeId, request) }

    suspend fun addSavedPlace(tripId: String, placeId: String, request: AddSavedPlace) =
        mapsWrite { apiClient.addSavedPlaceToItinerary(it, tripId, placeId, request) }

    suspend fun saveMapRoute(tripId: String, request: SaveRoute) =
        mapsWrite(provider = true) { apiClient.saveRoute(it, tripId, request) }

    suspend fun deleteMapItem(tripId: String, itemId: String, revision: Long, route: Boolean) =
        mapsWrite { apiClient.deleteMapItem(it, tripId, itemId, revision, route) }

    private suspend fun <T> mapsCall(block: suspend (ActiveSession) -> ApiResult<T>): ApiResult<T> {
        val session = requireSession() ?: return notSignedInFailure()
        val result = block(session)
        if (activeSession.value != session) return notSignedInFailure()
        if (result is ApiResult.Failure) handleAuthFailureIfNeeded(session, result.error)
        return result
    }

    private suspend fun <T> providerCall(block: suspend (ActiveSession) -> ApiResult<T>): ApiResult<T> =
        mapsCall { session -> withProviderBudget(session, block) }

    private suspend fun <T> withProviderBudget(
        session: ActiveSession,
        block: suspend (ActiveSession) -> ApiResult<T>,
    ): ApiResult<T> {
        val backoff = providerBackoff.value?.takeIf { it.namespace == session.namespaceKey }
        val remaining = backoff?.untilMillis?.minus(clock.millis()) ?: 0L
        if (remaining > 0) {
            val seconds = (remaining + 999) / 1000
            return ApiResult.Failure(ApiError.ServerError(
                429, "maps_rate_limited", "Map provider requests are paused. Try again in $seconds seconds.", seconds,
            ))
        }

        return block(session).also { result ->
            val error = (result as? ApiResult.Failure)?.error as? ApiError.ServerError
            val retry = error?.retryAfterSeconds
            if (retry != null && activeSession.value == session) {
                val next = ProviderBackoff(session.namespaceKey, clock.millis() + retry.coerceAtMost(86_400) * 1000)
                providerBackoff.update { old ->
                    if (old?.namespace == next.namespace && old.untilMillis > next.untilMillis) old else next
                }
            }
        }
    }

    private suspend fun mapsWrite(
        provider: Boolean = false,
        block: suspend (ActiveSession) -> ApiResult<TripSnapshot>,
    ): ApiResult<TripSnapshot> = mapsCall { session ->
        val startedAt = clock.millis()
        val result = if (provider) withProviderBudget(session, block) else block(session)
        if (result is ApiResult.Success) persistSingleSnapshot(session.namespaceKey, result.data, startedAt)
        result
    }

    private data class ProviderBackoff(val namespace: String, val untilMillis: Long)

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
                    }
                    sessionStore.saveSession(newSession)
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
        cacheMutex.withLock {
            if (activeSession.value != current) return@withLock
            sessionStore.clearSession()
            dao.clearAll()
        }
    }

    suspend fun refreshAllTrips(): ApiResult<List<TripSnapshot>> {
        val session = requireSession() ?: return ApiResult.Failure(
            ApiError.Unauthorized("not_signed_in", "Sign in to sync trips."),
        )
        val now = clock.instant()
        return when (val result = apiClient.getAllTripsSnapshot(session.serverUrl, session.token, now)) {
            is ApiResult.Success -> {
                persistAllSnapshots(session.namespaceKey, result.data, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun refreshTrip(tripId: String, forceFullFetch: Boolean = false): ApiResult<TripFetchResult> {
        val session = requireSession() ?: return ApiResult.Failure(
            ApiError.Unauthorized("not_signed_in", "Sign in to refresh this trip."),
        )
        val cached = dao.getTrip(session.namespaceKey, tripId)
        // After a cache upgrade or membership update, refresh without an ETag to backfill newly supported fields.
        val ifNoneMatch = if (forceFullFetch) null else cached?.takeIf { it.mapsSynced }?.let { "\"rev-${it.revision}\"" }
        val now = clock.instant()

        return when (
            val result = apiClient.getTripSnapshot(
                serverUrl = session.serverUrl,
                token = session.token,
                tripId = tripId,
                ifNoneMatch = ifNoneMatch,
                now = now,
            )
        ) {
            is ApiResult.Success -> {
                when (val payload = result.data) {
                    is TripFetchResult.Updated -> {
                        persistSingleSnapshot(session.namespaceKey, payload.snapshot, now.toEpochMilli())
                    }
                    is TripFetchResult.NotModified -> cacheMutex.withLock {
                        if (activeSession.value != session) return@withLock
                        dao.touchTripRefreshedAt(session.namespaceKey, tripId, now.toEpochMilli())
                        dao.upsertSyncMetadata(
                            SyncMetadataEntity(
                                namespaceKey = session.namespaceKey,
                                lastRefreshedAtEpochMillis = now.toEpochMilli(),
                            ),
                        )
                    }
                }
                result
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.NotFound) {
                    cacheMutex.withLock {
                        if (activeSession.value == session) {
                            dao.deleteTrip(session.namespaceKey, tripId)
                        }
                    }
                }
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun createTrip(request: CreateTripRequestDto): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.createTrip(session.serverUrl, session.token, request, now)) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun updateTrip(tripId: String, payload: UpdateTripPayload): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.updateTrip(session.serverUrl, session.token, tripId, payload, now)) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun deleteTrip(tripId: String, expectedRevision: Long): ApiResult<Unit> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.deleteTrip(session.serverUrl, session.token, tripId, expectedRevision)) {
            is ApiResult.Success -> {
                dao.deleteTrip(session.namespaceKey, tripId)
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun createStop(tripId: String, request: CreateStopRequestDto): ApiResult<StopMutationResult> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.createStop(session.serverUrl, session.token, tripId, request, now)) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data.snapshot, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun updateStop(
        tripId: String,
        stopId: String,
        payload: UpdateStopPayload,
    ): ApiResult<StopMutationResult> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.updateStop(session.serverUrl, session.token, tripId, stopId, payload, now)) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data.snapshot, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun deleteStop(
        tripId: String,
        stopId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteStop(
                session.serverUrl,
                session.token,
                tripId,
                stopId,
                expectedRevision,
                now,
            )
        ) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun moveStop(
        tripId: String,
        stopId: String,
        request: MoveStopRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.moveStop(session.serverUrl, session.token, tripId, stopId, request, now)) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun reorderDayStops(
        tripId: String,
        request: ReorderDayStopsRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.reorderDayStops(session.serverUrl, session.token, tripId, request, now)) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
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
                    cacheMutex.withLock {
                        if (activeSession.value != session) return@withLock
                        sessionStore.clearSession()
                        dao.clearAll()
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

    suspend fun searchUsers(query: String? = null): ApiResult<List<UserSummary>> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.searchUsers(session.serverUrl, session.token, query)) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun listTripMembers(tripId: String): ApiResult<TripMembersInfo> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.listTripMembers(session.serverUrl, session.token, tripId)) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                if (result.error is ApiError.NotFound) {
                    cacheMutex.withLock {
                        if (activeSession.value == session) {
                            dao.deleteTrip(session.namespaceKey, tripId)
                        }
                    }
                }
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun addTripMember(
        tripId: String,
        username: String,
        role: TripCollaboratorRole,
    ): ApiResult<TripMember> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (
            val result = apiClient.addTripMember(
                session.serverUrl,
                session.token,
                tripId,
                AddTripMemberRequestDto(username = username.trim(), role = role.apiValue),
            )
        ) {
            is ApiResult.Success -> {
                refreshTrip(tripId, forceFullFetch = true)
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun updateTripMemberRole(
        tripId: String,
        userId: String,
        role: TripCollaboratorRole,
    ): ApiResult<TripMember> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (
            val result = apiClient.updateTripMemberRole(
                session.serverUrl,
                session.token,
                tripId,
                userId,
                UpdateTripMemberRequestDto(role = role.apiValue),
            )
        ) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun removeTripMember(tripId: String, userId: String): ApiResult<Unit> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.removeTripMember(session.serverUrl, session.token, tripId, userId)) {
            is ApiResult.Success -> {
                refreshTrip(tripId, forceFullFetch = true)
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun transferTripOwnership(tripId: String, newOwnerUserId: String): ApiResult<TripMembersInfo> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (
            val result = apiClient.transferTripOwnership(session.serverUrl, session.token, tripId, newOwnerUserId)
        ) {
            is ApiResult.Success -> {
                refreshTrip(tripId, forceFullFetch = true)
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun leaveTrip(tripId: String): ApiResult<Unit> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.leaveTrip(session.serverUrl, session.token, tripId)) {
            is ApiResult.Success -> {
                cacheMutex.withLock {
                    if (activeSession.value == session) {
                        dao.deleteTrip(session.namespaceKey, tripId)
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

    private fun requireSession(): ActiveSession? = sessionStore.activeSession.value

    private fun notSignedInFailure(): ApiResult.Failure =
        ApiResult.Failure(ApiError.Unauthorized("not_signed_in", "Sign in to continue."))

    private suspend fun handleAuthFailureIfNeeded(session: ActiveSession, error: ApiError) {
        if (error !is ApiError.Unauthorized) return
        cacheMutex.withLock {
            if (activeSession.value != session) return@withLock
            sessionStore.clearSession()
            dao.clearAll()
            _sessionExpiredMessage.value =
                "Your session expired or was revoked. Local cached trips were cleared; sign in again to continue."
        }
    }

    private suspend fun persistAllSnapshots(
        namespaceKey: String,
        snapshots: List<TripSnapshot>,
        refreshedAtMillis: Long,
    ) {
        val mapItems = mutableListOf<MapItemEntity>()
        val tripEntities = mutableListOf<TripEntity>()
        val stopEntities = mutableListOf<StopEntity>()
        val bookingEntities = mutableListOf<BookingEntity>()

        for (snapshot in snapshots) {
            mapItems += snapshot.toMapItems(namespaceKey)
            tripEntities += snapshot.toTripEntity(namespaceKey, refreshedAtMillis)
            val (stops, bookings) = snapshot.toStopAndBookingEntities(namespaceKey)
            stopEntities += stops
            bookingEntities += bookings
        }

        cacheMutex.withLock {
            if (activeSession.value?.namespaceKey != namespaceKey) return@withLock
            dao.replaceNamespaceSnapshots(
                namespaceKey = namespaceKey,
                trips = tripEntities,
                stops = stopEntities,
                bookings = bookingEntities,
                refreshedAtEpochMillis = refreshedAtMillis,
                mapItems = mapItems,
            )
        }
    }

    private suspend fun persistSingleSnapshot(
        namespaceKey: String,
        snapshot: TripSnapshot,
        refreshedAtMillis: Long,
    ) {
        val tripEntity = snapshot.toTripEntity(namespaceKey, refreshedAtMillis)
        val (stops, bookings) = snapshot.toStopAndBookingEntities(namespaceKey)
        cacheMutex.withLock {
            if (activeSession.value?.namespaceKey != namespaceKey) return@withLock
            dao.replaceTripSnapshot(
                namespaceKey = namespaceKey,
                trip = tripEntity,
                stops = stops,
                bookings = bookings,
                refreshedAtEpochMillis = refreshedAtMillis,
                mapItems = snapshot.toMapItems(namespaceKey),
            )
        }
    }

    private fun TripSnapshot.toMapItems(namespaceKey: String): List<MapItemEntity> = buildList {
        savedPlaces.forEach {
            add(MapItemEntity(namespaceKey, trip.id, "place", it.id, cacheJson.encodeToString(it)))
        }
        savedRoutes.forEach {
            add(MapItemEntity(namespaceKey, trip.id, "route", it.id, cacheJson.encodeToString(it)))
        }
    }

    private fun TripSnapshot.toTripEntity(
        namespaceKey: String,
        refreshedAtMillis: Long,
    ): TripEntity = TripEntity(
        namespaceKey = namespaceKey,
        id = trip.id,
        title = trip.title,
        description = trip.description,
        startDate = trip.startDate,
        endDate = trip.endDate,
        homeTimeZone = trip.homeTimeZone,
        revision = trip.revision,
        createdAt = trip.createdAt,
        updatedAt = trip.updatedAt,
        snapshotVersion = snapshotVersion,
        generatedAt = generatedAt,
        lastRefreshedAtEpochMillis = refreshedAtMillis,
        mapsSynced = true,
        destinationJson = trip.destination?.let { cacheJson.encodeToString(it) },
        role = trip.role.apiValue,
        ownerJson = trip.owner?.let { cacheJson.encodeToString(it) },
        memberCount = trip.memberCount.coerceAtLeast(1),
    )

    private fun TripSnapshot.toStopAndBookingEntities(
        namespaceKey: String,
    ): Pair<List<StopEntity>, List<BookingEntity>> {
        val stops = mutableListOf<StopEntity>()
        val bookings = mutableListOf<BookingEntity>()
        for (day in days) {
            for (stop in day.stops) {
                stops += StopEntity(
                    namespaceKey = namespaceKey,
                    id = stop.id,
                    tripId = stop.tripId,
                    dayDate = stop.dayDate,
                    position = stop.position,
                    category = stop.category.apiValue,
                    title = stop.title,
                    startDate = stop.start?.date,
                    startTime = stop.start?.time,
                    startTimeZone = stop.start?.timeZone,
                    endDate = stop.end?.date,
                    endTime = stop.end?.time,
                    endTimeZone = stop.end?.timeZone,
                    locationName = stop.location?.name,
                    locationAddress = stop.location?.address,
                    locationLatitude = stop.location?.latitude,
                    locationLongitude = stop.location?.longitude,
                    locationMetadataJson = stop.location?.metadata?.let { cacheJson.encodeToString(it) },
                    arrivalLocationName = stop.arrivalLocation?.name,
                    arrivalLocationAddress = stop.arrivalLocation?.address,
                    arrivalLocationLatitude = stop.arrivalLocation?.latitude,
                    arrivalLocationLongitude = stop.arrivalLocation?.longitude,
                    arrivalMetadataJson = stop.arrivalLocation?.metadata?.let { cacheJson.encodeToString(it) },
                    notes = stop.notes,
                    createdAt = stop.createdAt,
                    updatedAt = stop.updatedAt,
                )
                stop.bookings.forEachIndexed { index, booking ->
                    bookings += BookingEntity(
                        namespaceKey = namespaceKey,
                        id = booking.id,
                        tripId = stop.tripId,
                        stopId = stop.id,
                        sortOrder = index,
                        provider = booking.provider,
                        referenceCode = booking.referenceCode,
                        url = booking.url,
                        notes = booking.notes,
                    )
                }
            }
        }
        return stops to bookings
    }

    private fun assembleSnapshot(
        tripEntity: TripEntity,
        stopEntities: List<StopEntity>,
        bookingEntities: List<BookingEntity>,
        mapItems: List<MapItemEntity>,
    ): TripSnapshot {
        val bookingsByStop = bookingEntities.groupBy { it.stopId }
        val domainStops = stopEntities.map { s ->
            val startMoment = if (s.startDate != null && s.startTime != null) {
                LocalMoment(date = s.startDate, time = s.startTime, timeZone = s.startTimeZone)
            } else {
                null
            }
            val endMoment = if (s.endDate != null && s.endTime != null) {
                LocalMoment(date = s.endDate, time = s.endTime, timeZone = s.endTimeZone)
            } else {
                null
            }
            val loc = s.locationName?.let {
                PlaceLocation(
                    name = it,
                    address = s.locationAddress,
                    latitude = s.locationLatitude,
                    longitude = s.locationLongitude,
                    metadata = s.locationMetadataJson?.let { cacheJson.decodeFromString<LocationMetadata>(it) },
                )
            }
            val arrLoc = s.arrivalLocationName?.let {
                PlaceLocation(
                    name = it,
                    address = s.arrivalLocationAddress,
                    latitude = s.arrivalLocationLatitude,
                    longitude = s.arrivalLocationLongitude,
                    metadata = s.arrivalMetadataJson?.let { cacheJson.decodeFromString<LocationMetadata>(it) },
                )
            }
            val stopBookings = bookingsByStop[s.id].orEmpty()
                .sortedBy { it.sortOrder }
                .map { b ->
                    BookingReference(
                        id = b.id,
                        provider = b.provider,
                        referenceCode = b.referenceCode,
                        url = b.url,
                        notes = b.notes,
                    )
                }

            ItineraryStop(
                id = s.id,
                tripId = s.tripId,
                dayDate = s.dayDate,
                position = s.position,
                category = StopCategory.fromApi(s.category),
                title = s.title,
                start = startMoment,
                end = endMoment,
                location = loc,
                arrivalLocation = arrLoc,
                notes = s.notes,
                bookings = stopBookings,
                createdAt = s.createdAt,
                updatedAt = s.updatedAt,
            )
        }

        val days = domainStops
            .groupBy { it.dayDate }
            .entries
            .sortedBy { it.key }
            .map { (date, stops) ->
                ItineraryDay(
                    date = date,
                    stops = stops.sortedBy { it.position },
                )
            }

        return TripSnapshot(
            trip = Trip(
                id = tripEntity.id,
                title = tripEntity.title,
                description = tripEntity.description,
                startDate = tripEntity.startDate,
                endDate = tripEntity.endDate,
                homeTimeZone = tripEntity.homeTimeZone,
                revision = tripEntity.revision,
                createdAt = tripEntity.createdAt,
                updatedAt = tripEntity.updatedAt,
                destination = tripEntity.destinationJson?.let { cacheJson.decodeFromString<PlaceLocation>(it) },
                role = TripRole.fromApi(tripEntity.role),
                owner = tripEntity.ownerJson?.let { cacheJson.decodeFromString<UserSummary>(it) },
                memberCount = tripEntity.memberCount.coerceAtLeast(1),
            ),
            days = days,
            savedPlaces = mapItems
                .filter { it.kind == "place" }
                .map { cacheJson.decodeFromString<SavedPlace>(it.payload) }
                .sortedWith(compareBy({ it.createdAt }, { it.id })),
            savedRoutes = mapItems
                .filter { it.kind == "route" }
                .map { cacheJson.decodeFromString<SavedRoute>(it.payload) }
                .sortedWith(compareBy({ it.createdAt }, { it.id })),
            snapshotVersion = tripEntity.snapshotVersion,
            generatedAt = tripEntity.generatedAt,
            lastRefreshedAt = Instant.ofEpochMilli(tripEntity.lastRefreshedAtEpochMillis),
        )
    }
}
