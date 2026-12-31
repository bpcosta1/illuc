package app.illuc.android.data.repository

import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.data.local.BookingEntity
import app.illuc.android.data.local.IllucDao
import app.illuc.android.data.local.MapItemEntity
import app.illuc.android.data.local.PlaceCollectionEntity
import app.illuc.android.data.local.StopEntity
import app.illuc.android.data.local.TravelLegPreferenceEntity
import app.illuc.android.data.local.TripBookingEntity
import app.illuc.android.data.local.TripDayEntity
import app.illuc.android.data.local.TripEntity
import app.illuc.android.data.model.BookingCategory
import app.illuc.android.data.model.BookingReference
import app.illuc.android.data.model.CachedTripEvents
import app.illuc.android.data.model.DayOrigin
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.LocationMetadata
import app.illuc.android.data.model.PlaceCollection
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.SavedPlace
import app.illuc.android.data.model.SavedRoute
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.SyncMetadata
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.data.model.TravelLegPreference
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import app.illuc.android.data.model.TripRole
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.TripSummary
import app.illuc.android.data.model.UserSummary
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
internal class TripSnapshotReader(
    private val dao: IllucDao,
    private val sessions: RepositorySessions,
    private val cacheJson: Json,
) {
    fun observeTrips(): Flow<List<TripSummary>> = sessions.activeSession.flatMapLatest { session ->
        if (session == null) {
            flowOf(emptyList())
        } else {
            dao.observeTripSummaries(session.namespaceKey).map { rows ->
                rows.map { row ->
                    TripSummary(
                        id = row.id,
                        title = row.title,
                        description = row.description,
                        startDate = row.startDate,
                        endDate = row.endDate,
                        homeTimeZone = row.homeTimeZone,
                        stopCount = row.stopCount,
                        revision = row.revision,
                        createdAt = row.createdAt,
                        updatedAt = row.updatedAt,
                        lastRefreshedAt = Instant.ofEpochMilli(row.lastRefreshedAtEpochMillis),
                        destination = row.destinationJson?.let { cacheJson.decodeFromString<PlaceLocation>(it) },
                        role = TripRole.fromApi(row.role),
                        owner = row.ownerJson?.let { cacheJson.decodeFromString<UserSummary>(it) },
                        memberCount = row.memberCount.coerceAtLeast(1),
                    )
                }
            }
        }
    }

    fun observeSyncMetadata(): Flow<SyncMetadata> = sessions.activeSession.flatMapLatest { session ->
        if (session == null) {
            flowOf(SyncMetadata(lastRefreshedAt = null))
        } else {
            dao.observeSyncMetadata(session.namespaceKey).map { entity ->
                SyncMetadata(
                    lastRefreshedAt = entity?.let { Instant.ofEpochMilli(it.lastRefreshedAtEpochMillis) },
                )
            }
        }
    }

    fun observeTripSnapshot(tripId: String): Flow<TripSnapshot?> =
        sessions.activeSession.flatMapLatest { session ->
            if (session == null) {
                flowOf(null)
            } else {
                val baseFlow = combine(
                    dao.observeTrip(session.namespaceKey, tripId),
                    dao.observeStopsForTrip(session.namespaceKey, tripId),
                    dao.observeBookingsForTrip(session.namespaceKey, tripId),
                    dao.observeMapItems(session.namespaceKey, tripId),
                ) { tripEntity, stopEntities, bookingEntities, mapItems ->
                    SnapshotBaseRows(tripEntity, stopEntities, bookingEntities, mapItems)
                }
                val planningFlow = combine(
                    dao.observeTripDays(session.namespaceKey, tripId),
                    dao.observePlaceCollections(session.namespaceKey, tripId),
                    dao.observeTripBookings(session.namespaceKey, tripId),
                    dao.observeTravelLegPreferences(session.namespaceKey, tripId),
                ) { dayEntities, collectionEntities, tripBookingEntities, travelPrefEntities ->
                    SnapshotPlanningRows(dayEntities, collectionEntities, tripBookingEntities, travelPrefEntities)
                }
                combine(baseFlow, planningFlow) { base, planning ->
                    val tripEntity = base.trip ?: return@combine null
                    assembleSnapshot(
                        tripEntity = tripEntity,
                        stopEntities = base.stops,
                        bookingEntities = base.legacyBookings,
                        mapItems = base.mapItems,
                        dayEntities = planning.days,
                        collectionEntities = planning.collections,
                        tripBookingEntities = planning.tripBookings,
                        travelLegPreferenceEntities = planning.travelLegPreferences,
                    )
                }
            }
        }

    private data class SnapshotBaseRows(
        val trip: TripEntity?,
        val stops: List<StopEntity>,
        val legacyBookings: List<BookingEntity>,
        val mapItems: List<MapItemEntity>,
    )

    private data class SnapshotPlanningRows(
        val days: List<TripDayEntity>,
        val collections: List<PlaceCollectionEntity>,
        val tripBookings: List<TripBookingEntity>,
        val travelLegPreferences: List<TravelLegPreferenceEntity>,
    )

    private fun assembleSnapshot(
        tripEntity: TripEntity,
        stopEntities: List<StopEntity>,
        bookingEntities: List<BookingEntity>,
        mapItems: List<MapItemEntity>,
        dayEntities: List<TripDayEntity>,
        collectionEntities: List<PlaceCollectionEntity>,
        tripBookingEntities: List<TripBookingEntity>,
        travelLegPreferenceEntities: List<TravelLegPreferenceEntity> = emptyList(),
    ): TripSnapshot {
        val bookingsByStop = bookingEntities.groupBy { it.stopId }
        val domainStops = stopEntities.map { s ->
            val startMoment = if (s.startDate != null && s.startTime != null) {
                LocalMoment(date = s.startDate, time = s.startTime, timeZone = s.startTimeZone)
            } else {
                null
            }
            val endMoment = if (s.endDate != null && s.endTime != null) {
                LocalMoment(date = s.endDate, time = s.endTime, timeZone = s.endTimeZone)
            } else {
                null
            }
            val loc = s.locationName?.let {
                PlaceLocation(
                    name = it,
                    address = s.locationAddress,
                    latitude = s.locationLatitude,
                    longitude = s.locationLongitude,
                    metadata = s.locationMetadataJson?.let { cacheJson.decodeFromString<LocationMetadata>(it) },
                )
            }
            val arrLoc = s.arrivalLocationName?.let {
                PlaceLocation(
                    name = it,
                    address = s.arrivalLocationAddress,
                    latitude = s.arrivalLocationLatitude,
                    longitude = s.arrivalLocationLongitude,
                    metadata = s.arrivalMetadataJson?.let { cacheJson.decodeFromString<LocationMetadata>(it) },
                )
            }
            val stopBookings = bookingsByStop[s.id].orEmpty()
                .sortedBy { it.sortOrder }
                .map { b ->
                    BookingReference(
                        id = b.id,
                        provider = b.provider,
                        referenceCode = b.referenceCode,
                        url = b.url,
                        notes = b.notes,
                    )
                }

            ItineraryStop(
                id = s.id,
                tripId = s.tripId,
                dayDate = s.dayDate,
                position = s.position,
                category = StopCategory.fromApi(s.category),
                title = s.title,
                start = startMoment,
                end = endMoment,
                durationMinutes = s.durationMinutes,
                location = loc,
                arrivalLocation = arrLoc,
                notes = s.notes,
                bookings = stopBookings,
                createdAt = s.createdAt,
                updatedAt = s.updatedAt,
                savedPlaceId = s.savedPlaceId,
                progress = PlannerProgress.fromApi(s.progress),
                departureTime = s.departureTime,
            )
        }

        val stopsByDate = domainStops.groupBy { it.dayDate }
        val dayMetaByDate = dayEntities.associateBy { it.date }
        val allDates = (stopsByDate.keys + dayMetaByDate.keys).sorted()
        val days = allDates.map { date ->
            val meta = dayMetaByDate[date]
            ItineraryDay(
                date = date,
                stops = stopsByDate[date].orEmpty().sortedBy { it.position },
                title = meta?.title,
                notes = meta?.notes,
                origin = meta?.originJson?.let { cacheJson.decodeFromString<DayOrigin>(it) },
            )
        }

        val collections = collectionEntities
            .sortedBy { it.sortOrder }
            .map { entity ->
                PlaceCollection(
                    id = entity.id,
                    name = entity.name,
                    placeIds = try {
                        cacheJson.decodeFromString<List<String>>(entity.placeIdsJson)
                    } catch (_: Exception) {
                        emptyList()
                    },
                )
            }

        val tripBookings = tripBookingEntities
            .sortedBy { it.sortOrder }
            .map { entity ->
                val startMoment = if (entity.startDate != null && entity.startTime != null) {
                    LocalMoment(date = entity.startDate, time = entity.startTime, timeZone = entity.startTimeZone)
                } else {
                    null
                }
                val endMoment = if (entity.endDate != null && entity.endTime != null) {
                    LocalMoment(date = entity.endDate, time = entity.endTime, timeZone = entity.endTimeZone)
                } else {
                    null
                }
                TripBooking(
                    id = entity.id,
                    title = entity.title,
                    category = BookingCategory.fromApi(entity.category),
                    stayIds = entity.stayIdsJson?.let { cacheJson.decodeFromString<List<String>>(it) }.orEmpty(),
                    transportIds = entity.transportIdsJson?.let { cacheJson.decodeFromString<List<String>>(it) }.orEmpty(),
                    stopIds = try {
                        cacheJson.decodeFromString<List<String>>(entity.stopIdsJson)
                    } catch (_: Exception) {
                        emptyList()
                    },
                    provider = entity.provider,
                    referenceCode = entity.referenceCode,
                    url = entity.url,
                    notes = entity.notes,
                    start = startMoment,
                    end = endMoment,
                )
            }

        val events = tripEntity.tripEventsJson?.let { cacheJson.decodeFromString<CachedTripEvents>(it) }
        return TripSnapshot(
            stays = events?.stays.orEmpty(),
            transports = events?.transports.orEmpty(),
            trip = Trip(
                id = tripEntity.id,
                title = tripEntity.title,
                description = tripEntity.description,
                startDate = tripEntity.startDate,
                endDate = tripEntity.endDate,
                homeTimeZone = tripEntity.homeTimeZone,
                revision = tripEntity.revision,
                createdAt = tripEntity.createdAt,
                updatedAt = tripEntity.updatedAt,
                destination = tripEntity.destinationJson?.let { cacheJson.decodeFromString<PlaceLocation>(it) },
                role = TripRole.fromApi(tripEntity.role),
                owner = tripEntity.ownerJson?.let { cacheJson.decodeFromString<UserSummary>(it) },
                memberCount = tripEntity.memberCount.coerceAtLeast(1),
            ),
            days = days,
            savedPlaces = mapItems
                .filter { it.kind == "place" }
                .map { cacheJson.decodeFromString<SavedPlace>(it.payload) }
                .sortedWith(compareBy({ it.createdAt }, { it.id })),
            savedRoutes = mapItems
                .filter { it.kind == "route" }
                .map { cacheJson.decodeFromString<SavedRoute>(it.payload) }
                .sortedWith(compareBy({ it.createdAt }, { it.id })),
            collections = collections,
            bookings = tripBookings,
            travelLegPreferences = travelLegPreferenceEntities.map { entity ->
                TravelLegPreference(
                    fromEndpoint = entity.fromEndpoint,
                    toEndpoint = entity.toEndpoint,
                    mode = TravelLegMode.fromApi(entity.mode),
                    manualDurationMinutes = entity.manualDurationMinutes,
                    updatedAt = entity.updatedAt,
                )
            },
            snapshotVersion = tripEntity.snapshotVersion,
            generatedAt = tripEntity.generatedAt,
            lastRefreshedAt = Instant.ofEpochMilli(tripEntity.lastRefreshedAtEpochMillis),
        )
    }
}
