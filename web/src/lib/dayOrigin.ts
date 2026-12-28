import type {
  DayOrigin,
  ItineraryStop,
  Location,
  TransportMode,
  TripSnapshot,
  TripStay,
  TripTransport,
  TripTransportSegment,
} from "../api/types";
import { TRANSPORT_MODE_LABELS } from "../api/types";
import { addDaysToIsoDate, diffIsoDays, parseIsoDateParts } from "./dates";

const MAX_STAY_SPAN_DAYS = 180;

export interface DayTransportSegmentEntry {
  transport: TripTransport;
  segment: TripTransportSegment;
  segmentIndex: number;
  segmentCount: number;
}

export interface DayStayEvents {
  /** Stays checking in on this dayDate. */
  checkIns: TripStay[];
  /** Stays checking out on this dayDate (checkOutDate === dayDate and after checkInDate, or same-day with checkOutTime). */
  checkOuts: TripStay[];
  /** Stays covering the night leading into this morning (checkInDate < dayDate <= checkOutDate). */
  overnightStays: TripStay[];
}

export interface DayTransportEvents {
  /** Visible transport segments departing on this dayDate. */
  departures: DayTransportSegmentEntry[];
  /** Visible transport segments departing earlier and arriving on this dayDate. */
  overnightArrivals: DayTransportSegmentEntry[];
}

export type ResolvedDayOriginSource =
  | "override_stay"
  | "override_custom"
  | "override_none"
  | "overnight_arrival"
  | "stay"
  | "none";

export interface ResolvedDayOrigin {
  source: ResolvedDayOriginSource;
  location: Location | null;
  label: string | null;
  stay: TripStay | null;
  arrival: DayTransportSegmentEntry | null;
  legacyArrivalStop: ItineraryStop | null;
  overlappingStays: TripStay[];
  hasOverlap: boolean;
  isTentative: boolean;
  isOverridden: boolean;
  /** Stable key for routing/travel preference integration (#4) and directions (#1). */
  originKey: string | null;
}

export function formatTransportModeLabel(
  mode?: TransportMode | null,
  customLabel?: string | null,
): string {
  if (mode === "custom" && customLabel?.trim()) {
    return customLabel.trim();
  }
  return TRANSPORT_MODE_LABELS[mode ?? "unspecified"] ?? "Transportation";
}

export function formatStayNights(checkInDate?: string | null, checkOutDate?: string | null): string | null {
  if (!checkInDate || !checkOutDate) return null;
  const nights = diffIsoDays(checkInDate, checkOutDate);
  if (nights === null || nights <= 0) return null;
  return `${nights} ${nights === 1 ? "night" : "nights"}`;
}

/**
 * Derives stay arrival (check-in), checkout, and overnight morning stays for a given calendar day.
 * For a May 14 check-in and May 18 checkout:
 * - May 14: checkIn
 * - May 15, 16, 17, 18 inclusive: overnightStays (default morning origin)
 * - May 18: checkOut (informational; checkout time is never treated as departure time)
 */
export function deriveDayStayEvents(
  stays: readonly TripStay[] | undefined,
  dayDate: string,
): DayStayEvents {
  const checkIns: TripStay[] = [];
  const checkOuts: TripStay[] = [];
  const overnightStays: TripStay[] = [];

  for (const stay of stays ?? []) {
    const checkIn = stay.checkInDate ?? null;
    const checkOut = stay.checkOutDate ?? null;

    if (checkIn === dayDate) {
      checkIns.push(stay);
    }
    if (
      checkOut === dayDate &&
      ((checkIn != null && checkOut > checkIn) || (checkIn === checkOut && Boolean(stay.checkOutTime)))
    ) {
      checkOuts.push(stay);
    }
    if (checkIn != null && checkOut != null && checkIn < dayDate && dayDate <= checkOut) {
      overnightStays.push(stay);
    }
  }

  const sortByTimeThenTitle = (
    list: TripStay[],
    getTime: (s: TripStay) => string | null | undefined,
  ) =>
    list.sort((a, b) => {
      const ta = getTime(a) ?? "99:99";
      const tb = getTime(b) ?? "99:99";
      if (ta !== tb) return ta.localeCompare(tb);
      return a.title.localeCompare(b.title);
    });

  sortByTimeThenTitle(checkIns, (s) => s.checkInTime);
  sortByTimeThenTitle(checkOuts, (s) => s.checkOutTime);
  overnightStays.sort(compareOvernightStayPriority);

  return { checkIns, checkOuts, overnightStays };
}

