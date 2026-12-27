import { describe, expect, it, vi } from "vitest";
import type { ItineraryStop, Ticket, TripBooking, TripMember } from "../../api/types";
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
import type { ResolvedBooking } from "./bookingsModel";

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

describe("bookingsTimeline and bookingsEntryPoints", () => {
  it("expands multi-stop confirmation into separate Outbound and Return events with local times", () => {
    const resolved: ResolvedBooking[] = [
      { booking: roundTripBooking, stops: [outboundStop, returnStop], legacy: false },
      { booking: stayBooking, stops: [], legacy: false },
    ];
    const { upcoming, past } = buildBookingTimelineEvents(
      resolved,
      "Europe/Lisbon",
      "2027-05-01",
    );

    expect(past).toHaveLength(0);
    expect(upcoming.map((e) => [e.id, e.legLabel, e.title, e.localTimeText])).toEqual([
      ["bk-rt:stop-out", "Outbound", "Paris to Porto", "09:15 - 10:40"],
      ["bk-stay", null, "Porto River", "15:00 - 11:00"],
      ["bk-rt:stop-ret", "Return", "Porto to Paris", "18:25 - 21:45"],
    ]);
    expect(upcoming[0]!.localTimeZone).toBe("Paris -> Lisbon");
    expect(upcoming[2]!.localTimeZone).toBe("Lisbon -> Paris");
  });

  it("attaches inline next pass once on the matching leg", () => {
    const resolved: ResolvedBooking[] = [
      { booking: roundTripBooking, stops: [outboundStop, returnStop], legacy: false },
    ];
    const { upcoming } = buildBookingTimelineEvents(resolved, "Europe/Lisbon", "2027-05-01");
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

    const eventId = findInlineNextPassEventId(upcoming, [
      { booking: roundTripBooking, ticket: returnTicket, stop: returnStop, sortDate: "2027-05-18", sortTime: "18:25" },
    ]);
    expect(eventId).toBe("bk-rt:stop-ret");
  });

  it("shows Mine filter only when useful", () => {
    const soloMember: TripMember[] = [
      { user: { id: "u-1", username: "ana", displayName: "Ana" }, role: "owner", joinedAt: "" },
    ];
    const twoMembers: TripMember[] = [
      ...soloMember,
      { user: { id: "u-2", username: "joao", displayName: "Joao" }, role: "editor", joinedAt: "" },
    ];
    const anaTicket: Ticket = {
      id: "tk-1",
      bookingId: "bk-rt",
      uploaderId: "u-1",
      label: "Pass",
      holderIds: ["u-1"],
      recipientIds: ["u-1"],
      mediaType: "application/pdf",
      sizeBytes: 100,
    };

    expect(shouldOfferMineFilter([anaTicket], soloMember, "u-1", 1, 1)).toBe(false);
    expect(shouldOfferMineFilter([anaTicket], twoMembers, "u-1", 2, 1)).toBe(true);
    expect(shouldOfferMineFilter([anaTicket], soloMember, "u-1", 1, 2)).toBe(true);
  });

  it("dispatches unified Add options through explicit #3 integration handlers", () => {
    expect(BOOKING_ADD_OPTIONS.map((o) => o.kind)).toEqual([
      "reservation",
      "stay",
      "transportation",
      "file_link",
    ]);

    const openBookingEditor = vi.fn();
    const openStayEditor = vi.fn();
    const openTransportationEditor = vi.fn();
    const openFileOrLinkEditor = vi.fn();
    const handlers: BookingAddHandlers = {
      openBookingEditor,
      openStayEditor,
      openTransportationEditor,
      openFileOrLinkEditor,
    };

    dispatchBookingAddAction("reservation", handlers);
    dispatchBookingAddAction("stay", handlers);
    dispatchBookingAddAction("transportation", handlers);
    dispatchBookingAddAction("file_link", handlers);

    expect(openBookingEditor).toHaveBeenCalledWith("activity");
    expect(openStayEditor).toHaveBeenCalledTimes(1);
    expect(openTransportationEditor).toHaveBeenCalledTimes(1);
    expect(openFileOrLinkEditor).toHaveBeenCalledTimes(1);
  });
});
