import { useEffect, useMemo, useRef, useState } from "react";
import { isApiError, type IllucApiClient } from "../api/client";
import type { CalculatedRoute, ItineraryDay, ItineraryStop, MapsConfig, RouteMode, TripSnapshot } from "../api/types";
import { compareLocalMoments, type TripDaySlot } from "./dates";
import { coordinates, stopExitLocation, type Coordinates } from "./maps";

export interface TravelLeg {
  mode: RouteMode | "skip";
  toStopId: string;
  route?: CalculatedRoute;
  shortfallMinutes?: number;
}

interface Connection {
  from: string;
  to: string;
  exit: Coordinates;
  entrance: Coordinates;
  mode: TravelLeg["mode"];
  key: string;
  availableMs: number | null;
}

const pairKey = (from: string, to: string) => JSON.stringify([from, to]);
const routeKey = (mode: string, start: Coordinates, end: Coordinates) =>
  JSON.stringify([mode, start, end]);

// An overnight journey belongs to its departure day, but its exit belongs to the arrival day.
// If several journeys arrive that day, there is no unambiguous starting point.
export function arrivalOrigins(days: ItineraryDay[]) {
  const origins = new Map<string, ItineraryStop | null>();
  for (const day of days) {
    for (const stop of day.stops) {
      if (!stop.end || stop.end.date <= day.date || !stop.arrivalLocation) continue;
      origins.set(stop.end.date, origins.has(stop.end.date) ? null : stop);
    }
  }
  return origins;
}

export function connectionsForDays(
  days: TripDaySlot[],
  modes: Record<string, TravelLeg["mode"]>,
  arrivals = arrivalOrigins(days),
) {
  const edges: Connection[] = [];
  for (const { date, stops: visits } of days) {
    const origin = arrivals.get(date);
    const stops = origin && visits[0]?.id !== origin.id ? [origin, ...visits] : visits;
    for (const [index, stop] of stops.entries()) {
      const next = stops[index + 1];
      if (!next || (next.start && next.start.date !== date)) continue;
      const journey = stop.category === "flight" || stop.category === "transit";
      if ((journey || stop.arrivalLocation) && stop.end && stop.end.date !== date) continue;
      const exit = coordinates(stopExitLocation(stop));
      const entrance = coordinates(next.location);
      if (!exit || !entrance || (exit[0] === entrance[0] && exit[1] === entrance[1])) continue;
      const mode = modes[pairKey(stop.id, next.id)] ?? "walking";
      const availableMs = stop.end?.date === date && next.start
        ? compareLocalMoments(stop.end, next.start)
        : null;
      if (stop === origin && availableMs !== null && availableMs < 0) continue;
      edges.push({ availableMs, from: stop.id, to: next.id, exit, entrance, mode, key: routeKey(mode, exit, entrance) });
    }
  }
  return edges;
}

export function travelBatches(edges: Connection[]) {
  const batches: Connection[][] = [];
  for (const edge of edges) {
    if (edge.mode === "skip") continue;
    const batch = batches.at(-1);
    const prev = batch?.at(-1);
    // Twelve waypoints represent eleven edges. A transport's two ends break a batch.
    if (batch && prev && batch.length < 11 && prev.mode === edge.mode && prev.to === edge.from &&
        prev.entrance[0] === edge.exit[0] && prev.entrance[1] === edge.exit[1]) {
      batch.push(edge);
    } else batches.push([edge]);
  }
  return batches;
}

function section(route: CalculatedRoute, i: number): CalculatedRoute | undefined {
  const leg = route.legs[i];
  const line = route.geometry.coordinates[i];
  if (!leg || !line?.length) return;
  return {
    order: [0, 1],
    legs: [{ ...leg, fromIndex: 0, toIndex: 1 }],
    geometry: { type: "MultiLineString", coordinates: [line] },
    attribution: route.attribution,
    distanceMeters: leg.distanceMeters,
    durationSeconds: leg.durationSeconds,
  };
}

export async function calculateBatch(
  api: Pick<IllucApiClient, "calculateRoute">,
  batch: Connection[],
  signal: AbortSignal,
  onRoute: (key: string, route: CalculatedRoute) => void,
) {
  const first = batch[0];
  if (!first || first.mode === "skip" || signal.aborted) return;
  const points = [first.exit, ...batch.map(edge => edge.entrance)];
  try {
    const { route } = await api.calculateRoute({
      mode: first.mode,
      optimize: false,
      waypoints: points.map(([longitude, latitude]) => ({ longitude, latitude, fixed: true })),
    }, signal);
    if (signal.aborted) return;
    batch.forEach((edge, index) => {
      const part = section(route, index);
      if (part) onRoute(edge.key, part);
    });
  } catch (error) {
    // Isolate an unreachable point without retrying throttled or unavailable providers.
    if (signal.aborted || !isApiError(error) || error.status !== 422 || batch.length < 2) throw error;
    const half = Math.floor(batch.length / 2);
    for (const subset of [batch.slice(0, half), batch.slice(half)]) {
      try {
        await calculateBatch(api, subset, signal, onRoute);
      } catch (partError) {
        if (!isApiError(partError) || partError.status !== 422) throw partError;
      }
    }
  }
}

