import { useEffect, useId, useMemo, useRef, useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type {
  AddTripChoice,
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  PlaceCollection,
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
  formatLocalDateLong,
  type TripDaySlot,
} from "../../lib/dates";
import type { ResolvedDayOrigin } from "../../lib/dayOrigin";
import type { DayOrigin } from "../../lib/dayOrigins";
import { mapDaySlots } from "../../lib/mapDayComparison";
import { coordinates, useMapRequest, type Coordinates } from "../../lib/maps";
import {
  resolveTripSearchScope,
  type ResolvedTripSearchScope,
} from "../../lib/searchScope";
import { useTheme } from "../../lib/theme";
import {
  isUndatedEmptyTrip,
  type PhoneWorkspaceView,
} from "../../lib/tripWorkspaceNav";
import type { TravelLeg } from "../../lib/useDayTravel";
import { useSlidingIndicator } from "../../lib/useSlidingIndicator";
import {
  BikeIcon,
  BookmarkIcon,
  CarIcon,
  CheckIcon,
  ChevronLeftIcon,
  ClockIcon,
  EditIcon,
  WalkIcon,
} from "../Icons";
import { Attribution, MapStyleCredits } from "../maps/Attribution";
import { ExplorePlaces } from "../maps/ExplorePlaces";
import type {
  CameraPadding,
  MapCameraSnapshot,
  MapCanvasControls,
} from "../maps/MapCanvas";
import type { TripWrite } from "../maps/tripWrite";
import {
  btnClass,
  fieldErrorClass,
  fieldHintClass,
} from "../uiClasses";
import { AddStopCategoryButton } from "./AddStopCategoryButton";
import { createPlanMapSelection } from "./plan-workspace/createPlanMapSelection";
import { createPlanSavedPlaceActions } from "./plan-workspace/createPlanSavedPlaceActions";
import { PlanItinerary } from "./plan-workspace/PlanItinerary";
import { PlanMapInspector } from "./plan-workspace/PlanMapInspector";
import { PlanMapLayer } from "./plan-workspace/PlanMapLayer";
import { PlanMapTools } from "./plan-workspace/PlanMapTools";
import { PlanMobileSwitch } from "./plan-workspace/PlanMobileSwitch";
import { PlanPlaceDialogs } from "./plan-workspace/PlanPlaceDialogs";
import { PlanSavedPlaces } from "./plan-workspace/PlanSavedPlaces";
import { PlanSearchTools } from "./plan-workspace/PlanSearchTools";
import { PlanSplitControls } from "./plan-workspace/PlanSplitControls";
import type {
  EditPlace,
  MapPlaceSelection,
  PlaceToast,
} from "./plan-workspace/types";
import { usePlanInspectorData } from "./plan-workspace/usePlanInspectorData";
import { usePlanMapPins } from "./plan-workspace/usePlanMapPins";
import { usePlanMapStyle } from "./plan-workspace/usePlanMapStyle";
import { usePlanPaneNavigation } from "./plan-workspace/usePlanPaneNavigation";
import { usePlanPlaceEnrichment } from "./plan-workspace/usePlanPlaceEnrichment";
import { usePlanPlaceSelection } from "./plan-workspace/usePlanPlaceSelection";
import { usePlanSavedPlaces } from "./plan-workspace/usePlanSavedPlaces";
import { usePlanSplitLayout } from "./plan-workspace/usePlanSplitLayout";
import { usePlanTravel } from "./plan-workspace/usePlanTravel";
import type { SavedPlacesFilter } from "./SavedPlaceControls";
import { DayTravelSummary } from "./TravelTotalsBanner";

const planDayDateClass =
  "min-w-0 flex-1 overflow-hidden text-[1.375rem] font-[720] text-ellipsis whitespace-normal text-text-primary " +
  "tracking-[-.055em] m-0 leading-[1.2] wrap-anywhere [@container_(max-width:380px)]:text-[1.125rem]";

const editDayClass =
  "plan-edit-day inline-flex size-10.5 items-center justify-center rounded-full border border-solid border-divider " +
  "bg-transparent text-text-secondary [&:hover:not(:disabled)]:bg-surface-subtle " +
  "[&:hover:not(:disabled)]:text-text-primary disabled:cursor-not-allowed disabled:opacity-35 " +
  "[@container_(max-width:380px)]:size-10";

const planExplorePanelClass =
  "bg-surface text-text-primary overflow-auto pointer-events-auto [&_.explore-search]:flex " +
  "[&_.explore-search]:flex-wrap [&_.explore-search]:gap-1.5 [&_.explore-search_input]:flex-[1_1_100%] " +
  "plan-explore-panel p-0 max-h-none border-0 rounded-none shadow-none [&_.map-panel]:px-0 [&_.map-panel]:py-1 " +
  "[&_.map-panel]:border-0 [&_.map-panel]:bg-transparent [&_.map-panel-heading]:hidden";

const planMapCreditsClass =
  "plan-map-credits absolute z-8 [inset:auto_0_0] min-h-[var(--plan-credits-height)] flex items-center justify-center " +
  "flex-wrap gap-[0_10px] px-2.5 py-[3px] text-text-secondary bg-surface text-center text-[.75rem] " +
  "[&_.map-attribution]:[font-size:inherit] [&_.map-attribution]:m-0 [@media_(max-width:_959px)]:text-[.6875rem]";

const planCreditDisclosureClass =
  "[&>summary]:cursor-pointer [&>summary]:list-none [&>summary]:underline [&>summary::-webkit-details-marker]:hidden " +
  "[&_.map-style-credits]:absolute [&_.map-style-credits]:bottom-[calc(100%_+_6px)] [&_.map-style-credits]:right-4 " +
  "[&_.map-style-credits]:w-[max-content] [&_.map-style-credits]:max-w-[calc(100vw_-_32px)] " +
  "[&_.map-style-credits]:border [&_.map-style-credits]:border-solid [&_.map-style-credits]:border-divider " +
  "[&_.map-style-credits]:rounded-xl [&_.map-style-credits]:px-4 [&_.map-style-credits]:py-3 " +
  "[&_.map-style-credits]:bg-surface [&_.map-style-credits]:shadow-card";

const planPanelLeftClass =
  "plan-panel--left border border-solid border-[var(--plan-floating-border)] rounded-[var(--plan-panel-radius)] " +
  "bg-[var(--plan-dense-bg)] backdrop-filter-[blur(var(--glass-blur))_saturate(120%)] shadow-card overflow-visible " +
  "[.plan-stage--island[data-map-open=false]_&]:border-divider " +
  "[.plan-stage--island[data-map-open=false]_&]:bg-surface " +
  "[.plan-stage--island[data-map-open=false]_&]:backdrop-filter-none";

const planCollapseBtnClass =
  "plan-collapse-btn inline-flex h-10 w-10 flex-none items-center justify-center rounded-[50%] text-text-secondary " +
  "bg-surface border border-solid border-divider " +
  "[transition:background-color_var(--transition-fast),color_var(--transition-fast)] absolute top-10 right-[-17px] " +
  "z-9 shadow-soft [&:hover]:text-text-primary [&:hover]:bg-surface-subtle";

const planMapFooterClass =
  "plan-map-footer @container pointer-events-none absolute left-[var(--map-inset-left,12px)] z-4 flex flex-col " +
  "items-center gap-2 [transition:left_var(--transition-base),right_var(--transition-base)]";

const planDockToastClass =
  "plan-dock-toast pointer-events-auto inline-flex max-w-[min(520px,100%)] items-center gap-2.5 rounded-[14px] px-4.5 " +
  "py-[11px] text-[0.875rem] font-[520] text-white shadow-dialog bg-[#161616] " +
  "[[data-resolved-theme=dark]_&]:text-[#111111] [[data-resolved-theme=dark]_&]:bg-[#f5f5f5]";

const planDockToastUndoClass =
  "ml-2.5 px-1 py-0.5 font-[650] text-inherit underline-offset-3 bg-transparent border-0 underline " +
  "disabled:cursor-not-allowed disabled:opacity-50";

const planMapSummaryPillClass =
  "plan-map-summary-pill pointer-events-auto inline-flex min-h-10 items-center gap-2 rounded-pill px-4 py-0 " +
  "text-[0.84375rem] font-semibold text-text-primary shadow-card bg-surface border border-solid border-divider " +
  "[@media_(max-width:_959px)]:max-w-full";

export type TripMapPlaceSelections = Partial<
  Record<"plan" | "saved", MapPlaceSelection>
>;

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
  onReorderStop: (
    stop: ItineraryStop,
    targetIndex: number,
    day: string,
  ) => void;
  onMoveDayStop: (stop: ItineraryStop) => void;
  onDeleteStop: (stop: ItineraryStop) => void;
  onLocate: (stop?: ItineraryStop) => void;
  onEditLocation: (stop: ItineraryStop, location?: PinnedLocation) => void;
  onAddLocation: (location: PinnedLocation, dayDate: string) => void;
  onAddedSavedPlace: (day: string) => void;
}

