import { ChoiceField, MomentField } from "../Pickers";
import { useStopDrag } from "./useStopDrag";
import indexStyleUrl from "@assets/ui/map-index-light.json?url";
import {
  Fragment,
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
  AddTripChoice,
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  PlaceCollection,
  PlaceEnrichment,
  RouteMode,
  SavedPlace,
  StopCategory,
  TravelLegMode,
  TripBooking,
  TripSnapshot,
  TripStay,
  TripTransport,
} from "../../api/types";
import {
  buildDayContinuations,
  diffIsoDays,
  findBookingTimeDiscrepancy,
  findDayScheduleConflicts,
  formatLocalDateLong,
  formatLocalDatePill,
  formatStopSchedule,
  type TripDaySlot,
} from "../../lib/dates";
import { stopEndpointKey, type DayOrigin } from "../../lib/dayOrigins";
import {
  buildDirectionsHandoff,
  coordinates,
  formatDistanceMeters,
  formatTravelMinutes,
  resolvePrecedingOriginForStop,
  useMapRequest,
  type Coordinates,
  type MapBounds,
} from "../../lib/maps";
import {
  evaluateDaySchedule,
  formatTravelTotalsSummary,
  formatVisitDuration,
  getBookedStopIdSet,
  summarizeTravelTotals,
  travelPairKey,
} from "../../lib/schedulePlanning";
import {
  resolveCameraFitPins,
  resolveTripSearchScope,
  type ResolvedTripSearchScope,
} from "../../lib/searchScope";
import {
  getPanelBounds,
  getPanelDetents,
  readStoredPanelWidth,
  resolvePanelDetent,
  resolvePanelDrag,
  writeStoredPanelWidth,
  type PanelDetentId,
  type PanelDragResult,
} from "../../lib/planPanelLayout";
import {
  buildSavedPlaceEntries,
  computeSavedFilterCounts,
  filterSavedPlaceEntries,
  findExistingSavedPlace,
  findPlannedMatchesForPlace,
  formatCoordinatesLabel,
  formatPlaceSubtitle,
  formatPlannedDayBadge,
  formatPlannedVisitChip,
  type PlannedPlaceMatch,
} from "../../lib/savedPlaces";
import type { TravelLeg } from "../../lib/useDayTravel";
import { useSlidingIndicator } from "../../lib/useSlidingIndicator";
import { ConfirmDialog } from "../ConfirmDialog";
import {
  AlertIcon,
  BikeIcon,
  BookmarkIcon,
  CarIcon,
  CategoryIcon,
  CheckIcon,
  ChevronDownIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  ClockIcon,
  CloseIcon,
  DirectionsIcon,
  EditIcon,
  FitPinsIcon,
  GlobeIcon,
  HeartIcon,
  ListIcon,
  MapIcon,
  FolderIcon,
  LinkIcon,
  MapPinIcon,
  NoteIcon,
  PlusIcon,
  PoiSymbolIcon,
  SlidersIcon,
  TicketIcon,
  WalkIcon,
} from "../Icons";
import { resolvePoiVisual, type PoiVisual } from "../../lib/mapPoi";
import { Modal } from "../Modal";
import { PlanDateStrip } from "./PlanDateStrip";
import { Attribution, MapStyleCredits } from "../maps/Attribution";
import type { TripWrite } from "../maps/tripWrite";
import { ExplorePlaces } from "../maps/ExplorePlaces";
import { dayColor, mapDaySlots, nearbyDistanceMeters, routeLane } from "../../lib/mapDayComparison";
import { LocationSearch } from "../maps/LocationSearch";
import {
  MapCanvas,
  type CameraPadding,
  type MapCameraSnapshot,
  type MapCameraView,
  type MapCanvasControls,
  type MapLines,
  type MapPin,
  type MapViewportSnapshot,
} from "../maps/MapCanvas";
import {
  buildPlanModePins,
  buildSavedModePins,
  findMatchingSavedPlaceForStop,
  resolveSavedPlaceImageUrl,
  resolveStopImageUrl,
} from "../../lib/mapPinLayout";
import {
  isUndatedEmptyTrip,
  type PhoneWorkspaceView,
} from "../../lib/tripWorkspaceNav";
import { PlaceEditor } from "../maps/PlaceEditor";
import { PlaceEnrichmentCard } from "../maps/PlaceEnrichmentCard";
import { PlaceThumbnail } from "../maps/PlaceThumbnail";
import { resolveDayOrigin, type ResolvedDayOrigin } from "../../lib/dayOrigin";
import { AddStopCategoryButton } from "./AddStopCategoryButton";
import { DayContinuationBanner } from "./DayDetailsEditor";
import { DayEventsTopSection } from "./DayEventsSection";
import { CollectionEditorModal, PlaceCollectionsModal } from "./PlaceCollectionsModal";
import {
  SavedFilterControls,
  SavedPlaceActionsMenu,
  SavedPlaceDayPicker,
  type SavedPlacesFilter,
} from "./SavedPlaceControls";
import { StopActionsMenu } from "./StopActionsMenu";
import { TravelLegConnector } from "./TravelLegConnector";
import { DayTravelSummary } from "./TravelTotalsBanner";
import { useTheme } from "../../lib/theme";

interface MapPlaceSelection {
  token: number;
  location: PinnedLocation;
  savedPlaceId?: string;
  visual?: PoiVisual;
  isDroppedPin?: boolean;
  selection: TripPlanWorkspaceProps["selection"];
}

export type TripMapPlaceSelections = Partial<Record<"plan" | "saved", MapPlaceSelection>>;

export interface TripPlanWorkspaceProps {
  api: IllucApiClient;
  config?: MapsConfig;
  configError?: string;
  retryConfig: () => void;
  snapshot: TripSnapshot;
  days: TripDaySlot[];
  selectedDay: string;
  defaultDay: string;
  searchScope?: ResolvedTripSearchScope;
  selection?: { stopId: string; point: Coordinates };
  locatingStop?: ItineraryStop;
  online: boolean;
  busy: boolean;
  canEdit?: boolean;
  wide: boolean;
  basemap: boolean;
  mapOpen?: boolean;
  onShowMap?: () => void;
  onShowStopOnMap?: (stop: ItineraryStop) => void;
  panelMode?: "plan" | "itinerary" | "saved";
  phoneView?: PhoneWorkspaceView;
  onPhoneViewChange?: (view: PhoneWorkspaceView) => void;
  initialCamera?: MapCameraSnapshot | null;
  onCameraSnapshotChange?: (snapshot: MapCameraSnapshot) => void;
  onSetDates?: () => void;
  onGoToSaved?: () => void;
  savedScrollTop?: number;
  onScrollTopChange?: (tab: "plan" | "saved", top: number) => void;
  savedFilter?: SavedPlacesFilter;
  onSavedFilterChange?: (filter: SavedPlacesFilter) => void;
  savedSearch?: string;
  onSavedSearchChange?: (search: string) => void;
  focusSearchToken?: number;
  initialSavedPlaceId?: string;
  retainedPlaceSelections?: TripMapPlaceSelections;
  onPlaceSelectionsChange?: (selections: TripMapPlaceSelections) => void;
  onSilentSnapshot?: (snapshot: TripSnapshot) => void;
  onToggleBasemap?: () => void;
  travelLegs?: Record<string, TravelLeg>;
  travelLegsByPairKey?: ReadonlyMap<string, TravelLeg>;
  travelLegsByDate?: ReadonlyMap<string, TravelLeg[]>;
  originsByDate?: ReadonlyMap<string, DayOrigin>;
  keptConflicts?: ReadonlySet<string>;
  onKeepConflict?: (issueId: string) => void;
  visibleMapDates?: string[];
  onVisibleMapDatesChange?: (dates?: string[]) => void;
  autoTravelEnabled?: boolean;
  onSetTravelMode?: (
    fromEndpoint: string,
    mode: TravelLegMode,
    manualDurationMinutes?: number | null,
    toEndpoint?: string,
  ) => void;
  onToggleAutoTravel?: () => void;
  onEditDay?: (slot: TripDaySlot) => void;
  onSortDayByTime?: (slot: TripDaySlot) => void;
  onOpenBooking?: (bookingId: string, stopId?: string) => void;
  feedback?: string;
  reload?: () => Promise<TripSnapshot | null>;
  write: TripWrite;
  onConflict: () => void;
  onSelectDay: (day: string) => void;
  onHideMap: () => void;
  onMapSelect: (stop: ItineraryStop, point: Coordinates) => void;
  onClearSelection: () => void;
  onViewStopInItinerary: (stop: ItineraryStop) => void;
  onAddChoice?: (dayDate: string, choice: AddTripChoice) => void;
  onAddStop: (dayDate: string, defaultCategory?: StopCategory) => void;
  onChangeOrigin?: (dayDate: string, resolved: ResolvedDayOrigin) => void;
  onOpenStay?: (stay: TripStay) => void;
  onOpenTransport?: (transport: TripTransport) => void;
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
const MAX_BACKGROUND_TRIP_ENRICHMENTS = 16;

function isGenericPlaceName(name?: string | null): boolean {
  const normalized = (name ?? "").trim().toLowerCase();
  return !normalized || normalized === "dropped pin" || normalized === "new pin";
}

function landmarkCacheKey(name: string, latitude: number, longitude: number): string {
  return `${name.trim().toLowerCase()}|${latitude.toFixed(3)},${longitude.toFixed(3)}`;
}

function quantizeLandmarkBounds(bounds: MapBounds): { bounds: MapBounds; key: string } {
  const step = 0.02;
  const south = Math.max(-90, Math.floor(bounds.south / step) * step);
  const west = Math.max(-180, Math.floor(bounds.west / step) * step);
  const north = Math.min(90, Math.ceil(bounds.north / step) * step);
  const east = Math.min(180, Math.ceil(bounds.east / step) * step);
  const quantized: MapBounds = {
    west: Number(west.toFixed(4)),
    south: Number(south.toFixed(4)),
    east: Number(east.toFixed(4)),
    north: Number(north.toFixed(4)),
  };
  return {
    bounds: quantized,
    key: `${quantized.south.toFixed(2)},${quantized.west.toFixed(2)},${quantized.north.toFixed(2)},${quantized.east.toFixed(2)}`,
  };
}

function preloadPlaceImage(url?: string) {
  if (!url || typeof Image === "undefined") return;
  try {
    const img = new Image();
    img.decoding = "async";
    img.referrerPolicy = "no-referrer";
    img.src = url;
  } catch {
    // Ignore preload failures in headless/test environments.
  }
}

function visibleStops(days: TripDaySlot[], selectedDay: string) {
  return selectedDay === "all" ? days : days.filter((day) => day.date === selectedDay);
}

function line(points: number[][], color: string, casing: string, offset: number): MapLines["features"][number] {
  let previous = points[0]![0]!;
  const wrapped = points.map(([longitude, latitude]) => {
    previous = longitude! + Math.round((previous - longitude!) / 360) * 360;
    return [previous, latitude!];
  });
  return {
    type: "Feature",
    geometry: { type: "LineString", coordinates: wrapped },
    properties: { color, casing, offset },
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
  searchScope: providedSearchScope,
  selection,
  locatingStop,
  online,
  busy,
  canEdit = true,
  wide,
  basemap,
  mapOpen = true,
  onShowMap,
  onShowStopOnMap,
  panelMode = "plan",
  phoneView,
  onPhoneViewChange,
  initialCamera,
  onCameraSnapshotChange,
  onSetDates,
  onGoToSaved,
  savedScrollTop,
  onScrollTopChange,
  savedFilter = "all",
  onSavedFilterChange,
  savedSearch,
  onSavedSearchChange,
  focusSearchToken,
  initialSavedPlaceId,
  retainedPlaceSelections,
  onPlaceSelectionsChange,
  onSilentSnapshot,
  travelLegs = {},
  travelLegsByPairKey,
  travelLegsByDate,
  originsByDate,
  keptConflicts,
  onKeepConflict,
  visibleMapDates,
  onVisibleMapDatesChange,
  autoTravelEnabled = true,
  onSetTravelMode,
  onEditDay,
  onSortDayByTime,
  onOpenBooking,
  feedback,
  reload,
  write,
  onSelectDay,
  onHideMap,
  onMapSelect,
  onClearSelection,
  onViewStopInItinerary,
  onAddChoice,
  onAddStop,
  onChangeOrigin,
  onOpenStay,
  onOpenTransport,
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
  const { resolved: resolvedTheme, mapAppearance, directionsProvider } = useTheme();
  const request = useMapRequest();
  const stageRef = useRef<HTMLElement>(null);
  const collapsePanelRef = useRef<HTMLButtonElement>(null);
  const expandPanelRef = useRef<HTMLButtonElement>(null);
  const showMapRef = useRef<HTMLButtonElement>(null);
  const hideMapRef = useRef<HTMLButtonElement>(null);
  const mapToolsRef = useRef<HTMLDetailsElement>(null);
  const mapControlsRef = useRef<MapCanvasControls | null>(null);
  const isSavedMode = panelMode === "saved";

  const [leftOpen, setLeftOpen] = useState(() => {
    try { return localStorage.getItem("illuc.plan.leftOpen") !== "false"; } catch { return true; }
  });
  const [stageWidth, setStageWidth] = useState(0);
  const [panelPreference, setPanelPreference] = useState(readStoredPanelWidth);
  const [resizeDrag, setResizeDrag] = useState<PanelDragResult | null>(null);
  const resizeCleanupRef = useRef<(() => void) | null>(null);
  const [internalPhoneView, setInternalPhoneView] = useState<PhoneWorkspaceView>("list");
  const activePhoneView: PhoneWorkspaceView = phoneView ?? internalPhoneView;
  const setPhoneView = useCallback(
    (next: PhoneWorkspaceView) => {
      if (onPhoneViewChange) onPhoneViewChange(next);
      else setInternalPhoneView(next);
    },
    [onPhoneViewChange],
  );
  const panelScrollRef = useRef<HTMLDivElement>(null);
  const mobileBarRef = useRef<HTMLDivElement>(null);
  const mobileSwitchIndicator = useSlidingIndicator({
    containerRef: mobileBarRef,
    activeSelector: 'button[aria-pressed="true"]',
    activeKey: activePhoneView,
    enabled: !wide,
  });
  const isUndatedTrip = isUndatedEmptyTrip(snapshot.trip, days.length);
  const [collapsedDays, setCollapsedDays] = useState<Set<string>>(() => new Set());
  const { drag, begin } = useStopDrag(canEdit && !busy, snapshot.trip.revision, (stop, position, date) => {
    if (collapsedDays.has(date)) toggleDayCollapsed(date);
    onReorderStop(stop, position, date);
  });
  const selectedDay = drag?.preview ?? committedDay;
  const scrollShadowKey = isSavedMode ? "saved" : selectedDay;
  const [scrollShadowState, setScrollShadowState] = useState<{ key: string; scrolled: boolean }>({
    key: scrollShadowKey,
    scrolled: false,
  });
  const panelScrolled = scrollShadowState.key === scrollShadowKey && scrollShadowState.scrolled;
  const dayStrip = useRef<HTMLDivElement>(null);
  const dayFieldId = useId();
  const sidePanelId = useId();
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
  }, [selectedDay, leftOpen, activePhoneView, wide]);

