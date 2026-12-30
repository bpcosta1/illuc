package app.illuc.backend.maps

import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.trips.TripSnapshot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MapStyle(
    val mode: String,
    val url: String? = null,
    val attribution: List<String> = emptyList(),
)

@Serializable
data class MapCapabilities(
    val geocoding: Boolean,
    val autocomplete: Boolean,
    val reverseGeocoding: Boolean,
    val places: Boolean,
    val placeDetails: Boolean,
    val routing: Boolean,
    val optimizationPreview: Boolean,
    val manualPins: Boolean = true,
    val savedPlaces: Boolean = true,
    val savedRoutes: Boolean = true,
    val placeEnrichment: Boolean = false,
    val transitRouting: Boolean = false,
    val weather: Boolean = false,
)

@Serializable
data class MapsConfig(val style: MapStyle, val capabilities: MapCapabilities)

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
) {
    fun isEmpty(): Boolean = summary == null &&
        imageUrl == null &&
        imageAttribution == null &&
        imageLicense == null &&
        imageSourceUrl == null &&
        wikipediaUrl == null &&
        wikidataId == null &&
        website == null &&
        phone == null &&
        openingHours == null &&
        cuisine == null &&
        fee == null &&
        wheelchair == null
}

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
data class MapSearchResponse(val results: List<Location>)

internal data class ExplorePlaceDiscovery(
    val places: List<Location>,
    val partial: Boolean,
    // Prefix ordered by verified landmark notability, before ordinary POIs.
    val landmarkCount: Int = 0,
)

data class Coordinates(val latitude: Double, val longitude: Double) {
    fun isValid(): Boolean = latitude in -90.0..90.0 && longitude in -180.0..180.0
    fun lonLat(): String = "$longitude,$latitude"
}

enum class PlaceCategory(val upstream: String) {
    FOOD("catering"),
    LODGING("accommodation"),
    SIGHTS("tourism.sights,tourism.attraction,entertainment.museum"),
    SHOPPING("commercial"),
    TRANSPORT("public_transport"),
    OUTDOORS("leisure.park,natural"),
}

sealed interface PlaceArea {
    data class Circle(val center: Coordinates, val radiusMeters: Int) : PlaceArea
    data class Bounds(val west: Double, val south: Double, val east: Double, val north: Double) : PlaceArea
}

@Serializable
enum class RouteMode(val upstream: String) {
    @SerialName("walking")
    WALKING("walk"),

    @SerialName("cycling")
    CYCLING("bicycle"),

    @SerialName("driving")
    DRIVING("drive"),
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
data class RouteLeg(
    val fromIndex: Int,
    val toIndex: Int,
    val distanceMeters: Double,
    val durationSeconds: Double,
)

@Serializable
data class MultiLineGeometry(
    val coordinates: List<List<List<Double>>>,
    val type: String = "MultiLineString",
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
data class TransitCoordinate(
    val latitude: Double,
    val longitude: Double,
)

@Serializable
data class TransitRouteRequest(
    val from: TransitCoordinate,
    val to: TransitCoordinate,
    val departureDate: String? = null,
    val departureTime: String? = null,
    val timeZone: String? = null,
)

@Serializable
enum class TransitLegMode {
    @SerialName("walk")
    WALK,

    @SerialName("subway")
    SUBWAY,

    @SerialName("bus")
    BUS,

    @SerialName("tram")
    TRAM,

    @SerialName("rail")
    RAIL,

    @SerialName("ferry")
    FERRY,

    @SerialName("other")
    OTHER,
}

@Serializable
enum class TransitScheduleType {
    @SerialName("scheduled")
    SCHEDULED,

    @SerialName("typical")
    TYPICAL,
}

@Serializable
data class TransitLeg(
    val mode: TransitLegMode,
    val durationSeconds: Double,
    val distanceMeters: Double? = null,
    val line: String? = null,
    val lineColor: String? = null,
    val lineTextColor: String? = null,
    val headsign: String? = null,
    val agency: String? = null,
    val fromName: String? = null,
    val toName: String? = null,
    val stopCount: Int? = null,
)

@Serializable
data class TransitRoute(
    val durationSeconds: Double,
    val walkingDurationSeconds: Double,
    val walkingDistanceMeters: Double,
    val transfers: Int,
    val scheduleType: TransitScheduleType,
    val legs: List<TransitLeg>,
    val geometry: MultiLineGeometry,
    val attribution: List<String>,
)

@Serializable
data class TransitRouteResponse(
    val route: TransitRoute,
)

@Serializable
data class WriteSavedPlaceRequest(val expectedRevision: Long, val location: Location, val notes: String? = null)

@Serializable
data class AddSavedPlaceToItineraryRequest(
    val expectedRevision: Long,
    val dayDate: String,
    val position: Int? = null,
    val category: StopCategory = StopCategory.ACTIVITY,
    val copyNotes: Boolean = false,
)

@Serializable
data class SavedPlace(
    val id: String,
    val tripId: String,
    val location: Location,
    val notes: String? = null,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class SavedPlaces(val savedPlaces: List<SavedPlace>)

@Serializable
data class SavedPlaceMutation(val savedPlace: SavedPlace, val snapshot: TripSnapshot)

@Serializable
data class SaveRouteRequest(val name: String, val expectedRevision: Long, val route: RouteRequest)

@Serializable
data class SavedRoute(
    val id: String,
    val tripId: String,
    val name: String,
    val mode: RouteMode,
    val waypoints: List<RouteWaypoint>,
    val route: CalculatedRoute,
    val createdAt: String,
)

@Serializable
data class SavedRoutes(val savedRoutes: List<SavedRoute>)

@Serializable
data class SavedRouteMutation(val savedRoute: SavedRoute, val snapshot: TripSnapshot)
