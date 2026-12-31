package app.illuc.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "sync_metadata",
    primaryKeys = ["namespaceKey"],
)
data class SyncMetadataEntity(
    val namespaceKey: String,
    val lastRefreshedAtEpochMillis: Long,
)

@Entity(
    tableName = "trips",
    primaryKeys = ["namespaceKey", "id"],
    indices = [
        Index(value = ["namespaceKey", "startDate", "updatedAt"]),
    ],
)
data class TripEntity(
    val namespaceKey: String,
    val id: String,
    val title: String,
    val description: String?,
    val startDate: String?,
    val endDate: String?,
    val homeTimeZone: String?,
    val revision: Long,
    val createdAt: String,
    val updatedAt: String,
    val snapshotVersion: Int,
    val generatedAt: String,
    val lastRefreshedAtEpochMillis: Long,
    @ColumnInfo(defaultValue = "0")
    val mapsSynced: Boolean = false,
    val destinationJson: String? = null,
    @ColumnInfo(defaultValue = "'owner'")
    val role: String = "owner",
    val ownerJson: String? = null,
    @ColumnInfo(defaultValue = "1")
    val memberCount: Int = 1,
    val tripEventsJson: String? = null,
)

@Entity(
    tableName = "stops",
    primaryKeys = ["namespaceKey", "id"],
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["namespaceKey", "id"],
            childColumns = ["namespaceKey", "tripId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["namespaceKey", "tripId", "dayDate", "position"]),
    ],
)
data class StopEntity(
    val namespaceKey: String,
    val id: String,
    val tripId: String,
    val dayDate: String,
    val position: Int,
    val category: String,
    val title: String,
    val startDate: String?,
    val startTime: String?,
    val startTimeZone: String?,
    val endDate: String?,
    val endTime: String?,
    val endTimeZone: String?,
    val durationMinutes: Int? = null,
    val locationName: String?,
    val locationAddress: String?,
    val locationLatitude: Double?,
    val locationLongitude: Double?,
    val arrivalLocationName: String?,
    val arrivalLocationAddress: String?,
    val arrivalLocationLatitude: Double?,
    val arrivalLocationLongitude: Double?,
    val locationMetadataJson: String? = null,
    val arrivalMetadataJson: String? = null,
    val notes: String?,
    val createdAt: String,
    val updatedAt: String,
    val savedPlaceId: String? = null,
    val progress: String? = null,
    val departureTime: String? = null,
)

