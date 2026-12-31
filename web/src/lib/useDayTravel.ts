import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { isApiError, isStaleRevisionError, type IllucApiClient } from "../api/client";
import type {
  CalculatedRoute,
  ItineraryDay,
  ItineraryStop,
  Location,
  MapsConfig,
  RouteMode,
  TransitRoute,
  TravelLegMode,
  TravelLegPreference,
  TripSnapshot,
} from "../api/types";
import { compareLocalMoments, type TripDaySlot } from "./dates";
import {
  extractBaselineStayOrigins,
  resolveArrivalOrigins,
  resolveDayOriginForDate,
  stopEndpointKey,
  type DayOrigin,
  type StayOriginSource,
} from "./dayOrigins";
import { coordinates, stopExitLocation, type Coordinates } from "./maps";
import {
  resolveEffectiveEndMoment,
  travelPairKey,
  type MissingEstimateReason,
  type TravelLegEstimateStatus,
  type TravelLegSummary,
} from "./schedulePlanning";

export interface TravelLeg extends TravelLegSummary {
  date: string;
  fromLocation?: Location | null;
  toLocation?: Location | null;
  fromTitle: string;
  toTitle: string;
}

export interface TravelChoiceInput {
  mode: TravelLegMode;
  manualDurationMinutes?: number | null;
}

export interface Connection {
  date: string;
  from: string; // legacy key (stopId or origin sourceId)
  to: string; // stopId
  fromEndpoint: string;
  toEndpoint: string;
  fromTitle: string;
  toTitle: string;
  fromLocation: Location | null;
  toLocation: Location | null;
  exit: Coordinates | null;
  entrance: Coordinates | null;
  mode: TravelLegMode;
  manualDurationMinutes: number | null;
  key: string | null; // route cache key when routable
  transitKey: string | null; // transit preview cache key when mode === "transit" without manual override
  departureDate: string;
  departureTime: string | null;
  departureTimeZone: string | null;
  availableMs: number | null;
}

const pairKey = (from: string, to: string) => JSON.stringify([from, to]);
const routeKey = (mode: string, start: Coordinates, end: Coordinates) =>
  JSON.stringify([mode, start, end]);

function quantizeTime30(time: string | null): string {
  if (!time || !/^\d{2}:\d{2}$/.test(time)) return "default";
  const [hh, mm] = time.split(":");
  const bucket = Math.floor(Number(mm) / 30) * 30;
  return `${hh}:${String(bucket).padStart(2, "0")}`;
}

function transitRouteKey(
  start: Coordinates,
  end: Coordinates,
  departureDate: string,
  departureTime: string | null,
  timeZone: string | null,
): string {
  return JSON.stringify([
    "transit",
    start[0].toFixed(4),
    start[1].toFixed(4),
    end[0].toFixed(4),
    end[1].toFixed(4),
    departureDate,
    quantizeTime30(departureTime),
    timeZone ?? "",
  ]);
}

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

function isRoutableMode(mode: TravelLegMode): mode is RouteMode {
  return mode === "walking" || mode === "cycling" || mode === "driving";
}

function sameCoordinates(a: Coordinates | null, b: Coordinates | null): boolean {
  if (!a || !b) return false;
  return Math.abs(a[0] - b[0]) < 1e-5 && Math.abs(a[1] - b[1]) < 1e-5;
}

