import type { ItineraryStop, Location, PinnedLocation, SavedPlace, TripSnapshot } from "../api/types";
import type { TripDaySlot } from "./dates";
import { coordinates, type Coordinates, type MapBounds } from "./maps";

export interface SearchScopeArea {
  id: string;
  label: string;
  center: Coordinates;
  bounds: MapBounds;
  kind: "viewport" | "day-city" | "destination" | "trip-cluster";
}

export type ActiveSearchScope =
  | { mode: "area"; area: SearchScopeArea }
  | { mode: "anywhere" };

export interface ResolvedTripSearchScope {
  defaultArea: SearchScopeArea | null;
  cityOptions: SearchScopeArea[];
  hasAmbiguousCities: boolean;
  distantPinIds: Set<string>;
}

export interface SearchCandidateOption {
  location: PinnedLocation;
  savedId?: string;
}

const EARTH_RADIUS_KM = 6371;
const CLUSTER_RADIUS_KM = 120;
const LONG_DISTANCE_KM = 120;
const FLIGHT_LONG_DISTANCE_KM = 60;
const DISTANT_OUTLIER_KM = 250;
const DEDUPE_DISTANCE_KM = 0.12;

export function haversineKm(a: Coordinates, b: Coordinates): number {
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const dLat = toRad(b[1] - a[1]);
  const dLon = toRad(b[0] - a[0]);
  const lat1 = toRad(a[1]);
  const lat2 = toRad(b[1]);
  const h =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  return 2 * EARTH_RADIUS_KM * Math.atan2(Math.sqrt(h), Math.sqrt(Math.max(0, 1 - h)));
}

