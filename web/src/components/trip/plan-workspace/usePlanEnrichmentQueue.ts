import {
  useCallback,
  useEffect,
  useRef,
  type Dispatch,
  type RefObject,
  type SetStateAction,
} from "react";
import type { IllucApiClient } from "../../../api/client";
import type {
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  PlaceEnrichment,
  SavedPlace,
  TripSnapshot,
} from "../../../api/types";
import type { TripDaySlot } from "../../../lib/dates";
import { findMatchingSavedPlaceForStop } from "../../../lib/mapPinLayout";
import {
  isGenericPlaceName,
  landmarkCacheKey,
  mergeDetailedLocation,
  preloadPlaceImage,
} from "./placeIdentity";

const MAX_BACKGROUND_TRIP_ENRICHMENTS = 16;

interface UsePlanEnrichmentQueueProps {
  snapshot: TripSnapshot;
  api: IllucApiClient;
  setLandmarkDetailCache: Dispatch<
    SetStateAction<Record<string, PinnedLocation | null>>
  >;
  setStopEnrichmentCache: Dispatch<
    SetStateAction<Record<string, PlaceEnrichment>>
  >;
  persistStopEnrichment: (
    stopId: string,
    stopLoc: NonNullable<ItineraryStop["location"]>,
    detail: PinnedLocation,
  ) => void;
  setSavedEnrichmentCache: Dispatch<
    SetStateAction<Record<string, PlaceEnrichment>>
  >;
  canEdit: boolean;
  silentlyEnrichSavedPlace: (
    savedId: string,
    enrichedLocation: PinnedLocation,
  ) => void;
  attemptedStopEnrichmentRef: RefObject<Set<string>>;
  markDetailSettled: (key: string) => void;
  attemptedSavedEnrichmentRef: RefObject<Set<string>>;
  online: boolean;
  capabilities: MapsConfig["capabilities"] | undefined;
  savedPlaces: SavedPlace[];
  mapDays: TripDaySlot[];
  days: TripDaySlot[];
  visibleLandmarkCandidates: PinnedLocation[];
}

