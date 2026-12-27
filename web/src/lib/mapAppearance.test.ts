import { describe, expect, it } from "vitest";
import type { StyleSpecification } from "maplibre-gl";
import indexStyle from "@assets/ui/map-index-light.json";
import { baseMaps, defaultMap, iconPacks, mapStorageKey, readMapAppearance, type MapAppearance } from "./mapAppearance";
import { styleMap } from "./mapStyle";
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

  it("replaces the provider symbols and shows named POIs at the single-pin zoom", () => {
    const { layers } = styled();
    expect(layers.some(layer => layer.id.startsWith("poi_"))).toBe(false);
    expect(layers.find(layer => layer.id === "poi-places")).toMatchObject({
      "source-layer": "poi", minzoom: 13, layout: { "text-optional": true },
    });
    expect(layers.filter(layer => layer.id === "airport")).toHaveLength(1);
    expect(styled({ density: "Quiet" }).layers.find(layer => layer.id === "poi-places")?.minzoom).toBe(14);
    expect(styled({ density: "Detailed" }).layers.find(layer => layer.id === "poi-places")?.minzoom).toBe(12);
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
        minzoom: 13,
      });
      expect(style.light).toMatchObject({ anchor: "viewport" });
      expect(style.sky).toBeDefined();
    }
  });
});
