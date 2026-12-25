import { describe, expect, it } from "vitest";
import type { PlaceCollection, SavedPlace } from "../api/types";
import type { TripDaySlot } from "./dates";
import {
  buildSavedPlaceEntries,
  computeSavedFilterCounts,
  filterSavedPlaceEntries,
  findExistingSavedPlace,
  findPlannedMatchesForPlace,
  findSuggestedMatchesForPlace,
  formatPlaceSubtitle,
  formatPlannedDayBadge,
  formatPlannedVisitChip,
} from "./savedPlaces";

const samplePlace: SavedPlace = {
  id: "sp-1",
  tripId: "trip-1",
  location: {
    name: "Palace on the Isle",
    address: "Agrykola 1, Warsaw, Poland",
    latitude: 52.21512,
    longitude: 21.03528,
    metadata: { category: "Museum", source: "openfreemap", sourceId: "osm-123" },
  },
  notes: "Arrive early before tour groups.",
  createdAt: "2026-12-01T10:00:00Z",
  updatedAt: "2026-12-01T10:00:00Z",
};

const sampleCafe: SavedPlace = {
  id: "sp-2",
  tripId: "trip-1",
  location: {
    name: "Cafe Bristol",
    address: "Krakowskie Przedmiescie 42, Warsaw",
    latitude: 52.2423,
    longitude: 21.0156,
    metadata: { category: "Cafe" },
  },
  notes: "Good morning espresso.",
  createdAt: "2026-12-01T11:00:00Z",
  updatedAt: "2026-12-01T11:00:00Z",
};

