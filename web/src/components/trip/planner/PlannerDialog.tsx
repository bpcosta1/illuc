import { useState } from "react";
import type { PlannerProgress, PlannerRow } from "../../../api/types";
import { formatLocalDateLong, isFixedScheduleStop } from "../../../lib/dates";
import { TRAVEL_MODE_VERBS } from "../../../lib/schedulePlanning";
import { ArrowRightIcon, CheckIcon, CloudRainIcon, LockIcon, WalkIcon } from "../../Icons";
import { Modal } from "../../Modal";
import { btnClass, btnLinkClass, inputClass, metaTextClass, segmentedBtnClass } from "../../uiClasses";
import { gapTint } from "../gap/gapPresentation";
import type { PlannerDialogState } from "./usePlanner";

type Props = {
  state: PlannerDialogState;
  booked: ReadonlySet<string>;
  besideMap: boolean;
};

const progressLabels: Record<PlannerProgress, string> = {
  completed: "Done", delayed: "Delayed", skipped: "Skip", planned: "Reset",
};

function Settings({ state, booked }: Pick<Props, "state" | "booked">) {
  const { draft, edit, hours, indoor, allowRouting } = state;
  const { day, stop, progress, departureTime, flexible } = draft;
  const boundary = day.stops.reduce((last, item, index) =>
    item.id === stop?.id || item.progress === "completed" || item.progress === "delayed" ? index : last, -1);
  const candidates = day.stops.slice(boundary + 1).filter((item) =>
    item.start && item.progress !== "skipped" && !isFixedScheduleStop(item, booked));
  return (
    <div className="flex flex-col gap-4">
      {stop && (
        <>
          <div className="flex flex-wrap gap-1 rounded-2xl bg-surface-subtle p-1" role="group" aria-label="Visit status">
            {(Object.keys(progressLabels) as PlannerProgress[]).map((value) => {
              if (value === "planned" && (!stop.progress || stop.progress === "planned")) return null;
              if (value === "delayed" && (stop.start?.date !== day.date || (stop.end && stop.end.date !== day.date))) return null;
              return (
                <button key={value} type="button" className={`${segmentedBtnClass(value === progress)} flex-1`}
                  aria-pressed={value === progress} onClick={() => edit({ progress: value })}>
                  {progressLabels[value]}
                </button>
              );
            })}
          </div>
          {progress === "delayed" && (
            <label className="flex flex-wrap items-center justify-between gap-2 text-sm font-semibold">
              New departure
              <input type="time" required className={inputClass({ width: "w-auto" })}
                value={departureTime} onChange={(event) => edit({ departureTime: event.target.value })} />
            </label>
          )}
        </>
      )}
      {hours.length > 0 && (
        <div className={`rounded-2xl p-4 text-sm ${gapTint}`}>
          <p className="m-0 flex items-center gap-2 font-semibold"><CloudRainIcon size={18} /> Rain in the forecast</p>
          <p className="mb-1 mt-2 leading-normal">Check visits around {hours.map((hour) => String(hour).padStart(2, "0") + ":00").join(", ")}.</p>
          {indoor && <button type="button" className={btnLinkClass({ className: "underline" })} onClick={indoor}>Explore indoor places</button>}
        </div>
      )}
      {progress !== "planned" && <div>
        <h3 className="m-0 text-base font-semibold">Which times can move?</h3>
        <p className="mb-1 mt-1 text-sm leading-normal text-text-secondary">
          Untimed activities are flexible. Bookings and unchecked times stay fixed.
        </p>
        {candidates.map((item) => (
          <label key={item.id} className="flex min-h-12 cursor-pointer items-center gap-3 border-0 border-b border-solid border-divider py-1 text-sm">
            <input type="checkbox" className="size-4 shrink-0 accent-action" checked={flexible.includes(item.id)}
              onChange={(event) => edit({ flexible: event.target.checked
                ? [...flexible, item.id] : flexible.filter((id) => id !== item.id) })} />
            <span className="font-medium tabular-nums">{item.start?.time}</span>
            <span className="wrap-anywhere">{item.title}</span>
          </label>
        ))}
      </div>}
      {!allowRouting && <p className={metaTextClass}>Automatic routing is unavailable or turned off. Some travel times may be unknown.</p>}
      {state.preview && !state.option && <p role="status" className="m-0 rounded-field bg-surface-subtle p-3 text-sm">{state.preview.message || "No changes suggested for this day."}</p>}
    </div>
  );
}

