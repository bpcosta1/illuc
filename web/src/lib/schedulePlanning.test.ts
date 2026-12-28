import { describe, expect, it } from "vitest";
import type { ItineraryDay, ItineraryStop, Trip, TripBooking } from "../api/types";
import {
  arrivalEndpointKey,
  extractBaselineStayOrigins,
  resolveDayOriginForDate,
  stayEndpointKey,
  stopEndpointKey,
} from "./dayOrigins";
import {
  addMinutesToLocalMoment,
  analyzeFixedConfirmationShift,
  evaluateDaySchedule,
  formatTravelTotalsSummary,
  getBookedStopIdSet,
  previewCandidateNeighbors,
  resolveEffectiveEndMoment,
  summarizeTravelTotals,
  travelPairKey,
  type TravelLegSummary,
} from "./schedulePlanning";
import { buildDayConnections } from "./useDayTravel";
import { formatDistanceMeters, formatTravelMinutes } from "./maps";

const baseTrip: Trip = {
  id: "trip-1",
  title: "Lisbon",
  startDate: "2027-05-14",
  endDate: "2027-05-18",
  homeTimeZone: "Europe/Lisbon",
  revision: 1,
  role: "owner",
  memberCount: 1,
  createdAt: "",
  updatedAt: "",
};

const mkStop = (id: string, patch: Partial<ItineraryStop> = {}): ItineraryStop => ({
  id,
  tripId: "trip-1",
  dayDate: "2027-05-15",
  position: 0,
  category: "activity",
  title: `Stop ${id}`,
  bookings: [],
  createdAt: "",
  updatedAt: "",
  ...patch,
});

