import { useMemo, useState } from "react";
import type { ExploreQuery } from "../../../api/explore";
import type { DayWeather } from "../../../api/types";
import { stopEndpointKey } from "../../../lib/dayOrigins";
import { exploreGapPosition, freeMinutesBetween, type ExploreGapAnchor } from "../../../lib/exploreGaps";
import {
  DEFAULT_EXPLORE_VISIT_MINUTES,
  EXPLORE_VISIT_STEP_MINUTES,
  MAX_EXPLORE_VISIT_MINUTES,
  exploreGapInterval,
  exploreGapTiming,
  fitOpeningHours,
} from "../../../lib/exploreGapTime";
import { isForecastRainy, unplannedSavedFallback, type ExploreItem } from "../../../lib/exploreModel";
import { travelPairKey } from "../../../lib/schedulePlanning";
import { useExploreActions } from "../../../lib/useExploreActions";
import { useExploreGapRoute } from "../../../lib/useExploreGapRoute";
import { useTripExplore } from "../../../lib/useTripExplore";
import type { TravelLeg } from "../../../lib/useDayTravel";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";

const ignoreSnapshot = () => undefined;

type GapFilter = "all" | "food" | "sights" | "saved";

interface GapSelection {
  anchor: ExploreGapAnchor;
  day: string;
  expanded: boolean;
  wide: boolean;
  gapVisitsSaved: number;
  filter: GapFilter;
  itemKey?: string | null;
  savedPlaceId?: string;
  durationMinutes: number;
}