function compareOvernightStayPriority(a: TripStay, b: TripStay): number {
  // Prefer confirmed stays over tentative stays.
  if (a.tentative !== b.tentative) return a.tentative ? 1 : -1;
  // Prefer stays with a known location/coordinates.
  const aCoords = a.location?.latitude != null && a.location?.longitude != null ? 0 : a.location ? 1 : 2;
  const bCoords = b.location?.latitude != null && b.location?.longitude != null ? 0 : b.location ? 1 : 2;
  if (aCoords !== bCoords) return aCoords - bCoords;
  // Prefer most recent check-in date (e.g., if an overlapping stay started more recently).
  const aIn = a.checkInDate ?? "";
  const bIn = b.checkInDate ?? "";
  if (aIn !== bIn) return bIn.localeCompare(aIn);
  return a.id.localeCompare(b.id);
}

/**
 * Derives visible transportation departures and overnight arrivals for a given calendar day.
 * Journeys with showOnItinerary === false are excluded from day timelines.
 */
export function deriveDayTransportEvents(
  transports: readonly TripTransport[] | undefined,
  dayDate: string,
): DayTransportEvents {
  const departures: DayTransportSegmentEntry[] = [];
  const overnightArrivals: DayTransportSegmentEntry[] = [];

  for (const transport of transports ?? []) {
    if (!transport.showOnItinerary) continue;
    const ordered = [...transport.segments].sort((a, b) => a.position - b.position);
    ordered.forEach((segment, index) => {
      const depDate = segment.departureDate ?? null;
      const arrDate = segment.arrivalDate ?? null;
      const entry: DayTransportSegmentEntry = {
        transport,
        segment,
        segmentIndex: index,
        segmentCount: ordered.length,
      };
      if (depDate === dayDate) {
        departures.push(entry);
      } else if (arrDate === dayDate && depDate != null && depDate < dayDate) {
        overnightArrivals.push(entry);
      } else if (depDate == null && arrDate === dayDate) {
        overnightArrivals.push(entry);
      }
    });
  }

  departures.sort((a, b) => {
    const ta = a.segment.departureTime ?? "99:99";
    const tb = b.segment.departureTime ?? "99:99";
    if (ta !== tb) return ta.localeCompare(tb);
    return a.transport.title.localeCompare(b.transport.title);
  });

  overnightArrivals.sort((a, b) => {
    const ta = a.segment.arrivalTime ?? "99:99";
    const tb = b.segment.arrivalTime ?? "99:99";
    if (ta !== tb) return ta.localeCompare(tb);
    return a.transport.title.localeCompare(b.transport.title);
  });

  return { departures, overnightArrivals };
}

/**
 * Resolves the starting origin for a calendar day.
 * Priority:
 * 1. Explicit day origin override persisted on ItineraryDay.origin ("stay", "custom", "none").
 * 2. Overnight visible transport arrival landing on this day (or legacy overnight flight/transit stop).
 * 3. Active stay covering the night before this day (checkInDate < dayDate <= checkOutDate),
 *    so a May 14-18 stay defaults to the property for May 15-18 inclusive.
 * 4. None.
 */
