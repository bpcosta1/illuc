import type {
  ItineraryStop,
  Location,
  TripBooking,
  TripSnapshot,
  TripStay,
  TripTransport,
} from "../api/types";
import {
  addDaysToIsoDate,
  buildDayContinuations,
  diffIsoDays,
  formatDurationMs,
  formatLocalDateLong,
  formatMomentInline,
  formatStopSchedule,
  isValidIanaTimeZone,
  parseIsoDateParts,
  type DayContinuation,
  type TripDaySlot,
} from "./dates";
import {
  deriveDayStayEvents,
  deriveDayTransportEvents,
  formatStayNights,
  formatTransportModeLabel,
  resolveDayOrigin,
  type DayTransportSegmentEntry,
} from "./dayOrigin";
import type { DirectionsProvider } from "./directions";
import { buildDirectionsHandoff } from "./maps";

export type ItineraryShareScope = "day" | "trip";
export type ItineraryShareFormat = "whatsapp" | "plain" | "markdown";

export interface ItineraryShareOptions {
  includeDirections: boolean;
  includeNotes: boolean;
  includeBookingReferences: boolean;
  directionsProvider: DirectionsProvider;
}

export const DEFAULT_ITINERARY_SHARE_OPTIONS: ItineraryShareOptions = {
  includeDirections: true,
  includeNotes: false,
  includeBookingReferences: false,
  directionsProvider: "google",
};

export interface FormattedItineraryShare {
  subject: string;
  text: string;
  filenameBase: string;
  dayCount: number;
  itemCount: number;
}

function cleanText(value?: string | null): string | null {
  const trimmed = value?.trim();
  return trimmed ? trimmed : null;
}

function sanitizeFilename(raw: string): string {
  const slug = raw
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 64);
  return slug || "illuc-itinerary";
}

function formatLocationLine(
  title: string,
  location?: Location | null,
  arrivalLocation?: Location | null,
): string | null {
  if (location && arrivalLocation) {
    const dep = cleanText(location.name) || cleanText(location.address);
    const arr = cleanText(arrivalLocation.name) || cleanText(arrivalLocation.address);
    if (dep && arr) return `${dep} -> ${arr}`;
  }
  const target = location ?? arrivalLocation;
  if (!target) return null;
  const address = cleanText(target.address);
  const name = cleanText(target.name);
  const titleLower = title.trim().toLowerCase();
  if (address) {
    if (
      name &&
      name.toLowerCase() !== titleLower &&
      !address.toLowerCase().includes(name.toLowerCase())
    ) {
      return `${name}, ${address}`;
    }
    return address;
  }
  if (name && name.toLowerCase() !== titleLower) {
    return name;
  }
  return null;
}

function buildShareDirectionsUrl(
  location: Location | null | undefined,
  options: ItineraryShareOptions,
): string | null {
  if (!options.includeDirections || !location) return null;
  // Pass destination only so any recipient routes from their own current location.
  return (
    buildDirectionsHandoff(location, null, "walking", options.directionsProvider)?.url ??
    null
  );
}

function formatBookingRefs(bookings: readonly TripBooking[], legacyRefs?: readonly { provider?: string | null; referenceCode?: string | null }[]): string | null {
  const parts: string[] = [];
  const seen = new Set<string>();
  const addRef = (provider?: string | null, code?: string | null) => {
    const cleanedCode = cleanText(code);
    if (!cleanedCode) return;
    const key = cleanedCode.toLowerCase();
    if (seen.has(key)) return;
    seen.add(key);
    const cleanedProvider = cleanText(provider);
    parts.push(cleanedProvider ? `${cleanedProvider} ${cleanedCode}` : cleanedCode);
  };
  for (const booking of bookings) {
    addRef(booking.provider, booking.referenceCode);
  }
  for (const ref of legacyRefs ?? []) {
    addRef(ref.provider, ref.referenceCode);
  }
  return parts.length > 0 ? `Ref: ${parts.join(", ")}` : null;
}