export function buildDayConnections(
  days: TripDaySlot[],
  allDays: readonly ItineraryDay[],
  preferences: ReadonlyMap<string, TravelChoiceInput>,
  stays: readonly StayOriginSource[] = extractBaselineStayOrigins(allDays),
  snapshot?: Pick<TripSnapshot, "days" | "stays" | "transports"> & {
    trip?: Pick<TripSnapshot["trip"], "homeTimeZone">;
  },
): { connections: Connection[]; originsByDate: Map<string, DayOrigin> } {
  const edges: Connection[] = [];
  const originsByDate = new Map<string, DayOrigin>();
  const arrivals = resolveArrivalOrigins(allDays);
  const homeTimeZone = snapshot?.trip?.homeTimeZone ?? null;

  for (const { date, stops } of days) {
    const visits = stops.filter((stop) => stop.progress !== "skipped");
    const first = visits[0];
    const origin = resolveDayOriginForDate(date, first, allDays, stays, arrivals, snapshot);
    if (origin && first) {
      originsByDate.set(date, origin);
      const fromEndpoint = origin.endpointKey;
      const toEndpoint = stopEndpointKey(first.id);
      const pref =
        preferences.get(travelPairKey(fromEndpoint, toEndpoint)) ??
        preferences.get(pairKey(origin.sourceId, first.id));
      const mode: TravelLegMode = pref?.mode ?? "walking";
      const manualDurationMinutes = mode === "transit" ? (pref?.manualDurationMinutes ?? null) : null;
      const exit = coordinates(origin.location);
      const entrance = coordinates(first.location);
      const samePoint = sameCoordinates(exit, entrance);
      if (!samePoint) {
        const availableMs =
          origin.readyMoment && origin.readyMoment.date === date && first.start
            ? compareLocalMoments(origin.readyMoment, first.start)
            : null;
        const departureTime = origin.readyMoment?.date === date ? origin.readyMoment.time : null;
        const departureTimeZone =
          origin.readyMoment?.timeZone ??
          origin.location?.metadata?.timeZone ??
          first.start?.timeZone ??
          homeTimeZone;
        edges.push({
          date,
          from: origin.sourceId,
          to: first.id,
          fromEndpoint,
          toEndpoint,
          fromTitle: origin.title,
          toTitle: first.title,
          fromLocation: origin.location,
          toLocation: first.location ?? first.arrivalLocation ?? null,
          exit,
          entrance,
          mode,
          manualDurationMinutes,
          key: exit && entrance && isRoutableMode(mode) ? routeKey(mode, exit, entrance) : null,
          transitKey:
            exit && entrance && mode === "transit" && manualDurationMinutes == null
              ? transitRouteKey(exit, entrance, date, departureTime, departureTimeZone)
              : null,
          departureDate: date,
          departureTime,
          departureTimeZone,
          availableMs,
        });
      }
    }

    for (let index = 0; index < visits.length - 1; index += 1) {
      const stop = visits[index]!;
      const next = visits[index + 1]!;
      if (next.start && next.start.date !== date) continue;
      const journey = stop.category === "flight" || stop.category === "transit";
      if ((journey || stop.arrivalLocation) && stop.end && stop.end.date !== date) continue;

      const exitLoc = stopExitLocation(stop, date);
      const entranceLoc = next.location ?? next.arrivalLocation ?? null;
      const exit = coordinates(exitLoc);
      const entrance = coordinates(next.location);
      if (sameCoordinates(exit, entrance)) continue;

      const fromEndpoint = stopEndpointKey(stop.id);
      const toEndpoint = stopEndpointKey(next.id);
      const pref =
        preferences.get(travelPairKey(fromEndpoint, toEndpoint)) ??
        preferences.get(pairKey(stop.id, next.id));
      const mode: TravelLegMode = pref?.mode ?? "walking";
      const manualDurationMinutes = mode === "transit" ? (pref?.manualDurationMinutes ?? null) : null;
      const effectiveEnd = resolveEffectiveEndMoment(stop);
      const availableMs =
        effectiveEnd && effectiveEnd.date === date && next.start
          ? compareLocalMoments(effectiveEnd, next.start)
          : null;
      const departureTime = effectiveEnd?.date === date ? effectiveEnd.time : null;
      const departureTimeZone =
        effectiveEnd?.timeZone ??
        exitLoc?.metadata?.timeZone ??
        next.start?.timeZone ??
        homeTimeZone;
      edges.push({
        date,
        from: stop.id,
        to: next.id,
        fromEndpoint,
        toEndpoint,
        fromTitle: stop.title,
        toTitle: next.title,
        fromLocation: exitLoc,
        toLocation: entranceLoc,
        exit,
        entrance,
        mode,
        manualDurationMinutes,
        key: exit && entrance && isRoutableMode(mode) ? routeKey(mode, exit, entrance) : null,
        transitKey:
          exit && entrance && mode === "transit" && manualDurationMinutes == null
            ? transitRouteKey(exit, entrance, date, departureTime, departureTimeZone)
            : null,
        departureDate: date,
        departureTime,
        departureTimeZone,
        availableMs,
      });
    }
  }

  return { connections: edges, originsByDate };
}

