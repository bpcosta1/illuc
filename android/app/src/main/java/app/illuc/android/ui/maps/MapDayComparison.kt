package app.illuc.android.ui.maps

import app.illuc.android.data.model.ItineraryDay
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private val dayColors = intArrayOf(
    0xff185ac8.toInt(), 0xffad410a.toInt(), 0xff09765f.toInt(), 0xff793abb.toInt(),
    0xff9d2856.toInt(), 0xff4b6217.toInt(), 0xff006a87.toInt(), 0xff733f2a.toInt(),
)

internal fun dayColor(index: Int): Int = dayColors[index.coerceAtLeast(0) % dayColors.size]

internal fun mapDays(days: List<ItineraryDay>, focused: String?, visible: List<String>?): List<ItineraryDay> {
    // A date change can invalidate a previously saved comparison.
    if (visible != null) days.filter { it.date in visible }.takeIf { it.isNotEmpty() }?.let { return it }
    return days.filter { focused == null || focused == it.date }
}

internal data class MapRouteLine(val points: List<List<Double>>, val color: Int, val offset: Float)

internal fun routeLane(points: List<List<Double>>, index: Int, dayCount: Int): Float {
    if (dayCount < 2) return 0f
    val first = points.first()
    val last = points.last()
    val direction = if (first[0] < last[0] || (first[0] == last[0] && first[1] <= last[1])) 1 else -1
    return direction * (index - (dayCount - 1) / 2f) * min(7f, 42f / (dayCount - 1))
}

internal fun nearbyDistanceMeters(a: MapPoint, b: MapPoint): Double {
    val rad = Math.PI / 180
    val h = sin((b.latitude - a.latitude) * rad / 2).let { it * it } +
        cos(a.latitude * rad) * cos(b.latitude * rad) * sin((b.longitude - a.longitude) * rad / 2).let { it * it }
    return 12_742_000 * asin(sqrt(h.coerceAtMost(1.0)))
}
