import type { Dispatch, SetStateAction } from "react";
import type { Trip } from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import { formatLocalDateLong } from "../../lib/dates";
import type { StopDraft } from "../../lib/drafts";
import { MomentField } from "../Pickers";
import {
  fieldClass,
  fieldErrorClass,
  fieldGrid2Class,
  fieldLabelClass,
  inputClass,
  requiredMarkClass,
} from "../uiClasses";

interface StopBasicsFieldsProps {
  formId: string;
  draft: StopDraft;
  setDraft: Dispatch<SetStateAction<StopDraft>>;
  errorFor: (field: string) => string | undefined;
  tripDaySlots: TripDaySlot[];
  dateLabel: string | undefined;
  isTransport: boolean;
  isLodging: boolean;
  trip: Trip;
}

export function StopBasicsFields({
  formId,
  draft,
  setDraft,
  errorFor,
  tripDaySlots,
  dateLabel,
  isTransport,
  isLodging,
  trip,
}: StopBasicsFieldsProps) {
  return (
    <>
      {/* Stop title */}
      <div className={fieldClass}>
        <label htmlFor={`${formId}-title`} className={fieldLabelClass}>
          Stop name <span className={requiredMarkClass}>*</span>
        </label>
        <input
          id={`${formId}-title`}
          data-initial-focus
          type="text"
          className={inputClass()}
          value={draft.title}
          onChange={(e) =>
            setDraft((prev) => ({ ...prev, title: e.target.value }))
          }
          placeholder={
            draft.category === "flight"
              ? "e.g. TP 1042 Lisbon to Tokyo"
              : draft.category === "transit"
                ? "e.g. Porto to Lisbon train"
                : draft.category === "lodging"
                  ? "e.g. Porto River Hotel"
                  : "e.g. Palácio da Bolsa"
          }
          maxLength={200}
          required
          aria-invalid={Boolean(errorFor("title"))}
        />
        {errorFor("title") && (
          <p className={fieldErrorClass} role="alert">
            {errorFor("title")}
          </p>
        )}
      </div>

      {/* Trip day picker & optional time */}
      <div className={fieldGrid2Class}>
        <div className={fieldClass}>
          <label htmlFor={`${formId}-day`} className={fieldLabelClass}>
            Trip day <span className={requiredMarkClass}>*</span>
          </label>
          {tripDaySlots.length > 0 ? (
            <select
              id={`${formId}-day`}
              className={inputClass()}
              value={draft.dayDate}
              aria-invalid={Boolean(errorFor("dayDate"))}
              onChange={(e) => {
                const dayDate = e.target.value;
                setDraft((prev) => ({
                  ...prev,
                  dayDate,
                  start:
                    prev.start.date === prev.dayDate
                      ? { ...prev.start, date: dayDate }
                      : prev.start,
                  end:
                    prev.end.date === prev.dayDate
                      ? { ...prev.end, date: dayDate }
                      : prev.end,
                }));
              }}
            >
              {!tripDaySlots.some((slot) => slot.date === draft.dayDate) &&
                draft.dayDate && (
                  <option value={draft.dayDate}>
                    {formatLocalDateLong(draft.dayDate)}
                  </option>
                )}
              {tripDaySlots.map((slot) => (
                <option key={slot.date} value={slot.date}>
                  {slot.dayNumber ? `Day ${slot.dayNumber} · ` : ""}
                  {formatLocalDateLong(slot.date)}
                </option>
              ))}
            </select>
          ) : (
            <MomentField
              id={`${formId}-day`}
              type="date"
              aria-label="Itinerary day"
              value={draft.dayDate}
              required
              compactLabel={dateLabel || "Choose day"}
              aria-invalid={Boolean(errorFor("dayDate"))}
              onChange={(dayDate) =>
                setDraft((prev) => ({
                  ...prev,
                  dayDate,
                  start:
                    prev.start.date === prev.dayDate
                      ? { ...prev.start, date: dayDate }
                      : prev.start,
                  end:
                    prev.end.date === prev.dayDate
                      ? { ...prev.end, date: dayDate }
                      : prev.end,
                }))
              }
            />
          )}
          {errorFor("dayDate") && (
            <p className={fieldErrorClass} role="alert">
              {errorFor("dayDate")}
            </p>
          )}
        </div>

        <div className={fieldClass}>
          <label htmlFor={`${formId}-time`} className={fieldLabelClass}>
            {isTransport
              ? "Departure time"
              : isLodging
                ? "Check-in time"
                : "Time (optional)"}
          </label>
          <MomentField
            id={`${formId}-time`}
            type="time"
            aria-label="Time of stop"
            value={draft.start.enabled ? draft.start.time : ""}
            compactLabel={
              draft.start.enabled && draft.start.time
                ? draft.start.time
                : "Optional"
            }
            onChange={(time) =>
              setDraft((prev) => {
                const nextStart = {
                  ...prev.start,
                  time,
                  enabled: Boolean(time),
                  date: prev.start.date || prev.dayDate,
                  timeZone: prev.start.timeZone || trip.homeTimeZone || "",
                };
                return { ...prev, start: nextStart };
              })
            }
          />
        </div>
      </div>
    </>
  );
}
