import { useEffect, useRef, useState, type MouseEvent } from "react";
import type { PlaceCollection, SavedPlace } from "../../api/types";
import { formatLocalDatePill, type TripDaySlot } from "../../lib/dates";
import type { PlannedPlaceMatch, SavedPlacesFilter } from "../../lib/savedPlaces";
import {
  CheckIcon,
  CloseIcon,
  DirectionsIcon,
  EditIcon,
  FolderIcon,
  ListIcon,
  MapPinIcon,
  MoreIcon,
  PlusIcon,
  SearchIcon,
  TrashIcon,
} from "../Icons";

const inlineAddClass =
  "-ml-2 inline-flex items-center gap-[5px] px-2 py-[3px] border-0 rounded-lg text-[0.8125rem] font-semibold " +
  "[transition:background-color_var(--transition-fast)] " +
  "[&:hover:not(:disabled):not([aria-expanded=true])]:bg-selected";

const planIconBtnClass =
  "inline-flex h-8 w-8 items-center justify-center border-0 rounded-lg text-text-secondary bg-transparent " +
  "[&:hover:not(:disabled)]:text-text-primary [&:hover:not(:disabled)]:bg-surface-subtle disabled:cursor-not-allowed " +
  "disabled:opacity-35";

const stopActionsPopoverClass =
  "stop-actions-popover [.plan-reading_&]:w-[min(250px,100cqw)] [.plan-reading_&]:max-h-[min(260px,32dvh)] " +
  "[.plan-reading_&]:overflow-auto [.plan-reading_&]:overscroll-contain " +
  "[.plan-reading_.stop-actions-menu[data-open-above]_&]:[inset:auto_0_calc(100%_+_4px)_auto]";

export type { SavedPlacesFilter };

interface SavedPlaceDayPickerProps {
  place: SavedPlace;
  days: TripDaySlot[];
  plannedMatches: PlannedPlaceMatch[];
  busy: boolean;
  online: boolean;
  variant?: "pill" | "inline";
  align?: "right" | "left";
  buttonLabel?: string;
  onAddToDay: (place: SavedPlace, dayDate: string) => void;
  onRequestCustomDay: (place: SavedPlace) => void;
}

export function SavedPlaceDayPicker({
  place,
  days,
  plannedMatches,
  busy,
  online,
  variant = "pill",
  align = "right",
  buttonLabel = "Add to day",
  onAddToDay,
  onRequestCustomDay,
}: SavedPlaceDayPickerProps) {
  const [open, setOpen] = useState(false);
  const rootRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    function handlePointerDown(event: PointerEvent) {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) {
        setOpen(false);
      }
    }
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") {
        setOpen(false);
      }
    }
    document.addEventListener("pointerdown", handlePointerDown);
    document.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("pointerdown", handlePointerDown);
      document.removeEventListener("keydown", handleKeyDown);
    };
  }, [open]);

  const plannedDates = new Set(plannedMatches.map((item) => item.day.date));

  const triggerClass =
    variant === "inline"
      ? `${inlineAddClass} ${open ? "text-on-action bg-action" : "text-text-primary bg-transparent"}`
      : `saved-place-add-btn ${open ? "saved-place-add-btn--open" : ""}`;

  return (
    <div className="saved-day-picker" ref={rootRef}>
      <button
        type="button"
        className={triggerClass}
        disabled={busy || !online}
        aria-haspopup={days.length > 0 ? "menu" : "dialog"}
        aria-expanded={days.length > 0 ? open : undefined}
        onClick={(event) => {
          event.stopPropagation();
          if (days.length === 0) {
            onRequestCustomDay(place);
            return;
          }
          setOpen((prev) => !prev);
        }}
      >
        <PlusIcon size={variant === "inline" ? 14 : 15} />
        <span>{buttonLabel}</span>
      </button>

      {open && days.length > 0 && (
        <div
          className={`saved-day-menu ${align === "left" ? "saved-day-menu--left" : ""}`}
          role="menu"
          aria-label={`Add ${place.location.name} to itinerary`}
          onClick={(event) => event.stopPropagation()}
        >
          <div className="saved-day-menu-title">Add to itinerary</div>
          <div className="saved-day-menu-list">
            {days.map((slot) => {
              const pill = formatLocalDatePill(slot.date);
              const alreadyOnDay = plannedDates.has(slot.date);
              const dayLabel = slot.dayNumber ? `Day ${slot.dayNumber}` : pill.weekday;
              const dateLabel = slot.dayNumber
                ? `${pill.weekday}, ${pill.monthDay}`
                : pill.monthDay;
              return (
                <button
                  key={slot.date}
                  type="button"
                  role="menuitem"
                  className={`saved-day-choice ${alreadyOnDay ? "saved-day-choice--planned" : ""}`}
                  disabled={busy || !online}
                  onClick={() => {
                    setOpen(false);
                    onAddToDay(place, slot.date);
                  }}
                >
                  <span className="saved-day-choice-label">
                    <strong>{dayLabel}</strong>
                    {alreadyOnDay && (
                      <CheckIcon size={14} className="saved-day-choice-check" aria-hidden="true" />
                    )}
                  </span>
                  <span className="saved-day-choice-date tabular">{dateLabel}</span>
                </button>
              );
            })}
          </div>
        </div>
      )}
    </div>
  );
}

