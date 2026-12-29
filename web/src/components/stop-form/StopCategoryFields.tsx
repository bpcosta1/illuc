import type { Dispatch, SetStateAction } from "react";
import {
  STOP_CATEGORY_LABELS,
  VISIT_STOP_CATEGORIES,
  type StopCategory,
} from "../../api/types";
import type { StopDraft } from "../../lib/drafts";
import { CategoryIcon } from "../Icons";
import { btnLinkClass } from "../uiClasses";

interface StopCategoryFieldsProps {
  draft: StopDraft;
  showCategoryPicker: boolean;
  setShowCategoryPicker: Dispatch<SetStateAction<boolean>>;
  handleCategoryChange: (category: StopCategory) => void;
}

export function StopCategoryFields({
  draft,
  showCategoryPicker,
  setShowCategoryPicker,
  handleCategoryChange,
}: StopCategoryFieldsProps) {
  return (
    <>
      {/* Compact Category header bar (pre-selected before opening; switchable here) */}
      <div className="flex items-center justify-between gap-2.5 rounded-[12px] border border-solid border-divider bg-surface-subtle px-3 py-2">
        <span className="inline-flex items-center gap-2 text-[0.875rem] font-[620] text-text-primary">
          <CategoryIcon category={draft.category} size={16} />
          <span>{STOP_CATEGORY_LABELS[draft.category]}</span>
        </span>
        <button
          type="button"
          className={btnLinkClass()}
          aria-expanded={showCategoryPicker}
          onClick={() => setShowCategoryPicker((prev) => !prev)}
        >
          {showCategoryPicker ? "Done" : "Change category"}
        </button>
      </div>

      {showCategoryPicker && (
        <div
          className="grid grid-cols-2 gap-2 min-[560px]:grid-cols-3"
          role="radiogroup"
          aria-label="Stop category"
        >
          {((VISIT_STOP_CATEGORIES as readonly StopCategory[]).includes(
            draft.category,
          )
            ? VISIT_STOP_CATEGORIES
            : [...VISIT_STOP_CATEGORIES, draft.category]
          ).map((category) => {
            const selected = draft.category === category;
            return (
              <button
                key={category}
                type="button"
                role="radio"
                aria-checked={selected}
                className="inline-flex min-h-12 items-center justify-center gap-2 rounded-pill border border-solid border-divider bg-canvas px-3 text-[0.875rem] font-medium text-text-primary [transition:background-color_var(--transition-fast),border-color_var(--transition-fast)] aria-checked:border-action aria-checked:bg-selected aria-checked:font-semibold"
                onClick={() => handleCategoryChange(category)}
              >
                <CategoryIcon category={category} size={18} />
                <span>{STOP_CATEGORY_LABELS[category]}</span>
              </button>
            );
          })}
        </div>
      )}
    </>
  );
}
