import { useCallback, useLayoutEffect, useMemo, useRef, useState } from "react";
import type {
  AddTripChoice,
  ItineraryStop,
  TripSnapshot,
  TripStay,
  TripTransport,
} from "../api/types";
import type { MapCameraSnapshot } from "../components/maps/MapCanvas";
import type { ExploreCamera } from "../components/trip/ExploreMap";
import type { SavedPlacesFilter } from "../components/trip/SavedPlaceControls";
import {
  TripPlanWorkspace,
  type TripMapPlaceSelections,
} from "../components/trip/TripPlanWorkspace";
import type { ExploreAnchor } from "../lib/exploreGaps";
import { TripExploreWorkspace } from "../components/trip/TripExploreWorkspace";
import type { BookingsFilter } from "../components/trip/bookingsModel";
import { useAuth } from "../lib/auth";
import {
  buildTripDaySlots,
  formatCompactDateRange,
  getTodayIsoDate,
  type TripDaySlot,
} from "../lib/dates";
import { mapDaySlots, prioritizeRouteDays } from "../lib/mapDayComparison";
import { useMapsConfig } from "../lib/maps";
import { resolveTripSearchScope } from "../lib/searchScope";
import { resolveDefaultAddDayDate } from "../lib/tripWorkspaceNav";
import { useDayTravel } from "../lib/useDayTravel";
import { useOnlineStatus } from "../lib/useOnline";
import { useSlidingIndicator } from "../lib/useSlidingIndicator";
import { useTripWeather } from "../lib/useTripWeather";
import { TripBookingsPanel } from "./trip-detail/TripBookingsPanel";
import { TripDeleteDialogs } from "./trip-detail/TripDeleteDialogs";
import { TripDetailsDialogs } from "./trip-detail/TripDetailsDialogs";
import { TripFeedback } from "./trip-detail/TripFeedback";
import { TripHeaderActions } from "./trip-detail/TripHeaderActions";
import { TripHeaderIdentity } from "./trip-detail/TripHeaderIdentity";
import { TripPlanningDialogs } from "./trip-detail/TripPlanningDialogs";
import { TripSectionTabs } from "./trip-detail/TripSectionTabs";
import { TripWorkspaceFallback } from "./trip-detail/TripWorkspaceFallback";
import { createTripItineraryActions } from "./trip-detail/createTripItineraryActions";
import type {
  DayOriginEditorState,
  MoveStopState,
  StayEditorState,
  StopEditorState,
  TransportEditorState,
} from "./trip-detail/types";
import { useTripMapActions } from "./trip-detail/useTripMapActions";
import { useTripMapPreferences } from "./trip-detail/useTripMapPreferences";
import { useTripNavigation } from "./trip-detail/useTripNavigation";
import { useTripSnapshot } from "./trip-detail/useTripSnapshot";

interface TripDetailViewProps {
  onSettings?: () => void;
  tripId: string;
  onBack: () => void;
}

