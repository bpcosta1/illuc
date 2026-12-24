import type { PinnedLocation } from "../api/types";
import type { Category } from "./mapAppearance";
import type { Coordinates } from "./maps";
import { symbols, type SymbolName } from "./poiIcons";

export interface PoiVisual {
  symbol?: SymbolName;
  group?: Category;
}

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

const SYMBOL_MATCHERS: readonly [SymbolName, readonly string[]][] = [
  ["plane", ["airport", "aerodrome", "helipad", "airfield"]],
  ["bus", ["bus_station", "bus_stop", "bus", "coach"]],
  [
    "rail",
    [
      "railway",
      "halt",
      "train_station",
      "station",
      "subway",
      "tram_stop",
      "tram",
      "light_rail",
      "monorail",
      "ferry_terminal",
      "ferry",
      "transit",
      "platform",
    ],
  ],
  ["coffee", ["cafe", "coffee", "bakery", "ice_cream", "pastry", "tea"]],
  [
    "food",
    ["restaurant", "fast_food", "food_court", "food", "bar", "pub", "biergarten", "bistro", "dining"],
  ],
  ["books", ["books", "bookshop", "bookstore", "library"]],
  [
    "shop",
    [
      "shop",
      "grocery",
      "supermarket",
      "mall",
      "marketplace",
      "department_store",
      "clothing_store",
      "clothing",
      "convenience",
      "chemist",
      "pharmacy",
      "retail",
      "shopping",
      "store",
      "boutique",
      "kiosk",
    ],
  ],
  [
    "bed",
    ["lodging", "hotel", "hostel", "motel", "guest_house", "guesthouse", "camp_site", "resort", "inn"],
  ],
  ["tower", ["castle", "monument", "tower", "palace", "fort", "citadel", "ruins"]],
  [
    "church",
    ["place_of_worship", "church", "cathedral", "chapel", "mosque", "synagogue", "temple", "basilica"],
  ],
  [
    "museum",
    ["science_museum", "museum", "art_gallery", "gallery", "theatre", "theater", "cinema", "arts_centre", "opera"],
  ],
  [
    "camera",
    ["attraction", "viewpoint", "theme_park", "zoo", "historic", "aquarium", "sight", "sights", "landmark", "memorial"],
  ],
  [
    "tree",
    ["park", "garden", "nature_reserve", "beach", "picnic_site", "forest", "wood", "mountain_peak", "mountain", "nature", "botanical"],
  ],
];

function normalizeCategoryToken(raw?: string | null): string | undefined {
  const value = nonEmptyString(raw);
  if (!value) return undefined;
  return value.toLowerCase().replace(/[\s-]+/g, "_").replace(/_+/g, "_");
}

function matchSymbolToken(raw?: string | null): SymbolName | undefined {
  const token = normalizeCategoryToken(raw);
  if (!token) return undefined;
  for (const [symbol, values] of SYMBOL_MATCHERS) {
    if (values.includes(token)) return symbol;
  }
  const parts = token.split("_");
  for (const [symbol, values] of SYMBOL_MATCHERS) {
    if (values.some((candidate) => !candidate.includes("_") && parts.includes(candidate))) {
      return symbol;
    }
  }
  return undefined;
}

export function resolvePoiVisual(
  category?: string | null,
  fallbackClass?: string | null,
  sourceLayer?: string | null,
): PoiVisual {
  const symbol =
    matchSymbolToken(category) ??
    matchSymbolToken(fallbackClass) ??
    (sourceLayer === "aerodrome_label"
      ? "plane"
      : sourceLayer === "park" || sourceLayer === "mountain_peak"
        ? "tree"
        : undefined);
  if (symbol) {
    return { symbol, group: symbols[symbol].category };
  }
  const normalized = normalizeCategoryToken(category);
  if (normalized === "sights") return { symbol: "camera", group: "Sights" };
  if (normalized === "shops") return { symbol: "shop", group: "Shops" };
  if (normalized === "hotels") return { symbol: "bed", group: "Hotels" };
  return {};
}

export function extractMapPoiVisual(features: readonly RenderedMapFeature[]): PoiVisual {
  for (const feature of features) {
    if (!isPoiLayer(feature)) continue;
    if (!extractPoiName(feature.properties)) continue;
    const subclass = nonEmptyString(feature.properties?.subclass);
    const featureClass = nonEmptyString(feature.properties?.class);
    return resolvePoiVisual(
      subclass ?? featureClass,
      featureClass,
      feature.layer?.id === "airport" ? "aerodrome_label" : feature.sourceLayer,
    );
  }
  return {};
}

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
