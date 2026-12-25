import type { ItineraryStop, PinnedLocation, PlaceCollection, SavedPlace } from "../api/types";
import { formatLocalDatePill, type TripDaySlot } from "./dates";
import { resolvePoiVisual } from "./mapPoi";

export interface PlannedPlaceMatch {
  day: TripDaySlot;
  stop: ItineraryStop;
}

export type SavedPlacesFilter =
  | "all"
  | "unfiled"
  | "planned"
  | "unplanned"
  | `collection:${string}`
  | `category:${string}`;

const EXACT_COORD_EPSILON = 0.00002; // ~2m

function normalizeName(value?: string | null): string {
  return (value ?? "").trim().toLowerCase().replace(/\s+/g, " ");
}

function isDroppedPinLabel(name: string): boolean {
  const normalized = normalizeName(name);
  return normalized === "" || normalized === "dropped pin";
}

function coordinatesClose(
  latA?: number | null,
  lngA?: number | null,
  latB?: number | null,
  lngB?: number | null,
  epsilon = EXACT_COORD_EPSILON,
): boolean {
  if (latA == null || lngA == null || latB == null || lngB == null) return false;
  return Math.abs(latA - latB) <= epsilon && Math.abs(lngA - lngB) <= epsilon;
}

function sameProviderIdentity(
  a?: PinnedLocation["metadata"] | ItineraryStop["location"],
  b?: PinnedLocation["metadata"],
): boolean {
  const metaA = a && "metadata" in a ? a.metadata : (a as PinnedLocation["metadata"] | undefined);
  const sourceIdA = metaA?.sourceId?.trim();
  const sourceIdB = b?.sourceId?.trim();
  if (!sourceIdA || !sourceIdB || sourceIdA !== sourceIdB) return false;
  const sourceA = metaA?.source?.trim();
  const sourceB = b?.source?.trim();
  if (sourceA && sourceB && sourceA !== sourceB) return false;
  return true;
}

/**
 * Checks whether a candidate location matches an existing SavedPlace.
 * Matches reliable provider identities first; otherwise requires both exact
 * coordinates AND matching non-generic names so distinct venues in the same
 * building are never merged silently.
 */
export function findExistingSavedPlace(
  location: PinnedLocation,
  savedPlaces: readonly SavedPlace[],
): SavedPlace | undefined {
  const sourceId = location.metadata?.sourceId?.trim();
  if (sourceId) {
    const bySourceId = savedPlaces.find((item) =>
      sameProviderIdentity(location.metadata, item.location.metadata),
    );
    if (bySourceId) return bySourceId;
  }

  const candidateName = normalizeName(location.name);
  if (isDroppedPinLabel(location.name)) {
    return undefined;
  }

  for (const saved of savedPlaces) {
    const savedName = normalizeName(saved.location.name);
    if (!savedName || isDroppedPinLabel(saved.location.name)) continue;
    if (
      candidateName === savedName &&
      coordinatesClose(
        location.latitude,
        location.longitude,
        saved.location.latitude,
        saved.location.longitude,
        EXACT_COORD_EPSILON,
      )
    ) {
      return saved;
    }
  }

  return undefined;
}

/**
 * Finds itinerary stops explicitly linked to a saved place via savedPlaceId.
 * Allows multiple visits including multiple visits on the same day.
 */
export function findPlannedMatchesForPlace(
  place: SavedPlace,
  daySlots: readonly TripDaySlot[],
): PlannedPlaceMatch[] {
  const matches: PlannedPlaceMatch[] = [];
  for (const day of daySlots) {
    for (const stop of day.stops) {
      if (stop.savedPlaceId === place.id) {
        matches.push({ day, stop });
      }
    }
  }
  return matches;
}

/**
 * Suggests legacy unlinked stops that share a reliable provider sourceId with
 * this saved place. Never suggests by proximity, building, or generic name.
 */
export function findSuggestedMatchesForPlace(
  place: SavedPlace,
  daySlots: readonly TripDaySlot[],
): PlannedPlaceMatch[] {
  const placeSourceId = place.location.metadata?.sourceId?.trim();
  if (!placeSourceId) return [];

  const suggestions: PlannedPlaceMatch[] = [];
  for (const day of daySlots) {
    for (const stop of day.stops) {
      if (stop.savedPlaceId) continue;
      if (sameProviderIdentity(stop.location?.metadata, place.location.metadata)) {
        suggestions.push({ day, stop });
      }
    }
  }
  return suggestions;
}

export function formatPlannedVisitChip(match: PlannedPlaceMatch): string {
  const pill = formatLocalDatePill(match.day.date);
  const dayLabel = match.day.dayNumber ? `Day ${match.day.dayNumber}` : pill.monthDay;
  if (match.stop.start?.time) {
    return `${dayLabel} · ${match.stop.start.time}`;
  }
  return match.day.dayNumber ? `Day ${match.day.dayNumber} · ${pill.monthDay}` : pill.monthDay;
}

