import type {
  CalculatedRoute,
  ItineraryDay,
  ItineraryStop,
  LocalMoment,
  TransitRoute,
  Trip,
  TripBooking,
  TripSnapshot,
  TravelLegMode,
  TravelLegPreference,
} from "../api/types";
import {
  addDaysToIsoDate,
  chronologicalInsertIndex,
  compareLocalMoments,
  inspectLocalMomentDst,
  diffIsoDays,
  formatDurationMs,
  formatMomentInline,
  isFixedScheduleStop,
  isValidIanaTimeZone,
  parseIsoDateParts,
  zonedWallClockToEpochMs,
} from "./dates";
import {
  resolveDayOriginForDate,
  stopEndpointKey,
  type DayOrigin,
  type StayOriginSource,
} from "./dayOrigins";

export const VISIT_DURATION_PRESETS = [30, 45, 60, 90, 120, 180] as const;
export const MANUAL_TRANSIT_PRESETS = [10, 15, 20, 30, 45, 60] as const;

export const TRAVEL_MODE_LABELS: Record<TravelLegMode, string> = {
  walking: "Walking",
  cycling: "Cycling",
  driving: "Driving",
  transit: "Public transport",
  skip: "Skip leg",
};

export const TRAVEL_MODE_VERBS: Record<Exclude<TravelLegMode, "skip">, string> = {
  walking: "walk",
  cycling: "cycle",
  driving: "drive",
  transit: "transit",
};

export type TravelLegEstimateStatus =
  | "estimated"
  | "manual"
  | "loading"
  | "failed"
  | "disabled"
  | "missing_location"
  | "skipped";

export type MissingEstimateReason =
  | "missing_location"
  | "routing_disabled"
  | "auto_routing_off"
  | "route_failed"
  | "offline";

export interface TravelLegSummary {
  fromEndpoint: string;
  toEndpoint: string;
  toStopId: string;
  mode: TravelLegMode;
  manualDurationMinutes?: number | null;
  route?: CalculatedRoute;
  transitRoute?: TransitRoute;
  durationSeconds: number | null;
  distanceMeters: number | null;
  status: TravelLegEstimateStatus;
  missingReason?: MissingEstimateReason;
  shortfallMinutes?: number;
}

export interface DayTravelTotals {
  totalDurationSeconds: number;
  totalDistanceMeters: number;
  estimatedLegCount: number;
  manualTransitLegCount: number;
  missingEstimateCount: number;
  missingLocationCount: number;
  failedCount: number;
  disabledCount: number;
  loadingCount: number;
  skippedCount: number;
  singleMode: Exclude<TravelLegMode, "skip"> | null;
  hasMissingDistance: boolean;
}

export type NeighborConflictKind =
  | "shortfall"
  | "overlap"
  | "out_of_order"
  | "unknown_duration"
  | "unknown_zone"
  | "unknown_transfer";

export interface NeighborScheduleIssue {
  id: string;
  direction: "previous" | "next" | "leg";
  fromEndpoint: string;
  toEndpoint: string;
  fromStopId?: string;
  toStopId: string;
  fromTitle: string;
  toTitle: string;
  kind: NeighborConflictKind;
  severity: "conflict" | "unknown";
  shortfallMinutes?: number;
  overlapMinutes?: number;
  transferMinutes?: number;
  transferMode?: TravelLegMode;
  sourceIsFixed: boolean;
  targetIsFixed: boolean;
  estimatedArrivalTime?: string;
  message: string;
}

export interface DayScheduleEvaluation {
  issuesByStopId: Map<string, NeighborScheduleIssue[]>;
  issuesByLegKey: Map<string, NeighborScheduleIssue>;
  allIssues: NeighborScheduleIssue[];
}

export interface CandidateNeighborPreview {
  candidateIndex: number;
  previousTitle: string | null;
  nextTitle: string | null;
  previousIssue: NeighborScheduleIssue | null;
  nextIssue: NeighborScheduleIssue | null;
  previousLegKey: string | null;
  nextLegKey: string | null;
}

export interface FixedConfirmationShiftAnalysis {
  hasDateChange: boolean;
  startDeltaDays: number | null;
  fixedStops: ItineraryStop[];
  flexibleStops: ItineraryStop[];
  fixedOutsideNewDates: ItineraryStop[];
  flexibleOutsideIfKept: ItineraryStop[];
  flexibleOutsideIfShifted: ItineraryStop[];
  willSplitFixedFromFlexible: boolean;
  warningLines: string[];
}

export function travelPairKey(fromEndpoint: string, toEndpoint: string): string {
  return JSON.stringify([fromEndpoint, toEndpoint]);
}

