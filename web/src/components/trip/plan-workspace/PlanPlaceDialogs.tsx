import type { Dispatch,JSX,SetStateAction } from "react";
import type { IllucApiClient } from "../../../api/client";
import type {
MapsConfig,
PinnedLocation,
SavedPlace,
TripSnapshot,
} from "../../../api/types";
import { formatLocalDateLong,type TripDaySlot } from "../../../lib/dates";
import type { PoiVisual } from "../../../lib/mapPoi";
import { ConfirmDialog } from "../../ConfirmDialog";
import { Modal } from "../../Modal";
import { ChoiceField,MomentField } from "../../Pickers";
import { PlaceEditor } from "../../maps/PlaceEditor";
import type { TripWrite } from "../../maps/tripWrite";
import {
CollectionEditorModal,
PlaceCollectionsModal,
} from "../PlaceCollectionsModal";
import type { SavedPlacesFilter } from "../SavedPlaceControls";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import {
  btnClass,
  btnLinkClass,
  checkboxRowClass,
  fieldClass,
  fieldHintClass,
  fieldLabelClass,
  formStackClass,
} from "../../uiClasses";
import type { CollectionEditor,DeletePlace,EditPlace } from "./types";

interface PlanPlaceDialogsProps {
  edit: EditPlace | undefined;
  api: IllucApiClient;
  place: PinnedLocation | undefined;
  days: TripDaySlot[];
  defaultDay: string;
  capabilities: MapsConfig["capabilities"] | undefined;
  busy: boolean;
  online: TripPlanWorkspaceProps["online"];
  modalFeedback: JSX.Element;
  setEdit: Dispatch<SetStateAction<EditPlace | undefined>>;
  setEditorMessage: Dispatch<SetStateAction<string>>;
  onAddLocation: TripPlanWorkspaceProps["onAddLocation"];
  write: TripWrite;
  snapshot: TripSnapshot;
  setPlace: (
    location?: PinnedLocation,
    savedPlaceId?: string,
    visual?: PoiVisual,
    options?: { isDroppedPin?: boolean; clearSelection?: boolean },
  ) => void;
  placeVisual: PoiVisual | undefined;
  collectionsForPlace: SavedPlace | null;
  setCollectionsForPlace: Dispatch<SetStateAction<SavedPlace | null>>;
  collectionModal: CollectionEditor;
  setCollectionModal: Dispatch<SetStateAction<CollectionEditor>>;
  addingSaved: SavedPlace | undefined;
  setAddingSaved: Dispatch<SetStateAction<SavedPlace | undefined>>;
  targetDay: string;
  copyNoteOnAdd: boolean;
  isSavedMode: boolean;
  onAddedSavedPlace: TripPlanWorkspaceProps["onAddedSavedPlace"];
  setTargetDay: Dispatch<SetStateAction<string>>;
  dayFieldId: string;
  canEdit: boolean;
  onSetDates: TripPlanWorkspaceProps["onSetDates"];
  setCopyNoteOnAdd: Dispatch<SetStateAction<boolean>>;
  deleting: DeletePlace | undefined;
  setDeleting: Dispatch<SetStateAction<DeletePlace | undefined>>;
  placeSavedId: string | undefined;
  activeSavedFilter: SavedPlacesFilter;
  setActiveSavedFilter: (filter: SavedPlacesFilter) => void;
}

