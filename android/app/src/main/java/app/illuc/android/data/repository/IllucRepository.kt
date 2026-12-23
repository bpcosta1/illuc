package app.illuc.android.data.repository

import app.illuc.android.BuildConfig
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
import app.illuc.android.data.api.UpdateTripPayload
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.auth.SessionStore
import app.illuc.android.data.local.BookingEntity
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.StopEntity
import app.illuc.android.data.local.SyncMetadataEntity
import app.illuc.android.data.local.TripEntity
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.BookingReference
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.SyncMetadata
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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
                ) { tripEntity, stopEntities, bookingEntities ->
                    if (tripEntity == null) {
                        null
                    } else {
                        assembleSnapshot(tripEntity, stopEntities, bookingEntities)
                    }
                }
            }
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
        password: String,
        deviceName: String?,
    ): SignInResult {
        val normalizedUrl = when (val validation = ServerUrlNormalizer.normalize(rawServerUrl, allowDebugLocalHttp)) {
            is ServerUrlValidation.Invalid -> return SignInResult.UrlInvalid(validation.message)
            is ServerUrlValidation.Valid -> validation.normalizedUrl
        }

        if (password.isEmpty()) {
            return SignInResult.InvalidCredentials("Enter the instance password.")
        }

        // First confirm connectivity and Illuc API compatibility so connection errors are never confused with wrong password.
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
            }
        }

        return when (val loginResult = apiClient.login(normalizedUrl, password, deviceName)) {
            is ApiResult.Failure -> when (val err = loginResult.error) {
                is ApiError.ConnectionFailed -> SignInResult.ConnectionError(err.userMessage)
                is ApiError.Unauthorized -> SignInResult.InvalidCredentials(
                    "Incorrect instance password. Check the password and try again.",
                )
                is ApiError.Validation -> SignInResult.InvalidCredentials(err.userMessage)
                else -> SignInResult.ServerProblem(err.userMessage)
            }
            is ApiResult.Success -> {
                val dto = loginResult.data
                val namespaceKey = SecureSessionStore.computeNamespaceKey(normalizedUrl, dto.sessionId)
                val previous = sessionStore.activeSession.value
                if (previous != null && previous.namespaceKey != namespaceKey) {
                    dao.clearNamespace(previous.namespaceKey)
                }
                val newSession = ActiveSession(
                    serverUrl = normalizedUrl,
                    sessionId = dto.sessionId,
                    token = dto.token,
                    deviceName = dto.deviceName,
                    createdAt = dto.createdAt,
                    expiresAt = dto.expiresAt,
                    namespaceKey = namespaceKey,
                )
                _sessionExpiredMessage.value = null
                sessionStore.saveSession(newSession)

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
            dao.clearNamespace(current.namespaceKey)
        }
        // Ensure zero offline itineraries remain readable after sign-out.
        dao.clearAll()
        sessionStore.clearSession()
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

    suspend fun refreshTrip(tripId: String): ApiResult<TripFetchResult> {
        val session = requireSession() ?: return ApiResult.Failure(
            ApiError.Unauthorized("not_signed_in", "Sign in to refresh this trip."),
        )
        val cached = dao.getTrip(session.namespaceKey, tripId)
        val ifNoneMatch = cached?.let { "\"rev-${it.revision}\"" }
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
                    is TripFetchResult.NotModified -> {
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
                    dao.deleteTrip(session.namespaceKey, tripId)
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
                    dao.clearAll()
                    sessionStore.clearSession()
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
        if (error is ApiError.Unauthorized) {
            dao.clearNamespace(session.namespaceKey)
            dao.clearAll()
            sessionStore.clearSession()
            _sessionExpiredMessage.value =
                "Your session expired or was revoked. Local cached trips were cleared; sign in again to continue."
        }
    }

    private suspend fun persistAllSnapshots(
        namespaceKey: String,
        snapshots: List<TripSnapshot>,
        refreshedAtMillis: Long,
    ) {
        val tripEntities = mutableListOf<TripEntity>()
        val stopEntities = mutableListOf<StopEntity>()
        val bookingEntities = mutableListOf<BookingEntity>()

        for (snapshot in snapshots) {
            tripEntities += snapshot.toTripEntity(namespaceKey, refreshedAtMillis)
            val (stops, bookings) = snapshot.toStopAndBookingEntities(namespaceKey)
            stopEntities += stops
            bookingEntities += bookings
        }

        dao.replaceNamespaceSnapshots(
            namespaceKey = namespaceKey,
            trips = tripEntities,
            stops = stopEntities,
            bookings = bookingEntities,
            refreshedAtEpochMillis = refreshedAtMillis,
        )
    }

    private suspend fun persistSingleSnapshot(
        namespaceKey: String,
        snapshot: TripSnapshot,
        refreshedAtMillis: Long,
    ) {
        val tripEntity = snapshot.toTripEntity(namespaceKey, refreshedAtMillis)
        val (stops, bookings) = snapshot.toStopAndBookingEntities(namespaceKey)
        dao.replaceTripSnapshot(
            namespaceKey = namespaceKey,
            trip = tripEntity,
            stops = stops,
            bookings = bookings,
            refreshedAtEpochMillis = refreshedAtMillis,
        )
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
                    arrivalLocationName = stop.arrivalLocation?.name,
                    arrivalLocationAddress = stop.arrivalLocation?.address,
                    arrivalLocationLatitude = stop.arrivalLocation?.latitude,
                    arrivalLocationLongitude = stop.arrivalLocation?.longitude,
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
                )
            }
            val arrLoc = s.arrivalLocationName?.let {
                PlaceLocation(
                    name = it,
                    address = s.arrivalLocationAddress,
                    latitude = s.arrivalLocationLatitude,
                    longitude = s.arrivalLocationLongitude,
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
            ),
            days = days,
            snapshotVersion = tripEntity.snapshotVersion,
            generatedAt = tripEntity.generatedAt,
            lastRefreshedAt = Instant.ofEpochMilli(tripEntity.lastRefreshedAtEpochMillis),
        )
    }
}
