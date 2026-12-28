import landmarks from "../../../assets/ui/map-landmarks.json";
import catalog from "../../../assets/ui/map-appearance.json";
import type {
  ExpressionSpecification,
  FillExtrusionLayerSpecification,
  GeoJSONSourceSpecification,
  ProjectionSpecification,
  StyleSpecification,
  SymbolLayerSpecification,
} from "maplibre-gl";
import { isDarkMap, type BaseMap, type MapAppearance } from "./mapAppearance";
import { labelColor, symbols, type SymbolName } from "./poiIcons";

export const globeTransitionStartZoom = 3.5;
export const globeTransitionEndZoom = 5.5;
export const pitchFlattenStartZoom = 8.5;
export const pitchFlattenEndZoom = 4.5;

export const adaptiveGlobeProjection: ProjectionSpecification = {
  type: [
    "interpolate",
    ["linear"],
    ["zoom"],
    globeTransitionStartZoom,
    "vertical-perspective",
    globeTransitionEndZoom,
    "mercator",
  ],
};

export function withAdaptiveGlobe(style: StyleSpecification): StyleSpecification {
  return style.projection ? style : { ...style, projection: adaptiveGlobeProjection };
}

/**
 * Computes a viewport-aware minimum zoom so the full 3D globe fits comfortably
 * on phones and desktops without shrinking to a tiny dot.
 */
export function computeGlobeMinZoom(size: { clientWidth: number; clientHeight: number } | null): number {
  if (!size) return 1;
  const width = Math.max(size.clientWidth, 1);
  const height = Math.max(size.clientHeight, 1);
  const shortest = Math.min(width, height);
  const globeZoom = Math.log2(shortest / 420);
  return Math.max(0.6, Math.min(1.6, Math.round(globeZoom * 20) / 20));
}

/**
 * Smoothly tapers the allowed camera pitch to 0 as the user zooms out from
 * regional views into the globe so 3D tilt never exposes Mercator horizon voids.
 */
export function maxPitchForZoom(zoom: number, maxPitch = 65): number {
  if (zoom >= pitchFlattenStartZoom) return maxPitch;
  if (zoom <= pitchFlattenEndZoom) return 0;
  const t = (zoom - pitchFlattenEndZoom) / (pitchFlattenStartZoom - pitchFlattenEndZoom);
  return Math.round(maxPitch * t * 10) / 10;
}

/**
 * Returns true when a point lies on the camera-facing hemisphere of the globe
 * (with a small margin for padded/off-center viewports).
 */
export function isOnVisibleHemisphere(
  center: readonly [number, number],
  point: readonly [number, number],
): boolean {
  const toRad = Math.PI / 180;
  const lat1 = center[1] * toRad;
  const lat2 = point[1] * toRad;
  const deltaLng = (point[0] - center[0]) * toRad;
  const cosAngle = Math.sin(lat1) * Math.sin(lat2) + Math.cos(lat1) * Math.cos(lat2) * Math.cos(deltaLng);
  return cosAngle >= -0.05;
}

type Palette = [ground: string, building: string, water: string, park: string, street: string, major: string, edge: string, label: string];
const palettes = catalog.palettes as Record<BaseMap, Palette>;

interface BuildingTheme {
  low: string;
  mid: string;
  tall: string;
  roofLow: string;
  roofTall: string;
  opacity: number;
  sky: string;
}

const buildingThemes: Record<BaseMap, BuildingTheme> = {
  Porcelain: { low: "#e4e4e1", mid: "#d7dadf", tall: "#b8c6d4", roofLow: "#efefec", roofTall: "#dce4ec", opacity: 0.88, sky: "#e7eef3" },
  Coast:     { low: "#eae5db", mid: "#dcdbe0", tall: "#b6c7d6", roofLow: "#f5f1e8", roofTall: "#dce6ee", opacity: 0.88, sky: "#d8ecf6" },
  Parchment: { low: "#edd8bd", mid: "#e3caa9", tall: "#d5b794", roofLow: "#f6e7d2", roofTall: "#ead7be", opacity: 0.88, sky: "#f2e4cc" },
  Lagoon:    { low: "#cfe1da", mid: "#bed6ce", tall: "#9fc2bd", roofLow: "#e1eee9", roofTall: "#c9e0dc", opacity: 0.78, sky: "#d0e6df" },
  Midnight:  { low: "#2b3850", mid: "#354766", tall: "#49618a", roofLow: "#364663", roofTall: "#5c77a6", opacity: 0.9,  sky: "#0c1424" },
  Graphite:  { low: "#363635", mid: "#444442", tall: "#595b5d", roofLow: "#434341", roofTall: "#6d7073", opacity: 0.9,  sky: "#151515" },
};

