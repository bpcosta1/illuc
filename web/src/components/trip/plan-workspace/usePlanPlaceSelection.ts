import { useEffect,useMemo,useRef,useState } from "react";
import type { PinnedLocation,TripSnapshot } from "../../../api/types";
import { resolvePoiVisual,type PoiVisual } from "../../../lib/mapPoi";
import type { Coordinates } from "../../../lib/maps";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { noPlaces,type MapPlaceSelection } from "./types";

interface UsePlanPlaceSelectionProps {
  retainedPlaceSelections: TripPlanWorkspaceProps["retainedPlaceSelections"];
  snapshot: TripSnapshot;
  initialSavedPlaceId: TripPlanWorkspaceProps["initialSavedPlaceId"];
  selection: TripPlanWorkspaceProps["selection"];
  isSavedMode: boolean;
  onPlaceSelectionsChange: TripPlanWorkspaceProps["onPlaceSelectionsChange"];
}

export function usePlanPlaceSelection({
  retainedPlaceSelections,
  snapshot,
  initialSavedPlaceId,
  selection,
  isSavedMode,
  onPlaceSelectionsChange,
}: UsePlanPlaceSelectionProps) {
  const [planPlace, setPlanPlace] = useState(
    () => retainedPlaceSelections?.plan,
  );
  const [savedPlace, setSavedPlace] = useState<MapPlaceSelection | undefined>(
    () => {
      const initial = snapshot.savedPlaces?.find(
        (item) => item.id === initialSavedPlaceId,
      );
      return initial
        ? {
            token: (retainedPlaceSelections?.saved?.token ?? 0) + 1,
            location: initial.location,
            savedPlaceId: initial.id,
            selection,
          }
        : retainedPlaceSelections?.saved;
    },
  );
  const selectedPlace = isSavedMode ? savedPlace : planPlace;
  const setSelectedPlace = isSavedMode ? setSavedPlace : setPlanPlace;
  const placeTokenCounter = useRef(
    Math.max(planPlace?.token ?? 0, savedPlace?.token ?? 0),
  );
  useEffect(() => {
    onPlaceSelectionsChange?.({ plan: planPlace, saved: savedPlace });
  }, [onPlaceSelectionsChange, planPlace, savedPlace]);
  const selectedPlaceRef = useRef(selectedPlace);
  const latestSnapshotRef = useRef(snapshot);
  useEffect(() => {
    selectedPlaceRef.current = selectedPlace;
  }, [selectedPlace]);
  useEffect(() => {
    latestSnapshotRef.current = snapshot;
  }, [snapshot]);

  const savedPlaces = useMemo(
    () =>
      [...(snapshot.savedPlaces ?? noPlaces)].sort((a, b) =>
        b.createdAt.localeCompare(a.createdAt),
      ),
    [snapshot.savedPlaces],
  );

  const activeSelectedPlace =
    selectedPlace?.selection === selection ? selectedPlace : undefined;
  const placeSavedId = activeSelectedPlace?.savedPlaceId;
  const selectedSavedPlace = placeSavedId
    ? savedPlaces.find((item) => item.id === placeSavedId)
    : undefined;
  const place = selectedSavedPlace?.location ?? activeSelectedPlace?.location;
  const placeVisual = activeSelectedPlace?.visual;

  const activePoiVisual = useMemo(
    () =>
      place
        ? placeVisual?.symbol
          ? placeVisual
          : resolvePoiVisual(place.metadata?.category)
        : undefined,
    [place, placeVisual],
  );
  const placeFocus = useMemo(
    () =>
      place
        ? { point: [place.longitude, place.latitude] as Coordinates }
        : undefined,
    [place],
  );

  function setPlace(
    location?: PinnedLocation,
    savedPlaceId?: string,
    visual?: PoiVisual,
    options?: { isDroppedPin?: boolean; clearSelection?: boolean },
  ) {
    if (!location) {
      setSelectedPlace(undefined);
      return;
    }
    placeTokenCounter.current += 1;
    setSelectedPlace({
      token: placeTokenCounter.current,
      location,
      savedPlaceId,
      visual,
      isDroppedPin: options?.isDroppedPin,
      selection: options?.clearSelection ? undefined : selection,
    });
  }

  const [dayMenuPlace, setDayMenuPlace] = useState<PinnedLocation | null>(null);
  const dayMenuOpen = Boolean(place && dayMenuPlace === place);
  const dayPickerRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!dayMenuOpen) return;
    function handlePointerDown(event: PointerEvent) {
      if (
        dayPickerRef.current &&
        !dayPickerRef.current.contains(event.target as Node)
      ) {
        setDayMenuPlace(null);
      }
    }
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") {
        setDayMenuPlace(null);
      }
    }
    document.addEventListener("pointerdown", handlePointerDown);
    document.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("pointerdown", handlePointerDown);
      document.removeEventListener("keydown", handleKeyDown);
    };
  }, [dayMenuOpen]);

  const [placeStatus, setPlaceStatus] = useState("");
  const [lookingUpAddress, setLookingUpAddress] = useState(false);
  const [loadingPlaceDetail, setLoadingPlaceDetail] = useState(false);

  return {
    setSelectedPlace,
    placeTokenCounter,
    selectedPlaceRef,
    latestSnapshotRef,
    savedPlaces,
    activeSelectedPlace,
    placeSavedId,
    selectedSavedPlace,
    place,
    placeVisual,
    activePoiVisual,
    placeFocus,
    setPlace,
    setDayMenuPlace,
    dayMenuOpen,
    dayPickerRef,
    placeStatus,
    setPlaceStatus,
    lookingUpAddress,
    setLookingUpAddress,
    loadingPlaceDetail,
    setLoadingPlaceDetail,
  };
}
