package app.illuc.android.ui.state

import app.illuc.android.data.api.ApiError
import app.illuc.android.data.api.ApiResult
import app.illuc.android.data.api.WriteTravelLegPreferenceRequestDto
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.ui.maps.DayConnectionKey
import app.illuc.android.ui.maps.DayRouteState
import app.illuc.android.ui.maps.DayRoutingEngine
import app.illuc.android.ui.maps.LegCacheKey
import app.illuc.android.ui.maps.ResolvedConnectionLeg
import app.illuc.android.ui.maps.RouteBatch
import app.illuc.android.util.TripPlanningLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class DayRoutesController(
    private val repository: IllucRepository,
    private val uiState: MutableStateFlow<IllucUiState>,
    private val scope: CoroutineScope,
) {
    // --- Automatic Day Routing (shared by Itinerary rows & Map view) ---

    private var dayRouteJob: Job? = null
    private var requestedRouteDates: List<String> = emptyList()
    private val legRouteCache = mutableMapOf<LegCacheKey, ResolvedConnectionLeg>()
    private var dayRouteGeneration = 0L

    fun cancelDayRoutes() {
        dayRouteGeneration++
        dayRouteJob?.cancel()
        dayRouteJob = null
    }

    fun clearRouteState() {
        cancelDayRoutes()
        requestedRouteDates = emptyList()
        legRouteCache.clear()
    }

    fun setAutoRoutingEnabled(enabled: Boolean) {
        repository.setAutoRoutingEnabled(enabled)
        cancelDayRoutes()
        if (!enabled) {
            uiState.update { state ->
                state.copy(dayRouteStates = state.dayRouteStates.mapValues { (_, day) -> day.copy(loadingKeys = emptySet()) })
            }
        }
    }

    fun ensureDayRoutes(dayDate: String) = ensureDayRoutes(listOf(dayDate))

    fun ensureDayRoutes(dates: List<String>) {
        cancelDayRoutes()
        requestedRouteDates = dates.distinct()
        val state = uiState.value
        val snapshot = state.selectedTripSnapshot ?: return
        val tripId = snapshot.trip.id
        val routingAvailable = state.autoRoutingEnabled && state.mapsConfig?.capabilities?.routing == true
        val canFetchOnline = state.isOnline && routingAvailable
        val savedLegCache = DayRoutingEngine.extractSavedRouteLegCache(snapshot.savedRoutes)

        val work = requestedRouteDates.associateWith { date ->
            val plan = DayRoutingEngine.buildDayRoutePlan(
                dayDate = date,
                dayStops = snapshot.days.firstOrNull { it.date == date }?.stops.orEmpty(),
                arrivalsOnDay = TripPlanningLogic.buildDayExtras(snapshot, date).arrivals,
                allDays = snapshot.days,
                preferences = snapshot.travelLegPreferences,
                snapshot = snapshot,
            )
            val resolved = plan.connections.mapNotNull { spec ->
                val key = LegCacheKey.of(spec.mode, spec.fromPoint, spec.toPoint)
                (legRouteCache[key] ?: savedLegCache[key])?.let { spec.key to it.copy(key = spec.key) }
            }.toMap()
            val missing = if (canFetchOnline) plan.connections.filterNot { it.key in resolved } else emptyList()
            val loadingKeys = missing.mapTo(mutableSetOf()) { it.key }
            val (summariesByEndpoint, orderedSummaries) = DayRoutingEngine.buildLegSummaries(
                plan = plan,
                resolvedLegs = resolved,
                loadingKeys = loadingKeys,
                failedKeys = emptySet(),
                routingEnabled = canFetchOnline,
            )
            val initial = DayRouteState(
                dayDate = date,
                legsByKey = resolved,
                loadingKeys = loadingKeys,
                skippedKeys = plan.skippedKeys,
                manualTransitMinutesByKey = plan.manualTransitMinutesByKey,
                missingLocationKeys = plan.missingLocationKeys,
                modeByKey = plan.modeByKey,
                dayOrigin = plan.dayOrigin,
                routingEnabled = canFetchOnline,
                legSummariesByEndpoint = summariesByEndpoint,
                orderedLegSummaries = orderedSummaries,
                attribution = resolved.values.flatMap { it.attribution }.distinct(),
            )
            Triple(initial, plan, DayRoutingEngine.batchConnections(missing))
        }
        uiState.update { it.copy(dayRouteStates = work.mapValues { (_, value) -> value.first }) }
        if (work.values.none { (_, _, batches) -> batches.isNotEmpty() }) return

        val generation = dayRouteGeneration
        dayRouteJob = scope.launch {
            delay(220)
            var remaining = 48
            var stopFetching = false
            fun current(): Boolean {
                val latest = uiState.value.selectedTripSnapshot
                return dayRouteGeneration == generation && latest?.trip?.id == tripId &&
                    latest.trip.revision == snapshot.trip.revision && latest.travelLegPreferences == snapshot.travelLegPreferences
            }

            for ((date, item) in work) {
                val (initial, plan, batches) = item
                val legs = initial.legsByKey.toMutableMap()
                val failed = mutableSetOf<DayConnectionKey>()

                suspend fun resolve(batch: RouteBatch) {
                    if (!current() || remaining <= 0 || stopFetching) return
                    val fromCache = batch.connections.mapNotNull { spec ->
                        val key = LegCacheKey.of(spec.mode, spec.fromPoint, spec.toPoint)
                        legRouteCache[key]?.let { spec.key to it.copy(key = spec.key) }
                    }.toMap()
                    legs.putAll(fromCache)
                    val outstanding = batch.connections.filterNot { it.key in fromCache }
                    if (outstanding.size != batch.connections.size) {
                        for (part in DayRoutingEngine.batchConnections(outstanding)) resolve(part)
                        return
                    }
                    remaining--
                    val result = repository.calculateRoute(batch.toRouteRequest())
                    if (!current()) return
                    when (result) {
                        is ApiResult.Success -> {
                            val resolved = DayRoutingEngine.extractResolvedLegs(batch, result.data.route).associateBy { it.key }
                            for (spec in batch.connections) {
                                val leg = resolved[spec.key]
                                if (leg == null) {
                                    failed += spec.key
                                } else {
                                    legs[leg.key] = leg
                                    legRouteCache[LegCacheKey.of(spec.mode, spec.fromPoint, spec.toPoint)] = leg
                                    if (legRouteCache.size > 256) legRouteCache.remove(legRouteCache.keys.first())
                                }
                            }
                        }
                        is ApiResult.Failure -> {
                            val status = (result.error as? ApiError.ServerError)?.statusCode
                            if (status == 422 && batch.connections.size > 1) {
                                val middle = batch.connections.size / 2
                                for (half in listOf(batch.connections.take(middle), batch.connections.drop(middle))) {
                                    for (part in DayRoutingEngine.batchConnections(half)) resolve(part)
                                }
                            } else {
                                batch.connections.mapTo(failed) { it.key }
                                stopFetching = status != 422
                            }
                        }
                    }
                }

                for (batch in batches) resolve(batch)
                if (!current()) return@launch
                val finalLegs = legs.toMap()
                val (summariesByEndpoint, orderedSummaries) = DayRoutingEngine.buildLegSummaries(
                    plan = plan,
                    resolvedLegs = finalLegs,
                    loadingKeys = emptySet(),
                    failedKeys = failed,
                    routingEnabled = canFetchOnline,
                )
                val complete = initial.copy(
                    legsByKey = finalLegs,
                    loadingKeys = emptySet(),
                    failedKeys = failed,
                    legSummariesByEndpoint = summariesByEndpoint,
                    orderedLegSummaries = orderedSummaries,
                    attribution = finalLegs.values.flatMap { it.attribution }.distinct(),
                )
                uiState.update { it.copy(dayRouteStates = it.dayRouteStates + (date to complete)) }
            }
        }
    }

    fun setTravelLegPreference(
        key: DayConnectionKey,
        mode: TravelLegMode,
        manualDurationMinutes: Int? = null,
    ) {
        val state = uiState.value
        val snapshot = state.selectedTripSnapshot ?: return
        if (!snapshot.trip.role.canEdit || !state.isOnline || state.isMutatingTrip) return
        val (fromEndpoint, toEndpoint) = key.toEndpointPair()
        uiState.update { it.copy(isMutatingTrip = true, tripDetailError = null) }
        scope.launch {
            val result = repository.upsertTravelLegPreference(
                tripId = snapshot.trip.id,
                request = WriteTravelLegPreferenceRequestDto(
                    expectedRevision = snapshot.trip.revision,
                    fromEndpoint = fromEndpoint,
                    toEndpoint = toEndpoint,
                    mode = mode.apiValue,
                    manualDurationMinutes = manualDurationMinutes,
                ),
            )
            uiState.update { current ->
                if (current.activeSession?.namespaceKey != state.activeSession?.namespaceKey) return@update current
                if (current.selectedTripId != snapshot.trip.id) return@update current.copy(isMutatingTrip = false)
                when (result) {
                    is ApiResult.Success -> current.copy(
                        isMutatingTrip = false,
                        stopEditor = current.stopEditor?.let { editor ->
                            if (editor.draft.baseRevision == snapshot.trip.revision) {
                                editor.copy(draft = editor.draft.copy(baseRevision = result.data.trip.revision))
                            } else {
                                editor
                            }
                        },
                    )
                    is ApiResult.Failure -> current.copy(
                        isMutatingTrip = false,
                        tripDetailError = result.error.userMessage,
                        stopEditor = current.stopEditor?.copy(errorMessage = result.error.userMessage),
                        moveStopDialog = current.moveStopDialog?.copy(errorMessage = result.error.userMessage),
                    )
                }
            }
        }
    }

    internal suspend fun estimateScheduleLegs(
        plan: app.illuc.android.ui.maps.DayRoutePlan,
    ): Map<Pair<String, String>, app.illuc.android.util.TravelLegSummary> {
        val state = uiState.value
        val snapshot = state.selectedTripSnapshot ?: return emptyMap()
        val enabled = state.isOnline && state.autoRoutingEnabled && state.mapsConfig?.capabilities?.routing == true
        val saved = DayRoutingEngine.extractSavedRouteLegCache(snapshot.savedRoutes)
        val resolved = mutableMapOf<DayConnectionKey, ResolvedConnectionLeg>()
        val failed = mutableSetOf<DayConnectionKey>()
        for (spec in plan.connections) {
            val cacheKey = LegCacheKey.of(spec.mode, spec.fromPoint, spec.toPoint)
            val leg = legRouteCache[cacheKey] ?: saved[cacheKey] ?: if (enabled) {
                val batch = RouteBatch(spec.mode, listOf(spec.fromPoint, spec.toPoint), listOf(spec))
                when (val result = repository.calculateRoute(batch.toRouteRequest())) {
                    is ApiResult.Success -> DayRoutingEngine.extractResolvedLegs(batch, result.data.route).singleOrNull()
                    is ApiResult.Failure -> null
                }
            } else {
                null
            }
            if (leg != null) resolved[spec.key] = leg.copy(key = spec.key)
            else if (enabled) failed += spec.key
        }
        return DayRoutingEngine.buildLegSummaries(plan, resolved, emptySet(), failed, enabled).first
    }

    fun keepScheduleConflict(issueId: String) {
        uiState.update { it.copy(keptConflictIds = it.keptConflictIds + issueId) }
    }
}
