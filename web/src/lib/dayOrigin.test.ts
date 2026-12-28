import { buildDayConnections } from "./useDayTravel";
import { travelPairKey } from "./schedulePlanning";
import { resolveDayOriginForDate } from "./dayOrigins";
import type { ItineraryStop } from "../api/types";
import { describe, expect, it } from "vitest";
import type { TripSnapshot, TripStay, TripTransport } from "../api/types";
import {
  collectEventDates,
  deriveDayStayEvents,
  deriveDayTransportEvents,
  resolveDayOrigin,
} from "./dayOrigin";

function makeStay(overrides: Partial<TripStay>): TripStay {
  return {
    id: "stay-1",
    tripId: "trip-1",
    title: "Hotel Midtown",
    checkInDate: "2026-05-14",
    checkInTime: "15:00",
    checkOutDate: "2026-05-18",
    checkOutTime: "11:00",
    timeZone: "America/New_York",
    tentative: false,
    needsReview: false,
    location: {
      name: "Hotel Midtown",
      address: "123 W 45th St, New York",
      latitude: 40.758,
      longitude: -73.9855,
    },
    createdAt: "2026-05-01T10:00:00Z",
    updatedAt: "2026-05-01T10:00:00Z",
    ...overrides,
  };
}

function makeTransport(overrides: Partial<TripTransport>): TripTransport {
  return {
    id: "tr-1",
    tripId: "trip-1",
    title: "LIS to JFK",
    mode: "plane",
    showOnItinerary: true,
    segments: [
      {
        id: "seg-1",
        position: 0,
        mode: "plane",
        departureDate: "2026-05-13",
        departureTime: "22:30",
        departureTimeZone: "Europe/Lisbon",
        arrivalDate: "2026-05-14",
        arrivalTime: "07:15",
        arrivalTimeZone: "America/New_York",
        departureLocation: { name: "Lisbon Airport", latitude: 38.7742, longitude: -9.1342 },
        arrivalLocation: { name: "JFK Airport", latitude: 40.6413, longitude: -73.7781 },
      },
    ],
    createdAt: "2026-05-01T10:00:00Z",
    updatedAt: "2026-05-01T10:00:00Z",
    ...overrides,
  };
}

function makeSnapshot(partial: Partial<TripSnapshot> = {}): Pick<TripSnapshot, "days" | "stays" | "transports"> {
  return {
    days: [],
    stays: [],
    transports: [],
    ...partial,
  };
}

