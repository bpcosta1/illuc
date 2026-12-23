package app.illuc.android.data.local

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
    val locationName: String?,
    val locationAddress: String?,
    val locationLatitude: Double?,
    val locationLongitude: Double?,
    val arrivalLocationName: String?,
    val arrivalLocationAddress: String?,
    val arrivalLocationLatitude: Double?,
    val arrivalLocationLongitude: Double?,
    val notes: String?,
    val createdAt: String,
    val updatedAt: String,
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