/**
 * Legacy helper preserved for existing unit tests: returns only routable coordinate pairs.
 */
export function connectionsForDays(
  days: TripDaySlot[],
  modes: Record<string, TravelLegMode>,
  arrivals = arrivalOrigins(days),
) {
  const prefMap = new Map<string, TravelChoiceInput>();
  for (const [key, mode] of Object.entries(modes)) {
    prefMap.set(key, { mode });
  }
  const edges: Array<{
    date: string;
    from: string;
    to: string;
    exit: Coordinates;
    entrance: Coordinates;
    mode: TravelLegMode;
    key: string;
    availableMs: number | null;
  }> = [];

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
      const availableMs =
        stop.end?.date === date && next.start
          ? compareLocalMoments(stop.end, next.start)
          : null;
      if (stop === origin && availableMs !== null && availableMs < 0) continue;
      edges.push({
        date,
        availableMs,
        from: stop.id,
        to: next.id,
        exit,
        entrance,
        mode,
        key: routeKey(mode, exit, entrance),
      });
    }
  }
  return edges;
}

export function travelBatches<
  T extends {
    date: string;
    from: string;
    to: string;
    exit: Coordinates | null;
    entrance: Coordinates | null;
    mode: TravelLegMode;
    key: string | null;
  },
>(edges: T[]): T[][] {
  const batches: T[][] = [];
  for (const edge of edges) {
    if (!isRoutableMode(edge.mode) || !edge.exit || !edge.entrance || !edge.key) continue;
    const batch = batches.at(-1);
    const prev = batch?.at(-1);
    // Twelve waypoints represent eleven edges. A transport's two ends break a batch.
    if (
      batch &&
      prev &&
      prev.entrance &&
      batch.length < 11 &&
      prev.date === edge.date &&
      prev.mode === edge.mode &&
      prev.to === edge.from &&
      sameCoordinates(prev.entrance, edge.exit)
    ) {
      batch.push(edge);
    } else {
      batches.push([edge]);
    }
  }
  return batches;
}

function section(route: CalculatedRoute, i: number): CalculatedRoute | undefined {
  const leg = route.legs[i];
  const line = route.geometry.coordinates[i];
  if (!leg || !line || line.length < 2) return;
  return {
    order: [0, 1],
    legs: [{ ...leg, fromIndex: 0, toIndex: 1 }],
    geometry: { type: "MultiLineString", coordinates: [line] },
    attribution: route.attribution,
    distanceMeters: leg.distanceMeters,
    durationSeconds: leg.durationSeconds,
  };
}

export async function calculateBatch<
  T extends {
    exit: Coordinates | null;
    entrance: Coordinates | null;
    mode: TravelLegMode;
    key: string | null;
  },
