import { describe, expect, it } from "vitest";
import type { ItineraryStop } from "../api/types";
import { stopEndpointKey } from "./dayOrigins";
import { exploreGapPosition, findExploreGaps } from "./exploreGaps";
import type { TravelLeg } from "./useDayTravel";
import { travelPairKey } from "./schedulePlanning";

const date = "2026-12-03";

function stop(id: string, position: number, start?: string, end?: string): ItineraryStop {
  return {
    id,
    tripId: "trip",
    dayDate: date,
    position,
    category: "activity",
    title: id === "after" ? "Museum" : "Dinner",
    ...(start ? { start: { date, time: start, timeZone: "Europe/Lisbon" } } : {}),
    ...(end ? { end: { date, time: end, timeZone: "Europe/Lisbon" } } : {}),
    bookings: [],
    createdAt: "2026-10-01T10:00:00Z",
    updatedAt: "2026-10-01T10:00:00Z",
  };
}

function leg(status: TravelLeg["status"], durationSeconds: number | null): TravelLeg {
  return {
    date,
    fromEndpoint: stopEndpointKey("after"),
    toEndpoint: stopEndpointKey("before"),
    toStopId: "before",
    mode: "walking",
    durationSeconds,
    distanceMeters: 800,
    status,
    fromTitle: "Museum",
    toTitle: "Dinner",
  };
}

describe("findExploreGaps", () => {
  it("subtracts known travel and keeps the insertion position after the prior stop", () => {
    const after = stop("after", 0, "09:00", "10:00");
    const before = stop("before", 1, "12:00");
    const key = travelPairKey(stopEndpointKey(after.id), stopEndpointKey(before.id));
    const gaps = findExploreGaps(
      { date, stops: [after, before] },
      new Map([[key, leg("estimated", 900)]]),
    );

    expect(gaps).toEqual([
      { date, afterStop: after, beforeStop: before, position: 1, freeMinutes: 105 },
    ]);
  });

  it("compares actual instants across zones and requires a known end time", () => {
    const after = { ...stop("after", 0, "09:00"), durationMinutes: 60 };
    const before = stop("before", 1, "12:00");
    before.start!.timeZone = "Europe/Madrid";
    const key = travelPairKey(stopEndpointKey(after.id), stopEndpointKey(before.id));
    const legs = new Map([[key, leg("estimated", 900)]]);
    expect(findExploreGaps({ date, stops: [after, before] }, legs)[0]?.freeMinutes).toBe(45);
    before.start!.timeZone = null;
    expect(findExploreGaps({ date, stops: [after, before] }, legs)).toEqual([]);
  });

  it("does not claim free time when travel or stop timing is unknown", () => {
    const after = stop("after", 0, "09:00", "10:00");
    const before = stop("before", 1, "12:00");
    const key = travelPairKey(stopEndpointKey(after.id), stopEndpointKey(before.id));

    expect(findExploreGaps({ date, stops: [after, before] }, new Map())).toEqual([]);
    expect(findExploreGaps({ date, stops: [after, before] }, new Map([[key, leg("skipped", null)]]))).toEqual([]);
    expect(findExploreGaps({ date, stops: [stop("after", 0), before] }, new Map([[key, leg("estimated", 900)]]))).toEqual([]);
  });
});

describe("exploreGapPosition", () => {
  const anchor = { date, afterStopId: "after", beforeStopId: "before" };
  const after = stop("after", 1, "10:00", "11:00");
  const before = stop("before", 2, "13:00");
  const earlier = stop("earlier", 0);

  it("uses the current positions after the day is reloaded", () => {
    expect(exploreGapPosition([{ date, stops: [before, earlier, after] }], anchor)).toBe(2);
  });

  it("rejects removed, moved and separated anchors", () => {
    expect(exploreGapPosition([], anchor)).toBeUndefined();
    expect(exploreGapPosition([{ date, stops: [before] }], anchor)).toBeUndefined();
    expect(exploreGapPosition([{ date, stops: [after] }], anchor)).toBeUndefined();
    expect(exploreGapPosition([{ date, stops: [after, { ...earlier, position: 2 }, { ...before, position: 3 }] }], anchor)).toBeUndefined();
    expect(exploreGapPosition([{ date: "2026-12-04", stops: [after, before] }], anchor)).toBeUndefined();
  });
});