function formatStopTimeText(
  dayDate: string,
  stop: ItineraryStop,
  tripZone?: string | null,
): string | null {
  const schedule = formatStopSchedule(dayDate, stop.start, stop.end, tripZone);
  if (schedule.startText && schedule.endText) {
    const range = `${schedule.startText} - ${schedule.endText}`;
    return schedule.dayOffsetBadge ? `${range} (${schedule.dayOffsetBadge})` : range;
  }
  if (schedule.startText) {
    if (stop.durationMinutes && stop.durationMinutes > 0) {
      const dur = formatDurationMs(stop.durationMinutes * 60_000);
      return dur ? `${schedule.startText} (${dur})` : schedule.startText;
    }
    return schedule.startText;
  }
  if (schedule.endText) {
    return `Until ${schedule.endText}`;
  }
  return null;
}

function formatTransportTimeSummary(
  entry: DayTransportSegmentEntry,
  kind: "arrival" | "departure",
  tripZone?: string | null,
): string | null {
  const { segment } = entry;
  const depZoneDiff = Boolean(segment.departureTimeZone && segment.departureTimeZone !== tripZone);
  const arrZoneDiff = Boolean(segment.arrivalTimeZone && segment.arrivalTimeZone !== tripZone);
  const depText =
    segment.departureDate && segment.departureTime
      ? formatMomentInline(
          {
            date: segment.departureDate,
            time: segment.departureTime,
            timeZone: segment.departureTimeZone,
          },
          false,
          depZoneDiff,
        )
      : null;
  const arrText =
    segment.arrivalDate && segment.arrivalTime
      ? formatMomentInline(
          {
            date: segment.arrivalDate,
            time: segment.arrivalTime,
            timeZone: segment.arrivalTimeZone,
          },
          false,
          arrZoneDiff,
        )
      : null;

  if (kind === "arrival") {
    return arrText ? `Arrives ${arrText}` : "Arrival";
  }
  const dayDiff =
    segment.departureDate && segment.arrivalDate
      ? diffIsoDays(segment.departureDate, segment.arrivalDate)
      : null;
  const offset = dayDiff && dayDiff > 0 ? ` (+${dayDiff}d)` : "";
  if (depText && arrText) return `${depText} - ${arrText}${offset}`;
  return depText ?? arrText ?? null;
}

interface DayShareEntry {
  kind: "origin" | "event" | "stop";
  number?: number;
  time?: string | null;
  title: string;
  subtitle?: string | null;
  address?: string | null;
  directionsUrl?: string | null;
  bookingRef?: string | null;
  note?: string | null;
}

