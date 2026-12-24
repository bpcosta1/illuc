package app.illuc.backend.maps

import app.illuc.backend.auth.TripRole
import app.illuc.backend.db.Database
import app.illuc.backend.http.FieldError
import app.illuc.backend.http.Validation
import app.illuc.backend.http.ValidationException
import app.illuc.backend.itinerary.ItineraryValidator
import app.illuc.backend.trips.TripRepository
import app.illuc.backend.trips.TripSnapshot
import java.sql.Connection
import java.time.Clock
import java.time.Instant
import java.util.UUID

internal class SavedMapsService(
    private val database: Database,
    private val clock: Clock,
    private val maps: MapService,
    private val trips: TripRepository = TripRepository(),
) {
    fun listPlaces(tripId: UUID, userId: UUID): SavedPlaces =
        SavedPlaces(read(tripId, userId) { SavedMapRepository.places.loadByTrip(it, listOf(tripId))[tripId].orEmpty() })

    fun getPlace(tripId: UUID, userId: UUID, id: UUID): SavedPlace =
        read(tripId, userId) { SavedMapRepository.places.get(it, tripId, id) }

    fun writePlace(tripId: UUID, userId: UUID, id: UUID?, request: WriteSavedPlaceRequest): SavedPlaceMutation {
        val errors = mutableListOf<FieldError>()
        val location = requireNotNull(ItineraryValidator.validateLocation(request.location, "location", errors))
        if (location.latitude == null || location.longitude == null) {
            errors.add(FieldError("location", "Provide latitude and longitude."))
        }
        val notes = Validation.normalizeOptionalText(request.notes, "notes", 10_000, errors)
        if (errors.isNotEmpty()) throw ValidationException(errors)

        val placeId = id ?: UUID.randomUUID()
        val (place, snapshot) = write(tripId, userId, request.expectedRevision) { conn, now ->
            val existing = id?.let { SavedMapRepository.places.get(conn, tripId, it) }
            val saved = SavedPlace(
                id = placeId.toString(),
                tripId = tripId.toString(),
                location = location.toDto(),
                notes = notes,
                createdAt = existing?.createdAt ?: now.toString(),
                updatedAt = now.toString(),
            )
            if (existing == null) SavedMapRepository.places.insert(conn, tripId, placeId, now, saved)
            else SavedMapRepository.places.replace(conn, tripId, placeId, saved)
            saved
        }
        return SavedPlaceMutation(place, snapshot)
    }

    fun deletePlace(tripId: UUID, userId: UUID, id: UUID, revision: Long): TripSnapshot =
        write(tripId, userId, revision) { conn, _ -> SavedMapRepository.places.delete(conn, tripId, id) }.second

    fun listRoutes(tripId: UUID, userId: UUID): SavedRoutes =
        SavedRoutes(read(tripId, userId) { SavedMapRepository.routes.loadByTrip(it, listOf(tripId))[tripId].orEmpty() })

    fun getRoute(tripId: UUID, userId: UUID, id: UUID): SavedRoute =
        read(tripId, userId) { SavedMapRepository.routes.get(it, tripId, id) }

    suspend fun saveRoute(tripId: UUID, userId: UUID, request: SaveRouteRequest, sessionId: UUID): SavedRouteMutation {
        val errors = mutableListOf<FieldError>()
        val name = Validation.validateRequiredText(request.name, "name", 200, errors)
        Validation.validateExpectedRevision(request.expectedRevision, errors)
        if (errors.isNotEmpty()) throw ValidationException(errors)
        val route = request.route
        if (route.optimize) invalidMapField("route.optimize", "To save a preview, send its explicit waypoint order without optimization.")
        if (route.tripId != null && parseMapUuid(route.tripId, "route.tripId") != tripId) {
            invalidMapField("route.tripId", "Must match the trip in the path.")
        }
        if (route.expectedRevision != null && route.expectedRevision != request.expectedRevision) {
            invalidMapField("route.expectedRevision", "Must match the revision of the save request.")
        }
        // Check editor permission before spending an upstream routing request.
        database.inTransaction(isolation = Connection.TRANSACTION_READ_COMMITTED, readOnly = true) { conn ->
            trips.requireTripAccess(conn, tripId, userId, minRole = TripRole.EDITOR)
        }
        val calculated = maps.calculate(
            route.copy(tripId = tripId.toString(), expectedRevision = request.expectedRevision),
            sessionId,
            userId,
        )
        val id = UUID.randomUUID()
        val (saved, snapshot) = write(tripId, userId, request.expectedRevision) { conn, now ->
            SavedRoute(
                id.toString(),
                tripId.toString(),
                name,
                route.mode,
                calculated.waypoints,
                calculated.response.route,
                now.toString(),
            ).also { SavedMapRepository.routes.insert(conn, tripId, id, now, it) }
        }
        return SavedRouteMutation(saved, snapshot)
    }

    fun deleteRoute(tripId: UUID, userId: UUID, id: UUID, revision: Long): TripSnapshot =
        write(tripId, userId, revision) { conn, _ -> SavedMapRepository.routes.delete(conn, tripId, id) }.second

    private fun <T> read(tripId: UUID, userId: UUID, block: (Connection) -> T): T =
        database.inTransaction(isolation = Connection.TRANSACTION_REPEATABLE_READ, readOnly = true) { conn ->
            trips.requireTripAccess(conn, tripId, userId, minRole = TripRole.VIEWER)
            block(conn)
        }

    private fun <T> write(tripId: UUID, userId: UUID, revision: Long, block: (Connection, Instant) -> T): Pair<T, TripSnapshot> {
        val errors = mutableListOf<FieldError>()
        Validation.validateExpectedRevision(revision, errors)
        if (errors.isNotEmpty()) throw ValidationException(errors)
        return database.inTransaction { conn ->
            trips.lockTripForUpdate(conn, tripId, userId, revision, minRole = TripRole.EDITOR)
            val now = clock.instant()
            val value = block(conn, now)
            trips.bumpTripRevision(conn, tripId, now)
            value to trips.loadTripSnapshot(conn, tripId, userId, now)
        }
    }
}
