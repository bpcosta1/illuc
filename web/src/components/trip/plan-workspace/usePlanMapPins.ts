import { useMemo } from "react";
import type {
ItineraryStop,
MapsConfig,
PinnedLocation,
PlaceEnrichment,
SavedPlace,
} from "../../../api/types";
import { buildDayContinuations,type TripDaySlot } from "../../../lib/dates";
import { nearbyDistanceMeters } from "../../../lib/mapDayComparison";
import {
buildPlanModePins,
buildSavedModePins,
} from "../../../lib/mapPinLayout";
import { resolvePoiVisual,type PoiVisual } from "../../../lib/mapPoi";
import type { Coordinates } from "../../../lib/maps";
import { buildSavedPlaceEntries } from "../../../lib/savedPlaces";
import {
resolveCameraFitPins,
type ResolvedTripSearchScope,
} from "../../../lib/searchScope";
import type { MapPin } from "../../maps/MapCanvas";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { landmarkCacheKey } from "./placeIdentity";
import type { EditPlace } from "./types";

interface UsePlanMapPinsProps {
  edit: EditPlace | undefined;
  isSavedMode: boolean;
  filteredSavedEntries: ReturnType<typeof buildSavedPlaceEntries>;
  days: TripDaySlot[];
  online: TripPlanWorkspaceProps["online"];
  stopEnrichmentCache: Record<string, PlaceEnrichment>;
  savedEnrichmentCache: Record<string, PlaceEnrichment>;
  place: PinnedLocation | undefined;
  selectedSavedPlace: SavedPlace | undefined;
  activePoiVisual: PoiVisual | undefined;
  mapDays: TripDaySlot[];
  comparing: boolean;
  continuationsByDate: ReturnType<typeof buildDayContinuations>;
  savedPlaces: SavedPlace[];
  selectedStop: ItineraryStop | undefined;
  selection: TripPlanWorkspaceProps["selection"];
  capabilities: MapsConfig["capabilities"] | undefined;
  viewportLandmarks: PinnedLocation[];
  landmarkDetailCache: Record<string, PinnedLocation | null>;
  visibleLandmarkCandidates: PinnedLocation[];
  exploreResults: PinnedLocation[];
  resolvedScope: ResolvedTripSearchScope;
}

