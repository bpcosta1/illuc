import { buildBookingTimelineEvents } from "./bookingsTimeline";
import { describe, expect, it } from "vitest";
import type { ItineraryStop, Ticket, TripBooking, TripSnapshot } from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import {
  buildStopIndex,
  detectScheduleDiscrepancies,
  matchesBookingsFilter,
  MAX_TICKET_FILE_BYTES,
  normalizeDisplayBookings,
  pickRelevantTickets,
  readAndValidateTicketFile,
  resolveBookings,
  sanitizeHttpUrl,
  validateBookingMoments,
  validateHttpUrlInput,
} from "./bookingsModel";

function makeStop(overrides: Partial<ItineraryStop> = {}): ItineraryStop {
  return {
    id: "stop-1",
    tripId: "trip-1",
    dayDate: "2027-05-15",
    position: 0,
    category: "activity",
    title: "Palácio da Bolsa",
    start: { date: "2027-05-15", time: "12:30", timeZone: "Europe/Lisbon" },
    bookings: [],
    createdAt: "2027-01-01T10:00:00Z",
    updatedAt: "2027-01-01T10:00:00Z",
    ...overrides,
  };
}

function makeSnapshot(bookings?: TripBooking[], stops: ItineraryStop[] = []): TripSnapshot {
  return {
    trip: {
      id: "trip-1",
      title: "Porto",
      homeTimeZone: "Europe/Lisbon",
      startDate: "2027-05-14",
      endDate: "2027-05-18",
      revision: 3,
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
      role: "owner",
      memberCount: 2,
    },
    days: [{ date: "2027-05-15", stops }],
    ...(bookings !== undefined ? { bookings } : {}),
    snapshotVersion: 1,
    generatedAt: "2027-01-01T10:00:00Z",
  };
}

