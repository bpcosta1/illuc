import { formatDistanceMeters, formatTravelMinutes } from "../../lib/maps";
import {
  formatTravelTotalsSummary,
  summarizeTravelTotals,
  TRAVEL_MODE_LABELS,
  type TravelLegSummary,
} from "../../lib/schedulePlanning";
import { BikeIcon, CarIcon, ChevronDownIcon, ClockIcon, TrainIcon, WalkIcon } from "../Icons";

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
      className={`travel-totals-banner tabular${compact ? " travel-totals-banner--compact" : ""}`}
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
    <button className="plan-day-summary tabular" type="button" aria-expanded={!collapsed}
      title={summary ?? undefined} onClick={onToggle}>
      <span>{stopCount} {stopCount === 1 ? "stop" : "stops"}</span>
      {modes.length > 0 && (
        <span className="plan-day-summary-modes">
          {modes.map(({ mode, duration }) => {
            const Icon = modeIcons[mode];
            return (
              <span className="plan-day-summary-mode" key={mode}>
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
