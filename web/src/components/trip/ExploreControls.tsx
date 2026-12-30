import type { TripDaySlot } from "../../lib/dates";
import type { ExploreGap } from "../../lib/exploreGaps";
import type { ExploreFilter } from "../../lib/exploreModel";
import { formatVisitDuration } from "../../lib/schedulePlanning";
import { MapIcon } from "../Icons";

const filterOptions: Array<{ value: ExploreFilter; label: string }> = [
  { value: "food", label: "Food" },
  { value: "sights", label: "Sights" },
  { value: "outdoors", label: "Outdoors" },
  { value: "indoor", label: "Indoor" },
  { value: "free", label: "Free" },
  { value: "dismissed", label: "Dismissed" },
];

interface ExploreControlsProps {
  title: string;
  scope: "day" | "destination";
  days: TripDaySlot[];
  dayDate: string;
  anchorTitle?: string;
  gaps: ExploreGap[];
  gap?: ExploreGap;
  filters: ExploreFilter[];
  rainy: boolean;
  canEdit: boolean;
  changeScope: (scope: "day" | "destination", date?: string) => void;
  selectGap: (gap: ExploreGap) => void;
  toggleFilter: (filter: ExploreFilter) => void;
  onSetDates: () => void;
  onToggleMap?: () => void;
  showMap: boolean;
}

export function ExploreControls({
  title, scope, days, dayDate, anchorTitle, gaps, gap, filters, rainy, canEdit,
  changeScope, selectGap, toggleFilter, onSetDates, onToggleMap, showMap,
}: ExploreControlsProps) {
  return (
    <header className="px-4 pt-4 pb-4 min-[960px]:px-6 min-[960px]:pt-6">
      <div className="flex items-center justify-between gap-3">
        <h1 className="m-0 min-w-0 text-[1.375rem] leading-tight font-bold tracking-[-0.035em] wrap-anywhere">
          {title}
        </h1>
        {onToggleMap && (
          <button type="button" className="press-feedback inline-flex min-h-10 flex-none hover:bg-surface-subtle items-center gap-2 rounded-pill border border-solid border-divider bg-surface px-3 text-[0.8125rem] font-semibold" onClick={onToggleMap}>
            <MapIcon size={16} /> {showMap ? "Hide map" : "Show map"}
          </button>
        )}
      </div>
      <div className="mt-4 flex flex-wrap items-center gap-2" role="group" aria-label="Explore scope">
        <button type="button" aria-pressed={scope === "destination"} className="press-feedback min-h-10 rounded-pill hover:border-text-secondary pointer-coarse:min-h-11 border border-solid border-divider bg-surface px-3 text-[0.8125rem] font-semibold aria-pressed:bg-action aria-pressed:text-on-action" onClick={() => { changeScope("destination"); }}>
          Destination
        </button>
        <button type="button" aria-pressed={scope === "day"} disabled={days.length === 0} className="press-feedback min-h-10 rounded-pill hover:border-text-secondary pointer-coarse:min-h-11 border border-solid border-divider bg-surface px-3 text-[0.8125rem] font-semibold aria-pressed:bg-action aria-pressed:text-on-action disabled:opacity-45" onClick={() => { changeScope("day", dayDate || days[0]?.date); }}>
          Day
        </button>
        {scope === "day" && days.length > 0 && (
          <label className="sr-only" htmlFor="explore-day">Choose day</label>
        )}
        {scope === "day" && days.length > 0 && (
          <select id="explore-day" className="min-h-10 max-w-full rounded-xl border border-solid border-divider bg-surface px-3 text-[0.8125rem] text-text-primary focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action" value={dayDate} onChange={(event) => { changeScope("day", event.target.value); }}>
            {days.map((day) => <option key={day.date} value={day.date}>{day.title || `Day ${day.dayNumber}`}</option>)}
          </select>
        )}
      </div>

      {anchorTitle && !gap && (
        <p className="mt-2 mb-0 wrap-anywhere text-[0.8125rem] text-text-secondary" role="status">
          Exploring near <strong className="text-text-primary">{anchorTitle}</strong>
        </p>
      )}

      {scope === "day" && gaps.length > 0 && (
        <div className="mt-3 rounded-2xl border border-solid border-divider bg-surface-subtle p-3">
          <p className="m-0 text-[0.75rem] font-bold text-text-primary">Free time between stops</p>
          <p className="mt-0.5 mb-2 text-xs leading-[1.4] text-text-secondary">Time remaining after estimated travel.</p>
          <div className="flex flex-col gap-1.5">
            {gaps.map((option) => {
              const isActive = gap?.afterStop.id === option.afterStop.id && gap?.beforeStop.id === option.beforeStop.id;
              return (
                <button key={`${option.afterStop.id}:${option.beforeStop.id}`} type="button" aria-pressed={isActive} className="flex min-h-10 items-center justify-between gap-3 rounded-xl border border-solid border-divider bg-surface px-3 text-left text-[0.75rem] leading-[1.35] text-text-primary aria-pressed:border-action aria-pressed:bg-selected" onClick={() => selectGap(option)}>
                  <span className="min-w-0 truncate">{option.afterStop.title} → {option.beforeStop.title}</span>
                  <span className="flex-none font-semibold tabular-nums">{formatVisitDuration(option.freeMinutes)} free</span>
                </button>
              );
            })}
          </div>
        </div>
      )}

      <div className="mt-3 flex flex-wrap gap-1.5" role="group" aria-label="Filter suggestions">
        {filterOptions.map((option) => (
          <button key={option.value} type="button" aria-pressed={filters.includes(option.value)} className="press-feedback min-h-10 rounded-pill hover:border-text-secondary pointer-coarse:min-h-11 border border-solid border-divider bg-surface px-3 text-[0.75rem] font-semibold text-text-secondary aria-pressed:border-action aria-pressed:bg-action aria-pressed:text-on-action" onClick={() => toggleFilter(option.value)}>
            {option.label}
          </button>
        ))}
      </div>
      {days.length === 0 && canEdit && (
        <button type="button" className="mt-3 inline-flex min-h-9 items-center rounded-pill border border-solid border-divider bg-surface px-3 text-[0.75rem] font-semibold text-text-primary hover:bg-surface-subtle focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action" onClick={onSetDates}>
          Set dates to add a place to Plan
        </button>
      )}
      {rainy && (
        <p className="mt-2 mb-0 text-[0.75rem] leading-[1.4] text-text-secondary" role="status">Rain is in the selected forecast. Indoor ideas are included first when available.</p>
      )}
    </header>
  );
}
