package app.illuc.backend.trips

import app.illuc.backend.auth.TripRole
import app.illuc.backend.db.Database
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.NotFoundException
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.DayOriginMode
import app.illuc.backend.itinerary.StayMutationResponse
import app.illuc.backend.itinerary.StopBookingChanges
import app.illuc.backend.itinerary.TransportMutationResponse
import app.illuc.backend.itinerary.TripEventValidator
import app.illuc.backend.itinerary.ValidatedDayOrigin
import app.illuc.backend.itinerary.ValidatedMoment
import app.illuc.backend.itinerary.WriteDayOriginRequest
import app.illuc.backend.itinerary.WriteStayRequest
import app.illuc.backend.itinerary.WriteTransportRequest
import java.sql.Connection
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class TripEventService(
    private val database: Database,
    private val tripRepository: TripRepository = TripRepository(),
    private val eventRepository: TripEventRepository = TripEventRepository(),
    private val clock: Clock = Clock.systemUTC(),
) {
    fun createStay(tripId: UUID, userId: UUID, request: WriteStayRequest): StayMutationResponse {
        val errors = mutableListOf<FieldError>()
        val validated = TripEventValidator.validateStay(request, existingNeedsReview = false, errors = errors)
        if (errors.isNotEmpty()) throw ValidationException(errors)

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            tripRepository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            validateSavedPlaceBelongsToTrip(conn, tripId, validated.savedPlaceId)
            val stayId = UUID.randomUUID()
            eventRepository.insertStay(conn, stayId, tripId, validated, now)
            applyEventBookingChanges(
                conn = conn,
                tripId = tripId,
                eventId = stayId,
                changes = request.bookingChanges,
                title = validated.title,
                category = BookingCategory.STAY,
                start = validated.checkInDate?.let { d -> validated.checkInTime?.let { t -> ValidatedMoment(d, t, validated.timeZone) } },
                end = validated.checkOutDate?.let { d -> validated.checkOutTime?.let { t -> ValidatedMoment(d, t, validated.timeZone) } },
                isStay = true,
                now = now,
            )
            tripRepository.bumpTripRevision(conn, tripId, now)
            val snapshot = tripRepository.loadTripSnapshot(conn, tripId, userId, now)
            val created = snapshot.stays.firstOrNull { it.id == stayId.toString() }
                ?: throw IllegalStateException("Stay '$stayId' missing from freshly loaded snapshot.")
            StayMutationResponse(stay = created, snapshot = snapshot)
        }
    }

    fun updateStay(tripId: UUID, userId: UUID, stayId: UUID, request: WriteStayRequest): StayMutationResponse {
        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            tripRepository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val existing = eventRepository.findStay(conn, tripId, stayId)
                ?: throw NotFoundException("Stay '$stayId' was not found in trip '$tripId'.")
            val errors = mutableListOf<FieldError>()
            val validated = TripEventValidator.validateStay(
                request,
                existingNeedsReview = existing.needsReview,
                errors = errors,
            )
            if (errors.isNotEmpty()) throw ValidationException(errors)
            validateSavedPlaceBelongsToTrip(conn, tripId, validated.savedPlaceId)
            eventRepository.updateStay(conn, tripId, stayId, validated, now)
            applyEventBookingChanges(
                conn = conn,
                tripId = tripId,
                eventId = stayId,
                changes = request.bookingChanges,
                title = validated.title,
                category = BookingCategory.STAY,
                start = validated.checkInDate?.let { d -> validated.checkInTime?.let { t -> ValidatedMoment(d, t, validated.timeZone) } },
                end = validated.checkOutDate?.let { d -> validated.checkOutTime?.let { t -> ValidatedMoment(d, t, validated.timeZone) } },
                isStay = true,
                now = now,
            )
            tripRepository.bumpTripRevision(conn, tripId, now)
            val snapshot = tripRepository.loadTripSnapshot(conn, tripId, userId, now)
            val updated = snapshot.stays.firstOrNull { it.id == stayId.toString() }
                ?: throw IllegalStateException("Stay '$stayId' missing from freshly loaded snapshot.")
            StayMutationResponse(stay = updated, snapshot = snapshot)
        }
    }

    fun deleteStay(tripId: UUID, userId: UUID, stayId: UUID, expectedRevision: Long): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, errors)
        if (errors.isNotEmpty()) throw ValidationException(errors)

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            tripRepository.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole = TripRole.EDITOR)
            if (!eventRepository.deleteStay(conn, tripId, stayId)) {
                throw NotFoundException("Stay '$stayId' was not found in trip '$tripId'.")
            }
            tripRepository.bumpTripRevision(conn, tripId, now)
            tripRepository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun createTransport(tripId: UUID, userId: UUID, request: WriteTransportRequest): TransportMutationResponse {
        val errors = mutableListOf<FieldError>()
        val validated = TripEventValidator.validateTransport(request, errors)
        if (errors.isNotEmpty()) throw ValidationException(errors)

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            tripRepository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val transportId = UUID.randomUUID()
            eventRepository.insertTransport(conn, transportId, tripId, validated, now)
            val firstSeg = validated.segments.firstOrNull()
            val lastSeg = validated.segments.lastOrNull()
            applyEventBookingChanges(
                conn = conn,
                tripId = tripId,
                eventId = transportId,
                changes = request.bookingChanges,
                title = validated.title,
                category = BookingCategory.TRANSPORT,
                start = firstSeg?.departureDate?.let { d -> firstSeg.departureTime?.let { t -> ValidatedMoment(d, t, firstSeg.departureTimeZone) } },
                end = lastSeg?.arrivalDate?.let { d -> lastSeg.arrivalTime?.let { t -> ValidatedMoment(d, t, lastSeg.arrivalTimeZone) } },
                isStay = false,
                now = now,
            )
            tripRepository.bumpTripRevision(conn, tripId, now)
            val snapshot = tripRepository.loadTripSnapshot(conn, tripId, userId, now)
            val created = snapshot.transports.firstOrNull { it.id == transportId.toString() }
                ?: throw IllegalStateException("Transport '$transportId' missing from freshly loaded snapshot.")
            TransportMutationResponse(transport = created, snapshot = snapshot)
        }
    }

    fun updateTransport(
        tripId: UUID,
        userId: UUID,
        transportId: UUID,
        request: WriteTransportRequest,
    ): TransportMutationResponse {
        val errors = mutableListOf<FieldError>()
        val validated = TripEventValidator.validateTransport(request, errors)
        if (errors.isNotEmpty()) throw ValidationException(errors)

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            tripRepository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            if (!eventRepository.transportExists(conn, tripId, transportId)) {
                throw NotFoundException("Transport '$transportId' was not found in trip '$tripId'.")
            }
            eventRepository.updateTransport(conn, tripId, transportId, validated, now)
            val firstSeg = validated.segments.firstOrNull()
            val lastSeg = validated.segments.lastOrNull()
            applyEventBookingChanges(
                conn = conn,
                tripId = tripId,
                eventId = transportId,
                changes = request.bookingChanges,
                title = validated.title,
                category = BookingCategory.TRANSPORT,
                start = firstSeg?.departureDate?.let { d -> firstSeg.departureTime?.let { t -> ValidatedMoment(d, t, firstSeg.departureTimeZone) } },
                end = lastSeg?.arrivalDate?.let { d -> lastSeg.arrivalTime?.let { t -> ValidatedMoment(d, t, lastSeg.arrivalTimeZone) } },
                isStay = false,
                now = now,
            )
            tripRepository.bumpTripRevision(conn, tripId, now)
            val snapshot = tripRepository.loadTripSnapshot(conn, tripId, userId, now)
            val updated = snapshot.transports.firstOrNull { it.id == transportId.toString() }
                ?: throw IllegalStateException("Transport '$transportId' missing from freshly loaded snapshot.")
            TransportMutationResponse(transport = updated, snapshot = snapshot)
        }
    }

    fun deleteTransport(tripId: UUID, userId: UUID, transportId: UUID, expectedRevision: Long): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, errors)
        if (errors.isNotEmpty()) throw ValidationException(errors)

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            tripRepository.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole = TripRole.EDITOR)
            if (!eventRepository.deleteTransport(conn, tripId, transportId)) {
                throw NotFoundException("Transport '$transportId' was not found in trip '$tripId'.")
            }
            tripRepository.bumpTripRevision(conn, tripId, now)
            tripRepository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun updateDayOrigin(
        tripId: UUID,
        userId: UUID,
        dayDate: LocalDate,
        request: WriteDayOriginRequest,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val validatedOrigin: ValidatedDayOrigin? = TripEventValidator.validateDayOrigin(request.origin, "origin", errors)
        if (errors.isNotEmpty()) throw ValidationException(errors)

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            tripRepository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            if (validatedOrigin?.mode == DayOriginMode.STAY) {
                val stayId = requireNotNull(validatedOrigin.stayId)
                if (stayId !in eventRepository.findExistingStayIds(conn, tripId, listOf(stayId))) {
                    throw ValidationException(
                        listOf(FieldError("origin.stayId", "Stay '$stayId' was not found in this trip.")),
                    )
                }
            }
            val existingDay = eventRepository.findTripDay(conn, tripId, dayDate)
            eventRepository.upsertTripDayOrigin(
                conn = conn,
                tripId = tripId,
                dayDate = dayDate,
                title = existingDay?.title,
                notes = existingDay?.notes,
                origin = validatedOrigin,
                now = now,
            )
            tripRepository.bumpTripRevision(conn, tripId, now)
            tripRepository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    private fun validateSavedPlaceBelongsToTrip(conn: Connection, tripId: UUID, savedPlaceId: UUID?) {
        if (savedPlaceId == null) return
        if (savedPlaceId !in tripRepository.findExistingSavedPlaceIds(conn, tripId, listOf(savedPlaceId))) {
            throw ValidationException(
                listOf(FieldError("savedPlaceId", "Saved place '$savedPlaceId' was not found in this trip.")),
            )
        }
    }

    private fun applyEventBookingChanges(
        conn: Connection,
        tripId: UUID,
        eventId: UUID,
        changes: StopBookingChanges?,
        title: String,
        category: BookingCategory,
        start: ValidatedMoment?,
        end: ValidatedMoment?,
        isStay: Boolean,
        now: Instant,
    ) {
        if (changes == null) return
        val errors = mutableListOf<FieldError>()
        val link = Validation.parseUuidList(changes.link, "bookingChanges.link", 50, errors)
        val unlink = Validation.parseUuidList(changes.unlink, "bookingChanges.unlink", 50, errors)
        if (link.intersect(unlink.toSet()).isNotEmpty()) {
            errors.add(FieldError("bookingChanges", "Conflicting booking edits."))
        }
        if (changes.create.size > 50) {
            errors.add(FieldError("bookingChanges.create", "At most 50 bookings are allowed."))
        }
        if (errors.isNotEmpty()) throw ValidationException(errors)

        for (bookingId in link + unlink) {
            val ok = if (isStay) {
                eventRepository.changeStayBookingLink(conn, tripId, eventId, bookingId, bookingId in link, MAX_EVENTS_PER_BOOKING)
            } else {
                eventRepository.changeTransportBookingLink(conn, tripId, eventId, bookingId, bookingId in link, MAX_EVENTS_PER_BOOKING)
            }
            if (!ok) {
                throw ValidationException(listOf(FieldError("bookingChanges", "Booking missing or at its event limit.")))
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
            tripRepository.insertBooking(
                conn = conn,
                id = UUID.randomUUID(),
                tripId = tripId,
                title = title,
                category = category,
                stopIds = emptyList(),
                stayIds = if (isStay) listOf(eventId) else emptyList(),
                transportIds = if (!isStay) listOf(eventId) else emptyList(),
                provider = provider,
                referenceCode = reference,
                url = url,
                notes = notes,
                start = start,
                end = end,
                now = now,
            )
        }
    }

    companion object {
        private const val MAX_EVENTS_PER_BOOKING = 200
    }
}
