import { useId, useMemo, useState } from "react";
import { parseDate, type CalendarDate } from "@internationalized/date";
import {
  Button,
  CalendarCell,
  CalendarGrid,
  CalendarGridBody,
  CalendarGridHeader,
  CalendarHeaderCell,
  Dialog,
  DialogTrigger,
  Heading,
  Popover,
  RangeCalendar,
} from "react-aria-components";
import {
  computeTripDayCount,
  formatDateRange,
  getTodayIsoDate,
  parseIsoDateParts,
} from "../lib/dates";
import { CalendarIcon, ChevronLeftIcon, ChevronRightIcon, CloseIcon } from "./Icons";
import { fieldClass, fieldErrorClass, fieldLabelClass, inputClass } from "./uiClasses";

const detailsReadonlyFieldClass =
  "flex items-center gap-[9px] min-h-[var(--field-height)] px-[11px] py-1.5 border border-solid border-divider " +
  "rounded-field bg-surface-subtle text-text-primary text-[0.875rem] leading-[1.4]";

export interface DateRangeFieldProps {
  id?: string;
  label?: string;
  startDate: string;
  endDate: string;
  onChange: (next: { startDate: string; endDate: string }) => void;
  placeholder?: string;
  disabled?: boolean;
  readOnly?: boolean;
  error?: string;
  "aria-invalid"?: boolean;
}

function toCalendarDate(iso: string): CalendarDate | null {
  if (!iso || !parseIsoDateParts(iso)) return null;
  try {
    return parseDate(iso.trim());
  } catch {
    return null;
  }
}

