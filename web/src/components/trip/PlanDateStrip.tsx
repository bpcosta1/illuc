import type { CSSProperties, RefObject } from "react";
import { formatLocalDateLong, formatLocalDatePill, type TripDaySlot } from "../../lib/dates";
import { dayColor } from "../../lib/mapDayComparison";
import { LayersIcon } from "../Icons";

interface PlanDateStripProps {
  days: TripDaySlot[];
  selectedDay: string;
  scrollRef: RefObject<HTMLDivElement | null>;
  onSelectAll: () => void;
  onSelectDay: (dayDate: string) => void;
}

export function PlanDateStrip({
  days,
  selectedDay,
  scrollRef,
  onSelectAll,
  onSelectDay,
}: PlanDateStripProps) {
  if (days.length === 0) return null;

  return (
    <div className="plan-date-bar">
      <nav className="plan-date-strip" aria-label="Filter itinerary by day">
        <button
          type="button"
          className="plan-date-chip plan-date-chip--all"
          aria-pressed={selectedDay === "all"}
          onClick={onSelectAll}
        >
          <LayersIcon size={18} />
          <span>All days</span>
        </button>
        <div ref={scrollRef} className="plan-date-scroll">
          {days.map((slot, index) => {
            const pill = formatLocalDatePill(slot.date);
            const active = selectedDay === slot.date;
            const beginsMonth =
              index > 0 && days[index - 1]?.date.slice(0, 7) !== slot.date.slice(0, 7);
            return (
              <button
                key={slot.date}
                data-preview-day={slot.date}
                aria-label={`Day ${slot.dayNumber ?? index + 1}, ${formatLocalDateLong(slot.date)}`}
                type="button"
                className="plan-date-chip"
                aria-current={active ? "page" : undefined}
                style={{ "--day-color": dayColor(index) } as CSSProperties}
                onClick={() => onSelectDay(slot.date)}
              >
                <span>{pill.weekday}</span>
                <strong>{beginsMonth ? pill.monthDay : Number(slot.date.slice(-2))}</strong>
              </button>
            );
          })}
        </div>
      </nav>
    </div>
  );
}