export function usePlanGapExplore({
  api,
  snapshot,
  days,
  selectedDay,
  active,
  online,
  routing,
  canEdit,
  busy,
  wide,
  todayWeather,
  onSnapshotChange,
  onSchedule,
  gapVisitsSaved = 0,
  legs,
}: Pick<TripPlanWorkspaceProps, "api" | "snapshot" | "days" | "selectedDay" | "online" | "busy" | "wide"> & {
  active: boolean;
  routing: boolean;
  canEdit: boolean;
  todayWeather: ReadonlyMap<string, DayWeather>;
  onSnapshotChange: TripPlanWorkspaceProps["onSilentSnapshot"];
  onSchedule: TripPlanWorkspaceProps["onScheduleGapVisit"];
  gapVisitsSaved?: number;
  legs: ReadonlyMap<string, TravelLeg>;
}) {
  const [selection, setSelection] = useState<GapSelection>();
  const [lastDismissed, setLastDismissed] = useState<ExploreItem>();
  const { id: tripId, revision } = snapshot.trip;
  const current = active && selection?.day === selectedDay && selection.gapVisitsSaved === gapVisitsSaved ? selection : undefined;
  // Reset the visit draft when the traveler changes day or leaves Plan.
  if (selection && !current) setSelection(undefined);
  if (current && current.wide !== wide) {
    setSelection({ ...current, wide, expanded: !wide || current.expanded });
  }
  const anchor = current?.anchor;
  const day = days.find((candidate) => candidate.date === anchor?.date);
  const afterIndex = day?.stops.findIndex((stop) => stop.id === anchor?.afterStopId) ?? -1;
  const afterStop = day?.stops[afterIndex];
  const beforeStop = day?.stops[afterIndex + 1];
  const position = anchor && exploreGapPosition(snapshot.days, anchor);
  const pairKey = anchor && travelPairKey(stopEndpointKey(anchor.afterStopId), stopEndpointKey(anchor.beforeStopId));
  const directLeg = pairKey ? legs.get(pairKey) : undefined;
  const gap = anchor && position !== undefined && afterStop && beforeStop?.id === anchor.beforeStopId &&
      exploreGapInterval(afterStop, beforeStop)
    ? { date: anchor.date, afterStop, beforeStop, position, freeMinutes: freeMinutesBetween(afterStop, beforeStop, directLeg) }
    : undefined;
  const rainy = gap ? isForecastRainy(todayWeather.get(gap.date)) : false;
  const query = useMemo<ExploreQuery>(() => ({
    date: anchor?.date,
    afterStopId: anchor?.afterStopId,
    beforeStopId: anchor?.beforeStopId,
    rainy,
  }), [anchor, rainy]);
  const result = useTripExplore({ active: Boolean(gap), api, online, query, revision, tripId });
  const actions = useExploreActions(api, snapshot, onSnapshotChange ?? ignoreSnapshot);
  const fallback = useMemo(() => result.error || result.response?.partial ? unplannedSavedFallback(snapshot) : [],
    [result.error, result.response?.partial, snapshot]);
  const overrides = actions.dismissalOverrides.revision === revision ? actions.dismissalOverrides.values : {};
  const items = (result.response?.results ?? [])
    .filter((item) => !(overrides[item.key] ?? item.dismissed))
    .filter((item) => item.openingIntervals ? item.openingIntervals.length > 0 : item.hoursStatus !== "closed");
  const knownSavedIds = new Set((result.response?.results ?? []).map((item) => item.savedPlaceId));
  const suggestions = [...items, ...fallback.filter((item) => !knownSavedIds.has(item.savedPlaceId))];
  const filter = current?.filter ?? "all";
  const shown = suggestions.filter((item) => filter === "all" ||
    (filter === "saved" ? Boolean(item.savedPlaceId) : item.category === filter));
  const selected = current?.itemKey === null
    ? undefined
    : shown.find((item) => item.key === current?.itemKey ||
      Boolean(current?.savedPlaceId && item.savedPlaceId === current.savedPlaceId)) ?? shown[0];
  const durationMinutes = current?.durationMinutes ?? DEFAULT_EXPLORE_VISIT_MINUTES;
  const detour = useExploreGapRoute(api, tripId, revision, gap, selected, online && routing);
  const hours = fitOpeningHours(
    gap && exploreGapTiming(gap.afterStop, gap.beforeStop, detour.firstSeconds, detour.secondSeconds, durationMinutes),
    selected?.openingIntervals,
    selected?.location.metadata?.timeZone,
  );
  const timing = hours.timing;
  const extraTravelMinutes = gap?.freeMinutes !== undefined && directLeg?.durationSeconds != null &&
      detour.firstSeconds !== undefined && detour.secondSeconds !== undefined
    ? Math.ceil(detour.firstSeconds / 60) + Math.ceil(detour.secondSeconds / 60) - Math.ceil(directLeg.durationSeconds / 60)
    : undefined;
  const canSchedule = Boolean(gap && selected && onSchedule && canEdit && online && !busy && !detour.loading && !detour.stale &&
    hours.hours !== "closed" && (!timing || timing.remainingMinutes >= 0));

  function change(patch: Partial<GapSelection>) {
    setSelection((previous) => previous ? { ...previous, ...patch } : previous);
  }

  return {
    anchor,
    gap,
    pairKey,
    unavailable: Boolean(anchor && !gap),
    expanded: Boolean(gap && current?.expanded),
    rainy,
    loading: result.loading,
    partial: Boolean(result.response?.partial),
    failed: Boolean(result.error),
    suggestions,
    selected,
    shown,
    filter,
    durationMinutes,
    timing,
    hours,
    directMode: directLeg?.mode,
    extraTravelMinutes,
    detour,
    canSchedule,
    canSave: canEdit && Boolean(onSnapshotChange),
    actionsLocked: busy || !online || detour.stale || Boolean(actions.pendingKey),
    actionError: actions.actionError,
    actionMessage: actions.actionMessage,
    lastDismissed,
    open(next: ExploreGapAnchor) {
      if (exploreGapPosition(snapshot.days, next) === undefined) return;
      actions.resetFeedback();
      setLastDismissed(undefined);
      setSelection({ anchor: next, day: selectedDay, expanded: !wide, wide, gapVisitsSaved, filter: "all", durationMinutes: DEFAULT_EXPLORE_VISIT_MINUTES });
    },
    close() {
      setSelection(undefined);
    },
    setExpanded(expanded: boolean) {
      change({ expanded });
    },
    setFilter(next: GapFilter) {
      if (next === filter) return;
      const keep = selected && (next === "all" || (next === "saved" ? selected.savedPlaceId : selected.category === next));
      change({ filter: next, itemKey: keep ? selected.key : undefined, savedPlaceId: keep ? selected.savedPlaceId : undefined });
    },
    select(item: ExploreItem) {
      change({ filter: current?.expanded ? filter : "all", itemKey: item.key, savedPlaceId: item.savedPlaceId });
    },
    stepDuration(direction: -1 | 1) {
      setSelection((previous) => previous && {
        ...previous,
        durationMinutes: Math.min(MAX_EXPLORE_VISIT_MINUTES, Math.max(
          EXPLORE_VISIT_STEP_MINUTES,
          previous.durationMinutes + direction * EXPLORE_VISIT_STEP_MINUTES,
        )),
      });
    },
    save(item: ExploreItem) {
      if (!canEdit || !online || busy || detour.stale || actions.pendingKey) return;
      setLastDismissed(undefined);
      void actions.save(item).then((savedPlaceId) => {
        if (savedPlaceId && selected?.key === item.key) {
          setSelection((previous) => previous && previous.anchor === anchor && (previous.itemKey === undefined || previous.itemKey === item.key)
            ? { ...previous, savedPlaceId }
            : previous);
        }
      });
    },
    async dismiss(item: ExploreItem) {
      if (!online || busy || detour.stale || actions.pendingKey) return;
      if (await actions.dismiss(item, true)) {
        setLastDismissed(item);
        setSelection((previous) => previous && previous.anchor === anchor && selected?.key === item.key &&
          (previous.itemKey === undefined || previous.itemKey === item.key)
          ? { ...previous, itemKey: null, savedPlaceId: undefined }
          : previous);
      }
    },
    async restore() {
      if (!lastDismissed || !online || busy || detour.stale || actions.pendingKey) return;
      if (await actions.dismiss(lastDismissed, false)) setLastDismissed(undefined);
    },
    schedule() {
      if (!canSchedule || !selected || !anchor || !onSchedule) return;
      onSchedule(selected, { anchor, durationMinutes, start: timing?.start ?? undefined });
    },
  };
}

export type PlanGapExploreState = ReturnType<typeof usePlanGapExplore>;
