import { describe, expect, it } from "vitest";
import type { StyleSpecification } from "maplibre-gl";
import indexStyle from "@assets/ui/map-index-light.json";
import { baseMaps, defaultMap, iconPacks, mapStorageKey, readMapAppearance, type MapAppearance } from "./mapAppearance";
import {
  adaptiveGlobeProjection,
  computeGlobeMinZoom,
  isOnVisibleHemisphere,
  maxPitchForZoom,
  pitchFlattenEndZoom,
  pitchFlattenStartZoom,
  styleMap,
  withAdaptiveGlobe,
} from "./mapStyle";
import { poiImage, symbols, type SymbolName } from "./poiIcons";

function styled(patch: Partial<MapAppearance> = {}) {
  const style = structuredClone(indexStyle) as StyleSpecification;
  return styleMap(style, { ...defaultMap, ...patch });
}

describe("map appearance", () => {
  it("uses safe defaults for missing or damaged preferences and preserves an empty category list", () => {
    expect(readMapAppearance()).toEqual(defaultMap);
    localStorage.setItem(mapStorageKey, "{");
    expect(readMapAppearance()).toEqual(defaultMap);
    localStorage.setItem(mapStorageKey, JSON.stringify({ base: "Old", labels: false, categories: [], icons: "Ink" }));
    expect(readMapAppearance()).toEqual({ ...defaultMap, labels: false, categories: [], icons: "Ink" });
  });

  it("replaces the provider symbols and stages POIs from city hubs to everyday places", () => {
    const { layers } = styled();
    expect(layers.some(layer => layer.id.startsWith("poi_"))).toBe(false);
    expect(layers.find(layer => layer.id === "poi-places")).toMatchObject({
      "source-layer": "poi", minzoom: 17, layout: { "text-optional": true },
    });
    expect(layers.filter(layer => layer.id === "airport")).toHaveLength(1);
    expect(layers.find(layer => layer.id === "poi-hubs")?.minzoom).toBe(11);
    expect(layers.find(layer => layer.id === "poi-landmarks")?.minzoom).toBe(13);
    expect(layers.find(layer => layer.id === "poi-attractions")?.minzoom).toBe(15);
    expect(layers.find(layer => layer.id === "poi-curated-landmarks")).toMatchObject({ source: "landmark-labels" });
    expect(styled({ density: "Quiet" }).layers.find(layer => layer.id === "poi-places")?.minzoom).toBe(18);
    expect(styled({ density: "Quiet" }).layers.find(layer => layer.id === "poi-hubs")?.maxzoom).toBe(16);
    expect(styled({ density: "Detailed" }).layers.find(layer => layer.id === "poi-places")?.minzoom).toBe(16);
  });

  it("can hide names, filter categories or turn off all places without hiding roads", () => {
    const { layers } = styled({ labels: false, categories: ["Food"] });
    const layer = layers.find(layer => layer.id === "poi-places");
    expect(layer).not.toHaveProperty("layout.text-field");
    expect(layer).toHaveProperty("filter.3.2", ["literal", ["coffee", "food"]]);
    expect(layers.some(item => item.id === "airport")).toBe(false);
    const empty = styled({ categories: [] }).layers.map(item => item.id);
    expect(empty).not.toContain("poi-places");
    expect(empty).not.toContain("airport");
    expect(empty).toContain("highway_name_other");
  });

  it("renders distinct backgrounds and local artwork for every icon pack", () => {
    const fills = baseMaps.map(base => styled({ base }).layers.find(layer => layer.id === "background")?.paint);
    expect(new Set(fills.map(fill => JSON.stringify(fill))).size).toBe(baseMaps.length);
    for (const name of Object.keys(symbols) as SymbolName[]) {
      const images = iconPacks.map(pack => poiImage(name, pack, false));
      expect(new Set(images).size).toBe(iconPacks.length);
      expect(images.every(image => image.startsWith("data:image/svg+xml,"))).toBe(true);
    }
  });

  it("adds 3D building extrusions, lighting, and horizon fog above roads and below labels for every base map", () => {
    for (const base of baseMaps) {
      const style = styled({ base });
      const ids = style.layers.map(layer => layer.id);
      const buildings3dIndex = ids.indexOf("building-3d");
      const roadIndex = ids.indexOf("highway_major_inner");
      const labelIndex = ids.indexOf("highway_name_other");
      const poiIndex = ids.indexOf("poi-places");

      expect(buildings3dIndex).toBeGreaterThan(roadIndex);
      expect(buildings3dIndex).toBeLessThan(labelIndex);
      expect(buildings3dIndex).toBeLessThan(poiIndex);

      const layer = style.layers[buildings3dIndex];
      expect(layer).toMatchObject({
        id: "building-3d",
        type: "fill-extrusion",
        source: "openmaptiles",
        "source-layer": "building",
        minzoom: 14.5,
      });
      expect(layer).toHaveProperty("filter.4.0", "!");
      const landmark = style.layers.find(item => item.id === "landmark-3d");
      expect(landmark).toMatchObject({ minzoom: 14 });
      expect(style.layers.find(item => item.id === "landmark-overview")).toMatchObject({
        source: "landmark-silhouettes", minzoom: 13, maxzoom: 14,
      });
      expect(style.sources["landmark-silhouettes"]).toHaveProperty("data.features.0.geometry.type", "Polygon");
      expect(landmark).toHaveProperty("filter.4.0", "any");
      expect(landmark).toHaveProperty("filter.4.1.0", "==");
      expect(landmark).toHaveProperty("filter.4.1.1.0", "distance");
      expect(style.light).toMatchObject({ anchor: "viewport" });
      expect(style.sky).toBeDefined();
      expect(style.sky).toHaveProperty("atmosphere-blend");
      expect(style.projection).toEqual(adaptiveGlobeProjection);
    }
  });

  it("applies adaptive globe fallback to custom styles without overriding an explicit projection", () => {
    const plain = { version: 8, sources: {}, layers: [] } as StyleSpecification;
    expect(withAdaptiveGlobe(plain).projection).toEqual(adaptiveGlobeProjection);
    const explicit = { ...plain, projection: { type: "mercator" } } as StyleSpecification;
    expect(withAdaptiveGlobe(explicit).projection).toEqual({ type: "mercator" });
  });

  it("scales globe minZoom proportionally and flattens 3D pitch at low zoom", () => {
    expect(computeGlobeMinZoom(null)).toBe(1);
    expect(computeGlobeMinZoom({ clientWidth: 390, clientHeight: 844 })).toBe(0.6);
    expect(computeGlobeMinZoom({ clientWidth: 1440, clientHeight: 900 })).toBe(1.1);
    expect(computeGlobeMinZoom({ clientWidth: 2560, clientHeight: 1440 })).toBe(1.6);

    expect(maxPitchForZoom(12)).toBe(65);
    expect(maxPitchForZoom(pitchFlattenStartZoom)).toBe(65);
    expect(maxPitchForZoom((pitchFlattenStartZoom + pitchFlattenEndZoom) / 2)).toBe(32.5);
    expect(maxPitchForZoom(pitchFlattenEndZoom)).toBe(0);
    expect(maxPitchForZoom(1.5)).toBe(0);
  });

  it("distinguishes camera-facing and far-side hemisphere coordinates on the globe", () => {
    // New York and Lisbon are both visible when centered over the North Atlantic.
    expect(isOnVisibleHemisphere([-40, 40], [-74, 40.7])).toBe(true);
    expect(isOnVisibleHemisphere([-40, 40], [-9.1, 38.7])).toBe(true);
    // Sydney is on the opposite side of the Earth from the North Atlantic.
    expect(isOnVisibleHemisphere([-40, 40], [151.2, -33.9])).toBe(false);
  });
});
