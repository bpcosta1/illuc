package app.illuc.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class TripWithStopCountRow(
    val id: String,
    val title: String,
    val description: String?,
    val startDate: String?,
    val endDate: String?,
    val homeTimeZone: String?,
    val revision: Long,
    val createdAt: String,
    val updatedAt: String,
    val lastRefreshedAtEpochMillis: Long,
    val stopCount: Int,
    val destinationJson: String?,
    val role: String,
    val ownerJson: String?,
    val memberCount: Int,
)

@Dao
interface IllucDao {
    @Query(
        """
        SELECT t.id, t.title, t.description, t.startDate, t.endDate, t.homeTimeZone,
               t.revision, t.createdAt, t.updatedAt, t.lastRefreshedAtEpochMillis, t.destinationJson,
               t.role, t.ownerJson, t.memberCount,
               (SELECT COUNT(*) FROM stops s WHERE s.namespaceKey = t.namespaceKey AND s.tripId = t.id) AS stopCount
        FROM trips t
        WHERE t.namespaceKey = :namespaceKey
        ORDER BY CASE WHEN t.startDate IS NULL THEN 1 ELSE 0 END ASC,
                 t.startDate ASC,
                 t.updatedAt DESC
        """,
    )
    fun observeTripSummaries(namespaceKey: String): Flow<List<TripWithStopCountRow>>

    @Query("SELECT * FROM sync_metadata WHERE namespaceKey = :namespaceKey")
    fun observeSyncMetadata(namespaceKey: String): Flow<SyncMetadataEntity?>

    @Query("SELECT * FROM trips WHERE namespaceKey = :namespaceKey AND id = :tripId")
    fun observeTrip(namespaceKey: String, tripId: String): Flow<TripEntity?>

    @Query("SELECT * FROM trips WHERE namespaceKey = :namespaceKey AND id = :tripId")
    suspend fun getTrip(namespaceKey: String, tripId: String): TripEntity?

    @Query(
        """
        SELECT * FROM stops
        WHERE namespaceKey = :namespaceKey AND tripId = :tripId
        ORDER BY dayDate ASC, position ASC
        """,
    )
    fun observeStopsForTrip(namespaceKey: String, tripId: String): Flow<List<StopEntity>>

