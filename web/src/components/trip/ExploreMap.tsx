import { useMemo, useState } from "react";
import indexStyleUrl from "@assets/ui/map-index-light.json?url";
import type { ExploreItem } from "../../lib/exploreModel";
import { coordinates } from "../../lib/maps";
import { useTheme } from "../../lib/theme";
import { MapCanvas, type MapCameraSnapshot, type MapLines, type MapPin } from "../maps/MapCanvas";
import { Attribution } from "../maps/Attribution";
import { MapIcon } from "../Icons";
import type { MapsConfig, TripSnapshot } from "../../api/types";

const emptyLines: MapLines = { type: "FeatureCollection", features: [] };
function categoryColor(category: ExploreItem["category"]): string {
  switch (category) {
    case "food": return "#8a4b32";
    case "outdoors": return "#3c6b4c";
    case "shopping": return "#765e96";
    case "sights": return "#356b8b";
    default: return "#555b61";
  }
}

export interface ExploreCamera {
  fitKey: string;
  camera: MapCameraSnapshot;
}

interface ExploreMapProps {
  snapshot: TripSnapshot;
  config?: MapsConfig;
  configError?: string;
  retryConfig: () => void;
  initialCamera?: ExploreCamera | null;
  onCameraSnapshotChange?: (snapshot: ExploreCamera) => void;
  items: ExploreItem[];
  selectedItem?: ExploreItem;
  onSelect: (key: string) => void;
};

export function ExploreMap({
  snapshot, config, configError, retryConfig, initialCamera, onCameraSnapshotChange,
  items, selectedItem, onSelect,
}: ExploreMapProps) {
  const { mapAppearance } = useTheme();
  const [mapAttempt, setMapAttempt] = useState(0);
  const style = config?.style;
  const styleUrl = style?.mode === "openfreemap" ? indexStyleUrl : style?.url;
  const mapAvailable = Boolean(styleUrl && style?.mode !== "disabled");

  const pins = useMemo<MapPin[]>(
    () => items.flatMap((item, index) => {
      const point = coordinates(item.location);
      return point
        ? [{
            id: item.key,
            title: item.location.name,
            position: point,
            label: String(index + 1),
            color: categoryColor(item.category),
            variant: "stop",
            savedPlaceId: item.savedPlaceId,
            saved: Boolean(item.savedPlaceId),
          }]
        : [];
    }),
    [items],
  );
  const destination = coordinates(snapshot.trip.destination);
  const fitKey = JSON.stringify([snapshot.trip.id, pins.map((pin) => [pin.id, pin.position])]);
  const focus = useMemo(() => {
    const point = selectedItem && coordinates(selectedItem.location);
    return point ? { point } : undefined;
  }, [selectedItem]);
  return (
    <div className="relative min-h-0 min-w-0 flex-1 overflow-hidden bg-surface-subtle [&_.map-viewport]:h-full [&_.map-camera-actions]:absolute [&_.map-camera-actions]:left-3 [&_.map-camera-actions]:top-3 [&_.map-camera-actions_button]:min-h-11 [&_.map-camera-actions_button]:rounded-pill [&_.map-camera-actions_button]:px-4 [&_.map-camera-actions_button]:text-sm [&_.map-camera-actions_button]:font-semibold" role="region" aria-label="Explore map">
      {mapAvailable ? (
        <MapCanvas
          key={mapAttempt}
          styleUrl={styleUrl!}
          appearance={style?.mode === "openfreemap" ? mapAppearance : undefined}
          pins={pins}
          fitPins={pins}
          lines={emptyLines}
          selected={selectedItem?.key}
          focus={focus}
          fitKey={fitKey}
          initialCenter={destination}
          initialCamera={initialCamera?.fitKey === fitKey ? initialCamera.camera : undefined}
          onCameraSnapshotChange={(camera) => onCameraSnapshotChange?.({ fitKey, camera })}
          hideBuiltInActions={false}
          itineraryLabels={false}
          pinMode={false}
          basemapAttribution={style?.attribution}
          onPin={() => undefined}
          onSelect={onSelect}
          onRetry={() => setMapAttempt((value) => value + 1)}
        />
      ) : (
        <div className="absolute inset-0 flex flex-col items-center justify-center gap-2 px-6 text-center text-text-secondary" role="status">
          <MapIcon size={28} />
          <span>{configError ?? (config ? "The basemap is unavailable on this server." : "Loading map settings…")}</span>
          {configError && <button type="button" className="min-h-10 rounded-pill border border-solid border-divider bg-surface px-3 text-sm font-semibold text-text-primary" onClick={retryConfig}>Retry map</button>}
        </div>
      )}
      {mapAvailable && style?.attribution?.length ? (
        <div className="absolute bottom-1 left-1 max-w-[72%] rounded-lg bg-surface px-2 py-1">
          <Attribution labels={style.attribution} />
        </div>
      ) : null}
    </div>
  );
}
