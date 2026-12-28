import type {
  ItineraryDay,
  ItineraryStop,
  LocalMoment,
  Trip,
  TripBooking,
  TripStay,
  TripTransport,
} from "../api/types";

const ISO_DATE_RE = /^(\d{4})-(\d{2})-(\d{2})$/;
const ISO_TIME_RE = /^(\d{2}):(\d{2})$/;
const MAX_GENERATED_RANGE_DAYS = 180;

const FALLBACK_TIME_ZONES: readonly string[] = [
  "UTC",
  "Europe/Lisbon",
  "Europe/London",
  "Europe/Madrid",
  "Europe/Paris",
  "Europe/Berlin",
  "Europe/Rome",
  "Europe/Zurich",
  "Europe/Amsterdam",
  "Europe/Athens",
  "America/New_York",
  "America/Chicago",
  "America/Denver",
  "America/Los_Angeles",
  "America/Toronto",
  "America/Sao_Paulo",
  "America/Mexico_City",
  "Asia/Tokyo",
  "Asia/Seoul",
  "Asia/Singapore",
  "Asia/Bangkok",
  "Asia/Dubai",
  "Asia/Hong_Kong",
  "Australia/Sydney",
  "Pacific/Auckland",
  "Pacific/Honolulu",
];

let cachedTimeZones: string[] | null = null;

export function getAvailableTimeZones(): string[] {
  if (cachedTimeZones) return cachedTimeZones;
  try {
    const intlWithSupported = Intl as typeof Intl & {
      supportedValuesOf?: (key: string) => string[];
    };
    if (typeof intlWithSupported.supportedValuesOf === "function") {
      const list = intlWithSupported.supportedValuesOf("timeZone");
      if (list.length > 0) {
        cachedTimeZones = list.includes("UTC") ? list : ["UTC", ...list];
        return cachedTimeZones;
      }
    }
  } catch {
    // Fallback below.
  }
  cachedTimeZones = [...FALLBACK_TIME_ZONES];
  return cachedTimeZones;
}

export function getBrowserTimeZone(): string {
  try {
    const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
    if (zone && isValidIanaTimeZone(zone)) {
      return zone;
    }
  } catch {
    // Ignore errors.
  }
  return "UTC";
}

export function isValidIanaTimeZone(timeZone: string): boolean {
  const trimmed = timeZone.trim();
  if (!trimmed) return false;
  try {
    new Intl.DateTimeFormat("en-US", { timeZone: trimmed });
    return true;
  } catch {
    return false;
  }
}

export function parseIsoDateParts(isoDate: string): { year: number; month: number; day: number } | null {
  const match = ISO_DATE_RE.exec(isoDate.trim());
  if (!match) return null;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  if (month < 1 || month > 12 || day < 1 || day > 31) return null;
  const probe = new Date(Date.UTC(year, month - 1, day));
  if (
    probe.getUTCFullYear() !== year ||
    probe.getUTCMonth() !== month - 1 ||
    probe.getUTCDate() !== day
  ) {
    return null;
  }
  return { year, month, day };
}

export function isoDateToUtcDate(isoDate: string): Date | null {
  const parts = parseIsoDateParts(isoDate);
  if (!parts) return null;
  return new Date(Date.UTC(parts.year, parts.month - 1, parts.day));
}

