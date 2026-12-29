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

const savedDayMenuClass =
  "saved-day-menu absolute top-[calc(100%_+_8px)] right-0 z-30 w-64 max-h-72.5 overflow-y-auto p-2.5 border " +
  "border-solid border-divider rounded-[17px] bg-surface shadow-dialog [@media_(max-width:_720px)]:right-auto " +
  "[@media_(max-width:_720px)]:left-0";

const savedDayChoiceClass =
  "w-full flex items-center justify-between gap-2.5 min-h-10.5 px-[11px] py-0 border-0 rounded-[10px] bg-transparent " +
  "text-text-primary text-[0.875rem] text-left [transition:background-color_var(--transition-fast)] " +
  "[&:hover:not(:disabled)]:bg-surface-subtle focus-visible:bg-surface-subtle";

const stopActionsLinkClass =
  "[.stop-actions-popover_&]:flex [.stop-actions-popover_&]:items-center [.stop-actions-popover_&]:gap-2 " +
  "[.stop-actions-popover_&]:min-h-10 [.stop-actions-popover_&]:px-[9px] [.stop-actions-popover_&]:py-0 " +
  "[.stop-actions-popover_&]:rounded-lg [.stop-actions-popover_&]:text-text-primary " +
  "[.stop-actions-popover_&]:no-underline [.stop-actions-popover_&]:text-[inherit] " +
  "[.stop-actions-popover_&:hover]:bg-surface-subtle [.stop-actions-popover_&:focus-visible]:bg-surface-subtle";

const savedSearchBoxClass =
  "relative flex items-center w-[min(260px,100%)] min-h-10 pt-0 pr-2.5 pb-0 pl-3 border border-solid border-divider " +
  "rounded-xl bg-surface gap-2 [transition:border-color_var(--transition-fast),box-shadow_var(--transition-fast)] " +
  "focus-within:border-action focus-within:[box-shadow:0_0_0_1px_var(--color-action)] " +
  "[@media_(max-width:_720px)]:w-full";

const savedSearchInputClass =
  "flex-1 min-w-0 border-0 bg-transparent text-text-primary text-[0.875rem] leading-[1.4] px-0 py-1.5 outline-0 " +
  "[&::placeholder]:text-text-secondary";

const savedSearchClearClass =
  "flex-none w-6.5 h-6.5 grid place-items-center border-0 rounded-pill bg-transparent text-text-secondary " +
  "[&:hover]:bg-surface-subtle [&:hover]:text-text-primary";

const savedFilterPillClass =
  "inline-flex items-center justify-center min-h-9 px-3.5 py-0 border border-solid border-transparent rounded-pill " +
  "bg-surface-subtle text-text-primary text-[0.84375rem] font-semibold whitespace-nowrap " +
  "[transition:background-color_var(--transition-fast),color_var(--transition-fast)] [&:hover]:bg-selected";

