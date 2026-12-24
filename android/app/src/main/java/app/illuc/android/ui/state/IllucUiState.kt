package app.illuc.android.ui.state

import app.illuc.android.data.api.BookingReferenceInputDto
import app.illuc.android.data.api.CreateStopRequestDto
import app.illuc.android.data.api.CreateTripRequestDto
import app.illuc.android.data.api.LocalMomentDto
import app.illuc.android.data.api.LocationDto
import app.illuc.android.data.api.PatchValue
import app.illuc.android.data.api.UpdateStopPayload
import app.illuc.android.data.api.UpdateTripPayload
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.BookingReferenceDraft
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.data.model.UserSummary
import java.time.Instant

data class ConflictNotice(
    val message: String,
    val expectedRevision: Long?,
    val currentRevision: Long?,
)

data class SignInUiState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val deviceName: String = "",
    val isTestingConnection: Boolean = false,
    val verifiedServerInfo: ServerInfo? = null,
    val isSigningIn: Boolean = false,
    val urlError: String? = null,
    val connectionError: String? = null,
    val authError: String? = null,
)

data class TripDraft(
    val tripId: String? = null,
    val baseRevision: Long? = null,
    val original: Trip? = null,
    val title: String = "",
    val description: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val homeTimeZone: String = "",
    val destination: PlaceLocation? = null,
) {
    val isEditing: Boolean get() = tripId != null

    fun toCreateRequest(): CreateTripRequestDto = CreateTripRequestDto(
        title = title.trim(),
        description = description.trim().ifEmpty { null },
        startDate = startDate.trim().ifEmpty { null },
        endDate = endDate.trim().ifEmpty { null },
        homeTimeZone = homeTimeZone.trim().ifEmpty { null },
        destination = destination,
    )

    fun toUpdatePayload(): UpdateTripPayload {
        val rev = baseRevision ?: original?.revision ?: 1L
        val orig = original
        return UpdateTripPayload(
            expectedRevision = rev,
            title = if (orig == null || orig.title != title.trim()) {
                PatchValue.Set(title.trim())
            } else {
                PatchValue.Unchanged
            },
            description = diffNullableString(orig?.description, description.trim().ifEmpty { null }),
            startDate = diffNullableString(orig?.startDate, startDate.trim().ifEmpty { null }),
            endDate = diffNullableString(orig?.endDate, endDate.trim().ifEmpty { null }),
            homeTimeZone = diffNullableString(orig?.homeTimeZone, homeTimeZone.trim().ifEmpty { null }),
            destination = diffNullableObject(orig?.destination, destination),
        )
    }

    companion object {
        fun fromTrip(trip: Trip): TripDraft = TripDraft(
            tripId = trip.id,
            baseRevision = trip.revision,
            original = trip,
            title = trip.title,
            description = trip.description.orEmpty(),
            startDate = trip.startDate.orEmpty(),
            endDate = trip.endDate.orEmpty(),
            homeTimeZone = trip.homeTimeZone.orEmpty(),
            destination = trip.destination,
        )
    }
}

data class TripEditorUiState(
    val draft: TripDraft,
    val isSaving: Boolean = false,
    val isReloading: Boolean = false,
    val fieldErrors: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val conflict: ConflictNotice? = null,
)