    @Query(
        """
        SELECT * FROM bookings
        WHERE namespaceKey = :namespaceKey AND tripId = :tripId
        ORDER BY stopId ASC, sortOrder ASC
        """,
    )
    fun observeBookingsForTrip(namespaceKey: String, tripId: String): Flow<List<BookingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncMetadata(entity: SyncMetadataEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrips(trips: List<TripEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStops(stops: List<StopEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookings(bookings: List<BookingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMapItems(items: List<MapItemEntity>)

    @Query("SELECT * FROM map_items WHERE namespaceKey = :namespaceKey AND tripId = :tripId ORDER BY kind, id")
    fun observeMapItems(namespaceKey: String, tripId: String): Flow<List<MapItemEntity>>

    @Query("SELECT * FROM trip_days WHERE namespaceKey = :namespaceKey AND tripId = :tripId ORDER BY date ASC")
    fun observeTripDays(namespaceKey: String, tripId: String): Flow<List<TripDayEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTripDays(days: List<TripDayEntity>)

    @Query("SELECT * FROM place_collections WHERE namespaceKey = :namespaceKey AND tripId = :tripId ORDER BY sortOrder ASC")
    fun observePlaceCollections(namespaceKey: String, tripId: String): Flow<List<PlaceCollectionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaceCollections(collections: List<PlaceCollectionEntity>)

    @Query("SELECT * FROM trip_bookings WHERE namespaceKey = :namespaceKey AND tripId = :tripId ORDER BY sortOrder ASC")
    fun observeTripBookings(namespaceKey: String, tripId: String): Flow<List<TripBookingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTripBookings(bookings: List<TripBookingEntity>)

    @Query("SELECT * FROM travel_leg_preferences WHERE namespaceKey = :namespaceKey AND tripId = :tripId ORDER BY fromEndpoint ASC, toEndpoint ASC")
    fun observeTravelLegPreferences(namespaceKey: String, tripId: String): Flow<List<TravelLegPreferenceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTravelLegPreferences(preferences: List<TravelLegPreferenceEntity>)

    @Query("SELECT DISTINCT tripId FROM private_tickets WHERE namespaceKey = :namespaceKey")
    suspend fun getTripsWithPrivateTickets(namespaceKey: String): List<String>

    @Query("SELECT * FROM private_tickets WHERE namespaceKey = :namespaceKey AND tripId = :tripId ORDER BY bookingId ASC, id ASC")
    fun observePrivateTickets(namespaceKey: String, tripId: String): Flow<List<PrivateTicketEntity>>

    @Query("SELECT * FROM private_tickets WHERE namespaceKey = :namespaceKey AND tripId = :tripId")
    suspend fun getPrivateTickets(namespaceKey: String, tripId: String): List<PrivateTicketEntity>

    @Query("SELECT * FROM private_tickets WHERE namespaceKey = :namespaceKey AND tripId = :tripId AND id = :ticketId")
    suspend fun getPrivateTicket(namespaceKey: String, tripId: String, ticketId: String): PrivateTicketEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrivateTickets(tickets: List<PrivateTicketEntity>)

    @Query(
        """
        UPDATE private_tickets
        SET localFileName = :localFileName,
            localVerifiedBytes = :localVerifiedBytes,
            localVerifiedMediaType = :localVerifiedMediaType
        WHERE namespaceKey = :namespaceKey AND tripId = :tripId AND id = :ticketId
        """,
    )
    suspend fun updatePrivateTicketFileState(
        namespaceKey: String,
        tripId: String,
        ticketId: String,
        localFileName: String?,
        localVerifiedBytes: Long?,
        localVerifiedMediaType: String?,
    )

    @Query(
        """
        UPDATE private_tickets
        SET localFileName = NULL,
            localVerifiedBytes = NULL,
            localVerifiedMediaType = NULL
        WHERE namespaceKey = :namespaceKey AND tripId = :tripId
        """,
    )
    suspend fun clearPrivateTicketFileStateForTrip(
        namespaceKey: String,
        tripId: String,
    )

    @Query("DELETE FROM private_tickets WHERE namespaceKey = :namespaceKey AND tripId = :tripId AND id = :ticketId")
    suspend fun deletePrivateTicket(namespaceKey: String, tripId: String, ticketId: String)

    @Query("DELETE FROM private_tickets WHERE namespaceKey = :namespaceKey AND tripId = :tripId")
    suspend fun deletePrivateTicketsForTrip(namespaceKey: String, tripId: String)

    @Query("DELETE FROM private_tickets WHERE namespaceKey = :namespaceKey")
    suspend fun deletePrivateTicketsForNamespace(namespaceKey: String)

    @Query("DELETE FROM private_tickets")
    suspend fun deleteAllPrivateTickets()

    @Query("SELECT * FROM trip_members WHERE namespaceKey = :namespaceKey AND tripId = :tripId ORDER BY displayName ASC")
    fun observeTripMembersCache(namespaceKey: String, tripId: String): Flow<List<TripMemberCacheEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTripMembersCache(members: List<TripMemberCacheEntity>)

    @Query("DELETE FROM trip_members WHERE namespaceKey = :namespaceKey AND tripId = :tripId")
    suspend fun deleteTripMembersForTrip(namespaceKey: String, tripId: String)

    @Query("DELETE FROM trip_members WHERE namespaceKey = :namespaceKey")
    suspend fun deleteTripMembersForNamespace(namespaceKey: String)

    @Query("DELETE FROM trip_members")
    suspend fun deleteAllTripMembers()

    @Transaction
    suspend fun replacePrivateTicketsForTrip(
        namespaceKey: String,
        tripId: String,
        tickets: List<PrivateTicketEntity>,
    ) {
        deletePrivateTicketsForTrip(namespaceKey, tripId)
        if (tickets.isNotEmpty()) {
            upsertPrivateTickets(tickets)
        }
    }

    @Transaction
    suspend fun replaceTripMembersCache(
        namespaceKey: String,
        tripId: String,
        members: List<TripMemberCacheEntity>,
    ) {
        deleteTripMembersForTrip(namespaceKey, tripId)
        if (members.isNotEmpty()) {
            upsertTripMembersCache(members)
        }
    }

    @Query("SELECT * FROM maps_config WHERE namespaceKey = :namespaceKey")
    fun observeMapsConfig(namespaceKey: String): Flow<MapsConfigEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMapsConfig(config: MapsConfigEntity)

    @Query("DELETE FROM maps_config WHERE namespaceKey = :namespaceKey")
    suspend fun deleteMapsConfig(namespaceKey: String)

    @Query("DELETE FROM maps_config")
    suspend fun deleteAllMapsConfig()

    @Query("SELECT * FROM trip_weather WHERE namespaceKey = :namespaceKey AND tripId = :tripId")
    fun observeTripWeather(namespaceKey: String, tripId: String): Flow<TripWeatherEntity?>

    @Query("SELECT * FROM trip_weather WHERE namespaceKey = :namespaceKey AND tripId = :tripId")
    suspend fun getTripWeather(namespaceKey: String, tripId: String): TripWeatherEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTripWeather(entity: TripWeatherEntity)

    @Query("DELETE FROM trip_weather WHERE namespaceKey = :namespaceKey AND tripId = :tripId")
    suspend fun deleteTripWeatherForTrip(namespaceKey: String, tripId: String)

    @Query("DELETE FROM trip_weather WHERE namespaceKey = :namespaceKey")
    suspend fun deleteTripWeatherForNamespace(namespaceKey: String)

    @Query("DELETE FROM trip_weather")
    suspend fun deleteAllTripWeather()

    @Query("SELECT * FROM trips WHERE namespaceKey = :namespaceKey")
    suspend fun getTrips(namespaceKey: String): List<TripEntity>

    @Query("DELETE FROM trips WHERE namespaceKey = :namespaceKey")
    suspend fun deleteTripsForNamespace(namespaceKey: String)

    @Query("DELETE FROM trips WHERE namespaceKey = :namespaceKey AND id = :tripId")
    suspend fun deleteTrip(namespaceKey: String, tripId: String)

    @Query("DELETE FROM sync_metadata WHERE namespaceKey = :namespaceKey")
    suspend fun deleteSyncMetadata(namespaceKey: String)

    @Query(
        """
        UPDATE trips
        SET lastRefreshedAtEpochMillis = :refreshedAtEpochMillis
        WHERE namespaceKey = :namespaceKey AND id = :tripId
        """,
    )
    suspend fun touchTripRefreshedAt(
        namespaceKey: String,
        tripId: String,
        refreshedAtEpochMillis: Long,
    )

    @Query("DELETE FROM trips")
    suspend fun deleteAllTrips()

    @Query("DELETE FROM sync_metadata")
    suspend fun deleteAllSyncMetadata()

    @Transaction
    suspend fun deleteTripAndPrivateData(namespaceKey: String, tripId: String) {
        deleteTrip(namespaceKey, tripId)
        deletePrivateTicketsForTrip(namespaceKey, tripId)
        deleteTripMembersForTrip(namespaceKey, tripId)
        deleteTripWeatherForTrip(namespaceKey, tripId)
    }

    @Transaction
    suspend fun replaceNamespaceSnapshots(
        namespaceKey: String,
        trips: List<TripEntity>,
        stops: List<StopEntity>,
        bookings: List<BookingEntity>,
        refreshedAtEpochMillis: Long,
        mapItems: List<MapItemEntity> = emptyList(),
        tripDays: List<TripDayEntity> = emptyList(),
        placeCollections: List<PlaceCollectionEntity> = emptyList(),
        tripBookings: List<TripBookingEntity> = emptyList(),
        travelLegPreferences: List<TravelLegPreferenceEntity> = emptyList(),
    ): List<String> {
        val knownTrips = getTrips(namespaceKey).associateBy { it.id }
        val serverIds = trips.mapTo(mutableSetOf()) { it.id }
        val removedTripIds = mutableListOf<String>()
        for (cached in knownTrips.values) {
            if (cached.id !in serverIds && cached.lastRefreshedAtEpochMillis <= refreshedAtEpochMillis) {
                deleteTripAndPrivateData(namespaceKey, cached.id)
                removedTripIds += cached.id
            }
        }
        val stopsByTrip = stops.groupBy { it.tripId }
        val bookingsByTrip = bookings.groupBy { it.tripId }
        val mapItemsByTrip = mapItems.groupBy { it.tripId }
        val daysByTrip = tripDays.groupBy { it.tripId }
        val collectionsByTrip = placeCollections.groupBy { it.tripId }
        val tripBookingsByTrip = tripBookings.groupBy { it.tripId }
        val travelPrefsByTrip = travelLegPreferences.groupBy { it.tripId }
        for (trip in trips) {
            replaceTripSnapshot(
                namespaceKey = namespaceKey,
                trip = trip,
                stops = stopsByTrip[trip.id].orEmpty(),
                bookings = bookingsByTrip[trip.id].orEmpty(),
                refreshedAtEpochMillis = refreshedAtEpochMillis,
                mapItems = mapItemsByTrip[trip.id].orEmpty(),
                tripDays = daysByTrip[trip.id].orEmpty(),
                placeCollections = collectionsByTrip[trip.id].orEmpty(),
                tripBookings = tripBookingsByTrip[trip.id].orEmpty(),
                travelLegPreferences = travelPrefsByTrip[trip.id].orEmpty(),
            )
        }
        upsertSyncMetadata(
            SyncMetadataEntity(
                namespaceKey = namespaceKey,
                lastRefreshedAtEpochMillis = refreshedAtEpochMillis,
            ),
        )
        return removedTripIds
    }

    @Transaction
    suspend fun replaceTripSnapshot(
        namespaceKey: String,
        trip: TripEntity,
        stops: List<StopEntity>,
        bookings: List<BookingEntity>,
        refreshedAtEpochMillis: Long,
        mapItems: List<MapItemEntity> = emptyList(),
        tripDays: List<TripDayEntity> = emptyList(),
        placeCollections: List<PlaceCollectionEntity> = emptyList(),
        tripBookings: List<TripBookingEntity> = emptyList(),
        travelLegPreferences: List<TravelLegPreferenceEntity> = emptyList(),
    ) {
        val cached = getTrip(namespaceKey, trip.id)
        if (cached != null && (cached.revision > trip.revision ||
                cached.revision == trip.revision && cached.mapsSynced && cached.lastRefreshedAtEpochMillis > refreshedAtEpochMillis)
        ) return
        // Replacing the trip atomically cascades its prior stops, bookings, days, collections, trip bookings, travel leg preferences, and map items.
        upsertTrips(listOf(trip))
        if (stops.isNotEmpty()) {
            upsertStops(stops)
        }
        if (bookings.isNotEmpty()) {
            upsertBookings(bookings)
        }
        if (mapItems.isNotEmpty()) upsertMapItems(mapItems)
        if (tripDays.isNotEmpty()) upsertTripDays(tripDays)
        if (placeCollections.isNotEmpty()) upsertPlaceCollections(placeCollections)
        if (tripBookings.isNotEmpty()) upsertTripBookings(tripBookings)
        if (travelLegPreferences.isNotEmpty()) upsertTravelLegPreferences(travelLegPreferences)
        upsertSyncMetadata(
            SyncMetadataEntity(
                namespaceKey = namespaceKey,
                lastRefreshedAtEpochMillis = refreshedAtEpochMillis,
            ),
        )
    }

    @Transaction
    suspend fun clearNamespace(namespaceKey: String) {
        deleteTripsForNamespace(namespaceKey)
        deleteSyncMetadata(namespaceKey)
        deleteMapsConfig(namespaceKey)
        deletePrivateTicketsForNamespace(namespaceKey)
        deleteTripMembersForNamespace(namespaceKey)
        deleteTripWeatherForNamespace(namespaceKey)
    }

    @Transaction
    suspend fun clearAll() {
        deleteAllTrips()
        deleteAllSyncMetadata()
        deleteAllMapsConfig()
        deleteAllPrivateTickets()
        deleteAllTripMembers()
        deleteAllTripWeather()
    }
}
