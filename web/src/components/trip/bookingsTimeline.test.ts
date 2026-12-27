import { describe, expect, it, vi } from "vitest";
import type { ItineraryStop, Ticket, TripBooking } from "../../api/types";
import {
  BOOKING_ADD_OPTIONS,
  dispatchBookingAddAction,
  type BookingAddHandlers,
} from "./bookingsEntryPoints";
import {
  buildBookingTimelineEvents,
  findInlineNextPassEventId,
  shouldOfferMineFilter,
} from "./bookingsTimeline";
import { buildStopIndex, normalizeDisplayBookings, resolveBookings } from "./bookingsModel";

const outboundStop: ItineraryStop = {
  id: "stop-out",
  tripId: "trip-1",
  dayDate: "2027-05-14",
  position: 0,
  category: "flight",
  title: "Paris to Porto",
  start: { date: "2027-05-14", time: "09:15", timeZone: "Europe/Paris" },
  end: { date: "2027-05-14", time: "10:40", timeZone: "Europe/Lisbon" },
  bookings: [],
  createdAt: "2027-01-01T10:00:00Z",
  updatedAt: "2027-01-01T10:00:00Z",
};

const returnStop: ItineraryStop = {
  id: "stop-ret",
  tripId: "trip-1",
  dayDate: "2027-05-18",
  position: 0,
  category: "flight",
  title: "Porto to Paris",
  start: { date: "2027-05-18", time: "18:25", timeZone: "Europe/Lisbon" },
  end: { date: "2027-05-18", time: "21:45", timeZone: "Europe/Paris" },
  bookings: [],
  createdAt: "2027-01-01T10:00:00Z",
  updatedAt: "2027-01-01T10:00:00Z",
};

const roundTripBooking: TripBooking = {
  id: "bk-rt",
  title: "TAP Roundtrip",
  category: "flight",
  stopIds: ["stop-out", "stop-ret"],
  provider: "TAP Air Portugal",
  referenceCode: "TAP-999",
};

const stayBooking: TripBooking = {
  id: "bk-stay",
  title: "Porto River",
  category: "lodging",
  stopIds: [],
  provider: "Ribeira",
  referenceCode: "HTL-2027",
  start: { date: "2027-05-14", time: "15:00", timeZone: "Europe/Lisbon" },
  end: { date: "2027-05-18", time: "11:00", timeZone: "Europe/Lisbon" },
};

const today = "2027-05-01";
const slots = [outboundStop, returnStop].map((stop, index) => ({
  date: stop.dayDate,
  stops: [stop],
  dayNumber: index + 1,
  isOutsideTripRange: false,
}));

function resolveFixture(bookings: TripBooking[], tickets: Ticket[] = []) {
  const display = normalizeDisplayBookings(slots, {
    trip: {
      id: "trip-1", title: "Porto", homeTimeZone: "Europe/Lisbon", revision: 1,
      createdAt: outboundStop.createdAt, updatedAt: outboundStop.updatedAt,
      role: "owner", memberCount: 1,
    },
    days: slots,
    bookings,
    snapshotVersion: 1,
    generatedAt: outboundStop.createdAt,
  });
  return resolveBookings(display.bookings, buildStopIndex(slots), tickets, today);
}

const returnTicket: Ticket = {
  id: "tk-ret",
  bookingId: "bk-rt",
  uploaderId: "u-1",
  label: "Return boarding pass",
  holderIds: ["u-1"],
  recipientIds: ["u-1"],
  stopId: "stop-ret",
  mediaType: "application/pdf",
  sizeBytes: 1024,
};

describe("bookingsTimeline and bookingsEntryPoints", () => {
  it("expands a confirmation into chronological outbound and return events", () => {
    const resolved = resolveFixture([roundTripBooking, stayBooking]);
    const events = buildBookingTimelineEvents(resolved, today, "Europe/Lisbon");

    expect(events.map((event) => [event.eventId, event.bucket, event.legLabel, event.title])).toEqual([
      ["bk-rt:stop-out", "upcoming", "Outbound", "Paris to Porto"],
      ["bk-stay", "upcoming", null, "Porto River"],
      ["bk-rt:stop-ret", "upcoming", "Return", "Porto to Paris"],
    ]);
    expect(events[0]!.scheduleLine).toMatch(/09:15 GMT\+2.*10:40 GMT\+1/);
    expect(events[2]!.scheduleLine).toMatch(/18:25 GMT\+1.*21:45 GMT\+2/);
  });

  it("attaches inline next pass once on the matching leg", () => {
    const resolved = resolveFixture([roundTripBooking], [returnTicket]);
    const events = buildBookingTimelineEvents(resolved, today, "Europe/Lisbon");
    const eventId = findInlineNextPassEventId(events, [
      { resolved: resolved[0]!, ticket: returnTicket, stop: returnStop },
    ]);
    expect(eventId).toBe("bk-rt:stop-ret");
  });

  it("shows Mine only when it can distinguish bookings or travelers", () => {
    const solo = resolveFixture([roundTripBooking], [returnTicket]);
    expect(shouldOfferMineFilter(solo, "u-1", 1)).toBe(false);
    expect(shouldOfferMineFilter(solo, "u-1", 2)).toBe(false);
    const shared = resolveFixture([roundTripBooking], [{ ...returnTicket, holderIds: ["u-2"] }]);
    expect(shouldOfferMineFilter(shared, "u-1", 2)).toBe(true);
    const mixed = resolveFixture([roundTripBooking, stayBooking], [returnTicket]);
    expect(shouldOfferMineFilter(mixed, "u-1", 1)).toBe(true);
  });

  it("dispatches unified Add options through the record editor entry points", () => {
    expect(BOOKING_ADD_OPTIONS.map((option) => option.kind)).toEqual([
      "reservation",
      "stay",
      "transportation",
      "file_link",
    ]);

    const openReservationForm = vi.fn();
    const openStayEditor = vi.fn();
    const openTransportationEditor = vi.fn();
    const openPassForm = vi.fn();
    const handlers: BookingAddHandlers = {
      openReservationForm,
      openStayEditor,
      openTransportationEditor,
      openPassForm,
    };

    dispatchBookingAddAction("reservation", handlers);
    dispatchBookingAddAction("stay", handlers);
    dispatchBookingAddAction("transportation", handlers);
    dispatchBookingAddAction("file_link", handlers);

    expect(openReservationForm).toHaveBeenCalledWith("activity");
    expect(openStayEditor).toHaveBeenCalledTimes(1);
    expect(openTransportationEditor).toHaveBeenCalledTimes(1);
    expect(openPassForm).toHaveBeenCalledTimes(1);
  });

  it("opens baseline lodging and flight forms when dedicated editors are unavailable", () => {
    const openReservationForm = vi.fn();
    const handlers = { openReservationForm, openPassForm: vi.fn() };
    dispatchBookingAddAction("stay", handlers);
    dispatchBookingAddAction("transportation", handlers);
    expect(openReservationForm.mock.calls).toEqual([["lodging"], ["flight"]]);
  });
});
