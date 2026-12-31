import { useId, useRef, useState, type ReactNode } from "react";
import { exploreCategoryLabels, type ExploreItem } from "../../../lib/exploreModel";
import { formatVisitDuration } from "../../../lib/schedulePlanning";
import { ArrowRightIcon, BookmarkIcon, CloseIcon, CompassIcon, ListIcon, MapIcon, UtensilsIcon } from "../../Icons";
import { Attribution } from "../../maps/Attribution";
import type { PlanGapExploreState } from "../plan-workspace/usePlanGapExplore";
import { ExploreFeedback, GapStatus, GapThumbnail } from "./GapControls";
import { addButton, exploreImpact, gapButton, gapIconButton, gapTint } from "./gapPresentation";

const filters = [
  ["all", "All", null], ["food", "Food", UtensilsIcon], ["sights", "Sights", CompassIcon], ["saved", "Saved", BookmarkIcon],
] as const;

export function PlanGapExplorePanel({
  state,
  wide,
  online,
  showingMap,
  credits,
  onToggleMap,
  onRefresh,
  onClose,
}: {
  state: PlanGapExploreState;
  wide: boolean;
  online: boolean;
  showingMap: boolean;
  credits?: ReactNode;
  onToggleMap?: () => void;
  onRefresh?: () => void;
  onClose: () => void;
}) {
  const titleId = useId();
  const [fullHeight, setFullHeight] = useState(false);
  const dragStart = useRef<number | null>(null);
  const dragging = useRef(false);
  const [dragDistance, setDragDistance] = useState(0);
  const gap = state.gap;
  if (!gap) return null;

  return (
    <aside
      aria-labelledby={titleId}
      data-gap-explore-panel
      className={`absolute z-20 flex min-h-0 min-w-0 flex-col overflow-hidden border border-solid border-divider bg-surface text-text-primary shadow-dialog ${wide
        ? "top-[var(--plan-content-top)] bottom-[var(--plan-panel-bottom)] left-[calc(var(--plan-panel-edge)_+_18px)] w-[var(--gap-panel-width)] rounded-[var(--plan-panel-radius)] bg-[var(--plan-dense-bg)] backdrop-filter-[blur(var(--glass-blur))_saturate(120%)]"
        : "inset-x-0 bottom-0 max-h-[92%] rounded-t-[24px] motion-safe:transition-[height] motion-safe:duration-200"}`}
      style={wide ? undefined : { transitionDuration: dragDistance ? "0s" : undefined, height: `calc(${fullHeight ? "90%" : "52%"} - ${dragDistance}px)`, minHeight: "min(292px, 85%)" }}
      onKeyDown={(event) => {
        if (event.key === "Escape") {
          event.stopPropagation();
          if (fullHeight && !wide) setFullHeight(false);
          else onClose();
        }
      }}
    >
      {!wide && (
        <button
          type="button"
          className="mx-auto grid min-h-7 w-24 shrink-0 touch-none place-items-center rounded-full border-0 bg-transparent focus-visible:outline-2 focus-visible:outline-action"
          aria-label={fullHeight ? "Shrink ideas sheet" : "Expand ideas sheet"}
          aria-expanded={fullHeight}
          onClick={() => {
            if (!dragging.current) setFullHeight((value) => !value);
            dragging.current = false;
          }}
          onPointerDown={(event) => {
            if (event.button !== 0 || !event.isPrimary) return;
            dragStart.current = event.clientY;
            dragging.current = false;
            event.currentTarget.setPointerCapture?.(event.pointerId);
          }}
          onPointerMove={(event) => {
            if (dragStart.current === null) return;
            const distance = event.clientY - dragStart.current;
            if (Math.abs(distance) > 5) dragging.current = true;
            if (dragging.current) setDragDistance(distance);
          }}
          onPointerUp={(event) => {
            if (dragStart.current === null) return;
            const distance = event.clientY - dragStart.current;
            dragStart.current = null;
            setDragDistance(0);
            if (distance < -40) setFullHeight(true);
            if (distance > 40) {
              if (fullHeight) setFullHeight(false);
              else onClose();
            }
          }}
          onLostPointerCapture={() => {
            dragStart.current = null;
            setDragDistance(0);
          }}
        >
          <span className="h-1 w-10 rounded-full bg-divider" aria-hidden="true" />
        </button>
      )}
      <header className="shrink-0 px-3.5 pb-2 min-[960px]:px-4 min-[960px]:pt-3">
        <div className="flex items-center justify-between gap-2">
          <h2 id={titleId} className="m-0 text-[1.25rem] font-bold tracking-tight">Explore this gap</h2>
          <button type="button" aria-label="Close gap ideas" className={gapIconButton} onClick={onClose}><CloseIcon size={19} /></button>
        </div>
        {wide ? (
          <>
            <p className="m-0 flex items-baseline gap-1.5 text-[0.8125rem] font-semibold leading-snug">
              <span className="min-w-0 truncate" title={gap.afterStop.title}>{gap.afterStop.title}</span>
              <ArrowRightIcon size={14} className="shrink-0 self-center text-text-secondary" />
              <span className="min-w-0 truncate" title={gap.beforeStop.title}>{gap.beforeStop.title}</span>
            </p>
            {gap.freeMinutes !== undefined && (
              <p className="mt-1 mb-0 text-[0.8125rem] text-text-secondary">{formatVisitDuration(gap.freeMinutes)} free after {state.directMode === "walking" ? "walking" : "travel"}</p>
            )}
          </>
        ) : <GapStatus state={state} />}
        <div role="group" aria-label="Filter gap ideas" className="mt-2 flex gap-1.5 overflow-x-auto sm:gap-2">
          {filters.map(([value, name, Icon]) => (
            <button key={value} type="button" aria-pressed={state.filter === value} onClick={() => state.setFilter(value)} className={`${gapButton} shrink-0 max-[959px]:flex-auto max-[959px]:px-2 aria-pressed:border-action aria-pressed:bg-action aria-pressed:text-on-action`}>
              {!wide && Icon && <Icon size={15} className="max-[370px]:hidden" />}{name}
            </button>
          ))}
        </div>
      </header>
      <div className="flex min-h-0 flex-1 flex-col gap-2 overflow-y-auto overscroll-contain px-3.5 py-1 min-[960px]:px-4">
        <ExploreFeedback state={state} online={online} onRefresh={onRefresh} />
        {state.actionError && <p role="alert" className="m-0 text-[0.8125rem]">{state.actionError}</p>}
        {state.actionMessage && (
          <div className="flex items-center gap-2 text-[0.8125rem]" role="status">
            <span>{state.actionMessage}</span>
            {state.lastDismissed && <button type="button" className={gapButton} disabled={state.actionsLocked} onClick={() => void state.restore()}>Undo</button>}
          </div>
        )}
        {!state.loading && state.suggestions.length > 0 && state.shown.length === 0 && (
          <p className="m-0 py-2 text-sm text-text-secondary">No ideas in this filter.</p>
        )}
        {state.shown.map((item: ExploreItem) => {
          const selected = state.selected?.key === item.key;
          const name = item.location.name;
          return (
            <article key={item.key} data-selected={selected} className={`min-w-0 shrink-0 rounded-2xl border border-solid p-1.5 ${selected ? `border-[#397bd6] ${gapTint}` : "border-divider bg-surface"}`}>
              <div className="flex min-w-0 gap-1.5">
                <button type="button" aria-pressed={selected} aria-label={`Preview ${name}`} onClick={() => state.select(item)} className="flex min-w-0 flex-1 items-start gap-2.5 rounded-xl border-0 bg-transparent p-0 text-left text-text-primary focus-visible:outline-2 focus-visible:outline-action focus-visible:outline-offset-2">
                  <GapThumbnail item={item} online={online} />
                  <span className="min-w-0 flex-1 self-center py-0.5">
                    <strong className="block wrap-anywhere text-[0.9375rem] leading-tight">{name}</strong>
                    <span className="mt-1 block text-[0.75rem] leading-snug text-text-secondary">{exploreCategoryLabels[item.category]}{selected ? ` · ${formatVisitDuration(state.durationMinutes)} visit` : ""}</span>
                    <span className="mt-0.5 block text-[0.75rem] leading-snug font-semibold text-text-secondary">{exploreImpact(state, item)}</span>
                  </span>
                </button>
                {state.canSave && !item.fallback && !item.savedPlaceId && (
                  <button type="button" aria-label={`Save ${name}`} className={gapIconButton} disabled={state.actionsLocked} onClick={() => state.save(item)}><BookmarkIcon size={17} /></button>
                )}
                {item.savedPlaceId && <span className={gapIconButton} title="Saved for this trip"><BookmarkIcon size={17} filled /><span className="sr-only">Saved for this trip</span></span>}
              </div>
              {selected && (
                <details className="px-1 text-[0.75rem] leading-snug text-text-secondary">
                  <summary className="min-h-6 cursor-pointer pt-1 font-semibold">Details and actions</summary>
                  <p className="m-0">{item.reason}</p>
                  {item.foodTip && <p className="mt-1 mb-0">{item.foodTip}</p>}
                  {state.rainy && item.category === "outdoors" && <p className="mt-1 mb-0">Rain is in the forecast.</p>}
                  {!item.openingIntervals && item.hoursStatus === "closed" && <p className="mt-1 mb-0">Reported closed. Confirm hours with the venue.</p>}
                  {item.location.metadata?.attribution?.length ? <Attribution labels={item.location.metadata.attribution} /> : null}
                  {!item.fallback && <button type="button" aria-label={`Dismiss ${name}`} className="min-h-8 rounded border-0 bg-transparent px-0.5 text-text-secondary underline hover:text-text-primary focus-visible:outline-2 focus-visible:outline-action disabled:opacity-45" disabled={state.actionsLocked} onClick={() => void state.dismiss(item)}>Dismiss idea</button>}
                </details>
              )}
            </article>
          );
        })}
      </div>
      {(state.selected || onToggleMap) && (
        <footer className="flex shrink-0 flex-col gap-2 border-0 border-t border-solid border-divider bg-surface p-3 pb-[max(12px,env(safe-area-inset-bottom))]">
          {wide && <GapStatus state={state} arrival={false} />}
          <div className="flex gap-2">
            {state.selected && state.canSchedule && <button type="button" className={`${addButton} min-w-0 flex-1 truncate`} onClick={state.schedule}>Add {state.selected.location.name}</button>}
            {onToggleMap && (
              <button type="button" className={`${gapButton} ml-auto min-h-11`} aria-label={showingMap ? "Show itinerary" : "Show map"} onClick={() => { setFullHeight(false); onToggleMap(); }}>
                {showingMap ? <ListIcon size={19} /> : <MapIcon size={19} />}
              </button>
            )}
          </div>
          {credits && <div className="text-center empty:hidden">{credits}</div>}
        </footer>
      )}
    </aside>
  );
}
