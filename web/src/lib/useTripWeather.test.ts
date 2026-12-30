import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { IllucApiClient } from "../api/client";
import type { MapsConfig, TripSnapshot, TripWeatherResponse } from "../api/types";
import { useTripWeather, WEATHER_REVISION_DEBOUNCE_MS } from "./useTripWeather";

function makeSnapshot(overrides: Partial<TripSnapshot["trip"]> = {}): TripSnapshot {
  return {
    trip: {
      id: "trip-1",
      title: "Lisbon",
      startDate: "2027-05-14",
      endDate: "2027-05-16",
      homeTimeZone: "Europe/Lisbon",
      revision: 1,
      createdAt: "2027-05-01T10:00:00Z",
      updatedAt: "2027-05-01T10:00:00Z",
      role: "owner",
      memberCount: 1,
      ...overrides,
    },
    days: [{ date: "2027-05-14", stops: [] }],
    savedPlaces: [],
    snapshotVersion: 2,
    generatedAt: "2027-05-01T10:00:00Z",
  };
}

function makeConfig(weather = true): MapsConfig {
  return {
    style: { mode: "disabled", attribution: [] },
    capabilities: {
      geocoding: false,
      autocomplete: false,
      reverseGeocoding: false,
      places: false,
      placeDetails: false,
      routing: false,
      optimizationPreview: false,
      manualPins: true,
      savedPlaces: true,
      savedRoutes: true,
      weather,
    },
  };
}

function makeWeatherResponse(tripId = "trip-1", tempMaxC = 19): TripWeatherResponse {
  return {
    tripId,
    fetchedAt: new Date().toISOString(),
    attribution: ["Weather data by Open-Meteo"],
    days: [
      {
        date: "2027-05-14",
        kind: "forecast",
        locationLabel: "Lisbon",
        latitude: 38.72,
        longitude: -9.14,
        weatherCode: 0,
        tempMinC: 12,
        tempMaxC,
      },
    ],
  };
}

afterEach(() => {
  vi.useRealTimers();
});