function Timeline({ rows, state, suggested }: {
  rows: PlannerRow[];
  state: PlannerDialogState;
  suggested: boolean;
}) {
  const active = rows.filter((row) => row.progress !== "skipped");
  const legs = active.slice(1);
  const known = legs.length > 0 && legs.every((leg) => leg.travelMinutes != null);
  const total = legs.reduce((sum, leg) => sum + (leg.travelMinutes ?? 0), 0);
  const stops = new Map(state.draft.day.stops.map((stop) => [stop.id, stop]));
  return (
    <section className={`min-w-0 rounded-[20px] border border-solid p-4 ${suggested ? gapTint + " border-[#397bd6]/40" : "border-divider"}`}>
      <header className="flex flex-wrap items-center justify-between gap-1 border-0 border-b border-solid border-divider pb-3">
        <h3 className="m-0 text-lg font-semibold tracking-tight">{suggested ? "Suggested" : "Current"}</h3>
        {known && <span className="inline-flex items-center gap-1 text-sm font-medium">{legs.every((leg) => leg.mode === "walking") && <WalkIcon size={17} />}{total} min</span>}
      </header>
      <ol className="m-0 list-none p-0">
        {rows.map((row, i) => {
          const changed = suggested && state.option?.changedStopIds.includes(row.stopId);
          const skipped = row.progress === "skipped";
          const mode = row.mode === "skip" ? "Leg skipped" : row.mode && TRAVEL_MODE_VERBS[row.mode];
          const details = [
            skipped ? "Skipped" : row.progress === "completed" ? "Completed" :
              row.progress === "delayed" ? `Leaving at ${row.departureTime}` : "",
            !skipped && row.durationMinutes ? `${row.durationMinutes} min` : "",
            row.fixed && !skipped ? "Fixed" : "",
          ].filter(Boolean);
          return (
            <li key={row.stopId} className="pt-4">
              {!skipped && row !== active[0] && (
                <span className="mb-3 ml-3 flex items-center gap-1 border-0 border-l-2 border-dashed border-divider pl-6 text-[13px] text-text-secondary">
                  {row.mode === "walking" && <WalkIcon size={16} />}
                  {row.mode === "skip" ? mode : row.travelMinutes == null ? "Travel time unknown" : `${row.travelMinutes} min ${mode ?? "travel"}`}
                </span>
              )}
              <div className="flex items-start gap-2 text-sm">
                <span className={`grid size-7 shrink-0 place-items-center rounded-full text-[13px] font-bold ${suggested ? "bg-[#185ac8] text-white" : "bg-selected"}`}>{i + 1}</span>
                <span className="pt-1 font-semibold tabular-nums">{row.startTime ?? "Any"}</span>
                <div className="min-w-0 flex-1 pt-1">
                  <strong className={`block wrap-anywhere ${changed ? "text-[#134fae] [[data-resolved-theme=dark]_&]:text-[#9ec6ff]" : ""}`}>
                    {stops.get(row.stopId)?.title}
                  </strong>
                  {(details.length > 0 || changed) && (
                    <p className={metaTextClass}>{[...details, changed && "Changed"].filter(Boolean).join(" · ")}</p>
                  )}
                </div>
                {row.fixed && <LockIcon size={15} className="mt-1 shrink-0" />}
              </div>
            </li>
          );
        })}
      </ol>
    </section>
  );
}

