package app.illuc.android.data.api

import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.DayOrigin
import app.illuc.android.data.model.TripStay
import app.illuc.android.data.model.TripTransport
import app.illuc.android.data.model.BookingReference
import app.illuc.android.data.model.CreatedTripInvitation
import app.illuc.android.data.model.HealthInfo
import app.illuc.android.data.model.InstanceRole
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.SavedRoute
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.data.model.TravelLegPreference
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripInvitationInfo
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripMembersInfo
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.data.model.UserProfile
import app.illuc.android.data.model.UserSummary
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import java.time.Instant

sealed interface PatchValue<out T> {
    data object Unchanged : PatchValue<Nothing>
    data object Clear : PatchValue<Nothing>
    data class Set<T>(val value: T) : PatchValue<T>
}

@Serializable
data class HealthResponseDto(
    val status: String,
    val database: String,
    val version: String,
) {
    fun toDomain() = HealthInfo(status = status, database = database, version = version)
}

@Serializable
data class ServerInfoResponseDto(
    val name: String,
    val version: String,
    val apiVersions: List<String>,
    val authMode: String,
    val singleHousehold: Boolean = false,
    val needsSetup: Boolean = false,
    val registrationMode: String = "invite_only",
) {
    fun toDomain() = ServerInfo(
        name = name,
        version = version,
        apiVersions = apiVersions,
        authMode = authMode,
        singleHousehold = singleHousehold,
        needsSetup = needsSetup,
        registrationMode = registrationMode,
    )
}

@Serializable
data class UserSummaryDto(
    val id: String,
    val username: String,
    val displayName: String,
) {
    fun toDomain() = UserSummary(
        id = id,
        username = username,
        displayName = displayName,
    )
}

@Serializable
data class UserProfileDto(
    val id: String,
    val username: String,
    val displayName: String,
    val role: String = "user",
    val status: String = "active",
    val createdAt: String = "",
) {
    fun toDomain() = UserProfile(
        id = id,
        username = username,
        displayName = displayName,
        role = InstanceRole.fromApi(role),
        status = status,
        createdAt = createdAt,
    )
}

@Serializable
data class UserDirectoryResponseDto(
    val users: List<UserSummaryDto> = emptyList(),
)

@Serializable
data class TripMemberDto(
    val user: UserSummaryDto,
    val role: String,
    val joinedAt: String,
) {
    fun toDomain() = TripMember(
        user = user.toDomain(),
        role = TripRole.fromApi(role),
        joinedAt = joinedAt,
    )
}

@Serializable
data class TripInvitationInfoDto(
    val id: String,
    val role: String,
    val createdBy: UserSummaryDto,
    val expiresAt: String,
    val createdAt: String,
    val usesCount: Int = 0,
    val note: String? = null,
    val revokedAt: String? = null,
    val lastUsedAt: String? = null,
) {
    fun toDomain() = TripInvitationInfo(
        id = id,
        role = if (role.equals("viewer", ignoreCase = true)) {
            TripCollaboratorRole.VIEWER
        } else {
            TripCollaboratorRole.EDITOR
        },
        createdBy = createdBy.toDomain(),
        expiresAt = expiresAt,
        createdAt = createdAt,
        usesCount = usesCount,
        note = note,
        revokedAt = revokedAt,
        lastUsedAt = lastUsedAt,
    )
}

@Serializable
data class CreateTripInvitationRequestDto(
    val role: String,
    val expiresInDays: Int = 7,
)

@Serializable
data class CreatedTripInvitationResponseDto(
    val invitation: TripInvitationInfoDto,
    val token: String,
    val invitePath: String,
) {
    fun toDomain() = CreatedTripInvitation(
        invitation = invitation.toDomain(),
        token = token,
        invitePath = invitePath,
    )
}

@Serializable
data class TripMembersResponseDto(
    val tripId: String,
    val myRole: String,
    val members: List<TripMemberDto> = emptyList(),
    val tripInvitations: List<TripInvitationInfoDto> = emptyList(),
) {
    fun toDomain() = TripMembersInfo(
        tripId = tripId,
        myRole = TripRole.fromApi(myRole),
        members = members.map { it.toDomain() },
        tripInvitations = tripInvitations.map { it.toDomain() },
    )
}

@Serializable
data class UpdateTripMemberRequestDto(
    val role: String,
)

@Serializable
data class TransferTripOwnershipRequestDto(
    val newOwnerUserId: String,
)

@Serializable
data class FieldErrorDto(
    val field: String,
    val message: String,
)

