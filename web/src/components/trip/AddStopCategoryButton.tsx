import { useEffect, useRef, useState } from "react";
import {
  ADD_TRIP_CHOICES,
  ADD_TRIP_CHOICE_LABELS,
  type AddTripChoice,
  type StopCategory,
} from "../../api/types";
import { BedIcon, CompassIcon, PlaneIcon, PlusIcon, UtensilsIcon } from "../Icons";

const addStopCategoryItemClass =
  "press-feedback inline-flex items-center gap-2 min-h-12 px-2 py-1 border border-solid border-transparent rounded-[10px] " +
  "bg-transparent text-text-primary text-[0.84375rem] font-[560] text-left wrap-anywhere cursor-pointer [&>svg]:shrink-0 " +
  "[&:hover]:bg-surface-subtle [&:hover]:border-divider focus-visible:bg-surface-subtle focus-visible:border-divider";

const timelineAddStopBtnClass =
  "timeline-add-stop-btn inline-flex items-center gap-3.5 w-full min-h-12 pt-1.5 pr-3 pb-1.5 pl-0.5 " +
  "border-0 rounded-[14px] bg-transparent text-text-primary text-[0.9375rem] font-semibold text-left " +
  "cursor-pointer [&:hover:not(:disabled)]:bg-surface-subtle " +
  "aria-expanded:bg-surface-subtle [.plan-day-add_&]:w-auto [.plan-day-add_&]:min-h-11.5 [.plan-day-add_&]:gap-1.5 " +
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
  "inline-flex size-8.5 items-center justify-center rounded-full border border-solid border-divider " +
  "bg-surface-subtle text-text-primary [transition:background_150ms_ease,color_150ms_ease] " +
  "[.timeline-add-stop-btn:hover:not(:disabled)_&:not(.plan-day-add_*,.plan-mobile-add_*)]:border-action " +
  "[.timeline-add-stop-btn:hover:not(:disabled)_&:not(.plan-day-add_*,.plan-mobile-add_*)]:bg-action " +
  "[.timeline-add-stop-btn:hover:not(:disabled)_&:not(.plan-day-add_*,.plan-mobile-add_*)]:text-on-action " +
  "[.timeline-add-stop-btn[aria-expanded=true]_&:not(.plan-day-add_*,.plan-mobile-add_*)]:border-action " +
  "[.timeline-add-stop-btn[aria-expanded=true]_&:not(.plan-day-add_*,.plan-mobile-add_*)]:bg-action " +
  "[.timeline-add-stop-btn[aria-expanded=true]_&:not(.plan-day-add_*,.plan-mobile-add_*)]:text-on-action [.plan-day-add_&]:w-5.5 [.plan-day-add_&]:h-5.5 [.plan-day-add_&]:border-0 " +
  "[.plan-day-add_&]:text-inherit [.plan-day-add_&]:bg-transparent [.plan-mobile-add_&]:w-5.5 " +
  "[.plan-mobile-add_&]:h-5.5 [.plan-mobile-add_&]:border-0 [.plan-mobile-add_&]:text-inherit " +
  "[.plan-mobile-add_&]:bg-transparent [.plan-day-add_&_svg]:w-5 [.plan-day-add_&_svg]:h-5 " +
  "[.plan-mobile-add_&_svg]:w-5 [.plan-mobile-add_&_svg]:h-5 [@media_(max-width:_959px)]:[.plan-mobile-add_&]:w-7 " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&]:h-7 [@media_(max-width:_959px)]:[.plan-mobile-add_&_svg]:w-7 " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&_svg]:h-7";

const addStopCategoryPopoverClass =
  "absolute bottom-[calc(100%_+_6px)] left-0 z-35 max-h-[60dvh] overflow-y-auto overscroll-contain w-[min(312px,calc(100vw_-_32px))] p-1.5 border border-solid " +
  "border-divider rounded-2xl bg-surface shadow-dialog " +
  "add-stop-category-popover @container [.plan-day-add_&]:[inset:calc(100%_+_6px)_0_auto_auto] " +
  "[.plan-day-add_&]:w-[min(324px,calc(100cqw_-_32px))] [@media_(max-width:_959px)]:[.plan-mobile-add_&]:left-auto " +
  "[@media_(max-width:_959px)]:[.plan-mobile-add_&]:right-0 [@media_(max-width:_959px)]:[.plan-mobile-add_&]:w-[min(312px,calc(50vw_+_111px))]";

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
    <div className="relative mt-3 has-[[aria-expanded=true]]:z-20 [.plan-day-add_&]:m-0 [.plan-mobile-add_&]:m-0" ref={rootRef}>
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
          <div className="px-2.5 pt-[5px] pb-[7px] text-[0.75rem] font-[620] text-text-secondary">
            {dayLabel ? `Add to ${dayLabel}` : "What are you adding?"}
          </div>
          <div className="grid grid-cols-1 gap-1 @min-[300px]:grid-cols-2">
            {ADD_TRIP_CHOICES.map((choice) => (
              <button
                key={choice}
                type="button"
                role="menuitem"
                className={addStopCategoryItemClass}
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
