import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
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
import type { MapViewportSnapshot } from "../../maps/MapCanvas";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import {
  isGenericPlaceName,
  landmarkCacheKey,
  mergeDetailedLocation,
  preloadPlaceImage,
  quantizeLandmarkBounds,
} from "./placeIdentity";
import type { MapPlaceSelection } from "./types";
import { usePlanEnrichmentQueue } from "./usePlanEnrichmentQueue";

interface UsePlanPlaceEnrichmentProps {
  latestSnapshotRef: RefObject<TripSnapshot>;
  onSilentSnapshot: TripPlanWorkspaceProps["onSilentSnapshot"];
  canEdit: boolean;
  api: IllucApiClient;
  selectedStop: ItineraryStop | undefined;
  place: PinnedLocation | undefined;
  online: TripPlanWorkspaceProps["online"];
  capabilities: MapsConfig["capabilities"] | undefined;
  savedPlaces: SavedPlace[];
  selectedSavedPlace: SavedPlace | undefined;
  setSelectedPlace: Dispatch<SetStateAction<MapPlaceSelection | undefined>>;
  snapshot: TripSnapshot;
  mapDays: TripDaySlot[];
  days: TripDaySlot[];
}

export function usePlanPlaceEnrichment({
  latestSnapshotRef,
  onSilentSnapshot,
  canEdit,
  api,
  selectedStop,
  place,
  online,
  capabilities,
  savedPlaces,
  selectedSavedPlace,
  setSelectedPlace,
  snapshot,
  mapDays,
  days,
}: UsePlanPlaceEnrichmentProps) {
  const [settledDetailIds, setSettledDetailIds] = useState<ReadonlySet<string>>(
    () => new Set(),
  );
  const [stopEnrichmentCache, setStopEnrichmentCache] = useState<
    Record<string, PlaceEnrichment>
  >({});
  const [savedEnrichmentCache, setSavedEnrichmentCache] = useState<
    Record<string, PlaceEnrichment>
  >({});
  const [visibleLandmarkCandidates, setVisibleLandmarkCandidates] = useState<
    PinnedLocation[]
  >([]);
  const [mapViewport, setMapViewport] = useState<MapViewportSnapshot | null>(
    null,
  );
  const [viewportLandmarksByKey, setViewportLandmarksByKey] = useState<
    Record<string, PinnedLocation[]>
  >({});
  const [landmarkDetailCache, setLandmarkDetailCache] = useState<
    Record<string, PinnedLocation | null>
  >({});
  const hydratedLandmarkKeysRef = useRef<Set<string>>(new Set());
  const attemptedStopEnrichmentRef = useRef<Set<string>>(new Set());
  const attemptedSavedEnrichmentRef = useRef<Set<string>>(new Set());
  const persistQueueRef = useRef<Promise<void>>(Promise.resolve());
  const activeViewportLandmarkQuery = useMemo(() => {
    if (!mapViewport) return null;
    const { bounds, zoom } = mapViewport;
    if (zoom < 10.2 || zoom > 17.8) return null;
    const latSpan = bounds.north - bounds.south;
    const lonSpan = bounds.east - bounds.west;
    if (latSpan <= 0 || lonSpan <= 0 || latSpan > 4.5 || lonSpan > 4.5)
      return null;
    return quantizeLandmarkBounds(bounds);
  }, [mapViewport]);

  const viewportLandmarks = useMemo(
    () =>
      activeViewportLandmarkQuery
        ? (viewportLandmarksByKey[activeViewportLandmarkQuery.key] ?? [])
        : [],
    [activeViewportLandmarkQuery, viewportLandmarksByKey],
  );

  const enqueueSilentPersist = useCallback(
    (task: () => Promise<TripSnapshot | null>) => {
      persistQueueRef.current = persistQueueRef.current
        .then(async () => {
          const nextSnapshot = await task();
          if (nextSnapshot) {
            latestSnapshotRef.current = nextSnapshot;
            onSilentSnapshot?.(nextSnapshot);
          }
        })
        .catch(() => {
          // Best-effort background persistence never surfaces errors to the user.
        });
    },
    [latestSnapshotRef, onSilentSnapshot],
  );

  const persistStopEnrichment = useCallback(
    (
      stopId: string,
      stopLoc: NonNullable<ItineraryStop["location"]>,
      detail: PinnedLocation,
    ) => {
      const enrichment = detail.metadata?.enrichment;
      if (!enrichment || !canEdit) return;
      enqueueSilentPersist(async () => {
        const latest = latestSnapshotRef.current;
        const currentStop = latest.days
          .flatMap((day) => day.stops)
          .find((item) => item.id === stopId);
        if (!currentStop?.location || currentStop.location.metadata?.enrichment)
          return null;
        const mergedAttribution = Array.from(
          new Set([
            ...(stopLoc.metadata?.attribution ?? []),
            ...(detail.metadata?.attribution ?? []),
          ]),
        );
        const enrichedLocation = {
          ...currentStop.location,
          address: currentStop.location.address ?? detail.address,
          metadata: {
            ...currentStop.location.metadata,
            ...detail.metadata,
            category:
              currentStop.location.metadata?.category ??
              detail.metadata?.category,
            timeZone:
              currentStop.location.metadata?.timeZone ??
              detail.metadata?.timeZone,
            source:
              currentStop.location.metadata?.source ?? detail.metadata?.source,
            sourceId:
              currentStop.location.metadata?.sourceId ??
              detail.metadata?.sourceId,
            attribution: mergedAttribution.length
              ? mergedAttribution
              : undefined,
            enrichment,
          },
        };
        const result = await api.updateStop(latest.trip.id, stopId, {
          expectedRevision: latest.trip.revision,
          location: enrichedLocation,
        });
        return result.snapshot;
      });
    },
    [api, canEdit, enqueueSilentPersist, latestSnapshotRef],
  );

  const silentlyEnrichSavedPlace = useCallback(
    (savedId: string, enrichedLocation: PinnedLocation) => {
      enqueueSilentPersist(async () => {
        const latest = latestSnapshotRef.current;
        const currentSaved = (latest.savedPlaces ?? []).find(
          (item) => item.id === savedId,
        );
        if (!currentSaved) return null;
        const addsAddress =
          !currentSaved.location.address && Boolean(enrichedLocation.address);
        const addsEnrichment =
          !currentSaved.location.metadata?.enrichment &&
          Boolean(enrichedLocation.metadata?.enrichment);
        if (!addsAddress && !addsEnrichment) return null;
        const result = await api.writeSavedPlace(
          latest.trip.id,
          {
            expectedRevision: latest.trip.revision,
            location: enrichedLocation,
            notes: currentSaved.notes ?? undefined,
          },
          savedId,
        );
        return result.snapshot;
      });
    },
    [api, enqueueSilentPersist, latestSnapshotRef],
  );

  const markDetailSettled = useCallback((key: string) => {
    setSettledDetailIds((prev) => {
      if (prev.has(key)) return prev;
      const next = new Set(prev);
      next.add(key);
      return next;
    });
  }, []);

  useEffect(() => {
    if (!selectedStop || place || !online || !capabilities?.placeDetails)
      return;
    const loc = selectedStop.location;
    if (!loc || loc.latitude == null || loc.longitude == null) return;
    const matchedSaved = findMatchingSavedPlaceForStop(
      selectedStop,
      savedPlaces,
    );
    if (
      loc.metadata?.enrichment ||
      stopEnrichmentCache[selectedStop.id] ||
      matchedSaved?.location.metadata?.enrichment ||
      (matchedSaved && savedEnrichmentCache[matchedSaved.id])
    ) {
      return;
    }
    if (attemptedStopEnrichmentRef.current.has(selectedStop.id)) return;

    const query = loc.metadata?.sourceId
      ? { sourceId: loc.metadata.sourceId }
      : {
          name: (loc.name || selectedStop.title).trim(),
          latitude: loc.latitude,
          longitude: loc.longitude,
        };
    if (!("sourceId" in query) && isGenericPlaceName(query.name)) return;

    attemptedStopEnrichmentRef.current.add(selectedStop.id);
    const controller = new AbortController();
    const stopId = selectedStop.id;
    const stopLoc = loc;

    void api
      .getMapPlaceDetail(query, controller.signal)
      .then((detail) => {
        const enrichment = detail.metadata?.enrichment;
        if (!enrichment) return;
        preloadPlaceImage(enrichment.imageUrl);
        setStopEnrichmentCache((prev) => ({ ...prev, [stopId]: enrichment }));
        persistStopEnrichment(stopId, stopLoc, detail);
      })
      .catch(() => {
        // Best-effort place detail lookup on stop inspection.
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          markDetailSettled(`stop:${stopId}`);
        }
      });

    return () => {
      controller.abort();
    };
  }, [
    selectedStop,
    place,
    online,
    capabilities?.placeDetails,
    stopEnrichmentCache,
    savedEnrichmentCache,
    savedPlaces,
    api,
    persistStopEnrichment,
    markDetailSettled,
  ]);

  useEffect(() => {
    if (!selectedSavedPlace || !online || !capabilities?.placeDetails) return;
    if (
      selectedSavedPlace.location.metadata?.enrichment ||
      savedEnrichmentCache[selectedSavedPlace.id]
    ) {
      return;
    }
    if (attemptedSavedEnrichmentRef.current.has(selectedSavedPlace.id)) return;
    const savedLoc = selectedSavedPlace.location;
    const query = savedLoc.metadata?.sourceId
      ? { sourceId: savedLoc.metadata.sourceId }
      : !isGenericPlaceName(savedLoc.name)
        ? {
            name: savedLoc.name.trim(),
            latitude: savedLoc.latitude,
            longitude: savedLoc.longitude,
          }
        : null;
    if (!query) return;

    attemptedSavedEnrichmentRef.current.add(selectedSavedPlace.id);
    const controller = new AbortController();
    const savedId = selectedSavedPlace.id;

    void api
      .getMapPlaceDetail(query, controller.signal)
      .then((detail) => {
        if (!detail.metadata?.enrichment && !detail.address) return;
        preloadPlaceImage(detail.metadata?.enrichment?.imageUrl);
        if (detail.metadata?.enrichment) {
          const enrichment = detail.metadata.enrichment;
          setSavedEnrichmentCache((prev) => ({
            ...prev,
            [savedId]: enrichment,
          }));
        }
        const merged = mergeDetailedLocation(savedLoc, detail);
        setSelectedPlace((prev) =>
          prev && prev.savedPlaceId === savedId
            ? { ...prev, location: merged }
            : prev,
        );
        if (canEdit) {
          silentlyEnrichSavedPlace(savedId, merged);
        }
      })
      .catch(() => {
        // Best-effort on-demand enrichment for saved place selection.
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          markDetailSettled(`saved:${savedId}`);
        }
      });

    return () => {
      controller.abort();
    };
  }, [
    selectedSavedPlace,
    online,
    capabilities?.placeDetails,
    savedEnrichmentCache,
    api,
    canEdit,
    setSelectedPlace,
    silentlyEnrichSavedPlace,
    markDetailSettled,
  ]);

  const { preloadDoneKeysRef } = usePlanEnrichmentQueue({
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
  });

  // Dynamically discover globally ranked landmarks for the current city/neighborhood viewport
  // so major spots appear immediately from overview zoom with verified Wikimedia photos.
  useEffect(() => {
    if (
      !online ||
      !capabilities?.placeEnrichment ||
      !activeViewportLandmarkQuery ||
      typeof api.discoverMapLandmarks !== "function"
    ) {
      return;
    }
    const { bounds: quantized, key } = activeViewportLandmarkQuery;
    if (Object.hasOwn(viewportLandmarksByKey, key)) {
      return;
    }

    const controller = new AbortController();
    void api
      .discoverMapLandmarks(
        {
          west: quantized.west,
          south: quantized.south,
          east: quantized.east,
          north: quantized.north,
          limit: 24,
        },
        controller.signal,
      )
      .then((response) => {
        if (controller.signal.aborted) return;
        const results = response.results ?? [];
        setViewportLandmarksByKey((prev) => {
          const keys = Object.keys(prev);
          const next =
            keys.length >= 40
              ? Object.fromEntries(keys.slice(1).map((k) => [k, prev[k]!]))
              : { ...prev };
          next[key] = results;
          return next;
        });
        if (results.length > 0) {
          setLandmarkDetailCache((prev) => {
            const next = { ...prev };
            let changed = false;
            for (const item of results) {
              preloadPlaceImage(item.metadata?.enrichment?.imageUrl);
              const cacheKey = landmarkCacheKey(
                item.name,
                item.latitude,
                item.longitude,
              );
              preloadDoneKeysRef.current.add(`landmark:${cacheKey}`);
              if (!next[cacheKey]) {
                next[cacheKey] = item;
                changed = true;
              }
            }
            return changed ? next : prev;
          });
        }
      })
      .catch(() => {
        // Keep previously displayed landmarks or tile-discovered landmarks on transient errors.
      });

    return () => {
      controller.abort();
    };
  }, [
    api,
    online,
    capabilities?.placeEnrichment,
    activeViewportLandmarkQuery,
    viewportLandmarksByKey,
    preloadDoneKeysRef,
  ]);

  return {
    settledDetailIds,
    stopEnrichmentCache,
    savedEnrichmentCache,
    setSavedEnrichmentCache,
    visibleLandmarkCandidates,
    setVisibleLandmarkCandidates,
    setMapViewport,
    landmarkDetailCache,
    setLandmarkDetailCache,
    hydratedLandmarkKeysRef,
    viewportLandmarks,
    silentlyEnrichSavedPlace,
  };
}
