import { renderHook, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { ItineraryStop } from "../api/types";
import { travelPairKey } from "./schedulePlanning";
import { useCandidateTravel } from "./useCandidateTravel";
import type { EstimatePreviewLegs, TravelLeg } from "./useDayTravel";

const date = "2026-05-15";

function visit(id: string, longitude: number): ItineraryStop {
  return {
    id, tripId: "trip", dayDate: date, position: 0, category: "activity", title: id, bookings: [],
    createdAt: "", updatedAt: "",
    location: { name: id, latitude: 38.71, longitude },
  };
}

describe("candidate travel", () => {
  it("calculates both proposed legs and clears estimates immediately when the pin changes", async () => {
    const before = visit("before", -9.14);
    const after = visit("after", -9.11);
    const original = visit("candidate", -9.13);
    const stops = [before, after];
    const allDays = [{ date, stops }];
    const estimate = vi.fn<EstimatePreviewLegs>(async (edges) => new Map(
      edges.map((edge): [string, TravelLeg] => [
        travelPairKey(edge.fromEndpoint, edge.toEndpoint),
        { ...edge, toStopId: edge.to, status: "estimated", durationSeconds: 1080, distanceMeters: null },
      ]),
    ));

    const { result, rerender } = renderHook(
      (candidate) => useCandidateTravel(candidate, stops, allDays, 1, undefined, estimate),
      { initialProps: original },
    );
    await waitFor(() => expect(result.current?.size).toBe(2));
    expect(estimate.mock.calls[0]?.[0].map((edge) => [edge.from, edge.to])).toEqual([
      ["before", "candidate"], ["candidate", "after"],
    ]);

    rerender(visit("candidate", -9.129999));
    expect(result.current?.get(travelPairKey("stop:before", "stop:candidate"))?.durationSeconds).toBeUndefined();
    await waitFor(() => expect(estimate).toHaveBeenCalledTimes(2));
    expect(estimate.mock.calls[1]?.[0][0]?.entrance).toEqual([-9.129999, 38.71]);
  });
});