function collectDayEntries(
  snapshot: TripSnapshot,
  slot: TripDaySlot,
  continuations: readonly DayContinuation[],
  options: ItineraryShareOptions,
): DayShareEntry[] {
  const tripZone = snapshot.trip.homeTimeZone;
  const tripBookings = snapshot.bookings ?? [];
  const entries: DayShareEntry[] = [];

  const bookingsForStay = (stayId: string) =>
    tripBookings.filter((b) => (b.stayIds ?? []).includes(stayId));
  const bookingsForTransport = (transportId: string) =>
    tripBookings.filter((b) => (b.transportIds ?? []).includes(transportId));
  const bookingsForStop = (stopId: string) =>
    tripBookings.filter((b) => (b.stopIds ?? []).includes(stopId));

  const origin = resolveDayOrigin(snapshot, slot.date);
  if (
    origin.source !== "none" &&
    origin.source !== "override_none" &&
    origin.source !== "overnight_arrival" &&
    origin.label
  ) {
    entries.push({
      kind: "origin",
      title: `Starting from ${origin.label}`,
      address: formatLocationLine(origin.label, origin.location),
      directionsUrl: buildShareDirectionsUrl(origin.location, options),
    });
  }

  const stayEvents = deriveDayStayEvents(snapshot.stays, slot.date);
  const transportEvents = deriveDayTransportEvents(snapshot.transports, slot.date);
  const topContinuations = continuations.filter((item) => item.kind !== "staying");

  for (const entry of transportEvents.overnightArrivals) {
    const modeLabel = formatTransportModeLabel(
      entry.segment.mode ?? entry.transport.mode,
      entry.segment.customModeLabel ?? entry.transport.customModeLabel,
    );
    const carrier = [entry.segment.carrier, entry.segment.serviceNumber].filter(Boolean).join(" ");
    const route =
      entry.segment.departureLocation?.name && entry.segment.arrivalLocation?.name
        ? `${entry.segment.departureLocation.name} -> ${entry.segment.arrivalLocation.name}`
        : null;
    entries.push({
      kind: "event",
      time: formatTransportTimeSummary(entry, "arrival", tripZone),
      title: entry.transport.title,
      subtitle: [modeLabel, carrier, route].filter(Boolean).join(" · ") || null,
      address: formatLocationLine(entry.transport.title, entry.segment.arrivalLocation),
      directionsUrl: buildShareDirectionsUrl(entry.segment.arrivalLocation, options),
      bookingRef: options.includeBookingReferences
        ? formatBookingRefs(bookingsForTransport(entry.transport.id))
        : null,
      note: options.includeNotes ? cleanText(entry.transport.notes) : null,
    });
  }

  for (const cont of topContinuations) {
    if (cont.kind === "arrival") {
      const timeText = cont.stop.end
        ? `Arrives ${formatMomentInline(cont.stop.end, false, Boolean(cont.stop.end.timeZone && cont.stop.end.timeZone !== tripZone))}`
        : "Arrival";
      entries.push({
        kind: "event",
        time: timeText,
        title: cont.stop.title,
        address: formatLocationLine(cont.stop.title, cont.stop.arrivalLocation),
        directionsUrl: buildShareDirectionsUrl(cont.stop.arrivalLocation, options),
        bookingRef: options.includeBookingReferences
          ? formatBookingRefs(bookingsForStop(cont.stop.id), cont.stop.bookings)
          : null,
        note: options.includeNotes ? cleanText(cont.stop.notes) : null,
      });
    } else if (cont.kind === "checkout") {
      const timeText = cont.stop.end
        ? `Check-out ${formatMomentInline(cont.stop.end, false, Boolean(cont.stop.end.timeZone && cont.stop.end.timeZone !== tripZone))}`
        : "Check-out";
      entries.push({
        kind: "event",
        time: timeText,
        title: cont.stop.title,
        address: formatLocationLine(cont.stop.title, cont.stop.location),
        directionsUrl: buildShareDirectionsUrl(cont.stop.location, options),
        bookingRef: options.includeBookingReferences
          ? formatBookingRefs(bookingsForStop(cont.stop.id), cont.stop.bookings)
          : null,
        note: options.includeNotes ? cleanText(cont.stop.notes) : null,
      });
    }
  }

  for (const stay of stayEvents.checkOuts) {
    const showZone = Boolean(stay.timeZone && stay.timeZone !== tripZone);
    const timeText =
      stay.checkOutDate && stay.checkOutTime
        ? `Check-out ${formatMomentInline({ date: stay.checkOutDate, time: stay.checkOutTime, timeZone: stay.timeZone }, false, showZone)}`
        : "Check-out";
    entries.push({
      kind: "event",
      time: timeText,
      title: stay.title,
      address: formatLocationLine(stay.title, stay.location),
      directionsUrl: buildShareDirectionsUrl(stay.location, options),
      bookingRef: options.includeBookingReferences
        ? formatBookingRefs(bookingsForStay(stay.id))
        : null,
      note: options.includeNotes ? cleanText(stay.notes) : null,
    });
  }

  for (const entry of transportEvents.departures) {
    const modeLabel = formatTransportModeLabel(
      entry.segment.mode ?? entry.transport.mode,
      entry.segment.customModeLabel ?? entry.transport.customModeLabel,
    );
    const carrier = [entry.segment.carrier, entry.segment.serviceNumber].filter(Boolean).join(" ");
    const route =
      entry.segment.departureLocation?.name && entry.segment.arrivalLocation?.name
        ? `${entry.segment.departureLocation.name} -> ${entry.segment.arrivalLocation.name}`
        : entry.segment.arrivalLocation?.name || entry.segment.departureLocation?.name || null;
    const legLabel = entry.segmentCount > 1 ? `Leg ${entry.segmentIndex + 1}/${entry.segmentCount}` : null;
    const targetLocation = entry.segment.departureLocation ?? entry.segment.arrivalLocation;
    entries.push({
      kind: "event",
      time: formatTransportTimeSummary(entry, "departure", tripZone),
      title: entry.transport.title,
      subtitle: [modeLabel, carrier, route, legLabel].filter(Boolean).join(" · ") || null,
      address: formatLocationLine(entry.transport.title, targetLocation),
      directionsUrl: buildShareDirectionsUrl(targetLocation, options),
      bookingRef: options.includeBookingReferences
        ? formatBookingRefs(bookingsForTransport(entry.transport.id))
        : null,
      note: options.includeNotes ? cleanText(entry.transport.notes) : null,
    });
  }

  for (const stay of stayEvents.checkIns) {
    const showZone = Boolean(stay.timeZone && stay.timeZone !== tripZone);
    const timeText =
      stay.checkInDate && stay.checkInTime
        ? `Check-in ${formatMomentInline({ date: stay.checkInDate, time: stay.checkInTime, timeZone: stay.timeZone }, false, showZone)}`
        : "Check-in";
    const nights = formatStayNights(stay.checkInDate, stay.checkOutDate);
    entries.push({
      kind: "event",
      time: timeText,
      title: stay.title,
      subtitle: nights,
      address: formatLocationLine(stay.title, stay.location),
      directionsUrl: buildShareDirectionsUrl(stay.location, options),
      bookingRef: options.includeBookingReferences
        ? formatBookingRefs(bookingsForStay(stay.id))
        : null,
      note: options.includeNotes ? cleanText(stay.notes) : null,
    });
  }

  slot.stops.forEach((stop, index) => {
    const targetLocation = stop.location ?? stop.arrivalLocation;
    entries.push({
      kind: "stop",
      number: index + 1,
      time: formatStopTimeText(slot.date, stop, tripZone),
      title: stop.title,
      address: formatLocationLine(stop.title, stop.location, stop.arrivalLocation),
      directionsUrl: buildShareDirectionsUrl(targetLocation, options),
      bookingRef: options.includeBookingReferences
        ? formatBookingRefs(bookingsForStop(stop.id), stop.bookings)
        : null,
      note: options.includeNotes ? cleanText(stop.notes) : null,
    });
  });

  return entries;
}

