import {
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type ComponentProps,
} from "react";
import type {
  DayWeather,
  PinnedLocation,
  PlaceCollection,
  SavedPlace,
  TripBooking,
} from "../../../api/types";
import { buildDayContinuations, type TripDaySlot } from "../../../lib/dates";
import { mapDaySlots } from "../../../lib/mapDayComparison";
import { coordinates, useMapRequest } from "../../../lib/maps";
import { resolveTripSearchScope } from "../../../lib/searchScope";
import { useTheme } from "../../../lib/theme";
import { isUndatedEmptyTrip } from "../../../lib/tripWorkspaceNav";
import { isWeatherTooStale } from "../../../lib/weather";
import { ExplorePlaces } from "../../maps/ExplorePlaces";
import type { CameraPadding, MapCanvasControls } from "../../maps/MapCanvas";
import { btnClass, fieldErrorClass, fieldHintClass } from "../../uiClasses";
import { PlanGapInline, PlanGapPreview, type PlanGapExplorePanel } from "../PlanGapExplore";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { createPlanMapSelection } from "./createPlanMapSelection";
import { createPlanSavedPlaceActions } from "./createPlanSavedPlaceActions";
import { planGapMap } from "./planGapMap";
import type { PlanItinerary } from "./PlanItinerary";
import type { PlanMapInspector } from "./PlanMapInspector";
import type { PlanMapLayer } from "./PlanMapLayer";
import type { PlanMapTools } from "./PlanMapTools";
import type { PlanMobileSwitch } from "./PlanMobileSwitch";
import type { PlanPlaceDialogs } from "./PlanPlaceDialogs";
import type { PlanSavedPlaces } from "./PlanSavedPlaces";
import type { PlanSearchTools } from "./PlanSearchTools";
import type { PlanSplitControls } from "./PlanSplitControls";
import { PlanDayAdd, PlanDayHeaderContent } from "./PlanWorkspacePanels";
import { planExplorePanelClass } from "./planWorkspaceClasses";
import type { EditPlace, PlaceToast } from "./types";
import { usePlanner } from "../planner/usePlanner";
import { usePlannerMap } from "../planner/usePlannerMap";
import { useGapNavigation } from "./useGapNavigation";
import { usePlanInspectorData } from "./usePlanInspectorData";
import { usePlanGapExplore } from "./usePlanGapExplore";
import { usePlanMapPins } from "./usePlanMapPins";
import { usePlanMapStyle } from "./usePlanMapStyle";
import { usePlanPaneNavigation } from "./usePlanPaneNavigation";
import { usePlanPlaceEnrichment } from "./usePlanPlaceEnrichment";
import { usePlanPlaceSelection } from "./usePlanPlaceSelection";
import { usePlanSavedPlaces } from "./usePlanSavedPlaces";
import { usePlanSplitLayout } from "./usePlanSplitLayout";
import { usePlanTravel, usePlanTravelLegs } from "./usePlanTravel";

function visibleStops(days: TripDaySlot[], selectedDay: string) {
  return selectedDay === "all"
    ? days
    : days.filter((day) => day.date === selectedDay);
}

