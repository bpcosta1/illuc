import type { Dispatch, SetStateAction } from "react";
import type { Trip } from "../../api/types";
import type { FormattedStopSchedule } from "../../lib/dates";
import { addDaysToIsoDate } from "../../lib/dates";
import type { StopDraft } from "../../lib/drafts";
import { ArrowRightIcon, ClockIcon, GlobeIcon } from "../Icons";
import { MomentField } from "../Pickers";
import { TimeZoneCombobox } from "../TimeZoneCombobox";
import {
  sectionClasses,
  sectionHeaderClasses,
  sectionTitleClasses,
} from "./sectionClasses";
import {
  btnLinkClass,
  checkboxRowClass,
  fieldClass,
  fieldErrorClass,
  fieldGrid2Class,
  fieldLabelClass,
  fieldLabelRowClass,
  pillClass,
} from "../uiClasses";

interface StopLocalTimeFieldsProps {
  showScheduleSection: boolean;
  isTransport: boolean;
  isLodging: boolean;
  schedulePreview: FormattedStopSchedule | null;
  draft: StopDraft;
  setDraft: Dispatch<SetStateAction<StopDraft>>;
  trip: Trip;
  startLabel: string;
  formId: string;
  errorFor: (field: string) => string | undefined;
  endLabel: string;
}

