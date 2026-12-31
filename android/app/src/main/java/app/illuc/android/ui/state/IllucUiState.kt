package app.illuc.android.ui.state

import app.illuc.android.data.api.BookingReferenceInputDto
import app.illuc.android.data.api.StopBookingChangesDto
import app.illuc.android.data.api.CreateStopRequestDto
import app.illuc.android.data.api.CreateTripRequestDto
import app.illuc.android.data.api.LocalMomentDto
import app.illuc.android.data.api.LocationDto
import app.illuc.android.data.api.PatchValue
import app.illuc.android.data.api.UpdateStopPayload
import app.illuc.android.data.api.UpdateTripPayload
import app.illuc.android.data.api.WriteBookingRequestDto
import app.illuc.android.data.api.WriteCollectionRequestDto
import app.illuc.android.data.api.WriteDayRequestDto
import app.illuc.android.data.api.WriteTicketRequestDto
import app.illuc.android.data.api.TicketRelevanceDto
import app.illuc.android.data.api.NewTicketBookingDto
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.BookingReferenceDraft
import app.illuc.android.data.model.CreatedTripInvitation
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.MapsConfig
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.ServerInfo
import app.illuc.android.data.model.SessionInfo
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.ThemePreference
import app.illuc.android.data.model.Ticket
import app.illuc.android.data.model.TicketWithOfflineState
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripCollaboratorRole
import app.illuc.android.data.model.TripInvitationInfo
import app.illuc.android.data.model.TripMember
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.data.model.TripWeather
import app.illuc.android.ui.maps.DayRouteState
import java.time.Instant
import java.util.Base64

enum class TripWorkspaceTab(val label: String, val supportsMap: Boolean = false) {
    PLAN("Plan", true),
    EXPLORE("Explore", true),
    SAVED("Saved", true),
    BOOKINGS("Bookings", false),
}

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

@kotlinx.serialization.Serializable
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
    val shiftFlexibleDays: Boolean = false,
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
            shiftFlexibleDays = shiftFlexibleDays,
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
            shiftFlexibleDays = false,
        )
    }
}

data class TripEditorUiState(
    val draft: TripDraft,
    val isSaving: Boolean = false,
    val isReloading: Boolean = false,
    val fieldErrors: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val latestTrip: Trip? = null,
    val conflict: ConflictNotice? = null,
)