describe("schedulePlanning and dayOrigins", () => {
  it("flags an exact 8-minute shortfall for 11:00 finish + 18 min walk vs 11:10 booked entry", () => {
    const museum = mkStop("museum", {
      position: 0,
      title: "Morning Museum",
      start: { date: "2027-05-15", time: "09:30", timeZone: "Europe/Lisbon" },
      end: { date: "2027-05-15", time: "11:00", timeZone: "Europe/Lisbon" },
      durationMinutes: 90,
      location: { name: "Museum", latitude: 38.71, longitude: -9.14 },
    });
    const bookedEntry = mkStop("entry", {
      position: 1,
      title: "Palace Timed Entry",
      start: { date: "2027-05-15", time: "11:10", timeZone: "Europe/Lisbon" },
      location: { name: "Palace", latitude: 38.72, longitude: -9.13 },
    });
    const booking: TripBooking = {
      id: "bk-1",
      title: "Palace Entry",
      category: "activity",
      stopIds: ["entry"],
      referenceCode: "PAL-1110",
    };

    const legKey = travelPairKey(stopEndpointKey("museum"), stopEndpointKey("entry"));
    const legs = new Map<string, TravelLegSummary>([
      [
        legKey,
        {
          fromEndpoint: stopEndpointKey("museum"),
          toEndpoint: stopEndpointKey("entry"),
          toStopId: "entry",
          mode: "walking",
          durationSeconds: 18 * 60,
          distanceMeters: 1350,
          status: "estimated",
        },
      ],
    ]);

    const result = evaluateDaySchedule({
      dayDate: "2027-05-15",
      stops: [museum, bookedEntry],
      travelLegsByKey: legs,
      bookedStopIds: getBookedStopIdSet([booking]),
      tripHomeTimeZone: "Europe/Lisbon",
    });

    const issue = result.issuesByLegKey.get(legKey);
    expect(issue).toBeDefined();
    expect(issue?.kind).toBe("shortfall");
    expect(issue?.shortfallMinutes).toBe(8);
    expect(issue?.estimatedArrivalTime).toBe("11:18");
    expect(issue?.targetIsFixed).toBe(true);
    expect(issue?.message).toContain("8 min short");
  });

  it("previews conflicts on BOTH previous and next neighbors simultaneously", () => {
    const breakfast = mkStop("breakfast", {
      position: 0,
      category: "food",
      title: "Breakfast",
      start: { date: "2027-05-15", time: "08:00", timeZone: "Europe/Lisbon" },
      end: { date: "2027-05-15", time: "09:15", timeZone: "Europe/Lisbon" },
    });
    const lunch = mkStop("lunch", {
      position: 1,
      category: "food",
      title: "Booked Lunch",
      start: { date: "2027-05-15", time: "11:10", timeZone: "Europe/Lisbon" },
    });
    const candidate = mkStop("museum", {
      position: 1,
      category: "activity",
      title: "Museum",
      start: { date: "2027-05-15", time: "09:20", timeZone: "Europe/Lisbon" },
      durationMinutes: 100, // effective end 11:00
    });

    const legPrev = travelPairKey(stopEndpointKey("breakfast"), stopEndpointKey("museum"));
    const legNext = travelPairKey(stopEndpointKey("museum"), stopEndpointKey("lunch"));
    const legs = new Map<string, TravelLegSummary>([
      [
        legPrev,
        {
          fromEndpoint: stopEndpointKey("breakfast"),
          toEndpoint: stopEndpointKey("museum"),
          toStopId: "museum",
          mode: "walking",
          durationSeconds: 12 * 60,
          distanceMeters: 900,
          status: "estimated",
        },
      ],
      [
        legNext,
        {
          fromEndpoint: stopEndpointKey("museum"),
          toEndpoint: stopEndpointKey("lunch"),
          toStopId: "lunch",
          mode: "transit",
          manualDurationMinutes: 25,
          durationSeconds: 25 * 60,
          distanceMeters: null,
          status: "manual",
        },
      ],
    ]);

    const preview = previewCandidateNeighbors({
      candidate,
      targetDayStops: [breakfast, lunch],
      allDays: [{ date: "2027-05-15", stops: [breakfast, lunch] }],
      travelLegsByKey: legs,
      bookedStopIds: new Set(["lunch"]),
      tripHomeTimeZone: "Europe/Lisbon",
    });

    expect(preview.previousIssue?.kind).toBe("shortfall");
    expect(preview.previousIssue?.shortfallMinutes).toBe(7); // 09:15 + 12m = 09:27 vs 09:20
    expect(preview.nextIssue?.kind).toBe("shortfall");
    expect(preview.nextIssue?.shortfallMinutes).toBe(15); // 11:00 + 25m = 11:25 vs 11:10
  });

  it("never implies feasibility for unknown duration, missing time zone, or missing travel estimate", () => {
    const unknownDur = mkStop("a", {
      position: 0,
      title: "Flexible Walk",
      start: { date: "2027-05-15", time: "10:00", timeZone: "Europe/Lisbon" },
    });
    const next = mkStop("b", {
      position: 1,
      title: "Tour",
      start: { date: "2027-05-15", time: "11:00", timeZone: "Europe/Lisbon" },
    });
    const evalDur = evaluateDaySchedule({
      dayDate: "2027-05-15",
      stops: [unknownDur, next],
      travelLegsByKey: new Map(),
      bookedStopIds: new Set(),
      tripHomeTimeZone: "Europe/Lisbon",
    });
    expect(evalDur.allIssues[0]?.kind).toBe("unknown_duration");

    // Missing time zone on one stop
    const zonedEnd = mkStop("a2", {
      position: 0,
      start: { date: "2027-05-15", time: "10:00", timeZone: "Europe/Lisbon" },
      end: { date: "2027-05-15", time: "10:30", timeZone: "Europe/Lisbon" },
    });
    const unzonedNext = mkStop("b2", {
      position: 1,
      start: { date: "2027-05-15", time: "11:00", timeZone: null },
    });
    const evalZone = evaluateDaySchedule({
      dayDate: "2027-05-15",
      stops: [zonedEnd, unzonedNext],
      travelLegsByKey: new Map(),
      bookedStopIds: new Set(),
      tripHomeTimeZone: null,
    });
    expect(evalZone.allIssues[0]?.kind).toBe("unknown_zone");

    // Missing travel estimate (routing disabled / failed / missing pin)
    const legKey = travelPairKey(stopEndpointKey("a2"), stopEndpointKey("b3"));
    const zonedNext = mkStop("b3", {
      position: 1,
      start: { date: "2027-05-15", time: "11:00", timeZone: "Europe/Lisbon" },
    });
    const evalMissingTransfer = evaluateDaySchedule({
      dayDate: "2027-05-15",
      stops: [zonedEnd, zonedNext],
      travelLegsByKey: new Map([
        [
          legKey,
          {
            fromEndpoint: stopEndpointKey("a2"),
            toEndpoint: stopEndpointKey("b3"),
            toStopId: "b3",
            mode: "walking",
            durationSeconds: null,
            distanceMeters: null,
            status: "failed",
            missingReason: "route_failed",
          },
        ],
      ]),
      bookedStopIds: new Set(),
      tripHomeTimeZone: "Europe/Lisbon",
    });
    expect(evalMissingTransfer.allIssues[0]?.kind).toBe("unknown_transfer");
  });

  it("handles DST spring-forward, fall-back, and overnight duration rollover accurately", () => {
    // Europe/Lisbon spring forward on 2026-03-29 (01:00 -> 02:00)
    const springEnd = addMinutesToLocalMoment(
      { date: "2026-03-29", time: "00:30", timeZone: "Europe/Lisbon" },
      90,
    );
    expect(springEnd).toEqual({ date: "2026-03-29", time: "03:00", timeZone: "Europe/Lisbon" });

    // Europe/Lisbon fall back on 2026-10-25 (02:00 -> 01:00)
    const fallEnd = addMinutesToLocalMoment(
      { date: "2026-10-25", time: "00:30", timeZone: "Europe/Lisbon" },
      120,
    );
    expect(fallEnd).toEqual({ date: "2026-10-25", time: "01:30", timeZone: "Europe/Lisbon" });

    // Overnight visit rollover
    const overnight = mkStop("late", {
      start: { date: "2027-05-15", time: "23:15", timeZone: "Europe/Lisbon" },
      durationMinutes: 90,
    });
    expect(resolveEffectiveEndMoment(overnight)).toEqual({
      date: "2027-05-16",
      time: "00:45",
      timeZone: "Europe/Lisbon",
    });
  });

  it("does not lose the elapsed offset when duration ends in a repeated local hour", () => {
    const date = "2026-10-25";
    const timeZone = "Europe/Lisbon";
    const start = mkStop("first", { dayDate: date, start: { date, time: "00:30", timeZone }, durationMinutes: 120 });
    const next = mkStop("booked", { dayDate: date, start: { date, time: "02:00", timeZone } });
    const key = travelPairKey("stop:first", "stop:booked");
    const result = evaluateDaySchedule({
      dayDate: date,
      stops: [start, next],
      bookedStopIds: new Set([next.id]),
      tripHomeTimeZone: timeZone,
      travelLegsByKey: new Map([[key, {
        fromEndpoint: "stop:first", toEndpoint: "stop:booked", toStopId: next.id,
        mode: "walking", status: "estimated", durationSeconds: 40 * 60, distanceMeters: null,
      }]]),
    });
    expect(result.allIssues[0]?.shortfallMinutes).toBe(10);
  });

  it("derives stay origins May 15 through 18 inclusive without using checkout time as departure", () => {
    const stay = mkStop("hotel-1", {
      dayDate: "2027-05-14",
      category: "lodging",
      title: "Hotel Alma",
      start: { date: "2027-05-14", time: "15:00", timeZone: "Europe/Lisbon" },
      end: { date: "2027-05-18", time: "11:00", timeZone: "Europe/Lisbon" },
      location: { name: "Hotel Alma", latitude: 38.711, longitude: -9.139 },
    });
    const nextStay = mkStop("hotel-2", {
      dayDate: "2027-05-18",
      category: "lodging",
      title: "Hotel River",
      start: { date: "2027-05-18", time: "15:00", timeZone: "Europe/Lisbon" },
      end: { date: "2027-05-20", time: "11:00", timeZone: "Europe/Lisbon" },
      location: { name: "Hotel River", latitude: 38.72, longitude: -9.15 },
    });
    const visit = mkStop("v1", {
      dayDate: "2027-05-18",
      start: { date: "2027-05-18", time: "09:00", timeZone: "Europe/Lisbon" },
      location: { name: "Museum", latitude: 38.715, longitude: -9.133 },
    });
    const days: ItineraryDay[] = [
      { date: "2027-05-14", stops: [stay] },
      { date: "2027-05-18", stops: [visit, nextStay] },
    ];
    const stays = extractBaselineStayOrigins(days);

    // May 14 check-in day: not a morning origin yet
    expect(resolveDayOriginForDate("2027-05-14", visit, days, stays)).toBeNull();
    // May 15..18 inclusive: Hotel Alma is morning origin with readyMoment = null!
    for (const d of ["2027-05-15", "2027-05-16", "2027-05-17", "2027-05-18"]) {
      const origin = resolveDayOriginForDate(d, visit, days, stays);
      expect(origin?.endpointKey).toBe(stayEndpointKey("hotel-1"));
      expect(origin?.readyMoment).toBeNull();
    }
    // May 19: Hotel River takes over
    expect(resolveDayOriginForDate("2027-05-19", visit, days, stays)?.endpointKey).toBe(
      stayEndpointKey("hotel-2"),
    );
  });

  it("summarizes travel totals with manual transit and clearly identifies missing estimates", () => {
    const totals = summarizeTravelTotals([
      {
        fromEndpoint: stayEndpointKey("h1"),
        toEndpoint: stopEndpointKey("s1"),
        toStopId: "s1",
        mode: "transit",
        manualDurationMinutes: 25,
        durationSeconds: 1500,
        distanceMeters: null,
        status: "manual",
      },
      {
        fromEndpoint: stopEndpointKey("s1"),
        toEndpoint: stopEndpointKey("s2"),
        toStopId: "s2",
        mode: "walking",
        durationSeconds: 900,
        distanceMeters: 1100,
        status: "estimated",
      },
      {
        fromEndpoint: stopEndpointKey("s2"),
        toEndpoint: stopEndpointKey("s3"),
        toStopId: "s3",
        mode: "walking",
        durationSeconds: null,
        distanceMeters: null,
        status: "missing_location",
        missingReason: "missing_location",
      },
      {
        fromEndpoint: stopEndpointKey("s3"),
        toEndpoint: stopEndpointKey("s4"),
        toStopId: "s4",
        mode: "skip",
        durationSeconds: null,
        distanceMeters: null,
        status: "skipped",
      },
    ]);

    expect(totals.totalDurationSeconds).toBe(2400);
    expect(totals.totalDistanceMeters).toBe(1100);
    expect(totals.estimatedLegCount).toBe(2);
    expect(totals.missingEstimateCount).toBe(1);
    expect(totals.skippedCount).toBe(1);

    const summary = formatTravelTotalsSummary(totals, formatTravelMinutes, formatDistanceMeters);
    expect(summary).toContain("40 min travel");
    expect(summary).toContain("1 leg unestimated (missing pin)");
  });

  it("invalidates route keys on coordinate change and clears geometry key for manual transit or skip", () => {
    const s1 = mkStop("s1", { location: { name: "A", latitude: 38.71, longitude: -9.14 } });
    const s2 = mkStop("s2", { location: { name: "B", latitude: 38.72, longitude: -9.13 } });
    const s2Moved = mkStop("s2", { location: { name: "B2", latitude: 38.75, longitude: -9.18 } });

    const day1 = [{ date: "2027-05-15", stops: [s1, s2], dayNumber: 1, isOutsideTripRange: false }];
    const dayMoved = [{ date: "2027-05-15", stops: [s1, s2Moved], dayNumber: 1, isOutsideTripRange: false }];

    const initial = buildDayConnections(day1, day1, new Map()).connections[0]!;
    const afterMove = buildDayConnections(dayMoved, dayMoved, new Map()).connections[0]!;
    expect(initial.key).toBeTruthy();
    expect(afterMove.key).toBeTruthy();
    expect(afterMove.key).not.toBe(initial.key);

    const transitPref = new Map([
      [travelPairKey(stopEndpointKey("s1"), stopEndpointKey("s2")), { mode: "transit" as const, manualDurationMinutes: 20 }],
    ]);
    expect(buildDayConnections(day1, day1, transitPref).connections[0]!.key).toBeNull();
  });

  it("evaluates overnight arrival transitions and warns before fixed-confirmation date shifts", () => {
    const flight = mkStop("fl-1", {
      dayDate: "2027-05-14",
      category: "flight",
      title: "Overnight Flight",
      start: { date: "2027-05-14", time: "22:00", timeZone: "America/New_York" },
      end: { date: "2027-05-15", time: "08:30", timeZone: "Europe/Lisbon" },
      arrivalLocation: { name: "LIS Airport", latitude: 38.774, longitude: -9.134 },
    });
    const meeting = mkStop("m-1", {
      dayDate: "2027-05-15",
      title: "Morning Tour",
      start: { date: "2027-05-15", time: "08:50", timeZone: "Europe/Lisbon" },
      location: { name: "Downtown", latitude: 38.711, longitude: -9.139 },
    });
    const days: ItineraryDay[] = [
      { date: "2027-05-14", stops: [flight] },
      { date: "2027-05-15", stops: [meeting] },
    ];
    const origin = resolveDayOriginForDate("2027-05-15", meeting, days);
    expect(origin?.endpointKey).toBe(arrivalEndpointKey("fl-1"));

    const legKey = travelPairKey(arrivalEndpointKey("fl-1"), stopEndpointKey("m-1"));
    const evalArrival = evaluateDaySchedule({
      dayDate: "2027-05-15",
      stops: [meeting],
      dayOrigin: origin,
      travelLegsByKey: new Map([
        [
          legKey,
          {
            fromEndpoint: arrivalEndpointKey("fl-1"),
            toEndpoint: stopEndpointKey("m-1"),
            toStopId: "m-1",
            mode: "transit",
            manualDurationMinutes: 35,
            durationSeconds: 35 * 60,
            distanceMeters: null,
            status: "manual",
          },
        ],
      ]),
      bookedStopIds: new Set(["m-1"]),
      tripHomeTimeZone: "Europe/Lisbon",
    });
    expect(evalArrival.allIssues[0]?.kind).toBe("shortfall");
    expect(evalArrival.allIssues[0]?.shortfallMinutes).toBe(15); // 08:30 + 35m = 09:05 vs 08:50

    const shiftAnalysis = analyzeFixedConfirmationShift(
      baseTrip,
      days,
      [],
      "2027-05-16",
      "2027-05-20",
      true,
    );
    expect(shiftAnalysis.fixedOutsideNewDates.map((s) => s.id)).toEqual(["fl-1"]);
    expect(shiftAnalysis.willSplitFixedFromFlexible).toBe(true);
    expect(shiftAnalysis.warningLines.length).toBeGreaterThanOrEqual(2);
  });
});