const savedPlaceAddClass =
  "inline-flex items-center gap-1.5 min-h-9.5 px-[15px] py-0 border-0 rounded-pill " +
  "bg-surface-subtle text-text-primary text-[0.84375rem] font-semibold whitespace-nowrap " +
  "[transition:background-color_var(--transition-fast),color_var(--transition-fast)] " +
  "[&:hover:not(:disabled):not([aria-expanded=true])]:bg-selected disabled:opacity-50 " +
  "disabled:cursor-not-allowed aria-expanded:bg-action aria-expanded:text-on-action";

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
      : savedPlaceAddClass;

  return (
    <div className="relative inline-flex" ref={rootRef}>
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
          className={`${savedDayMenuClass} ${align === "left" ? "right-auto left-0" : ""}`}
          role="menu"
          aria-label={`Add ${place.location.name} to itinerary`}
          onClick={(event) => event.stopPropagation()}
        >
          <div className="text-[0.9rem] font-bold text-text-primary px-2.5 pt-1.5 pb-2.5">Add to itinerary</div>
          <div className="flex flex-col gap-0.5">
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
                  className={`${savedDayChoiceClass} ${alreadyOnDay ? "saved-day-choice--planned" : ""}`}
                  disabled={busy || !online}
                  onClick={() => {
                    setOpen(false);
                    onAddToDay(place, slot.date);
                  }}
                >
                  <span className="inline-flex items-center gap-1.5 [&_strong]:font-semibold">
                    <strong>{dayLabel}</strong>
                    {alreadyOnDay && (
                      <CheckIcon size={14} className="text-[#2d6843] [:root[data-resolved-theme=dark]_&]:text-[#84dfa2]" aria-hidden="true" />
                    )}
                  </span>
                  <span className="text-[0.8125rem] text-text-secondary tabular-nums">{dateLabel}</span>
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
      className="stop-actions-menu"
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
        className={`${planIconBtnClass} w-9 h-9 rounded-pill`}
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
            className={stopActionsLinkClass}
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
    <div className={`flex flex-col gap-3 pb-4 border-b [border-bottom-style:solid] border-b-divider ${compact ? "saved-filter-stack--compact gap-2.5 pb-3" : ""}`}>
      <div className={`${savedSearchBoxClass} ${compact ? "w-full min-h-9.5" : ""}`}>
        <SearchIcon size={compact ? 15 : 16} className="flex-none text-text-secondary" />
        <input
          type="search"
          className={savedSearchInputClass}
          aria-label="Search saved places"
          placeholder="Search saved places"
          value={search}
          onChange={(event) => onSearchChange(event.target.value)}
        />
        {search && (
          <button
            type="button"
            className={savedSearchClearClass}
            aria-label="Clear saved places search"
            onClick={() => onSearchChange("")}
          >
            <CloseIcon size={14} />
          </button>
        )}
      </div>

      <div
        className={`flex items-center flex-wrap gap-2 ${compact ? "gap-1.5 pb-4 border-b [border-bottom-style:solid] border-b-divider [.saved-filter-stack--compact_&]:pb-0 [.saved-filter-stack--compact_&]:border-b-0" : ""}`}
        role="group"
        aria-label="Filter saved places"
      >
        <button
          type="button"
          className={`${savedFilterPillClass} ${filter === "all" ? "bg-action text-on-action [&:hover]:bg-action [&:hover]:text-on-action" : ""}`}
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
              className={`${savedFilterPillClass} ${filter === key ? "bg-action text-on-action [&:hover]:bg-action [&:hover]:text-on-action" : ""}`}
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
            className={`${savedFilterPillClass} ${filter === "unfiled" ? "bg-action text-on-action [&:hover]:bg-action [&:hover]:text-on-action" : ""}`}
            aria-pressed={filter === "unfiled"}
            onClick={() => onFilterChange("unfiled")}
          >
            Unfiled {counts.unfiled}
          </button>
        )}

        <button
          type="button"
          className={`${savedFilterPillClass} ${filter === "unplanned" ? "bg-action text-on-action [&:hover]:bg-action [&:hover]:text-on-action" : ""}`}
          aria-pressed={filter === "unplanned"}
          onClick={() => onFilterChange("unplanned")}
        >
          Unplanned {counts.unplanned}
        </button>

        <button
          type="button"
          className={`${savedFilterPillClass} ${filter === "planned" ? "bg-action text-on-action [&:hover]:bg-action [&:hover]:text-on-action" : ""}`}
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
              className={`${savedFilterPillClass} ${filter === key ? "bg-action text-on-action [&:hover]:bg-action [&:hover]:text-on-action" : ""}`}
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
            className={`${savedFilterPillClass} border border-dashed border-divider bg-transparent text-text-secondary gap-1 [&:hover]:text-text-primary [&:hover]:border-text-secondary`}
            disabled={busy || !online}
            onClick={onCreateCollection}
          >
            <PlusIcon size={13} />
            <span>Collection</span>
          </button>
        )}
      </div>

      {activeCollection && (
        <div className="flex items-center justify-between gap-2 pt-1">
          <h3 className="m-0 text-[1.25rem] font-bold tracking-[-0.03em]">{activeCollection.name}</h3>
          {canEdit && (
            <details className="stop-actions-menu" ref={menuRef}>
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
