import { useEffect, useRef, useState } from "react";
import {
  ADD_TRIP_CHOICES,
  ADD_TRIP_CHOICE_LABELS,
  type AddTripChoice,
  type StopCategory,
} from "../../api/types";
import { BedIcon, CompassIcon, PlaneIcon, PlusIcon, UtensilsIcon } from "../Icons";

export interface AddStopCategoryButtonProps {
  dayLabel?: string;
  disabled?: boolean;
  label?: string;
  onSelectChoice?: (choice: AddTripChoice) => void;
  /** Legacy callback used when a caller only handles stop categories directly. */
  onSelectCategory?: (category: StopCategory) => void;
}

function AddChoiceIcon({ choice, size = 17 }: { choice: AddTripChoice; size?: number }) {
  switch (choice) {
    case "activity":
      return <CompassIcon size={size} />;
    case "food":
      return <UtensilsIcon size={size} />;
    case "stay":
      return <BedIcon size={size} />;
    case "transport":
      return <PlaneIcon size={size} />;
  }
}

function choiceToFallbackCategory(choice: AddTripChoice): StopCategory {
  switch (choice) {
    case "activity":
      return "activity";
    case "food":
      return "food";
    case "stay":
      return "lodging";
    case "transport":
      return "flight";
  }
}

export function AddStopCategoryButton({
  dayLabel,
  disabled = false,
  label = "Add",
  onSelectChoice,
  onSelectCategory,
}: AddStopCategoryButtonProps) {
  const [open, setOpen] = useState(false);
  const rootRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (event: PointerEvent) => {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) {
        setOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        setOpen(false);
        triggerRef.current?.focus();
      }
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  const handleChoose = (choice: AddTripChoice) => {
    triggerRef.current?.focus();
    setOpen(false);
    if (onSelectChoice) {
      onSelectChoice(choice);
    } else if (onSelectCategory) {
      onSelectCategory(choiceToFallbackCategory(choice));
    }
  };

  return (
    <div className="timeline-add-stop-wrap" ref={rootRef}>
      <button
        ref={triggerRef}
        type="button"
        className="timeline-add-stop-btn"
        disabled={disabled}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={dayLabel ? `Add to ${dayLabel}` : "Add to itinerary"}
        onClick={() => setOpen((prev) => !prev)}
      >
        <span className="timeline-add-stop-circle" aria-hidden="true">
          <PlusIcon size={16} />
        </span>
        <span>{label}</span>
      </button>

      {open && (
        <div
          className="add-stop-category-popover"
          role="menu"
          aria-label={dayLabel ? `Add to ${dayLabel}` : "What are you adding?"}
        >
          <div className="add-stop-category-heading">
            {dayLabel ? `Add to ${dayLabel}` : "What are you adding?"}
          </div>
          <div className="add-stop-category-grid">
            {ADD_TRIP_CHOICES.map((choice) => (
              <button
                key={choice}
                type="button"
                role="menuitem"
                className="add-stop-category-item"
                onClick={() => handleChoose(choice)}
              >
                <AddChoiceIcon choice={choice} size={17} />
                <span>{ADD_TRIP_CHOICE_LABELS[choice]}</span>
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
