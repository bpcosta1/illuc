import { formatVisitDuration } from "../../lib/schedulePlanning";
import { CheckIcon, CloseIcon, PlusIcon, WalkIcon } from "../Icons";
import { ExploreFeedback, GapStatus, GapThumbnail, VisitDuration } from "./gap/GapControls";
import { addButton, exploreImpact, gapDuration, gapIconButton, gapTimeLabel, gapTint } from "./gap/gapPresentation";
import type { PlanGapExploreState } from "./plan-workspace/usePlanGapExplore";

export { PlanGapExplorePanel } from "./gap/GapIdeasPanel";

const timelineRow = "plan-travel-row relative list-none pl-[calc(var(--stop-pin)_+_var(--stop-gap))] py-1.5 max-[959px]:py-0.5";

function WalkingTime({ seconds }: { seconds: number | undefined }) {
  if (seconds === undefined) return null;
  const minutes = Math.ceil(seconds / 60);
  return (
    <span className="inline-flex items-center gap-1.5 rounded-pill bg-surface-subtle px-2.5 py-1.5 text-[0.75rem] font-medium text-text-secondary">
      <WalkIcon size={15} />{gapDuration(minutes)} walk
    </span>
  );
}

export function PlanGapInline({
  state,
  online,
  onExpand,
  onRefresh,
  onClose,
}: {
  state: PlanGapExploreState;
  online: boolean;
  onExpand: () => void;
  onRefresh?: () => void;
  onClose: () => void;
}) {
  if (!state.gap) return null;
  const firstIdeas = state.suggestions.slice(0, 3);
  const items = state.selected && !firstIdeas.some((idea) => idea.key === state.selected?.key)
    ? [...firstIdeas.slice(0, 2), state.selected]
    : firstIdeas;
  return (
    <li className={timelineRow}>
      <section aria-label="Explore this gap" className={`flex min-w-0 flex-col gap-2 rounded-[20px] p-3 text-text-primary ${gapTint}`}>
        <div className="flex items-center justify-between gap-1">
          <div className="flex flex-wrap items-baseline gap-x-2 gap-y-0.5">
            <h3 className="m-0 text-[1rem] font-bold tracking-tight">Explore this gap</h3>
            {state.gap.freeMinutes !== undefined && (
              <span className="text-[0.8125rem] font-semibold text-text-secondary">{formatVisitDuration(state.gap.freeMinutes)} free</span>
            )}
          </div>
          <button type="button" className={gapIconButton} aria-label="Dismiss gap preview" onClick={onClose}><CloseIcon size={17} /></button>
        </div>
        <ExploreFeedback state={state} online={online} onRefresh={onRefresh} />
        {items.length > 0 && (
          <div className="grid auto-cols-fr grid-flow-col gap-2 [&:has(>button:only-child)]:max-w-44">
            {items.map((item) => {
              const selected = state.selected?.key === item.key;
              return (
                <button key={item.key} type="button" aria-label={`Preview ${item.location.name}`} aria-pressed={selected} onClick={() => state.select(item)}
                  className="relative flex min-w-0 flex-col rounded-xl border border-solid border-divider bg-surface p-1 text-left text-text-primary hover:border-action aria-pressed:border-[#397bd6] aria-pressed:ring-1 aria-pressed:ring-[#397bd6] focus-visible:outline-2 focus-visible:outline-action">
                  <GapThumbnail item={item} online={online} inline />
                  {selected && <span className="absolute right-2 top-2 grid size-5 place-items-center rounded-full bg-[#1d5ebc] text-white ring-1 ring-white"><CheckIcon size={13} /></span>}
                  <span className="block w-full p-1">
                    <strong className="line-clamp-2 wrap-anywhere text-[0.8125rem] leading-tight">{item.location.name}</strong>
                    <span className="mt-1 block text-xs leading-tight text-text-secondary">{exploreImpact(state, item)}</span>
                  </span>
                </button>
              );
            })}
          </div>
        )}
        {state.selected && (
          <>
            <div className="flex flex-wrap items-center justify-center gap-2 rounded-xl bg-surface px-1.5 py-1.5">
              <WalkingTime seconds={state.detour.firstSeconds} />
              <VisitDuration state={state} />
              <WalkingTime seconds={state.detour.secondSeconds} />
            </div>
            <GapStatus state={state} />
          </>
        )}
        <div className="flex flex-wrap items-center justify-between gap-2">
          {items.length > 0 && (
            <button type="button" className="min-h-10 rounded-lg border-0 bg-transparent px-1 text-[0.8125rem] font-semibold text-text-primary underline underline-offset-3 focus-visible:outline-2 focus-visible:outline-action" data-gap-expand onClick={onExpand}>
              See all ideas
            </button>
          )}
          {state.canSchedule && <button type="button" className={addButton} onClick={state.schedule}>Add to gap</button>}
        </div>
      </section>
    </li>
  );
}

export function PlanGapPreview({ state }: { state: PlanGapExploreState }) {
  if (!state.selected || !state.gap) return null;
  const { start, end } = state.timing ?? {};
  const timeRange = start && end
    ? `${start.time} - ${gapTimeLabel(end, state.gap.date, start.timeZone)}`
    : "";
  return (
    <>
      {state.detour.firstSeconds !== undefined && <li className={timelineRow}><WalkingTime seconds={state.detour.firstSeconds} /></li>}
      <li className={timelineRow}>
        <span aria-hidden="true" className="absolute left-0 top-3 grid size-[var(--stop-pin)] place-items-center rounded-full border border-dashed border-[#397bd6] bg-surface text-[#397bd6]"><PlusIcon size={17} /></span>
        <div className={`flex flex-wrap items-center justify-between gap-x-2 gap-y-1 rounded-2xl border border-dashed border-[#397bd6] px-3 py-2.5 max-[959px]:py-1.5 ${gapTint}`} data-gap-preview>
          <div className="min-w-[7rem] flex-1">
            {timeRange && <p className="m-0 text-[0.8125rem] font-semibold text-text-secondary tabular-nums">{timeRange}</p>}
            <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
              <strong className="line-clamp-2 wrap-anywhere text-sm text-text-primary">{state.selected.location.name}</strong>
              <span className="rounded-pill bg-surface px-2 py-0.5 text-[0.6875rem] font-semibold text-text-secondary max-[959px]:absolute max-[959px]:right-3 max-[959px]:top-0.5 max-[959px]:-translate-y-1/2 max-[959px]:border max-[959px]:border-solid max-[959px]:border-[#397bd6]">Preview</span>
            </div>
          </div>
          <VisitDuration state={state} />
        </div>
      </li>
      {state.detour.secondSeconds !== undefined && <li className={timelineRow}><WalkingTime seconds={state.detour.secondSeconds} /></li>}
      <li className={`${timelineRow} max-[959px]:hidden`}><GapStatus state={state} /></li>
    </>
  );
}