function formatDayHeading(slot: TripDaySlot, fallbackIndex: number): string {
  const longDate = formatLocalDateLong(slot.date);
  const dayPrefix = slot.dayNumber != null ? `Day ${slot.dayNumber}` : `Day ${fallbackIndex + 1}`;
  const title = cleanText(slot.title);
  return title ? `${dayPrefix} - ${longDate}: ${title}` : `${dayPrefix} - ${longDate}`;
}

function renderEntryLines(entry: DayShareEntry, format: ItineraryShareFormat): string[] {
  const lines: string[] = [];
  const headlinePrefix =
    entry.kind === "stop" && entry.number != null ? `${entry.number}. ` : "- ";
  const titleText =
    format === "whatsapp"
      ? `*${entry.title}*`
      : format === "markdown"
        ? `**${entry.title}**`
        : entry.title;

  if (entry.time) {
    lines.push(`${headlinePrefix}${entry.time} - ${titleText}`);
  } else {
    lines.push(`${headlinePrefix}${titleText}`);
  }

  const indent = "   ";
  if (entry.subtitle) {
    lines.push(`${indent}${entry.subtitle}`);
  }
  if (entry.address) {
    lines.push(`${indent}${entry.address}`);
  }
  if (entry.directionsUrl) {
    if (format === "markdown") {
      lines.push(`${indent}[Directions](${entry.directionsUrl})`);
    } else {
      lines.push(`${indent}Directions: ${entry.directionsUrl}`);
    }
  }
  if (entry.bookingRef) {
    lines.push(`${indent}${entry.bookingRef}`);
  }
  if (entry.note) {
    lines.push(`${indent}Note: ${entry.note}`);
  }
  return lines;
}

