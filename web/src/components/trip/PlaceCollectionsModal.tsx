import { useId, useState, type FormEvent } from "react";
import type { IllucApiClient } from "../../api/client";
import type { PlaceCollection, SavedPlace, TripSnapshot } from "../../api/types";
import type { TripWrite } from "../maps/tripWrite";
import { FolderIcon, PlusIcon } from "../Icons";
import { Modal } from "../Modal";
import {
  btnClass,
  dialogActionsClass,
  fieldClass,
  fieldHintClass,
  fieldLabelClass,
  formStackClass,
  inputClass,
  metaTextClass,
  mutedCopyClass,
} from "../uiClasses";

interface PlaceCollectionsModalProps {
  api: IllucApiClient;
  snapshot: TripSnapshot;
  place: SavedPlace;
  online: boolean;
  busy: boolean;
  feedback?: React.ReactNode;
  write: TripWrite;
  onClose: () => void;
}

export function PlaceCollectionsModal({
  api,
  snapshot,
  place,
  online,
  busy,
  feedback,
  write,
  onClose,
}: PlaceCollectionsModalProps) {
  const newNameId = useId();
  const [newName, setNewName] = useState("");
  const collections = snapshot.collections ?? [];

  const handleToggle = (collection: PlaceCollection) => {
    if (busy || !online) return;
    const isMember = collection.placeIds.includes(place.id);
    const nextPlaceIds = isMember
      ? collection.placeIds.filter((id) => id !== place.id)
      : [...collection.placeIds, place.id];
    void write(
      () =>
        api.updateCollection(snapshot.trip.id, collection.id, {
          expectedRevision: snapshot.trip.revision,
          name: collection.name,
          placeIds: nextPlaceIds,
        }),
      isMember
        ? `Removed "${place.location.name}" from ${collection.name}.`
        : `Added "${place.location.name}" to ${collection.name}.`,
    );
  };

  const handleCreate = (event: FormEvent) => {
    event.preventDefault();
    const trimmed = newName.trim();
    if (!trimmed || busy || !online) return;
    void write(
      () =>
        api.createCollection(snapshot.trip.id, {
          expectedRevision: snapshot.trip.revision,
          name: trimmed,
          placeIds: [place.id],
        }),
      `Added "${place.location.name}" to ${trimmed}.`,
    ).then((ok) => {
      if (ok) setNewName("");
    });
  };

  return (
    <Modal
      title="Add to collection"
      subtitle={place.location.name}
      size="compact"
      onClose={() => {
        if (!busy) onClose();
      }}
      footer={
        <div className={dialogActionsClass}>
          <button type="button" className={btnClass("primary")} onClick={onClose} disabled={busy}>
            Done
          </button>
        </div>
      }
    >
      <div className={formStackClass}>
        {feedback}
        {collections.length > 0 ? (
          <ul className="list-none m-0 p-0 flex flex-col gap-1" aria-label="Trip collections">
            {collections.map((collection) => {
              const checked = collection.placeIds.includes(place.id);
              return (
                <li key={collection.id}>
                  <label className="flex items-center gap-2.5 min-h-11 px-2.5 py-0 rounded-[10px] cursor-pointer [&:hover]:bg-surface-subtle">
                    <input
                      type="checkbox"
                      checked={checked}
                      disabled={busy || !online}
                      onChange={() => handleToggle(collection)}
                    />
                    <FolderIcon size={16} />
                    <span className="flex-1 min-w-0 font-[550] wrap-anywhere">{collection.name}</span>
                    <span className={`${metaTextClass} tabular-nums`}>{collection.placeIds.length}</span>
                  </label>
                </li>
              );
            })}
          </ul>
        ) : (
          <p className={mutedCopyClass}>
            Create a collection like Breakfast or Rainy day to group saved places.
          </p>
        )}

        <form className="flex items-stretch gap-2 [&_.input]:flex-1 [&_.input]:min-w-0" onSubmit={handleCreate}>
          <label htmlFor={newNameId} className="sr-only">
            New collection name
          </label>
          <input
            id={newNameId}
            type="text"
            className={inputClass()}
            value={newName}
            onChange={(event) => setNewName(event.target.value)}
            placeholder="New collection name..."
            maxLength={80}
            disabled={busy || !online}
          />
          <button
            type="submit"
            className={btnClass("secondary", { compact: true })}
            disabled={busy || !online || !newName.trim()}
          >
            <PlusIcon size={15} />
            <span>Create</span>
          </button>
        </form>
      </div>
    </Modal>
  );
}

interface CollectionEditorModalProps {
  api: IllucApiClient;
  snapshot: TripSnapshot;
  collection?: PlaceCollection;
  online: boolean;
  busy: boolean;
  feedback?: React.ReactNode;
  write: TripWrite;
  onClose: () => void;
  onSaved?: (collectionName: string) => void;
}

export function CollectionEditorModal({
  api,
  snapshot,
  collection,
  online,
  busy,
  feedback,
  write,
  onClose,
  onSaved,
}: CollectionEditorModalProps) {
  const inputId = useId();
  const [name, setName] = useState(collection?.name ?? "");

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    const trimmed = name.trim();
    if (!trimmed || busy || !online) return;
    const request = collection
      ? () =>
          api.updateCollection(snapshot.trip.id, collection.id, {
            expectedRevision: snapshot.trip.revision,
            name: trimmed,
            placeIds: collection.placeIds,
          })
      : () =>
          api.createCollection(snapshot.trip.id, {
            expectedRevision: snapshot.trip.revision,
            name: trimmed,
            placeIds: [],
          });
    void write(
      request,
      collection ? `Renamed collection to "${trimmed}".` : `Created collection "${trimmed}".`,
    ).then((ok) => {
      if (ok) {
        onSaved?.(trimmed);
        onClose();
      }
    });
  };

  return (
    <Modal
      title={collection ? "Rename collection" : "New collection"}
      size="compact"
      onClose={() => {
        if (!busy) onClose();
      }}
      footer={
        <div className={dialogActionsClass}>
          <button type="button" className={btnClass("secondary")} onClick={onClose} disabled={busy}>
            Cancel
          </button>
          <button
            type="submit"
            form={`${inputId}-form`}
            className={btnClass("primary")}
            disabled={busy || !online || !name.trim()}
          >
            {collection ? "Save name" : "Create collection"}
          </button>
        </div>
      }
    >
      <form id={`${inputId}-form`} className={formStackClass} onSubmit={handleSubmit}>
        {feedback}
        <div className={fieldClass}>
          <label htmlFor={inputId} className={fieldLabelClass}>
            Collection name
          </label>
          <input
            id={inputId}
            type="text"
            className={inputClass()}
            value={name}
            onChange={(event) => setName(event.target.value)}
            placeholder="e.g. Breakfast, Rainy day, Kid-friendly"
            maxLength={80}
            required
          />
          <p className={fieldHintClass}>
            A saved place can belong to multiple collections.
          </p>
        </div>
      </form>
    </Modal>
  );
}
