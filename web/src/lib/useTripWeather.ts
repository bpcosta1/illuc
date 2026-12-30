import { useEffect, useRef, useState } from "react";
import type { IllucApiClient } from "../api/client";
import type { MapsConfig, TripSnapshot, TripWeatherResponse } from "../api/types";
import { isWeatherTooStale } from "./weather";

const WEATHER_SESSION_PREFIX = "illuc.tripWeather:";
export const WEATHER_REFRESH_AGE_MS = 30 * 60 * 1000;
export const WEATHER_REVISION_DEBOUNCE_MS = 400;

interface CachedTripWeather {
  response: TripWeatherResponse;
  cachedAtMs: number;
  revision: number;
}

// Scoped to the active API client instance so navigation preserves weather cache
// without leaking state across sessions or tests.
const cacheByClient = new WeakMap<IllucApiClient, Map<string, CachedTripWeather>>();

function getClientCache(api: IllucApiClient): Map<string, CachedTripWeather> {
  let map = cacheByClient.get(api);
  if (!map) {
    map = new Map<string, CachedTripWeather>();
    cacheByClient.set(api, map);
  }
  return map;
}

function isValidWeatherResponse(
  value: unknown,
  tripId: string,
): value is TripWeatherResponse {
  if (!value || typeof value !== "object") return false;
  const candidate = value as Partial<TripWeatherResponse>;
  return (
    candidate.tripId === tripId &&
    Array.isArray(candidate.days) &&
    typeof candidate.fetchedAt === "string" &&
    Array.isArray(candidate.attribution)
  );
}

function removeSessionWeather(tripId: string): void {
  if (typeof window === "undefined") return;
  try {
    window.sessionStorage.removeItem(`${WEATHER_SESSION_PREFIX}${tripId}`);
  } catch {
    // Ignore storage removal errors.
  }
}

function readCachedTripWeather(
  api: IllucApiClient,
  tripId: string,
): CachedTripWeather | null {
  const map = getClientCache(api);
  const mem = map.get(tripId);
  if (mem) {
    return isWeatherTooStale(mem.response.fetchedAt) ? null : mem;
  }

  if (typeof window === "undefined") return null;
  try {
    const raw = window.sessionStorage.getItem(`${WEATHER_SESSION_PREFIX}${tripId}`);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<CachedTripWeather>;
    if (
      !parsed ||
      typeof parsed.cachedAtMs !== "number" ||
      typeof parsed.revision !== "number" ||
      !isValidWeatherResponse(parsed.response, tripId)
    ) {
      return null;
    }
    if (isWeatherTooStale(parsed.response.fetchedAt)) {
      return null;
    }
    return {
      response: parsed.response,
      cachedAtMs: parsed.cachedAtMs,
      revision: parsed.revision,
    };
  } catch {
    return null;
  }
}

function writeCachedTripWeather(
  api: IllucApiClient,
  tripId: string,
  response: TripWeatherResponse,
  revision: number,
): CachedTripWeather {
  const entry: CachedTripWeather = {
    response,
    cachedAtMs: Date.now(),
    revision,
  };
  getClientCache(api).set(tripId, entry);
  if (typeof window !== "undefined") {
    try {
      window.sessionStorage.setItem(
        `${WEATHER_SESSION_PREFIX}${tripId}`,
        JSON.stringify(entry),
      );
    } catch {
      // Memory cache still holds the latest weather for this session.
    }
  }
  return entry;
}

export function hasTripWeatherDates(snapshot?: TripSnapshot | null): boolean {
  if (!snapshot) return false;
  if (snapshot.trip.startDate || snapshot.trip.endDate) return true;
  if (snapshot.days.some((day) => Boolean(day.date))) return true;
  if ((snapshot.stays?.length ?? 0) > 0) return true;
  if (
    snapshot.transports?.some(
      (transport) =>
        transport.showOnItinerary &&
        transport.segments.some((seg) => Boolean(seg.departureDate || seg.arrivalDate)),
    )
  ) {
    return true;
  }
  return false;
}

export function useTripWeather(
  api: IllucApiClient,
  tripId: string,
  snapshot: TripSnapshot | null | undefined,
  mapsConfig: MapsConfig | undefined,
  online: boolean,
): TripWeatherResponse | null {
  const [weatherState, setWeatherState] = useState<{
    tripId: string;
    response: TripWeatherResponse;
  } | null>(null);

  const activeTripRef = useRef<string | null>(null);
  const revision = snapshot?.trip.revision ?? null;
  const hasDates = hasTripWeatherDates(snapshot);
  const weatherCapability = mapsConfig?.capabilities?.weather;

  useEffect(() => {
    if (!snapshot || revision === null || !hasDates) {
      return;
    }

    const cached = readCachedTripWeather(api, tripId);
    if (cached) {
      getClientCache(api).set(tripId, cached);
    } else {
      getClientCache(api).delete(tripId);
      removeSessionWeather(tripId);
    }

    if (!online || weatherCapability !== true) {
      return;
    }

    if (typeof api.getTripWeather !== "function") {
      return;
    }

    const nowMs = Date.now();
    const fetchedMs = cached ? Date.parse(cached.response.fetchedAt) : NaN;
    const ageFromFetched = Number.isFinite(fetchedMs) ? nowMs - fetchedMs : Infinity;
    const ageFromCached = cached ? nowMs - cached.cachedAtMs : Infinity;
    const effectiveAgeMs = Math.max(ageFromFetched, ageFromCached);
    const cacheFreshForRevision =
      Boolean(cached) &&
      cached!.revision === revision &&
      effectiveAgeMs <= WEATHER_REFRESH_AGE_MS;

    if (cacheFreshForRevision) {
      activeTripRef.current = tripId;
      return;
    }

    const shouldDebounce =
      activeTripRef.current === tripId &&
      Boolean(cached) &&
      effectiveAgeMs <= WEATHER_REFRESH_AGE_MS;
    activeTripRef.current = tripId;

    const controller = new AbortController();
    let timerId: number | null = null;

    const performFetch = async () => {
      try {
        const response = await api.getTripWeather(tripId, {
          signal: controller.signal,
        });
        if (controller.signal.aborted) return;
        if (isWeatherTooStale(response.fetchedAt)) return;
        writeCachedTripWeather(api, tripId, response, revision);
        setWeatherState({ tripId, response });
      } catch {
        // Keep last valid cached weather or silently omit on weather provider/network errors.
      }
    };

    if (shouldDebounce) {
      timerId = window.setTimeout(() => {
        timerId = null;
        void performFetch();
      }, WEATHER_REVISION_DEBOUNCE_MS);
    } else {
      void performFetch();
    }

    return () => {
      if (timerId !== null) {
        window.clearTimeout(timerId);
      }
      controller.abort();
    };
  }, [api, tripId, snapshot, revision, hasDates, weatherCapability, online]);

  if (weatherCapability === false || !snapshot || !hasDates) {
    return null;
  }

  const candidate =
    weatherState?.tripId === tripId
      ? weatherState.response
      : readCachedTripWeather(api, tripId)?.response ?? null;

  if (!candidate || isWeatherTooStale(candidate.fetchedAt)) {
    return null;
  }

  return candidate;
}
