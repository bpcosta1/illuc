import { coordinates } from "../../../lib/maps";
import type { MapLines, MapPin } from "../../maps/MapCanvas";
import { planRouteLine } from "./usePlanTravel";
import type { PlanGapExploreState } from "./usePlanGapExplore";

export function planGapMap(
  state: PlanGapExploreState,
  pins: MapPin[],
  defaultFitPins: MapPin[],
  lines: MapLines,
  dark: boolean,
) {
  const { selected, gap, detour, pairKey } = state;
  const point = coordinates(selected?.location);
  if (!selected || !gap || !point) return { pins, fitPins: defaultFitPins, lines, gapPinId: undefined };

  const color = dark ? "#73abff" : "#1661d1";
  const casing = dark ? "#222a36" : "#fff";
  const existing = selected.savedPlaceId && pins.find((pin) => pin.savedPlaceId === selected.savedPlaceId);
  const marker: MapPin = existing || {
    id: `gap-preview:${selected.key}`,
    title: selected.location.name,
    position: point,
    label: "",
    color: "#185ac8",
    variant: "poi",
    poiSymbol: selected.category === "food" ? "food" : selected.category === "sights" ? "museum" : undefined,
  };
  const features: MapLines["features"] = detour.route
    ? [
      ...lines.features.map((feature) => feature.properties.pairKey === pairKey
        ? { ...feature, properties: { ...feature.properties, color: dark ? "#9ba1ab" : "#8090a1", dashed: true } }
        : feature),
      ...detour.route.geometry.coordinates
        .filter((points) => points.length >= 2)
        .map((points) => planRouteLine(points, color, casing, 0, undefined, true)),
    ]
    : lines.features;
  const anchorIds = [gap.afterStop.id, gap.beforeStop.id];
  const anchorPins = pins.filter((pin) => anchorIds.includes(pin.id) ||
    pin.occurrences?.some((occurrence) => anchorIds.includes(occurrence.stopId)));
  return {
    pins: existing ? pins : [...pins, marker],
    fitPins: [...anchorPins.filter((pin) => pin.id !== marker.id), marker],
    lines: { ...lines, features },
    gapPinId: marker.id,
  };
}
