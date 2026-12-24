import { ChoiceField, MomentField } from "../Pickers";
import { useStopDrag } from "./useStopDrag";
import indexStyleUrl from "@assets/ui/map-index-light.json?url";
import { placePhoto, stopPhoto } from "../../lib/photos";
import {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type KeyboardEvent as ReactKeyboardEvent,
  type PointerEvent as ReactPointerEvent,
} from "react";
import iconUrl from "@assets/icon.svg";
import { isDarkMap } from "../../lib/mapAppearance";
import type { IllucApiClient } from "../../api/client";
import type {
  CalculatedRoute,
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  RouteMode,
  SavedPlace,
  SavedRoute,
  TripSnapshot,
} from "../../api/types";
import {
  formatLocalDateLong,
  formatLocalDatePill,
  formatStopSchedule,
  type TripDaySlot,
} from "../../lib/dates";
import {
  coordinates,
  dayColors,
  routeKey,
  routeMatches,
  routeModes,
  travelSummary,
  useMapRequest,
  type Coordinates,
} from "../../lib/maps";
import {
  BALANCED_PANEL_WIDTH,
  resolvePanelWidth,
  getPanelBounds,
  getPanelDetents,
  readStoredPanelWidth,
  resolvePanelDrag,
  stepPanelDetent,
  writeStoredPanelWidth,
  type PanelDragResult,
  type PanelWidth,
} from "../../lib/planPanelLayout";
import {
  findExistingSavedPlace,
  findPlannedMatchesForPlace,
  formatCoordinatesLabel,
  formatPlaceSubtitle,
  formatPlannedDayBadge,
} from "../../lib/savedPlaces";
import { ConfirmDialog } from "../ConfirmDialog";
import {
  BookmarkIcon,
  CategoryIcon,
  CheckIcon,
  ChevronDownIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  ClockIcon,
  CloseIcon,
  EditIcon,
  FitPinsIcon,
  MapPinIcon,
  PlusIcon,
  PoiSymbolIcon,
  SearchIcon,
  TicketIcon,
} from "../Icons";
import { resolvePoiVisual, type PoiVisual } from "../../lib/mapPoi";
import { Modal } from "../Modal";
import { Attribution, MapStyleCredits } from "../maps/Attribution";
import { DayRoutes, type RouteState, type TripWrite } from "../maps/DayRoutes";
import { LocationSearch } from "../maps/LocationSearch";
import {
  MapCanvas,
  type CameraPadding,
  type MapCanvasControls,
  type MapLines,
  type MapPin,
} from "../maps/MapCanvas";
import { PlaceEditor } from "../maps/PlaceEditor";
import {
  SavedPlaceActionsMenu,
  SavedPlaceDayPicker,
  type SavedPlacesFilter,
} from "./SavedPlaceControls";
import { StopActionsMenu } from "./StopActionsMenu";
import { useTheme } from "../../lib/theme";

export interface TripPlanWorkspaceProps {
  api: IllucApiClient;
  config?: MapsConfig;
  configError?: string;
  retryConfig: () => void;
  snapshot: TripSnapshot;
  days: TripDaySlot[];
  selectedDay: string;
  defaultDay: string;
  selection?: { stopId: string; point: Coordinates };
  locatingStop?: ItineraryStop;
  online: boolean;
  busy: boolean;
  canEdit?: boolean;
  wide: boolean;
  basemap: boolean;
  panelMode?: "itinerary" | "saved";
  savedFilter?: SavedPlacesFilter;
  onSavedFilterChange?: (filter: SavedPlacesFilter) => void;
  savedSearch?: string;
  onSavedSearchChange?: (search: string) => void;
  focusSearchToken?: number;
  initialSavedPlaceId?: string;
  onSilentSnapshot?: (snapshot: TripSnapshot) => void;
  onToggleBasemap: () => void;
  feedback?: string;
  reload?: () => Promise<TripSnapshot | null>;
  write: TripWrite;
  onConflict: () => void;
  onSelectDay: (day: string) => void;
  onHideMap: () => void;
  onMapSelect: (stop: ItineraryStop, point: Coordinates) => void;
  onClearSelection: () => void;
  onViewStopInItinerary: (stop: ItineraryStop) => void;
  onAddStop: (dayDate: string) => void;
  onEditStop: (stop: ItineraryStop) => void;
  onMoveUpStop: (stop: ItineraryStop) => void;
  onMoveDownStop: (stop: ItineraryStop) => void;
  onReorderStop: (stop: ItineraryStop, targetIndex: number, day: string) => void;
  onMoveDayStop: (stop: ItineraryStop) => void;
  onDeleteStop: (stop: ItineraryStop) => void;
  onLocate: (stop?: ItineraryStop) => void;
  onEditLocation: (stop: ItineraryStop, location?: PinnedLocation) => void;
  onAddLocation: (location: PinnedLocation, dayDate: string) => void;
  onAddedSavedPlace: (day: string) => void;
}

type MobileSheet = "map" | "days";
type EditPlace = { point: Coordinates | null; place?: SavedPlace; revision: number };
type PlaceToast =
  | {
      kind: "saved";
      message: string;
      savedPlaceId: string;
      location: PinnedLocation;
      visual?: PoiVisual;
    }
  | {
      kind: "removed";
      message: string;
      location: PinnedLocation;
      notes?: string | null;
      visual?: PoiVisual;
    };

const noPlaces: SavedPlace[] = [];
const noRoutes: SavedRoute[] = [];

function visibleStops(days: TripDaySlot[], selectedDay: string) {
  return selectedDay === "all" ? days : days.filter((day) => day.date === selectedDay);
}

function line(points: number[][], color: string, dashed: boolean): MapLines["features"][number] {
  let previous = points[0]![0]!;
  const wrapped = points.map(([longitude, latitude]) => {
    previous = longitude! + Math.round((previous - longitude!) / 360) * 360;
    return [previous, latitude!];
  });
  return {
    type: "Feature",
    geometry: { type: "LineString", coordinates: wrapped },
    properties: { color, dashed },
  };
}

