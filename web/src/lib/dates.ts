import type { ItineraryDay, ItineraryStop, LocalMoment, Trip } from "../api/types";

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
  stops: ItineraryStop[];
  dayNumber: number | null;
  isOutsideTripRange: boolean;
}

export function buildTripDaySlots(trip: Trip, snapshotDays: ItineraryDay[]): TripDaySlot[] {
  const stopsByDate = new Map<string, ItineraryStop[]>();
  for (const day of snapshotDays) {
    stopsByDate.set(day.date, [...day.stops].sort((a, b) => a.position - b.position));
  }

  const dateSet = new Set<string>(stopsByDate.keys());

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

    return {
      date,
      stops: stopsByDate.get(date) ?? [],
      dayNumber,
      isOutsideTripRange,
    };
  });
}

function zonedWallClockToEpochMs(moment: LocalMoment): number | null {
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
