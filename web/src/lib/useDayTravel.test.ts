import { describe, expect, it, vi } from "vitest";
import { ApiError } from "../api/client";
import type { ItineraryStop, RouteRequest, RouteResponse } from "../api/types";
import { buildDayConnections, calculateBatch, connectionsForDays, travelBatches } from "./useDayTravel";

const date = "2027-05-15";
const point = (latitude: number) => ({ name: "Porto", latitude, longitude: -8 });
const stop = (position: number, patch: Partial<ItineraryStop> = {}): ItineraryStop => ({
  position, tripId: "test", title: "Private title", id: String(position), dayDate: date,
  category: "activity", location: point(position), bookings: [], createdAt: "", updatedAt: "", ...patch,
});
const day = (stops: ItineraryStop[]) => ({ stops, date, isOutsideTripRange: false, dayNumber: 1 });
const sample = (n: number) => Array.from({ length: n }, (_, i) => stop(i));

describe("visible day travel", () => {
  it("bypasses skipped visits and estimates travel from the delayed departure", () => {
    const today = day([
      stop(0, { start: { date, time: "09:00" }, durationMinutes: 45, progress: "delayed", departureTime: "10:00" }),
      stop(1, { progress: "skipped" }),
      stop(2, { start: { date, time: "10:10" } }),
    ]);
    const { connections } = buildDayConnections([today], [today], new Map());
    expect(connections).toMatchObject([{ from: "0", to: "2", availableMs: 600_000, departureTime: "10:00" }]);
  });

  it("breaks at missing points and day boundaries", () => {
    const edges = connectionsForDays([day([stop(1), stop(2, { location: null }), stop(3)]), day([stop(4), stop(5)])], {});
    expect(edges.map(e => e.from)).toEqual(["4"]);
  });

  it("never batches across days even if their adjacent endpoints are identical", () => {
    const secondDay = "2027-05-17";
    const edges = connectionsForDays([
      day([stop(0), stop(1)]),
      { ...day([stop(1), stop(2)]), date: secondDay },
    ], {});
    expect(travelBatches(edges).map(batch => batch[0]?.date)).toEqual([date, secondDay]);
  });

  it("walks to the station and resumes at the arrival point only on that day", () => {
    const train = stop(1, { category: "transit", arrivalLocation: point(10) });
    const connections = () => connectionsForDays([day([stop(0), train, stop(2)])], {});
    expect(travelBatches(connections()).map(b => b.length)).toEqual([1, 1]);
    expect(connections()[1]?.exit).toEqual([-8, 10]);
    train.end = { date: "2027-05-16", time: "08:00" };
    expect(connections()).toHaveLength(1);
    train.end = null;
    train.arrivalLocation = null;
    expect(connections()).toHaveLength(1);
  });

  it("resumes at the arrival airport on the correct day", () => {
    const tomorrow = "2027-05-16";
    const flight = stop(1, { category: "flight", arrivalLocation: point(10), end: { date: tomorrow, time: "07:00" } });
    const first = stop(2, { dayDate: tomorrow, start: { date: tomorrow, time: "07:10" } });
    const legs = connectionsForDays([day([flight]), { ...day([first]), date: tomorrow }], {});
    expect(legs).toMatchObject([{ from: "1", to: "2", exit: [-8, 10], availableMs: 600_000 }]);
  });

  it("overlaps the twelfth point and respects per-connection overrides", () => {
    const edges = connectionsForDays([day(sample(13))], {});
    const batches = travelBatches(edges);
    expect(batches.map(b => b.length)).toEqual([11, 1]);
    expect(batches[0]?.at(-1)?.entrance).toEqual(batches[1]?.[0]?.exit);
    const modes = { '["1","2"]': "skip", '["2","3"]': "driving" } as const;
    expect(travelBatches(connectionsForDays([day(sample(5))], modes)).map(b => b[0]?.mode))
      .toEqual(["walking", "driving", "walking"]);
  });

  it("isolates an unroutable leg and sends coordinates only", async () => {
    const edges = connectionsForDays([day(sample(4))], {});
    const calculateRoute = vi.fn(async ({ waypoints }: RouteRequest): Promise<RouteResponse> => {
      expect(waypoints.every(w => !w.stopId && w.fixed)).toBe(true);
      const points = waypoints.map(w => w.latitude!);
      if (points.includes(1) && points.includes(2)) {
        throw new ApiError({ kind: "validation", code: "no_route", status: 422, message: "No route" });
      }
      return { route: {
        order: points.map((_, index) => index), attribution: ["Test"], distanceMeters: 100, durationSeconds: 80,
        geometry: { type: "MultiLineString", coordinates: points.slice(1).map((p, index) => [[-8, points[index]!], [-8, p]]) },
        legs: points.slice(1).map((_, index) => ({ fromIndex: index, toIndex: index + 1, distanceMeters: 100, durationSeconds: 80 })),
      } };
    });
    const publish = vi.fn();
    const controller = new AbortController();
    await calculateBatch({ calculateRoute }, edges, controller.signal, publish);
    expect(publish.mock.calls.map(args => args[0])).toEqual([edges[0]?.key, edges[2]?.key]);
    publish.mockClear();
    const pending = calculateBatch({ calculateRoute }, edges.slice(0, 1), controller.signal, publish);
    controller.abort();
    await pending;
    expect(publish).not.toHaveBeenCalled();
  });
});
