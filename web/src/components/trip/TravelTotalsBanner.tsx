import { formatDistanceMeters, formatTravelMinutes } from "../../lib/maps";
import {
  formatTravelTotalsSummary,
  summarizeTravelTotals,
  TRAVEL_MODE_LABELS,
  type TravelLegSummary,
} from "../../lib/schedulePlanning";
import { BikeIcon, CarIcon, ChevronDownIcon, ClockIcon, TrainIcon, WalkIcon } from "../Icons";

const planDaySummaryClass =
  "plan-day-summary inline-flex items-center flex-wrap gap-[8px_10px] px-0 py-[5px] min-h-8 border-0 rounded-[6px] " +
  "text-text-secondary bg-transparent text-[.8125rem] font-[550] text-left [&:hover]:text-text-primary " +
  "[@container_(max-width:380px)]:gap-[5px]";

const planDaySummaryModesClass =
  "flex flex-wrap gap-[5px_12px] border-l [border-left-style:solid] border-l-divider pl-2.5 " +
  "[@container_(max-width:380px)]:gap-[5px_8px] [@container_(max-width:380px)]:pl-[5px]";

interface TravelTotalsBannerProps {
  legs: readonly TravelLegSummary[];
  compact?: boolean;
}

export function TravelTotalsBanner({ legs, compact = false }: TravelTotalsBannerProps) {
  const totals = summarizeTravelTotals(legs);
  const summary = formatTravelTotalsSummary(totals, formatTravelMinutes, formatDistanceMeters);
  if (!summary) return null;

  return (
    <div
      className={`inline-flex items-center gap-1.5 rounded-full border border-solid border-divider bg-surface-subtle px-2.5 py-1 text-text-secondary tabular-nums ${
        compact ? "mx-3 mt-1 mb-0.5 text-[0.75rem]" : "mt-1.5 text-[0.8125rem]"
      }`}
      role="status"
    >
      {totals.singleMode === "cycling" ? (
        <BikeIcon size={14} />
      ) : totals.singleMode === "driving" ? (
        <CarIcon size={14} />
      ) : totals.singleMode === "walking" ? (
        <WalkIcon size={14} />
      ) : totals.singleMode === "transit" ? (
        <TrainIcon size={14} />
      ) : (
        <ClockIcon size={14} />
      )}
      <span>{summary}</span>
    </div>
  );
}

const modeIcons = {
  walking: WalkIcon,
  cycling: BikeIcon,
  driving: CarIcon,
  transit: TrainIcon,
};

export function DayTravelSummary({ stopCount, legs, collapsed, onToggle }: {
  stopCount: number;
  legs: readonly TravelLegSummary[];
  collapsed: boolean;
  onToggle: () => void;
}) {
  const totals = summarizeTravelTotals(legs);
  const summary = formatTravelTotalsSummary(totals, formatTravelMinutes, formatDistanceMeters);
  const modes = (Object.keys(modeIcons) as Array<keyof typeof modeIcons>).flatMap(mode => {
    const duration = summarizeTravelTotals(legs.filter(leg => leg.mode === mode)).totalDurationSeconds;
    return duration ? [{ mode, duration }] : [];
  });

  return (
    <button className={`${planDaySummaryClass} tabular-nums`} type="button" aria-expanded={!collapsed}
      title={summary ?? undefined} onClick={onToggle}>
      <span>{stopCount} {stopCount === 1 ? "stop" : "stops"}</span>
      {modes.length > 0 && (
        <span className={planDaySummaryModesClass}>
          {modes.map(({ mode, duration }) => {
            const Icon = modeIcons[mode];
            return (
              <span className="flex items-center gap-[5px] whitespace-nowrap" key={mode}>
                <Icon size={15} />
                <span className="sr-only">{TRAVEL_MODE_LABELS[mode]} </span>
                {formatTravelMinutes(duration)}
              </span>
            );
          })}
        </span>
      )}
      {summary && <span className="sr-only">{summary}</span>}
      <ChevronDownIcon size={14} className={collapsed ? "plan-day-summary-chevron--collapsed" : ""} />
    </button>
  );
}