export function resolveDayOrigin(
  snapshot: Pick<TripSnapshot, "days" | "stays" | "transports">,
  dayDate: string,
): ResolvedDayOrigin {
  const stays = snapshot.stays ?? [];
  const stayEvents = deriveDayStayEvents(stays, dayDate);
  const transportEvents = deriveDayTransportEvents(snapshot.transports, dayDate);
  const overlappingStays = stayEvents.overnightStays;
  const hasOverlap = overlappingStays.length > 1;

  const dayRecord = snapshot.days.find((d) => d.date === dayDate);
  const override: DayOrigin | null = dayRecord?.origin ?? null;

  if (override) {
    if (override.mode === "none") {
      return {
        source: "override_none",
        location: null,
        label: null,
        stay: null,
        arrival: null,
        legacyArrivalStop: null,
        overlappingStays,
        hasOverlap,
        isTentative: false,
        isOverridden: true,
        originKey: null,
      };
    }
    if (override.mode === "custom" && override.location) {
      return {
        source: "override_custom",
        location: override.location,
        label: override.location.name,
        stay: null,
        arrival: null,
        legacyArrivalStop: null,
        overlappingStays,
        hasOverlap: false,
        isTentative: false,
        isOverridden: true,
        originKey: `origin:${dayDate}`,
      };
    }
    if (override.mode === "stay" && override.stayId) {
      const chosenStay = stays.find((s) => s.id === override.stayId) ?? null;
      if (chosenStay) {
        return {
          source: "override_stay",
          location: chosenStay.location ?? null,
          label: chosenStay.location?.name || chosenStay.title,
          stay: chosenStay,
          arrival: null,
          legacyArrivalStop: null,
          overlappingStays,
          hasOverlap: false,
          isTentative: chosenStay.tentative,
          isOverridden: true,
          originKey: `stay:${chosenStay.id}`,
        };
      }
    }
  }

  // Overnight visible transportation arrival landing on this day.
  if (transportEvents.overnightArrivals.length > 0) {
    const primaryArrival =
      transportEvents.overnightArrivals.find((entry) => Boolean(entry.segment.arrivalLocation)) ??
      transportEvents.overnightArrivals[0]!;
    return {
      source: "overnight_arrival",
      location: primaryArrival.segment.arrivalLocation ?? null,
      label:
        primaryArrival.segment.arrivalLocation?.name ||
        primaryArrival.transport.title,
      stay: null,
      arrival: primaryArrival,
      legacyArrivalStop: null,
      overlappingStays,
      hasOverlap,
      isTentative: false,
      isOverridden: false,
      originKey: `arrival:${primaryArrival.segment.id}`,
    };
  }

  // Legacy compatibility: overnight flight/transit stop from v1 servers.
  const legacyArrivals = snapshot.days
    .flatMap((d) => d.stops)
    .filter(
      (stop) =>
        (stop.category === "flight" || stop.category === "transit") &&
        stop.end?.date === dayDate &&
        stop.dayDate !== dayDate,
    );
  if (legacyArrivals.length === 1) {
    const arrivalStop = legacyArrivals[0]!;
    return {
      source: "overnight_arrival",
      location: arrivalStop.arrivalLocation ?? null,
      label: arrivalStop.arrivalLocation?.name || arrivalStop.title,
      stay: null,
      arrival: null,
      legacyArrivalStop: arrivalStop,
      overlappingStays,
      hasOverlap,
      isTentative: false,
      isOverridden: false,
      originKey: `arrival:${arrivalStop.id}`,
    };
  }

  // Default stay covering the night before this day (May 14-18 -> May 15-18 inclusive).
  if (overlappingStays.length > 0) {
    const primaryStay = overlappingStays[0]!;
    return {
      source: "stay",
      location: primaryStay.location ?? null,
      label: primaryStay.location?.name || primaryStay.title,
      stay: primaryStay,
      arrival: null,
      legacyArrivalStop: null,
      overlappingStays,
      hasOverlap,
      isTentative: primaryStay.tentative,
      isOverridden: false,
      originKey: `stay:${primaryStay.id}`,
    };
  }

  return {
    source: "none",
    location: null,
    label: null,
    stay: null,
    arrival: null,
    legacyArrivalStop: null,
    overlappingStays: [],
    hasOverlap: false,
    isTentative: false,
    isOverridden: false,
    originKey: null,
  };
}

/**
 * Collects all calendar dates referenced by stays and visible transportation segments
 * so empty days covered by a stay or journey still appear on the timeline.
 */
export function collectEventDates(
  stays: readonly TripStay[] | undefined,
  transports: readonly TripTransport[] | undefined,
): string[] {
  const dates = new Set<string>();

  for (const stay of stays ?? []) {
    const start = stay.checkInDate;
    const end = stay.checkOutDate;
    if (start && parseIsoDateParts(start)) {
      dates.add(start);
    }
    if (end && parseIsoDateParts(end)) {
      dates.add(end);
    }
    if (start && end && parseIsoDateParts(start) && parseIsoDateParts(end) && end > start) {
      const span = diffIsoDays(start, end);
      if (span !== null && span > 0 && span < MAX_STAY_SPAN_DAYS) {
        for (let offset = 1; offset < span; offset += 1) {
          const mid = addDaysToIsoDate(start, offset);
          if (mid) dates.add(mid);
        }
      }
    }
  }

  for (const transport of transports ?? []) {
    if (!transport.showOnItinerary) continue;
    for (const seg of transport.segments) {
      if (seg.departureDate && parseIsoDateParts(seg.departureDate)) {
        dates.add(seg.departureDate);
      }
      if (seg.arrivalDate && parseIsoDateParts(seg.arrivalDate)) {
        dates.add(seg.arrivalDate);
      }
    }
  }

  return [...dates].sort();
}
