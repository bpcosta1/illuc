import type { Dispatch,SetStateAction } from "react";
import type { ApiClient } from "../../api/client";
import type { TripSnapshot } from "../../api/types";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { Modal } from "../../components/Modal";
import { DayDetailsModal } from "../../components/trip/DayDetailsEditor";
import { ShareItineraryModal } from "../../components/trip/ShareItineraryModal";
import { TripDetailsTab } from "../../components/trip/TripDetailsTab";
import { TripSettingsModal } from "../../components/trip/TripSettingsModal";
import type { TripDaySlot } from "../../lib/dates";
import { coordinates,useMapsConfig } from "../../lib/maps";
import type { ResolvedTripSearchScope } from "../../lib/searchScope";
import type { FetchTripSnapshot } from "./types";

interface TripDetailsDialogsProps {
  showDetails: boolean;
  snapshot: TripSnapshot | null;
  canEdit: boolean;
  navigateWithUnsavedGuard: (action: () => void) => void;
  setShowDetails: Dispatch<SetStateAction<boolean>>;
  maps: ReturnType<typeof useMapsConfig>;
  workspaceSearchScope: ResolvedTripSearchScope | undefined;
  isOwner: boolean;
  online: boolean;
  applySnapshot: (next: TripSnapshot) => void;
  setDetailsDirty: Dispatch<SetStateAction<boolean>>;
  flashStatus: (message: string) => void;
  fetchSnapshot: FetchTripSnapshot;
  setDeleteTripError: Dispatch<SetStateAction<string | null>>;
  setShowDeleteTrip: Dispatch<SetStateAction<boolean>>;
  showTripSettings: boolean;
  setShowTripSettings: Dispatch<SetStateAction<boolean>>;
  daySlots: TripDaySlot[];
  selectedDay: string;
  sharingDay: TripDaySlot | null;
  setSharingDay: Dispatch<SetStateAction<TripDaySlot | null>>;
  editingDay: TripDaySlot | null;
  api: ApiClient;
  setEditingDay: Dispatch<SetStateAction<TripDaySlot | null>>;
  pendingNavigation: (() => void) | null;
  setPendingNavigation: Dispatch<SetStateAction<(() => void) | null>>;
}

export function TripDetailsDialogs({
  showDetails,
  snapshot,
  canEdit,
  navigateWithUnsavedGuard,
  setShowDetails,
  maps,
  workspaceSearchScope,
  isOwner,
  online,
  applySnapshot,
  setDetailsDirty,
  flashStatus,
  fetchSnapshot,
  setDeleteTripError,
  setShowDeleteTrip,
  showTripSettings,
  setShowTripSettings,
  daySlots,
  selectedDay,
  sharingDay,
  setSharingDay,
  editingDay,
  api,
  setEditingDay,
  pendingNavigation,
  setPendingNavigation,
}: TripDetailsDialogsProps) {
  return (
    <>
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
            searchBias={
              workspaceSearchScope?.defaultArea?.center ??
              coordinates(snapshot.trip.destination)
            }
            canEdit={canEdit}
            isOwner={isOwner}
            online={online}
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
            onDirtyChange={setDetailsDirty}
          />
        </Modal>
      )}

      {showTripSettings && snapshot && (
        <TripSettingsModal
          snapshot={snapshot}
          daySlots={daySlots}
          selectedDay={selectedDay}
          onClose={() => setShowTripSettings(false)}
        />
      )}

      {sharingDay && snapshot && (
        <ShareItineraryModal
          snapshot={snapshot}
          daySlots={daySlots}
          initialDayDate={sharingDay.date}
          onClose={() => setSharingDay(null)}
        />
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
    </>
  );
}
