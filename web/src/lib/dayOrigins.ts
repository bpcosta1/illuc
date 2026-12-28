import type { ItineraryDay, ItineraryStop, LocalMoment, Location, TripSnapshot } from "../api/types";
import { resolveDayOrigin } from "./dayOrigin";
import { compareLocalMoments } from "./dates";

/**
 * Canonical endpoint keys persisted in TripSnapshot.travelLegPreferences.
 * Stable across baseline lodging/stop data and future #3 stay/transport records.
 */
export const stopEndpointKey = (stopId: string) => `stop:${stopId}`;
export const stayEndpointKey = (stayId: string) => `stay:${stayId}`;
export const arrivalEndpointKey = (stopId: string) => `arrival:${stopId}`;

/**
 * Legacy lodging stops on older servers.
 */
export interface StayOriginSource {
  stayId: string;
  title: string;
  checkInDate: string;
  checkOutDate: string;
  location: Location | null;
}

export interface DayOrigin {
  kind: "stay" | "arrival" | "custom";
  endpointKey: string;
  sourceId: string;
  title: string;
  location: Location | null;
  /** Arrival moment for overnight arrivals; null for stays (never assume checkout time is departure time). */
  readyMoment: LocalMoment | null;
  sourceStop?: ItineraryStop;
}

/**
 * Extracts stay origin sources from baseline `lodging` stops.
 * For check-in May 14 and checkout May 18, the stay is active as the default morning
 * origin on May 15 through May 18 inclusive (`checkInDate < dayDate <= checkOutDate`).
 */
export function extractBaselineStayOrigins(days: readonly ItineraryDay[]): StayOriginSource[] {
  const stays: StayOriginSource[] = [];
  for (const day of days) {
    for (const stop of day.stops) {
      if (stop.category !== "lodging") continue;
      const checkInDate = stop.start?.date || stop.dayDate;
      const checkOutDate = stop.end?.date;
      if (!checkOutDate || checkOutDate <= checkInDate) continue;
      stays.push({
        stayId: stop.id,
        title: stop.title,
        checkInDate,
        checkOutDate,
        location: stop.location ?? null,
      });
    }
  }
  return stays;
}

/**
 * Resolves unambiguous overnight arrival origins landing on each calendar day.
 * If multiple journeys arrive on the same date, returns null (ambiguous).
 */
export function resolveArrivalOrigins(days: readonly ItineraryDay[]): Map<string, DayOrigin | null> {
  const arrivals = new Map<string, DayOrigin | null>();
  for (const day of days) {
    for (const stop of day.stops) {
      const isOvernightJourney =
        Boolean(stop.end && stop.end.date > day.date) &&
        (stop.category === "flight" || stop.category === "transit" || Boolean(stop.arrivalLocation));
      if (!isOvernightJourney || !stop.end) continue;
      const targetDate = stop.end.date;
      if (arrivals.has(targetDate)) {
        arrivals.set(targetDate, null);
      } else {
        arrivals.set(targetDate, {
          kind: "arrival",
          endpointKey: arrivalEndpointKey(stop.id),
          sourceId: stop.id,
          title: stop.arrivalLocation?.name || stop.title,
          location: stop.arrivalLocation ?? null,
          readyMoment: stop.end,
          sourceStop: stop,
        });
      }
    }
  }
  return arrivals;
}

/**
 * Resolves the default morning origin for a specific calendar day, following #3's origin rules:
 * - An unambiguous overnight arrival landing today takes precedence when its arrival time
 *   does not fall after the first stop's start time.
 * - Otherwise, if exactly one stay covers `dayDate` (`checkInDate < dayDate <= checkOutDate`),
 *   that stay is the morning origin (May 14 check-in to May 18 checkout -> May 15..18 inclusive).
 * - Hotel change day (old stay checks out May 18, new stay checks in May 18) cleanly selects
 *   only the old stay because `checkIn < dayDate <= checkOut`.
 * - Overlapping stays or ambiguous multiple arrivals omit automatic origin rather than guessing.
 * - Checkout time is NEVER used as a departure time (`readyMoment: null`).
 */
export function resolveDayOriginForDate(
  dayDate: string,
  firstStop: ItineraryStop | undefined,
  allDays: readonly ItineraryDay[],
  stays: readonly StayOriginSource[] = extractBaselineStayOrigins(allDays),
  arrivals: Map<string, DayOrigin | null> = resolveArrivalOrigins(allDays),
  snapshot?: Pick<TripSnapshot, "days" | "stays" | "transports">,
): DayOrigin | null {
  if (!firstStop) return null;

  if (snapshot) {
    const origin = resolveDayOrigin(snapshot, dayDate);
    if (origin.source === "override_none") return null;
    if (origin.originKey) {
      const segment = origin.arrival?.segment;
      const sourceId = origin.stay?.id ?? segment?.id ?? origin.legacyArrivalStop?.id ?? dayDate;
      const readyMoment = segment?.arrivalDate && segment.arrivalTime
        ? { date: segment.arrivalDate, time: segment.arrivalTime, timeZone: segment.arrivalTimeZone }
        : origin.legacyArrivalStop?.end ?? null;
      return {
        kind: origin.stay ? "stay" : origin.source === "override_custom" ? "custom" : "arrival",
        endpointKey: origin.originKey,
        sourceId,
        title: origin.label ?? "Day start",
        location: origin.location,
        readyMoment,
        sourceStop: origin.legacyArrivalStop ?? undefined,
      };
    }
  }

  const arrival = arrivals.get(dayDate);
  if (arrival && arrival.sourceId !== firstStop.id) {
    const arrivalBeforeFirst =
      !arrival.readyMoment ||
      !firstStop.start ||
      (compareLocalMoments(arrival.readyMoment, firstStop.start) ?? 0) >= 0;
    if (arrivalBeforeFirst) {
      return arrival;
    }
  }

  const activeStays = stays.filter(
    (stay) => stay.checkInDate < dayDate && dayDate <= stay.checkOutDate,
  );
  if (activeStays.length === 1) {
    const stay = activeStays[0]!;
    if (stay.stayId !== firstStop.id) {
      return {
        kind: "stay",
        endpointKey: stayEndpointKey(stay.stayId),
        sourceId: stay.stayId,
        title: stay.title,
        location: stay.location,
        readyMoment: null,
      };
    }
  }

  return null;
}