describe("dayOrigin and derived stay and transport rules", () => {
  it("uses May 14-18 stay property as default origin May 15 through May 18 inclusive", () => {
    const stay = makeStay({});
    const snapshot = makeSnapshot({ stays: [stay] });

    // May 14: check-in day, NOT yet overnight stay origin.
    expect(deriveDayStayEvents([stay], "2026-05-14").checkIns).toHaveLength(1);
    expect(deriveDayStayEvents([stay], "2026-05-14").checkOuts).toHaveLength(0);
    expect(resolveDayOrigin(snapshot, "2026-05-14").source).toBe("none");

    // May 15, 16, 17, 18 inclusive: property is the default origin.
    for (const date of ["2026-05-15", "2026-05-16", "2026-05-17", "2026-05-18"]) {
      const origin = resolveDayOrigin(snapshot, date);
      expect(origin.source).toBe("stay");
      expect(origin.stay?.id).toBe("stay-1");
      expect(origin.location?.name).toBe("Hotel Midtown");
      expect(origin.originKey).toBe("stay:stay-1");
    }

    // May 18 also shows checkout row without clearing morning origin.
    expect(deriveDayStayEvents([stay], "2026-05-18").checkOuts).toHaveLength(1);

    // May 19: after checkout, no longer origin.
    expect(resolveDayOrigin(snapshot, "2026-05-19").source).toBe("none");
  });

  it("handles hotel changes on the same day cleanly", () => {
    const stayA = makeStay({ id: "stay-a", title: "Hotel A", checkInDate: "2026-05-14", checkOutDate: "2026-05-18", location: { name: "Hotel A" } });
    const stayB = makeStay({ id: "stay-b", title: "Hotel B", checkInDate: "2026-05-18", checkOutDate: "2026-05-20", location: { name: "Hotel B" } });
    const snapshot = makeSnapshot({ stays: [stayA, stayB] });

    // May 18: wake up at Hotel A, check out of A, check in to B.
    const may18Events = deriveDayStayEvents([stayA, stayB], "2026-05-18");
    expect(may18Events.checkOuts.map((s) => s.id)).toEqual(["stay-a"]);
    expect(may18Events.checkIns.map((s) => s.id)).toEqual(["stay-b"]);
    expect(resolveDayOrigin(snapshot, "2026-05-18").stay?.id).toBe("stay-a");

    // May 19: wake up at Hotel B.
    expect(resolveDayOrigin(snapshot, "2026-05-19").stay?.id).toBe("stay-b");
  });

  it("handles gaps between stays without inventing an origin", () => {
    const stayA = makeStay({ id: "stay-a", checkInDate: "2026-05-14", checkOutDate: "2026-05-16" });
    const stayB = makeStay({ id: "stay-b", checkInDate: "2026-05-17", checkOutDate: "2026-05-19" });
    const snapshot = makeSnapshot({ stays: [stayA, stayB] });

    expect(resolveDayOrigin(snapshot, "2026-05-16").stay?.id).toBe("stay-a");
    expect(resolveDayOrigin(snapshot, "2026-05-17").source).toBe("none");
    expect(resolveDayOrigin(snapshot, "2026-05-18").stay?.id).toBe("stay-b");
  });

  it("flags overlapping stays and prefers confirmed stays over tentative ones", () => {
    const tentative = makeStay({ id: "stay-tent", title: "Backup Inn", checkInDate: "2026-05-14", checkOutDate: "2026-05-18", tentative: true });
    const confirmed = makeStay({ id: "stay-conf", title: "Confirmed Hotel", checkInDate: "2026-05-15", checkOutDate: "2026-05-19", tentative: false });
    const snapshot = makeSnapshot({ stays: [tentative, confirmed] });

    const origin = resolveDayOrigin(snapshot, "2026-05-17");
    expect(origin.hasOverlap).toBe(true);
    expect(origin.overlappingStays).toHaveLength(2);
    expect(origin.stay?.id).toBe("stay-conf");
    expect(origin.isTentative).toBe(false);
  });

  it("handles overnight arrivals and respects showOnItinerary=false", () => {
    const visibleFlight = makeTransport({ showOnItinerary: true });
    const hiddenFlight = makeTransport({ id: "tr-hidden", showOnItinerary: false });

    expect(deriveDayTransportEvents([hiddenFlight], "2026-05-14").overnightArrivals).toHaveLength(0);
    expect(resolveDayOrigin(makeSnapshot({ transports: [hiddenFlight] }), "2026-05-14").source).toBe("none");

    const origin = resolveDayOrigin(makeSnapshot({ transports: [visibleFlight] }), "2026-05-14");
    expect(origin.source).toBe("overnight_arrival");
    expect(origin.location?.name).toBe("JFK Airport");
    expect(origin.originKey).toBe("arrival:seg-1");
  });

  it("honors explicit day origin overrides (stay, custom, none) and ignores incomplete legacy stays", () => {
    const stayA = makeStay({ id: "stay-a", title: "Hotel A", checkInDate: "2026-05-14", checkOutDate: "2026-05-18", location: { name: "Hotel A" } });
    const stayB = makeStay({ id: "stay-b", title: "Hotel B", checkInDate: "2026-05-14", checkOutDate: "2026-05-18", location: { name: "Hotel B" } });
    const incomplete = makeStay({ id: "stay-inc", checkInDate: "2026-05-14", checkOutDate: null, needsReview: true });

    // Incomplete stay without checkOutDate never creates phantom morning origins.
    expect(resolveDayOrigin(makeSnapshot({ stays: [incomplete] }), "2026-05-15").source).toBe("none");

    const overriddenStay = resolveDayOrigin(
      makeSnapshot({
        stays: [stayA, stayB],
        days: [{ date: "2026-05-16", stops: [], origin: { mode: "stay", stayId: "stay-b" } }],
      }),
      "2026-05-16",
    );
    expect(overriddenStay.source).toBe("override_stay");
    expect(overriddenStay.stay?.id).toBe("stay-b");
    expect(overriddenStay.isOverridden).toBe(true);

    const overriddenCustom = resolveDayOrigin(
      makeSnapshot({
        stays: [stayA],
        days: [{ date: "2026-05-16", stops: [], origin: { mode: "custom", location: { name: "Grand Central" } } }],
      }),
      "2026-05-16",
    );
    expect(overriddenCustom.source).toBe("override_custom");
    expect(overriddenCustom.location?.name).toBe("Grand Central");
    expect(overriddenCustom.originKey).toBe("origin:2026-05-16");

    const overriddenNone = resolveDayOrigin(
      makeSnapshot({
        stays: [stayA],
        days: [{ date: "2026-05-16", stops: [], origin: { mode: "none" } }],
      }),
      "2026-05-16",
    );
    expect(overriddenNone.source).toBe("override_none");
    expect(overriddenNone.location).toBeNull();
  });

  it("collects all dates spanned by stays and visible transports for empty day slots", () => {
    const stay = makeStay({ checkInDate: "2026-05-14", checkOutDate: "2026-05-17" });
    const hidden = makeTransport({ showOnItinerary: false });
    const dates = collectEventDates([stay], [hidden]);
    expect(dates).toEqual(["2026-05-14", "2026-05-15", "2026-05-16", "2026-05-17"]);
  });
});

describe("day start in routing and scheduling", () => {
  const date = "2026-05-15";
  const first: ItineraryStop = {
    id: "museum", tripId: "trip-1", position: 0, dayDate: date, category: "activity",
    title: "Museum", bookings: [], createdAt: "", updatedAt: "",
    location: { name: "Museum", latitude: 40.76, longitude: -73.98 },
  };
  const slot = { date, stops: [first], dayNumber: 2, isOutsideTripRange: false };

  it("uses a stay preference up to checkout day without using checkout time as departure", () => {
    const snapshot = makeSnapshot({ stays: [makeStay({})] });
    const key = travelPairKey("stay:stay-1", "stop:museum");
    const result = buildDayConnections([slot], [], new Map([[key, { mode: "driving" }]]), [], snapshot);
    expect(result.connections).toMatchObject([{ fromEndpoint: "stay:stay-1", mode: "driving" }]);
    expect(result.originsByDate.get(date)?.readyMoment).toBeNull();
    snapshot.days = [{ date, stops: [first], origin: { mode: "none" } }];
    expect(buildDayConnections([slot], snapshot.days, new Map(), [], snapshot).connections).toEqual([]);
  });

  it("uses an overnight arrival's local time only for journeys visible on the plan", () => {
    const journey = makeTransport({});
    const snapshot = makeSnapshot({ transports: [journey] });
    const origin = () => resolveDayOriginForDate("2026-05-14", first, [], [], undefined, snapshot);
    expect(origin()).toMatchObject({
      endpointKey: "arrival:seg-1",
      readyMoment: { date: "2026-05-14", time: "07:15", timeZone: "America/New_York" },
    });
    journey.showOnItinerary = false;
    expect(origin()).toBeNull();
  });
});