  useEffect(() => {
    const scroller = panelScrollRef.current;
    if (!scroller) return;
    scroller.scrollTop = savedScrollTop ?? 0;
  }, [isSavedMode, activePhoneView, wide, leftOpen, mapOpen, savedScrollTop]);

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

  const [mapPhase, setMapPhase] = useState<"loading" | "ready" | "failed">("loading");
  const [mapCameraView, setMapCameraView] = useState<MapCameraView>({ pitch: 0, bearing: 0 });
  const [failedStyleKey, setFailedStyleKey] = useState<string | null>(null);
  const [pinMode, setPinMode] = useState(false);
  const [saveToast, setSaveToast] = useState<PlaceToast | null>(null);

  useEffect(() => {
    if (!saveToast) return;
    const timer = window.setTimeout(() => setSaveToast(null), 6500);
    return () => window.clearTimeout(timer);
  }, [saveToast]);

  const [planPlace, setPlanPlace] = useState(() => retainedPlaceSelections?.plan);
  const [savedPlace, setSavedPlace] = useState<MapPlaceSelection | undefined>(() => {
    const initial = snapshot.savedPlaces?.find((item) => item.id === initialSavedPlaceId);
    return initial ? {
      token: (retainedPlaceSelections?.saved?.token ?? 0) + 1,
      location: initial.location,
      savedPlaceId: initial.id,
      selection,
    } : retainedPlaceSelections?.saved;
  });
  const selectedPlace = isSavedMode ? savedPlace : planPlace;
  const setSelectedPlace = isSavedMode ? setSavedPlace : setPlanPlace;
  const placeTokenCounter = useRef(Math.max(planPlace?.token ?? 0, savedPlace?.token ?? 0));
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
  const [loadingPlaceDetail, setLoadingPlaceDetail] = useState(false);
  const [settledDetailIds, setSettledDetailIds] = useState<ReadonlySet<string>>(() => new Set());
  const [stopEnrichmentCache, setStopEnrichmentCache] = useState<Record<string, PlaceEnrichment>>({});
  const [savedEnrichmentCache, setSavedEnrichmentCache] = useState<Record<string, PlaceEnrichment>>({});
  const [visibleLandmarkCandidates, setVisibleLandmarkCandidates] = useState<PinnedLocation[]>([]);
  const [mapViewport, setMapViewport] = useState<MapViewportSnapshot | null>(null);
  const [viewportLandmarksByKey, setViewportLandmarksByKey] = useState<
    Record<string, PinnedLocation[]>
  >({});
  const [landmarkDetailCache, setLandmarkDetailCache] = useState<Record<string, PinnedLocation | null>>({});
  const hydratedLandmarkKeysRef = useRef<Set<string>>(new Set());
  const attemptedStopEnrichmentRef = useRef<Set<string>>(new Set());
  const attemptedSavedEnrichmentRef = useRef<Set<string>>(new Set());
  const persistQueueRef = useRef<Promise<void>>(Promise.resolve());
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
  const [edit, setEdit] = useState<EditPlace>();
  const [addingSaved, setAddingSaved] = useState<SavedPlace>();
  const [targetDay, setTargetDay] = useState(defaultDay);
  const [copyNoteOnAdd, setCopyNoteOnAdd] = useState(false);
  const [deleting, setDeleting] = useState<{ place?: SavedPlace; collection?: PlaceCollection; revision: number }>();
  const [collectionsForPlace, setCollectionsForPlace] = useState<SavedPlace | null>(null);
  const [collectionModal, setCollectionModal] = useState<
    { mode: "create" } | { mode: "rename"; collection: PlaceCollection } | null
  >(null);
  const [exploreOpen, setExploreOpen] = useState(false);
  const [exploreResults, setExploreResults] = useState<PinnedLocation[]>([]);
  const [retryMap, setRetryMap] = useState(0);
  const [reloadPending, setReloadPending] = useState(false);
  const [editorMessage, setEditorMessage] = useState("");
  const [focusSearchCounter, setFocusSearchCounter] = useState(0);

  const capabilities = config?.capabilities;
  const style = config?.style;
  const isOpenFreeMapStyle = style?.mode === "openfreemap";
  const currentStyleKey = `${style?.mode ?? ""}:${style?.url ?? ""}`;
  const styleFailed = failedStyleKey === currentStyleKey;
  const useIndexStyle = isOpenFreeMapStyle && !styleFailed;
  const styleUrl = useIndexStyle ? indexStyleUrl : style?.url;
  const darkMap = isOpenFreeMapStyle ? isDarkMap(mapAppearance.base) : resolvedTheme === "dark";
  const usableStyle = style?.mode !== "disabled" && Boolean(style?.url);
  const mapVisible = mapOpen && usableStyle && basemap;
  const showMapControls = mapOpen && (wide || activePhoneView === "map");

  const collections = useMemo(() => snapshot.collections ?? [], [snapshot.collections]);
  const activeCollection = useMemo(() => {
    if (!activeSavedFilter.startsWith("collection:")) return null;
    const id = activeSavedFilter.slice("collection:".length);
    return collections.find((col) => col.id === id) ?? null;
  }, [collections, activeSavedFilter]);

  const savedEntries = useMemo(
    () => buildSavedPlaceEntries(savedPlaces, days, collections),
    [savedPlaces, days, collections],
  );

  const savedCounts = useMemo(
    () => computeSavedFilterCounts(savedEntries, collections),
    [savedEntries, collections],
  );

  const filteredSavedEntries = useMemo(
    () => filterSavedPlaceEntries(savedEntries, activeSavedFilter, activeSavedSearch),
    [savedEntries, activeSavedFilter, activeSavedSearch],
  );

  const continuationsByDate = useMemo(() => buildDayContinuations(days), [days]);

  const bookingsByStopId = useMemo(() => {
    const map = new Map<string, TripBooking[]>();
    for (const booking of snapshot.bookings ?? []) {
      for (const stopId of booking.stopIds) {
        const list = map.get(stopId) ?? [];
        list.push(booking);
        map.set(stopId, list);
      }
    }
    return map;
  }, [snapshot.bookings]);

  const shownDays = useMemo(() => visibleStops(days, selectedDay), [days, selectedDay]);
  const mapDays = useMemo(() => mapDaySlots(days, selectedDay, visibleMapDates), [days, selectedDay, visibleMapDates]);
  const mapDayIds = mapDays.map(slot => slot.date);
  const comparing = mapDays.length > 1;

  const destination = coordinates(snapshot.trip.destination);
  const resolvedScope = useMemo(
    () => providedSearchScope ?? resolveTripSearchScope(snapshot, days, selectedDay),
    [providedSearchScope, snapshot, days, selectedDay],
  );
  const bias = resolvedScope.defaultArea?.center ?? destination ?? coordinates(savedPlaces[0]?.location);

  const selectedStop = isSavedMode || !selection ? undefined : days
    .flatMap((item) => item.stops)
    .find((stop) => stop.id === selection.stopId);

  const inspectorOpen = Boolean(place || selectedStop);

  const panelBounds = getPanelBounds(stageWidth);
  const panelDetents = useMemo(() => getPanelDetents(stageWidth), [stageWidth]);
  const committedDetent = resolvePanelDetent(panelPreference, panelDetents);
  const panelWidth = resizeDrag?.width ?? committedDetent.width;
  const canResizePanel = mapOpen && wide && leftOpen && panelBounds.canResize;

  const changePanelVisibility = useCallback((open: boolean) => {
    setLeftOpen(open);
    requestAnimationFrame(() => (open ? collapsePanelRef : expandPanelRef).current?.focus());
  }, []);

  const closeMap = useCallback(() => {
    onHideMap();
    requestAnimationFrame(() => showMapRef.current?.focus());
  }, [onHideMap]);

  const openMap = () => {
    onShowMap?.();
    requestAnimationFrame(() => hideMapRef.current?.focus());
  };

  const commitPanelDetent = useCallback((preference: PanelDetentId) => {
    setPanelPreference(preference);
    writeStoredPanelWidth(preference);
  }, []);

  const handleResizeReset = useCallback(() => {
    commitPanelDetent("default");
  }, [commitPanelDetent]);

  const handleResizePointerDown = useCallback(
    (event: ReactPointerEvent<HTMLDivElement>) => {
      if (event.button !== 0 || resizeCleanupRef.current) return;
      const stage = stageRef.current;
      if (!stage) return;
      const rect = stage.getBoundingClientRect();
      const measuredStageWidth = Math.round(rect.width) || stageWidth;
      if (!getPanelBounds(measuredStageWidth).canResize) return;

      event.preventDefault();
      const handleEl = event.currentTarget;
      handleEl.focus({ preventScroll: true });
      if (measuredStageWidth > 0) setStageWidth(measuredStageWidth);

      const initialDetent = resolvePanelDetent(panelPreference, getPanelDetents(measuredStageWidth));
      const grabOffset = event.clientX - rect.left - initialDetent.width;
      const startX = event.clientX;
      let latest: PanelDragResult = { width: initialDetent.width, detent: initialDetent, edgeCollapse: null };
      let moved = false;

      const pointerId = event.pointerId;
      try {
        handleEl.setPointerCapture(pointerId);
      } catch {
        // Synthetic pointer events may not have an active pointer id.
      }

      const previousCursor = document.body.style.cursor;
      document.body.style.cursor = "col-resize";

      const cleanup = () => {
        window.removeEventListener("pointermove", onMove);
        window.removeEventListener("pointerup", onUp);
        window.removeEventListener("pointercancel", onCancel);
        window.removeEventListener("keydown", onKey);
        window.removeEventListener("blur", onCancel);
        handleEl.removeEventListener("lostpointercapture", onCancel);
        document.body.style.cursor = previousCursor;
        if (handleEl.hasPointerCapture?.(pointerId)) handleEl.releasePointerCapture(pointerId);
        resizeCleanupRef.current = null;
      };

      const update = (clientX: number) => {
        const currentRect = stage.getBoundingClientRect();
        const liveStageWidth = Math.round(currentRect.width) || measuredStageWidth;
        const rawWidth = clientX - currentRect.left - grabOffset;
        latest = resolvePanelDrag(rawWidth, liveStageWidth, latest);
      };

      const onMove = (moveEvent: PointerEvent) => {
        if (moveEvent.pointerId !== pointerId || (!moved && Math.abs(moveEvent.clientX - startX) < 4)) return;
        moved = true;
        update(moveEvent.clientX);
        setResizeDrag(latest);
      };

      const onUp = (upEvent: PointerEvent) => {
        if (upEvent.pointerId !== pointerId) return;
        cleanup();
        setResizeDrag(null);
        if (!moved && Math.abs(upEvent.clientX - startX) < 4) return;
        update(upEvent.clientX);
        if (latest.edgeCollapse === "panel") {
          changePanelVisibility(false);
        } else if (latest.edgeCollapse === "map") {
          closeMap();
        } else {
          commitPanelDetent(latest.detent.id);
        }
      };

      const onCancel = (cancelEvent: Event) => {
        if ("pointerId" in cancelEvent && cancelEvent.pointerId !== pointerId) return;
        cleanup();
        setResizeDrag(null);
      };

      const onKey = (keyEvent: KeyboardEvent) => {
        if (keyEvent.key === "Escape") {
          keyEvent.preventDefault();
          onCancel(keyEvent);
        }
      };

      resizeCleanupRef.current = cleanup;
      window.addEventListener("pointermove", onMove);
      window.addEventListener("pointerup", onUp);
      window.addEventListener("pointercancel", onCancel);
      window.addEventListener("keydown", onKey);
      window.addEventListener("blur", onCancel);
      handleEl.addEventListener("lostpointercapture", onCancel);
    },
    [changePanelVisibility, closeMap, commitPanelDetent, stageWidth, panelPreference],
  );

