import type { ItineraryStop, PinnedLocation, SavedPlace, StopCategory } from "../api/types";
import type { TripDaySlot } from "./dates";
import { dayColor, nearbyDistanceMeters } from "./mapDayComparison";
import { coordinates, type Coordinates } from "./maps";
import { resolvePoiVisual } from "./mapPoi";
import type { SymbolName } from "./poiIcons";
import type { SavedPlaceEntry } from "./savedPlaces";
import type { DayContinuation } from "./dates";

export interface MapPinOccurrence {
  id: string;
  stopId: string;
  title: string;
  dayIndex: number;
  dayNumber: number;
  dayDate: string;
  stopNumber: string;
  label: string;
  color: string;
  timeText?: string;
  isArrival?: boolean;
}

export interface MapPin {
  id: string;
  title: string;
  position: Coordinates;
  label: string;
  color: string;
  variant?: "stop" | "poi" | "landmark";
  poiSymbol?: SymbolName;
  stopCategory?: StopCategory;
  imageUrl?: string;
  saved?: boolean;
  savedPlaceId?: string;
  cluster?: boolean;
  /** All scheduled stop visits represented by this pin (may span multiple days or visits). */
  occurrences?: MapPinOccurrence[];
  /** Distinct day colors represented on this pin, ordered by day index. */
  dayColors?: string[];
  /** Compact secondary count badge (e.g. "+1") when multiple occurrences share one pin. */
  overflowCount?: number;
  /** True when the pin is a background saved place shown alongside itinerary stops. */
  subtleSaved?: boolean;
}

const SAME_PLACE_DISTANCE_METERS = 22;
const COINCIDENT_DISTANCE_METERS = 12;

function normalizeText(value?: string | null): string {
  return (value ?? "").trim().toLowerCase().replace(/\s+/g, " ");
}

function sameSourceIdentity(
  a?: PinnedLocation["metadata"] | ItineraryStop["location"],
  b?: PinnedLocation["metadata"] | ItineraryStop["location"],
): boolean {
  const metaA = a && "metadata" in a ? a.metadata : (a as PinnedLocation["metadata"] | undefined);
  const metaB = b && "metadata" in b ? b.metadata : (b as PinnedLocation["metadata"] | undefined);
  const idA = metaA?.sourceId?.trim();
  const idB = metaB?.sourceId?.trim();
  if (!idA || !idB || idA !== idB) return false;
  const sourceA = metaA?.source?.trim();
  const sourceB = metaB?.source?.trim();
  if (sourceA && sourceB && sourceA !== sourceB) return false;
  return true;
}

interface StopCandidate {
  id: string;
  stop: ItineraryStop;
  title: string;
  position: Coordinates;
  dayIndex: number;
  dayNumber: number;
  dayDate: string;
  stopNumber: string;
  color: string;
  timeText?: string;
  isArrival: boolean;
  imageUrl?: string;
  poiSymbol?: SymbolName;
  savedPlaceId?: string;
  sourceLocation?: ItineraryStop["location"];
}

function isSamePhysicalPlace(a: StopCandidate, b: StopCandidate): boolean {
  if (a.savedPlaceId && b.savedPlaceId && a.savedPlaceId === b.savedPlaceId) {
    return true;
  }
  if (sameSourceIdentity(a.sourceLocation, b.sourceLocation)) {
    return true;
  }
  const distance = nearbyDistanceMeters(a.position, b.position);
  if (distance <= COINCIDENT_DISTANCE_METERS) {
    return true;
  }
  if (distance <= SAME_PLACE_DISTANCE_METERS) {
    const nameA = normalizeText(a.sourceLocation?.name || a.title);
    const nameB = normalizeText(b.sourceLocation?.name || b.title);
    if (nameA && nameB && nameA === nameB) {
      return true;
    }
  }
  return false;
}