export function TripPlanWorkspace({
  api,
  config,
  configError,
  retryConfig,
  snapshot,
  days,
  selectedDay: committedDay,
  defaultDay,
  selection,
  locatingStop,
  online,
  busy,
  canEdit = true,
  wide,
  basemap,
  panelMode = "itinerary",
  savedFilter = "all",
  onSavedFilterChange,
  savedSearch,
  onSavedSearchChange,
  focusSearchToken,
  initialSavedPlaceId,
  onSilentSnapshot,
  onToggleBasemap,
  feedback,
  reload,
  write,
  onConflict,
  onSelectDay,
  onHideMap,
  onMapSelect,
  onClearSelection,
  onViewStopInItinerary,
  onAddStop,
  onEditStop,
  onMoveUpStop,
  onMoveDownStop,
  onReorderStop,
  onMoveDayStop,
  onDeleteStop,
  onLocate,
  onEditLocation,
  onAddLocation,
  onAddedSavedPlace,
}: TripPlanWorkspaceProps) {
  const { resolved: resolvedTheme, mapAppearance } = useTheme();
  const request = useMapRequest();
  const stageRef = useRef<HTMLElement>(null);
  const mapControlsRef = useRef<MapCanvasControls | null>(null);
  const isSavedMode = panelMode === "saved";

  const [leftOpen, setLeftOpen] = useState(() => {
    try { return localStorage.getItem("illuc.plan.leftOpen") !== "false"; } catch { return true; }
  });
  const [stageWidth, setStageWidth] = useState(0);
  const [storedPanelWidth, setStoredPanelWidth] = useState(readStoredPanelWidth);
  const [resizeDrag, setResizeDrag] = useState<(PanelDragResult & { stageWidth: number }) | null>(null);
  const resizeCleanupRef = useRef<(() => void) | null>(null);
  const [mobileSheet, setMobileSheet] = useState<MobileSheet>("map");
  const [collapsedDays, setCollapsedDays] = useState<Set<string>>(() => new Set());
  const { drag, begin } = useStopDrag(canEdit && !busy, snapshot.trip.revision, (stop, position, date) => {
    if (collapsedDays.has(date)) toggleDayCollapsed(date);
    onReorderStop(stop, position, date);
  });
  const selectedDay = drag?.preview ?? committedDay;
  const dayStrip = useRef<HTMLElement>(null);
  const dayFieldId = useId();
  const [internalSavedFilter, setInternalSavedFilter] = useState<SavedPlacesFilter>(savedFilter);
  const activeSavedFilter = onSavedFilterChange ? savedFilter : internalSavedFilter;
  const setActiveSavedFilter = onSavedFilterChange ?? setInternalSavedFilter;
  const [internalSavedSearch, setInternalSavedSearch] = useState("");
  const activeSavedSearch = savedSearch ?? internalSavedSearch;
  const setActiveSavedSearch = onSavedSearchChange ?? setInternalSavedSearch;

  useEffect(() => {
    const strip = dayStrip.current;
    const active = strip?.querySelector<HTMLElement>('[aria-current="page"]');
    if (!strip || !active) return;
    const offset = active.getBoundingClientRect().left - strip.getBoundingClientRect().left;
    if (offset < 0 || offset + active.offsetWidth > strip.clientWidth) {
      strip.scrollLeft += offset - (strip.clientWidth - active.offsetWidth) / 2;
    }
  }, [selectedDay, leftOpen, mobileSheet, wide]);

  useEffect(() => {
    try {
      localStorage.setItem("illuc.plan.leftOpen", String(leftOpen));
    } catch { /* Storage may be disabled. */ }
  }, [leftOpen]);

  useEffect(() => {
    const element = stageRef.current;
    if (!element || typeof ResizeObserver === "undefined") return;
    const observer = new ResizeObserver((entries) => {
      const nextWidth = Math.round(entries[0]?.contentRect.width ?? element.getBoundingClientRect().width);
      if (nextWidth > 0) setStageWidth(nextWidth);
    });
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  useEffect(() => () => {
    resizeCleanupRef.current?.();
  }, []);

  const [mode, setMode] = useState<RouteMode>("walking");
  const [calculated, setCalculated] = useState<RouteState>();
  const [mapPhase, setMapPhase] = useState<"loading" | "ready" | "failed">("loading");
  const [styleFailed, setStyleFailed] = useState(false);
  const [pinMode, setPinMode] = useState(false);
  const [saveToast, setSaveToast] = useState<PlaceToast | null>(null);

  useEffect(() => {
    if (!saveToast) return;
    const timer = window.setTimeout(() => setSaveToast(null), 6500);
    return () => window.clearTimeout(timer);
  }, [saveToast]);

  const [selectedPlace, setSelectedPlace] = useState<
    | {
        token: number;
        location: PinnedLocation;
        savedPlaceId?: string;
        visual?: PoiVisual;
        isDroppedPin?: boolean;
        selection: TripPlanWorkspaceProps["selection"];
      }
    | undefined
  >(() => {
    if (!initialSavedPlaceId) return undefined;
    const initial = (snapshot.savedPlaces ?? noPlaces).find((item) => item.id === initialSavedPlaceId);
    if (!initial) return undefined;
    return {
      token: 1,
      location: initial.location,
      savedPlaceId: initial.id,
      selection,
    };
  });
  const placeTokenCounter = useRef(1);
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
  const savedRoutes = snapshot.savedRoutes ?? noRoutes;

  const activeSelectedPlace = selectedPlace?.selection === selection ? selectedPlace : undefined;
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
    () => (place ? { point: [place.longitude, place.latitude] as Coordinates } : undefined),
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
      if (dayPickerRef.current && !dayPickerRef.current.contains(event.target as Node)) {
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
  const [edit, setEdit] = useState<EditPlace>();
  const [addingSaved, setAddingSaved] = useState<SavedPlace>();
  const [targetDay, setTargetDay] = useState(defaultDay);
  const [deleting, setDeleting] = useState<{ place?: SavedPlace; route?: SavedRoute; revision: number }>();
  const [savedRouteView, setSavedRouteView] = useState<{
    routeId: string;
    selection: TripPlanWorkspaceProps["selection"];
  }>();
  const openedRoute = savedRouteView?.selection === selection ? savedRouteView?.routeId : undefined;
  const [retryMap, setRetryMap] = useState(0);
  const [reloadPending, setReloadPending] = useState(false);
  const [editorMessage, setEditorMessage] = useState("");

  const capabilities = config?.capabilities;
  const style = config?.style;
  const useIndexStyle = style?.mode === "openfreemap" && !styleFailed;
  const styleUrl = useIndexStyle ? indexStyleUrl : style?.url;
  const darkMap = useIndexStyle ? isDarkMap(mapAppearance.base) : resolvedTheme === "dark";
  const usableStyle = style?.mode !== "disabled" && Boolean(style?.url);
  const mapVisible = usableStyle && basemap;

  const savedEntries = useMemo(
    () =>
      savedPlaces.map((item) => {
        const plannedMatches = findPlannedMatchesForPlace(item, days);
        return { place: item, plannedMatches, planned: plannedMatches.length > 0 };
      }),
    [savedPlaces, days],
  );

  const savedCounts = useMemo(() => {
    let planned = 0;
    for (const entry of savedEntries) {
      if (entry.planned) planned += 1;
    }
    return {
      all: savedEntries.length,
      unplanned: savedEntries.length - planned,
      planned,
    };
  }, [savedEntries]);

  const filteredSavedEntries = useMemo(() => {
    const query = activeSavedSearch.trim().toLowerCase();
    return savedEntries.filter((entry) => {
      if (activeSavedFilter === "unplanned" && entry.planned) return false;
      if (activeSavedFilter === "planned" && !entry.planned) return false;
      if (!query) return true;
      const { location, notes } = entry.place;
      return [location.name, location.address, location.metadata?.category, notes].some((value) =>
        value?.toLowerCase().includes(query),
      );
    });
  }, [savedEntries, activeSavedFilter, activeSavedSearch]);

  const day = days.find((item) => item.date === selectedDay) ?? (days.length === 1 ? days[0] : undefined);
  const shownDays = useMemo(() => visibleStops(days, selectedDay), [days, selectedDay]);
  const monthLabel = (iso: string) => new Date(iso + "T00:00:00Z").toLocaleDateString("en-US", {
    timeZone: "UTC", month: "long", year: "numeric",
  });
  const firstMonth = days[0] && monthLabel(days[0].date);
  const lastMonth = days.length && monthLabel(days[days.length - 1]!.date);

  const savedRoute = savedRoutes.find((item) => day && routeMatches(item, mode, day.stops));
  const liveRoute = calculated?.key === routeKey(day, mode) ? calculated?.route : undefined;
  const route = liveRoute ?? savedRoute?.route;
  const archive = savedRoutes.find((item) => item.id === openedRoute);

  const destination = coordinates(snapshot.trip.destination);
  const bias =
    day?.stops.map((stop) => coordinates(stop.location)).find(Boolean) ??
    days.flatMap((item) => item.stops).map((stop) => coordinates(stop.location)).find(Boolean) ??
    destination ??
    coordinates(savedPlaces[0]?.location);

  const selectedStop = isSavedMode
    ? undefined
    : days
        .flatMap((item) => item.stops)
        .find((stop) => stop.id === selection?.stopId && (selectedDay === "all" || stop.dayDate === selectedDay));

  const inspectorOpen = Boolean(!archive && (place || selectedStop));

  const activeStageWidth = resizeDrag?.stageWidth ?? stageWidth;
  const panelBounds = useMemo(() => getPanelBounds(activeStageWidth), [activeStageWidth]);
  const panelDetents = useMemo(() => getPanelDetents(activeStageWidth), [activeStageWidth]);
  const panelWidth = resizeDrag
    ? resizeDrag.width
    : resolvePanelWidth(storedPanelWidth, stageWidth);
  const canResizePanel = wide && leftOpen && panelBounds.canResize;

  const commitPanelWidth = useCallback((preference: PanelWidth) => {
    setStoredPanelWidth(preference);
    writeStoredPanelWidth(preference);
  }, []);

  const handleResizeReset = useCallback(() => {
    commitPanelWidth(BALANCED_PANEL_WIDTH);
  }, [commitPanelWidth]);

  const handleResizePointerDown = useCallback(
    (event: ReactPointerEvent<HTMLDivElement>) => {
      if (event.button !== 0 || resizeCleanupRef.current) return;
      const stage = stageRef.current;
      if (!stage) return;
      const rect = stage.getBoundingClientRect();
      const measuredStageWidth = Math.round(rect.width) || stageWidth;
      const bounds = getPanelBounds(measuredStageWidth);
      if (!bounds.canResize) return;

      event.preventDefault();

      if (measuredStageWidth > 0 && measuredStageWidth !== stageWidth) {
        setStageWidth(measuredStageWidth);
      }

      const initialWidth = resolvePanelWidth(storedPanelWidth, measuredStageWidth);
      const grabOffset = event.clientX - rect.left - initialWidth;
      let latest: (PanelDragResult & { stageWidth: number }) | null = null;
      let pointerX = event.clientX;

      const handleEl = event.currentTarget;
      const pointerId = event.pointerId;
      try {
        handleEl.setPointerCapture(pointerId);
      } catch {
        // Synthetic pointer events in tests may not have an active pointer id.
      }

      const previousCursor = document.body.style.cursor;
      document.body.style.cursor = "col-resize";

      const cleanup = () => {
        window.removeEventListener("pointermove", onMove);
        window.removeEventListener("pointerup", onUp);
        window.removeEventListener("pointercancel", onCancel);
        window.removeEventListener("keydown", onKey);
        window.removeEventListener("keyup", onKey);
        window.removeEventListener("blur", onCancel);
        document.body.style.cursor = previousCursor;
        try {
          if (handleEl.hasPointerCapture?.(pointerId)) {
            handleEl.releasePointerCapture(pointerId);
          }
        } catch {
          // Ignore release failures when capture wasn't active.
        }
        resizeCleanupRef.current = null;
      };

      const update = (bypass: boolean) => {
        const currentRect = stage.getBoundingClientRect();
        const liveStageWidth = Math.round(currentRect.width) || measuredStageWidth;
        const rawWidth = pointerX - currentRect.left - grabOffset;
        const next = resolvePanelDrag(rawWidth, liveStageWidth, latest?.snappedDetent?.id, bypass);
        latest = { ...next, stageWidth: liveStageWidth };
        setResizeDrag(latest);
      };

      const onMove = (moveEvent: PointerEvent) => {
        if (moveEvent.pointerId !== pointerId || moveEvent.clientX === pointerX) return;
        pointerX = moveEvent.clientX;
        update(moveEvent.altKey);
      };

      const onUp = (upEvent: PointerEvent) => {
        if (upEvent.pointerId !== pointerId) return;
        cleanup();
        setResizeDrag(null);
        if (!latest) return;
        if (latest.edgeCollapse === "panel") {
          setLeftOpen(false);
        } else if (latest.edgeCollapse === "map") {
          onHideMap();
        } else {
          commitPanelWidth(latest.snappedDetent?.id === "split" ? "split" : latest.width);
        }
      };

      const onCancel = (cancelEvent: Event) => {
        if ("pointerId" in cancelEvent && cancelEvent.pointerId !== pointerId) return;
        cleanup();
        setResizeDrag(null);
      };

      const onKey = (keyEvent: KeyboardEvent) => {
        if (keyEvent.key === "Escape" && keyEvent.type === "keydown") {
          keyEvent.preventDefault();
          onCancel(keyEvent);
        } else if (keyEvent.key === "Alt" && latest) {
          keyEvent.preventDefault();
          update(keyEvent.altKey);
        }
      };

      resizeCleanupRef.current = cleanup;
      window.addEventListener("pointermove", onMove);
      window.addEventListener("pointerup", onUp);
      window.addEventListener("pointercancel", onCancel);
      window.addEventListener("keydown", onKey);
      window.addEventListener("keyup", onKey);
      window.addEventListener("blur", onCancel);
    },
    [commitPanelWidth, onHideMap, stageWidth, storedPanelWidth],
  );

  const handleResizeKeyDown = useCallback(
    (event: ReactKeyboardEvent<HTMLDivElement>) => {
      if (resizeCleanupRef.current) return;
      const commitPreset = (width: number) => {
        const split = panelDetents.some((item) => item.id === "split" && item.width === width);
        commitPanelWidth(split ? "split" : width);
      };
      if (event.key === "ArrowLeft" || event.key === "ArrowRight") {
        event.preventDefault();
        const direction = event.key === "ArrowLeft" ? -1 : 1;
        if (event.shiftKey) {
          commitPreset(stepPanelDetent(panelWidth, stageWidth, direction));
        } else {
          commitPanelWidth(resolvePanelWidth(panelWidth + direction * 24, stageWidth));
        }
      } else if (event.key === "Home") {
        event.preventDefault();
        commitPreset(panelDetents[0]?.width ?? panelBounds.minWidth);
      } else if (event.key === "End") {
        event.preventDefault();
        commitPreset(panelDetents[panelDetents.length - 1]?.width ?? panelBounds.maxWidth);
      } else if (event.key === "0") {
        event.preventDefault();
        handleResizeReset();
      }
    },
    [commitPanelWidth, handleResizeReset, panelBounds.maxWidth, panelBounds.minWidth, panelDetents, panelWidth, stageWidth],
  );

  const cameraPadding = useMemo<CameraPadding>(() => {
    if (!wide) {
      return {
        top: 76,
        bottom: inspectorOpen ? 210 : 84,
        left: 36,
        right: 92,
      };
    }
    return {
      top: 104,
      bottom: inspectorOpen ? 200 : 104,
      left: leftOpen ? panelWidth + 32 : 108,
      right: 86,
    };
  }, [wide, leftOpen, panelWidth, inspectorOpen]);

  const stageStyle = useMemo(
    () =>
      ({
        "--plan-width": `${panelWidth}px`,
        "--map-inset-left": wide ? (leftOpen ? `${panelWidth + 12}px` : "12px") : "12px",
        "--map-inset-right": "12px",
        "--map-zoom-top": "66px",
      }) as CSSProperties,
    [wide, leftOpen, panelWidth],
  );

  const pins = useMemo(() => {
    if (isSavedMode) {
      const list: MapPin[] = filteredSavedEntries.map(({ place: saved }) => ({
        id: `saved:${saved.id}`,
        title: saved.location.name,
        position: [saved.location.longitude, saved.location.latitude],
        label: "•",
        color: "#111111",
        variant: "poi",
        saved: true,
      }));
      if (place) {
        const selectedPinId = selectedSavedPlace ? `saved:${selectedSavedPlace.id}` : "place";
        if (!list.some((item) => item.id === selectedPinId)) {
          list.push({
            id: selectedPinId,
            title: place.name,
            position: [place.longitude, place.latitude],
            label: "•",
            color: "#111111",
            variant: "poi",
            poiSymbol: activePoiVisual?.symbol,
            saved: Boolean(selectedSavedPlace),
          });
        }
      }
      if (edit?.point && !edit.place) {
        list.push({ id: "draft", title: "New pin", position: edit.point, label: "+", color: "#333333" });
      }
      return list;
    }

    if (archive) {
      return archive.waypoints.map((point, index) => ({
        id: `archive:${index}`,
        title: `Waypoint ${index + 1}`,
        label: String(index + 1),
        position: [point.longitude, point.latitude] as Coordinates,
        color: dayColors[0]!,
      }));
    }
    const list: MapPin[] = [];
    for (const [dayIndex, slot] of days.entries()) {
      if (selectedDay !== "all" && slot.date !== selectedDay) continue;
      for (const [index, stop] of slot.stops.entries()) {
        const primary = coordinates(stop.location);
        const arrival = coordinates(stop.arrivalLocation);
        const color = dayColors[dayIndex % dayColors.length]!;
        if (primary) list.push({ id: stop.id, title: stop.title, position: primary, label: String(index + 1), color });
        if (arrival) {
          list.push({
            id: `${stop.id}:arrival`,
            title: `${stop.title} arrival`,
            position: arrival,
            label: `${index + 1}${primary ? "b" : ""}`,
            color,
          });
        }
      }
    }
    if (place) {
      list.push({
        id: selectedSavedPlace ? `saved:${selectedSavedPlace.id}` : "place",
        title: place.name,
        position: [place.longitude, place.latitude],
        label: "•",
        color: "#111111",
        variant: "poi",
        poiSymbol: activePoiVisual?.symbol,
        saved: Boolean(selectedSavedPlace),
      });
    }
    if (edit?.point && !edit.place) {
      list.push({ id: "draft", title: "New pin", position: edit.point, label: "+", color: "#333333" });
    }
    return list;
  }, [
    isSavedMode,
    filteredSavedEntries,
    archive,
    days,
    selectedDay,
    place,
    selectedSavedPlace,
    activePoiVisual?.symbol,
    edit,
  ]);

  const lines = useMemo<MapLines>(() => {
    const features: MapLines["features"] = [];
    if (isSavedMode) {
      return { type: "FeatureCollection", features };
    }
    function addRoute(value: CalculatedRoute, color: string) {
      for (const points of value.geometry.coordinates) {
        if (points.length >= 2) features.push(line(points, color, false));
      }
    }

    if (archive) {
      addRoute(archive.route, darkMap ? "#ffffff" : "#161616");
    } else {
      for (const slot of shownDays) {
        const color = darkMap ? "#ffffff" : "#161616";
        const routed =
          (slot === day ? route : undefined) ??
          savedRoutes.find((item) => routeMatches(item, mode, slot.stops))?.route;
        if (routed) {
          addRoute(routed, color);
        } else {
          for (const [index, stop] of slot.stops.entries()) {
            const from = coordinates(stop.location);
            const to = coordinates(slot.stops[index + 1]?.location);
            if (from && to) features.push(line([from, to], color, true));
          }
        }
      }
    }
    return { type: "FeatureCollection", features };
  }, [isSavedMode, archive, shownDays, day, route, savedRoutes, mode, darkMap]);

  const hasConnectors = lines.features.some((feature) => feature.properties.dashed);

  const handlePhaseChange = useCallback((next: "loading" | "ready" | "failed") => {
    if (next === "failed" && useIndexStyle) {
      setStyleFailed(true);
      return;
    }
    setMapPhase(next);
  }, [useIndexStyle]);

  function silentlyEnrichSavedPlace(savedId: string, enrichedLocation: PinnedLocation) {
    const latest = latestSnapshotRef.current;
    const currentSaved = (latest.savedPlaces ?? noPlaces).find((item) => item.id === savedId);
    if (!currentSaved || currentSaved.location.address) return;
    void api
      .writeSavedPlace(
        latest.trip.id,
        {
          expectedRevision: latest.trip.revision,
          location: enrichedLocation,
          notes: currentSaved.notes ?? undefined,
        },
        savedId,
      )
      .then((result) => {
        onSilentSnapshot?.(result.snapshot);
      })
      .catch(() => {
        // Background enrichment is best-effort and never blocks or errors the user.
      });
  }

  function startBackgroundReverseLookup(
    token: number,
    initialLocation: PinnedLocation,
    visual: PoiVisual | undefined,
    isDroppedPin: boolean,
  ) {
    if (initialLocation.address || !capabilities?.reverseGeocoding || !online) return;
    setLookingUpAddress(true);
    void request.run(
      (signal) =>
        api.reverseMapLocation(
          { latitude: initialLocation.latitude, longitude: initialLocation.longitude, limit: 1 },
          signal,
        ),
      ({ results }) => {
        setLookingUpAddress(false);
        const match = results[0];
        if (!match) return;
        const resolvedAddress = match.address?.trim() || match.name?.trim();
        const active = selectedPlaceRef.current;
        if (!active || active.token !== token) return;

        const baseLocation = active.location;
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
        const enriched: PinnedLocation = {
          ...baseLocation,
          name: resolvedName,
          address: resolvedAddress || baseLocation.address,
          metadata: {
            ...match.metadata,
            ...baseLocation.metadata,
            timeZone: baseLocation.metadata?.timeZone ?? match.metadata?.timeZone,
            attribution: mergedAttribution.length ? mergedAttribution : undefined,
          },
        };

        if (active.savedPlaceId) {
          setSelectedPlace((prev) =>
            prev && prev.token === token ? { ...prev, location: enriched } : prev,
          );
          silentlyEnrichSavedPlace(active.savedPlaceId, enriched);
        } else {
          const duplicate = findExistingSavedPlace(
            enriched,
            latestSnapshotRef.current.savedPlaces ?? noPlaces,
          );
          setSelectedPlace((prev) =>
            prev && prev.token === token
              ? {
                  ...prev,
                  location: duplicate ? duplicate.location : enriched,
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
    setDayMenuPlace(null);
    setSaveToast(null);
    if (!wide) setMobileSheet("map");

    if (locatingStop) {
      onEditLocation(locatingStop, location);
      setPlace(undefined);
      setPinMode(false);
      return;
    }

    onClearSelection();
    setSavedRouteView(undefined);

    const existing = findExistingSavedPlace(location, savedPlaces);
    if (existing) {
      placeTokenCounter.current += 1;
      setSelectedPlace({
        token: placeTokenCounter.current,
        location: existing.location,
        savedPlaceId: existing.id,
        visual,
        selection: undefined,
      });
      return;
    }

    placeTokenCounter.current += 1;
    const token = placeTokenCounter.current;
    const isDroppedPin = Boolean(options?.isDroppedPin);
    setSelectedPlace({
      token,
      location,
      savedPlaceId: undefined,
      visual,
      isDroppedPin,
      selection: undefined,
    });

    const sourceId = location.metadata?.sourceId;
    if (options?.fetchDetails && capabilities?.placeDetails && sourceId && online) {
      setLookingUpAddress(true);
      void request.run(
        (signal) => api.getMapPlaceDetail(sourceId, signal),
        (result) => {
          setLookingUpAddress(false);
          const active = selectedPlaceRef.current;
          if (!active || active.token !== token) return;
          if (active.savedPlaceId) {
            setSelectedPlace((prev) =>
              prev && prev.token === token ? { ...prev, location: result } : prev,
            );
            silentlyEnrichSavedPlace(active.savedPlaceId, result);
          } else {
            const duplicate = findExistingSavedPlace(
              result,
              latestSnapshotRef.current.savedPlaces ?? noPlaces,
            );
            setSelectedPlace((prev) =>
              prev && prev.token === token
                ? {
                    ...prev,
                    location: duplicate ? duplicate.location : result,
                    savedPlaceId: duplicate?.id,
                  }
                : prev,
            );
          }
        },
        () => {
          setLookingUpAddress(false);
          startBackgroundReverseLookup(token, location, visual, isDroppedPin);
        },
      );
      return;
    }

    startBackgroundReverseLookup(token, location, visual, isDroppedPin);
  }

  function choosePlace(location: PinnedLocation) {
    selectCandidatePlace(location, undefined, { fetchDetails: true });
  }

  function selectMapPoi(location: PinnedLocation, visual?: PoiVisual) {
    setPinMode(false);
    selectCandidatePlace(location, visual);
  }

  function handleMapBackgroundClick() {
    if (pinMode || locatingStop) return;
    if (place) {
      request.cancel();
      setPlaceStatus("");
      setLookingUpAddress(false);
      setDayMenuPlace(null);
      setPlace(undefined);
    }
  }

  function dropPin(point: Coordinates) {
    setPinMode(false);
    if (locatingStop) {
      onEditLocation(locatingStop, {
        name: locatingStop.location?.name ?? locatingStop.title,
        address: locatingStop.location?.metadata ? undefined : locatingStop.location?.address ?? undefined,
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
        setSavedRouteView(undefined);
        if (!wide) setMobileSheet("map");
      }
      return;
    }
    const stop = shownDays
      .flatMap((item) => item.stops)
      .find((item) => item.id === id || `${item.id}:arrival` === id);
    const pin = pins.find((item) => item.id === id);
    if (!stop || !pin) return;
    request.cancel();
    setPlace(undefined);
    setLookingUpAddress(false);
    setSavedRouteView(undefined);
    onMapSelect(stop, pin.position);
  }

  function handleSavePlaceNow() {
    if (!place || !canEdit || !online || busy || !capabilities?.savedPlaces) return;
    const existing = findExistingSavedPlace(place, savedPlaces);
    if (existing) {
      setSelectedPlace((prev) =>
        prev
          ? { ...prev, location: existing.location, savedPlaceId: existing.id }
          : undefined,
      );
      return;
    }

    const tokenAtClick = activeSelectedPlace?.token;
    const locationToSave = place;
    const visualAtClick = placeVisual;
    let created: SavedPlace | undefined;

    void write(async () => {
      const result = await api.writeSavedPlace(latestSnapshotRef.current.trip.id, {
        expectedRevision: latestSnapshotRef.current.trip.revision,
        location: locationToSave,
      });
      created = result.savedPlace;
      return result.snapshot;
    }, "").then((success) => {
      if (!success || !created) return;
      const savedItem = created;
      setSelectedPlace((prev) => {
        if (prev && prev.token === tokenAtClick) {
          return {
            ...prev,
            location: savedItem.location,
            savedPlaceId: savedItem.id,
          };
        }
        return prev;
      });
      setSaveToast({
        kind: "saved",
        message: `Saved to ${latestSnapshotRef.current.trip.title}`,
        savedPlaceId: savedItem.id,
        location: savedItem.location,
        visual: visualAtClick,
      });
    });
  }

  function handleUnsavePlaceNow(target: SavedPlace) {
    if (!canEdit || !online || busy) return;
    const visualAtClick = placeVisual;
    void write(
      () =>
        api.deleteSavedPlace(
          latestSnapshotRef.current.trip.id,
          target.id,
          latestSnapshotRef.current.trip.revision,
        ),
      "",
    ).then((success) => {
      if (!success) return;
      setSelectedPlace((prev) =>
        prev && prev.savedPlaceId === target.id
          ? { ...prev, location: target.location, savedPlaceId: undefined }
          : prev,
      );
      setSaveToast({
        kind: "removed",
        message: `Removed "${target.location.name}"`,
        location: target.location,
        notes: target.notes,
        visual: visualAtClick,
      });
    });
  }

  function handleUndoToast() {
    if (!saveToast || !online || busy) return;
    const activeToast = saveToast;
    if (activeToast.kind === "saved") {
      void write(
        () =>
          api.deleteSavedPlace(
            latestSnapshotRef.current.trip.id,
            activeToast.savedPlaceId,
            latestSnapshotRef.current.trip.revision,
          ),
        "",
      ).then((success) => {
        if (!success) return;
        setSaveToast(null);
        setSelectedPlace((prev) =>
          prev && prev.savedPlaceId === activeToast.savedPlaceId
            ? { ...prev, location: activeToast.location, savedPlaceId: undefined }
            : prev,
        );
      });
      return;
    }

    let restored: SavedPlace | undefined;
    void write(async () => {
      const result = await api.writeSavedPlace(latestSnapshotRef.current.trip.id, {
        expectedRevision: latestSnapshotRef.current.trip.revision,
        location: activeToast.location,
        notes: activeToast.notes ?? undefined,
      });
      restored = result.savedPlace;
      return result.snapshot;
    }, "").then((success) => {
      if (!success || !restored) return;
      const item = restored;
      setSaveToast(null);
      setPlace(item.location, item.id, activeToast.visual, { clearSelection: true });
    });
  }

  function handleAddSavedPlaceToDay(target: SavedPlace, dayDate: string) {
    if (busy || !online) return;
    const slot = days.find((item) => item.date === dayDate);
    const label = slot?.dayNumber ? `Day ${slot.dayNumber}` : formatLocalDateLong(dayDate);
    void write(
      async () =>
        (
          await api.addSavedPlaceToItinerary(latestSnapshotRef.current.trip.id, target.id, {
            expectedRevision: latestSnapshotRef.current.trip.revision,
            dayDate,
          })
        ).snapshot,
      `Added "${target.location.name}" to ${label}.`,
    ).then((success) => {
      if (success && !isSavedMode) {
        onAddedSavedPlace(dayDate);
      }
    });
  }

  function toggleDayCollapsed(date: string) {
    setCollapsedDays((prev) => {
      const next = new Set(prev);
      if (next.has(date)) next.delete(date);
      else next.add(date);
      return next;
    });
  }

  function reloadEditor() {
    if (!reload || reloadPending) return;
    setReloadPending(true);
    void reload()
      .then((latest) => {
        if (!latest) return;
        if (edit?.place && !latest.savedPlaces?.some((item) => item.id === edit.place?.id)) {
          setEditorMessage("This saved place was deleted. Close the editor to return to the collection.");
          return;
        }
        if (edit) setEdit({ ...edit, revision: latest.trip.revision });
        setEditorMessage("Latest trip loaded. Review your draft before saving.");
      })
      .finally(() => setReloadPending(false));
  }

  const modalFeedback = (
    <>
      {feedback && (
        <p className="field-error" role="alert">
          {feedback}
        </p>
      )}
      {reload && (
        <button
          className="btn btn-secondary btn-compact"
          type="button"
          disabled={reloadPending}
          onClick={reloadEditor}
        >
          Reload latest and keep draft
        </button>
      )}
      {editorMessage && (
        <p className="field-hint" role="status">
          {editorMessage}
        </p>
      )}
    </>
  );

  const searchEnabled = Boolean(online && (capabilities?.geocoding || capabilities?.autocomplete));

  const renderDaysContent = () => (
    <div className="plan-panel-scroll" data-stop-panel data-dragging={drag ? true : undefined}>
      {days.length > 0 && (
        <div className="index-calendar">
          <div className="calendar-heading">
            <strong>{firstMonth}{lastMonth !== firstMonth && ` - ${lastMonth}`}</strong>
            <button type="button" className="btn-link" aria-label="All days" aria-pressed={selectedDay === "all"} onClick={() => onSelectDay("all")}>
              {days.length} {days.length === 1 ? "day" : "days"}
            </button>
          </div>
          <nav ref={dayStrip} className="plan-day-chips index-days" aria-label="Filter itinerary by day">
          {days.map((slot) => {
            const pill = formatLocalDatePill(slot.date);
            const active = selectedDay === slot.date;
            return (
              <button
                key={slot.date}
                data-preview-day={slot.date}
                aria-label={`Day ${slot.dayNumber ?? slot.date}, ${formatLocalDateLong(slot.date)}`}
                type="button"
                className={`plan-day-chip ${active ? "plan-day-chip--active" : ""}`}
                aria-current={active ? "page" : undefined}
                onClick={() => onSelectDay(slot.date)}
              >

                <span>{pill.weekday}</span>
                <strong>{Number(slot.date.slice(-2))}</strong>
              </button>
            );
          })}
          </nav>
        </div>
      )}

      {days.length === 0 ? (
        <div className="plan-empty-card">
          <img src={iconUrl} alt="" width={40} height={40} className="empty-journal-icon" />
          <h2 className="plan-empty-title">No stops yet</h2>
          <p className="muted-copy">
            {canEdit
              ? "Add your first flight, hotel, meal, or activity, or set trip dates in Details."
              : "No stops have been added to this trip yet."}
          </p>
          {canEdit && (
            <button
              type="button"
              className="btn btn-primary btn-compact"
              onClick={() => onAddStop(defaultDay)}
            >
              <PlusIcon size={16} />
              <span>Add stop</span>
            </button>
          )}
        </div>
      ) : (
        <div className="plan-day-cards">
          {shownDays.map((slot) => {
            const dayIndex = days.indexOf(slot);
            const color = dayColors[dayIndex % dayColors.length]!;
            const isCollapsed = !drag && collapsedDays.has(slot.date);
            const gap = drag?.target?.day === slot.date ? drag.target.gap : undefined;
            const longDate = formatLocalDateLong(slot.date);
            return (
              <section
                key={slot.date}
                className="plan-day-card"
                data-drop-day={slot.date}
                data-drop-end={gap === slot.stops.length || undefined}
                aria-labelledby={`plan-day-heading-${slot.date}`}
              >
                <div className="plan-day-card-header">
                  <button
                    type="button"
                    className="plan-day-card-toggle"
                    aria-expanded={!isCollapsed}
                    onClick={() => toggleDayCollapsed(slot.date)}
                  >
                    <span className="plan-day-badge tabular" style={{ backgroundColor: color }}>
                      {slot.dayNumber ? `Day ${slot.dayNumber}` : formatLocalDatePill(slot.date).weekday}
                    </span>
                    <span id={`plan-day-heading-${slot.date}`} className="plan-day-date tabular">
                      {selectedDay === "all" ? longDate : new Date(slot.date + "T00:00:00Z").toLocaleDateString("en-US", { weekday: "long", timeZone: "UTC" })}
                    </span>
                    {isCollapsed ? <ChevronRightIcon size={16} /> : <ChevronDownIcon size={16} />}
                  </button>
                  {canEdit && (
                    <button
                      type="button"
                      className="plan-day-quick-add"
                      onClick={() => onAddStop(slot.date)}
                      aria-label={`Add stop on ${longDate}`}
                      title={`Add stop on ${longDate}`}
                    >
                      <PlusIcon size={16} /> Add stop
                    </button>
                  )}
                </div>

                {!isCollapsed && (
                  <div className="plan-day-card-body">
                    {slot.stops.length === 0 ? (
                      <p className="plan-day-empty">{drag ? "Drop stop here" : "No stops planned for this day yet."}</p>
                    ) : (
                      <ol className="plan-stop-list">
                        {slot.stops.map((stop, idx) => {
                          const schedule = formatStopSchedule(stop.dayDate, stop.start, stop.end, snapshot.trip.homeTimeZone);
                          const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
                          const isSelected = selection?.stopId === stop.id;
                          return (
                            <li
                              key={stop.id}
                              id={`itinerary-stop-${stop.id}`}
                              tabIndex={-1}
                              aria-roledescription={canEdit ? "reorderable stop" : undefined}
                              data-stop-row
                              data-moving={drag?.id === stop.id || undefined}
                              data-drop-before={gap === idx || undefined}
                              className={`plan-stop-row ${isSelected ? "plan-stop-row--selected" : ""}`}
                            >
                              <button
                                type="button"
                                className="plan-stop-main"
                                onPointerDown={event => begin(event, stop, idx)}
                                data-movable={canEdit && !busy || undefined}
                                aria-pressed={isSelected}
                                onClick={() => {
                                  if (point) {
                                    setPlace(undefined);
                                    setSavedRouteView(undefined);
                                    onMapSelect(stop, point);
                                    if (!wide) setMobileSheet("map");
                                  } else if (canEdit) {
                                    onEditStop(stop);
                                  }
                                }}
                              >
                                <span
                                  className="plan-stop-pin tabular"
                                  style={point ? { backgroundColor: color } : undefined}
                                >
                                  {point ? idx + 1 : <CategoryIcon category={stop.category} size={13} />}
                                </span>
                                <span className="plan-stop-info">
                                  <span className="plan-stop-title-row">
                                    <strong className="plan-stop-title">{stop.title}</strong>
                                    {schedule.dayOffsetBadge && (
                                      <span className="plan-mini-pill plan-mini-pill--sunset tabular">
                                        {schedule.dayOffsetBadge}
                                      </span>
                                    )}
                                  </span>
                                  {(schedule.startText || schedule.endText) && (
                                    <span className="plan-stop-meta tabular">
                                      <ClockIcon size={12} />
                                      <span>
                                        {[schedule.startText, schedule.endText].filter(Boolean).join(" - ")}
                                      </span>
                                    </span>
                                  )}
                                  {stop.location?.name &&
                                    (stop.arrivalLocation?.name ||
                                      stop.location.name !== stop.title ||
                                      stop.location.address) && (
                                    <span className="plan-stop-meta">
                                      <MapPinIcon size={12} />
                                      <span>
                                        {stop.arrivalLocation?.name
                                          ? `${stop.location.name} -> ${stop.arrivalLocation.name}`
                                          : stop.location.name !== stop.title
                                            ? stop.location.name
                                            : stop.location.address}
                                      </span>
                                    </span>
                                  )}
                                  {stop.bookings.length > 0 && (
                                    <span className="plan-stop-bookings">
                                      <TicketIcon size={12} />
                                      <code className="tabular">{stop.bookings[0]!.referenceCode}</code>
                                      {stop.bookings.length > 1 && (
                                        <span>+{stop.bookings.length - 1}</span>
                                      )}
                                    </span>
                                  )}
                                </span>
                                <img alt="" draggable={false} loading="lazy" className="stop-photo" src={stopPhoto(stop)} />
                              </button>

                              {canEdit && (
                                <div className="plan-stop-actions">
                                  <StopActionsMenu stop={stop} index={idx} totalOnDay={slot.stops.length} busy={busy} onMoveUp={onMoveUpStop} onMoveDown={onMoveDownStop} onMoveDay={onMoveDayStop} onEdit={onEditStop} onDelete={onDeleteStop} />
                                </div>
                              )}
                            </li>
                          );
                        })}
                      </ol>
                    )}

                  </div>
                )}
              </section>
            );
          })}
        </div>
      )}
      {day && (route || (capabilities?.routing && day.stops.length >= 2)) && (
        <div className="plan-card-surface">
        <DayRoutes
          key={day?.date ?? "all"}
          api={api}
          capabilities={capabilities}
          snapshot={snapshot}
          day={day}
          mode={mode}
          onMode={setMode}
          calculated={calculated}
          onCalculated={setCalculated}
          route={route}
          saved={savedRoute}
          feedback={modalFeedback}
          busy={busy}
          online={online}
          canEdit={canEdit}
          write={write}
          onConflict={onConflict}
        />
        </div>
      )}
      {savedRoutes.length > 0 && (
      <section className="plan-card-surface map-panel" aria-label="Saved routes">
        <div className="map-panel-heading">
          <h3>Saved routes</h3>
          <span className="tabular">{savedRoutes.length}</span>
        </div>
          <ul className="saved-map-list">
            {savedRoutes.map((saved) => (
              <li key={saved.id}>
                <strong>{saved.name}</strong>
                <p className="field-hint">
                  {routeModes[saved.mode]} · {travelSummary(saved.route)}
                </p>
                <Attribution labels={saved.route.attribution} />
                <div className="map-action-row">
                  <button
                    className="btn btn-secondary btn-compact"
                    type="button"
                    aria-pressed={openedRoute === saved.id}
                    onClick={() => {
                      setSavedRouteView(
                        openedRoute === saved.id ? undefined : { routeId: saved.id, selection },
                      );
                      setPlace(undefined);
                      if (!wide && openedRoute !== saved.id) setMobileSheet("map");
                    }}
                  >
                    {openedRoute === saved.id ? "Close saved route" : "View saved route"}
                  </button>
                  {canEdit && (
                    <button
                      className="btn btn-ghost-danger btn-compact"
                      type="button"
                      onClick={() => setDeleting({ route: saved, revision: snapshot.trip.revision })}
                    >
                      Delete route
                    </button>
                  )}
                </div>
                {openedRoute === saved.id && (
                  <p className="field-hint">Showing the route as saved.</p>
                )}
              </li>
            ))}
          </ul>
      </section>
      )}
      {configError && <button className="btn btn-secondary" type="button" onClick={retryConfig}>Retry map settings</button>}
      {canEdit && capabilities?.manualPins && (!mapVisible || mapPhase === "failed") && (
        <button type="button" className="btn btn-secondary" onClick={() => setEdit({ point: bias ?? null, revision: snapshot.trip.revision })}>Enter coordinates</button>
      )}
      {usableStyle && (
        <details className="map-privacy">
          <summary>Map privacy and settings</summary>
          <p>Map tiles share your IP address and visible area with the tile host. Searches share your query with the provider. Routing shares stop coordinates.</p>
          <button type="button" className="btn btn-secondary btn-compact" onClick={() => { setPinMode(false); onToggleBasemap(); }}>
            {basemap ? "Hide basemap" : "Show basemap"}
          </button>
        </details>
      )}
    </div>
  );

  const renderSavedPlacesContent = () => (
    <div className="plan-panel-scroll saved-split-scroll">
      <div className="saved-filter-pills saved-filter-pills--compact" role="group" aria-label="Filter saved places">
        <button
          type="button"
          className={`saved-filter-pill ${activeSavedFilter === "all" ? "saved-filter-pill--active" : ""}`}
          aria-pressed={activeSavedFilter === "all"}
          onClick={() => setActiveSavedFilter("all")}
        >
          All ({savedCounts.all})
        </button>
        <button
          type="button"
          className={`saved-filter-pill ${activeSavedFilter === "unplanned" ? "saved-filter-pill--active" : ""}`}
          aria-pressed={activeSavedFilter === "unplanned"}
          onClick={() => setActiveSavedFilter("unplanned")}
        >
          Unplanned ({savedCounts.unplanned})
        </button>
        <button
          type="button"
          className={`saved-filter-pill ${activeSavedFilter === "planned" ? "saved-filter-pill--active" : ""}`}
          aria-pressed={activeSavedFilter === "planned"}
          onClick={() => setActiveSavedFilter("planned")}
        >
          In itinerary ({savedCounts.planned})
        </button>
      </div>

      {savedPlaces.length > 0 && (
        <div className="saved-search-box saved-search-box--split">
          <SearchIcon size={15} className="saved-search-icon" />
          <input
            type="search"
            className="saved-search-input"
            aria-label="Search saved places"
            placeholder="Search saved places"
            value={activeSavedSearch}
            onChange={(event) => setActiveSavedSearch(event.target.value)}
          />
          {activeSavedSearch && (
            <button
              type="button"
              className="saved-search-clear"
              aria-label="Clear saved places search"
              onClick={() => setActiveSavedSearch("")}
            >
              <CloseIcon size={14} />
            </button>
          )}
        </div>
      )}

      {savedPlaces.length === 0 ? (
        <div className="plan-empty-card">
          <BookmarkIcon size={32} />
          <h3 className="plan-empty-title">No saved places yet</h3>
          <p className="muted-copy">
            {canEdit
              ? "Search for a place, click on the map, or drop a pin to save ideas for this trip."
              : "No saved places have been added to this trip yet."}
          </p>
        </div>
      ) : filteredSavedEntries.length === 0 ? (
        <div className="saved-split-empty">
          <p className="muted-copy">
            {activeSavedSearch.trim()
              ? `No saved places match "${activeSavedSearch.trim()}".`
              : activeSavedFilter === "unplanned"
                ? "Every saved place is already in your itinerary."
                : "No saved places have been added to a day yet."}
          </p>
          <div className="saved-empty-filter-actions">
            {activeSavedSearch.trim() && (
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => setActiveSavedSearch("")}
              >
                Clear search
              </button>
            )}
            {activeSavedFilter !== "all" && (
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => setActiveSavedFilter("all")}
              >
                Show all ({savedCounts.all})
              </button>
            )}
          </div>
        </div>
      ) : (
        <ul className="saved-split-list">
          {filteredSavedEntries.map(({ place: item, plannedMatches }) => {
            const isSelected = selectedSavedPlace?.id === item.id;
            const plannedBadge = formatPlannedDayBadge(plannedMatches);
            const subtitle = formatPlaceSubtitle(item.location);
            return (
              <li
                key={item.id}
                className={`saved-split-row ${isSelected ? "saved-split-row--selected" : ""}`}
              >
                <div className="saved-split-row-body">
                  <button
                    type="button"
                    className="saved-split-select"
                    aria-pressed={isSelected}
                    onClick={() => selectPin(`saved:${item.id}`)}
                  >
                    <img
                      alt=""
                      loading="lazy"
                      className="saved-split-photo"
                      src={placePhoto(item)}
                    />
                    <span className="saved-split-copy">
                      <strong className="saved-split-title">{item.location.name}</strong>
                      <span className="saved-split-meta">{subtitle}</span>
                    </span>
                  </button>

                  <div className="saved-split-inline-action">
                    {plannedBadge ? (
                      <button
                        type="button"
                        className="saved-place-inline-planned tabular"
                        onClick={() => {
                          if (plannedMatches[0]) onViewStopInItinerary(plannedMatches[0].stop);
                        }}
                      >
                        <CheckIcon size={14} />
                        <span>{plannedBadge}</span>
                      </button>
                    ) : canEdit ? (
                      <SavedPlaceDayPicker
                        place={item}
                        days={days}
                        plannedMatches={plannedMatches}
                        busy={busy}
                        online={online}
                        variant="inline"
                        align="left"
                        onAddToDay={handleAddSavedPlaceToDay}
                        onRequestCustomDay={(target) => {
                          setTargetDay(days[0]?.date ?? defaultDay);
                          setAddingSaved(target);
                        }}
                      />
                    ) : null}
                  </div>
                </div>

                <SavedPlaceActionsMenu
                  place={item}
                  plannedMatches={plannedMatches}
                  canEdit={canEdit}
                  busy={busy}
                  online={online}
                  showMapAction={false}
                  onViewInItinerary={() => {
                    if (plannedMatches[0]) onViewStopInItinerary(plannedMatches[0].stop);
                  }}
                  onAddToDayModal={(target) => {
                    setTargetDay(days[0]?.date ?? defaultDay);
                    setAddingSaved(target);
                  }}
                  onEdit={(target) => {
                    setEditorMessage("");
                    setEdit({
                      point: [target.location.longitude, target.location.latitude],
                      place: target,
                      revision: snapshot.trip.revision,
                    });
                  }}
                  onDelete={(target) =>
                    setDeleting({ place: target, revision: snapshot.trip.revision })
                  }
                />
              </li>
            );
          })}
        </ul>
      )}

      {configError && (
        <button className="btn btn-secondary" type="button" onClick={retryConfig}>
          Retry map settings
        </button>
      )}
      {canEdit && capabilities?.manualPins && (!mapVisible || mapPhase === "failed") && (
        <button
          type="button"
          className="btn btn-secondary"
          onClick={() => setEdit({ point: bias ?? null, revision: snapshot.trip.revision })}
        >
          Enter coordinates
        </button>
      )}
    </div>
  );

  const selectedStopSchedule = selectedStop
    ? formatStopSchedule(selectedStop.dayDate, selectedStop.start, selectedStop.end)
    : null;

  const mapCredits = mapVisible && (style?.mode === "custom" || style?.mode === "openfreemap");
  const inspectorCredits = (place ?? selectedStop?.location)?.metadata?.attribution?.filter(
    (credit) => !mapCredits || !style?.attribution?.includes(credit),
  );
  const placeCategoryLabel = place?.metadata?.category;
  const placeCategoryGroup = activePoiVisual?.group;
  const showPlaceCategoryGroup = Boolean(
    placeCategoryGroup &&
      (!placeCategoryLabel ||
        placeCategoryGroup.toLowerCase() !== placeCategoryLabel.toLowerCase()),
  );
  const hasPlaceCategoryMeta = Boolean(showPlaceCategoryGroup || placeCategoryLabel);
  const selectedPlacePlannedMatches = useMemo(
    () => (selectedSavedPlace ? findPlannedMatchesForPlace(selectedSavedPlace, days) : []),
    [selectedSavedPlace, days],
  );
  const selectedPlacePlannedBadge = formatPlannedDayBadge(selectedPlacePlannedMatches);
  const activeTargetDay = selectedDay !== "all" ? selectedDay : defaultDay;
  const hasMultipleDays = days.length > 1;
  const showVisiblePlaceStatus = Boolean(placeStatus && !lookingUpAddress);
  const hasPlaceExtra = Boolean(
    place?.metadata?.timeZone ||
      (inspectorCredits && inspectorCredits.length > 0) ||
      showVisiblePlaceStatus,
  );
  const stopScheduleText = selectedStopSchedule
    ? [selectedStopSchedule.startText, selectedStopSchedule.endText].filter(Boolean).join(" - ")
    : "";
  const stopLocationSub =
    selectedStop?.location?.address ||
    (selectedStop?.location?.name && selectedStop.location.name !== selectedStop.title
      ? selectedStop.location.name
      : undefined);

  return (
    <section
      ref={stageRef}
      className="plan-stage"
      aria-label={isSavedMode ? "Saved places map" : "Trip map planner"}
      data-resizing={resizeDrag ? "true" : undefined}
      data-edge-collapse={resizeDrag?.edgeCollapse ?? undefined}
      style={stageStyle}
    >
      {/* Full-bleed Map Layer */}
      <div className="plan-map-layer">
        {mapVisible ? (
          <MapCanvas
            key={retryMap}
            styleUrl={styleUrl!}
            appearance={useIndexStyle ? mapAppearance : undefined}
            pins={pins}
            lines={lines}
            initialCenter={destination}
            cameraPadding={cameraPadding}
            hideBuiltInActions
            controlsRef={mapControlsRef}
            onPhaseChange={handlePhaseChange}
            fitKey={
              isSavedMode
                ? `saved:${activeSavedFilter}:${filteredSavedEntries.length > 0}`
                : `${selectedDay}:${archive?.id ?? ""}:${pins.length > 0}:${route ? mode : ""}`
            }
            selected={
              place
                ? selectedSavedPlace
                  ? `saved:${selectedSavedPlace.id}`
                  : "place"
                : selection
                  ? pins.find(
                      (pin) =>
                        (pin.id === selection.stopId || pin.id === `${selection.stopId}:arrival`) &&
                        pin.position[0] === selection.point[0] &&
                        pin.position[1] === selection.point[1],
                    )?.id
                  : undefined
            }
            focus={archive ? undefined : placeFocus ?? selection}
            pinMode={pinMode || Boolean(locatingStop)}
            selectPoiInPinMode={pinMode || Boolean(locatingStop)}
            basemapAttribution={style?.attribution}
            onPin={dropPin}
            onSelect={selectPin}
            onSelectMapPoi={selectMapPoi}
            onBackgroundClick={handleMapBackgroundClick}
            onRetry={() => {
              setStyleFailed(false);
              setRetryMap((value) => value + 1);
            }}
          />
        ) : (
          <div className="map-fallback plan-map-fallback-center" role="status">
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

      {mapVisible && mapPhase === "ready" && (
        <div className="plan-map-tools" role="group" aria-label="Map actions">
          <button type="button" className="plan-top-pill-btn" aria-label="Fit pins" title="Fit pins"
            disabled={!pins.length} onClick={() => mapControlsRef.current?.fitPins()}>
            <FitPinsIcon />
          </button>
          {canEdit && !archive && capabilities?.manualPins && !locatingStop && (
            <button type="button" className="plan-top-pill-btn" aria-pressed={pinMode}
              title={pinMode ? "Cancel pin" : "Drop pin"} aria-label={pinMode ? "Cancel pin" : "Drop pin"}
              onClick={() => setPinMode((prev) => !prev)}>
              {pinMode ? <CloseIcon /> : <MapPinIcon />}
            </button>
          )}
        </div>
      )}

      <div className={`plan-top-bar-slot ${wide && !leftOpen ? "plan-top-bar-slot--inset" : ""}`}>
        {(searchEnabled || savedPlaces.length > 0) && (
          <div className="plan-top-bar">
            <LocationSearch
              api={api}
              capabilities={online ? capabilities : undefined}
              bias={bias}
              shortcut
              focusToken={focusSearchToken}
              savedPlaces={savedPlaces}
              onSelectSaved={(id) => selectPin(`saved:${id}`)}
              onSelect={choosePlace}
              label="Search places"
            />
          </div>
        )}

        {locatingStop && (
          <div className="plan-instruction-pill" role="status">
            <strong>Set location for {locatingStop.title}</strong>
            <span>Click the map or search for a place.</span>
            <div className="plan-instruction-actions">
              {mapVisible && mapPhase === "ready" && (
                <button
                  type="button"
                  className="btn btn-primary btn-compact"
                  onClick={() => {
                    const center = mapControlsRef.current?.getCenter();
                    if (center) dropPin(center);
                  }}
                >
                  Pin map center
                </button>
              )}
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => onEditLocation(locatingStop)}
              >
                Edit coordinates manually
              </button>
              <button
                type="button"
                className="btn-link"
                onClick={() => onLocate()}
              >
                Cancel
              </button>
            </div>
          </div>
        )}

        {pinMode && !locatingStop && (
          <div className="plan-instruction-pill" role="status">
            <span>Click the map to drop a pin</span>
            <div className="plan-instruction-actions">
              <button
                type="button"
                className="btn btn-primary btn-compact"
                onClick={() => {
                  const center = mapControlsRef.current?.getCenter();
                  if (center) dropPin(center);
                }}
              >
                Pin map center
              </button>
              <button
                type="button"
                className="btn-link"
                onClick={() => setPinMode(false)}
              >
                Cancel
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Desktop Left Floating Collapsible Panel */}
      {wide && leftOpen && (
        <aside
          className="plan-panel plan-panel--left"
          aria-label={isSavedMode ? "Saved places" : "Days and routes"}
        >
          <div className="plan-panel-header">
            <h2>{isSavedMode ? "Saved places" : "Itinerary"}</h2>
            <button
              type="button"
              className="plan-collapse-btn"
              aria-label={isSavedMode ? "Collapse Saved places panel" : "Collapse Days panel"}
              title={isSavedMode ? "Collapse Saved places panel" : "Collapse Days panel"}
              onClick={() => setLeftOpen(false)}
            >
              <ChevronLeftIcon size={18} />
            </button>
          </div>
          {isSavedMode ? renderSavedPlacesContent() : renderDaysContent()}
        </aside>
      )}

      {/* Draggable split divider */}
      {canResizePanel && (
        <div
          role="separator"
          aria-orientation="vertical"
          aria-label="Resize side panel and map"
          aria-valuemin={panelBounds.minWidth}
          aria-valuemax={panelBounds.maxWidth}
          aria-valuenow={panelWidth}
          aria-valuetext={panelDetents.find((item) => item.width === panelWidth)?.label ?? `${panelWidth} pixels`}
          tabIndex={0}
          className="plan-resize-handle"
          data-snapped={resizeDrag?.snappedDetent?.id}
          title="Drag to resize · Alt to disable snapping · Double-click to reset"
          onPointerDown={handleResizePointerDown}
          onDoubleClick={handleResizeReset}
          onKeyDown={handleResizeKeyDown}
        >
          <span className="plan-resize-rail" aria-hidden="true" />
          <span className="plan-resize-grip" aria-hidden="true" />
          {resizeDrag?.guideWidth != null && (
            <span
              className="plan-resize-guide"
              style={{ left: `calc(50% + ${resizeDrag.guideWidth - panelWidth}px)` }}
              aria-hidden="true"
            />
          )}
          {resizeDrag?.snappedDetent && (
            <span className="plan-resize-preview" aria-hidden="true">
              <span style={{ width: `${(panelWidth / resizeDrag.stageWidth) * 100}%` }} />
            </span>
          )}
          {resizeDrag?.edgeCollapse && (
            <span className="plan-resize-collapse-hint" role="status">
              {resizeDrag.edgeCollapse === "panel"
                ? `Release to hide ${isSavedMode ? "saved places" : "itinerary"}`
                : "Release to hide map"}
            </span>
          )}
        </div>
      )}

      {wide && !leftOpen && (
        <button
          type="button"
          className="plan-edge-pill plan-edge-pill--left"
          aria-label={isSavedMode ? "Expand Saved places panel" : "Expand Days panel"}
          onClick={() => setLeftOpen(true)}
        >
          <span>{isSavedMode ? "Saved places" : "Days"}</span>
          <ChevronRightIcon size={16} />
        </button>
      )}

      {/* Docked Right-Edge Arrow to Collapse Map */}
      {(wide || mobileSheet === "map") && (
        <button
          type="button"
          className="plan-map-edge-toggle plan-map-edge-toggle--hide"
          aria-label="Hide map"
          title="Hide map"
          data-tooltip="Hide map"
          onClick={onHideMap}
        >
          <ChevronRightIcon size={18} />
        </button>
      )}

      <div className="plan-map-footer">
        {saveToast && (
          <div className="plan-dock-toast" role="status">
            <CheckIcon size={16} />
            <span>{saveToast.message}</span>
            <button
              type="button"
              className="plan-dock-toast-undo"
              disabled={busy || !online}
              onClick={handleUndoToast}
            >
              Undo
            </button>
          </div>
        )}

        {inspectorOpen && (
          <div
            className={`plan-inspector-card ${place ? "plan-inspector-card--place" : ""}`}
            role="region"
            aria-label="Selected place details"
          >
            {selectedStop && !place ? (
              <div className="plan-dock-row">
                <span className="plan-dock-badge" data-category="default" aria-hidden="true">
                  <CategoryIcon category={selectedStop.category} size={19} />
                </span>
                <div className="plan-dock-copy">
                  <strong className="plan-inspector-title" title={selectedStop.title}>
                    {selectedStop.title}
                  </strong>
                  {(stopScheduleText || stopLocationSub) && (
                    <div className="plan-dock-meta">
                      {stopScheduleText && <span className="tabular">{stopScheduleText}</span>}
                      {stopScheduleText && stopLocationSub && (
                        <span className="plan-dock-sep" aria-hidden="true">
                          ·
                        </span>
                      )}
                      {stopLocationSub && (
                        <span className="plan-dock-address" title={stopLocationSub}>
                          {stopLocationSub}
                        </span>
                      )}
                    </div>
                  )}
                  {inspectorCredits && inspectorCredits.length > 0 && (
                    <div className="plan-dock-extra">
                      <Attribution labels={inspectorCredits} />
                    </div>
                  )}
                </div>
                <div className="plan-dock-actions">
                  {canEdit && (
                    <button
                      type="button"
                      className="plan-dock-icon-btn"
                      aria-label="Edit stop"
                      title="Edit stop"
                      onClick={() => onEditStop(selectedStop)}
                    >
                      <EditIcon size={16} />
                    </button>
                  )}
                  {canEdit && (capabilities?.manualPins || capabilities?.geocoding) && (
                    <button
                      type="button"
                      className="plan-dock-icon-btn"
                      aria-label="Change location"
                      title="Change location"
                      onClick={() => onLocate(selectedStop)}
                    >
                      <MapPinIcon size={16} />
                    </button>
                  )}
                  <button
                    type="button"
                    className="plan-dock-primary"
                    onClick={() => onViewStopInItinerary(selectedStop)}
                  >
                    <span>View in itinerary</span>
                  </button>
                </div>
                <button
                  type="button"
                  className="plan-dock-close"
                  aria-label="Close details"
                  title="Close details"
                  onClick={onClearSelection}
                >
                  <CloseIcon size={16} />
                </button>
              </div>
            ) : place ? (
              <div className="plan-dock-row">
                <span
                  className="plan-dock-badge"
                  data-category={placeCategoryGroup?.toLowerCase() ?? "default"}
                  aria-hidden="true"
                >
                  <PoiSymbolIcon symbol={activePoiVisual?.symbol} size={17} />
                </span>
                <div className="plan-dock-copy">
                  <strong className="plan-inspector-title" title={place.name}>
                    {place.name}
                  </strong>
                  <div className="plan-dock-meta" title={place.address ?? undefined}>
                    {showPlaceCategoryGroup && <span>{placeCategoryGroup}</span>}
                    {showPlaceCategoryGroup && placeCategoryLabel && (
                      <span className="plan-dock-sep" aria-hidden="true">·</span>
                    )}
                    {placeCategoryLabel && <span>{placeCategoryLabel}</span>}
                    {!hasPlaceCategoryMeta && (
                      place.address ? (
                        <span className="plan-dock-address">{place.address}</span>
                      ) : lookingUpAddress ? (
                        <span role="status">Finding address...</span>
                      ) : (
                        <span className="tabular">{formatCoordinatesLabel(place.latitude, place.longitude)}</span>
                      )
                    )}
                    {selectedPlacePlannedBadge && (
                      <span className="plan-place-dock-planned tabular">
                        <CheckIcon size={13} />
                        {selectedPlacePlannedBadge}
                      </span>
                    )}
                  </div>
                  {selectedSavedPlace?.notes && (
                    <p className="plan-place-dock-note">{selectedSavedPlace.notes}</p>
                  )}
                  {hasPlaceExtra && (
                    <div className="plan-dock-extra">
                      {place.metadata?.timeZone && (
                        <span className="plan-inspector-sub">
                          Suggested time zone · {place.metadata.timeZone}
                        </span>
                      )}
                      <Attribution labels={inspectorCredits} />
                      {showVisiblePlaceStatus && (
                        <p className="field-hint" role="status">
                          {placeStatus}
                        </p>
                      )}
                    </div>
                  )}
                </div>
                {canEdit && (
                  <div className="plan-dock-actions">
                    {(selectedSavedPlace || capabilities?.savedPlaces) && (
                      <button
                        type="button"
                        className="plan-dock-icon-btn"
                        aria-label={selectedSavedPlace ? "Saved" : "Save place"}
                        title={selectedSavedPlace ? "Remove from saved places" : "Save place"}
                        aria-pressed={Boolean(selectedSavedPlace)}
                        disabled={busy || !online}
                        onClick={() => selectedSavedPlace
                          ? handleUnsavePlaceNow(selectedSavedPlace)
                          : handleSavePlaceNow()}
                      >
                        <BookmarkIcon size={16} filled={Boolean(selectedSavedPlace)} />
                      </button>
                    )}
                    {selectedSavedPlace && (
                      <button
                        type="button"
                        className="plan-dock-icon-btn"
                        aria-label="Edit details"
                        title="Edit details"
                        disabled={busy}
                        onClick={() => {
                          setEditorMessage("");
                          setEdit({
                            point: [
                              selectedSavedPlace.location.longitude,
                              selectedSavedPlace.location.latitude,
                            ],
                            place: selectedSavedPlace,
                            revision: snapshot.trip.revision,
                          });
                        }}
                      >
                        <EditIcon size={15} />
                      </button>
                    )}
                    <div className="plan-dock-day-picker" ref={dayPickerRef}>
                      <button
                        type="button"
                        className="plan-dock-primary"
                        disabled={busy || (Boolean(selectedSavedPlace) && !online)}
                        aria-haspopup={hasMultipleDays ? "menu" : undefined}
                        aria-expanded={hasMultipleDays ? dayMenuOpen : undefined}
                        onClick={() => {
                          if (hasMultipleDays) {
                            setDayMenuPlace((current) => (current === place ? null : place));
                            return;
                          }
                          if (selectedSavedPlace) {
                            if (days.length === 1) {
                              handleAddSavedPlaceToDay(selectedSavedPlace, days[0]!.date);
                            } else {
                              setTargetDay(defaultDay);
                              setAddingSaved(selectedSavedPlace);
                            }
                            return;
                          }
                          request.cancel();
                          setPlaceStatus("");
                          setLookingUpAddress(false);
                          onAddLocation(place, activeTargetDay);
                          setPlace(undefined);
                        }}
                      >
                        <PlusIcon size={15} />
                        <span>Add to day</span>
                        {hasMultipleDays && (
                          <ChevronDownIcon
                            size={14}
                            className={`plan-dock-chevron ${dayMenuOpen ? "plan-dock-chevron--open" : ""}`}
                          />
                        )}
                      </button>
                      {hasMultipleDays && dayMenuOpen && (
                        <div
                          className="plan-dock-day-menu"
                          role="menu"
                          aria-label="Choose itinerary day"
                        >
                          <div className="saved-day-menu-title">Add to itinerary</div>
                          {days.map((slot) => {
                            const isCurrent = slot.date === activeTargetDay;
                            const alreadyPlannedOnDay = selectedPlacePlannedMatches.some(
                              (match) => match.day.date === slot.date,
                            );
                            const pill = formatLocalDatePill(slot.date);
                            return (
                              <button
                                key={slot.date}
                                type="button"
                                role="menuitem"
                                className={`plan-dock-day-option ${isCurrent ? "plan-dock-day-option--active" : ""}`}
                                onClick={() => {
                                  setDayMenuPlace(null);
                                  if (selectedSavedPlace) {
                                    handleAddSavedPlaceToDay(selectedSavedPlace, slot.date);
                                    return;
                                  }
                                  request.cancel();
                                  setPlaceStatus("");
                                  setLookingUpAddress(false);
                                  onAddLocation(place, slot.date);
                                  setPlace(undefined);
                                }}
                              >
                                <span className="plan-dock-day-option-text">
                                  <strong>
                                    {slot.dayNumber ? `Day ${slot.dayNumber}` : pill.weekday}
                                  </strong>
                                  <span className="tabular">
                                    {slot.dayNumber
                                      ? `${pill.weekday}, ${pill.monthDay}`
                                      : formatLocalDateLong(slot.date)}
                                  </span>
                                </span>
                                {(alreadyPlannedOnDay || (!selectedSavedPlace && isCurrent)) && (
                                  <CheckIcon size={14} />
                                )}
                              </button>
                            );
                          })}
                        </div>
                      )}
                    </div>
                  </div>
                )}
                <button
                  type="button"
                  className="plan-dock-close"
                  aria-label="Close details"
                  title="Close details"
                  onClick={() => {
                    request.cancel();
                    setLookingUpAddress(false);
                    setDayMenuPlace(null);
                    setPlace(undefined);
                  }}
                >
                  <CloseIcon size={16} />
                </button>
              </div>
            ) : null}
          </div>
        )}
        {mapVisible && (mapCredits || hasConnectors) && (
          <div className="plan-map-caption" aria-label="Map attribution and legend">
            {hasConnectors && (
              <span className="route-legend">
                <span /> Direct connections
              </span>
            )}
            {mapCredits && (
              <>
                <Attribution labels={style.attribution} />
                {style.mode === "openfreemap" && <MapStyleCredits dark={useIndexStyle} />}
              </>
            )}
          </div>
        )}
      </div>

      {/* Mobile Overlay Sheet (< 960px) */}
      {!wide && mobileSheet !== "map" && (
        <div
          className="plan-mobile-sheet"
          role="region"
          aria-label={isSavedMode ? "Saved places panel" : "Days panel"}
        >
          <div className="plan-mobile-sheet-header">
            <strong>{isSavedMode ? "Saved places" : "Itinerary"}</strong>
            <button
              type="button"
              className="plan-collapse-btn"
              aria-label="Show map"
              onClick={() => setMobileSheet("map")}
            >
              <CloseIcon size={18} />
            </button>
          </div>
          {isSavedMode ? renderSavedPlacesContent() : renderDaysContent()}
        </div>
      )}

      {/* Mobile Bottom Pill Switcher (< 960px) */}
      {!wide && (
        <div className="plan-mobile-bar-slot">
          <div className="map-segments plan-mobile-bar" role="group" aria-label="Plan view">
            <button
              type="button"
              aria-pressed={mobileSheet === "map"}
              onClick={() => setMobileSheet("map")}
            >
              Map
            </button>
            <button
              type="button"
              aria-pressed={mobileSheet === "days"}
              onClick={() => setMobileSheet("days")}
            >
              {isSavedMode ? "Saved" : "Days"}
            </button>
          </div>
        </div>
      )}

      {/* Modals */}
      {edit && (
        <PlaceEditor
          api={api}
          point={edit.point}
          place={edit.place}
          initial={edit.place ? undefined : place}
          days={days.map((slot) => slot.date)}
          defaultDay={defaultDay}
          savedPlaces={capabilities?.savedPlaces}
          reverseGeocoding={capabilities?.reverseGeocoding}
          busy={busy}
          online={online}
          feedback={modalFeedback}
          onClose={() => {
            setEdit(undefined);
            setEditorMessage("");
          }}
          onAdd={(location, dayDate) => {
            setEdit(undefined);
            onAddLocation(location, dayDate);
          }}
          onSave={async (location, notes) => {
            let updatedPlace: SavedPlace | undefined;
            const success = await write(
              async () => {
                const result = await api.writeSavedPlace(
                  snapshot.trip.id,
                  { expectedRevision: edit.revision, location, notes },
                  edit.place?.id,
                );
                updatedPlace = result.savedPlace;
                return result.snapshot;
              },
              edit.place ? "Saved place updated." : "Place saved to this trip.",
            );
            if (success) {
              setEditorMessage("");
              setEdit(undefined);
              if (updatedPlace) {
                setPlace(updatedPlace.location, updatedPlace.id, placeVisual, { clearSelection: true });
              } else {
                setPlace(undefined);
              }
            }
            return success;
          }}
        />
      )}

      {addingSaved && (
        <Modal
          title={`Add ${addingSaved.location.name} to a day`}
          onClose={() => {
            if (!busy) setAddingSaved(undefined);
          }}
        >
          <form
            className="form-stack"
            onSubmit={(event) => {
              event.preventDefault();
              if (busy || !online || !targetDay) return;
              const target = addingSaved;
              const chosenDate = targetDay;
              const slot = days.find((item) => item.date === chosenDate);
              const label = slot?.dayNumber
                ? `Day ${slot.dayNumber}`
                : formatLocalDateLong(chosenDate);
              void write(
                async () =>
                  (
                    await api.addSavedPlaceToItinerary(snapshot.trip.id, target.id, {
                      expectedRevision: snapshot.trip.revision,
                      dayDate: chosenDate,
                    })
                  ).snapshot,
                `Added "${target.location.name}" to ${label}.`,
              ).then((success) => {
                if (success) {
                  setEditorMessage("");
                  setAddingSaved(undefined);
                  if (!isSavedMode) onAddedSavedPlace(chosenDate);
                }
              });
            }}
          >
            {modalFeedback}
            <div className="field">
              {days.length ? (
                <ChoiceField
                  label="Itinerary day"
                  value={targetDay}
                  onChange={setTargetDay}
                  options={days.map(({ date, dayNumber }) => [
                    date,
                    dayNumber
                      ? `Day ${dayNumber} - ${formatLocalDateLong(date)}`
                      : formatLocalDateLong(date),
                  ])}
                />
              ) : (
                <>
                  <label className="field-label" htmlFor={dayFieldId}>
                    Itinerary day
                  </label>
                  <MomentField id={dayFieldId} type="date" value={targetDay} onChange={setTargetDay} required />
                </>
              )}
            </div>
            <button
              className="btn btn-primary"
              type="submit"
              disabled={busy || !online || !targetDay}
            >
              Add to itinerary
            </button>
          </form>
        </Modal>
      )}

      {deleting && (
        <ConfirmDialog
          title={deleting.place ? "Remove saved place?" : "Delete saved route?"}
          message={`Remove "${deleting.place?.location.name ?? deleting.route?.name}" from this trip's saved collection?`}
          confirmLabel={deleting.place ? "Remove" : "Delete"}
          destructive
          busy={busy || !online}
          onCancel={() => setDeleting(undefined)}
          onConfirm={() =>
            void write(
              () =>
                deleting.place
                  ? api.deleteSavedPlace(snapshot.trip.id, deleting.place.id, deleting.revision)
                  : api.deleteSavedRoute(snapshot.trip.id, deleting.route!.id, deleting.revision),
              deleting.place ? "Saved place removed." : "Saved route deleted.",
            ).then((success) => {
              if (success && deleting.place && placeSavedId === deleting.place.id) {
                setPlace(undefined);
              }
              setDeleting(undefined);
            })
          }
        />
      )}
    </section>
  );
}
