import {
useCallback,
useEffect,
useMemo,
useRef,
useState,
type Dispatch,
type RefObject,
type SetStateAction
} from "react";
import type { TripSnapshot } from "../../api/types";
import { buildTripDaySlots } from "../../lib/dates";
import { coordinates } from "../../lib/maps";
import {
buildTripNavSearch,
parseTripNavSearch,
resolveInitialTripDestination,
type PhoneWorkspaceView,
type TripDestination,
type TripNavState,
} from "../../lib/tripWorkspaceNav";
import type { StopSelection } from "./types";

export function useTripNavigation(
  latestSnapshotRef: RefObject<TripSnapshot | null>,
  setSelection: Dispatch<SetStateAction<StopSelection | undefined>>,
) {
  const initialNav = useMemo(
    () => parseTripNavSearch(window.location.search),
    [],
  );
  const initialNavRef = useRef(initialNav);
  const urlHasExplicitTabRef = useRef(Boolean(initialNav.tab));
  const initialTabResolvedRef = useRef(false);

  const [workspaceTab, setWorkspaceTab] = useState<TripDestination>(
    initialNav.tab ?? "plan",
  );
  const [phoneView, setPhoneView] = useState<PhoneWorkspaceView>(
    initialNav.view ?? "list",
  );
  const [selectedBookingId, setSelectedBookingId] = useState<
    string | undefined
  >(initialNav.bookingId);
  const [bookingStopId, setBookingStopId] = useState<string | undefined>(
    initialNav.stopId,
  );
  const [selectedDay, setSelectedDay] = useState<string | undefined>(
    initialNav.day,
  );
  const [showDetails, setShowDetails] = useState(false);
  const [detailsDirty, setDetailsDirty] = useState(false);
  const [pendingNavigation, setPendingNavigation] = useState<
    (() => void) | null
  >(null);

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
      const fallbackTab = latestSnapshotRef.current
        ? resolveInitialTripDestination(
            latestSnapshotRef.current.trip,
            buildTripDaySlots(
              latestSnapshotRef.current.trip,
              latestSnapshotRef.current.days,
            ).length,
            undefined,
          )
        : "plan";
      setWorkspaceTab(parsed.tab ?? fallbackTab);
      setPhoneView(parsed.view ?? "list");
      setSelectedDay(parsed.day);
      setSelectedBookingId(parsed.bookingId);
      setBookingStopId(parsed.stopId);
      const stopId: unknown = event.state?.tripWorkspaceStopId;
      const stop =
        typeof stopId === "string"
          ? latestSnapshotRef.current?.days
              .flatMap((day) => day.stops)
              .find((candidate) => candidate.id === stopId)
          : undefined;
      const point =
        coordinates(stop?.location) ?? coordinates(stop?.arrivalLocation);
      setSelection(stop && point ? { stopId: stop.id, point } : undefined);
    };
    window.addEventListener("popstate", onPopState);
    return () => window.removeEventListener("popstate", onPopState);
  }, [latestSnapshotRef, setSelection]);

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
        const nextBooking =
          nextTab === "bookings" ? selectedBookingId : undefined;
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
    [
      phoneView,
      workspaceTab,
      selectedDay,
      selectedBookingId,
      bookingStopId,
      syncHistory,
    ],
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

  const resolveInitialTab = useCallback(
    (next: TripSnapshot) => {
      if (!initialTabResolvedRef.current) {
        initialTabResolvedRef.current = true;
        if (!urlHasExplicitTabRef.current) {
          const slotsCount = buildTripDaySlots(next.trip, next.days).length;
          const resolvedTab = resolveInitialTripDestination(
            next.trip,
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
    },
    [syncHistory],
  );

  return {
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
  };
}
