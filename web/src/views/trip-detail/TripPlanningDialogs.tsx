import type { Dispatch,SetStateAction } from "react";
import type { TripSnapshot } from "../../api/types";
import { MoveStopModal } from "../../components/MoveStopModal";
import { StopFormModal } from "../../components/StopFormModal";
import { DayOriginModal } from "../../components/trip/DayOriginModal";
import { StayFormModal } from "../../components/trip/StayFormModal";
import { TransportFormModal } from "../../components/trip/TransportFormModal";
import { formatLocalDateLong,type TripDaySlot } from "../../lib/dates";
import { coordinates,useMapsConfig } from "../../lib/maps";
import type { ResolvedTripSearchScope } from "../../lib/searchScope";
import { useDayTravel } from "../../lib/useDayTravel";
import type {
DayOriginEditorState,
FetchTripSnapshot,
MoveStopState,
StayEditorState,
StopEditorState,
StopSelection,
TransportEditorState,
} from "./types";

interface TripPlanningDialogsProps {
  stopEditor: StopEditorState | null;
  snapshot: TripSnapshot | null;
  travel: ReturnType<typeof useDayTravel>;
  online: boolean;
  canEdit: boolean;
  applySnapshot: (next: TripSnapshot) => void;
  maps: ReturnType<typeof useMapsConfig>;
  stopEditorSearchScope: ResolvedTripSearchScope | undefined;
  setStopEditor: Dispatch<SetStateAction<StopEditorState | null>>;
  onGapVisitSaved: () => void;
  openBooking: (bookingId: string, stopId?: string) => void;
  setMovingStop: Dispatch<SetStateAction<MoveStopState | null>>;
  selection: StopSelection | undefined;
  setSelection: Dispatch<SetStateAction<StopSelection | undefined>>;
  activeSelectedDay: string | undefined;
  selectedDay: string | undefined;
  setSelectedDay: Dispatch<SetStateAction<string | undefined>>;
  flashStatus: (message: string) => void;
  fetchSnapshot: FetchTripSnapshot;
  stayEditor: StayEditorState | null;
  workspaceSearchScope: ResolvedTripSearchScope | undefined;
  setStayEditor: Dispatch<SetStateAction<StayEditorState | null>>;
  transportEditor: TransportEditorState | null;
  setTransportEditor: Dispatch<SetStateAction<TransportEditorState | null>>;
  dayOriginEditor: DayOriginEditorState | null;
  setDayOriginEditor: Dispatch<SetStateAction<DayOriginEditorState | null>>;
  movingStop: MoveStopState | null;
  daySlots: TripDaySlot[];
}

export function TripPlanningDialogs({
  stopEditor,
  snapshot,
  travel,
  online,
  canEdit,
  applySnapshot,
  maps,
  stopEditorSearchScope,
  setStopEditor,
  onGapVisitSaved,
  openBooking,
  setMovingStop,
  selection,
  setSelection,
  activeSelectedDay,
  selectedDay,
  setSelectedDay,
  flashStatus,
  fetchSnapshot,
  stayEditor,
  workspaceSearchScope,
  setStayEditor,
  transportEditor,
  setTransportEditor,
  dayOriginEditor,
  setDayOriginEditor,
  movingStop,
  daySlots,
}: TripPlanningDialogsProps) {
  return (
    <>
      {stopEditor && snapshot && (
        <StopFormModal
          scheduleSnapshot={snapshot}
          days={snapshot.days}
          savedPlaces={snapshot.savedPlaces ?? []}
          tripBookings={snapshot.bookings ?? []}
          estimatePreviewLegs={travel.estimatePreviewLegs}
          onTravelPreferenceSaved={
            online && canEdit && !(stopEditor.mode === "create" && stopEditor.gapVisit) ? applySnapshot : undefined
          }
          travelPreferences={snapshot.travelLegPreferences}
          mode={stopEditor.mode}
          trip={snapshot.trip}
          defaultDayDate={
            stopEditor.mode === "create"
              ? stopEditor.defaultDayDate
              : stopEditor.stop.dayDate
          }
          defaultCategory={
            stopEditor.mode === "create"
              ? stopEditor.defaultCategory
              : undefined
          }
          initialStop={stopEditor.mode === "edit" ? stopEditor.stop : undefined}
          initialLocation={stopEditor.initialLocation}
          initialSavedPlaceId={
            stopEditor.mode === "create"
              ? stopEditor.initialSavedPlaceId
              : undefined
          }
          initialPosition={
            stopEditor.mode === "create" ? stopEditor.position : undefined
          }
          gapVisit={stopEditor.mode === "create" ? stopEditor.gapVisit : undefined}
          revealCoordinates={
            stopEditor.mode === "edit" && stopEditor.showCoordinates
          }
          mapsConfig={maps.config}
          searchScope={stopEditorSearchScope}
          searchBias={
            stopEditorSearchScope?.defaultArea?.center ??
            coordinates(snapshot.trip.destination)
          }
          onClose={() => setStopEditor(null)}
          onOpenBooking={openBooking}
          onMoveStop={(stop) => setMovingStop({ stop })}
          onSaved={(updated, savedStop) => {
            setStopEditor(null);
            if (stopEditor.mode === "create" && stopEditor.gapVisit) onGapVisitSaved();
            applySnapshot(updated);
            if (
              stopEditor.initialLocation ||
              selection?.stopId === savedStop.id
            ) {
              const point =
                coordinates(savedStop.location) ??
                coordinates(savedStop.arrivalLocation);
              setSelection(point ? { stopId: savedStop.id, point } : undefined);
            }
            if (
              activeSelectedDay !== "all" &&
              selectedDay !== savedStop.dayDate
            ) {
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
            stayEditor.mode === "create"
              ? stayEditor.defaultCheckInDate
              : undefined
          }
          initialStay={stayEditor.mode === "edit" ? stayEditor.stay : undefined}
          mapsConfig={maps.config}
          searchScope={workspaceSearchScope}
          searchBias={
            workspaceSearchScope?.defaultArea?.center ??
            coordinates(snapshot.trip.destination)
          }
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
          defaultDate={
            transportEditor.mode === "create"
              ? transportEditor.defaultDate
              : undefined
          }
          defaultShowOnItinerary={
            transportEditor.mode === "create"
              ? transportEditor.defaultShowOnItinerary
              : undefined
          }
          initialTransport={
            transportEditor.mode === "edit"
              ? transportEditor.transport
              : undefined
          }
          mapsConfig={maps.config}
          searchScope={workspaceSearchScope}
          searchBias={
            workspaceSearchScope?.defaultArea?.center ??
            coordinates(snapshot.trip.destination)
          }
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
          searchBias={
            workspaceSearchScope?.defaultArea?.center ??
            coordinates(snapshot.trip.destination)
          }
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
          onTravelPreferenceSaved={
            online && canEdit ? applySnapshot : undefined
          }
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
            flashStatus(
              `Moved "${movedTitle}" to ${formatLocalDateLong(targetDayDate)}.`,
            );
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}
    </>
  );
}