export function formatPlannedDayBadge(matches: readonly PlannedPlaceMatch[]): string | null {
  const first = matches[0];
  if (!first) return null;
  const base = formatPlannedVisitChip(first);
  if (matches.length > 1) {
    return `${base} +${matches.length - 1}`;
  }
  return base;
}

export function formatPlaceCategoryLabel(location: PinnedLocation): string | null {
  const category = location.metadata?.category?.trim();
  if (category) return category;
  const visual = resolvePoiVisual(category);
  return visual.group ?? null;
}

const CATEGORY_FILTER_LABELS: Record<string, string> = {
  Food: "Food",
  Nature: "Parks",
  Sights: "Sights",
  Hotels: "Stays",
  Shops: "Shops",
  Transit: "Transit",
};

export function getSavedPlaceCategoryFilterKey(place: SavedPlace): string | null {
  const rawCategory = place.location.metadata?.category?.trim();
  if (!rawCategory) return null;
  const visual = resolvePoiVisual(rawCategory);
  if (!visual.group) return null;
  return CATEGORY_FILTER_LABELS[visual.group] ?? visual.group;
}

export interface SavedPlaceEntry {
  place: SavedPlace;
  plannedMatches: PlannedPlaceMatch[];
  suggestedMatches: PlannedPlaceMatch[];
  planned: boolean;
  collections: PlaceCollection[];
  categoryFilter: string | null;
}

export function buildSavedPlaceEntries(
  savedPlaces: readonly SavedPlace[],
  daySlots: readonly TripDaySlot[],
  collections: readonly PlaceCollection[] = [],
): SavedPlaceEntry[] {
  return savedPlaces.map((place) => {
    const plannedMatches = findPlannedMatchesForPlace(place, daySlots);
    const suggestedMatches = findSuggestedMatchesForPlace(place, daySlots);
    const memberOf = collections.filter((col) => col.placeIds.includes(place.id));
    const categoryFilter = getSavedPlaceCategoryFilterKey(place);
    return {
      place,
      plannedMatches,
      suggestedMatches,
      planned: plannedMatches.length > 0,
      collections: memberOf,
      categoryFilter,
    };
  });
}

export function computeSavedFilterCounts(
  entries: readonly SavedPlaceEntry[],
  collections: readonly PlaceCollection[] = [],
) {
  let planned = 0;
  let unfiled = 0;
  const categoryCounts = new Map<string, number>();

  for (const entry of entries) {
    if (entry.planned) planned += 1;
    if (entry.collections.length === 0) unfiled += 1;
    if (entry.categoryFilter) {
      categoryCounts.set(entry.categoryFilter, (categoryCounts.get(entry.categoryFilter) ?? 0) + 1);
    }
  }

  const collectionCounts = new Map<string, number>();
  const placeIds = new Set(entries.map((entry) => entry.place.id));
  for (const col of collections) {
    collectionCounts.set(col.id, col.placeIds.filter((id) => placeIds.has(id)).length);
  }

  return {
    all: entries.length,
    unfiled,
    planned,
    unplanned: entries.length - planned,
    collections: collectionCounts,
    categories: [...categoryCounts.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])),
  };
}

export function filterSavedPlaceEntries(
  entries: readonly SavedPlaceEntry[],
  filter: SavedPlacesFilter,
  search: string,
): SavedPlaceEntry[] {
  const query = search.trim().toLowerCase();
  return entries.filter((entry) => {
    if (filter === "unfiled" && entry.collections.length > 0) return false;
    if (filter === "unplanned" && entry.planned) return false;
    if (filter === "planned" && !entry.planned) return false;
    if (filter.startsWith("collection:")) {
      const colId = filter.slice("collection:".length);
      if (!entry.collections.some((col) => col.id === colId)) return false;
    }
    if (filter.startsWith("category:")) {
      const cat = filter.slice("category:".length);
      if (entry.categoryFilter !== cat) return false;
    }
    if (!query) return true;
    const { location, notes } = entry.place;
    return [
      location.name,
      location.address,
      location.metadata?.category,
      notes,
      ...entry.collections.map((col) => col.name),
    ].some((value) => value?.toLowerCase().includes(query));
  });
}

/**
 * Formats a concise single-line meta string (e.g. "Museum · Agrykola 1, Warsaw").
 */
export function formatPlaceSubtitle(location: PinnedLocation): string {
  const category = formatPlaceCategoryLabel(location);
  const address = location.address?.trim();
  const parts: string[] = [];
  if (category) parts.push(category);
  if (address && address.toLowerCase() !== location.name.trim().toLowerCase()) {
    parts.push(address);
  }
  if (parts.length > 0) return parts.join(" · ");
  return `${location.latitude.toFixed(5)}, ${location.longitude.toFixed(5)}`;
}

export function formatCoordinatesLabel(latitude: number, longitude: number): string {
  return `${latitude.toFixed(5)}, ${longitude.toFixed(5)}`;
}