>(
  api: Pick<IllucApiClient, "calculateRoute">,
  batch: T[],
  signal: AbortSignal,
  onRoute: (key: string, route: CalculatedRoute) => void,
  reserveRequest: () => boolean = () => true,
  onFailed?: (keys: string[]) => void,
) {
  const first = batch[0];
  if (
    !first ||
    !isRoutableMode(first.mode) ||
    !first.exit ||
    signal.aborted ||
    !reserveRequest()
  ) {
    return;
  }
  const points = [first.exit, ...batch.map((edge) => edge.entrance!)];
  try {
    const { route } = await api.calculateRoute(
      {
        mode: first.mode,
        optimize: false,
        waypoints: points.map(([longitude, latitude]) => ({ longitude, latitude, fixed: true })),
      },
      signal,
    );
    if (signal.aborted) return;
    const missingKeys: string[] = [];
    batch.forEach((edge, index) => {
      const legIndex = route.legs.findIndex(
        (leg) => leg.fromIndex === index && leg.toIndex === index + 1,
      );
      const part = section(route, legIndex);
      if (part && edge.key) onRoute(edge.key, part);
      else if (edge.key) missingKeys.push(edge.key);
    });
    if (missingKeys.length > 0) onFailed?.(missingKeys);
  } catch (error) {
    // Isolate an unreachable point without retrying throttled or unavailable providers.
    if (signal.aborted || !isApiError(error) || error.status !== 422 || batch.length < 2) {
      if (!signal.aborted) {
        onFailed?.(batch.map((edge) => edge.key).filter((k): k is string => Boolean(k)));
      }
      throw error;
    }
    const half = Math.floor(batch.length / 2);
    for (const subset of [batch.slice(0, half), batch.slice(half)]) {
      try {
        await calculateBatch(api, subset, signal, onRoute, reserveRequest, onFailed);
      } catch (partError) {
        if (!isApiError(partError) || partError.status !== 422) throw partError;
      }
    }
  }
}

function describeLeg(
  edge: Connection,
  route: CalculatedRoute | undefined,
  transitRoute: TransitRoute | undefined,
  { loading, failed, transitLoading, transitFailed, routingSupported, transitSupported, enabled, online }: {
    loading: boolean;
    failed: boolean;
    transitLoading: boolean;
    transitFailed: boolean;
    routingSupported: boolean;
    transitSupported: boolean;
    enabled: boolean;
    online: boolean;
  },
): TravelLeg {
  let status: TravelLegEstimateStatus;
  let missingReason: MissingEstimateReason | undefined;
  let durationSeconds: number | null = null;
  let distanceMeters: number | null = null;

  if (edge.mode === "skip") {
    status = "skipped";
  } else if (edge.mode === "transit") {
    if (edge.manualDurationMinutes != null && edge.manualDurationMinutes > 0) {
      status = "manual";
      durationSeconds = edge.manualDurationMinutes * 60;
    } else if (!edge.exit || !edge.entrance) {
      status = "missing_location";
      missingReason = "missing_location";
    } else if (transitRoute) {
      status = "estimated";
      durationSeconds = transitRoute.durationSeconds;
    } else if (transitLoading) {
      status = "loading";
    } else if (transitFailed) {
      status = "failed";
      missingReason = "route_failed";
    } else if (!transitSupported) {
      status = "disabled";
      missingReason = "routing_disabled";
    } else if (!online) {
      status = "disabled";
      missingReason = "offline";
    } else {
      status = "loading";
    }
  } else if (!edge.exit || !edge.entrance) {
    status = "missing_location";
    missingReason = "missing_location";
  } else if (route) {
    status = "estimated";
    durationSeconds = route.durationSeconds;
    distanceMeters = route.distanceMeters;
  } else if (loading) {
    status = "loading";
  } else if (failed) {
    status = "failed";
    missingReason = "route_failed";
  } else if (!routingSupported) {
    status = "disabled";
    missingReason = "routing_disabled";
  } else if (!enabled) {
    status = "disabled";
    missingReason = "auto_routing_off";
  } else if (!online) {
    status = "disabled";
    missingReason = "offline";
  } else {
    status = "loading";
  }

  return {
    date: edge.date,
    fromEndpoint: edge.fromEndpoint,
    toEndpoint: edge.toEndpoint,
    toStopId: edge.to,
    fromTitle: edge.fromTitle,
    toTitle: edge.toTitle,
    fromLocation: edge.fromLocation,
    toLocation: edge.toLocation,
    mode: edge.mode,
    manualDurationMinutes: edge.manualDurationMinutes,
    route,
    transitRoute,
    durationSeconds,
    distanceMeters,
    status,
    missingReason,
  };
}

export type EstimatePreviewLegs = (
  edges: Connection[],
  signal: AbortSignal,
) => Promise<ReadonlyMap<string, TravelLeg>>;

