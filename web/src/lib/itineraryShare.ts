import type {
  ItineraryStop,
  Location,
  TripSnapshot,
} from "../api/types";
import {
  buildDayContinuations,
  diffIsoDays,
  formatDurationMs,
  formatLocalDateLong,
  formatMomentInline,
  formatStopSchedule,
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
import { buildDirectionsHandoff } from "./maps";

export type ItineraryShareScope = "day" | "trip";

export interface RedactedDayEntry {
  kind: "origin" | "event" | "stop";
  badge: string;
  number?: number;
  time: string | null;
  title: string;
  subtitle: string | null;
  address: string | null;
  directionsUrl: string | null;
}

export interface RedactedShareDay {
  date: string;
  dayNumber: number;
  longDate: string;
  title: string | null;
  stopCount: number;
  entries: RedactedDayEntry[];
}

export interface RedactedItineraryDocument {
  tripTitle: string;
  destination: string | null;
  scope: ItineraryShareScope;
  dateBadge: string;
  subject: string;
  shareMessage: string;
  filename: string;
  totalStops: number;
  days: RedactedShareDay[];
}

function cleanText(value?: string | null): string | null {
  const trimmed = value?.trim();
  return trimmed ? trimmed : null;
}

function sanitizeFilename(raw: string): string {
  const normalized = raw
    .normalize("NFKD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 60);
  return normalized || "illuc-itinerary";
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
      !titleLower.includes(name.toLowerCase()) &&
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

function buildDirectionsLink(location?: Location | null): string | null {
  if (!location) return null;
  // Always use universal Google Maps destination-only links so recipients route from their own location.
  return buildDirectionsHandoff(location, null, "walking", "google")?.url ?? null;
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
      return dur ? `${schedule.startText} · ${dur}` : schedule.startText;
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

function collectRedactedEntries(
  snapshot: TripSnapshot,
  slot: TripDaySlot,
  continuations: readonly DayContinuation[],
): RedactedDayEntry[] {
  const tripZone = snapshot.trip.homeTimeZone;
  const entries: RedactedDayEntry[] = [];

  const origin = resolveDayOrigin(snapshot, slot.date);
  if (
    origin.source !== "none" &&
    origin.source !== "override_none" &&
    origin.source !== "overnight_arrival" &&
    origin.label
  ) {
    entries.push({
      kind: "origin",
      badge: "MORNING START",
      time: null,
      title: `Starting from ${origin.label}`,
      subtitle: null,
      address: formatLocationLine(origin.label, origin.location),
      directionsUrl: buildDirectionsLink(origin.location),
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
      badge: "ARRIVAL",
      time: formatTransportTimeSummary(entry, "arrival", tripZone),
      title: entry.transport.title,
      subtitle: [modeLabel, carrier, route].filter(Boolean).join(" · ") || null,
      address: formatLocationLine(entry.transport.title, entry.segment.arrivalLocation),
      directionsUrl: buildDirectionsLink(entry.segment.arrivalLocation),
    });
  }

  for (const cont of topContinuations) {
    if (cont.kind === "arrival") {
      const timeText = cont.stop.end
        ? `Arrives ${formatMomentInline(cont.stop.end, false, Boolean(cont.stop.end.timeZone && cont.stop.end.timeZone !== tripZone))}`
        : "Arrival";
      entries.push({
        kind: "event",
        badge: "ARRIVAL",
        time: timeText,
        title: cont.stop.title,
        subtitle: null,
        address: formatLocationLine(cont.stop.title, cont.stop.arrivalLocation),
        directionsUrl: buildDirectionsLink(cont.stop.arrivalLocation),
      });
    } else if (cont.kind === "checkout") {
      const timeText = cont.stop.end
        ? formatMomentInline(cont.stop.end, false, Boolean(cont.stop.end.timeZone && cont.stop.end.timeZone !== tripZone))
        : null;
      entries.push({
        kind: "event",
        badge: "CHECK-OUT",
        time: timeText,
        title: cont.stop.title,
        subtitle: null,
        address: formatLocationLine(cont.stop.title, cont.stop.location),
        directionsUrl: buildDirectionsLink(cont.stop.location),
      });
    }
  }

  for (const stay of stayEvents.checkOuts) {
    const showZone = Boolean(stay.timeZone && stay.timeZone !== tripZone);
    const timeText =
      stay.checkOutDate && stay.checkOutTime
        ? formatMomentInline({ date: stay.checkOutDate, time: stay.checkOutTime, timeZone: stay.timeZone }, false, showZone)
        : null;
    entries.push({
      kind: "event",
      badge: "CHECK-OUT",
      time: timeText,
      title: stay.title,
      subtitle: null,
      address: formatLocationLine(stay.title, stay.location),
      directionsUrl: buildDirectionsLink(stay.location),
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
      badge: modeLabel.toUpperCase(),
      time: formatTransportTimeSummary(entry, "departure", tripZone),
      title: entry.transport.title,
      subtitle: [carrier, route, legLabel].filter(Boolean).join(" · ") || null,
      address: formatLocationLine(entry.transport.title, targetLocation),
      directionsUrl: buildDirectionsLink(targetLocation),
    });
  }

  for (const stay of stayEvents.checkIns) {
    const showZone = Boolean(stay.timeZone && stay.timeZone !== tripZone);
    const timeText =
      stay.checkInDate && stay.checkInTime
        ? formatMomentInline({ date: stay.checkInDate, time: stay.checkInTime, timeZone: stay.timeZone }, false, showZone)
        : null;
    entries.push({
      kind: "event",
      badge: "CHECK-IN",
      time: timeText,
      title: stay.title,
      subtitle: formatStayNights(stay.checkInDate, stay.checkOutDate),
      address: formatLocationLine(stay.title, stay.location),
      directionsUrl: buildDirectionsLink(stay.location),
    });
  }

  slot.stops.forEach((stop, index) => {
    const targetLocation = stop.location ?? stop.arrivalLocation;
    entries.push({
      kind: "stop",
      badge: stop.category === "food" ? "FOOD & DRINK" : "STOP",
      number: index + 1,
      time: formatStopTimeText(slot.date, stop, tripZone),
      title: stop.title,
      subtitle: null,
      address: formatLocationLine(stop.title, stop.location, stop.arrivalLocation),
      directionsUrl: buildDirectionsLink(targetLocation),
    });
  });

  return entries;
}

/**
 * Builds a privacy-redacted itinerary document ready for PDF rendering and sharing.
 * Always excludes booking references, private notes, hidden transports, and tickets.
 */
export function buildRedactedItinerary(
  snapshot: TripSnapshot,
  daySlots: readonly TripDaySlot[],
  scope: ItineraryShareScope,
  dayDate: string | null,
): RedactedItineraryDocument {
  const targetSlots =
    scope === "day" && dayDate
      ? daySlots.filter((slot) => slot.date === dayDate)
      : [...daySlots];

  const continuationsByDate = buildDayContinuations(daySlots);
  const tripTitle = snapshot.trip.title.trim() || "Trip itinerary";
  const destinationName = cleanText(snapshot.trip.destination?.name);
  const destination =
    destinationName && destinationName.toLowerCase() !== tripTitle.toLowerCase()
      ? destinationName
      : null;

  const days: RedactedShareDay[] = targetSlots.map((slot) => {
    const idx = Math.max(0, daySlots.indexOf(slot));
    const dayNumber = slot.dayNumber ?? idx + 1;
    const entries = collectRedactedEntries(
      snapshot,
      slot,
      continuationsByDate.get(slot.date) ?? [],
    );
    return {
      date: slot.date,
      dayNumber,
      longDate: formatLocalDateLong(slot.date),
      title: cleanText(slot.title),
      stopCount: slot.stops.length,
      entries,
    };
  });

  const totalStops = days.reduce((sum, day) => sum + day.stopCount, 0);

  let dateBadge = "Itinerary";
  if (days.length === 1) {
    dateBadge = days[0]!.longDate;
  } else if (days.length > 1) {
    dateBadge = `${days[0]!.longDate} - ${days[days.length - 1]!.longDate}`;
  }

  const singleDay = scope === "day" && days.length === 1 ? days[0]! : null;
  const subject = singleDay
    ? `${tripTitle} - Day ${singleDay.dayNumber} (${singleDay.longDate})`
    : `${tripTitle} - Itinerary`;

  const shareMessage = singleDay
    ? `Here is the itinerary PDF for Day ${singleDay.dayNumber} (${singleDay.longDate}) of ${tripTitle}.`
    : `Here is the itinerary PDF for ${tripTitle}.`;

  const filename = singleDay
    ? `${sanitizeFilename(`${tripTitle}-day-${singleDay.dayNumber}-${singleDay.date}`)}.pdf`
    : `${sanitizeFilename(`${tripTitle}-itinerary`)}.pdf`;

  return {
    tripTitle,
    destination,
    scope: singleDay ? "day" : "trip",
    dateBadge,
    subject,
    shareMessage,
    filename,
    totalStops,
    days,
  };
}

// ---------------------------------------------------------------------------
// Boutique Vector PDF 1.4 Generator (Zero dependencies, clickable URI links)
// ---------------------------------------------------------------------------

const PAGE_W = 595.28; // A4 width in pt
const PAGE_H = 841.89; // A4 height in pt
const MARGIN_X = 46;
const MARGIN_TOP = 46;
const MARGIN_BOTTOM = 54;
const CONTENT_W = PAGE_W - MARGIN_X * 2;

const WIN_ANSI_EXTRAS: Record<number, number> = {
  0x20ac: 0x80, // Euro
  0x201a: 0x82,
  0x0192: 0x83,
  0x201e: 0x84,
  0x2026: 0x85, // Ellipsis
  0x2020: 0x86,
  0x2021: 0x87,
  0x02c6: 0x88,
  0x2030: 0x89,
  0x0160: 0x8a,
  0x2039: 0x8b,
  0x0152: 0x8c,
  0x017d: 0x8e,
  0x2018: 0x91,
  0x2019: 0x92,
  0x201c: 0x93,
  0x201d: 0x94,
  0x2022: 0x95, // Bullet
  0x2013: 0x96, // En dash
  0x2014: 0x97, // Em dash (mapped cleanly if user data contains one)
  0x02dc: 0x98,
  0x2122: 0x99,
  0x0161: 0x9a,
  0x203a: 0x9b,
  0x0153: 0x9c,
  0x017e: 0x9e,
  0x0178: 0x9f,
};

function toWinAnsiLiteral(text: string): string {
  // Replace common arrows cleanly for Helvetica WinAnsi
  const normalized = text.replace(/\u2192/g, "->").replace(/\u2190/g, "<-");
  let out = "(";
  for (let i = 0; i < normalized.length; i += 1) {
    const code = normalized.charCodeAt(i);
    let byte: number | null = null;
    if (code >= 0x20 && code <= 0x7e) {
      byte = code;
    } else if (code >= 0xa0 && code <= 0xff) {
      byte = code;
    } else if (code in WIN_ANSI_EXTRAS) {
      byte = WIN_ANSI_EXTRAS[code]!;
    } else {
      // Strip combining marks / transliterate Latin Extended characters where possible.
      const folded = normalized[i]!.normalize("NFKD").replace(/[\u0300-\u036f]/g, "");
      if (folded.length > 0 && folded.charCodeAt(0) >= 0x20 && folded.charCodeAt(0) <= 0x7e) {
        byte = folded.charCodeAt(0);
      } else {
        byte = 0x3f; // '?'
      }
    }

    if (byte === 0x28 || byte === 0x29 || byte === 0x5c) {
      out += "\\" + String.fromCharCode(byte);
    } else if (byte >= 0x80) {
      out += "\\" + byte.toString(8).padStart(3, "0");
    } else {
      out += String.fromCharCode(byte);
    }
  }
  out += ")";
  return out;
}

function pdfUriString(uri: string): string {
  return (
    "(" +
    uri
      .replace(/\\/g, "\\\\")
      .replace(/\(/g, "\\(")
      .replace(/\)/g, "\\)") +
    ")"
  );
}

function n(value: number): string {
  return Number.isInteger(value) ? String(value) : value.toFixed(2);
}

/**
 * Conservative proportional character width estimator for Helvetica / Helvetica-Bold
 * so line wrapping and pill widths stay crisp without overlapping or clipping.
 */
function estimateTextWidth(text: string, fontSize: number, bold = false): number {
  let units = 0;
  for (let i = 0; i < text.length; i += 1) {
    const ch = text[i]!;
    if ("ilIjft.,;:|!'` ".includes(ch)) {
      units += 0.27;
    } else if ("r()[]{}-/".includes(ch)) {
      units += 0.34;
    } else if ("mwMW@%".includes(ch)) {
      units += 0.80;
    } else if (ch >= "A" && ch <= "Z") {
      units += 0.64;
    } else {
      units += 0.50;
    }
  }
  return units * fontSize * (bold ? 1.03 : 1.0);
}

function wrapText(
  text: string,
  maxWidth: number,
  fontSize: number,
  bold = false,
): string[] {
  const words = text.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return [];
  const lines: string[] = [];
  let current = words[0]!;
  for (let i = 1; i < words.length; i += 1) {
    const candidate = `${current} ${words[i]!}`;
    if (estimateTextWidth(candidate, fontSize, bold) <= maxWidth) {
      current = candidate;
    } else {
      lines.push(current);
      current = words[i]!;
    }
  }
  lines.push(current);
  return lines;
}

interface PdfLinkAnnot {
  rect: [number, number, number, number];
  uri: string;
}

interface PdfPageBuilder {
  ops: string[];
  links: PdfLinkAnnot[];
}

function rgbFill(r: number, g: number, b: number): string {
  return `${(r / 255).toFixed(3)} ${(g / 255).toFixed(3)} ${(b / 255).toFixed(3)} rg`;
}

function rgbStroke(r: number, g: number, b: number): string {
  return `${(r / 255).toFixed(3)} ${(g / 255).toFixed(3)} ${(b / 255).toFixed(3)} RG`;
}

/** Draws a rounded rectangle in top-down coordinates (topY is distance from top of page). */
function drawRoundedRect(
  ops: string[],
  x: number,
  topY: number,
  w: number,
  h: number,
  radius: number,
  fillRgb?: [number, number, number],
  strokeRgb?: [number, number, number],
  strokeWidth = 0.75,
): void {
  const r = Math.min(radius, w / 2, h / 2);
  const y = PAGE_H - topY - h; // bottom-left PDF Y
  const k = 0.5522847498 * r;

  ops.push("q");
  if (fillRgb) ops.push(rgbFill(fillRgb[0], fillRgb[1], fillRgb[2]));
  if (strokeRgb) {
    ops.push(rgbStroke(strokeRgb[0], strokeRgb[1], strokeRgb[2]));
    ops.push(`${n(strokeWidth)} w`);
  }

  ops.push(`${n(x + r)} ${n(y)} m`);
  ops.push(`${n(x + w - r)} ${n(y)} l`);
  ops.push(`${n(x + w - r + k)} ${n(y)} ${n(x + w)} ${n(y + r - k)} ${n(x + w)} ${n(y + r)} c`);
  ops.push(`${n(x + w)} ${n(y + h - r)} l`);
  ops.push(`${n(x + w)} ${n(y + h - r + k)} ${n(x + w - r + k)} ${n(y + h)} ${n(x + w - r)} ${n(y + h)} c`);
  ops.push(`${n(x + r)} ${n(y + h)} l`);
  ops.push(`${n(x + r - k)} ${n(y + h)} ${n(x)} ${n(y + h - r + k)} ${n(x)} ${n(y + h - r)} c`);
  ops.push(`${n(x)} ${n(y + r)} l`);
  ops.push(`${n(x)} ${n(y + r - k)} ${n(x + r - k)} ${n(y)} ${n(x + r)} ${n(y)} c`);
  ops.push("h");

  if (fillRgb && strokeRgb) ops.push("B");
  else if (fillRgb) ops.push("f");
  else if (strokeRgb) ops.push("S");
  ops.push("Q");
}

function drawCircle(
  ops: string[],
  cx: number,
  topCy: number,
  radius: number,
  fillRgb: [number, number, number],
): void {
  drawRoundedRect(
    ops,
    cx - radius,
    topCy - radius,
    radius * 2,
    radius * 2,
    radius,
    fillRgb,
  );
}

function drawLine(
  ops: string[],
  x1: number,
  topY1: number,
  x2: number,
  topY2: number,
  strokeRgb: [number, number, number],
  width = 0.75,
): void {
  ops.push("q");
  ops.push(rgbStroke(strokeRgb[0], strokeRgb[1], strokeRgb[2]));
  ops.push(`${n(width)} w`);
  ops.push(`${n(x1)} ${n(PAGE_H - topY1)} m ${n(x2)} ${n(PAGE_H - topY2)} l S`);
  ops.push("Q");
}

function drawText(
  ops: string[],
  text: string,
  x: number,
  topBaselineY: number,
  fontSize: number,
  color: [number, number, number],
  bold = false,
): void {
  ops.push("BT");
  ops.push(`/${bold ? "F2" : "F1"} ${n(fontSize)} Tf`);
  ops.push(rgbFill(color[0], color[1], color[2]));
  ops.push(`1 0 0 1 ${n(x)} ${n(PAGE_H - topBaselineY)} Tm`);
  ops.push(`${toWinAnsiLiteral(text)} Tj`);
  ops.push("ET");
}

/** Renders the exact folded paper-plane Illuc logo (assets/icon.svg) as vector polygons. */
function drawIllucLogoMark(ops: string[], x: number, topY: number, size: number): void {
  const s = size / 64;
  drawRoundedRect(ops, x, topY, size, size, 17 * s, [17, 17, 17]);

  const poly = (pts: ReadonlyArray<[number, number]>, rgb: [number, number, number]) => {
    ops.push("q");
    ops.push(rgbFill(rgb[0], rgb[1], rgb[2]));
    pts.forEach(([px, py], idx) => {
      const gx = x + px * s;
      const gy = PAGE_H - (topY + py * s);
      ops.push(`${n(gx)} ${n(gy)} ${idx === 0 ? "m" : "l"}`);
    });
    ops.push("h f Q");
  };

  poly([[25, 36], [51, 13], [30, 49]], [250, 250, 250]);
  poly([[10, 28], [51, 13], [25, 36]], [255, 255, 255]);
  poly([[30, 39], [51, 13], [44, 51]], [236, 236, 236]);
  poly([[30, 39], [36, 44], [30, 49]], [208, 208, 208]);
}

function addClickableLink(
  page: PdfPageBuilder,
  label: string,
  uri: string,
  x: number,
  topBaselineY: number,
  fontSize: number,
): void {
  const color: [number, number, number] = [29, 78, 216]; // Editorial cobalt blue
  drawText(page.ops, label, x, topBaselineY, fontSize, color, true);
  const w = estimateTextWidth(label, fontSize, true);
  // Subtle crisp underline
  drawLine(page.ops, x, topBaselineY + 2, x + w, topBaselineY + 2, [191, 219, 254], 0.85);
  const pdfBottom = PAGE_H - topBaselineY - 3;
  const pdfTop = PAGE_H - topBaselineY + fontSize + 1;
  page.links.push({
    rect: [x, pdfBottom, x + w + 2, pdfTop],
    uri,
  });
}

function assemblePdfBytes(pages: PdfPageBuilder[], title: string): Uint8Array {
  // Object IDs:
  // 1: Catalog
  // 2: Pages
  // 3: Helvetica (/F1)
  // 4: Helvetica-Bold (/F2)
  // 5: Info dictionary
  // Then for each page: Page obj, Content stream obj, and 0..N Link Annotation objs
  const objects: string[] = [];
  const nextId = () => objects.length + 1;

  // Reserve slots 1..5
  for (let i = 0; i < 5; i += 1) objects.push("");

  const pageIds: number[] = [];

  for (const page of pages) {
    const pageObjId = nextId();
    objects.push("");
    const contentObjId = nextId();
    const streamData = page.ops.join("\n");
    objects.push(
      `<< /Length ${streamData.length} >>\nstream\n${streamData}\nendstream`,
    );

    const annotIds: number[] = [];
    for (const link of page.links) {
      const annotId = nextId();
      const [x1, y1, x2, y2] = link.rect;
      objects.push(
        `<< /Type /Annot /Subtype /Link /Rect [${n(x1)} ${n(y1)} ${n(x2)} ${n(y2)}] /Border [0 0 0] /A << /S /URI /URI ${pdfUriString(link.uri)} >> >>`,
      );
      annotIds.push(annotId);
    }

    const annotsEntry =
      annotIds.length > 0
        ? ` /Annots [${annotIds.map((id) => `${id} 0 R`).join(" ")}]`
        : "";
    objects[pageObjId - 1] =
      `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(PAGE_W)} ${n(PAGE_H)}] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${contentObjId} 0 R${annotsEntry} >>`;
    pageIds.push(pageObjId);
  }

  objects[0] = "<< /Type /Catalog /Pages 2 0 R >>";
  objects[1] = `<< /Type /Pages /Kids [${pageIds.map((id) => `${id} 0 R`).join(" ")}] /Count ${pageIds.length} >>`;
  objects[2] = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>";
  objects[3] = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>";
  objects[4] = `<< /Title ${toWinAnsiLiteral(title)} /Creator (Illuc) /Producer (Illuc) >>`;

  // Build final ASCII-safe PDF buffer with exact byte offsets for xref.
  const chunks: string[] = ["%PDF-1.4\n%\xFF\xFF\xFF\xFF\n"];
  const encoder = new TextEncoder();
  const byteChunks: Uint8Array[] = [
    new Uint8Array([
      0x25, 0x50, 0x44, 0x46, 0x2d, 0x31, 0x2e, 0x34, 0x0a,
      0x25, 0xe2, 0xe3, 0xcf, 0xd3, 0x0a,
    ]),
  ];
  let offset = byteChunks[0]!.length;
  const offsets: number[] = [0];

  objects.forEach((body, idx) => {
    offsets.push(offset);
    const objStr = `${idx + 1} 0 obj\n${body}\nendobj\n`;
    const bytes = encoder.encode(objStr);
    byteChunks.push(bytes);
    offset += bytes.length;
  });

  const xrefOffset = offset;
  let xref = `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
  for (let i = 1; i <= objects.length; i += 1) {
    xref += `${String(offsets[i]!).padStart(10, "0")} 00000 n \n`;
  }
  const trailer = `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R /Info 5 0 R >>\nstartxref\n${xrefOffset}\n%%EOF\n`;
  byteChunks.push(encoder.encode(xref + trailer));
  void chunks;

  const totalLength = byteChunks.reduce((sum, part) => sum + part.length, 0);
  const out = new Uint8Array(totalLength);
  let pos = 0;
  for (const part of byteChunks) {
    out.set(part, pos);
    pos += part.length;
  }
  return out;
}

export function generateItineraryPdfBytes(doc: RedactedItineraryDocument): Uint8Array {
  const pages: PdfPageBuilder[] = [];
  let page: PdfPageBuilder = { ops: [], links: [] };
  pages.push(page);
  let y = MARGIN_TOP;

  const startNewPage = (continuationTitle: string) => {
    page = { ops: [], links: [] };
    pages.push(page);
    y = MARGIN_TOP;
    // Quiet running continuation header
    drawIllucLogoMark(page.ops, MARGIN_X, y - 2, 14);
    drawText(page.ops, doc.tripTitle, MARGIN_X + 20, y + 8.5, 9.5, [17, 17, 17], true);
    const rightW = estimateTextWidth(continuationTitle, 8.5, false);
    drawText(page.ops, continuationTitle, PAGE_W - MARGIN_X - rightW, y + 8.5, 8.5, [113, 113, 122], false);
    y += 20;
    drawLine(page.ops, MARGIN_X, y, PAGE_W - MARGIN_X, y, [228, 228, 231], 0.75);
    y += 18;
  };

  const ensureSpace = (neededHeight: number, continuationTitle: string) => {
    if (y + neededHeight > PAGE_H - MARGIN_BOTTOM) {
      startNewPage(continuationTitle);
    }
  };

  // --- Editorial Masthead ---
  drawIllucLogoMark(page.ops, MARGIN_X, y, 24);
  drawText(page.ops, "Illuc", MARGIN_X + 32, y + 11.5, 11.5, [17, 17, 17], true);
  drawText(page.ops, "SHARED ITINERARY", MARGIN_X + 32, y + 21.5, 7, [113, 113, 122], true);

  // Date pill on top-right
  const badgeTextW = estimateTextWidth(doc.dateBadge, 8.5, true);
  const badgeW = badgeTextW + 20;
  drawRoundedRect(page.ops, PAGE_W - MARGIN_X - badgeW, y + 2, badgeW, 20, 10, [244, 244, 245], [228, 228, 231], 0.6);
  drawText(page.ops, doc.dateBadge, PAGE_W - MARGIN_X - badgeW + 10, y + 15, 8.5, [24, 24, 27], true);

  y += 46;

  // Trip Title
  const titleLines = wrapText(doc.tripTitle, CONTENT_W, 22, true);
  for (const line of titleLines) {
    drawText(page.ops, line, MARGIN_X, y + 18, 22, [17, 17, 17], true);
    y += 26;
  }

  if (doc.destination) {
    drawText(page.ops, doc.destination, MARGIN_X, y + 11, 10.5, [82, 82, 91], false);
    y += 18;
  }

  y += 8;
  drawLine(page.ops, MARGIN_X, y, PAGE_W - MARGIN_X, y, [228, 228, 231], 0.75);
  drawLine(page.ops, MARGIN_X, y, MARGIN_X + 42, y, [17, 17, 17], 2);
  y += 22;

  if (doc.days.length === 0) {
    drawText(page.ops, "No planned days yet.", MARGIN_X, y + 12, 10.5, [113, 113, 122], false);
  }

  // --- Day Sections ---
  doc.days.forEach((day, dayIdx) => {
    const dayContLabel = `Day ${day.dayNumber} · ${day.longDate}`;
    if (dayIdx > 0) {
      y += 10;
      ensureSpace(76, dayContLabel);
      drawLine(page.ops, MARGIN_X, y, PAGE_W - MARGIN_X, y, [228, 228, 231], 0.75);
      y += 18;
    } else {
      ensureSpace(64, dayContLabel);
    }

    // Day Header Row
    const dayPillText = `DAY ${day.dayNumber}`;
    const dayPillW = estimateTextWidth(dayPillText, 7.5, true) + 16;
    drawRoundedRect(page.ops, MARGIN_X, y, dayPillW, 18, 9, [17, 17, 17]);
    drawText(page.ops, dayPillText, MARGIN_X + 8, y + 12, 7.5, [255, 255, 255], true);

    const headingText = day.title ? `${day.longDate}  ·  ${day.title}` : day.longDate;
    const stopLabel = day.stopCount === 1 ? "1 stop" : `${day.stopCount} stops`;
    const stopLabelW = estimateTextWidth(stopLabel, 8.5, false);
    const maxHeadingW = CONTENT_W - dayPillW - stopLabelW - 22;
    const headingLines = wrapText(headingText, maxHeadingW, 12.5, true);
    drawText(page.ops, headingLines[0] ?? headingText, MARGIN_X + dayPillW + 10, y + 13, 12.5, [17, 17, 17], true);
    drawText(page.ops, stopLabel, PAGE_W - MARGIN_X - stopLabelW, y + 12.5, 8.5, [113, 113, 122], false);

    y += 22;
    for (let h = 1; h < headingLines.length; h += 1) {
      drawText(page.ops, headingLines[h]!, MARGIN_X + dayPillW + 10, y + 10, 12.5, [17, 17, 17], true);
      y += 16;
    }
    y += 8;

    if (day.entries.length === 0) {
      drawRoundedRect(page.ops, MARGIN_X, y, CONTENT_W, 38, 8, [250, 250, 250], [228, 228, 231], 0.6);
      drawText(page.ops, "No stops planned for this day.", MARGIN_X + 14, y + 22, 9.5, [113, 113, 122], false);
      y += 48;
      return;
    }

    const eventEntries = day.entries.filter((item) => item.kind !== "stop");
    const stopEntries = day.entries.filter((item) => item.kind === "stop");

    // 1. Derived Event Cards (Morning start, arrivals, check-out, transport, check-in)
    for (const entry of eventEntries) {
      const innerW = CONTENT_W - 28;
      const titleLinesEvent = wrapText(entry.title, innerW, 10.5, true);
      const subLines = entry.subtitle ? wrapText(entry.subtitle, innerW, 8.8, false) : [];
      const addrLines = entry.address ? wrapText(entry.address, innerW, 8.8, false) : [];

      let cardH = 10 + 13; // top padding + kicker row
      cardH += titleLinesEvent.length * 14;
      if (subLines.length > 0) cardH += 2 + subLines.length * 12;
      if (addrLines.length > 0) cardH += 2 + addrLines.length * 12;
      if (entry.directionsUrl) cardH += 16;
      cardH += 10; // bottom padding

      ensureSpace(cardH + 10, dayContLabel);

      drawRoundedRect(page.ops, MARGIN_X, y, CONTENT_W, cardH, 8, [248, 248, 250], [228, 228, 231], 0.65);

      let cy = y + 10;
      drawText(page.ops, entry.badge, MARGIN_X + 14, cy + 8, 7.5, [82, 82, 91], true);
      if (entry.time) {
        const timeW = estimateTextWidth(entry.time, 8.5, true);
        drawText(page.ops, entry.time, MARGIN_X + CONTENT_W - 14 - timeW, cy + 8.5, 8.5, [17, 17, 17], true);
      }
      cy += 14;

      for (const line of titleLinesEvent) {
        drawText(page.ops, line, MARGIN_X + 14, cy + 10, 10.5, [17, 17, 17], true);
        cy += 14;
      }
      if (subLines.length > 0) {
        cy += 2;
        for (const line of subLines) {
          drawText(page.ops, line, MARGIN_X + 14, cy + 8.5, 8.8, [82, 82, 91], false);
          cy += 12;
        }
      }
      if (addrLines.length > 0) {
        cy += 2;
        for (const line of addrLines) {
          drawText(page.ops, line, MARGIN_X + 14, cy + 8.5, 8.8, [113, 113, 122], false);
          cy += 12;
        }
      }
      if (entry.directionsUrl) {
        cy += 4;
        addClickableLink(page, "Open in Google Maps ->", entry.directionsUrl, MARGIN_X + 14, cy + 9, 8.5);
      }

      y += cardH + 9;
    }

    if (eventEntries.length > 0 && stopEntries.length > 0) {
      y += 4;
    }

    // 2. Numbered Stop Timeline
    stopEntries.forEach((stop, idx) => {
      const pinColW = 32;
      const bodyX = MARGIN_X + pinColW;
      const bodyW = CONTENT_W - pinColW;

      const titleLinesStop = wrapText(stop.title, bodyW, 11.5, true);
      const addrLines = stop.address ? wrapText(stop.address, bodyW, 9.2, false) : [];

      let blockH = 0;
      if (stop.time) blockH += 14;
      blockH += titleLinesStop.length * 15;
      if (addrLines.length > 0) blockH += 3 + addrLines.length * 13;
      if (stop.directionsUrl) blockH += 17;
      blockH = Math.max(blockH, 24);

      const isLast = idx === stopEntries.length - 1;
      const spacingAfter = isLast ? 8 : 16;

      ensureSpace(blockH + spacingAfter, dayContLabel);

      const pinCenterX = MARGIN_X + 10;
      const pinCenterY = y + 10;

      // Vertical timeline rail connecting to next stop (if next stop fits on same page)
      if (!isLast) {
        drawLine(
          page.ops,
          pinCenterX,
          pinCenterY + 12,
          pinCenterX,
          y + blockH + spacingAfter - 2,
          [228, 228, 231],
          1.1,
        );
      }

      // Solid dark circular pin with centered white stop number
      drawCircle(page.ops, pinCenterX, pinCenterY, 10, [17, 17, 17]);
      const numStr = String(stop.number ?? idx + 1);
      const numW = estimateTextWidth(numStr, 8.8, true);
      drawText(page.ops, numStr, pinCenterX - numW / 2, pinCenterY + 3.2, 8.8, [255, 255, 255], true);

      let sy = y;
      if (stop.time) {
        drawText(page.ops, stop.time, bodyX, sy + 9.5, 9, [82, 82, 91], true);
        sy += 14;
      }
      for (const line of titleLinesStop) {
        drawText(page.ops, line, bodyX, sy + 11.5, 11.5, [17, 17, 17], true);
        sy += 15;
      }
      if (addrLines.length > 0) {
        sy += 3;
        for (const line of addrLines) {
          drawText(page.ops, line, bodyX, sy + 9, 9.2, [82, 82, 91], false);
          sy += 13;
        }
      }
      if (stop.directionsUrl) {
        sy += 4;
        addClickableLink(page, "Open in Google Maps ->", stop.directionsUrl, bodyX, sy + 9.5, 8.8);
      }

      y += blockH + spacingAfter;
    });
  });

  // --- Footer on every page ---
  const totalPages = pages.length;
  pages.forEach((p, idx) => {
    const footerRuleY = PAGE_H - 36;
    drawLine(p.ops, MARGIN_X, footerRuleY, PAGE_W - MARGIN_X, footerRuleY, [228, 228, 231], 0.6);
    drawText(
      p.ops,
      "Generated with Illuc  ·  Private notes, booking references and tickets excluded",
      MARGIN_X,
      PAGE_H - 22,
      7.5,
      [140, 140, 148],
      false,
    );
    const pageStr = `Page ${idx + 1} of ${totalPages}`;
    const pageW = estimateTextWidth(pageStr, 7.5, false);
    drawText(p.ops, pageStr, PAGE_W - MARGIN_X - pageW, PAGE_H - 22, 7.5, [140, 140, 148], false);
  });

  return assemblePdfBytes(pages, doc.subject);
}

export function createItineraryPdfFile(doc: RedactedItineraryDocument): File {
  const bytes = generateItineraryPdfBytes(doc);
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  return new File([copy], doc.filename, { type: "application/pdf" });
}

export function downloadItineraryPdf(doc: RedactedItineraryDocument): void {
  if (typeof document === "undefined" || typeof URL === "undefined") return;
  const bytes = generateItineraryPdfBytes(doc);
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  const blob = new Blob([copy], { type: "application/pdf" });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = doc.filename;
  anchor.style.display = "none";
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  window.setTimeout(() => URL.revokeObjectURL(url), 1500);
}

export function openItineraryPdfPreview(doc: RedactedItineraryDocument): void {
  if (typeof window === "undefined" || typeof URL === "undefined") return;
  const bytes = generateItineraryPdfBytes(doc);
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  const blob = new Blob([copy], { type: "application/pdf" });
  const url = URL.createObjectURL(blob);
  window.open(url, "_blank", "noopener,noreferrer");
  window.setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

export function buildWhatsAppShareUrl(message: string): string {
  return `https://wa.me/?text=${encodeURIComponent(message)}`;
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

export function buildTelegramShareUrl(message: string): string {
  return `https://t.me/share/url?url=&text=${encodeURIComponent(message)}`;
}
