package app.illuc.android.data.model

import kotlinx.serialization.Serializable

@Serializable
data class PlaceEnrichment(
    val summary: String? = null,
    val imageUrl: String? = null,
    val imageAttribution: String? = null,
    val imageLicense: String? = null,
    val imageSourceUrl: String? = null,
    val wikipediaUrl: String? = null,
    val wikidataId: String? = null,
    val website: String? = null,
    val phone: String? = null,
    val openingHours: String? = null,
    val cuisine: String? = null,
    val fee: String? = null,
    val wheelchair: String? = null,
)

@Serializable
data class LocationMetadata(
    val category: String? = null,
    val timeZone: String? = null,
    val source: String? = null,
    val sourceId: String? = null,
    val attribution: List<String> = emptyList(),
    val enrichment: PlaceEnrichment? = null,
)

@Serializable
data class MapsConfig(
    val style: BasemapStyle,
    val capabilities: MapCapabilities,
)

@Serializable
data class BasemapStyle(
    val mode: String = "disabled",
    val url: String? = null,
    val attribution: List<String> = emptyList(),
)

@Serializable
data class MapCapabilities(
    val geocoding: Boolean = false,
    val autocomplete: Boolean = false,
    val reverseGeocoding: Boolean = false,
    val places: Boolean = false,
    val placeDetails: Boolean = false,
    val placeEnrichment: Boolean = false,
    val routing: Boolean = false,
    val transitRouting: Boolean = false,
    val optimizationPreview: Boolean = false,
    val manualPins: Boolean = false,
    val savedPlaces: Boolean = false,
    val savedRoutes: Boolean = false,
    val weather: Boolean = false,
)

enum class ExploreCategory(val value: String, val label: String) {
    FOOD("food", "Food"),
    LODGING("lodging", "Lodging"),
    SIGHTS("sights", "Sights"),
    SHOPPING("shopping", "Shopping"),
    TRANSPORT("transport", "Transport"),
    OUTDOORS("outdoors", "Outdoors"),
}

@Serializable
enum class RouteMode(val label: String) {
    @kotlinx.serialization.SerialName("walking")
    WALKING("Walking"),
    @kotlinx.serialization.SerialName("cycling")
    CYCLING("Cycling"),
    @kotlinx.serialization.SerialName("driving")
    DRIVING("Driving"),
}

@Serializable
data class RouteWaypoint(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val stopId: String? = null,
    val fixed: Boolean = false,
)

@Serializable
data class RouteRequest(
    val mode: RouteMode,
    val waypoints: List<RouteWaypoint>,
    val tripId: String? = null,
    val expectedRevision: Long? = null,
    val optimize: Boolean = false,
)

@Serializable
data class MultiLineGeometry(
    val type: String,
    val coordinates: List<List<List<Double>>>,
)

@Serializable
data class RouteLeg(
    val fromIndex: Int,
    val toIndex: Int,
    val distanceMeters: Double,
    val durationSeconds: Double,
)

@Serializable
data class CalculatedRoute(
    val order: List<Int>,
    val geometry: MultiLineGeometry,
    val legs: List<RouteLeg>,
    val attribution: List<String>,
    val distanceMeters: Double,
    val durationSeconds: Double,
)

@Serializable
data class RouteResponse(
    val route: CalculatedRoute,
    val optimizationPreview: CalculatedRoute? = null,
    val tripRevision: Long? = null,
)

@Serializable
data class SavedPlace(
    val id: String,
    val tripId: String,
    val location: PlaceLocation,
    val notes: String? = null,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class SavedRouteWaypoint(
    val latitude: Double,
    val longitude: Double,
    val fixed: Boolean,
    val stopId: String? = null,
)

@Serializable
data class SavedRoute(
    val id: String,
    val tripId: String,
    val name: String,
    val mode: RouteMode,
    val waypoints: List<SavedRouteWaypoint>,
    val route: CalculatedRoute,
    val createdAt: String,
)
