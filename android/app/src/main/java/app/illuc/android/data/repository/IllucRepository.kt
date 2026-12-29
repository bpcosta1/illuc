package app.illuc.android.data.repository

import app.illuc.android.BuildConfig
import app.illuc.android.data.api.AddSavedPlace
import app.illuc.android.data.api.CreateTripInvitationRequestDto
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
import app.illuc.android.data.api.WriteDayOriginRequest
import app.illuc.android.data.api.WriteStayRequest
import app.illuc.android.data.api.WriteTransportRequest
import app.illuc.android.data.api.WriteBookingRequestDto
import app.illuc.android.data.api.WriteCollectionRequestDto
import app.illuc.android.data.api.WriteDayRequestDto
import app.illuc.android.data.api.WriteTicketRequestDto
import app.illuc.android.data.api.WriteTravelLegPreferenceRequestDto
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.auth.SessionStore
import app.illuc.android.data.local.BookingEntity
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.LocalTicketCheckResult
import app.illuc.android.data.local.PlaceCollectionEntity
import app.illuc.android.data.local.PrivateTicketEntity
import app.illuc.android.data.local.StopEntity
import app.illuc.android.data.local.MapItemEntity
import app.illuc.android.data.local.MapsConfigEntity
import app.illuc.android.data.local.SyncMetadataEntity
import app.illuc.android.data.local.TicketFileStore
import app.illuc.android.data.local.TravelLegPreferenceEntity
import app.illuc.android.data.local.TripBookingEntity
import app.illuc.android.data.local.TripDayEntity
import app.illuc.android.data.local.TripEntity
import app.illuc.android.data.local.TripMemberCacheEntity
import app.illuc.android.data.local.VerifiedTicketFile
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.CreatedTripInvitation
import app.illuc.android.data.model.BookingReference
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.SavedRoute
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.SyncMetadata
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketOfflineStatus
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.data.model.TravelLegPreference
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripMembersInfo
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.CachedTripEvents
import app.illuc.android.data.model.DayOrigin
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.data.model.UserSummary
import app.illuc.android.ui.maps.OfflineMapCleaner
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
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
    private val ticketFileStore: TicketFileStore? = null,
    private val offlineMapCleaner: OfflineMapCleaner? = null,
) {
    private val cacheJson = IllucApiClient.defaultJson()
    private val cacheMutex = Mutex()
    private val ticketRefreshMutex = Mutex()
    private val providerBackoff = MutableStateFlow<ProviderBackoff?>(null)

    val activeSession: StateFlow<ActiveSession?> = sessionStore.activeSession
    val themePreference: StateFlow<ThemePreference> = sessionStore.themePreference
    val mapAppearance = sessionStore.mapAppearance
    val reduceTransparency: StateFlow<Boolean> = sessionStore.reduceTransparency
    val autoRoutingEnabled: StateFlow<Boolean> = sessionStore.autoRoutingEnabled
    val lastServerUrl: StateFlow<String> = sessionStore.lastServerUrl

    private val _sessionExpiredMessage = MutableStateFlow<String?>(null)
    val sessionExpiredMessage: StateFlow<String?> = _sessionExpiredMessage.asStateFlow()

    fun dismissSessionExpiredMessage() {
        _sessionExpiredMessage.value = null
    }

    fun loadPlanningDraft(key: String): String? = sessionStore.loadPlanningDraft(key)

    fun savePlanningDraft(key: String, payload: String?) = sessionStore.savePlanningDraft(key, payload)

    fun setMapAppearance(appearance: MapAppearance) = sessionStore.setMapAppearance(appearance)

    fun setThemePreference(preference: ThemePreference) {
        sessionStore.setThemePreference(preference)
    }

    fun setReduceTransparency(enabled: Boolean) {
        sessionStore.setReduceTransparency(enabled)
    }

    fun setAutoRoutingEnabled(enabled: Boolean) {
        sessionStore.setAutoRoutingEnabled(enabled)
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
                val baseFlow = combine(
                    dao.observeTrip(session.namespaceKey, tripId),
                    dao.observeStopsForTrip(session.namespaceKey, tripId),
                    dao.observeBookingsForTrip(session.namespaceKey, tripId),
                    dao.observeMapItems(session.namespaceKey, tripId),
                ) { tripEntity, stopEntities, bookingEntities, mapItems ->
                    SnapshotBaseRows(tripEntity, stopEntities, bookingEntities, mapItems)
                }
                val planningFlow = combine(
                    dao.observeTripDays(session.namespaceKey, tripId),
                    dao.observePlaceCollections(session.namespaceKey, tripId),
                    dao.observeTripBookings(session.namespaceKey, tripId),
                    dao.observeTravelLegPreferences(session.namespaceKey, tripId),
                ) { dayEntities, collectionEntities, tripBookingEntities, travelPrefEntities ->
                    SnapshotPlanningRows(dayEntities, collectionEntities, tripBookingEntities, travelPrefEntities)
                }
                combine(baseFlow, planningFlow) { base, planning ->
                    val tripEntity = base.trip ?: return@combine null
                    assembleSnapshot(
                        tripEntity = tripEntity,
                        stopEntities = base.stops,
                        bookingEntities = base.legacyBookings,
                        mapItems = base.mapItems,
                        dayEntities = planning.days,
                        collectionEntities = planning.collections,
                        tripBookingEntities = planning.tripBookings,
                        travelLegPreferenceEntities = planning.travelLegPreferences,
                    )
                }
            }
        }

    fun observeTripTickets(tripId: String): Flow<List<TicketWithOfflineState>> =
        activeSession.flatMapLatest { session ->
            if (session == null) {
                flowOf(emptyList())
            } else {
                dao.observePrivateTickets(session.namespaceKey, tripId).map { entities ->
                    entities.map { entity -> entity.toTicketWithOfflineState(session.namespaceKey) }
                }
            }
        }

    fun observeTripMembersCache(tripId: String): Flow<List<TripMember>> =
        activeSession.flatMapLatest { session ->
            if (session == null) {
                flowOf(emptyList())
            } else {
                dao.observeTripMembersCache(session.namespaceKey, tripId).map { rows ->
                    rows.map { row ->
                        TripMember(
                            user = UserSummary(
                                id = row.userId,
                                username = row.username,
                                displayName = row.displayName,
                            ),
                            role = TripRole.fromApi(row.role),
                            joinedAt = row.joinedAt,
                        )
                    }
                }
            }
        }

    private data class SnapshotBaseRows(
        val trip: TripEntity?,
        val stops: List<StopEntity>,
        val legacyBookings: List<BookingEntity>,
        val mapItems: List<MapItemEntity>,
    )

    private data class SnapshotPlanningRows(
        val days: List<TripDayEntity>,
        val collections: List<PlaceCollectionEntity>,
        val tripBookings: List<TripBookingEntity>,
        val travelLegPreferences: List<TravelLegPreferenceEntity>,
    )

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

    suspend fun getPlaceDetail(
        sourceId: String? = null,
        name: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
    ) = providerCall {
        apiClient.getPlaceDetail(it, sourceId = sourceId, name = name, latitude = latitude, longitude = longitude)
    }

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
                        ticketFileStore?.clearNamespace(previous.namespaceKey)
                    }
                    sessionStore.saveSession(newSession)
                }
                if (previous != null && previous.namespaceKey != namespaceKey) {
                    bestEffortClearMaps { it.clearOtherSessions(namespaceKey) }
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
            bestEffortClearMaps { it.clearOtherSessions(activeSession.value?.namespaceKey) }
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
                for (id in dao.getTripsWithPrivateTickets(session.namespaceKey)) {
                    if (activeSession.value != session) break
                    refreshTripTickets(id)
                }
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
                if (activeSession.value == session && dao.getPrivateTickets(session.namespaceKey, tripId).isNotEmpty()) {
                    refreshTripTickets(tripId)
                }
                result
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.NotFound || result.error is ApiError.Forbidden) {
                    var removed = false
                    cacheMutex.withLock {
                        if (activeSession.value == session) {
                            dao.deleteTripAndPrivateData(session.namespaceKey, tripId)
                            ticketFileStore?.clearTrip(session.namespaceKey, tripId)
                            removed = true
                        }
                    }
                    if (removed) {
                        bestEffortClearMaps { it.clearTrip(session.namespaceKey, tripId) }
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
                var removed = false
                cacheMutex.withLock {
                    if (activeSession.value == session) {
                        dao.deleteTripAndPrivateData(session.namespaceKey, tripId)
                        ticketFileStore?.clearTrip(session.namespaceKey, tripId)
                        removed = true
                    }
                }
                if (removed) {
                    bestEffortClearMaps { it.clearTrip(session.namespaceKey, tripId) }
                }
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

    suspend fun upsertTravelLegPreference(
        tripId: String,
        request: WriteTravelLegPreferenceRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.upsertTravelLegPreference(session.serverUrl, session.token, tripId, request, now)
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

    suspend fun deleteTravelLegPreference(
        tripId: String,
        fromEndpoint: String,
        toEndpoint: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteTravelLegPreference(
                session.serverUrl,
                session.token,
                tripId,
                fromEndpoint,
                toEndpoint,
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

    suspend fun updateDay(
        tripId: String,
        date: String,
        request: WriteDayRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.updateDay(session.serverUrl, session.token, tripId, date, request, now)) {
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

    suspend fun createCollection(
        tripId: String,
        request: WriteCollectionRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.createCollection(session.serverUrl, session.token, tripId, request, now)) {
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

    suspend fun updateCollection(
        tripId: String,
        collectionId: String,
        request: WriteCollectionRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.updateCollection(session.serverUrl, session.token, tripId, collectionId, request, now)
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

    suspend fun deleteCollection(
        tripId: String,
        collectionId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteCollection(
                session.serverUrl,
                session.token,
                tripId,
                collectionId,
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

    suspend fun writeStay(tripId: String, stayId: String?, request: WriteStayRequest) =
        writeTripEvent { session, now -> apiClient.writeStay(session, tripId, stayId, request, now) }

    suspend fun writeTransport(tripId: String, transportId: String?, request: WriteTransportRequest) =
        writeTripEvent { session, now -> apiClient.writeTransport(session, tripId, transportId, request, now) }

    suspend fun writeDayOrigin(tripId: String, date: String, request: WriteDayOriginRequest) =
        writeTripEvent { session, now -> apiClient.writeDayOrigin(session, tripId, date, request, now) }

    suspend fun deleteTripEvent(tripId: String, collection: String, id: String, revision: Long) =
        writeTripEvent { session, now -> apiClient.deleteTripEvent(session, tripId, collection, id, revision, now) }

    private suspend fun writeTripEvent(block: suspend (ActiveSession, Instant) -> ApiResult<TripSnapshot>): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        val result = block(session, now)
        if (activeSession.value != session) return notSignedInFailure()
        when (result) {
            is ApiResult.Success -> persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
            is ApiResult.Failure -> handleAuthFailureIfNeeded(session, result.error)
        }
        return result
    }

    suspend fun createBooking(
        tripId: String,
        request: WriteBookingRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.createBooking(session.serverUrl, session.token, tripId, request, now)) {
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

    suspend fun updateBooking(
        tripId: String,
        bookingId: String,
        request: WriteBookingRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.updateBooking(session.serverUrl, session.token, tripId, bookingId, request, now)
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

    suspend fun deleteBooking(
        tripId: String,
        bookingId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteBooking(
                session.serverUrl,
                session.token,
                tripId,
                bookingId,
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

    suspend fun refreshTripTickets(tripId: String): ApiResult<List<Ticket>> = ticketRefreshMutex.withLock {
        val session = requireSession() ?: return@withLock notSignedInFailure()
        when (val result = apiClient.listTickets(session.serverUrl, session.token, tripId)) {
            is ApiResult.Success -> {
                cacheMutex.withLock cache@{
                    if (activeSession.value != session) return@cache
                    val existing = dao.getPrivateTickets(session.namespaceKey, tripId).associateBy { it.id }
                    val entities = result.data.map { ticket ->
                        val prior = existing[ticket.id]
                        PrivateTicketEntity(
                            namespaceKey = session.namespaceKey,
                            tripId = tripId,
                            id = ticket.id,
                            bookingId = ticket.bookingId,
                            uploaderId = ticket.uploaderId,
                            label = ticket.label,
                            holderIdsJson = cacheJson.encodeToString(ticket.holderIds),
                            recipientIdsJson = cacheJson.encodeToString(ticket.recipientIds),
                            url = ticket.url,
                            mediaType = ticket.mediaType,
                            sizeBytes = ticket.sizeBytes,
                            stopId = ticket.stopId,
                            stayId = ticket.stayId,
                            transportId = ticket.transportId,
                            transportSegmentId = ticket.transportSegmentId,
                            validFrom = ticket.validFrom,
                            validUntil = ticket.validUntil,
                            localFileName = prior?.localFileName,
                            localVerifiedBytes = prior?.localVerifiedBytes,
                            localVerifiedMediaType = prior?.localVerifiedMediaType,
                        )
                    }
                    dao.replacePrivateTicketsForTrip(session.namespaceKey, tripId, entities)
                    ticketFileStore?.reconcileTripFiles(
                        namespaceKey = session.namespaceKey,
                        tripId = tripId,
                        validTicketIds = result.data.filter { it.hasFile }.mapTo(mutableSetOf()) { it.id },
                    )
                }
                result
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.Forbidden || result.error is ApiError.NotFound) {
                    cacheMutex.withLock {
                        if (activeSession.value == session) {
                            dao.deletePrivateTicketsForTrip(session.namespaceKey, tripId)
                            ticketFileStore?.clearTrip(session.namespaceKey, tripId)
                        }
                    }
                }
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun createTicket(
        tripId: String,
        bookingId: String?,
        request: WriteTicketRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.createTicket(session.serverUrl, session.token, tripId, bookingId, request, now)
        ) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                refreshTripTickets(tripId)
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun updateTicket(
        tripId: String,
        ticketId: String,
        request: WriteTicketRequestDto,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.updateTicket(session.serverUrl, session.token, tripId, ticketId, request, now)
        ) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                refreshTripTickets(tripId)
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun archiveUnavailableTickets(tripId: String, bookingId: String, revision: Long): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (val result = apiClient.archiveUnavailableTickets(session.serverUrl, session.token, tripId, bookingId, revision, now)) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                refreshTripTickets(tripId)
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun deleteTicket(
        tripId: String,
        ticketId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> {
        val session = requireSession() ?: return notSignedInFailure()
        val now = clock.instant()
        return when (
            val result = apiClient.deleteTicket(
                session.serverUrl,
                session.token,
                tripId,
                ticketId,
                expectedRevision,
                now,
            )
        ) {
            is ApiResult.Success -> {
                persistSingleSnapshot(session.namespaceKey, result.data, now.toEpochMilli())
                ticketFileStore?.deleteTicketFile(session.namespaceKey, tripId, ticketId)
                refreshTripTickets(tripId)
                result
            }
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun downloadTicketFile(
        tripId: String,
        ticketId: String,
    ): ApiResult<VerifiedTicketFile> {
        val session = requireSession() ?: return notSignedInFailure()
        val store = ticketFileStore ?: return ApiResult.Failure(
            ApiError.ServerError(0, "ticket_storage_unavailable", "Private ticket storage is unavailable."),
        )
        return when (val result = apiClient.downloadTicketFile(session.serverUrl, session.token, tripId, ticketId)) {
            is ApiResult.Success -> {
                val saved = cacheMutex.withLock {
                    if (activeSession.value != session) return@withLock null
                    // A concurrent sync may have revoked or replaced the ticket during download.
                    val ticket = dao.getPrivateTicket(session.namespaceKey, tripId, ticketId) ?: return@withLock null
                    if (ticket.mediaType != result.data.mediaType ||
                        (ticket.sizeBytes != null && ticket.sizeBytes != result.data.bytes.size.toLong())
                    ) return@withLock null
                    val verified = store.saveVerifiedFile(
                        namespaceKey = session.namespaceKey,
                        tripId = tripId,
                        ticketId = ticketId,
                        declaredMediaType = result.data.mediaType,
                        bytes = result.data.bytes,
                    ) ?: return@withLock null
                    dao.updatePrivateTicketFileState(
                        namespaceKey = session.namespaceKey,
                        tripId = tripId,
                        ticketId = ticketId,
                        localFileName = verified.fileName,
                        localVerifiedBytes = verified.sizeBytes,
                        localVerifiedMediaType = verified.mediaType,
                    )
                    verified
                }
                if (saved == null) {
                    ApiResult.Failure(
                        ApiError.ServerError(
                            statusCode = 0,
                            code = "ticket_verification_failed",
                            userMessage = "Ticket file could not be verified on this device.",
                        ),
                    )
                } else {
                    ApiResult.Success(saved)
                }
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.Forbidden || result.error is ApiError.NotFound) {
                    cacheMutex.withLock {
                        if (activeSession.value == session) {
                            store.deleteTicketFile(session.namespaceKey, tripId, ticketId)
                            dao.deletePrivateTicket(session.namespaceKey, tripId, ticketId)
                        }
                    }
                }
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun verifyLocalTicketFile(tripId: String, ticketId: String): File? {
        val session = requireSession() ?: return null
        val store = ticketFileStore ?: return null
        val row = dao.getPrivateTicket(session.namespaceKey, tripId, ticketId) ?: return null
        val inspection = store.inspectStoredFile(
            namespaceKey = session.namespaceKey,
            tripId = tripId,
            ticket = row.toDomainTicket(),
            storedFileName = row.localFileName,
        )
        return if (inspection.result == LocalTicketCheckResult.VERIFIED) inspection.file else null
    }

    suspend fun removeLocalTicketFile(tripId: String, ticketId: String) {
        val session = requireSession() ?: return
        cacheMutex.withLock {
            if (activeSession.value != session) return@withLock
            ticketFileStore?.deleteTicketFile(session.namespaceKey, tripId, ticketId)
            dao.updatePrivateTicketFileState(
                namespaceKey = session.namespaceKey,
                tripId = tripId,
                ticketId = ticketId,
                localFileName = null,
                localVerifiedBytes = null,
                localVerifiedMediaType = null,
            )
        }
    }

    suspend fun removeAllLocalTicketFiles(tripId: String) {
        val session = requireSession() ?: return
        cacheMutex.withLock {
            if (activeSession.value != session) return@withLock
            ticketFileStore?.clearTrip(session.namespaceKey, tripId)
            dao.clearPrivateTicketFileStateForTrip(session.namespaceKey, tripId)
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
                        bestEffortClearMaps { it.clearOtherSessions(activeSession.value?.namespaceKey) }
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
            is ApiResult.Success -> {
                cacheMutex.withLock {
                    if (activeSession.value == session) {
                        dao.replaceTripMembersCache(
                            namespaceKey = session.namespaceKey,
                            tripId = tripId,
                            members = result.data.members.map { member ->
                                TripMemberCacheEntity(
                                    namespaceKey = session.namespaceKey,
                                    tripId = tripId,
                                    userId = member.user.id,
                                    username = member.user.username,
                                    displayName = member.user.displayName,
                                    role = member.role.apiValue,
                                    joinedAt = member.joinedAt,
                                )
                            },
                        )
                    }
                }
                result
            }
            is ApiResult.Failure -> {
                if (result.error is ApiError.NotFound || result.error is ApiError.Forbidden) {
                    var removed = false
                    cacheMutex.withLock {
                        if (activeSession.value == session) {
                            dao.deleteTripAndPrivateData(session.namespaceKey, tripId)
                            ticketFileStore?.clearTrip(session.namespaceKey, tripId)
                            removed = true
                        }
                    }
                    if (removed) {
                        bestEffortClearMaps { it.clearTrip(session.namespaceKey, tripId) }
                    }
                }
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun createTripInvitation(
        tripId: String,
        role: TripCollaboratorRole,
        expiresInDays: Int = 7,
    ): ApiResult<CreatedTripInvitation> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (
            val result = apiClient.createTripInvitation(
                session.serverUrl,
                session.token,
                tripId,
                CreateTripInvitationRequestDto(role = role.apiValue, expiresInDays = expiresInDays),
            )
        ) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                handleAuthFailureIfNeeded(session, result.error)
                result
            }
        }
    }

    suspend fun revokeTripInvitation(tripId: String, invitationId: String): ApiResult<Unit> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (
            val result = apiClient.revokeTripInvitation(
                session.serverUrl,
                session.token,
                tripId,
                invitationId,
            )
        ) {
            is ApiResult.Success -> result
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

    suspend fun removeTripMember(tripId: String, userId: String, revokeInvitations: Boolean = false): ApiResult<Unit> {
        val session = requireSession() ?: return notSignedInFailure()
        return when (val result = apiClient.removeTripMember(session.serverUrl, session.token, tripId, userId, revokeInvitations)) {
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
                var removed = false
                cacheMutex.withLock {
                    if (activeSession.value == session) {
                        dao.deleteTripAndPrivateData(session.namespaceKey, tripId)
                        ticketFileStore?.clearTrip(session.namespaceKey, tripId)
                        removed = true
                    }
                }
                if (removed) {
                    bestEffortClearMaps { it.clearTrip(session.namespaceKey, tripId) }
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
            bestEffortClearMaps { it.clearOtherSessions(activeSession.value?.namespaceKey) }
        }
    }

    private suspend fun bestEffortClearMaps(action: suspend (OfflineMapCleaner) -> Unit) {
        val cleaner = offlineMapCleaner ?: return
        try {
            action(cleaner)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            // Map cleanup is best-effort and will retry on next session check.
        } catch (_: LinkageError) {
            // Devices without native MapLibre support have no MapLibre offline packs.
        } catch (_: RuntimeException) {
            // Keep auth and cache cleanup resilient if MapLibre fails to initialize.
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
        val tripDayEntities = mutableListOf<TripDayEntity>()
        val collectionEntities = mutableListOf<PlaceCollectionEntity>()
        val tripBookingEntities = mutableListOf<TripBookingEntity>()
        val travelPrefEntities = mutableListOf<TravelLegPreferenceEntity>()

        for (snapshot in snapshots) {
            mapItems += snapshot.toMapItems(namespaceKey)
            tripEntities += snapshot.toTripEntity(namespaceKey, refreshedAtMillis)
            val (stops, bookings) = snapshot.toStopAndBookingEntities(namespaceKey)
            stopEntities += stops
            bookingEntities += bookings
            tripDayEntities += snapshot.toTripDayEntities(namespaceKey)
            collectionEntities += snapshot.toPlaceCollectionEntities(namespaceKey)
            tripBookingEntities += snapshot.toTripBookingEntities(namespaceKey)
            travelPrefEntities += snapshot.toTravelLegPreferenceEntities(namespaceKey)
        }

        val removedTripIds = cacheMutex.withLock {
            if (activeSession.value?.namespaceKey != namespaceKey) return@withLock emptyList()
            val removed = dao.replaceNamespaceSnapshots(
                namespaceKey = namespaceKey,
                trips = tripEntities,
                stops = stopEntities,
                bookings = bookingEntities,
                refreshedAtEpochMillis = refreshedAtMillis,
                mapItems = mapItems,
                tripDays = tripDayEntities,
                placeCollections = collectionEntities,
                tripBookings = tripBookingEntities,
                travelLegPreferences = travelPrefEntities,
            )
            removed.forEach { removedId ->
                ticketFileStore?.clearTrip(namespaceKey, removedId)
            }
            removed
        }
        removedTripIds.forEach { removedId ->
            bestEffortClearMaps { it.clearTrip(namespaceKey, removedId) }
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
                tripDays = snapshot.toTripDayEntities(namespaceKey),
                placeCollections = snapshot.toPlaceCollectionEntities(namespaceKey),
                tripBookings = snapshot.toTripBookingEntities(namespaceKey),
                travelLegPreferences = snapshot.toTravelLegPreferenceEntities(namespaceKey),
            )
        }
    }

    private fun TripSnapshot.toTravelLegPreferenceEntities(namespaceKey: String): List<TravelLegPreferenceEntity> =
        travelLegPreferences.map { pref ->
            TravelLegPreferenceEntity(
                namespaceKey = namespaceKey,
                tripId = trip.id,
                fromEndpoint = pref.fromEndpoint,
                toEndpoint = pref.toEndpoint,
                mode = pref.mode.apiValue,
                manualDurationMinutes = pref.manualDurationMinutes,
                updatedAt = pref.updatedAt,
            )
        }

    private fun TripSnapshot.toTripDayEntities(namespaceKey: String): List<TripDayEntity> =
        days.mapNotNull { day ->
            val hasMetadata = !day.title.isNullOrBlank() || !day.notes.isNullOrBlank()
            if (hasMetadata || day.stops.isNotEmpty() || day.origin != null) {
                TripDayEntity(
                    namespaceKey = namespaceKey,
                    tripId = trip.id,
                    date = day.date,
                    title = day.title?.takeIf { it.isNotBlank() },
                    notes = day.notes?.takeIf { it.isNotBlank() },
                    originJson = day.origin?.let { cacheJson.encodeToString(it) },
                )
            } else {
                null
            }
        }

    private fun TripSnapshot.toPlaceCollectionEntities(namespaceKey: String): List<PlaceCollectionEntity> =
        collections.mapIndexed { index, collection ->
            PlaceCollectionEntity(
                namespaceKey = namespaceKey,
                tripId = trip.id,
                id = collection.id,
                sortOrder = index,
                name = collection.name,
                placeIdsJson = cacheJson.encodeToString(collection.placeIds),
            )
        }

    private fun TripSnapshot.toTripBookingEntities(namespaceKey: String): List<TripBookingEntity> =
        bookings.mapIndexed { index, booking ->
            TripBookingEntity(
                namespaceKey = namespaceKey,
                tripId = trip.id,
                id = booking.id,
                sortOrder = index,
                title = booking.title,
                category = booking.category.apiValue,
                stopIdsJson = cacheJson.encodeToString(booking.stopIds),
                stayIdsJson = cacheJson.encodeToString(booking.stayIds),
                transportIdsJson = cacheJson.encodeToString(booking.transportIds),
                provider = booking.provider,
                referenceCode = booking.referenceCode,
                url = booking.url,
                notes = booking.notes,
                startDate = booking.start?.date,
                startTime = booking.start?.time,
                startTimeZone = booking.start?.timeZone,
                endDate = booking.end?.date,
                endTime = booking.end?.time,
                endTimeZone = booking.end?.timeZone,
            )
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
        tripEventsJson = cacheJson.encodeToString(CachedTripEvents(stays, transports)),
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
                    durationMinutes = stop.durationMinutes,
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
                    savedPlaceId = stop.savedPlaceId,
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
        dayEntities: List<TripDayEntity>,
        collectionEntities: List<PlaceCollectionEntity>,
        tripBookingEntities: List<TripBookingEntity>,
        travelLegPreferenceEntities: List<TravelLegPreferenceEntity> = emptyList(),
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
                durationMinutes = s.durationMinutes,
                location = loc,
                arrivalLocation = arrLoc,
                notes = s.notes,
                bookings = stopBookings,
                createdAt = s.createdAt,
                updatedAt = s.updatedAt,
                savedPlaceId = s.savedPlaceId,
            )
        }

        val stopsByDate = domainStops.groupBy { it.dayDate }
        val dayMetaByDate = dayEntities.associateBy { it.date }
        val allDates = (stopsByDate.keys + dayMetaByDate.keys).sorted()
        val days = allDates.map { date ->
            val meta = dayMetaByDate[date]
            ItineraryDay(
                date = date,
                stops = stopsByDate[date].orEmpty().sortedBy { it.position },
                title = meta?.title,
                notes = meta?.notes,
                origin = meta?.originJson?.let { cacheJson.decodeFromString<DayOrigin>(it) },
            )
        }

        val collections = collectionEntities
            .sortedBy { it.sortOrder }
            .map { entity ->
                PlaceCollection(
                    id = entity.id,
                    name = entity.name,
                    placeIds = try {
                        cacheJson.decodeFromString<List<String>>(entity.placeIdsJson)
                    } catch (_: Exception) {
                        emptyList()
                    },
                )
            }

        val tripBookings = tripBookingEntities
            .sortedBy { it.sortOrder }
            .map { entity ->
                val startMoment = if (entity.startDate != null && entity.startTime != null) {
                    LocalMoment(date = entity.startDate, time = entity.startTime, timeZone = entity.startTimeZone)
                } else {
                    null
                }
                val endMoment = if (entity.endDate != null && entity.endTime != null) {
                    LocalMoment(date = entity.endDate, time = entity.endTime, timeZone = entity.endTimeZone)
                } else {
                    null
                }
                TripBooking(
                    id = entity.id,
                    title = entity.title,
                    category = BookingCategory.fromApi(entity.category),
                    stayIds = entity.stayIdsJson?.let { cacheJson.decodeFromString<List<String>>(it) }.orEmpty(),
                    transportIds = entity.transportIdsJson?.let { cacheJson.decodeFromString<List<String>>(it) }.orEmpty(),
                    stopIds = try {
                        cacheJson.decodeFromString<List<String>>(entity.stopIdsJson)
                    } catch (_: Exception) {
                        emptyList()
                    },
                    provider = entity.provider,
                    referenceCode = entity.referenceCode,
                    url = entity.url,
                    notes = entity.notes,
                    start = startMoment,
                    end = endMoment,
                )
            }

        val events = tripEntity.tripEventsJson?.let { cacheJson.decodeFromString<CachedTripEvents>(it) }
        return TripSnapshot(
            stays = events?.stays.orEmpty(),
            transports = events?.transports.orEmpty(),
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
            collections = collections,
            bookings = tripBookings,
            travelLegPreferences = travelLegPreferenceEntities.map { entity ->
                TravelLegPreference(
                    fromEndpoint = entity.fromEndpoint,
                    toEndpoint = entity.toEndpoint,
                    mode = TravelLegMode.fromApi(entity.mode),
                    manualDurationMinutes = entity.manualDurationMinutes,
                    updatedAt = entity.updatedAt,
                )
            },
            snapshotVersion = tripEntity.snapshotVersion,
            generatedAt = tripEntity.generatedAt,
            lastRefreshedAt = Instant.ofEpochMilli(tripEntity.lastRefreshedAtEpochMillis),
        )
    }

    private fun PrivateTicketEntity.toDomainTicket(): Ticket = Ticket(
        id = id,
        bookingId = bookingId,
        uploaderId = uploaderId,
        label = label,
        holderIds = try {
            cacheJson.decodeFromString<List<String>>(holderIdsJson)
        } catch (_: Exception) {
            emptyList()
        },
        recipientIds = try {
            cacheJson.decodeFromString<List<String>>(recipientIdsJson)
        } catch (_: Exception) {
            emptyList()
        },
        url = url,
        mediaType = mediaType,
        stopId = stopId,
        stayId = stayId,
        transportId = transportId,
        transportSegmentId = transportSegmentId,
        validFrom = validFrom,
        validUntil = validUntil,
        sizeBytes = sizeBytes,
    )

    private fun PrivateTicketEntity.toTicketWithOfflineState(namespaceKey: String): TicketWithOfflineState {
        val ticket = toDomainTicket()
        if (!ticket.hasFile) {
            return TicketWithOfflineState(
                ticket = ticket,
                offlineStatus = if (ticket.isIssuerOnly) {
                    TicketOfflineStatus.ISSUER_ONLY
                } else {
                    TicketOfflineStatus.NOT_DOWNLOADED
                },
            )
        }
        val store = ticketFileStore
            ?: return TicketWithOfflineState(ticket = ticket, offlineStatus = TicketOfflineStatus.NOT_DOWNLOADED)
        val inspection = store.inspectStoredFile(
            namespaceKey = namespaceKey,
            tripId = tripId,
            ticket = ticket,
            storedFileName = localFileName,
        )
        return when (inspection.result) {
            LocalTicketCheckResult.VERIFIED -> TicketWithOfflineState(
                ticket = ticket,
                offlineStatus = TicketOfflineStatus.AVAILABLE_OFFLINE,
                localFilePath = inspection.file?.absolutePath,
            )
            LocalTicketCheckResult.OUTDATED -> TicketWithOfflineState(
                ticket = ticket,
                offlineStatus = TicketOfflineStatus.OUTDATED,
                localFilePath = inspection.file?.absolutePath,
            )
            LocalTicketCheckResult.MISSING -> TicketWithOfflineState(
                ticket = ticket,
                offlineStatus = TicketOfflineStatus.NOT_DOWNLOADED,
            )
        }
    }
}
