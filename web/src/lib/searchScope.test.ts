import { describe, expect, it } from "vitest";
import type { ItineraryStop, PinnedLocation, SavedPlace, TripSnapshot } from "../api/types";
import type { TripDaySlot } from "./dates";
import {
  mergeSavedAndProviderResults,
  resolveCameraFitPins,
  resolveTripSearchScope,
} from "./searchScope";

const newYork: PinnedLocation = {
  name: "New York",
  address: "New York, NY, USA",
  latitude: 40.75,
  longitude: -73.98,
};

const lisbonAirport: PinnedLocation = {
  name: "Lisbon Airport (LIS)",
  address: "Alameda das Comunidades Portuguesas, Lisbon, Portugal",
  latitude: 38.77,
  longitude: -9.13,
};

const jfkAirport: PinnedLocation = {
  name: "JFK Airport (JFK)",
  address: "Queens, New York, NY, USA",
  latitude: 40.64,
  longitude: -73.78,
};

function makeStop(patch: Partial<ItineraryStop> & Pick<ItineraryStop, "id" | "dayDate" | "title">): ItineraryStop {
  return {
    tripId: "trip-ny",
    position: 0,
    category: "activity",
    bookings: [],
    createdAt: "2027-01-01T00:00:00Z",
    updatedAt: "2027-01-01T00:00:00Z",
    ...patch,
  };
}

function makeSnapshot(
  days: TripDaySlot[],
  destination: PinnedLocation | null | undefined = newYork,
  savedPlaces: SavedPlace[] = [],
): TripSnapshot {
  return {
    snapshotVersion: 1,
    generatedAt: "2027-01-01T00:00:00Z",
    trip: {
      id: "trip-ny",
      title: "New York Trip",
      description: null,
      startDate: "2027-05-15",
      endDate: "2027-05-16",
      homeTimeZone: "America/New_York",
      destination: destination ?? undefined,
      role: "owner",
      memberCount: 1,
      revision: 1,
      createdAt: "2027-01-01T00:00:00Z",
      updatedAt: "2027-01-01T00:00:00Z",
    },
    days: days.map((d) => ({ date: d.date, stops: d.stops })),
    savedPlaces,
  };
}

