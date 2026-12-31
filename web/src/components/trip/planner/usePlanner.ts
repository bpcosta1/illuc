import { useEffect, useRef, useState } from "react";
import { isStaleRevisionError } from "../../../api/client";
import type { DayWeather, ItineraryStop, PlannerPreview, PlannerProgress, PlannerRequest } from "../../../api/types";
import type { TripDaySlot } from "../../../lib/dates";
import { rainyConditions } from "../../../lib/exploreModel";
import { addMinutesToLocalMoment, resolveEffectiveEndMoment } from "../../../lib/schedulePlanning";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";

type Draft = {
  day: TripDaySlot;
  revision: number;
  stop?: ItineraryStop;
  progress?: PlannerProgress;
  departureTime: string;
  flexible: string[];
};

export function rainyHours(weather?: DayWeather) {
  if (weather?.kind !== "forecast") return [];
  return [...new Set((weather.hourly ?? []).filter(rainyConditions).map((point) => Number(point.time.slice(0, 2))))]
    .filter((hour) => Number.isInteger(hour) && hour >= 0 && hour < 24);
}

export function usePlanner(
  { api, snapshot, autoTravelEnabled, config, online, busy, write, onConflict, onGoToExplore }: TripPlanWorkspaceProps,
  forecast: ReadonlyMap<string, DayWeather>,
) {
  const { id, revision } = snapshot.trip;
  const [draft, setDraft] = useState<Draft>();
  const [preview, setPreview] = useState<PlannerPreview>();
  const [choice, setChoice] = useState(0);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);
  const option = preview?.options[choice];
  const hours = rainyHours(draft && forecast.get(draft.day.date));
  const allowRouting = Boolean(autoTravelEnabled && config?.capabilities.routing);
  const stale = draft && draft.revision !== revision;
  const disabled = busy || !online || loading || stale;

  function reset() {
    request.current?.abort();
    setLoading(false);
    setPreview(undefined);
    setChoice(0);
    setError("");
  }
  function close() {
    if (busy) return;
    reset();
    setDraft(undefined);
  }
  function open(day: TripDaySlot, stop?: ItineraryStop) {
    reset();
    const end = stop && (resolveEffectiveEndMoment(stop) ?? stop.start);
    const later = end && addMinutesToLocalMoment(end, 15);
    setDraft({
      day, revision, stop, flexible: [],
      departureTime: later && later.date === day.date ? later.time : "",
      progress: stop && (stop.progress && stop.progress !== "planned" ? "planned" : "completed"),
    });
  }
  async function check() {
    if (!draft || disabled) return;
    reset();
    const controller = new AbortController();
    request.current = controller;
    setLoading(true);
    const body: PlannerRequest = {
      expectedRevision: draft.revision, dayDate: draft.day.date, rainyHours: hours,
      flexibleStopIds: draft.progress === "planned" ? [] : draft.flexible, allowRouting,
      stopId: draft.stop?.id, progress: draft.progress,
      departureTime: draft.progress === "delayed" ? draft.departureTime : undefined,
    };
    try {
      const result = await api.previewPlanner(id, body, controller.signal);
      if (!controller.signal.aborted) setPreview(result);
    } catch (reason) {
      if (controller.signal.aborted) return;
      if (isStaleRevisionError(reason)) onConflict();
      setError(reason instanceof Error ? reason.message : "Could not preview the day. Try again.");
    } finally {
      if (!controller.signal.aborted) setLoading(false);
    }
  }
  async function apply() {
    if (!option || !draft || disabled) return;
    const saved = await write(
      () => api.applyPlanner(id, { expectedRevision: draft.revision, optionId: option.id }),
      "Itinerary updated.",
    );
    if (saved) close();
    else setError("Changes were not applied. Review your settings and preview again.");
  }
  return {
    open, close, draft, option, allowRouting,
    dialog: draft && {
      draft, preview, option, choice, hours, allowRouting, disabled, busy, loading,
      error: stale ? "The trip changed. Close this preview and review the updated day." :
        !online ? "Reconnect to preview or apply changes." : error,
      edit(patch: Partial<Pick<Draft, "progress" | "departureTime" | "flexible">>) {
        reset();
        setDraft({ ...draft, ...patch });
      },
      check, apply, close, back: reset,
      select(index: number) { setChoice(index); setError(""); },
      indoor: onGoToExplore && (() => {
        close();
        onGoToExplore(draft.day.date, draft.stop?.id, true);
      }),
    },
  };
}

export type PlannerDialogState = NonNullable<ReturnType<typeof usePlanner>["dialog"]>;
