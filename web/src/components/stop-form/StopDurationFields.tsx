import type { Dispatch, SetStateAction } from "react";
import type { LocalMoment } from "../../api/types";
import type { StopDraft } from "../../lib/drafts";
import {
  VISIT_DURATION_PRESETS,
  formatVisitDuration,
} from "../../lib/schedulePlanning";
import { sectionTogglesClasses } from "./sectionClasses";

interface StopDurationFieldsProps {
  isLodging: boolean;
  formId: string;
  draft: StopDraft;
  clearPlannedDuration: () => void;
  isTransport: boolean;
  showScheduleSection: boolean;
  setShowExtendedSchedule: Dispatch<SetStateAction<boolean>>;
  parsedDurationMinutes: number | null;
  applyDurationMinutes: (durationMinutes: string) => void;
  errorFor: (field: string) => string | undefined;
  plannedEnd: LocalMoment | null;
}

export function StopDurationFields({
  isLodging,
  formId,
  draft,
  clearPlannedDuration,
  isTransport,
  showScheduleSection,
  setShowExtendedSchedule,
  parsedDurationMinutes,
  applyDurationMinutes,
  errorFor,
  plannedEnd,
}: StopDurationFieldsProps) {
  return (
    <>
      {/* Planned duration & optional end/zone toggle for meals, activities, and flexible visits */}
      {!isLodging && (
        <div className="field">
          <div className="field-label-row">
            <label htmlFor={`${formId}-duration`} className="field-label">
              Duration (optional)
            </label>
            <div className={sectionTogglesClasses}>
              {draft.durationMinutes.trim() && (
                <button
                  type="button"
                  className="btn-link"
                  onClick={clearPlannedDuration}
                >
                  Clear duration
                </button>
              )}
              {!isTransport && (
                <button
                  type="button"
                  className="btn-link"
                  aria-expanded={showScheduleSection}
                  onClick={() => setShowExtendedSchedule((prev) => !prev)}
                >
                  {showScheduleSection
                    ? "Hide end time & zone"
                    : "+ End time & time zone"}
                </button>
              )}
            </div>
          </div>
          <div className="flex flex-wrap items-center gap-1.5">
            {VISIT_DURATION_PRESETS.map((minutes) => {
              const selected = parsedDurationMinutes === minutes;
              return (
                <button
                  key={minutes}
                  type="button"
                  className={`pill tabular${selected ? " pill--selected" : ""}`}
                  aria-pressed={selected}
                  onClick={() => applyDurationMinutes(String(minutes))}
                >
                  {formatVisitDuration(minutes)}
                </button>
              );
            })}
            <input
              id={`${formId}-duration`}
              type="number"
              min={1}
              max={10080}
              step={1}
              className="input input--compact w-[84px] min-h-8 px-2 py-1 tabular"
              aria-label="Duration in minutes"
              placeholder="Min"
              value={draft.durationMinutes}
              onChange={(e) => applyDurationMinutes(e.target.value)}
              aria-invalid={Boolean(errorFor("durationMinutes"))}
            />
          </div>
          <p className="field-hint">
            {draft.start.enabled && draft.start.time
              ? plannedEnd
                ? `Planned end ${plannedEnd.date !== draft.dayDate ? `${plannedEnd.date} ` : ""}${plannedEnd.time}`
                : "Pick a duration or set an explicit end time to verify travel fit with neighboring stops."
              : "You can save an expected duration even without a start time."}
          </p>
          {errorFor("durationMinutes") && (
            <p className="field-error" role="alert">
              {errorFor("durationMinutes")}
            </p>
          )}
        </div>
      )}
    </>
  );
}
