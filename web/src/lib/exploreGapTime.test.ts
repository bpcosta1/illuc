import { describe, expect, it } from "vitest";
import { exploreGapTiming, fitOpeningHours } from "./exploreGapTime";
import type { ItineraryStop } from "../api/types";

const stop = (id: string, time: string, durationMinutes?: number): ItineraryStop => ({
  id, tripId: "trip", dayDate: "2027-05-10", position: id === "after" ? 0 : 1,
  category: "activity", title: id, start: { date: "2027-05-10", time },
  durationMinutes, bookings: [], createdAt: "", updatedAt: "",
});

describe("exploreGapTiming", () => {
  it("uses a delayed departure and ignores skipped visits", () => {
    const after = stop("after", "10:00", 30);
    const before = stop("before", "12:00");
    expect(exploreGapTiming({ ...after, progress: "delayed", departureTime: "10:45" }, before, 300, 600, 45))
      .toMatchObject({ start: { time: "10:50" }, remainingMinutes: 15 });
    expect(exploreGapTiming({ ...after, progress: "skipped" }, before, 300, 600, 45)).toBeUndefined();
    expect(exploreGapTiming(after, { ...before, progress: "skipped" }, 300, 600, 45)).toBeUndefined();
  });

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

describe("gap opening hours", () => {
  const timing = exploreGapTiming(stop("after", "10:00", 30), stop("before", "12:00"), 600, 300, 45);

  it("allows waiting for opening and counts it against the buffer", () => {
    expect(fitOpeningHours(timing, [{ startMinute: 660, endMinute: 705 }])).toMatchObject({
      hours: "open", wait: 20,
      timing: { start: { time: "11:00" }, arrival: { time: "11:50" }, remainingMinutes: 10 },
    });
  });
  it("rejects visits extending past closing or across a midday break", () => {
    expect(fitOpeningHours(timing, [
      { startMinute: 480, endMinute: 660 }, { startMinute: 690, endMinute: 730 },
    ]).hours).toBe("closed");
    expect(fitOpeningHours(timing, []).hours).toBe("closed");
  });
  it("distinguishes unverified hours and different local time zones from a confirmed fit", () => {
    expect(fitOpeningHours(timing, undefined).hours).toBe("unknown");
    expect(fitOpeningHours(timing, [{ startMinute: 0, endMinute: 1440 }], "Europe/Rome").hours).toBe("unknown");
  });
});
