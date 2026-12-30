import type { Dispatch,SetStateAction } from "react";
import type { ItineraryStop,TripSnapshot } from "../../api/types";
import { ConfirmDialog } from "../../components/ConfirmDialog";

interface TripDeleteDialogsProps {
  deletingStop: ItineraryStop | null;
  deletingStopHasBookings: boolean;
  mutating: boolean;
  deleteStopError: string | null;
  handleDeleteStopConfirm: () => Promise<void>;
  setDeletingStop: Dispatch<SetStateAction<ItineraryStop | null>>;
  showDeleteTrip: boolean;
  snapshot: TripSnapshot | null;
  totalStops: number;
  deleteTripError: string | null;
  handleDeleteTripConfirm: () => Promise<void>;
  setShowDeleteTrip: Dispatch<SetStateAction<boolean>>;
}

export function TripDeleteDialogs({
  deletingStop,
  deletingStopHasBookings,
  mutating,
  deleteStopError,
  handleDeleteStopConfirm,
  setDeletingStop,
  showDeleteTrip,
  snapshot,
  totalStops,
  deleteTripError,
  handleDeleteTripConfirm,
  setShowDeleteTrip,
}: TripDeleteDialogsProps) {
  return (
    <>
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
    </>
  );
}