@kotlinx.serialization.Serializable
data class StopDraft(
    val stopId: String? = null,
    val tripId: String,
    val baseRevision: Long,
    val original: ItineraryStop? = null,
    val dayDate: String,
    val positionHint: Int? = null,
    val gapAfterStopId: String? = null,
    val gapBeforeStopId: String? = null,
    val category: StopCategory = StopCategory.ACTIVITY,
    val title: String = "",
    val startDate: String = "",
    val startTime: String = "",
    val startTimeZone: String = "",
    val endDate: String = "",
    val endTime: String = "",
    val endTimeZone: String = "",
    val durationMinutes: String = "",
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
    val savedPlaceId: String? = null,
    val linkedBookingIds: Set<String> = emptySet(),
    val originalLinkedBookingIds: Set<String> = emptySet(),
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

    fun withRenamedTitle(newTitle: String): StopDraft = copy(title = newTitle)

    fun withSelectedLocation(place: PlaceLocation, selectedSavedPlaceId: String? = null): StopDraft {
        val shouldPrefillTitle = title.isBlank() || (!isEditing && title == locationName)
        return copy(
            title = if (shouldPrefillTitle) place.name.take(200) else title,
            locationName = place.name,
            locationAddress = place.address.orEmpty(),
            locationLatitude = place.latitude?.toString().orEmpty(),
            locationLongitude = place.longitude?.toString().orEmpty(),
            locationMetadata = place.metadata,
            savedPlaceId = selectedSavedPlaceId,
        )
    }

    fun withReplacedLocationName(newName: String): StopDraft {
        if (newName == locationName) return this
        val hasAttachedPin = locationLatitude.isNotBlank() ||
            locationLongitude.isNotBlank() ||
            locationMetadata != null ||
            savedPlaceId != null
        return if (hasAttachedPin) {
            copy(
                locationName = newName,
                locationAddress = "",
                locationLatitude = "",
                locationLongitude = "",
                locationMetadata = null,
                savedPlaceId = null,
            )
        } else {
            copy(locationName = newName, savedPlaceId = null)
        }
    }

    fun withClearedLocation(): StopDraft = copy(
        locationName = "",
        locationAddress = "",
        locationLatitude = "",
        locationLongitude = "",
        locationMetadata = null,
        savedPlaceId = null,
    )

    fun withSelectedArrivalLocation(place: PlaceLocation): StopDraft = copy(
        arrivalLocationName = place.name,
        arrivalLocationAddress = place.address.orEmpty(),
        arrivalLocationLatitude = place.latitude?.toString().orEmpty(),
        arrivalLocationLongitude = place.longitude?.toString().orEmpty(),
        arrivalLocationMetadata = place.metadata,
    )

    fun withReplacedArrivalLocationName(newName: String): StopDraft {
        if (newName == arrivalLocationName) return this
        val hasAttachedPin = arrivalLocationLatitude.isNotBlank() ||
            arrivalLocationLongitude.isNotBlank() ||
            arrivalLocationMetadata != null
        return if (hasAttachedPin) {
            copy(
                arrivalLocationName = newName,
                arrivalLocationAddress = "",
                arrivalLocationLatitude = "",
                arrivalLocationLongitude = "",
                arrivalLocationMetadata = null,
            )
        } else {
            copy(arrivalLocationName = newName)
        }
    }

    fun withClearedArrivalLocation(): StopDraft = copy(
        arrivalLocationName = "",
        arrivalLocationAddress = "",
        arrivalLocationLatitude = "",
        arrivalLocationLongitude = "",
        arrivalLocationMetadata = null,
    )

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

    fun parsedDurationMinutes(): Int? {
        val raw = durationMinutes.trim()
        if (raw.isEmpty()) return null
        return raw.toIntOrNull()?.takeIf { it in 1..10_080 }
    }

    fun toCreateRequest(position: Int? = null): CreateStopRequestDto = CreateStopRequestDto(
        expectedRevision = baseRevision,
        dayDate = dayDate.trim(),
        position = position,
        category = category.apiValue,
        title = title.trim(),
        start = buildStartMoment()?.let { LocalMomentDto.fromDomain(it) },
        end = buildEndMoment()?.let { LocalMomentDto.fromDomain(it) },
        durationMinutes = parsedDurationMinutes(),
        location = buildLocation()?.let { LocationDto.fromDomain(it) },
        arrivalLocation = buildArrivalLocation()?.let { LocationDto.fromDomain(it) },
        notes = notes.trim().ifEmpty { null },
        bookings = if (linkedBookingIds.isEmpty()) buildBookingInputs() else emptyList(),
        bookingChanges = linkedBookingIds.takeIf { it.isNotEmpty() }?.let {
            StopBookingChangesDto(link = it.toList())
        },
        savedPlaceId = savedPlaceId,
    )

    fun toUpdatePayload(position: PatchValue<Int> = PatchValue.Unchanged): UpdateStopPayload {
        val startMoment = buildStartMoment()
        val endMoment = buildEndMoment()
        val duration = parsedDurationMinutes()
        val loc = buildLocation()
        val arrLoc = buildArrivalLocation()
        val orig = original

        return UpdateStopPayload(
            expectedRevision = baseRevision,
            dayDate = if (orig == null || orig.dayDate != dayDate.trim()) {
                PatchValue.Set(dayDate.trim())
            } else {
                PatchValue.Unchanged
            },
            position = position,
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
            durationMinutes = diffNullableObject(orig?.durationMinutes, duration),
            location = diffNullableObject(orig?.location, loc),
            arrivalLocation = diffNullableObject(orig?.arrivalLocation, arrLoc),
            notes = diffNullableString(orig?.notes, notes.trim().ifEmpty { null }),
            // Never overwrite trip bookings through legacy stop PATCH writes.
            bookings = PatchValue.Unchanged,
            bookingChanges = if (linkedBookingIds == originalLinkedBookingIds) null else StopBookingChangesDto(
                link = (linkedBookingIds - originalLinkedBookingIds).toList(),
                unlink = (originalLinkedBookingIds - linkedBookingIds).toList(),
            ),
            savedPlaceId = diffNullableString(orig?.savedPlaceId, savedPlaceId),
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

        fun fromStop(
            stop: ItineraryStop,
            revision: Long,
            linkedBookingIds: Set<String> = emptySet(),
        ): StopDraft = StopDraft(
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
            durationMinutes = stop.durationMinutes?.toString().orEmpty(),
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
            savedPlaceId = stop.savedPlaceId,
            linkedBookingIds = linkedBookingIds,
            originalLinkedBookingIds = linkedBookingIds,
        )
    }
}

data class StopEditorUiState(
    val draft: StopDraft,
    val isSaving: Boolean = false,
    val isReloading: Boolean = false,
    val fieldErrors: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val backupStopId: String? = draft.stopId,
    val latestStop: ItineraryStop? = null,
    val conflict: ConflictNotice? = null,
)

data class MoveStopDialogState(
    val stop: ItineraryStop,
    val targetDayDate: String,
    val targetPosition: Int?,
    val clearTimes: Boolean = false,
    val bookingReviewed: Boolean = false,
    val isMoving: Boolean = false,
    val errorMessage: String? = null,
    val conflict: ConflictNotice? = null,
)

data class DayEditorUiState(
    val tripId: String,
    val date: String,
    val baseRevision: Long,
    val title: String = "",
    val notes: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val conflict: ConflictNotice? = null,
) {
    fun toRequest(): WriteDayRequestDto = WriteDayRequestDto(
        expectedRevision = baseRevision,
        title = title.trim().ifEmpty { null },
        notes = notes.trim().ifEmpty { null },
    )

    companion object {
        fun fromDay(tripId: String, day: ItineraryDay, revision: Long): DayEditorUiState =
            DayEditorUiState(
                tripId = tripId,
                date = day.date,
                baseRevision = revision,
                title = day.title.orEmpty(),
                notes = day.notes.orEmpty(),
            )
    }
}

data class CollectionEditorUiState(
    val tripId: String,
    val collectionId: String? = null,
    val baseRevision: Long,
    val name: String = "",
    val placeIds: Set<String> = emptySet(),
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val conflict: ConflictNotice? = null,
) {
    val isEditing: Boolean get() = collectionId != null

    fun toRequest(): WriteCollectionRequestDto = WriteCollectionRequestDto(
        expectedRevision = baseRevision,
        name = name.trim(),
        placeIds = placeIds.toList(),
    )

    companion object {
        fun fromCollection(tripId: String, collection: PlaceCollection, revision: Long): CollectionEditorUiState =
            CollectionEditorUiState(
                tripId = tripId,
                collectionId = collection.id,
                baseRevision = revision,
                name = collection.name,
                placeIds = collection.placeIds.toSet(),
            )
    }
}

data class BookingEditorUiState(
    val tripId: String,
    val bookingId: String? = null,
    val baseRevision: Long,
    val title: String = "",
    val category: BookingCategory = BookingCategory.ACTIVITY,
    val stopIds: Set<String> = emptySet(),
    val stayIds: Set<String> = emptySet(),
    val transportIds: Set<String> = emptySet(),
    val provider: String = "",
    val referenceCode: String = "",
    val url: String = "",
    val notes: String = "",
    val startDate: String = "",
    val startTime: String = "",
    val startTimeZone: String = "",
    val endDate: String = "",
    val endTime: String = "",
    val endTimeZone: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val conflict: ConflictNotice? = null,
) {
    val isEditing: Boolean get() = bookingId != null

    fun toRequest(): WriteBookingRequestDto {
        val startMoment = startDate.trim().takeIf { it.isNotEmpty() }?.let { d ->
            startTime.trim().takeIf { it.isNotEmpty() }?.let { t ->
                LocalMomentDto(d, t, startTimeZone.trim().ifEmpty { null })
            }
        }
        val endMoment = endDate.trim().takeIf { it.isNotEmpty() }?.let { d ->
            endTime.trim().takeIf { it.isNotEmpty() }?.let { t ->
                LocalMomentDto(d, t, endTimeZone.trim().ifEmpty { null })
            }
        }
        return WriteBookingRequestDto(
            expectedRevision = baseRevision,
            title = title.trim(),
            category = category.apiValue,
            stopIds = stopIds.toList(),
            stayIds = stayIds.toList(),
            transportIds = transportIds.toList(),
            provider = provider.trim().ifEmpty { null },
            referenceCode = referenceCode.trim().ifEmpty { null },
            url = url.trim().ifEmpty { null },
            notes = notes.trim().ifEmpty { null },
            start = startMoment,
            end = endMoment,
        )
    }

    companion object {
        fun fromBooking(tripId: String, booking: TripBooking, revision: Long): BookingEditorUiState =
            BookingEditorUiState(
                tripId = tripId,
                bookingId = booking.id,
                baseRevision = revision,
                title = booking.title,
                category = booking.category,
                stopIds = booking.stopIds.toSet(),
                stayIds = booking.stayIds.toSet(),
                transportIds = booking.transportIds.toSet(),
                provider = booking.provider.orEmpty(),
                referenceCode = booking.referenceCode.orEmpty(),
                url = booking.url.orEmpty(),
                notes = booking.notes.orEmpty(),
                startDate = booking.start?.date.orEmpty(),
                startTime = booking.start?.time.orEmpty(),
                startTimeZone = booking.start?.timeZone.orEmpty(),
                endDate = booking.end?.date.orEmpty(),
                endTime = booking.end?.time.orEmpty(),
                endTimeZone = booking.end?.timeZone.orEmpty(),
            )
    }
}

private fun ticketLocalDateTime(value: String): String = runCatching {
    java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString()
}.getOrDefault("")

data class TicketEditorUiState(
    val tripId: String,
    val bookingId: String? = null,
    val ticketId: String? = null,
    val baseRevision: Long,
    val bookingTitle: String = "",
    val bookingCategory: BookingCategory = BookingCategory.ACTIVITY,
    val bookingStopIds: Set<String> = emptySet(),
    val stopId: String? = null,
    val stayId: String? = null,
    val transportId: String? = null,
    val transportSegmentId: String? = null,
    val validFrom: String = "",
    val validUntil: String = "",
    val label: String = "",
    val holderIds: Set<String> = emptySet(),
    val recipientIds: Set<String> = emptySet(),
    val useIssuerLink: Boolean = false,
    val url: String = "",
    val selectedFileName: String? = null,
    val selectedMediaType: String? = null,
    val selectedFileBytes: ByteArray? = null,
    val hasExistingFile: Boolean = false,
    val existingUrl: String? = null,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val conflict: ConflictNotice? = null,
) {
    val isEditing: Boolean get() = ticketId != null
    val createsBooking: Boolean get() = bookingId == null && ticketId == null

    fun toRequest(validFromInstant: String?, validUntilInstant: String?): WriteTicketRequestDto {
        val bytes = selectedFileBytes
        return WriteTicketRequestDto(
            expectedRevision = baseRevision,
            label = label.trim(),
            holderIds = holderIds.toList(),
            recipientIds = recipientIds.toList(),
            url = if (useIssuerLink) url.trim().ifEmpty { null } else null,
            mediaType = if (useIssuerLink) null else selectedMediaType,
            contentBase64 = if (!useIssuerLink && bytes != null) Base64.getEncoder().encodeToString(bytes) else null,
            relevance = TicketRelevanceDto(
                stopId = stopId,
                validFrom = validFromInstant,
                validUntil = validUntilInstant,
                stayId = stayId,
                transportId = transportId,
                transportSegmentId = transportSegmentId,
                replaceEventLink = true,
            ),
            newBooking = if (createsBooking) NewTicketBookingDto(bookingTitle.trim(), bookingCategory.apiValue, bookingStopIds.toList()) else null,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TicketEditorUiState) return false
        return tripId == other.tripId &&
            bookingId == other.bookingId &&
            ticketId == other.ticketId &&
            baseRevision == other.baseRevision &&
            bookingTitle == other.bookingTitle &&
            bookingCategory == other.bookingCategory &&
            bookingStopIds == other.bookingStopIds &&
            stopId == other.stopId &&
            stayId == other.stayId &&
            transportId == other.transportId &&
            transportSegmentId == other.transportSegmentId &&
            validFrom == other.validFrom &&
            validUntil == other.validUntil &&
            label == other.label &&
            holderIds == other.holderIds &&
            recipientIds == other.recipientIds &&
            useIssuerLink == other.useIssuerLink &&
            url == other.url &&
            selectedFileName == other.selectedFileName &&
            selectedMediaType == other.selectedMediaType &&
            (selectedFileBytes contentEquals other.selectedFileBytes) &&
            hasExistingFile == other.hasExistingFile &&
            existingUrl == other.existingUrl &&
            isSaving == other.isSaving &&
            errorMessage == other.errorMessage &&
            conflict == other.conflict
    }

    override fun hashCode(): Int {
        var result = tripId.hashCode()
        result = 31 * result + (bookingId?.hashCode() ?: 0)
        result = 31 * result + (ticketId?.hashCode() ?: 0)
        result = 31 * result + baseRevision.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + holderIds.hashCode()
        result = 31 * result + recipientIds.hashCode()
        result = 31 * result + (selectedFileBytes?.contentHashCode() ?: 0)
        result = 31 * result + isSaving.hashCode()
        return result
    }

    companion object {
        fun fromTicket(
            tripId: String,
            ticket: Ticket,
            revision: Long,
            bookingStopIds: Set<String> = emptySet(),
        ): TicketEditorUiState =
            TicketEditorUiState(
                tripId = tripId,
                bookingId = ticket.bookingId,
                ticketId = ticket.id,
                baseRevision = revision,
                bookingStopIds = bookingStopIds,
                stopId = ticket.stopId,
                stayId = ticket.stayId,
                transportId = ticket.transportId,
                transportSegmentId = ticket.transportSegmentId,
                validFrom = ticket.validFrom?.let(::ticketLocalDateTime).orEmpty(),
                validUntil = ticket.validUntil?.let(::ticketLocalDateTime).orEmpty(),
                label = ticket.label,
                holderIds = ticket.holderIds.toSet(),
                recipientIds = ticket.recipientIds.toSet(),
                useIssuerLink = ticket.isIssuerOnly,
                url = ticket.url.orEmpty(),
                hasExistingFile = ticket.hasFile,
                existingUrl = ticket.url,
            )
    }
}

data class TicketViewerState(
    val ticket: Ticket,
    val bookingTitle: String,
    val referenceCode: String? = null,
    val holderNames: List<String> = emptyList(),
    val localFilePath: String,
)

data class SettingsUiState(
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
    val invitations: List<TripInvitationInfo> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isSubmitting: Boolean = false,
    val inviteRole: TripCollaboratorRole = TripCollaboratorRole.VIEWER,
    val createdInvitation: CreatedTripInvitation? = null,
)

data class IllucUiState(
    val activeSession: ActiveSession? = null,
    val isOnline: Boolean = true,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val temperatureUnitPreference: TemperatureUnitPreference = TemperatureUnitPreference.AUTO,
    val mapAppearance: MapAppearance = MapAppearance(),
    val reduceTransparency: Boolean = false,
    val autoRoutingEnabled: Boolean = true,
    val sessionExpiredNotice: String? = null,
    val signIn: SignInUiState = SignInUiState(),
    val trips: List<TripSummary> = emptyList(),
    val lastAllTripsRefreshedAt: Instant? = null,
    val isRefreshingTrips: Boolean = false,
    val tripsError: String? = null,
    val selectedTripId: String? = null,
    val selectedTripSnapshot: TripSnapshot? = null,
    val tripWeather: TripWeather? = null,
    val tripExplore: TripExploreUiState = TripExploreUiState(),
    val planner: PlannerUiState? = null,
    val selectedDayFilter: String? = null,
    val activeWorkspaceTab: TripWorkspaceTab = TripWorkspaceTab.PLAN,
    val mapModeActive: Boolean = false,
    val tripMapOpen: Boolean = false,
    val mapSelectedStopId: String? = null,
    val mapsConfig: MapsConfig? = null,
    val mapsConfigError: String? = null,
    val isRefreshingSelectedTrip: Boolean = false,
    val tripDetailError: String? = null,
    val isMutatingTrip: Boolean = false,
    val tripTickets: List<TicketWithOfflineState> = emptyList(),
    val isLoadingTickets: Boolean = false,
    val ticketsError: String? = null,
    val downloadingTicketIds: Set<String> = emptySet(),
    val ticketDownloadErrors: Map<String, String> = emptyMap(),
    val tripMembersCache: List<TripMember> = emptyList(),
    val dayRouteStates: Map<String, DayRouteState> = emptyMap(),
    val keptConflictIds: Set<String> = emptySet(),
    val toastMessage: String? = null,
    val tripEditor: TripEditorUiState? = null,
    val stopEditor: StopEditorUiState? = null,
    val tripEventEditor: TripEventEditorState? = null,
    val moveStopDialog: MoveStopDialogState? = null,
    val dayEditor: DayEditorUiState? = null,
    val collectionEditor: CollectionEditorUiState? = null,
    val bookingEditor: BookingEditorUiState? = null,
    val ticketEditor: TicketEditorUiState? = null,
    val ticketViewer: TicketViewerState? = null,
    val settings: SettingsUiState = SettingsUiState(),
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
