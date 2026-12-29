import { useState } from "react";
import type { TravelLegMode } from "../../api/types";
import type { CandidateNeighborPreview, NeighborScheduleIssue } from "../../lib/schedulePlanning";
import { AlertIcon, ClockIcon } from "../Icons";
import { btnLinkClass, inputClass, pillClass } from "../uiClasses";

interface ScheduleImpactPreviewProps {
  preview: CandidateNeighborPreview;
  keptIds: ReadonlySet<string>;
  onKeepConflict: (issueId: string) => void;
  onChangeMode?: (
    fromEndpoint: string,
    toEndpoint: string,
    mode: TravelLegMode,
    manualDurationMinutes?: number | null,
  ) => void;
  onAdjustTime?: (issue: NeighborScheduleIssue) => void;
  onMoveStop?: () => void;
}

export function ScheduleImpactPreview({
  preview,
  keptIds,
  onKeepConflict,
  onChangeMode,
  onAdjustTime,
  onMoveStop,
}: ScheduleImpactPreviewProps) {
  const items: Array<{ label: string; issue: NeighborScheduleIssue }> = [];
  if (preview.previousIssue) {
    items.push({
      label: `Before (${preview.previousTitle ?? "previous visit"})`,
      issue: preview.previousIssue,
    });
  }
  if (preview.nextIssue) {
    items.push({
      label: `After (${preview.nextTitle ?? "next visit"})`,
      issue: preview.nextIssue,
    });
  }

  if (items.length === 0) return null;

  return (
    <div
      className="flex flex-col gap-2 p-3 border border-solid border-divider rounded-button bg-surface-subtle"
      role="region"
      aria-label="Neighboring schedule impact"
    >
      <div className="flex items-center gap-1.5 text-[0.875rem] text-text-primary">
        <ClockIcon size={15} />
        <strong>Schedule fit preview</strong>
      </div>
      <div className="flex flex-col gap-2">
        {items.map(({ label, issue }) => {
          const kept = keptIds.has(issue.id);
          return (
            <div
              key={issue.id}
              className="flex flex-col gap-1.5 p-2 rounded-field border border-solid border-divider bg-surface"
            >
              <div className="flex items-start gap-2">
                <AlertIcon size={15} />
                <div className="flex flex-col gap-1 min-w-0">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className="text-[0.8125rem] font-semibold">{label}</span>
                    {issue.shortfallMinutes != null && (
                      <span className={pillClass("sunset", "tabular-nums")}>
                        {issue.shortfallMinutes} min short
                      </span>
                    )}
                    {issue.targetIsFixed && (
                      <span className={pillClass()}>Fixed confirmation</span>
                    )}
                    {kept && <span className={pillClass()}>Conflict kept</span>}
                  </div>
                  <p className="m-0 text-[0.8125rem] text-text-secondary">{issue.message}</p>
                </div>
              </div>
              {!kept && (
                <div className="flex flex-wrap items-center gap-2.5 text-[0.8125rem]">
                  {onAdjustTime && (
                    <button
                      type="button"
                      className={btnLinkClass()}
                      onClick={() => onAdjustTime(issue)}
                    >
                      Adjust time
                    </button>
                  )}
                  {onMoveStop && (
                    <button type="button" className={btnLinkClass()} onClick={onMoveStop}>
                      Move day
                    </button>
                  )}
                  {onChangeMode && (
                    <PreviewModeChoice
                      issue={issue}
                      onApply={(mode, minutes) => onChangeMode(issue.fromEndpoint, issue.toEndpoint, mode, minutes)}
                    />
                  )}
                  {issue.severity === "conflict" && (
                    <button type="button" className={btnLinkClass()} onClick={() => onKeepConflict(issue.id)}>
                      Keep conflict
                    </button>
                  )}
                </div>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
}

const modes: Array<[TravelLegMode, string]> = [
  ["walking", "Walking"],
  ["cycling", "Cycling"],
  ["driving", "Driving"],
  ["transit", "Public transport"],
  ["skip", "Skip leg"],
];

function PreviewModeChoice({ issue, onApply }: {
  issue: NeighborScheduleIssue;
  onApply: (mode: TravelLegMode, minutes?: number) => void;
}) {
  const [open, setOpen] = useState(false);
  const [mode, setMode] = useState<TravelLegMode>(issue.transferMode ?? "walking");
  const [raw, setRaw] = useState(String(issue.transferMode === "transit" ? issue.transferMinutes ?? 20 : 20));
  const minutes = Number(raw);
  const valid = mode !== "transit" || (Number.isInteger(minutes) && minutes >= 1 && minutes <= 1440);
  if (!open) {
    return <button type="button" className={btnLinkClass()} onClick={() => setOpen(true)}>Change mode</button>;
  }
  return (
    <>
      <select className={inputClass({ size: "compact" })} aria-label="Travel mode" value={mode}
        onChange={(event) => setMode(event.target.value as TravelLegMode)}>
        {modes.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select>
      {mode === "transit" && (
        <input className={inputClass({ size: "compact", width: "w-[84px]", minHeight: "min-h-8", padding: "px-2 py-1" })} type="number" min={1} max={1440}
          aria-label="Public transport minutes" value={raw} onChange={(event) => setRaw(event.target.value)} />
      )}
      <button type="button" className={btnLinkClass()} disabled={!valid} onClick={() => {
        onApply(mode, mode === "transit" ? minutes : undefined);
        setOpen(false);
      }}>Apply</button>
    </>
  );
}
