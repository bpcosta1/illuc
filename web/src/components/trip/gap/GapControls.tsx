import { formatLocalDatePill, type TripDaySlot } from "../../../lib/dates";
import { EXPLORE_VISIT_STEP_MINUTES, MAX_EXPLORE_VISIT_MINUTES } from "../../../lib/exploreGapTime";
import type { ExploreItem } from "../../../lib/exploreModel";
import { formatVisitDuration } from "../../../lib/schedulePlanning";
import { AlertIcon, CheckIcon, CompassIcon, MapPinIcon, PlusIcon, UtensilsIcon } from "../../Icons";
import { PlaceThumbnail } from "../../maps/PlaceThumbnail";
import type { PlanGapExploreState } from "../plan-workspace/usePlanGapExplore";
import { gapIconButton, gapTimeLabel } from "./gapPresentation";

export function GapThumbnail({ item, online, inline = false }: { item: ExploreItem; online: boolean; inline?: boolean }) {
  const dimensions = inline
    ? "!h-auto !w-full aspect-[1.4] !rounded-lg"
    : "!size-[4.25rem] !rounded-xl min-[1200px]:!size-[5.25rem]";
  const Symbol = item.category === "food" ? UtensilsIcon : item.category === "sights" ? CompassIcon : MapPinIcon;
  return (
    <PlaceThumbnail
      key={item.location.metadata?.enrichment?.imageUrl}
      src={item.location.metadata?.enrichment?.imageUrl}
      alt=""
      online={online}
      className={dimensions}
      fallback={(
        <span className={`grid shrink-0 place-items-center bg-surface-subtle text-text-secondary ${dimensions}`} aria-hidden="true">
          <Symbol size={inline ? 20 : 23} />
        </span>
      )}
    />
  );
}

export function VisitDuration({ state }: { state: PlanGapExploreState }) {
  const minutes = state.durationMinutes;
  return (
    <div role="group" aria-label="Visit duration" className="inline-flex flex-none items-center rounded-pill border border-solid border-divider bg-surface px-0.5">
      <button type="button" className={gapIconButton} aria-label="Shorten visit by 15 minutes" onClick={() => state.stepDuration(-1)} disabled={minutes <= EXPLORE_VISIT_STEP_MINUTES}>
        <span aria-hidden="true" className="text-xl leading-none">−</span>
      </button>
      <span className="whitespace-nowrap px-1 text-[0.8125rem] font-semibold tabular-nums" aria-live="polite">{formatVisitDuration(minutes)}</span>
      <button type="button" className={gapIconButton} aria-label="Extend visit by 15 minutes" onClick={() => state.stepDuration(1)} disabled={minutes >= MAX_EXPLORE_VISIT_MINUTES}>
        <PlusIcon size={16} />
      </button>
    </div>
  );
}

export function GapStatus({ state, arrival = true }: { state: PlanGapExploreState; arrival?: boolean }) {
  if (!state.selected || !state.gap || state.detour.stale) return null;
  if (state.hours.hours === "closed") {
    return <p className="m-0 rounded-xl bg-surface px-3 py-2 text-sm" role="status">Outside opening hours. Shorten the visit or choose another idea.</p>;
  }
  if (!state.timing) {
    return (
      <p className="m-0 rounded-xl bg-surface-subtle px-3 py-2 text-[0.8125rem] font-medium text-text-secondary" role="status">
        {state.detour.loading ? "Checking walking route…" : "Timing and fit are unavailable."}
      </p>
    );
  }
  const { remainingMinutes, arrival: moment } = state.timing;
  const late = remainingMinutes < 0;
  const duration = formatVisitDuration(Math.abs(remainingMinutes));
  const balance = late ? `${duration} over the gap` : remainingMinutes === 0 ? "No time to spare" : `${duration} to spare`;
  const arrivalLabel = arrival && moment
    ? `Arrive ${gapTimeLabel(moment, state.gap.date, state.gap.beforeStop.start?.timeZone)} · `
    : "";
  const tint = !late && state.hours.hours === "unknown" ? "bg-surface text-text-secondary" : late
    ? "bg-[color-mix(in_srgb,#cb7430_13%,var(--color-surface))] text-text-primary"
    : "bg-[color-mix(in_srgb,#45a35d_12%,var(--color-surface))] text-[#185e2c] [[data-resolved-theme=dark]_&]:text-[#9ee2ad]";
  return (
    <p className={`m-0 flex flex-wrap items-center gap-x-2 gap-y-1 rounded-xl px-2.5 py-2 text-[0.8125rem] font-semibold tabular-nums ${tint}`} role="status">
      {arrival && state.hours.hours === "open" && (
        <span className="w-full font-medium">
          {state.timing.start.time} - {state.timing.end.time} · {state.hours.label}
          {state.hours.wait > 0 && ` · Wait ${state.hours.wait} min`}
        </span>
      )}
      {late ? <AlertIcon size={16} className="shrink-0" /> : state.hours.hours === "open" && <CheckIcon size={16} className="shrink-0" />}
      <span>{arrivalLabel}{balance}{arrival && state.hours.hours === "unknown" && " · Check opening hours"}</span>
    </p>
  );
}

export function ExploreFeedback({ state, online, onRefresh }: {
  state: PlanGapExploreState;
  online: boolean;
  onRefresh?: () => void;
}) {
  if (state.detour.stale) {
    return <p role="alert" className="m-0 text-sm">
      The trip changed. Refresh to check this gap.
      {onRefresh && <button type="button" className="ml-1 min-h-10 border-0 bg-transparent font-semibold text-inherit underline" onClick={onRefresh}>Refresh trip</button>}
    </p>;
  }
  if (state.loading) return <p className="m-0 py-2 text-sm text-text-secondary" role="status">Finding ideas for this gap…</p>;
  if (state.failed) {
    return <p className="m-0 py-2 text-sm text-text-secondary" role="status">{online ? "Explore ideas are unavailable. Showing any unplanned Saved places." : "You’re offline. Showing any unplanned Saved places."}</p>;
  }
  if (state.partial) return <p className="m-0 py-2 text-sm text-text-secondary" role="status">Some discovery sources are unavailable.</p>;
  if (!state.suggestions.length) return <p className="m-0 py-2 text-sm text-text-secondary" role="status">No ideas for this gap yet.</p>;
  return null;
}

export function GapDayHeading({ day }: { day: TripDaySlot }) {
  const { weekday, monthDay } = formatLocalDatePill(day.date);
  return (
    <div className="flex items-center justify-between gap-3 px-4 pt-2 pb-1 [@media(max-height:640px)]:hidden">
      <h2 className="m-0 truncate text-lg font-bold">{day.title || (day.dayNumber ? `Day ${day.dayNumber}` : "Itinerary")}</h2>
      <span className="shrink-0 text-sm font-medium text-text-secondary">{weekday}, {monthDay}</span>
    </div>
  );
}
