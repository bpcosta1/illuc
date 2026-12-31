package app.illuc.android.data.repository

import app.illuc.android.data.model.PlannerRequest
import app.illuc.android.data.model.ApplyPlannerRequest
import app.illuc.android.BuildConfig
import app.illuc.android.data.api.AddSavedPlace
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.CreateStopRequestDto
import app.illuc.android.data.api.CreateTripRequestDto
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.api.MapLookup
import app.illuc.android.data.api.MoveStopRequestDto
import app.illuc.android.data.api.ReorderDayStopsRequestDto
import app.illuc.android.data.api.SaveRoute
import app.illuc.android.data.api.StopMutationResult
import app.illuc.android.data.api.TripFetchResult
import app.illuc.android.data.api.UpdateStopPayload
import app.illuc.android.data.api.UpdateTripPayload
import app.illuc.android.data.api.WriteBookingRequestDto
import app.illuc.android.data.api.WriteCollectionRequestDto
import app.illuc.android.data.api.WriteDayOriginRequest
import app.illuc.android.data.api.WriteDayRequestDto
import app.illuc.android.data.api.WriteSavedPlace
import app.illuc.android.data.api.WriteStayRequest
import app.illuc.android.data.api.WriteTicketRequestDto
import app.illuc.android.data.api.WriteTransportRequest
import app.illuc.android.data.api.WriteTravelLegPreferenceRequestDto
import app.illuc.android.data.auth.SessionStore
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.TicketFileStore
import app.illuc.android.data.local.VerifiedTicketFile
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.CreatedTripInvitation
import app.illuc.android.data.model.ExploreResponse
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.SyncMetadata
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripMembersInfo
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.data.model.TripWeather
import app.illuc.android.data.model.UserSummary
import app.illuc.android.ui.maps.OfflineMapCleaner
import java.io.File
import java.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex

