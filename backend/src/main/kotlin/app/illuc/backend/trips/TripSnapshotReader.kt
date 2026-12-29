package app.illuc.backend.trips

import app.illuc.backend.auth.TripRole
import app.illuc.backend.itinerary.ItineraryDay
import app.illuc.backend.itinerary.ItineraryStop
import app.illuc.backend.itinerary.TravelLegPreference
import app.illuc.backend.itinerary.TripStay
import app.illuc.backend.itinerary.TripTransport
import app.illuc.backend.maps.SavedMapRepository
import app.illuc.backend.maps.SavedPlace
import app.illuc.backend.maps.SavedRoute
import java.sql.Connection
import java.time.Instant
import java.util.UUID

internal class TripSnapshotReader(
    private val bookingReader: TripBookingSnapshotReader,
    private val days: TripDayDao,
    private val eventRepository: TripEventRepository,
    private val travelPreferences: TravelPreferenceRepository,
) {
    fun loadTripStops(conn: Connection, tripId: UUID): List<ItineraryStop> {
        val loadedBookings = bookingReader.loadBookingsAndLinksForTrips(conn, listOf(tripId))
        return TripStopQueries.loadStopsForTrips(conn, listOf(tripId), loadedBookings.projectedStopBookings)[tripId].orEmpty()
    }

    fun loadTripSnapshot(conn: Connection, tripId: UUID, userId: UUID, generatedAt: Instant): TripSnapshot {
        val trip = TripDao.requireTripAccess(conn, tripId, userId, minRole = TripRole.VIEWER)
        return loadSnapshots(conn, listOf(trip), generatedAt).single()
    }

    fun loadAllTripSnapshots(conn: Connection, userId: UUID, generatedAt: Instant): AllTripsSnapshotResponse {
        val trips = TripDao.listTripsForUser(conn, userId)
        return AllTripsSnapshotResponse(
            snapshotVersion = 2,
            generatedAt = generatedAt.toString(),
            trips = loadSnapshots(conn, trips, generatedAt),
        )
    }

    private fun loadSnapshots(conn: Connection, trips: List<TripRecord>, generatedAt: Instant): List<TripSnapshot> {
        val tripIds = trips.map { it.id }
        val loadedBookings = bookingReader.loadBookingsAndLinksForTrips(conn, tripIds)
        val stopsByTrip = TripStopQueries.loadStopsForTrips(conn, tripIds, loadedBookings.projectedStopBookings)
        val dayDetailsByTrip = days.loadTripDaysForTrips(conn, tripIds)
        val placesByTrip = SavedMapRepository.places.loadByTrip(conn, tripIds)
        val routesByTrip = SavedMapRepository.routes.loadByTrip(conn, tripIds)
        val collectionsByTrip = TripCollectionDao.loadCollectionsForTrips(conn, tripIds)
        val staysByTrip = eventRepository.loadStaysForTrips(conn, tripIds)
        val transportsByTrip = eventRepository.loadTransportsForTrips(conn, tripIds)
        val travelPrefsByTrip = travelPreferences.loadForTrips(conn, tripIds)
        return trips.map { trip ->
            buildSnapshot(
                trip = trip,
                stops = stopsByTrip[trip.id].orEmpty(),
                dayDetails = dayDetailsByTrip[trip.id].orEmpty(),
                generatedAt = generatedAt,
                places = placesByTrip[trip.id].orEmpty(),
                routes = routesByTrip[trip.id].orEmpty(),
                collections = collectionsByTrip[trip.id].orEmpty(),
                bookings = loadedBookings.bookingsByTrip[trip.id].orEmpty(),
                stays = staysByTrip[trip.id].orEmpty(),
                transports = transportsByTrip[trip.id].orEmpty(),
                travelLegPreferences = travelPrefsByTrip[trip.id].orEmpty(),
            )
        }
    }

    private fun buildSnapshot(
        trip: TripRecord,
        stops: List<ItineraryStop>,
        dayDetails: List<TripDayRecord>,
        generatedAt: Instant,
        places: List<SavedPlace>,
        routes: List<SavedRoute>,
        collections: List<PlaceCollection>,
        bookings: List<TripBooking>,
        stays: List<TripStay>,
        transports: List<TripTransport>,
        travelLegPreferences: List<TravelLegPreference>,
    ): TripSnapshot {
        val stopsByDate = stops.groupBy { it.dayDate }
        val dayDetailsByDate = dayDetails.associateBy { it.dayDate.toString() }
        val allDates = (stopsByDate.keys + dayDetailsByDate.keys).sorted()
        val days = allDates.map { dayDate ->
            val details = dayDetailsByDate[dayDate]
            ItineraryDay(
                date = dayDate,
                stops = stopsByDate[dayDate].orEmpty().sortedBy { it.position },
                title = details?.title,
                notes = details?.notes,
                origin = details?.origin,
            )
        }

        return TripSnapshot(
            trip = trip.toDto(),
            days = days,
            snapshotVersion = 2,
            generatedAt = generatedAt.toString(),
            savedPlaces = places,
            savedRoutes = routes,
            collections = collections,
            bookings = bookings,
            stays = stays,
            transports = transports,
            travelLegPreferences = travelLegPreferences,
        )
    }
}