@Serializable
data class ApiErrorResponseDto(
    val code: String = "error",
    val message: String = "Request failed.",
    val fields: List<FieldErrorDto>? = null,
    val expectedRevision: Long? = null,
    val currentRevision: Long? = null,
)

@Serializable
data class LoginRequestDto(
    val username: String,
    val password: String,
    val deviceName: String? = null,
)

@Serializable
data class LoginResponseDto(
    val token: String,
    val sessionId: String,
    val deviceName: String? = null,
    val createdAt: String,
    val expiresAt: String,
    val user: UserProfileDto,
)

@Serializable
data class SessionInfoDto(
    val sessionId: String,
    val deviceName: String? = null,
    val createdAt: String,
    val lastUsedAt: String,
    val expiresAt: String,
    val current: Boolean,
    val user: UserProfileDto? = null,
) {
    fun toDomain() = SessionInfo(
        sessionId = sessionId,
        deviceName = deviceName,
        createdAt = createdAt,
        lastUsedAt = lastUsedAt,
        expiresAt = expiresAt,
        current = current,
        user = user?.toDomain(),
    )
}

@Serializable
data class SessionListResponseDto(
    val sessions: List<SessionInfoDto>,
)

@Serializable
data class LocalMomentDto(
    val date: String,
    val time: String,
    val timeZone: String? = null,
) {
    fun toDomain() = LocalMoment(date = date, time = time, timeZone = timeZone)

    companion object {
        fun fromDomain(moment: LocalMoment) = LocalMomentDto(
            date = moment.date,
            time = moment.time,
            timeZone = moment.timeZone,
        )
    }
}

@Serializable
data class LocationDto(
    val name: String,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val metadata: LocationMetadata? = null,
) {
    fun toDomain() = PlaceLocation(
        name = name,
        address = address,
        latitude = latitude,
        longitude = longitude,
        metadata = metadata,
    )

    companion object {
        fun fromDomain(location: PlaceLocation) = LocationDto(
            name = location.name,
            address = location.address,
            latitude = location.latitude,
            longitude = location.longitude,
            metadata = location.metadata,
        )
    }
}

@Serializable
data class BookingReferenceDto(
    val id: String,
    val provider: String? = null,
    val referenceCode: String,
    val url: String? = null,
    val notes: String? = null,
) {
    fun toDomain() = BookingReference(
        id = id,
        provider = provider,
        referenceCode = referenceCode,
        url = url,
        notes = notes,
    )
}

@Serializable
data class BookingReferenceInputDto(
    val id: String? = null,
    val provider: String? = null,
    val referenceCode: String,
    val url: String? = null,
    val notes: String? = null,
)

@Serializable
data class ItineraryStopDto(
    val id: String,
    val tripId: String,
    val dayDate: String,
    val position: Int,
    val category: String,
    val title: String,
    val start: LocalMomentDto? = null,
    val end: LocalMomentDto? = null,
    val durationMinutes: Int? = null,
    val location: LocationDto? = null,
    val arrivalLocation: LocationDto? = null,
    val notes: String? = null,
    val bookings: List<BookingReferenceDto> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
    val savedPlaceId: String? = null,
    val progress: String? = null,
    val departureTime: String? = null,
) {
    fun toDomain() = ItineraryStop(
        id = id,
        tripId = tripId,
        dayDate = dayDate,
        position = position,
        category = StopCategory.fromApi(category),
        title = title,
        start = start?.toDomain(),
        end = end?.toDomain(),
        durationMinutes = durationMinutes,
        location = location?.toDomain(),
        arrivalLocation = arrivalLocation?.toDomain(),
        notes = notes,
        bookings = bookings.map { it.toDomain() },
        createdAt = createdAt,
        updatedAt = updatedAt,
        savedPlaceId = savedPlaceId,
        progress = PlannerProgress.fromApi(progress),
        departureTime = departureTime,
    )
}

@Serializable
data class TravelLegPreferenceDto(
    val fromEndpoint: String,
    val toEndpoint: String,
    val mode: String,
    val manualDurationMinutes: Int? = null,
    val updatedAt: String? = null,
) {
    fun toDomain() = TravelLegPreference(
        fromEndpoint = fromEndpoint,
        toEndpoint = toEndpoint,
        mode = TravelLegMode.fromApi(mode),
        manualDurationMinutes = manualDurationMinutes,
        updatedAt = updatedAt,
    )
}

@Serializable
data class WriteTravelLegPreferenceRequestDto(
    val expectedRevision: Long,
    val fromEndpoint: String,
    val toEndpoint: String,
    val mode: String,
    val manualDurationMinutes: Int? = null,
)

