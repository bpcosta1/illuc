package app.illuc.android.util

import app.illuc.android.data.model.ItineraryDay
import app.illuc.android.data.model.TripSnapshot
import app.illuc.android.data.model.ItineraryStop
import app.illuc.android.data.model.PlannerProgress
import app.illuc.android.data.model.LocalMoment
import app.illuc.android.data.model.StopCategory
import app.illuc.android.data.model.TravelLegMode
import app.illuc.android.data.model.TravelLegPreference
import app.illuc.android.data.model.Trip
import app.illuc.android.data.model.TripBooking
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class TravelLegEstimateStatus {
    ESTIMATED,
    MANUAL,
    LOADING,
    FAILED,
    DISABLED,
    MISSING_LOCATION,
    SKIPPED,
}

data class TravelLegSummary(
    val fromEndpoint: String,
    val toEndpoint: String,
    val toStopId: String,
    val mode: TravelLegMode,
    val manualDurationMinutes: Int? = null,
    val durationSeconds: Double? = null,
    val distanceMeters: Double? = null,
    val status: TravelLegEstimateStatus,
)

data class DayTravelTotals(
    val totalDurationSeconds: Double,
    val totalDistanceMeters: Double,
    val estimatedLegCount: Int,
    val manualTransitLegCount: Int,
    val missingEstimateCount: Int,
    val missingLocationCount: Int,
    val failedCount: Int,
    val disabledCount: Int,
    val loadingCount: Int,
    val skippedCount: Int,
    val singleMode: TravelLegMode?,
    val hasMissingDistance: Boolean,
)

enum class NeighborConflictKind {
    SHORTFALL,
    OVERLAP,
    OUT_OF_ORDER,
    UNKNOWN_DURATION,
    UNKNOWN_ZONE,
    UNKNOWN_TRANSFER,
}

enum class NeighborIssueSeverity {
    CONFLICT,
    UNKNOWN,
}

enum class NeighborDirection {
    PREVIOUS,
    NEXT,
    LEG,
}

data class NeighborScheduleIssue(
    val id: String,
    val direction: NeighborDirection,
    val fromEndpoint: String,
    val toEndpoint: String,
    val fromStopId: String? = null,
    val toStopId: String,
    val fromTitle: String,
    val toTitle: String,
    val kind: NeighborConflictKind,
    val severity: NeighborIssueSeverity,
    val shortfallMinutes: Int? = null,
    val overlapMinutes: Int? = null,
    val transferMinutes: Int? = null,
    val transferMode: TravelLegMode? = null,
    val sourceIsFixed: Boolean = false,
    val targetIsFixed: Boolean = false,
    val estimatedArrivalTime: String? = null,
    val message: String,
)

data class DayScheduleEvaluation(
    val issuesByStopId: Map<String, List<NeighborScheduleIssue>>,
    val issuesByLegKey: Map<Pair<String, String>, NeighborScheduleIssue>,
    val allIssues: List<NeighborScheduleIssue>,
)

data class CandidateNeighborPreview(
    val candidateIndex: Int,
    val previousTitle: String?,
    val nextTitle: String?,
    val previousIssue: NeighborScheduleIssue?,
    val nextIssue: NeighborScheduleIssue?,
    val previousLegKey: Pair<String, String>?,
    val nextLegKey: Pair<String, String>?,
)

data class FixedConfirmationShiftAnalysis(
    val hasDateChange: Boolean,
    val startDeltaDays: Long?,
    val fixedStops: List<ItineraryStop>,
    val flexibleStops: List<ItineraryStop>,
    val fixedOutsideNewDates: List<ItineraryStop>,
    val willSplitFixedFromFlexible: Boolean,
    val warningLines: List<String>,
)

object SchedulePlanningEngine {
    val VISIT_DURATION_PRESETS = listOf(30, 45, 60, 90, 120, 180)
    val MANUAL_TRANSIT_PRESETS = listOf(10, 15, 20, 30, 45, 60)

    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun formatVisitDuration(minutes: Int): String {
        if (minutes <= 0) return ""
        val hrs = minutes / 60
        val mins = minutes % 60
        return when {
            hrs == 0 -> "${mins}m"
            mins == 0 -> "${hrs}h"
            else -> "${hrs}h ${mins}m"
        }
    }