describe("savedPlaces helpers", () => {
  it("prevents duplicates by sourceId or exact coords with matching name, without silently merging distinct venues", () => {
    expect(
      findExistingSavedPlace(
        {
          name: "Palace on the Isle (Duplicate)",
          latitude: 52.21999,
          longitude: 21.03999,
          metadata: { source: "openfreemap", sourceId: "osm-123" },
        },
        [samplePlace],
      )?.id,
    ).toBe("sp-1");

    // Same coordinates with a different venue name must NOT silently merge.
    expect(
      findExistingSavedPlace(
        {
          name: "Cafe Inside the Palace",
          latitude: 52.21512,
          longitude: 21.03528,
        },
        [samplePlace],
      ),
    ).toBeUndefined();

    // Exact coordinates with matching name matches.
    expect(
      findExistingSavedPlace(
        {
          name: "palace on the isle",
          latitude: 52.21512,
          longitude: 21.03528,
        },
        [samplePlace],
      )?.id,
    ).toBe("sp-1");

    // Near coordinates alone without exact match or provider ID does not merge.
    expect(
      findExistingSavedPlace(
        {
          name: "palace on the isle",
          latitude: 52.21525,
          longitude: 21.03535,
        },
        [samplePlace],
      ),
    ).toBeUndefined();

    // Generic dropped pins never merge silently.
    expect(
      findExistingSavedPlace(
        {
          name: "Dropped pin",
          latitude: 52.21512,
          longitude: 21.03528,
        },
        [
          {
            ...samplePlace,
            location: { ...samplePlace.location, name: "Dropped pin", metadata: undefined },
          },
        ],
      ),
    ).toBeUndefined();
  });

  it("matches saved places by explicit savedPlaceId and surfaces legacy provider-id matches as suggestions only", () => {
    const days: TripDaySlot[] = [
      {
        date: "2026-12-03",
        dayNumber: 1,
        isOutsideTripRange: false,
        stops: [
          {
            id: "stop-1",
            tripId: "trip-1",
            dayDate: "2026-12-03",
            position: 0,
            category: "activity",
            title: "Palace on the Isle",
            savedPlaceId: "sp-1",
            start: { date: "2026-12-03", time: "10:00", timeZone: "Europe/Warsaw" },
            location: {
              name: "Palace on the Isle",
              latitude: 52.21512,
              longitude: 21.03528,
            },
            bookings: [],
            createdAt: "2026-12-01T10:00:00Z",
            updatedAt: "2026-12-01T10:00:00Z",
          },
          {
            id: "stop-2",
            tripId: "trip-1",
            dayDate: "2026-12-03",
            position: 1,
            category: "activity",
            title: "Palace Sunset Walk",
            savedPlaceId: "sp-1",
            bookings: [],
            createdAt: "2026-12-01T10:00:00Z",
            updatedAt: "2026-12-01T10:00:00Z",
          },
        ],
      },
      {
        date: "2026-12-04",
        dayNumber: 2,
        isOutsideTripRange: false,
        stops: [
          {
            id: "stop-legacy",
            tripId: "trip-1",
            dayDate: "2026-12-04",
            position: 0,
            category: "activity",
            title: "Unlinked Legacy Stop",
            location: {
              name: "Palace on the Isle",
              latitude: 52.21512,
              longitude: 21.03528,
              metadata: { source: "openfreemap", sourceId: "osm-123" },
            },
            bookings: [],
            createdAt: "2026-12-01T10:00:00Z",
            updatedAt: "2026-12-01T10:00:00Z",
          },
          {
            id: "stop-prox",
            tripId: "trip-1",
            dayDate: "2026-12-04",
            position: 1,
            category: "food",
            title: "Nearby Restaurant",
            location: {
              name: "Nearby Restaurant",
              latitude: 52.21512,
              longitude: 21.03528,
            },
            bookings: [],
            createdAt: "2026-12-01T10:00:00Z",
            updatedAt: "2026-12-01T10:00:00Z",
          },
        ],
      },
    ];

    const matches = findPlannedMatchesForPlace(samplePlace, days);
    expect(matches.map((m) => m.stop.id)).toEqual(["stop-1", "stop-2"]);
    expect(formatPlannedVisitChip(matches[0]!)).toBe("Day 1 · 10:00");
    expect(formatPlannedVisitChip(matches[1]!)).toBe("Day 1 · Dec 3");
    expect(formatPlannedDayBadge(matches)).toBe("Day 1 · 10:00 +1");

    const suggestions = findSuggestedMatchesForPlace(samplePlace, days);
    expect(suggestions.map((m) => m.stop.id)).toEqual(["stop-legacy"]);
  });

  it("computes counts and filters saved places by collections, unfiled, planned state, category, and search", () => {
    const collections: PlaceCollection[] = [
      { id: "col-rainy", name: "Rainy day", placeIds: ["sp-1"] },
      { id: "col-empty", name: "Empty list", placeIds: [] },
    ];
    const days: TripDaySlot[] = [
      {
        date: "2026-12-03",
        dayNumber: 1,
        isOutsideTripRange: false,
        stops: [
          {
            id: "stop-1",
            tripId: "trip-1",
            dayDate: "2026-12-03",
            position: 0,
            category: "activity",
            title: "Palace visit",
            savedPlaceId: "sp-1",
            bookings: [],
            createdAt: "2026-12-01T10:00:00Z",
            updatedAt: "2026-12-01T10:00:00Z",
          },
        ],
      },
    ];

    const entries = buildSavedPlaceEntries([samplePlace, sampleCafe], days, collections);
    const counts = computeSavedFilterCounts(entries, collections);
    expect(counts.all).toBe(2);
    expect(counts.planned).toBe(1);
    expect(counts.unplanned).toBe(1);
    expect(counts.unfiled).toBe(1);
    expect(counts.collections.get("col-rainy")).toBe(1);
    expect(counts.collections.get("col-empty")).toBe(0);
    expect(counts.categories).toEqual([
      ["Food", 1],
      ["Sights", 1],
    ]);

    expect(filterSavedPlaceEntries(entries, "unfiled", "").map((e) => e.place.id)).toEqual(["sp-2"]);
    expect(filterSavedPlaceEntries(entries, "planned", "").map((e) => e.place.id)).toEqual(["sp-1"]);
    expect(filterSavedPlaceEntries(entries, "collection:col-rainy", "").map((e) => e.place.id)).toEqual(["sp-1"]);
    expect(filterSavedPlaceEntries(entries, "category:Food", "").map((e) => e.place.id)).toEqual(["sp-2"]);
    expect(filterSavedPlaceEntries(entries, "all", "rainy").map((e) => e.place.id)).toEqual(["sp-1"]);
  });

  it("formats place subtitle cleanly with category, address, or coordinate fallback", () => {
    expect(formatPlaceSubtitle(samplePlace.location)).toBe(
      "Museum · Agrykola 1, Warsaw, Poland",
    );
    expect(
      formatPlaceSubtitle({
        name: "Dropped pin",
        latitude: 52.21512,
        longitude: 21.03528,
      }),
    ).toBe("52.21512, 21.03528");
  });
});