export function findMatchingSavedPlaceForStop(
  stop: Pick<ItineraryStop, "title" | "location" | "savedPlaceId">,
  savedPlaces: readonly SavedPlace[],
): SavedPlace | undefined {
  if (stop.savedPlaceId) {
    const linked = savedPlaces.find((item) => item.id === stop.savedPlaceId);
    if (linked) return linked;
  }
  const loc = stop.location;
  if (!loc) return undefined;
  const point = coordinates(loc);
  if (loc.metadata?.sourceId) {
    const bySource = savedPlaces.find((item) =>
      sameSourceIdentity(loc.metadata, item.location.metadata),
    );
    if (bySource) return bySource;
  }
  if (!point) return undefined;
  const stopName = normalizeText(loc.name || stop.title);
  if (!stopName || stopName === "dropped pin") return undefined;
  return savedPlaces.find((item) => {
    const savedName = normalizeText(item.location.name);
    if (!savedName || savedName !== stopName) return false;
    return (
      nearbyDistanceMeters(point, [item.location.longitude, item.location.latitude]) <=
      SAME_PLACE_DISTANCE_METERS
    );
  });
}

export function formatOccurrenceLabel(
  dayNumber: number,
  stopNumber: string,
  comparing: boolean,
): string {
  return comparing ? `D${dayNumber}·${stopNumber}` : stopNumber;
}

function summarizeGroupBadge(
  occurrences: readonly MapPinOccurrence[],
  comparing: boolean,
  selectedStopId?: string,
): { primary: MapPinOccurrence; label: string; overflowCount?: number } {
  const active =
    (selectedStopId
      ? occurrences.find((occ) => occ.id === selectedStopId || occ.stopId === selectedStopId)
      : undefined) ?? occurrences[0]!;

  if (occurrences.length === 1) {
    return {
      primary: active,
      label: formatOccurrenceLabel(active.dayNumber, active.stopNumber, comparing),
    };
  }

  const allSameDay = occurrences.every((occ) => occ.dayDate === active.dayDate);
  if (allSameDay && !comparing && occurrences.length === 2) {
    return {
      primary: active,
      label: `${occurrences[0]!.stopNumber}, ${occurrences[1]!.stopNumber}`,
    };
  }

  return {
    primary: active,
    label: formatOccurrenceLabel(active.dayNumber, active.stopNumber, comparing),
    overflowCount: occurrences.length - 1,
  };
}

export function resolveStopImageUrl(
  stop: ItineraryStop,
  options: {
    online: boolean;
    stopEnrichmentCache?: Readonly<Record<string, { imageUrl?: string }>>;
    savedEnrichmentCache?: Readonly<Record<string, { imageUrl?: string }>>;
    savedPlaces?: readonly SavedPlace[];
  },
): string | undefined {
  if (!options.online) return undefined;
  const direct =
    stop.location?.metadata?.enrichment?.imageUrl ??
    options.stopEnrichmentCache?.[stop.id]?.imageUrl;
  if (direct) return direct;
  if (options.savedPlaces?.length) {
    const matchedSaved = findMatchingSavedPlaceForStop(stop, options.savedPlaces);
    if (matchedSaved) {
      const savedImg =
        matchedSaved.location.metadata?.enrichment?.imageUrl ??
        options.savedEnrichmentCache?.[matchedSaved.id]?.imageUrl;
      if (savedImg) return savedImg;
    }
  }
  return undefined;
}

export function resolveSavedPlaceImageUrl(
  saved: SavedPlace,
  options: {
    online: boolean;
    days?: readonly TripDaySlot[];
    stopEnrichmentCache?: Readonly<Record<string, { imageUrl?: string }>>;
    savedEnrichmentCache?: Readonly<Record<string, { imageUrl?: string }>>;
  },
): string | undefined {
  if (!options.online) return undefined;
  const direct =
    saved.location.metadata?.enrichment?.imageUrl ??
    options.savedEnrichmentCache?.[saved.id]?.imageUrl;
  if (direct) return direct;
  if (!options.days?.length) return undefined;
  for (const day of options.days) {
    for (const stop of day.stops) {
      if (stop.savedPlaceId === saved.id) {
        const stopImg =
          stop.location?.metadata?.enrichment?.imageUrl ??
          options.stopEnrichmentCache?.[stop.id]?.imageUrl;
        if (stopImg) return stopImg;
      }
    }
  }
  return undefined;
}

export interface BuildSavedPinsOptions {
  filteredSavedEntries: readonly SavedPlaceEntry[];
  days: readonly TripDaySlot[];
  online: boolean;
  stopEnrichmentCache?: Readonly<Record<string, { imageUrl?: string }>>;
  savedEnrichmentCache?: Readonly<Record<string, { imageUrl?: string }>>;
  selectedPlace?: PinnedLocation;
  selectedSavedPlace?: SavedPlace;
  activePoiSymbol?: SymbolName;
  draftPoint?: Coordinates | null;
}

