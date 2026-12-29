import { describe, expect, it } from "vitest";
import type { ItineraryStop, SavedPlace } from "../api/types";
import type { TripDaySlot } from "./dates";
import { dayColor } from "./mapDayComparison";
import { buildPlanModePins, buildSavedModePins } from "./mapPinLayout";
import { buildSavedPlaceEntries } from "./savedPlaces";

function makeStop(overrides: Partial<ItineraryStop> & { id: string; dayDate: string; title: string }): ItineraryStop {
  return {
    tripId: "trip-1",
    position: 0,
    category: "activity",
    bookings: [],
    createdAt: "2027-01-01T10:00:00Z",
    updatedAt: "2027-01-01T10:00:00Z",
    ...overrides,
  };
}

function makeSaved(overrides: Partial<SavedPlace> & { id: string; name: string; lat: number; lng: number }): SavedPlace {
  return {
    id: overrides.id,
    tripId: "trip-1",
    location: {
      name: overrides.name,
      latitude: overrides.lat,
      longitude: overrides.lng,
      metadata: overrides.location?.metadata,
      address: overrides.location?.address,
    },
    notes: overrides.notes,
    createdAt: "2027-01-01T10:00:00Z",
    updatedAt: "2027-01-01T10:00:00Z",
  };
}

describe("mapPinLayout", () => {
  it("merges multi-day visits at the same place into a single multi-color pin and prioritizes the selected visit", () => {
    const day1Stop = makeStop({
      id: "stop-d1",
      dayDate: "2027-05-14",
      title: "Hotel Riu Plaza",
      savedPlaceId: "sp-hotel",
      start: { date: "2027-05-14", time: "15:00" },
      location: {
        name: "Hotel Riu Plaza",
        latitude: 40.7602,
        longitude: -73.9889,
        metadata: {
          enrichment: { imageUrl: "https://upload.wikimedia.org/hotel.jpg" },
        },
      },
    });
    const day3Stop = makeStop({
      id: "stop-d3",
      dayDate: "2027-05-16",
      title: "Hotel Riu Plaza Checkout",
      savedPlaceId: "sp-hotel",
      start: { date: "2027-05-16", time: "10:00" },
      location: {
        name: "Hotel Riu Plaza",
        latitude: 40.7602,
        longitude: -73.9889,
      },
    });
    const days: TripDaySlot[] = [
      { date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [day1Stop] },
      { date: "2027-05-15", dayNumber: 2, isOutsideTripRange: false, stops: [] },
      { date: "2027-05-16", dayNumber: 3, isOutsideTripRange: false, stops: [day3Stop] },
    ];
    const savedHotel = makeSaved({
      id: "sp-hotel",
      name: "Hotel Riu Plaza",
      lat: 40.7602,
      lng: -73.9889,
    });

    const pins = buildPlanModePins({
      days,
      mapDays: days,
      comparing: true,
      continuationsByDate: new Map(),
      savedPlaces: [savedHotel],
      online: true,
    });

    // Only one unified pin: no duplicate saved pin and no overlapping day pins.
    expect(pins).toHaveLength(1);
    expect(pins[0]).toMatchObject({
      id: "stop-d1",
      label: "D1·1",
      overflowCount: 1,
      saved: true,
      savedPlaceId: "sp-hotel",
      imageUrl: "https://upload.wikimedia.org/hotel.jpg",
      dayColors: [dayColor(0), dayColor(2)],
    });
    expect(pins[0]?.occurrences).toHaveLength(2);

    // Selecting the Day 3 visit switches the active pin label/color to Day 3 while preserving the group.
    const selectedPins = buildPlanModePins({
      days,
      mapDays: days,
      comparing: true,
      continuationsByDate: new Map(),
      savedPlaces: [savedHotel],
      online: true,
      selectedStop: day3Stop,
      selection: { stopId: day3Stop.id, point: [-73.9889, 40.7602] },
    });
    expect(selectedPins).toHaveLength(1);
    expect(selectedPins[0]).toMatchObject({
      id: "stop-d3",
      label: "D3·1",
      color: dayColor(2),
      overflowCount: 1,
    });
  });

  it("formats two visits to the same place on a single day cleanly as '1, 3'", () => {
    const morning = makeStop({
      id: "stop-1",
      dayDate: "2027-05-14",
      title: "Central Park",
      location: { name: "Central Park", latitude: 40.7829, longitude: -73.9654 },
    });
    const lunch = makeStop({
      id: "stop-2",
      dayDate: "2027-05-14",
      title: "Chelsea Market",
      location: { name: "Chelsea Market", latitude: 40.7424, longitude: -74.0061 },
    });
    const evening = makeStop({
      id: "stop-3",
      dayDate: "2027-05-14",
      title: "Central Park",
      location: { name: "Central Park", latitude: 40.7829, longitude: -73.9654 },
    });
    const days: TripDaySlot[] = [
      { date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [morning, lunch, evening] },
    ];

    const pins = buildPlanModePins({
      days,
      mapDays: days,
      comparing: false,
      continuationsByDate: new Map(),
      savedPlaces: [],
      online: true,
    });

    expect(pins).toHaveLength(2);
    expect(pins.find((pin) => pin.title === "Central Park")).toMatchObject({
      label: "1, 3",
      overflowCount: undefined,
    });
  });

  it("shows unplanned saved places alongside itinerary stops in Plan mode and enriches stop photos from linked saved places", () => {
    const savedLinked = makeSaved({
      id: "sp-linked",
      name: "Empire State Building",
      lat: 40.7484,
      lng: -73.9857,
      location: {
        name: "Empire State Building",
        latitude: 40.7484,
        longitude: -73.9857,
        metadata: {
          enrichment: { imageUrl: "https://upload.wikimedia.org/esb.jpg" },
        },
      },
    });
    const savedUnplanned = makeSaved({
      id: "sp-unplanned",
      name: "The Met",
      lat: 40.7794,
      lng: -73.9632,
      location: {
        name: "The Met",
        latitude: 40.7794,
        longitude: -73.9632,
        metadata: {
          category: "Museum",
          enrichment: { imageUrl: "https://upload.wikimedia.org/met.jpg" },
        },
      },
    });
    const stop = makeStop({
      id: "stop-esb",
      dayDate: "2027-05-14",
      title: "Empire State Sunset",
      savedPlaceId: "sp-linked",
      location: { name: "Empire State Building", latitude: 40.7484, longitude: -73.9857 },
    });
    const days: TripDaySlot[] = [
      { date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [stop] },
    ];

    const pins = buildPlanModePins({
      days,
      mapDays: days,
      comparing: false,
      continuationsByDate: new Map(),
      savedPlaces: [savedLinked, savedUnplanned],
      online: true,
    });

    expect(pins).toHaveLength(2);
    expect(pins.find((pin) => pin.id === "stop-esb")).toMatchObject({
      saved: true,
      imageUrl: "https://upload.wikimedia.org/esb.jpg",
      label: "1",
    });
    expect(pins.find((pin) => pin.id === "saved:sp-unplanned")).toMatchObject({
      saved: true,
      subtleSaved: true,
      cluster: true,
      imageUrl: "https://upload.wikimedia.org/met.jpg",
    });
  });

  it("includes photos and scheduled stop badges on Saved mode pins", () => {
    const saved = makeSaved({
      id: "sp-met",
      name: "The Met",
      lat: 40.7794,
      lng: -73.9632,
      location: {
        name: "The Met",
        latitude: 40.7794,
        longitude: -73.9632,
        metadata: {
          category: "Museum",
          enrichment: { imageUrl: "https://upload.wikimedia.org/met.jpg" },
        },
      },
    });
    const stop = makeStop({
      id: "stop-met",
      dayDate: "2027-05-15",
      title: "The Met",
      savedPlaceId: "sp-met",
      location: { name: "The Met", latitude: 40.7794, longitude: -73.9632 },
    });
    const days: TripDaySlot[] = [
      { date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [] },
      { date: "2027-05-15", dayNumber: 2, isOutsideTripRange: false, stops: [stop] },
    ];
    const entries = buildSavedPlaceEntries([saved], days, []);

    const pins = buildSavedModePins({
      filteredSavedEntries: entries,
      days,
      online: true,
    });

    expect(pins).toHaveLength(1);
    expect(pins[0]).toMatchObject({
      id: "saved:sp-met",
      saved: true,
      imageUrl: "https://upload.wikimedia.org/met.jpg",
      label: "D2·1",
      color: dayColor(1),
      dayColors: [dayColor(1)],
      cluster: false,
    });
  });
});