data class StopDraft(
    val stopId: String? = null,
    val tripId: String,
    val baseRevision: Long,
    val original: ItineraryStop? = null,
    val dayDate: String,
    val category: StopCategory = StopCategory.ACTIVITY,
    val title: String = "",
    val startDate: String = "",
    val startTime: String = "",
    val startTimeZone: String = "",
    val endDate: String = "",
    val endTime: String = "",
    val endTimeZone: String = "",
    val locationName: String = "",
    val locationAddress: String = "",
    val locationLatitude: String = "",
    val locationLongitude: String = "",
    val arrivalLocationName: String = "",
    val arrivalLocationAddress: String = "",
    val arrivalLocationLatitude: String = "",
    val arrivalLocationLongitude: String = "",
    val locationMetadata: LocationMetadata? = null,
    val arrivalLocationMetadata: LocationMetadata? = null,
    val notes: String = "",
    val bookings: List<BookingReferenceDraft> = emptyList(),
) {
    val isEditing: Boolean get() = stopId != null

    fun buildStartMoment(): LocalMoment? {
        val t = startTime.trim()
        if (t.isEmpty()) return null
        val d = startDate.trim().ifEmpty { dayDate.trim() }
        return LocalMoment(
            date = d,
            time = t,
            timeZone = startTimeZone.trim().ifEmpty { null },
        )
    }

    fun buildEndMoment(): LocalMoment? {
        val t = endTime.trim()
        if (t.isEmpty()) return null
        val d = endDate.trim().ifEmpty { startDate.trim().ifEmpty { dayDate.trim() } }
        return LocalMoment(
            date = d,
            time = t,
            timeZone = endTimeZone.trim().ifEmpty { null },
        )
    }

    fun buildLocation(): PlaceLocation? {
        val name = locationName.trim()
        if (name.isEmpty()) return null
        return PlaceLocation(
            name = name,
            address = locationAddress.trim().ifEmpty { null },
            latitude = locationLatitude.trim().toDoubleOrNull(),
            longitude = locationLongitude.trim().toDoubleOrNull(),
            metadata = locationMetadata,
        )
    }

    fun buildArrivalLocation(): PlaceLocation? {
        val name = arrivalLocationName.trim()
        if (name.isEmpty()) return null
        return PlaceLocation(
            name = name,
            address = arrivalLocationAddress.trim().ifEmpty { null },
            latitude = arrivalLocationLatitude.trim().toDoubleOrNull(),
            longitude = arrivalLocationLongitude.trim().toDoubleOrNull(),
            metadata = arrivalLocationMetadata,
        )
    }

    fun buildBookingInputs(): List<BookingReferenceInputDto> = bookings
        .filter { it.referenceCode.isNotBlank() || it.provider.isNotBlank() || it.url.isNotBlank() || it.notes.isNotBlank() }
        .map { b ->
            BookingReferenceInputDto(
                id = b.id,
                provider = b.provider.trim().ifEmpty { null },
                referenceCode = b.referenceCode.trim(),
                url = b.url.trim().ifEmpty { null },
                notes = b.notes.trim().ifEmpty { null },
            )
        }

    fun toCreateRequest(): CreateStopRequestDto = CreateStopRequestDto(
        expectedRevision = baseRevision,
        dayDate = dayDate.trim(),
        category = category.apiValue,
        title = title.trim(),
        start = buildStartMoment()?.let { LocalMomentDto.fromDomain(it) },
        end = buildEndMoment()?.let { LocalMomentDto.fromDomain(it) },
        location = buildLocation()?.let { LocationDto.fromDomain(it) },
        arrivalLocation = buildArrivalLocation()?.let { LocationDto.fromDomain(it) },
        notes = notes.trim().ifEmpty { null },
        bookings = buildBookingInputs(),
    )

    fun toUpdatePayload(): UpdateStopPayload {
        val startMoment = buildStartMoment()
        val endMoment = buildEndMoment()
        val loc = buildLocation()
        val arrLoc = buildArrivalLocation()
        val bookingInputs = buildBookingInputs()
        val orig = original

        return UpdateStopPayload(
            expectedRevision = baseRevision,
            dayDate = if (orig == null || orig.dayDate != dayDate.trim()) {
                PatchValue.Set(dayDate.trim())
            } else {
                PatchValue.Unchanged
            },
            category = if (orig == null || orig.category != category) {
                PatchValue.Set(category)
            } else {
                PatchValue.Unchanged
            },
            title = if (orig == null || orig.title != title.trim()) {
                PatchValue.Set(title.trim())
            } else {
                PatchValue.Unchanged
            },
            start = diffNullableObject(orig?.start, startMoment),
            end = diffNullableObject(orig?.end, endMoment),
            location = diffNullableObject(orig?.location, loc),
            arrivalLocation = diffNullableObject(orig?.arrivalLocation, arrLoc),
            notes = diffNullableString(orig?.notes, notes.trim().ifEmpty { null }),
            bookings = PatchValue.Set(bookingInputs),
        )
    }

    companion object {
        fun forNew(tripId: String, revision: Long, dayDate: String, defaultTimeZone: String?): StopDraft =
            StopDraft(
                tripId = tripId,
                baseRevision = revision,
                dayDate = dayDate,
                startDate = dayDate,
                startTimeZone = defaultTimeZone.orEmpty(),
                endDate = dayDate,
                endTimeZone = defaultTimeZone.orEmpty(),
            )

        fun fromStop(stop: ItineraryStop, revision: Long): StopDraft = StopDraft(
            stopId = stop.id,
            tripId = stop.tripId,
            baseRevision = revision,
            original = stop,
            dayDate = stop.dayDate,
            category = stop.category,
            title = stop.title,
            startDate = stop.start?.date ?: stop.dayDate,
            startTime = stop.start?.time.orEmpty(),
            startTimeZone = stop.start?.timeZone.orEmpty(),
            endDate = stop.end?.date ?: stop.dayDate,
            endTime = stop.end?.time.orEmpty(),
            endTimeZone = stop.end?.timeZone.orEmpty(),
            locationName = stop.location?.name.orEmpty(),
            locationMetadata = stop.location?.metadata,
            arrivalLocationMetadata = stop.arrivalLocation?.metadata,
            locationAddress = stop.location?.address.orEmpty(),
            locationLatitude = stop.location?.latitude?.toString().orEmpty(),
            locationLongitude = stop.location?.longitude?.toString().orEmpty(),
            arrivalLocationName = stop.arrivalLocation?.name.orEmpty(),
            arrivalLocationAddress = stop.arrivalLocation?.address.orEmpty(),
            arrivalLocationLatitude = stop.arrivalLocation?.latitude?.toString().orEmpty(),
            arrivalLocationLongitude = stop.arrivalLocation?.longitude?.toString().orEmpty(),
            notes = stop.notes.orEmpty(),
            bookings = stop.bookings.map { b ->
                BookingReferenceDraft(
                    id = b.id,
                    provider = b.provider.orEmpty(),
                    referenceCode = b.referenceCode,
                    url = b.url.orEmpty(),
                    notes = b.notes.orEmpty(),
                )
            },
        )
    }
}

