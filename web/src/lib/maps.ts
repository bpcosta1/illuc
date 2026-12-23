import type { TripDaySlot } from "./dates";
import { useEffect, useRef, useState } from "react";
import { isApiError, type IllucApiClient } from "../api/client";
import type { ItineraryStop, Location, MapPlaceCategory, MapsConfig, RouteLeg, RouteMode, SavedRoute } from "../api/types";

export const EXPLORE_CATEGORIES: Record<MapPlaceCategory, string> = {
  sights: "Sights",
  food: "Food & drink",
  outdoors: "Outdoors",
  lodging: "Stays",
  shopping: "Shopping",
  transport: "Transport",
};

export type Coordinates = [longitude: number, latitude: number];
export interface MapBounds {
  west: number;
  south: number;
  east: number;
  north: number;
}

export const dayColors = ["#006d65", "#9d3e2e", "#4759a0", "#805716", "#743b78", "#376423"];

export function coordinates(location?: Location | null): Coordinates | null {
  if (location?.latitude == null || location.longitude == null) return null;
  return [location.longitude, location.latitude];
}

const wrapLongitude = (lng: number) => ((lng + 180) % 360 + 360) % 360 - 180;

/** Return the shortest longitudinal arc containing the pins. */
export function pinExtent(points: Coordinates[]): [Coordinates, Coordinates] {
  const longitudes = points.map(([lng]) => wrapLongitude(lng)).sort((a, b) => a - b);
  let largestGap = -1;
  let west = longitudes[0]!;
  let south = 90;
  let north = -90;
  for (const [, lat] of points) {
    south = Math.min(south, lat);
    north = Math.max(north, lat);
  }
  for (const [index, lng] of longitudes.entries()) {
    const next = longitudes[index + 1] ?? longitudes[0]! + 360;
    if (next - lng > largestGap) {
      largestGap = next - lng;
      west = wrapLongitude(next);
    }
  }
  return [[west, south], [west + 360 - largestGap, north]];
}

export function viewportQueries(bounds: MapBounds): MapBounds[] {
  const { south, north } = bounds;
  const span = bounds.east - bounds.west;
  if (span <= 0 || span > 5 || north <= south || north - south > 5) return [];
  const west = wrapLongitude(bounds.west);
  const east = west + span;
  return east > 180
    ? [{ west, east: 180, south, north }, { west: -180, east: east - 360, south, north }]
    : [{ west, east, south, north }];
}

export function routeMatches(saved: SavedRoute, mode: RouteMode, stops: ItineraryStop[]) {
  return saved.mode === mode && saved.waypoints.length === stops.length &&
    saved.waypoints.every((point, index) => {
      const stop = stops[index];
      return Boolean(stop && point.stopId === stop.id &&
        point.latitude === stop.location?.latitude && point.longitude === stop.location?.longitude);
    });
}

export function travelSummary({ distanceMeters, durationSeconds }: Pick<RouteLeg, "distanceMeters" | "durationSeconds">) {
  const distance = distanceMeters < 1000
    ? `${Math.round(distanceMeters)} m`
    : `${(distanceMeters / 1000).toLocaleString(undefined, { maximumFractionDigits: 1 })} km`;
  const minutes = Math.round(durationSeconds / 60);
  const time = minutes === 0 ? "<1 min" : minutes < 60 ? `${minutes} min` :
    `${Math.floor(minutes / 60)} hr ${minutes % 60} min`;
  return `${distance} · ${time}`;
}

export function mapError(error: unknown) {
  if (!isApiError(error)) return "The map request could not be completed. Try again.";
  if (error.status === 429) {
    const seconds = Math.max(1, Math.ceil(((error.retryAt ?? Date.now() + 30_000) - Date.now()) / 1000));
    return `Map services are busy. Try again in ${seconds} seconds.`;
  }
  if (error.status === 503) return "This map service is currently unavailable.";
  if (error.status === 502 || error.status === 504) return "The map service did not respond. Try again.";
  return error.message;
}

type ConfigResult = { config?: MapsConfig; error?: string };

export function useMapsConfig(api: IllucApiClient, enabled = true) {
  const [result, setResult] = useState<ConfigResult>();
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    if (!enabled) return;
    const controller = new AbortController();
    void api.getMapsConfig(controller.signal).then((config) => {
      if (!controller.signal.aborted) setResult({ config });
    }).catch((error: unknown) => {
      if (!controller.signal.aborted) setResult({ error: mapError(error) });
    });
    return () => controller.abort();
  }, [api, attempt, enabled]);
  return { ...result, retry: () => { setResult(undefined); setAttempt((value) => value + 1); } };
}

export function useMapRequest() {
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);
  function cancel() {
    request.current?.abort();
  }
  async function run<T>(
    load: (signal: AbortSignal) => Promise<T>,
    update: (result: T) => void,
    fail: (error: unknown) => void,
  ) {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    try {
      const result = await load(controller.signal);
      if (!controller.signal.aborted) update(result);
    } catch (error) {
      if (!controller.signal.aborted) fail(error);
    }
  }
  return { run, cancel };
}

export const routeModes: Record<RouteMode, string> = { walking: "Walking", cycling: "Cycling", driving: "Driving" };

export function routeKey(day: TripDaySlot | undefined, mode: RouteMode) {
  return JSON.stringify([day?.date, mode, ...(day?.stops.map((stop) => [stop.id, coordinates(stop.location)]) ?? [])]);
}