@Serializable
data class ItineraryDayDto(
    val date: String,
    val stops: List<ItineraryStopDto> = emptyList(),
    val title: String? = null,
    val notes: String? = null,
    val origin: DayOrigin? = null,
) {
    fun toDomain() = ItineraryDay(
        date = date,
        stops = stops.sortedBy { it.position }.map { it.toDomain() },
        origin = origin,
        title = title,
        notes = notes,
    )
}

@Serializable
data class PlaceCollectionDto(
    val id: String,
    val name: String,
    val placeIds: List<String> = emptyList(),
) {
    fun toDomain() = PlaceCollection(
        id = id,
        name = name,
        placeIds = placeIds,
    )
}

@Serializable
data class TripBookingDto(
    val id: String,
    val title: String,
    val category: String,
    val stopIds: List<String> = emptyList(),
    val provider: String? = null,
    val referenceCode: String? = null,
    val url: String? = null,
    val notes: String? = null,
    val start: LocalMomentDto? = null,
    val end: LocalMomentDto? = null,
    val stayIds: List<String> = emptyList(),
    val transportIds: List<String> = emptyList(),
) {
    fun toDomain() = TripBooking(
        id = id,
        title = title,
        category = BookingCategory.fromApi(category),
        stopIds = stopIds,
        stayIds = stayIds,
        transportIds = transportIds,
        provider = provider,
        referenceCode = referenceCode,
        url = url,
        notes = notes,
        start = start?.toDomain(),
        end = end?.toDomain(),
    )
}

@Serializable
data class TicketDto(
    val id: String,
    val bookingId: String,
    val uploaderId: String,
    val label: String,
    val holderIds: List<String> = emptyList(),
    val recipientIds: List<String> = emptyList(),
    val url: String? = null,
    val mediaType: String? = null,
    val sizeBytes: Long? = null,
    val stopId: String? = null,
    val validFrom: String? = null,
    val validUntil: String? = null,
    val stayId: String? = null,
    val transportId: String? = null,
    val transportSegmentId: String? = null,
) {
    fun toDomain() = Ticket(
        id = id,
        bookingId = bookingId,
        uploaderId = uploaderId,
        label = label,
        holderIds = holderIds,
        recipientIds = recipientIds,
        url = url,
        mediaType = mediaType,
        sizeBytes = sizeBytes,
        stopId = stopId,
        validFrom = validFrom,
        validUntil = validUntil,
        stayId = stayId,
        transportId = transportId,
        transportSegmentId = transportSegmentId,
    )
}

@Serializable
data class TicketListResponseDto(
    val tickets: List<TicketDto> = emptyList(),
)

@Serializable
data class TripDto(
    val id: String,
    val title: String,
    val description: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val homeTimeZone: String? = null,
    val revision: Long,
    val createdAt: String,
    val updatedAt: String,
    val destination: PlaceLocation? = null,
    val role: String = "owner",
    val owner: UserSummaryDto? = null,
    val memberCount: Int = 1,
) {
    fun toDomain() = Trip(
        id = id,
        title = title,
        description = description,
        startDate = startDate,
        endDate = endDate,
        homeTimeZone = homeTimeZone,
        revision = revision,
        createdAt = createdAt,
        updatedAt = updatedAt,
        destination = destination,
        role = TripRole.fromApi(role),
        owner = owner?.toDomain(),
        memberCount = memberCount.coerceAtLeast(1),
    )
}

@Serializable
data class TripSummaryDto(
    val id: String,
    val title: String,
    val description: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val homeTimeZone: String? = null,
    val stopCount: Int,
    val revision: Long,
    val createdAt: String,
    val updatedAt: String,
    val destination: PlaceLocation? = null,
    val role: String = "owner",
    val owner: UserSummaryDto? = null,
    val memberCount: Int = 1,
) {
    fun toDomain(lastRefreshedAt: Instant? = null) = TripSummary(
        id = id,
        title = title,
        description = description,
        startDate = startDate,
        endDate = endDate,
        homeTimeZone = homeTimeZone,
        stopCount = stopCount,
        revision = revision,
        createdAt = createdAt,
        updatedAt = updatedAt,
        lastRefreshedAt = lastRefreshedAt,
        destination = destination,
        role = TripRole.fromApi(role),
        owner = owner?.toDomain(),
        memberCount = memberCount.coerceAtLeast(1),
    )
}

@Serializable
data class TripListResponseDto(
    val trips: List<TripSummaryDto>,
)