export function formatItineraryShare(
  snapshot: TripSnapshot,
  daySlots: readonly TripDaySlot[],
  scope: ItineraryShareScope,
  dayDate: string | null,
  format: ItineraryShareFormat,
  options: ItineraryShareOptions = DEFAULT_ITINERARY_SHARE_OPTIONS,
): FormattedItineraryShare {
  const targetSlots =
    scope === "day" && dayDate
      ? daySlots.filter((slot) => slot.date === dayDate)
      : [...daySlots];

  const continuationsByDate = buildDayContinuations(daySlots);
  const tripTitle = snapshot.trip.title.trim() || "Trip itinerary";
  const destinationName = cleanText(snapshot.trip.destination?.name);
  const showDestination =
    Boolean(destinationName) &&
    destinationName!.toLowerCase() !== tripTitle.toLowerCase();

  const subject =
    scope === "day" && targetSlots.length === 1
      ? `${tripTitle} - ${formatDayHeading(targetSlots[0]!, daySlots.indexOf(targetSlots[0]!))}`
      : `${tripTitle} - Itinerary`;

  const filenameBase =
    scope === "day" && targetSlots.length === 1
      ? sanitizeFilename(`${tripTitle}-${targetSlots[0]!.date}`)
      : sanitizeFilename(`${tripTitle}-itinerary`);

  const blocks: string[] = [];

  // Trip header
  const headerLines: string[] = [];
  if (format === "whatsapp") {
    headerLines.push(`*${tripTitle}*`);
  } else if (format === "markdown") {
    headerLines.push(`# ${tripTitle}`);
  } else {
    headerLines.push(tripTitle);
  }
  if (showDestination) {
    headerLines.push(destinationName!);
  }
  if (options.includeNotes) {
    const tripNote = cleanText(snapshot.trip.description);
    if (tripNote) headerLines.push(tripNote);
  }
  blocks.push(headerLines.join("\n"));

  let totalItems = 0;

  if (targetSlots.length === 0) {
    blocks.push("No planned days yet.");
  } else {
    for (const slot of targetSlots) {
      const slotIndex = Math.max(0, daySlots.indexOf(slot));
      const heading = formatDayHeading(slot, slotIndex);
      const dayLines: string[] = [];
      if (format === "whatsapp") {
        dayLines.push(`*${heading}*`);
      } else if (format === "markdown") {
        dayLines.push(`## ${heading}`);
      } else {
        dayLines.push(heading);
      }

      if (options.includeNotes) {
        const dayNote = cleanText(slot.notes);
        if (dayNote) dayLines.push(dayNote);
      }

      const entries = collectDayEntries(
        snapshot,
        slot,
        continuationsByDate.get(slot.date) ?? [],
        options,
      );
      totalItems += entries.length;

      if (entries.length === 0) {
        dayLines.push("No stops planned for this day.");
      } else {
        const rendered = entries.map((entry) => renderEntryLines(entry, format).join("\n"));
        dayLines.push(rendered.join("\n\n"));
      }

      blocks.push(dayLines.join("\n\n"));
    }
  }

  return {
    subject,
    text: blocks.join("\n\n"),
    filenameBase,
    dayCount: targetSlots.length,
    itemCount: totalItems,
  };
}

export function buildWhatsAppShareUrl(text: string): string {
  return `https://wa.me/?text=${encodeURIComponent(text)}`;
}

export function buildGmailShareUrl(subject: string, body: string): string {
  const params = new URLSearchParams({
    view: "cm",
    fs: "1",
    su: subject,
    body,
  });
  return `https://mail.google.com/mail/?${params.toString()}`;
}

