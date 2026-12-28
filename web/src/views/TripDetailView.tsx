import { mapDaySlots, prioritizeRouteDays } from "../lib/mapDayComparison";
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { isApiError, isStaleRevisionError } from "../api/client";
import type {
  AddTripChoice,
  ItineraryStop,
  PinnedLocation,
  StopCategory,
  TripSnapshot,
  TripStay,
  TripTransport,
} from "../api/types";
import { useAuth } from "../lib/auth";
import {
  buildTripDaySlots,
  formatLocalDateLong,
  getTodayIsoDate,
  sortStopsChronologically,
  type TripDaySlot,
} from "../lib/dates";
import { coordinates, mapError, useMapsConfig, type Coordinates } from "../lib/maps";
import { resolveTripSearchScope } from "../lib/searchScope";
import {
  buildTripNavSearch,
  isUndatedEmptyTrip,
  parseTripNavSearch,
  resolveDefaultAddDayDate,
  resolveInitialTripDestination,
  type PhoneWorkspaceView,
  type TripDestination,
  type TripNavState,
} from "../lib/tripWorkspaceNav";
import { useDayTravel } from "../lib/useDayTravel";
import { useOnlineStatus } from "../lib/useOnline";
import { ConfirmDialog } from "../components/ConfirmDialog";
import {
  AlertIcon,
  ArrowLeftIcon,
  BookmarkIcon,
  ChevronLeftIcon,
  EditIcon,
  InfoIcon,
  ListIcon,
  LogOutIcon,
  MapIcon,
  MoreIcon,
  RefreshIcon,
  SlidersIcon,
  TicketIcon,
  WifiOffIcon,
} from "../components/Icons";
import { Modal } from "../components/Modal";
import { MoveStopModal } from "../components/MoveStopModal";
import { StopFormModal } from "../components/StopFormModal";
import type { MapCameraSnapshot } from "../components/maps/MapCanvas";
import { DayDetailsModal } from "../components/trip/DayDetailsEditor";
import { DayOriginModal } from "../components/trip/DayOriginModal";
import type { SavedPlacesFilter } from "../components/trip/SavedPlaceControls";
import { StayFormModal } from "../components/trip/StayFormModal";
import { TransportFormModal } from "../components/trip/TransportFormModal";
import type { BookingsFilter } from "../components/trip/bookingsModel";
import { TripBookingsTab } from "../components/trip/TripBookingsTab";
import { TripDetailsTab } from "../components/trip/TripDetailsTab";
import { TripItineraryTab } from "../components/trip/TripItineraryTab";
import { TripMembersPopover } from "../components/trip/TripMembersPopover";
import { TripPlanWorkspace, type TripMapPlaceSelections } from "../components/trip/TripPlanWorkspace";
import { TripSavedPlacesTab } from "../components/trip/TripSavedPlacesTab";
import type { ResolvedDayOrigin } from "../lib/dayOrigin";

interface TripDetailViewProps {
  onSettings: () => void;
  tripId: string;
  onBack: () => void;
}

type StopEditorState =
  | {
      mode: "create";
      defaultDayDate: string;
      defaultCategory?: StopCategory;
      initialLocation?: PinnedLocation;
      initialSavedPlaceId?: string | null;
    }
  | {
      mode: "edit";
      stop: ItineraryStop;
      initialLocation?: PinnedLocation;
      showCoordinates?: boolean;
    };

type StayEditorState =
  | { mode: "create"; defaultCheckInDate: string }
  | { mode: "edit"; stay: TripStay };

type TransportEditorState =
  | { mode: "create"; defaultDate: string; defaultShowOnItinerary: boolean }
  | { mode: "edit"; transport: TripTransport };

interface DayOriginEditorState {
  dayDate: string;
  resolved: ResolvedDayOrigin;
}

interface MoveStopState {
  stop: ItineraryStop;
  initialTargetDay?: string;
  initialTargetPosition?: number;
}