const classes: Record<SymbolName, string[]> = catalog.classes;

// Prefer the specific subtype (e.g. books) over a generic class (shop).
function matchKind(property: string, fallback: string | ExpressionSpecification): ExpressionSpecification {
  const { tower, ...rest } = classes;
  const cases = Object.entries(rest).flatMap(([name, values]) => [values, name]);
  return ["match", ["get", property], tower, "tower", ...cases, fallback];
}

const kind = matchKind("subclass", matchKind("class", ""));
const names: ExpressionSpecification = ["coalesce", ["get", "name_en"], ["get", "name:latin"], ["get", "name"], ["get", "name:en"], ""];

function placeLayer(settings: MapAppearance, stage?: typeof landmarks.poiStages[number]): SymbolLayerSpecification | undefined {
  const { density, categories, labels } = settings;
  const airport = !stage;
  const enabled = Object.entries(symbols).filter(([id, symbol]) =>
    categories.includes(symbol.category) && (!stage || stage.symbols.some(symbol => symbol === id) ||
      (stage.id === "poi-hubs" && (id === "rail" || id === "bus"))));
  if (!enabled.length) return undefined;
  const colorCases = enabled.flatMap(([id, symbol]) => [id, labelColor(symbol.category, settings)]);
  const padding = { Quiet: 40, Balanced: 20, Detailed: 7 }[density];
  return {
    id: stage?.id ?? "airport",
    source: "openmaptiles",
    "source-layer": airport ? "aerodrome_label" : "poi",
    type: "symbol",
    minzoom: stage ? stage.zoom + (density === "Quiet" ? 1 : density === "Detailed" && stage.zoom > 13 ? -1 : 0) : 10,
    ...(stage?.id === "poi-hubs" || stage?.id === "poi-landmarks"
      ? { maxzoom: 15 + (density === "Quiet" ? 1 : density === "Detailed" ? -1 : 0) }
      : {}),
    filter: ["all", ["==", ["geometry-type"], "Point"], ["!=", names, ""],
      airport ? ["has", "iata"] : ["in", kind, ["literal", enabled.map(([name]) => name)]],
      ...(stage?.classes ? [["in", ["get", "class"], ["literal", stage.classes]] as ExpressionSpecification] : []),
      ...(stage?.rank ? [["<=", ["coalesce", ["get", "rank"], stage.rank], stage.rank] as ExpressionSpecification] : []),
      ...(airport ? [] : landmarks.landmarks.map(({ name, center }) =>
        ["!", ["all", ["==", names, name],
          ["<", ["distance", { type: "Point", coordinates: center }], 150]]] as ExpressionSpecification)),
    ],
    layout: {
      // Keep frequent bus stops from displacing landmarks at city scale.
      "symbol-sort-key": ["+", ["coalesce", ["get", "rank"], 1000], ["match", kind, "bus", 500, "shop", 20, 0]],
      "icon-image": airport ? "poi-plane" : ["concat", "poi-", kind],
      "icon-size": ["interpolate", ["linear"], ["zoom"], 12, .62, 16, .86, 19, 1],
      "icon-padding": ["interpolate", ["linear"], ["zoom"], 13, padding * 1.6, 16, padding, 19, padding / 2],
      ...(labels && {
        "text-field": names,
        "text-font": ["Noto Sans Bold"],
        "text-size": 11.5,
        "text-variable-anchor": ["left", "right", "top", "bottom"],
        "text-radial-offset": 1.45,
        "text-max-width": 9,
        "text-padding": 5,
        "text-optional": true,
      }),
    },
    paint: {
      "text-color": airport ? labelColor("Transit", settings)
        : ["match", kind, ...colorCases, "#333333"] as ExpressionSpecification,
      "text-halo-color": isDarkMap(settings.base) ? "#171c24" : "#ffffff",
      "text-halo-width": 1.8,
    },
  };
}

const landmarkFootprint: ExpressionSpecification = ["any", ...landmarks.landmarks.map(({ footprint }) => ["==", ["distance", {
  type: "Polygon",
  coordinates: [[...footprint, footprint[0]!]],
}], 0] as ExpressionSpecification)];

const height: ExpressionSpecification = ["coalesce", ["get", "render_height"], 0];
const baseHeight: ExpressionSpecification = ["coalesce", ["get", "render_min_height"], 0];

function relief(value: ExpressionSpecification, landmark: boolean): ExpressionSpecification {
  return landmark
    ? ["interpolate", ["linear"], ["zoom"], 13, ["*", .55, value], 14.5, value]
    : ["interpolate", ["linear"], ["zoom"], 14.5, 0, 15.3, ["*", .12, value], 16.7, value];
}

