package app.illuc.android.data.model

import java.time.Instant

enum class StopCategory(val apiValue: String, val label: String) {
    ACTIVITY("activity", "Activity"),
    FLIGHT("flight", "Flight"),
    TRANSIT("transit", "Transit"),
    LODGING("lodging", "Lodging"),
    FOOD("food", "Food"),
    OTHER("other", "Other");

    companion object {
        fun fromApi(value: String): StopCategory =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: OTHER
    }
}

enum class ThemePreference(val storageValue: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromStorage(value: String?): ThemePreference =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

data class ServerInfo(
    val name: String,
    val version: String,
    val apiVersions: List<String>,
    val authMode: String,
    val singleHousehold: Boolean,
)

data class HealthInfo(
    val status: String,
    val database: String,
    val version: String,
)

data class ActiveSession(
    val serverUrl: String,
    val sessionId: String,
    val token: String,
    val deviceName: String?,
    val createdAt: String,
    val expiresAt: String,
    val namespaceKey: String,
)

data class SessionInfo(
    val sessionId: String,
    val deviceName: String?,
    val createdAt: String,
    val lastUsedAt: String,
    val expiresAt: String,
    val current: Boolean,
)

data class LocalMoment(
    val date: String,
    val time: String,
    val timeZone: String? = null,
)

@kotlinx.serialization.Serializable
data class PlaceLocation(
    val name: String,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val metadata: LocationMetadata? = null,
)

data class BookingReference(
    val id: String,
    val provider: String? = null,
    val referenceCode: String,
    val url: String? = null,
    val notes: String? = null,
)

data class BookingReferenceDraft(
    val id: String? = null,
    val provider: String = "",
    val referenceCode: String = "",
    val url: String = "",
    val notes: String = "",
)

data class ItineraryStop(
    val id: String,
    val tripId: String,
    val dayDate: String,
    val position: Int,
    val category: StopCategory,
    val title: String,
    val start: LocalMoment? = null,
    val end: LocalMoment? = null,
    val location: PlaceLocation? = null,
    val arrivalLocation: PlaceLocation? = null,
    val notes: String? = null,
    val bookings: List<BookingReference> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)

data class ItineraryDay(
    val date: String,
    val stops: List<ItineraryStop>,
)

data class Trip(
    val id: String,
    val title: String,
    val description: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val homeTimeZone: String? = null,
    val revision: Long,
    val createdAt: String,
    val updatedAt: String,
    val destination: PlaceLocation? = null,
)

data class TripSummary(
    val id: String,
    val title: String,
    val description: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val homeTimeZone: String? = null,
    val stopCount: Int,
    val revision: Long,
    val createdAt: String,
    val updatedAt: String,
    val lastRefreshedAt: Instant? = null,
    val destination: PlaceLocation? = null,
)

data class TripSnapshot(
    val trip: Trip,
    val days: List<ItineraryDay>,
    val snapshotVersion: Int = 1,
    val generatedAt: String,
    val lastRefreshedAt: Instant? = null,
    val savedPlaces: List<SavedPlace> = emptyList(),
    val savedRoutes: List<SavedRoute> = emptyList(),
) {
    val allStops: List<ItineraryStop>
        get() = days.flatMap { it.stops }
}

data class SyncMetadata(
    val lastRefreshedAt: Instant?,
)
