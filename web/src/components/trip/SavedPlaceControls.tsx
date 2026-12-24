import { useEffect, useRef, useState, type MouseEvent } from "react";
import type { SavedPlace } from "../../api/types";
import { formatLocalDatePill, type TripDaySlot } from "../../lib/dates";
import type { PlannedPlaceMatch } from "../../lib/savedPlaces";
import {
  CheckIcon,
  EditIcon,
  ListIcon,
  MapPinIcon,
  MoreIcon,
  PlusIcon,
  TrashIcon,
} from "../Icons";

export type SavedPlacesFilter = "all" | "unplanned" | "planned";

interface SavedPlaceDayPickerProps {
  place: SavedPlace;
  days: TripDaySlot[];
  plannedMatches: PlannedPlaceMatch[];
  busy: boolean;
  online: boolean;
  variant?: "pill" | "inline";
  align?: "right" | "left";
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
      ? `saved-place-inline-add ${open ? "saved-place-inline-add--open" : ""}`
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
        <span>Add to day</span>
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
  canEdit: boolean;
  busy: boolean;
  online: boolean;
  showMapAction?: boolean;
  onShowOnMap?: (place: SavedPlace) => void;
  onViewInItinerary?: (place: SavedPlace) => void;
  onAddToDayModal?: (place: SavedPlace) => void;
  onEdit: (place: SavedPlace) => void;
  onDelete: (place: SavedPlace) => void;
}

export function SavedPlaceActionsMenu({
  place,
  plannedMatches,
  canEdit,
  busy,
  online,
  showMapAction = true,
  onShowOnMap,
  onViewInItinerary,
  onAddToDayModal,
  onEdit,
  onDelete,
}: SavedPlaceActionsMenuProps) {
  const ref = useRef<HTMLDetailsElement>(null);

  const runAction = (fn?: (target: SavedPlace) => void) => (event: MouseEvent<HTMLButtonElement>) => {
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
        className="plan-icon-btn saved-more-btn"
        aria-label={`More actions for ${place.location.name}`}
        title="More actions"
      >
        <MoreIcon size={18} />
      </summary>
      <div className="stop-actions-popover" role="group" aria-label={`Actions for ${place.location.name}`}>
        {showMapAction && onShowOnMap && (
          <button type="button" onClick={runAction(onShowOnMap)}>
            <MapPinIcon size={15} />
            Show on map
          </button>
        )}
        {plannedMatches.length > 0 && onViewInItinerary && (
          <button type="button" onClick={runAction(onViewInItinerary)}>
            <ListIcon size={15} />
            View in itinerary
          </button>
        )}
        {canEdit && plannedMatches.length > 0 && onAddToDayModal && (
          <button type="button" disabled={busy || !online} onClick={runAction(onAddToDayModal)}>
            <PlusIcon size={15} />
            Add to another day
          </button>
        )}
        {canEdit && (
          <button type="button" disabled={busy} onClick={runAction(onEdit)}>
            <EditIcon size={15} />
            Edit details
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
            Remove
          </button>
        )}
      </div>
    </details>
  );
}
