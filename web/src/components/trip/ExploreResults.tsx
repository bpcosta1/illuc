import { exploreSectionLabels, type ExploreItem } from "../../lib/exploreModel";
import { btnClass } from "../uiClasses";
import { CompassIcon } from "../Icons";
import { ExploreResultCard } from "./ExploreResultCard";

interface ExploreResultsProps {
  items: ExploreItem[];
  filtered: boolean;
  onClearFilters: () => void;
  selectedKey?: string;
  rainy: boolean;
  canEdit: boolean;
  busy: boolean;
  onSelect: (item: ExploreItem) => void;
  onDismiss: (item: ExploreItem) => void;
  onSave: (item: ExploreItem) => void;
  onAdd: (item: ExploreItem) => void;
}

export function ExploreResults({
  items, filtered, onClearFilters, selectedKey, rainy, canEdit, busy, onSelect, onDismiss, onSave, onAdd,
}: ExploreResultsProps) {
  if (!items.length) {
    return (
      <div className="flex min-h-28 flex-col items-center justify-center rounded-2xl border border-dashed border-divider p-4 text-center">
        <CompassIcon size={23} className="text-text-secondary" />
        <p className="mt-2 mb-0 text-[0.875rem] font-semibold text-text-primary">
          {filtered ? "No suggestions match these filters." : "No suggestions for this view yet."}
        </p>
        {filtered ? (
          <button type="button" className={btnClass("secondary", { compact: true, className: "mt-3" })} onClick={onClearFilters}>
            Clear filters
          </button>
        ) : (
          <p className="mt-1 mb-0 max-w-[32ch] text-[0.8125rem] leading-[1.4] text-text-secondary">
            Try another day or save a place to explore later.
          </p>
        )}
      </div>
    );
  }

  // Preserve the server's section order and each pin's position in the filtered list.
  const groups = new Map<ExploreItem["section"], { item: ExploreItem; index: number }[]>();
  items.forEach((item, index) => {
    const group = groups.get(item.section);
    if (group) group.push({ item, index });
    else groups.set(item.section, [{ item, index }]);
  });

  return (
    <div className="flex flex-col gap-4">
      {[...groups].map(([section, entries]) => (
        <section key={section} aria-labelledby={`explore-section-${section}`}>
          <div className="mb-2 flex items-baseline justify-between gap-2">
            <h2 id={`explore-section-${section}`} className="m-0 text-[0.95rem] font-bold tracking-[-0.01em]">
              {exploreSectionLabels[section]}
            </h2>
            <span className="text-[0.6875rem] font-medium text-text-secondary">{entries.length}</span>
          </div>
          <div className="flex flex-col gap-2">
            {entries.map(({ item, index }) => (
              <ExploreResultCard
                key={item.key}
                item={item}
                index={index}
                selected={selectedKey === item.key}
                rainy={rainy}
                canEdit={canEdit}
                busy={busy}
                onSelect={() => onSelect(item)}
                onDismiss={() => onDismiss(item)}
                onSave={() => onSave(item)}
                onAdd={() => onAdd(item)}
              />
            ))}
          </div>
        </section>
      ))}
    </div>
  );
}
