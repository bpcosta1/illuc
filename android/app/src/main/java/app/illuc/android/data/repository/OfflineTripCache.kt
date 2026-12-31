package app.illuc.android.data.repository

import app.illuc.android.data.local.BookingEntity
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.MapItemEntity
import app.illuc.android.data.local.PlaceCollectionEntity
import app.illuc.android.data.local.StopEntity
import app.illuc.android.data.local.TicketFileStore
import app.illuc.android.data.local.TravelLegPreferenceEntity
import app.illuc.android.data.local.TripBookingEntity
import app.illuc.android.data.local.TripDayEntity
import app.illuc.android.data.local.TripEntity
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.CachedTripEvents
import app.illuc.android.data.model.TripSnapshot
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

internal class OfflineTripCache(
    private val dao: IllucDao,
    private val sessions: RepositorySessions,
    private val cacheMutex: Mutex,
    private val cacheJson: Json,
    private val ticketFileStore: TicketFileStore?,
    private val offlineMaps: RepositoryOfflineMaps,
) {
    suspend fun persistAllSnapshots(
        namespaceKey: String,
        snapshots: List<TripSnapshot>,
        refreshedAtMillis: Long,
    ) {
        val mapItems = mutableListOf<MapItemEntity>()
        val tripEntities = mutableListOf<TripEntity>()
        val stopEntities = mutableListOf<StopEntity>()
        val bookingEntities = mutableListOf<BookingEntity>()
        val tripDayEntities = mutableListOf<TripDayEntity>()
        val collectionEntities = mutableListOf<PlaceCollectionEntity>()
        val tripBookingEntities = mutableListOf<TripBookingEntity>()
        val travelPrefEntities = mutableListOf<TravelLegPreferenceEntity>()

        for (snapshot in snapshots) {
            mapItems += snapshot.toMapItems(namespaceKey)
            tripEntities += snapshot.toTripEntity(namespaceKey, refreshedAtMillis)
            val (stops, bookings) = snapshot.toStopAndBookingEntities(namespaceKey)
            stopEntities += stops
            bookingEntities += bookings
            tripDayEntities += snapshot.toTripDayEntities(namespaceKey)
            collectionEntities += snapshot.toPlaceCollectionEntities(namespaceKey)
            tripBookingEntities += snapshot.toTripBookingEntities(namespaceKey)
            travelPrefEntities += snapshot.toTravelLegPreferenceEntities(namespaceKey)
        }

        val removedTripIds = cacheMutex.withLock {
            if (sessions.activeSession.value?.namespaceKey != namespaceKey) return@withLock emptyList()
            val removed = dao.replaceNamespaceSnapshots(
                namespaceKey = namespaceKey,
                trips = tripEntities,
                stops = stopEntities,
                bookings = bookingEntities,
                refreshedAtEpochMillis = refreshedAtMillis,
                mapItems = mapItems,
                tripDays = tripDayEntities,
                placeCollections = collectionEntities,
                tripBookings = tripBookingEntities,
                travelLegPreferences = travelPrefEntities,
            )
            removed.forEach { removedId ->
                ticketFileStore?.clearTrip(namespaceKey, removedId)
            }
            removed
        }
        removedTripIds.forEach { removedId ->
            offlineMaps.clearTrip(namespaceKey, removedId)
        }
    }

    suspend fun persistSingleSnapshot(
        namespaceKey: String,
        snapshot: TripSnapshot,
        refreshedAtMillis: Long,
    ) {
        val tripEntity = snapshot.toTripEntity(namespaceKey, refreshedAtMillis)
        val (stops, bookings) = snapshot.toStopAndBookingEntities(namespaceKey)
        cacheMutex.withLock {
            if (sessions.activeSession.value?.namespaceKey != namespaceKey) return@withLock
            dao.replaceTripSnapshot(
                namespaceKey = namespaceKey,
                trip = tripEntity,
                stops = stops,
                bookings = bookings,
                refreshedAtEpochMillis = refreshedAtMillis,
                mapItems = snapshot.toMapItems(namespaceKey),
                tripDays = snapshot.toTripDayEntities(namespaceKey),
                placeCollections = snapshot.toPlaceCollectionEntities(namespaceKey),
                tripBookings = snapshot.toTripBookingEntities(namespaceKey),
                travelLegPreferences = snapshot.toTravelLegPreferenceEntities(namespaceKey),
            )
        }
    }

    private fun TripSnapshot.toTravelLegPreferenceEntities(namespaceKey: String): List<TravelLegPreferenceEntity> =
        travelLegPreferences.map { pref ->
            TravelLegPreferenceEntity(
                namespaceKey = namespaceKey,
                tripId = trip.id,
                fromEndpoint = pref.fromEndpoint,
                toEndpoint = pref.toEndpoint,
                mode = pref.mode.apiValue,
                manualDurationMinutes = pref.manualDurationMinutes,
                updatedAt = pref.updatedAt,
            )
        }

    private fun TripSnapshot.toTripDayEntities(namespaceKey: String): List<TripDayEntity> =
        days.mapNotNull { day ->
            val hasMetadata = !day.title.isNullOrBlank() || !day.notes.isNullOrBlank()
            if (hasMetadata || day.stops.isNotEmpty() || day.origin != null) {
                TripDayEntity(
                    namespaceKey = namespaceKey,
                    tripId = trip.id,
                    date = day.date,
                    title = day.title?.takeIf { it.isNotBlank() },
                    notes = day.notes?.takeIf { it.isNotBlank() },
                    originJson = day.origin?.let { cacheJson.encodeToString(it) },
                )
            } else {
                null
            }
        }

    private fun TripSnapshot.toPlaceCollectionEntities(namespaceKey: String): List<PlaceCollectionEntity> =
        collections.mapIndexed { index, collection ->
            PlaceCollectionEntity(
                namespaceKey = namespaceKey,
                tripId = trip.id,
                id = collection.id,
                sortOrder = index,
                name = collection.name,
                placeIdsJson = cacheJson.encodeToString(collection.placeIds),
            )
        }

    private fun TripSnapshot.toTripBookingEntities(namespaceKey: String): List<TripBookingEntity> =
        bookings.mapIndexed { index, booking ->
            TripBookingEntity(
                namespaceKey = namespaceKey,
                tripId = trip.id,
                id = booking.id,
                sortOrder = index,
                title = booking.title,
                category = booking.category.apiValue,
                stopIdsJson = cacheJson.encodeToString(booking.stopIds),
                stayIdsJson = cacheJson.encodeToString(booking.stayIds),
                transportIdsJson = cacheJson.encodeToString(booking.transportIds),
                provider = booking.provider,
                referenceCode = booking.referenceCode,
                url = booking.url,
                notes = booking.notes,
                startDate = booking.start?.date,
                startTime = booking.start?.time,
                startTimeZone = booking.start?.timeZone,
                endDate = booking.end?.date,
                endTime = booking.end?.time,
                endTimeZone = booking.end?.timeZone,
            )
        }

    private fun TripSnapshot.toMapItems(namespaceKey: String): List<MapItemEntity> = buildList {
        savedPlaces.forEach {
            add(MapItemEntity(namespaceKey, trip.id, "place", it.id, cacheJson.encodeToString(it)))
        }
        savedRoutes.forEach {
            add(MapItemEntity(namespaceKey, trip.id, "route", it.id, cacheJson.encodeToString(it)))
        }
    }

    private fun TripSnapshot.toTripEntity(
        namespaceKey: String,
        refreshedAtMillis: Long,
    ): TripEntity = TripEntity(
        namespaceKey = namespaceKey,
        id = trip.id,
        title = trip.title,
        description = trip.description,
        startDate = trip.startDate,
        endDate = trip.endDate,
        homeTimeZone = trip.homeTimeZone,
        revision = trip.revision,
        createdAt = trip.createdAt,
        updatedAt = trip.updatedAt,
        snapshotVersion = snapshotVersion,
        generatedAt = generatedAt,
        lastRefreshedAtEpochMillis = refreshedAtMillis,
        mapsSynced = true,
        tripEventsJson = cacheJson.encodeToString(CachedTripEvents(stays, transports)),
        destinationJson = trip.destination?.let { cacheJson.encodeToString(it) },
        role = trip.role.apiValue,
        ownerJson = trip.owner?.let { cacheJson.encodeToString(it) },
        memberCount = trip.memberCount.coerceAtLeast(1),
    )

    private fun TripSnapshot.toStopAndBookingEntities(
        namespaceKey: String,
    ): Pair<List<StopEntity>, List<BookingEntity>> {
        val stops = mutableListOf<StopEntity>()
        val bookings = mutableListOf<BookingEntity>()
        for (day in days) {
            for (stop in day.stops) {
                stops += StopEntity(
                    namespaceKey = namespaceKey,
                    id = stop.id,
                    tripId = stop.tripId,
                    dayDate = stop.dayDate,
                    position = stop.position,
                    category = stop.category.apiValue,
                    title = stop.title,
                    startDate = stop.start?.date,
                    startTime = stop.start?.time,
                    startTimeZone = stop.start?.timeZone,
                    endDate = stop.end?.date,
                    endTime = stop.end?.time,
                    endTimeZone = stop.end?.timeZone,
                    durationMinutes = stop.durationMinutes,
                    locationName = stop.location?.name,
                    locationAddress = stop.location?.address,
                    locationLatitude = stop.location?.latitude,
                    locationLongitude = stop.location?.longitude,
                    locationMetadataJson = stop.location?.metadata?.let { cacheJson.encodeToString(it) },
                    arrivalLocationName = stop.arrivalLocation?.name,
                    arrivalLocationAddress = stop.arrivalLocation?.address,
                    arrivalLocationLatitude = stop.arrivalLocation?.latitude,
                    arrivalLocationLongitude = stop.arrivalLocation?.longitude,
                    arrivalMetadataJson = stop.arrivalLocation?.metadata?.let { cacheJson.encodeToString(it) },
                    notes = stop.notes,
                    createdAt = stop.createdAt,
                    updatedAt = stop.updatedAt,
                    savedPlaceId = stop.savedPlaceId,
                    progress = stop.progress.apiValue,
                    departureTime = stop.departureTime,
                )
                stop.bookings.forEachIndexed { index, booking ->
                    bookings += BookingEntity(
                        namespaceKey = namespaceKey,
                        id = booking.id,
                        tripId = stop.tripId,
                        stopId = stop.id,
                        sortOrder = index,
                        provider = booking.provider,
                        referenceCode = booking.referenceCode,
                        url = booking.url,
                        notes = booking.notes,
                    )
                }
            }
        }
        return stops to bookings
    }

    suspend fun purgeTrip(session: ActiveSession, tripId: String) {
        var removed = false
        cacheMutex.withLock {
            if (sessions.activeSession.value == session) {
                dao.deleteTripAndPrivateData(session.namespaceKey, tripId)
                ticketFileStore?.clearTrip(session.namespaceKey, tripId)
                removed = true
            }
        }
        if (removed) {
            offlineMaps.clearTrip(session.namespaceKey, tripId)
        }
    }
}