@Serializable
data class TripSnapshotDto(
    val trip: TripDto,
    val days: List<ItineraryDayDto>,
    val snapshotVersion: Int = 1,
    val generatedAt: String,
    val savedPlaces: List<SavedPlace> = emptyList(),
    val savedRoutes: List<SavedRoute> = emptyList(),
    val collections: List<PlaceCollectionDto> = emptyList(),
    val bookings: List<TripBookingDto> = emptyList(),
    val travelLegPreferences: List<TravelLegPreferenceDto> = emptyList(),
    val stays: List<TripStay> = emptyList(),
    val transports: List<TripTransport> = emptyList(),
) {
    fun toDomain(lastRefreshedAt: Instant? = null) = TripSnapshot(
        trip = trip.toDomain(),
        days = days.sortedBy { it.date }.map { it.toDomain() },
        snapshotVersion = snapshotVersion,
        generatedAt = generatedAt,
        lastRefreshedAt = lastRefreshedAt,
        savedPlaces = savedPlaces,
        savedRoutes = savedRoutes,
        collections = collections.map { it.toDomain() },
        bookings = bookings.map { it.toDomain() },
        travelLegPreferences = travelLegPreferences.map { it.toDomain() },
        stays = stays,
        transports = transports,
    )
}

@Serializable
data class AllTripsSnapshotResponseDto(
    val snapshotVersion: Int = 1,
    val generatedAt: String,
    val trips: List<TripSnapshotDto>,
)

@Serializable
data class CreateTripRequestDto(
    val title: String,
    val description: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val homeTimeZone: String? = null,
    val destination: PlaceLocation? = null,
)

data class UpdateTripPayload(
    val expectedRevision: Long,
    val title: PatchValue<String> = PatchValue.Unchanged,
    val description: PatchValue<String> = PatchValue.Unchanged,
    val startDate: PatchValue<String> = PatchValue.Unchanged,
    val endDate: PatchValue<String> = PatchValue.Unchanged,
    val homeTimeZone: PatchValue<String> = PatchValue.Unchanged,
    val destination: PatchValue<PlaceLocation> = PatchValue.Unchanged,
    val shiftFlexibleDays: Boolean = false,
) {
    fun toJsonObject(json: Json): JsonObject = buildJsonObject {
        put("expectedRevision", JsonPrimitive(expectedRevision))
        putStringPatch("title", title)
        putStringPatch("description", description)
        putStringPatch("startDate", startDate)
        putStringPatch("endDate", endDate)
        putStringPatch("homeTimeZone", homeTimeZone)
        putObjectPatch("destination", destination) { json.encodeToJsonElement(it) }
        if (shiftFlexibleDays) {
            put("shiftFlexibleDays", JsonPrimitive(true))
        }
    }
}

@Serializable
data class StopBookingChangesDto(
    val link: List<String> = emptyList(),
    val unlink: List<String> = emptyList(),
)

@Serializable
data class CreateStopRequestDto(
    val expectedRevision: Long,
    val dayDate: String,
    val position: Int? = null,
    val category: String = StopCategory.ACTIVITY.apiValue,
    val title: String,
    val start: LocalMomentDto? = null,
    val end: LocalMomentDto? = null,
    val durationMinutes: Int? = null,
    val location: LocationDto? = null,
    val arrivalLocation: LocationDto? = null,
    val notes: String? = null,
    val bookings: List<BookingReferenceInputDto> = emptyList(),
    val savedPlaceId: String? = null,
    val bookingChanges: StopBookingChangesDto? = null,
)