export function buildSavedModePins({
  filteredSavedEntries,
  days,
  online,
  stopEnrichmentCache,
  savedEnrichmentCache,
  selectedPlace,
  selectedSavedPlace,
  activePoiSymbol,
  draftPoint,
}: BuildSavedPinsOptions): MapPin[] {
  const comparing = days.length > 1;
  const list: MapPin[] = filteredSavedEntries.map(({ place: saved, plannedMatches }) => {
    const occurrences: MapPinOccurrence[] = plannedMatches.map((match) => {
      const dayIndex = Math.max(0, days.findIndex((d) => d.date === match.day.date));
      const dayNumber = match.day.dayNumber ?? dayIndex + 1;
      const stopIdx = match.day.stops.findIndex((s) => s.id === match.stop.id);
      const stopNumber = String((stopIdx >= 0 ? stopIdx : 0) + 1);
      const color = dayColor(dayIndex);
      return {
        id: match.stop.id,
        stopId: match.stop.id,
        title: match.stop.title,
        dayIndex,
        dayNumber,
        dayDate: match.day.date,
        stopNumber,
        label: formatOccurrenceLabel(dayNumber, stopNumber, comparing),
        color,
        timeText: match.stop.start?.time ?? undefined,
      };
    });

    const distinctDayColors = Array.from(new Set(occurrences.map((o) => o.color)));
    const summary = occurrences.length > 0 ? summarizeGroupBadge(occurrences, comparing) : null;
    const imageUrl = resolveSavedPlaceImageUrl(saved, {
      online,
      days,
      stopEnrichmentCache,
      savedEnrichmentCache,
    });

    return {
      id: `saved:${saved.id}`,
      title: saved.location.name,
      position: [saved.location.longitude, saved.location.latitude],
      label: summary?.label ?? "•",
      color: summary?.primary.color ?? "#111111",
      variant: "poi",
      poiSymbol: resolvePoiVisual(saved.location.metadata?.category).symbol,
      imageUrl,
      saved: true,
      savedPlaceId: saved.id,
      cluster: !plannedMatches.length,
      occurrences: occurrences.length > 0 ? occurrences : undefined,
      dayColors: distinctDayColors.length > 0 ? distinctDayColors : undefined,
      overflowCount: summary?.overflowCount,
    };
  });

  if (selectedPlace) {
    const selectedPinId = selectedSavedPlace ? `saved:${selectedSavedPlace.id}` : "place";
    const alreadyCovered = list.some(
      (item) =>
        item.id === selectedPinId ||
        (selectedSavedPlace && item.savedPlaceId === selectedSavedPlace.id),
    );
    if (!alreadyCovered) {
      list.push({
        id: selectedPinId,
        title: selectedPlace.name,
        position: [selectedPlace.longitude, selectedPlace.latitude],
        label: "•",
        color: "#111111",
        variant: "poi",
        poiSymbol: activePoiSymbol,
        imageUrl: online ? selectedPlace.metadata?.enrichment?.imageUrl : undefined,
        saved: Boolean(selectedSavedPlace),
        savedPlaceId: selectedSavedPlace?.id,
      });
    }
  }

  if (draftPoint) {
    list.push({
      id: "draft",
      title: "New pin",
      position: draftPoint,
      label: "+",
      color: "#333333",
    });
  }

  return list;
}

export interface BuildPlanPinsOptions {
  days: readonly TripDaySlot[];
  mapDays: readonly TripDaySlot[];
  comparing: boolean;
  continuationsByDate: ReadonlyMap<string, readonly DayContinuation[]>;
  savedPlaces: readonly SavedPlace[];
  online: boolean;
  stopEnrichmentCache?: Readonly<Record<string, { imageUrl?: string }>>;
  savedEnrichmentCache?: Readonly<Record<string, { imageUrl?: string }>>;
  selectedStop?: ItineraryStop;
  selection?: { stopId: string; point: Coordinates };
  selectedPlace?: PinnedLocation;
  selectedSavedPlace?: SavedPlace;
  activePoiSymbol?: SymbolName;
  draftPoint?: Coordinates | null;
}

