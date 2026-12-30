import type { Dispatch,RefObject,SetStateAction } from "react";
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
import { resolvePoiVisual,type PoiVisual } from "../../../lib/mapPoi";
import {
coordinates,
useMapRequest,
type Coordinates,
} from "../../../lib/maps";
import { findExistingSavedPlace } from "../../../lib/savedPlaces";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import type { MapPin } from "../../maps/MapCanvas";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import {
isGenericPlaceName,
landmarkCacheKey,
mergeDetailedLocation,
preloadPlaceImage,
} from "./placeIdentity";
import type { MapPlaceSelection,PlaceToast } from "./types";

interface CreatePlanMapSelectionProps {
  capabilities: MapsConfig["capabilities"] | undefined;
  online: TripPlanWorkspaceProps["online"];
  setLookingUpAddress: Dispatch<SetStateAction<boolean>>;
  request: ReturnType<typeof useMapRequest>;
  api: IllucApiClient;
  selectedPlaceRef: RefObject<MapPlaceSelection | undefined>;
  setSelectedPlace: Dispatch<SetStateAction<MapPlaceSelection | undefined>>;
  silentlyEnrichSavedPlace: (
    savedId: string,
    enrichedLocation: PinnedLocation,
  ) => void;
  latestSnapshotRef: RefObject<TripSnapshot>;
  setPlaceStatus: Dispatch<SetStateAction<string>>;
  setLoadingPlaceDetail: Dispatch<SetStateAction<boolean>>;
  setDayMenuPlace: Dispatch<SetStateAction<PinnedLocation | null>>;
  setSaveToast: Dispatch<SetStateAction<PlaceToast | null>>;
  wide: boolean;
  setPhoneView: (next: PhoneWorkspaceView) => void;
  locatingStop: ItineraryStop | undefined;
  onEditLocation: TripPlanWorkspaceProps["onEditLocation"];
  setPlace: (
    location?: PinnedLocation,
    savedPlaceId?: string,
    visual?: PoiVisual,
    options?: { isDroppedPin?: boolean; clearSelection?: boolean },
  ) => void;
  setPinMode: Dispatch<SetStateAction<boolean>>;
  onClearSelection: TripPlanWorkspaceProps["onClearSelection"];
  landmarkDetailCache: Record<string, PinnedLocation | null>;
  savedPlaces: SavedPlace[];
  placeTokenCounter: RefObject<number>;
  savedEnrichmentCache: Record<string, PlaceEnrichment>;
  setSavedEnrichmentCache: Dispatch<
    SetStateAction<
      Record<
        string,
        {
          summary?: string;
          imageUrl?: string;
          imageAttribution?: string;
          imageLicense?: string;
          imageSourceUrl?: string;
          wikipediaUrl?: string;
          wikidataId?: string;
          website?: string;
          phone?: string;
          openingHours?: string;
          cuisine?: string;
          fee?: string;
          wheelchair?: string;
        }
      >
    >
  >;
  pinMode: boolean;
  place: PinnedLocation | undefined;
  viewportLandmarks: PinnedLocation[];
  hydratedLandmarkKeysRef: RefObject<Set<string>>;
  setLandmarkDetailCache: Dispatch<
    SetStateAction<Record<string, PinnedLocation | null>>
  >;
  exploreResults: PinnedLocation[];
  mapOpen: boolean;
  onShowMap: TripPlanWorkspaceProps["onShowMap"];
  days: TripDaySlot[];
  pins: MapPin[];
  onMapSelect: TripPlanWorkspaceProps["onMapSelect"];
}