export function formatVisitDuration(minutes: number): string {
  if (!Number.isFinite(minutes) || minutes <= 0) return "";
  const rounded = Math.round(minutes);
  const hrs = Math.floor(rounded / 60);
  const mins = rounded % 60;
  if (hrs === 0) return `${mins}m`;
  if (mins === 0) return `${hrs}h`;
  return `${hrs}h ${mins}m`;
}

function formatEpochInZone(epochMs: number, timeZone: string): LocalMoment | null {
  try {
    const formatter = new Intl.DateTimeFormat("en-CA", {
      timeZone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
    });
    const parts = Object.fromEntries(
      formatter.formatToParts(new Date(epochMs)).map(({ type, value }) => [type, value]),
    );
    const hour = parts.hour === "24" ? "00" : parts.hour;
    if (!parts.year || !parts.month || !parts.day || !hour || !parts.minute) return null;
    return {
      date: `${parts.year}-${parts.month}-${parts.day}`,
      time: `${hour}:${parts.minute}`,
      timeZone,
    };
  } catch {
    return null;
  }
}

/**
 * Adds elapsed minutes to a LocalMoment.
 * When an IANA time zone is set, advances the true UTC instant so DST transitions
 * and midnight rollovers yield the exact resulting local date and wall clock time.
 */
export function addMinutesToLocalMoment(moment: LocalMoment, minutes: number): LocalMoment | null {
  if (!Number.isFinite(minutes)) return null;
  const epochMs = zonedWallClockToEpochMs(moment);
  if (epochMs === null) return null;
  const nextEpochMs = epochMs + Math.round(minutes) * 60_000;

  if (moment.timeZone && isValidIanaTimeZone(moment.timeZone)) {
    return formatEpochInZone(nextEpochMs, moment.timeZone);
  }

  const utc = new Date(nextEpochMs);
  const y = String(utc.getUTCFullYear()).padStart(4, "0");
  const m = String(utc.getUTCMonth() + 1).padStart(2, "0");
  const d = String(utc.getUTCDate()).padStart(2, "0");
  const hh = String(utc.getUTCHours()).padStart(2, "0");
  const mm = String(utc.getUTCMinutes()).padStart(2, "0");
  return { date: `${y}-${m}-${d}`, time: `${hh}:${mm}`, timeZone: null };
}

export function computeDurationMinutes(
  start?: LocalMoment | null,
  end?: LocalMoment | null,
): number | null {
  if (!start || !end) return null;
  const diffMs = compareLocalMoments(start, end);
  if (diffMs === null || diffMs <= 0) return null;
  return Math.round(diffMs / 60_000);
}

/**
 * Resolves the effective finish moment of a visit on its day.
 * Prefers explicit `end`; falls back to `start + durationMinutes`.
 * Returns null for lodging (checkout is on a later day) or when duration is unknown.
 */
export function resolveEffectiveEndMoment(stop: ItineraryStop): LocalMoment | null {
  if (stop.progress === "skipped") return null;
  if (stop.progress === "delayed" && stop.departureTime && stop.start) {
    return { ...stop.start, time: stop.departureTime };
  }
  if (stop.category === "lodging") return null;
  if (stop.end) return stop.end;
  if (stop.start && stop.durationMinutes != null && stop.durationMinutes > 0) {
    return addMinutesToLocalMoment(stop.start, stop.durationMinutes);
  }
  return null;
}

export function getBookedStopIdSet(bookings?: readonly TripBooking[]): Set<string> {
  const ids = new Set<string>();
  for (const booking of bookings ?? []) {
    for (const stopId of booking.stopIds) ids.add(stopId);
  }
  return ids;
}

export function summarizeTravelTotals(legs: readonly TravelLegSummary[]): DayTravelTotals {
  let totalDurationSeconds = 0;
  let totalDistanceMeters = 0;
  let estimatedLegCount = 0;
  let manualTransitLegCount = 0;
  let missingEstimateCount = 0;
  let missingLocationCount = 0;
  let failedCount = 0;
  let disabledCount = 0;
  let loadingCount = 0;
  let skippedCount = 0;
  let hasMissingDistance = false;
  const activeModes = new Set<Exclude<TravelLegMode, "skip">>();

  for (const leg of legs) {
    if (leg.status === "skipped" || leg.mode === "skip") {
      skippedCount += 1;
      continue;
    }
    if (leg.status === "estimated" && leg.durationSeconds != null) {
      totalDurationSeconds += leg.durationSeconds;
      if (leg.distanceMeters != null) totalDistanceMeters += leg.distanceMeters;
      else hasMissingDistance = true;
      estimatedLegCount += 1;
      activeModes.add(leg.mode);
    } else if (leg.status === "manual" && leg.durationSeconds != null) {
      totalDurationSeconds += leg.durationSeconds;
      estimatedLegCount += 1;
      manualTransitLegCount += 1;
      hasMissingDistance = true;
      activeModes.add("transit");
    } else {
      missingEstimateCount += 1;
      if (leg.status === "missing_location") missingLocationCount += 1;
      else if (leg.status === "failed") failedCount += 1;
      else if (leg.status === "disabled") disabledCount += 1;
      else if (leg.status === "loading") loadingCount += 1;
    }
  }

  return {
    totalDurationSeconds,
    totalDistanceMeters,
    estimatedLegCount,
    manualTransitLegCount,
    missingEstimateCount,
    missingLocationCount,
    failedCount,
    disabledCount,
    loadingCount,
    skippedCount,
    singleMode: activeModes.size === 1 ? [...activeModes][0]! : null,
    hasMissingDistance,
  };
}