@Entity(
    tableName = "bookings",
    primaryKeys = ["namespaceKey", "id"],
    foreignKeys = [
        ForeignKey(
            entity = StopEntity::class,
            parentColumns = ["namespaceKey", "id"],
            childColumns = ["namespaceKey", "stopId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["namespaceKey", "stopId"]),
        Index(value = ["namespaceKey", "tripId", "stopId", "sortOrder"]),
    ],
)
data class BookingEntity(
    val namespaceKey: String,
    val id: String,
    val tripId: String,
    val stopId: String,
    val sortOrder: Int,
    val provider: String?,
    val referenceCode: String,
    val url: String?,
    val notes: String?,
)

@Entity(
    tableName = "map_items",
    primaryKeys = ["namespaceKey", "tripId", "kind", "id"],
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["namespaceKey", "id"],
            childColumns = ["namespaceKey", "tripId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MapItemEntity(
    val namespaceKey: String,
    val tripId: String,
    val kind: String,
    val id: String,
    val payload: String,
)

@Entity(tableName = "maps_config", primaryKeys = ["namespaceKey"])
data class MapsConfigEntity(val namespaceKey: String, val payload: String)

@Entity(
    tableName = "trip_days",
    primaryKeys = ["namespaceKey", "tripId", "date"],
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["namespaceKey", "id"],
            childColumns = ["namespaceKey", "tripId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class TripDayEntity(
    val namespaceKey: String,
    val tripId: String,
    val date: String,
    val title: String?,
    val notes: String?,
    val originJson: String? = null,
)

@Entity(
    tableName = "place_collections",
    primaryKeys = ["namespaceKey", "tripId", "id"],
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["namespaceKey", "id"],
            childColumns = ["namespaceKey", "tripId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["namespaceKey", "tripId", "sortOrder"]),
    ],
)
data class PlaceCollectionEntity(
    val namespaceKey: String,
    val tripId: String,
    val id: String,
    val sortOrder: Int,
    val name: String,
    val placeIdsJson: String,
)

@Entity(
    tableName = "trip_bookings",
    primaryKeys = ["namespaceKey", "tripId", "id"],
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["namespaceKey", "id"],
            childColumns = ["namespaceKey", "tripId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["namespaceKey", "tripId", "sortOrder"]),
    ],
)
data class TripBookingEntity(
    val namespaceKey: String,
    val tripId: String,
    val id: String,
    val sortOrder: Int,
    val title: String,
    val category: String,
    val stopIdsJson: String,
    val provider: String?,
    val referenceCode: String?,
    val url: String?,
    val notes: String?,
    val startDate: String?,
    val startTime: String?,
    val startTimeZone: String?,
    val endDate: String?,
    val endTime: String?,
    val endTimeZone: String?,
    val stayIdsJson: String? = null,
    val transportIdsJson: String? = null,
)

// Intentionally not cascade-linked to trips: snapshot replacement uses INSERT OR REPLACE on trips,
// while private tickets are fetched separately per user and purged explicitly on trip/session loss.
@Entity(
    tableName = "private_tickets",
    primaryKeys = ["namespaceKey", "tripId", "id"],
    indices = [
        Index(value = ["namespaceKey", "tripId", "bookingId"]),
    ],
)
data class PrivateTicketEntity(
    val namespaceKey: String,
    val tripId: String,
    val id: String,
    val bookingId: String,
    val uploaderId: String,
    val label: String,
    val holderIdsJson: String,
    val recipientIdsJson: String,
    val url: String?,
    val mediaType: String?,
    val sizeBytes: Long?,
    val stopId: String? = null,
    val validFrom: String? = null,
    val validUntil: String? = null,
    val localFileName: String? = null,
    val localVerifiedBytes: Long? = null,
    val localVerifiedMediaType: String? = null,
    val stayId: String? = null,
    val transportId: String? = null,
    val transportSegmentId: String? = null,
)

// Cached separately from TripSnapshot so holder and access names remain readable offline.
@Entity(
    tableName = "trip_members",
    primaryKeys = ["namespaceKey", "tripId", "userId"],
)
data class TripMemberCacheEntity(
    val namespaceKey: String,
    val tripId: String,
    val userId: String,
    val username: String,
    val displayName: String,
    val role: String,
    val joinedAt: String,
)

@Entity(
    tableName = "travel_leg_preferences",
    primaryKeys = ["namespaceKey", "tripId", "fromEndpoint", "toEndpoint"],
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["namespaceKey", "id"],
            childColumns = ["namespaceKey", "tripId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["namespaceKey", "tripId"]),
    ],
)
data class TravelLegPreferenceEntity(
    val namespaceKey: String,
    val tripId: String,
    val fromEndpoint: String,
    val toEndpoint: String,
    val mode: String,
    val manualDurationMinutes: Int? = null,
    val updatedAt: String? = null,
)

// Intentionally not cascade-linked to trips: snapshot replacement uses INSERT OR REPLACE on trips,
// while weather forecasts are fetched separately and purged explicitly on trip/session loss.
@Entity(
    tableName = "trip_weather",
    primaryKeys = ["namespaceKey", "tripId"],
)
data class TripWeatherEntity(
    val namespaceKey: String,
    val tripId: String,
    val payloadJson: String,
    val fetchedAtEpochMillis: Long,
)
