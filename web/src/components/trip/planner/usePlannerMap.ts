import { useEffect, useMemo, useState } from "react";
import type { PlannerOption, TripSnapshot } from "../../../api/types";
import { coordinates } from "../../../lib/maps";
import { travelPairKey } from "../../../lib/schedulePlanning";
import { buildDayConnections, type EstimatePreviewLegs, type TravelLeg } from "../../../lib/useDayTravel";
import type { MapLines, MapPin } from "../../maps/MapCanvas";
import { planRouteLine } from "../plan-workspace/usePlanTravel";
import type { PlannerDialogState } from "./usePlanner";

export function usePlannerMap(
  state: PlannerDialogState | undefined,
  snapshot: TripSnapshot,
  estimate: EstimatePreviewLegs | undefined,
  original: MapLines,
  dark: boolean,
) {
  const day = state?.draft.day;
  const option = state?.option;
  const [geometry, setGeometry] = useState<{ option: PlannerOption; legs: TravelLeg[] }>();
  const proposed = useMemo(() => {
    if (!day || !option) return;
    const stops = new Map(day.stops.map((stop) => [stop.id, stop]));
    const pins: MapPin[] = [];
    const visits = option.rows.flatMap((row, i) => {
      const stop = stops.get(row.stopId);
      if (!stop || row.progress === "skipped") return [];
      const position = coordinates(stop.location);
      if (position) pins.push({ id: stop.id, title: stop.title, label: String(i + 1), color: "#185ac8", position });
      return [{ ...stop, progress: row.progress, departureTime: row.departureTime }];
    });
    const preferences = new Map(snapshot.travelLegPreferences?.map((leg) =>
      [travelPairKey(leg.fromEndpoint, leg.toEndpoint), leg]));
    const { connections } = buildDayConnections([{ ...day, stops: visits }], snapshot.days, preferences, undefined, snapshot);
    const edges = connections.filter((edge) => stops.has(edge.from) && edge.key);
    return { pins, edges };
  }, [day, option, snapshot]);

  useEffect(() => {
    if (!option || !proposed?.edges.length || !estimate || !state?.allowRouting) return;
    const controller = new AbortController();
    void estimate(proposed.edges, controller.signal).then((legs) => {
      if (!controller.signal.aborted) setGeometry({ option, legs: [...legs.values()] });
    }).catch(() => {
      // Preview timing remains useful when route drawing is unavailable.
    });
    return () => controller.abort();
  }, [option, proposed, estimate, state?.allowRouting]);

  if (!proposed || !option) return;
  const legs = geometry?.option === option ? geometry.legs : [];
  const features: MapLines["features"] = original.features.map((feature) => ({
    ...feature, properties: { ...feature.properties, color: dark ? "#bcc3cd" : "#748090", dashed: true },
  }));
  const credits = [];
  for (const leg of legs) {
    if (!leg.route) continue;
    credits.push(...leg.route.attribution);
    for (const path of leg.route.geometry.coordinates) {
      if (path.length >= 2) features.push(planRouteLine(path, dark ? "#72b0ff" : "#185ac8", "#fff", 0));
    }
  }
  return {
    ...proposed, credits, lines: { ...original, features },
    hasSuggested: features.length > original.features.length, hasCurrent: original.features.length > 0,
  };
}