export function TripDetailView({ tripId, onBack }: TripDetailViewProps) {
  const { api } = useAuth();
  const online = useOnlineStatus();
  const maps = useMapsConfig(api);
  const latestSnapshotRef = useRef<TripSnapshot | null>(null);

  const {
    wide,
    mapOpen,
    setMapOpen,
    basemap,
    handleToggleBasemap,
    selection,
    setSelection,
    locatingStop,
    setLocatingStop,
  } = useTripMapPreferences(maps.config, maps.error);

  const {
    workspaceTab,
    setWorkspaceTab,
    phoneView,
    setPhoneView,
    selectedBookingId,
    bookingStopId,
    selectedDay,
    setSelectedDay,
    showDetails,
    setShowDetails,
    setDetailsDirty,
    pendingNavigation,
    setPendingNavigation,
    syncHistory,
    navigateWithUnsavedGuard,
    switchWorkspaceTab,
    updatePhoneView,
    updateBookingSelection,
    openBooking,
    resolveInitialTab,
  } = useTripNavigation(latestSnapshotRef, setSelection);

  const {
    snapshot,
    loading,
    refreshing,
    mutating,
    setMutating,
    loadError,
    notFound,
    actionError,
    setActionError,
    conflictNotice,
    setConflictNotice,
    statusMessage,
    flashStatus,
    acceptSnapshot,
    fetchSnapshot,
    applySnapshot,
  } = useTripSnapshot(api, tripId, latestSnapshotRef, resolveInitialTab);

  const weather = useTripWeather(api, tripId, snapshot, maps.config, online);

  const mapCameraRef = useRef<MapCameraSnapshot | null>(null);
  const exploreCameraRef = useRef<ExploreCamera | null>(null);
  const mapPlaceSelectionsRef = useRef<TripMapPlaceSelections>({});
  const retainMapPlaceSelections = useCallback(
    (selections: TripMapPlaceSelections) => {
      mapPlaceSelectionsRef.current = selections;
    },
    [],
  );
  const panelScrollRef = useRef({ plan: 0, saved: 0, bookings: 0 });
  const bookingsScrollRef = useRef<HTMLDivElement>(null);

  useLayoutEffect(() => {
    if (workspaceTab !== "bookings") return;
    const scroller = bookingsScrollRef.current;
    if (scroller) scroller.scrollTop = panelScrollRef.current.bookings;
  }, [workspaceTab]);
  const [bookingsFilter, setBookingsFilter] = useState<BookingsFilter>("all");
  const [showTripSettings, setShowTripSettings] = useState(false);
  const tabsRef = useRef<HTMLElement>(null);
  const [mapWriteError, setMapWriteError] = useState<string>();
  const [mapConflict, setMapConflict] = useState(false);

  const [visibleMapDates, setVisibleMapDates] = useState<string[]>();
  const [savedFilter, setSavedFilter] = useState<SavedPlacesFilter>("all");
  const [savedSearch, setSavedSearch] = useState("");
  const [indoorRequest, setIndoorRequest] = useState(0);
  const [exploreAnchor, setExploreAnchor] = useState<ExploreAnchor>();
  const [gapVisitsSaved, setGapVisitsSaved] = useState(0);

  const [editingDay, setEditingDay] = useState<TripDaySlot | null>(null);
  const [sharingDay, setSharingDay] = useState<TripDaySlot | null>(null);
  const [showDeleteTrip, setShowDeleteTrip] = useState(false);
  const [deleteTripError, setDeleteTripError] = useState<string | null>(null);
  const [stopEditor, setStopEditor] = useState<StopEditorState | null>(null);
  const [stayEditor, setStayEditor] = useState<StayEditorState | null>(null);
  const [transportEditor, setTransportEditor] =
    useState<TransportEditorState | null>(null);
  const [dayOriginEditor, setDayOriginEditor] =
    useState<DayOriginEditorState | null>(null);
  const [movingStop, setMovingStop] = useState<MoveStopState | null>(null);
  const [deletingStop, setDeletingStop] = useState<ItineraryStop | null>(null);
  const [deleteStopError, setDeleteStopError] = useState<string | null>(null);
  const [showShare, setShowShare] = useState(false);
  const [keptConflicts, setKeptConflicts] = useState<Set<string>>(
    () => new Set(),
  );

  const handleKeepConflict = useCallback((issueId: string) => {
    setKeptConflicts((prev) => new Set(prev).add(issueId));
  }, []);

  const daySlots = useMemo(() => {
    if (!snapshot) return [];
    return buildTripDaySlots(
      snapshot.trip,
      snapshot.days,
      snapshot.stays,
      snapshot.transports,
    );
  }, [snapshot]);

  const handleAddChoice = useCallback(
    (
      dayDate: string,
      choice: AddTripChoice,
      source: "itinerary" | "bookings" = "itinerary",
    ) => {
      if (choice === "stay") {
        setStayEditor({ mode: "create", defaultCheckInDate: dayDate });
      } else if (choice === "transport") {
        setTransportEditor({
          mode: "create",
          defaultDate: dayDate,
          defaultShowOnItinerary: source !== "bookings",
        });
      } else {
        setStopEditor({
          mode: "create",
          defaultDayDate: dayDate,
          defaultCategory: choice,
        });
      }
    },
    [setStayEditor, setStopEditor, setTransportEditor],
  );

  const defaultDay =
    daySlots.find((slot) => slot.date === getTodayIsoDate()) ??
    daySlots.find((slot) => slot.stops.length);
  const activeSelectedDay =
    selectedDay === "all" || daySlots.some((slot) => slot.date === selectedDay)
      ? (selectedDay ?? "all")
      : (defaultDay?.date ?? "all");

  const visibleSlots = useMemo(() => {
    if (activeSelectedDay === "all") return daySlots;
    return daySlots.filter((slot) => slot.date === activeSelectedDay);
  }, [daySlots, activeSelectedDay]);

  const workspaceSearchScope = useMemo(
    () =>
      snapshot
        ? resolveTripSearchScope(snapshot, daySlots, activeSelectedDay)
        : undefined,
    [snapshot, daySlots, activeSelectedDay],
  );

  const stopEditorTargetDay = stopEditor
    ? stopEditor.mode === "create"
      ? stopEditor.defaultDayDate
      : stopEditor.stop.dayDate
    : undefined;
  const stopEditorSearchScope = useMemo(
    () =>
      snapshot && stopEditorTargetDay
        ? resolveTripSearchScope(snapshot, daySlots, stopEditorTargetDay)
        : workspaceSearchScope,
    [snapshot, daySlots, stopEditorTargetDay, workspaceSearchScope],
  );

  // Share live day travel legs across both split map and full list itinerary layouts.
  const travelDays = useMemo(() => {
    if (workspaceTab === "explore" && activeSelectedDay !== "all") return visibleSlots;
    if (workspaceTab !== "plan") return [];
    const mapSlots = (wide ? mapOpen : phoneView === "map")
      ? mapDaySlots(daySlots, activeSelectedDay, visibleMapDates)
      : [];
    return prioritizeRouteDays(
      [...new Set([...visibleSlots, ...mapSlots])],
      activeSelectedDay,
    );
  }, [
    daySlots,
    workspaceTab,
    wide,
    mapOpen,
    phoneView,
    activeSelectedDay,
    visibleMapDates,
    visibleSlots,
  ]);
  const handleTravelPreferenceError = useCallback(
    (message: string, isConflict: boolean) => {
      if (isConflict) setConflictNotice(message);
      else setActionError(message);
    },
    [setActionError, setConflictNotice],
  );
  const travel = useDayTravel(api, snapshot, travelDays, maps.config, online, {
    canEdit: snapshot ? snapshot.trip.role !== "viewer" : false,
    onSnapshotUpdated: applySnapshot,
    onPreferenceError: handleTravelPreferenceError,
  });

  const totalStops = useMemo(
    () => daySlots.reduce((sum, slot) => sum + slot.stops.length, 0),
    [daySlots],
  );

  const defaultAddDayDate = useMemo(
    () =>
      resolveDefaultAddDayDate(
        daySlots,
        activeSelectedDay,
        snapshot?.trip.startDate,
      ),
    [daySlots, activeSelectedDay, snapshot?.trip.startDate],
  );

  const {
    selectDay,
    focusStopInDom,
    showOnMap,
    locateStop,
    reportMapConflict,
    writeMapChange,
    reloadMapChanges,
  } = useTripMapActions({
    setSelectedDay,
    setSelection,
    setLocatingStop,
    syncHistory,
    workspaceTab,
    phoneView,
    selectedBookingId,
    bookingStopId,
    setWorkspaceTab,
    wide,
    setMapOpen,
    setPhoneView,
    setMapConflict,
    setMapWriteError,
    mutating,
    setMutating,
    applySnapshot,
    flashStatus,
    fetchSnapshot,
  });

  const {
    handleReorderTo,
    handleSortDayByTime,
    handleReorder,
    handleDeleteStopConfirm,
    handleDeleteTripConfirm,
  } = createTripItineraryActions({
    snapshot,
    mutating,
    daySlots,
    setMovingStop,
    setMutating,
    setActionError,
    setConflictNotice,
    api,
    applySnapshot,
    activeSelectedDay,
    selectDay,
    flashStatus,
    deletingStop,
    setDeleteStopError,
    setDeletingStop,
    selection,
    setSelection,
    setDeleteTripError,
    setShowDeleteTrip,
    setShowDetails,
    onBack,
  });

  const showPlanWorkspace = Boolean(
    snapshot && (workspaceTab === "plan" || workspaceTab === "saved"),
  );
  const hasWorkspaceShell = loading || Boolean(snapshot);
  const isPlanMode = hasWorkspaceShell;
  const floatingHeader = hasWorkspaceShell;
  const tabIndicator = useSlidingIndicator({
    containerRef: tabsRef,
    activeSelector: '[role="tab"][aria-selected="true"]',
    activeKey: workspaceTab,
    fixedWidth: 44,
    enabled: floatingHeader && Boolean(snapshot),
  });
  const tripDates =
    snapshot &&
    formatCompactDateRange(
      snapshot.trip.startDate ?? daySlots[0]?.date ?? null,
      snapshot.trip.endDate ?? daySlots.at(-1)?.date ?? null,
    );
  const canEdit = snapshot ? snapshot.trip.role !== "viewer" : false;

  function openStay(stay: TripStay) {
    if (canEdit) setStayEditor({ mode: "edit", stay });
    else
      openBooking(
        snapshot?.bookings?.find((item) => item.stayIds?.includes(stay.id))
          ?.id ?? `stay:${stay.id}`,
      );
  }

  function openTransport(transport: TripTransport) {
    if (canEdit) setTransportEditor({ mode: "edit", transport });
    else
      openBooking(
        snapshot?.bookings?.find((item) =>
          item.transportIds?.includes(transport.id),
        )?.id ?? `transport:${transport.id}`,
      );
  }
  const isOwner = snapshot ? snapshot.trip.role === "owner" : false;

  const hasFeedback = Boolean(
    !online || conflictNotice || actionError || mapWriteError || statusMessage,
  );

  const deletingStopHasBookings = Boolean(
    deletingStop &&
      (deletingStop.bookings.length > 0 ||
        snapshot?.bookings?.some((booking) =>
          booking.stopIds.includes(deletingStop.id),
        )),
  );

  // The workspace reads these snapshots when restoring a panel. Camera movement and
  // scrolling update them without triggering a render or resetting the active scroller.
  /* eslint-disable react-hooks/refs */
  const initialCamera = mapCameraRef.current;
  const initialExploreCamera = exploreCameraRef.current;
  const savedScrollTop =
    workspaceTab === "saved"
      ? panelScrollRef.current.saved
      : panelScrollRef.current.plan;
  const retainedPlaceSelections = mapPlaceSelectionsRef.current;
  /* eslint-enable react-hooks/refs */

  return (
    <div
      className={`trip-workspace-shell flex min-h-dvh flex-col bg-canvas text-text-primary ${isPlanMode ? "trip-workspace-shell--plan h-dvh overflow-hidden" : ""}${floatingHeader ? " trip-workspace-shell--floating" : ""}`}
      data-revision={snapshot?.trip.revision}
    >
      <header
        className={`trip-header relative z-40 grid flex-none items-center border-solid border-divider bg-surface [border-width:0_0_1px] ${floatingHeader ? "min-h-0 [@media(max-width:959px)]:grid-cols-[minmax(0,1fr)_auto] [@media(max-width:959px)]:grid-rows-[auto_auto] [@media(max-width:959px)]:gap-x-2 [@media(max-width:959px)]:gap-y-1 [@media(max-width:959px)]:px-[var(--plan-gutter)] [@media(max-width:959px)]:pt-2.5 min-[960px]:pointer-events-none min-[960px]:absolute min-[960px]:inset-x-[var(--plan-gutter)] min-[960px]:top-[18px] min-[960px]:grid-cols-[minmax(0,1fr)_minmax(290px,384px)_minmax(0,1fr)] min-[960px]:gap-4 min-[960px]:border-0 min-[960px]:bg-transparent [@media(min-width:960px)_and_(max-width:1160px)]:grid-cols-[minmax(0,1fr)_minmax(260px,32vw)_minmax(0,1fr)]" : "min-h-16 grid-cols-[minmax(0,1fr)_auto_minmax(0,1fr)] gap-3 px-5 py-1.5 [@media(max-width:1100px)]:px-4 [@media(max-width:1100px)]:py-0 [@media(max-width:900px)]:min-h-0 [@media(max-width:900px)]:grid-cols-[minmax(0,1fr)_auto] [@media(max-width:900px)]:grid-rows-[auto_auto] [@media(max-width:900px)]:gap-2 [@media(max-width:900px)]:px-3 [@media(max-width:900px)]:py-2 min-[1240px]:gap-4 min-[1240px]:px-6"}`}
      >
        <TripHeaderIdentity
          navigateWithUnsavedGuard={navigateWithUnsavedGuard}
          onBack={onBack}
          snapshot={snapshot}
          setShowDetails={setShowDetails}
          floatingHeader={floatingHeader}
          tripDates={tripDates}
          loading={loading}
        />

        <TripSectionTabs
          snapshot={snapshot}
          tabsRef={tabsRef}
          tabIndicator={tabIndicator}
          workspaceTab={workspaceTab}
          switchWorkspaceTab={switchWorkspaceTab}
          floatingHeader={floatingHeader}
        />

        <TripHeaderActions
          online={online}
          snapshot={snapshot}
          tripId={tripId}
          floatingHeader={floatingHeader}
          showShare={showShare}
          setShowTripSettings={setShowTripSettings}
          setShowShare={setShowShare}
          fetchSnapshot={fetchSnapshot}
          onBack={onBack}
        />
      </header>

      <main
        id="main-content"
        className={`relative flex min-h-0 flex-1 flex-col ${isPlanMode ? "overflow-hidden" : ""}`}
      >
        {loading || notFound || (loadError && !snapshot) ? (
          <TripWorkspaceFallback
            loading={loading}
            notFound={notFound}
            loadError={loadError}
            onBack={onBack}
            fetchSnapshot={fetchSnapshot}
          />
        ) : snapshot ? (
          <>
            <TripFeedback
              hasFeedback={hasFeedback}
              isPlanMode={isPlanMode}
              online={online}
              conflictNotice={conflictNotice}
              fetchSnapshot={fetchSnapshot}
              refreshing={refreshing}
              actionError={actionError}
              mapWriteError={mapWriteError}
              mapConflict={mapConflict}
              reloadMapChanges={reloadMapChanges}
              statusMessage={statusMessage}
            />

            {showPlanWorkspace && (
              <TripPlanWorkspace
                mapOpen={!wide || mapOpen}
                onShowMap={() => setMapOpen(true)}
                onShowStopOnMap={showOnMap}
                onHideMap={() => setMapOpen(false)}
                panelMode={workspaceTab === "saved" ? "saved" : "plan"}
                phoneView={phoneView}
                onPhoneViewChange={updatePhoneView}
                initialCamera={initialCamera}
                onCameraSnapshotChange={(cam) => {
                  mapCameraRef.current = cam;
                }}
                onSetDates={() => setShowDetails(true)}
                onGoToSaved={() => switchWorkspaceTab("saved")}
                onGoToExplore={(dayDate, afterStopId, indoor) => {
                  navigateWithUnsavedGuard(() => {
                    if (indoor) setIndoorRequest((value) => value + 1);
                    setExploreAnchor(afterStopId ? { date: dayDate, stopId: afterStopId } : undefined);
                    setSelectedDay(dayDate);
                    setSelection(undefined);
                    setWorkspaceTab("explore");
                    syncHistory({ tab: "explore", view: phoneView, day: dayDate }, "push");
                  });
                }}
                gapVisitsSaved={gapVisitsSaved}
                onRefreshGap={() => fetchSnapshot({ force: true })}
                onScheduleGapVisit={(suggestion, gapVisit) =>
                  setStopEditor({
                    mode: "create",
                    defaultDayDate: gapVisit.anchor.date,
                    defaultCategory: suggestion.category === "food" ? "food" : "activity",
                    initialLocation: suggestion.location,
                    initialSavedPlaceId: suggestion.savedPlaceId ?? null,
                    gapVisit,
                  })
                }
                savedScrollTop={
                  // eslint-disable-next-line react-hooks/refs
                  savedScrollTop
                }
                onScrollTopChange={(tab, top) => {
                  panelScrollRef.current[tab] = top;
                }}
                savedFilter={savedFilter}
                onSavedFilterChange={setSavedFilter}
                savedSearch={savedSearch}
                onSavedSearchChange={setSavedSearch}
                retainedPlaceSelections={retainedPlaceSelections}
                onPlaceSelectionsChange={retainMapPlaceSelections}
                onSilentSnapshot={acceptSnapshot}
                api={api}
                config={maps.config}
                configError={maps.error}
                retryConfig={maps.retry}
                snapshot={snapshot}
                days={daySlots}
                selectedDay={activeSelectedDay}
                defaultDay={defaultAddDayDate}
                searchScope={workspaceSearchScope}
                selection={selection}
                locatingStop={locatingStop}
                online={online}
                busy={mutating}
                canEdit={canEdit}
                wide={wide}
                basemap={basemap}
                onToggleBasemap={handleToggleBasemap}
                visibleMapDates={visibleMapDates}
                onVisibleMapDatesChange={setVisibleMapDates}
                travelLegs={travel.legs}
                estimatePreviewLegs={travel.estimatePreviewLegs}
                travelLegsByPairKey={travel.legsByPairKey}
                travelLegsByDate={travel.legsByDate}
                originsByDate={travel.originsByDate}
                keptConflicts={keptConflicts}
                onKeepConflict={handleKeepConflict}
                autoTravelEnabled={travel.enabled}
                onSetTravelMode={travel.setMode}
                onToggleAutoTravel={travel.toggle}
                onEditDay={(slot) => setEditingDay(slot)}
                onShareDay={(slot) => setSharingDay(slot)}
                onSortDayByTime={(slot) => void handleSortDayByTime(slot)}
                onOpenBooking={openBooking}
                feedback={mapWriteError}
                reload={mapConflict ? reloadMapChanges : undefined}
                write={writeMapChange}
                onConflict={reportMapConflict}
                onSelectDay={selectDay}
                onMapSelect={(stop, point) => {
                  setSelection({ stopId: stop.id, point });
                  if (wide) focusStopInDom(stop, false);
                }}
                onClearSelection={() => setSelection(undefined)}
                onViewStopInItinerary={(stop) => {
                  setSelectedDay(stop.dayDate);
                  focusStopInDom(stop, workspaceTab === "plan");
                }}
                onAddChoice={(dayDate, choice) =>
                  handleAddChoice(dayDate, choice, "itinerary")
                }
                onAddStop={(dayDate, defaultCategory) =>
                  setStopEditor({
                    mode: "create",
                    defaultDayDate: dayDate,
                    defaultCategory,
                  })
                }
                onChangeOrigin={(dayDate, resolved) =>
                  setDayOriginEditor({ dayDate, resolved })
                }
                onOpenStay={openStay}
                onOpenTransport={openTransport}
                onEditStop={(stop) => setStopEditor({ mode: "edit", stop })}
                onMoveUpStop={(stop) => void handleReorder(stop, -1)}
                onMoveDownStop={(stop) => void handleReorder(stop, 1)}
                onReorderStop={handleReorderTo}
                onMoveDayStop={(stop) => setMovingStop({ stop })}
                onDeleteStop={(stop) => {
                  setDeleteStopError(null);
                  setDeletingStop(stop);
                }}
                onLocate={locateStop}
                onEditLocation={(stop, initialLocation) => {
                  setLocatingStop(undefined);
                  setStopEditor({
                    mode: "edit",
                    stop,
                    initialLocation,
                    showCoordinates: true,
                  });
                }}
                onAddLocation={(initialLocation, defaultDayDate) =>
                  setStopEditor({
                    mode: "create",
                    initialLocation,
                    defaultDayDate,
                  })
                }
                onAddedSavedPlace={selectDay}
                weather={weather}
              />
            )}

            {snapshot && (
              <TripExploreWorkspace
                key={tripId}
                active={workspaceTab === "explore"}
                api={api}
                tripId={tripId}
                snapshot={snapshot}
                indoorRequest={indoorRequest}
                anchor={exploreAnchor}
                onAnchorChange={setExploreAnchor}
                onSelectDay={selectDay}
                days={daySlots}
                selectedDay={activeSelectedDay}
                online={online}
                canEdit={canEdit}
                config={maps.config}
                configError={maps.error}
                retryConfig={maps.retry}
                mapOpen={!wide || mapOpen}
                basemap={basemap}
                wide={wide}
                phoneView={phoneView}
                onPhoneViewChange={updatePhoneView}
                onShowMap={() => { setMapOpen(true); if (!basemap) handleToggleBasemap(); }}
                onHideMap={() => setMapOpen(false)}
                initialCamera={initialExploreCamera}
                onCameraSnapshotChange={(cam) => {
                  exploreCameraRef.current = cam;
                }}
                weather={weather}
                legsByPairKey={travel.legsByPairKey}
                onSnapshotChange={(updated) => acceptSnapshot(updated)}
                onAddToDay={(suggestion, dayDate, position) => {
                  setSelectedDay(dayDate);
                  setStopEditor({
                    mode: "create",
                    defaultDayDate: dayDate,
                    defaultCategory: suggestion.category === "food" ? "food" : "activity",
                    initialLocation: suggestion.location,
                    initialSavedPlaceId: suggestion.savedPlaceId ?? null,
                    position,
                  });
                }}
                onSetDates={() => setShowDetails(true)}
                onGoToSaved={() => switchWorkspaceTab("saved")}
              />
            )}

            <TripBookingsPanel
              workspaceTab={workspaceTab}
              bookingsScrollRef={bookingsScrollRef}
              panelScrollRef={panelScrollRef}
              api={api}
              snapshot={snapshot}
              applySnapshot={applySnapshot}
              online={online}
              daySlots={daySlots}
              canEdit={canEdit}
              selectedBookingId={selectedBookingId}
              bookingStopId={bookingStopId}
              handleAddChoice={handleAddChoice}
              setStayEditor={setStayEditor}
              setTransportEditor={setTransportEditor}
              bookingsFilter={bookingsFilter}
              setBookingsFilter={setBookingsFilter}
              updateBookingSelection={updateBookingSelection}
              setStopEditor={setStopEditor}
              showOnMap={showOnMap}
              setSelectedDay={setSelectedDay}
              setSelection={setSelection}
              focusStopInDom={focusStopInDom}
              fetchSnapshot={fetchSnapshot}
            />
          </>
        ) : null}
      </main>

      <TripDetailsDialogs
        showDetails={showDetails}
        snapshot={snapshot}
        canEdit={canEdit}
        navigateWithUnsavedGuard={navigateWithUnsavedGuard}
        setShowDetails={setShowDetails}
        maps={maps}
        workspaceSearchScope={workspaceSearchScope}
        isOwner={isOwner}
        online={online}
        applySnapshot={applySnapshot}
        setDetailsDirty={setDetailsDirty}
        flashStatus={flashStatus}
        fetchSnapshot={fetchSnapshot}
        setDeleteTripError={setDeleteTripError}
        setShowDeleteTrip={setShowDeleteTrip}
        showTripSettings={showTripSettings}
        setShowTripSettings={setShowTripSettings}
        daySlots={daySlots}
        selectedDay={activeSelectedDay}
        sharingDay={sharingDay}
        setSharingDay={setSharingDay}
        editingDay={editingDay}
        api={api}
        setEditingDay={setEditingDay}
        pendingNavigation={pendingNavigation}
        setPendingNavigation={setPendingNavigation}
      />

      <TripPlanningDialogs
        stopEditor={stopEditor}
        snapshot={snapshot}
        travel={travel}
        online={online}
        canEdit={canEdit}
        applySnapshot={applySnapshot}
        maps={maps}
        stopEditorSearchScope={stopEditorSearchScope}
        setStopEditor={setStopEditor}
        onGapVisitSaved={() => setGapVisitsSaved((count) => count + 1)}
        openBooking={openBooking}
        setMovingStop={setMovingStop}
        selection={selection}
        setSelection={setSelection}
        activeSelectedDay={activeSelectedDay}
        selectedDay={selectedDay}
        setSelectedDay={setSelectedDay}
        flashStatus={flashStatus}
        fetchSnapshot={fetchSnapshot}
        stayEditor={stayEditor}
        workspaceSearchScope={workspaceSearchScope}
        setStayEditor={setStayEditor}
        transportEditor={transportEditor}
        setTransportEditor={setTransportEditor}
        dayOriginEditor={dayOriginEditor}
        setDayOriginEditor={setDayOriginEditor}
        movingStop={movingStop}
        daySlots={daySlots}
      />

      <TripDeleteDialogs
        deletingStop={deletingStop}
        deletingStopHasBookings={deletingStopHasBookings}
        mutating={mutating}
        deleteStopError={deleteStopError}
        handleDeleteStopConfirm={handleDeleteStopConfirm}
        setDeletingStop={setDeletingStop}
        showDeleteTrip={showDeleteTrip}
        snapshot={snapshot}
        totalStops={totalStops}
        deleteTripError={deleteTripError}
        handleDeleteTripConfirm={handleDeleteTripConfirm}
        setShowDeleteTrip={setShowDeleteTrip}
      />
    </div>
  );
}