    fun formatTravelDuration(seconds: Double): String {
        val minutes = (seconds / 60.0).roundToInt().coerceAtLeast(1)
        return when {
            minutes < 60 -> "$minutes min"
            minutes % 60 == 0 -> "${minutes / 60} h"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
    }

    fun formatTravelDistance(meters: Double, locale: Locale = Locale.US): String {
        return if (meters < 1000.0) {
            val rounded = ((meters / 10.0).roundToInt() * 10).coerceAtLeast(10)
            "$rounded m"
        } else {
            String.format(locale, "%.1f km", meters / 1000.0)
        }
    }

    /**
     * Adds elapsed minutes to [moment]. When [moment.timeZone] is a valid IANA zone,
     * advances the true UTC instant so DST spring-forward / fall-back and midnight rollovers
     * yield the exact resulting local date and wall-clock time.
     */
    fun addMinutesToLocalMoment(moment: LocalMoment, minutes: Int): LocalMoment? {
        val date = DateTimeFormatting.parseLocalDate(moment.date) ?: return null
        val time = DateTimeFormatting.parseLocalTime(moment.time) ?: return null
        val tz = moment.timeZone?.takeIf { it.isNotBlank() }
        if (tz != null) {
            if (!DateTimeFormatting.isValidTimeZone(tz)) return null
            val zone = ZoneId.of(tz)
            val startInstant = ZonedDateTime.of(date, time, zone).toInstant()
            val endZoned = startInstant.plusSeconds(minutes.toLong() * 60L).atZone(zone)
            return LocalMoment(
                date = endZoned.toLocalDate().toString(),
                time = endZoned.toLocalTime().format(TIME_FMT),
                timeZone = tz,
            )
        }
        val endLocal = LocalDateTime.of(date, time).plusMinutes(minutes.toLong())
        return LocalMoment(
            date = endLocal.toLocalDate().toString(),
            time = endLocal.toLocalTime().format(TIME_FMT),
            timeZone = null,
        )
    }

    /**
     * Returns elapsed milliseconds `end - start`, or null when moments cannot be compared
     * (e.g., mixed zoned/unzoned or invalid time zone).
     */
    fun compareMomentsMillis(start: LocalMoment, end: LocalMoment): Long? {
        val sd = DateTimeFormatting.parseLocalDate(start.date) ?: return null
        val st = DateTimeFormatting.parseLocalTime(start.time) ?: return null
        val ed = DateTimeFormatting.parseLocalDate(end.date) ?: return null
        val et = DateTimeFormatting.parseLocalTime(end.time) ?: return null
        val stz = start.timeZone?.takeIf { it.isNotBlank() }
        val etz = end.timeZone?.takeIf { it.isNotBlank() }

        if ((stz != null) != (etz != null)) return null
        if (stz != null && etz != null) {
            if (!DateTimeFormatting.isValidTimeZone(stz) || !DateTimeFormatting.isValidTimeZone(etz)) {
                return null
            }
            val a: Instant = ZonedDateTime.of(sd, st, ZoneId.of(stz)).toInstant()
            val b: Instant = ZonedDateTime.of(ed, et, ZoneId.of(etz)).toInstant()
            return ChronoUnit.MILLIS.between(a, b)
        }
        val a = LocalDateTime.of(sd, st)
        val b = LocalDateTime.of(ed, et)
        return ChronoUnit.MILLIS.between(a, b)
    }

    private fun isUnambiguousZonedMoment(moment: LocalMoment): Boolean {
        val date = DateTimeFormatting.parseLocalDate(moment.date) ?: return false
        val time = DateTimeFormatting.parseLocalTime(moment.time) ?: return false
        val zone = moment.timeZone?.takeIf(DateTimeFormatting::isValidTimeZone) ?: return false
        return ZoneId.of(zone).rules.getValidOffsets(LocalDateTime.of(date, time)).size == 1
    }

    fun computeDurationMinutes(start: LocalMoment?, end: LocalMoment?): Int? {
        if (start == null || end == null) return null
        val diffMs = compareMomentsMillis(start, end) ?: return null
        if (diffMs <= 0L) return null
        return (diffMs / 60_000.0).roundToInt()
    }

    /**
     * Resolves the effective finish moment of a visit on its day:
     * reported delayed departure, explicit `end`, else `start + durationMinutes`. Returns null for lodging or unknown duration.
     */
    fun resolveEffectiveEndMoment(stop: ItineraryStop): LocalMoment? {
        if (stop.category == StopCategory.LODGING) return null
        if (stop.progress == PlannerProgress.DELAYED && stop.departureTime != null) {
            return stop.start?.copy(time = stop.departureTime)
        }
        if (stop.end != null) return stop.end
        val duration = stop.durationMinutes
        if (stop.start != null && duration != null && duration > 0) {
            return addMinutesToLocalMoment(stop.start, duration)
        }
        return null
    }

    fun isFixedScheduleStop(stop: ItineraryStop, bookedStopIds: Set<String>): Boolean =
        stop.category == StopCategory.FLIGHT ||
            stop.category == StopCategory.TRANSIT ||
            stop.category == StopCategory.LODGING ||
            stop.id in bookedStopIds ||
            stop.bookings.isNotEmpty()

    fun summarizeTravelTotals(legs: List<TravelLegSummary>): DayTravelTotals {
        var totalDuration = 0.0
        var totalDistance = 0.0
        var estimatedCount = 0
        var manualCount = 0
        var missingCount = 0
        var missingLocationCount = 0
        var failedCount = 0
        var disabledCount = 0
        var loadingCount = 0
        var skippedCount = 0
        var hasMissingDistance = false
        val activeModes = linkedSetOf<TravelLegMode>()

        for (leg in legs) {
            if (leg.status == TravelLegEstimateStatus.SKIPPED || leg.mode == TravelLegMode.SKIP) {
                skippedCount += 1
                continue
            }
            when {
                leg.status == TravelLegEstimateStatus.ESTIMATED && leg.durationSeconds != null -> {
                    totalDuration += leg.durationSeconds
                    if (leg.distanceMeters != null) totalDistance += leg.distanceMeters
                    else hasMissingDistance = true
                    estimatedCount += 1
                    activeModes += leg.mode
                }
                leg.status == TravelLegEstimateStatus.MANUAL && leg.durationSeconds != null -> {
                    totalDuration += leg.durationSeconds
                    estimatedCount += 1
                    manualCount += 1
                    hasMissingDistance = true
                    activeModes += TravelLegMode.TRANSIT
                }
                else -> {
                    missingCount += 1
                    when (leg.status) {
                        TravelLegEstimateStatus.MISSING_LOCATION -> missingLocationCount += 1
                        TravelLegEstimateStatus.FAILED -> failedCount += 1
                        TravelLegEstimateStatus.DISABLED -> disabledCount += 1
                        TravelLegEstimateStatus.LOADING -> loadingCount += 1
                        else -> Unit
                    }
                }
            }
        }

        return DayTravelTotals(
            totalDurationSeconds = totalDuration,
            totalDistanceMeters = totalDistance,
            estimatedLegCount = estimatedCount,
            manualTransitLegCount = manualCount,
            missingEstimateCount = missingCount,
            missingLocationCount = missingLocationCount,
            failedCount = failedCount,
            disabledCount = disabledCount,
            loadingCount = loadingCount,
            skippedCount = skippedCount,
            singleMode = if (activeModes.size == 1) activeModes.first() else null,
            hasMissingDistance = hasMissingDistance,
        )
    }

    fun formatTravelTotalsSummary(totals: DayTravelTotals, locale: Locale = Locale.US): String? {
        val parts = mutableListOf<String>()
        if (totals.estimatedLegCount > 0) {
            val modeLabel = when (totals.singleMode) {
                TravelLegMode.WALKING -> "walking"
                TravelLegMode.CYCLING -> "cycling"
                TravelLegMode.DRIVING -> "driving"
                TravelLegMode.TRANSIT -> "transit"
                else -> "travel"
            }
            val dur = formatTravelDuration(totals.totalDurationSeconds)
            if (totals.totalDistanceMeters > 0.0) {
                parts += "$dur $modeLabel · ${formatTravelDistance(totals.totalDistanceMeters, locale)}"
            } else {
                parts += "$dur $modeLabel"
            }
        }
        if (totals.missingEstimateCount > 0) {
            val legWord = if (totals.missingEstimateCount == 1) "leg" else "legs"
            val reasons = buildList {
                if (totals.missingLocationCount > 0) add("missing pin")
                if (totals.failedCount > 0) add("route unavailable")
                if (totals.disabledCount > 0) add("routing off")
                if (totals.loadingCount > 0) add("calculating")
            }
            val detail = if (reasons.isNotEmpty()) " (${reasons.joinToString(", ")})" else ""
            parts += "${totals.missingEstimateCount} $legWord unestimated$detail"
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private data class TransitionSource(
        val endpointKey: String,
        val stopId: String?,
        val title: String,
        val start: LocalMoment?,
        val end: LocalMoment?,
        val isLodging: Boolean,
        val isFixed: Boolean,
        val durationFromStart: Int? = null,
    )

    private fun modeVerb(mode: TravelLegMode?): String = when (mode) {
        TravelLegMode.WALKING -> "walk"
        TravelLegMode.CYCLING -> "cycle"
        TravelLegMode.DRIVING -> "drive"
        TravelLegMode.TRANSIT -> "transit"
        else -> "travel"
    }

    private fun makeIssueId(
        fromEndpoint: String,
        toEndpoint: String,
        kind: NeighborConflictKind,
        detail: String,
    ): String = "$fromEndpoint->$toEndpoint:${kind.name.lowercase(Locale.US)}:$detail"

    private fun evaluateTransition(
        source: TransitionSource,
        target: ItineraryStop,
        leg: TravelLegSummary?,
        bookedStopIds: Set<String>,
        @Suppress("UNUSED_PARAMETER") tripHomeTimeZone: String?,
        direction: NeighborDirection,
    ): NeighborScheduleIssue? {
        val targetStart = target.start ?: return null
        val toEndpoint = TravelEndpoints.stop(target.id)
        val targetIsFixed = isFixedScheduleStop(target, bookedStopIds)
        val targetLabel = if (targetIsFixed) "${target.title} (booked/fixed)" else target.title

        // 1. Out-of-order check against source.start
        if (source.start != null) {
            val startZoneMismatch = !source.start.timeZone.isNullOrBlank() != !targetStart.timeZone.isNullOrBlank()
            if (startZoneMismatch) {
                val missingName = if (source.start.timeZone.isNullOrBlank()) source.title else target.title
                return NeighborScheduleIssue(
                    id = makeIssueId(source.endpointKey, toEndpoint, NeighborConflictKind.UNKNOWN_ZONE, "${source.start.time}-${targetStart.time}"),
                    direction = direction,
                    fromEndpoint = source.endpointKey,
                    toEndpoint = toEndpoint,
                    fromStopId = source.stopId,
                    toStopId = target.id,
                    fromTitle = source.title,
                    toTitle = target.title,
                    kind = NeighborConflictKind.UNKNOWN_ZONE,
                    severity = NeighborIssueSeverity.UNKNOWN,
                    sourceIsFixed = source.isFixed,
                    targetIsFixed = targetIsFixed,
                    message = "Time zone missing on $missingName - timing cannot be verified.",
                )
            }
            val startDelta = compareMomentsMillis(source.start, targetStart)
            if (startDelta != null && startDelta < 0L) {
                return NeighborScheduleIssue(
                    id = makeIssueId(source.endpointKey, toEndpoint, NeighborConflictKind.OUT_OF_ORDER, "${source.start.time}-${targetStart.time}"),
                    direction = direction,
                    fromEndpoint = source.endpointKey,
                    toEndpoint = toEndpoint,
                    fromStopId = source.stopId,
                    toStopId = target.id,
                    fromTitle = source.title,
                    toTitle = target.title,
                    kind = NeighborConflictKind.OUT_OF_ORDER,
                    severity = NeighborIssueSeverity.CONFLICT,
                    sourceIsFixed = source.isFixed,
                    targetIsFixed = targetIsFixed,
                    message = "${target.title} starts at ${targetStart.time}, before ${source.title} starts at ${source.start.time}.",
                )
            }
        }

        if (source.isLodging) return null

        val isSkipped = leg?.status == TravelLegEstimateStatus.SKIPPED || leg?.mode == TravelLegMode.SKIP
        val transferSeconds = if (!isSkipped) leg?.durationSeconds else null
        val transferMinutes = transferSeconds?.let { (it / 60.0).roundToInt() }

        // 2. Unknown duration on preceding timed stop
        if (source.end == null) {
            val sourceStart = source.start ?: return null
            if (transferSeconds != null) {
                val startWindowMs = compareMomentsMillis(sourceStart, targetStart)
                if (startWindowMs != null && transferSeconds * 1000.0 > startWindowMs.toDouble()) {
                    val shortfall = ceil((transferSeconds * 1000.0 - startWindowMs.toDouble()) / 60_000.0).toInt()
                    return NeighborScheduleIssue(
                        id = makeIssueId(source.endpointKey, toEndpoint, NeighborConflictKind.SHORTFALL, "min:$shortfall:${leg?.mode?.apiValue}"),
                        direction = direction,
                        fromEndpoint = source.endpointKey,
                        toEndpoint = toEndpoint,
                        fromStopId = source.stopId,
                        toStopId = target.id,
                        fromTitle = source.title,
                        toTitle = target.title,
                        kind = NeighborConflictKind.SHORTFALL,
                        severity = NeighborIssueSeverity.CONFLICT,
                        shortfallMinutes = shortfall,
                        transferMinutes = transferMinutes,
                        transferMode = leg?.mode,
                        sourceIsFixed = source.isFixed,
                        targetIsFixed = targetIsFixed,
                        message = "At least $shortfall min short for $targetLabel at ${targetStart.time} (even before ${source.title} duration).",
                    )
                }
            }
            return NeighborScheduleIssue(
                id = makeIssueId(source.endpointKey, toEndpoint, NeighborConflictKind.UNKNOWN_DURATION, "${sourceStart.time}-${targetStart.time}"),
                direction = direction,
                fromEndpoint = source.endpointKey,
                toEndpoint = toEndpoint,
                fromStopId = source.stopId,
                toStopId = target.id,
                fromTitle = source.title,
                toTitle = target.title,
                kind = NeighborConflictKind.UNKNOWN_DURATION,
                severity = NeighborIssueSeverity.UNKNOWN,
                transferMinutes = transferMinutes,
                transferMode = leg?.mode,
                sourceIsFixed = source.isFixed,
                targetIsFixed = targetIsFixed,
                message = "Duration not set for ${source.title} - cannot confirm arrival before $targetLabel at ${targetStart.time}.",
            )
        }

        // 3. Compare source.end + transfer against targetStart
        val endZoneMismatch = !source.end.timeZone.isNullOrBlank() != !targetStart.timeZone.isNullOrBlank()
        if (endZoneMismatch) {
            val missingName = if (source.end.timeZone.isNullOrBlank()) source.title else target.title
            return NeighborScheduleIssue(
                id = makeIssueId(source.endpointKey, toEndpoint, NeighborConflictKind.UNKNOWN_ZONE, "${source.end.time}-${targetStart.time}"),
                direction = direction,
                fromEndpoint = source.endpointKey,
                toEndpoint = toEndpoint,
                fromStopId = source.stopId,
                toStopId = target.id,
                fromTitle = source.title,
                toTitle = target.title,
                kind = NeighborConflictKind.UNKNOWN_ZONE,
                severity = NeighborIssueSeverity.UNKNOWN,
                transferMinutes = transferMinutes,
                transferMode = leg?.mode,
                sourceIsFixed = source.isFixed,
                targetIsFixed = targetIsFixed,
                message = "Time zone missing on $missingName - cannot verify fit before ${targetStart.time}.",
            )
        }

        // Preserve the elapsed offset when duration ends in a repeated local hour.
        val duration = source.durationFromStart
        val anchor = if (duration != null) source.start ?: source.end else source.end
        val availableMs = if (isUnambiguousZonedMoment(anchor) && isUnambiguousZonedMoment(targetStart)) {
            compareMomentsMillis(anchor, targetStart)?.minus((duration ?: 0) * 60_000L)
        } else {
            null
        }
        if (availableMs == null) {
            return NeighborScheduleIssue(
                id = makeIssueId(source.endpointKey, toEndpoint, NeighborConflictKind.UNKNOWN_ZONE, "uncomparable:${source.end.time}-${targetStart.time}"),
                direction = direction,
                fromEndpoint = source.endpointKey,
                toEndpoint = toEndpoint,
                fromStopId = source.stopId,
                toStopId = target.id,
                fromTitle = source.title,
                toTitle = target.title,
                kind = NeighborConflictKind.UNKNOWN_ZONE,
                severity = NeighborIssueSeverity.UNKNOWN,
                sourceIsFixed = source.isFixed,
                targetIsFixed = targetIsFixed,
                message = "Cannot verify timing between ${source.title} and ${target.title} due to missing or invalid time zone.",
            )
        }

        if (availableMs < 0L) {
            val overlapMinutes = ceil(abs(availableMs).toDouble() / 60_000.0).toInt()
            val totalShortfall = if (transferSeconds != null) {
                ceil((abs(availableMs).toDouble() + transferSeconds * 1000.0) / 60_000.0).toInt()
            } else {
                overlapMinutes
            }
            val endLabel = source.end.time
            val msg = if (transferMinutes != null) {
                "Overlaps ${source.title} (ends $endLabel) plus $transferMinutes min ${modeVerb(leg?.mode)} - $totalShortfall min short for $targetLabel at ${targetStart.time}."
            } else {
                "Starts at ${targetStart.time}, $overlapMinutes min before ${source.title} ends at $endLabel."
            }
            return NeighborScheduleIssue(
                id = makeIssueId(source.endpointKey, toEndpoint, NeighborConflictKind.OVERLAP, "$overlapMinutes:$totalShortfall"),
                direction = direction,
                fromEndpoint = source.endpointKey,
                toEndpoint = toEndpoint,
                fromStopId = source.stopId,
                toStopId = target.id,
                fromTitle = source.title,
                toTitle = target.title,
                kind = NeighborConflictKind.OVERLAP,
                severity = NeighborIssueSeverity.CONFLICT,
                shortfallMinutes = totalShortfall,
                overlapMinutes = overlapMinutes,
                transferMinutes = transferMinutes,
                transferMode = leg?.mode,
                sourceIsFixed = source.isFixed,
                targetIsFixed = targetIsFixed,
                message = msg,
            )
        }

        if (transferSeconds != null && transferSeconds * 1000.0 > availableMs.toDouble()) {
            val shortfallMinutes = ceil((transferSeconds * 1000.0 - availableMs.toDouble()) / 60_000.0).toInt()
            val arrivalMoment = addMinutesToLocalMoment(anchor, (duration ?: 0) + (transferSeconds / 60.0).roundToInt())
            val arrivalText = arrivalMoment?.time
            val verb = modeVerb(leg?.mode)
            val arrivalPart = if (arrivalText != null) " ($arrivalText)" else ""
            return NeighborScheduleIssue(
                id = makeIssueId(
                    source.endpointKey,
                    toEndpoint,
                    NeighborConflictKind.SHORTFALL,
                    "$shortfallMinutes:${leg?.mode?.apiValue}:$transferMinutes",
                ),
                direction = direction,
                fromEndpoint = source.endpointKey,
                toEndpoint = toEndpoint,
                fromStopId = source.stopId,
                toStopId = target.id,
                fromTitle = source.title,
                toTitle = target.title,
                kind = NeighborConflictKind.SHORTFALL,
                severity = NeighborIssueSeverity.CONFLICT,
                shortfallMinutes = shortfallMinutes,
                transferMinutes = transferMinutes,
                transferMode = leg?.mode,
                sourceIsFixed = source.isFixed,
                targetIsFixed = targetIsFixed,
                estimatedArrivalTime = arrivalText,
                message = "${source.end.time} finish + $transferMinutes min $verb$arrivalPart is $shortfallMinutes min short for $targetLabel at ${targetStart.time}.",
            )
        }

        if (!isSkipped && leg != null && (
                leg.status == TravelLegEstimateStatus.MISSING_LOCATION ||
                    leg.status == TravelLegEstimateStatus.FAILED ||
                    leg.status == TravelLegEstimateStatus.DISABLED ||
                    leg.status == TravelLegEstimateStatus.LOADING
                )
        ) {
            val reasonText = when (leg.status) {
                TravelLegEstimateStatus.MISSING_LOCATION -> "missing pin"
                TravelLegEstimateStatus.FAILED -> "route unavailable"
                TravelLegEstimateStatus.LOADING -> "estimate pending"
                else -> "routing disabled"
            }
            return NeighborScheduleIssue(
                id = makeIssueId(source.endpointKey, toEndpoint, NeighborConflictKind.UNKNOWN_TRANSFER, "${leg.status.name}:${source.end.time}-${targetStart.time}"),
                direction = direction,
                fromEndpoint = source.endpointKey,
                toEndpoint = toEndpoint,
                fromStopId = source.stopId,
                toStopId = target.id,
                fromTitle = source.title,
                toTitle = target.title,
                kind = NeighborConflictKind.UNKNOWN_TRANSFER,
                severity = NeighborIssueSeverity.UNKNOWN,
                transferMode = leg.mode,
                sourceIsFixed = source.isFixed,
                targetIsFixed = targetIsFixed,
                message = "Travel time unestimated ($reasonText) between ${source.title} and ${target.title} - add a pin or manual transit duration to verify ${targetStart.time}.",
            )
        }


        return null
    }

    /**
     * Evaluates all schedule and travel transitions for a single day.
     * Used identically in both single-day and all-day itinerary views for full parity.
     */
    fun evaluateDaySchedule(
        dayDate: String,
        stops: List<ItineraryStop>,
        dayOrigin: DayOrigin?,
        travelLegsByKey: Map<Pair<String, String>, TravelLegSummary>,
        bookedStopIds: Set<String>,
        tripHomeTimeZone: String?,
    ): DayScheduleEvaluation {
        val issuesByStopId = linkedMapOf<String, MutableList<NeighborScheduleIssue>>()
        val issuesByLegKey = linkedMapOf<Pair<String, String>, NeighborScheduleIssue>()
        val allIssues = mutableListOf<NeighborScheduleIssue>()

        fun record(issue: NeighborScheduleIssue) {
            issuesByStopId.getOrPut(issue.toStopId) { mutableListOf() }.add(issue)
            issuesByLegKey[issue.fromEndpoint to issue.toEndpoint] = issue
            allIssues += issue
        }

        val active = stops.filterNot { it.progress == PlannerProgress.SKIPPED }
        val firstStop = active.firstOrNull()
        if (firstStop != null && dayOrigin?.kind == DayOriginKind.ARRIVAL && dayOrigin.readyMoment != null) {
            val legKey = dayOrigin.endpointKey to TravelEndpoints.stop(firstStop.id)
            evaluateTransition(
                source = TransitionSource(
                    endpointKey = dayOrigin.endpointKey,
                    stopId = dayOrigin.sourceStop?.id,
                    title = dayOrigin.sourceStop?.title ?: dayOrigin.title,
                    start = null,
                    end = dayOrigin.readyMoment,
                    isLodging = false,
                    isFixed = true,
                ),
                target = firstStop,
                leg = travelLegsByKey[legKey],
                bookedStopIds = bookedStopIds,
                tripHomeTimeZone = tripHomeTimeZone,
                direction = NeighborDirection.LEG,
            )?.let(::record)
        }

        var previousTimed: ItineraryStop? = null
        for (i in active.indices) {
            val current = active[i]
            val prev = if (i > 0) active[i - 1] else null
            if (prev != null && current.start != null) {
                val prevLeavesToday = (prev.category == StopCategory.FLIGHT || prev.category == StopCategory.TRANSIT) &&
                    prev.end?.date != null && prev.end.date > dayDate
                if (!prevLeavesToday) {
                    val legKey = TravelEndpoints.stop(prev.id) to TravelEndpoints.stop(current.id)
                    val direct = evaluateTransition(
                        source = TransitionSource(
                            endpointKey = TravelEndpoints.stop(prev.id),
                            stopId = prev.id,
                            title = prev.title,
                            start = prev.start,
                            end = resolveEffectiveEndMoment(prev),
                            durationFromStart = prev.durationMinutes.takeIf { prev.end == null && prev.progress != PlannerProgress.DELAYED },
                            isLodging = prev.category == StopCategory.LODGING,
                            isFixed = isFixedScheduleStop(prev, bookedStopIds),
                        ),
                        target = current,
                        leg = travelLegsByKey[legKey],
                        bookedStopIds = bookedStopIds,
                        tripHomeTimeZone = tripHomeTimeZone,
                        direction = NeighborDirection.LEG,
                    )
                    if (direct != null) {
                        record(direct)
                    } else if (previousTimed != null && previousTimed.id != prev.id) {
                        val indirect = evaluateTransition(
                            source = TransitionSource(
                                endpointKey = TravelEndpoints.stop(previousTimed.id),
                                stopId = previousTimed.id,
                                title = previousTimed.title,
                                start = previousTimed.start,
                                end = resolveEffectiveEndMoment(previousTimed),
                                durationFromStart = previousTimed.durationMinutes.takeIf { previousTimed.end == null && previousTimed.progress != PlannerProgress.DELAYED },
                                isLodging = previousTimed.category == StopCategory.LODGING,
                                isFixed = isFixedScheduleStop(previousTimed, bookedStopIds),
                            ),
                            target = current,
                            leg = null,
                            bookedStopIds = bookedStopIds,
                            tripHomeTimeZone = tripHomeTimeZone,
                            direction = NeighborDirection.LEG,
                        )
                        if (indirect != null && indirect.severity == NeighborIssueSeverity.CONFLICT) {
                            record(indirect)
                        }
                    }
                }
            }
            if (current.start != null) {
                previousTimed = current
            }
        }

        return DayScheduleEvaluation(
            issuesByStopId = issuesByStopId.mapValues { it.value.toList() },
            issuesByLegKey = issuesByLegKey,
            allIssues = allIssues,
        )
    }

    /**
     * Previews the schedule and travel impact on BOTH neighboring visits (previous and next)
     * before saving a new, edited, or moved stop.
     */
    fun previewCandidateNeighbors(
        candidate: ItineraryStop,
        targetDayStops: List<ItineraryStop>,
        allDays: List<ItineraryDay>,
        explicitPosition: Int? = null,
        travelLegsByKey: Map<Pair<String, String>, TravelLegSummary> = emptyMap(),
        preferences: List<TravelLegPreference> = emptyList(),
        bookedStopIds: Set<String> = emptySet(),
        tripHomeTimeZone: String? = null,
        stays: List<StayOriginSource> = DayOriginAdapter.extractBaselineStayOrigins(allDays),
        snapshot: TripSnapshot? = null,
    ): CandidateNeighborPreview {
        val others = targetDayStops.filter { it.id != candidate.id }
        val insertIndex = when {
            explicitPosition != null -> explicitPosition.coerceIn(0, others.size)
            candidate.start != null -> TripPlanningLogic.chronologicalInsertIndex(others, candidate.start)
            else -> {
                val existingIdx = targetDayStops.indexOfFirst { it.id == candidate.id }
                if (existingIdx >= 0) existingIdx.coerceAtMost(others.size) else others.size
            }
        }

        val prefMap = preferences.associateBy { it.fromEndpoint to it.toEndpoint }

        fun lookupLeg(fromEndpoint: String, toEndpoint: String, toStopId: String): TravelLegSummary? {
            val key = fromEndpoint to toEndpoint
            travelLegsByKey[key]?.let { return it }
            val pref = prefMap[key] ?: return null
            return when {
                pref.mode == TravelLegMode.SKIP -> TravelLegSummary(
                    fromEndpoint = fromEndpoint,
                    toEndpoint = toEndpoint,
                    toStopId = toStopId,
                    mode = TravelLegMode.SKIP,
                    status = TravelLegEstimateStatus.SKIPPED,
                )
                pref.mode == TravelLegMode.TRANSIT && pref.manualDurationMinutes != null -> TravelLegSummary(
                    fromEndpoint = fromEndpoint,
                    toEndpoint = toEndpoint,
                    toStopId = toStopId,
                    mode = TravelLegMode.TRANSIT,
                    manualDurationMinutes = pref.manualDurationMinutes,
                    durationSeconds = pref.manualDurationMinutes * 60.0,
                    status = TravelLegEstimateStatus.MANUAL,
                )
                else -> null
            }
        }

        val prevStop = if (insertIndex > 0) others.getOrNull(insertIndex - 1) else null
        val nextStop = others.getOrNull(insertIndex)

        var previousTitle: String? = null
        var previousIssue: NeighborScheduleIssue? = null
        var previousLegKey: Pair<String, String>? = null

        if (prevStop != null) {
            previousTitle = prevStop.title
            val fromEndpoint = TravelEndpoints.stop(prevStop.id)
            val toEndpoint = TravelEndpoints.stop(candidate.id)
            previousLegKey = fromEndpoint to toEndpoint
            val prevLeavesToday = (prevStop.category == StopCategory.FLIGHT || prevStop.category == StopCategory.TRANSIT) &&
                prevStop.end?.date != null && prevStop.end.date > candidate.dayDate
            if (!prevLeavesToday) {
                previousIssue = evaluateTransition(
                    source = TransitionSource(
                        endpointKey = fromEndpoint,
                        stopId = prevStop.id,
                        title = prevStop.title,
                        start = prevStop.start,
                        end = resolveEffectiveEndMoment(prevStop),
                        durationFromStart = prevStop.durationMinutes.takeIf { prevStop.end == null && prevStop.progress != PlannerProgress.DELAYED },
                        isLodging = prevStop.category == StopCategory.LODGING,
                        isFixed = isFixedScheduleStop(prevStop, bookedStopIds),
                    ),
                    target = candidate,
                    leg = lookupLeg(fromEndpoint, toEndpoint, candidate.id),
                    bookedStopIds = bookedStopIds,
                    tripHomeTimeZone = tripHomeTimeZone,
                    direction = NeighborDirection.PREVIOUS,
                )
            }
        } else {
            val origin = if (snapshot == null) {
                DayOriginAdapter.resolveDayOriginForDate(candidate.dayDate, candidate, allDays, stays)
            } else {
                TripEventPlanning.routingOrigin(snapshot, candidate.dayDate)
            }
            if (origin?.kind == DayOriginKind.ARRIVAL && origin.readyMoment != null) {
                previousTitle = origin.sourceStop?.title ?: origin.title
                val toEndpoint = TravelEndpoints.stop(candidate.id)
                previousLegKey = origin.endpointKey to toEndpoint
                previousIssue = evaluateTransition(
                    source = TransitionSource(
                        endpointKey = origin.endpointKey,
                        stopId = origin.sourceStop?.id,
                        title = previousTitle,
                        start = null,
                        end = origin.readyMoment,
                        isLodging = false,
                        isFixed = true,
                    ),
                    target = candidate,
                    leg = lookupLeg(origin.endpointKey, toEndpoint, candidate.id),
                    bookedStopIds = bookedStopIds,
                    tripHomeTimeZone = tripHomeTimeZone,
                    direction = NeighborDirection.PREVIOUS,
                )
            }
        }

        var nextTitle: String? = null
        var nextIssue: NeighborScheduleIssue? = null
        var nextLegKey: Pair<String, String>? = null

        if (nextStop != null) {
            nextTitle = nextStop.title
            val fromEndpoint = TravelEndpoints.stop(candidate.id)
            val toEndpoint = TravelEndpoints.stop(nextStop.id)
            nextLegKey = fromEndpoint to toEndpoint
            val candidateLeavesToday = (candidate.category == StopCategory.FLIGHT || candidate.category == StopCategory.TRANSIT) &&
                candidate.end?.date != null && candidate.end.date > candidate.dayDate
            if (!candidateLeavesToday) {
                nextIssue = evaluateTransition(
                    source = TransitionSource(
                        endpointKey = fromEndpoint,
                        stopId = candidate.id,
                        title = candidate.title.ifBlank { "This stop" },
                        start = candidate.start,
                        end = resolveEffectiveEndMoment(candidate),
                        durationFromStart = candidate.durationMinutes.takeIf { candidate.end == null && candidate.progress != PlannerProgress.DELAYED },
                        isLodging = candidate.category == StopCategory.LODGING,
                        isFixed = isFixedScheduleStop(candidate, bookedStopIds),
                    ),
                    target = nextStop,
                    leg = lookupLeg(fromEndpoint, toEndpoint, nextStop.id),
                    bookedStopIds = bookedStopIds,
                    tripHomeTimeZone = tripHomeTimeZone,
                    direction = NeighborDirection.NEXT,
                )
            }
        }

        return CandidateNeighborPreview(
            candidateIndex = insertIndex,
            previousTitle = previousTitle,
            nextTitle = nextTitle,
            previousIssue = previousIssue,
            nextIssue = nextIssue,
            previousLegKey = previousLegKey,
            nextLegKey = nextLegKey,
        )
    }

    fun analyzeFixedConfirmationShift(
        trip: Trip,
        days: List<ItineraryDay>,
        bookings: List<TripBooking>,
        nextStartDate: String?,
        nextEndDate: String?,
        shiftFlexibleDays: Boolean,
        snapshot: TripSnapshot? = null,
    ): FixedConfirmationShiftAnalysis {
        val prevStart = trip.startDate.orEmpty()
        val prevEnd = trip.endDate.orEmpty()
        val cleanStart = nextStartDate?.trim().orEmpty()
        val cleanEnd = nextEndDate?.trim().orEmpty()
        val hasDateChange = cleanStart != prevStart || cleanEnd != prevEnd

        val parsedPrevStart = DateTimeFormatting.parseLocalDate(prevStart)
        val parsedNextStart = DateTimeFormatting.parseLocalDate(cleanStart)
        val parsedNextEnd = DateTimeFormatting.parseLocalDate(cleanEnd)
        val startDeltaDays = if (parsedPrevStart != null && parsedNextStart != null) {
            ChronoUnit.DAYS.between(parsedPrevStart, parsedNextStart)
        } else {
            null
        }

        val bookedIds = bookings.flatMapTo(mutableSetOf()) { it.stopIds }
        val allStops = days.flatMap { it.stops }
        val fixedStops = allStops.filter { isFixedScheduleStop(it, bookedIds) }
        val flexibleStops = allStops.filterNot { isFixedScheduleStop(it, bookedIds) }

        fun isOutside(dateStr: String): Boolean {
            val d: LocalDate = DateTimeFormatting.parseLocalDate(dateStr) ?: return false
            if (parsedNextStart != null && d.isBefore(parsedNextStart)) return true
            if (parsedNextEnd != null && d.isAfter(parsedNextEnd)) return true
            return false
        }

        val fixedOutside = fixedStops.filter { isOutside(it.dayDate) }
        val datedEvents = buildList {
            snapshot?.stays.orEmpty().forEach { stay ->
                add(stay.title to listOfNotNull(stay.checkInDate, stay.checkOutDate))
            }
            snapshot?.transports.orEmpty().forEach { journey ->
                add(journey.title to journey.segments.flatMap { listOfNotNull(it.departureDate, it.arrivalDate) })
            }
        }.filter { (_, dates) -> dates.isNotEmpty() }
        val eventsOutside = datedEvents.filter { (_, dates) -> dates.any(::isOutside) }
        val fixedCount = fixedStops.size + datedEvents.size
        val willSplit = hasDateChange &&
            shiftFlexibleDays &&
            startDeltaDays != null &&
            startDeltaDays != 0L &&
            fixedCount > 0 &&
            flexibleStops.isNotEmpty()

        val warnings = mutableListOf<String>()
        if (fixedOutside.isNotEmpty()) {
            val names = fixedOutside.take(3).joinToString(", ") { it.title }
            val extra = if (fixedOutside.size > 3) " and ${fixedOutside.size - 3} more" else ""
            val noun = if (fixedOutside.size == 1) "confirmation falls" else "confirmations fall"
            warnings += "${fixedOutside.size} fixed $noun outside the new dates ($names$extra). Reservation dates and times stay unchanged unless you edit them directly."
        }
        if (hasDateChange && eventsOutside.isNotEmpty()) {
            val titles = eventsOutside.take(3).joinToString(", ") { (title, _) -> title }
            val extra = if (eventsOutside.size > 3) " and ${eventsOutside.size - 3} more" else ""
            warnings += "Stay and transportation dates outside the new trip range include $titles$extra."
        }
        if (willSplit) {
            val flexNoun = if (flexibleStops.size == 1) "plan" else "plans"
            val fixedNoun = if (fixedCount == 1) "event" else "events"
            val poss = if (fixedCount == 1) "its" else "their"
            warnings += "Shifting ${flexibleStops.size} flexible $flexNoun leaves $fixedCount dated $fixedNoun on $poss original dates, which can create date mismatches."
        }

        return FixedConfirmationShiftAnalysis(
            hasDateChange = hasDateChange,
            startDeltaDays = startDeltaDays,
            fixedStops = fixedStops,
            flexibleStops = flexibleStops,
            fixedOutsideNewDates = fixedOutside,
            willSplitFixedFromFlexible = willSplit,
            warningLines = warnings,
        )
    }
}
