import type { ItineraryStop, LocalMoment } from "../api/types";
import { compareLocalMoments, inspectLocalMomentDst } from "./dates";
import { addMinutesToLocalMoment, resolveEffectiveEndMoment } from "./schedulePlanning";

export const DEFAULT_EXPLORE_VISIT_MINUTES = 60;
export const EXPLORE_VISIT_STEP_MINUTES = 15;
export const MAX_EXPLORE_VISIT_MINUTES = 240;

export interface ExploreGapTiming {
  start: LocalMoment;
  end: LocalMoment;
  arrival: LocalMoment;
  remainingMinutes: number;
}

function unambiguous(moment: LocalMoment | null): moment is LocalMoment {
  return moment !== null && inspectLocalMomentDst(moment).status === "valid";
}

export function exploreGapInterval(after: ItineraryStop, before: ItineraryStop) {
  const date = after.dayDate;
  if (after.progress === "skipped" || before.progress === "skipped" || before.progress === "completed") return;
  if (before.dayDate !== date || after.start?.date !== date || before.start?.date !== date) return;
  const departure = resolveEffectiveEndMoment(after);
  if (departure?.date !== date || !unambiguous(after.start) ||
      !unambiguous(departure) || !unambiguous(before.start)) return;
  const elapsed = compareLocalMoments(departure, before.start);
  if (elapsed === null || elapsed <= 0) return;
  return { departure, nextStart: before.start, minutes: Math.floor(elapsed / 60_000) };
}

export function exploreGapTiming(
  after: ItineraryStop,
  before: ItineraryStop,
  firstLegSeconds: number | undefined,
  secondLegSeconds: number | undefined,
  visitMinutes: number,
): ExploreGapTiming | undefined {
  const interval = exploreGapInterval(after, before);
  if (!interval || firstLegSeconds === undefined || secondLegSeconds === undefined) return;
  if (![firstLegSeconds, secondLegSeconds].every((value) => Number.isFinite(value) && value >= 0)) return;
  if (!Number.isInteger(visitMinutes) || visitMinutes <= 0) return;

  // Start with the full interval. Free minutes already exclude the direct leg being replaced.
  const firstMinutes = Math.ceil(firstLegSeconds / 60);
  const secondMinutes = Math.ceil(secondLegSeconds / 60);
  const remainingMinutes = interval.minutes - firstMinutes - visitMinutes - secondMinutes;
  const start = addMinutesToLocalMoment(interval.departure, firstMinutes);
  const end = addMinutesToLocalMoment(interval.departure, firstMinutes + visitMinutes);
  // Express arrival in the next stop's local time, even across a time-zone boundary.
  const arrival = addMinutesToLocalMoment(interval.nextStart, -remainingMinutes);
  if (start?.date !== after.dayDate || !unambiguous(start) || !unambiguous(end) || !unambiguous(arrival)) return;
  return { start, end, arrival, remainingMinutes };
}

type Window = { startMinute: number; endMinute: number };

function clock(minute: number) {
  return [Math.floor(minute / 60), minute % 60].map((n) => String(n).padStart(2, "0")).join(":");
}

/** An opening window must cover the whole visit, including any wait before opening. */
export function fitOpeningHours(
  timing: ExploreGapTiming | undefined,
  windows: readonly Window[] | undefined,
  zone?: string | null,
) {
  if (!timing || !windows || (zone && timing.start.timeZone !== zone)) {
    return { timing, hours: "unknown" as const };
  }
  const { start } = timing;
  const minute = (time: string) => Number(time.slice(0, 2)) * 60 + Number(time.slice(3, 5));
  for (const window of [...windows].sort((a, b) => a.startMinute - b.startMinute)) {
    const visit = minute(start.time) >= window.startMinute ? start : { ...start, time: clock(window.startMinute) };
    if (!unambiguous(visit)) continue;
    const milliseconds = compareLocalMoments(start, visit);
    if (milliseconds == null || milliseconds < 0) continue;
    const wait = milliseconds / 60_000;
    const end = addMinutesToLocalMoment(timing.end, wait);
    const arrival = addMinutesToLocalMoment(timing.arrival, wait);
    if (!unambiguous(end) || !unambiguous(arrival) || end.date !== visit.date ||
        minute(end.time) > window.endMinute || minute(end.time) <= minute(visit.time)) continue;
    return {
      timing: { start: visit, end, arrival, remainingMinutes: timing.remainingMinutes - wait },
      hours: "open" as const,
      label: `Open ${clock(window.startMinute)} - ${clock(window.endMinute)}`,
      wait,
    };
  }
  return { timing: undefined, hours: "closed" as const };
}