  const handleResizeKeyDown = useCallback(
    (event: ReactKeyboardEvent<HTMLDivElement>) => {
      if (resizeCleanupRef.current) return;
      const index = panelDetents.indexOf(committedDetent);
      switch (event.key) {
        case "ArrowLeft": {
          const previous = panelDetents[index - 1];
          if (previous) commitPanelDetent(previous.id);
          else changePanelVisibility(false);
          break;
        }
        case "ArrowRight": {
          const next = panelDetents[index + 1];
          if (next) commitPanelDetent(next.id);
          else closeMap();
          break;
        }
        case "Home":
          commitPanelDetent(panelDetents[0].id);
          break;
        case "End":
          closeMap();
          break;
        case "0":
          handleResizeReset();
          break;
        default:
          return;
      }
      event.preventDefault();
    },
    [changePanelVisibility, closeMap, commitPanelDetent, committedDetent, handleResizeReset, panelDetents],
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
      top: 180,
      bottom: inspectorOpen ? 200 : 72,
      left: leftOpen ? committedDetent.width + 56 : 108,
      right: 100,
    };
  }, [wide, leftOpen, committedDetent.width, inspectorOpen]);

  const stageStyle = useMemo(
    () =>
      ({
        "--plan-width-target": `${panelWidth}px`,
        "--map-inset-left": wide && leftOpen
          ? `calc(min(var(--plan-width), ${panelBounds.maxWidth}px) + 48px)`
          : "12px",
        "--map-inset-right": "12px",
        "--map-zoom-top": "66px",
      }) as CSSProperties,
    [wide, leftOpen, panelBounds.maxWidth, panelWidth],
  );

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

  const activeViewportLandmarkQuery = useMemo(() => {
    if (!mapViewport) return null;
    const { bounds, zoom } = mapViewport;
    if (zoom < 10.2 || zoom > 17.8) return null;
    const latSpan = bounds.north - bounds.south;
    const lonSpan = bounds.east - bounds.west;
    if (latSpan <= 0 || lonSpan <= 0 || latSpan > 4.5 || lonSpan > 4.5) return null;
    return quantizeLandmarkBounds(bounds);
  }, [mapViewport]);

  const viewportLandmarks = useMemo(
    () =>
      activeViewportLandmarkQuery
        ? (viewportLandmarksByKey[activeViewportLandmarkQuery.key] ?? [])
        : [],
    [activeViewportLandmarkQuery, viewportLandmarksByKey],
  );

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
      const key = landmarkCacheKey(landmark.name, landmark.latitude, landmark.longitude);
      const cached = landmarkDetailCache[key] ?? landmark;
      tryPush(cached, key);
    }

    // Supplement with tile-discovered local landmarks at closer zoom levels.
    for (const candidate of visibleLandmarkCandidates) {
      const key = landmarkCacheKey(candidate.name, candidate.latitude, candidate.longitude);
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

  const pins = useMemo(() => [
    ...landmarkPins,
    ...basePins,
    ...exploreResults.flatMap((location, index): MapPin[] =>
      place?.longitude === location.longitude && place.latitude === location.latitude ? [] : [{
        id: `explore:${index}`, title: location.name, position: [location.longitude, location.latitude],
        label: "•", color: "#375967", variant: "poi", poiSymbol: resolvePoiVisual(location.metadata?.category).symbol,
        imageUrl: online ? location.metadata?.enrichment?.imageUrl : undefined,
      }]),
  ], [landmarkPins, basePins, exploreResults, place, online]);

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

  const effectiveLegsByPairKey = useMemo(() => {
    if (travelLegsByPairKey) return travelLegsByPairKey;
    const map = new Map<string, TravelLeg>();
    for (const leg of Object.values(travelLegs)) {
      map.set(travelPairKey(leg.fromEndpoint, leg.toEndpoint), leg);
    }
    return map;
  }, [travelLegsByPairKey, travelLegs]);

  const bookedStopIds = useMemo(() => getBookedStopIdSet(snapshot.bookings), [snapshot.bookings]);

  // An overnight arrival or morning stay origin belongs to the day of the next stop.
  const inbound = useMemo(() => {
    const map = new Map<string, TravelLeg>();
    for (const leg of effectiveLegsByPairKey.values()) {
      map.set(leg.toStopId, leg);
    }
    for (const leg of Object.values(travelLegs)) {
      if (!map.has(leg.toStopId)) map.set(leg.toStopId, leg);
    }
    return map;
  }, [effectiveLegsByPairKey, travelLegs]);
  const travelCredits = Array.from(inbound.values()).flatMap((leg) => [
    ...(leg.route?.attribution ?? []),
    ...(leg.transitRoute?.attribution ?? []),
  ]);

  const lines = useMemo<MapLines>(() => {
    const features: MapLines["features"] = [];
    if (isSavedMode) {
      return { type: "FeatureCollection", features };
    }
    const legCoordinates = (leg: TravelLeg | undefined) => {
      if (!leg || leg.status !== "estimated" || leg.mode === "skip") return null;
      if (leg.mode === "transit") return leg.transitRoute?.geometry.coordinates ?? null;
      return leg.route?.geometry.coordinates ?? null;
    };
    const routedDays = mapDays.filter((slot) =>
      slot.stops.some((stop) => {
        const coords = legCoordinates(inbound.get(stop.id));
        return Boolean(coords?.some((points) => points.length >= 2));
      }),
    );
    for (const [index, slot] of routedDays.entries()) {
      for (const stop of slot.stops) {
        const coords = legCoordinates(inbound.get(stop.id));
        if (!coords) continue;
        for (const points of coords) {
          if (points.length >= 2) {
            features.push(
              line(
                points,
                dayColor(days.indexOf(slot)),
                darkMap ? "#f8f6f2" : "#ffffff",
                routeLane(points, index, routedDays.length),
              ),
            );
          }
        }
      }
    }
    return { type: "FeatureCollection", features };
  }, [isSavedMode, days, mapDays, inbound, darkMap]);

  const visibleTravelTotals = useMemo(() => {
    if (isSavedMode) return null;
    const allVisibleLegs: TravelLeg[] = [];
    for (const slot of mapDays) {
      const fromDate = travelLegsByDate?.get(slot.date);
      if (fromDate) {
        allVisibleLegs.push(...fromDate);
      } else {
        for (const stop of slot.stops) {
          const leg = inbound.get(stop.id);
          if (leg) allVisibleLegs.push(leg);
        }
      }
    }
    if (allVisibleLegs.length === 0) return null;
    const totals = summarizeTravelTotals(allVisibleLegs);
    const summary = formatTravelTotalsSummary(totals, formatTravelMinutes, formatDistanceMeters);
    if (!summary) return null;
    return { totals, summary };
  }, [isSavedMode, mapDays, travelLegsByDate, inbound]);

  const handlePhaseChange = useCallback((next: "loading" | "ready" | "failed") => {
    if (next === "failed" && useIndexStyle) {
      setFailedStyleKey(currentStyleKey);
      return;
    }
    setMapPhase(next);
  }, [useIndexStyle, currentStyleKey]);

  function mergeDetailedLocation(
    base: PinnedLocation,
    detail: PinnedLocation,
  ): PinnedLocation {
    const mergedAttribution = Array.from(
      new Set([
        ...(base.metadata?.attribution ?? []),
        ...(detail.metadata?.attribution ?? []),
      ]),
    );
    return {
      ...base,
      name: detail.name?.trim() || base.name,
      address: detail.address?.trim() || base.address,
      latitude: detail.latitude ?? base.latitude,
      longitude: detail.longitude ?? base.longitude,
      metadata: {
        ...base.metadata,
        ...detail.metadata,
        category: detail.metadata?.category ?? base.metadata?.category,
        timeZone: detail.metadata?.timeZone ?? base.metadata?.timeZone,
        source: detail.metadata?.source ?? base.metadata?.source,
        sourceId: detail.metadata?.sourceId ?? base.metadata?.sourceId,
        attribution: mergedAttribution.length ? mergedAttribution : undefined,
        enrichment: detail.metadata?.enrichment ?? base.metadata?.enrichment,
      },
    };
  }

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
    [onSilentSnapshot],
  );

  const persistStopEnrichment = useCallback(
    (stopId: string, stopLoc: NonNullable<ItineraryStop["location"]>, detail: PinnedLocation) => {
      const enrichment = detail.metadata?.enrichment;
      if (!enrichment || !canEdit) return;
      enqueueSilentPersist(async () => {
        const latest = latestSnapshotRef.current;
        const currentStop = latest.days
          .flatMap((day) => day.stops)
          .find((item) => item.id === stopId);
        if (!currentStop?.location || currentStop.location.metadata?.enrichment) return null;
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
            category: currentStop.location.metadata?.category ?? detail.metadata?.category,
            timeZone: currentStop.location.metadata?.timeZone ?? detail.metadata?.timeZone,
            source: currentStop.location.metadata?.source ?? detail.metadata?.source,
            sourceId: currentStop.location.metadata?.sourceId ?? detail.metadata?.sourceId,
            attribution: mergedAttribution.length ? mergedAttribution : undefined,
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
    [api, canEdit, enqueueSilentPersist],
  );

  const silentlyEnrichSavedPlace = useCallback(
    (savedId: string, enrichedLocation: PinnedLocation) => {
      enqueueSilentPersist(async () => {
        const latest = latestSnapshotRef.current;
        const currentSaved = (latest.savedPlaces ?? noPlaces).find((item) => item.id === savedId);
        if (!currentSaved) return null;
        const addsAddress = !currentSaved.location.address && Boolean(enrichedLocation.address);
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
    [api, enqueueSilentPersist],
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
    if (!selectedStop || place || !online || !capabilities?.placeDetails) return;
    const loc = selectedStop.location;
    if (!loc || loc.latitude == null || loc.longitude == null) return;
    const matchedSaved = findMatchingSavedPlaceForStop(selectedStop, savedPlaces);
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
          setSavedEnrichmentCache((prev) => ({ ...prev, [savedId]: enrichment }));
        }
        const merged = mergeDetailedLocation(savedLoc, detail);
        setSelectedPlace((prev) =>
          prev && prev.savedPlaceId === savedId ? { ...prev, location: merged } : prev,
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

  const drainPreloadQueue = useCallback(() => {
    const controller = preloadControllerRef.current;
    if (!controller || controller.signal.aborted) return;

    while (preloadActiveCountRef.current < 3 && preloadQueueRef.current.length > 0) {
      let bestIndex = 0;
      for (let i = 1; i < preloadQueueRef.current.length; i += 1) {
        if (preloadQueueRef.current[i]!.priority < preloadQueueRef.current[bestIndex]!.priority) {
          bestIndex = i;
        }
      }
      const task = preloadQueueRef.current.splice(bestIndex, 1)[0]!;
      preloadQueuedKeysRef.current.delete(task.key);
      if (preloadDoneKeysRef.current.has(task.key) || preloadInFlightKeysRef.current.has(task.key)) {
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
              setLandmarkDetailCache((prev) => ({ ...prev, [task.cacheKey]: merged }));
            } else {
              setLandmarkDetailCache((prev) => ({ ...prev, [task.cacheKey]: null }));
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
              silentlyEnrichSavedPlace(task.id, mergeDetailedLocation(task.location, detail));
            }
          }
        })
        .catch(() => {
          if (!controller.signal.aborted && task.kind === "landmark") {
            setLandmarkDetailCache((prev) => ({ ...prev, [task.cacheKey]: null }));
          }
        })
        .finally(() => {
          preloadInFlightKeysRef.current.delete(task.key);
          preloadActiveCountRef.current = Math.max(0, preloadActiveCountRef.current - 1);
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
  }, [api, canEdit, markDetailSettled, persistStopEnrichment, silentlyEnrichSavedPlace]);

  // Background pre-enrichment for unenriched trip stops & saved places so thumbnails
  // and circular photo map markers appear automatically without aborting sibling requests.
  useEffect(() => {
    if (!online || !capabilities?.placeDetails || !capabilities?.placeEnrichment) return;

    const pushTask = (task: (typeof preloadQueueRef.current)[number]) => {
      if (
        preloadDoneKeysRef.current.has(task.key) ||
        preloadInFlightKeysRef.current.has(task.key) ||
        preloadQueuedKeysRef.current.has(task.key)
      ) {
        return;
      }
      if (tripPreloadCountRef.current >= MAX_BACKGROUND_TRIP_ENRICHMENTS) return;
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
      if (!saved.location.metadata?.sourceId && isGenericPlaceName(name)) continue;
      pushTask({
        key: `saved:${saved.id}`,
        priority: 1,
        kind: "saved",
        id: saved.id,
        location: saved.location,
        query: saved.location.metadata?.sourceId
          ? { sourceId: saved.location.metadata.sourceId }
          : { name, latitude: saved.location.latitude, longitude: saved.location.longitude },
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
      const cacheKey = landmarkCacheKey(candidate.name, candidate.latitude, candidate.longitude);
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
          const next = keys.length >= 40 ? Object.fromEntries(keys.slice(1).map((k) => [k, prev[k]!])) : { ...prev };
          next[key] = results;
          return next;
        });
        if (results.length > 0) {
          setLandmarkDetailCache((prev) => {
            const next = { ...prev };
            let changed = false;
            for (const item of results) {
              preloadPlaceImage(item.metadata?.enrichment?.imageUrl);
              const cacheKey = landmarkCacheKey(item.name, item.latitude, item.longitude);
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
  }, [api, online, capabilities?.placeEnrichment, activeViewportLandmarkQuery, viewportLandmarksByKey]);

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

        const applyReverse = (current: PinnedLocation): PinnedLocation => {
          const baseLocation: PinnedLocation = {
            ...initialLocation,
            ...current,
            metadata: {
              ...initialLocation.metadata,
              ...current.metadata,
              enrichment:
                current.metadata?.enrichment ?? initialLocation.metadata?.enrichment,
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
              timeZone: baseLocation.metadata?.timeZone ?? match.metadata?.timeZone,
              attribution: mergedAttribution.length ? mergedAttribution : undefined,
            },
          };
        };

        const enriched = applyReverse(active.location);
        if (active.savedPlaceId) {
          setSelectedPlace((prev) =>
            prev && prev.token === token ? { ...prev, location: applyReverse(prev.location) } : prev,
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
                  location: duplicate ? duplicate.location : applyReverse(prev.location),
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
    const preloadedKey = landmarkCacheKey(location.name, location.latitude, location.longitude);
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
              metadata: { ...existing.location.metadata, enrichment: cachedSavedEnrichment },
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
              setSavedEnrichmentCache((prev) => ({ ...prev, [existing.id]: enrichment }));
            }
            const merged = mergeDetailedLocation(active.location, result);
            setSelectedPlace((prev) =>
              prev && prev.token === token ? { ...prev, location: merged } : prev,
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
              prev && prev.token === token ? { ...prev, location: merged } : prev,
            );
            silentlyEnrichSavedPlace(active.savedPlaceId, merged);
          } else {
            const duplicate = findExistingSavedPlace(
              merged,
              latestSnapshotRef.current.savedPlaces ?? noPlaces,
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
          startBackgroundReverseLookup(token, resolvedLocation, visual, isDroppedPin);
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
    if (id.startsWith("landmark:")) {
      const key = id.slice("landmark:".length);
      const cached =
        landmarkDetailCache[key] ??
        viewportLandmarks.find(
          (item) => landmarkCacheKey(item.name, item.latitude, item.longitude) === key,
        );
      if (cached) {
        selectCandidatePlace(cached, resolvePoiVisual(cached.metadata?.category), {
          fetchDetails: false,
        });
        const needsHydration =
          online &&
          capabilities?.placeDetails &&
          !hydratedLandmarkKeysRef.current.has(key) &&
          ((cached.metadata?.enrichment?.summary?.length ?? 0) < 110 || !cached.address);
        if (needsHydration) {
          hydratedLandmarkKeysRef.current.add(key);
          const token = placeTokenCounter.current;
          const detailQuery = cached.metadata?.sourceId
            ? { sourceId: cached.metadata.sourceId }
            : { name: cached.name.trim(), latitude: cached.latitude, longitude: cached.longitude };
          void request.run(
            (signal) => api.getMapPlaceDetail(detailQuery, signal),
            (result) => {
              const merged = mergeDetailedLocation(cached, result);
              setLandmarkDetailCache((prev) => ({ ...prev, [key]: merged }));
              const active = selectedPlaceRef.current;
              if (!active || active.token !== token) return;
              setSelectedPlace((prev) =>
                prev && prev.token === token ? { ...prev, location: merged } : prev,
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

  function handleAddSavedPlaceToDay(target: SavedPlace, dayDate: string, copyNotes = false) {
    if (busy || !online) return;
    const slot = days.find((item) => item.date === dayDate);
    const label = slot?.dayNumber ? `Day ${slot.dayNumber}` : formatLocalDateLong(dayDate);
    void write(
      async () =>
        (
          await api.addSavedPlaceToItinerary(latestSnapshotRef.current.trip.id, target.id, {
            expectedRevision: latestSnapshotRef.current.trip.revision,
            dayDate,
            copyNotes,
          })
        ).snapshot,
      `Added "${target.location.name}" to ${label}.`,
    ).then((success) => {
      if (success && !isSavedMode) {
        onAddedSavedPlace(dayDate);
      }
    });
  }

  function handleRemoveFromCollection(target: SavedPlace, collection: PlaceCollection) {
    if (busy || !online) return;
    void write(
      () =>
        api.updateCollection(latestSnapshotRef.current.trip.id, collection.id, {
          expectedRevision: latestSnapshotRef.current.trip.revision,
          name: collection.name,
          placeIds: collection.placeIds.filter((id) => id !== target.id),
        }),
      `Removed "${target.location.name}" from ${collection.name}.`,
    );
  }

  function handleLinkSuggestedStop(target: SavedPlace, match: PlannedPlaceMatch) {
    if (busy || !online) return;
    void write(
      async () =>
        (
          await api.updateStop(latestSnapshotRef.current.trip.id, match.stop.id, {
            expectedRevision: latestSnapshotRef.current.trip.revision,
            savedPlaceId: target.id,
          })
        ).snapshot,
      `Linked "${match.stop.title}" to ${target.location.name}.`,
    );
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

  useEffect(() => {
    if (showMapControls || (!searchEnabled && !savedPlaces.length)) return;
    function openMapSearch(event: KeyboardEvent) {
      if (event.altKey || !(event.ctrlKey || event.metaKey) || event.key.toLowerCase() !== "k" ||
          document.querySelector('[role="dialog"]')) return;
      event.preventDefault();
      if (wide) onShowMap?.();
      else setPhoneView("map");
      setFocusSearchCounter((value) => value + 1);
    }
    window.addEventListener("keydown", openMapSearch);
    return () => window.removeEventListener("keydown", openMapSearch);
  }, [showMapControls, searchEnabled, savedPlaces.length, wide, onShowMap, setPhoneView]);

  useEffect(() => {
    const tools = mapToolsRef.current;
    if (!tools || !showMapControls) return;
    function dismiss(event: PointerEvent) {
      if (!tools?.contains(event.target as Node)) tools?.removeAttribute("open");
    }
    document.addEventListener("pointerdown", dismiss);
    return () => document.removeEventListener("pointerdown", dismiss);
  }, [showMapControls, isSavedMode, locatingStop]);

  function renderDayAdd(slot: TripDaySlot, className: string) {
    return (
      <div className={className}>
        <AddStopCategoryButton
          dayLabel={formatLocalDateLong(slot.date)}
          label="Add stop"
          disabled={busy}
          onSelectChoice={onAddChoice ? (choice) => onAddChoice(slot.date, choice) : undefined}
          onSelectCategory={(category) => onAddStop(slot.date, category)}
        />
      </div>
    );
  }

  const singleSelectedSlot =
    selectedDay !== "all" && shownDays.length === 1 ? shownDays[0] ?? null : null;

  function renderDayHeaderContent(slot: TripDaySlot) {
    const dayIndex = days.indexOf(slot);
    const isCollapsed = !drag && collapsedDays.has(slot.date);
    const longDate = formatLocalDateLong(slot.date);
    const dayHeading =
      selectedDay === "all" ? longDate : `Day ${slot.dayNumber ?? dayIndex + 1}`;
    const dayLegs = travelLegsByDate?.get(slot.date) ?? [];

    return (
      <>
        <header className="plan-day-card-header">
          <div className="plan-day-heading">
            {selectedDay === "all" && slot.title && (
              <p className="plan-day-subdate tabular">{longDate}</p>
            )}
            {slot.isOutsideTripRange && (
              <span className="plan-mini-pill plan-mini-pill--sunset">Outside trip dates</span>
            )}
            <h2 id={`plan-day-heading-${slot.date}`} className="plan-day-date">
              {slot.title || dayHeading}
            </h2>
            <DayTravelSummary
              stopCount={slot.stops.length}
              legs={dayLegs}
              collapsed={isCollapsed}
              onToggle={() => toggleDayCollapsed(slot.date)}
            />
          </div>
          <div className="plan-day-header-actions">
            {canEdit && onEditDay && (
              <button
                type="button"
                className="plan-icon-btn plan-edit-day"
                aria-label={`Edit details for ${longDate}`}
                title="Edit day title and note"
                onClick={() => onEditDay(slot)}
              >
                <EditIcon size={17} />
              </button>
            )}
            {canEdit &&
              renderDayAdd(
                slot,
                `plan-day-add${selectedDay !== "all" ? " plan-day-add--selected" : ""}`,
              )}
          </div>
        </header>
        {slot.notes && <p className="plan-day-note">{slot.notes}</p>}
      </>
    );
  }

  const renderDaysContent = () => (
    <div className="plan-pane-shell" data-stop-panel>
      {(days.length > 0 || singleSelectedSlot) && (
        <div className="plan-pane-fixed-header" data-scrolled={panelScrolled || undefined}>
          <div className="plan-reading-inner plan-pane-header-inner">
            <PlanDateStrip
              days={days}
              selectedDay={selectedDay}
              scrollRef={dayStrip}
              onSelectAll={() => {
                onVisibleMapDatesChange?.();
                onSelectDay("all");
              }}
              onSelectDay={(dayDate) => onSelectDay(dayDate)}
            />
            {singleSelectedSlot && (
              <div className="plan-pane-day-summary">
                {renderDayHeaderContent(singleSelectedSlot)}
              </div>
            )}
          </div>
        </div>
      )}
      <div
        ref={panelScrollRef}
        className="plan-panel-scroll plan-reading"
        data-stop-scroll
        data-dragging={drag ? true : undefined}
        onScroll={(event) => {
          const top = event.currentTarget.scrollTop;
          onScrollTopChange?.("plan", top);
          const nextScrolled = top > 2;
          setScrollShadowState((prev) =>
            prev.key === scrollShadowKey && prev.scrolled === nextScrolled
              ? prev
              : { key: scrollShadowKey, scrolled: nextScrolled },
          );
        }}
      >
        <div className="plan-reading-inner">
      {days.length === 0 ? (
        <div className="plan-empty-card">
          <img src={iconUrl} alt="" width={40} height={40} className="empty-journal-icon" />
          <h2 className="plan-empty-title">
            {isUndatedTrip ? "No dates set yet" : "No stops yet"}
          </h2>
          <p className="muted-copy">
            {isUndatedTrip
              ? canEdit
                ? "Collect places in Saved while dates are open, or set trip dates when you are ready to plan day by day."
                : "Trip dates have not been set yet."
              : canEdit
                ? "Add your first flight, hotel, meal, or activity."
                : "No stops have been added to this trip yet."}
          </p>
          {isUndatedTrip && (
            <div className="undated-empty-actions">
              {canEdit && onSetDates && (
                <button type="button" className="btn btn-primary btn-compact" onClick={onSetDates}>
                  Set dates
                </button>
              )}
              {onGoToSaved && (
                <button
                  type="button"
                  className="btn btn-secondary btn-compact"
                  onClick={onGoToSaved}
                >
                  Go to Saved
                </button>
              )}
            </div>
          )}
          {canEdit && (
            <AddStopCategoryButton
              disabled={busy}
              onSelectChoice={onAddChoice ? (choice) => onAddChoice(defaultDay, choice) : undefined}
              onSelectCategory={(category) => onAddStop(defaultDay, category)}
            />
          )}
        </div>
      ) : (
        <div key={committedDay} className="plan-day-cards">
          {shownDays.map((slot) => {
            const dayIndex = days.indexOf(slot);
            const dayTint = dayColor(dayIndex);
            const isCollapsed = !drag && collapsedDays.has(slot.date);
            const gap = drag?.target?.day === slot.date ? drag.target.gap : undefined;
            const displayedStops = slot.stops;
            const conflicts = findDayScheduleConflicts(slot.stops);
            const dayOrigin = originsByDate?.get(slot.date) ?? null;
            const dayEvaluation = evaluateDaySchedule({
              dayDate: slot.date,
              stops: displayedStops,
              dayOrigin,
              travelLegsByKey: effectiveLegsByPairKey,
              bookedStopIds,
              tripHomeTimeZone: snapshot.trip.homeTimeZone,
            });
            const continuations = continuationsByDate.get(slot.date) ?? [];
            const topContinuations = continuations.filter((item) => item.kind !== "staying");
            const nightStays = continuations.filter((item) => item.kind === "staying");
            const resolvedOrigin = resolveDayOrigin(snapshot, slot.date);
            const firstStop = displayedStops[0];
            const originLegKey =
              dayOrigin && firstStop
                ? travelPairKey(dayOrigin.endpointKey, stopEndpointKey(firstStop.id))
                : null;
            const originLeg = originLegKey ? effectiveLegsByPairKey.get(originLegKey) : undefined;
            const originIssue = originLegKey ? dayEvaluation.issuesByLegKey.get(originLegKey) : undefined;

            const isHeaderFixed = singleSelectedSlot?.date === slot.date;

            return (
              <section
                key={slot.date}
                className="plan-day-card"
                data-drop-day={slot.date}
                data-drop-end={gap === slot.stops.length || undefined}
                aria-labelledby={`plan-day-heading-${slot.date}`}
              >
                {!isHeaderFixed && renderDayHeaderContent(slot)}

                <div
                  className="plan-day-collapse"
                  data-collapsed={isCollapsed || undefined}
                  aria-hidden={isCollapsed || undefined}
                  inert={isCollapsed || undefined}
                >
                  <div className="plan-day-collapse-inner">
                    <div className="plan-day-card-body">
                    <DayEventsTopSection
                      snapshot={snapshot}
                      dayDate={slot.date}
                      tripZone={snapshot.trip.homeTimeZone}
                      tripBookings={snapshot.bookings ?? []}
                      canEdit={canEdit}
                      onChangeOrigin={onChangeOrigin}
                      onOpenStay={onOpenStay}
                      onOpenTransport={onOpenTransport}
                      onOpenBooking={onOpenBooking}
                    />
                    {topContinuations.length > 0 && (
                      <div className="day-continuations-list">
                        {topContinuations.map((continuation) => (
                          <DayContinuationBanner
                            key={`${continuation.kind}:${continuation.stop.id}`}
                            continuation={continuation}
                            tripZone={snapshot.trip.homeTimeZone}
                            linkedBooking={bookingsByStopId.get(continuation.stop.id)?.[0]}
                            onOpenStop={(stop) => {
                              const pt = continuation.kind === "arrival" ? coordinates(stop.arrivalLocation) : coordinates(stop.location);
                              if (pt) onMapSelect(stop, pt);
                              else if (canEdit) onEditStop(stop);
                            }}
                            onOpenBooking={onOpenBooking}
                          />
                        ))}
                      </div>
                    )}

                    {firstStop && onSetTravelMode && dayOrigin && (
                      <TravelLegConnector
                        key={dayOrigin.endpointKey}
                        fromOrigin={dayOrigin}
                        fromStop={dayOrigin.sourceStop}
                        toStop={firstStop}
                        leg={originLeg}
                        scheduleIssue={originIssue}
                        conflictKept={Boolean(originIssue && keptConflicts?.has(originIssue.id))}
                        canEdit={canEdit}
                        routingAvailable={Boolean(capabilities?.routing)}
                        transitAvailable={Boolean(capabilities?.transitRouting)}
                        autoEnabled={autoTravelEnabled}
                        onSetMode={onSetTravelMode}
                        onEditStop={onEditStop}
                        onMoveStop={onMoveDayStop}
                        onKeepConflict={onKeepConflict}
                      />
                    )}
                    {displayedStops.length === 0 ? (
                      <p className="plan-day-empty">
                        {drag ? "Drop stop here" : "No stops planned for this day yet."}
                      </p>
                    ) : (
                      <ol className="plan-stop-list">
                        {displayedStops.map((stop, idx) => {
                          const fullIndex = slot.stops.indexOf(stop);
                          const schedule = formatStopSchedule(
                            stop.dayDate,
                            stop.start,
                            stop.end,
                            snapshot.trip.homeTimeZone,
                          );
                          const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
                          const isSelected = selection?.stopId === stop.id;
                          const prevStop = idx > 0 ? displayedStops[idx - 1] : undefined;
                          const nextStop = displayedStops[idx + 1];
                          const arrivalStops = topContinuations
                            .filter((item) => item.kind === "arrival")
                            .map((item) => item.stop);
                          const preceding = resolvePrecedingOriginForStop(
                            slot.date,
                            displayedStops,
                            idx,
                            arrivalStops,
                            resolvedOrigin,
                          );
                          const inboundLeg = idx === 0 && originLeg ? originLeg : preceding.fromStopId
                            ? travelLegs[preceding.fromStopId]
                            : undefined;
                          const plannedMode: RouteMode =
                            inboundLeg &&
                            inboundLeg.toStopId === stop.id &&
                            (inboundLeg.mode === "walking" ||
                              inboundLeg.mode === "cycling" ||
                              inboundLeg.mode === "driving")
                              ? inboundLeg.mode
                              : "walking";
                          const stopBookings = bookingsByStopId.get(stop.id) ?? [];
                          const primaryBookingId = stopBookings[0]?.id ?? stop.bookings[0]?.id;
                          const stopConflict = onSetTravelMode ? undefined : conflicts.get(stop.id);
                          const bookingDiscrepancy = stopBookings
                            .map((item) => findBookingTimeDiscrepancy(stop, item))
                            .find(Boolean);
                          const stayNights =
                            stop.category === "lodging" && stop.end?.date
                              ? diffIsoDays(stop.start?.date || stop.dayDate, stop.end.date)
                              : null;
                          const durationLabel = schedule.durationText ||
                            (stop.durationMinutes ? formatVisitDuration(stop.durationMinutes) : null);
                          const directions = buildDirectionsHandoff(
                            stop.location ?? stop.arrivalLocation,
                            preceding.origin ?? (idx === 0 ? dayOrigin?.location : null),
                            plannedMode,
                            directionsProvider,
                          );
                          const directionsUrl = directions?.url ?? null;
                          const directionsLabel = directions?.label ?? "Directions";
                          const nextLegKey = nextStop
                            ? travelPairKey(stopEndpointKey(stop.id), stopEndpointKey(nextStop.id))
                            : null;
                          const rawLeg = nextLegKey
                            ? effectiveLegsByPairKey.get(nextLegKey) ?? travelLegs[stop.id]
                            : undefined;
                          const matchingLeg =
                            rawLeg && nextStop && rawLeg.toStopId === nextStop.id ? rawLeg : undefined;
                          const nextLegIssue = nextLegKey
                            ? dayEvaluation.issuesByLegKey.get(nextLegKey)
                            : undefined;
                          const renderedOnConnectorFromEndpoint =
                            onSetTravelMode && prevStop
                              ? stopEndpointKey(prevStop.id)
                              : onSetTravelMode && idx === 0 && dayOrigin
                                ? dayOrigin.endpointKey
                                : null;
                          const unrenderedStopIssues = (dayEvaluation.issuesByStopId.get(stop.id) ?? []).filter(
                            (issue) =>
                              !renderedOnConnectorFromEndpoint ||
                              issue.fromEndpoint !== renderedOnConnectorFromEndpoint,
                          );
                          const hasRowConflict = Boolean(
                            stopConflict ||
                              unrenderedStopIssues.some((issue) => !keptConflicts?.has(issue.id)),
                          );
                          const stopImageUrl = resolveStopImageUrl(stop, {
                            online,
                            stopEnrichmentCache,
                            savedEnrichmentCache,
                            savedPlaces,
                          });
                          const isSavedStop = Boolean(
                            findMatchingSavedPlaceForStop(stop, savedPlaces),
                          );
                          const timeRangeText = [schedule.startText, schedule.endText]
                            .filter(Boolean)
                            .join(" - ");
                          const showDuration = Boolean(
                            durationLabel && !(stayNights !== null && stayNights > 0),
                          );
                          const showStayNights = Boolean(
                            stayNights !== null && stayNights > 0 && stop.end?.date,
                          );
                          const showDayOffset = Boolean(
                            schedule.dayOffsetBadge && !(stayNights !== null && stayNights > 0),
                          );
                          const hasEyebrow = Boolean(
                            timeRangeText ||
                              showDuration ||
                              showStayNights ||
                              showDayOffset ||
                              primaryBookingId ||
                              isSavedStop,
                          );
                          const locationLabel =
                            stop.location?.name &&
                            (stop.arrivalLocation?.name ||
                              stop.location.name !== stop.title ||
                              stop.location.address)
                              ? stop.arrivalLocation?.name
                                ? `${stop.location.name} -> ${stop.arrivalLocation.name}`
                                : stop.location.address || stop.location.name
                              : null;

                          return (
                            <Fragment key={stop.id}>
                              <li
                                id={`itinerary-stop-${stop.id}`}
                                tabIndex={-1}
                                aria-roledescription={canEdit ? "reorderable stop" : undefined}
                                data-stop-row
                                data-moving={drag?.id === stop.id || undefined}
                                data-drop-before={gap === fullIndex || undefined}
                                style={{ "--day-color": dayTint } as CSSProperties}
                                className={`plan-stop-row ${isSelected ? "plan-stop-row--selected" : ""}${
                                  hasRowConflict ? " plan-stop-row--conflict" : ""
                                }${stopImageUrl ? " plan-stop-row--has-photo" : ""}`}
                              >
                                <button
                                  type="button"
                                  className="plan-stop-main"
                                  onPointerDown={
                                    canEdit && !busy
                                      ? (event) => begin(event, stop, fullIndex)
                                      : undefined
                                  }
                                  data-movable={(canEdit && !busy) || undefined}
                                  aria-pressed={isSelected}
                                  aria-label={!mapOpen && point && usableStyle && onShowStopOnMap ? `Show ${stop.title} on map` : undefined}
                                  onClick={() => {
                                    if (!mapOpen && point && usableStyle && onShowStopOnMap) {
                                      onShowStopOnMap(stop);
                                    } else if (mapOpen && point) {
                                      setPlace(undefined);
                                      onMapSelect(stop, point);
                                      if (!wide) setPhoneView("map");
                                    } else if (canEdit) {
                                      onEditStop(stop);
                                    }
                                  }}
                                >
                                  <span
                                    className="plan-stop-pin tabular"
                                    style={point ? { backgroundColor: dayTint } : undefined}
                                  >
                                    {point ? (
                                      fullIndex + 1
                                    ) : (
                                      <CategoryIcon category={stop.category} size={13} />
                                    )}
                                  </span>
                                  <span className="plan-stop-card">
                                    <span className="plan-stop-info">
                                      {hasEyebrow && (
                                        <span className="plan-stop-top-line">
                                          {timeRangeText && (
                                            <span className="plan-stop-time tabular">
                                              {timeRangeText}
                                            </span>
                                          )}
                                          {showDuration && (
                                            <span className="plan-stop-duration tabular">
                                              {timeRangeText && (
                                                <span className="plan-stop-sep" aria-hidden="true">
                                                  ·
                                                </span>
                                              )}
                                              <span>{durationLabel}</span>
                                            </span>
                                          )}
                                          {showStayNights && stop.end?.date && (
                                            <span className="plan-mini-pill plan-mini-pill--category tabular">
                                              {stayNights}n · Out {formatLocalDatePill(stop.end.date).monthDay}
                                            </span>
                                          )}
                                          {showDayOffset && (
                                            <span className="plan-mini-pill plan-mini-pill--sunset tabular">
                                              {schedule.dayOffsetBadge}
                                            </span>
                                          )}
                                          {primaryBookingId && (
                                            <span className="plan-booked">
                                              <TicketIcon size={11} />
                                              Booked
                                            </span>
                                          )}
                                          {isSavedStop && (
                                            <span
                                              className="plan-stop-saved-dot"
                                              title="Saved place"
                                              aria-label="Saved place"
                                            >
                                              <HeartIcon size={11} filled />
                                            </span>
                                          )}
                                        </span>
                                      )}
                                      <span className="plan-stop-title-row">
                                        <strong className="plan-stop-title">{stop.title}</strong>
                                      </span>
                                      {locationLabel && (
                                        <span className="plan-stop-meta">
                                          <span>{locationLabel}</span>
                                        </span>
                                      )}
                                      {stop.notes && (
                                        <span className="plan-stop-note">
                                          <NoteIcon size={12} />
                                          <span>{stop.notes}</span>
                                        </span>
                                      )}
                                      {stopConflict && (
                                        <span className="plan-stop-conflict-inline">
                                          <AlertIcon size={12} />
                                          <span>{stopConflict.message}</span>
                                        </span>
                                      )}
                                      {unrenderedStopIssues.map((issue) => (
                                        <span key={issue.id} className="plan-stop-conflict-inline">
                                          <AlertIcon size={12} />
                                          <span>
                                            {keptConflicts?.has(issue.id)
                                              ? "Conflict kept"
                                              : issue.message}
                                          </span>
                                        </span>
                                      ))}
                                      {bookingDiscrepancy && (
                                        <span className="plan-stop-conflict-inline">
                                          <AlertIcon size={12} />
                                          <span>{bookingDiscrepancy}</span>
                                        </span>
                                      )}
                                    </span>
                                    <PlaceThumbnail
                                      src={stopImageUrl}
                                      alt={stop.title}
                                      online={online}
                                      size="md"
                                      className="plan-stop-thumb"
                                    />
                                  </span>
                                </button>

                                <div className="plan-stop-trailing">
                                  <div className="plan-stop-actions">
                                    <StopActionsMenu
                                      stop={stop}
                                      index={fullIndex}
                                      totalOnDay={slot.stops.length}
                                      busy={busy}
                                      canEdit={canEdit}
                                      directionsUrl={directionsUrl}
                                      directionsLabel={directionsLabel}
                                      linkedBookings={stopBookings}
                                      onOpenBooking={onOpenBooking ? (id) => onOpenBooking(id, stop.id) : undefined}
                                      onLocate={canEdit && (capabilities?.manualPins || capabilities?.geocoding) ? onLocate : undefined}
                                      onMoveUp={onMoveUpStop}
                                      onMoveDown={onMoveDownStop}
                                      onMoveDay={onMoveDayStop}
                                      onEdit={onEditStop}
                                      onDelete={onDeleteStop}
                                    />
                                  </div>
                                </div>
                              </li>

                              {(stopConflict ||
                                unrenderedStopIssues.some((issue) => !keptConflicts?.has(issue.id))) && (
                                <li className="plan-conflict-resolve-row">
                                  {canEdit && onSortDayByTime && (
                                    <button
                                      type="button"
                                      className="btn-link"
                                      disabled={busy}
                                      onClick={() => onSortDayByTime(slot)}
                                    >
                                      Sort day by time
                                    </button>
                                  )}
                                  {canEdit && (
                                    <button
                                      type="button"
                                      className="btn-link"
                                      disabled={busy}
                                      onClick={() => onEditStop(stop)}
                                    >
                                      Edit time
                                    </button>
                                  )}
                                  {canEdit && (
                                    <button
                                      type="button"
                                      className="btn-link"
                                      disabled={busy}
                                      onClick={() => onMoveDayStop(stop)}
                                    >
                                      Move day
                                    </button>
                                  )}
                                  {onKeepConflict &&
                                    unrenderedStopIssues
                                      .filter((issue) => !keptConflicts?.has(issue.id))
                                      .map((issue) => (
                                        <button
                                          key={issue.id}
                                          type="button"
                                          className="btn-link"
                                          onClick={() => onKeepConflict(issue.id)}
                                        >
                                          Keep conflict
                                        </button>
                                      ))}
                                </li>
                              )}

                              {nextStop && onSetTravelMode && (
                                <li className="plan-travel-row">
                                  <TravelLegConnector
                                    fromStop={stop}
                                    toStop={nextStop}
                                    leg={matchingLeg}
                                    scheduleIssue={nextLegIssue}
                                    conflictKept={Boolean(
                                      nextLegIssue && keptConflicts?.has(nextLegIssue.id),
                                    )}
                                    canEdit={canEdit}
                                    routingAvailable={Boolean(capabilities?.routing)}
                                    transitAvailable={Boolean(capabilities?.transitRouting)}
                                    autoEnabled={autoTravelEnabled}
                                    onSetMode={onSetTravelMode}
                                    onEditStop={onEditStop}
                                    onMoveStop={onMoveDayStop}
                                    onSortDayByTime={
                                      onSortDayByTime ? () => onSortDayByTime(slot) : undefined
                                    }
                                    onKeepConflict={onKeepConflict}
                                    variant="compact"
                                  />
                                </li>
                              )}
                            </Fragment>
                          );
                        })}
                      </ol>
                    )}

                    {nightStays.length > 0 && (
                      <div className="day-continuations-list day-continuations-list--stays">
                        {nightStays.map((continuation) => (
                          <DayContinuationBanner
                            key={`${continuation.kind}:${continuation.stop.id}`}
                            continuation={continuation}
                            tripZone={snapshot.trip.homeTimeZone}
                            linkedBooking={bookingsByStopId.get(continuation.stop.id)?.[0]}
                            onOpenStop={(stop) => {
                              const pt = continuation.kind === "arrival" ? coordinates(stop.arrivalLocation) : coordinates(stop.location);
                              if (pt) onMapSelect(stop, pt);
                              else if (canEdit) onEditStop(stop);
                            }}
                            onOpenBooking={onOpenBooking}
                          />
                        ))}
                      </div>
                    )}
                    </div>
                  </div>
                </div>
              </section>
            );
          })}
        </div>
      )}
      {!showMapControls && <Attribution labels={travelCredits} />}
      {shownDays.some(slot => slot.stops.length > 1) && (capabilities?.routing === false || !autoTravelEnabled) && (
        <p className="field-hint">
          {autoTravelEnabled ? "Travel estimates are unavailable." : "Automatic travel estimates are off."} Open Directions from any stop.
        </p>
      )}
      {!showMapControls && configError && (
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
      </div>
    </div>
  );

  const renderSavedPlacesContent = () => (
    <div className="plan-pane-shell">
      <div className="plan-pane-fixed-header" data-scrolled={panelScrolled || undefined}>
        <div className="plan-reading-inner">
          <div className="flex items-center justify-between gap-3">
            {canEdit ? (
              <button
                type="button"
                className="btn btn-primary btn-compact plan-panel-cta"
                onClick={() => {
                  if (wide && !mapOpen) onShowMap?.();
                  else if (!wide) setPhoneView("map");
                  setFocusSearchCounter((v) => v + 1);
                }}
              >
                <PlusIcon size={15} />
                <span>Save place</span>
              </button>
            ) : (
              <span className="plan-panel-date-summary">Saved ideas</span>
            )}
          </div>
        </div>
      </div>

      <div
        ref={panelScrollRef}
        className="plan-panel-scroll plan-reading saved-split-scroll"
        onScroll={(event) => {
          const top = event.currentTarget.scrollTop;
          onScrollTopChange?.("saved", top);
          const nextScrolled = top > 2;
          setScrollShadowState((prev) =>
            prev.key === scrollShadowKey && prev.scrolled === nextScrolled
              ? prev
              : { key: scrollShadowKey, scrolled: nextScrolled },
          );
        }}
      >
        <div className="plan-reading-inner">
      {isUndatedTrip && (
        <div className="undated-trip-banner" role="region" aria-label="Undated trip">
          <div className="undated-trip-banner-copy">
            <strong>No dates set yet</strong>
            <span>Collect ideas here, then add dates when you are ready to plan.</span>
          </div>
          {canEdit && onSetDates && (
            <button
              type="button"
              className="btn btn-primary btn-compact"
              onClick={onSetDates}
            >
              Set dates
            </button>
          )}
        </div>
      )}

      {(savedPlaces.length > 0 || collections.length > 0) && (
        <SavedFilterControls
          filter={activeSavedFilter}
          onFilterChange={setActiveSavedFilter}
          search={activeSavedSearch}
          onSearchChange={setActiveSavedSearch}
          counts={savedCounts}
          collections={collections}
          canEdit={canEdit}
          online={online}
          busy={busy}
          compact
          onCreateCollection={() => setCollectionModal({ mode: "create" })}
          onRenameCollection={(collection) => setCollectionModal({ mode: "rename", collection })}
          onDeleteCollection={(collection) =>
            setDeleting({ collection, revision: snapshot.trip.revision })
          }
        />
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
              : activeCollection
                ? `No places in "${activeCollection.name}" yet.`
                : activeSavedFilter === "unfiled"
                  ? "Every saved place belongs to a collection."
                  : activeSavedFilter === "unplanned"
                    ? "Every saved place is already in your itinerary."
                    : "No saved places match this filter."}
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
          {filteredSavedEntries.map(
            ({ place: item, plannedMatches, suggestedMatches, collections: placeCollections }) => {
              const isSelected = selectedSavedPlace?.id === item.id;
              const subtitle = formatPlaceSubtitle(item.location);
              const visual = resolvePoiVisual(item.location.metadata?.category);
              const savedImageUrl = resolveSavedPlaceImageUrl(item, {
                online,
                days,
                stopEnrichmentCache,
                savedEnrichmentCache,
              });
              const directionsUrl =
                buildDirectionsHandoff(item.location, undefined, "walking", directionsProvider)
                  ?.url ?? null;
              return (
                <li
                  key={item.id}
                  className={`saved-split-row ${isSelected ? "saved-split-row--selected" : ""}${
                    savedImageUrl ? " saved-split-row--has-photo" : ""
                  }`}
                >
                  <div className="saved-split-row-body">
                    <button
                      type="button"
                      className="saved-split-select"
                      aria-pressed={isSelected}
                      onClick={() => selectPin(`saved:${item.id}`)}
                    >
                      <PlaceThumbnail
                        src={savedImageUrl}
                        alt={item.location.name}
                        online={online}
                        size="sm"
                        showHeartBadge
                        fallback={
                          <span
                            className="saved-place-icon-badge saved-place-icon-badge--compact"
                            aria-hidden="true"
                          >
                            <PoiSymbolIcon symbol={visual.symbol} size={18} />
                          </span>
                        }
                      />
                      <span className="saved-split-copy">
                        <strong className="saved-split-title">{item.location.name}</strong>
                        <span className="saved-split-meta">{subtitle}</span>
                        {item.notes && <span className="saved-split-note">{item.notes}</span>}
                        {!activeCollection && placeCollections.length > 0 && (
                          <span className="saved-place-collection-tags">
                            {placeCollections.map((col) => (
                              <span key={col.id} className="saved-collection-tag">
                                <FolderIcon size={11} />
                                <span>{col.name}</span>
                              </span>
                            ))}
                          </span>
                        )}
                      </span>
                    </button>

                    <div className="saved-split-inline-action">
                      {plannedMatches.map((match) => (
                        <button
                          key={match.stop.id}
                          type="button"
                          className="saved-place-inline-planned tabular"
                          onClick={() => onViewStopInItinerary(match.stop)}
                        >
                          <CheckIcon size={14} />
                          <span>{formatPlannedVisitChip(match)}</span>
                        </button>
                      ))}

                      {canEdit &&
                        plannedMatches.length === 0 &&
                        suggestedMatches.slice(0, 1).map((match) => (
                          <button
                            key={match.stop.id}
                            type="button"
                            className="saved-place-suggest-pill"
                            disabled={busy || !online}
                            onClick={() => handleLinkSuggestedStop(item, match)}
                          >
                            <LinkIcon size={12} />
                            <span>Link to {formatPlannedVisitChip(match)}</span>
                          </button>
                        ))}

                      {canEdit && (
                        <SavedPlaceDayPicker
                          place={item}
                          days={days}
                          plannedMatches={plannedMatches}
                          busy={busy}
                          online={online}
                          variant="inline"
                          align="left"
                          buttonLabel={plannedMatches.length > 0 ? "Visit again" : "Add to day"}
                          onAddToDay={(target, dayDate) =>
                            handleAddSavedPlaceToDay(target, dayDate, false)
                          }
                          onRequestCustomDay={(target) => {
                            setTargetDay(days[0]?.date ?? defaultDay);
                            setCopyNoteOnAdd(false);
                            setAddingSaved(target);
                          }}
                        />
                      )}
                    </div>
                  </div>

                  <SavedPlaceActionsMenu
                    place={item}
                    plannedMatches={plannedMatches}
                    activeCollection={activeCollection}
                    directionsUrl={directionsUrl}
                    canEdit={canEdit}
                    busy={busy}
                    online={online}
                    showMapAction={!mapOpen}
                    onShowOnMap={(target) => selectPin(`saved:${target.id}`)}
                    onViewInItinerary={() => {
                      if (plannedMatches[0]) onViewStopInItinerary(plannedMatches[0].stop);
                    }}
                    onAddToDayModal={(target) => {
                      setTargetDay(days[0]?.date ?? defaultDay);
                      setCopyNoteOnAdd(false);
                      setAddingSaved(target);
                    }}
                    onManageCollections={(target) => setCollectionsForPlace(target)}
                    onRemoveFromCollection={handleRemoveFromCollection}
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
            },
          )}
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
      </div>
    </div>
  );

  const selectedStopPin = useMemo(
    () =>
      selectedStop
        ? pins.find(
            (pin) =>
              pin.id === selectedStop.id ||
              pin.id === `${selectedStop.id}:arrival` ||
              pin.occurrences?.some((occ) => occ.stopId === selectedStop.id),
          )
        : undefined,
    [selectedStop, pins],
  );
  const selectedStopSavedMatch = useMemo(
    () => (selectedStop ? findMatchingSavedPlaceForStop(selectedStop, savedPlaces) : undefined),
    [selectedStop, savedPlaces],
  );
  const selectedStopEnrichment = selectedStop
    ? (selectedStop.location?.metadata?.enrichment ??
      stopEnrichmentCache[selectedStop.id] ??
      selectedStopSavedMatch?.location.metadata?.enrichment ??
      (selectedStopSavedMatch ? savedEnrichmentCache[selectedStopSavedMatch.id] : undefined))
    : undefined;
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
  const selectedStopBookings = selectedStop ? bookingsByStopId.get(selectedStop.id) ?? [] : [];
  const selectedStopBookingId = selectedStopBookings[0]?.id ?? selectedStop?.bookings[0]?.id;
  const detourMeters = place && exploreResults.some(result => result === place ||
    (result.latitude === place.latitude && result.longitude === place.longitude))
    ? Math.min(...mapDays.flatMap(slot => slot.stops.flatMap(stop => {
        const point = coordinates(stop.location);
        return point ? [nearbyDistanceMeters(point, [place.longitude, place.latitude])] : [];
      })))
    : Infinity;
  const selectedStopDirections = useMemo(() => {
    if (!selectedStop) return null;
    const stopDay = days.find((item) => item.date === selectedStop.dayDate);
    const stopIdx = stopDay ? stopDay.stops.findIndex((item) => item.id === selectedStop.id) : -1;
    const arrivalStops = (continuationsByDate.get(selectedStop.dayDate) ?? [])
      .filter((item) => item.kind === "arrival")
      .map((item) => item.stop);
    const preceding =
      stopDay && stopIdx >= 0
        ? resolvePrecedingOriginForStop(
            stopDay.date,
            stopDay.stops,
            stopIdx,
            arrivalStops,
            resolveDayOrigin(snapshot, stopDay.date),
          )
        : { origin: null };
    const inboundLeg = inbound.get(selectedStop.id);
    const plannedMode: RouteMode =
      inboundLeg &&
      inboundLeg.toStopId === selectedStop.id &&
      (inboundLeg.mode === "walking" ||
        inboundLeg.mode === "cycling" ||
        inboundLeg.mode === "driving")
        ? inboundLeg.mode
        : "walking";
    return buildDirectionsHandoff(
      selectedStop.location ?? selectedStop.arrivalLocation,
      preceding.origin,
      plannedMode,
      directionsProvider,
    );
  }, [selectedStop, days, continuationsByDate, inbound, snapshot, directionsProvider]);
  const selectedPlaceDirections = place
    ? buildDirectionsHandoff(place, undefined, "walking", directionsProvider)
    : null;
  const savedSummaryLabel = activeCollection
    ? activeCollection.name
    : activeSavedFilter === "unfiled"
      ? "Unfiled"
      : activeSavedFilter === "planned"
        ? "Planned"
        : activeSavedFilter === "unplanned"
          ? "Unplanned"
          : activeSavedFilter.startsWith("category:")
            ? activeSavedFilter.slice("category:".length)
            : "All saved";
  function clearExplore() {
    if (!selectedSavedPlace && place && exploreResults.some(result =>
      result.longitude === place.longitude && result.latitude === place.latitude)) setPlace(undefined);
    setExploreResults([]);
  }

  function renderExplore() {
    if (!capabilities?.places) return null;
    return (
      <div className="plan-explore-panel">
        <ExplorePlaces api={api} bounds={mapControlsRef.current?.getBounds() ?? null} bias={bias}
          getBounds={() => mapControlsRef.current?.getBounds() ?? null}
          getCenter={() => mapControlsRef.current?.getCenter() ?? null}
          capabilities={capabilities} online={online} results={exploreResults} onResults={setExploreResults}
          onSelect={(location) => {
            mapToolsRef.current?.removeAttribute("open");
            choosePlace(location);
          }} />
      </div>
    );
  }

  const hasSavedMapTools = Boolean(
    (capabilities?.places && online) ||
      exploreResults.length > 0 ||
      (hasDistantEndpoints && mapPhase === "ready") ||
      configError ||
      ((!wide || !leftOpen) &&
        canEdit &&
        capabilities?.manualPins &&
        (!mapVisible || mapPhase === "failed")) ||
      (import.meta.env.DEV && useIndexStyle && mapPhase === "ready"),
  );

  function renderMapCredits() {
    if (!showMapControls || !mapCredits) return null;
    return (
      <div className="plan-map-credits" aria-label="Map attribution">
        <Attribution labels={[...(style.attribution ?? []), ...travelCredits, ...exploreResults.flatMap(result => result.metadata?.attribution ?? [])]} />
        {style.mode === "openfreemap" && (
          <details className="plan-credit-disclosure">
            <summary>Map credits</summary>
            <MapStyleCredits dark={useIndexStyle} />
          </details>
        )}
      </div>
    );
  }

  const effectiveFocusSearchToken = (focusSearchToken ?? 0) + focusSearchCounter;

  return (
    <section
      ref={stageRef}
      className="plan-stage plan-stage--island"
      data-map-open={mapOpen}
      data-panel-open={leftOpen}
      data-map-view={showMapControls}
      data-map-credits={showMapControls && Boolean(mapCredits)}
      data-wide-map-controls={wide && leftOpen && resizeDrag?.edgeCollapse !== "panel" && stageWidth - panelWidth <= 560 || undefined}
      aria-label={isSavedMode ? "Saved places map" : "Trip map planner"}
      data-resizing={resizeDrag ? "true" : undefined}
      data-edge-collapse={resizeDrag?.edgeCollapse ?? undefined}
      style={stageStyle}
    >
      {/* Full-bleed Map Layer */}
      {mapOpen && <div className="plan-map-layer" inert={!showMapControls}>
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
              capabilities?.placeEnrichment ? setVisibleLandmarkCandidates : undefined
            }
            onViewportChange={
              capabilities?.placeEnrichment ? setMapViewport : undefined
            }
            fitKey={
              isSavedMode
                ? `saved:${activeSavedFilter}:${activeSavedSearch}:${filteredSavedEntries.map((e) => e.place.id).join(",")}`
                : `${mapDayIds.join(",")}:${basePins.length > 0}`
            }
            selected={
              place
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
                            occ.stopId === selection.stopId || occ.id === selection.stopId,
                        ),
                    )?.id
                  : undefined
            }
            focus={placeFocus ?? selection}
            pinMode={pinMode || Boolean(locatingStop)}
            selectPoiInPinMode={pinMode || Boolean(locatingStop)}
            basemapAttribution={style?.attribution}
            onPin={dropPin}
            onSelect={selectPin}
            onSelectMapPoi={selectMapPoi}
            onBackgroundClick={handleMapBackgroundClick}
            onRetry={() => {
              setFailedStyleKey(null);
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

      </div>}

      {showMapControls && mapVisible && mapPhase === "ready" && (
        <div className="plan-map-tools" role="group" aria-label="Map actions">
          <button
            type="button"
            className="plan-top-pill-btn"
            aria-label="Zoom in"
            title="Zoom in"
            onClick={() => mapControlsRef.current?.zoomIn()}
          >
            <PlusIcon size={17} />
          </button>
          <button
            type="button"
            className="plan-top-pill-btn"
            aria-label="Zoom out"
            title="Zoom out"
            onClick={() => mapControlsRef.current?.zoomOut()}
          >
            <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" aria-hidden="true">
              <path d="M5 12h14" />
            </svg>
          </button>
          <div className="plan-map-tools-sep" aria-hidden="true" />
          <button
            type="button"
            className="plan-top-pill-btn plan-map-3d-btn"
            aria-label={mapCameraView.pitch >= 10 ? "Switch to 2D view" : "Switch to 3D view"}
            aria-pressed={mapCameraView.pitch >= 10}
            title="Toggle 3D view (right-click and drag to change perspective)"
            onClick={() => mapControlsRef.current?.toggle3D()}
          >
            3D
          </button>
          <button
            type="button"
            className="plan-top-pill-btn"
            aria-label="Reset map north"
            title="Reset map orientation to north"
            onClick={() => mapControlsRef.current?.resetNorth()}
          >
            <svg
              width="17"
              height="17"
              viewBox="0 0 24 24"
              fill="none"
              aria-hidden="true"
              className="plan-map-compass-icon"
              style={{ transform: `rotate(${-mapCameraView.bearing}deg)` }}
            >
              <path d="M12 3 19 21l-7-4-7 4 7-18Z" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round" />
              <path d="M12 3v14l-7 4Z" fill="currentColor" />
            </svg>
          </button>
          <div className="plan-map-tools-sep" aria-hidden="true" />
          <button
            type="button"
            className="plan-top-pill-btn"
            aria-label="Fit pins"
            title="Fit pins"
            disabled={!pins.length}
            onClick={() => mapControlsRef.current?.fitPins()}
          >
            <FitPinsIcon />
          </button>
          {canEdit && capabilities?.manualPins && !locatingStop && (
            <button
              type="button"
              className="plan-top-pill-btn"
              aria-pressed={pinMode}
              title={pinMode ? "Cancel pin" : "Drop pin"}
              aria-label={pinMode ? "Cancel pin" : "Drop pin"}
              onClick={() => setPinMode((prev) => !prev)}
            >
              {pinMode ? <CloseIcon /> : <MapPinIcon />}
            </button>
          )}
        </div>
      )}

      {mapOpen && (
      <div
        className={`plan-top-bar-slot ${wide && !leftOpen ? "plan-top-bar-slot--inset" : ""}`}
        hidden={!showMapControls}
      >
        <div className="plan-search-tools">
        {(searchEnabled || savedPlaces.length > 0) && (
          <div className="plan-top-bar">
            <LocationSearch
              api={api}
              capabilities={online ? capabilities : undefined}
              scope={resolvedScope}
              bias={bias}
              getViewportBounds={
                mapVisible && mapPhase === "ready"
                  ? () => mapControlsRef.current?.getBounds() ?? null
                  : undefined
              }
              shortcut={showMapControls}
              showPlatformShortcuts
              focusToken={effectiveFocusSearchToken || undefined}
              savedPlaces={savedPlaces}
              onSelectSaved={(id) => selectPin(`saved:${id}`)}
              onSelect={choosePlace}
              label="Search places"
            />
          </div>
        )}

        {!locatingStop && (!isSavedMode || hasSavedMapTools) && (
          <details className="plan-map-disclosure" ref={mapToolsRef} onKeyDown={(event) => {
            if (event.key !== "Escape" || !event.currentTarget.open) return;
            event.preventDefault();
            event.currentTarget.open = false;
            event.currentTarget.querySelector("summary")?.focus();
          }}>
            <summary role="button" aria-label="Map tools" title="Map tools">
              <SlidersIcon size={20} />
            </summary>
            <div className="plan-map-disclosure-content" aria-label="Map tools">
              {!isSavedMode && days.length > 1 && onVisibleMapDatesChange && (
                <fieldset className="plan-map-day-options">
                  <legend>Map days</legend>
                  <div className="plan-map-day-actions">
                    <button type="button" className="btn-link" onClick={() => onVisibleMapDatesChange(days.map(slot => slot.date))}>Show all days</button>
                    <button type="button" className="btn-link" onClick={() => onVisibleMapDatesChange()}>Follow editing day</button>
                  </div>
                  {days.map((slot, index) => (
                    <label className="plan-map-day-choice" key={slot.date}>
                      <input type="checkbox" checked={mapDayIds.includes(slot.date)}
                        disabled={mapDayIds.length === 1 && mapDayIds[0] === slot.date}
                        style={{ accentColor: dayColor(index) }}
                        onChange={(event) => onVisibleMapDatesChange(event.target.checked
                          ? [...mapDayIds, slot.date] : mapDayIds.filter(date => date !== slot.date))}
                      />
                      <span className="plan-day-badge" style={{ backgroundColor: dayColor(index) }}>{index + 1}</span>
                      {formatLocalDateLong(slot.date)}
                    </label>
                  ))}
                </fieldset>
              )}
              {capabilities?.places && online && (
                <details
                  className="plan-map-utility"
                  open={exploreOpen}
                  onToggle={(event) => setExploreOpen(event.currentTarget.open)}
                >
                  <summary>Find nearby places</summary>
                  {exploreOpen && renderExplore()}
                </details>
              )}
              {exploreResults.length > 0 && (
                <button type="button" className="btn btn-secondary btn-compact" onClick={clearExplore}>
                  Clear results
                </button>
              )}
              {hasDistantEndpoints && mapPhase === "ready" && (
                <button type="button" className="btn btn-secondary btn-compact" onClick={() => {
                  mapControlsRef.current?.fitAllPins();
                  mapToolsRef.current?.removeAttribute("open");
                }}>
                  <GlobeIcon size={16} />
                  Show full journey
                </button>
              )}
              {configError && <button type="button" className="btn btn-secondary btn-compact" onClick={retryConfig}>Retry map settings</button>}
              {(!wide || !leftOpen) && canEdit && capabilities?.manualPins && (!mapVisible || mapPhase === "failed") && (
                <button type="button" className="btn btn-secondary btn-compact"
                  onClick={() => setEdit({ point: bias ?? null, revision: snapshot.trip.revision })}>
                  Enter coordinates
                </button>
              )}
              {import.meta.env.DEV && useIndexStyle && mapPhase === "ready" && (
                <div className="plan-map-day-actions">
                  <button type="button" className="btn-link" onClick={() => mapControlsRef.current?.midtown(false)}>Midtown test camera</button>
                  <button type="button" className="btn-link" onClick={() => mapControlsRef.current?.midtown(true)}>Midtown zoom in</button>
                </div>
              )}
            </div>
          </details>
        )}
        </div>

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

      )}

      {wide && (leftOpen || !mapOpen) && (
        <aside
          id={sidePanelId}
          className="plan-panel plan-panel--left"
          aria-label={isSavedMode ? "Saved places" : "Days"}
        >
          {isSavedMode ? renderSavedPlacesContent() : renderDaysContent()}
          {mapOpen && (
            <button
              ref={collapsePanelRef}
              type="button"
              className="plan-collapse-btn"
              aria-label={isSavedMode ? "Collapse Saved places panel" : "Collapse Days panel"}
              title={isSavedMode ? "Collapse Saved places panel" : "Collapse Days panel"}
              onClick={() => changePanelVisibility(false)}
            >
              <ChevronLeftIcon size={18} />
            </button>
          )}
        </aside>
      )}

      {/* Draggable split divider */}
      {canResizePanel && (
        <div
          role="separator"
          aria-orientation="vertical"
          aria-label="Resize side panel and map"
          aria-controls={sidePanelId}
          aria-valuemin={0}
          aria-valuemax={stageWidth || panelDetents.at(-1)!.width}
          aria-valuenow={
            resizeDrag?.edgeCollapse === "panel"
              ? 0
              : (resizeDrag?.edgeCollapse === "map" && stageWidth) || (resizeDrag?.detent ?? committedDetent).width
          }
          aria-valuetext={
            resizeDrag?.edgeCollapse === "map"
              ? "Full width"
              : resizeDrag?.edgeCollapse === "panel"
                ? "Collapsed"
                : (resizeDrag?.detent ?? committedDetent).label
          }
          tabIndex={0}
          className="plan-resize-handle absolute z-[4] grid w-5 cursor-col-resize touch-none place-items-center outline-none group/divider"
          data-dragging={resizeDrag ? "true" : undefined}
          title="Drag or use arrow keys to resize · Double-click to reset"
          onPointerDown={handleResizePointerDown}
          onDoubleClick={handleResizeReset}
          onKeyDown={handleResizeKeyDown}
        >
          <span
            className="pointer-events-none grid h-11 w-3 place-items-center rounded-full border border-solid border-[var(--plan-floating-border)] bg-[var(--plan-floating-bg)] shadow-glass backdrop-blur-[var(--glass-blur)] backdrop-saturate-120 transition-[height,background-color,border-color,box-shadow] duration-200 ease-out motion-reduce:transition-none group-hover/divider:h-14 group-hover/divider:border-divider group-hover/divider:bg-surface group-focus-visible/divider:h-14 group-focus-visible/divider:border-divider group-focus-visible/divider:bg-surface group-focus-visible/divider:outline-2 group-focus-visible/divider:outline-offset-2 group-focus-visible/divider:outline-action group-data-[dragging=true]/divider:h-14 group-data-[dragging=true]/divider:border-action/25 group-data-[dragging=true]/divider:bg-surface"
            aria-hidden="true"
          >
            <span className="h-4 w-0.5 rounded-full bg-text-secondary/55 transition-[height,background-color] duration-200 ease-out motion-reduce:transition-none group-hover/divider:h-6 group-hover/divider:bg-action group-focus-visible/divider:h-6 group-focus-visible/divider:bg-action group-data-[dragging=true]/divider:h-[26px] group-data-[dragging=true]/divider:bg-action" />
          </span>
        </div>
      )}

      {wide && mapOpen && !leftOpen && (
        <button
          type="button"
          ref={expandPanelRef}
          className="plan-edge-pill plan-edge-pill--left"
          aria-label={isSavedMode ? "Expand Saved places panel" : "Expand Days panel"}
          onClick={() => changePanelVisibility(true)}
        >
          {isSavedMode ? <BookmarkIcon size={17} /> : <ListIcon size={17} />}
          <span>{isSavedMode ? "Saved places" : "List"}</span>
          <ChevronRightIcon size={16} />
        </button>
      )}

      {/* Docked Right-Edge Slider to Collapse / Expand Map (Desktop only) */}
      {wide && mapOpen && (
        <button
          ref={hideMapRef}
          type="button"
          className="plan-map-edge-toggle plan-map-edge-toggle--hide"
          aria-label="Hide map"
          title="Hide map"
          data-tooltip="Hide map"
          onClick={closeMap}
        >
          <ChevronRightIcon size={18} />
        </button>
      )}

      {wide && !mapOpen && (
        <button
          ref={showMapRef}
          type="button"
          className="plan-map-edge-toggle plan-map-edge-toggle--show"
          aria-label="Show map"
          title="Show map"
          data-tooltip="Show map"
          onClick={openMap}
        >
          <ChevronLeftIcon size={17} />
          <MapIcon size={16} />
        </button>
      )}

      {showMapControls && <div className="plan-map-footer">
        {saveToast && (
          <div className="plan-dock-toast" role="status">
            <CheckIcon size={16} />
            <span>{saveToast.message}</span>
            {saveToast.kind === "saved" && canEdit && (
              <button
                type="button"
                className="plan-dock-toast-undo"
                disabled={busy || !online}
                onClick={() => {
                  const savedItem = savedPlaces.find((item) => item.id === saveToast.savedPlaceId);
                  if (savedItem) {
                    setCollectionsForPlace(savedItem);
                    setSaveToast(null);
                  }
                }}
              >
                Add to collection
              </button>
            )}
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

        {!inspectorOpen && !saveToast && isSavedMode && filteredSavedEntries.length > 0 && (
          <div className="plan-map-summary-pill tabular" role="status">
            <BookmarkIcon size={15} />
            <span>
              {savedSummaryLabel} · {filteredSavedEntries.length}{" "}
              {filteredSavedEntries.length === 1 ? "place" : "places"}
            </span>
          </div>
        )}

        {!inspectorOpen && !saveToast && (!wide || !leftOpen) && visibleTravelTotals && (
          <div className="plan-map-summary-pill tabular" role="status">
            {visibleTravelTotals.totals.singleMode === "cycling" ? (
              <BikeIcon size={15} />
            ) : visibleTravelTotals.totals.singleMode === "driving" ? (
              <CarIcon size={15} />
            ) : visibleTravelTotals.totals.singleMode === "walking" ? (
              <WalkIcon size={15} />
            ) : (
              <ClockIcon size={15} />
            )}
            <span>{visibleTravelTotals.summary}</span>
          </div>
        )}

        {inspectorOpen && (
          <div
            className={`plan-inspector-card ${place ? "plan-inspector-card--place" : ""}`}
            role="region"
            aria-label="Selected place details"
          >
            {selectedStop && !place ? (
              <>
              {selectedStopPin?.occurrences && selectedStopPin.occurrences.length > 1 && (
                <div
                  className="mb-2 pb-2 border-b border-divider flex items-center gap-1.5 flex-wrap"
                  role="group"
                  aria-label="Scheduled visits at this place"
                >
                  <span className="text-[11px] font-semibold text-text-secondary mr-0.5 tabular">
                    {selectedStopPin.occurrences.length} visits
                  </span>
                  {selectedStopPin.occurrences.map((occ) => {
                    const isCurrent = occ.stopId === selectedStop.id;
                    return (
                      <button
                        key={occ.id}
                        type="button"
                        aria-pressed={isCurrent}
                        onClick={() => selectPin(occ.id)}
                        className={`inline-flex items-center gap-1.5 h-6 px-2 rounded-full border text-[11.5px] font-semibold tabular cursor-pointer transition-colors ${
                          isCurrent
                            ? "bg-action text-on-action border-action"
                            : "bg-surface-subtle text-text-primary border-divider hover:bg-selected"
                        }`}
                      >
                        <span
                          className="w-2 h-2 rounded-full shrink-0"
                          style={{
                            backgroundColor: occ.color,
                            boxShadow: isCurrent ? "0 0 0 1.5px rgba(255,255,255,0.85)" : undefined,
                          }}
                          aria-hidden="true"
                        />
                        <span>
                          Day {occ.dayNumber} · #{occ.stopNumber}
                          {occ.timeText ? ` · ${occ.timeText}` : ""}
                        </span>
                      </button>
                    );
                  })}
                </div>
              )}
              <div className="plan-dock-row">
                <span className="plan-dock-badge relative" data-category="default" aria-hidden="true">
                  <CategoryIcon category={selectedStop.category} size={19} />
                  {selectedStopSavedMatch && (
                    <span className="absolute -bottom-1 -right-1 grid place-items-center w-4 h-4 rounded-full bg-[#be123c] text-white border-[1.5px] border-surface">
                      <HeartIcon size={8} filled />
                    </span>
                  )}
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
                <div className="plan-dock-actions plan-dock-actions--labeled">
                  {selectedStopDirections && (
                    <a
                      href={selectedStopDirections.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="plan-dock-btn"
                      aria-label={selectedStopDirections.label}
                      title={selectedStopDirections.label}
                    >
                      <DirectionsIcon size={15} />
                      <span>{selectedStopDirections.label}</span>
                    </a>
                  )}
                  {selectedStopBookingId && onOpenBooking && (
                    <button
                      type="button"
                      className="plan-dock-btn"
                      aria-label="View ticket"
                      title="View ticket"
                      onClick={() => onOpenBooking(selectedStopBookingId, selectedStop?.id)}
                    >
                      <TicketIcon size={15} />
                      <span>Ticket</span>
                    </button>
                  )}
                  {canEdit && capabilities?.manualPins && (
                    <button
                      type="button"
                      className="plan-dock-btn"
                      aria-label="Change location"
                      title="Change location on map"
                      onClick={() => {
                        setPinMode(false);
                        onLocate(selectedStop);
                      }}
                    >
                      <MapPinIcon size={15} />
                      <span>Move pin</span>
                    </button>
                  )}
                  {canEdit && (
                    <button
                      type="button"
                      className="plan-dock-primary"
                      onClick={() => onEditStop(selectedStop)}
                    >
                      <EditIcon size={15} />
                      <span>Edit stop</span>
                    </button>
                  )}
                  {!canEdit && wide && (
                    <button
                      type="button"
                      className="plan-dock-primary"
                      onClick={() => onViewStopInItinerary(selectedStop)}
                    >
                      <span>View stop</span>
                    </button>
                  )}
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
              <PlaceEnrichmentCard
                enrichment={selectedStopEnrichment}
                placeName={selectedStop.location?.name ?? selectedStop.title}
                online={online}
                loading={Boolean(
                  online &&
                    capabilities?.placeDetails &&
                    !selectedStopEnrichment &&
                    selectedStop.location?.latitude != null &&
                    selectedStop.location?.longitude != null &&
                    (selectedStop.location.metadata?.sourceId ||
                      !isGenericPlaceName(selectedStop.location.name || selectedStop.title)) &&
                    !settledDetailIds.has(`stop:${selectedStop.id}`),
                )}
              />
              </>
            ) : place ? (
              <>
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
                  {Number.isFinite(detourMeters) && (
                    <span className="plan-inspector-sub">{formatDistanceMeters(detourMeters)} straight-line from the nearest visible stop</span>
                  )}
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
                <div className="plan-dock-actions plan-dock-actions--labeled">
                  {selectedPlaceDirections && (
                    <a
                      href={selectedPlaceDirections.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="plan-dock-btn"
                      aria-label={selectedPlaceDirections.label}
                      title={selectedPlaceDirections.label}
                    >
                      <DirectionsIcon size={15} />
                      <span>{selectedPlaceDirections.label}</span>
                    </a>
                  )}
                  {canEdit && (selectedSavedPlace || capabilities?.savedPlaces) && (
                    <button
                      type="button"
                      className="plan-dock-btn"
                      aria-label={selectedSavedPlace ? "Saved" : "Save place"}
                      title={selectedSavedPlace ? "Remove from saved places" : "Save place"}
                      aria-pressed={Boolean(selectedSavedPlace)}
                      disabled={busy || !online}
                      onClick={() =>
                        selectedSavedPlace
                          ? handleUnsavePlaceNow(selectedSavedPlace)
                          : handleSavePlaceNow()
                      }
                    >
                      {selectedSavedPlace ? (
                        <CheckIcon size={15} />
                      ) : (
                        <BookmarkIcon size={15} />
                      )}
                      <span>{selectedSavedPlace ? "Saved" : "Save"}</span>
                    </button>
                  )}
                  {canEdit && selectedSavedPlace && (
                    <button
                      type="button"
                      className="plan-dock-btn"
                      aria-label="Edit details"
                      title="Edit saved place details"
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
                      <span>Edit</span>
                    </button>
                  )}
                  {canEdit && selectedPlacePlannedMatches[0] ? (
                    <button
                      type="button"
                      className="plan-dock-primary"
                      disabled={busy}
                      onClick={() => {
                        const match = selectedPlacePlannedMatches[0]!;
                        setPlace(undefined);
                        onEditStop(match.stop);
                      }}
                    >
                      <EditIcon size={15} />
                      <span>Edit stop</span>
                    </button>
                  ) : canEdit ? (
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
                              handleAddSavedPlaceToDay(selectedSavedPlace, days[0]!.date, false);
                            } else {
                              setTargetDay(defaultDay);
                              setCopyNoteOnAdd(false);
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
                                    handleAddSavedPlaceToDay(selectedSavedPlace, slot.date, false);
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
                  ) : null}
                </div>
                <button
                  type="button"
                  className="plan-dock-close"
                  aria-label="Close details"
                  title="Close details"
                  onClick={() => {
                    request.cancel();
                    setLookingUpAddress(false);
                    setLoadingPlaceDetail(false);
                    setDayMenuPlace(null);
                    setPlace(undefined);
                  }}
                >
                  <CloseIcon size={16} />
                </button>
              </div>
              <PlaceEnrichmentCard
                enrichment={
                  place.metadata?.enrichment ??
                  (selectedSavedPlace ? savedEnrichmentCache[selectedSavedPlace.id] : undefined)
                }
                placeName={place.name}
                online={online}
                loading={
                  loadingPlaceDetail ||
                  Boolean(
                    selectedSavedPlace &&
                      online &&
                      capabilities?.placeDetails &&
                      !selectedSavedPlace.location.metadata?.enrichment &&
                      !savedEnrichmentCache[selectedSavedPlace.id] &&
                      (selectedSavedPlace.location.metadata?.sourceId ||
                        !isGenericPlaceName(selectedSavedPlace.location.name)) &&
                      !settledDetailIds.has(`saved:${selectedSavedPlace.id}`),
                  )
                }
              />
              </>
            ) : null}
          </div>
        )}
      </div>}
      {renderMapCredits()}

      {/* Mobile Overlay Sheet (< 960px) */}
      {!wide && activePhoneView === "list" && (
        <div
          className="plan-mobile-sheet"
          role="region"
          aria-label={isSavedMode ? "Saved places panel" : "Days panel"}
        >
          {isSavedMode ? renderSavedPlacesContent() : renderDaysContent()}
        </div>
      )}

      {/* Single Mobile List / Map Switch (< 960px) */}
      {!wide && (
        <div className="plan-mobile-bar-slot">
          <div
            ref={mobileBarRef}
            className="map-segments plan-mobile-bar"
            role="group"
            aria-label="Switch between list and map"
            data-indicator-ready={mobileSwitchIndicator.ready || undefined}
          >
            <span
              className="plan-mobile-bar-thumb"
              aria-hidden="true"
              data-ready={mobileSwitchIndicator.ready || undefined}
              data-animated={mobileSwitchIndicator.animated || undefined}
              style={mobileSwitchIndicator.style}
            />
            <button
              type="button"
              aria-pressed={activePhoneView === "list"}
              onClick={() => setPhoneView("list")}
            >
              <ListIcon size={18} />
              List
            </button>
            <button
              type="button"
              aria-pressed={activePhoneView === "map"}
              onClick={() => setPhoneView("map")}
            >
              <MapIcon size={18} />
              Map
            </button>
          </div>
          {!isSavedMode && activePhoneView === "list" && canEdit && shownDays.length === 1 &&
            selectedDay !== "all" && renderDayAdd(shownDays[0]!, "plan-mobile-add")}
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

      {collectionsForPlace && (
        <PlaceCollectionsModal
          api={api}
          snapshot={snapshot}
          place={collectionsForPlace}
          online={online}
          busy={busy}
          feedback={modalFeedback}
          write={write}
          onClose={() => setCollectionsForPlace(null)}
        />
      )}

      {collectionModal && (
        <CollectionEditorModal
          api={api}
          snapshot={snapshot}
          collection={collectionModal.mode === "rename" ? collectionModal.collection : undefined}
          online={online}
          busy={busy}
          feedback={modalFeedback}
          write={write}
          onClose={() => setCollectionModal(null)}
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
              const shouldCopy = copyNoteOnAdd;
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
                      copyNotes: shouldCopy,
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
                  <p className="field-hint">
                    Pick a date for this visit, or set your trip dates first.
                  </p>
                  {canEdit && onSetDates && (
                    <button
                      type="button"
                      className="btn-link"
                      onClick={() => {
                        setAddingSaved(undefined);
                        onSetDates();
                      }}
                    >
                      Set dates
                    </button>
                  )}
                </>
              )}
            </div>
            {addingSaved.notes && (
              <label className="checkbox-row">
                <input
                  type="checkbox"
                  checked={copyNoteOnAdd}
                  onChange={(event) => setCopyNoteOnAdd(event.target.checked)}
                />
                <span>Copy saved research note into this visit</span>
              </label>
            )}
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
          title={
            deleting.place
              ? "Unsave place from trip?"
              : "Delete collection?"
          }
          message={
            deleting.place
              ? `Remove "${deleting.place.location.name}" from Saved and its collections? Existing itinerary visits stay intact.`
              : `Delete "${deleting.collection?.name}"? All saved places and itinerary visits stay intact.`
          }
          confirmLabel={
            deleting.place ? "Unsave" : "Delete collection"
          }
          destructive
          busy={busy || !online}
          onCancel={() => setDeleting(undefined)}
          onConfirm={() => {
            const target = deleting;
            void write(
              () =>
                target.place
                  ? api.deleteSavedPlace(snapshot.trip.id, target.place.id, target.revision)
                  : api.deleteCollection(snapshot.trip.id, target.collection!.id, target.revision),
              target.place
                ? "Saved place removed."
                : `Deleted collection "${target.collection!.name}".`,
            ).then((success) => {
              if (success && target.place && placeSavedId === target.place.id) {
                setPlace(undefined);
              }
              if (
                success &&
                target.collection &&
                activeSavedFilter === `collection:${target.collection.id}`
              ) {
                setActiveSavedFilter("all");
              }
              setDeleting(undefined);
            });
          }}
        />
      )}
    </section>
  );
}