export function formatUtcDateToIso(date: Date): string {
  const y = String(date.getUTCFullYear()).padStart(4, "0");
  const m = String(date.getUTCMonth() + 1).padStart(2, "0");
  const d = String(date.getUTCDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

export function addDaysToIsoDate(isoDate: string, days: number): string | null {
  const utc = isoDateToUtcDate(isoDate);
  if (!utc) return null;
  utc.setUTCDate(utc.getUTCDate() + days);
  return formatUtcDateToIso(utc);
}

export function diffIsoDays(startIso: string, endIso: string): number | null {
  const start = isoDateToUtcDate(startIso);
  const end = isoDateToUtcDate(endIso);
  if (!start || !end) return null;
  return Math.round((end.getTime() - start.getTime()) / 86_400_000);
}

export function getTodayIsoDate(): string {
  const now = new Date();
  const y = String(now.getFullYear()).padStart(4, "0");
  const m = String(now.getMonth() + 1).padStart(2, "0");
  const d = String(now.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

const longDayFormatter = new Intl.DateTimeFormat("en-US", {
  weekday: "short",
  month: "short",
  day: "numeric",
  year: "numeric",
  timeZone: "UTC",
});

const weekdayFormatter = new Intl.DateTimeFormat("en-US", {
  weekday: "short",
  timeZone: "UTC",
});

const monthDayFormatter = new Intl.DateTimeFormat("en-US", {
  month: "short",
  day: "numeric",
  timeZone: "UTC",
});

const monthDayYearFormatter = new Intl.DateTimeFormat("en-US", {
  month: "short",
  day: "numeric",
  year: "numeric",
  timeZone: "UTC",
});

const timestampFormatter = new Intl.DateTimeFormat("en-US", {
  month: "short",
  day: "numeric",
  hour: "2-digit",
  minute: "2-digit",
});

export function formatLocalDateLong(isoDate: string): string {
  const utc = isoDateToUtcDate(isoDate);
  if (!utc) return isoDate;
  return longDayFormatter.format(utc);
}

export function formatLocalDatePill(isoDate: string): { weekday: string; monthDay: string } {
  const utc = isoDateToUtcDate(isoDate);
  if (!utc) {
    return { weekday: "", monthDay: isoDate };
  }
  return {
    weekday: weekdayFormatter.format(utc),
    monthDay: monthDayFormatter.format(utc),
  };
}

export function formatDateRange(startDate?: string | null, endDate?: string | null): string {
  if (!startDate && !endDate) {
    return "Dates not set";
  }
  if (startDate && !endDate) {
    const utc = isoDateToUtcDate(startDate);
    return utc ? `From ${monthDayYearFormatter.format(utc)}` : `From ${startDate}`;
  }
  if (!startDate && endDate) {
    const utc = isoDateToUtcDate(endDate);
    return utc ? `Until ${monthDayYearFormatter.format(utc)}` : `Until ${endDate}`;
  }

  const startUtc = isoDateToUtcDate(startDate!);
  const endUtc = isoDateToUtcDate(endDate!);
  if (!startUtc || !endUtc) {
    return `${startDate} - ${endDate}`;
  }

  if (startDate === endDate) {
    return monthDayYearFormatter.format(startUtc);
  }

  if (startUtc.getUTCFullYear() === endUtc.getUTCFullYear()) {
    return `${monthDayFormatter.format(startUtc)} - ${monthDayYearFormatter.format(endUtc)}`;
  }

  return `${monthDayYearFormatter.format(startUtc)} - ${monthDayYearFormatter.format(endUtc)}`;
}

export function formatCompactDateRange(startDate?: string | null, endDate?: string | null): string {
  const start = startDate && isoDateToUtcDate(startDate);
  const end = endDate && isoDateToUtcDate(endDate);
  if (start && end && start < end && start.getUTCFullYear() === end.getUTCFullYear()
    && start.getUTCMonth() === end.getUTCMonth()) {
    return `${monthDayFormatter.format(start)}-${end.getUTCDate()}, ${end.getUTCFullYear()}`;
  }
  return formatDateRange(startDate, endDate);
}

export function computeTripDayCount(
  startDate?: string | null,
  endDate?: string | null,
): number | null {
  if (!startDate || !endDate) return null;
  const diff = diffIsoDays(startDate, endDate);
  if (diff === null || diff < 0) return null;
  return diff + 1;
}

export function formatRelativeTimestamp(isoTimestamp: string): string {
  const date = new Date(isoTimestamp);
  if (Number.isNaN(date.getTime())) return isoTimestamp;
  return timestampFormatter.format(date);
}

export interface TripDaySlot {
  date: string;
  title?: string | null;
  notes?: string | null;
  stops: ItineraryStop[];
  dayNumber: number | null;
  isOutsideTripRange: boolean;
}

export function buildTripDaySlots(
  trip: Trip,
  snapshotDays: ItineraryDay[],
  stays?: readonly TripStay[],
  transports?: readonly TripTransport[],
): TripDaySlot[] {
  const dayMetaByDate = new Map<string, { title?: string | null; notes?: string | null }>();
  const stopsByDate = new Map<string, ItineraryStop[]>();
  const dateSet = new Set<string>();

  for (const day of snapshotDays) {
    const sorted = [...day.stops].sort((a, b) => a.position - b.position);
    stopsByDate.set(day.date, sorted);
    dayMetaByDate.set(day.date, { title: day.title ?? null, notes: day.notes ?? null });
    dateSet.add(day.date);

    // Ensure arrival and checkout dates appear on undated trips or beyond trip range.
    for (const stop of sorted) {
      const endDate = stop.end?.date;
      if (endDate && parseIsoDateParts(endDate) && endDate > stop.dayDate) {
        dateSet.add(endDate);
      }
    }
  }

  for (const stay of stays ?? []) {
    const checkIn = stay.checkInDate;
    const checkOut = stay.checkOutDate;
    if (checkIn && parseIsoDateParts(checkIn)) dateSet.add(checkIn);
    if (checkOut && parseIsoDateParts(checkOut)) dateSet.add(checkOut);
    if (checkIn && checkOut && parseIsoDateParts(checkIn) && parseIsoDateParts(checkOut) && checkOut > checkIn) {
      const staySpan = diffIsoDays(checkIn, checkOut);
      if (staySpan !== null && staySpan > 0 && staySpan < MAX_GENERATED_RANGE_DAYS) {
        for (let offset = 1; offset < staySpan; offset += 1) {
          const mid = addDaysToIsoDate(checkIn, offset);
          if (mid) dateSet.add(mid);
        }
      }
    }
  }

  for (const transport of transports ?? []) {
    if (!transport.showOnItinerary) continue;
    for (const segment of transport.segments) {
      if (segment.departureDate && parseIsoDateParts(segment.departureDate)) {
        dateSet.add(segment.departureDate);
      }
      if (segment.arrivalDate && parseIsoDateParts(segment.arrivalDate)) {
        dateSet.add(segment.arrivalDate);
      }
    }
  }

  if (trip.startDate && trip.endDate) {
    const span = diffIsoDays(trip.startDate, trip.endDate);
    if (span !== null && span >= 0 && span < MAX_GENERATED_RANGE_DAYS) {
      for (let i = 0; i <= span; i += 1) {
        const nextDate = addDaysToIsoDate(trip.startDate, i);
        if (nextDate) dateSet.add(nextDate);
      }
    } else {
      dateSet.add(trip.startDate);
      dateSet.add(trip.endDate);
    }
  } else if (trip.startDate) {
    dateSet.add(trip.startDate);
  } else if (trip.endDate) {
    dateSet.add(trip.endDate);
  }

  const sortedDates = [...dateSet].sort();

  return sortedDates.map((date) => {
    let dayNumber: number | null = null;
    let isOutsideTripRange = false;

    if (trip.startDate) {
      const diffFromStart = diffIsoDays(trip.startDate, date);
      if (diffFromStart !== null && diffFromStart >= 0) {
        if (!trip.endDate || date <= trip.endDate) {
          dayNumber = diffFromStart + 1;
        } else {
          isOutsideTripRange = true;
        }
      } else {
        isOutsideTripRange = true;
      }
    } else if (trip.endDate && date > trip.endDate) {
      isOutsideTripRange = true;
    }

    const meta = dayMetaByDate.get(date);
    return {
      date,
      title: meta?.title ?? null,
      notes: meta?.notes ?? null,
      stops: stopsByDate.get(date) ?? [],
      dayNumber,
      isOutsideTripRange,
    };
  });
}

export function zonedWallClockToEpochMs(moment: LocalMoment): number | null {
  const dateParts = parseIsoDateParts(moment.date);
  const timeMatch = ISO_TIME_RE.exec(moment.time.trim());
  if (!dateParts || !timeMatch) return null;

  const hours = Number(timeMatch[1]);
  const minutes = Number(timeMatch[2]);
  if (hours > 23 || minutes > 59) return null;

  const wallUtcMs = Date.UTC(dateParts.year, dateParts.month - 1, dateParts.day, hours, minutes, 0);

  if (!moment.timeZone) {
    return wallUtcMs;
  }
  if (!isValidIanaTimeZone(moment.timeZone)) {
    return null;
  }

  // Convert local wall clock in an IANA zone to a UTC instant using iterative offset refinement.
  let guess = wallUtcMs;
  const formatter = new Intl.DateTimeFormat("en-US", {
    timeZone: moment.timeZone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hourCycle: "h23",
  });

  for (let i = 0; i < 2; i += 1) {
    const parts = formatter.formatToParts(new Date(guess));
    const lookup = (type: Intl.DateTimeFormatPartTypes) =>
      Number(parts.find((p) => p.type === type)?.value ?? "0");
    const observedMs = Date.UTC(
      lookup("year"),
      lookup("month") - 1,
      lookup("day"),
      lookup("hour") % 24,
      lookup("minute"),
      lookup("second"),
    );
    const delta = wallUtcMs - observedMs;
    guess += delta;
    if (delta === 0) break;
  }

  return guess;
}

export function compareLocalMoments(start: LocalMoment, end: LocalMoment): number | null {
  if (start.timeZone && end.timeZone) {
    const a = zonedWallClockToEpochMs(start);
    const b = zonedWallClockToEpochMs(end);
    if (a === null || b === null) return null;
    return b - a;
  }

  if (!start.timeZone && !end.timeZone) {
    const a = zonedWallClockToEpochMs(start);
    const b = zonedWallClockToEpochMs(end);
    if (a === null || b === null) return null;
    return b - a;
  }

  return null;
}

export function formatDurationMs(durationMs: number): string | null {
  if (!Number.isFinite(durationMs) || durationMs < 0) return null;
  const totalMinutes = Math.round(durationMs / 60_000);
  if (totalMinutes === 0) return null;
  const hours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  if (hours === 0) return `${minutes}m`;
  if (minutes === 0) return `${hours}h`;
  return `${hours}h ${minutes}m`;
}

export interface FormattedStopSchedule {
  startText: string | null;
  endText: string | null;
  dayOffsetBadge: string | null;
  durationText: string | null;
  crossesTimeZone: boolean;
}

export function formatMomentInline(moment: LocalMoment, includeDate = false, showZone = true): string {
  const zoneSuffix = showZone && moment.timeZone ? ` ${formatZoneAbbreviation(moment)}` : "";
  if (includeDate) {
    const pill = formatLocalDatePill(moment.date);
    return `${pill.monthDay} ${moment.time}${zoneSuffix}`;
  }
  return `${moment.time}${zoneSuffix}`;
}

function formatZoneAbbreviation(moment: LocalMoment): string {
  try {
    if (!moment.timeZone) return "";
    const [year, month, day] = moment.date.split("-").map(Number);
    const [hour, minute] = moment.time.split(":").map(Number);
    let instant = Date.UTC(year!, month! - 1, day!, hour!, minute!);
    const localClock = new Intl.DateTimeFormat("en-CA", {
      timeZone: moment.timeZone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
    });
    for (let attempt = 0; attempt < 2; attempt += 1) {
      const parts = Object.fromEntries(
        localClock.formatToParts(new Date(instant)).map(({ type, value }) => [type, value]),
      );
      const rendered = Date.UTC(
        Number(parts.year),
        Number(parts.month) - 1,
        Number(parts.day),
        Number(parts.hour),
        Number(parts.minute),
      );
      instant += Date.UTC(year!, month! - 1, day!, hour!, minute!) - rendered;
    }
    const zoneName = new Intl.DateTimeFormat("en-US", {
      timeZone: moment.timeZone,
      timeZoneName: "short",
    }).formatToParts(new Date(instant)).find(({ type }) => type === "timeZoneName")?.value;
    return zoneName || moment.timeZone;
  } catch {
    return moment.timeZone ?? "";
  }
}

export function formatStopSchedule(
  dayDate: string,
  start?: LocalMoment | null,
  end?: LocalMoment | null,
  tripZone?: string | null,
): FormattedStopSchedule {
  const local = Boolean(tripZone && (!start || start.timeZone === tripZone) && (!end || end.timeZone === tripZone));
  const startText = start ? formatMomentInline(start, start.date !== dayDate, !local) : null;
  const endText = end ? formatMomentInline(end, Boolean(!start && end.date !== dayDate), !local) : null;

  let dayOffsetBadge: string | null = null;
  if (start && end) {
    const diff = diffIsoDays(start.date, end.date);
    if (diff !== null && diff > 0) {
      dayOffsetBadge = `+${diff} ${diff === 1 ? "day" : "days"}`;
    } else if (diff !== null && diff < 0) {
      dayOffsetBadge = `${diff} ${diff === -1 ? "day" : "days"}`;
    }
  }

  let durationText: string | null = null;
  if (start && end) {
    const diffMs = compareLocalMoments(start, end);
    if (diffMs !== null && diffMs > 0) {
      durationText = formatDurationMs(diffMs);
    }
  }

  const crossesTimeZone = Boolean(
    start?.timeZone && end?.timeZone && start.timeZone !== end.timeZone,
  );

  return {
    startText,
    endText,
    dayOffsetBadge,
    durationText,
    crossesTimeZone,
  };
}

export interface DayContinuation {
  kind: "arrival" | "checkout" | "staying";
  stop: ItineraryStop;
  sourceDayNumber: number | null;
  date: string;
  checkoutDate?: string;
  nights?: number;
}

/**
 * Computes arrival, overnight stay, and checkout continuations for each day
 * from single-record stops without duplicating stops or adding route points.
 */
export function buildDayContinuations(daySlots: readonly TripDaySlot[]): Map<string, DayContinuation[]> {
  const byDate = new Map<string, DayContinuation[]>();
  const push = (date: string, item: DayContinuation) => {
    const list = byDate.get(date) ?? [];
    list.push(item);
    byDate.set(date, list);
  };

  const slotDates = daySlots.map((slot) => slot.date);
  const slotDateSet = new Set(slotDates);

  for (const slot of daySlots) {
    for (const stop of slot.stops) {
      const endDate = stop.end?.date;
      if (!endDate) continue;

      if (stop.category === "lodging") {
        const checkInDate = stop.start?.date || stop.dayDate;
        if (endDate <= checkInDate) continue;
        const nights = diffIsoDays(checkInDate, endDate) ?? undefined;
        for (const date of slotDates) {
          if (date > checkInDate && date < endDate) {
            push(date, {
              kind: "staying",
              stop,
              sourceDayNumber: slot.dayNumber,
              date,
              checkoutDate: endDate,
              nights,
            });
          } else if (date === endDate) {
            push(date, {
              kind: "checkout",
              stop,
              sourceDayNumber: slot.dayNumber,
              date,
              checkoutDate: endDate,
              nights,
            });
          }
        }
      } else if (endDate > stop.dayDate && slotDateSet.has(endDate)) {
        push(endDate, {
          kind: "arrival",
          stop,
          sourceDayNumber: slot.dayNumber,
          date: endDate,
        });
      }
    }
  }

  return byDate;
}

export interface StopScheduleConflict {
  stopId: string;
  kind: "out_of_order" | "overlap";
  previousStopId: string;
  previousTitle: string;
  message: string;
}

/**
 * Flags time ordering and same-day overlap conflicts while preserving manual order.
 */
export function findDayScheduleConflicts(
  stops: readonly ItineraryStop[],
): Map<string, StopScheduleConflict> {
  const conflicts = new Map<string, StopScheduleConflict>();
  let previousTimed: ItineraryStop | null = null;
  let latestEndStop: ItineraryStop | null = null;

  for (const stop of stops) {
    if (!stop.start) continue;

    if (previousTimed?.start) {
      const diffFromPrevStart = compareLocalMoments(previousTimed.start, stop.start);
      if (diffFromPrevStart !== null && diffFromPrevStart < 0) {
        conflicts.set(stop.id, {
          stopId: stop.id,
          kind: "out_of_order",
          previousStopId: previousTimed.id,
          previousTitle: previousTimed.title,
          message: `${stop.start.time} follows ${previousTimed.start.time} (${previousTimed.title})`,
        });
      } else if (latestEndStop?.end && latestEndStop.category !== "lodging") {
        const diffFromEnd = compareLocalMoments(latestEndStop.end, stop.start);
        if (diffFromEnd !== null && diffFromEnd < 0) {
          conflicts.set(stop.id, {
            stopId: stop.id,
            kind: "overlap",
            previousStopId: latestEndStop.id,
            previousTitle: latestEndStop.title,
            message: `Starts at ${stop.start.time}, before ${latestEndStop.title} ends at ${latestEndStop.end.time}`,
          });
        }
      }
    }

    previousTimed = stop;
    if (stop.end && stop.category !== "lodging") {
      if (!latestEndStop?.end) {
        latestEndStop = stop;
      } else {
        const delta = compareLocalMoments(latestEndStop.end, stop.end);
        if (delta !== null && delta > 0) {
          latestEndStop = stop;
        }
      }
    }
  }

  return conflicts;
}

/**
 * Returns the chronological insertion index for a timed stop among existing stops on the same day.
 * Places the stop immediately before the first timed stop scheduled strictly after `start`.
 */
export function chronologicalInsertIndex(
  existingStops: readonly ItineraryStop[],
  start: LocalMoment,
): number {
  const index = existingStops.findIndex((other) => {
    if (!other.start) return false;
    const diff = compareLocalMoments(start, other.start);
    if (diff !== null && diff !== 0) return diff > 0;
    const keyStart = `${start.date}T${start.time}`;
    const keyOther = `${other.start.date}T${other.start.time}`;
    return keyOther > keyStart;
  });
  return index >= 0 ? index : existingStops.length;
}

/**
 * Sorts timed stops chronologically while keeping untimed stops in their existing positions.
 */
export function sortStopsChronologically(stops: readonly ItineraryStop[]): string[] {
  const timedIndices: number[] = [];
  const timedStops: ItineraryStop[] = [];
  stops.forEach((stop, index) => {
    if (stop.start) {
      timedIndices.push(index);
      timedStops.push(stop);
    }
  });

  timedStops.sort((a, b) => {
    if (!a.start || !b.start) return 0;
    const diff = compareLocalMoments(a.start, b.start);
    if (diff !== null && diff !== 0) return -diff;
    const keyA = `${a.start.date}T${a.start.time}`;
    const keyB = `${b.start.date}T${b.start.time}`;
    if (keyA !== keyB) return keyA.localeCompare(keyB);
    return a.position - b.position;
  });

  const nextIds = stops.map((stop) => stop.id);
  timedIndices.forEach((slotIndex, i) => {
    nextIds[slotIndex] = timedStops[i]!.id;
  });
  return nextIds;
}

function formatZonedWallClock(epochMs: number, timeZone: string): string | null {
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
    return `${parts.year}-${parts.month}-${parts.day} ${hour}:${parts.minute}`;
  } catch {
    return null;
  }
}

export interface MomentDstCheck {
  status: "valid" | "nonexistent" | "ambiguous";
  note?: string;
}

export function inspectLocalMomentDst(moment: LocalMoment): MomentDstCheck {
  if (!moment.timeZone || !isValidIanaTimeZone(moment.timeZone)) {
    return { status: "valid" };
  }
  const epoch = zonedWallClockToEpochMs(moment);
  if (epoch === null) return { status: "valid" };

  const expected = `${moment.date} ${moment.time}`;
  const observed = formatZonedWallClock(epoch, moment.timeZone);
  if (observed && observed !== expected) {
    return {
      status: "nonexistent",
      note: `${moment.time} does not exist on ${formatLocalDateLong(moment.date)} in ${moment.timeZone} (daylight saving spring forward).`,
    };
  }

  const minusHour = formatZonedWallClock(epoch - 3_600_000, moment.timeZone);
  const plusHour = formatZonedWallClock(epoch + 3_600_000, moment.timeZone);
  if (minusHour === expected || plusHour === expected) {
    return {
      status: "ambiguous",
      note: `${moment.time} occurs twice on ${formatLocalDateLong(moment.date)} in ${moment.timeZone} (daylight saving fall back).`,
    };
  }

  return { status: "valid" };
}

export interface MoveStopSchedulePreview {
  deltaDays: number;
  hasTimes: boolean;
  nextStart: LocalMoment | null;
  nextEnd: LocalMoment | null;
  originalDurationMs: number | null;
  nextDurationMs: number | null;
  durationChanged: boolean;
  invalidOrder: boolean;
  warnings: string[];
}

export function previewMovedStopSchedule(
  stop: ItineraryStop,
  targetDayDate: string,
): MoveStopSchedulePreview {
  const deltaDays = diffIsoDays(stop.dayDate, targetDayDate) ?? 0;
  const hasTimes = Boolean(stop.start || stop.end);
  if (!hasTimes) {
    return {
      deltaDays,
      hasTimes: false,
      nextStart: null,
      nextEnd: null,
      originalDurationMs: null,
      nextDurationMs: null,
      durationChanged: false,
      invalidOrder: false,
      warnings: [],
    };
  }

  const shiftMoment = (moment?: LocalMoment | null): LocalMoment | null => {
    if (!moment) return null;
    const shifted = addDaysToIsoDate(moment.date, deltaDays) ?? moment.date;
    return { ...moment, date: shifted };
  };

  const nextStart = shiftMoment(stop.start);
  const nextEnd = shiftMoment(stop.end);
  const originalDurationMs =
    stop.start && stop.end ? compareLocalMoments(stop.start, stop.end) : null;
  const nextDurationMs =
    nextStart && nextEnd ? compareLocalMoments(nextStart, nextEnd) : null;

  const warnings: string[] = [];
  if (nextStart) {
    const check = inspectLocalMomentDst(nextStart);
    if (check.note) warnings.push(check.note);
  }
  if (nextEnd) {
    const check = inspectLocalMomentDst(nextEnd);
    if (check.note) warnings.push(check.note);
  }

  const invalidOrder = nextDurationMs !== null && nextDurationMs < 0;
  if (invalidOrder) {
    warnings.push("End time would fall before start time after shifting dates.");
  }

  const durationChanged =
    originalDurationMs !== null &&
    nextDurationMs !== null &&
    !invalidOrder &&
    Math.abs(nextDurationMs - originalDurationMs) >= 60_000;
  if (durationChanged) {
    const before = formatDurationMs(originalDurationMs) ?? "0m";
    const after = formatDurationMs(nextDurationMs) ?? "0m";
    warnings.push(`Elapsed time changes from ${before} to ${after} across a daylight saving change.`);
  }

  return {
    deltaDays,
    hasTimes: true,
    nextStart,
    nextEnd,
    originalDurationMs,
    nextDurationMs,
    durationChanged,
    invalidOrder,
    warnings,
  };
}

export function isFixedScheduleStop(
  stop: ItineraryStop,
  linkedBookingStopIds?: ReadonlySet<string>,
): boolean {
  return (
    stop.category === "flight" ||
    stop.category === "transit" ||
    stop.category === "lodging" ||
    stop.bookings.length > 0 ||
    Boolean(linkedBookingStopIds?.has(stop.id))
  );
}

export interface TripDateChangeAnalysis {
  startDeltaDays: number | null;
  hasDateChange: boolean;
  flexibleStops: ItineraryStop[];
  fixedStops: ItineraryStop[];
  outsideIfKept: ItineraryStop[];
  outsideIfShifted: ItineraryStop[];
}

export function analyzeTripDateChange(
  trip: Trip,
  days: readonly ItineraryDay[],
  bookings: readonly TripBooking[] | undefined,
  nextStartDate: string,
  nextEndDate: string,
): TripDateChangeAnalysis {
  const prevStart = trip.startDate ?? "";
  const prevEnd = trip.endDate ?? "";
  const cleanStart = nextStartDate.trim();
  const cleanEnd = nextEndDate.trim();
  const hasDateChange = cleanStart !== prevStart || cleanEnd !== prevEnd;
  const startDeltaDays =
    prevStart && cleanStart && parseIsoDateParts(prevStart) && parseIsoDateParts(cleanStart)
      ? diffIsoDays(prevStart, cleanStart)
      : null;

  const linkedBookingStopIds = new Set<string>();
  for (const booking of bookings ?? []) {
    for (const stopId of booking.stopIds) linkedBookingStopIds.add(stopId);
  }

  const allStops = days.flatMap((day) => day.stops);
  const fixedStops: ItineraryStop[] = [];
  const flexibleStops: ItineraryStop[] = [];

  for (const stop of allStops) {
    if (isFixedScheduleStop(stop, linkedBookingStopIds)) {
      fixedStops.push(stop);
    } else {
      flexibleStops.push(stop);
    }
  }

  const isOutside = (date: string) => {
    if (cleanStart && parseIsoDateParts(cleanStart) && date < cleanStart) return true;
    if (cleanEnd && parseIsoDateParts(cleanEnd) && date > cleanEnd) return true;
    return false;
  };

  const outsideIfKept = allStops.filter((stop) => isOutside(stop.dayDate));
  const outsideIfShifted = [
    ...fixedStops.filter((stop) => isOutside(stop.dayDate)),
    ...flexibleStops.filter((stop) => {
      const shifted =
        startDeltaDays !== null ? (addDaysToIsoDate(stop.dayDate, startDeltaDays) ?? stop.dayDate) : stop.dayDate;
      return isOutside(shifted);
    }),
  ];

  return {
    startDeltaDays,
    hasDateChange,
    flexibleStops,
    fixedStops,
    outsideIfKept,
    outsideIfShifted,
  };
}

function sameMoment(a?: LocalMoment | null, b?: LocalMoment | null): boolean {
  if (!a || !b) return true;
  return a.date === b.date && a.time === b.time && (a.timeZone ?? null) === (b.timeZone ?? null);
}

export function findBookingTimeDiscrepancy(
  stop: ItineraryStop,
  booking: TripBooking,
): string | null {
  const startDiffers = Boolean(booking.start && stop.start && !sameMoment(booking.start, stop.start));
  const endDiffers = Boolean(booking.end && stop.end && !sameMoment(booking.end, stop.end));
  if (!startDiffers && !endDiffers) return null;
  if (startDiffers && endDiffers) return "Confirmed booking times differ from this stop.";
  if (startDiffers) {
    return `Booking starts ${formatMomentInline(booking.start!, booking.start!.date !== stop.dayDate)}.`;
  }
  return `Booking ends ${formatMomentInline(booking.end!, booking.end!.date !== stop.dayDate)}.`;
}
