import indexStyleUrl from "@assets/ui/map-index-light.json?url";
import { useCallback,useState } from "react";
import type { MapsConfig } from "../../../api/types";
import { isDarkMap } from "../../../lib/mapAppearance";
import { useTheme } from "../../../lib/theme";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import type { MapCameraView } from "../../maps/MapCanvas";

interface UsePlanMapStyleProps {
  config: MapsConfig | undefined;
  mapAppearance: ReturnType<typeof useTheme>["mapAppearance"];
  resolvedTheme: "light" | "dark";
  mapOpen: boolean;
  basemap: boolean;
  wide: boolean;
  activePhoneView: PhoneWorkspaceView;
}

export function usePlanMapStyle({
  config,
  mapAppearance,
  resolvedTheme,
  mapOpen,
  basemap,
  wide,
  activePhoneView,
}: UsePlanMapStyleProps) {
  const [mapPhase, setMapPhase] = useState<"loading" | "ready" | "failed">(
    "loading",
  );
  const [mapCameraView, setMapCameraView] = useState<MapCameraView>({
    pitch: 0,
    bearing: 0,
  });
  const [failedStyleKey, setFailedStyleKey] = useState<string | null>(null);
  const [retryMap, setRetryMap] = useState(0);
  const capabilities = config?.capabilities;
  const style = config?.style;
  const isOpenFreeMapStyle = style?.mode === "openfreemap";
  const currentStyleKey = `${style?.mode ?? ""}:${style?.url ?? ""}`;
  const styleFailed = failedStyleKey === currentStyleKey;
  const useIndexStyle = isOpenFreeMapStyle && !styleFailed;
  const styleUrl = useIndexStyle ? indexStyleUrl : style?.url;
  const darkMap = isOpenFreeMapStyle
    ? isDarkMap(mapAppearance.base)
    : resolvedTheme === "dark";
  const usableStyle = style?.mode !== "disabled" && Boolean(style?.url);
  const mapVisible = mapOpen && usableStyle && basemap;
  const showMapControls = mapOpen && (wide || activePhoneView === "map");

  const handlePhaseChange = useCallback(
    (next: "loading" | "ready" | "failed") => {
      if (next === "failed" && useIndexStyle) {
        setFailedStyleKey(currentStyleKey);
        return;
      }
      setMapPhase(next);
    },
    [useIndexStyle, currentStyleKey],
  );

  return {
    mapPhase,
    mapCameraView,
    setMapCameraView,
    setFailedStyleKey,
    retryMap,
    setRetryMap,
    capabilities,
    style,
    isOpenFreeMapStyle,
    useIndexStyle,
    styleUrl,
    darkMap,
    usableStyle,
    mapVisible,
    showMapControls,
    handlePhaseChange,
  };
}