describe("bookingsModel", () => {
  it("uses snapshot.bookings when defined and falls back to stop.bookings only when omitted", () => {
    const legacyStop = makeStop({
      bookings: [
        {
          id: "ref-1",
          provider: "TAP",
          referenceCode: "ABC123",
          url: "https://example.com/tap",
        },
      ],
    });
    const daySlots: TripDaySlot[] = [
      { date: "2027-05-15", stops: [legacyStop], dayNumber: 2, isOutsideTripRange: false },
    ];

    // Snapshot with empty bookings array does NOT fall back to legacy mode.
    const modernEmpty = normalizeDisplayBookings(daySlots, makeSnapshot([], [legacyStop]));
    expect(modernEmpty.isLegacyMode).toBe(false);
    expect(modernEmpty.bookings).toEqual([]);

    // Snapshot without bookings field uses legacy fallback.
    const legacy = normalizeDisplayBookings(daySlots, makeSnapshot(undefined, [legacyStop]));
    expect(legacy.isLegacyMode).toBe(true);
    expect(legacy.bookings).toHaveLength(1);
    expect(legacy.bookings[0]!.referenceCode).toBe("ABC123");
    expect(legacy.bookings[0]!.isLegacy).toBe(true);
  });

  it("buckets bookings into today, upcoming, unscheduled, and past and sorts chronologically", () => {
    const bookings: TripBooking[] = [
      { id: "b-unsched", title: "Museum Pass", category: "activity", stopIds: [] },
      {
        id: "b-past",
        title: "Old Train",
        category: "transport",
        stopIds: [],
        start: { date: "2027-05-10", time: "09:00" },
      },
      {
        id: "b-upcoming",
        title: "Flight Home",
        category: "transport",
        stopIds: [],
        start: { date: "2027-05-18", time: "18:25" },
      },
      {
        id: "b-today",
        title: "Palácio da Bolsa",
        category: "activity",
        stopIds: [],
        start: { date: "2027-05-15", time: "12:30" },
      },
    ];

    const normalized = normalizeDisplayBookings([], makeSnapshot(bookings));
    const resolved = resolveBookings(normalized.bookings, new Map(), [], "2027-05-15");

    const byId = new Map(resolved.map((entry) => [entry.booking.id, entry.bucket]));
    expect(byId.get("b-past")).toBe("past");
    expect(byId.get("b-today")).toBe("today");
    expect(byId.get("b-upcoming")).toBe("upcoming");
    expect(byId.get("b-unsched")).toBe("unscheduled");
    expect(resolved.map((entry) => entry.booking.id)).toEqual([
      "b-past",
      "b-today",
      "b-upcoming",
      "b-unsched",
    ]);
  });

  it("detects confirmed time discrepancies for single and multi-stop bookings", () => {
    const outbound = makeStop({
      id: "s-out",
      dayDate: "2027-05-14",
      title: "Outbound Flight",
      category: "flight",
      start: { date: "2027-05-14", time: "10:00", timeZone: "Europe/Lisbon" },
    });
    const inbound = makeStop({
      id: "s-in",
      dayDate: "2027-05-18",
      title: "Return Flight",
      category: "flight",
      start: { date: "2027-05-18", time: "18:00", timeZone: "Europe/Lisbon" },
      end: { date: "2027-05-18", time: "21:30", timeZone: "Europe/Paris" },
    });
    const stopIndex = buildStopIndex([
      { date: "2027-05-14", stops: [outbound], dayNumber: 1, isOutsideTripRange: false },
      { date: "2027-05-18", stops: [inbound], dayNumber: 5, isOutsideTripRange: false },
    ]);

    const booking: TripBooking = {
      id: "b-ret",
      title: "TAP Roundtrip",
      category: "transport",
      stopIds: ["s-out", "s-in"],
      start: { date: "2027-05-14", time: "08:30", timeZone: "Europe/Lisbon" },
      end: { date: "2027-05-18", time: "21:30", timeZone: "Europe/Paris" },
    };

    const normalized = normalizeDisplayBookings([], makeSnapshot([booking]));
    const discrepancies = detectScheduleDiscrepancies(
      normalized.bookings[0]!,
      [stopIndex.get("s-out")!, stopIndex.get("s-in")!],
    );
    expect(discrepancies).toHaveLength(1);
    expect(discrepancies[0]!.stop.id).toBe("s-out");
  });

  it("filters by Mine using holders and unassigned accessible tickets and picks next relevant ticket", () => {
    const ana = "user-ana";
    const joao = "user-joao";
    const bookings: TripBooking[] = [
      {
        id: "b-past",
        title: "Yesterday Museum",
        category: "activity",
        stopIds: [],
        start: { date: "2027-05-14", time: "10:00" },
      },
      {
        id: "b-joao-only",
        title: "Joao Surf Lesson",
        category: "activity",
        stopIds: [],
        start: { date: "2027-05-15", time: "09:00" },
      },
      {
        id: "b-ana",
        title: "Palácio da Bolsa",
        category: "activity",
        stopIds: [],
        start: { date: "2027-05-15", time: "12:30" },
      },
      {
        id: "b-stay",
        title: "Porto River",
        category: "stay",
        stopIds: [],
        start: { date: "2027-05-15", time: "15:00" },
      },
      {
        id: "b-flight",
        title: "Lisbon to Paris",
        category: "transport",
        stopIds: [],
        start: { date: "2027-05-18", time: "18:25" },
      },
    ];
    const tickets: Ticket[] = [
      {
        id: "t-past",
        bookingId: "b-past",
        uploaderId: ana,
        label: "Past pass",
        holderIds: [ana],
        recipientIds: [ana],
        mediaType: "application/pdf",
      },
      {
        id: "t-joao",
        bookingId: "b-joao-only",
        uploaderId: ana,
        label: "Surf pass",
        holderIds: [joao],
        recipientIds: [joao],
        mediaType: "application/pdf",
      },
      {
        id: "t-ana",
        bookingId: "b-ana",
        uploaderId: ana,
        label: "Admission",
        holderIds: [ana],
        recipientIds: [ana],
        mediaType: "application/pdf",
      },
    ];

    const normalized = normalizeDisplayBookings([], makeSnapshot(bookings));
    const resolved = resolveBookings(normalized.bookings, new Map(), tickets, "2027-05-15");

    const mineIds = resolved
      .filter((entry) => matchesBookingsFilter(entry, "mine", ana))
      .map((entry) => entry.booking.id);
    expect(mineIds).toEqual(["b-past", "b-ana"]);

    expect(
      resolved.filter((e) => matchesBookingsFilter(e, "transport", ana)).map((e) => e.booking.id),
    ).toEqual(["b-flight"]);
    expect(
      resolved.filter((e) => matchesBookingsFilter(e, "stays", ana)).map((e) => e.booking.id),
    ).toEqual(["b-stay"]);

    const next = pickRelevantTickets(resolved, ana, Date.parse("2027-05-15T00:00:00Z"), "UTC")[0];
    expect(next?.ticket.id).toBe("t-ana");
    expect(next?.resolved.booking.id).toBe("b-ana");
  });

  it("selects outbound, visit and return passes by local instant and preserves ambiguous choices", () => {
    const event = (id: string, date: string) => makeStop({
      id, title: id, dayDate: date, start: { date, time: "10:00", timeZone: "Europe/Lisbon" },
    });
    const outbound = event("out", "2027-05-14");
    const visit = event("tour", "2027-05-15");
    const returning = event("return", "2027-05-18");
    const snapshot = makeSnapshot([
      { id: "flight", title: "Round trip", category: "transport", stopIds: [outbound.id, returning.id] },
      { id: "museum", title: "Museum", category: "activity", stopIds: [visit.id] },
    ], [outbound, visit, returning]);
    const pass = (id: string, bookingId: string, extra: Partial<Ticket> = {}): Ticket => ({
      id, bookingId, label: id, uploaderId: "joao", holderIds: ["ana"], recipientIds: ["ana"],
      mediaType: "application/pdf", ...extra,
    });
    const entries = resolveBookings(normalizeDisplayBookings([], snapshot).bookings, buildStopIndex([], snapshot), [
      pass("companion", "flight", { stopId: outbound.id, holderIds: ["joao"] }),
      pass("restricted", "flight", { stopId: outbound.id, recipientIds: [] }),
      pass("legacy", "flight"),
      pass("outbound", "flight", { stopId: outbound.id, validUntil: "2027-05-14T09:00:00Z" }),
      pass("visit", "museum", { stopId: visit.id }),
      pass("return-file", "flight", { stopId: returning.id, validFrom: "2027-05-17T09:00:00Z" }),
      pass("issuer", "flight", { stopId: returning.id, validFrom: "2027-05-17T09:00:00Z", mediaType: undefined, url: "https://issuer.example/pass" }),
    ], "2027-05-14");
    const choose = (now: string, stopId?: string) =>
      pickRelevantTickets(entries, "ana", Date.parse(now), "Europe/Lisbon", stopId).map(({ ticket }) => ticket.id);

    expect(choose("2027-05-14T08:00:00Z")).toEqual(["outbound"]);
    expect(choose("2027-05-15T08:00:00Z")).toEqual(["visit"]);
    expect(choose("2027-05-18T08:00:00Z", "return")).toEqual(["return-file", "issuer"]);
    expect(choose("2027-05-18T08:00:00Z", "out")).toEqual([]);
  });

  it("validates ticket files for allowed MIME types, magic bytes, empty files, and 8 MiB limit", async () => {
    const pdfFile = new File(["%PDF-1.7 sample"], "boarding.pdf", { type: "application/pdf" });
    const okPdf = await readAndValidateTicketFile(pdfFile);
    expect(okPdf.ok).toBe(true);
    if (okPdf.ok) {
      expect(okPdf.mediaType).toBe("application/pdf");
      expect(atob(okPdf.contentBase64)).toBe("%PDF-1.7 sample");
    }

    // PNG detected from magic bytes when MIME type is omitted.
    const pngBytes = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00]);
    const unnamedPng = new File([pngBytes], "ticket", { type: "" });
    const okPng = await readAndValidateTicketFile(unnamedPng);
    expect(okPng.ok).toBe(true);
    if (okPng.ok) {
      expect(okPng.mediaType).toBe("image/png");
    }

    const htmlFile = new File(["<script>alert(1)</script>"], "evil.html", { type: "text/html" });
    const badType = await readAndValidateTicketFile(htmlFile);
    expect(badType.ok).toBe(false);

    const emptyFile = new File([], "empty.pdf", { type: "application/pdf" });
    const badEmpty = await readAndValidateTicketFile(emptyFile);
    expect(badEmpty.ok).toBe(false);

    const hugeFile = new File([new Uint8Array(MAX_TICKET_FILE_BYTES + 1)], "huge.pdf", {
      type: "application/pdf",
    });
    const badSize = await readAndValidateTicketFile(hugeFile);
    expect(badSize.ok).toBe(false);
  });

  it("sanitizes URLs and validates moment ranges", () => {
    expect(sanitizeHttpUrl("https://issuer.example/pass/1")).toBe("https://issuer.example/pass/1");
    expect(sanitizeHttpUrl("https://user:pass@issuer.example/pass/1")).toBeNull();
    expect(sanitizeHttpUrl("javascript:alert(1)")).toBeNull();
    expect(validateHttpUrlInput("data:text/html,hi").ok).toBe(false);

    expect(
      validateBookingMoments(
        { date: "2027-05-15", time: "14:00", timeZone: "Europe/Lisbon" },
        { date: "2027-05-15", time: "12:00", timeZone: "Europe/Lisbon" },
      ),
    ).toBeTruthy();

    expect(
      validateBookingMoments(
        { date: "2027-05-15", time: "14:00", timeZone: "Europe/Lisbon" },
        { date: "2027-05-15", time: "16:00", timeZone: "Europe/Lisbon" },
      ),
    ).toBeNull();
  });
});

