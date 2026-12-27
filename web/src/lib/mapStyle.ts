import catalog from "../../../assets/ui/map-appearance.json";
import type {
  ExpressionSpecification,
  FillExtrusionLayerSpecification,
  StyleSpecification,
  SymbolLayerSpecification,
} from "maplibre-gl";
import { isDarkMap, type BaseMap, type MapAppearance } from "./mapAppearance";
import { labelColor, symbols, type SymbolName } from "./poiIcons";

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

function placeLayer(settings: MapAppearance, airport = false): SymbolLayerSpecification {
  const { density, categories, labels } = settings;
  const enabled = Object.entries(symbols).filter(([, symbol]) => categories.includes(symbol.category));
  const colorCases = enabled.flatMap(([id, symbol]) => [id, labelColor(symbol.category, settings)]);
  const padding = { Quiet: 40, Balanced: 20, Detailed: 7 }[density];
  return {
    id: airport ? "airport" : "poi-places",
    source: "openmaptiles",
    "source-layer": airport ? "aerodrome_label" : "poi",
    type: "symbol",
    minzoom: airport ? 10 : { Quiet: 14, Balanced: 13, Detailed: 12 }[density],
    filter: ["all", ["==", ["geometry-type"], "Point"], ["!=", names, ""],
      airport ? ["has", "iata"] : ["in", kind, ["literal", enabled.map(([name]) => name)]]],
    layout: {
      // Keep frequent bus stops from displacing landmarks at city scale.
      "symbol-sort-key": ["+", ["coalesce", ["get", "rank"], 1000], ["match", kind, "bus", 500, "shop", 20, 0]],
      "icon-image": airport ? "poi-plane" : ["concat", "poi-", kind],
      "icon-size": ["interpolate", ["linear"], ["zoom"], 12, .62, 16, .86, 19, 1],
      "icon-padding": ["interpolate", ["linear"], ["zoom"], 13, padding * 1.6, 16, padding, 19, padding / 2],
      ...(labels && {
        "text-field": names,
        "text-font": ["Noto Sans Bold"],
        "text-size": 13,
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

function building3dLayer(base: BaseMap): FillExtrusionLayerSpecification {
  const theme = buildingThemes[base];
  return {
    id: "building-3d",
    source: "openmaptiles",
    "source-layer": "building",
    type: "fill-extrusion",
    minzoom: 13,
    filter: [
      "all",
      ["match", ["geometry-type"], ["MultiPolygon", "Polygon"], true, false],
      ["!=", ["get", "hide_3d"], true],
    ],
    paint: {
      "fill-extrusion-color": [
        "interpolate",
        ["linear"],
        ["coalesce", ["get", "render_height"], 0],
        0, theme.low,
        40, theme.mid,
        120, theme.tall,
      ],
      "fill-extrusion-roof-color": [
        "interpolate",
        ["linear"],
        ["coalesce", ["get", "render_height"], 0],
        0, theme.roofLow,
        120, theme.roofTall,
      ],
      "fill-extrusion-height": [
        "interpolate",
        ["linear"],
        ["zoom"],
        13, 0,
        14.2, ["coalesce", ["get", "render_height"], 8],
      ],
      "fill-extrusion-base": [
        "interpolate",
        ["linear"],
        ["zoom"],
        13, 0,
        14.2, ["coalesce", ["get", "render_min_height"], 0],
      ],
      "fill-extrusion-opacity": [
        "interpolate",
        ["linear"],
        ["zoom"],
        13, 0,
        13.8, theme.opacity,
      ],
      "fill-extrusion-vertical-gradient": true,
    },
  };
}

// MapLibre passes a freshly fetched style to transformStyle. Leave unrelated sources intact.
export function styleMap(style: StyleSpecification, settings: MapAppearance) {
  if (!style.sources.openmaptiles) return style;
  const { base } = settings;
  const dark = isDarkMap(base);
  const [ground, building, water, park, street, major, edge, label] = palettes[base];
  delete style.sprite;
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
      if (id === "building" && base === "Lagoon") paint["fill-opacity"] = .35;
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
      layer.paint = { ...layer.paint, "text-color": label, "text-halo-color": dark ? ground : street };
      if (id.startsWith("highway_name")) {
        layer.minzoom = 14;
        layer.layout = { ...layer.layout, "text-transform": "none", "text-size": 11.5, "text-padding": 12 };
      }
    }
  }
  const labelIndex = style.layers.findIndex(layer => layer.type === "symbol" && layer.id !== "water_name");
  if (labelIndex >= 0) style.layers.splice(labelIndex, 0, building3dLayer(base));
  else style.layers.push(building3dLayer(base));
  if (settings.categories.length) style.layers.push(placeLayer(settings));
  if (settings.categories.includes("Transit")) style.layers.push(placeLayer(settings, true));
  return style;
}
