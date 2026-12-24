import { describe, expect, it } from "vitest";
import type { SavedPlace } from "../api/types";
import type { TripDaySlot } from "./dates";
import {
  findExistingSavedPlace,
  findPlannedMatchesForPlace,
  formatPlaceSubtitle,
  formatPlannedDayBadge,
} from "./savedPlaces";

const samplePlace: SavedPlace = {
  id: "sp-1",
  tripId: "trip-1",
  location: {
    name: "Palace on the Isle",
    address: "Agrykola 1, Warsaw, Poland",
    latitude: 52.21512,
    longitude: 21.03528,
    metadata: { category: "Museum", sourceId: "osm-123" },
  },
  notes: "Arrive early before tour groups.",
  createdAt: "2026-12-01T10:00:00Z",
  updatedAt: "2026-12-01T10:00:00Z",
};

describe("savedPlaces helpers", () => {
  it("prevents duplicates by sourceId, exact coordinates, or near coordinates with matching name", () => {
    expect(
      findExistingSavedPlace(
        {
          name: "Palace on the Isle (Duplicate)",
          latitude: 52.21999,
          longitude: 21.03999,
          metadata: { sourceId: "osm-123" },
        },
        [samplePlace],
      )?.id,
    ).toBe("sp-1");

    expect(
      findExistingSavedPlace(
        {
          name: "Custom pin name",
          latitude: 52.21512,
          longitude: 21.03528,
        },
        [samplePlace],
      )?.id,
    ).toBe("sp-1");

    expect(
      findExistingSavedPlace(
        {
          name: "palace on the isle",
          latitude: 52.21525,
          longitude: 21.03535,
        },
        [samplePlace],
      )?.id,
    ).toBe("sp-1");

    expect(
      findExistingSavedPlace(
        {
          name: "Completely Different Place",
          latitude: 52.25,
          longitude: 21.05,
        },
        [samplePlace],
      ),
    ).toBeUndefined();
  });

  it("matches saved places against planned itinerary stops and formats day badges", () => {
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
            location: {
              name: "Palace on the Isle",
              latitude: 52.21512,
              longitude: 21.03528,
            },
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
        stops: [],
      },
    ];

    const matches = findPlannedMatchesForPlace(samplePlace, days);
    expect(matches).toHaveLength(1);
    expect(matches[0]?.day.dayNumber).toBe(1);
    expect(formatPlannedDayBadge(matches)).toBe("Day 1 · Dec 3");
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