function visibleStops(days: TripDaySlot[], selectedDay: string) {
  return selectedDay === "all"
    ? days
    : days.filter((day) => day.date === selectedDay);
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
  const {
    resolved: resolvedTheme,
    mapAppearance,
    directionsProvider,
  } = useTheme();
  const request = useMapRequest();
  const mapToolsRef = useRef<HTMLDetailsElement>(null);
  const mapControlsRef = useRef<MapCanvasControls | null>(null);
  const isSavedMode = panelMode === "saved";

  const {
    stageRef,
    collapsePanelRef,
    expandPanelRef,
    showMapRef,
    hideMapRef,
    leftOpen,
    stageWidth,
    resizeDrag,
    activePhoneView,
    setPhoneView,
    panelDetents,
    committedDetent,
    panelWidth,
    canResizePanel,
    changePanelVisibility,
    closeMap,
    openMap,
    handleResizeReset,
    handleResizePointerDown,
    handleResizeKeyDown,
    stageStyle,
  } = usePlanSplitLayout({
    phoneView,
    onPhoneViewChange,
    mapOpen,
    wide,
    onHideMap,
    onShowMap,
  });
  const mobileBarRef = useRef<HTMLDivElement>(null);
  const mobileSwitchIndicator = useSlidingIndicator({
    containerRef: mobileBarRef,
    activeSelector: 'button[aria-pressed="true"]',
    activeKey: activePhoneView,
    enabled: !wide,
  });
  const isUndatedTrip = isUndatedEmptyTrip(snapshot.trip, days.length);
  const dayFieldId = useId();
  const sidePanelId = useId();
  const {
    panelScrollRef,
    collapsedDays,
    drag,
    begin,
    selectedDay,
    scrollShadowKey,
    setScrollShadowState,
    panelScrolled,
    dayStrip,
    toggleDayCollapsed,
  } = usePlanPaneNavigation({
    canEdit,
    busy,
    snapshot,
    onReorderStop,
    committedDay,
    isSavedMode,
    leftOpen,
    activePhoneView,
    wide,
    savedScrollTop,
    mapOpen,
  });
  const [pinMode, setPinMode] = useState(false);
  const [saveToast, setSaveToast] = useState<PlaceToast | null>(null);

  useEffect(() => {
    if (!saveToast) return;
    const timer = window.setTimeout(() => setSaveToast(null), 6500);
    return () => window.clearTimeout(timer);
  }, [saveToast]);

  const {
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
  } = usePlanPlaceSelection({
    retainedPlaceSelections,
    snapshot,
    initialSavedPlaceId,
    selection,
    isSavedMode,
    onPlaceSelectionsChange,
  });
  const [edit, setEdit] = useState<EditPlace>();
  const [addingSaved, setAddingSaved] = useState<SavedPlace>();
  const [targetDay, setTargetDay] = useState(defaultDay);
  const [copyNoteOnAdd, setCopyNoteOnAdd] = useState(false);
  const [deleting, setDeleting] = useState<{
    place?: SavedPlace;
    collection?: PlaceCollection;
    revision: number;
  }>();
  const [collectionsForPlace, setCollectionsForPlace] =
    useState<SavedPlace | null>(null);
  const [collectionModal, setCollectionModal] = useState<
    { mode: "create" } | { mode: "rename"; collection: PlaceCollection } | null
  >(null);
  const [exploreOpen, setExploreOpen] = useState(false);
  const [exploreResults, setExploreResults] = useState<PinnedLocation[]>([]);
  const [reloadPending, setReloadPending] = useState(false);
  const [editorMessage, setEditorMessage] = useState("");
  const [focusSearchCounter, setFocusSearchCounter] = useState(0);

  const {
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
  } = usePlanMapStyle({
    config,
    mapAppearance,
    resolvedTheme,
    mapOpen,
    basemap,
    wide,
    activePhoneView,
  });
  const {
    activeSavedFilter,
    setActiveSavedFilter,
    activeSavedSearch,
    setActiveSavedSearch,
    collections,
    activeCollection,
    savedCounts,
    filteredSavedEntries,
  } = usePlanSavedPlaces({
    savedFilter,
    onSavedFilterChange,
    savedSearch,
    onSavedSearchChange,
    snapshot,
    savedPlaces,
    days,
  });
  const continuationsByDate = useMemo(
    () => buildDayContinuations(days),
    [days],
  );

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

  const shownDays = useMemo(
    () => visibleStops(days, selectedDay),
    [days, selectedDay],
  );
  const mapDays = useMemo(
    () => mapDaySlots(days, selectedDay, visibleMapDates),
    [days, selectedDay, visibleMapDates],
  );
  const mapDayIds = mapDays.map((slot) => slot.date);
  const comparing = mapDays.length > 1;

  const destination = coordinates(snapshot.trip.destination);
  const resolvedScope = useMemo(
    () =>
      providedSearchScope ??
      resolveTripSearchScope(snapshot, days, selectedDay),
    [providedSearchScope, snapshot, days, selectedDay],
  );
  const bias =
    resolvedScope.defaultArea?.center ??
    destination ??
    coordinates(savedPlaces[0]?.location);

  const selectedStop =
    isSavedMode || !selection
      ? undefined
      : days
          .flatMap((item) => item.stops)
          .find((stop) => stop.id === selection.stopId);

  const inspectorOpen = Boolean(place || selectedStop);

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

  const {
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
  } = usePlanPlaceEnrichment({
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
  });
  const { basePins, pins, defaultFitPins, hasDistantEndpoints } =
    usePlanMapPins({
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
    });
  const {
    effectiveLegsByPairKey,
    bookedStopIds,
    inbound,
    travelCredits,
    lines,
    visibleTravelTotals,
  } = usePlanTravel({
    travelLegsByPairKey,
    travelLegs,
    snapshot,
    isSavedMode,
    mapDays,
    days,
    darkMap,
    travelLegsByDate,
  });
  const {
    choosePlace,
    selectMapPoi,
    handleMapBackgroundClick,
    dropPin,
    selectPin,
  } = createPlanMapSelection({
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
  });
  const {
    handleSavePlaceNow,
    handleUnsavePlaceNow,
    handleUndoToast,
    handleAddSavedPlaceToDay,
    handleRemoveFromCollection,
    handleLinkSuggestedStop,
  } = createPlanSavedPlaceActions({
    place,
    canEdit,
    online,
    busy,
    capabilities,
    savedPlaces,
    setSelectedPlace,
    activeSelectedPlace,
    placeVisual,
    write,
    api,
    latestSnapshotRef,
    setSaveToast,
    saveToast,
    setPlace,
    days,
    isSavedMode,
    onAddedSavedPlace,
  });
  function reloadEditor() {
    if (!reload || reloadPending) return;
    setReloadPending(true);
    void reload()
      .then((latest) => {
        if (!latest) return;
        if (
          edit?.place &&
          !latest.savedPlaces?.some((item) => item.id === edit.place?.id)
        ) {
          setEditorMessage(
            "This saved place was deleted. Close the editor to return to the collection.",
          );
          return;
        }
        if (edit) setEdit({ ...edit, revision: latest.trip.revision });
        setEditorMessage(
          "Latest trip loaded. Review your draft before saving.",
        );
      })
      .finally(() => setReloadPending(false));
  }

  const modalFeedback = (
    <>
      {feedback && (
        <p className={fieldErrorClass} role="alert">
          {feedback}
        </p>
      )}
      {reload && (
        <button
          className={btnClass("secondary", { compact: true })}
          type="button"
          disabled={reloadPending}
          onClick={reloadEditor}
        >
          Reload latest and keep draft
        </button>
      )}
      {editorMessage && (
        <p className={fieldHintClass} role="status">
          {editorMessage}
        </p>
      )}
    </>
  );

  const searchEnabled = Boolean(
    online && (capabilities?.geocoding || capabilities?.autocomplete),
  );

  useEffect(() => {
    if (showMapControls || (!searchEnabled && !savedPlaces.length)) return;
    function openMapSearch(event: KeyboardEvent) {
      if (
        event.altKey ||
        !(event.ctrlKey || event.metaKey) ||
        event.key.toLowerCase() !== "k" ||
        document.querySelector('[role="dialog"]')
      )
        return;
      event.preventDefault();
      if (wide) onShowMap?.();
      else setPhoneView("map");
      setFocusSearchCounter((value) => value + 1);
    }
    window.addEventListener("keydown", openMapSearch);
    return () => window.removeEventListener("keydown", openMapSearch);
  }, [
    showMapControls,
    searchEnabled,
    savedPlaces.length,
    wide,
    onShowMap,
    setPhoneView,
  ]);

  useEffect(() => {
    const tools = mapToolsRef.current;
    if (!tools || !showMapControls) return;
    function dismiss(event: PointerEvent) {
      if (!tools?.contains(event.target as Node))
        tools?.removeAttribute("open");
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
          onSelectChoice={
            onAddChoice ? (choice) => onAddChoice(slot.date, choice) : undefined
          }
          onSelectCategory={(category) => onAddStop(slot.date, category)}
        />
      </div>
    );
  }

  const singleSelectedSlot =
    selectedDay !== "all" && shownDays.length === 1
      ? (shownDays[0] ?? null)
      : null;

  function renderDayHeaderContent(slot: TripDaySlot) {
    const dayIndex = days.indexOf(slot);
    const isCollapsed = !drag && collapsedDays.has(slot.date);
    const longDate = formatLocalDateLong(slot.date);
    const dayHeading =
      selectedDay === "all"
        ? longDate
        : `Day ${slot.dayNumber ?? dayIndex + 1}`;
    const dayLegs = travelLegsByDate?.get(slot.date) ?? [];

    return (
      <>
        <header className="plan-day-card-header flex [align-items:start] gap-3 flex-nowrap justify-between [@container_(max-width:380px)]:gap-1.5">
          <div className="min-w-0 flex-1">
            {selectedDay === "all" && slot.title && (
              <p className="mx-0 mt-0 mb-1 text-[0.8125rem] text-text-secondary tabular-nums">{longDate}</p>
            )}
            {slot.isOutsideTripRange && (
              <span className="rounded-pill px-1.5 py-px text-[0.6875rem] font-bold text-[color:var(--color-sunset-text)] bg-[var(--color-sunset-surface)]">
                Outside trip dates
              </span>
            )}
            <h2 id={`plan-day-heading-${slot.date}`} className={planDayDateClass}>
              {slot.title || dayHeading}
            </h2>
            <DayTravelSummary
              stopCount={slot.stops.length}
              legs={dayLegs}
              collapsed={isCollapsed}
              onToggle={() => toggleDayCollapsed(slot.date)}
            />
          </div>
          <div className="inline-flex items-center gap-2 [@container_(max-width:380px)]:gap-1">
            {canEdit && onEditDay && (
              <button
                type="button"
                className={editDayClass}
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
                `plan-day-add${selectedDay !== "all" ? " [@media_(max-width:_959px)]:hidden" : ""}`,
              )}
          </div>
        </header>
        {slot.notes && <p className="m-0 text-[0.9rem] leading-[1.48] wrap-anywhere whitespace-pre-wrap text-text-secondary">{slot.notes}</p>}
      </>
    );
  }

  const renderDaysContent = () => (
    <PlanItinerary
      days={days}
      singleSelectedSlot={singleSelectedSlot}
      panelScrolled={panelScrolled}
      selectedDay={selectedDay}
      dayStrip={dayStrip}
      onVisibleMapDatesChange={onVisibleMapDatesChange}
      onSelectDay={onSelectDay}
      renderDayHeaderContent={renderDayHeaderContent}
      panelScrollRef={panelScrollRef}
      drag={drag}
      onScrollTopChange={onScrollTopChange}
      setScrollShadowState={setScrollShadowState}
      scrollShadowKey={scrollShadowKey}
      isUndatedTrip={isUndatedTrip}
      canEdit={canEdit}
      onSetDates={onSetDates}
      onGoToSaved={onGoToSaved}
      busy={busy}
      onAddChoice={onAddChoice}
      defaultDay={defaultDay}
      onAddStop={onAddStop}
      committedDay={committedDay}
      shownDays={shownDays}
      collapsedDays={collapsedDays}
      originsByDate={originsByDate}
      effectiveLegsByPairKey={effectiveLegsByPairKey}
      bookedStopIds={bookedStopIds}
      snapshot={snapshot}
      continuationsByDate={continuationsByDate}
      onChangeOrigin={onChangeOrigin}
      onOpenStay={onOpenStay}
      onOpenTransport={onOpenTransport}
      onOpenBooking={onOpenBooking}
      bookingsByStopId={bookingsByStopId}
      onMapSelect={onMapSelect}
      onEditStop={onEditStop}
      onSetTravelMode={onSetTravelMode}
      keptConflicts={keptConflicts}
      capabilities={capabilities}
      autoTravelEnabled={autoTravelEnabled}
      onMoveDayStop={onMoveDayStop}
      onKeepConflict={onKeepConflict}
      selection={selection}
      travelLegs={travelLegs}
      directionsProvider={directionsProvider}
      online={online}
      stopEnrichmentCache={stopEnrichmentCache}
      savedEnrichmentCache={savedEnrichmentCache}
      savedPlaces={savedPlaces}
      begin={begin}
      mapOpen={mapOpen}
      usableStyle={usableStyle}
      onShowStopOnMap={onShowStopOnMap}
      setPlace={setPlace}
      wide={wide}
      setPhoneView={setPhoneView}
      onLocate={onLocate}
      onMoveUpStop={onMoveUpStop}
      onMoveDownStop={onMoveDownStop}
      onDeleteStop={onDeleteStop}
      onSortDayByTime={onSortDayByTime}
      showMapControls={showMapControls}
      travelCredits={travelCredits}
      configError={configError}
      retryConfig={retryConfig}
      mapVisible={mapVisible}
      mapPhase={mapPhase}
      setEdit={setEdit}
      bias={bias}
    />
  );

  const renderSavedPlacesContent = () => (
    <PlanSavedPlaces
      panelScrolled={panelScrolled}
      canEdit={canEdit}
      wide={wide}
      mapOpen={mapOpen}
      onShowMap={onShowMap}
      setPhoneView={setPhoneView}
      setFocusSearchCounter={setFocusSearchCounter}
      panelScrollRef={panelScrollRef}
      onScrollTopChange={onScrollTopChange}
      setScrollShadowState={setScrollShadowState}
      scrollShadowKey={scrollShadowKey}
      isUndatedTrip={isUndatedTrip}
      onSetDates={onSetDates}
      savedPlaces={savedPlaces}
      collections={collections}
      activeSavedFilter={activeSavedFilter}
      setActiveSavedFilter={setActiveSavedFilter}
      activeSavedSearch={activeSavedSearch}
      setActiveSavedSearch={setActiveSavedSearch}
      savedCounts={savedCounts}
      online={online}
      busy={busy}
      setCollectionModal={setCollectionModal}
      setDeleting={setDeleting}
      snapshot={snapshot}
      filteredSavedEntries={filteredSavedEntries}
      activeCollection={activeCollection}
      selectedSavedPlace={selectedSavedPlace}
      days={days}
      stopEnrichmentCache={stopEnrichmentCache}
      savedEnrichmentCache={savedEnrichmentCache}
      directionsProvider={directionsProvider}
      selectPin={selectPin}
      onViewStopInItinerary={onViewStopInItinerary}
      handleLinkSuggestedStop={handleLinkSuggestedStop}
      handleAddSavedPlaceToDay={handleAddSavedPlaceToDay}
      setTargetDay={setTargetDay}
      defaultDay={defaultDay}
      setCopyNoteOnAdd={setCopyNoteOnAdd}
      setAddingSaved={setAddingSaved}
      setCollectionsForPlace={setCollectionsForPlace}
      handleRemoveFromCollection={handleRemoveFromCollection}
      setEditorMessage={setEditorMessage}
      setEdit={setEdit}
      configError={configError}
      retryConfig={retryConfig}
      capabilities={capabilities}
      mapVisible={mapVisible}
      mapPhase={mapPhase}
      bias={bias}
    />
  );

  const {
    selectedStopPin,
    selectedStopSavedMatch,
    selectedStopEnrichment,
    mapCredits,
    inspectorCredits,
    placeCategoryLabel,
    placeCategoryGroup,
    showPlaceCategoryGroup,
    hasPlaceCategoryMeta,
    selectedPlacePlannedMatches,
    selectedPlacePlannedBadge,
    activeTargetDay,
    hasMultipleDays,
    showVisiblePlaceStatus,
    hasPlaceExtra,
    stopScheduleText,
    stopLocationSub,
    selectedStopBookingId,
    detourMeters,
    selectedStopDirections,
    selectedPlaceDirections,
  } = usePlanInspectorData({
    selectedStop,
    pins,
    savedPlaces,
    stopEnrichmentCache,
    savedEnrichmentCache,
    mapVisible,
    style,
    place,
    activePoiVisual,
    selectedSavedPlace,
    days,
    selectedDay,
    defaultDay,
    placeStatus,
    lookingUpAddress,
    bookingsByStopId,
    exploreResults,
    mapDays,
    continuationsByDate,
    snapshot,
    inbound,
    directionsProvider,
  });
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
    if (
      !selectedSavedPlace &&
      place &&
      exploreResults.some(
        (result) =>
          result.longitude === place.longitude &&
          result.latitude === place.latitude,
      )
    )
      setPlace(undefined);
    setExploreResults([]);
  }

  function renderExplore() {
    if (!capabilities?.places) return null;
    return (
      <div className={planExplorePanelClass}>
        <ExplorePlaces
          api={api}
          bounds={mapControlsRef.current?.getBounds() ?? null}
          bias={bias}
          getBounds={() => mapControlsRef.current?.getBounds() ?? null}
          getCenter={() => mapControlsRef.current?.getCenter() ?? null}
          capabilities={capabilities}
          online={online}
          results={exploreResults}
          onResults={setExploreResults}
          onSelect={(location) => {
            mapToolsRef.current?.removeAttribute("open");
            choosePlace(location);
          }}
        />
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
    if (!showMapControls || !mapCredits || !style) return null;
    return (
      <div className={planMapCreditsClass} aria-label="Map attribution">
        <Attribution
          labels={[
            ...(style.attribution ?? []),
            ...travelCredits,
            ...exploreResults.flatMap(
              (result) => result.metadata?.attribution ?? [],
            ),
          ]}
        />
        {style.mode === "openfreemap" && (
          <details className={planCreditDisclosureClass}>
            <summary>Map credits</summary>
            <MapStyleCredits dark={useIndexStyle} />
          </details>
        )}
      </div>
    );
  }

  const effectiveFocusSearchToken =
    (focusSearchToken ?? 0) + focusSearchCounter;

  return (
    <section
      ref={stageRef}
      className="plan-stage relative isolate w-full flex-1 overflow-hidden bg-surface-subtle min-h-0 plan-stage--island [&[data-resizing=true]]:select-none"
      data-map-open={mapOpen}
      data-panel-open={leftOpen}
      data-map-view={showMapControls}
      data-map-credits={showMapControls && Boolean(mapCredits)}
      data-wide-map-controls={
        (wide &&
          leftOpen &&
          resizeDrag?.edgeCollapse !== "panel" &&
          stageWidth - panelWidth <= 560) ||
        undefined
      }
      aria-label={isSavedMode ? "Saved places map" : "Trip map planner"}
      data-resizing={resizeDrag ? "true" : undefined}
      data-edge-collapse={resizeDrag?.edgeCollapse ?? undefined}
      style={stageStyle}
    >
      <PlanMapLayer
        mapOpen={mapOpen}
        showMapControls={showMapControls}
        mapVisible={mapVisible}
        retryMap={retryMap}
        styleUrl={styleUrl}
        isOpenFreeMapStyle={isOpenFreeMapStyle}
        mapAppearance={mapAppearance}
        pins={pins}
        defaultFitPins={defaultFitPins}
        lines={lines}
        resolvedScope={resolvedScope}
        destination={destination}
        initialCamera={initialCamera}
        onCameraSnapshotChange={onCameraSnapshotChange}
        cameraPadding={cameraPadding}
        isSavedMode={isSavedMode}
        wide={wide}
        mapControlsRef={mapControlsRef}
        handlePhaseChange={handlePhaseChange}
        setMapCameraView={setMapCameraView}
        capabilities={capabilities}
        setVisibleLandmarkCandidates={setVisibleLandmarkCandidates}
        setMapViewport={setMapViewport}
        activeSavedFilter={activeSavedFilter}
        activeSavedSearch={activeSavedSearch}
        filteredSavedEntries={filteredSavedEntries}
        mapDayIds={mapDayIds}
        basePins={basePins}
        place={place}
        selectedSavedPlace={selectedSavedPlace}
        selection={selection}
        placeFocus={placeFocus}
        pinMode={pinMode}
        locatingStop={locatingStop}
        style={style}
        dropPin={dropPin}
        selectPin={selectPin}
        selectMapPoi={selectMapPoi}
        handleMapBackgroundClick={handleMapBackgroundClick}
        setFailedStyleKey={setFailedStyleKey}
        setRetryMap={setRetryMap}
        configError={configError}
        config={config}
        usableStyle={usableStyle}
      />

      <PlanMapTools
        showMapControls={showMapControls}
        mapVisible={mapVisible}
        mapPhase={mapPhase}
        mapControlsRef={mapControlsRef}
        mapCameraView={mapCameraView}
        pins={pins}
        canEdit={canEdit}
        capabilities={capabilities}
        locatingStop={locatingStop}
        pinMode={pinMode}
        setPinMode={setPinMode}
      />

      <PlanSearchTools
        mapOpen={mapOpen}
        wide={wide}
        leftOpen={leftOpen}
        showMapControls={showMapControls}
        searchEnabled={searchEnabled}
        savedPlaces={savedPlaces}
        api={api}
        online={online}
        capabilities={capabilities}
        resolvedScope={resolvedScope}
        bias={bias}
        mapVisible={mapVisible}
        mapPhase={mapPhase}
        mapControlsRef={mapControlsRef}
        effectiveFocusSearchToken={effectiveFocusSearchToken}
        selectPin={selectPin}
        choosePlace={choosePlace}
        locatingStop={locatingStop}
        isSavedMode={isSavedMode}
        hasSavedMapTools={hasSavedMapTools}
        mapToolsRef={mapToolsRef}
        days={days}
        onVisibleMapDatesChange={onVisibleMapDatesChange}
        mapDayIds={mapDayIds}
        exploreOpen={exploreOpen}
        setExploreOpen={setExploreOpen}
        renderExplore={renderExplore}
        exploreResults={exploreResults}
        clearExplore={clearExplore}
        hasDistantEndpoints={hasDistantEndpoints}
        configError={configError}
        retryConfig={retryConfig}
        canEdit={canEdit}
        setEdit={setEdit}
        snapshot={snapshot}
        useIndexStyle={useIndexStyle}
        dropPin={dropPin}
        onEditLocation={onEditLocation}
        onLocate={onLocate}
        pinMode={pinMode}
        setPinMode={setPinMode}
      />

      {wide && (leftOpen || !mapOpen) && (
        <aside
          id={sidePanelId}
          className={`absolute z-5 flex flex-col min-w-0 ${planPanelLeftClass}`}
          aria-label={isSavedMode ? "Saved places" : "Days"}
        >
          {isSavedMode ? renderSavedPlacesContent() : renderDaysContent()}
          {mapOpen && (
            <button
              ref={collapsePanelRef}
              type="button"
              className={planCollapseBtnClass}
              aria-label={
                isSavedMode
                  ? "Collapse Saved places panel"
                  : "Collapse Days panel"
              }
              title={
                isSavedMode
                  ? "Collapse Saved places panel"
                  : "Collapse Days panel"
              }
              onClick={() => changePanelVisibility(false)}
            >
              <ChevronLeftIcon size={18} />
            </button>
          )}
        </aside>
      )}

      <PlanSplitControls
        canResizePanel={canResizePanel}
        sidePanelId={sidePanelId}
        stageWidth={stageWidth}
        panelDetents={panelDetents}
        resizeDrag={resizeDrag}
        committedDetent={committedDetent}
        handleResizePointerDown={handleResizePointerDown}
        handleResizeReset={handleResizeReset}
        handleResizeKeyDown={handleResizeKeyDown}
        wide={wide}
        mapOpen={mapOpen}
        leftOpen={leftOpen}
        expandPanelRef={expandPanelRef}
        isSavedMode={isSavedMode}
        changePanelVisibility={changePanelVisibility}
        hideMapRef={hideMapRef}
        closeMap={closeMap}
        showMapRef={showMapRef}
        openMap={openMap}
      />

      {showMapControls && (
        <div className={planMapFooterClass}>
          {saveToast && (
            <div className={planDockToastClass} role="status">
              <CheckIcon size={16} />
              <span>{saveToast.message}</span>
              {saveToast.kind === "saved" && canEdit && (
                <button
                  type="button"
                  className={planDockToastUndoClass}
                  disabled={busy || !online}
                  onClick={() => {
                    const savedItem = savedPlaces.find(
                      (item) => item.id === saveToast.savedPlaceId,
                    );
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
                className={planDockToastUndoClass}
                disabled={busy || !online}
                onClick={handleUndoToast}
              >
                Undo
              </button>
            </div>
          )}

          {!inspectorOpen &&
            !saveToast &&
            isSavedMode &&
            filteredSavedEntries.length > 0 && (
              <div className={`${planMapSummaryPillClass} tabular-nums`} role="status">
                <BookmarkIcon size={15} />
                <span>
                  {savedSummaryLabel} · {filteredSavedEntries.length}{" "}
                  {filteredSavedEntries.length === 1 ? "place" : "places"}
                </span>
              </div>
            )}

          {!inspectorOpen &&
            !saveToast &&
            (!wide || !leftOpen) &&
            visibleTravelTotals && (
              <div className={`${planMapSummaryPillClass} tabular-nums`} role="status">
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

          <PlanMapInspector
            inspectorOpen={inspectorOpen}
            place={place}
            selectedStop={selectedStop}
            selectedStopPin={selectedStopPin}
            selectPin={selectPin}
            selectedStopSavedMatch={selectedStopSavedMatch}
            stopScheduleText={stopScheduleText}
            stopLocationSub={stopLocationSub}
            inspectorCredits={inspectorCredits}
            selectedStopDirections={selectedStopDirections}
            selectedStopBookingId={selectedStopBookingId}
            onOpenBooking={onOpenBooking}
            canEdit={canEdit}
            capabilities={capabilities}
            setPinMode={setPinMode}
            onLocate={onLocate}
            onEditStop={onEditStop}
            wide={wide}
            onViewStopInItinerary={onViewStopInItinerary}
            onClearSelection={onClearSelection}
            selectedStopEnrichment={selectedStopEnrichment}
            online={online}
            settledDetailIds={settledDetailIds}
            placeCategoryGroup={placeCategoryGroup}
            activePoiVisual={activePoiVisual}
            showPlaceCategoryGroup={showPlaceCategoryGroup}
            placeCategoryLabel={placeCategoryLabel}
            hasPlaceCategoryMeta={hasPlaceCategoryMeta}
            lookingUpAddress={lookingUpAddress}
            selectedPlacePlannedBadge={selectedPlacePlannedBadge}
            detourMeters={detourMeters}
            selectedSavedPlace={selectedSavedPlace}
            hasPlaceExtra={hasPlaceExtra}
            showVisiblePlaceStatus={showVisiblePlaceStatus}
            placeStatus={placeStatus}
            selectedPlaceDirections={selectedPlaceDirections}
            busy={busy}
            handleUnsavePlaceNow={handleUnsavePlaceNow}
            handleSavePlaceNow={handleSavePlaceNow}
            setEditorMessage={setEditorMessage}
            setEdit={setEdit}
            snapshot={snapshot}
            selectedPlacePlannedMatches={selectedPlacePlannedMatches}
            setPlace={setPlace}
            dayPickerRef={dayPickerRef}
            hasMultipleDays={hasMultipleDays}
            dayMenuOpen={dayMenuOpen}
            setDayMenuPlace={setDayMenuPlace}
            days={days}
            handleAddSavedPlaceToDay={handleAddSavedPlaceToDay}
            setTargetDay={setTargetDay}
            defaultDay={defaultDay}
            setCopyNoteOnAdd={setCopyNoteOnAdd}
            setAddingSaved={setAddingSaved}
            request={request}
            setPlaceStatus={setPlaceStatus}
            setLookingUpAddress={setLookingUpAddress}
            onAddLocation={onAddLocation}
            activeTargetDay={activeTargetDay}
            setLoadingPlaceDetail={setLoadingPlaceDetail}
            savedEnrichmentCache={savedEnrichmentCache}
            loadingPlaceDetail={loadingPlaceDetail}
          />
        </div>
      )}
      {renderMapCredits()}

      {/* Mobile Overlay Sheet (< 960px) */}
      {!wide && activePhoneView === "list" && (
        <div
          className="absolute inset-0 z-5 flex flex-col overflow-hidden bg-surface"
          role="region"
          aria-label={isSavedMode ? "Saved places panel" : "Days panel"}
        >
          {isSavedMode ? renderSavedPlacesContent() : renderDaysContent()}
        </div>
      )}

      <PlanMobileSwitch
        wide={wide}
        mobileBarRef={mobileBarRef}
        mobileSwitchIndicator={mobileSwitchIndicator}
        activePhoneView={activePhoneView}
        setPhoneView={setPhoneView}
        isSavedMode={isSavedMode}
        canEdit={canEdit}
        shownDays={shownDays}
        selectedDay={selectedDay}
        renderDayAdd={renderDayAdd}
      />

      <PlanPlaceDialogs
        edit={edit}
        api={api}
        place={place}
        days={days}
        defaultDay={defaultDay}
        capabilities={capabilities}
        busy={busy}
        online={online}
        modalFeedback={modalFeedback}
        setEdit={setEdit}
        setEditorMessage={setEditorMessage}
        onAddLocation={onAddLocation}
        write={write}
        snapshot={snapshot}
        setPlace={setPlace}
        placeVisual={placeVisual}
        collectionsForPlace={collectionsForPlace}
        setCollectionsForPlace={setCollectionsForPlace}
        collectionModal={collectionModal}
        setCollectionModal={setCollectionModal}
        addingSaved={addingSaved}
        setAddingSaved={setAddingSaved}
        targetDay={targetDay}
        copyNoteOnAdd={copyNoteOnAdd}
        isSavedMode={isSavedMode}
        onAddedSavedPlace={onAddedSavedPlace}
        setTargetDay={setTargetDay}
        dayFieldId={dayFieldId}
        canEdit={canEdit}
        onSetDates={onSetDates}
        setCopyNoteOnAdd={setCopyNoteOnAdd}
        deleting={deleting}
        setDeleting={setDeleting}
        placeSavedId={placeSavedId}
        activeSavedFilter={activeSavedFilter}
        setActiveSavedFilter={setActiveSavedFilter}
      />
    </section>
  );
}
