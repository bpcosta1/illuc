import type { Dispatch,RefObject,SetStateAction } from "react";
import type {
ItineraryStop,
MapsConfig,
PinnedLocation,
SavedPlace,
} from "../../../api/types";
import type { PoiVisual } from "../../../lib/mapPoi";
import type { Coordinates } from "../../../lib/maps";
import { buildSavedPlaceEntries } from "../../../lib/savedPlaces";
import type { ResolvedTripSearchScope } from "../../../lib/searchScope";
import { useTheme } from "../../../lib/theme";
import { MapPinIcon } from "../../Icons";
import {
MapCanvas,
type CameraPadding,
type MapCameraSnapshot,
type MapCameraView,
type MapCanvasControls,
type MapLines,
type MapPin,
type MapViewportSnapshot,
} from "../../maps/MapCanvas";
import type { SavedPlacesFilter } from "../SavedPlaceControls";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";

interface PlanMapLayerProps {
  mapOpen: boolean;
  showMapControls: boolean;
  mapVisible: boolean;
  retryMap: number;
  styleUrl: string | undefined;
  isOpenFreeMapStyle: boolean;
  mapAppearance: ReturnType<typeof useTheme>["mapAppearance"];
  pins: MapPin[];
  defaultFitPins: MapPin[];
  lines: MapLines;
  gapPinId?: string;
  gapFitKey?: string;
  resolvedScope: ResolvedTripSearchScope;
  destination: Coordinates | null;
  initialCamera: MapCameraSnapshot | null | undefined;
  onCameraSnapshotChange: TripPlanWorkspaceProps["onCameraSnapshotChange"];
  cameraPadding: CameraPadding;
  isSavedMode: boolean;
  wide: boolean;
  mapControlsRef: RefObject<MapCanvasControls | null>;
  handlePhaseChange: (next: "loading" | "ready" | "failed") => void;
  setMapCameraView: Dispatch<SetStateAction<MapCameraView>>;
  capabilities: MapsConfig["capabilities"] | undefined;
  setVisibleLandmarkCandidates: Dispatch<SetStateAction<PinnedLocation[]>>;
  setMapViewport: Dispatch<SetStateAction<MapViewportSnapshot | null>>;
  activeSavedFilter: SavedPlacesFilter;
  activeSavedSearch: string;
  filteredSavedEntries: ReturnType<typeof buildSavedPlaceEntries>;
  mapDayIds: string[];
  basePins: MapPin[];
  place: PinnedLocation | undefined;
  selectedSavedPlace: SavedPlace | undefined;
  selection: TripPlanWorkspaceProps["selection"];
  placeFocus: { point: Coordinates } | undefined;
  pinMode: boolean;
  locatingStop: ItineraryStop | undefined;
  style: MapsConfig["style"] | undefined;
  dropPin: (point: Coordinates) => void;
  selectPin: (id: string) => void;
  selectMapPoi: (location: PinnedLocation, visual?: PoiVisual) => void;
  handleMapBackgroundClick: () => void;
  setFailedStyleKey: Dispatch<SetStateAction<string | null>>;
  setRetryMap: Dispatch<SetStateAction<number>>;
  configError: string | undefined;
  config: MapsConfig | undefined;
  usableStyle: boolean;
}