export function usePlanWorkspaceController(props: TripPlanWorkspaceProps) {
  const {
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
    onGoToExplore,
    onScheduleGapVisit,
    gapVisitsSaved,
    onRefreshGap,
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
    onToggleBasemap,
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
    onShareDay,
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
    weather,
  } = props;

  const {
    resolved: resolvedTheme,
    mapAppearance,
    directionsProvider,
    resolvedTemperatureUnit,
  } = useTheme();
  const request = useMapRequest();
  const mapToolsRef = useRef<HTMLDetailsElement>(null);
  const mapControlsRef = useRef<MapCanvasControls | null>(null);
  const isSavedMode = panelMode === "saved";

  const splitLayout = usePlanSplitLayout({
    phoneView,
    onPhoneViewChange,
    mapOpen,
    wide,
    onHideMap,
    onShowMap,
  });
  const {
    stageRef,
    collapsePanelRef,
    expandPanelRef,
    showMapRef,
    hideMapRef,
    leftOpen,
    stageWidth,
    stageHeight,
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
    handleExpandClick,
    handleResizeKeyDown,
    stageStyle,
  } = splitLayout;

  const isUndatedTrip = isUndatedEmptyTrip(snapshot.trip, days.length);
  const dayFieldId = useId();
  const sidePanelId = useId();
  const nav = usePlanPaneNavigation({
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

  const placeSelection = usePlanPlaceSelection({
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
  const [weatherDialogDate, setWeatherDialogDate] = useState<string | null>(null);

  const validWeather = useMemo(() => {
    if (!weather || isWeatherTooStale(weather.fetchedAt)) return null;
    return weather;
  }, [weather]);

  const weatherByDate = useMemo(() => {
    const map = new Map<string, DayWeather>();
    if (!validWeather) return map;
    for (const day of validWeather.days) {
      map.set(day.date, day);
    }
    return map;
  }, [validWeather]);

  const activeWeatherDay = weatherDialogDate
    ? (weatherByDate.get(weatherDialogDate) ?? null)
    : null;

  const mapStyle = usePlanMapStyle({
    config,
    mapAppearance,
    resolvedTheme,
    mapOpen,
    basemap,
    wide,
    activePhoneView,
  });
  const savedState = usePlanSavedPlaces({
    savedFilter,
    onSavedFilterChange,
    savedSearch,
    onSavedSearchChange,
    snapshot,
    savedPlaces: placeSelection.savedPlaces,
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
    () => visibleStops(days, nav.selectedDay),
    [days, nav.selectedDay],
  );
  const directLegs = usePlanTravelLegs(travelLegsByPairKey, travelLegs);
  const gapExplore = usePlanGapExplore({
    api,
    snapshot,
    days,
    selectedDay: committedDay,
    active: !isSavedMode && !locatingStop,
    online,
    routing: Boolean(mapStyle.capabilities?.routing),
    canEdit,
    busy,
    wide,
    todayWeather: weatherByDate,
    onSnapshotChange: onSilentSnapshot,
    onSchedule: onScheduleGapVisit,
    gapVisitsSaved,
    legs: directLegs,
  });
  const planner = usePlanner(props, weatherByDate);
  const plannerDay = planner.option ? planner.draft?.day : undefined;
  const besideMap = Boolean(plannerDay && wide && mapStyle.mapVisible && stageHeight > 510);
  const plannerWidth = Math.min(752, Math.round((stageWidth || 1280) * 0.56));
  const previewDate = gapExplore.gap?.date;
  const mapDays = useMemo(
    () => plannerDay ? [plannerDay] : mapDaySlots(days, nav.selectedDay, previewDate && visibleMapDates
      ? [...visibleMapDates, previewDate]
      : visibleMapDates),
    [days, nav.selectedDay, previewDate, visibleMapDates, plannerDay],
  );
  const mapDayIds = mapDays.map((slot) => slot.date);
  const comparing = mapDays.length > 1;
  const destination = coordinates(snapshot.trip.destination);
  const resolvedScope = useMemo(
    () =>
      providedSearchScope ??
      resolveTripSearchScope(snapshot, days, nav.selectedDay),
    [providedSearchScope, snapshot, days, nav.selectedDay],
  );
  const bias =
    resolvedScope.defaultArea?.center ??
    destination ??
    coordinates(placeSelection.savedPlaces[0]?.location);

  const selectedStop =
    isSavedMode || !selection
      ? undefined
      : days
          .flatMap((item) => item.stops)
          .find((stop) => stop.id === selection.stopId);
  const inspectorOpen = !gapExplore.gap && Boolean(placeSelection.place || selectedStop);
  const gapLayoutWidth = stageWidth || 1280;
  const gapPanelWidth = Math.max(278, Math.min(420, Math.round(gapLayoutWidth * 0.26)));
  const gapItineraryWidth = Math.min(panelWidth, Math.max(312, Math.round(gapLayoutWidth * 0.32)));
  const gapPanelBesideItinerary = wide && gapExplore.expanded;

  const cameraPadding = useMemo<CameraPadding>(() => {
    if (!wide) {
      // The summary sits beside the switch on short screens and above it in portrait.
      const shortMap = stageHeight < 410;
      const bottom = gapExplore.expanded
        ? Math.max(Math.round(stageHeight * 0.55), shortMap ? 152 : 225)
        : shortMap ? 94 : 152;
      const inspectorBottom = shortMap ? 160 : 300;
      return {
        top: 76,
        bottom: inspectorOpen ? inspectorBottom : bottom,
        left: 36,
        right: 92,
      };
    }
    return {
      top: 180,
      bottom: besideMap ? 122 : inspectorOpen ? 200 : 72,
      left: besideMap ? plannerWidth + 72 : gapPanelBesideItinerary ? gapItineraryWidth + gapPanelWidth + 64 : leftOpen ? committedDetent.width + 56 : 108,
      right: 100,
    };
  }, [wide, leftOpen, committedDetent.width, inspectorOpen, stageHeight, gapExplore.expanded, gapPanelBesideItinerary, gapItineraryWidth, gapPanelWidth, besideMap, plannerWidth]);

  const enrichment = usePlanPlaceEnrichment({
    latestSnapshotRef: placeSelection.latestSnapshotRef,
    onSilentSnapshot,
    canEdit,
    api,
    selectedStop,
    place: placeSelection.place,
    online,
    capabilities: mapStyle.capabilities,
    savedPlaces: placeSelection.savedPlaces,
    selectedSavedPlace: placeSelection.selectedSavedPlace,
    setSelectedPlace: placeSelection.setSelectedPlace,
    snapshot,
    mapDays,
    days,
  });
  const pinData = usePlanMapPins({
    edit,
    isSavedMode,
    filteredSavedEntries: savedState.filteredSavedEntries,
    days,
    online,
    stopEnrichmentCache: enrichment.stopEnrichmentCache,
    savedEnrichmentCache: enrichment.savedEnrichmentCache,
    place: placeSelection.place,
    selectedSavedPlace: placeSelection.selectedSavedPlace,
    activePoiVisual: placeSelection.activePoiVisual,
    mapDays,
    comparing,
    continuationsByDate,
    savedPlaces: placeSelection.savedPlaces,
    selectedStop,
    selection,
    capabilities: mapStyle.capabilities,
    viewportLandmarks: enrichment.viewportLandmarks,
    landmarkDetailCache: enrichment.landmarkDetailCache,
    visibleLandmarkCandidates: enrichment.visibleLandmarkCandidates,
    exploreResults,
    resolvedScope,
  });
  const travel = usePlanTravel({
    effectiveLegsByPairKey: directLegs,
    travelLegs,
    snapshot,
    isSavedMode,
    mapDays,
    days,
    darkMap: mapStyle.darkMap,
    travelLegsByDate,
  });
  const plannerMap = usePlannerMap(besideMap ? planner.dialog : undefined, snapshot, props.estimatePreviewLegs, travel.lines, mapStyle.darkMap);
  const gapMap = planGapMap(gapExplore, pinData.pins, pinData.defaultFitPins, travel.lines, mapStyle.darkMap);
  const gapNavigation = useGapNavigation({
    stage: stageRef,
    reading: nav.panelScrollRef,
    state: gapExplore,
    wide,
    phoneView: activePhoneView,
    setPhoneView,
    showMap: () => {
      if (!mapStyle.usableStyle) return;
      if (!mapOpen) onShowMap?.();
      if (!basemap) onToggleBasemap?.();
    },
  });
  const refreshGap = onRefreshGap ? () => { void onRefreshGap(); } : undefined;
  const mapActions = createPlanMapSelection({
    capabilities: mapStyle.capabilities,
    online,
    setLookingUpAddress: placeSelection.setLookingUpAddress,
    request,
    api,
    selectedPlaceRef: placeSelection.selectedPlaceRef,
    setSelectedPlace: placeSelection.setSelectedPlace,
    silentlyEnrichSavedPlace: enrichment.silentlyEnrichSavedPlace,
    latestSnapshotRef: placeSelection.latestSnapshotRef,
    setPlaceStatus: placeSelection.setPlaceStatus,
    setLoadingPlaceDetail: placeSelection.setLoadingPlaceDetail,
    setDayMenuPlace: placeSelection.setDayMenuPlace,
    setSaveToast,
    wide,
    setPhoneView,
    locatingStop,
    onEditLocation,
    setPlace: placeSelection.setPlace,
    setPinMode,
    onClearSelection,
    landmarkDetailCache: enrichment.landmarkDetailCache,
    savedPlaces: placeSelection.savedPlaces,
    placeTokenCounter: placeSelection.placeTokenCounter,
    savedEnrichmentCache: enrichment.savedEnrichmentCache,
    setSavedEnrichmentCache: enrichment.setSavedEnrichmentCache,
    pinMode,
    place: placeSelection.place,
    viewportLandmarks: enrichment.viewportLandmarks,
    hydratedLandmarkKeysRef: enrichment.hydratedLandmarkKeysRef,
    setLandmarkDetailCache: enrichment.setLandmarkDetailCache,
    exploreResults,
    mapOpen,
    onShowMap,
    days,
    pins: pinData.pins,
    onMapSelect,
  });
  const savedPlaceActions = createPlanSavedPlaceActions({
    place: placeSelection.place,
    canEdit,
    online,
    busy,
    capabilities: mapStyle.capabilities,
    savedPlaces: placeSelection.savedPlaces,
    setSelectedPlace: placeSelection.setSelectedPlace,
    activeSelectedPlace: placeSelection.activeSelectedPlace,
    placeVisual: placeSelection.placeVisual,
    write,
    api,
    latestSnapshotRef: placeSelection.latestSnapshotRef,
    setSaveToast,
    saveToast,
    setPlace: placeSelection.setPlace,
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
        setEditorMessage("Latest trip loaded. Review your draft before saving.");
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
    online && (mapStyle.capabilities?.geocoding || mapStyle.capabilities?.autocomplete),
  );

  useEffect(() => {
    if (mapStyle.showMapControls || (!searchEnabled && !placeSelection.savedPlaces.length)) return;
    function openMapSearch(event: KeyboardEvent) {
      if (
        event.altKey ||
        !(event.ctrlKey || event.metaKey) ||
        event.key.toLowerCase() !== "k" ||
        document.querySelector('[role="dialog"]')
      ) {
        return;
      }
      event.preventDefault();
      if (wide) onShowMap?.();
      else setPhoneView("map");
      setFocusSearchCounter((value) => value + 1);
    }
    window.addEventListener("keydown", openMapSearch);
    return () => window.removeEventListener("keydown", openMapSearch);
  }, [
    mapStyle.showMapControls,
    searchEnabled,
    placeSelection.savedPlaces.length,
    wide,
    onShowMap,
    setPhoneView,
  ]);

  useEffect(() => {
    const tools = mapToolsRef.current;
    if (!tools || !mapStyle.showMapControls) return;
    function dismiss(event: PointerEvent) {
      if (!tools?.contains(event.target as Node)) tools?.removeAttribute("open");
    }
    document.addEventListener("pointerdown", dismiss);
    return () => document.removeEventListener("pointerdown", dismiss);
  }, [mapStyle.showMapControls, isSavedMode, locatingStop]);

  // Keep the date strip pinned, but let day details and long notes scroll on phones.
  const singleSelectedSlot =
    wide && nav.selectedDay !== "all" && shownDays.length === 1
      ? (shownDays[0] ?? null)
      : null;

  const inspectorData = usePlanInspectorData({
    selectedStop,
    pins: pinData.pins,
    savedPlaces: placeSelection.savedPlaces,
    stopEnrichmentCache: enrichment.stopEnrichmentCache,
    savedEnrichmentCache: enrichment.savedEnrichmentCache,
    mapVisible: mapStyle.mapVisible,
    style: mapStyle.style,
    place: placeSelection.place,
    activePoiVisual: placeSelection.activePoiVisual,
    selectedSavedPlace: placeSelection.selectedSavedPlace,
    days,
    selectedDay: nav.selectedDay,
    defaultDay,
    placeStatus: placeSelection.placeStatus,
    lookingUpAddress: placeSelection.lookingUpAddress,
    bookingsByStopId,
    exploreResults,
    mapDays,
    continuationsByDate,
    snapshot,
    inbound: travel.inbound,
    directionsProvider,
  });

  const savedSummaryLabel = savedState.activeCollection
    ? savedState.activeCollection.name
    : savedState.activeSavedFilter === "unfiled"
      ? "Unfiled"
      : savedState.activeSavedFilter === "planned"
        ? "Planned"
        : savedState.activeSavedFilter === "unplanned"
          ? "Unplanned"
          : savedState.activeSavedFilter.startsWith("category:")
            ? savedState.activeSavedFilter.slice("category:".length)
            : "All saved";

  function clearExplore() {
    if (
      !placeSelection.selectedSavedPlace &&
      placeSelection.place &&
      exploreResults.some(
        (result) =>
          result.longitude === placeSelection.place?.longitude &&
          result.latitude === placeSelection.place?.latitude,
      )
    ) {
      placeSelection.setPlace(undefined);
    }
    setExploreResults([]);
  }

  function renderExplore() {
    if (!mapStyle.capabilities?.places) return null;
    return (
      <div className={planExplorePanelClass}>
        <ExplorePlaces
          api={api}
          bounds={mapControlsRef.current?.getBounds() ?? null}
          bias={bias}
          getBounds={() => mapControlsRef.current?.getBounds() ?? null}
          getCenter={() => mapControlsRef.current?.getCenter() ?? null}
          capabilities={mapStyle.capabilities}
          online={online}
          results={exploreResults}
          onResults={setExploreResults}
          onSelect={(location) => {
            mapToolsRef.current?.removeAttribute("open");
            mapActions.choosePlace(location);
          }}
        />
      </div>
    );
  }

  const hasSavedMapTools = Boolean(
    (mapStyle.capabilities?.places && online) ||
      exploreResults.length > 0 ||
      (pinData.hasDistantEndpoints && mapStyle.mapPhase === "ready") ||
      configError ||
      ((!wide || !leftOpen) &&
        canEdit &&
        mapStyle.capabilities?.manualPins &&
        (!mapStyle.mapVisible || mapStyle.mapPhase === "failed")) ||
      (import.meta.env.DEV && mapStyle.useIndexStyle && mapStyle.mapPhase === "ready"),
  );

  const renderDayAdd = (slot: TripDaySlot, className: string) => (
    <PlanDayAdd
      slot={slot}
      className={className}
      busy={busy}
      onAddChoice={onAddChoice}
      onAddStop={onAddStop}
    />
  );

  const openPlanner = canEdit && !gapExplore.gap && !locatingStop && !busy && online
    ? planner.open : undefined;
  const renderDayHeaderContent = (slot: TripDaySlot) => (
    <PlanDayHeaderContent
      slot={slot}
      dayIndex={days.indexOf(slot)}
      selectedDay={nav.selectedDay}
      dayLegs={travelLegsByDate?.get(slot.date) ?? []}
      dayWeather={weatherByDate.get(slot.date) ?? null}
      destinationName={snapshot.trip.destination?.name ?? null}
      onOpenWeather={setWeatherDialogDate}
      onExplore={() => onGoToExplore?.(slot.date)}
      onPlan={slot.stops.length && openPlanner ? () => openPlanner(slot) : undefined}
      isCollapsed={!nav.drag && nav.collapsedDays.has(slot.date)}
      canEdit={canEdit}
      busy={busy}
      onToggleDayCollapsed={nav.toggleDayCollapsed}
      onEditDay={onEditDay}
      onShareDay={onShareDay}
      onAddChoice={onAddChoice}
      onAddStop={onAddStop}
    />
  );

  const itineraryProps: ComponentProps<typeof PlanItinerary> = {
    days,
    singleSelectedSlot,
    panelScrolled: nav.panelScrolled,
    selectedDay: nav.selectedDay,
    dayStrip: nav.dayStrip,
    onVisibleMapDatesChange,
    onSelectDay,
    renderDayHeaderContent,
    panelScrollRef: nav.panelScrollRef,
    drag: nav.drag,
    onScrollTopChange,
    setScrollShadowState: nav.setScrollShadowState,
    scrollShadowKey: nav.scrollShadowKey,
    isUndatedTrip,
    canEdit,
    onSetDates,
    onGoToSaved,
    busy,
    onAddChoice,
    defaultDay,
    onAddStop,
    committedDay,
    shownDays,
    collapsedDays: nav.collapsedDays,
    originsByDate,
    effectiveLegsByPairKey: travel.effectiveLegsByPairKey,
    bookedStopIds: travel.bookedStopIds,
    snapshot,
    continuationsByDate,
    onChangeOrigin,
    onOpenStay,
    onOpenTransport,
    onOpenBooking,
    bookingsByStopId,
    onMapSelect,
    onEditStop,
    onSetTravelMode,
    keptConflicts,
    capabilities: mapStyle.capabilities,
    autoTravelEnabled,
    onMoveDayStop,
    onKeepConflict,
    selection,
    travelLegs,
    directionsProvider,
    online,
    stopEnrichmentCache: enrichment.stopEnrichmentCache,
    savedEnrichmentCache: enrichment.savedEnrichmentCache,
    savedPlaces: placeSelection.savedPlaces,
    begin: nav.begin,
    mapOpen,
    usableStyle: mapStyle.usableStyle,
    onShowStopOnMap,
    setPlace: placeSelection.setPlace,
    wide,
    setPhoneView,
    onLocate,
    onMoveUpStop,
    onMoveDownStop,
    onDeleteStop,
    onSortDayByTime,
    showMapControls: mapStyle.showMapControls,
    travelCredits: travel.travelCredits,
    configError,
    retryConfig,
    mapVisible: mapStyle.mapVisible,
    mapPhase: mapStyle.mapPhase,
    setEdit,
    bias,
    weatherByDate,
    onOpenWeather: setWeatherDialogDate,
    onGoToExplore,
    onOpenExploreGap: gapNavigation.open,
    openPlanner,
    activeGap: gapExplore.gap && gapExplore.anchor ? {
      anchor: gapExplore.anchor,
      content: gapExplore.expanded && gapExplore.selected
        ? <PlanGapPreview state={gapExplore} />
        : gapExplore.expanded
          ? null
          : <PlanGapInline state={gapExplore} online={online} onExpand={gapNavigation.expand} onClose={gapNavigation.dismiss} onRefresh={refreshGap} />,
    } : undefined,
  };

  const savedPlacesProps: ComponentProps<typeof PlanSavedPlaces> = {
    panelScrolled: nav.panelScrolled,
    canEdit,
    wide,
    mapOpen,
    onShowMap,
    setPhoneView,
    setFocusSearchCounter,
    panelScrollRef: nav.panelScrollRef,
    onScrollTopChange,
    setScrollShadowState: nav.setScrollShadowState,
    scrollShadowKey: nav.scrollShadowKey,
    isUndatedTrip,
    onSetDates,
    savedPlaces: placeSelection.savedPlaces,
    collections: savedState.collections,
    activeSavedFilter: savedState.activeSavedFilter,
    setActiveSavedFilter: savedState.setActiveSavedFilter,
    activeSavedSearch: savedState.activeSavedSearch,
    setActiveSavedSearch: savedState.setActiveSavedSearch,
    savedCounts: savedState.savedCounts,
    online,
    busy,
    setCollectionModal,
    setDeleting,
    snapshot,
    filteredSavedEntries: savedState.filteredSavedEntries,
    activeCollection: savedState.activeCollection,
    selectedSavedPlace: placeSelection.selectedSavedPlace,
    days,
    stopEnrichmentCache: enrichment.stopEnrichmentCache,
    savedEnrichmentCache: enrichment.savedEnrichmentCache,
    directionsProvider,
    selectPin: mapActions.selectPin,
    onViewStopInItinerary,
    handleLinkSuggestedStop: savedPlaceActions.handleLinkSuggestedStop,
    handleAddSavedPlaceToDay: savedPlaceActions.handleAddSavedPlaceToDay,
    setTargetDay,
    defaultDay,
    setCopyNoteOnAdd,
    setAddingSaved,
    setCollectionsForPlace,
    handleRemoveFromCollection: savedPlaceActions.handleRemoveFromCollection,
    setEditorMessage,
    setEdit,
    configError,
    retryConfig,
    capabilities: mapStyle.capabilities,
    mapVisible: mapStyle.mapVisible,
    mapPhase: mapStyle.mapPhase,
    bias,
  };

  const mapLayerProps: ComponentProps<typeof PlanMapLayer> = {
    mapOpen,
    showMapControls: mapStyle.showMapControls,
    mapVisible: mapStyle.mapVisible,
    retryMap: mapStyle.retryMap,
    styleUrl: mapStyle.styleUrl,
    isOpenFreeMapStyle: mapStyle.isOpenFreeMapStyle,
    mapAppearance,
    pins: plannerMap?.pins ?? gapMap.pins,
    defaultFitPins: plannerMap?.pins ?? gapMap.fitPins,
    lines: plannerMap?.lines ?? gapMap.lines,
    gapPinId: gapMap.gapPinId,
    gapFitKey: plannerMap ? JSON.stringify([planner.option?.id, cameraPadding]) : gapMap.gapPinId ? JSON.stringify([
      gapMap.gapPinId, cameraPadding, gapExplore.expanded, wide, activePhoneView,
    ]) : undefined,
    resolvedScope,
    destination,
    initialCamera,
    onCameraSnapshotChange,
    cameraPadding,
    isSavedMode,
    wide,
    mapControlsRef,
    handlePhaseChange: mapStyle.handlePhaseChange,
    setMapCameraView: mapStyle.setMapCameraView,
    capabilities: mapStyle.capabilities,
    setVisibleLandmarkCandidates: enrichment.setVisibleLandmarkCandidates,
    setMapViewport: enrichment.setMapViewport,
    activeSavedFilter: savedState.activeSavedFilter,
    activeSavedSearch: savedState.activeSavedSearch,
    filteredSavedEntries: savedState.filteredSavedEntries,
    mapDayIds,
    basePins: pinData.basePins,
    place: placeSelection.place,
    selectedSavedPlace: placeSelection.selectedSavedPlace,
    selection,
    placeFocus: placeSelection.placeFocus,
    pinMode,
    locatingStop,
    style: mapStyle.style,
    dropPin: mapActions.dropPin,
    selectPin: mapActions.selectPin,
    selectMapPoi: mapActions.selectMapPoi,
    handleMapBackgroundClick: mapActions.handleMapBackgroundClick,
    setFailedStyleKey: mapStyle.setFailedStyleKey,
    setRetryMap: mapStyle.setRetryMap,
    configError,
    config,
    usableStyle: mapStyle.usableStyle,
  };

  const mapToolsProps: ComponentProps<typeof PlanMapTools> = {
    showMapControls: mapStyle.showMapControls,
    mapVisible: mapStyle.mapVisible,
    mapPhase: mapStyle.mapPhase,
    mapControlsRef,
    mapCameraView: mapStyle.mapCameraView,
    pins: gapMap.pins,
    canEdit,
    capabilities: mapStyle.capabilities,
    locatingStop,
    pinMode,
    setPinMode,
  };

  const searchToolsProps: ComponentProps<typeof PlanSearchTools> = {
    mapOpen,
    wide,
    leftOpen,
    showMapControls: mapStyle.showMapControls,
    searchEnabled,
    savedPlaces: placeSelection.savedPlaces,
    api,
    online,
    capabilities: mapStyle.capabilities,
    resolvedScope,
    bias,
    mapVisible: mapStyle.mapVisible,
    mapPhase: mapStyle.mapPhase,
    mapControlsRef,
    effectiveFocusSearchToken: (focusSearchToken ?? 0) + focusSearchCounter,
    selectPin: mapActions.selectPin,
    choosePlace: mapActions.choosePlace,
    locatingStop,
    isSavedMode,
    hasSavedMapTools,
    mapToolsRef,
    days,
    onVisibleMapDatesChange,
    mapDayIds,
    exploreOpen,
    setExploreOpen,
    renderExplore,
    exploreResults,
    clearExplore,
    hasDistantEndpoints: pinData.hasDistantEndpoints,
    configError,
    retryConfig,
    canEdit,
    setEdit,
    snapshot,
    useIndexStyle: mapStyle.useIndexStyle,
    dropPin: mapActions.dropPin,
    onEditLocation,
    onLocate,
    pinMode,
    setPinMode,
  };

  const splitControlsProps: ComponentProps<typeof PlanSplitControls> = {
    canResizePanel,
    sidePanelId,
    stageWidth,
    panelDetents,
    resizeDrag,
    committedDetent,
    handleResizePointerDown,
    handleResizeReset,
    handleResizeKeyDown,
    wide,
    mapOpen,
    leftOpen,
    expandPanelRef,
    isSavedMode,
    handleExpandClick,
    hideMapRef,
    closeMap,
    showMapRef,
    openMap,
  };

  const inspectorProps: ComponentProps<typeof PlanMapInspector> = {
    inspectorOpen,
    place: placeSelection.place,
    selectedStop,
    selectedStopPin: inspectorData.selectedStopPin,
    selectPin: mapActions.selectPin,
    selectedStopSavedMatch: inspectorData.selectedStopSavedMatch,
    stopScheduleText: inspectorData.stopScheduleText,
    stopLocationSub: inspectorData.stopLocationSub,
    inspectorCredits: inspectorData.inspectorCredits,
    selectedStopDirections: inspectorData.selectedStopDirections,
    selectedStopBookingId: inspectorData.selectedStopBookingId,
    onOpenBooking,
    canEdit,
    capabilities: mapStyle.capabilities,
    setPinMode,
    onLocate,
    onEditStop,
    wide,
    onViewStopInItinerary,
    onClearSelection,
    selectedStopEnrichment: inspectorData.selectedStopEnrichment,
    online,
    settledDetailIds: enrichment.settledDetailIds,
    placeCategoryGroup: inspectorData.placeCategoryGroup,
    activePoiVisual: placeSelection.activePoiVisual,
    showPlaceCategoryGroup: inspectorData.showPlaceCategoryGroup,
    placeCategoryLabel: inspectorData.placeCategoryLabel,
    hasPlaceCategoryMeta: inspectorData.hasPlaceCategoryMeta,
    lookingUpAddress: placeSelection.lookingUpAddress,
    selectedPlacePlannedBadge: inspectorData.selectedPlacePlannedBadge,
    detourMeters: inspectorData.detourMeters,
    selectedSavedPlace: placeSelection.selectedSavedPlace,
    hasPlaceExtra: inspectorData.hasPlaceExtra,
    showVisiblePlaceStatus: inspectorData.showVisiblePlaceStatus,
    placeStatus: placeSelection.placeStatus,
    selectedPlaceDirections: inspectorData.selectedPlaceDirections,
    busy,
    handleUnsavePlaceNow: savedPlaceActions.handleUnsavePlaceNow,
    handleSavePlaceNow: savedPlaceActions.handleSavePlaceNow,
    setEditorMessage,
    setEdit,
    snapshot,
    selectedPlacePlannedMatches: inspectorData.selectedPlacePlannedMatches,
    setPlace: placeSelection.setPlace,
    dayPickerRef: placeSelection.dayPickerRef,
    hasMultipleDays: inspectorData.hasMultipleDays,
    dayMenuOpen: placeSelection.dayMenuOpen,
    setDayMenuPlace: placeSelection.setDayMenuPlace,
    days,
    handleAddSavedPlaceToDay: savedPlaceActions.handleAddSavedPlaceToDay,
    setTargetDay,
    defaultDay,
    setCopyNoteOnAdd,
    setAddingSaved,
    request,
    setPlaceStatus: placeSelection.setPlaceStatus,
    setLookingUpAddress: placeSelection.setLookingUpAddress,
    onAddLocation,
    activeTargetDay: inspectorData.activeTargetDay,
    setLoadingPlaceDetail: placeSelection.setLoadingPlaceDetail,
    savedEnrichmentCache: enrichment.savedEnrichmentCache,
    loadingPlaceDetail: placeSelection.loadingPlaceDetail,
  };

  const mobileSwitchProps: ComponentProps<typeof PlanMobileSwitch> = {
    wide,
    activePhoneView,
    setPhoneView,
    isSavedMode,
    canEdit,
    shownDays,
    selectedDay: nav.selectedDay,
    renderDayAdd,
  };

  const dialogsProps: ComponentProps<typeof PlanPlaceDialogs> = {
    edit,
    api,
    place: placeSelection.place,
    days,
    defaultDay,
    capabilities: mapStyle.capabilities,
    busy,
    online,
    modalFeedback,
    setEdit,
    setEditorMessage,
    onAddLocation,
    write,
    snapshot,
    setPlace: placeSelection.setPlace,
    placeVisual: placeSelection.placeVisual,
    collectionsForPlace,
    setCollectionsForPlace,
    collectionModal,
    setCollectionModal,
    addingSaved,
    setAddingSaved,
    targetDay,
    copyNoteOnAdd,
    isSavedMode,
    onAddedSavedPlace,
    setTargetDay,
    dayFieldId,
    canEdit,
    onSetDates,
    setCopyNoteOnAdd,
    deleting,
    setDeleting,
    placeSavedId: placeSelection.placeSavedId,
    activeSavedFilter: savedState.activeSavedFilter,
    setActiveSavedFilter: savedState.setActiveSavedFilter,
  };

  return {
    isSavedMode,
    wide,
    leftOpen,
    mapOpen,
    sidePanelId,
    collapsePanelRef,
    activePhoneView,
    changePanelVisibility: (open: boolean) => {
      if (!open && gapExplore.gap) gapNavigation.dismiss();
      changePanelVisibility(open);
    },
    plannerDialog: planner.dialog && { state: planner.dialog, booked: travel.bookedStopIds, besideMap },
    plannerMap,
    stageProps: {
      ref: stageRef,
      className:
        "plan-stage relative isolate w-full flex-1 overflow-hidden bg-surface-subtle min-h-0 plan-stage--island [&[data-resizing=true]]:select-none",
      "data-map-open": mapOpen,
      "data-panel-open": leftOpen,
      "data-map-view": mapStyle.showMapControls,
      "data-map-credits":
        mapStyle.showMapControls && Boolean(inspectorData.mapCredits),
      "data-wide-map-controls":
        (wide &&
          leftOpen &&
          resizeDrag?.edgeCollapse !== "panel" &&
          stageWidth - (besideMap ? plannerWidth : panelWidth) <= 560) ||
        undefined,
      "aria-label": isSavedMode ? "Saved places map" : "Trip map planner",
      "data-resizing": resizeDrag ? "true" : undefined,
      "data-edge-collapse": resizeDrag?.edgeCollapse ?? undefined,
      "data-gap-expanded": gapExplore.expanded || undefined,
      style: besideMap ? {
        ...stageStyle,
        "--plan-width": `${plannerWidth}px`,
        "--map-inset-left": `${plannerWidth + 48}px`,
      } : gapPanelBesideItinerary ? {
        ...stageStyle,
        "--plan-width": `${gapItineraryWidth}px`,
        "--gap-panel-width": `${gapPanelWidth}px`,
        "--map-inset-left": `${gapItineraryWidth + gapPanelWidth + 64}px`,
      } : stageStyle,
    },
    itineraryProps,
    savedPlacesProps,
    mapLayerProps,
    mapToolsProps,
    searchToolsProps,
    splitControlsProps,
    footerProps: {
      showMapControls: mapStyle.showMapControls,
      saveToast,
      setSaveToast,
      canEdit,
      busy,
      online,
      savedPlaces: placeSelection.savedPlaces,
      setCollectionsForPlace,
      handleUndoToast: savedPlaceActions.handleUndoToast,
      inspectorOpen,
      isSavedMode,
      filteredCount: savedState.filteredSavedEntries.length,
      savedSummaryLabel,
      wide,
      leftOpen,
      visibleTravelTotals: travel.visibleTravelTotals,
      inspectorProps,
    },
    creditsProps: {
      showMapControls: mapStyle.showMapControls,
      mapCredits: inspectorData.mapCredits,
      style: mapStyle.style,
      travelCredits: [...travel.travelCredits, ...(gapExplore.detour.route?.attribution ?? []), ...(plannerMap?.credits ?? [])],
      exploreResults,
      useIndexStyle: mapStyle.useIndexStyle,
    },
    mobileSwitchProps,
    dialogsProps,
    weatherDialogProps:
      activeWeatherDay && validWeather
        ? {
            dayWeather: activeWeatherDay,
            fetchedAt: validWeather.fetchedAt,
            attribution: validWeather.attribution,
            unit: resolvedTemperatureUnit,
            onClose: () => setWeatherDialogDate(null),
          }
        : null,
    gapPanelProps: gapExplore.expanded ? {
      state: gapExplore,
      wide,
      online,
      showingMap: !wide && activePhoneView === "map",
      onToggleMap: !wide && mapStyle.usableStyle ? gapNavigation.toggleMap : undefined,
      onClose: wide ? gapNavigation.collapse : gapNavigation.dismiss,
      onRefresh: refreshGap,
    } satisfies ComponentProps<typeof PlanGapExplorePanel> : undefined,
    gapUnavailableProps: gapExplore.unavailable ? { onClose: gapNavigation.dismiss } : undefined,
  };
}
