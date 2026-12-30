package app.illuc.android.ui.maps

import app.illuc.android.data.model.DayWeather
import app.illuc.android.data.model.ExploreSuggestion
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.WeatherKind
import app.illuc.android.ui.state.IllucUiState
import app.illuc.android.ui.state.TripExploreRequestKey
import app.illuc.android.util.WeatherFormatting

internal enum class ExploreFilter(val label: String, val category: String? = null) {
    FOOD("Food", "food"),
    SIGHTS("Sights", "sights"),
    OUTDOORS("Outdoors", "outdoors"),
    INDOOR("Indoor"),
    FREE("Free"),
    DISMISSED("Dismissed"),
}

internal fun filterExploreSuggestions(
    suggestions: List<ExploreSuggestion>,
    filters: Set<ExploreFilter>,
): List<ExploreSuggestion> {
    val categories = filters.mapNotNull { it.category }
    val dismissed = ExploreFilter.DISMISSED in filters
    return suggestions.filter { suggestion ->
        suggestion.dismissed == dismissed &&
            (categories.isEmpty() || suggestion.category in categories) &&
            (ExploreFilter.INDOOR !in filters || suggestion.indoor) &&
            (ExploreFilter.FREE !in filters || suggestion.free)
    }
}

internal fun exploreSectionLabel(section: String): String? = when (section) {
    "saved" -> "Saved for this trip"
    "highlights" -> "Highlights"
    "local_food" -> "Local food"
    "nearby" -> "Nearby"
    "hidden_gems" -> "Hidden gems"
    else -> null
}

internal fun exploreStopCategory(category: String): StopCategory =
    if (category == "food") StopCategory.FOOD else StopCategory.ACTIVITY

internal fun freeMinutesBetween(
    previous: ItineraryStop,
    next: ItineraryStop,
    travelSeconds: Double?,
): Int? {
    val intervalMinutes = gapInterval(previous, next)?.second ?: return null
    val travelMinutes = travelSeconds?.let(::roundedTravelMinutes) ?: return null
    return (intervalMinutes - travelMinutes).takeIf { it > 0 }
}

internal fun isRainyForecast(day: DayWeather?): Boolean =
    day?.kind == WeatherKind.FORECAST && (
        day.weatherCode in 51..67 || day.weatherCode in 80..82 || day.weatherCode in 95..99 ||
            (day.precipitationProbabilityPct ?: 0) >= 50 || (day.precipitationMm ?: 0.0) >= 1.0
        )

internal fun currentExploreRequestKey(
    snapshot: TripSnapshot,
    workspace: TripWorkspaceState,
    uiState: IllucUiState,
): TripExploreRequestKey = TripExploreRequestKey(
    tripId = snapshot.trip.id,
    tripRevision = snapshot.trip.revision,
    date = workspace.gap.anchors?.date ?: workspace.exploreDate,
    afterStopId = workspace.gap.anchors?.afterId ?: workspace.exploreAfterStopId,
    beforeStopId = workspace.gap.anchors?.beforeId ?: workspace.exploreBeforeStopId,
    rainy = isRainyForecast(
        uiState.tripWeather?.takeIf { it.tripId == snapshot.trip.id }
            ?.takeUnless { WeatherFormatting.isWeatherTooStale(it) }
            ?.days?.firstOrNull { it.date == (workspace.gap.anchors?.date ?: workspace.exploreDate) },
    ),
)