const preference = "illuc.autoRoute";
function autoRouteEnabled() {
  try {
    return localStorage.getItem(preference) !== "off";
  } catch {
    return true;
  }
}

export interface UseDayTravelOptions {
  canEdit?: boolean;
  onSnapshotUpdated?: (snapshot: TripSnapshot) => void;
  onPreferenceError?: (message: string, isConflict: boolean) => void;
  stays?: readonly StayOriginSource[];
}

export function useDayTravel(
  api: IllucApiClient,
  snapshot: TripSnapshot | undefined | null,
  days: TripDaySlot[],
  config: MapsConfig | undefined,
  online: boolean,
  options: UseDayTravelOptions = {},
) {
  const { canEdit = true, onSnapshotUpdated, onPreferenceError, stays } = options;
  const [enabled, setEnabled] = useState(autoRouteEnabled);
  const [localOverridesByTrip, setLocalOverridesByTrip] = useState<
    Record<string, Record<string, TravelChoiceInput>>
  >({});
  const [results, setResults] = useState<Map<string, CalculatedRoute>>(new Map());
  const [failedKeys, setFailedKeys] = useState<Set<string>>(new Set());
  const [loadingKeys, setLoadingKeys] = useState<Set<string>>(new Set());
  const cache = useRef(new Map<string, CalculatedRoute>());
  const [transitResults, setTransitResults] = useState<Map<string, TransitRoute>>(new Map());
  const [transitFailedKeys, setTransitFailedKeys] = useState<Set<string>>(new Set());
  const [transitLoadingKeys, setTransitLoadingKeys] = useState<Set<string>>(new Set());
  const transitCache = useRef(new Map<string, TransitRoute>());
  const latestSnapshotRef = useRef(snapshot);
  useEffect(() => {
    latestSnapshotRef.current = snapshot;
  }, [snapshot]);

  const tripId = snapshot?.trip.id;
  const routingSupported = Boolean(config?.capabilities.routing);
  const transitSupported = Boolean(config?.capabilities.transitRouting);

  const preferenceMap = useMemo(() => {
    const map = new Map<string, TravelChoiceInput>();
    for (const pref of snapshot?.travelLegPreferences ?? []) {
      map.set(travelPairKey(pref.fromEndpoint, pref.toEndpoint), {
        mode: pref.mode,
        manualDurationMinutes: pref.manualDurationMinutes ?? null,
      });
    }
    const tripOverrides = tripId ? localOverridesByTrip[tripId] : undefined;
    if (tripOverrides) {
      for (const [key, value] of Object.entries(tripOverrides)) {
        map.set(key, value);
      }
    }
    return map;
  }, [snapshot?.travelLegPreferences, localOverridesByTrip, tripId]);

  const active = Boolean(enabled && tripId && routingSupported);
  const allDays = useMemo(() => snapshot?.days ?? [], [snapshot?.days]);
  const effectiveStays = useMemo(
    () => stays ?? extractBaselineStayOrigins(allDays),
    [stays, allDays],
  );

  // Visible day arrays can be rebuilt with every render. Only changes to endpoints,
  // coordinates, mode or order should cancel in-flight work or invalidate geometry.
  const built = useMemo(
    () => buildDayConnections(days, allDays, preferenceMap, effectiveStays, snapshot ?? undefined),
    [days, allDays, preferenceMap, effectiveStays, snapshot],
  );
  const signature = JSON.stringify(built.connections);
  const edges = useMemo(() => JSON.parse(signature) as Connection[], [signature]);
  const originsByDate = built.originsByDate;

  const saved = useMemo(() => {
    const result = new Map<string, CalculatedRoute>();
    for (const item of snapshot?.savedRoutes ?? []) {
      item.route.legs.forEach(({ fromIndex, toIndex }, index) => {
        const from = item.waypoints[fromIndex];
        const to = item.waypoints[toIndex];
        const part = section(item.route, index);
        if (!from || !to || !part) return;
        result.set(
          routeKey(item.mode, [from.longitude, from.latitude], [to.longitude, to.latitude]),
          part,
        );
      });
    }
    return result;
  }, [snapshot?.savedRoutes]);

  useEffect(() => {
    if (!active || !online) {
      return;
    }
    const controller = new AbortController();
    const { signal } = controller;
    async function run() {
      const store = cache.current;
      let remaining = 48;
      const reserveRequest = () => remaining-- > 0;
      const pendingKeys = new Set<string>();
      const batches = travelBatches(edges);
      for (const batch of batches) {
        for (const edge of batch) {
          if (edge.key && !saved.has(edge.key) && !store.has(tripId + edge.key)) {
            pendingKeys.add(tripId + edge.key);
          }
        }
      }
      if (pendingKeys.size === 0) {
        setLoadingKeys(new Set());
        return;
      }
      setLoadingKeys(new Set(pendingKeys));

      for (const batch of batches) {
        const missing = batch.filter(
          (edge) => edge.key && !saved.has(edge.key) && !store.has(tripId + edge.key),
        );
        for (const pending of travelBatches(missing)) {
          if (signal.aborted || remaining <= 0) break;
          try {
            await calculateBatch(
              api,
              pending,
              signal,
              (key, part) => {
                store.set(tripId + key, part);
                if (store.size > 256) store.delete(store.keys().next().value!);
                setFailedKeys((prev) => {
                  if (!prev.has(tripId + key)) return prev;
                  const next = new Set(prev);
                  next.delete(tripId + key);
                  return next;
                });
              },
              reserveRequest,
              (failed) => {
                setFailedKeys((prev) => {
                  const next = new Set(prev);
                  failed.forEach((k) => next.add(tripId + k));
                  return next;
                });
              },
            );
          } catch (error) {
            if (signal.aborted || !isApiError(error) || error.status !== 422) break;
          } finally {
            if (!signal.aborted) {
              setResults(new Map(store));
              setLoadingKeys((prev) => {
                const next = new Set(prev);
                pending.forEach((edge) => {
                  if (edge.key) next.delete(tripId + edge.key);
                });
                return next;
              });
            }
          }
        }
      }
      if (!signal.aborted) {
        setLoadingKeys(new Set());
      }
    }
    const timer = window.setTimeout(() => void run(), 300);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [api, tripId, active, online, edges, saved]);

  // Fetch public transit previews on demand only for legs explicitly set to "transit" without a manual override.
  useEffect(() => {
    if (!tripId || !transitSupported || !online) {
      return;
    }
    const transitEdges = edges.filter(
      (edge): edge is Connection & { exit: Coordinates; entrance: Coordinates; transitKey: string } =>
        edge.mode === "transit" &&
        edge.manualDurationMinutes == null &&
        Boolean(edge.transitKey) &&
        Boolean(edge.exit) &&
        Boolean(edge.entrance),
    );
    if (transitEdges.length === 0) return;

    const controller = new AbortController();
    const { signal } = controller;

    async function runTransit() {
      const store = transitCache.current;
      const pendingEdges = transitEdges.filter((edge) => !store.has(edge.transitKey));
      if (pendingEdges.length === 0) {
        setTransitLoadingKeys(new Set());
        return;
      }
      setTransitLoadingKeys(new Set(pendingEdges.map((edge) => edge.transitKey)));

      for (const edge of pendingEdges) {
        if (signal.aborted) break;
        if (store.has(edge.transitKey)) continue;
        try {
          const { route } = await api.previewTransitRoute(
            {
              from: { latitude: edge.exit[1], longitude: edge.exit[0] },
              to: { latitude: edge.entrance[1], longitude: edge.entrance[0] },
              departureDate: edge.departureDate,
              ...(edge.departureTime ? { departureTime: edge.departureTime } : {}),
              ...(edge.departureTimeZone ? { timeZone: edge.departureTimeZone } : {}),
            },
            signal,
          );
          if (signal.aborted) return;
          store.set(edge.transitKey, route);
          if (store.size > 128) store.delete(store.keys().next().value!);
          setTransitResults(new Map(store));
          setTransitFailedKeys((prev) => {
            if (!prev.has(edge.transitKey)) return prev;
            const next = new Set(prev);
            next.delete(edge.transitKey);
            return next;
          });
        } catch (error) {
          if (signal.aborted) return;
          setTransitFailedKeys((prev) => {
            const next = new Set(prev);
            next.add(edge.transitKey);
            return next;
          });
          if (isApiError(error) && (error.status === 429 || error.status === 503)) {
            break;
          }
        } finally {
          if (!signal.aborted) {
            setTransitLoadingKeys((prev) => {
              if (!prev.has(edge.transitKey)) return prev;
              const next = new Set(prev);
              next.delete(edge.transitKey);
              return next;
            });
          }
        }
      }
      if (!signal.aborted) {
        setTransitLoadingKeys(new Set());
      }
    }

    const timer = window.setTimeout(() => void runTransit(), 150);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [api, tripId, transitSupported, online, edges]);

  const { legs, legsByPairKey, legsByDate } = useMemo(() => {
    const byFrom: Record<string, TravelLeg> = {};
    const byPair = new Map<string, TravelLeg>();
    const byDate = new Map<string, TravelLeg[]>();

    for (const edge of edges) {
      const cacheId = edge.key ? tripId + edge.key : null;
      const route =
        isRoutableMode(edge.mode) && edge.key && cacheId
          ? results.get(cacheId) ?? saved.get(edge.key)
          : undefined;
      const transitRoute =
        edge.mode === "transit" && edge.transitKey
          ? transitResults.get(edge.transitKey)
          : undefined;

      const leg = describeLeg(edge, route, transitRoute, {
        loading: Boolean(active && online && cacheId && loadingKeys.has(cacheId)),
        failed: Boolean(cacheId && failedKeys.has(cacheId)),
        transitLoading: Boolean(
          transitSupported && online && edge.transitKey && transitLoadingKeys.has(edge.transitKey),
        ),
        transitFailed: Boolean(edge.transitKey && transitFailedKeys.has(edge.transitKey)),
        routingSupported,
        transitSupported,
        enabled,
        online,
      });

      byFrom[edge.from] = leg;
      byPair.set(travelPairKey(edge.fromEndpoint, edge.toEndpoint), leg);
      const dayList = byDate.get(edge.date) ?? [];
      dayList.push(leg);
      byDate.set(edge.date, dayList);
    }

    return { legs: byFrom, legsByPairKey: byPair, legsByDate: byDate };
  }, [
    edges,
    results,
    saved,
    transitResults,
    tripId,
    active,
    loadingKeys,
    failedKeys,
    transitLoadingKeys,
    transitFailedKeys,
    routingSupported,
    transitSupported,
    enabled,
    online,
  ]);

  const estimatePreviewLegs = useCallback<EstimatePreviewLegs>(async (previewEdges, signal) => {
    const legs = new Map<string, TravelLeg>();
    await Promise.all(previewEdges.map(async (edge) => {
      const key = edge.key;
      let route = key ? cache.current.get(tripId + key) ?? saved.get(key) : undefined;
      if (!route && key && active && online) {
        try {
          await calculateBatch(api, [edge], signal, (_, part) => { route = part; });
        } catch {
          // A failed preview still offers manual time and other travel modes.
        }
      }
      let transitRoute = edge.transitKey ? transitCache.current.get(edge.transitKey) : undefined;
      if (!transitRoute && edge.transitKey && edge.exit && edge.entrance && transitSupported && online) {
        try {
          const response = await api.previewTransitRoute(
            {
              from: { latitude: edge.exit[1], longitude: edge.exit[0] },
              to: { latitude: edge.entrance[1], longitude: edge.entrance[0] },
              departureDate: edge.departureDate,
              ...(edge.departureTime ? { departureTime: edge.departureTime } : {}),
              ...(edge.departureTimeZone ? { timeZone: edge.departureTimeZone } : {}),
            },
            signal,
          );
          transitRoute = response.route;
          transitCache.current.set(edge.transitKey, transitRoute);
        } catch {
          // A failed transit preview still offers manual duration and Directions handoff.
        }
      }
      legs.set(travelPairKey(edge.fromEndpoint, edge.toEndpoint), describeLeg(edge, route, transitRoute, {
        loading: false,
        failed: Boolean(key && active && online && !route),
        transitLoading: false,
        transitFailed: Boolean(edge.transitKey && transitSupported && online && !transitRoute),
        routingSupported,
        transitSupported,
        enabled,
        online,
      }));
    }));
    return legs;
  }, [active, api, enabled, online, routingSupported, transitSupported, saved, tripId]);

  const setTravelPreference = useCallback(
    async (
      fromEndpoint: string,
      toEndpoint: string,
      mode: TravelLegMode,
      manualDurationMinutes?: number | null,
    ) => {
      const currentSnapshot = latestSnapshotRef.current;
      const targetTripId = currentSnapshot?.trip.id;
      if (!targetTripId || !canEdit || !online) return;
      const key = travelPairKey(fromEndpoint, toEndpoint);
      const nextChoice: TravelChoiceInput = {
        mode,
        manualDurationMinutes:
          mode === "transit"
            ? manualDurationMinutes !== undefined
              ? manualDurationMinutes
              : transitSupported
                ? null
                : 20
            : null,
      };
      setLocalOverridesByTrip((prev) => ({
        ...prev,
        [targetTripId]: { ...(prev[targetTripId] ?? {}), [key]: nextChoice },
      }));


      const clearOverride = () => {
        setLocalOverridesByTrip((prev) => {
          const currentTrip = prev[targetTripId];
          if (!currentTrip || !(key in currentTrip)) return prev;
          const copy = { ...currentTrip };
          delete copy[key];
          return { ...prev, [targetTripId]: copy };
        });
      };

      try {
        const updated = await api.upsertTravelLegPreference(targetTripId, {
          expectedRevision: currentSnapshot.trip.revision,
          fromEndpoint,
          toEndpoint,
          mode: nextChoice.mode,
          manualDurationMinutes: nextChoice.manualDurationMinutes,
        });
        clearOverride();
        latestSnapshotRef.current = updated;
        onSnapshotUpdated?.(updated);
      } catch (error) {
        // Revert optimistic override on failure and report clearly.
        clearOverride();
        if (isStaleRevisionError(error)) {
          onPreferenceError?.(
            "This trip changed elsewhere. Reload the latest itinerary before saving travel choices.",
            true,
          );
        } else {
          onPreferenceError?.(
            isApiError(error) ? error.message : "Could not save travel preference.",
            false,
          );
        }
      }
    },
    [api, canEdit, online, transitSupported, onSnapshotUpdated, onPreferenceError],
  );

  // Backwards-compatible convenience wrapper used by existing callers
  const setMode = useCallback(
    (fromOrEndpoint: string, mode: TravelLegMode, manualDurationMinutes?: number | null, explicitToEndpoint?: string) => {
      if (explicitToEndpoint) {
        void setTravelPreference(fromOrEndpoint, explicitToEndpoint, mode, manualDurationMinutes);
        return;
      }
      const edge = edges.find(
        (item) => item.fromEndpoint === fromOrEndpoint || item.from === fromOrEndpoint,
      );
      if (edge) {
        void setTravelPreference(edge.fromEndpoint, edge.toEndpoint, mode, manualDurationMinutes);
      }
    },
    [edges, setTravelPreference],
  );

  const toggle = useCallback(() => {
    setEnabled((prev) => {
      const next = !prev;
      try {
        localStorage.setItem(preference, next ? "on" : "off");
      } catch {
        /* Device storage disabled */
      }
      return next;
    });
  }, []);

  return {
    legs,
    legsByPairKey,
    legsByDate,
    estimatePreviewLegs,
    originsByDate,
    setMode,
    setTravelPreference,
    enabled,
    toggle,
    preferences: (snapshot?.travelLegPreferences ?? []) as TravelLegPreference[],
  };
}
