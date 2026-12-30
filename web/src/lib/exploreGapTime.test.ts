import { describe, expect, it } from "vitest";
import { exploreGapTiming } from "./exploreGapTime";
import type { ItineraryStop } from "../api/types";

const stop = (id: string, time: string, durationMinutes?: number): ItineraryStop => ({
  id, tripId: "trip", dayDate: "2027-05-10", position: id === "after" ? 0 : 1,
  category: "activity", title: id, start: { date: "2027-05-10", time },
  durationMinutes, bookings: [], createdAt: "", updatedAt: "",
});

describe("exploreGapTiming", () => {
  it("uses the effective end, both routed legs and the visit duration once", () => {
    const timing = exploreGapTiming(stop("after", "10:30", 76), stop("before", "15:00"), 600, 1320, 60);
    expect(timing).toMatchObject({
      start: { time: "11:56" },
      end: { time: "12:56" },
      arrival: { time: "13:18" },
      remainingMinutes: 102,
    });
  });

  it("rounds each walked leg up and retains a negative buffer", () => {
    expect(exploreGapTiming(stop("after", "10:00", 60), stop("before", "12:00"), 601, 1321, 45))
      .toMatchObject({ start: { time: "11:11" }, arrival: { time: "12:19" }, remainingMinutes: -19 });
  });

  it("withholds the timing when either routed leg or a comparable moment is missing", () => {
    const after = stop("after", "10:00", 60);
    const before = stop("before", "13:00");
    expect(exploreGapTiming(after, before, undefined, 900, 45)).toBeUndefined();
    expect(exploreGapTiming(after, { ...before, start: null }, 600, 900, 45)).toBeUndefined();
    expect(exploreGapTiming(after, before, NaN, 900, 45)).toBeUndefined();
  });
});

describe("local gap times", () => {
  const timed = (date: string, time: string, timeZone: string): ItineraryStop => ({
    ...stop("after", time), dayDate: date, start: { date, time, timeZone },
  });

  it("shows arrival in the next stop's zone", () => {
    const after = { ...timed("2027-05-10", "10:00", "Europe/Lisbon"), durationMinutes: 60 };
    const before = timed("2027-05-10", "15:00", "Europe/Madrid");
    expect(exploreGapTiming(after, before, 600, 1320, 60)).toMatchObject({
      start: { time: "11:10", timeZone: "Europe/Lisbon" },
      arrival: { time: "13:32", timeZone: "Europe/Madrid" },
      remainingMinutes: 88,
    });
  });

  it("counts elapsed time through a spring-forward transition", () => {
    const after = { ...timed("2027-03-28", "00:00", "Europe/Lisbon"), durationMinutes: 45 };
    const before = timed("2027-03-28", "04:00", "Europe/Lisbon");
    expect(exploreGapTiming(after, before, 900, 600, 60)).toMatchObject({
      start: { time: "02:00" }, arrival: { time: "03:10" }, remainingMinutes: 50,
    });
  });

  it("does not schedule in a repeated local hour", () => {
    const after = { ...timed("2027-10-31", "00:00", "Europe/Lisbon"), durationMinutes: 45 };
    const before = timed("2027-10-31", "04:00", "Europe/Lisbon");
    expect(exploreGapTiming(after, before, 900, 600, 60)).toBeUndefined();
  });
});