data class StopEditorUiState(
    val draft: StopDraft,
    val isSaving: Boolean = false,
    val isReloading: Boolean = false,
    val fieldErrors: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val conflict: ConflictNotice? = null,
)

data class MoveStopDialogState(
    val stop: ItineraryStop,
    val targetDayDate: String,
    val targetPosition: Int?,
    val isMoving: Boolean = false,
    val errorMessage: String? = null,
    val conflict: ConflictNotice? = null,
)

data class AccountSheetUiState(
    val isOpen: Boolean = false,
    val sessions: List<SessionInfo> = emptyList(),
    val isLoadingSessions: Boolean = false,
    val sessionsError: String? = null,
    val revokingSessionId: String? = null,
)

data class TripMembersSheetUiState(
    val tripId: String,
    val tripTitle: String,
    val myRole: TripRole,
    val members: List<TripMember> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isSubmitting: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<UserSummary> = emptyList(),
    val isSearchingUsers: Boolean = false,
    val addUsername: String = "",
    val addRole: TripCollaboratorRole = TripCollaboratorRole.EDITOR,
)

data class IllucUiState(
    val activeSession: ActiveSession? = null,
    val isOnline: Boolean = true,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val reduceTransparency: Boolean = false,
    val sessionExpiredNotice: String? = null,
    val signIn: SignInUiState = SignInUiState(),
    val trips: List<TripSummary> = emptyList(),
    val lastAllTripsRefreshedAt: Instant? = null,
    val isRefreshingTrips: Boolean = false,
    val tripsError: String? = null,
    val selectedTripId: String? = null,
    val selectedTripSnapshot: TripSnapshot? = null,
    val selectedDayFilter: String? = null,
    val tripMapOpen: Boolean = false,
    val mapSelectedStopId: String? = null,
    val mapsConfig: MapsConfig? = null,
    val mapsConfigError: String? = null,
    val isRefreshingSelectedTrip: Boolean = false,
    val tripDetailError: String? = null,
    val isMutatingTrip: Boolean = false,
    val toastMessage: String? = null,
    val tripEditor: TripEditorUiState? = null,
    val stopEditor: StopEditorUiState? = null,
    val moveStopDialog: MoveStopDialogState? = null,
    val accountSheet: AccountSheetUiState = AccountSheetUiState(),
    val tripMembersSheet: TripMembersSheetUiState? = null,
)

private fun diffNullableString(old: String?, new: String?): PatchValue<String> = when {
    old == new -> PatchValue.Unchanged
    new == null -> PatchValue.Clear
    else -> PatchValue.Set(new)
}

private fun <T> diffNullableObject(old: T?, new: T?): PatchValue<T> = when {
    old == new -> PatchValue.Unchanged
    new == null -> PatchValue.Clear
    else -> PatchValue.Set(new)
}