export function normalizeSearchText(raw?: string | null): string {
  if (!raw) return "";
  return raw
    .normalize("NFKD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, " ")
    .trim();
}

export function tokenizeSearchText(raw?: string | null): string[] {
  const norm = normalizeSearchText(raw);
  return norm ? norm.split(" ") : [];
}

export function boundsAroundPoint(
  center: Coordinates,
  halfLat = 0.25,
  halfLon = 0.35,
): MapBounds {
  const [lng, lat] = center;
  const cosLat = Math.max(0.25, Math.cos((lat * Math.PI) / 180));
  const scaledHalfLon = Math.min(halfLon / cosLat, 2.0);
  const clampedHalfLat = Math.min(halfLat, 2.0);
  const south = Math.max(-89.5, lat - clampedHalfLat);
  const north = Math.min(89.5, lat + clampedHalfLat);
  const west = Math.max(-179.9, lng - scaledHalfLon);
  const east = Math.min(179.9, lng + scaledHalfLon);
  return {
    west: Number(west.toFixed(4)),
    south: Number(south.toFixed(4)),
    east: Number(east.toFixed(4)),
    north: Number(north.toFixed(4)),
  };
}

export function clampBoundsForSearch(bounds: MapBounds): MapBounds {
  const centerLat = (bounds.south + bounds.north) / 2;
  const rawLonSpan = bounds.east >= bounds.west ? bounds.east - bounds.west : bounds.east + 360 - bounds.west;
  const centerLng = bounds.east >= bounds.west
    ? (bounds.west + bounds.east) / 2
    : (((bounds.west + rawLonSpan / 2 + 180) % 360) + 360) % 360 - 180;
  const latSpan = Math.min(Math.max(bounds.north - bounds.south, 0.04), 4.5);
  const lonSpan = Math.min(Math.max(rawLonSpan, 0.04), 4.5);
  const south = Math.max(-89.5, centerLat - latSpan / 2);
  const north = Math.min(89.5, centerLat + latSpan / 2);
  const west = Math.max(-179.9, centerLng - lonSpan / 2);
  const east = Math.min(179.9, centerLng + lonSpan / 2);
  return {
    west: Number(west.toFixed(4)),
    south: Number(south.toFixed(4)),
    east: Number(east.toFixed(4)),
    north: Number(north.toFixed(4)),
  };
}

export function boundsCenter(bounds: MapBounds): Coordinates {
  return [
    Number(((bounds.west + bounds.east) / 2).toFixed(5)),
    Number(((bounds.south + bounds.north) / 2).toFixed(5)),
  ];
}

export function boundsFromPoints(points: Coordinates[]): MapBounds {
  if (points.length === 0) return boundsAroundPoint([0, 0]);
  if (points.length === 1) return boundsAroundPoint(points[0]!);
  let south = 90;
  let north = -90;
  let west = 180;
  let east = -180;
  for (const [lng, lat] of points) {
    south = Math.min(south, lat);
    north = Math.max(north, lat);
    west = Math.min(west, lng);
    east = Math.max(east, lng);
  }
  const latPad = Math.max(0.12, (north - south) * 0.25);
  const lonPad = Math.max(0.16, (east - west) * 0.25);
  return clampBoundsForSearch({
    west: west - lonPad,
    south: south - latPad,
    east: east + lonPad,
    north: north + latPad,
  });
}

export function viewportToScopeArea(bounds: MapBounds, label = "This map area"): SearchScopeArea {
  const clamped = clampBoundsForSearch(bounds);
  return {
    id: `viewport:${clamped.west},${clamped.south},${clamped.east},${clamped.north}`,
    label,
    center: boundsCenter(clamped),
    bounds: clamped,
    kind: "viewport",
  };
}

interface Anchor {
  point: Coordinates;
  label?: string;
  weight: number;
  kind: "stay" | "visit" | "arrival" | "saved" | "destination";
  order: number;
}

interface AnchorCluster {
  anchors: Anchor[];
  center: Coordinates;
  totalWeight: number;
  maxOrder: number;
}

function isLongDistanceTransport(stop: ItineraryStop): boolean {
  if (stop.category !== "flight" && stop.category !== "transit") return false;
  const dep = coordinates(stop.location);
  const arr = coordinates(stop.arrivalLocation);
  if (!dep || !arr) return false;
  const threshold = stop.category === "flight" ? FLIGHT_LONG_DISTANCE_KM : LONG_DISTANCE_KM;
  return haversineKm(dep, arr) > threshold;
}

const STREET_HINT_REGEX =
  /\b(st|street|ave|avenue|rd|road|blvd|boulevard|dr|drive|ln|lane|pl|place|sq|square|rua|av|avenida|rynek|ul|ulica|platz|str|strasse|via|calle|rue)\b/i;

function extractCityFromLocation(location?: Location | null): string | undefined {
  if (!location) return undefined;
  const address = location.address?.trim();
  if (!address) return undefined;
  const parts = address
    .split(",")
    .map((part) => part.trim())
    .filter((part) => part.length > 0);
  if (parts.length >= 3) {
    // e.g. "20 W 34th St, New York, NY 10118, USA" or "Rua de Belem 84, Lisbon, Portugal"
    for (let i = parts.length - 2; i >= 1; i -= 1) {
      const segment = parts[i]!.replace(/\b\d{4,6}(-\d{4})?\b/g, "").trim();
      // Skip 2-letter US state codes like "NY" when a city precedes them
      if (/^[A-Z]{2}$/.test(segment) && i > 1) continue;
      if (segment.length >= 2 && /\p{L}/u.test(segment)) return segment;
    }
  }
  if (parts.length === 2) {
    const first = parts[0]!.replace(/\b\d{4,6}(-\d{4})?\b/g, "").trim();
    const second = parts[1]!.replace(/\b\d{4,6}(-\d{4})?\b/g, "").trim();
    // A house number after the street is not a city (Rua das Carmelitas, 144).
    if (/^\d+[a-z]?(?:[-/]\d+[a-z]?)?$/i.test(parts[1]!)) return undefined;
    if (/\d/.test(parts[0]!) || STREET_HINT_REGEX.test(first)) {
      if (second.length >= 2) return second;
    }
    if (first.length >= 2 && !/\d/.test(first)) return first;
    if (second.length >= 2) return second;
  }
  return undefined;
}

function clusterAnchors(anchors: Anchor[]): AnchorCluster[] {
  const clusters: AnchorCluster[] = [];
  for (const anchor of anchors) {
    let best: AnchorCluster | undefined;
    let bestDist = Infinity;
    for (const cluster of clusters) {
      const dist = haversineKm(anchor.point, cluster.center);
      if (dist <= CLUSTER_RADIUS_KM && dist < bestDist) {
        best = cluster;
        bestDist = dist;
      }
    }
    if (best) {
      best.anchors.push(anchor);
      const nextWeight = best.totalWeight + anchor.weight;
      best.center = [
        (best.center[0] * best.totalWeight + anchor.point[0] * anchor.weight) / nextWeight,
        (best.center[1] * best.totalWeight + anchor.point[1] * anchor.weight) / nextWeight,
      ];
      best.totalWeight = nextWeight;
      best.maxOrder = Math.max(best.maxOrder, anchor.order);
    } else {
      clusters.push({
        anchors: [anchor],
        center: anchor.point,
        totalWeight: anchor.weight,
        maxOrder: anchor.order,
      });
    }
  }
  return clusters;
}

function labelForCluster(
  cluster: AnchorCluster,
  kind: SearchScopeArea["kind"],
  destination?: Location | null,
  destinationCoords?: Coordinates | null,
): string {
  if (destination?.name && destinationCoords && haversineKm(cluster.center, destinationCoords) <= CLUSTER_RADIUS_KM) {
    return destination.name;
  }
  const byKind = [...cluster.anchors].sort((a, b) => b.weight - a.weight);
  for (const anchor of byKind) {
    if (anchor.label) return anchor.label;
  }
  return kind === "day-city" ? "Day area" : "Trip area";
}

function clusterToArea(
  cluster: AnchorCluster,
  kind: SearchScopeArea["kind"],
  destination?: Location | null,
  destinationCoords?: Coordinates | null,
): SearchScopeArea {
  const label = labelForCluster(cluster, kind, destination, destinationCoords);
  const center: Coordinates = [
    Number(cluster.center[0].toFixed(5)),
    Number(cluster.center[1].toFixed(5)),
  ];
  return {
    id: `${kind}:${normalizeSearchText(label) || center.join(",")}`,
    label,
    center,
    bounds: boundsFromPoints(cluster.anchors.map((a) => a.point)),
    kind,
  };
}

function collectTripWideNonTransportAnchors(
  days: TripDaySlot[],
  savedPlaces: SavedPlace[],
): Anchor[] {
  const anchors: Anchor[] = [];
  let order = 0;
  for (const day of days) {
    for (const stop of day.stops) {
      order += 1;
      if (stop.category === "flight" || stop.category === "transit") continue;
      const pt = coordinates(stop.location);
      if (pt) {
        anchors.push({
          point: pt,
          label: extractCityFromLocation(stop.location),
          weight: stop.category === "lodging" ? 3 : 2,
          kind: stop.category === "lodging" ? "stay" : "visit",
          order,
        });
      }
    }
  }
  for (const saved of savedPlaces) {
    order += 1;
    const pt = coordinates(saved.location);
    if (pt) {
      anchors.push({
        point: pt,
        label: extractCityFromLocation(saved.location),
        weight: 1,
        kind: "saved",
        order,
      });
    }
  }
  return anchors;
}

function isOutlierTransportEndpoint(
  endpoint: Coordinates,
  otherEndpoint: Coordinates,
  referenceCenter: Coordinates | null,
  isDeparture: boolean,
): boolean {
  if (referenceCenter) {
    const endpointDist = haversineKm(endpoint, referenceCenter);
    const otherDist = haversineKm(otherEndpoint, referenceCenter);
    if (endpointDist > DISTANT_OUTLIER_KM && otherDist <= DISTANT_OUTLIER_KM) {
      return true;
    }
    if (endpointDist > DISTANT_OUTLIER_KM && endpointDist > otherDist * 2.5) {
      return true;
    }
    return false;
  }
  // No destination and no other trip stops: departure of a long-distance flight is the outlier, arrival is local.
  return isDeparture;
}

export function resolveTripSearchScope(
  snapshot: TripSnapshot,
  days: TripDaySlot[],
  selectedDay?: string | null,
): ResolvedTripSearchScope {
  const destination = snapshot.trip.destination ?? null;
  const destinationCoords = coordinates(destination);
  const savedPlaces = snapshot.savedPlaces ?? [];

  const nonTransportTripAnchors = collectTripWideNonTransportAnchors(days, savedPlaces);
  const tripClusters = clusterAnchors(nonTransportTripAnchors).sort((a, b) => b.totalWeight - a.totalWeight);
  const primaryTripReference = destinationCoords ?? tripClusters[0]?.center ?? null;

  const activeDaySlot =
    selectedDay && selectedDay !== "all" ? days.find((d) => d.date === selectedDay) : undefined;

  // Build active-day local anchors (visits, stays checking in or staying tonight, local arrivals).
  const activeDayVisitAnchors: Anchor[] = [];
  const activeDayArrivalAnchors: Anchor[] = [];
  if (activeDaySlot) {
    let order = 0;
    // Overnight stays continuing through activeDaySlot.date
    for (const day of days) {
      for (const stop of day.stops) {
        if (stop.category !== "lodging" || stop.dayDate === activeDaySlot.date) continue;
        const startDate = stop.start?.date || stop.dayDate;
        const endDate = stop.end?.date;
        if (endDate && activeDaySlot.date > startDate && activeDaySlot.date <= endDate) {
          const pt = coordinates(stop.location);
          if (pt) {
            order += 1;
            activeDayVisitAnchors.push({
              point: pt,
              label: extractCityFromLocation(stop.location),
              weight: 3,
              kind: "stay",
              order,
            });
          }
        }
      }
    }
    // Cross-day transport arrivals landing on activeDaySlot.date
    for (const day of days) {
      for (const stop of day.stops) {
        if (stop.dayDate === activeDaySlot.date) continue;
        if (stop.end?.date !== activeDaySlot.date) continue;
        const arrPt = coordinates(stop.arrivalLocation);
        if (!arrPt) continue;
        const depPt = coordinates(stop.location);
        if (
          depPt &&
          isLongDistanceTransport(stop) &&
          isOutlierTransportEndpoint(arrPt, depPt, primaryTripReference, false)
        ) {
          continue;
        }
        order += 1;
        activeDayArrivalAnchors.push({
          point: arrPt,
          label: extractCityFromLocation(stop.arrivalLocation),
          weight: 2,
          kind: "arrival",
          order,
        });
      }
    }
    // Stops scheduled on activeDaySlot.date
    for (const stop of activeDaySlot.stops) {
      order += 1;
      const isTransport = stop.category === "flight" || stop.category === "transit";
      const depPt = coordinates(stop.location);
      const arrPt = coordinates(stop.arrivalLocation);
      if (isTransport && depPt && arrPt && isLongDistanceTransport(stop)) {
        const depOutlier = isOutlierTransportEndpoint(depPt, arrPt, primaryTripReference, true);
        const arrOutlier = isOutlierTransportEndpoint(arrPt, depPt, primaryTripReference, false);
        if (!arrOutlier && (!stop.end || stop.end.date === activeDaySlot.date)) {
          activeDayArrivalAnchors.push({
            point: arrPt,
            label: extractCityFromLocation(stop.arrivalLocation),
            weight: 2,
            kind: "arrival",
            order,
          });
        }
        if (!depOutlier && arrOutlier) {
          // Return flight leaving the trip city (e.g. JFK -> LIS): traveler is in JFK on departure day!
          activeDayArrivalAnchors.push({
            point: depPt,
            label: extractCityFromLocation(stop.location),
            weight: 2,
            kind: "arrival",
            order,
          });
        }
      } else if (isTransport) {
        // Short-distance local transit or single-endpoint transit
        const pt = arrPt ?? depPt;
        if (pt) {
          activeDayArrivalAnchors.push({
            point: pt,
            label: extractCityFromLocation(arrPt ? stop.arrivalLocation : stop.location),
            weight: 1,
            kind: "arrival",
            order,
          });
        }
      } else {
        if (depPt) {
          activeDayVisitAnchors.push({
            point: depPt,
            label: extractCityFromLocation(stop.location),
            weight: stop.category === "lodging" ? 3 : 2,
            kind: stop.category === "lodging" ? "stay" : "visit",
            order,
          });
        }
      }
    }
  }

  const destinationArea: SearchScopeArea | null =
    destination && destinationCoords
      ? {
          id: `destination:${normalizeSearchText(destination.name) || destinationCoords.join(",")}`,
          label: destination.name,
          center: destinationCoords,
          bounds: boundsAroundPoint(destinationCoords),
          kind: "destination",
        }
      : null;

  let defaultArea: SearchScopeArea | null = null;
  const cityOptions: SearchScopeArea[] = [];
  let hasAmbiguousCities = false;

  const addOptionUnique = (area: SearchScopeArea) => {
    const exists = cityOptions.some(
      (item) =>
        normalizeSearchText(item.label) === normalizeSearchText(area.label) &&
        haversineKm(item.center, area.center) <= CLUSTER_RADIUS_KM,
    );
    if (!exists) cityOptions.push(area);
  };

  if (activeDayVisitAnchors.length > 0) {
    const dayClusters = clusterAnchors([...activeDayVisitAnchors, ...activeDayArrivalAnchors]);
    const sorted = [...dayClusters].sort((a, b) => {
      if (b.totalWeight !== a.totalWeight) return b.totalWeight - a.totalWeight;
      return b.maxOrder - a.maxOrder;
    });
    const areas = sorted.map((cluster) =>
      clusterToArea(cluster, "day-city", destination, destinationCoords),
    );
    areas.forEach(addOptionUnique);
    defaultArea = areas[0] ?? destinationArea;
    hasAmbiguousCities = areas.length > 1;
    if (destinationArea) addOptionUnique(destinationArea);
  } else if (activeDayArrivalAnchors.length > 0) {
    const arrivalClusters = clusterAnchors(activeDayArrivalAnchors).sort(
      (a, b) => b.totalWeight - a.totalWeight || b.maxOrder - a.maxOrder,
    );
    const primaryArrival = arrivalClusters[0]!;
    if (
      destinationArea &&
      destinationCoords &&
      haversineKm(primaryArrival.center, destinationCoords) <= CLUSTER_RADIUS_KM
    ) {
      // Day only has an airport arrival inside the trip destination's metro (e.g. LIS -> JFK on a New York trip).
      // Prefer the trip destination coordinates/label (New York center) over the outlying airport.
      defaultArea = destinationArea;
      addOptionUnique(destinationArea);
    } else {
      const areas = arrivalClusters.map((cluster) =>
        clusterToArea(cluster, "day-city", destination, destinationCoords),
      );
      areas.forEach(addOptionUnique);
      defaultArea = areas[0] ?? destinationArea;
      hasAmbiguousCities = areas.length > 1;
      if (destinationArea) addOptionUnique(destinationArea);
    }
  } else if (destinationArea) {
    defaultArea = destinationArea;
    addOptionUnique(destinationArea);
    // Also include other distinct trip city clusters as selectable options when viewing All days
    for (const cluster of tripClusters) {
      if (destinationCoords && haversineKm(cluster.center, destinationCoords) <= CLUSTER_RADIUS_KM) {
        continue;
      }
      addOptionUnique(clusterToArea(cluster, "trip-cluster", destination, destinationCoords));
    }
  } else if (tripClusters.length > 0) {
    const areas = tripClusters.map((cluster) =>
      clusterToArea(cluster, "trip-cluster", destination, destinationCoords),
    );
    areas.forEach(addOptionUnique);
    defaultArea = areas[0] ?? null;
    hasAmbiguousCities = areas.length > 1;
  } else {
    // Fallback: trip has ONLY long-distance flights and no destination -> use arrival cluster if any
    const flightArrivals: Anchor[] = [];
    let order = 0;
    for (const day of days) {
      for (const stop of day.stops) {
        const arrPt = coordinates(stop.arrivalLocation);
        if (arrPt) {
          order += 1;
          flightArrivals.push({
            point: arrPt,
            label: extractCityFromLocation(stop.arrivalLocation),
            weight: 1,
            kind: "arrival",
            order,
          });
        }
      }
    }
    if (flightArrivals.length > 0) {
      const areas = clusterAnchors(flightArrivals).map((cluster) =>
        clusterToArea(cluster, "trip-cluster", destination, destinationCoords),
      );
      areas.forEach(addOptionUnique);
      defaultArea = areas[0] ?? null;
    }
  }

  // Compute distant pin IDs to exclude from default camera fit.
  const localFocusReference = defaultArea?.center ?? primaryTripReference;
  const distantPinIds = new Set<string>();
  const shownDays = activeDaySlot ? [activeDaySlot] : days;
  for (const day of shownDays) {
    for (const stop of day.stops) {
      if (!isLongDistanceTransport(stop)) continue;
      const depPt = coordinates(stop.location);
      const arrPt = coordinates(stop.arrivalLocation);
      if (!depPt || !arrPt) continue;
      if (isOutlierTransportEndpoint(depPt, arrPt, localFocusReference, true)) {
        distantPinIds.add(stop.id);
      }
      if (isOutlierTransportEndpoint(arrPt, depPt, localFocusReference, false)) {
        distantPinIds.add(`${stop.id}:arrival`);
      }
    }
  }

  return {
    defaultArea,
    cityOptions,
    hasAmbiguousCities,
    distantPinIds,
  };
}

export function resolveCameraFitPins<T extends { id: string; position: Coordinates }>(
  pins: T[],
  distantPinIds: Set<string>,
): { defaultFitPins: T[]; hasDistantEndpoints: boolean } {
  if (pins.length === 0 || distantPinIds.size === 0) {
    return { defaultFitPins: pins, hasDistantEndpoints: false };
  }
  const localPins = pins.filter((pin) => !distantPinIds.has(pin.id));
  if (localPins.length === 0 || localPins.length === pins.length) {
    return { defaultFitPins: pins, hasDistantEndpoints: false };
  }
  return { defaultFitPins: localPins, hasDistantEndpoints: true };
}

function savedPlaceMatchScore(saved: SavedPlace, query: string): number {
  const queryNorm = normalizeSearchText(query);
  if (!queryNorm) return 1;
  const queryTokens = tokenizeSearchText(query);
  const nameNorm = normalizeSearchText(saved.location.name);
  const addressNorm = normalizeSearchText(saved.location.address);
  const combinedNorm = [nameNorm, addressNorm].filter(Boolean).join(" ");
  const nameTokens = nameNorm ? nameNorm.split(" ") : [];
  const combinedTokens = combinedNorm ? combinedNorm.split(" ") : [];

  if (nameNorm === queryNorm) return 100;
  if (nameNorm.startsWith(queryNorm)) return 90;
  if (queryTokens.every((qt) => nameTokens.some((nt) => nt.startsWith(qt)))) return 80;
  if (queryTokens.every((qt) => nameNorm.includes(qt))) return 70;
  if (queryTokens.every((qt) => combinedTokens.some((ct) => ct.startsWith(qt)))) return 55;
  if (queryTokens.every((qt) => combinedNorm.includes(qt))) return 45;
  return 0;
}

function isSamePlace(a: PinnedLocation, b: PinnedLocation): boolean {
  const aId = a.metadata?.sourceId?.trim();
  const bId = b.metadata?.sourceId?.trim();
  if (aId && bId && aId === bId && (a.metadata?.source ?? "") === (b.metadata?.source ?? "")) {
    return true;
  }
  const aName = normalizeSearchText(a.name);
  const bName = normalizeSearchText(b.name);
  if (!aName || aName !== bName) return false;
  return haversineKm([a.longitude, a.latitude], [b.longitude, b.latitude]) <= DEDUPE_DISTANCE_KM;
}

export function mergeSavedAndProviderResults(
  savedPlaces: SavedPlace[],
  providerResults: PinnedLocation[],
  query: string,
  scopeCenter?: Coordinates | null,
): SearchCandidateOption[] {
  const matchedSaved = savedPlaces
    .map((item) => ({
      item,
      score: savedPlaceMatchScore(item, query),
      dist: scopeCenter
        ? haversineKm(scopeCenter, [item.location.longitude, item.location.latitude])
        : 0,
    }))
    .filter(({ score }) => score > 0)
    .sort((a, b) => {
      if (b.score !== a.score) return b.score - a.score;
      return a.dist - b.dist;
    })
    .map(({ item }): SearchCandidateOption => ({
      location: item.location,
      savedId: item.id,
    }));

  const merged: SearchCandidateOption[] = [...matchedSaved];

  for (const candidate of providerResults) {
    const existingIndex = merged.findIndex((entry) => isSamePlace(entry.location, candidate));
    if (existingIndex >= 0) {
      const existing = merged[existingIndex]!;
      // Keep savedId and saved name, enrich missing address/metadata from provider if needed.
      if (!existing.location.address && candidate.address) {
        merged[existingIndex] = {
          ...existing,
          location: {
            ...existing.location,
            address: candidate.address,
            metadata: existing.location.metadata ?? candidate.metadata,
          },
        };
      }
      continue;
    }
    merged.push({ location: candidate });
  }

  return merged;
}
