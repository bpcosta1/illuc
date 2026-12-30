import type { Dispatch,SetStateAction } from "react";
import {
isApiError,
isStaleRevisionError,
type ApiClient,
} from "../../api/client";
import type { ItineraryStop,TripSnapshot } from "../../api/types";
import { sortStopsChronologically,type TripDaySlot } from "../../lib/dates";
import type { MoveStopState,StopSelection } from "./types";

interface CreateTripItineraryActionsProps {
  snapshot: TripSnapshot | null;
  mutating: boolean;
  daySlots: TripDaySlot[];
  setMovingStop: Dispatch<SetStateAction<MoveStopState | null>>;
  setMutating: Dispatch<SetStateAction<boolean>>;
  setActionError: Dispatch<SetStateAction<string | null>>;
  setConflictNotice: Dispatch<SetStateAction<string | null>>;
  api: ApiClient;
  applySnapshot: (next: TripSnapshot) => void;
  activeSelectedDay: string | undefined;
  selectDay: (day: string) => void;
  flashStatus: (message: string) => void;
  deletingStop: ItineraryStop | null;
  setDeleteStopError: Dispatch<SetStateAction<string | null>>;
  setDeletingStop: Dispatch<SetStateAction<ItineraryStop | null>>;
  selection: StopSelection | undefined;
  setSelection: Dispatch<SetStateAction<StopSelection | undefined>>;
  setDeleteTripError: Dispatch<SetStateAction<string | null>>;
  setShowDeleteTrip: Dispatch<SetStateAction<boolean>>;
  setShowDetails: Dispatch<SetStateAction<boolean>>;
  onBack: () => void;
}

export function createTripItineraryActions({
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
}: CreateTripItineraryActionsProps) {
  const handleReorderTo = async (
    stop: ItineraryStop,
    position: number,
    dayDate = stop.dayDate,
  ) => {
    if (!snapshot || mutating) return;
    const target = daySlots.find((slot) => slot.date === dayDate);
    const sameDay = dayDate === stop.dayDate;
    if (
      !target ||
      position < 0 ||
      position > target.stops.length - Number(sameDay)
    )
      return;
    if (sameDay && target.stops[position]?.id === stop.id) return;

    // Cross-day drag of a timed or booked stop opens the move preview dialog so the user reviews shifted times / bookings.
    const hasLinkedBookings =
      stop.bookings.length > 0 ||
      Boolean(
        snapshot.bookings?.some((booking) => booking.stopIds.includes(stop.id)),
      );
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
        setActionError(
          isApiError(err) ? err.message : "Could not reorder stops.",
        );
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
        setActionError(
          isApiError(err) ? err.message : "Could not sort stops by time.",
        );
      }
    } finally {
      setMutating(false);
    }
  };

  const handleReorder = (stop: ItineraryStop, direction: -1 | 1) => {
    const daySlot = daySlots.find((slot) => slot.date === stop.dayDate);
    const currentIndex =
      daySlot?.stops.findIndex((item) => item.id === stop.id) ?? -1;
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
        setDeleteStopError(
          isApiError(err) ? err.message : "Could not delete this stop.",
        );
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
        setDeleteTripError(
          isApiError(err) ? err.message : "Could not delete this trip.",
        );
      }
    } finally {
      setMutating(false);
    }
  };

  return {
    handleReorderTo,
    handleSortDayByTime,
    handleReorder,
    handleDeleteStopConfirm,
    handleDeleteTripConfirm,
  };
}
