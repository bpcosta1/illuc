package app.illuc.android.data.api

import app.illuc.android.BuildConfig
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.CreatedTripInvitation
import app.illuc.android.data.model.ExploreResponse
import app.illuc.android.data.model.HealthInfo
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteRequest
import app.illuc.android.data.model.RouteResponse
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripMembersInfo
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.data.model.TripWeather
import app.illuc.android.data.model.UserSummary
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

class IllucApiClient(
    httpClient: OkHttpClient = defaultOkHttpClient(),
    json: Json = defaultJson(),
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    allowDebugLocalHttp: Boolean = BuildConfig.DEBUG,
) {
    private val http = ApiHttpTransport(httpClient, json, ioDispatcher, allowDebugLocalHttp)
    private val account = AccountEndpoints(http)
    private val sharing = TripSharingEndpoints(http)
    private val trips = TripEndpoints(http)
    private val itinerary = ItineraryEndpoints(http)
    private val tripContent = TripContentEndpoints(http)
    private val tickets = TicketEndpoints(http, httpClient, ioDispatcher)
    private val maps = MapEndpoints(http)
    private val explore = ExploreEndpoints(http)
    internal val planner = PlannerEndpoints(http)
    private val weather = WeatherEndpoints(http)

    suspend fun getHealth(serverUrl: String): ApiResult<HealthInfo> = account.getHealth(serverUrl)

    suspend fun getServerInfo(serverUrl: String): ApiResult<ServerInfo> = account.getServerInfo(serverUrl)

    suspend fun login(
        serverUrl: String,
        username: String,
        password: String,
        deviceName: String?,
    ): ApiResult<LoginResponseDto> =
        account.login(serverUrl, username, password, deviceName)

    suspend fun searchUsers(
        serverUrl: String,
        token: String,
        query: String? = null,
    ): ApiResult<List<UserSummary>> =
        sharing.searchUsers(serverUrl, token, query)

    suspend fun listTripMembers(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<TripMembersInfo> =
        sharing.listTripMembers(serverUrl, token, tripId)

    suspend fun createTripInvitation(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: CreateTripInvitationRequestDto,
    ): ApiResult<CreatedTripInvitation> =
        sharing.createTripInvitation(serverUrl, token, tripId, requestDto)

    suspend fun revokeTripInvitation(
        serverUrl: String,
        token: String,
        tripId: String,
        invitationId: String,
    ): ApiResult<Unit> =
        sharing.revokeTripInvitation(serverUrl, token, tripId, invitationId)

    suspend fun updateTripMemberRole(
        serverUrl: String,
        token: String,
        tripId: String,
        userId: String,
        requestDto: UpdateTripMemberRequestDto,
    ): ApiResult<TripMember> =
        sharing.updateTripMemberRole(serverUrl, token, tripId, userId, requestDto)

    suspend fun removeTripMember(
        serverUrl: String,
        token: String,
        tripId: String,
        userId: String,
        revokeInvitations: Boolean = false,
    ): ApiResult<Unit> =
        sharing.removeTripMember(serverUrl, token, tripId, userId, revokeInvitations)

    suspend fun transferTripOwnership(
        serverUrl: String,
        token: String,
        tripId: String,
        newOwnerUserId: String,
    ): ApiResult<TripMembersInfo> =
        sharing.transferTripOwnership(serverUrl, token, tripId, newOwnerUserId)

    suspend fun leaveTrip(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<Unit> =
        sharing.leaveTrip(serverUrl, token, tripId)

    suspend fun getCurrentSession(serverUrl: String, token: String): ApiResult<SessionInfo> =
        account.getCurrentSession(serverUrl, token)

    suspend fun listSessions(serverUrl: String, token: String): ApiResult<List<SessionInfo>> =
        account.listSessions(serverUrl, token)

    suspend fun logout(serverUrl: String, token: String): ApiResult<Unit> = account.logout(serverUrl, token)

    suspend fun revokeSession(
        serverUrl: String,
        token: String,
        sessionId: String,
    ): ApiResult<Unit> =
        account.revokeSession(serverUrl, token, sessionId)

    suspend fun getAllTripsSnapshot(
        serverUrl: String,
        token: String,
        now: Instant = Instant.now(),
    ): ApiResult<List<TripSnapshot>> =
        trips.getAllTripsSnapshot(serverUrl, token, now)

    suspend fun listTrips(
        serverUrl: String,
        token: String,
        now: Instant = Instant.now(),
    ): ApiResult<List<TripSummary>> =
        trips.listTrips(serverUrl, token, now)

    suspend fun getTripSnapshot(
        serverUrl: String,
        token: String,
        tripId: String,
        ifNoneMatch: String? = null,
        now: Instant = Instant.now(),
    ): ApiResult<TripFetchResult> =
        trips.getTripSnapshot(serverUrl, token, tripId, ifNoneMatch, now)

    suspend fun createTrip(
        serverUrl: String,
        token: String,
        requestDto: CreateTripRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        trips.createTrip(serverUrl, token, requestDto, now)

    suspend fun updateTrip(
        serverUrl: String,
        token: String,
        tripId: String,
        payload: UpdateTripPayload,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        trips.updateTrip(serverUrl, token, tripId, payload, now)

    suspend fun deleteTrip(
        serverUrl: String,
        token: String,
        tripId: String,
        expectedRevision: Long,
    ): ApiResult<Unit> =
        trips.deleteTrip(serverUrl, token, tripId, expectedRevision)

    suspend fun createStop(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: CreateStopRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<StopMutationResult> =
        itinerary.createStop(serverUrl, token, tripId, requestDto, now)

    suspend fun updateStop(
        serverUrl: String,
        token: String,
        tripId: String,
        stopId: String,
        payload: UpdateStopPayload,
        now: Instant = Instant.now(),
    ): ApiResult<StopMutationResult> =
        itinerary.updateStop(serverUrl, token, tripId, stopId, payload, now)

    suspend fun deleteStop(
        serverUrl: String,
        token: String,
        tripId: String,
        stopId: String,
        expectedRevision: Long,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        itinerary.deleteStop(serverUrl, token, tripId, stopId, expectedRevision, now)

    suspend fun moveStop(
        serverUrl: String,
        token: String,
        tripId: String,
        stopId: String,
        requestDto: MoveStopRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        itinerary.moveStop(serverUrl, token, tripId, stopId, requestDto, now)

    suspend fun reorderDayStops(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: ReorderDayStopsRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        itinerary.reorderDayStops(serverUrl, token, tripId, requestDto, now)

    suspend fun upsertTravelLegPreference(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: WriteTravelLegPreferenceRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        itinerary.upsertTravelLegPreference(serverUrl, token, tripId, requestDto, now)

    suspend fun deleteTravelLegPreference(
        serverUrl: String,
        token: String,
        tripId: String,
        fromEndpoint: String,
        toEndpoint: String,
        expectedRevision: Long,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        itinerary.deleteTravelLegPreference(serverUrl, token, tripId, fromEndpoint, toEndpoint, expectedRevision, now)

    suspend fun updateDay(
        serverUrl: String,
        token: String,
        tripId: String,
        date: String,
        requestDto: WriteDayRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        itinerary.updateDay(serverUrl, token, tripId, date, requestDto, now)

    suspend fun createCollection(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: WriteCollectionRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        tripContent.createCollection(serverUrl, token, tripId, requestDto, now)

    suspend fun updateCollection(
        serverUrl: String,
        token: String,
        tripId: String,
        collectionId: String,
        requestDto: WriteCollectionRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        tripContent.updateCollection(serverUrl, token, tripId, collectionId, requestDto, now)

    suspend fun deleteCollection(
        serverUrl: String,
        token: String,
        tripId: String,
        collectionId: String,
        expectedRevision: Long,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        tripContent.deleteCollection(serverUrl, token, tripId, collectionId, expectedRevision, now)

    suspend fun writeStay(
        session: ActiveSession,
        tripId: String,
        stayId: String?,
        request: WriteStayRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> =
        itinerary.writeStay(session, tripId, stayId, request, now)

    suspend fun writeTransport(
        session: ActiveSession,
        tripId: String,
        transportId: String?,
        request: WriteTransportRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> =
        itinerary.writeTransport(session, tripId, transportId, request, now)

    suspend fun writeDayOrigin(
        session: ActiveSession,
        tripId: String,
        date: String,
        request: WriteDayOriginRequest,
        now: Instant,
    ): ApiResult<TripSnapshot> =
        itinerary.writeDayOrigin(session, tripId, date, request, now)

    suspend fun deleteTripEvent(
        session: ActiveSession,
        tripId: String,
        collection: String,
        id: String,
        revision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> =
        itinerary.deleteTripEvent(session, tripId, collection, id, revision, now)

    suspend fun createBooking(
        serverUrl: String,
        token: String,
        tripId: String,
        requestDto: WriteBookingRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        tripContent.createBooking(serverUrl, token, tripId, requestDto, now)

    suspend fun updateBooking(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String,
        requestDto: WriteBookingRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        tripContent.updateBooking(serverUrl, token, tripId, bookingId, requestDto, now)

    suspend fun deleteBooking(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String,
        expectedRevision: Long,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        tripContent.deleteBooking(serverUrl, token, tripId, bookingId, expectedRevision, now)

    suspend fun listTickets(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<List<Ticket>> =
        tickets.listTickets(serverUrl, token, tripId)

    suspend fun createTicket(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String?,
        requestDto: WriteTicketRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        tickets.createTicket(serverUrl, token, tripId, bookingId, requestDto, now)

    suspend fun updateTicket(
        serverUrl: String,
        token: String,
        tripId: String,
        ticketId: String,
        requestDto: WriteTicketRequestDto,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        tickets.updateTicket(serverUrl, token, tripId, ticketId, requestDto, now)

    suspend fun deleteTicket(
        serverUrl: String,
        token: String,
        tripId: String,
        ticketId: String,
        expectedRevision: Long,
        now: Instant = Instant.now(),
    ): ApiResult<TripSnapshot> =
        tickets.deleteTicket(serverUrl, token, tripId, ticketId, expectedRevision, now)

    suspend fun archiveUnavailableTickets(
        serverUrl: String,
        token: String,
        tripId: String,
        bookingId: String,
        revision: Long,
        now: Instant,
    ): ApiResult<TripSnapshot> =
        tickets.archiveUnavailableTickets(serverUrl, token, tripId, bookingId, revision, now)

    suspend fun downloadTicketFile(
        serverUrl: String,
        token: String,
        tripId: String,
        ticketId: String,
    ): ApiResult<DownloadedTicketFile> =
        tickets.downloadTicketFile(serverUrl, token, tripId, ticketId)

    suspend fun getMapsConfig(session: ActiveSession): ApiResult<MapsConfig> = maps.getMapsConfig(session)

    suspend fun getTripExplore(
        session: ActiveSession,
        tripId: String,
        date: String? = null,
        afterStopId: String? = null,
        beforeStopId: String? = null,
        rainy: Boolean = false,
    ): ApiResult<ExploreResponse> = explore.getTripExplore(session, tripId, date, afterStopId, beforeStopId, rainy)

    suspend fun setTripExploreDismissal(
        session: ActiveSession,
        tripId: String,
        key: String,
        dismissed: Boolean,
    ): ApiResult<Unit> = explore.setDismissal(session, tripId, key, dismissed)

    suspend fun lookupLocations(
        session: ActiveSession,
        lookup: MapLookup,
        parameters: Map<String, String>,
    ): ApiResult<List<PlaceLocation>> =
        maps.lookupLocations(session, lookup, parameters)

    suspend fun getPlaceDetail(
        session: ActiveSession,
        sourceId: String? = null,
        name: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
    ): ApiResult<PlaceLocation> =
        maps.getPlaceDetail(session, sourceId, name, latitude, longitude)

    suspend fun calculateRoute(session: ActiveSession, request: RouteRequest): ApiResult<RouteResponse> =
        maps.calculateRoute(session, request)

    suspend fun writeSavedPlace(
        session: ActiveSession,
        tripId: String,
        placeId: String?,
        request: WriteSavedPlace,
    ): ApiResult<TripSnapshot> =
        maps.writeSavedPlace(session, tripId, placeId, request)

    suspend fun addSavedPlaceToItinerary(
        session: ActiveSession,
        tripId: String,
        placeId: String,
        request: AddSavedPlace,
    ): ApiResult<TripSnapshot> =
        maps.addSavedPlaceToItinerary(session, tripId, placeId, request)

    suspend fun saveRoute(session: ActiveSession, tripId: String, request: SaveRoute): ApiResult<TripSnapshot> =
        maps.saveRoute(session, tripId, request)

    suspend fun deleteMapItem(
        session: ActiveSession,
        tripId: String,
        itemId: String,
        revision: Long,
        route: Boolean,
    ): ApiResult<TripSnapshot> =
        maps.deleteMapItem(session, tripId, itemId, revision, route)

    suspend fun getTripWeather(
        serverUrl: String,
        token: String,
        tripId: String,
    ): ApiResult<TripWeather> =
        weather.getTripWeather(serverUrl, token, tripId)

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
