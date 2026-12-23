import type { PinnedLocation } from "../api/types";
import type { Coordinates } from "./maps";

export interface RenderedMapFeature {
  layer?: { id?: string };
  sourceLayer?: string;
  properties?: Record<string, unknown> | null;
  geometry?: { type?: string; coordinates?: unknown } | null;
}

export const DEFAULT_BASEMAP_ATTRIBUTION = [
  "OpenFreeMap",
  "© OpenMapTiles",
  "© OpenStreetMap contributors",
];

const POI_SOURCE_LAYERS = new Set(["poi", "aerodrome_label", "mountain_peak", "park"]);

const NAME_PROPERTY_KEYS = ["name_en", "name:latin", "name", "name:en"] as const;

const CATEGORY_OVERRIDES: Record<string, string> = {
  aerodrome: "Airport",
};

const SOURCE_LAYER_DEFAULT_CATEGORIES: Record<string, string> = {
  aerodrome_label: "Airport",
  mountain_peak: "Mountain peak",
  park: "Park",
};

function wrapLongitude(lng: number): number {
  return (((lng + 180) % 360) + 360) % 360 - 180;
}

function normalizeCoordinate(value: number): number {
  return Number(value.toFixed(7));
}

function nonEmptyString(value: unknown): string | undefined {
  if (typeof value !== "string") return undefined;
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
}

function extractPoiName(properties?: Record<string, unknown> | null): string | undefined {
  if (!properties) return undefined;
  for (const key of NAME_PROPERTY_KEYS) {
    const value = nonEmptyString(properties[key]);
    if (value) return value;
  }
  return undefined;
}

export function formatPoiCategory(raw?: string | null): string | undefined {
  const value = nonEmptyString(raw);
  if (!value) return undefined;
  const normalized = value.toLowerCase();
  if (CATEGORY_OVERRIDES[normalized]) return CATEGORY_OVERRIDES[normalized];
  const spaced = normalized.replace(/_+/g, " ").replace(/\s+/g, " ").trim();
  if (!spaced) return undefined;
  return spaced.charAt(0).toUpperCase() + spaced.slice(1);
}

function extractFeaturePoint(feature: RenderedMapFeature): Coordinates | null {
  const geometry = feature.geometry;
  if (!geometry || geometry.type !== "Point" || !Array.isArray(geometry.coordinates)) {
    return null;
  }
  const [lng, lat] = geometry.coordinates;
  if (
    typeof lng !== "number" ||
    typeof lat !== "number" ||
    !Number.isFinite(lng) ||
    !Number.isFinite(lat) ||
    Math.abs(lat) > 90
  ) {
    return null;
  }
  return [normalizeCoordinate(wrapLongitude(lng)), normalizeCoordinate(lat)];
}

function isPoiLayer(feature: RenderedMapFeature): boolean {
  const layerId = feature.layer?.id ?? "";
  if (layerId.startsWith("illuc-")) return false;
  if (feature.sourceLayer && POI_SOURCE_LAYERS.has(feature.sourceLayer)) return true;
  if (layerId.startsWith("poi") || layerId === "airport") return true;
  return false;
}

export function extractMapPoi(
  features: readonly RenderedMapFeature[],
  clickPoint: Coordinates,
  basemapAttribution?: readonly string[],
): PinnedLocation | null {
  for (const feature of features) {
    if (!isPoiLayer(feature)) continue;
    const name = extractPoiName(feature.properties);
    if (!name) continue;

    const point = extractFeaturePoint(feature) ?? [
      normalizeCoordinate(wrapLongitude(clickPoint[0])),
      normalizeCoordinate(clickPoint[1]),
    ];

    const rawCategory =
      nonEmptyString(feature.properties?.subclass) ??
      nonEmptyString(feature.properties?.class);
    const category =
      formatPoiCategory(rawCategory) ??
      (feature.layer?.id === "airport"
        ? "Airport"
        : feature.sourceLayer
          ? SOURCE_LAYER_DEFAULT_CATEGORIES[feature.sourceLayer]
          : undefined);

    const attribution =
      basemapAttribution && basemapAttribution.length > 0
        ? [...basemapAttribution]
        : [...DEFAULT_BASEMAP_ATTRIBUTION];

    return {
      name,
      longitude: point[0],
      latitude: point[1],
      metadata: {
        ...(category ? { category } : {}),
        source: "openfreemap",
        attribution,
      },
    };
  }
  return null;
}