export function buildMailtoShareUrl(subject: string, body: string): string {
  return `mailto:?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(body)}`;
}

export function buildTelegramShareUrl(text: string): string {
  return `https://t.me/share/url?url=&text=${encodeURIComponent(text)}`;
}

function escapeIcsText(value: string): string {
  return value
    .replace(/\\/g, "\\\\")
    .replace(/\r\n|\r|\n/g, "\\n")
    .replace(/;/g, "\\;")
    .replace(/,/g, "\\,");
}

function formatIcsDate(isoDate: string): string | null {
  const parts = parseIsoDateParts(isoDate);
  if (!parts) return null;
  const y = String(parts.year).padStart(4, "0");
  const m = String(parts.month).padStart(2, "0");
  const d = String(parts.day).padStart(2, "0");
  return `${y}${m}${d}`;
}

function formatIcsDateTime(isoDate: string, isoTime: string): string | null {
  const datePart = formatIcsDate(isoDate);
  const match = /^(\d{2}):(\d{2})$/.exec(isoTime.trim());
  if (!datePart || !match) return null;
  return `${datePart}T${match[1]}${match[2]}00`;
}

function addMinutesToWallClock(
  isoDate: string,
  isoTime: string,
  minutesToAdd: number,
): { date: string; time: string } | null {
  const parts = parseIsoDateParts(isoDate);
  const match = /^(\d{2}):(\d{2})$/.exec(isoTime.trim());
  if (!parts || !match) return null;
  const totalMinutes = Number(match[1]) * 60 + Number(match[2]) + minutesToAdd;
  const dayOffset = Math.floor(totalMinutes / 1440);
  const normalizedMinutes = ((totalMinutes % 1440) + 1440) % 1440;
  const nextDate = dayOffset === 0 ? isoDate : addDaysToIsoDate(isoDate, dayOffset);
  if (!nextDate) return null;
  const hh = String(Math.floor(normalizedMinutes / 60)).padStart(2, "0");
  const mm = String(normalizedMinutes % 60).padStart(2, "0");
  return { date: nextDate, time: `${hh}:${mm}` };
}

function pushIcsProp(lines: string[], key: string, value: string): void {
  const full = `${key}:${value}`;
  // Fold lines longer than 75 octets using CRLF + single space per RFC 5545.
  if (full.length <= 75) {
    lines.push(full);
    return;
  }
  let remaining = full;
  let first = true;
  while (remaining.length > 0) {
    const limit = first ? 75 : 74;
    lines.push((first ? "" : " ") + remaining.slice(0, limit));
    remaining = remaining.slice(limit);
    first = false;
  }
}

function appendIcsEvent(
  lines: string[],
  event: {
    uid: string;
    summary: string;
    startDate: string;
    startTime?: string | null;
    startZone?: string | null;
    endDate?: string | null;
    endTime?: string | null;
    endZone?: string | null;
    durationMinutes?: number | null;
    location?: string | null;
    url?: string | null;
    description?: string | null;
  },
  dtStamp: string,
): void {
  const startDateIcs = formatIcsDate(event.startDate);
  if (!startDateIcs) return;

  lines.push("BEGIN:VEVENT");
  pushIcsProp(lines, "UID", `${event.uid}@illuc`);
  pushIcsProp(lines, "DTSTAMP", dtStamp);

  if (event.startTime) {
    const dtStart = formatIcsDateTime(event.startDate, event.startTime);
    if (!dtStart) {
      lines.pop();
      lines.pop();
      lines.pop();
      return;
    }
    const startTz = event.startZone && isValidIanaTimeZone(event.startZone) ? event.startZone : null;
    pushIcsProp(lines, startTz ? `DTSTART;TZID=${startTz}` : "DTSTART", dtStart);

    let endDate = event.endDate ?? event.startDate;
    let endTime = event.endTime ?? null;
    if (!endTime) {
      const shifted = addMinutesToWallClock(
        event.startDate,
        event.startTime,
        event.durationMinutes && event.durationMinutes > 0 ? event.durationMinutes : 60,
      );
      if (shifted) {
        endDate = shifted.date;
        endTime = shifted.time;
      }
    }
    const dtEnd = endTime ? formatIcsDateTime(endDate, endTime) : null;
    if (dtEnd) {
      const endTz =
        event.endZone && isValidIanaTimeZone(event.endZone)
          ? event.endZone
          : startTz;
      pushIcsProp(lines, endTz ? `DTEND;TZID=${endTz}` : "DTEND", dtEnd);
    }
  } else {
    pushIcsProp(lines, "DTSTART;VALUE=DATE", startDateIcs);
    const nextDay = addDaysToIsoDate(event.endDate ?? event.startDate, 1);
    const endDateIcs = nextDay ? formatIcsDate(nextDay) : null;
    if (endDateIcs) {
      pushIcsProp(lines, "DTEND;VALUE=DATE", endDateIcs);
    }
  }

  pushIcsProp(lines, "SUMMARY", escapeIcsText(event.summary));
  if (event.location) {
    pushIcsProp(lines, "LOCATION", escapeIcsText(event.location));
  }
  if (event.url) {
    pushIcsProp(lines, "URL", event.url);
  }
  if (event.description) {
    pushIcsProp(lines, "DESCRIPTION", escapeIcsText(event.description));
  }
  lines.push("END:VEVENT");
}

