import { useId, useMemo, useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type {
  ItineraryStop,
  MapsConfig,
  SavedPlace,
  TripSnapshot,
} from "../../api/types";
import { formatLocalDateLong, type TripDaySlot } from "../../lib/dates";
import { placePhoto } from "../../lib/photos";
import {
  findPlannedMatchesForPlace,
  formatPlaceSubtitle,
  formatPlannedDayBadge,
  type PlannedPlaceMatch,
} from "../../lib/savedPlaces";
import { ConfirmDialog } from "../ConfirmDialog";
import {
  BookmarkIcon,
  CheckIcon,
  CloseIcon,
  PlusIcon,
  SearchIcon,
} from "../Icons";
import { Modal } from "../Modal";
import { ChoiceField, MomentField } from "../Pickers";
import type { TripWrite } from "../maps/DayRoutes";
import { PlaceEditor } from "../maps/PlaceEditor";
import {
  SavedPlaceActionsMenu,
  SavedPlaceDayPicker,
  type SavedPlacesFilter,
} from "./SavedPlaceControls";

interface TripSavedPlacesTabProps {
  api: IllucApiClient;
  snapshot: TripSnapshot;
  days: TripDaySlot[];
  defaultDay: string;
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
  const [internalSearch, setInternalSearch] = useState("");
  const search = controlledSearch ?? internalSearch;
  const setSearch = onSearchChange ?? setInternalSearch;
  const [editing, setEditing] = useState<{ place: SavedPlace; revision: number } | null>(null);
  const [editorMessage, setEditorMessage] = useState("");
  const [reloadPending, setReloadPending] = useState(false);
  const [addingCustomDay, setAddingCustomDay] = useState<SavedPlace | null>(null);
  const [targetDay, setTargetDay] = useState(defaultDay);
  const [deleting, setDeleting] = useState<{ place: SavedPlace; revision: number } | null>(null);

  const savedPlaces = useMemo(
    () =>
      [...(snapshot.savedPlaces ?? [])].sort((a, b) =>
        b.createdAt.localeCompare(a.createdAt),
      ),
    [snapshot.savedPlaces],
  );
  const capabilities = mapsConfig?.capabilities;
  const savedPlacesEnabled = capabilities?.savedPlaces ?? true;

  const entries = useMemo(() => {
    return savedPlaces.map((place) => {
      const plannedMatches = findPlannedMatchesForPlace(place, days);
      return { place, plannedMatches, planned: plannedMatches.length > 0 };
    });
  }, [savedPlaces, days]);

  const counts = useMemo(() => {
    let planned = 0;
    for (const entry of entries) {
      if (entry.planned) planned += 1;
    }
    return {
      all: entries.length,
      unplanned: entries.length - planned,
      planned,
    };
  }, [entries]);

  const filteredEntries = useMemo(() => {
    const query = search.trim().toLowerCase();
    return entries.filter((entry) => {
      if (filter === "unplanned" && entry.planned) return false;
      if (filter === "planned" && !entry.planned) return false;
      if (!query) return true;
      const { location, notes } = entry.place;
      return [location.name, location.address, location.metadata?.category, notes].some((value) =>
        value?.toLowerCase().includes(query),
      );
    });
  }, [entries, filter, search]);

  const handleAddToDay = (place: SavedPlace, dayDate: string) => {
    if (busy || !online) return;
    const slot = days.find((item) => item.date === dayDate);
    const label = slot?.dayNumber ? `Day ${slot.dayNumber}` : formatLocalDateLong(dayDate);
    void write(
      async () =>
        (
          await api.addSavedPlaceToItinerary(snapshot.trip.id, place.id, {
            expectedRevision: snapshot.trip.revision,
            dayDate,
          })
        ).snapshot,
      `Added "${place.location.name}" to ${label}.`,
    );
  };

  const openCustomDayModal = (place: SavedPlace) => {
    setTargetDay(days[0]?.date ?? defaultDay);
    setAddingCustomDay(place);
  };

  const handleViewPlanned = (matches: PlannedPlaceMatch[]) => {
    if (matches[0]) {
      onViewStop(matches[0].stop);
    }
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
      <div className="trip-tab-toolbar">
        <h2 className="workspace-page-title">Saved places</h2>
        {canEdit && savedPlacesEnabled && (
          <div className="saved-page-actions">
            <button
              type="button"
              className="btn btn-primary btn-compact"
              onClick={onSaveAPlace}
            >
              <PlusIcon size={16} />
              <span>Save a place</span>
            </button>
          </div>
        )}
      </div>

      {savedPlaces.length > 0 && (
        <div className="saved-places-toolbar">
          <div className="saved-filter-pills" role="group" aria-label="Filter saved places">
            <button
              type="button"
              className={`saved-filter-pill ${filter === "all" ? "saved-filter-pill--active" : ""}`}
              aria-pressed={filter === "all"}
              onClick={() => onFilterChange("all")}
            >
              All ({counts.all})
            </button>
            <button
              type="button"
              className={`saved-filter-pill ${filter === "unplanned" ? "saved-filter-pill--active" : ""}`}
              aria-pressed={filter === "unplanned"}
              onClick={() => onFilterChange("unplanned")}
            >
              Unplanned ({counts.unplanned})
            </button>
            <button
              type="button"
              className={`saved-filter-pill ${filter === "planned" ? "saved-filter-pill--active" : ""}`}
              aria-pressed={filter === "planned"}
              onClick={() => onFilterChange("planned")}
            >
              In itinerary ({counts.planned})
            </button>
          </div>

          <div className="saved-search-box">
            <SearchIcon size={16} className="saved-search-icon" />
            <input
              type="search"
              className="saved-search-input"
              aria-label="Search saved places"
              placeholder="Search saved places"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
            {search && (
              <button
                type="button"
                className="saved-search-clear"
                aria-label="Clear saved places search"
                onClick={() => setSearch("")}
              >
                <CloseIcon size={14} />
              </button>
            )}
          </div>
        </div>
      )}

      {savedPlaces.length === 0 ? (
        <div className="empty-journal-card">
          <BookmarkIcon size={36} />
          <h3 className="empty-journal-title">No saved places yet</h3>
          <p className="empty-journal-copy">
            {canEdit
              ? "Save restaurants, museums, parks, or viewpoints as you explore the map, then add them to a day when you are ready."
              : "No saved places have been added to this trip yet."}
          </p>
          {canEdit && savedPlacesEnabled && (
            <button type="button" className="btn btn-primary" onClick={onSaveAPlace}>
              <PlusIcon size={18} />
              <span>Save a place</span>
            </button>
          )}
        </div>
      ) : filteredEntries.length === 0 ? (
        <div className="saved-places-empty-filter">
          <p className="muted-copy">
            {search.trim()
              ? `No saved places match "${search.trim()}".`
              : filter === "unplanned"
                ? "All saved places are already in your itinerary."
                : "No saved places have been added to the itinerary yet."}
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
          {filteredEntries.map(({ place, plannedMatches }) => {
            const plannedBadge = formatPlannedDayBadge(plannedMatches);
            const subtitle = formatPlaceSubtitle(place.location);
            return (
              <li key={place.id} className="saved-place-row">
                <button
                  type="button"
                  className="saved-place-main"
                  onClick={() => onShowMap(place)}
                >
                  <img
                    alt=""
                    loading="lazy"
                    className="saved-place-photo"
                    src={placePhoto(place)}
                  />
                  <span className="saved-place-copy">
                    <strong className="saved-place-title">{place.location.name}</strong>
                    <span className="saved-place-meta">{subtitle}</span>
                    {place.notes && <span className="saved-place-notes">{place.notes}</span>}
                  </span>
                </button>

                <div className="saved-place-controls">
                  {plannedBadge ? (
                    <button
                      type="button"
                      className="saved-place-planned-pill tabular"
                      title={`View on ${plannedBadge}`}
                      onClick={() => handleViewPlanned(plannedMatches)}
                    >
                      <CheckIcon size={15} />
                      <span>{plannedBadge}</span>
                    </button>
                  ) : canEdit ? (
                    <SavedPlaceDayPicker
                      place={place}
                      days={days}
                      plannedMatches={plannedMatches}
                      busy={busy}
                      online={online}
                      onAddToDay={handleAddToDay}
                      onRequestCustomDay={openCustomDayModal}
                    />
                  ) : null}

                  <SavedPlaceActionsMenu
                    place={place}
                    plannedMatches={plannedMatches}
                    canEdit={canEdit}
                    busy={busy}
                    online={online}
                    onShowOnMap={(target) => onShowMap(target)}
                    onViewInItinerary={() => handleViewPlanned(plannedMatches)}
                    onAddToDayModal={openCustomDayModal}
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
                </>
              )}
            </div>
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
          title="Remove saved place?"
          message={`Remove "${deleting.place.location.name}" from this trip's saved places?`}
          confirmLabel="Remove"
          destructive
          busy={busy || !online}
          onCancel={() => setDeleting(null)}
          onConfirm={() => {
            const target = deleting;
            void write(
              () => api.deleteSavedPlace(snapshot.trip.id, target.place.id, target.revision),
              `Removed "${target.place.location.name}".`,
            ).then(() => {
              setDeleting(null);
            });
          }}
        />
      )}
    </div>
  );
}
