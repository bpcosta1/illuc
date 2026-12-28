import { useEffect, useMemo, useState } from "react";
import type { ItineraryDay, ItineraryStop, TravelLegPreference, TripSnapshot } from "../api/types";
import { stopEndpointKey } from "./dayOrigins";
import { travelPairKey } from "./schedulePlanning";
import { buildDayConnections, type Connection, type EstimatePreviewLegs, type TravelLeg } from "./useDayTravel";

export function useCandidateTravel(
  candidate: ItineraryStop | null,
  dayStops: ItineraryStop[],
  allDays: ItineraryDay[],
  position: number,
  preferences: readonly TravelLegPreference[] | undefined,
  estimate: EstimatePreviewLegs | undefined,
  snapshot?: TripSnapshot,
) {
  const edges = useMemo(() => {
    if (!candidate) return [];
    const stops = dayStops.filter((stop) => stop.id !== candidate.id);
    stops.splice(position, 0, candidate);
    const choices = new Map(preferences?.map((item) => [travelPairKey(item.fromEndpoint, item.toEndpoint), item]));
    const { connections } = buildDayConnections([
      { date: candidate.dayDate, stops, dayNumber: 1, isOutsideTripRange: false },
    ], allDays, choices, undefined, snapshot);
    const endpoint = stopEndpointKey(candidate.id);
    return connections.filter((edge) => edge.fromEndpoint === endpoint || edge.toEndpoint === endpoint)
      .map((edge) => ({ ...edge, availableMs: null }));
  }, [allDays, candidate, dayStops, position, preferences, snapshot]);
  const signature = JSON.stringify(edges);
  const routes = useMemo(() => JSON.parse(signature) as Connection[], [signature]);
  const [result, setResult] = useState<{
    routes: Connection[];
    estimate: EstimatePreviewLegs;
    legs: ReadonlyMap<string, TravelLeg>;
  }>();
  useEffect(() => {
    if (!estimate || !routes.length) return;
    const controller = new AbortController();
    const timer = window.setTimeout(async () => {
      const legs = await estimate(routes, controller.signal);
      if (!controller.signal.aborted) setResult({ routes, estimate, legs });
    }, 300);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [estimate, routes]);
  return result?.routes === routes && result.estimate === estimate ? result.legs : undefined;
}