const preference = "illuc.autoRoute";
function autoRouteEnabled() {
  try { return localStorage.getItem(preference) !== "off"; } catch { return true; }
}

export function useDayTravel(
  api: IllucApiClient,
  snapshot: TripSnapshot | undefined | null,
  days: TripDaySlot[],
  config: MapsConfig | undefined,
  online: boolean,
) {
  const [enabled, setEnabled] = useState(autoRouteEnabled);
  const [modes, setModes] = useState<Record<string, TravelLeg["mode"]>>({});
  const [results, setResults] = useState<Map<string, CalculatedRoute>>(new Map());
  const cache = useRef(new Map<string, CalculatedRoute>());
  const tripId = snapshot?.trip.id;
  const active = Boolean(enabled && tripId && config?.capabilities.routing);
  // Visible day arrays can be rebuilt with every render. Only changes to endpoints,
  // mode or order should cancel in-flight work.
  const arrivals = useMemo(() => arrivalOrigins(snapshot?.days ?? []), [snapshot?.days]);
  const signature = JSON.stringify(connectionsForDays(days, modes, arrivals));
  const edges = useMemo(() => JSON.parse(signature) as Connection[], [signature]);
  const saved = useMemo(() => {
    const result = new Map<string, CalculatedRoute>();
    for (const item of snapshot?.savedRoutes ?? []) {
      item.waypoints.forEach((point, index) => {
        const a: Coordinates = [point.longitude, point.latitude];
        const next = item.waypoints[index + 1];
        if (!next) return;
        const b: Coordinates = [next.longitude, next.latitude];
        const part = section(item.route, index);
        if (part) result.set(routeKey(item.mode, a, b), part);
      });
    }
    return result;
  }, [snapshot?.savedRoutes]);

  useEffect(() => {
    if (!active || !online) return;
    const controller = new AbortController();
    const { signal } = controller;
    async function run() {
      const store = cache.current;
      const missing = edges.filter(edge => !saved.has(edge.key) && !store.has(tripId + edge.key));
      for (const batch of travelBatches(missing)) {
        if (signal.aborted) return;
        try {
          await calculateBatch(api, batch, signal, (key, part) => {
            store.set(tripId + key, part);
            if (store.size > 256) store.delete(store.keys().next().value!);
          });
        } catch (error) {
          if (signal.aborted || !isApiError(error) || error.status !== 422) return;
        } finally {
          if (!signal.aborted) setResults(new Map(store));
        }
      }
    }
    const timer = window.setTimeout(() => void run(), 300);
    return () => { window.clearTimeout(timer); controller.abort(); };
  }, [api, tripId, active, online, edges, saved]);

  const legs = useMemo(() => {
    const result: Record<string, TravelLeg> = {};
    for (const edge of edges) {
      const route = results.get(tripId + edge.key) ?? saved.get(edge.key);
      if (!route && !active) continue;
      const available = edge.availableMs;
      const shortfallMinutes = route && available != null && available >= 0 && route.durationSeconds * 1000 > available
        ? Math.ceil((route.durationSeconds * 1000 - available) / 60_000)
        : undefined;
      result[edge.from] = { toStopId: edge.to, mode: edge.mode, route, shortfallMinutes };
    }
    return result;
  }, [active, edges, results, saved, tripId]);

  // Explicit day calculations also feed the timeline and remain usable when
  // automatic provider requests are disabled.
  function applyDayRoute(day: TripDaySlot, mode: RouteMode, route: CalculatedRoute) {
    const next = { ...modes };
    day.stops.forEach((from, index) => {
      const to = day.stops[index + 1];
      const start = coordinates(stopExitLocation(from));
      const end = coordinates(to?.location);
      const part = section(route, index);
      if (!to || !start || !end || !part) return;
      next[pairKey(from.id, to.id)] = mode;
      cache.current.set(tripId + routeKey(mode, start, end), part);
    });
    setResults(new Map(cache.current));
    setModes(next);
  }
  function setMode(from: string, mode: TravelLeg["mode"]) {
    const edge = edges.find(edge => edge.from === from);
    if (edge) setModes(prev => ({ ...prev, [pairKey(from, edge.to)]: mode }));
  }
  function toggle() {
    try { localStorage.setItem(preference, enabled ? "off" : "on"); } catch { /* Device storage disabled */ }
    setEnabled(!enabled);
  }
  return { legs, setMode, applyDayRoute, enabled, toggle };
}
