import { describe, expect, it } from "vitest";
import type { ItineraryDay, Trip } from "../api/types";
import {
  buildTripDaySlots,
  compareLocalMoments,
  computeTripDayCount,
  formatDateRange,
  formatStopSchedule,
  isValidIanaTimeZone,
} from "./dates";

const sampleTrip: Trip = {
  id: "11111111-1111-4111-8111-111111111111",
  title: "Lisbon to Tokyo",
  description: null,
  startDate: "2026-10-10",
  endDate: "2026-10-12",
  homeTimeZone: "Europe/Lisbon",
  revision: 1,
  createdAt: "2026-09-01T10:00:00Z",
  updatedAt: "2026-09-01T10:00:00Z",
  role: "owner",
  memberCount: 1,
};

describe("dates utilities", () => {
  it("omits a repeated trip zone on the timeline and keeps both zones on a flight", () => {
    const start = { date: "2026-07-15", time: "09:00", timeZone: "Europe/Lisbon" };
    const arrival = { date: "2026-07-16", time: "07:00", timeZone: "Asia/Tokyo" };
    expect(formatStopSchedule(start.date, start, null, start.timeZone).startText).toBe("09:00");
    const flight = formatStopSchedule(start.date, start, arrival, start.timeZone);
    expect(flight.startText).toBe("09:00 GMT+1");
    expect(flight.endText).toBe("07:00 GMT+9");
    expect(flight.dayOffsetBadge).toBe("+1 day");
  });

  it("formats calendar date ranges cleanly across same-year and cross-year trips", () => {
    expect(formatDateRange("2026-10-10", "2026-10-14")).toBe("Oct 10 - Oct 14, 2026");
    expect(formatDateRange("2026-12-29", "2027-01-03")).toBe("Dec 29, 2026 - Jan 3, 2027");
    expect(formatDateRange("2026-10-10", "2026-10-10")).toBe("Oct 10, 2026");
    expect(formatDateRange(null, null)).toBe("Dates not set");
    expect(computeTripDayCount("2026-10-10", "2026-10-14")).toBe(5);
  });

  it("builds day slots including empty calendar days and out-of-range stops", () => {
    const snapshotDays: ItineraryDay[] = [
      {
        date: "2026-10-10",
        stops: [
          {
            id: "s-1",
            tripId: sampleTrip.id,
            dayDate: "2026-10-10",
            position: 0,
            category: "flight",
            title: "Departure flight",
            bookings: [],
            createdAt: "2026-09-01T10:00:00Z",
            updatedAt: "2026-09-01T10:00:00Z",
          },
        ],
      },
      {
        date: "2026-10-15",
        stops: [
          {
            id: "s-2",
            tripId: sampleTrip.id,
            dayDate: "2026-10-15",
            position: 0,
            category: "other",
            title: "Post-trip return",
            bookings: [],
            createdAt: "2026-09-01T10:00:00Z",
            updatedAt: "2026-09-01T10:00:00Z",
          },
        ],
      },
    ];

    const slots = buildTripDaySlots(sampleTrip, snapshotDays);
    expect(slots.map((s) => s.date)).toEqual([
      "2026-10-10",
      "2026-10-11",
      "2026-10-12",
      "2026-10-15",
    ]);
    expect(slots[0]?.dayNumber).toBe(1);
    expect(slots[1]?.dayNumber).toBe(2);
    expect(slots[1]?.stops).toHaveLength(0);
    expect(slots[3]?.isOutsideTripRange).toBe(true);
    expect(slots[3]?.dayNumber).toBeNull();
  });

  it("formats overnight cross-time-zone flight moments with +1 day badge and accurate duration", () => {
    // 2026-10-10 Europe/Lisbon is WEST (UTC+1), Asia/Tokyo is JST (UTC+9): 8h zone offset.
    // 22:15 UTC+1 = 21:15 UTC; 17:40+1 UTC+9 = 08:40+1 UTC => 11h 25m elapsed.
    const schedule = formatStopSchedule(
      "2026-10-10",
      { date: "2026-10-10", time: "22:15", timeZone: "Europe/Lisbon" },
      { date: "2026-10-11", time: "17:40", timeZone: "Asia/Tokyo" },
    );

    expect(schedule.startText).toBe("22:15 GMT+1");
    expect(schedule.endText).toBe("17:40 GMT+9");
    expect(schedule.dayOffsetBadge).toBe("+1 day");
    expect(schedule.durationText).toBe("11h 25m");
    expect(schedule.crossesTimeZone).toBe(true);
  });

  it("uses the abbreviation valid for each local date, including daylight saving changes", () => {
    expect(formatStopSchedule("2026-01-15", { date: "2026-01-15", time: "09:00", timeZone: "America/New_York" }).startText)
      .toBe("09:00 EST");
    expect(formatStopSchedule("2026-07-15", { date: "2026-07-15", time: "09:00", timeZone: "America/New_York" }).startText)
      .toBe("09:00 EDT");
  });

  it("compares moments accurately across time zones and validates IANA names", () => {
    const validDiff = compareLocalMoments(
      { date: "2026-10-10", time: "22:15", timeZone: "Europe/Lisbon" },
      { date: "2026-10-11", time: "17:40", timeZone: "Asia/Tokyo" },
    );
    expect(validDiff).toBe((11 * 60 + 25) * 60_000);

    const invalidDiff = compareLocalMoments(
      { date: "2026-10-10", time: "12:00", timeZone: "UTC" },
      { date: "2026-10-10", time: "11:00", timeZone: "UTC" },
    );
    expect(invalidDiff).toBeLessThan(0);

    expect(isValidIanaTimeZone("Europe/Lisbon")).toBe(true);
    expect(isValidIanaTimeZone("Asia/Tokyo")).toBe(true);
    expect(isValidIanaTimeZone("Mars/Olympus")).toBe(false);
  });
});