interface TransitionSource {
  endpointKey: string;
  stopId?: string;
  title: string;
  start: LocalMoment | null;
  end: LocalMoment | null;
  durationFromStart?: number;
  isLodging: boolean;
  isFixed: boolean;
}

function formatModePhrase(mode: TravelLegMode | undefined): string {
  if (!mode || mode === "skip") return "travel";
  return TRAVEL_MODE_VERBS[mode];
}

function makeIssueId(
  fromEndpoint: string,
  toEndpoint: string,
  kind: NeighborConflictKind,
  detail: string,
): string {
  return `${fromEndpoint}->${toEndpoint}:${kind}:${detail}`;
}

function evaluateTransition(
  source: TransitionSource,
  target: ItineraryStop,
  leg: TravelLegSummary | undefined,
  bookedStopIds: ReadonlySet<string>,
  _tripHomeTimeZone: string | null | undefined,
  direction: "previous" | "next" | "leg",
): NeighborScheduleIssue | null {
  const targetStart = target.start;
  if (!targetStart) return null;

  const toEndpoint = stopEndpointKey(target.id);
  const targetIsFixed = isFixedScheduleStop(target, bookedStopIds);
  const targetLabel = targetIsFixed ? `${target.title} (booked/fixed)` : target.title;

  // 1. Out-of-order check against previous start
  if (source.start) {
    const startZoneMismatch = Boolean(source.start.timeZone) !== Boolean(targetStart.timeZone);
    if (startZoneMismatch) {
      return {
        id: makeIssueId(source.endpointKey, toEndpoint, "unknown_zone", `${source.start.time}-${targetStart.time}`),
        direction,
        fromEndpoint: source.endpointKey,
        toEndpoint,
        fromStopId: source.stopId,
        toStopId: target.id,
        fromTitle: source.title,
        toTitle: target.title,
        kind: "unknown_zone",
        severity: "unknown",
        sourceIsFixed: source.isFixed,
        targetIsFixed,
        message: `Time zone missing on ${!source.start.timeZone ? source.title : target.title} - timing cannot be verified.`,
      };
    }
    const startDeltaMs = compareLocalMoments(source.start, targetStart);
    if (startDeltaMs !== null && startDeltaMs < 0) {
      return {
        id: makeIssueId(source.endpointKey, toEndpoint, "out_of_order", `${source.start.time}-${targetStart.time}`),
        direction,
        fromEndpoint: source.endpointKey,
        toEndpoint,
        fromStopId: source.stopId,
        toStopId: target.id,
        fromTitle: source.title,
        toTitle: target.title,
        kind: "out_of_order",
        severity: "conflict",
        sourceIsFixed: source.isFixed,
        targetIsFixed,
        message: `${targetStart.time} follows ${source.start.time} (${source.title}).`,
      };
    }
  }

  // Lodging check-in does not constrain subsequent same-day visits via multi-night checkout.
  if (source.isLodging) return null;

  const isSkipped = leg?.status === "skipped" || leg?.mode === "skip";
  const transferSeconds = !isSkipped && leg?.durationSeconds != null ? leg.durationSeconds : null;
  const transferMinutes = transferSeconds != null ? Math.round(transferSeconds / 60) : undefined;

  // 2. Unknown duration on preceding timed stop
  if (!source.end) {
    if (!source.start) return null;
    // Even if duration were 0, check if transfer alone exceeds start->start window.
    if (transferSeconds != null) {
      const startWindowMs = compareLocalMoments(source.start, targetStart);
      if (startWindowMs !== null && transferSeconds * 1000 > startWindowMs) {
        const shortfallMinutes = Math.ceil((transferSeconds * 1000 - startWindowMs) / 60_000);
        return {
          id: makeIssueId(source.endpointKey, toEndpoint, "shortfall", `min:${shortfallMinutes}:${leg?.mode}`),
          direction,
          fromEndpoint: source.endpointKey,
          toEndpoint,
          fromStopId: source.stopId,
          toStopId: target.id,
          fromTitle: source.title,
          toTitle: target.title,
          kind: "shortfall",
          severity: "conflict",
          shortfallMinutes,
          transferMinutes,
          transferMode: leg?.mode,
          sourceIsFixed: source.isFixed,
          targetIsFixed,
          message: `At least ${shortfallMinutes} min short for ${targetLabel} at ${targetStart.time} (even before ${source.title} duration).`,
        };
      }
    }
    return {
      id: makeIssueId(source.endpointKey, toEndpoint, "unknown_duration", `${source.start.time}-${targetStart.time}`),
      direction,
      fromEndpoint: source.endpointKey,
      toEndpoint,
      fromStopId: source.stopId,
      toStopId: target.id,
      fromTitle: source.title,
      toTitle: target.title,
      kind: "unknown_duration",
      severity: "unknown",
      transferMinutes,
      transferMode: leg?.mode,
      sourceIsFixed: source.isFixed,
      targetIsFixed,
      message: `Duration not set for ${source.title} - cannot confirm arrival before ${targetLabel} at ${targetStart.time}.`,
    };
  }

  // 3. Compare source.end + transfer against targetStart
  const endZoneMismatch = Boolean(source.end.timeZone) !== Boolean(targetStart.timeZone);
  if (endZoneMismatch) {
    return {
      id: makeIssueId(source.endpointKey, toEndpoint, "unknown_zone", `${source.end.time}-${targetStart.time}`),
      direction,
      fromEndpoint: source.endpointKey,
      toEndpoint,
      fromStopId: source.stopId,
      toStopId: target.id,
      fromTitle: source.title,
      toTitle: target.title,
      kind: "unknown_zone",
      severity: "unknown",
      transferMinutes,
      transferMode: leg?.mode,
      sourceIsFixed: source.isFixed,
      targetIsFixed,
      message: `Time zone missing on ${!source.end.timeZone ? source.title : target.title} - cannot verify fit before ${targetStart.time}.`,
    };
  }

  // A duration can end in the second occurrence of a repeated local time.
  // Compute the available window from the start instant to preserve that offset.
  const duration = source.durationFromStart;
  const anchor = duration != null && source.start ? source.start : source.end;
  const elapsed = anchor.timeZone && targetStart.timeZone &&
    inspectLocalMomentDst(anchor).status === "valid" && inspectLocalMomentDst(targetStart).status === "valid"
    ? compareLocalMoments(anchor, targetStart)
    : null;
  const availableMs = elapsed == null ? null : elapsed - (duration ?? 0) * 60_000;
  if (availableMs === null) {
    return {
      id: makeIssueId(source.endpointKey, toEndpoint, "unknown_zone", `uncomparable:${source.end.time}-${targetStart.time}`),
      direction,
      fromEndpoint: source.endpointKey,
      toEndpoint,
      fromStopId: source.stopId,
      toStopId: target.id,
      fromTitle: source.title,
      toTitle: target.title,
      kind: "unknown_zone",
      severity: "unknown",
      sourceIsFixed: source.isFixed,
      targetIsFixed,
      message: `Cannot verify timing between ${source.title} and ${target.title} due to missing or invalid time zone.`,
    };
  }

  if (availableMs < 0) {
    const overlapMinutes = Math.ceil(Math.abs(availableMs) / 60_000);
    const totalShortfall =
      transferSeconds != null
        ? Math.ceil((Math.abs(availableMs) + transferSeconds * 1000) / 60_000)
        : overlapMinutes;
    const endInline = formatMomentInline(source.end, source.end.date !== target.dayDate, false);
    return {
      id: makeIssueId(source.endpointKey, toEndpoint, "overlap", `${overlapMinutes}:${totalShortfall}`),
      direction,
      fromEndpoint: source.endpointKey,
      toEndpoint,
      fromStopId: source.stopId,
      toStopId: target.id,
      fromTitle: source.title,
      toTitle: target.title,
      kind: "overlap",
      severity: "conflict",
      overlapMinutes,
      shortfallMinutes: totalShortfall,
      transferMinutes,
      transferMode: leg?.mode,
      sourceIsFixed: source.isFixed,
      targetIsFixed,
      message:
        transferMinutes != null
          ? `Overlaps ${source.title} (ends ${endInline}) plus ${transferMinutes} min ${formatModePhrase(leg?.mode)} - ${totalShortfall} min short for ${targetLabel} at ${targetStart.time}.`
          : `Starts at ${targetStart.time}, ${overlapMinutes} min before ${source.title} ends at ${endInline}.`,
    };
  }

  if (transferSeconds != null && transferSeconds * 1000 > availableMs) {
    const shortfallMinutes = Math.ceil((transferSeconds * 1000 - availableMs) / 60_000);
    const arrivalMoment = addMinutesToLocalMoment(anchor, (duration ?? 0) + Math.round(transferSeconds / 60));
    const endInline = formatMomentInline(source.end, source.end.date !== target.dayDate, false);
    const arrivalText = arrivalMoment
      ? formatMomentInline(arrivalMoment, arrivalMoment.date !== target.dayDate, false)
      : undefined;
    const modePhrase = formatModePhrase(leg?.mode);
    return {
      id: makeIssueId(
        source.endpointKey,
        toEndpoint,
        "shortfall",
        `${shortfallMinutes}:${leg?.mode}:${transferMinutes}`,
      ),
      direction,
      fromEndpoint: source.endpointKey,
      toEndpoint,
      fromStopId: source.stopId,
      toStopId: target.id,
      fromTitle: source.title,
      toTitle: target.title,
      kind: "shortfall",
      severity: "conflict",
      shortfallMinutes,
      transferMinutes,
      transferMode: leg?.mode,
      sourceIsFixed: source.isFixed,
      targetIsFixed,
      estimatedArrivalTime: arrivalText,
      message: `${endInline} finish + ${transferMinutes} min ${modePhrase}${arrivalText ? ` (${arrivalText})` : ""} is ${shortfallMinutes} min short for ${targetLabel} at ${targetStart.time}.`,
    };
  }

  // If transfer is needed (non-skipped) and missing an estimate, do not imply feasibility.
  if (
    !isSkipped &&
    leg &&
    (leg.status === "missing_location" || leg.status === "failed" || leg.status === "disabled" || leg.status === "loading")
  ) {
    const reasonText =
      leg.status === "missing_location"
        ? "missing pin"
        : leg.status === "failed"
          ? "route unavailable"
          : leg.status === "loading" ? "estimate pending" : "routing disabled";
    return {
      id: makeIssueId(source.endpointKey, toEndpoint, "unknown_transfer", `${leg.status}:${source.end.time}-${targetStart.time}`),
      direction,
      fromEndpoint: source.endpointKey,
      toEndpoint,
      fromStopId: source.stopId,
      toStopId: target.id,
      fromTitle: source.title,
      toTitle: target.title,
      kind: "unknown_transfer",
      severity: "unknown",
      transferMode: leg.mode,
      sourceIsFixed: source.isFixed,
      targetIsFixed,
      message: `Travel time unestimated (${reasonText}) between ${source.title} and ${target.title} - add a pin or manual transit duration to verify ${targetStart.time}.`,
    };
  }


  return null;
}

