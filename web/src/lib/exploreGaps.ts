import type { ItineraryDay, ItineraryStop, LocalMoment } from "../api/types";
import type { TripDaySlot } from "./dates";
import type { TravelLeg } from "./useDayTravel";
import { stopEndpointKey } from "./dayOrigins";
import { exploreGapInterval } from "./exploreGapTime";
import { travelPairKey } from "./schedulePlanning";

export interface ExploreAnchor {
  date: string;
  stopId: string;
  beforeStopId?: string;
}

export interface ExploreGap {
  date: string;
  afterStop: ItineraryStop;
  beforeStop: ItineraryStop;
  position: number;
  freeMinutes: number;
}

export interface ExploreGapAnchor {
  date: string;
  afterStopId: string;
  beforeStopId: string;
}

export interface ExploreGapVisit {
  anchor: ExploreGapAnchor;
  start?: LocalMoment;
  durationMinutes: number;
}

export function exploreGapPosition(
  days: readonly ItineraryDay[],
  anchor: ExploreGapAnchor,
): number | undefined {
  const day = days.find((candidate) => candidate.date === anchor.date);
  if (!day) return;
  const stops = [...day.stops].sort((a, b) => a.position - b.position);
  const afterIndex = stops.findIndex((stop) => stop.id === anchor.afterStopId);
  if (afterIndex < 0 || stops[afterIndex + 1]?.id !== anchor.beforeStopId) return;
  return afterIndex + 1;
}

function knownTravelMinutes(leg: TravelLeg | undefined): number | null {
  if (!leg) return null;
  if (
    (leg.status === "estimated" || leg.status === "manual") &&
    typeof leg.durationSeconds === "number" &&
    Number.isFinite(leg.durationSeconds) &&
    leg.durationSeconds > 0
  ) {
    return Math.ceil(leg.durationSeconds / 60);
  }
  return null;
}

export function freeMinutesBetween(
  after: ItineraryStop,
  before: ItineraryStop,
  leg: TravelLeg | undefined,
): number | undefined {
  const travel = knownTravelMinutes(leg);
  if (travel === null) return;
  const interval = exploreGapInterval(after, before);
  if (!interval) return;
  const minutes = interval.minutes - travel;
  return minutes > 0 ? minutes : undefined;
}

export function findExploreGaps(
  slot: Pick<TripDaySlot, "date" | "stops"> | undefined,
  legsByPairKey: ReadonlyMap<string, TravelLeg>,
): ExploreGap[] {
  if (!slot) return [];
  const stops = [...slot.stops].sort((a, b) => a.position - b.position);
  const gaps: ExploreGap[] = [];

  for (let index = 0; index < stops.length - 1; index += 1) {
    const afterStop = stops[index];
    const beforeStop = stops[index + 1];
    if (!afterStop || !beforeStop) continue;

    const leg = legsByPairKey.get(
      travelPairKey(stopEndpointKey(afterStop.id), stopEndpointKey(beforeStop.id)),
    );
    const freeMinutes = freeMinutesBetween(afterStop, beforeStop, leg);
    if (!freeMinutes) continue;
    gaps.push({
      date: slot.date,
      afterStop,
      beforeStop,
      position: index + 1,
      freeMinutes,
    });
  }

  return gaps;
}