export function TripDetailView({ onSettings, tripId, onBack }: TripDetailViewProps) {
  const { api, signOut } = useAuth();
  const online = useOnlineStatus();
  const maps = useMapsConfig(api);

  const initialNav = useMemo(() => parseTripNavSearch(window.location.search), []);
  const initialNavRef = useRef(initialNav);
  const urlHasExplicitTabRef = useRef(Boolean(initialNav.tab));
  const initialTabResolvedRef = useRef(false);

  const [workspaceTab, setWorkspaceTab] = useState<TripDestination>(initialNav.tab ?? "plan");
  const [phoneView, setPhoneView] = useState<PhoneWorkspaceView>(initialNav.view ?? "list");
  const [selectedBookingId, setSelectedBookingId] = useState<string | undefined>(initialNav.bookingId);
  const [bookingStopId, setBookingStopId] = useState<string | undefined>(initialNav.stopId);
  const [bookingsFilter, setBookingsFilter] = useState<BookingsFilter>("all");
  const mapCameraRef = useRef<MapCameraSnapshot | null>(null);
  const mapPlaceSelectionsRef = useRef<TripMapPlaceSelections>({});
  const retainMapPlaceSelections = useCallback((selections: TripMapPlaceSelections) => {
    mapPlaceSelectionsRef.current = selections;
  }, []);
  const panelScrollRef = useRef({ plan: 0, saved: 0 });
  const pageScrollRef = useRef({ plan: 0, saved: 0, bookings: 0 });

  useLayoutEffect(() => {
    const top = pageScrollRef.current[workspaceTab];
    if (window.scrollY !== top) window.scrollTo(0, top);
    const rememberScrollPosition = () => {
      pageScrollRef.current[workspaceTab] = window.scrollY;
    };
    window.addEventListener("scroll", rememberScrollPosition, { passive: true });
    return () => window.removeEventListener("scroll", rememberScrollPosition);
  }, [workspaceTab]);
  const [tripMenuOpen, setTripMenuOpen] = useState(false);
  const tripMenuRef = useRef<HTMLDivElement>(null);
  const [wide, setWide] = useState(() => window.matchMedia("(min-width: 960px)").matches);
  const [mapPreference, setMapOpen] = useState<boolean | null>(() => {
    try {
      const stored = localStorage.getItem("illuc.plan.mapOpen");
      return stored === null ? null : stored === "true";
    } catch {
      return null;
    }
  });
  const mapOpen = mapPreference ?? (maps.config?.style.mode !== "disabled" && !maps.error);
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

  const [selection, setSelection] = useState<{ stopId: string; point: Coordinates }>();

  useLayoutEffect(() => {
    const stopId = selection?.stopId ?? null;
    const historyState = window.history.state;
    if (historyState?.tripWorkspaceStopId !== stopId) {
      window.history.replaceState({ ...historyState, tripWorkspaceStopId: stopId }, "");
    }
  });

  const [locatingStop, setLocatingStop] = useState<ItineraryStop>();
  const [mapWriteError, setMapWriteError] = useState<string>();
  const [mapConflict, setMapConflict] = useState(false);
  const mapWriteLock = useRef(false);

  useEffect(() => {
    const media = window.matchMedia("(min-width: 960px)");
    const change = () => setWide(media.matches);
    media.addEventListener("change", change);
    return () => media.removeEventListener("change", change);
  }, []);

  const [snapshot, setSnapshot] = useState<TripSnapshot | null>(null);
  const etagRef = useRef<string | null>(null);
  const latestSnapshot = useRef<TripSnapshot | null>(null);

  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [mutating, setMutating] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);

  const [selectedDay, setSelectedDay] = useState<string | undefined>(initialNav.day);
  const [visibleMapDates, setVisibleMapDates] = useState<string[]>();
  const [savedFilter, setSavedFilter] = useState<SavedPlacesFilter>("all");
  const [savedSearch, setSavedSearch] = useState("");
  const [savedFocusSearchToken, setSavedFocusSearchToken] = useState(0);
  const [savedInitialPlaceId, setSavedInitialPlaceId] = useState<string>();

  const [showDetails, setShowDetails] = useState(false);
  const [detailsDirty, setDetailsDirty] = useState(false);
  const [pendingNavigation, setPendingNavigation] = useState<(() => void) | null>(null);

  const syncHistory = useCallback(
    (next: TripNavState, mode: "push" | "replace" = "push") => {
      const nextSearch = buildTripNavSearch(next);
      if (nextSearch === window.location.search) return;
      const targetUrl = `${window.location.pathname}${nextSearch}`;
      if (mode === "replace") {
        window.history.replaceState(null, "", targetUrl);
      } else {
        window.history.pushState(null, "", targetUrl);
      }
    },
    [],
  );

  useEffect(() => {
    const onPopState = (event: PopStateEvent) => {
      const parsed = parseTripNavSearch(window.location.search);
      const fallbackTab =
        latestSnapshot.current
          ? resolveInitialTripDestination(
              latestSnapshot.current.trip,
              buildTripDaySlots(latestSnapshot.current.trip, latestSnapshot.current.days).length,
              undefined,
            )
          : "plan";
      setWorkspaceTab(parsed.tab ?? fallbackTab);
      setPhoneView(parsed.view ?? "list");
      setSelectedDay(parsed.day);
      setSelectedBookingId(parsed.bookingId);
      setBookingStopId(parsed.stopId);
      const stopId: unknown = event.state?.tripWorkspaceStopId;
      const stop = typeof stopId === "string"
        ? latestSnapshot.current?.days.flatMap((day) => day.stops).find((candidate) => candidate.id === stopId)
        : undefined;
      const point = coordinates(stop?.location) ?? coordinates(stop?.arrivalLocation);
      setSelection(stop && point ? { stopId: stop.id, point } : undefined);
    };
    window.addEventListener("popstate", onPopState);
    return () => window.removeEventListener("popstate", onPopState);
  }, []);

  const [editingDay, setEditingDay] = useState<TripDaySlot | null>(null);
  const [showDeleteTrip, setShowDeleteTrip] = useState(false);
  const [deleteTripError, setDeleteTripError] = useState<string | null>(null);
  const [stopEditor, setStopEditor] = useState<StopEditorState | null>(null);
  const [stayEditor, setStayEditor] = useState<StayEditorState | null>(null);
  const [transportEditor, setTransportEditor] = useState<TransportEditorState | null>(null);
  const [dayOriginEditor, setDayOriginEditor] = useState<DayOriginEditorState | null>(null);
  const [movingStop, setMovingStop] = useState<MoveStopState | null>(null);
  const [deletingStop, setDeletingStop] = useState<ItineraryStop | null>(null);
  const [deleteStopError, setDeleteStopError] = useState<string | null>(null);
  const [showShare, setShowShare] = useState(false);
  const [keptConflicts, setKeptConflicts] = useState<Set<string>>(() => new Set());

  const handleKeepConflict = useCallback((issueId: string) => {
    setKeptConflicts((prev) => new Set(prev).add(issueId));
  }, []);

  const flashStatus = useCallback((message: string) => {
    setStatusMessage(message);
    window.setTimeout(() => {
      setStatusMessage((prev) => (prev === message ? null : prev));
    }, 3200);
  }, []);

  const acceptSnapshot = useCallback((next: TripSnapshot, etag?: string | null) => {
    if (latestSnapshot.current && latestSnapshot.current.trip.revision > next.trip.revision) {
      return latestSnapshot.current;
    }
    latestSnapshot.current = next;
    setSnapshot(next);
    etagRef.current = etag ?? `"rev-${next.trip.revision}"`;
    setConflictNotice(null);
    return next;
  }, []);

  const fetchSnapshot = useCallback(
    async (options?: { force?: boolean; silent?: boolean }): Promise<TripSnapshot | null> => {
      const force = options?.force ?? false;
      const silent = options?.silent ?? false;

      if (!silent) {
        setRefreshing(true);
      }
      setLoadError(null);
      setNotFound(false);

      try {
        const result = await api.getTripSnapshot(tripId, force ? null : etagRef.current);
        if (result.notModified) return latestSnapshot.current;
        if (result.snapshot) return acceptSnapshot(result.snapshot, result.etag);
        return null;
      } catch (err) {
        if (isApiError(err) && err.kind === "not_found") {
          setNotFound(true);
        } else {
          setLoadError(
            isApiError(err) ? err.message : "Could not load this trip. Check your connection.",
          );
        }
        return null;
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [acceptSnapshot, api, tripId],
  );

  useEffect(() => {
    let cancelled = false;
    api
      .getTripSnapshot(tripId)
      .then((result) => {
        if (cancelled) return;
        if (result.snapshot) {
          acceptSnapshot(result.snapshot, result.etag);
          if (!initialTabResolvedRef.current) {
            initialTabResolvedRef.current = true;
            if (!urlHasExplicitTabRef.current) {
              const slotsCount = buildTripDaySlots(
                result.snapshot.trip,
                result.snapshot.days,
              ).length;
              const resolvedTab = resolveInitialTripDestination(
                result.snapshot.trip,
                slotsCount,
                undefined,
              );
              setWorkspaceTab(resolvedTab);
              syncHistory(
                {
                  tab: resolvedTab,
                  view: initialNavRef.current.view ?? "list",
                  day: initialNavRef.current.day,
                  bookingId: initialNavRef.current.bookingId,
                  stopId: initialNavRef.current.stopId,
                },
                "replace",
              );
            }
          }
          setLoadError(null);
          setNotFound(false);
        }
        setLoading(false);
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        if (isApiError(err) && err.kind === "not_found") {
          setNotFound(true);
        } else {
          setLoadError(
            isApiError(err) ? err.message : "Could not load this trip. Check your connection.",
          );
        }
        setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [acceptSnapshot, api, syncHistory, tripId]);

  const applySnapshot = useCallback(
    (next: TripSnapshot) => {
      acceptSnapshot(next);
      setActionError(null);
    },
    [acceptSnapshot],
  );

  const daySlots = useMemo(() => {
    if (!snapshot) return [];
    return buildTripDaySlots(snapshot.trip, snapshot.days, snapshot.stays, snapshot.transports);
  }, [snapshot]);

  const handleAddChoice = useCallback(
    (dayDate: string, choice: AddTripChoice, source: "itinerary" | "bookings" = "itinerary") => {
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
    [],
  );

  const defaultDay =
    daySlots.find((slot) => slot.date === getTodayIsoDate()) ??
    daySlots.find((slot) => slot.stops.length);
  const activeSelectedDay =
    selectedDay === "all" || daySlots.some((slot) => slot.date === selectedDay)
      ? selectedDay ?? "all"
      : defaultDay?.date ?? "all";

  const visibleSlots = useMemo(() => {
    if (activeSelectedDay === "all") return daySlots;
    return daySlots.filter((slot) => slot.date === activeSelectedDay);
  }, [daySlots, activeSelectedDay]);

  const workspaceSearchScope = useMemo(
    () => (snapshot ? resolveTripSearchScope(snapshot, daySlots, activeSelectedDay) : undefined),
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
    if (workspaceTab !== "plan") return [];
    const mapSlots =
      (wide ? mapOpen : phoneView === "map")
        ? mapDaySlots(daySlots, activeSelectedDay, visibleMapDates)
        : [];
    return prioritizeRouteDays([...new Set([...visibleSlots, ...mapSlots])], activeSelectedDay);
  }, [daySlots, workspaceTab, wide, mapOpen, phoneView, activeSelectedDay, visibleMapDates, visibleSlots]);
  const handleTravelPreferenceError = useCallback((message: string, isConflict: boolean) => {
    if (isConflict) setConflictNotice(message);
    else setActionError(message);
  }, []);
  const travel = useDayTravel(api, snapshot, travelDays, maps.config, online, {
    canEdit: snapshot ? snapshot.trip.role !== "viewer" : false,
    onSnapshotUpdated: applySnapshot,
    onPreferenceError: handleTravelPreferenceError,
  });

  const totalStops = useMemo(
    () => daySlots.reduce((sum, slot) => sum + slot.stops.length, 0),
    [daySlots],
  );

  const undatedEmpty = useMemo(
    () => (snapshot ? isUndatedEmptyTrip(snapshot.trip, daySlots.length) : false),
    [snapshot, daySlots.length],
  );

  const navigateWithUnsavedGuard = useCallback(
    (action: () => void) => {
      if (showDetails && detailsDirty) {
        setPendingNavigation(() => action);
        return;
      }
      action();
    },
    [showDetails, detailsDirty],
  );

  const switchWorkspaceTab = useCallback(
    (nextTab: TripDestination) => {
      if (nextTab === workspaceTab) return;
      navigateWithUnsavedGuard(() => {
        if (nextTab === "saved") {
          setSavedInitialPlaceId(undefined);
        }
        const nextBooking = nextTab === "bookings" ? selectedBookingId : undefined;
        const nextStop = nextTab === "bookings" ? bookingStopId : undefined;
        if (nextTab !== "bookings") {
          setSelectedBookingId(undefined);
          setBookingStopId(undefined);
        }
        setWorkspaceTab(nextTab);
        syncHistory(
          {
            tab: nextTab,
            view: phoneView,
            day: selectedDay,
            bookingId: nextBooking,
            stopId: nextStop,
          },
          "push",
        );
      });
    },
    [
      workspaceTab,
      navigateWithUnsavedGuard,
      selectedBookingId,
      bookingStopId,
      phoneView,
      selectedDay,
      syncHistory,
    ],
  );

  const updatePhoneView = useCallback(
    (nextView: PhoneWorkspaceView) => {
      if (nextView === phoneView) return;
      setPhoneView(nextView);
      syncHistory(
        {
          tab: workspaceTab,
          view: nextView,
          day: selectedDay,
          bookingId: selectedBookingId,
          stopId: bookingStopId,
        },
        "push",
      );
    },
    [phoneView, workspaceTab, selectedDay, selectedBookingId, bookingStopId, syncHistory],
  );

  const updateBookingSelection = useCallback(
    (bookingId?: string, stopId?: string) => {
      setSelectedBookingId(bookingId);
      setBookingStopId(stopId);
      syncHistory(
        {
          tab: "bookings",
          view: phoneView,
          day: selectedDay,
          bookingId,
          stopId,
        },
        "push",
      );
    },
    [phoneView, selectedDay, syncHistory],
  );

  const openBooking = useCallback(
    (bookingId: string, stopId?: string) => {
      navigateWithUnsavedGuard(() => {
        setSelectedBookingId(bookingId);
        setBookingStopId(stopId);
        setWorkspaceTab("bookings");
        syncHistory(
          {
            tab: "bookings",
            view: phoneView,
            day: selectedDay,
            bookingId,
            stopId,
          },
          "push",
        );
      });
    },
    [navigateWithUnsavedGuard, phoneView, selectedDay, syncHistory],
  );

  const defaultAddDayDate = useMemo(
    () => resolveDefaultAddDayDate(daySlots, activeSelectedDay, snapshot?.trip.startDate),
    [daySlots, activeSelectedDay, snapshot?.trip.startDate],
  );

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

  const handleReorderTo = async (stop: ItineraryStop, position: number, dayDate = stop.dayDate) => {
    if (!snapshot || mutating) return;
    const target = daySlots.find((slot) => slot.date === dayDate);
    const sameDay = dayDate === stop.dayDate;
    if (!target || position < 0 || position > target.stops.length - Number(sameDay)) return;
    if (sameDay && target.stops[position]?.id === stop.id) return;

    // Cross-day drag of a timed or booked stop opens the move preview dialog so the user reviews shifted times / bookings.
    const hasLinkedBookings =
      stop.bookings.length > 0 ||
      Boolean(snapshot.bookings?.some((booking) => booking.stopIds.includes(stop.id)));
    if (!sameDay && (stop.start || stop.end || hasLinkedBookings)) {
      setMovingStop({
        stop,
        initialTargetDay: dayDate,
        initialTargetPosition: position,
      });
      return;
    }

    setMutating(true);
    setActionError(null);
    setConflictNotice(null);
    try {
      let updated: TripSnapshot;
      if (sameDay) {
        const stopIds = target.stops
          .filter((item) => item.id !== stop.id)
          .map((item) => item.id);
        stopIds.splice(position, 0, stop.id);
        updated = await api.reorderDayStops(snapshot.trip.id, {
          expectedRevision: snapshot.trip.revision,
          dayDate,
          stopIds,
        });
      } else {
        updated = await api.moveStop(snapshot.trip.id, stop.id, {
          expectedRevision: snapshot.trip.revision,
          targetDayDate: dayDate,
          targetPosition: position,
          clearTimes: false,
        });
      }
      applySnapshot(updated);
      if (!sameDay && activeSelectedDay !== "all") selectDay(dayDate);
      flashStatus(`Moved "${stop.title}".`);
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setConflictNotice(
          `This itinerary changed elsewhere (rev ${err.currentRevision ?? "newer"}). Reload the latest version before reordering.`,
        );
      } else {
        setActionError(isApiError(err) ? err.message : "Could not reorder stops.");
      }
    } finally {
      setMutating(false);
    }
  };

  const handleSortDayByTime = async (slot: TripDaySlot) => {
    if (!snapshot || mutating) return;
    const nextIds = sortStopsChronologically(slot.stops);
    const currentIds = slot.stops.map((s) => s.id);
    if (nextIds.every((id, index) => id === currentIds[index])) return;

    setMutating(true);
    setActionError(null);
    setConflictNotice(null);
    try {
      const updated = await api.reorderDayStops(snapshot.trip.id, {
        expectedRevision: snapshot.trip.revision,
        dayDate: slot.date,
        stopIds: nextIds,
      });
      applySnapshot(updated);
      flashStatus("Sorted stops by time.");
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setConflictNotice(
          `This itinerary changed elsewhere (rev ${err.currentRevision ?? "newer"}). Reload the latest version before sorting.`,
        );
      } else {
        setActionError(isApiError(err) ? err.message : "Could not sort stops by time.");
      }
    } finally {
      setMutating(false);
    }
  };

  const handleReorder = (stop: ItineraryStop, direction: -1 | 1) => {
    const daySlot = daySlots.find((slot) => slot.date === stop.dayDate);
    const currentIndex = daySlot?.stops.findIndex((item) => item.id === stop.id) ?? -1;
    if (currentIndex >= 0) void handleReorderTo(stop, currentIndex + direction);
  };

  const handleDeleteStopConfirm = async () => {
    if (!snapshot || !deletingStop) return;
    setMutating(true);
    setDeleteStopError(null);
    try {
      const updated = await api.deleteStop(
        snapshot.trip.id,
        deletingStop.id,
        snapshot.trip.revision,
      );
      const removedTitle = deletingStop.title;
      setDeletingStop(null);
      if (selection?.stopId === deletingStop.id) {
        setSelection(undefined);
      }
      applySnapshot(updated);
      flashStatus(`Removed "${removedTitle}".`);
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setDeleteStopError(
          "This trip was updated on another device. Reload the latest itinerary before deleting.",
        );
        setConflictNotice(
          `Itinerary changed elsewhere (rev ${err.currentRevision ?? "newer"}). Reload to see the latest stops.`,
        );
      } else {
        setDeleteStopError(isApiError(err) ? err.message : "Could not delete this stop.");
      }
    } finally {
      setMutating(false);
    }
  };

  const handleDeleteTripConfirm = async () => {
    if (!snapshot) return;
    setMutating(true);
    setDeleteTripError(null);
    try {
      await api.deleteTrip(snapshot.trip.id, snapshot.trip.revision);
      setShowDeleteTrip(false);
      setShowDetails(false);
      onBack();
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setDeleteTripError(
          "This trip was edited on another device. Close this dialog and reload the latest version before deleting.",
        );
      } else {
        setDeleteTripError(isApiError(err) ? err.message : "Could not delete this trip.");
      }
    } finally {
      setMutating(false);
    }
  };

  function selectDay(day: string) {
    setSelectedDay(day);
    setSelection(undefined);
    setLocatingStop(undefined);
    syncHistory(
      {
        tab: workspaceTab,
        view: phoneView,
        day,
        bookingId: selectedBookingId,
        stopId: bookingStopId,
      },
      "push",
    );
  }

  function focusStopInDom(stop: ItineraryStop, hideMap: boolean) {
    setWorkspaceTab("plan");
    if (wide) {
      if (hideMap) setMapOpen(false);
    } else {
      setPhoneView("list");
    }
    syncHistory(
      {
        tab: "plan",
        view: wide ? phoneView : "list",
        day: stop.dayDate,
      },
      "push",
    );
    requestAnimationFrame(() => {
      const row = document.getElementById(`itinerary-stop-${stop.id}`);
      row?.focus({ preventScroll: true });
      row?.scrollIntoView?.({ block: "nearest" });
    });
  }

  function showOnMap(stop: ItineraryStop) {
    const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
    if (!point) return;
    setSelectedDay(stop.dayDate);
    setSelection({ stopId: stop.id, point });
    if (wide) setMapOpen(true);
    else setPhoneView("map");
    setWorkspaceTab("plan");
    syncHistory(
      {
        tab: "plan",
        view: wide ? phoneView : "map",
        day: stop.dayDate,
      },
      "push",
    );
  }

  function locateStop(stop?: ItineraryStop) {
    setLocatingStop(stop);
    if (!stop) return;
    if (wide) setMapOpen(true);
    else setPhoneView("map");
    setWorkspaceTab("plan");
    const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
    if (point) setSelection({ stopId: stop.id, point });
  }

  function reportMapConflict() {
    setMapConflict(true);
    setMapWriteError(
      "The trip changed elsewhere. Reload the latest itinerary and review your changes.",
    );
  }

  async function writeMapChange(write: () => Promise<TripSnapshot>, message: string) {
    if (mutating || mapWriteLock.current) return false;
    mapWriteLock.current = true;
    setMutating(true);
    setMapWriteError(undefined);
    setMapConflict(false);
    try {
      applySnapshot(await write());
      if (message) flashStatus(message);
      return true;
    } catch (error) {
      if (isStaleRevisionError(error)) reportMapConflict();
      else setMapWriteError(mapError(error));
      return false;
    } finally {
      mapWriteLock.current = false;
      setMutating(false);
    }
  }

  async function reloadMapChanges() {
    const latest = await fetchSnapshot({ force: true });
    if (latest) {
      setMapWriteError(undefined);
      setMapConflict(false);
    }
    return latest;
  }

  useEffect(() => {
    if (!tripMenuOpen) return;
    const onPointerDown = (event: PointerEvent) => {
      if (tripMenuRef.current && !tripMenuRef.current.contains(event.target as Node)) {
        setTripMenuOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") setTripMenuOpen(false);
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [tripMenuOpen]);

  const showPlanWorkspace = Boolean(
    snapshot && (workspaceTab === "plan" || workspaceTab === "saved") && (wide ? mapOpen : true),
  );
  const isPlanMode = showPlanWorkspace;
  const canEdit = snapshot ? snapshot.trip.role !== "viewer" : false;

  function openStay(stay: TripStay) {
    if (canEdit) setStayEditor({ mode: "edit", stay });
    else openBooking(snapshot?.bookings?.find((item) => item.stayIds?.includes(stay.id))?.id ?? `stay:${stay.id}`);
  }

  function openTransport(transport: TripTransport) {
    if (canEdit) setTransportEditor({ mode: "edit", transport });
    else openBooking(snapshot?.bookings?.find((item) => item.transportIds?.includes(transport.id))?.id ?? `transport:${transport.id}`);
  }
  const isOwner = snapshot ? snapshot.trip.role === "owner" : false;

  const hasFeedback = Boolean(
    !online || conflictNotice || actionError || mapWriteError || statusMessage,
  );

  const deletingStopHasBookings = Boolean(
    deletingStop &&
      (deletingStop.bookings.length > 0 ||
        snapshot?.bookings?.some((booking) => booking.stopIds.includes(deletingStop.id))),
  );

  return (
    <div
      className={`trip-workspace-shell ${isPlanMode ? "trip-workspace-shell--plan" : ""}`}
      data-revision={snapshot?.trip.revision}
    >
      {/* Compact Top Navigation Bar */}
      <header className="trip-header">
        <div className="trip-header-brand-group">
          <a
            href="/"
            className="trip-header-icon-btn trip-back-link"
            aria-label="Back to trips"
            title="Back to trips"
            onClick={(event) => {
              if (
                event.button === 0 &&
                !event.ctrlKey &&
                !event.metaKey &&
                !event.shiftKey &&
                !event.altKey
              ) {
                event.preventDefault();
                navigateWithUnsavedGuard(onBack);
              }
            }}
          >
            <ArrowLeftIcon size={18} />
          </a>
          {snapshot && (
            <div className="trip-header-identity">
              <h1 id="trip-heading" className="trip-header-title">
                <button
                  type="button"
                  className="trip-header-title-btn"
                  title="Trip details"
                  onClick={() => setShowDetails(true)}
                >
                  {snapshot.trip.title}
                </button>
              </h1>
            </div>
          )}
        </div>

        {snapshot && (
          <nav
            className="trip-workspace-tabs"
            role="tablist"
            aria-label="Trip sections"
            onKeyDown={(event) => {
              if (event.key !== "ArrowLeft" && event.key !== "ArrowRight") return;
              const tabs = Array.from(
                event.currentTarget.querySelectorAll<HTMLButtonElement>("[role=tab]"),
              );
              const activeIndex = tabs.indexOf(document.activeElement as HTMLButtonElement);
              if (activeIndex < 0) return;
              event.preventDefault();
              const nextIndex =
                (activeIndex + (event.key === "ArrowRight" ? 1 : -1) + tabs.length) % tabs.length;
              tabs[nextIndex]?.focus();
              tabs[nextIndex]?.click();
            }}
          >
            <button
              type="button"
              role="tab"
              aria-selected={workspaceTab === "plan"}
              className={`trip-tab-btn ${workspaceTab === "plan" ? "trip-tab-btn--active" : ""}`}
              onClick={() => switchWorkspaceTab("plan")}
            >
              <ListIcon size={16} />
              <span>Plan</span>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={workspaceTab === "saved"}
              className={`trip-tab-btn ${workspaceTab === "saved" ? "trip-tab-btn--active" : ""}`}
              onClick={() => switchWorkspaceTab("saved")}
            >
              <BookmarkIcon size={16} />
              <span>Saved</span>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={workspaceTab === "bookings"}
              className={`trip-tab-btn ${workspaceTab === "bookings" ? "trip-tab-btn--active" : ""}`}
              onClick={() => switchWorkspaceTab("bookings")}
            >
              <TicketIcon size={16} />
              <span>Bookings</span>
            </button>
          </nav>
        )}

        <div className="trip-header-right" role="toolbar" aria-label="Trip controls">
          {!online && (
            <span className="trip-offline-badge" role="status">
              <WifiOffIcon size={14} />
              <span className="hide-on-phone">Offline</span>
            </span>
          )}
          {snapshot && (
            <TripMembersPopover
              key={tripId}
              trip={snapshot.trip}
              open={showShare}
              onOpenChange={(nextOpen) => {
                if (nextOpen) setTripMenuOpen(false);
                setShowShare(nextOpen);
              }}
              onMembershipChanged={() => void fetchSnapshot({ force: true, silent: true })}
              onLeftTrip={() => {
                setShowShare(false);
                onBack();
              }}
            />
          )}
          <div className="trip-options-anchor" ref={tripMenuRef}>
            <button
              type="button"
              className="trip-header-icon-btn"
              aria-label="Trip options"
              title="Trip options"
              aria-haspopup="menu"
              aria-expanded={tripMenuOpen}
              onClick={() => {
                setShowShare(false);
                setTripMenuOpen((prev) => !prev);
              }}
            >
              <MoreIcon size={18} />
            </button>
            {tripMenuOpen && (
              <div className="trip-options-popover" role="menu" aria-label="Trip options">
                {snapshot && (
                  <button
                    type="button"
                    role="menuitem"
                    className="trip-pop-item"
                    onClick={() => {
                      setTripMenuOpen(false);
                      setShowDetails(true);
                    }}
                  >
                    {canEdit ? <EditIcon size={16} /> : <InfoIcon size={16} />}
                    <span>{canEdit ? "Edit trip details" : "Trip details"}</span>
                  </button>
                )}
                <button
                  type="button"
                  role="menuitem"
                  className="trip-pop-item"
                  onClick={() => {
                    setTripMenuOpen(false);
                    navigateWithUnsavedGuard(onBack);
                  }}
                >
                  <ArrowLeftIcon size={16} />
                  <span>All trips</span>
                </button>
                <div className="trip-pop-sep" role="separator" />
                <button
                  type="button"
                  role="menuitem"
                  className="trip-pop-item"
                  onClick={() => {
                    setTripMenuOpen(false);
                    navigateWithUnsavedGuard(onSettings);
                  }}
                >
                  <SlidersIcon size={16} />
                  <span>Settings</span>
                </button>
                <button
                  type="button"
                  role="menuitem"
                  className="trip-pop-item"
                  onClick={() => {
                    setTripMenuOpen(false);
                    void signOut();
                  }}
                >
                  <LogOutIcon size={16} />
                  <span>Sign out</span>
                </button>
              </div>
            )}
          </div>
        </div>
      </header>

      <main
        id="main-content"
        className={isPlanMode ? "trip-workspace-main trip-workspace-main--plan" : "trip-workspace-main"}
      >
        {loading ? (
          <div className="container trip-tab-page">
            <section className="trip-overview-card" aria-busy="true" aria-label="Loading trip">
              <div className="skeleton-line skeleton-line--title" />
              <div className="skeleton-line skeleton-line--meta" />
              <div className="skeleton-line skeleton-line--body" />
            </section>
          </div>
        ) : notFound ? (
          <div className="container trip-tab-page">
            <section className="empty-journal-card">
              <h1 className="empty-journal-title">Trip not found</h1>
              <p className="empty-journal-copy">
                This trip may have been deleted on another device, or the link is no longer valid.
              </p>
              <button type="button" className="btn btn-primary" onClick={onBack}>
                <ArrowLeftIcon size={18} />
                <span>Back to trips</span>
              </button>
            </section>
          </div>
        ) : loadError && !snapshot ? (
          <div className="container trip-tab-page">
            <section className="empty-journal-card">
              <AlertIcon size={36} />
              <h1 className="empty-journal-title">Could not load trip</h1>
              <p className="empty-journal-copy">{loadError}</p>
              <div className="dialog-actions">
                <button type="button" className="btn btn-secondary" onClick={onBack}>
                  Back to trips
                </button>
                <button
                  type="button"
                  className="btn btn-primary"
                  onClick={() => void fetchSnapshot({ force: true })}
                >
                  <RefreshIcon size={16} />
                  <span>Try again</span>
                </button>
              </div>
            </section>
          </div>
        ) : snapshot ? (
          <>
            {hasFeedback && (
              <div
                className={`trip-feedback-host ${isPlanMode ? "trip-feedback-host--floating" : "container"}`}
                aria-live="polite"
              >
                {!online && (
                  <div className="inline-banner inline-banner--connection" role="status">
                    <WifiOffIcon size={18} />
                    <span>You are offline. Changes cannot be saved until you reconnect.</span>
                  </div>
                )}

                {conflictNotice && (
                  <div className="conflict-card" role="alert">
                    <div className="conflict-card-header">
                      <AlertIcon size={20} />
                      <div>
                        <h2 className="conflict-card-title">Itinerary updated on another device</h2>
                        <p className="conflict-card-copy">{conflictNotice}</p>
                      </div>
                    </div>
                    <div className="conflict-card-actions">
                      <button
                        type="button"
                        className="btn btn-primary"
                        onClick={() => void fetchSnapshot({ force: true })}
                        disabled={refreshing}
                      >
                        <RefreshIcon size={16} />
                        <span>{refreshing ? "Reloading..." : "Reload latest itinerary"}</span>
                      </button>
                    </div>
                  </div>
                )}

                {actionError && (
                  <div className="inline-banner inline-banner--error" role="alert">
                    <AlertIcon size={18} />
                    <span>{actionError}</span>
                  </div>
                )}

                {mapWriteError && (
                  <div className="inline-banner inline-banner--error" role="alert">
                    <span>{mapWriteError}</span>
                    {mapConflict && (
                      <button
                        className="btn-link"
                        type="button"
                        disabled={refreshing}
                        onClick={() => void reloadMapChanges()}
                      >
                        Reload trip
                      </button>
                    )}
                  </div>
                )}

                {statusMessage && (
                  <div className="inline-banner inline-banner--info" role="status">
                    <span>{statusMessage}</span>
                  </div>
                )}
              </div>
            )}

            {showPlanWorkspace && (
              <TripPlanWorkspace
                onHideMap={() => {
                  setMapOpen(false);
                  setSavedInitialPlaceId(undefined);
                }}
                panelMode={workspaceTab === "saved" ? "saved" : "plan"}
                phoneView={phoneView}
                onPhoneViewChange={updatePhoneView}
                initialCamera={mapCameraRef.current}
                onCameraSnapshotChange={(cam) => {
                  mapCameraRef.current = cam;
                }}
                onSetDates={() => setShowDetails(true)}
                onGoToSaved={() => switchWorkspaceTab("saved")}
                savedScrollTop={
                  workspaceTab === "saved"
                    ? panelScrollRef.current.saved
                    : panelScrollRef.current.plan
                }
                onScrollTopChange={(tab, top) => {
                  panelScrollRef.current[tab] = top;
                }}
                savedFilter={savedFilter}
                onSavedFilterChange={setSavedFilter}
                savedSearch={savedSearch}
                onSavedSearchChange={setSavedSearch}
                focusSearchToken={workspaceTab === "saved" ? savedFocusSearchToken : undefined}
                initialSavedPlaceId={workspaceTab === "saved" ? savedInitialPlaceId : undefined}
                retainedPlaceSelections={mapPlaceSelectionsRef.current}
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
                travelLegsByPairKey={travel.legsByPairKey}
                travelLegsByDate={travel.legsByDate}
                originsByDate={travel.originsByDate}
                keptConflicts={keptConflicts}
                onKeepConflict={handleKeepConflict}
                autoTravelEnabled={travel.enabled}
                onSetTravelMode={travel.setMode}
                onToggleAutoTravel={travel.toggle}
                onEditDay={(slot) => setEditingDay(slot)}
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
                onAddChoice={(dayDate, choice) => handleAddChoice(dayDate, choice, "itinerary")}
                onAddStop={(dayDate, defaultCategory) =>
                  setStopEditor({ mode: "create", defaultDayDate: dayDate, defaultCategory })
                }
                onChangeOrigin={(dayDate, resolved) => setDayOriginEditor({ dayDate, resolved })}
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
                  setStopEditor({ mode: "edit", stop, initialLocation, showCoordinates: true });
                }}
                onAddLocation={(initialLocation, defaultDayDate) =>
                  setStopEditor({ mode: "create", initialLocation, defaultDayDate })
                }
                onAddedSavedPlace={selectDay}
              />
            )}

            {wide && workspaceTab === "saved" && !mapOpen && (
              <TripSavedPlacesTab
                api={api}
                snapshot={snapshot}
                days={daySlots}
                defaultDay={defaultAddDayDate}
                isUndated={undatedEmpty}
                onSetDates={() => setShowDetails(true)}
                mapsConfig={maps.config}
                filter={savedFilter}
                onFilterChange={setSavedFilter}
                search={savedSearch}
                onSearchChange={setSavedSearch}
                online={online}
                busy={mutating}
                canEdit={canEdit}
                feedback={mapWriteError}
                reload={mapConflict ? reloadMapChanges : undefined}
                write={writeMapChange}
                onShowMap={(targetPlace) => {
                  setSavedInitialPlaceId(targetPlace?.id);
                  setMapOpen(true);
                }}
                onSaveAPlace={() => {
                  setSavedInitialPlaceId(undefined);
                  setMapOpen(true);
                  setSavedFocusSearchToken((prev) => prev + 1);
                }}
                onViewStop={(stop) => {
                  setSelectedDay(stop.dayDate);
                  const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
                  if (point) setSelection({ stopId: stop.id, point });
                  focusStopInDom(stop, false);
                }}
              />
            )}

            {wide && workspaceTab === "plan" && !mapOpen && (
              <TripItineraryTab
                snapshot={snapshot}
                daySlots={daySlots}
                revision={snapshot.trip.revision}
                tripZone={snapshot.trip.homeTimeZone}
                tripStartDate={snapshot.trip.startDate}
                tripEndDate={snapshot.trip.endDate}
                isUndated={undatedEmpty}
                tripBookings={snapshot.bookings ?? []}
                travelLegs={travel.legs}
                travelLegsByPairKey={travel.legsByPairKey}
                travelLegsByDate={travel.legsByDate}
                originsByDate={travel.originsByDate}
                keptConflicts={keptConflicts}
                onKeepConflict={handleKeepConflict}
                autoTravelEnabled={travel.enabled}
                onSetTravelMode={travel.setMode}
                onToggleAutoTravel={travel.toggle}
                onReorder={handleReorderTo}
                activeSelectedDay={activeSelectedDay}
                totalStops={totalStops}
                defaultAddDayDate={defaultAddDayDate}
                busy={mutating}
                canEdit={canEdit}
                selectedStopId={selection?.stopId}
                mapsConfig={maps.config}
                onSelectDay={selectDay}
                onAddChoice={(dayDate, choice) => handleAddChoice(dayDate, choice, "itinerary")}
                onAddStop={(dayDate, defaultCategory) =>
                  setStopEditor({ mode: "create", defaultDayDate: dayDate, defaultCategory })
                }
                onChangeOrigin={(dayDate, resolved) => setDayOriginEditor({ dayDate, resolved })}
                onOpenStay={openStay}
                onOpenTransport={openTransport}
                onSetDates={() => setShowDetails(true)}
                onGoToSaved={() => switchWorkspaceTab("saved")}
                onEditDay={(slot) => setEditingDay(slot)}
                onSortDayByTime={(slot) => void handleSortDayByTime(slot)}
                onOpenBooking={openBooking}
                onShowOnMap={showOnMap}
                onLocate={locateStop}
                onEdit={(stop) => setStopEditor({ mode: "edit", stop })}
                onMoveUp={(stop) => void handleReorder(stop, -1)}
                onMoveDown={(stop) => void handleReorder(stop, 1)}
                onMoveDay={(stop) => setMovingStop({ stop })}
                onDelete={(stop) => {
                  setDeleteStopError(null);
                  setDeletingStop(stop);
                }}
              />
            )}

            {wide && !mapOpen && (workspaceTab === "plan" || workspaceTab === "saved") && (
              <button
                type="button"
                className="plan-map-edge-toggle plan-map-edge-toggle--show"
                aria-label="Show map"
                title="Show map"
                data-tooltip="Show map"
                onClick={() => {
                  setSavedInitialPlaceId(undefined);
                  setMapOpen(true);
                }}
              >
                <ChevronLeftIcon size={17} />
                <MapIcon size={17} />
              </button>
            )}

            {workspaceTab === "bookings" && (
              <TripBookingsTab
                api={api}
                snapshot={snapshot}
                onSnapshot={applySnapshot}
                online={online}
                daySlots={daySlots}
                canEdit={canEdit}
                selectedBookingId={selectedBookingId}
                selectedStopId={bookingStopId}
                onAddStay={(dayDate) => handleAddChoice(dayDate, "stay", "bookings")}
                onEditStay={(stay) => setStayEditor({ mode: "edit", stay })}
                onAddTransport={(dayDate) => handleAddChoice(dayDate, "transport", "bookings")}
                onEditTransport={(transport) => setTransportEditor({ mode: "edit", transport })}
                filter={bookingsFilter}
                onFilterChange={setBookingsFilter}
                onSelectBooking={updateBookingSelection}
                onEditStop={(stop) => setStopEditor({ mode: "edit", stop })}
                onShowOnMap={showOnMap}
                onViewStop={(stop) => {
                  setSelectedDay(stop.dayDate);
                  const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
                  if (point) setSelection({ stopId: stop.id, point });
                  focusStopInDom(stop, false);
                }}
                onReloadLatest={() => fetchSnapshot({ force: true })}
              />
            )}
          </>
        ) : null}
      </main>

      {showDetails && snapshot && (
        <Modal
          title={canEdit ? "Edit trip" : "Trip details"}
          subtitle={snapshot.trip.title}
          size="medium"
          onClose={() => navigateWithUnsavedGuard(() => setShowDetails(false))}
        >
          <TripDetailsTab
            key={snapshot.trip.id}
            embedded
            snapshot={snapshot}
            mapsConfig={maps.config}
            searchBias={workspaceSearchScope?.defaultArea?.center ?? coordinates(snapshot.trip.destination)}
            basemap={basemap}
            autoTravelEnabled={travel.enabled}
            onToggleAutoTravel={travel.toggle}
            canEdit={canEdit}
            isOwner={isOwner}
            online={online}
            onToggleBasemap={handleToggleBasemap}
            onSaved={(updated) => {
              applySnapshot(updated);
              setDetailsDirty(false);
              flashStatus("Trip details saved.");
              setShowDetails(false);
            }}
            onReloadLatest={() => fetchSnapshot({ force: true })}
            onDeleteTrip={() => {
              setDeleteTripError(null);
              setShowDeleteTrip(true);
            }}
            onOpenShare={() => {
              setShowDetails(false);
              setShowShare(true);
            }}
            onDirtyChange={setDetailsDirty}
          />
        </Modal>
      )}

      {editingDay && snapshot && (
        <DayDetailsModal
          api={api}
          snapshot={snapshot}
          slot={editingDay}
          online={online}
          onClose={() => setEditingDay(null)}
          onSaved={(updated) => {
            applySnapshot(updated);
            setEditingDay(null);
            flashStatus("Day details saved.");
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}

      {pendingNavigation && (
        <ConfirmDialog
          title="Discard unsaved changes?"
          message="You have unsaved changes to your trip details. Leaving now will discard them."
          confirmLabel="Discard changes"
          cancelLabel="Keep editing"
          destructive
          onConfirm={() => {
            const action = pendingNavigation;
            setPendingNavigation(null);
            setDetailsDirty(false);
            action();
          }}
          onCancel={() => setPendingNavigation(null)}
        />
      )}

      {stopEditor && snapshot && (
        <StopFormModal
          scheduleSnapshot={snapshot}
          days={snapshot.days}
          savedPlaces={snapshot.savedPlaces ?? []}
          tripBookings={snapshot.bookings ?? []}
          estimatePreviewLegs={travel.estimatePreviewLegs}
          onTravelPreferenceSaved={online && canEdit ? applySnapshot : undefined}
          travelPreferences={snapshot.travelLegPreferences}
          mode={stopEditor.mode}
          trip={snapshot.trip}
          defaultDayDate={
            stopEditor.mode === "create" ? stopEditor.defaultDayDate : stopEditor.stop.dayDate
          }
          defaultCategory={stopEditor.mode === "create" ? stopEditor.defaultCategory : undefined}
          initialStop={stopEditor.mode === "edit" ? stopEditor.stop : undefined}
          initialLocation={stopEditor.initialLocation}
          initialSavedPlaceId={
            stopEditor.mode === "create" ? stopEditor.initialSavedPlaceId : undefined
          }
          revealCoordinates={stopEditor.mode === "edit" && stopEditor.showCoordinates}
          mapsConfig={maps.config}
          searchScope={stopEditorSearchScope}
          searchBias={stopEditorSearchScope?.defaultArea?.center ?? coordinates(snapshot.trip.destination)}
          onClose={() => setStopEditor(null)}
          onOpenBooking={openBooking}
          onMoveStop={(stop) => setMovingStop({ stop })}
          onSaved={(updated, savedStop) => {
            setStopEditor(null);
            applySnapshot(updated);
            if (stopEditor.initialLocation || selection?.stopId === savedStop.id) {
              const point =
                coordinates(savedStop.location) ?? coordinates(savedStop.arrivalLocation);
              setSelection(point ? { stopId: savedStop.id, point } : undefined);
            }
            if (activeSelectedDay !== "all" && selectedDay !== savedStop.dayDate) {
              setSelectedDay(savedStop.dayDate);
            }
            flashStatus(
              stopEditor.mode === "create"
                ? `Added "${savedStop.title}".`
                : `Saved "${savedStop.title}".`,
            );
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}

      {stayEditor && snapshot && (
        <StayFormModal
          mode={stayEditor.mode}
          trip={snapshot.trip}
          savedPlaces={snapshot.savedPlaces ?? []}
          tripBookings={snapshot.bookings ?? []}
          defaultCheckInDate={
            stayEditor.mode === "create" ? stayEditor.defaultCheckInDate : undefined
          }
          initialStay={stayEditor.mode === "edit" ? stayEditor.stay : undefined}
          mapsConfig={maps.config}
          searchScope={workspaceSearchScope}
          searchBias={workspaceSearchScope?.defaultArea?.center ?? coordinates(snapshot.trip.destination)}
          onClose={() => setStayEditor(null)}
          onSaved={(updated, savedStay) => {
            setStayEditor(null);
            applySnapshot(updated);
            flashStatus(
              stayEditor.mode === "create"
                ? `Added stay "${savedStay.title}".`
                : `Saved stay "${savedStay.title}".`,
            );
          }}
          onDeleted={(updated) => {
            setStayEditor(null);
            applySnapshot(updated);
            flashStatus("Removed stay.");
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}

      {transportEditor && snapshot && (
        <TransportFormModal
          mode={transportEditor.mode}
          trip={snapshot.trip}
          savedPlaces={snapshot.savedPlaces ?? []}
          tripBookings={snapshot.bookings ?? []}
          defaultDate={transportEditor.mode === "create" ? transportEditor.defaultDate : undefined}
          defaultShowOnItinerary={
            transportEditor.mode === "create" ? transportEditor.defaultShowOnItinerary : undefined
          }
          initialTransport={
            transportEditor.mode === "edit" ? transportEditor.transport : undefined
          }
          mapsConfig={maps.config}
          searchScope={workspaceSearchScope}
          searchBias={workspaceSearchScope?.defaultArea?.center ?? coordinates(snapshot.trip.destination)}
          onClose={() => setTransportEditor(null)}
          onSaved={(updated, savedTransport) => {
            setTransportEditor(null);
            applySnapshot(updated);
            flashStatus(
              transportEditor.mode === "create"
                ? `Added "${savedTransport.title}".`
                : `Saved "${savedTransport.title}".`,
            );
          }}
          onDeleted={(updated) => {
            setTransportEditor(null);
            applySnapshot(updated);
            flashStatus("Removed transportation.");
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}

      {dayOriginEditor && snapshot && (
        <DayOriginModal
          snapshot={snapshot}
          dayDate={dayOriginEditor.dayDate}
          resolved={dayOriginEditor.resolved}
          savedPlaces={snapshot.savedPlaces ?? []}
          mapsConfig={maps.config}
          searchScope={workspaceSearchScope}
          searchBias={workspaceSearchScope?.defaultArea?.center ?? coordinates(snapshot.trip.destination)}
          onClose={() => setDayOriginEditor(null)}
          onSaved={(updated) => {
            setDayOriginEditor(null);
            applySnapshot(updated);
            flashStatus("Updated day starting point.");
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}

      {movingStop && snapshot && (
        <MoveStopModal
          snapshot={snapshot}
          daySlots={daySlots}
          stop={movingStop.stop}
          estimatePreviewLegs={travel.estimatePreviewLegs}
          onTravelPreferenceSaved={online && canEdit ? applySnapshot : undefined}
          travelPreferences={snapshot.travelLegPreferences}
          initialTargetDay={movingStop.initialTargetDay}
          initialTargetPosition={movingStop.initialTargetPosition}
          onClose={() => setMovingStop(null)}
          onMoved={(updated, targetDayDate) => {
            const movedTitle = movingStop.stop.title;
            setMovingStop(null);
            applySnapshot(updated);
            if (activeSelectedDay !== "all") {
              setSelectedDay(targetDayDate);
            }
            flashStatus(`Moved "${movedTitle}" to ${formatLocalDateLong(targetDayDate)}.`);
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}

      {deletingStop && (
        <ConfirmDialog
          title="Delete stop?"
          message={
            deletingStopHasBookings
              ? `Remove "${deletingStop.title}" from this itinerary? Any linked bookings and passes will stay available in Bookings.`
              : `Remove "${deletingStop.title}" from this itinerary? This cannot be undone.`
          }
          confirmLabel="Delete stop"
          destructive
          busy={mutating}
          error={deleteStopError}
          onConfirm={() => void handleDeleteStopConfirm()}
          onCancel={() => setDeletingStop(null)}
        />
      )}

      {showDeleteTrip && snapshot && (
        <ConfirmDialog
          title="Delete trip?"
          message={`Delete "${snapshot.trip.title}" along with all ${totalStops} ${
            totalStops === 1 ? "stop" : "stops"
          } and bookings? This cannot be undone.`}
          confirmLabel="Delete trip"
          destructive
          busy={mutating}
          error={deleteTripError}
          onConfirm={() => void handleDeleteTripConfirm()}
          onCancel={() => setShowDeleteTrip(false)}
        />
      )}
    </div>
  );
}