/**
 * Evaluates all schedule and travel transitions for a single day.
 * Designed to be called identically in single-day and all-day views for full parity.
 */
export function evaluateDaySchedule(params: {
  dayDate: string;
  stops: readonly ItineraryStop[];
  dayOrigin?: DayOrigin | null;
  travelLegsByKey: ReadonlyMap<string, TravelLegSummary>;
  bookedStopIds: ReadonlySet<string>;
  tripHomeTimeZone?: string | null;
}): DayScheduleEvaluation {
  const { dayDate, stops, dayOrigin, travelLegsByKey, bookedStopIds, tripHomeTimeZone } = params;
  const issuesByStopId = new Map<string, NeighborScheduleIssue[]>();
  const issuesByLegKey = new Map<string, NeighborScheduleIssue>();
  const allIssues: NeighborScheduleIssue[] = [];

  const record = (issue: NeighborScheduleIssue) => {
    const list = issuesByStopId.get(issue.toStopId) ?? [];
    list.push(issue);
    issuesByStopId.set(issue.toStopId, list);
    issuesByLegKey.set(travelPairKey(issue.fromEndpoint, issue.toEndpoint), issue);
    allIssues.push(issue);
  };

  // Overnight arrival -> first stop transition
  const firstStop = stops[0];
  if (firstStop && dayOrigin?.kind === "arrival" && dayOrigin.readyMoment) {
    const legKey = travelPairKey(dayOrigin.endpointKey, stopEndpointKey(firstStop.id));
    const issue = evaluateTransition(
      {
        endpointKey: dayOrigin.endpointKey,
        stopId: dayOrigin.sourceId,
        title: dayOrigin.sourceStop?.title ?? dayOrigin.title,
        start: null,
        end: dayOrigin.readyMoment,
        isLodging: false,
        isFixed: true,
      },
      firstStop,
      travelLegsByKey.get(legKey),
      bookedStopIds,
      tripHomeTimeZone,
      "leg",
    );
    if (issue) record(issue);
  }

  // Adjacent stop -> stop transitions, plus tracking the latest timed stop when untimed stops sit in between.
  let previousTimed: ItineraryStop | null = null;
  for (let i = 0; i < stops.length; i += 1) {
    const current = stops[i]!;
    const prev = i > 0 ? stops[i - 1]! : null;
    if (prev && current.start) {
      const prevLeavesToday =
        (prev.category === "flight" || prev.category === "transit") &&
        Boolean(prev.end && prev.end.date > dayDate);
      if (!prevLeavesToday) {
        const legKey = travelPairKey(stopEndpointKey(prev.id), stopEndpointKey(current.id));
        const issue = evaluateTransition(
          {
            endpointKey: stopEndpointKey(prev.id),
            stopId: prev.id,
            title: prev.title,
            start: prev.start ?? null,
            end: resolveEffectiveEndMoment(prev),
            durationFromStart: prev.end ? undefined : prev.durationMinutes ?? undefined,
            isLodging: prev.category === "lodging",
            isFixed: isFixedScheduleStop(prev, bookedStopIds),
          },
          current,
          travelLegsByKey.get(legKey),
          bookedStopIds,
          tripHomeTimeZone,
          "leg",
        );
        if (issue) {
          record(issue);
        } else if (previousTimed && previousTimed.id !== prev.id) {
          // Check against earlier timed stop across untimed stops in between (no direct leg transfer).
          const indirect = evaluateTransition(
            {
              endpointKey: stopEndpointKey(previousTimed.id),
              stopId: previousTimed.id,
              title: previousTimed.title,
              start: previousTimed.start ?? null,
              end: resolveEffectiveEndMoment(previousTimed),
              durationFromStart: previousTimed.end ? undefined : previousTimed.durationMinutes ?? undefined,
              isLodging: previousTimed.category === "lodging",
              isFixed: isFixedScheduleStop(previousTimed, bookedStopIds),
            },
            current,
            undefined,
            bookedStopIds,
            tripHomeTimeZone,
            "leg",
          );
          if (indirect && indirect.severity === "conflict") {
            record(indirect);
          }
        }
      }
    }
    if (current.start) {
      previousTimed = current;
    }
  }

  return { issuesByStopId, issuesByLegKey, allIssues };
}

