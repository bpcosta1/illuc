import { useState } from "react";
import type { TravelLegMode } from "../../api/types";
import type { CandidateNeighborPreview, NeighborScheduleIssue } from "../../lib/schedulePlanning";
import { AlertIcon, ClockIcon } from "../Icons";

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
    <div className="schedule-impact-card" role="region" aria-label="Neighboring schedule impact">
      <div className="schedule-impact-header">
        <ClockIcon size={15} />
        <strong>Schedule fit preview</strong>
      </div>
      <div className="schedule-impact-list">
        {items.map(({ label, issue }) => {
          const kept = keptIds.has(issue.id);
          return (
            <div
              key={issue.id}
              className={`schedule-impact-item schedule-impact-item--${issue.severity}`}
            >
              <div className="schedule-impact-row">
                <AlertIcon size={15} />
                <div className="schedule-impact-copy">
                  <div className="schedule-impact-meta">
                    <span className="schedule-impact-direction">{label}</span>
                    {issue.shortfallMinutes != null && (
                      <span className="pill pill--sunset tabular">
                        {issue.shortfallMinutes} min short
                      </span>
                    )}
                    {issue.targetIsFixed && (
                      <span className="pill">Fixed confirmation</span>
                    )}
                    {kept && <span className="pill">Conflict kept</span>}
                  </div>
                  <p className="schedule-impact-message">{issue.message}</p>
                </div>
              </div>
              {!kept && (
                <div className="schedule-impact-actions">
                  {onAdjustTime && (
                    <button
                      type="button"
                      className="btn-link"
                      onClick={() => onAdjustTime(issue)}
                    >
                      Adjust time
                    </button>
                  )}
                  {onMoveStop && (
                    <button type="button" className="btn-link" onClick={onMoveStop}>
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
                    <button type="button" className="btn-link" onClick={() => onKeepConflict(issue.id)}>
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
    return <button type="button" className="btn-link" onClick={() => setOpen(true)}>Change mode</button>;
  }
  return (
    <>
      <select className="input input--compact" aria-label="Travel mode" value={mode}
        onChange={(event) => setMode(event.target.value as TravelLegMode)}>
        {modes.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select>
      {mode === "transit" && (
        <input className="input input--compact duration-custom-input" type="number" min={1} max={1440}
          aria-label="Public transport minutes" value={raw} onChange={(event) => setRaw(event.target.value)} />
      )}
      <button type="button" className="btn-link" disabled={!valid} onClick={() => {
        onApply(mode, mode === "transit" ? minutes : undefined);
        setOpen(false);
      }}>Apply</button>
    </>
  );
}