interface SavedPlaceActionsMenuProps {
  place: SavedPlace;
  plannedMatches: PlannedPlaceMatch[];
  activeCollection?: PlaceCollection | null;
  directionsUrl?: string | null;
  canEdit: boolean;
  busy: boolean;
  online: boolean;
  showMapAction?: boolean;
  onShowOnMap?: (place: SavedPlace) => void;
  onViewInItinerary?: (place: SavedPlace) => void;
  onAddToDayModal?: (place: SavedPlace) => void;
  onManageCollections?: (place: SavedPlace) => void;
  onRemoveFromCollection?: (place: SavedPlace, collection: PlaceCollection) => void;
  onEdit: (place: SavedPlace) => void;
  onDelete: (place: SavedPlace) => void;
}

export function SavedPlaceActionsMenu({
  place,
  plannedMatches,
  activeCollection,
  directionsUrl,
  canEdit,
  busy,
  online,
  showMapAction = true,
  onShowOnMap,
  onViewInItinerary,
  onAddToDayModal,
  onManageCollections,
  onRemoveFromCollection,
  onEdit,
  onDelete,
}: SavedPlaceActionsMenuProps) {
  const ref = useRef<HTMLDetailsElement>(null);

  const runAction =
    (fn?: (target: SavedPlace) => void) => (event: MouseEvent<HTMLButtonElement>) => {
      event.stopPropagation();
      fn?.(place);
      ref.current?.removeAttribute("open");
      event.currentTarget.closest("details")?.querySelector("summary")?.focus();
    };

  return (
    <details
      className="stop-actions-menu saved-actions-menu"
      ref={ref}
      onClick={(event) => event.stopPropagation()}
      onKeyDown={(event) => {
        if (event.key !== "Escape" || !ref.current?.open) return;
        event.preventDefault();
        ref.current.open = false;
        ref.current.querySelector("summary")?.focus();
      }}
    >
      <summary
        role="button"
        className={`${planIconBtnClass} saved-more-btn`}
        aria-label={`More actions for ${place.location.name}`}
        title="More actions"
      >
        <MoreIcon size={18} />
      </summary>
      <div
        className={stopActionsPopoverClass}
        role="group"
        aria-label={`Actions for ${place.location.name}`}
      >
        {showMapAction && onShowOnMap && (
          <button type="button" onClick={runAction(onShowOnMap)}>
            <MapPinIcon size={15} />
            Show on map
          </button>
        )}
        {directionsUrl && (
          <a
            href={directionsUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="stop-actions-link"
            onClick={() => ref.current?.removeAttribute("open")}
          >
            <DirectionsIcon size={15} />
            Open destination
          </a>
        )}
        {plannedMatches.length > 0 && onViewInItinerary && (
          <button type="button" onClick={runAction(onViewInItinerary)}>
            <ListIcon size={15} />
            View in itinerary
          </button>
        )}
        {canEdit && onAddToDayModal && (
          <button type="button" disabled={busy || !online} onClick={runAction(onAddToDayModal)}>
            <PlusIcon size={15} />
            {plannedMatches.length > 0 ? "Visit again" : "Choose date & add"}
          </button>
        )}
        {canEdit && onManageCollections && (
          <button
            type="button"
            disabled={busy || !online}
            onClick={runAction(onManageCollections)}
          >
            <FolderIcon size={15} />
            Add to collection
          </button>
        )}
        {canEdit && (
          <button type="button" disabled={busy} onClick={runAction(onEdit)}>
            <EditIcon size={15} />
            Edit details
          </button>
        )}
        {canEdit && activeCollection && onRemoveFromCollection && (
          <button
            type="button"
            disabled={busy || !online}
            onClick={(event) => {
              event.stopPropagation();
              onRemoveFromCollection(place, activeCollection);
              ref.current?.removeAttribute("open");
            }}
          >
            <CloseIcon size={15} />
            Remove from {activeCollection.name}
          </button>
        )}
        {canEdit && (
          <button
            type="button"
            className="stop-actions-danger"
            disabled={busy || !online}
            onClick={runAction(onDelete)}
          >
            <TrashIcon size={15} />
            Unsave from trip
          </button>
        )}
      </div>
    </details>
  );
}

interface SavedFilterControlsProps {
  filter: SavedPlacesFilter;
  onFilterChange: (filter: SavedPlacesFilter) => void;
  search: string;
  onSearchChange: (search: string) => void;
  counts: {
    all: number;
    unfiled: number;
    planned: number;
    unplanned: number;
    collections: Map<string, number>;
    categories: [string, number][];
  };
  collections: readonly PlaceCollection[];
  canEdit: boolean;
  online: boolean;
  busy: boolean;
  compact?: boolean;
  onCreateCollection: () => void;
  onRenameCollection: (collection: PlaceCollection) => void;
  onDeleteCollection: (collection: PlaceCollection) => void;
}

export function SavedFilterControls({
  filter,
  onFilterChange,
  search,
  onSearchChange,
  counts,
  collections,
  canEdit,
  online,
  busy,
  compact = false,
  onCreateCollection,
  onRenameCollection,
  onDeleteCollection,
}: SavedFilterControlsProps) {
  const menuRef = useRef<HTMLDetailsElement>(null);
  const activeCollection = filter.startsWith("collection:")
    ? collections.find((col) => col.id === filter.slice("collection:".length)) ?? null
    : null;

  return (
    <div className={`saved-filter-stack ${compact ? "saved-filter-stack--compact" : ""}`}>
      <div className={`saved-search-box ${compact ? "saved-search-box--split" : ""}`}>
        <SearchIcon size={compact ? 15 : 16} className="saved-search-icon" />
        <input
          type="search"
          className="saved-search-input"
          aria-label="Search saved places"
          placeholder="Search saved places"
          value={search}
          onChange={(event) => onSearchChange(event.target.value)}
        />
        {search && (
          <button
            type="button"
            className="saved-search-clear"
            aria-label="Clear saved places search"
            onClick={() => onSearchChange("")}
          >
            <CloseIcon size={14} />
          </button>
        )}
      </div>

      <div
        className={`saved-filter-pills ${compact ? "saved-filter-pills--compact" : ""}`}
        role="group"
        aria-label="Filter saved places"
      >
        <button
          type="button"
          className={`saved-filter-pill ${filter === "all" ? "saved-filter-pill--active" : ""}`}
          aria-pressed={filter === "all"}
          onClick={() => onFilterChange("all")}
        >
          All {counts.all}
        </button>

        {collections.map((collection) => {
          const key: SavedPlacesFilter = `collection:${collection.id}`;
          const count = counts.collections.get(collection.id) ?? 0;
          return (
            <button
              key={collection.id}
              type="button"
              className={`saved-filter-pill ${filter === key ? "saved-filter-pill--active" : ""}`}
              aria-pressed={filter === key}
              onClick={() => onFilterChange(key)}
            >
              {collection.name} {count}
            </button>
          );
        })}

        {collections.length > 0 && (
          <button
            type="button"
            className={`saved-filter-pill ${filter === "unfiled" ? "saved-filter-pill--active" : ""}`}
            aria-pressed={filter === "unfiled"}
            onClick={() => onFilterChange("unfiled")}
          >
            Unfiled {counts.unfiled}
          </button>
        )}

        <button
          type="button"
          className={`saved-filter-pill ${filter === "unplanned" ? "saved-filter-pill--active" : ""}`}
          aria-pressed={filter === "unplanned"}
          onClick={() => onFilterChange("unplanned")}
        >
          Unplanned {counts.unplanned}
        </button>

        <button
          type="button"
          className={`saved-filter-pill ${filter === "planned" ? "saved-filter-pill--active" : ""}`}
          aria-pressed={filter === "planned"}
          onClick={() => onFilterChange("planned")}
        >
          Planned {counts.planned}
        </button>

        {counts.categories.map(([label, count]) => {
          const key: SavedPlacesFilter = `category:${label}`;
          return (
            <button
              key={label}
              type="button"
              className={`saved-filter-pill ${filter === key ? "saved-filter-pill--active" : ""}`}
              aria-pressed={filter === key}
              onClick={() => onFilterChange(key)}
            >
              {label} {count}
            </button>
          );
        })}

        {canEdit && (
          <button
            type="button"
            className="saved-filter-pill saved-filter-pill--add"
            disabled={busy || !online}
            onClick={onCreateCollection}
          >
            <PlusIcon size={13} />
            <span>Collection</span>
          </button>
        )}
      </div>

      {activeCollection && (
        <div className="saved-collection-header">
          <h3 className="saved-collection-title">{activeCollection.name}</h3>
          {canEdit && (
            <details className="stop-actions-menu saved-actions-menu" ref={menuRef}>
              <summary
                role="button"
                className={planIconBtnClass}
                aria-label={`Collection options for ${activeCollection.name}`}
              >
                <MoreIcon size={18} />
              </summary>
              <div className={stopActionsPopoverClass} role="group" aria-label="Collection actions">
                <button
                  type="button"
                  disabled={busy || !online}
                  onClick={() => {
                    menuRef.current?.removeAttribute("open");
                    onRenameCollection(activeCollection);
                  }}
                >
                  <EditIcon size={15} />
                  Rename collection
                </button>
                <button
                  type="button"
                  className="stop-actions-danger"
                  disabled={busy || !online}
                  onClick={() => {
                    menuRef.current?.removeAttribute("open");
                    onDeleteCollection(activeCollection);
                  }}
                >
                  <TrashIcon size={15} />
                  Delete collection
                </button>
              </div>
            </details>
          )}
        </div>
      )}
    </div>
  );
}
