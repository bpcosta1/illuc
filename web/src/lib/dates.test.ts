import { describe, expect, it } from "vitest";
import type { ItineraryDay, ItineraryStop, Trip, TripBooking } from "../api/types";
import {
  analyzeTripDateChange,
  buildDayContinuations,
  buildTripDaySlots,
  compareLocalMoments,
  computeTripDayCount,
  findBookingTimeDiscrepancy,
  findDayScheduleConflicts,
  formatCompactDateRange,
  formatDateRange,
  formatStopSchedule,
  inspectLocalMomentDst,
  isValidIanaTimeZone,
  previewMovedStopSchedule,
  sortStopsChronologically,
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
    expect(formatCompactDateRange("2027-05-04", "2027-05-08")).toBe("May 4-8, 2027");
    expect(formatCompactDateRange("2026-12-29", "2027-01-03")).toBe("Dec 29, 2026 - Jan 3, 2027");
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

  it("preserves day titles/notes on empty days and builds overnight arrival and multi-night stay continuations", () => {
    const flightStop: ItineraryStop = {
      id: "stop-flight",
      tripId: sampleTrip.id,
      dayDate: "2026-10-10",
      position: 0,
      category: "flight",
      title: "Overnight flight",
      start: { date: "2026-10-10", time: "22:00", timeZone: "Europe/Lisbon" },
      end: { date: "2026-10-11", time: "08:00", timeZone: "Asia/Tokyo" },
      bookings: [],
      createdAt: "2026-09-01T10:00:00Z",
      updatedAt: "2026-09-01T10:00:00Z",
    };
    const stayStop: ItineraryStop = {
      id: "stop-hotel",
      tripId: sampleTrip.id,
      dayDate: "2026-10-10",
      position: 1,
      category: "lodging",
      title: "Hotel Shibuya",
      start: { date: "2026-10-10", time: "15:00", timeZone: "Asia/Tokyo" },
      end: { date: "2026-10-12", time: "11:00", timeZone: "Asia/Tokyo" },
      bookings: [],
      createdAt: "2026-09-01T10:00:00Z",
      updatedAt: "2026-09-01T10:00:00Z",
    };

    const slots = buildTripDaySlots(sampleTrip, [
      { date: "2026-10-10", title: "Arrival", notes: "Pick up IC card", stops: [flightStop, stayStop] },
      { date: "2026-10-11", title: "Rest day", notes: null, stops: [] },
    ]);

    expect(slots[0]?.title).toBe("Arrival");
    expect(slots[0]?.notes).toBe("Pick up IC card");
    expect(slots[1]?.title).toBe("Rest day");
    expect(slots[1]?.stops).toHaveLength(0);

    const continuations = buildDayContinuations(slots);
    expect(continuations.get("2026-10-11")?.map((c) => `${c.kind}:${c.stop.id}`)).toEqual([
      "arrival:stop-flight",
      "staying:stop-hotel",
    ]);
    expect(continuations.get("2026-10-12")?.map((c) => `${c.kind}:${c.stop.id}:${c.nights}`)).toEqual([
      "checkout:stop-hotel:2",
    ]);
  });

  it("detects out-of-order and overlapping stops while preserving untimed stop positions on chronological sort", () => {
    const base = {
      tripId: sampleTrip.id,
      dayDate: "2026-10-10",
      bookings: [],
      createdAt: "2026-09-01T10:00:00Z",
      updatedAt: "2026-09-01T10:00:00Z",
    };
    const stops: ItineraryStop[] = [
      {
        ...base,
        id: "s-late",
        position: 0,
        category: "food",
        title: "Lunch",
        start: { date: "2026-10-10", time: "13:00", timeZone: "Europe/Lisbon" },
        end: { date: "2026-10-10", time: "14:30", timeZone: "Europe/Lisbon" },
      },
      {
        ...base,
        id: "s-untimed",
        position: 1,
        category: "activity",
        title: "Flexible walk",
      },
      {
        ...base,
        id: "s-early",
        position: 2,
        category: "activity",
        title: "Museum",
        start: { date: "2026-10-10", time: "10:00", timeZone: "Europe/Lisbon" },
        end: { date: "2026-10-10", time: "12:00", timeZone: "Europe/Lisbon" },
      },
      {
        ...base,
        id: "s-overlap",
        position: 3,
        category: "activity",
        title: "Afternoon tour",
        start: { date: "2026-10-10", time: "14:00", timeZone: "Europe/Lisbon" },
      },
    ];

    const conflicts = findDayScheduleConflicts(stops);
    expect(conflicts.get("s-early")?.kind).toBe("out_of_order");
    expect(conflicts.get("s-overlap")?.kind).toBe("overlap");

    expect(sortStopsChronologically(stops)).toEqual([
      "s-early",
      "s-untimed",
      "s-late",
      "s-overlap",
    ]);
  });

  it("previews moved stop schedules with preserved clock times and flags DST gaps, folds, and duration shifts", () => {
    expect(
      inspectLocalMomentDst({ date: "2026-03-29", time: "01:30", timeZone: "Europe/Lisbon" }).status,
    ).toBe("nonexistent");
    expect(
      inspectLocalMomentDst({ date: "2026-10-25", time: "01:30", timeZone: "Europe/Lisbon" }).status,
    ).toBe("ambiguous");

    const overnightStop: ItineraryStop = {
      id: "s-dst",
      tripId: sampleTrip.id,
      dayDate: "2026-03-28",
      position: 0,
      category: "transit",
      title: "Night train",
      start: { date: "2026-03-28", time: "23:00", timeZone: "Europe/Lisbon" },
      end: { date: "2026-03-29", time: "05:00", timeZone: "Europe/Lisbon" },
      bookings: [],
      createdAt: "2026-03-01T10:00:00Z",
      updatedAt: "2026-03-01T10:00:00Z",
    };

    const preview = previewMovedStopSchedule(overnightStop, "2026-03-30");
    expect(preview.deltaDays).toBe(2);
    expect(preview.nextStart?.date).toBe("2026-03-30");
    expect(preview.nextStart?.time).toBe("23:00");
    expect(preview.nextEnd?.date).toBe("2026-03-31");
    expect(preview.nextEnd?.time).toBe("05:00");
    // Moving off the spring-forward night changes elapsed duration from 5h to 6h.
    expect(preview.durationChanged).toBe(true);
    expect(preview.warnings.some((w) => /Elapsed time changes/i.test(w))).toBe(true);
  });

  it("analyzes trip date changes distinguishing flexible stops from fixed bookings and detects booking discrepancies", () => {
    const flexibleStop: ItineraryStop = {
      id: "s-flex",
      tripId: sampleTrip.id,
      dayDate: "2026-10-10",
      position: 0,
      category: "activity",
      title: "City walk",
      start: { date: "2026-10-10", time: "10:00", timeZone: "Europe/Lisbon" },
      bookings: [],
      createdAt: "2026-09-01T10:00:00Z",
      updatedAt: "2026-09-01T10:00:00Z",
    };
    const bookedActivity: ItineraryStop = {
      id: "s-booked",
      tripId: sampleTrip.id,
      dayDate: "2026-10-10",
      position: 1,
      category: "activity",
      title: "Timed museum",
      start: { date: "2026-10-10", time: "14:00", timeZone: "Europe/Lisbon" },
      bookings: [],
      createdAt: "2026-09-01T10:00:00Z",
      updatedAt: "2026-09-01T10:00:00Z",
    };
    const booking: TripBooking = {
      id: "bk-1",
      title: "Museum ticket",
      category: "activity",
      stopIds: ["s-booked"],
      start: { date: "2026-10-10", time: "15:00", timeZone: "Europe/Lisbon" },
    };

    const analysis = analyzeTripDateChange(
      sampleTrip,
      [{ date: "2026-10-10", stops: [flexibleStop, bookedActivity] }],
      [booking],
      "2026-10-15",
      "2026-10-17",
    );
    expect(analysis.startDeltaDays).toBe(5);
    expect(analysis.flexibleStops.map((s) => s.id)).toEqual(["s-flex"]);
    expect(analysis.fixedStops.map((s) => s.id)).toEqual(["s-booked"]);
    expect(analysis.outsideIfKept.map((s) => s.id)).toEqual(["s-flex", "s-booked"]);
    expect(analysis.outsideIfShifted.map((s) => s.id)).toEqual(["s-booked"]);

    expect(findBookingTimeDiscrepancy(bookedActivity, booking)).toContain("15:00");
    expect(
      findBookingTimeDiscrepancy(bookedActivity, {
        ...booking,
        start: { date: "2026-10-10", time: "14:00", timeZone: "Europe/Lisbon" },
      }),
    ).toBeNull();
  });
});
