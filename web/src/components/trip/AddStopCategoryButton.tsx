import { useEffect, useRef, useState } from "react";
import {
  ADD_TRIP_CHOICES,
  ADD_TRIP_CHOICE_LABELS,
  type AddTripChoice,
  type StopCategory,
} from "../../api/types";
import { BedIcon, CompassIcon, PlaneIcon, PlusIcon, UtensilsIcon } from "../Icons";

const timelineAddStopBtnClass =
  "timeline-add-stop-btn [.plan-day-add_&]:w-auto [.plan-day-add_&]:min-h-11.5 [.plan-day-add_&]:gap-1.5 " +
  "[.plan-day-add_&]:rounded-pill [.plan-day-add_&]:bg-action [.plan-day-add_&]:text-on-action " +
  "[.plan-day-add_&]:px-[15px] [.plan-day-add_&]:py-0 [.plan-day-add_&]:whitespace-nowrap [.plan-mobile-add_&]:w-auto " +
  "[.plan-mobile-add_&]:min-h-11.5 [.plan-mobile-add_&]:gap-1.5 [.plan-mobile-add_&]:rounded-pill " +
  "[.plan-mobile-add_&]:bg-action [.plan-mobile-add_&]:text-on-action [.plan-mobile-add_&]:px-[15px] " +
  "[.plan-mobile-add_&]:py-0 [.plan-mobile-add_&]:whitespace-nowrap " +
  "[.plan-day-add_&:is(:hover,[aria-expanded=true]):not(:disabled)]:bg-action-hover " +
  "[.plan-mobile-add_&:is(:hover,[aria-expanded=true]):not(:disabled)]:bg-action-hover " +
  "[@container_(max-width:380px)]:[.plan-day-add_&]:w-10.5 " +
  "[@container_(max-width:380px)]:[.plan-day-add_&]:min-h-10.5 " +
  "[@container_(max-width:380px)]:[.plan-day-add_&]:justify-center " +
  "[@container_(max-width:380px)]:[.plan-day-add_&]:p-0 " +
  "[@container_(max-width:380px)]:[.plan-day-add_&>span:last-child]:hidden " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&]:w-14 [@media_(max-width:_959px)]:[.plan-mobile-add_&]:h-14 " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&]:justify-center " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&]:p-0 [@media_(max-width:_959px)]:[.plan-mobile-add_&]:shadow-glass " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&>span:last-child]:hidden";

const timelineAddStopCircleClass =
  "timeline-add-stop-circle [.plan-day-add_&]:w-5.5 [.plan-day-add_&]:h-5.5 [.plan-day-add_&]:border-0 " +
  "[.plan-day-add_&]:text-inherit [.plan-day-add_&]:bg-transparent [.plan-mobile-add_&]:w-5.5 " +
  "[.plan-mobile-add_&]:h-5.5 [.plan-mobile-add_&]:border-0 [.plan-mobile-add_&]:text-inherit " +
  "[.plan-mobile-add_&]:bg-transparent [.plan-day-add_&_svg]:w-5 [.plan-day-add_&_svg]:h-5 " +
  "[.plan-mobile-add_&_svg]:w-5 [.plan-mobile-add_&_svg]:h-5 [@media_(max-width:_959px)]:[.plan-mobile-add_&]:w-7 " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&]:h-7 [@media_(max-width:_959px)]:[.plan-mobile-add_&_svg]:w-7 " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&_svg]:h-7";

const addStopCategoryPopoverClass =
  "add-stop-category-popover [.plan-day-add_&]:[inset:calc(100%_+_6px)_0_auto_auto] " +
  "[.plan-day-add_&]:w-[min(260px,calc(100cqw_-_10px))] [@media_(max-width:_959px)]:[.plan-mobile-add_&]:left-auto " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&]:right-0";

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
    <div className="timeline-add-stop-wrap [.plan-day-add_&]:m-0 [.plan-mobile-add_&]:m-0" ref={rootRef}>
      <button
        ref={triggerRef}
        type="button"
        className={timelineAddStopBtnClass}
        disabled={disabled}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={dayLabel ? `Add to ${dayLabel}` : "Add to itinerary"}
        onClick={() => setOpen((prev) => !prev)}
      >
        <span className={timelineAddStopCircleClass} aria-hidden="true">
          <PlusIcon size={16} />
        </span>
        <span>{label}</span>
      </button>

      {open && (
        <div
          className={addStopCategoryPopoverClass}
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
