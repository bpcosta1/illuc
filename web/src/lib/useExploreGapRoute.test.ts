import { renderHook, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { IllucApiClient } from "../api/client";
import type { CalculatedRoute, ItineraryStop } from "../api/types";
import type { ExploreItem } from "./exploreModel";
import { useExploreGapRoute } from "./useExploreGapRoute";

const date = "2027-05-10";
const stop = (id: string, position: number): ItineraryStop => ({
  id, tripId: "trip", dayDate: date, position, category: "activity", title: id,
  location: { name: id, latitude: 38.72, longitude: -9.13 + position / 100 },
  bookings: [], createdAt: "", updatedAt: "",
});
const gap = { date, afterStop: stop("after", 0), beforeStop: stop("before", 1) };
const idea = (latitude: number): ExploreItem => ({
  key: String(latitude), location: { name: "Market", latitude, longitude: -9.125 },
  category: "food", section: "nearby", reason: "Nearby", free: false, indoor: true, dismissed: false,
});
const route: CalculatedRoute = {
  order: [0, 1, 2], durationSeconds: 1920, distanceMeters: 2000, attribution: [],
  geometry: { type: "MultiLineString", coordinates: [] },
  legs: [
    { fromIndex: 1, toIndex: 2, durationSeconds: 1320, distanceMeters: 1300 },
    { fromIndex: 0, toIndex: 1, durationSeconds: 600, distanceMeters: 700 },
  ],
};

function preview() {
  const calculateRoute = vi.fn<IllucApiClient["calculateRoute"]>().mockResolvedValue({ route });
  const api = { calculateRoute };
  const hook = renderHook(
    ({ latitude, revision, enabled }) => useExploreGapRoute(api, "trip", revision, gap, idea(latitude), enabled),
    { initialProps: { latitude: 38.71, revision: 1, enabled: false } },
  );
  return { ...hook, calculateRoute };
}

describe("gap route previews", () => {
  it("uses indexed legs, reuses prior routes and clears estimates immediately on revision changes", async () => {
    const { calculateRoute, result, rerender } = preview();
    expect(calculateRoute).not.toHaveBeenCalled();
    const first = { latitude: 38.71, enabled: true, revision: 1 };
    rerender(first);
    await waitFor(() => expect(result.current.firstSeconds).toBe(600));
    expect(result.current.secondSeconds).toBe(1320);
    rerender({ ...first, latitude: 38.73 });
    await waitFor(() => expect(result.current.loading).toBe(false));
    rerender(first);
    expect(result.current.route).toEqual(route);
    expect(calculateRoute).toHaveBeenCalledTimes(2);
    calculateRoute.mockResolvedValueOnce({ route, tripRevision: 1 });
    rerender({ ...first, revision: 2 });
    expect(result.current.route).toBeUndefined();
    await waitFor(() => expect(result.current.stale).toBe(true));
    expect(result.current.firstSeconds).toBeUndefined();
  });

  it("cancels superseded requests and rejects an incomplete route", async () => {
    const { calculateRoute, result, rerender } = preview();
    calculateRoute.mockImplementationOnce(() => new Promise(() => {}))
      .mockResolvedValueOnce({ route: { ...route, legs: route.legs.slice(1) } });
    rerender({ latitude: 38.71, revision: 1, enabled: true });
    rerender({ latitude: 38.73, revision: 1, enabled: true });
    expect(calculateRoute.mock.calls[0]?.[1].aborted).toBe(true);
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.route).toBeUndefined();
    expect(result.current.secondSeconds).toBeUndefined();
  });
});
