import { useRef, type Dispatch, type SetStateAction } from "react";
import { isStaleRevisionError } from "../../api/client";
import type { ItineraryStop, TripSnapshot } from "../../api/types";
import { coordinates, mapError } from "../../lib/maps";
import type {
  PhoneWorkspaceView,
  TripDestination,
  TripNavState,
} from "../../lib/tripWorkspaceNav";
import type { FetchTripSnapshot, StopSelection } from "./types";

interface TripMapActionsOptions {
  setSelectedDay: Dispatch<SetStateAction<string | undefined>>;
  setSelection: Dispatch<SetStateAction<StopSelection | undefined>>;
  setLocatingStop: Dispatch<SetStateAction<ItineraryStop | undefined>>;
  syncHistory: (next: TripNavState, mode?: "push" | "replace") => void;
  workspaceTab: TripDestination;
  phoneView: PhoneWorkspaceView;
  selectedBookingId: string | undefined;
  bookingStopId: string | undefined;
  setWorkspaceTab: Dispatch<SetStateAction<TripDestination>>;
  wide: boolean;
  setMapOpen: Dispatch<SetStateAction<boolean | null>>;
  setPhoneView: Dispatch<SetStateAction<PhoneWorkspaceView>>;
  setMapConflict: Dispatch<SetStateAction<boolean>>;
  setMapWriteError: Dispatch<SetStateAction<string | undefined>>;
  mutating: boolean;
  setMutating: Dispatch<SetStateAction<boolean>>;
  applySnapshot: (next: TripSnapshot) => void;
  flashStatus: (message: string) => void;
  fetchSnapshot: FetchTripSnapshot;
}

export function useTripMapActions({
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
}: TripMapActionsOptions) {
  const mapWriteLock = useRef(false);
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
    const point =
      coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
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
    const point =
      coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
    if (point) setSelection({ stopId: stop.id, point });
  }

  function reportMapConflict() {
    setMapConflict(true);
    setMapWriteError(
      "The trip changed elsewhere. Reload the latest itinerary and review your changes.",
    );
  }

  async function writeMapChange(
    write: () => Promise<TripSnapshot>,
    message: string,
  ) {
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

  return {
    selectDay,
    focusStopInDom,
    showOnMap,
    locateStop,
    reportMapConflict,
    writeMapChange,
    reloadMapChanges,
  };
}
