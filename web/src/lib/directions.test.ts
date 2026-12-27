import { beforeEach, describe, expect, it } from "vitest";
import type { ItineraryStop } from "../api/types";
import {
  DIRECTIONS_STORAGE_KEY,
  readDirectionsProvider,
  writeDirectionsProvider,
} from "./directions";
import {
  buildDirectionsHandoff,
  buildDirectionsUrl,
  resolvePrecedingOriginForStop,
  stopExitLocation,
} from "./maps";

describe("directions preferences, origin resolution, and URL handoff", () => {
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

  it("builds URLs and accurate labels for Google Maps, Apple Maps, OpenStreetMap, and Waze", () => {
    const from = { name: "Ribeira", latitude: 41.1406, longitude: -8.613 };
    const to = { name: "Porto Cathedral", latitude: 41.1429, longitude: -8.6112 };

    const google = buildDirectionsHandoff(to, from, "walking", "google");
    expect(google?.url).toContain("https://www.google.com/maps/dir/?api=1");
    expect(google?.url).toContain("origin=41.1406%2C-8.613");
    expect(google?.url).toContain("destination=41.1429%2C-8.6112");
    expect(google?.url).toContain("travelmode=walking");
    expect(google?.includesOrigin).toBe(true);
    expect(google?.label).toBe("Directions");

    const apple = buildDirectionsHandoff(to, from, "driving", "apple");
    expect(apple?.url).toContain("https://maps.apple.com/directions?");
    expect(apple?.url).toContain("source=41.1406%2C-8.613");
    expect(apple?.url).toContain("mode=driving");
    expect(apple?.label).toBe("Directions");

    const osm = buildDirectionsHandoff(to, from, "cycling", "osm");
    expect(osm?.url).toContain("https://www.openstreetmap.org/directions");
    expect(osm?.url).toContain("fossgis_osrm_bike");
    expect(osm?.includesOrigin).toBe(true);
    expect(osm?.label).toBe("Directions");

    // Waze only opens a destination, so it says "Open destination"
    const waze = buildDirectionsHandoff(to, from, "driving", "waze");
    expect(waze?.url).toContain("https://waze.com/ul");
    expect(waze?.url).toContain("navigate=yes");
    expect(waze?.includesOrigin).toBe(false);
    expect(waze?.label).toBe("Open destination");

    // Destination-only without origin also says "Open destination"
    const noOrigin = buildDirectionsHandoff(to, undefined, "walking", "google");
    expect(noOrigin?.includesOrigin).toBe(false);
    expect(noOrigin?.label).toBe("Open destination");

    // Works with address-only locations when coordinates are absent (no server routing needed)
    const addressOnly = buildDirectionsUrl(
      { name: "Clerigos Tower", address: "Rua de Sao Filipe de Nery, Porto" },
      { name: "Sao Bento", address: "Praca Almeida Garrett, Porto" },
      "walking",
      "google",
    );
    expect(addressOnly).toContain("origin=");
    expect(addressOnly).toContain("destination=");

    // OSM without coordinates only opens destination
    const osmAddressOnly = buildDirectionsHandoff(
      { name: "Clerigos Tower", address: "Rua de Sao Filipe de Nery, Porto" },
      { name: "Sao Bento", address: "Praca Almeida Garrett, Porto" },
      "walking",
      "osm",
    );
    expect(osmAddressOnly?.includesOrigin).toBe(false);
    expect(osmAddressOnly?.label).toBe("Open destination");
  });

  it("uses preceding exit including overnight journey arrivals and excludes overnight departures", () => {
    const overnightFlight: ItineraryStop = {
      id: "f1",
      tripId: "trip-ny",
      dayDate: "2027-05-14",
      position: 0,
      category: "flight",
      title: "LIS -> JFK",
      start: { date: "2027-05-14", time: "22:00", timeZone: "Europe/Lisbon" },
      end: { date: "2027-05-15", time: "06:30", timeZone: "America/New_York" },
      location: { name: "LIS", latitude: 38.77, longitude: -9.13 },
      arrivalLocation: { name: "JFK", latitude: 40.64, longitude: -73.78 },
      bookings: [],
      createdAt: "",
      updatedAt: "",
    };
    const hotel: ItineraryStop = {
      id: "s1",
      tripId: "trip-ny",
      dayDate: "2027-05-15",
      position: 0,
      category: "lodging",
      title: "Arlo Midtown",
      location: { name: "Arlo Midtown", latitude: 40.7554, longitude: -73.9935 },
      bookings: [],
      createdAt: "",
      updatedAt: "",
    };

    // On departure day, overnight flight has no local exit
    expect(stopExitLocation(overnightFlight, "2027-05-14")).toBeNull();

    // On arrival day, first stop uses the flight's JFK arrival as its preceding origin
    const preceding = resolvePrecedingOriginForStop("2027-05-15", [hotel], 0, [overnightFlight]);
    expect(preceding.fromStopId).toBe("f1");
    expect(preceding.origin).toEqual(overnightFlight.arrivalLocation);
  });
});