/**
 * Previews the schedule and transfer impact on BOTH neighboring visits (previous and next)
 * before saving a new, edited, or moved stop.
 */
export function previewCandidateNeighbors(params: {
  candidate: ItineraryStop;
  targetDayStops: readonly ItineraryStop[];
  allDays: readonly ItineraryDay[];
  snapshot?: TripSnapshot;
  explicitPosition?: number | null;
  travelLegsByKey: ReadonlyMap<string, TravelLegSummary>;
  preferences?: readonly TravelLegPreference[];
  bookedStopIds: ReadonlySet<string>;
  tripHomeTimeZone?: string | null;
  stays?: readonly StayOriginSource[];
}): CandidateNeighborPreview {
  const {
    candidate,
    targetDayStops,
    allDays,
    explicitPosition,
    travelLegsByKey,
    preferences = [],
    bookedStopIds,
    tripHomeTimeZone,
    stays,
  } = params;

  const others = targetDayStops.filter((stop) => stop.id !== candidate.id);
  let insertIndex: number;
  if (explicitPosition != null) {
    insertIndex = Math.max(0, Math.min(explicitPosition, others.length));
  } else if (candidate.start) {
    insertIndex = chronologicalInsertIndex(others, candidate.start);
  } else {
    const existingIndex = targetDayStops.findIndex((stop) => stop.id === candidate.id);
    insertIndex = existingIndex >= 0 ? Math.min(existingIndex, others.length) : others.length;
  }

  const prefMap = new Map(
    preferences.map((pref) => [travelPairKey(pref.fromEndpoint, pref.toEndpoint), pref]),
  );

  const lookupLeg = (fromEndpoint: string, toEndpoint: string, toStopId: string): TravelLegSummary | undefined => {
    const key = travelPairKey(fromEndpoint, toEndpoint);
    const existing = travelLegsByKey.get(key);
    if (existing) return existing;
    const pref = prefMap.get(key);
    if (!pref) return undefined;
    if (pref.mode === "skip") {
      return {
        fromEndpoint,
        toEndpoint,
        toStopId,
        mode: "skip",
        durationSeconds: null,
        distanceMeters: null,
        status: "skipped",
      };
    }
    if (pref.mode === "transit" && pref.manualDurationMinutes != null) {
      return {
        fromEndpoint,
        toEndpoint,
        toStopId,
        mode: "transit",
        manualDurationMinutes: pref.manualDurationMinutes,
        durationSeconds: pref.manualDurationMinutes * 60,
        distanceMeters: null,
        status: "manual",
      };
    }
    return undefined;
  };

  const prevStop = insertIndex > 0 ? others[insertIndex - 1] ?? null : null;
  const nextStop = others[insertIndex] ?? null;

  let previousTitle: string | null = null;
  let previousIssue: NeighborScheduleIssue | null = null;
  let previousLegKey: string | null = null;

  if (prevStop) {
    previousTitle = prevStop.title;
    const fromEndpoint = stopEndpointKey(prevStop.id);
    const toEndpoint = stopEndpointKey(candidate.id);
    previousLegKey = travelPairKey(fromEndpoint, toEndpoint);
    const prevLeavesToday =
      (prevStop.category === "flight" || prevStop.category === "transit") &&
      Boolean(prevStop.end && prevStop.end.date > candidate.dayDate);
    if (!prevLeavesToday) {
      previousIssue = evaluateTransition(
        {
          endpointKey: fromEndpoint,
          stopId: prevStop.id,
          title: prevStop.title,
          start: prevStop.start ?? null,
          end: resolveEffectiveEndMoment(prevStop),
          durationFromStart: prevStop.end ? undefined : prevStop.durationMinutes ?? undefined,
          isLodging: prevStop.category === "lodging",
          isFixed: isFixedScheduleStop(prevStop, bookedStopIds),
        },
        candidate,
        lookupLeg(fromEndpoint, toEndpoint, candidate.id),
        bookedStopIds,
        tripHomeTimeZone,
        "previous",
      );
    }
  } else {
    const origin = resolveDayOriginForDate(candidate.dayDate, candidate, allDays, stays, undefined, params.snapshot);
    if (origin?.kind === "arrival" && origin.readyMoment) {
      previousTitle = origin.sourceStop?.title ?? origin.title;
      const toEndpoint = stopEndpointKey(candidate.id);
      previousLegKey = travelPairKey(origin.endpointKey, toEndpoint);
      previousIssue = evaluateTransition(
        {
          endpointKey: origin.endpointKey,
          stopId: origin.sourceId,
          title: previousTitle,
          start: null,
          end: origin.readyMoment,
          isLodging: false,
          isFixed: true,
        },
        candidate,
        lookupLeg(origin.endpointKey, toEndpoint, candidate.id),
        bookedStopIds,
        tripHomeTimeZone,
        "previous",
      );
    }
  }

  let nextTitle: string | null = null;
  let nextIssue: NeighborScheduleIssue | null = null;
  let nextLegKey: string | null = null;

  if (nextStop) {
    nextTitle = nextStop.title;
    const fromEndpoint = stopEndpointKey(candidate.id);
    const toEndpoint = stopEndpointKey(nextStop.id);
    nextLegKey = travelPairKey(fromEndpoint, toEndpoint);
    const candidateLeavesToday =
      (candidate.category === "flight" || candidate.category === "transit") &&
      Boolean(candidate.end && candidate.end.date > candidate.dayDate);
    if (!candidateLeavesToday) {
      nextIssue = evaluateTransition(
        {
          endpointKey: fromEndpoint,
          stopId: candidate.id,
          title: candidate.title || "This stop",
          start: candidate.start ?? null,
          end: resolveEffectiveEndMoment(candidate),
          durationFromStart: candidate.end ? undefined : candidate.durationMinutes ?? undefined,
          isLodging: candidate.category === "lodging",
          isFixed: isFixedScheduleStop(candidate, bookedStopIds),
        },
        nextStop,
        lookupLeg(fromEndpoint, toEndpoint, nextStop.id),
        bookedStopIds,
        tripHomeTimeZone,
        "next",
      );
    }
  }

  return {
    candidateIndex: insertIndex,
    previousTitle,
    nextTitle,
    previousIssue,
    nextIssue,
    previousLegKey,
    nextLegKey,
  };
}

