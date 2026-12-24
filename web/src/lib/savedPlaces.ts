import type { ItineraryStop, PinnedLocation, SavedPlace } from "../api/types";
import { formatLocalDatePill, type TripDaySlot } from "./dates";
import { resolvePoiVisual } from "./mapPoi";

export interface PlannedPlaceMatch {
  day: TripDaySlot;
  stop: ItineraryStop;
}

const EXACT_COORD_EPSILON = 0.00002; // ~2m
const NEAR_COORD_EPSILON = 0.00025; // ~25m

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
  epsilon = NEAR_COORD_EPSILON,
): boolean {
  if (latA == null || lngA == null || latB == null || lngB == null) return false;
  return Math.abs(latA - latB) <= epsilon && Math.abs(lngA - lngB) <= epsilon;
}

/**
 * Checks whether a candidate location matches an existing SavedPlace to prevent duplicates.
 */
export function findExistingSavedPlace(
  location: PinnedLocation,
  savedPlaces: readonly SavedPlace[],
): SavedPlace | undefined {
  const sourceId = location.metadata?.sourceId?.trim();
  if (sourceId) {
    const bySourceId = savedPlaces.find(
      (item) => item.location.metadata?.sourceId?.trim() === sourceId,
    );
    if (bySourceId) return bySourceId;
  }

  const candidateName = normalizeName(location.name);
  const candidateDropped = isDroppedPinLabel(location.name);

  for (const saved of savedPlaces) {
    if (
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

    if (
      coordinatesClose(
        location.latitude,
        location.longitude,
        saved.location.latitude,
        saved.location.longitude,
        NEAR_COORD_EPSILON,
      )
    ) {
      const savedName = normalizeName(saved.location.name);
      if (
        (candidateName && candidateName === savedName) ||
        candidateDropped ||
        isDroppedPinLabel(saved.location.name)
      ) {
        return saved;
      }
    }
  }

  return undefined;
}

/**
 * Finds itinerary stops across trip days that correspond to a given saved place.
 */
export function findPlannedMatchesForPlace(
  place: SavedPlace,
  daySlots: readonly TripDaySlot[],
): PlannedPlaceMatch[] {
  const matches: PlannedPlaceMatch[] = [];
  const placeSourceId = place.location.metadata?.sourceId?.trim();
  const placeName = normalizeName(place.location.name);

  for (const day of daySlots) {
    for (const stop of day.stops) {
      const stopLoc = stop.location;
      const stopSourceId = stopLoc?.metadata?.sourceId?.trim();
      const matchedBySource = Boolean(placeSourceId && stopSourceId && placeSourceId === stopSourceId);
      const matchedByExactCoord = coordinatesClose(
        place.location.latitude,
        place.location.longitude,
        stopLoc?.latitude,
        stopLoc?.longitude,
        EXACT_COORD_EPSILON,
      );
      const stopNamesMatch =
        Boolean(placeName) &&
        (normalizeName(stopLoc?.name) === placeName || normalizeName(stop.title) === placeName);
      const matchedByNearCoordAndName =
        stopNamesMatch &&
        coordinatesClose(
          place.location.latitude,
          place.location.longitude,
          stopLoc?.latitude,
          stopLoc?.longitude,
          NEAR_COORD_EPSILON,
        );
      const matchedByNameWithoutCoords =
        stopNamesMatch && stopLoc?.latitude == null && stopLoc?.longitude == null;

      if (
        matchedBySource ||
        matchedByExactCoord ||
        matchedByNearCoordAndName ||
        matchedByNameWithoutCoords
      ) {
        matches.push({ day, stop });
      }
    }
  }

  return matches;
}

export function formatPlannedDayBadge(matches: readonly PlannedPlaceMatch[]): string | null {
  const first = matches[0];
  if (!first) return null;
  const pill = formatLocalDatePill(first.day.date);
  const base = first.day.dayNumber
    ? `Day ${first.day.dayNumber} · ${pill.monthDay}`
    : pill.monthDay;
  if (matches.length > 1) {
    const distinctDays = new Set(matches.map((item) => item.day.date));
    if (distinctDays.size > 1) {
      return `${base} +${distinctDays.size - 1}`;
    }
  }
  return base;
}

export function formatPlaceCategoryLabel(location: PinnedLocation): string | null {
  const category = location.metadata?.category?.trim();
  if (category) return category;
  const visual = resolvePoiVisual(category);
  return visual.group ?? null;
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
