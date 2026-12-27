import type { TripDaySlot } from "./dates";
import { useEffect, useRef, useState } from "react";
import { isApiError, type IllucApiClient } from "../api/client";
import type { ItineraryStop, Location, MapPlaceCategory, MapsConfig, RouteLeg, RouteMode, SavedRoute } from "../api/types";
import { readDirectionsProvider, type DirectionsProvider } from "./directions";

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

export const dayColors = ["#111111", "#373737", "#505050"];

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

export const routeModeVerbs: Record<RouteMode, string> = {
  walking: "walk",
  cycling: "cycle",
  driving: "drive",
};

export function formatDistanceMeters(distanceMeters: number): string {
  return distanceMeters < 1000
    ? `${Math.round(distanceMeters)} m`
    : `${(distanceMeters / 1000).toLocaleString(undefined, { maximumFractionDigits: 2 })} km`;
}

export function formatTravelMinutes(durationSeconds: number): string {
  const minutes = Math.round(durationSeconds / 60);
  if (minutes <= 0) return "<1 min";
  if (minutes < 60) return `${minutes} min`;
  const hrs = Math.floor(minutes / 60);
  const rem = minutes % 60;
  return rem === 0 ? `${hrs} hr` : `${hrs} hr ${rem} min`;
}

export function formatTravelLegLabel(
  mode: RouteMode,
  route: Pick<RouteLeg, "distanceMeters" | "durationSeconds">,
): string {
  return `${formatTravelMinutes(route.durationSeconds)} ${routeModeVerbs[mode]} · ${formatDistanceMeters(route.distanceMeters)}`;
}

const osmEngineByMode: Record<RouteMode, string> = {
  walking: "fossgis_osrm_foot",
  cycling: "fossgis_osrm_bike",
  driving: "fossgis_osrm_car",
};

const googleModeByRoute: Record<RouteMode, string> = {
  walking: "walking",
  cycling: "bicycling",
  driving: "driving",
};

const appleModeByRoute: Record<RouteMode, string> = {
  walking: "walking",
  cycling: "cycling",
  driving: "driving",
};

function locationQuery(location?: Location | null): string | null {
  if (!location) return null;
  const coords = coordinates(location);
  if (coords) return `${coords[1]},${coords[0]}`;
  const address = location.address?.trim();
  const name = location.name?.trim();
  if (name && address && !address.toLowerCase().includes(name.toLowerCase())) {
    return `${name}, ${address}`;
  }
  return address || name || null;
}

export interface DirectionsHandoff {
  url: string;
  includesOrigin: boolean;
  includesMode: boolean;
  label: "Directions" | "Open destination";
}

/**
 * Builds an external directions handoff describing whether origin and planned mode
 * are preserved by the target provider, using only coordinates or address/place name.
 * Never includes stop titles, visit notes, or booking details.
 */
export function buildDirectionsHandoff(
  destination?: Location | null,
  origin?: Location | null,
  mode: RouteMode = "walking",
  provider: DirectionsProvider = readDirectionsProvider(),
): DirectionsHandoff | null {
  if (!destination) return null;
  const destCoords = coordinates(destination);
  const originCoords = coordinates(origin);
  const destQuery = locationQuery(destination);
  const originQuery = locationQuery(origin);
  if (!destQuery) return null;

  if (provider === "apple") {
    const params = new URLSearchParams({
      destination: destQuery,
      mode: appleModeByRoute[mode],
    });
    const includesOrigin = Boolean(originQuery);
    if (originQuery) params.set("source", originQuery);
    return {
      url: `https://maps.apple.com/directions?${params.toString()}`,
      includesOrigin,
      includesMode: true,
      label: includesOrigin ? "Directions" : "Open destination",
    };
  }

  if (provider === "osm") {
    if (destCoords && originCoords) {
      const engine = osmEngineByMode[mode];
      return {
        url: `https://www.openstreetmap.org/directions?engine=${engine}&route=${originCoords[1]},${originCoords[0]};${destCoords[1]},${destCoords[0]}`,
        includesOrigin: true,
        includesMode: true,
        label: "Directions",
      };
    }
    if (destCoords) {
      return {
        url: `https://www.openstreetmap.org/directions?to=${destCoords[1]},${destCoords[0]}`,
        includesOrigin: false,
        includesMode: false,
        label: "Open destination",
      };
    }
    return {
      url: `https://www.openstreetmap.org/directions?to=${encodeURIComponent(destQuery)}`,
      includesOrigin: false,
      includesMode: false,
      label: "Open destination",
    };
  }

  if (provider === "waze") {
    const url = destCoords
      ? `https://waze.com/ul?ll=${destCoords[1]},${destCoords[0]}&navigate=yes`
      : `https://waze.com/ul?q=${encodeURIComponent(destQuery)}&navigate=yes`;
    return {
      url,
      includesOrigin: false,
      includesMode: false,
      label: "Open destination",
    };
  }

  // Default: Google Maps
  const params = new URLSearchParams({
    api: "1",
    destination: destQuery,
    travelmode: googleModeByRoute[mode],
  });
  const includesOrigin = Boolean(originQuery);
  if (originQuery) params.set("origin", originQuery);
  return {
    url: `https://www.google.com/maps/dir/?${params.toString()}`,
    includesOrigin,
    includesMode: true,
    label: includesOrigin ? "Directions" : "Open destination",
  };
}

/**
 * Builds an external directions link using only coordinates or address/place name.
 * Never includes stop titles, visit notes, or booking details.
 */
export function buildDirectionsUrl(
  destination?: Location | null,
  origin?: Location | null,
  mode: RouteMode = "walking",
  provider: DirectionsProvider = readDirectionsProvider(),
): string | null {
  return buildDirectionsHandoff(destination, origin, mode, provider)?.url ?? null;
}

export function stopExitLocation(stop?: ItineraryStop | null, dayDate?: string): Location | null {
  if (!stop) return null;
  if (stop.category === "flight" || stop.category === "transit") {
    if (dayDate && stop.end?.date && stop.end.date > dayDate) {
      return null;
    }
    return stop.arrivalLocation ?? null;
  }
  return stop.arrivalLocation ?? stop.location ?? null;
}

export function resolvePrecedingOriginForStop(
  dayDate: string,
  stopsOnDay: ItineraryStop[],
  stopIndex: number,
  arrivalContinuations: ItineraryStop[] = [],
): { origin: Location | null; fromStopId?: string } {
  if (stopIndex > 0) {
    const prev = stopsOnDay[stopIndex - 1];
    return {
      origin: stopExitLocation(prev, dayDate),
      fromStopId: prev?.id,
    };
  }
  if (stopIndex === 0 && arrivalContinuations.length === 1) {
    const arrival = arrivalContinuations[0]!;
    return {
      origin: arrival.arrivalLocation ?? null,
      fromStopId: arrival.id,
    };
  }
  return { origin: null };
}

export function routeKey(day: TripDaySlot | undefined, mode: RouteMode) {
  return JSON.stringify([day?.date, mode, ...(day?.stops.map((stop) => [stop.id, coordinates(stop.location)]) ?? [])]);
}