/**
 * Analyzes how a trip date shift affects fixed confirmations vs flexible plans,
 * warning before a date shift creates a mismatch.
 */
export function analyzeFixedConfirmationShift(
  trip: Trip,
  days: readonly ItineraryDay[],
  bookings: readonly TripBooking[] | undefined,
  nextStartDate: string,
  nextEndDate: string,
  shiftFlexibleDays: boolean,
  events?: Pick<TripSnapshot, "stays" | "transports">,
): FixedConfirmationShiftAnalysis {
  const prevStart = trip.startDate ?? "";
  const prevEnd = trip.endDate ?? "";
  const cleanStart = nextStartDate.trim();
  const cleanEnd = nextEndDate.trim();
  const hasDateChange = cleanStart !== prevStart || cleanEnd !== prevEnd;
  const startDeltaDays =
    prevStart && cleanStart && parseIsoDateParts(prevStart) && parseIsoDateParts(cleanStart)
      ? diffIsoDays(prevStart, cleanStart)
      : null;

  const bookedIds = getBookedStopIdSet(bookings);
  const allStops = days.flatMap((d) => d.stops);
  const fixedStops: ItineraryStop[] = [];
  const flexibleStops: ItineraryStop[] = [];

  for (const stop of allStops) {
    if (isFixedScheduleStop(stop, bookedIds)) fixedStops.push(stop);
    else flexibleStops.push(stop);
  }

  const isOutside = (date: string) => {
    if (cleanStart && parseIsoDateParts(cleanStart) && date < cleanStart) return true;
    if (cleanEnd && parseIsoDateParts(cleanEnd) && date > cleanEnd) return true;
    return false;
  };

  const fixedOutsideNewDates = fixedStops.filter((stop) => isOutside(stop.dayDate));
  const flexibleOutsideIfKept = flexibleStops.filter((stop) => isOutside(stop.dayDate));
  const flexibleOutsideIfShifted = flexibleStops.filter((stop) => {
    const shifted =
      startDeltaDays !== null ? (addDaysToIsoDate(stop.dayDate, startDeltaDays) ?? stop.dayDate) : stop.dayDate;
    return isOutside(shifted);
  });

  const datedEvents = [
    ...(events?.stays ?? []).map((stay) => ({
      title: stay.title, dates: [stay.checkInDate, stay.checkOutDate],
    })),
    ...(events?.transports ?? []).map((journey) => ({
      title: journey.title,
      dates: journey.segments.flatMap((segment) => [segment.departureDate, segment.arrivalDate]),
    })),
  ].filter((event) => event.dates.some(Boolean));
  const eventsOutside = datedEvents.filter((event) => event.dates.some((date) => date && isOutside(date)));

  const willSplitFixedFromFlexible = Boolean(
    hasDateChange &&
      shiftFlexibleDays &&
      startDeltaDays &&
      fixedStops.length + datedEvents.length > 0 &&
      flexibleStops.length > 0,
  );

  const warningLines: string[] = [];
  if (fixedOutsideNewDates.length > 0) {
    const names = fixedOutsideNewDates
      .slice(0, 3)
      .map((stop) => stop.title)
      .join(", ");
    const extra = fixedOutsideNewDates.length > 3 ? ` and ${fixedOutsideNewDates.length - 3} more` : "";
    warningLines.push(
      `${fixedOutsideNewDates.length} fixed ${fixedOutsideNewDates.length === 1 ? "confirmation falls" : "confirmations fall"} outside the new dates (${names}${extra}). Reservation dates and times stay unchanged unless you edit them directly.`,
    );
  }
  if (hasDateChange && eventsOutside.length > 0) {
    const titles = eventsOutside.slice(0, 3).map((event) => event.title).join(", ");
    const extra = eventsOutside.length > 3 ? ` and ${eventsOutside.length - 3} more` : "";
    warningLines.push(`Stay and transportation dates outside the new trip range include ${titles}${extra}.`);
  }
  if (willSplitFixedFromFlexible) {
    const fixedCount = fixedStops.length + datedEvents.length;
    warningLines.push(
      `Shifting ${flexibleStops.length} flexible ${flexibleStops.length === 1 ? "plan" : "plans"} leaves ${fixedCount} dated ${fixedCount === 1 ? "event" : "events"} on ${fixedCount === 1 ? "its" : "their"} original dates, which can create date mismatches.`,
    );
  }

  return {
    hasDateChange,
    startDeltaDays,
    fixedStops,
    flexibleStops,
    fixedOutsideNewDates,
    flexibleOutsideIfKept,
    flexibleOutsideIfShifted,
    willSplitFixedFromFlexible,
    warningLines,
  };
}

