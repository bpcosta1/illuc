import { formatDistanceMeters, formatTravelMinutes } from "../../lib/maps";
import {
  formatTravelTotalsSummary,
  summarizeTravelTotals,
  type TravelLegSummary,
} from "../../lib/schedulePlanning";
import { BikeIcon, CarIcon, ClockIcon, WalkIcon } from "../Icons";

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
      ) : (
        <ClockIcon size={14} />
      )}
      <span>{summary}</span>
    </div>
  );
}