export function StopLocalTimeFields({
  showScheduleSection,
  isTransport,
  isLodging,
  schedulePreview,
  draft,
  setDraft,
  trip,
  startLabel,
  formId,
  errorFor,
  endLabel,
}: StopLocalTimeFieldsProps) {
  return (
    <>
      {/* Local times and time zones */}
      {showScheduleSection && (
        <fieldset className={sectionClasses}>
          <div className={sectionHeaderClasses}>
            <legend className={sectionTitleClasses}>
              <ClockIcon size={17} />
              <span>
                {isTransport
                  ? "Departure & arrival times"
                  : isLodging
                    ? "Check-in & check-out"
                    : "Schedule details"}
              </span>
            </legend>
          </div>

          {schedulePreview &&
            (schedulePreview.startText || schedulePreview.endText) && (
              <div className="flex flex-wrap items-center gap-2 rounded-field bg-surface-subtle px-4 py-3 text-[0.9375rem] font-medium tabular-nums">
                <span>{schedulePreview.startText ?? "No start"}</span>
                {schedulePreview.endText && (
                  <>
                    <span
                      className="inline-flex items-center text-text-secondary"
                      aria-hidden="true"
                    >
                      <ArrowRightIcon size={15} />
                    </span>
                    <span>{schedulePreview.endText}</span>
                  </>
                )}
                {schedulePreview.dayOffsetBadge && (
                  <span className={pillClass("sunset")}>
                    {schedulePreview.dayOffsetBadge}
                  </span>
                )}
                {schedulePreview.durationText && (
                  <span className={pillClass()}>{schedulePreview.durationText}</span>
                )}
              </div>
            )}

          <div className="flex flex-col gap-3 rounded-field bg-surface-subtle px-4 py-3">
            <label className={checkboxRowClass}>
              <input
                type="checkbox"
                checked={draft.start.enabled}
                onChange={(e) => {
                  const enabled = e.target.checked;
                  setDraft((prev) => ({
                    ...prev,
                    start: {
                      ...prev.start,
                      enabled,
                      date: prev.start.date || prev.dayDate,
                      timeZone: prev.start.timeZone || trip.homeTimeZone || "",
                    },
                  }));
                }}
              />
              <span>{startLabel}</span>
            </label>

            {draft.start.enabled && (
              <div className="flex flex-col gap-3">
                <div className={fieldGrid2Class}>
                  <div className={fieldClass}>
                    <label
                      htmlFor={`${formId}-start-date`}
                      className={fieldLabelClass}
                    >
                      Local date
                    </label>
                    <MomentField
                      id={`${formId}-start-date`}
                      type="date"
                      value={draft.start.date}
                      onChange={(value) =>
                        setDraft((prev) => ({
                          ...prev,
                          start: { ...prev.start, date: value },
                        }))
                      }
                    />
                    {errorFor("start.date") && (
                      <p className={fieldErrorClass} role="alert">
                        {errorFor("start.date")}
                      </p>
                    )}
                  </div>

                  <div className={fieldClass}>
                    <label
                      htmlFor={`${formId}-start-time`}
                      className={fieldLabelClass}
                    >
                      Local time
                    </label>
                    <MomentField
                      id={`${formId}-start-time`}
                      type="time"
                      value={draft.start.time}
                      onChange={(value) =>
                        setDraft((prev) => ({
                          ...prev,
                          start: { ...prev.start, time: value },
                        }))
                      }
                    />
                    {errorFor("start.time") && (
                      <p className={fieldErrorClass} role="alert">
                        {errorFor("start.time")}
                      </p>
                    )}
                  </div>
                </div>

                <div className={fieldClass}>
                  <div className={fieldLabelRowClass}>
                    <label
                      htmlFor={`${formId}-start-tz`}
                      className={fieldLabelClass}
                    >
                      Time zone
                    </label>
                    {trip.homeTimeZone &&
                      draft.start.timeZone !== trip.homeTimeZone && (
                        <button
                          type="button"
                          className={btnLinkClass()}
                          onClick={() =>
                            setDraft((prev) => ({
                              ...prev,
                              start: {
                                ...prev.start,
                                timeZone: trip.homeTimeZone ?? "",
                              },
                            }))
                          }
                        >
                          <GlobeIcon size={14} />
                          <span>Use trip zone</span>
                        </button>
                      )}
                  </div>
                  <TimeZoneCombobox
                    id={`${formId}-start-tz`}
                    value={draft.start.timeZone}
                    onChange={(nextZone) =>
                      setDraft((prev) => ({
                        ...prev,
                        start: { ...prev.start, timeZone: nextZone },
                      }))
                    }
                    referenceDate={draft.start.date || draft.dayDate}
                    placeholder="Search departure city or country..."
                    ariaInvalid={Boolean(errorFor("start.timeZone"))}
                  />
                  {errorFor("start.timeZone") && (
                    <p className={fieldErrorClass} role="alert">
                      {errorFor("start.timeZone")}
                    </p>
                  )}
                </div>
              </div>
            )}
          </div>

          <div className="flex flex-col gap-3 rounded-field bg-surface-subtle px-4 py-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <label className={checkboxRowClass}>
                <input
                  type="checkbox"
                  checked={draft.end.enabled}
                  onChange={(e) => {
                    const enabled = e.target.checked;
                    const defaultEndDate =
                      isLodging && draft.dayDate
                        ? (addDaysToIsoDate(draft.dayDate, 1) ?? draft.dayDate)
                        : draft.start.date || draft.dayDate;
                    setDraft((prev) => ({
                      ...prev,
                      durationMinutes: enabled ? "" : prev.durationMinutes,
                      end: {
                        ...prev.end,
                        enabled,
                        date: prev.end.date || defaultEndDate,
                        time: prev.end.time || (isLodging ? "11:00" : "10:30"),
                        timeZone:
                          prev.end.timeZone ||
                          prev.start.timeZone ||
                          trip.homeTimeZone ||
                          "",
                      },
                    }));
                  }}
                />
                <span>{endLabel}</span>
              </label>

              {draft.end.enabled && draft.start.enabled && draft.start.date && (
                <button
                  type="button"
                  className={btnLinkClass()}
                  onClick={() => {
                    const nextDay = addDaysToIsoDate(draft.start.date, 1);
                    if (nextDay) {
                      setDraft((prev) => ({
                        ...prev,
                        end: { ...prev.end, date: nextDay },
                      }));
                    }
                  }}
                >
                  {isLodging ? "Check-out +1 night" : "Set arrival +1 day"}
                </button>
              )}
            </div>

            {draft.end.enabled && (
              <div className="flex flex-col gap-3">
                <div className={fieldGrid2Class}>
                  <div className={fieldClass}>
                    <label
                      htmlFor={`${formId}-end-date`}
                      className={fieldLabelClass}
                    >
                      Local date
                    </label>
                    <MomentField
                      id={`${formId}-end-date`}
                      type="date"
                      value={draft.end.date}
                      onChange={(value) =>
                        setDraft((prev) => ({
                          ...prev,
                          end: { ...prev.end, date: value },
                          durationMinutes: "",
                        }))
                      }
                    />
                    {errorFor("end.date") && (
                      <p className={fieldErrorClass} role="alert">
                        {errorFor("end.date")}
                      </p>
                    )}
                  </div>

                  <div className={fieldClass}>
                    <label
                      htmlFor={`${formId}-end-time`}
                      className={fieldLabelClass}
                    >
                      Local time
                    </label>
                    <MomentField
                      id={`${formId}-end-time`}
                      type="time"
                      value={draft.end.time}
                      onChange={(value) =>
                        setDraft((prev) => ({
                          ...prev,
                          end: { ...prev.end, time: value },
                          durationMinutes: "",
                        }))
                      }
                    />
                    {errorFor("end.time") && (
                      <p className={fieldErrorClass} role="alert">
                        {errorFor("end.time")}
                      </p>
                    )}
                  </div>
                </div>

                <div className={fieldClass}>
                  <div className={fieldLabelRowClass}>
                    <label htmlFor={`${formId}-end-tz`} className={fieldLabelClass}>
                      Time zone
                    </label>
                    {draft.start.enabled &&
                      draft.start.timeZone &&
                      draft.end.timeZone !== draft.start.timeZone && (
                        <button
                          type="button"
                          className={btnLinkClass()}
                          onClick={() =>
                            setDraft((prev) => ({
                              ...prev,
                              end: {
                                ...prev.end,
                                timeZone: prev.start.timeZone,
                              },
                            }))
                          }
                        >
                          <GlobeIcon size={14} />
                          <span>Same as start</span>
                        </button>
                      )}
                  </div>
                  <TimeZoneCombobox
                    id={`${formId}-end-tz`}
                    value={draft.end.timeZone}
                    onChange={(nextZone) =>
                      setDraft((prev) => ({
                        ...prev,
                        end: { ...prev.end, timeZone: nextZone },
                      }))
                    }
                    referenceDate={draft.end.date || draft.dayDate}
                    placeholder="Search arrival city or country..."
                    ariaInvalid={Boolean(errorFor("end.timeZone"))}
                  />
                  {errorFor("end.timeZone") && (
                    <p className={fieldErrorClass} role="alert">
                      {errorFor("end.timeZone")}
                    </p>
                  )}
                </div>
              </div>
            )}

            {errorFor("end") && (
              <p className={fieldErrorClass} role="alert">
                {errorFor("end")}
              </p>
            )}
          </div>
        </fieldset>
      )}
    </>
  );
}