export function PlanPlaceDialogs({
  edit,
  api,
  place,
  days,
  defaultDay,
  capabilities,
  busy,
  online,
  modalFeedback,
  setEdit,
  setEditorMessage,
  onAddLocation,
  write,
  snapshot,
  setPlace,
  placeVisual,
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
  placeSavedId,
  activeSavedFilter,
  setActiveSavedFilter,
}: PlanPlaceDialogsProps) {
  return (
    <>
      {/* Modals */}
      {edit && (
        <PlaceEditor
          api={api}
          point={edit.point}
          place={edit.place}
          initial={edit.place ? undefined : place}
          days={days.map((slot) => slot.date)}
          defaultDay={defaultDay}
          savedPlaces={capabilities?.savedPlaces}
          reverseGeocoding={capabilities?.reverseGeocoding}
          busy={busy}
          online={online}
          feedback={modalFeedback}
          onClose={() => {
            setEdit(undefined);
            setEditorMessage("");
          }}
          onAdd={(location, dayDate) => {
            setEdit(undefined);
            onAddLocation(location, dayDate);
          }}
          onSave={async (location, notes) => {
            let updatedPlace: SavedPlace | undefined;
            const success = await write(
              async () => {
                const result = await api.writeSavedPlace(
                  snapshot.trip.id,
                  { expectedRevision: edit.revision, location, notes },
                  edit.place?.id,
                );
                updatedPlace = result.savedPlace;
                return result.snapshot;
              },
              edit.place ? "Saved place updated." : "Place saved to this trip.",
            );
            if (success) {
              setEditorMessage("");
              setEdit(undefined);
              if (updatedPlace) {
                setPlace(updatedPlace.location, updatedPlace.id, placeVisual, {
                  clearSelection: true,
                });
              } else {
                setPlace(undefined);
              }
            }
            return success;
          }}
        />
      )}

      {collectionsForPlace && (
        <PlaceCollectionsModal
          api={api}
          snapshot={snapshot}
          place={collectionsForPlace}
          online={online}
          busy={busy}
          feedback={modalFeedback}
          write={write}
          onClose={() => setCollectionsForPlace(null)}
        />
      )}

      {collectionModal && (
        <CollectionEditorModal
          api={api}
          snapshot={snapshot}
          collection={
            collectionModal.mode === "rename"
              ? collectionModal.collection
              : undefined
          }
          online={online}
          busy={busy}
          feedback={modalFeedback}
          write={write}
          onClose={() => setCollectionModal(null)}
        />
      )}

      {addingSaved && (
        <Modal
          title={`Add ${addingSaved.location.name} to a day`}
          onClose={() => {
            if (!busy) setAddingSaved(undefined);
          }}
        >
          <form
            className={formStackClass}
            onSubmit={(event) => {
              event.preventDefault();
              if (busy || !online || !targetDay) return;
              const target = addingSaved;
              const chosenDate = targetDay;
              const shouldCopy = copyNoteOnAdd;
              const slot = days.find((item) => item.date === chosenDate);
              const label = slot?.dayNumber
                ? `Day ${slot.dayNumber}`
                : formatLocalDateLong(chosenDate);
              void write(
                async () =>
                  (
                    await api.addSavedPlaceToItinerary(
                      snapshot.trip.id,
                      target.id,
                      {
                        expectedRevision: snapshot.trip.revision,
                        dayDate: chosenDate,
                        copyNotes: shouldCopy,
                      },
                    )
                  ).snapshot,
                `Added "${target.location.name}" to ${label}.`,
              ).then((success) => {
                if (success) {
                  setEditorMessage("");
                  setAddingSaved(undefined);
                  if (!isSavedMode) onAddedSavedPlace(chosenDate);
                }
              });
            }}
          >
            {modalFeedback}
            <div className={fieldClass}>
              {days.length ? (
                <ChoiceField
                  label="Itinerary day"
                  value={targetDay}
                  onChange={setTargetDay}
                  options={days.map(({ date, dayNumber }) => [
                    date,
                    dayNumber
                      ? `Day ${dayNumber} - ${formatLocalDateLong(date)}`
                      : formatLocalDateLong(date),
                  ])}
                />
              ) : (
                <>
                  <label className={fieldLabelClass} htmlFor={dayFieldId}>
                    Itinerary day
                  </label>
                  <MomentField
                    id={dayFieldId}
                    type="date"
                    value={targetDay}
                    onChange={setTargetDay}
                    required
                  />
                  <p className={fieldHintClass}>
                    Pick a date for this visit, or set your trip dates first.
                  </p>
                  {canEdit && onSetDates && (
                    <button
                      type="button"
                      className={btnLinkClass()}
                      onClick={() => {
                        setAddingSaved(undefined);
                        onSetDates();
                      }}
                    >
                      Set dates
                    </button>
                  )}
                </>
              )}
            </div>
            {addingSaved.notes && (
              <label className={checkboxRowClass}>
                <input
                  type="checkbox"
                  checked={copyNoteOnAdd}
                  onChange={(event) => setCopyNoteOnAdd(event.target.checked)}
                />
                <span>Copy saved research note into this visit</span>
              </label>
            )}
            <button
              className={btnClass("primary")}
              type="submit"
              disabled={busy || !online || !targetDay}
            >
              Add to itinerary
            </button>
          </form>
        </Modal>
      )}

      {deleting && (
        <ConfirmDialog
          title={
            deleting.place ? "Unsave place from trip?" : "Delete collection?"
          }
          message={
            deleting.place
              ? `Remove "${deleting.place.location.name}" from Saved and its collections? Existing itinerary visits stay intact.`
              : `Delete "${deleting.collection?.name}"? All saved places and itinerary visits stay intact.`
          }
          confirmLabel={deleting.place ? "Unsave" : "Delete collection"}
          destructive
          busy={busy || !online}
          onCancel={() => setDeleting(undefined)}
          onConfirm={() => {
            const target = deleting;
            void write(
              () =>
                target.place
                  ? api.deleteSavedPlace(
                      snapshot.trip.id,
                      target.place.id,
                      target.revision,
                    )
                  : api.deleteCollection(
                      snapshot.trip.id,
                      target.collection!.id,
                      target.revision,
                    ),
              target.place
                ? "Saved place removed."
                : `Deleted collection "${target.collection!.name}".`,
            ).then((success) => {
              if (success && target.place && placeSavedId === target.place.id) {
                setPlace(undefined);
              }
              if (
                success &&
                target.collection &&
                activeSavedFilter === `collection:${target.collection.id}`
              ) {
                setActiveSavedFilter("all");
              }
              setDeleting(undefined);
            });
          }}
        />
      )}
    </>
  );
}