export function PlanMapLayer({
  mapOpen,
  showMapControls,
  mapVisible,
  retryMap,
  styleUrl,
  isOpenFreeMapStyle,
  mapAppearance,
  pins,
  defaultFitPins,
  lines,
  gapPinId,
  gapFitKey,
  resolvedScope,
  destination,
  initialCamera,
  onCameraSnapshotChange,
  cameraPadding,
  isSavedMode,
  wide,
  mapControlsRef,
  handlePhaseChange,
  setMapCameraView,
  capabilities,
  setVisibleLandmarkCandidates,
  setMapViewport,
  activeSavedFilter,
  activeSavedSearch,
  filteredSavedEntries,
  mapDayIds,
  basePins,
  place,
  selectedSavedPlace,
  selection,
  placeFocus,
  pinMode,
  locatingStop,
  style,
  dropPin,
  selectPin,
  selectMapPoi,
  handleMapBackgroundClick,
  setFailedStyleKey,
  setRetryMap,
  configError,
  config,
  usableStyle,
}: PlanMapLayerProps) {
  return (
    <>
      {/* Full-bleed Map Layer */}
      {mapOpen && (
        <div
          className={`plan-map-layer absolute inset-0 [&_.map-viewport]:absolute [&_.map-viewport]:inset-0 [&_.map-viewport]:h-full [&_.map-viewport]:m-0 [&_.map-viewport]:rounded-none [&_.map-viewport_.map-fallback]:pl-[var(--map-inset-left,24px)] [&_.map-viewport_.map-fallback]:pr-[var(--map-inset-right,24px)] ${gapPinId ? "[&_.map-marker--selected_.map-poi-pin-body]:fill-[var(--pin-color)]" : ""}`}
          inert={!showMapControls}
        >
          {mapVisible ? (
            <MapCanvas
              key={retryMap}
              styleUrl={styleUrl!}
              appearance={isOpenFreeMapStyle ? mapAppearance : undefined}
              pins={pins}
              fitPins={defaultFitPins}
              lines={lines}
              initialCenter={resolvedScope.defaultArea?.center ?? destination}
              initialCamera={initialCamera}
              onCameraSnapshotChange={onCameraSnapshotChange}
              cameraPadding={cameraPadding}
              hideBuiltInActions
              itineraryLabels={!isSavedMode && wide}
              controlsRef={mapControlsRef}
              onPhaseChange={handlePhaseChange}
              onCameraViewChange={setMapCameraView}
              onVisibleLandmarksChange={
                capabilities?.placeEnrichment
                  ? setVisibleLandmarkCandidates
                  : undefined
              }
              onViewportChange={
                capabilities?.placeEnrichment ? setMapViewport : undefined
              }
              fitKey={
                isSavedMode
                  ? `saved:${activeSavedFilter}:${activeSavedSearch}:${filteredSavedEntries.map((e) => e.place.id).join(",")}`
                  : gapFitKey ?? `${mapDayIds.join(",")}:${basePins.length > 0}`
              }
              fitWithPadding={Boolean(gapFitKey)}
              selected={
                gapPinId ?? (place
                  ? selectedSavedPlace
                    ? pins.find(
                        (pin) =>
                          pin.id === `saved:${selectedSavedPlace.id}` ||
                          pin.savedPlaceId === selectedSavedPlace.id,
                      )?.id
                    : "place"
                  : selection
                    ? pins.find(
                        (pin) =>
                          pin.id === selection.stopId ||
                          pin.id === `${selection.stopId}:arrival` ||
                          pin.occurrences?.some(
                            (occ) =>
                              occ.stopId === selection.stopId ||
                              occ.id === selection.stopId,
                          ),
                      )?.id
                    : undefined)
              }
              focus={gapPinId ? undefined : placeFocus ?? selection}
              pinMode={pinMode || Boolean(locatingStop)}
              selectPoiInPinMode={pinMode || Boolean(locatingStop)}
              basemapAttribution={style?.attribution}
              onPin={dropPin}
              onSelect={(id) => {
                if (id !== gapPinId) selectPin(id);
              }}
              onSelectMapPoi={selectMapPoi}
              onBackgroundClick={handleMapBackgroundClick}
              onRetry={() => {
                setFailedStyleKey(null);
                setRetryMap((value) => value + 1);
              }}
            />
          ) : (
            <div
              className="flex flex-col items-center justify-center gap-2 py-6 text-center text-text-secondary bg-surface-subtle absolute inset-0 pl-[var(--map-inset-left,16px)] pr-[var(--map-inset-right,16px)]"
              role="status"
            >
              <MapPinIcon size={28} />
              <span>
                {configError
                  ? "Map settings could not be loaded."
                  : !config
                    ? "Loading map settings..."
                    : !usableStyle
                      ? "Basemap disabled on this server."
                      : "Basemap hidden."}
              </span>
            </div>
          )}
        </div>
      )}
    </>
  );
}
