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

internal class TripPlanningService(
    private val database: Database,
    private val repository: TripRepository,
    private val eventRepository: TripEventRepository,
    private val clock: Clock,
    private val bookingService: TripBookingService,
) {
    fun updateDay(
        tripId: UUID,
        userId: UUID,
        dayDate: LocalDate,
        request: WriteDayRequest,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val title = Validation.normalizeOptionalText(request.title, "title", 200, errors)
        val notes = Validation.normalizeOptionalText(request.notes, "notes", 10_000, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val existingDay = eventRepository.findTripDay(conn, tripId, dayDate)
            val existingOrigin = existingDay?.origin?.let {
                TripEventValidator.validateDayOrigin(it, "origin", mutableListOf())
            }
            eventRepository.upsertTripDayOrigin(conn, tripId, dayDate, title, notes, existingOrigin, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun upsertTravelLegPreference(
        tripId: UUID,
        userId: UUID,
        request: WriteTravelLegPreferenceRequest,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val validated = TravelPreferenceValidator.validateWriteRequest(request, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            val alreadyExists = repository.travelPreferences.exists(conn, tripId, validated.fromEndpoint, validated.toEndpoint)
            if (!alreadyExists && repository.travelPreferences.countForTrip(conn, tripId) >= TravelPreferenceValidator.MAX_PREFERENCES_PER_TRIP) {
                throw ValidationException(
                    listOf(
                        FieldError(
                            "fromEndpoint",
                            "At most ${TravelPreferenceValidator.MAX_PREFERENCES_PER_TRIP} travel leg preferences are allowed per trip.",
                        ),
                    ),
                )
            }
            repository.travelPreferences.upsert(conn, tripId, validated, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun deleteTravelLegPreference(
        tripId: UUID,
        userId: UUID,
        fromEndpoint: String?,
        toEndpoint: String?,
        expectedRevision: Long,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(expectedRevision, errors)
        val from = TravelPreferenceValidator.validateEndpoint(fromEndpoint, "fromEndpoint", errors)
        val to = TravelPreferenceValidator.validateEndpoint(toEndpoint, "toEndpoint", errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, expectedRevision, minRole = TripRole.EDITOR)
            if (repository.travelPreferences.delete(conn, tripId, from, to)) {
                repository.bumpTripRevision(conn, tripId, now)
            }
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun createCollection(
        tripId: UUID,
        userId: UUID,
        request: WriteCollectionRequest,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val name = Validation.validateRequiredText(request.name, "name", 200, errors)
        val placeIds = Validation.parseUuidList(request.placeIds, "placeIds", MAX_COLLECTION_PLACES, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            bookingService.validateSavedPlacesBelongToTrip(conn, tripId, placeIds, "placeIds")
            repository.insertCollection(conn, UUID.randomUUID(), tripId, name, placeIds, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun updateCollection(
        tripId: UUID,
        userId: UUID,
        collectionId: UUID,
        request: WriteCollectionRequest,
    ): TripSnapshot {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        val name = Validation.validateRequiredText(request.name, "name", 200, errors)
        val placeIds = Validation.parseUuidList(request.placeIds, "placeIds", MAX_COLLECTION_PLACES, errors)
        if (errors.isNotEmpty()) {
            throw ValidationException(errors)
        }

        val now = Instant.now(clock)
        return database.inTransaction { conn ->
            repository.lockTripForUpdate(conn, tripId, userId, request.expectedRevision, minRole = TripRole.EDITOR)
            if (!repository.collectionExists(conn, tripId, collectionId)) {
                throw NotFoundException("Collection '$collectionId' was not found in trip '$tripId'.")
            }
            bookingService.validateSavedPlacesBelongToTrip(conn, tripId, placeIds, "placeIds")
            repository.updateCollection(conn, tripId, collectionId, name, placeIds, now)
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    fun deleteCollection(
        tripId: UUID,
        userId: UUID,
        collectionId: UUID,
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
            if (!repository.deleteCollection(conn, tripId, collectionId)) {
                throw NotFoundException("Collection '$collectionId' was not found in trip '$tripId'.")
            }
            repository.bumpTripRevision(conn, tripId, now)
            repository.loadTripSnapshot(conn, tripId, userId, now)
        }
    }

    companion object {
        private const val MAX_COLLECTION_PLACES = 500
    }
}