describe("useTripWeather", () => {
  it("fetches weather when online and capability is enabled, and skips when disabled or undated", async () => {
    const getTripWeather = vi.fn().mockResolvedValue(makeWeatherResponse("trip-1", 21));
    const api = { getTripWeather } as unknown as IllucApiClient;

    const { result, rerender } = renderHook(
      ({ snapshot, config, online }) =>
        useTripWeather(api, "trip-1", snapshot, config, online),
      {
        initialProps: {
          snapshot: makeSnapshot(),
          config: makeConfig(false),
          online: true,
        },
      },
    );

    expect(getTripWeather).not.toHaveBeenCalled();
    expect(result.current).toBeNull();

    // Undated trip skips fetch even when capability is enabled
    rerender({
      snapshot: { ...makeSnapshot({ startDate: null, endDate: null }), days: [] },
      config: makeConfig(true),
      online: true,
    });
    expect(getTripWeather).not.toHaveBeenCalled();

    // Enabled dated trip fetches and caches to sessionStorage
    rerender({
      snapshot: makeSnapshot(),
      config: makeConfig(true),
      online: true,
    });

    await waitFor(() => {
      expect(result.current?.days[0]?.tempMaxC).toBe(21);
    });
    expect(getTripWeather).toHaveBeenCalledTimes(1);
    expect(window.sessionStorage.getItem("illuc.tripWeather:trip-1")).toContain("Open-Meteo");

    // Going offline retains recent cached weather without re-fetching
    rerender({
      snapshot: makeSnapshot(),
      config: makeConfig(true),
      online: false,
    });
    expect(result.current?.days[0]?.tempMaxC).toBe(21);
    expect(getTripWeather).toHaveBeenCalledTimes(1);
  });

  it("debounces revision updates and retains cached weather if refresh fails", async () => {
    vi.useFakeTimers();
    const getTripWeather = vi
      .fn()
      .mockResolvedValueOnce(makeWeatherResponse("trip-1", 20))
      .mockRejectedValueOnce(new Error("503 Service Unavailable"))
      .mockResolvedValueOnce(makeWeatherResponse("trip-1", 23));
    const api = { getTripWeather } as unknown as IllucApiClient;
    const config = makeConfig(true);

    const { result, rerender } = renderHook(
      ({ snapshot }) => useTripWeather(api, "trip-1", snapshot, config, true),
      { initialProps: { snapshot: makeSnapshot({ revision: 1 }) } },
    );

    await act(async () => {
      await Promise.resolve();
    });
    expect(result.current?.days[0]?.tempMaxC).toBe(20);
    expect(getTripWeather).toHaveBeenCalledTimes(1);

    // Rapid revision changes debounce into one request
    rerender({ snapshot: makeSnapshot({ revision: 2 }) });
    rerender({ snapshot: makeSnapshot({ revision: 3 }) });
    expect(getTripWeather).toHaveBeenCalledTimes(1);

    await act(async () => {
      vi.advanceTimersByTime(WEATHER_REVISION_DEBOUNCE_MS);
      await Promise.resolve();
    });
    expect(getTripWeather).toHaveBeenCalledTimes(2);
    // Failure keeps last valid cached weather silently
    expect(result.current?.days[0]?.tempMaxC).toBe(20);

    // Subsequent revision refresh updates weather
    rerender({ snapshot: makeSnapshot({ revision: 4 }) });
    await act(async () => {
      vi.advanceTimersByTime(WEATHER_REVISION_DEBOUNCE_MS);
      await Promise.resolve();
    });
    expect(getTripWeather).toHaveBeenCalledTimes(3);
    expect(result.current?.days[0]?.tempMaxC).toBe(23);
  });

  it("ignores cached weather older than 72 hours", async () => {
    const staleFetchedAt = new Date(Date.now() - 73 * 60 * 60 * 1000).toISOString();
    window.sessionStorage.setItem(
      "illuc.tripWeather:trip-stale",
      JSON.stringify({
        cachedAtMs: Date.now() - 73 * 60 * 60 * 1000,
        revision: 1,
        response: {
          ...makeWeatherResponse("trip-stale", 19),
          fetchedAt: staleFetchedAt,
        },
      }),
    );

    const getTripWeather = vi.fn().mockRejectedValue(new Error("Offline"));
    const api = { getTripWeather } as unknown as IllucApiClient;

    const { result } = renderHook(() =>
      useTripWeather(api, "trip-stale", makeSnapshot({ id: "trip-stale" }), makeConfig(true), false),
    );

    expect(result.current).toBeNull();
  });

  it("aborts in-flight requests when tripId changes or the hook unmounts", async () => {
    const signals: AbortSignal[] = [];
    const getTripWeather = vi.fn().mockImplementation(
      (tripId: string, opts?: { signal?: AbortSignal }) => {
        if (opts?.signal) signals.push(opts.signal);
        return new Promise<TripWeatherResponse>((resolve) => {
          if (tripId === "trip-2") {
            resolve(makeWeatherResponse("trip-2", 26));
          }
        });
      },
    );
    const api = { getTripWeather } as unknown as IllucApiClient;
    const config = makeConfig(true);

    const { result, rerender, unmount } = renderHook(
      ({ tripId, snapshot }) => useTripWeather(api, tripId, snapshot, config, true),
      {
        initialProps: {
          tripId: "trip-1",
          snapshot: makeSnapshot({ id: "trip-1" }),
        },
      },
    );

    expect(signals).toHaveLength(1);
    expect(signals[0]?.aborted).toBe(false);

    rerender({
      tripId: "trip-2",
      snapshot: makeSnapshot({ id: "trip-2" }),
    });
    expect(signals[0]?.aborted).toBe(true);
    expect(signals).toHaveLength(2);

    await waitFor(() => {
      expect(result.current?.tripId).toBe("trip-2");
    });

    // Switch to a third trip with a pending request and verify unmount aborts it
    rerender({
      tripId: "trip-3",
      snapshot: makeSnapshot({ id: "trip-3" }),
    });
    expect(signals).toHaveLength(3);
    expect(signals[2]?.aborted).toBe(false);

    unmount();
    expect(signals[2]?.aborted).toBe(true);
  });
});