// Below z14 the vector tiles may omit entire buildings. Each illustrated tier
// stores its top in meters and its scale relative to the landmark envelope.
const silhouettes: GeoJSONSourceSpecification = {
  type: "geojson",
  data: {
    type: "FeatureCollection",
    features: landmarks.landmarks.flatMap(({ center, footprint, silhouette }) =>
      silhouette.map((tier, index) => {
        const ring = footprint.map(point => point.map((value, axis) =>
          center[axis]! + (value - center[axis]!) * tier[1]!));
        return {
          type: "Feature" as const,
          geometry: { type: "Polygon" as const, coordinates: [[...ring, ring[0]!]] },
          properties: { render_height: tier[0], render_min_height: silhouette[index - 1]?.[0] ?? 0 },
        };
      })),
  },
};

const landmarkSource: GeoJSONSourceSpecification = {
  type: "geojson",
  data: {
    type: "FeatureCollection",
    features: landmarks.landmarks.map(({ center, icon, name, class: kind }) => ({
      type: "Feature",
      geometry: { type: "Point", coordinates: center },
      properties: { icon: `landmark-${icon}`, name, class: kind },
    })),
  },
};

function landmarkLabels(settings: MapAppearance): SymbolLayerSpecification {
  const dark = isDarkMap(settings.base);
  return {
    id: "poi-curated-landmarks",
    source: "landmark-labels",
    type: "symbol",
    minzoom: 13,
    filter: ["match", ["get", "class"], "station", settings.categories.includes("Transit"), settings.categories.includes("Sights")],
    layout: {
      "icon-image": ["get", "icon"],
      "icon-size": ["interpolate", ["linear"], ["zoom"], 13, .66, 16, .95],
      "icon-padding": 10,
      ...(settings.labels && {
        "text-field": ["get", "name"],
        "text-font": ["Noto Sans Bold"],
        "text-size": 11,
        "text-anchor": "top",
        "text-offset": [0, 1.35],
        "text-max-width": 9,
        "text-padding": 5,
        "text-optional": true,
      }),
    },
    paint: {
      "text-color": dark ? "#e1edf0" : "#345461",
      "text-halo-color": dark ? "#172531" : "#ffffff",
      "text-halo-width": 1.4,
    },
  };
}

export function midtownCamera(close: boolean) {
  const { center, wideZoom, closeZoom, pitch, bearing } = landmarks.camera;
  return { center: [center[0]!, center[1]!] as [number, number], zoom: close ? closeZoom : wideZoom, pitch, bearing };
}

export function landmarkIcon(id: string, dark: boolean) {
  const key = id.slice("landmark-".length);
  if (!id.startsWith("landmark-") || !Object.hasOwn(landmarks.icons, key)) return null;
  const path = landmarks.icons[key as keyof typeof landmarks.icons];
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="72" height="72" viewBox="0 0 36 36"><circle cx="18" cy="18" r="16" fill="${dark ? "#263b47" : "#e4eff0"}" stroke="${dark ? "#b9d1da" : "#ffffff"}" stroke-width="2"/><path d="${path}" transform="translate(6 6)" fill="none" stroke="${dark ? "#e1edf0" : "#4f747f"}" stroke-width="1.45" stroke-linecap="round" stroke-linejoin="round"/></svg>`;
  return `data:image/svg+xml,${encodeURIComponent(svg)}`;
}

function building3dLayer(base: BaseMap, landmark: boolean): FillExtrusionLayerSpecification {
  const theme = buildingThemes[base];
  return {
    id: landmark ? "landmark-3d" : "building-3d",
    source: "openmaptiles",
    "source-layer": "building",
    type: "fill-extrusion",
    minzoom: landmark ? 14 : 14.5,
    filter: [
      "all",
      ["match", ["geometry-type"], ["MultiPolygon", "Polygon"], true, false],
      ["!=", ["get", "hide_3d"], true],
      [">", height, 0],
      landmark ? landmarkFootprint : ["!", landmarkFootprint],
    ],
    paint: {
      "fill-extrusion-color": landmark ? theme.tall : ["interpolate", ["linear"], height, 0, theme.low, 120, theme.mid],
      "fill-extrusion-roof-color": landmark ? theme.roofTall : theme.roofLow,
      "fill-extrusion-height": relief(height, landmark),
      "fill-extrusion-base": relief(baseHeight, landmark),
      "fill-extrusion-opacity": landmark
        ? theme.opacity
        : ["interpolate", ["linear"], ["zoom"], 14.5, 0, 15.1, theme.opacity],
      "fill-extrusion-vertical-gradient": true,
    },
  };
}