class IllucRepository(
    apiClient: IllucApiClient,
    dao: IllucDao,
    private val sessionStore: SessionStore,
    clock: Clock = Clock.systemUTC(),
    allowDebugLocalHttp: Boolean = BuildConfig.DEBUG,
    ticketFileStore: TicketFileStore? = null,
    offlineMapCleaner: OfflineMapCleaner? = null,
) {
    // Coordinate cache writes and access changes across all domains.
    private val cacheMutex = Mutex()
    private val cacheJson = IllucApiClient.defaultJson()
    private val offlineMaps = RepositoryOfflineMaps(offlineMapCleaner)
    private val sessions = RepositorySessions(
        apiClient,
        dao,
        sessionStore,
        cacheMutex,
        ticketFileStore,
        offlineMaps,
        allowDebugLocalHttp,
    )
    private val tripCache = OfflineTripCache(dao, sessions, cacheMutex, cacheJson, ticketFileStore, offlineMaps)
    private val snapshotReader = TripSnapshotReader(dao, sessions, cacheJson)
    private val tickets = PrivateTicketRepository(
        apiClient,
        dao,
        clock,
        sessions,
        tripCache,
        cacheMutex,
        cacheJson,
        ticketFileStore,
    )
    private val tripSync = TripSyncRepository(apiClient, dao, clock, sessions, tripCache, cacheMutex, tickets)
    private val itinerary = ItineraryRepository(apiClient, clock, sessions, tripCache)
    private val tripContent = TripContentRepository(apiClient, clock, sessions, tripCache)
    private val tripMaps = TripMapsRepository(apiClient, dao, clock, sessions, tripCache, cacheMutex, cacheJson)
    private val tripWeather = TripWeatherRepository(apiClient, dao, clock, sessions, cacheMutex, cacheJson)
    private val ticketFiles = OfflineTicketFiles(apiClient, dao, sessions, cacheMutex, cacheJson, ticketFileStore)
    private val sharing = TripSharingRepository(apiClient, dao, sessions, tripCache, cacheMutex, tripSync)

    val activeSession: StateFlow<ActiveSession?> = sessions.activeSession
    val themePreference: StateFlow<ThemePreference> = sessionStore.themePreference
    val temperatureUnitPreference: StateFlow<TemperatureUnitPreference> = sessionStore.temperatureUnitPreference
    val mapAppearance = sessionStore.mapAppearance
    val reduceTransparency: StateFlow<Boolean> = sessionStore.reduceTransparency
    val autoRoutingEnabled: StateFlow<Boolean> = sessionStore.autoRoutingEnabled
    val lastServerUrl: StateFlow<String> = sessionStore.lastServerUrl
    val sessionExpiredMessage: StateFlow<String?> = sessions.sessionExpiredMessage

    fun dismissSessionExpiredMessage() = sessions.dismissSessionExpiredMessage()

    fun loadPlanningDraft(key: String): String? = sessionStore.loadPlanningDraft(key)

    fun savePlanningDraft(key: String, payload: String?) = sessionStore.savePlanningDraft(key, payload)

    fun setMapAppearance(appearance: MapAppearance) = sessionStore.setMapAppearance(appearance)

    fun setThemePreference(preference: ThemePreference) {
        sessionStore.setThemePreference(preference)
    }

    fun setTemperatureUnitPreference(preference: TemperatureUnitPreference) {
        sessionStore.setTemperatureUnitPreference(preference)
    }

    fun setReduceTransparency(enabled: Boolean) {
        sessionStore.setReduceTransparency(enabled)
    }

    fun setAutoRoutingEnabled(enabled: Boolean) {
        sessionStore.setAutoRoutingEnabled(enabled)
    }

    fun observeTrips(): Flow<List<TripSummary>> = snapshotReader.observeTrips()

    fun observeSyncMetadata(): Flow<SyncMetadata> = snapshotReader.observeSyncMetadata()

    fun observeTripSnapshot(tripId: String): Flow<TripSnapshot?> = snapshotReader.observeTripSnapshot(tripId)

    fun observeTripTickets(tripId: String): Flow<List<TicketWithOfflineState>> = ticketFiles.observeTripTickets(tripId)

    fun observeTripMembersCache(tripId: String): Flow<List<TripMember>> = sharing.observeTripMembersCache(tripId)

    fun observeMapsConfig(): Flow<MapsConfig?> = tripMaps.observeMapsConfig()

    suspend fun refreshMapsConfig(): ApiResult<MapsConfig> = tripMaps.refreshMapsConfig()

    fun observeTripWeather(tripId: String): Flow<TripWeather?> = tripWeather.observeTripWeather(tripId)

    suspend fun refreshTripWeather(tripId: String, force: Boolean = false): ApiResult<TripWeather> =
        tripWeather.refreshTripWeather(tripId, force)

    suspend fun lookupLocations(lookup: MapLookup, parameters: Map<String, String>) =
        tripMaps.lookupLocations(lookup, parameters)

    internal suspend fun previewPlan(tripId: String, request: PlannerRequest) = itinerary.previewPlan(tripId, request)

    internal suspend fun applyPlan(tripId: String, request: ApplyPlannerRequest) = itinerary.applyPlan(tripId, request)

    suspend fun getTripExplore(
        tripId: String,
        date: String? = null,
        afterStopId: String? = null,
        beforeStopId: String? = null,
        rainy: Boolean = false,
    ): ApiResult<ExploreResponse> = tripMaps.getTripExplore(tripId, date, afterStopId, beforeStopId, rainy)

    suspend fun setTripExploreDismissal(tripId: String, key: String, dismissed: Boolean): ApiResult<Unit> =
        tripMaps.setTripExploreDismissal(tripId, key, dismissed)

    suspend fun getPlaceDetail(
        sourceId: String? = null,
        name: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
    ) =
        tripMaps.getPlaceDetail(sourceId, name, latitude, longitude)

    suspend fun calculateRoute(request: RouteRequest) = tripMaps.calculateRoute(request)

    suspend fun writeSavedPlace(tripId: String, placeId: String?, request: WriteSavedPlace) =
        tripMaps.writeSavedPlace(tripId, placeId, request)

    suspend fun addSavedPlace(tripId: String, placeId: String, request: AddSavedPlace) =
        tripMaps.addSavedPlace(tripId, placeId, request)

    suspend fun saveMapRoute(tripId: String, request: SaveRoute) = tripMaps.saveMapRoute(tripId, request)

    suspend fun deleteMapItem(tripId: String, itemId: String, revision: Long, route: Boolean) =
        tripMaps.deleteMapItem(tripId, itemId, revision, route)

    suspend fun probeServer(rawServerUrl: String): ApiResult<ServerInfo> = sessions.probeServer(rawServerUrl)

    suspend fun signIn(
        rawServerUrl: String,
        username: String,
        password: String,
        deviceName: String?,
    ): SignInResult =
        sessions.signIn(rawServerUrl, username, password, deviceName, tripSync::refreshAllTrips)

    suspend fun signOut() = sessions.signOut()

    suspend fun refreshAllTrips(): ApiResult<List<TripSnapshot>> = tripSync.refreshAllTrips()

    suspend fun refreshTrip(tripId: String, forceFullFetch: Boolean = false): ApiResult<TripFetchResult> =
        tripSync.refreshTrip(tripId, forceFullFetch)

    suspend fun createTrip(request: CreateTripRequestDto): ApiResult<TripSnapshot> = tripSync.createTrip(request)

    suspend fun updateTrip(tripId: String, payload: UpdateTripPayload): ApiResult<TripSnapshot> =
        tripSync.updateTrip(tripId, payload)

    suspend fun deleteTrip(tripId: String, expectedRevision: Long): ApiResult<Unit> =
        tripSync.deleteTrip(tripId, expectedRevision)

    suspend fun createStop(tripId: String, request: CreateStopRequestDto): ApiResult<StopMutationResult> =
        itinerary.createStop(tripId, request)

    suspend fun updateStop(
        tripId: String,
        stopId: String,
        payload: UpdateStopPayload,
    ): ApiResult<StopMutationResult> =
        itinerary.updateStop(tripId, stopId, payload)

    suspend fun deleteStop(
        tripId: String,
        stopId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> =
        itinerary.deleteStop(tripId, stopId, expectedRevision)

    suspend fun moveStop(
        tripId: String,
        stopId: String,
        request: MoveStopRequestDto,
    ): ApiResult<TripSnapshot> =
        itinerary.moveStop(tripId, stopId, request)

    suspend fun reorderDayStops(
        tripId: String,
        request: ReorderDayStopsRequestDto,
    ): ApiResult<TripSnapshot> =
        itinerary.reorderDayStops(tripId, request)

    suspend fun upsertTravelLegPreference(
        tripId: String,
        request: WriteTravelLegPreferenceRequestDto,
    ): ApiResult<TripSnapshot> =
        itinerary.upsertTravelLegPreference(tripId, request)

    suspend fun deleteTravelLegPreference(
        tripId: String,
        fromEndpoint: String,
        toEndpoint: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> =
        itinerary.deleteTravelLegPreference(tripId, fromEndpoint, toEndpoint, expectedRevision)

    suspend fun updateDay(
        tripId: String,
        date: String,
        request: WriteDayRequestDto,
    ): ApiResult<TripSnapshot> =
        itinerary.updateDay(tripId, date, request)

    suspend fun createCollection(
        tripId: String,
        request: WriteCollectionRequestDto,
    ): ApiResult<TripSnapshot> =
        tripContent.createCollection(tripId, request)

    suspend fun updateCollection(
        tripId: String,
        collectionId: String,
        request: WriteCollectionRequestDto,
    ): ApiResult<TripSnapshot> =
        tripContent.updateCollection(tripId, collectionId, request)

    suspend fun deleteCollection(
        tripId: String,
        collectionId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> =
        tripContent.deleteCollection(tripId, collectionId, expectedRevision)

    suspend fun writeStay(tripId: String, stayId: String?, request: WriteStayRequest) =
        tripContent.writeStay(tripId, stayId, request)

    suspend fun writeTransport(tripId: String, transportId: String?, request: WriteTransportRequest) =
        tripContent.writeTransport(tripId, transportId, request)

    suspend fun writeDayOrigin(tripId: String, date: String, request: WriteDayOriginRequest) =
        tripContent.writeDayOrigin(tripId, date, request)

    suspend fun deleteTripEvent(tripId: String, collection: String, id: String, revision: Long) =
        tripContent.deleteTripEvent(tripId, collection, id, revision)

    suspend fun createBooking(
        tripId: String,
        request: WriteBookingRequestDto,
    ): ApiResult<TripSnapshot> =
        tripContent.createBooking(tripId, request)

    suspend fun updateBooking(
        tripId: String,
        bookingId: String,
        request: WriteBookingRequestDto,
    ): ApiResult<TripSnapshot> =
        tripContent.updateBooking(tripId, bookingId, request)

    suspend fun deleteBooking(
        tripId: String,
        bookingId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> =
        tripContent.deleteBooking(tripId, bookingId, expectedRevision)

    suspend fun refreshTripTickets(tripId: String): ApiResult<List<Ticket>> = tickets.refreshTripTickets(tripId)

    suspend fun createTicket(
        tripId: String,
        bookingId: String?,
        request: WriteTicketRequestDto,
    ): ApiResult<TripSnapshot> =
        tickets.createTicket(tripId, bookingId, request)

    suspend fun updateTicket(
        tripId: String,
        ticketId: String,
        request: WriteTicketRequestDto,
    ): ApiResult<TripSnapshot> =
        tickets.updateTicket(tripId, ticketId, request)

    suspend fun archiveUnavailableTickets(tripId: String, bookingId: String, revision: Long): ApiResult<TripSnapshot> =
        tickets.archiveUnavailableTickets(tripId, bookingId, revision)

    suspend fun deleteTicket(
        tripId: String,
        ticketId: String,
        expectedRevision: Long,
    ): ApiResult<TripSnapshot> =
        tickets.deleteTicket(tripId, ticketId, expectedRevision)

    suspend fun downloadTicketFile(
        tripId: String,
        ticketId: String,
    ): ApiResult<VerifiedTicketFile> =
        ticketFiles.downloadTicketFile(tripId, ticketId)

    suspend fun verifyLocalTicketFile(tripId: String, ticketId: String): File? =
        ticketFiles.verifyLocalTicketFile(tripId, ticketId)

    suspend fun removeLocalTicketFile(tripId: String, ticketId: String) =
        ticketFiles.removeLocalTicketFile(tripId, ticketId)

    suspend fun removeAllLocalTicketFiles(tripId: String) = ticketFiles.removeAllLocalTicketFiles(tripId)

    suspend fun listSessions(): ApiResult<List<SessionInfo>> = sessions.listSessions()

    suspend fun revokeSession(sessionId: String): ApiResult<Unit> = sessions.revokeSession(sessionId)

    suspend fun searchUsers(query: String? = null): ApiResult<List<UserSummary>> = sharing.searchUsers(query)

    suspend fun listTripMembers(tripId: String): ApiResult<TripMembersInfo> = sharing.listTripMembers(tripId)

    suspend fun createTripInvitation(
        tripId: String,
        role: TripCollaboratorRole,
        expiresInDays: Int = 7,
    ): ApiResult<CreatedTripInvitation> =
        sharing.createTripInvitation(tripId, role, expiresInDays)

    suspend fun revokeTripInvitation(tripId: String, invitationId: String): ApiResult<Unit> =
        sharing.revokeTripInvitation(tripId, invitationId)

    suspend fun updateTripMemberRole(
        tripId: String,
        userId: String,
        role: TripCollaboratorRole,
    ): ApiResult<TripMember> =
        sharing.updateTripMemberRole(tripId, userId, role)

    suspend fun removeTripMember(tripId: String, userId: String, revokeInvitations: Boolean = false): ApiResult<Unit> =
        sharing.removeTripMember(tripId, userId, revokeInvitations)

    suspend fun transferTripOwnership(tripId: String, newOwnerUserId: String): ApiResult<TripMembersInfo> =
        sharing.transferTripOwnership(tripId, newOwnerUserId)

    suspend fun leaveTrip(tripId: String): ApiResult<Unit> = sharing.leaveTrip(tripId)
}
