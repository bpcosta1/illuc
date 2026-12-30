import { useMemo } from "react";
import type { TripSnapshot } from "../../../api/types";
import type { TripDaySlot } from "../../../lib/dates";
import { dayColor,routeLane } from "../../../lib/mapDayComparison";
import { formatDistanceMeters,formatTravelMinutes } from "../../../lib/maps";
import {
formatTravelTotalsSummary,
getBookedStopIdSet,
summarizeTravelTotals,
travelPairKey,
} from "../../../lib/schedulePlanning";
import type { TravelLeg } from "../../../lib/useDayTravel";
import type { MapLines } from "../../maps/MapCanvas";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";

interface UsePlanTravelProps {
  effectiveLegsByPairKey: ReadonlyMap<string, TravelLeg>;
  travelLegs: Record<string, TravelLeg>;
  snapshot: TripSnapshot;
  isSavedMode: boolean;
  mapDays: TripDaySlot[];
  days: TripDaySlot[];
  darkMap: boolean;
  travelLegsByDate: TripPlanWorkspaceProps["travelLegsByDate"];
}

export function usePlanTravelLegs(
  travelLegsByPairKey: TripPlanWorkspaceProps["travelLegsByPairKey"],
  travelLegs: Record<string, TravelLeg>,
) {
  return useMemo(() => {
    if (travelLegsByPairKey) return travelLegsByPairKey;
    const map = new Map<string, TravelLeg>();
    for (const leg of Object.values(travelLegs)) {
      map.set(travelPairKey(leg.fromEndpoint, leg.toEndpoint), leg);
    }
    return map;
  }, [travelLegsByPairKey, travelLegs]);
}

export function usePlanTravel({
  effectiveLegsByPairKey,
  travelLegs,
  snapshot,
  isSavedMode,
  mapDays,
  days,
  darkMap,
  travelLegsByDate,
}: UsePlanTravelProps) {
  const bookedStopIds = useMemo(
    () => getBookedStopIdSet(snapshot.bookings),
    [snapshot.bookings],
  );

  // An overnight arrival or morning stay origin belongs to the day of the next stop.
  const inbound = useMemo(() => {
    const map = new Map<string, TravelLeg>();
    for (const leg of effectiveLegsByPairKey.values()) {
      map.set(leg.toStopId, leg);
    }
    for (const leg of Object.values(travelLegs)) {
      if (!map.has(leg.toStopId)) map.set(leg.toStopId, leg);
    }
    return map;
  }, [effectiveLegsByPairKey, travelLegs]);
  const travelCredits = Array.from(inbound.values()).flatMap((leg) => [
    ...(leg.route?.attribution ?? []),
    ...(leg.transitRoute?.attribution ?? []),
  ]);

  const lines = useMemo<MapLines>(() => {
    const features: MapLines["features"] = [];
    if (isSavedMode) {
      return { type: "FeatureCollection", features };
    }
    const legCoordinates = (leg: TravelLeg | undefined) => {
      if (!leg || leg.status !== "estimated" || leg.mode === "skip")
        return null;
      if (leg.mode === "transit")
        return leg.transitRoute?.geometry.coordinates ?? null;
      return leg.route?.geometry.coordinates ?? null;
    };
    const routedDays = mapDays.filter((slot) =>
      slot.stops.some((stop) => {
        const coords = legCoordinates(inbound.get(stop.id));
        return Boolean(coords?.some((points) => points.length >= 2));
      }),
    );
    for (const [index, slot] of routedDays.entries()) {
      for (const stop of slot.stops) {
        const leg = inbound.get(stop.id);
        const coords = legCoordinates(leg);
        if (!leg || !coords) continue;
        for (const points of coords) {
          if (points.length >= 2) {
            features.push(
              planRouteLine(
                points,
                dayColor(days.indexOf(slot)),
                darkMap ? "#f8f6f2" : "#ffffff",
                routeLane(points, index, routedDays.length),
                travelPairKey(leg.fromEndpoint, leg.toEndpoint),
              ),
            );
          }
        }
      }
    }
    return { type: "FeatureCollection", features };
  }, [isSavedMode, days, mapDays, inbound, darkMap]);

  const visibleTravelTotals = useMemo(() => {
    if (isSavedMode) return null;
    const allVisibleLegs: TravelLeg[] = [];
    for (const slot of mapDays) {
      const fromDate = travelLegsByDate?.get(slot.date);
      if (fromDate) {
        allVisibleLegs.push(...fromDate);
      } else {
        for (const stop of slot.stops) {
          const leg = inbound.get(stop.id);
          if (leg) allVisibleLegs.push(leg);
        }
      }
    }
    if (allVisibleLegs.length === 0) return null;
    const totals = summarizeTravelTotals(allVisibleLegs);
    const summary = formatTravelTotalsSummary(
      totals,
      formatTravelMinutes,
      formatDistanceMeters,
    );
    if (!summary) return null;
    return { totals, summary };
  }, [isSavedMode, mapDays, travelLegsByDate, inbound]);

  return {
    effectiveLegsByPairKey,
    bookedStopIds,
    inbound,
    travelCredits,
    lines,
    visibleTravelTotals,
  };
}

export function planRouteLine(
  points: number[][],
  color: string,
  casing: string,
  offset: number,
  pairKey?: string,
  dashed = false,
): MapLines["features"][number] {
  let previous = points[0]![0]!;
  const wrapped = points.map(([longitude, latitude]) => {
    previous = longitude! + Math.round((previous - longitude!) / 360) * 360;
    return [previous, latitude!];
  });
  return {
    type: "Feature",
    geometry: { type: "LineString", coordinates: wrapped },
    properties: { color, casing, offset, pairKey, dashed },
  };
}