export function createPlanMapSelection({
  capabilities,
  online,
  setLookingUpAddress,
  request,
  api,
  selectedPlaceRef,
  setSelectedPlace,
  silentlyEnrichSavedPlace,
  latestSnapshotRef,
  setPlaceStatus,
  setLoadingPlaceDetail,
  setDayMenuPlace,
  setSaveToast,
  wide,
  setPhoneView,
  locatingStop,
  onEditLocation,
  setPlace,
  setPinMode,
  onClearSelection,
  landmarkDetailCache,
  savedPlaces,
  placeTokenCounter,
  savedEnrichmentCache,
  setSavedEnrichmentCache,
  pinMode,
  place,
  viewportLandmarks,
  hydratedLandmarkKeysRef,
  setLandmarkDetailCache,
  exploreResults,
  mapOpen,
  onShowMap,
  days,
  pins,
  onMapSelect,
}: CreatePlanMapSelectionProps) {
  function startBackgroundReverseLookup(
    token: number,
    initialLocation: PinnedLocation,
    visual: PoiVisual | undefined,
    isDroppedPin: boolean,
  ) {
    if (initialLocation.address || !capabilities?.reverseGeocoding || !online)
      return;
    setLookingUpAddress(true);
    void request.run(
      (signal) =>
        api.reverseMapLocation(
          {
            latitude: initialLocation.latitude,
            longitude: initialLocation.longitude,
            limit: 1,
          },
          signal,
        ),
      ({ results }) => {
        setLookingUpAddress(false);
        const match = results[0];
        if (!match) return;
        const resolvedAddress = match.address?.trim() || match.name?.trim();
        const active = selectedPlaceRef.current;
        if (!active || active.token !== token) return;

        const applyReverse = (current: PinnedLocation): PinnedLocation => {
          const baseLocation: PinnedLocation = {
            ...initialLocation,
            ...current,
            metadata: {
              ...initialLocation.metadata,
              ...current.metadata,
              enrichment:
                current.metadata?.enrichment ??
                initialLocation.metadata?.enrichment,
            },
          };
          const resolvedName =
            isDroppedPin && baseLocation.name === "Dropped pin"
              ? match.name?.trim() || resolvedAddress || "Dropped pin"
              : baseLocation.name;
          const mergedAttribution = Array.from(
            new Set([
              ...(baseLocation.metadata?.attribution ?? []),
              ...(match.metadata?.attribution ?? []),
            ]),
          );
          return {
            ...baseLocation,
            name: resolvedName,
            address: resolvedAddress || baseLocation.address,
            metadata: {
              ...match.metadata,
              ...baseLocation.metadata,
              timeZone:
                baseLocation.metadata?.timeZone ?? match.metadata?.timeZone,
              attribution: mergedAttribution.length
                ? mergedAttribution
                : undefined,
            },
          };
        };

        const enriched = applyReverse(active.location);
        if (active.savedPlaceId) {
          setSelectedPlace((prev) =>
            prev && prev.token === token
              ? { ...prev, location: applyReverse(prev.location) }
              : prev,
          );
          silentlyEnrichSavedPlace(active.savedPlaceId, enriched);
        } else {
          const duplicate = findExistingSavedPlace(
            enriched,
            latestSnapshotRef.current.savedPlaces ?? [],
          );
          setSelectedPlace((prev) =>
            prev && prev.token === token
              ? {
                  ...prev,
                  location: duplicate
                    ? duplicate.location
                    : applyReverse(prev.location),
                  savedPlaceId: duplicate?.id,
                  visual: prev.visual ?? visual,
                }
              : prev,
          );
        }
      },
      () => {
        setLookingUpAddress(false);
      },
    );
  }

  function selectCandidatePlace(
    location: PinnedLocation,
    visual?: PoiVisual,
    options?: { isDroppedPin?: boolean; fetchDetails?: boolean },
  ) {
    request.cancel();
    setPlaceStatus("");
    setLookingUpAddress(false);
    setLoadingPlaceDetail(false);
    setDayMenuPlace(null);
    setSaveToast(null);
    if (!wide) setPhoneView("map");

    if (locatingStop) {
      onEditLocation(locatingStop, location);
      setPlace(undefined);
      setPinMode(false);
      return;
    }

    onClearSelection();

    // Check if this landmark was already pre-loaded in our viewport landmark cache (0ms hit!).
    const preloadedKey = landmarkCacheKey(
      location.name,
      location.latitude,
      location.longitude,
    );
    const preloadedLandmark = landmarkDetailCache[preloadedKey];
    const resolvedLocation =
      preloadedLandmark && !location.metadata?.enrichment
        ? mergeDetailedLocation(location, preloadedLandmark)
        : location;

    const existing = findExistingSavedPlace(resolvedLocation, savedPlaces);
    if (existing) {
      placeTokenCounter.current += 1;
      const token = placeTokenCounter.current;
      const cachedSavedEnrichment = savedEnrichmentCache[existing.id];
      const existingLoc =
        cachedSavedEnrichment && !existing.location.metadata?.enrichment
          ? {
              ...existing.location,
              metadata: {
                ...existing.location.metadata,
                enrichment: cachedSavedEnrichment,
              },
            }
          : existing.location;
      setSelectedPlace({
        token,
        location: existingLoc,
        savedPlaceId: existing.id,
        visual,
        selection: undefined,
      });
      const existingSourceId = existingLoc.metadata?.sourceId;
      const existingQuery = existingSourceId
        ? { sourceId: existingSourceId }
        : !isGenericPlaceName(existingLoc.name)
          ? {
              name: existingLoc.name.trim(),
              latitude: existingLoc.latitude,
              longitude: existingLoc.longitude,
            }
          : null;
      if (
        !existingLoc.metadata?.enrichment &&
        options?.fetchDetails &&
        capabilities?.placeDetails &&
        existingQuery &&
        online
      ) {
        setLoadingPlaceDetail(true);
        void request.run(
          (signal) => api.getMapPlaceDetail(existingQuery, signal),
          (result) => {
            setLoadingPlaceDetail(false);
            const active = selectedPlaceRef.current;
            if (!active || active.token !== token) return;
            preloadPlaceImage(result.metadata?.enrichment?.imageUrl);
            if (result.metadata?.enrichment) {
              const enrichment = result.metadata.enrichment;
              setSavedEnrichmentCache((prev) => ({
                ...prev,
                [existing.id]: enrichment,
              }));
            }
            const merged = mergeDetailedLocation(active.location, result);
            setSelectedPlace((prev) =>
              prev && prev.token === token
                ? { ...prev, location: merged }
                : prev,
            );
            silentlyEnrichSavedPlace(existing.id, merged);
          },
          () => {
            setLoadingPlaceDetail(false);
          },
        );
      }
      return;
    }

    placeTokenCounter.current += 1;
    const token = placeTokenCounter.current;
    const isDroppedPin = Boolean(options?.isDroppedPin);
    setSelectedPlace({
      token,
      location: resolvedLocation,
      savedPlaceId: undefined,
      visual,
      isDroppedPin,
      selection: undefined,
    });

    if (resolvedLocation.metadata?.enrichment && resolvedLocation.address) {
      return;
    }

    const sourceId = resolvedLocation.metadata?.sourceId;
    const detailQuery = sourceId
      ? { sourceId }
      : !isDroppedPin && !isGenericPlaceName(resolvedLocation.name)
        ? {
            name: resolvedLocation.name.trim(),
            latitude: resolvedLocation.latitude,
            longitude: resolvedLocation.longitude,
          }
        : null;
    if (
      !resolvedLocation.metadata?.enrichment &&
      options?.fetchDetails &&
      capabilities?.placeDetails &&
      detailQuery &&
      online
    ) {
      setLookingUpAddress(!resolvedLocation.address);
      setLoadingPlaceDetail(true);
      void request.run(
        (signal) => api.getMapPlaceDetail(detailQuery, signal),
        (result) => {
          setLookingUpAddress(false);
          setLoadingPlaceDetail(false);
          const active = selectedPlaceRef.current;
          if (!active || active.token !== token) return;
          preloadPlaceImage(result.metadata?.enrichment?.imageUrl);
          const merged = mergeDetailedLocation(active.location, result);
          if (active.savedPlaceId) {
            setSelectedPlace((prev) =>
              prev && prev.token === token
                ? { ...prev, location: merged }
                : prev,
            );
            silentlyEnrichSavedPlace(active.savedPlaceId, merged);
          } else {
            const duplicate = findExistingSavedPlace(
              merged,
              latestSnapshotRef.current.savedPlaces ?? [],
            );
            setSelectedPlace((prev) =>
              prev && prev.token === token
                ? {
                    ...prev,
                    location: duplicate ? duplicate.location : merged,
                    savedPlaceId: duplicate?.id,
                  }
                : prev,
            );
          }
          if (!merged.address) {
            startBackgroundReverseLookup(token, merged, visual, isDroppedPin);
          }
        },
        () => {
          setLookingUpAddress(false);
          setLoadingPlaceDetail(false);
          startBackgroundReverseLookup(
            token,
            resolvedLocation,
            visual,
            isDroppedPin,
          );
        },
      );
      return;
    }

    startBackgroundReverseLookup(token, resolvedLocation, visual, isDroppedPin);
  }

  function choosePlace(location: PinnedLocation) {
    selectCandidatePlace(location, undefined, { fetchDetails: true });
  }

  function selectMapPoi(location: PinnedLocation, visual?: PoiVisual) {
    setPinMode(false);
    selectCandidatePlace(location, visual, { fetchDetails: true });
  }

  function handleMapBackgroundClick() {
    if (pinMode || locatingStop) return;
    if (place) {
      request.cancel();
      setPlaceStatus("");
      setLookingUpAddress(false);
      setLoadingPlaceDetail(false);
      setDayMenuPlace(null);
      setPlace(undefined);
    }
  }

  function dropPin(point: Coordinates) {
    setPinMode(false);
    if (locatingStop) {
      onEditLocation(locatingStop, {
        name: locatingStop.location?.name ?? locatingStop.title,
        address: locatingStop.location?.metadata
          ? undefined
          : (locatingStop.location?.address ?? undefined),
        latitude: point[1],
        longitude: point[0],
      });
      return;
    }
    selectCandidatePlace(
      {
        name: "Dropped pin",
        latitude: point[1],
        longitude: point[0],
      },
      undefined,
      { isDroppedPin: true },
    );
  }

  function selectPin(id: string) {
    if (id.startsWith("landmark:")) {
      const key = id.slice("landmark:".length);
      const cached =
        landmarkDetailCache[key] ??
        viewportLandmarks.find(
          (item) =>
            landmarkCacheKey(item.name, item.latitude, item.longitude) === key,
        );
      if (cached) {
        selectCandidatePlace(
          cached,
          resolvePoiVisual(cached.metadata?.category),
          {
            fetchDetails: false,
          },
        );
        const needsHydration =
          online &&
          capabilities?.placeDetails &&
          !hydratedLandmarkKeysRef.current.has(key) &&
          ((cached.metadata?.enrichment?.summary?.length ?? 0) < 110 ||
            !cached.address);
        if (needsHydration) {
          hydratedLandmarkKeysRef.current.add(key);
          const token = placeTokenCounter.current;
          const detailQuery = cached.metadata?.sourceId
            ? { sourceId: cached.metadata.sourceId }
            : {
                name: cached.name.trim(),
                latitude: cached.latitude,
                longitude: cached.longitude,
              };
          void request.run(
            (signal) => api.getMapPlaceDetail(detailQuery, signal),
            (result) => {
              const merged = mergeDetailedLocation(cached, result);
              setLandmarkDetailCache((prev) => ({ ...prev, [key]: merged }));
              const active = selectedPlaceRef.current;
              if (!active || active.token !== token) return;
              setSelectedPlace((prev) =>
                prev && prev.token === token
                  ? { ...prev, location: merged }
                  : prev,
              );
            },
            () => {
              // Keep initial landmark preview intact on hydration failure.
            },
          );
        }
      }
      return;
    }
    if (id.startsWith("explore:")) {
      const result = exploreResults[Number(id.slice("explore:".length))];
      if (result) {
        choosePlace(result);
      }
      return;
    }
    if (id.startsWith("saved:")) {
      const saved = savedPlaces.find((item) => item.id === id.slice(6));
      if (saved) {
        if (locatingStop) {
          onEditLocation(locatingStop, saved.location);
          return;
        }
        request.cancel();
        onClearSelection();
        setPlace(saved.location, saved.id, undefined, { clearSelection: true });
        setPlaceStatus("");
        setLookingUpAddress(false);
        setDayMenuPlace(null);
        if (!wide) setPhoneView("map");
        else if (!mapOpen) onShowMap?.();
      }
      return;
    }
    const stop = days
      .flatMap((item) => item.stops)
      .find((item) => item.id === id || `${item.id}:arrival` === id);
    const pin = pins.find(
      (item) =>
        item.id === id ||
        item.occurrences?.some((occ) => occ.id === id || occ.stopId === id),
    );
    const targetPoint =
      (id.endsWith(":arrival")
        ? coordinates(stop?.arrivalLocation)
        : coordinates(stop?.location)) ?? pin?.position;
    if (!stop || !targetPoint) return;
    request.cancel();
    setPlace(undefined);
    setLookingUpAddress(false);
    onMapSelect(stop, targetPoint);
  }

  return {
    choosePlace,
    selectMapPoi,
    handleMapBackgroundClick,
    dropPin,
    selectPin,
  };
}
