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
                  {onChangeMode && issue.kind === "shortfall" && (
                    <>
                      <button
                        type="button"
                        className="btn-link"
                        onClick={() =>
                          onChangeMode(issue.fromEndpoint, issue.toEndpoint, "driving")
                        }
                      >
                        Try driving
                      </button>
                      <button
                        type="button"
                        className="btn-link"
                        onClick={() =>
                          onChangeMode(issue.fromEndpoint, issue.toEndpoint, "transit", 15)
                        }
                      >
                        Set transit time
                      </button>
                      <button
                        type="button"
                        className="btn-link"
                        onClick={() =>
                          onChangeMode(issue.fromEndpoint, issue.toEndpoint, "skip")
                        }
                      >
                        Skip leg
                      </button>
                    </>
                  )}
                  <button
                    type="button"
                    className="btn-link"
                    onClick={() => onKeepConflict(issue.id)}
                  >
                    Keep conflict
                  </button>
                </div>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
}
