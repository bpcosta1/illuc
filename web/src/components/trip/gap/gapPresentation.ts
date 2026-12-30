import type { LocalMoment } from "../../../api/types";
import { formatExploreDistance, type ExploreItem } from "../../../lib/exploreModel";
import { formatVisitDuration } from "../../../lib/schedulePlanning";
import type { PlanGapExploreState } from "../plan-workspace/usePlanGapExplore";

export const gapTint = "bg-[color-mix(in_srgb,#4389eb_11%,var(--color-surface))]";
export const gapButton = "press-feedback inline-flex min-h-10 items-center justify-center gap-1.5 rounded-pill border border-solid border-divider bg-surface px-3 text-[0.8125rem] font-semibold text-text-primary hover:bg-selected disabled:opacity-45 focus-visible:outline-2 focus-visible:outline-action";
export const gapIconButton = "press-feedback inline-flex size-10 shrink-0 items-center justify-center rounded-full border-0 bg-transparent text-text-secondary hover:bg-selected hover:text-text-primary disabled:opacity-45 focus-visible:outline-2 focus-visible:outline-action pointer-coarse:size-11";
export const addButton = "press-feedback min-h-11 rounded-pill border-0 bg-action px-4 py-2 text-sm leading-tight font-semibold text-on-action hover:bg-action-hover focus-visible:outline-2 focus-visible:outline-action focus-visible:outline-offset-2";

export function gapTimeLabel(moment: LocalMoment, day: string, zone?: string | null) {
  const local = moment.date === day ? moment.time : `${moment.date} ${moment.time}`;
  return moment.timeZone && zone !== moment.timeZone ? `${local} ${moment.timeZone}` : local;
}

export function gapDuration(minutes: number) {
  return minutes < 60 ? `${minutes} min` : formatVisitDuration(minutes);
}

export function exploreImpact(state: PlanGapExploreState, item: ExploreItem) {
  if (state.selected?.key === item.key && state.extraTravelMinutes !== undefined) {
    const extra = state.extraTravelMinutes;
    if (extra === 0) return "Same travel time";
    const mode = state.directMode === "walking" ? "walk" : "travel";
    return extra > 0
      ? `+${gapDuration(extra)} ${mode}`
      : `${gapDuration(-extra)} less ${mode}`;
  }
  const distance = item.detourMeters == null ? "" : formatExploreDistance(item.detourMeters);
  if (state.selected?.key === item.key && !state.detour.loading) return "Travel time unavailable";
  return distance ? `${distance} extra, straight line` : "Select to check travel";
}
