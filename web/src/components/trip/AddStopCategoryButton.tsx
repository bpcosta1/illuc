import { useEffect, useRef, useState } from "react";
import { STOP_CATEGORIES, STOP_CATEGORY_LABELS, type StopCategory } from "../../api/types";
import { CategoryIcon, PlusIcon } from "../Icons";

interface AddStopCategoryButtonProps {
  dayLabel?: string;
  disabled?: boolean;
  onSelectCategory: (category: StopCategory) => void;
}

export function AddStopCategoryButton({
  dayLabel,
  disabled = false,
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

  return (
    <div className="timeline-add-stop-wrap" ref={rootRef}>
      <button
        ref={triggerRef}
        type="button"
        className="timeline-add-stop-btn"
        disabled={disabled}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={dayLabel ? `Add stop on ${dayLabel}` : "Add stop"}
        onClick={() => setOpen((prev) => !prev)}
      >
        <span className="timeline-add-stop-circle" aria-hidden="true">
          <PlusIcon size={16} />
        </span>
        <span>Add stop</span>
      </button>

      {open && (
        <div
          className="add-stop-category-popover"
          role="menu"
          aria-label={dayLabel ? `Add stop to ${dayLabel}` : "Choose stop category"}
        >
          <div className="add-stop-category-heading">
            {dayLabel ? `Add to ${dayLabel}` : "What are you adding?"}
          </div>
          <div className="add-stop-category-grid">
            {STOP_CATEGORIES.map((category) => (
              <button
                key={category}
                type="button"
                role="menuitem"
                className="add-stop-category-item"
                onClick={() => {
                  setOpen(false);
                  onSelectCategory(category);
                }}
              >
                <CategoryIcon category={category} size={17} />
                <span>{STOP_CATEGORY_LABELS[category]}</span>
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