export function usePlanEnrichmentQueue({
  snapshot,
  api,
  setLandmarkDetailCache,
  setStopEnrichmentCache,
  persistStopEnrichment,
  setSavedEnrichmentCache,
  canEdit,
  silentlyEnrichSavedPlace,
  attemptedStopEnrichmentRef,
  markDetailSettled,
  attemptedSavedEnrichmentRef,
  online,
  capabilities,
  savedPlaces,
  mapDays,
  days,
  visibleLandmarkCandidates,
}: UsePlanEnrichmentQueueProps) {
  const preloadQueueRef = useRef<
    Array<
      | {
          key: string;
          priority: number;
          kind: "stop";
          id: string;
          location: NonNullable<ItineraryStop["location"]>;
          query: Parameters<IllucApiClient["getMapPlaceDetail"]>[0];
        }
      | {
          key: string;
          priority: number;
          kind: "saved";
          id: string;
          location: PinnedLocation;
          query: Parameters<IllucApiClient["getMapPlaceDetail"]>[0];
        }
      | {
          key: string;
          priority: number;
          kind: "landmark";
          cacheKey: string;
          location: PinnedLocation;
          query: Parameters<IllucApiClient["getMapPlaceDetail"]>[0];
        }
    >
  >([]);
  const preloadQueuedKeysRef = useRef<Set<string>>(new Set());
  const preloadInFlightKeysRef = useRef<Set<string>>(new Set());
  const preloadDoneKeysRef = useRef<Set<string>>(new Set());
  const preloadActiveCountRef = useRef(0);
  const preloadControllerRef = useRef<AbortController | null>(null);
  const tripPreloadCountRef = useRef(0);

  // Abort background preload queue only when unmounting or switching trips.
  useEffect(() => {
    const controller = new AbortController();
    const queuedKeys = preloadQueuedKeysRef.current;
    const inFlightKeys = preloadInFlightKeysRef.current;
    preloadControllerRef.current = controller;
    tripPreloadCountRef.current = 0;
    return () => {
      controller.abort();
      preloadControllerRef.current = null;
      preloadQueueRef.current = [];
      queuedKeys.clear();
      inFlightKeys.clear();
      preloadActiveCountRef.current = 0;
    };
  }, [snapshot.trip.id]);

  const drainPreloadQueue = useCallback(
    function drainPreloadQueue() {
      const controller = preloadControllerRef.current;
      if (!controller || controller.signal.aborted) return;

      while (
        preloadActiveCountRef.current < 3 &&
        preloadQueueRef.current.length > 0
      ) {
        let bestIndex = 0;
        for (let i = 1; i < preloadQueueRef.current.length; i += 1) {
          if (
            preloadQueueRef.current[i]!.priority <
            preloadQueueRef.current[bestIndex]!.priority
          ) {
            bestIndex = i;
          }
        }
        const task = preloadQueueRef.current.splice(bestIndex, 1)[0]!;
        preloadQueuedKeysRef.current.delete(task.key);
        if (
          preloadDoneKeysRef.current.has(task.key) ||
          preloadInFlightKeysRef.current.has(task.key)
        ) {
          continue;
        }
        preloadInFlightKeysRef.current.add(task.key);
        preloadActiveCountRef.current += 1;

        void api
          .getMapPlaceDetail(task.query, controller.signal)
          .then((detail) => {
            if (controller.signal.aborted) return;
            if (task.kind === "landmark") {
              const merged = mergeDetailedLocation(task.location, detail);
              if (merged.metadata?.enrichment?.imageUrl) {
                preloadPlaceImage(merged.metadata.enrichment.imageUrl);
                setLandmarkDetailCache((prev) => ({
                  ...prev,
                  [task.cacheKey]: merged,
                }));
              } else {
                setLandmarkDetailCache((prev) => ({
                  ...prev,
                  [task.cacheKey]: null,
                }));
              }
              return;
            }
            const enrichment = detail.metadata?.enrichment;
            if (!enrichment) return;
            preloadPlaceImage(enrichment.imageUrl);
            if (task.kind === "stop") {
              setStopEnrichmentCache((prev) =>
                prev[task.id] ? prev : { ...prev, [task.id]: enrichment },
              );
              persistStopEnrichment(task.id, task.location, detail);
            } else {
              setSavedEnrichmentCache((prev) =>
                prev[task.id] ? prev : { ...prev, [task.id]: enrichment },
              );
              if (canEdit) {
                silentlyEnrichSavedPlace(
                  task.id,
                  mergeDetailedLocation(task.location, detail),
                );
              }
            }
          })
          .catch(() => {
            if (!controller.signal.aborted && task.kind === "landmark") {
              setLandmarkDetailCache((prev) => ({
                ...prev,
                [task.cacheKey]: null,
              }));
            }
          })
          .finally(() => {
            preloadInFlightKeysRef.current.delete(task.key);
            preloadActiveCountRef.current = Math.max(
              0,
              preloadActiveCountRef.current - 1,
            );
            if (!controller.signal.aborted) {
              preloadDoneKeysRef.current.add(task.key);
              if (task.kind === "stop") {
                attemptedStopEnrichmentRef.current.add(task.id);
                markDetailSettled(`stop:${task.id}`);
              } else if (task.kind === "saved") {
                attemptedSavedEnrichmentRef.current.add(task.id);
                markDetailSettled(`saved:${task.id}`);
              }
              drainPreloadQueue();
            }
          });
      }
    },
    [
      api,
      canEdit,
      markDetailSettled,
      persistStopEnrichment,
      silentlyEnrichSavedPlace,
      attemptedStopEnrichmentRef,
      attemptedSavedEnrichmentRef,
      setStopEnrichmentCache,
      setSavedEnrichmentCache,
      setLandmarkDetailCache,
    ],
  );

  // Background pre-enrichment for unenriched trip stops & saved places so thumbnails
  // and circular photo map markers appear automatically without aborting sibling requests.
  useEffect(() => {
    if (
      !online ||
      !capabilities?.placeDetails ||
      !capabilities?.placeEnrichment
    )
      return;

    const pushTask = (task: (typeof preloadQueueRef.current)[number]) => {
      if (
        preloadDoneKeysRef.current.has(task.key) ||
        preloadInFlightKeysRef.current.has(task.key) ||
        preloadQueuedKeysRef.current.has(task.key)
      ) {
        return;
      }
      if (tripPreloadCountRef.current >= MAX_BACKGROUND_TRIP_ENRICHMENTS)
        return;
      tripPreloadCountRef.current += 1;
      preloadQueuedKeysRef.current.add(task.key);
      preloadQueueRef.current.push(task);
    };

    const enqueueStop = (stop: ItineraryStop, priority: number) => {
      const loc = stop.location;
      if (!loc || loc.latitude == null || loc.longitude == null) return;
      if (loc.metadata?.enrichment) return;
      if (attemptedStopEnrichmentRef.current.has(stop.id)) return;
      const matchedSaved = findMatchingSavedPlaceForStop(stop, savedPlaces);
      if (matchedSaved?.location.metadata?.enrichment) return;
      const name = (loc.name || stop.title).trim();
      if (!loc.metadata?.sourceId && isGenericPlaceName(name)) return;
      pushTask({
        key: `stop:${stop.id}`,
        priority,
        kind: "stop",
        id: stop.id,
        location: loc,
        query: loc.metadata?.sourceId
          ? { sourceId: loc.metadata.sourceId }
          : { name, latitude: loc.latitude, longitude: loc.longitude },
      });
    };

    for (const slot of mapDays) {
      for (const stop of slot.stops) enqueueStop(stop, 0);
    }
    for (const saved of savedPlaces) {
      if (saved.location.metadata?.enrichment) continue;
      if (attemptedSavedEnrichmentRef.current.has(saved.id)) continue;
      const name = saved.location.name.trim();
      if (!saved.location.metadata?.sourceId && isGenericPlaceName(name))
        continue;
      pushTask({
        key: `saved:${saved.id}`,
        priority: 1,
        kind: "saved",
        id: saved.id,
        location: saved.location,
        query: saved.location.metadata?.sourceId
          ? { sourceId: saved.location.metadata.sourceId }
          : {
              name,
              latitude: saved.location.latitude,
              longitude: saved.location.longitude,
            },
      });
    }
    for (const slot of days) {
      for (const stop of slot.stops) enqueueStop(stop, 2);
    }

    drainPreloadQueue();
  }, [
    online,
    capabilities?.placeDetails,
    capabilities?.placeEnrichment,
    mapDays,
    days,
    savedPlaces,
    attemptedStopEnrichmentRef,
    attemptedSavedEnrichmentRef,
    drainPreloadQueue,
  ]);

  // Pre-load verified photos for the most prominent landmarks visible in the map viewport
  // without aborting in-flight requests when sibling pins update or camera settles.
  useEffect(() => {
    if (
      !online ||
      !capabilities?.placeDetails ||
      !capabilities?.placeEnrichment ||
      !visibleLandmarkCandidates.length
    ) {
      return;
    }

    for (const candidate of visibleLandmarkCandidates) {
      if (isGenericPlaceName(candidate.name)) continue;
      const cacheKey = landmarkCacheKey(
        candidate.name,
        candidate.latitude,
        candidate.longitude,
      );
      const taskKey = `landmark:${cacheKey}`;
      if (
        preloadDoneKeysRef.current.has(taskKey) ||
        preloadInFlightKeysRef.current.has(taskKey) ||
        preloadQueuedKeysRef.current.has(taskKey)
      ) {
        continue;
      }
      preloadQueuedKeysRef.current.add(taskKey);
      preloadQueueRef.current.push({
        key: taskKey,
        priority: 0,
        kind: "landmark",
        cacheKey,
        location: candidate,
        query: {
          name: candidate.name.trim(),
          latitude: candidate.latitude,
          longitude: candidate.longitude,
        },
      });
    }

    drainPreloadQueue();
  }, [
    online,
    capabilities?.placeDetails,
    capabilities?.placeEnrichment,
    visibleLandmarkCandidates,
    drainPreloadQueue,
  ]);

  return {
    preloadDoneKeysRef,
  };
}
