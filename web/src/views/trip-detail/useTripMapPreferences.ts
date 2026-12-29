import {
useEffect,
useLayoutEffect,
useState
} from "react";
import type { ItineraryStop,MapsConfig } from "../../api/types";
import type { StopSelection } from "./types";

export function useTripMapPreferences(
  config: MapsConfig | undefined,
  configError: string | undefined,
) {
  const [wide, setWide] = useState(
    () => window.matchMedia("(min-width: 960px)").matches,
  );
  const [mapPreference, setMapOpen] = useState<boolean | null>(() => {
    try {
      const stored = localStorage.getItem("illuc.plan.mapOpen");
      return stored === null ? null : stored === "true";
    } catch {
      return null;
    }
  });
  const mapOpen =
    mapPreference ?? (config?.style.mode !== "disabled" && !configError);
  const [basemap, setBasemap] = useState(() => {
    try {
      return localStorage.getItem("illuc.basemap") !== "hidden";
    } catch {
      return true;
    }
  });

  useEffect(() => {
    if (mapPreference === null) return;
    try {
      localStorage.setItem("illuc.plan.mapOpen", String(mapPreference));
    } catch {
      // Storage may be disabled.
    }
  }, [mapPreference]);

  const [selection, setSelection] = useState<StopSelection>();

  useLayoutEffect(() => {
    const stopId = selection?.stopId ?? null;
    const historyState = window.history.state;
    if (historyState?.tripWorkspaceStopId !== stopId) {
      window.history.replaceState(
        { ...historyState, tripWorkspaceStopId: stopId },
        "",
      );
    }
  });

  const [locatingStop, setLocatingStop] = useState<ItineraryStop>();
  useEffect(() => {
    const media = window.matchMedia("(min-width: 960px)");
    const change = () => setWide(media.matches);
    media.addEventListener("change", change);
    return () => media.removeEventListener("change", change);
  }, []);

  const handleToggleBasemap = () => {
    setBasemap((prev) => {
      const next = !prev;
      try {
        localStorage.setItem("illuc.basemap", next ? "shown" : "hidden");
      } catch {
        // Storage may be disabled.
      }
      return next;
    });
  };

  return {
    wide,
    mapOpen,
    setMapOpen,
    basemap,
    handleToggleBasemap,
    selection,
    setSelection,
    locatingStop,
    setLocatingStop,
  };
}