describe("searchScope and camera framing", () => {
  it("does not label the day search with a street number", () => {
    const stop = makeStop({
      id: "lello",
      dayDate: "2027-05-15",
      title: "Livraria Lello",
      location: { name: "Livraria Lello", address: "Rua das Carmelitas, 144", latitude: 41.146, longitude: -8.614 },
    });
    const days = [{ date: stop.dayDate, dayNumber: 1, isOutsideTripRange: false, stops: [stop] }];
    const scope = resolveTripSearchScope(makeSnapshot(days, null), days, stop.dayDate);
    expect(scope.defaultArea?.label).toBe("Day area");
  });

  it("scopes LIS -> JFK on a New York trip to New York and excludes Lisbon from default camera fit", () => {
    const flight = makeStop({
      id: "flight-1",
      dayDate: "2027-05-15",
      category: "flight",
      title: "TP 209 LIS -> JFK",
      location: lisbonAirport,
      arrivalLocation: jfkAirport,
    });
    const days: TripDaySlot[] = [
      { date: "2027-05-15", dayNumber: 1, isOutsideTripRange: false, stops: [flight] },
    ];
    const snapshot = makeSnapshot(days, newYork);
    const scope = resolveTripSearchScope(snapshot, days, "2027-05-15");

    expect(scope.defaultArea?.label).toBe("New York");
    expect(scope.defaultArea?.center).toEqual([-73.98, 40.75]);
    expect(scope.distantPinIds.has("flight-1")).toBe(true);
    expect(scope.distantPinIds.has("flight-1:arrival")).toBe(false);

    const pins = [
      { id: "flight-1", position: [-9.13, 38.77] as [number, number] },
      { id: "flight-1:arrival", position: [-73.78, 40.64] as [number, number] },
    ];
    const fit = resolveCameraFitPins(pins, scope.distantPinIds);
    expect(fit.hasDistantEndpoints).toBe(true);
    expect(fit.defaultFitPins.map((p) => p.id)).toEqual(["flight-1:arrival"]);
  });

  it("prefers the active day's city over trip destination and offers choices on multi-city days", () => {
    const tokyo: PinnedLocation = {
      name: "Tokyo",
      address: "Tokyo, Japan",
      latitude: 35.68,
      longitude: 139.76,
    };
    const kyotoStop = makeStop({
      id: "s-kyoto",
      dayDate: "2027-05-16",
      title: "Fushimi Inari",
      location: {
        name: "Fushimi Inari",
        address: "68 Fukakusa, Kyoto, Japan",
        latitude: 34.9671,
        longitude: 135.7727,
      },
    });
    const hiroshimaStop = makeStop({
      id: "s-hiroshima",
      dayDate: "2027-05-16",
      title: "Peace Memorial Park",
      location: {
        name: "Peace Memorial Park",
        address: "1-2 Nakajimacho, Hiroshima, Japan",
        latitude: 34.3929,
        longitude: 132.4525,
      },
    });

    const kyotoDay: TripDaySlot[] = [
      { date: "2027-05-16", dayNumber: 2, isOutsideTripRange: false, stops: [kyotoStop] },
    ];
    const kyotoScope = resolveTripSearchScope(makeSnapshot(kyotoDay, tokyo), kyotoDay, "2027-05-16");
    expect(kyotoScope.defaultArea?.label).toBe("Kyoto");
    expect(kyotoScope.hasAmbiguousCities).toBe(false);

    const multiCityDay: TripDaySlot[] = [
      { date: "2027-05-16", dayNumber: 2, isOutsideTripRange: false, stops: [kyotoStop, hiroshimaStop] },
    ];
    const multiScope = resolveTripSearchScope(makeSnapshot(multiCityDay, tokyo), multiCityDay, "2027-05-16");
    expect(multiScope.hasAmbiguousCities).toBe(true);
    expect(multiScope.cityOptions.map((c) => c.label)).toContain("Kyoto");
    expect(multiScope.cityOptions.map((c) => c.label)).toContain("Hiroshima");
  });

  it("defaults cleanly to Anywhere when no destination and no coherent cluster exist", () => {
    const scope = resolveTripSearchScope(makeSnapshot([], null, []), [], "all");
    expect(scope.defaultArea).toBeNull();
    expect(scope.cityOptions).toEqual([]);
  });

  it("matches partial normalized names and deduplicates saved places against provider matches", () => {
    const saved: SavedPlace[] = [
      {
        id: "sp-tower",
        tripId: "trip-ny",
        location: {
          name: "Trump Tower",
          latitude: 40.7624,
          longitude: -73.9738,
          metadata: { source: "osm", sourceId: "osm:way:1001" },
        },
        notes: "Meet at entrance",
        createdAt: "2027-01-01T00:00:00Z",
        updatedAt: "2027-01-01T00:00:00Z",
      },
    ];
    const provider: PinnedLocation[] = [
      {
        name: "Trump Tower",
        address: "725 5th Ave, New York, NY",
        latitude: 40.76242,
        longitude: -73.97381,
        metadata: { source: "osm", sourceId: "osm:way:1001" },
      },
      {
        name: "Beekman Tower",
        address: "3 Mitchell Pl, New York, NY",
        latitude: 40.7536,
        longitude: -73.9675,
        metadata: { source: "osm", sourceId: "osm:way:1002" },
      },
    ];

    const merged = mergeSavedAndProviderResults(saved, provider, "tow", [-73.98, 40.75]);
    expect(merged).toHaveLength(2);
    expect(merged[0]?.savedId).toBe("sp-tower");
    expect(merged[0]?.location.address).toBe("725 5th Ave, New York, NY");
    expect(merged[1]?.location.name).toBe("Beekman Tower");
    expect(merged[1]?.savedId).toBeUndefined();
  });
});