/**
 * Formats a concise human-readable travel totals line that clearly identifies missing estimates.
 */
export function formatTravelTotalsSummary(
  totals: DayTravelTotals,
  formatDuration: (seconds: number) => string,
  formatDistance: (meters: number) => string,
): string | null {
  const parts: string[] = [];
  if (totals.estimatedLegCount > 0) {
    const modeLabel =
      totals.singleMode && totals.singleMode !== "transit"
        ? TRAVEL_MODE_LABELS[totals.singleMode].toLowerCase()
        : totals.singleMode === "transit"
          ? "transit"
          : "travel";
    const dur = formatDuration(totals.totalDurationSeconds);
    if (totals.totalDistanceMeters > 0) {
      parts.push(`${dur} ${modeLabel} · ${formatDistance(totals.totalDistanceMeters)}`);
    } else {
      parts.push(`${dur} ${modeLabel}`);
    }
  }
  if (totals.missingEstimateCount > 0) {
    const legWord = totals.missingEstimateCount === 1 ? "leg" : "legs";
    const reasons: string[] = [];
    if (totals.missingLocationCount > 0) reasons.push("missing pin");
    if (totals.failedCount > 0) reasons.push("route unavailable");
    if (totals.disabledCount > 0) reasons.push("routing off");
    if (totals.loadingCount > 0) reasons.push("calculating");
    const detail = reasons.length > 0 ? ` (${reasons.join(", ")})` : "";
    parts.push(`${totals.missingEstimateCount} ${legWord} unestimated${detail}`);
  }
  if (parts.length === 0) return null;
  return parts.join(" · ");
}

export function formatDurationCompact(minutes: number | null | undefined): string | null {
  if (minutes == null || minutes <= 0) return null;
  return formatDurationMs(minutes * 60_000);
}
