package app.illuc.android.ui.maps

import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlaceLocation
import app.illuc.android.data.model.RouteWaypoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal data class MapPoint(val latitude: Double, val longitude: Double) {
    val mercatorLatitude: Double get() = latitude.coerceIn(-85.051128, 85.051128)

    fun apiParameters() = mapOf("latitude" to latitude.toString(), "longitude" to longitude.toString())
    fun geoJson() = listOf(longitude, latitude)
}

internal fun PlaceLocation?.point(): MapPoint? {
    val lat = this?.latitude ?: return null
    val lon = longitude ?: return null
    return if (lat in -90.0..90.0 && lon in -180.0..180.0) MapPoint(lat, lon) else null
}

internal fun List<MapPoint>.withDestinationFallback(destination: MapPoint?): List<MapPoint> =
    ifEmpty { listOfNotNull(destination) }

internal data class MapBounds(val north: Double, val east: Double, val south: Double, val west: Double) {
    fun exploreParameters(): List<Map<String, String>> {
        val width = (east - west).let { if (it < 0) it + 360 else it }
        if (north - south <= 0 || north - south > 5 || width <= 0 || width > 5) return emptyList()
        return (if (west < east) listOf(west to east) else listOf(west to 180.0, -180.0 to east))
            .filter { (left, right) -> right > left }
            .map { (left, right) ->
                mapOf("west" to left.toString(), "south" to south.toString(),
                    "east" to right.toString(), "north" to north.toString())
            }
    }
}

internal fun ItineraryStop.isRouteAnchor(): Boolean = start != null || end != null || bookings.isNotEmpty()

internal fun List<ItineraryStop>.routeWaypoints(): List<RouteWaypoint> =
    filter { it.location.point() != null }.map { RouteWaypoint(stopId = it.id, fixed = it.isRouteAnchor()) }

internal fun List<ItineraryStop>.safePreviewOrder(order: List<Int>): List<String>? {
    // The full day must be represented before applying an optimization. That preserves stops
    // without coordinates and all timed or booked anchors.
    if (size < 4 || any { it.location.point() == null } || order.size != size ||
        order.toSet() != indices.toSet() || order == indices.toList()
    ) return null
    val anchors = indices.filter { it == 0 || it == lastIndex || this[it].isRouteAnchor() }
    if (anchors.any { order[it] != it }) return null
    if (anchors.zipWithNext().any { (a, b) -> (a + 1 until b).any { order[it] !in a + 1 until b } }) return null
    return order.map { this[it].id }
}

internal fun straightDistanceMeters(a: MapPoint, b: MapPoint): Double {
    val first = Math.toRadians(a.latitude)
    val second = Math.toRadians(b.latitude)
    val deltaLongitude = Math.toRadians(b.longitude - a.longitude)
    val h = sin((second - first) / 2).let { it * it } +
        cos(first) * cos(second) * sin(deltaLongitude / 2).let { it * it }
    val bounded = h.coerceIn(0.0, 1.0)
    return 2 * 6_371_000 * atan2(sqrt(bounded), sqrt(1 - bounded))
}

internal fun straightLine(a: MapPoint, b: MapPoint): List<List<List<Double>>> {
    val delta = b.longitude - a.longitude
    if (kotlin.math.abs(delta) <= 180) return listOf(listOf(a.geoJson(), b.geoJson()))
    val edge = if (delta > 0) -180.0 else 180.0
    val adjusted = b.longitude + 2 * edge
    val fraction = if (adjusted == a.longitude) 0.0 else (edge - a.longitude) / (adjusted - a.longitude)
    val latitude = a.latitude + (b.latitude - a.latitude) * fraction
    return listOf(listOf(a.geoJson(), listOf(edge, latitude)), listOf(listOf(-edge, latitude), b.geoJson()))
}