function Comparison({ state }: { state: PlannerDialogState }) {
  const { preview, option, choice, select } = state;
  const [suggested, setSuggested] = useState(true);
  if (!preview || !option) return null;
  const count = option.changedStopIds.length;
  return (
    <div className="flex flex-col gap-4">
      {preview.options.length > 1 && (
        <div className="flex flex-wrap gap-2" role="group" aria-label="Suggested changes">
          {preview.options.map((candidate, i) => (
            <button type="button" key={candidate.id} onClick={() => select(i)} aria-pressed={choice === i}
              className={`${segmentedBtnClass(choice === i)} flex-1 px-3 py-1 wrap-anywhere`}>{candidate.title}</button>
          ))}
        </div>
      )}
      <div>
        <p className="m-0 text-sm leading-normal">{option.reason}</p>
        <p className="mb-0 mt-1 text-sm font-semibold">
          {count} {count === 1 ? "stop" : "stops"} affected
          {option.savedMinutes != null && option.savedMinutes > 0 && ` · ${option.savedMinutes} min saved`}
        </p>
      </div>
      {option.warning && <p className="m-0 rounded-xl bg-error-surface p-3 text-sm font-medium" role="alert">{option.warning}</p>}
      <div role="group" aria-label="Compare itineraries" className="grid grid-cols-2 gap-2 @min-[590px]:hidden">
        <button type="button" className={segmentedBtnClass(!suggested)} aria-pressed={!suggested} onClick={() => setSuggested(false)}>Current</button>
        <button type="button" className={segmentedBtnClass(suggested)} aria-pressed={suggested} onClick={() => setSuggested(true)}>Suggested</button>
      </div>
      <div className="grid gap-3 @min-[590px]:grid-cols-2">
        <div className={suggested ? "hidden @min-[590px]:block" : ""}><Timeline rows={preview.current} state={state} suggested={false} /></div>
        <div className={suggested ? "" : "hidden @min-[590px]:block"}><Timeline rows={option.rows} state={state} suggested /></div>
      </div>
    </div>
  );
}

export function PlannerDialog({ state, booked, besideMap }: Props) {
  const { draft, option, disabled, busy, loading, error, close, back, check, apply } = state;
  const { day, stop, progress, departureTime } = draft;
  const title = option?.title ?? (stop ? `Update ${stop.title}` : "Plan this day");
  const blocked = progress === "delayed" && !departureTime;
  return (
    <Modal title={title} subtitle={[formatLocalDateLong(day.date), day.title].filter(Boolean).join(" · ")}
      onClose={close} size={option ? "wide" : "compact"}
      classes={{
        title: "text-[1.4rem]!",
        backdrop: besideMap ? "bg-transparent! justify-start! pt-[var(--plan-content-top)]! pb-[var(--plan-panel-bottom)]!" : "",
        panel: `@container ${besideMap ? "h-full! max-h-full! max-w-[var(--plan-width)]!" : ""}`,
      }}
      footer={(
        <>
          {error && <p role="alert" className="mb-3 mt-0 text-sm text-text-primary">{error}</p>}
          <div className="flex flex-wrap items-center justify-between gap-2">
            <button type="button" className={btnClass("secondary")} disabled={busy} onClick={option ? back : close}>
              {option ? "Adjust" : "Cancel"}
            </button>
            {option && <button type="button" className={btnLinkClass({ className: "max-sm:hidden!" })} disabled={busy} onClick={close}>Keep current plan</button>}
            <button type="button" className={btnClass("primary")} disabled={disabled || blocked}
              onClick={() => void (option ? apply() : check())}>
              {option ? <>Apply changes <CheckIcon size={17} /></> : loading ? "Checking day…" : <>Preview changes <ArrowRightIcon size={17} /></>}
            </button>
          </div>
        </>
      )}>
      {option ? <Comparison state={state} /> : <Settings state={state} booked={booked} />}
    </Modal>
  );
}
