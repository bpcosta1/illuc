import type { Dispatch, SetStateAction } from "react";
import type { LocalMoment } from "../../api/types";
import type { StopDraft } from "../../lib/drafts";
import {
  VISIT_DURATION_PRESETS,
  formatVisitDuration,
} from "../../lib/schedulePlanning";
import { sectionTogglesClasses } from "./sectionClasses";
import {
  btnLinkClass,
  fieldClass,
  fieldErrorClass,
  fieldHintClass,
  fieldLabelClass,
  fieldLabelRowClass,
  inputClass,
  pillClass,
} from "../uiClasses";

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
        <div className={fieldClass}>
          <div className={fieldLabelRowClass}>
            <label htmlFor={`${formId}-duration`} className={fieldLabelClass}>
              Duration (optional)
            </label>
            <div className={sectionTogglesClasses}>
              {draft.durationMinutes.trim() && (
                <button
                  type="button"
                  className={btnLinkClass()}
                  onClick={clearPlannedDuration}
                >
                  Clear duration
                </button>
              )}
              {!isTransport && (
                <button
                  type="button"
                  className={btnLinkClass()}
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
                  className={pillClass(selected ? "selected" : "default", "tabular-nums")}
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
              className={inputClass({
                size: "compact",
                width: "w-[84px]",
                minHeight: "min-h-8",
                padding: "px-2 py-1",
                className: "tabular-nums",
              })}
              aria-label="Duration in minutes"
              placeholder="Min"
              value={draft.durationMinutes}
              onChange={(e) => applyDurationMinutes(e.target.value)}
              aria-invalid={Boolean(errorFor("durationMinutes"))}
            />
          </div>
          <p className={fieldHintClass}>
            {draft.start.enabled && draft.start.time
              ? plannedEnd
                ? `Planned end ${plannedEnd.date !== draft.dayDate ? `${plannedEnd.date} ` : ""}${plannedEnd.time}`
                : "Pick a duration or set an explicit end time to verify travel fit with neighboring stops."
              : "You can save an expected duration even without a start time."}
          </p>
          {errorFor("durationMinutes") && (
            <p className={fieldErrorClass} role="alert">
              {errorFor("durationMinutes")}
            </p>
          )}
        </div>
      )}
    </>
  );
}
