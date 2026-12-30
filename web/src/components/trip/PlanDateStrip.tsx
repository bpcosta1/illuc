import type { CSSProperties, RefObject } from "react";
import { formatLocalDateLong, formatLocalDatePill, type TripDaySlot } from "../../lib/dates";
import { dayColor } from "../../lib/mapDayComparison";
import { LayersIcon } from "../Icons";

const dateTileClass =
  "plan-date-chip min-h-18 relative flex flex-col items-center justify-center gap-[5px] border border-solid " +
  "rounded-[18px] text-text-primary text-[.8125rem] whitespace-nowrap focus-visible:-outline-offset-3 " +
  "[&:is(:hover,:focus-visible):not([aria-current=page],[aria-pressed=true])]:bg-selected " +
  "[&:is([aria-current=page],[aria-pressed=true])]:bg-action " +
  "[&:is([aria-current=page],[aria-pressed=true])]:text-on-action " +
  "[&:is([aria-current=page],[aria-pressed=true]):focus-visible]:outline-on-action " +
  "[@container_(max-width:380px)]:min-h-15.5 [@container_(max-width:380px)]:rounded-[14px] " +
  "[@container_(max-width:380px)]:text-[.75rem] [@media(max-height:480px)]:min-h-12 [@media(max-height:480px)]:flex-row [@media(max-height:480px)]:rounded-field";

const allDaysTileClass =
  "flex-[0_0_max(72px,17.5%)] p-[5px] border-divider font-[650] bg-surface " +
  "[@container_(max-width:380px)]:basis-[max(59px,19%)]";

const dayTileClass =
  "flex-[1_0_52px] bg-surface-subtle border-transparent font-[550] px-[3px] pt-[5px] pb-[11px] " +
  "after:absolute after:[inset:auto_auto_5px] after:w-4.5 after:h-[3px] after:rounded-[4px] " +
  "after:bg-[var(--day-color)] " +
  "aria-[current=page]:after:bg-[color-mix(in_srgb,var(--day-color)_66%,white)] " +
  "[@container_(max-width:380px)]:basis-12 [@media(max-height:480px)]:basis-24";

const planDateScrollClass =
  "plan-date-scroll flex items-stretch min-w-0 flex-1 gap-2 overflow-x-auto [scrollbar-width:thin] [overscroll-behavior-x:contain] " +
  "p-0.5 -m-0.5 [scroll-padding:2px] [@container_(max-width:380px)]:gap-1";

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
    <div className="flex items-stretch min-w-0 gap-3">
      <nav className="flex items-stretch min-w-0 gap-3 flex-1 [@container_(max-width:380px)]:gap-1.5" aria-label="Filter itinerary by day">
        <button
          type="button"
          className={`${dateTileClass} ${allDaysTileClass}`}
          aria-pressed={selectedDay === "all"}
          onClick={onSelectAll}
        >
          <LayersIcon size={18} />
          <span>All days</span>
        </button>
        <div ref={scrollRef} className={planDateScrollClass}>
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
                className={`${dateTileClass} ${dayTileClass}`}
                aria-current={active ? "page" : undefined}
                style={{ "--day-color": dayColor(index) } as CSSProperties}
                onClick={() => onSelectDay(slot.date)}
              >
                <span>{pill.weekday}</span>
                <strong className="text-[1.25rem] leading-[1.12] tracking-[-.03em] [@container_(max-width:380px)]:text-[1.125rem]">
                  {beginsMonth ? pill.monthDay : Number(slot.date.slice(-2))}
                </strong>
              </button>
            );
          })}
        </div>
      </nav>
    </div>
  );
}
