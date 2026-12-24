import type { ExpressionSpecification, StyleSpecification, SymbolLayerSpecification } from "maplibre-gl";
import { isDarkMap, type BaseMap, type MapAppearance } from "./mapAppearance";
import { labelColor, symbols, type SymbolName } from "./poiIcons";

type Palette = [ground: string, building: string, water: string, park: string, street: string, major: string, edge: string, label: string];
const palettes: Record<BaseMap, Palette> = {
  Porcelain: ["#f3f3f1", "#e2e2df", "#c8d4d9", "#d9e2d6", "#ffffff", "#ffffff", "#d6d6d1", "#66696c"],
  Coast: ["#f6f4ed", "#e8e4da", "#89cde3", "#b3deb6", "#ffffff", "#ffe2a4", "#e8c888", "#68675e"],
  Parchment: ["#f7ebd7", "#ebd6bb", "#a3c1bd", "#c7d09e", "#fffaf0", "#fff3d6", "#c88c69", "#805f46"],
  Lagoon: ["#dfebe4", "#c9ddd5", "#67ada9", "#95c696", "#f7fef9", "#fffff3", "#a7cabc", "#426760"],
  Midnight: ["#1c2537", "#2a364c", "#0c1628", "#224447", "#394863", "#556788", "#162033", "#acbfd9"],
  Graphite: ["#242423", "#343433", "#111719", "#263b32", "#484846", "#95866c", "#262725", "#c8c0b3"],
};

const classes: Record<SymbolName, string[]> = {
  tower: ["castle", "monument", "tower"],
  church: ["place_of_worship", "church"],
  museum: ["museum", "art_gallery", "theatre", "cinema", "arts_centre"],
  camera: ["attraction", "viewpoint", "theme_park", "zoo", "historic", "aquarium"],
  coffee: ["cafe", "bakery", "ice_cream", "pastry"],
  food: ["restaurant", "fast_food", "food_court", "bar", "pub", "biergarten"],
  tree: ["park", "garden", "nature_reserve", "beach", "picnic_site"],
  rail: ["railway", "subway", "tram_stop", "station", "ferry_terminal"],
  bus: ["bus", "bus_stop", "bus_station"],
  plane: ["airport", "aerodrome"],
  books: ["books", "library"],
  shop: ["shop", "grocery", "supermarket", "mall", "marketplace", "clothing_store", "convenience"],
  bed: ["lodging", "hotel", "hostel", "motel", "guest_house", "camp_site"],
};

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

// MapLibre passes a freshly fetched style to transformStyle. Leave unrelated sources intact.
export function styleMap(style: StyleSpecification, settings: MapAppearance) {
  if (!style.sources.openmaptiles) return style;
  const { base } = settings;
  const [ground, building, water, park, street, major, edge, label] = palettes[base];
  delete style.sprite;
  style.layers = style.layers.filter(layer => !layer.id.startsWith("poi_") && layer.id !== "airport");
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
      layer.paint = { ...layer.paint, "text-color": label, "text-halo-color": isDarkMap(base) ? ground : street };
      if (id.startsWith("highway_name")) {
        layer.minzoom = 14;
        layer.layout = { ...layer.layout, "text-transform": "none", "text-size": 11.5, "text-padding": 12 };
      }
    }
  }
  if (settings.categories.length) style.layers.push(placeLayer(settings));
  if (settings.categories.includes("Transit")) style.layers.push(placeLayer(settings, true));
  return style;
}
