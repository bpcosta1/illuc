import { useEffect, useMemo, useState } from "react";
import { isStaleRevisionError, type IllucApiClient } from "../api/client";
import type { CalculatedRoute, RouteRequest } from "../api/types";
import type { ExploreGap } from "./exploreGaps";
import type { ExploreItem } from "./exploreModel";
import { coordinates, stopExitLocation } from "./maps";

export function useExploreGapRoute(
  api: Pick<IllucApiClient, "calculateRoute">,
  tripId: string,
  revision: number,
  gap: Pick<ExploreGap, "date" | "afterStop" | "beforeStop"> | undefined,
  item: ExploreItem | undefined,
  enabled: boolean,
) {
  const start = coordinates(gap && stopExitLocation(gap.afterStop, gap.date));
  const middle = coordinates(item?.location);
  const end = coordinates(gap?.beforeStop.location);
  const [startLng, startLat] = start ?? [];
  const [placeLng, placeLat] = middle ?? [];
  const [endLng, endLat] = end ?? [];
  const request = useMemo<RouteRequest | undefined>(() => {
    if (!enabled || startLng === undefined || startLat === undefined || placeLng === undefined ||
        placeLat === undefined || endLng === undefined || endLat === undefined) return;
    return {
      tripId,
      expectedRevision: revision,
      mode: "walking",
      optimize: false,
      waypoints: [
        { longitude: startLng, latitude: startLat, fixed: true },
        { longitude: placeLng, latitude: placeLat, fixed: true },
        { longitude: endLng, latitude: endLat, fixed: true },
      ],
    };
  }, [enabled, endLat, endLng, placeLat, placeLng, revision, startLat, startLng, tripId]);

  // Keep only successful routes for the open gap. A new revision invalidates every preview.
  const scope = JSON.stringify([tripId, revision, gap?.afterStop.id, gap?.beforeStop.id]);
  const key = JSON.stringify(request?.waypoints);
  const [cache, setCache] = useState<{ scope: string; routes: Map<string, CalculatedRoute> }>();
  const [failure, setFailure] = useState<{ request: RouteRequest; stale: boolean }>();
  const route = request && cache?.scope === scope ? cache.routes.get(key) : undefined;
  const failed = request && failure?.request === request ? failure : undefined;

  useEffect(() => {
    if (!request || route) return;
    const controller = new AbortController();
    void api.calculateRoute(request, controller.signal).then(({ route: result, tripRevision }) => {
      if (controller.signal.aborted) return;
      const stale = tripRevision != null && tripRevision !== revision;
      if (stale || !validWalkingRoute(result)) {
        setFailure({ request, stale });
        return;
      }
      setCache((previous) => {
        const routes = new Map(previous?.scope === scope ? previous.routes : []);
        routes.set(key, result);
        return { scope, routes };
      });
    }).catch((error: unknown) => {
      if (!controller.signal.aborted) setFailure({ request, stale: isStaleRevisionError(error) });
    });
    return () => controller.abort();
  }, [api, key, request, revision, route, scope]);

  return {
    loading: Boolean(request && !route && !failed),
    stale: Boolean(failed?.stale),
    route,
    firstSeconds: route?.legs.find((leg) => leg.fromIndex === 0)?.durationSeconds,
    secondSeconds: route?.legs.find((leg) => leg.fromIndex === 1)?.durationSeconds,
    points: start && middle && end ? [start, middle, end] : middle ? [middle] : [],
  };
}

function validWalkingRoute(route: CalculatedRoute): boolean {
  return route.order.length === 3 && route.order.every((index, i) => index === i) &&
    route.legs.length === 2 && [0, 1].every((index) => route.legs.some((leg) =>
      leg.fromIndex === index && leg.toIndex === index + 1 &&
      Number.isFinite(leg.durationSeconds) && leg.durationSeconds >= 0,
    ));
}
