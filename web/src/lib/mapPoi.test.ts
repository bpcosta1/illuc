import { describe, expect, it } from "vitest";
import {
  DEFAULT_BASEMAP_ATTRIBUTION,
  extractMapPoi,
  extractMapPoiVisual,
  formatPoiCategory,
  resolvePoiVisual,
  type RenderedMapFeature,
} from "./mapPoi";

describe("mapPoi utilities", () => {
  it("formats POI subclass and class values cleanly", () => {
    expect(formatPoiCategory("art_gallery")).toBe("Art gallery");
    expect(formatPoiCategory("aerodrome")).toBe("Airport");
    expect(formatPoiCategory("bus_stop")).toBe("Bus stop");
    expect(formatPoiCategory("museum")).toBe("Museum");
    expect(formatPoiCategory("  ")).toBeUndefined();
    expect(formatPoiCategory(undefined)).toBeUndefined();
  });

  it("extracts an OpenFreeMap poi_r1 feature using name_en and Point geometry", () => {
    const features: RenderedMapFeature[] = [
      {
        layer: { id: "poi_r1" },
        sourceLayer: "poi",
        properties: {
          name_en: "POLIN Museum",
          "name:latin": "Muzeum POLIN",
          name: "Muzeum POLIN",
          subclass: "art_gallery",
          class: "museum",
        },
        geometry: {
          type: "Point",
          coordinates: [20.993123456, 52.249345678],
        },
      },
    ];

    const poi = extractMapPoi(features, [21.0, 52.25]);
    expect(poi).toEqual({
      name: "POLIN Museum",
      longitude: 20.9931235,
      latitude: 52.2493457,
      metadata: {
        category: "Art gallery",
        source: "openfreemap",
        attribution: DEFAULT_BASEMAP_ATTRIBUTION,
      },
    });
  });

  it("falls back through name:latin, name, and name:en", () => {
    const latinPoi = extractMapPoi(
      [
        {
          layer: { id: "poi_r7" },
          sourceLayer: "poi",
          properties: {
            "name:latin": "Kawiarnia Stara",
            name: "Kawiarnia",
            class: "cafe",
          },
          geometry: { type: "Point", coordinates: [21.01, 52.24] },
        },
      ],
      [21.0, 52.2],
      ["Custom Map Attribution"],
    );

    expect(latinPoi).toEqual({
      name: "Kawiarnia Stara",
      longitude: 21.01,
      latitude: 52.24,
      metadata: {
        category: "Cafe",
        source: "openfreemap",
        attribution: ["Custom Map Attribution"],
      },
    });

    const fallbackNamePoi = extractMapPoi(
      [
        {
          layer: { id: "poi_r20" },
          sourceLayer: "poi",
          properties: {
            "name:en": "Central Station",
            subclass: "railway",
          },
          geometry: { type: "Point", coordinates: [21.003, 52.228] },
        },
      ],
      [21.0, 52.2],
    );

    expect(fallbackNamePoi?.name).toBe("Central Station");
    expect(fallbackNamePoi?.metadata?.category).toBe("Railway");
  });

  it("extracts airport features from aerodrome_label and formats aerodrome as Airport", () => {
    const poi = extractMapPoi(
      [
        {
          layer: { id: "airport" },
          sourceLayer: "aerodrome_label",
          properties: {
            name: "Warsaw Chopin Airport",
            class: "aerodrome",
          },
          geometry: { type: "Point", coordinates: [20.9671, 52.1657] },
        },
      ],
      [20.97, 52.17],
    );

    expect(poi).toEqual({
      name: "Warsaw Chopin Airport",
      longitude: 20.9671,
      latitude: 52.1657,
      metadata: {
        category: "Airport",
        source: "openfreemap",
        attribution: DEFAULT_BASEMAP_ATTRIBUTION,
      },
    });
  });

  it("ignores Illuc overlay layers, road labels, and unnamed POIs", () => {
    const features: RenderedMapFeature[] = [
      {
        layer: { id: "illuc-itinerary-lines-routed" },
        sourceLayer: "poi",
        properties: { name: "Should be ignored", class: "museum" },
        geometry: { type: "Point", coordinates: [21.0, 52.2] },
      },
      {
        layer: { id: "road_label" },
        sourceLayer: "transportation_name",
        properties: { name: "Marszałkowska", class: "primary" },
        geometry: { type: "LineString", coordinates: [[21.0, 52.2], [21.01, 52.21]] },
      },
      {
        layer: { id: "poi_r1" },
        sourceLayer: "poi",
        properties: { name: "   ", class: "cafe" },
        geometry: { type: "Point", coordinates: [21.0, 52.2] },
      },
    ];

    expect(extractMapPoi(features, [21.0, 52.2])).toBeNull();
  });

  it("falls back to wrapped click coordinates for polygon park features", () => {
    const poi = extractMapPoi(
      [
        {
          layer: { id: "park_outline" },
          sourceLayer: "park",
          properties: { name: "Saxon Garden" },
          geometry: {
            type: "Polygon",
            coordinates: [
              [
                [21.007, 52.24],
                [21.01, 52.24],
                [21.01, 52.242],
                [21.007, 52.24],
              ],
            ],
          },
        },
      ],
      [381.00851234, 52.24112345],
    );

    expect(poi).toEqual({
      name: "Saxon Garden",
      longitude: 21.0085123,
      latitude: 52.2411235,
      metadata: {
        category: "Park",
        source: "openfreemap",
        attribution: DEFAULT_BASEMAP_ATTRIBUTION,
      },
    });
  });

  it("resolves POI symbols and category groups from subclasses, classes, and source layers", () => {
    expect(resolvePoiVisual("Halt", "railway", "poi")).toEqual({ symbol: "rail", group: "Transit" });
    expect(resolvePoiVisual("Halt")).toEqual({ symbol: "rail", group: "Transit" });
    expect(resolvePoiVisual("Science museum")).toEqual({ symbol: "museum", group: "Sights" });
    expect(resolvePoiVisual("Convenience")).toEqual({ symbol: "shop", group: "Shops" });
    expect(resolvePoiVisual("Restaurant")).toEqual({ symbol: "food", group: "Food" });
    expect(resolvePoiVisual("Cafe")).toEqual({ symbol: "coffee", group: "Food" });
    expect(resolvePoiVisual("Park")).toEqual({ symbol: "tree", group: "Nature" });
    expect(resolvePoiVisual("Hotel")).toEqual({ symbol: "bed", group: "Hotels" });
    expect(resolvePoiVisual(undefined, undefined, "aerodrome_label")).toEqual({
      symbol: "plane",
      group: "Transit",
    });
    expect(resolvePoiVisual("Unknown thing")).toEqual({});

    expect(
      extractMapPoiVisual([
        {
          layer: { id: "poi-places" },
          sourceLayer: "poi",
          properties: { name: "Warszawa Zachodnia WKD", subclass: "halt", class: "railway" },
          geometry: { type: "Point", coordinates: [20.96557, 52.21946] },
        },
      ]),
    ).toEqual({ symbol: "rail", group: "Transit" });
  });
});