export function buildPlanModePins({
  days,
  mapDays,
  comparing,
  continuationsByDate,
  savedPlaces,
  online,
  stopEnrichmentCache,
  savedEnrichmentCache,
  selectedStop,
  selection,
  selectedPlace,
  selectedSavedPlace,
  activePoiSymbol,
  draftPoint,
}: BuildPlanPinsOptions): MapPin[] {
  const candidates: StopCandidate[] = [];

  for (const slot of mapDays) {
    const dayIndex = Math.max(0, days.indexOf(slot));
    const dayNumber = slot.dayNumber ?? dayIndex + 1;
    const color = dayColor(dayIndex);

    for (const { kind, stop } of continuationsByDate.get(slot.date) ?? []) {
      const point = coordinates(stop.arrivalLocation);
      if (kind === "arrival" && point) {
        candidates.push({
          id: `${stop.id}:arrival`,
          stop,
          title: `${stop.title} arrival`,
          position: point,
          dayIndex,
          dayNumber,
          dayDate: slot.date,
          stopNumber: "A",
          color,
          timeText: stop.end?.time ?? undefined,
          isArrival: true,
          poiSymbol: resolvePoiVisual(stop.arrivalLocation?.metadata?.category).symbol,
          sourceLocation: stop.arrivalLocation,
        });
      }
    }

    for (const [index, stop] of slot.stops.entries()) {
      const primary = coordinates(stop.location);
      const arrival = coordinates(stop.arrivalLocation);
      const matchedSaved = findMatchingSavedPlaceForStop(stop, savedPlaces);
      const stopImageUrl = resolveStopImageUrl(stop, {
        online,
        stopEnrichmentCache,
        savedEnrichmentCache,
        savedPlaces,
      });

      if (primary) {
        candidates.push({
          id: stop.id,
          stop,
          title: stop.title,
          position: primary,
          dayIndex,
          dayNumber,
          dayDate: slot.date,
          stopNumber: String(index + 1),
          color,
          timeText: stop.start?.time ?? undefined,
          isArrival: false,
          imageUrl: stopImageUrl,
          poiSymbol: resolvePoiVisual(stop.location?.metadata?.category).symbol,
          savedPlaceId: matchedSaved?.id ?? stop.savedPlaceId ?? undefined,
          sourceLocation: stop.location,
        });
      }
      if (arrival && (!stop.end || stop.end.date === slot.date)) {
        candidates.push({
          id: `${stop.id}:arrival`,
          stop,
          title: `${stop.title} arrival`,
          position: arrival,
          dayIndex,
          dayNumber,
          dayDate: slot.date,
          stopNumber: `${index + 1}${primary ? "b" : ""}`,
          color,
          timeText: stop.end?.time ?? undefined,
          isArrival: true,
          poiSymbol: resolvePoiVisual(stop.arrivalLocation?.metadata?.category).symbol,
          sourceLocation: stop.arrivalLocation,
        });
      }
    }
  }

  if (
    selection &&
    selectedStop &&
    !candidates.some((c) => c.id === selectedStop.id || c.id === `${selectedStop.id}:arrival`)
  ) {
    const slot = days.find((day) => day.date === selectedStop.dayDate);
    const dayIndex = slot ? Math.max(0, days.indexOf(slot)) : 0;
    const dayNumber = slot?.dayNumber ?? dayIndex + 1;
    const number = (slot?.stops.indexOf(selectedStop) ?? 0) + 1;
    const matchedSaved = findMatchingSavedPlaceForStop(selectedStop, savedPlaces);
    const stopImageUrl = resolveStopImageUrl(selectedStop, {
      online,
      stopEnrichmentCache,
      savedPlaces,
    });
    candidates.push({
      id: selectedStop.id,
      stop: selectedStop,
      title: selectedStop.title,
      position: selection.point,
      dayIndex,
      dayNumber,
      dayDate: selectedStop.dayDate,
      stopNumber: String(number),
      color: dayColor(dayIndex),
      timeText: selectedStop.start?.time ?? undefined,
      isArrival: false,
      imageUrl: stopImageUrl,
      poiSymbol: resolvePoiVisual(selectedStop.location?.metadata?.category).symbol,
      savedPlaceId: matchedSaved?.id ?? selectedStop.savedPlaceId ?? undefined,
      sourceLocation: selectedStop.location,
    });
  }

  // Merge co-located occurrences of the same place into unified multi-visit pins.
  const groups: StopCandidate[][] = [];
  for (const candidate of candidates) {
    const existingGroup = groups.find((group) => isSamePhysicalPlace(group[0]!, candidate));
    if (existingGroup) {
      existingGroup.push(candidate);
    } else {
      groups.push([candidate]);
    }
  }

  const coveredSavedIds = new Set<string>();
  const list: MapPin[] = [];

  for (const group of groups) {
    const occurrences: MapPinOccurrence[] = group.map((item) => ({
      id: item.id,
      stopId: item.stop.id,
      title: item.title,
      dayIndex: item.dayIndex,
      dayNumber: item.dayNumber,
      dayDate: item.dayDate,
      stopNumber: item.stopNumber,
      label: formatOccurrenceLabel(item.dayNumber, item.stopNumber, comparing),
      color: item.color,
      timeText: item.timeText,
      isArrival: item.isArrival,
    }));

    const summary = summarizeGroupBadge(occurrences, comparing, selection?.stopId);
    const activeCandidate =
      group.find((item) => item.id === summary.primary.id) ?? group[0]!;
    const savedPlaceId = group.find((item) => item.savedPlaceId)?.savedPlaceId;
    if (savedPlaceId) {
      coveredSavedIds.add(savedPlaceId);
    }
    const imageUrl = group.find((item) => item.imageUrl)?.imageUrl;
    const poiSymbol = group.find((item) => item.poiSymbol)?.poiSymbol;
    const distinctDayColors = Array.from(new Set(occurrences.map((item) => item.color)));

    // Use the active occurrence's id so selection matching and existing pin-id lookups stay direct.
    list.push({
      id: summary.primary.id,
      title: activeCandidate.title,
      position: activeCandidate.position,
      label: summary.label,
      color: summary.primary.color,
      variant: "stop",
      poiSymbol,
      stopCategory: activeCandidate.stop.category,
      imageUrl,
      saved: Boolean(savedPlaceId),
      savedPlaceId,
      occurrences,
      dayColors: distinctDayColors,
      overflowCount: summary.overflowCount,
    });
  }

  // Surface trip saved places that are not already represented by a visible stop pin.
  for (const saved of savedPlaces) {
    if (coveredSavedIds.has(saved.id)) continue;
    // Avoid duplicating a saved place that is currently selected as `selectedSavedPlace` below.
    const isCurrentlySelected = selectedSavedPlace?.id === saved.id;
    const imageUrl = resolveSavedPlaceImageUrl(saved, {
      online,
      days,
      stopEnrichmentCache,
      savedEnrichmentCache,
    });
    list.push({
      id: `saved:${saved.id}`,
      title: saved.location.name,
      position: [saved.location.longitude, saved.location.latitude],
      label: "•",
      color: "#111111",
      variant: "poi",
      poiSymbol: resolvePoiVisual(saved.location.metadata?.category).symbol,
      imageUrl,
      saved: true,
      savedPlaceId: saved.id,
      cluster: !isCurrentlySelected,
      subtleSaved: !isCurrentlySelected,
    });
  }

  if (selectedPlace) {
    const selectedPinId = selectedSavedPlace ? `saved:${selectedSavedPlace.id}` : "place";
    const alreadyCovered = list.some(
      (item) =>
        item.id === selectedPinId ||
        (selectedSavedPlace && item.savedPlaceId === selectedSavedPlace.id),
    );
    if (!alreadyCovered) {
      list.push({
        id: selectedPinId,
        title: selectedPlace.name,
        position: [selectedPlace.longitude, selectedPlace.latitude],
        label: "•",
        color: "#111111",
        variant: "poi",
        poiSymbol: activePoiSymbol,
        imageUrl: online ? selectedPlace.metadata?.enrichment?.imageUrl : undefined,
        saved: Boolean(selectedSavedPlace),
        savedPlaceId: selectedSavedPlace?.id,
      });
    }
  }

  if (draftPoint) {
    list.push({
      id: "draft",
      title: "New pin",
      position: draftPoint,
      label: "+",
      color: "#333333",
    });
  }

  return list;
}