it("lists unlinked stays and hidden transport legs once, including after attaching a confirmation", () => {
  const snapshot = makeSnapshot([]);
  const common = { tripId: "trip-1", createdAt: "", updatedAt: "" };
  snapshot.stays = [{
    ...common, id: "stay", title: "Hotel", tentative: false, needsReview: false,
    checkInDate: "2027-05-15", checkOutDate: "2027-05-18",
  }];
  snapshot.transports = [{
    ...common, id: "flights", title: "London return", mode: "plane", showOnItinerary: false,
    segments: [
      { id: "out", position: 0, departureDate: "2027-05-14", departureTime: "23:00",
        departureTimeZone: "Europe/London", arrivalDate: "2027-05-15", arrivalTime: "06:00",
        arrivalTimeZone: "America/New_York" },
      { id: "back", position: 1, departureDate: "2027-05-18" },
    ],
  }];
  const events = () => {
    const { bookings } = normalizeDisplayBookings([], snapshot);
    const resolved = resolveBookings(bookings, new Map(), [], "2027-05-16", snapshot.stays, snapshot.transports);
    return buildBookingTimelineEvents(resolved, "2027-05-16");
  };
  const rows = events();
  expect(rows.map((row) => row.segment?.id ?? row.stay?.id)).toEqual(["out", "stay", "back"]);
  expect(rows.map((row) => row.bucket)).toEqual(["past", "today", "upcoming"]);
  expect(rows[0]?.scheduleLine).toMatch(/23:00.*06:00/);
  snapshot.bookings = [{
    ...common, id: "confirmation", title: "Round trip", category: "transport",
    stopIds: [], transportIds: ["flights"],
  }];
  expect(events().map((row) => row.resolved.booking.id)).toEqual(["confirmation", "stay:stay", "confirmation"]);
});