export function DateRangeField({
  id,
  label = "Dates",
  startDate,
  endDate,
  onChange,
  placeholder = "Select start and end dates",
  disabled = false,
  readOnly = false,
  error,
  "aria-invalid": ariaInvalid,
}: DateRangeFieldProps) {
  const generatedId = useId();
  const fieldId = id ?? generatedId;
  const labelId = `${fieldId}-label`;
  const errorId = `${fieldId}-err`;

  const [isOpen, setIsOpen] = useState(false);

  const parsedStart = useMemo(() => toCalendarDate(startDate), [startDate]);
  const parsedEnd = useMemo(() => toCalendarDate(endDate), [endDate]);

  const calendarValue = useMemo(() => {
    if (parsedStart && parsedEnd && parsedStart.compare(parsedEnd) <= 0) {
      return { start: parsedStart, end: parsedEnd };
    }
    return null;
  }, [parsedStart, parsedEnd]);

  const defaultFocused = useMemo(() => {
    return parsedStart ?? parsedEnd ?? toCalendarDate(getTodayIsoDate()) ?? undefined;
  }, [parsedStart, parsedEnd]);

  const dayCount = computeTripDayCount(startDate, endDate);
  const hasAnyDate = Boolean(startDate || endDate);

  const displaySummary = useMemo(() => {
    if (startDate || endDate) {
      return formatDateRange(startDate || null, endDate || null);
    }
    return "";
  }, [startDate, endDate]);

  const invalid = Boolean(ariaInvalid || error);

  const handleClear = () => {
    onChange({ startDate: "", endDate: "" });
  };

  if (readOnly) {
    return (
      <div className={fieldClass}>
        <span id={labelId} className={fieldLabelClass}>
          {label}
        </span>
        <div className={`${detailsReadonlyFieldClass} tabular-nums`} aria-labelledby={labelId}>
          <CalendarIcon size={15} className="flex-none text-text-secondary" />
          <span>{displaySummary || "Not set"}</span>
          {dayCount && (
            <span className="date-range-length-badge">
              {dayCount} {dayCount === 1 ? "day" : "days"}
            </span>
          )}
        </div>
      </div>
    );
  }

  return (
    <div className={`${fieldClass} date-range-field`}>
      <label id={labelId} htmlFor={fieldId} className={fieldLabelClass}>
        {label}
      </label>

      <div className="date-range-control-wrap">
        <DialogTrigger isOpen={isOpen} onOpenChange={setIsOpen}>
          <Button
            id={fieldId}
            isDisabled={disabled}
            aria-labelledby={labelId}
            aria-invalid={invalid || undefined}
            aria-describedby={error ? errorId : undefined}
            className={inputClass({
              className: `date-range-trigger tabular-nums${hasAnyDate ? "" : " date-range-trigger--empty"}`,
            })}
          >
            <CalendarIcon size={15} className="date-range-icon" />
            <span className="date-range-value">
              {displaySummary || placeholder}
            </span>
            {dayCount && (
              <span className="date-range-length-badge">
                {dayCount} {dayCount === 1 ? "day" : "days"}
              </span>
            )}
          </Button>

          <Popover className="picker-popover date-range-popover" placement="bottom start" offset={6}>
            <Dialog aria-label={`Choose ${label.toLowerCase()}`} className="picker-dialog date-range-dialog">
              {({ close }) => (
                <>
                  <div className="date-range-inputs" role="group" aria-label="Date range inputs">
                    <div className="date-range-input-cell">
                      <label htmlFor={`${fieldId}-start-input`} className="date-range-mini-label">
                        Start date
                      </label>
                      <input
                        id={`${fieldId}-start-input`}
                        type="text"
                        inputMode="numeric"
                        autoComplete="off"
                        maxLength={10}
                        placeholder="YYYY-MM-DD"
                        className={inputClass({ size: "xs", className: "tabular-nums" })}
                        value={startDate}
                        onChange={(event) => {
                          const nextStart = event.target.value;
                          onChange({ startDate: nextStart, endDate });
                        }}
                      />
                    </div>
                    <span className="date-range-input-sep" aria-hidden="true">
                      -
                    </span>
                    <div className="date-range-input-cell">
                      <label htmlFor={`${fieldId}-end-input`} className="date-range-mini-label">
                        End date
                      </label>
                      <input
                        id={`${fieldId}-end-input`}
                        type="text"
                        inputMode="numeric"
                        autoComplete="off"
                        maxLength={10}
                        placeholder="YYYY-MM-DD"
                        className={inputClass({ size: "xs", className: "tabular-nums" })}
                        value={endDate}
                        onChange={(event) => {
                          const nextEnd = event.target.value;
                          onChange({ startDate, endDate: nextEnd });
                        }}
                      />
                    </div>
                  </div>

                  <RangeCalendar
                    aria-label="Trip date range"
                    className="range-calendar"
                    value={calendarValue}
                    defaultFocusedValue={defaultFocused}
                    onChange={(range) => {
                      if (!range) return;
                      onChange({
                        startDate: range.start.toString(),
                        endDate: range.end.toString(),
                      });
                      close();
                    }}
                  >
                    <header className="range-calendar-header">
                      <Button slot="previous" aria-label="Previous month">
                        <ChevronLeftIcon size={16} />
                      </Button>
                      <Heading />
                      <Button slot="next" aria-label="Next month">
                        <ChevronRightIcon size={16} />
                      </Button>
                    </header>
                    <CalendarGrid className="range-calendar-grid">
                      <CalendarGridHeader>
                        {(day) => <CalendarHeaderCell>{day}</CalendarHeaderCell>}
                      </CalendarGridHeader>
                      <CalendarGridBody>
                        {(date) => <CalendarCell date={date} />}
                      </CalendarGridBody>
                    </CalendarGrid>
                  </RangeCalendar>

                  <div className="picker-footer">
                    <Button
                      isDisabled={!hasAnyDate}
                      onPress={() => {
                        handleClear();
                      }}
                    >
                      Clear
                    </Button>
                    <Button className="picker-apply" onPress={close}>
                      Done
                    </Button>
                  </div>
                </>
              )}
            </Dialog>
          </Popover>
        </DialogTrigger>

        {hasAnyDate && !disabled && (
          <button
            type="button"
            className="date-range-clear-btn"
            aria-label="Clear dates"
            title="Clear dates"
            onClick={handleClear}
          >
            <CloseIcon size={14} />
          </button>
        )}
      </div>

      {error && (
        <p id={errorId} className={fieldErrorClass} role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
