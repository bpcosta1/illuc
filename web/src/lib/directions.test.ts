import { beforeEach, describe, expect, it } from "vitest";
import {
  DIRECTIONS_STORAGE_KEY,
  readDirectionsProvider,
  writeDirectionsProvider,
} from "./directions";
import { buildDirectionsUrl } from "./maps";

describe("directions preferences and URL builder", () => {
  beforeEach(() => {
    window.localStorage.removeItem(DIRECTIONS_STORAGE_KEY);
  });

  it("defaults to Google Maps and persists valid providers", () => {
    expect(readDirectionsProvider()).toBe("google");

    writeDirectionsProvider("apple");
    expect(readDirectionsProvider()).toBe("apple");

    window.localStorage.setItem(DIRECTIONS_STORAGE_KEY, "invalid-provider");
    expect(readDirectionsProvider()).toBe("google");
  });

  it("builds URLs for Google Maps, Apple Maps, OpenStreetMap, and Waze", () => {
    const from = { name: "Ribeira", latitude: 41.1406, longitude: -8.613 };
    const to = { name: "Porto Cathedral", latitude: 41.1429, longitude: -8.6112 };

    const google = buildDirectionsUrl(to, from, "walking");
    expect(google).toContain("https://www.google.com/maps/dir/?api=1");
    expect(google).toContain("travelmode=walking");

    const apple = buildDirectionsUrl(to, from, "driving", "apple");
    expect(apple).toContain("https://maps.apple.com/directions?");
    expect(apple).toContain("mode=driving");

    const osm = buildDirectionsUrl(to, from, "cycling", "osm");
    expect(osm).toContain("https://www.openstreetmap.org/directions");
    expect(osm).toContain("fossgis_osrm_bike");

    const waze = buildDirectionsUrl(to, from, "driving", "waze");
    expect(waze).toContain("https://waze.com/ul");
    expect(waze).toContain("navigate=yes");

    // Works with address-only locations when coordinates are absent
    const addressOnly = buildDirectionsUrl(
      { name: "Clerigos Tower", address: "Rua de Sao Filipe de Nery, Porto" },
      { name: "Sao Bento", address: "Praca Almeida Garrett, Porto" },
      "walking",
      "google",
    );
    expect(addressOnly).toContain("origin=");
    expect(addressOnly).toContain("destination=");
  });
});