data class UpdateStopPayload(
    val expectedRevision: Long,
    val dayDate: PatchValue<String> = PatchValue.Unchanged,
    val position: PatchValue<Int> = PatchValue.Unchanged,
    val category: PatchValue<StopCategory> = PatchValue.Unchanged,
    val title: PatchValue<String> = PatchValue.Unchanged,
    val start: PatchValue<LocalMoment> = PatchValue.Unchanged,
    val end: PatchValue<LocalMoment> = PatchValue.Unchanged,
    val durationMinutes: PatchValue<Int> = PatchValue.Unchanged,
    val location: PatchValue<PlaceLocation> = PatchValue.Unchanged,
    val arrivalLocation: PatchValue<PlaceLocation> = PatchValue.Unchanged,
    val notes: PatchValue<String> = PatchValue.Unchanged,
    val bookings: PatchValue<List<BookingReferenceInputDto>> = PatchValue.Unchanged,
    val savedPlaceId: PatchValue<String> = PatchValue.Unchanged,
    val bookingChanges: StopBookingChangesDto? = null,
) {
    fun toJsonObject(json: Json): JsonObject = buildJsonObject {
        put("expectedRevision", JsonPrimitive(expectedRevision))
        putStringPatch("dayDate", dayDate)
        when (val p = position) {
            PatchValue.Unchanged -> Unit
            PatchValue.Clear -> put("position", JsonNull)
            is PatchValue.Set -> put("position", JsonPrimitive(p.value))
        }
        when (val c = category) {
            PatchValue.Unchanged -> Unit
            PatchValue.Clear -> Unit
            is PatchValue.Set -> put("category", JsonPrimitive(c.value.apiValue))
        }
        putStringPatch("title", title)
        putObjectPatch("start", start) { json.encodeToJsonElement(LocalMomentDto.fromDomain(it)) }
        putObjectPatch("end", end) { json.encodeToJsonElement(LocalMomentDto.fromDomain(it)) }
        when (val d = durationMinutes) {
            PatchValue.Unchanged -> Unit
            PatchValue.Clear -> put("durationMinutes", JsonNull)
            is PatchValue.Set -> put("durationMinutes", JsonPrimitive(d.value))
        }
        putObjectPatch("location", location) { json.encodeToJsonElement(LocationDto.fromDomain(it)) }
        putObjectPatch("arrivalLocation", arrivalLocation) {
            json.encodeToJsonElement(LocationDto.fromDomain(it))
        }
        putStringPatch("notes", notes)
        putStringPatch("savedPlaceId", savedPlaceId)
        bookingChanges?.let { put("bookingChanges", json.encodeToJsonElement(it)) }
        when (val b = bookings) {
            PatchValue.Unchanged -> Unit
            PatchValue.Clear -> put("bookings", JsonArray(emptyList()))
            is PatchValue.Set -> put(
                "bookings",
                JsonArray(b.value.map { json.encodeToJsonElement(it) }),
            )
        }
    }
}

@Serializable
data class MoveStopRequestDto(
    val expectedRevision: Long,
    val targetDayDate: String,
    val targetPosition: Int? = null,
    val clearTimes: Boolean = false,
)

@Serializable
data class ReorderDayStopsRequestDto(
    val expectedRevision: Long,
    val dayDate: String,
    val stopIds: List<String>,
)

@Serializable
data class WriteDayRequestDto(
    val expectedRevision: Long,
    val title: String? = null,
    val notes: String? = null,
)

@Serializable
data class WriteCollectionRequestDto(
    val expectedRevision: Long,
    val name: String,
    val placeIds: List<String>,
)

@Serializable
data class WriteBookingRequestDto(
    val expectedRevision: Long,
    val title: String,
    val category: String,
    val stopIds: List<String>,
    val provider: String? = null,
    val referenceCode: String? = null,
    val url: String? = null,
    val notes: String? = null,
    val start: LocalMomentDto? = null,
    val end: LocalMomentDto? = null,
    val stayIds: List<String> = emptyList(),
    val transportIds: List<String> = emptyList(),
)

@Serializable
data class TicketRelevanceDto(
    val stopId: String? = null,
    val validFrom: String? = null,
    val validUntil: String? = null,
    val stayId: String? = null,
    val transportId: String? = null,
    val transportSegmentId: String? = null,
    val replaceEventLink: Boolean = false,
)

@Serializable
data class NewTicketBookingDto(
    val title: String,
    val category: String,
    val stopIds: List<String>,
    val stayIds: List<String> = emptyList(),
    val transportIds: List<String> = emptyList(),
)

@Serializable
data class WriteTicketRequestDto(
    val expectedRevision: Long,
    val label: String,
    val holderIds: List<String>,
    val recipientIds: List<String>,
    val url: String? = null,
    val mediaType: String? = null,
    val contentBase64: String? = null,
    val relevance: TicketRelevanceDto? = null,
    val newBooking: NewTicketBookingDto? = null,
)

@Serializable
data class StopMutationResponseDto(
    val stop: ItineraryStopDto,
    val snapshot: TripSnapshotDto,
)

private fun kotlinx.serialization.json.JsonObjectBuilder.putStringPatch(
    key: String,
    patch: PatchValue<String>,
) {
    when (patch) {
        PatchValue.Unchanged -> Unit
        PatchValue.Clear -> put(key, JsonNull)
        is PatchValue.Set -> put(key, JsonPrimitive(patch.value))
    }
}

private inline fun <T> kotlinx.serialization.json.JsonObjectBuilder.putObjectPatch(
    key: String,
    patch: PatchValue<T>,
    encode: (T) -> JsonElement,
) {
    when (patch) {
        PatchValue.Unchanged -> Unit
        PatchValue.Clear -> put(key, JsonNull)
        is PatchValue.Set -> put(key, encode(patch.value))
    }
}
