import type { ExploreSection, ExploreSuggestion } from "../api/explore";
import type { DayWeather, Location, TripSnapshot } from "../api/types";
import { findMatchingSavedPlaceForStop } from "./mapPinLayout";

export type FallbackSavedSuggestion = Pick<
  ExploreSuggestion,
  "key" | "location" | "category" | "section" | "reason" | "dismissed" | "savedPlaceId"
> & Partial<Pick<ExploreSuggestion, "indoor" | "free" | "distanceMeters" | "detourMeters" | "foodTip" | "hoursStatus" | "openingIntervals">> & {
  category: "other";
  section: "saved";
  dismissed: false;
  fallback: true;
};

export type ExploreItem = (ExploreSuggestion & { fallback?: false }) | FallbackSavedSuggestion;
export type ExploreFilter = "food" | "sights" | "outdoors" | "indoor" | "free" | "dismissed";

export const exploreSectionLabels: Record<ExploreSection, string> = {
  saved: "Saved for this trip",
  highlights: "Worth a look",
  local_food: "Local food",
  nearby: "Nearby",
  hidden_gems: "Hidden gems",
};

export const exploreCategoryLabels = {
  food: "Food",
  sights: "Sight",
  outdoors: "Outdoors",
  shopping: "Shopping",
  other: "Place",
} as const;

export function unplannedSavedFallback(snapshot: TripSnapshot): FallbackSavedSuggestion[] {
  const places = snapshot.savedPlaces ?? [];
  const planned = new Set<string>();
  function markPlanned(location?: Location | null, savedPlaceId?: string | null) {
    if (savedPlaceId) planned.add(savedPlaceId);
    if (!location) return;
    const match = findMatchingSavedPlaceForStop({ title: location.name, location }, places);
    if (match) planned.add(match.id);
  }

  for (const day of snapshot.days) {
    for (const stop of day.stops) {
      markPlanned(stop.location, stop.savedPlaceId);
      markPlanned(stop.arrivalLocation);
    }
  }
  for (const stay of snapshot.stays ?? []) markPlanned(stay.location, stay.savedPlaceId);
  for (const transport of snapshot.transports ?? []) {
    if (!transport.showOnItinerary) continue;
    for (const segment of transport.segments) {
      markPlanned(segment.departureLocation);
      markPlanned(segment.arrivalLocation);
    }
  }

  return places
    .filter((place) => !planned.has(place.id))
    .map((place) => ({
      key: `saved:${place.id}`,
      location: place.location,
      category: "other",
      section: "saved",
      reason: "Saved for this trip.",
      dismissed: false,
      savedPlaceId: place.id,
      fallback: true,
    }));
}

export function filterExploreItems(
  items: readonly ExploreItem[],
  filters: readonly ExploreFilter[],
): ExploreItem[] {
  const dismissedOnly = filters.includes("dismissed");
  const categoryFilters = filters.filter(
    (filter): filter is "food" | "sights" | "outdoors" =>
      filter === "food" || filter === "sights" || filter === "outdoors",
  );

  return items.filter((item) => {
    if (item.dismissed !== dismissedOnly) return false;
    if (categoryFilters.length > 0) {
      if (
        (item.category !== "food" && item.category !== "sights" && item.category !== "outdoors") ||
        !categoryFilters.includes(item.category)
      ) {
        return false;
      }
    }
    if (filters.includes("indoor") && item.indoor !== true) return false;
    if (filters.includes("free") && item.free !== true) return false;
    return true;
  });
}

export function isForecastRainy(weather: DayWeather | undefined): boolean {
  if (!weather || weather.kind !== "forecast") return false;
  return rainyConditions(weather);
}

export function rainyConditions(weather: Pick<DayWeather, "weatherCode" | "precipitationProbabilityPct" | "precipitationMm">): boolean {
  const codeIsRain =
    (weather.weatherCode >= 51 && weather.weatherCode <= 67) ||
    (weather.weatherCode >= 80 && weather.weatherCode <= 82) ||
    (weather.weatherCode >= 95 && weather.weatherCode <= 99);
  return (
    codeIsRain ||
    (weather.precipitationProbabilityPct ?? 0) >= 50 ||
    (weather.precipitationMm ?? 0) >= 1
  );
}

export function formatExploreDistance(meters: number): string {
  if (!Number.isFinite(meters) || meters < 0) return "";
  if (meters < 1000) return `${Math.round(meters / 10) * 10} m`;
  return `${(meters / 1000).toFixed(meters >= 10_000 ? 0 : 1)} km`;
}
