import { useId, useMemo, useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type {
  ItineraryStop,
  MapsConfig,
  PlaceCollection,
  SavedPlace,
  TripSnapshot,
} from "../../api/types";
import { formatLocalDateLong, type TripDaySlot } from "../../lib/dates";
import { resolvePoiVisual } from "../../lib/mapPoi";
import { buildDirectionsUrl } from "../../lib/maps";
import { useDirectionsProvider } from "../../lib/theme";
import {
  buildSavedPlaceEntries,
  computeSavedFilterCounts,
  filterSavedPlaceEntries,
  formatPlaceSubtitle,
  formatPlannedVisitChip,
  type PlannedPlaceMatch,
  type SavedPlacesFilter,
} from "../../lib/savedPlaces";
import { ConfirmDialog } from "../ConfirmDialog";
import {
  BookmarkIcon,
  CheckIcon,
  FolderIcon,
  LinkIcon,
  PlusIcon,
  PoiSymbolIcon,
} from "../Icons";
import { Modal } from "../Modal";
import { ChoiceField, MomentField } from "../Pickers";
import type { TripWrite } from "../maps/tripWrite";
import { PlaceEditor } from "../maps/PlaceEditor";
import { CollectionEditorModal, PlaceCollectionsModal } from "./PlaceCollectionsModal";
import {
  SavedFilterControls,
  SavedPlaceActionsMenu,
  SavedPlaceDayPicker,
} from "./SavedPlaceControls";

interface TripSavedPlacesTabProps {
  api: IllucApiClient;
  snapshot: TripSnapshot;
  days: TripDaySlot[];
  defaultDay: string;
  isUndated?: boolean;
  onSetDates?: () => void;
  mapsConfig?: MapsConfig;
  filter: SavedPlacesFilter;
  onFilterChange: (filter: SavedPlacesFilter) => void;
  search?: string;
  onSearchChange?: (search: string) => void;
  online: boolean;
  busy: boolean;
  canEdit?: boolean;
  feedback?: string;
  reload?: () => Promise<TripSnapshot | null>;
  write: TripWrite;
  onShowMap: (place?: SavedPlace) => void;
  onSaveAPlace: () => void;
  onViewStop: (stop: ItineraryStop) => void;
}

export function TripSavedPlacesTab({
  api,
  snapshot,
  days,
  defaultDay,
  isUndated = false,
  onSetDates,
  mapsConfig,
  filter,
  onFilterChange,
  search: controlledSearch,
  onSearchChange,
  online,
  busy,
  canEdit = true,
  feedback,
  reload,
  write,
  onShowMap,
  onSaveAPlace,
  onViewStop,
}: TripSavedPlacesTabProps) {
  const dayFieldId = useId();
  const directionsProvider = useDirectionsProvider();
  const [internalSearch, setInternalSearch] = useState("");
  const search = controlledSearch ?? internalSearch;
  const setSearch = onSearchChange ?? setInternalSearch;
  const [editing, setEditing] = useState<{ place: SavedPlace; revision: number } | null>(null);
  const [editorMessage, setEditorMessage] = useState("");
  const [reloadPending, setReloadPending] = useState(false);
  const [addingCustomDay, setAddingCustomDay] = useState<SavedPlace | null>(null);
  const [targetDay, setTargetDay] = useState(defaultDay);
  const [copyNoteOnAdd, setCopyNoteOnAdd] = useState(false);
  const [deleting, setDeleting] = useState<{ place: SavedPlace; revision: number } | null>(null);
  const [collectionsForPlace, setCollectionsForPlace] = useState<SavedPlace | null>(null);
  const [collectionModal, setCollectionModal] = useState<
    { mode: "create" } | { mode: "rename"; collection: PlaceCollection } | null
  >(null);
  const [deletingCollection, setDeletingCollection] = useState<PlaceCollection | null>(null);

  const savedPlaces = useMemo(
    () =>
      [...(snapshot.savedPlaces ?? [])].sort((a, b) =>
        b.createdAt.localeCompare(a.createdAt),
      ),
    [snapshot.savedPlaces],
  );
  const collections = useMemo(() => snapshot.collections ?? [], [snapshot.collections]);
  const capabilities = mapsConfig?.capabilities;
  const savedPlacesEnabled = capabilities?.savedPlaces ?? true;

  const activeCollection = useMemo(() => {
    if (!filter.startsWith("collection:")) return null;
    const id = filter.slice("collection:".length);
    return collections.find((col) => col.id === id) ?? null;
  }, [collections, filter]);

  const entries = useMemo(
    () => buildSavedPlaceEntries(savedPlaces, days, collections),
    [savedPlaces, days, collections],
  );
  const counts = useMemo(
    () => computeSavedFilterCounts(entries, collections),
    [entries, collections],
  );
  const filteredEntries = useMemo(
    () => filterSavedPlaceEntries(entries, filter, search),
    [entries, filter, search],
  );

  const handleAddToDay = (place: SavedPlace, dayDate: string, copyNotes = false) => {
    if (busy || !online) return;
    const slot = days.find((item) => item.date === dayDate);
    const label = slot?.dayNumber ? `Day ${slot.dayNumber}` : formatLocalDateLong(dayDate);
    void write(
      async () =>
        (
          await api.addSavedPlaceToItinerary(snapshot.trip.id, place.id, {
            expectedRevision: snapshot.trip.revision,
            dayDate,
            copyNotes,
          })
        ).snapshot,
      `Added "${place.location.name}" to ${label}.`,
    );
  };

  const handleRemoveFromCollection = (place: SavedPlace, collection: PlaceCollection) => {
    if (busy || !online) return;
    void write(
      () =>
        api.updateCollection(snapshot.trip.id, collection.id, {
          expectedRevision: snapshot.trip.revision,
          name: collection.name,
          placeIds: collection.placeIds.filter((id) => id !== place.id),
        }),
      `Removed "${place.location.name}" from ${collection.name}.`,
    );
  };

  const handleLinkSuggestedStop = (place: SavedPlace, match: PlannedPlaceMatch) => {
    if (busy || !online) return;
    void write(
      async () =>
        (
          await api.updateStop(snapshot.trip.id, match.stop.id, {
            expectedRevision: snapshot.trip.revision,
            savedPlaceId: place.id,
          })
        ).snapshot,
      `Linked "${match.stop.title}" to ${place.location.name}.`,
    );
  };

  const openCustomDayModal = (place: SavedPlace) => {
    setTargetDay(days[0]?.date ?? defaultDay);
    setCopyNoteOnAdd(false);
    setAddingCustomDay(place);
  };

  const reloadEditor = () => {
    if (!reload || reloadPending) return;
    setReloadPending(true);
    void reload()
      .then((latest) => {
        if (!latest) return;
        if (editing && !latest.savedPlaces?.some((item) => item.id === editing.place.id)) {
          setEditorMessage("This saved place was deleted. Close the editor to return to the list.");
          return;
        }
        if (editing) setEditing({ ...editing, revision: latest.trip.revision });
        setEditorMessage("Latest trip loaded. Review your changes before saving.");
      })
      .finally(() => setReloadPending(false));
  };

  const modalFeedback = (
    <>
      {feedback && (
        <p className="field-error" role="alert">
          {feedback}
        </p>
      )}
      {reload && (
        <button
          className="btn btn-secondary btn-compact"
          type="button"
          disabled={reloadPending}
          onClick={reloadEditor}
        >
          Reload latest and keep draft
        </button>
      )}
      {editorMessage && (
        <p className="field-hint" role="status">
          {editorMessage}
        </p>
      )}
    </>
  );

  return (
    <div className="container trip-tab-page saved-places-page" aria-label="Saved places view">
      {isUndated && (
        <div className="undated-trip-banner" role="region" aria-label="Undated trip">
          <div className="undated-trip-banner-copy">
            <strong>No dates set yet</strong>
            <span>Collect ideas here, then add dates when you are ready to build a day plan.</span>
          </div>
          {canEdit && onSetDates && (
            <button
              type="button"
              className="btn btn-primary btn-compact"
              onClick={onSetDates}
            >
              Set dates
            </button>
          )}
        </div>
      )}

      {canEdit && savedPlacesEnabled && (
        <div className="trip-tab-toolbar trip-tab-toolbar--end">
          <div className="saved-page-actions">
            <button
              type="button"
              className="btn btn-primary btn-compact"
              onClick={onSaveAPlace}
            >
              <PlusIcon size={16} />
              <span>Save place</span>
            </button>
          </div>
        </div>
      )}

      {(savedPlaces.length > 0 || collections.length > 0) && (
        <SavedFilterControls
          filter={filter}
          onFilterChange={onFilterChange}
          search={search}
          onSearchChange={setSearch}
          counts={counts}
          collections={collections}
          canEdit={canEdit}
          online={online}
          busy={busy}
          onCreateCollection={() => setCollectionModal({ mode: "create" })}
          onRenameCollection={(collection) => setCollectionModal({ mode: "rename", collection })}
          onDeleteCollection={(collection) => setDeletingCollection(collection)}
        />
      )}

      {savedPlaces.length === 0 ? (
        <div className="empty-journal-card">
          <BookmarkIcon size={36} />
          <h3 className="empty-journal-title">No saved places yet</h3>
          <p className="empty-journal-copy">
            {canEdit
              ? "Save restaurants, museums, parks, or viewpoints as you explore, organize them in collections, and add them to any day."
              : "No saved places have been added to this trip yet."}
          </p>
          {canEdit && savedPlacesEnabled && (
            <button type="button" className="btn btn-primary" onClick={onSaveAPlace}>
              <PlusIcon size={18} />
              <span>Save place</span>
            </button>
          )}
        </div>
      ) : filteredEntries.length === 0 ? (
        <div className="saved-places-empty-filter">
          <p className="muted-copy">
            {search.trim()
              ? `No saved places match "${search.trim()}".`
              : activeCollection
                ? `No places in "${activeCollection.name}" yet.`
                : filter === "unfiled"
                  ? "Every saved place belongs to at least one collection."
                  : filter === "unplanned"
                    ? "All saved places are already in your itinerary."
                    : "No saved places match this filter."}
          </p>
          <div className="saved-empty-filter-actions">
            {search.trim() && (
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => setSearch("")}
              >
                Clear search
              </button>
            )}
            {filter !== "all" && (
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => onFilterChange("all")}
              >
                Show all ({counts.all})
              </button>
            )}
          </div>
        </div>
      ) : (
        <ul className="saved-places-list">
          {filteredEntries.map(({ place, plannedMatches, suggestedMatches, collections: placeCollections }) => {
            const subtitle = formatPlaceSubtitle(place.location);
            const visual = resolvePoiVisual(place.location.metadata?.category);
            const directionsUrl = buildDirectionsUrl(place.location, undefined, "walking", directionsProvider);
            return (
              <li key={place.id} className="saved-place-row">
                <button
                  type="button"
                  className="saved-place-main"
                  onClick={() => onShowMap(place)}
                >
                  <span className="saved-place-icon-badge" aria-hidden="true">
                    <PoiSymbolIcon symbol={visual.symbol} size={20} />
                  </span>
                  <span className="saved-place-copy">
                    <strong className="saved-place-title">{place.location.name}</strong>
                    <span className="saved-place-meta">{subtitle}</span>
                    {place.notes && <span className="saved-place-notes">{place.notes}</span>}
                    {!activeCollection && placeCollections.length > 0 && (
                      <span className="saved-place-collection-tags">
                        {placeCollections.map((col) => (
                          <span key={col.id} className="saved-collection-tag">
                            <FolderIcon size={11} />
                            <span>{col.name}</span>
                          </span>
                        ))}
                      </span>
                    )}
                  </span>
                </button>

                <div className="saved-place-controls">
                  <div className="saved-place-visit-chips">
                    {plannedMatches.map((match) => (
                      <button
                        key={match.stop.id}
                        type="button"
                        className="saved-place-planned-pill tabular"
                        title={`View "${match.stop.title}" in itinerary`}
                        onClick={() => onViewStop(match.stop)}
                      >
                        <CheckIcon size={14} />
                        <span>{formatPlannedVisitChip(match)}</span>
                      </button>
                    ))}

                    {canEdit &&
                      plannedMatches.length === 0 &&
                      suggestedMatches.slice(0, 1).map((match) => (
                        <button
                          key={match.stop.id}
                          type="button"
                          className="saved-place-suggest-pill"
                          disabled={busy || !online}
                          onClick={() => handleLinkSuggestedStop(place, match)}
                        >
                          <LinkIcon size={13} />
                          <span>Link to {formatPlannedVisitChip(match)}</span>
                        </button>
                      ))}

                    {canEdit && (
                      <SavedPlaceDayPicker
                        place={place}
                        days={days}
                        plannedMatches={plannedMatches}
                        busy={busy}
                        online={online}
                        buttonLabel={plannedMatches.length > 0 ? "Visit again" : "Add to day"}
                        onAddToDay={(target, dayDate) => handleAddToDay(target, dayDate, false)}
                        onRequestCustomDay={openCustomDayModal}
                      />
                    )}
                  </div>

                  <SavedPlaceActionsMenu
                    place={place}
                    plannedMatches={plannedMatches}
                    activeCollection={activeCollection}
                    directionsUrl={directionsUrl}
                    canEdit={canEdit}
                    busy={busy}
                    online={online}
                    onShowOnMap={(target) => onShowMap(target)}
                    onViewInItinerary={() => {
                      if (plannedMatches[0]) onViewStop(plannedMatches[0].stop);
                    }}
                    onAddToDayModal={openCustomDayModal}
                    onManageCollections={(target) => setCollectionsForPlace(target)}
                    onRemoveFromCollection={handleRemoveFromCollection}
                    onEdit={(target) => {
                      setEditorMessage("");
                      setEditing({ place: target, revision: snapshot.trip.revision });
                    }}
                    onDelete={(target) =>
                      setDeleting({ place: target, revision: snapshot.trip.revision })
                    }
                  />
                </div>
              </li>
            );
          })}
        </ul>
      )}

      {editing && (
        <PlaceEditor
          api={api}
          point={[editing.place.location.longitude, editing.place.location.latitude]}
          place={editing.place}
          days={days.map((slot) => slot.date)}
          defaultDay={defaultDay}
          savedPlaces={savedPlacesEnabled}
          reverseGeocoding={capabilities?.reverseGeocoding}
          busy={busy}
          online={online}
          feedback={modalFeedback}
          onClose={() => {
            setEditing(null);
            setEditorMessage("");
          }}
          onSave={async (location, notes) => {
            const success = await write(
              async () =>
                (
                  await api.writeSavedPlace(
                    snapshot.trip.id,
                    { expectedRevision: editing.revision, location, notes },
                    editing.place.id,
                  )
                ).snapshot,
              "Saved place updated.",
            );
            if (success) {
              setEditorMessage("");
              setEditing(null);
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
          collection={collectionModal.mode === "rename" ? collectionModal.collection : undefined}
          online={online}
          busy={busy}
          feedback={modalFeedback}
          write={write}
          onClose={() => setCollectionModal(null)}
        />
      )}

      {addingCustomDay && (
        <Modal
          title={`Add ${addingCustomDay.location.name} to a day`}
          onClose={() => {
            if (!busy) setAddingCustomDay(null);
          }}
        >
          <form
            className="form-stack"
            onSubmit={(event) => {
              event.preventDefault();
              if (busy || !online || !targetDay) return;
              const target = addingCustomDay;
              const chosenDate = targetDay;
              const shouldCopy = copyNoteOnAdd;
              const slot = days.find((item) => item.date === chosenDate);
              const label = slot?.dayNumber
                ? `Day ${slot.dayNumber}`
                : formatLocalDateLong(chosenDate);
              void write(
                async () =>
                  (
                    await api.addSavedPlaceToItinerary(snapshot.trip.id, target.id, {
                      expectedRevision: snapshot.trip.revision,
                      dayDate: chosenDate,
                      copyNotes: shouldCopy,
                    })
                  ).snapshot,
                `Added "${target.location.name}" to ${label}.`,
              ).then((success) => {
                if (success) setAddingCustomDay(null);
              });
            }}
          >
            {modalFeedback}
            <div className="field">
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
                  <label className="field-label" htmlFor={dayFieldId}>
                    Itinerary day
                  </label>
                  <MomentField
                    id={dayFieldId}
                    type="date"
                    value={targetDay}
                    onChange={setTargetDay}
                    required
                  />
                  <p className="field-hint">
                    Pick a date for this visit, or set your trip dates first.
                  </p>
                  {canEdit && onSetDates && (
                    <button
                      type="button"
                      className="btn-link"
                      onClick={() => {
                        setAddingCustomDay(null);
                        onSetDates();
                      }}
                    >
                      Set dates
                    </button>
                  )}
                </>
              )}
            </div>
            {addingCustomDay.notes && (
              <label className="checkbox-row">
                <input
                  type="checkbox"
                  checked={copyNoteOnAdd}
                  onChange={(event) => setCopyNoteOnAdd(event.target.checked)}
                />
                <span>Copy saved research note into this visit</span>
              </label>
            )}
            <button
              className="btn btn-primary"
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
          title="Unsave place from trip?"
          message={`Remove "${deleting.place.location.name}" from Saved and its collections? Any scheduled visits on your itinerary will stay intact.`}
          confirmLabel="Unsave"
          destructive
          busy={busy || !online}
          onCancel={() => setDeleting(null)}
          onConfirm={() => {
            const target = deleting;
            void write(
              () => api.deleteSavedPlace(snapshot.trip.id, target.place.id, target.revision),
              `Unsaved "${target.place.location.name}".`,
            ).then(() => {
              setDeleting(null);
            });
          }}
        />
      )}

      {deletingCollection && (
        <ConfirmDialog
          title="Delete collection?"
          message={`Delete "${deletingCollection.name}"? All saved places and scheduled visits stay intact.`}
          confirmLabel="Delete collection"
          destructive
          busy={busy || !online}
          onCancel={() => setDeletingCollection(null)}
          onConfirm={() => {
            const target = deletingCollection;
            void write(
              () => api.deleteCollection(snapshot.trip.id, target.id, snapshot.trip.revision),
              `Deleted collection "${target.name}".`,
            ).then((ok) => {
              if (ok && filter === `collection:${target.id}`) {
                onFilterChange("all");
              }
              setDeletingCollection(null);
            });
          }}
        />
      )}
    </div>
  );
}