// MapLibre passes a freshly fetched style to transformStyle. Leave unrelated sources intact.
export function styleMap(style: StyleSpecification, settings: MapAppearance) {
  if (!style.sources.openmaptiles) return withAdaptiveGlobe(style);
  const { base } = settings;
  const dark = isDarkMap(base);
  const [ground, building, water, park, street, major, edge, label] = palettes[base];
  delete style.sprite;
  style.projection = adaptiveGlobeProjection;
  style.light = {
    anchor: "viewport",
    color: dark ? "#d8e4ff" : "#ffffff",
    intensity: dark ? 0.55 : 0.42,
    position: [1.15, 210, 35],
  };
  style.sky = {
    "sky-color": buildingThemes[base].sky,
    "horizon-color": ground,
    "fog-color": ground,
    "fog-ground-blend": 0.5,
    "horizon-fog-blend": 0.75,
    "sky-horizon-blend": 0.5,
    "atmosphere-blend": [
      "interpolate",
      ["linear"],
      ["zoom"],
      0,
      dark ? 0.85 : 0.45,
      globeTransitionStartZoom,
      dark ? 0.7 : 0.35,
      globeTransitionEndZoom,
      0,
    ],
  };
  style.layers = style.layers.filter(layer => !layer.id.startsWith("poi_") && layer.id !== "airport" && layer.id !== "building-3d");
  for (const layer of style.layers) {
    const { id } = layer;
    if (layer.type === "background") layer.paint = { "background-color": ground };
    if (layer.type === "fill") {
      const paint = layer.paint ??= {};
      delete paint["fill-pattern"];
      paint["fill-color"] = id === "water" ? water : id === "building" ? building
        : id.includes("pier") || id.startsWith("aeroway") ? street
        : id === "landuse_residential" ? ground : park;
      if (id === "landcover_wood") layer.filter = ["match", ["get", "class"], ["grass", "wood", "farmland"], true, false];
      if (id === "building") paint["fill-opacity"] = ["interpolate", ["linear"], ["zoom"], 12, 0, 14, .5, 17, .7];
      if (id === "building" && base === "Parchment") paint["fill-outline-color"] = "#dec5a6";
    }
    if (layer.type === "line") {
      const paint = layer.paint ??= {};
      paint["line-color"] = id === "waterway" ? water : id.startsWith("boundary") ? label
        : id.includes("dashline") ? ground : id.includes("casing") || id.startsWith("railway") ? edge
        : id.includes("inner") || id.includes("subtle") ? major : street;
      if (id === "highway_path") {
        paint["line-opacity"] = .72;
        if (base === "Parchment") paint["line-dasharray"] = [1, 2];
      }
      if (id === "highway_minor") paint["line-width"] = ["interpolate", ["linear"], ["zoom"], 10, .5, 15, base === "Lagoon" ? 5 : 3.6, 20, 20];
    }
    if (layer.type === "symbol") {
      if (id === "place_neighbourhood" || id === "place_suburb") layer.minzoom = Math.max(layer.minzoom ?? 0, 13);
      layer.paint = { ...layer.paint, "text-color": label, "text-halo-color": dark ? ground : street };
      if (id.startsWith("highway_name")) {
        layer.minzoom = 14;
        layer.layout = { ...layer.layout, "text-transform": "none", "text-size": 11.5, "text-padding": 12 };
      }
    }
  }
  const labelIndex = style.layers.findIndex(layer => layer.type === "symbol" && layer.id !== "water_name");
  const detailed = building3dLayer(base, true);
  style.sources["landmark-silhouettes"] = silhouettes;
  const overview: FillExtrusionLayerSpecification = {
    id: "landmark-overview", source: "landmark-silhouettes", type: "fill-extrusion",
    minzoom: 13, maxzoom: detailed.minzoom, paint: detailed.paint,
  };
  style.layers.splice(labelIndex < 0 ? style.layers.length : labelIndex, 0,
    building3dLayer(base, false), overview, detailed);
  for (const stage of landmarks.poiStages) {
    const layer = placeLayer(settings, stage);
    if (layer) style.layers.push(layer);
  }
  if (settings.categories.includes("Transit")) {
    const airport = placeLayer(settings);
    if (airport) style.layers.push(airport);
  }
  // Give the curated landmarks first choice of space during label placement.
  if (settings.categories.includes("Sights") || settings.categories.includes("Transit")) {
    style.sources["landmark-labels"] = landmarkSource;
    style.layers.push(landmarkLabels(settings));
  }
  return style;
}
