import { useLayoutEffect, useRef, useState } from "react";
import { parseDate } from "@internationalized/date";
import {
  Button, Calendar, CalendarCell, CalendarGrid, Dialog, DialogTrigger, Heading,
  Label, ListBox, ListBoxItem, Popover, Select, SelectValue,
} from "react-aria-components";
import { getTodayIsoDate, parseIsoDateParts } from "../lib/dates";
import { CalendarIcon, CheckIcon, ChevronDownIcon, ChevronLeftIcon, ChevronRightIcon, ClockIcon } from "./Icons";
import { fieldLabelClass, inputClass } from "./uiClasses";

type Choice = readonly [string, string];

export function ChoiceField({ label, value, options, onChange, compact, disabled }: {
  label: string;
  value: string;
  options: readonly Choice[];
  onChange: (value: string) => void;
  compact?: boolean;
  disabled?: boolean;
}) {
  return (
    <Select className="choice-field" aria-label={compact ? label : undefined}
      value={value} onChange={key => onChange(String(key))} isDisabled={disabled}>
      {!compact && <Label className={fieldLabelClass}>{label}</Label>}
      <Button className={inputClass({ size: compact ? "compact" : "default", className: "choice-toggle" })}>
        <SelectValue /><ChevronDownIcon size={16} />
      </Button>
      <Popover className="picker-popover choice-popup">
        <ListBox className="choice-list">
          {options.map(([id, name]) => (
            <ListBoxItem className="choice-item" key={id} id={id} textValue={name}>
              {({ isSelected }) => <>{name}{isSelected && <CheckIcon size={16} />}</>}
            </ListBoxItem>
          ))}
        </ListBox>
      </Popover>
    </Select>
  );
}

export function ExpiryField({ value, onChange }: { value: string; onChange: (days: string) => void }) {
  return <ChoiceField label="Expires in" value={value} onChange={onChange}
    options={[1, 3, 7, 14, 30].map(days => [String(days), days === 1 ? "1 day" : `${days} days`])} />;
}

function timeParts(count: number) {
  return Array.from({ length: count }, (_, n) => String(n).padStart(2, "0"));
}
const hours = timeParts(24);
const minutes = timeParts(60);

function TimeMenu({ value, choose }: { value: string; choose: (value: string) => void }) {
  const trimmed = value.trim();
  const [hour, setHour] = useState(hours.includes(trimmed.slice(0, 2)) ? trimmed.slice(0, 2) : "09");
  const [minute, setMinute] = useState(minutes.includes(trimmed.slice(3, 5)) ? trimmed.slice(3, 5) : "00");
  const columnsRef = useRef<HTMLDivElement>(null);

  useLayoutEffect(() => {
    const frame = requestAnimationFrame(() => {
      columnsRef.current?.querySelectorAll<HTMLElement>(".choice-list").forEach((list) => {
        const selected = list.querySelector<HTMLElement>("[data-selected]");
        if (!selected) return;
        const listRect = list.getBoundingClientRect();
        const itemRect = selected.getBoundingClientRect();
        list.scrollTop += itemRect.top - listRect.top - (listRect.height - itemRect.height) / 2;
      });
    });
    return () => cancelAnimationFrame(frame);
  }, []);

  return (
    <>
      <div className="clock-columns" ref={columnsRef}>
        {([["Hour", hours, hour, setHour], ["Minute", minutes, minute, setMinute]] as const).map(([label, items, part, setPart]) => (
          <div key={label}>
            <strong>{label}</strong>
            <ListBox aria-label={label} selectionMode="single" disallowEmptySelection
              selectedKeys={[part]} onSelectionChange={keys => setPart(String([...keys][0]))}
              className="choice-list">
              {items.map(item => (
                <ListBoxItem key={item} id={item} className="choice-item">
                  {item}
                </ListBoxItem>
              ))}
            </ListBox>
          </div>
        ))}
      </div>
      <div className="picker-footer">
        <Button onPress={() => choose("")}>Clear</Button>
        <Button className="picker-apply" onPress={() => choose(hour + ":" + minute)}>Set {hour}:{minute}</Button>
      </div>
    </>
  );
}

type PickerProps = {
  id?: string;
  type: "date" | "time";
  value: string;
  min?: string;
  required?: boolean;
  "aria-invalid"?: boolean;
  "aria-label"?: string;
  compactLabel?: string;
  onChange: (value: string) => void;
};

export function MomentField({ type, value, min, compactLabel, onChange, ...input }: PickerProps) {
  const date = type === "date";
  const label = input["aria-label"] ?? (date ? "Choose date" : "Choose time");
  const today = getTodayIsoDate();
  const selected = date && parseIsoDateParts(value) ? parseDate(value.trim()) : null;
  const minimum = min && parseIsoDateParts(min) ? parseDate(min.trim()) : undefined;
  return (
    <div className={compactLabel ? "moment-compact" : "moment-field"}>
      {!compactLabel && (
        <input {...input} type="text" className={inputClass({ className: "tabular-nums" })} autoComplete="off"
          placeholder={date ? "YYYY-MM-DD" : "HH:MM"} maxLength={date ? 10 : 5}
          value={value} onChange={event => onChange(event.target.value)} />
      )}
      <DialogTrigger>
        <Button className="moment-trigger" aria-label={label} aria-invalid={input["aria-invalid"]}>
          {date ? <CalendarIcon size={18} /> : <ClockIcon size={18} />}
          {compactLabel}{date && compactLabel && <ChevronDownIcon size={14} />}
        </Button>
        <Popover className="picker-popover" placement={date && compactLabel ? "bottom start" : "bottom end"}>
          <Dialog aria-label={label} className="picker-dialog">
            {({ close }) => {
              const choose = (next: string) => { onChange(next); close(); };
              if (!date) return <TimeMenu value={value} choose={choose} />;
              return (
                <>
                  <Calendar aria-label="Calendar" value={selected} defaultFocusedValue={selected ?? minimum}
                    minValue={minimum} onChange={next => choose(next.toString())}>
                    <header>
                      <Button slot="previous"><ChevronLeftIcon size={17} /></Button>
                      <Heading />
                      <Button slot="next"><ChevronRightIcon size={17} /></Button>
                    </header>
                    <CalendarGrid>{day => <CalendarCell date={day} />}</CalendarGrid>
                  </Calendar>
                  <div className="picker-footer">
                    {!input.required && <Button onPress={() => choose("")}>Clear</Button>}
                    <Button isDisabled={Boolean(minimum && today < minimum.toString())} onPress={() => choose(today)}>Today</Button>
                  </div>
                </>
              );
            }}
          </Dialog>
        </Popover>
      </DialogTrigger>
    </div>
  );
}