export function usePlanMapPins({
  edit,
  isSavedMode,
  filteredSavedEntries,
  days,
  online,
  stopEnrichmentCache,
  savedEnrichmentCache,
  place,
  selectedSavedPlace,
  activePoiVisual,
  mapDays,
  comparing,
  continuationsByDate,
  savedPlaces,
  selectedStop,
  selection,
  capabilities,
  viewportLandmarks,
  landmarkDetailCache,
  visibleLandmarkCandidates,
  exploreResults,
  resolvedScope,
}: UsePlanMapPinsProps) {
  const basePins = useMemo(() => {
    const draftPoint = edit?.point && !edit.place ? edit.point : null;
    if (isSavedMode) {
      return buildSavedModePins({
        filteredSavedEntries,
        days,
        online,
        stopEnrichmentCache,
        savedEnrichmentCache,
        selectedPlace: place,
        selectedSavedPlace,
        activePoiSymbol: activePoiVisual?.symbol,
        draftPoint,
      });
    }

    return buildPlanModePins({
      days,
      mapDays,
      comparing,
      continuationsByDate,
      savedPlaces,
      online,
      stopEnrichmentCache,
      savedEnrichmentCache,
      selectedStop,
      selection,
      selectedPlace: place,
      selectedSavedPlace,
      activePoiSymbol: activePoiVisual?.symbol,
      draftPoint,
    });
  }, [
    isSavedMode,
    filteredSavedEntries,
    mapDays,
    comparing,
    continuationsByDate,
    days,
    savedPlaces,
    place,
    online,
    stopEnrichmentCache,
    savedEnrichmentCache,
    selectedSavedPlace,
    activePoiVisual?.symbol,
    edit,
    selection,
    selectedStop,
  ]);

  const landmarkPins = useMemo<MapPin[]>(() => {
    if (!online || !capabilities?.placeEnrichment) return [];
    const result: MapPin[] = [];
    const seenWikidata = new Set<string>();
    const seenNames = new Set<string>();

    const tryPush = (detailed: PinnedLocation, cacheKey: string) => {
      const imageUrl = detailed.metadata?.enrichment?.imageUrl;
      if (!imageUrl) return;
      const wikidataId = detailed.metadata?.enrichment?.wikidataId?.trim();
      if (wikidataId && seenWikidata.has(wikidataId)) return;
      const normName = detailed.name.trim().toLowerCase();
      if (!normName || seenNames.has(normName)) return;
      const point: Coordinates = [detailed.longitude, detailed.latitude];
      const overlapsBase = basePins.some(
        (pin) => nearbyDistanceMeters(pin.position, point) <= 75,
      );
      if (overlapsBase) return;
      if (
        place &&
        nearbyDistanceMeters([place.longitude, place.latitude], point) <= 75
      ) {
        return;
      }
      const overlapsLandmark = result.some(
        (pin) => nearbyDistanceMeters(pin.position, point) <= 80,
      );
      if (overlapsLandmark) return;

      if (wikidataId) seenWikidata.add(wikidataId);
      seenNames.add(normName);
      result.push({
        id: `landmark:${cacheKey}`,
        title: detailed.name,
        position: point,
        label: "•",
        color: "#111111",
        variant: "landmark",
        poiSymbol: resolvePoiVisual(detailed.metadata?.category).symbol,
        imageUrl,
      });
    };

    // Prioritize server-ranked notable landmarks first so global fame drives placement order.
    for (const landmark of viewportLandmarks) {
      const key = landmarkCacheKey(
        landmark.name,
        landmark.latitude,
        landmark.longitude,
      );
      const cached = landmarkDetailCache[key] ?? landmark;
      tryPush(cached, key);
    }

    // Supplement with tile-discovered local landmarks at closer zoom levels.
    for (const candidate of visibleLandmarkCandidates) {
      const key = landmarkCacheKey(
        candidate.name,
        candidate.latitude,
        candidate.longitude,
      );
      const detailed = landmarkDetailCache[key];
      if (!detailed) continue;
      tryPush(detailed, key);
    }

    return result;
  }, [
    online,
    capabilities?.placeEnrichment,
    viewportLandmarks,
    visibleLandmarkCandidates,
    landmarkDetailCache,
    basePins,
    place,
  ]);

  const pins = useMemo(
    () => [
      ...landmarkPins,
      ...basePins,
      ...exploreResults.flatMap((location, index): MapPin[] =>
        place?.longitude === location.longitude &&
        place.latitude === location.latitude
          ? []
          : [
              {
                id: `explore:${index}`,
                title: location.name,
                position: [location.longitude, location.latitude],
                label: "•",
                color: "#375967",
                variant: "poi",
                poiSymbol: resolvePoiVisual(location.metadata?.category).symbol,
                imageUrl: online
                  ? location.metadata?.enrichment?.imageUrl
                  : undefined,
              },
            ],
      ),
    ],
    [landmarkPins, basePins, exploreResults, place, online],
  );

  const { defaultFitPins, hasDistantEndpoints } = useMemo(
    () =>
      isSavedMode
        ? { defaultFitPins: basePins, hasDistantEndpoints: false }
        : resolveCameraFitPins(
            pins.filter((pin) => pin.variant !== "landmark"),
            resolvedScope.distantPinIds,
          ),
    [isSavedMode, basePins, pins, resolvedScope.distantPinIds],
  );

  return {
    basePins,
    pins,
    defaultFitPins,
    hasDistantEndpoints,
  };
}