function buildIcsDescription(
  parts: Array<string | null | undefined>,
): string | null {
  const cleaned = parts.map((p) => cleanText(p)).filter(Boolean) as string[];
  return cleaned.length > 0 ? cleaned.join("\n") : null;
}

export function buildItineraryIcs(
  snapshot: TripSnapshot,
  daySlots: readonly TripDaySlot[],
  scope: ItineraryShareScope,
  dayDate: string | null,
  options: ItineraryShareOptions = DEFAULT_ITINERARY_SHARE_OPTIONS,
  now: Date = new Date(),
): string {
  const targetSlots =
    scope === "day" && dayDate
      ? daySlots.filter((slot) => slot.date === dayDate)
      : [...daySlots];
  const targetDates = new Set(targetSlots.map((slot) => slot.date));
  const tripZone = snapshot.trip.homeTimeZone;
  const tripBookings = snapshot.bookings ?? [];

  const dtStamp = now
    .toISOString()
    .replace(/[-:]/g, "")
    .replace(/\.\d{3}Z$/, "Z");

  const lines: string[] = [
    "BEGIN:VCALENDAR",
    "VERSION:2.0",
    "PRODID:-//Illuc//Itinerary//EN",
    "CALSCALE:GREGORIAN",
  ];
  pushIcsProp(lines, "X-WR-CALNAME", escapeIcsText(snapshot.trip.title.trim() || "Illuc Itinerary"));

  const bookingsForStop = (stopId: string) =>
    tripBookings.filter((b) => (b.stopIds ?? []).includes(stopId));
  const bookingsForStay = (stayId: string) =>
    tripBookings.filter((b) => (b.stayIds ?? []).includes(stayId));
  const bookingsForTransport = (transportId: string) =>
    tripBookings.filter((b) => (b.transportIds ?? []).includes(transportId));

  // Visible transport segments matching target dates
  for (const transport of (snapshot.transports ?? []) as TripTransport[]) {
    if (!transport.showOnItinerary) continue;
    for (const seg of transport.segments) {
      const startDate = seg.departureDate ?? seg.arrivalDate;
      if (!startDate || (!targetDates.has(startDate) && (!seg.arrivalDate || !targetDates.has(seg.arrivalDate)))) {
        continue;
      }
      const targetLoc = seg.departureLocation ?? seg.arrivalLocation;
      const dirUrl = buildShareDirectionsUrl(targetLoc, options);
      const ref = options.includeBookingReferences
        ? formatBookingRefs(bookingsForTransport(transport.id))
        : null;
      appendIcsEvent(
        lines,
        {
          uid: `transport-${seg.id}`,
          summary: transport.title,
          startDate,
          startTime: seg.departureTime ?? seg.arrivalTime,
          startZone: seg.departureTimeZone ?? seg.arrivalTimeZone ?? tripZone,
          endDate: seg.arrivalDate ?? startDate,
          endTime: seg.arrivalTime,
          endZone: seg.arrivalTimeZone ?? seg.departureTimeZone ?? tripZone,
          location: formatLocationLine(transport.title, targetLoc),
          url: dirUrl,
          description: buildIcsDescription([
            dirUrl ? `Directions: ${dirUrl}` : null,
            ref,
            options.includeNotes ? transport.notes : null,
          ]),
        },
        dtStamp,
      );
    }
  }

  // Stay check-in / check-out events on target dates
  for (const stay of (snapshot.stays ?? []) as TripStay[]) {
    const dirUrl = buildShareDirectionsUrl(stay.location, options);
    const ref = options.includeBookingReferences
      ? formatBookingRefs(bookingsForStay(stay.id))
      : null;
    if (stay.checkInDate && targetDates.has(stay.checkInDate)) {
      appendIcsEvent(
        lines,
        {
          uid: `stay-checkin-${stay.id}`,
          summary: `Check-in: ${stay.title}`,
          startDate: stay.checkInDate,
          startTime: stay.checkInTime,
          startZone: stay.timeZone ?? tripZone,
          durationMinutes: 30,
          location: formatLocationLine(stay.title, stay.location),
          url: dirUrl,
          description: buildIcsDescription([
            dirUrl ? `Directions: ${dirUrl}` : null,
            ref,
            options.includeNotes ? stay.notes : null,
          ]),
        },
        dtStamp,
      );
    }
    if (
      stay.checkOutDate &&
      targetDates.has(stay.checkOutDate) &&
      stay.checkOutDate !== stay.checkInDate
    ) {
      appendIcsEvent(
        lines,
        {
          uid: `stay-checkout-${stay.id}`,
          summary: `Check-out: ${stay.title}`,
          startDate: stay.checkOutDate,
          startTime: stay.checkOutTime,
          startZone: stay.timeZone ?? tripZone,
          durationMinutes: 30,
          location: formatLocationLine(stay.title, stay.location),
          url: dirUrl,
          description: buildIcsDescription([
            dirUrl ? `Directions: ${dirUrl}` : null,
            ref,
            options.includeNotes ? stay.notes : null,
          ]),
        },
        dtStamp,
      );
    }
  }

  // Stops on target dates
  for (const slot of targetSlots) {
    for (const stop of slot.stops) {
      const targetLoc = stop.location ?? stop.arrivalLocation;
      const dirUrl = buildShareDirectionsUrl(targetLoc, options);
      const ref = options.includeBookingReferences
        ? formatBookingRefs(bookingsForStop(stop.id), stop.bookings)
        : null;
      appendIcsEvent(
        lines,
        {
          uid: `stop-${stop.id}`,
          summary: stop.title,
          startDate: stop.start?.date ?? slot.date,
          startTime: stop.start?.time ?? null,
          startZone: stop.start?.timeZone ?? tripZone,
          endDate: stop.end?.date ?? stop.start?.date ?? slot.date,
          endTime: stop.end?.time ?? null,
          endZone: stop.end?.timeZone ?? stop.start?.timeZone ?? tripZone,
          durationMinutes: stop.durationMinutes ?? null,
          location: formatLocationLine(stop.title, stop.location, stop.arrivalLocation),
          url: dirUrl,
          description: buildIcsDescription([
            dirUrl ? `Directions: ${dirUrl}` : null,
            ref,
            options.includeNotes ? stop.notes : null,
          ]),
        },
        dtStamp,
      );
    }
  }

  lines.push("END:VCALENDAR");
  return `${lines.join("\r\n")}\r\n`;
}

export function downloadTextFile(
  filename: string,
  content: string,
  mimeType: string,
): void {
  if (typeof document === "undefined" || typeof URL === "undefined") return;
  const blob = new Blob([content], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = filename;
  anchor.style.display = "none";
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}
