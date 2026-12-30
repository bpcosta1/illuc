package app.illuc.backend.trips

import app.illuc.backend.auth.AuthService
import app.illuc.backend.auth.InstanceRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.db.Database
import app.illuc.backend.http.BadRequestException
import app.illuc.backend.http.ConflictException
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.GoneException
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.PatchValue
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.ItineraryValidator
import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.MoveStopRequest
import app.illuc.backend.itinerary.ReorderDayStopsRequest
import app.illuc.backend.itinerary.StopBookingChanges
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.TravelPreferenceValidator
import app.illuc.backend.itinerary.TripEventValidator
import app.illuc.backend.itinerary.UpdateStopRequest
import app.illuc.backend.itinerary.ValidatedLocation
import app.illuc.backend.itinerary.ValidatedMoment
import app.illuc.backend.itinerary.WriteDayRequest
import app.illuc.backend.itinerary.WriteTravelLegPreferenceRequest
import app.illuc.backend.maps.AddSavedPlaceToItineraryRequest
import app.illuc.backend.maps.SavedMapRepository
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

internal class TripBookingService(
    private val database: Database,
    private val repository: TripRepository,
    private val eventRepository: TripEventRepository,
    private val clock: Clock,
) {
    fun createBooking(
        tripId: UUID,
        userId: UUID,
        request: WriteBookingRequest,
    ): TripSnapshot {
        val validated = validateWriteBookingRequest(request)
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            validateStopsBelongToTrip(conn, tripId, validated.stopIds, "stopIds")
            validateStaysBelongToTrip(conn, tripId, validated.stayIds.orEmpty(), "stayIds")
            validateTransportsBelongToTrip(conn, tripId, validated.transportIds.orEmpty(), "transportIds")
            repository.insertBooking(
                conn = conn,
                id = UUID.randomUUID(),
                tripId = tripId,
                title = validated.title,
                category = request.category,
                stopIds = validated.stopIds,
                stayIds = validated.stayIds.orEmpty(),
                transportIds = validated.transportIds.orEmpty(),
                provider = validated.provider,
                referenceCode = validated.referenceCode,
                url = validated.url,
                notes = validated.notes,
                start = validated.start,
                end = validated.end,
                now = now,
            )
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun updateBooking(
        tripId: UUID,
        userId: UUID,
        bookingId: UUID,
        request: WriteBookingRequest,
    ): TripSnapshot {
        val validated = validateWriteBookingRequest(request)
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            if (repository.findBooking(conn, tripId, bookingId) == null) {
                throw NotFoundException("Booking '$bookingId' was not found in trip '$tripId'.")
            }
            validateStopsBelongToTrip(conn, tripId, validated.stopIds, "stopIds")
            validateStaysBelongToTrip(conn, tripId, validated.stayIds.orEmpty(), "stayIds")
            validateTransportsBelongToTrip(conn, tripId, validated.transportIds.orEmpty(), "transportIds")
            repository.updateBooking(
                conn = conn,
                tripId = tripId,
                bookingId = bookingId,
                title = validated.title,
                category = request.category,
                stopIds = validated.stopIds,
                stayIds = validated.stayIds,
                transportIds = validated.transportIds,
                provider = validated.provider,
                referenceCode = validated.referenceCode,
                url = validated.url,
                notes = validated.notes,
                start = validated.start,
                end = validated.end,
                now = now,
            )
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun deleteBooking(
        tripId: UUID,
        userId: UUID,
        bookingId: UUID,
        expectedRevision: Long,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole = TripRole.EDITOR)
            if (!repository.deleteBooking(conn, tripId, bookingId)) {
                throw NotFoundException("Booking '$bookingId' was not found in trip '$tripId'.")
            }
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    private data class ValidatedWriteBooking(
        val title: String,
        val stopIds: List<UUID>,
        val stayIds: List<UUID>?,
        val transportIds: List<UUID>?,
        val provider: String?,
        val referenceCode: String?,
        val url: String?,
        val notes: String?,
        val start: ValidatedMoment?,
        val end: ValidatedMoment?,
    )

    private fun validateWriteBookingRequest(request: WriteBookingRequest): ValidatedWriteBooking {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val title = Validation.validateRequiredText(request.title, "title", 200, errors)
        val stopIds = Validation.parseUuidList(request.stopIds, "stopIds", MAX_STOPS_PER_BOOKING, errors)
        val stayIds = request.stayIds?.let { Validation.parseUuidList(it, "stayIds", MAX_STOPS_PER_BOOKING, errors) }
        val transportIds = request.transportIds?.let { Validation.parseUuidList(it, "transportIds", MAX_STOPS_PER_BOOKING, errors) }
        val provider = Validation.normalizeOptionalText(request.provider, "provider", 200, errors)
        val referenceCode = Validation.normalizeOptionalText(request.referenceCode, "referenceCode", 120, errors)
        val url = Validation.validateHttpUrl(request.url, "url", 2048, errors)
        val notes = Validation.normalizeOptionalText(request.notes, "notes", 10_000, errors)
        val start = ItineraryValidator.validateMoment(request.start, "start", errors)
        val end = ItineraryValidator.validateMoment(request.end, "end", errors)
        ItineraryValidator.validateMomentOrder(start, end, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }
        return ValidatedWriteBooking(
            title = title,
            stopIds = stopIds,
            stayIds = stayIds,
            transportIds = transportIds,
            provider = provider,
            referenceCode = referenceCode,
            url = url,
            notes = notes,
            start = start,
            end = end,
        )
    }

    fun validateSavedPlacesBelongToTrip(
        conn: Connection,
        tripId: UUID,
        placeIds: List<UUID>,
        field: String,
    ) {
        if (placeIds.isEmpty()) return
        val existing = repository.findExistingSavedPlaceIds(conn, tripId, placeIds)
        val missingErrors = placeIds.mapIndexedNotNull { index, id ->
            if (id in existing) {
                null
            } else {
                FieldError("$field[$index]", "Saved place '$id' was not found in this trip.")
            }
        }
        if (missingErrors.isNotEmpty()) {
            throw ValidationException(missingErrors)
        }
    }

    private fun validateStopsBelongToTrip(
        conn: Connection,
        tripId: UUID,
        stopIds: List<UUID>,
        field: String,
    ) {
        if (stopIds.isEmpty()) return
        val existing = repository.findExistingStopIds(conn, tripId, stopIds)
        val missingErrors = stopIds.mapIndexedNotNull { index, id ->
            if (id in existing) {
                null
            } else {
                FieldError("$field[$index]", "Stop '$id' was not found in this trip.")
            }
        }
        if (missingErrors.isNotEmpty()) {
            throw ValidationException(missingErrors)
        }
    }

    private fun validateStaysBelongToTrip(
        conn: Connection,
        tripId: UUID,
        stayIds: List<UUID>,
        field: String,
    ) {
        if (stayIds.isEmpty()) return
        val existing = eventRepository.findExistingStayIds(conn, tripId, stayIds)
        val missingErrors = stayIds.mapIndexedNotNull { index, id ->
            if (id in existing) null else FieldError("$field[$index]", "Stay '$id' was not found in this trip.")
        }
        if (missingErrors.isNotEmpty()) throw ValidationException(missingErrors)
    }

    private fun validateTransportsBelongToTrip(
        conn: Connection,
        tripId: UUID,
        transportIds: List<UUID>,
        field: String,
    ) {
        if (transportIds.isEmpty()) return
        val existing = eventRepository.findExistingTransportIds(conn, tripId, transportIds)
        val missingErrors = transportIds.mapIndexedNotNull { index, id ->
            if (id in existing) null else FieldError("$field[$index]", "Transport '$id' was not found in this trip.")
        }
        if (missingErrors.isNotEmpty()) throw ValidationException(missingErrors)
    }

    // --- Stops ---

    fun applyBookingChanges(
        conn: Connection,
        tripId: UUID,
        stopId: UUID,
        changes: StopBookingChanges?,
        hasLegacyBookings: Boolean,
        title: String,
        category: StopCategory,
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        now: Instant,
    ) {
        if (changes == null) return
        val errors = mutableListOf<FieldError>()
        val link = Validation.parseUuidList(changes.link, "bookingChanges.link", 50, errors)
        val unlink = Validation.parseUuidList(changes.unlink, "bookingChanges.unlink", 50, errors)
        if (hasLegacyBookings || link.intersect(unlink.toSet()).isNotEmpty()) {
            errors.add(FieldError("bookingChanges", "Conflicting booking edits."))
        }
        if (changes.create.size > 50) errors.add(FieldError("bookingChanges.create", "At most 50 bookings are allowed."))
        if (errors.isNotEmpty()) throw ValidationException(errors)
        for (id in link + unlink) {
            if (!repository.changeBookingLink(conn, tripId, stopId, id, id in link, MAX_STOPS_PER_BOOKING)) {
                throw ValidationException(listOf(FieldError("bookingChanges", "Booking missing or at its stop limit.")))
            }
        }
        changes.create.forEachIndexed { index, item ->
            val field = "bookingChanges.create[$index]"
            val provider = Validation.normalizeOptionalText(item.provider, "$field.provider", 200, errors)
            val reference = Validation.normalizeOptionalText(item.referenceCode, "$field.referenceCode", 120, errors)
            val url = Validation.validateHttpUrl(item.url, "$field.url", 2048, errors)
            val notes = Validation.normalizeOptionalText(item.notes, "$field.notes", 10_000, errors)
            if (listOf(provider, reference, url, notes).all { it == null }) {
                errors.add(FieldError(field, "Enter booking details."))
            }
            if (errors.isNotEmpty()) throw ValidationException(errors)
            repository.insertBooking(
                conn, UUID.randomUUID(), tripId, title, BookingCategory.fromStopCategory(category), listOf(stopId),
                provider, reference, url, notes, start, end, now,
            )
        }
    }

    companion object {
        private const val MAX_STOPS_PER_BOOKING = 200
    }
}
