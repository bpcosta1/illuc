package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.model.ApplyPlannerRequest
import app.illuc.android.data.model.DayWeather
import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlannerPreview
import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.data.model.PlannerRequest
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.WeatherKind
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.util.DateTimeFormatting
import app.illuc.android.util.SchedulePlanningEngine
import app.illuc.android.util.TripPlanningLogic
import app.illuc.android.util.WeatherFormatting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlannerDraft(
    val progress: PlannerProgress? = null,
    val departureTime: String? = null,
    val flexible: Set<String> = emptySet(),
)

data class PlannerUiState(
    val tripId: String,
    val revision: Long,
    val day: ItineraryDay,
    val stop: ItineraryStop?,
    val flexibleCandidates: List<ItineraryStop>,
    val forecast: DayWeather?,
    val draft: PlannerDraft,
    val preview: PlannerPreview? = null,
    val loading: Boolean = false,
    val applying: Boolean = false,
    val error: String? = null,
    val stale: Boolean = false,
)

internal fun DayWeather?.plannerRainHours(): List<Int> =
    this?.takeIf { it.kind == WeatherKind.FORECAST }?.hourly.orEmpty()
        .filter { point ->
            point.weatherCode in 51..67 || point.weatherCode in 80..82 || point.weatherCode in 95..99 ||
                (point.precipitationProbabilityPct ?: 0) >= 50 || (point.precipitationMm ?: 0.0) >= 1.0
        }
        .mapNotNull { DateTimeFormatting.parseLocalTime(it.time)?.hour }
        .distinct()

internal fun ItineraryStop.canReportDelay(): Boolean {
    if (start?.date != dayDate || end != null && end.date != dayDate) return false
    val finish = end ?: durationMinutes?.let { SchedulePlanningEngine.addMinutesToLocalMoment(start, it) } ?: start
    return finish.date == dayDate && finish.time < "23:59"
}

internal fun plannerCandidates(snapshot: TripSnapshot, day: ItineraryDay, stop: ItineraryStop?): List<ItineraryStop> {
    val booked = TripPlanningLogic.effectiveBookingsForTrip(snapshot).flatMap { it.stopIds }.toSet()
    val boundary = day.stops.indexOfLast {
        it.id == stop?.id || it.progress == PlannerProgress.COMPLETED || it.progress == PlannerProgress.DELAYED
    }
    return day.stops.drop(boundary + 1).filter {
        it.start != null && it.progress == PlannerProgress.PLANNED && !SchedulePlanningEngine.isFixedScheduleStop(it, booked)
    }
}

internal class TripPlannerController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
) {
    private var previewJob: Job? = null

    fun open(date: String, stopId: String?) {
        val state = uiState.value
        val snapshot = state.selectedTripSnapshot ?: return
        if (!snapshot.trip.role.canEdit || state.isMutatingTrip || state.planner?.applying == true) return
        val day = snapshot.days.firstOrNull { it.date == date } ?: return
        val stop = if (stopId == null) null else day.stops.firstOrNull { it.id == stopId } ?: return
        val forecast = state.tripWeather?.takeIf { it.tripId == snapshot.trip.id && !WeatherFormatting.isWeatherTooStale(it) }
            ?.days?.firstOrNull { it.date == date && it.kind == WeatherKind.FORECAST }
        val progress = when (stop?.progress) {
            null -> null
            PlannerProgress.PLANNED -> PlannerProgress.COMPLETED
            else -> PlannerProgress.PLANNED
        }
        val departure = stop?.let { SchedulePlanningEngine.resolveEffectiveEndMoment(it) ?: it.start }
            ?.let { SchedulePlanningEngine.addMinutesToLocalMoment(it, 15) }?.takeIf { it.date == date }?.time
        val planner = PlannerUiState(
            snapshot.trip.id, snapshot.trip.revision, day, stop, plannerCandidates(snapshot, day, stop), forecast,
            PlannerDraft(progress, departure),
        )
        previewJob?.cancel()
        uiState.update { it.copy(planner = planner) }
    }

    fun close() {
        previewJob?.cancel()
        uiState.update { if (it.planner?.applying == true) it else it.copy(planner = null) }
    }

    fun edit(draft: PlannerDraft) {
        previewJob?.cancel()
        uiState.update { state ->
            val planner = state.planner ?: return@update state
            if (planner.applying) state else state.copy(
                planner = planner.copy(draft = draft, preview = null, loading = false, error = null),
            )
        }
    }

    fun preview() {
        val state = uiState.value
        val planner = state.readyPlanner() ?: return
        val draft = planner.draft
        if (draft.progress == PlannerProgress.DELAYED && planner.stop?.canReportDelay() != true) return
        val request = PlannerRequest(
            expectedRevision = planner.revision,
            dayDate = planner.day.date,
            stopId = planner.stop?.id,
            progress = draft.progress?.apiValue,
            departureTime = draft.departureTime.takeIf { draft.progress == PlannerProgress.DELAYED },
            flexibleStopIds = planner.flexibleCandidates.map { it.id }.filter { it in draft.flexible },
            allowRouting = state.autoRoutingEnabled,
            rainyHours = planner.forecast.plannerRainHours(),
        )
        val loading = planner.copy(loading = true, preview = null, error = null)
        uiState.update { it.copy(planner = loading) }
        previewJob = scope.launch {
            val result = repository.previewPlan(planner.tripId, request)
            uiState.update {
                if (it.planner !== loading) it
                else it.copy(planner = when (result) {
                    is ApiResult.Success -> planner.copy(preview = result.data, error = null)
                    is ApiResult.Failure -> planner.failure(result.error)
                })
            }
        }
    }

    fun apply(optionId: String) {
        val planner = uiState.value.readyPlanner() ?: return
        if (planner.preview?.options?.none { it.id == optionId } != false) return
        val submitting = planner.copy(applying = true, error = null)
        uiState.update { it.copy(planner = submitting) }
        scope.launch {
            val result = repository.applyPlan(planner.tripId, ApplyPlannerRequest(planner.revision, optionId))
            uiState.update { state ->
                if (state.planner !== submitting) state
                else when (result) {
                    is ApiResult.Success -> state.copy(planner = null, toastMessage = "Day plan updated.")
                    is ApiResult.Failure -> state.copy(planner = planner.failure(result.error))
                }
            }
        }
    }

    private fun IllucUiState.readyPlanner() = planner?.takeIf {
        isOnline && !isMutatingTrip && !it.loading && !it.applying && !it.stale && it.tripId == selectedTripId &&
            selectedTripSnapshot?.trip?.revision == it.revision && selectedTripSnapshot.trip.role.canEdit
    }

    private fun PlannerUiState.failure(error: ApiError) = copy(
        error = if (error is ApiError.NotFound) "Planner unavailable or preview expired. Preview again on a compatible server."
            else error.userMessage,
        stale = error is ApiError.StaleRevision,
        preview = null,
    )
}
