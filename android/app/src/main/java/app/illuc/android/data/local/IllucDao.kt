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

    @Query("SELECT * FROM maps_config WHERE namespaceKey = :namespaceKey")
    fun observeMapsConfig(namespaceKey: String): Flow<MapsConfigEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMapsConfig(config: MapsConfigEntity)

    @Query("DELETE FROM maps_config WHERE namespaceKey = :namespaceKey")
    suspend fun deleteMapsConfig(namespaceKey: String)

    @Query("DELETE FROM maps_config")
    suspend fun deleteAllMapsConfig()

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
    suspend fun replaceNamespaceSnapshots(
        namespaceKey: String,
        trips: List<TripEntity>,
        stops: List<StopEntity>,
        bookings: List<BookingEntity>,
        refreshedAtEpochMillis: Long,
        mapItems: List<MapItemEntity> = emptyList(),
    ) {
        val knownTrips = getTrips(namespaceKey).associateBy { it.id }
        val serverIds = trips.mapTo(mutableSetOf()) { it.id }
        for (cached in knownTrips.values) {
            if (cached.id !in serverIds && cached.lastRefreshedAtEpochMillis <= refreshedAtEpochMillis) {
                deleteTrip(namespaceKey, cached.id)
            }
        }
        val stopsByTrip = stops.groupBy { it.tripId }
        val bookingsByTrip = bookings.groupBy { it.tripId }
        val mapItemsByTrip = mapItems.groupBy { it.tripId }
        for (trip in trips) {
            replaceTripSnapshot(
                namespaceKey, trip, stopsByTrip[trip.id].orEmpty(), bookingsByTrip[trip.id].orEmpty(),
                refreshedAtEpochMillis, mapItemsByTrip[trip.id].orEmpty(),
            )
        }
        upsertSyncMetadata(
            SyncMetadataEntity(
                namespaceKey = namespaceKey,
                lastRefreshedAtEpochMillis = refreshedAtEpochMillis,
            ),
        )
    }

    @Transaction
    suspend fun replaceTripSnapshot(
        namespaceKey: String,
        trip: TripEntity,
        stops: List<StopEntity>,
        bookings: List<BookingEntity>,
        refreshedAtEpochMillis: Long,
        mapItems: List<MapItemEntity> = emptyList(),
    ) {
        val cached = getTrip(namespaceKey, trip.id)
        if (cached != null && (cached.revision > trip.revision ||
                cached.revision == trip.revision && cached.mapsSynced && cached.lastRefreshedAtEpochMillis > refreshedAtEpochMillis)
        ) return
        // Replacing the trip atomically cascades its prior stops, bookings and map items.
        upsertTrips(listOf(trip))
        if (stops.isNotEmpty()) {
            upsertStops(stops)
        }
        if (bookings.isNotEmpty()) {
            upsertBookings(bookings)
        }
        if (mapItems.isNotEmpty()) upsertMapItems(mapItems)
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
    }

    @Transaction
    suspend fun clearAll() {
        deleteAllTrips()
        deleteAllSyncMetadata()
        deleteAllMapsConfig()
    }
}
