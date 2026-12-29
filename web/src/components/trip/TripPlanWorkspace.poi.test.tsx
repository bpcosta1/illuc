import { useState } from "react";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { IllucApiClient } from "../../api/client";
import type { ItineraryStop, PinnedLocation, PlaceCollection, SavedPlace, TripSnapshot } from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import type { TravelLeg } from "../../lib/useDayTravel";
import { ThemeProvider } from "../../lib/theme";
import type { MapLines, MapPin, MapViewportSnapshot } from "../maps/MapCanvas";
import type { PoiVisual } from "../../lib/mapPoi";
import { TripPlanWorkspace } from "./TripPlanWorkspace";

let capturedPins: MapPin[] = [];
let capturedLines: MapLines | undefined;
let capturedOnSelectMapPoi: ((location: PinnedLocation, visual?: PoiVisual) => void) | undefined;
let capturedOnPin: ((point: [number, number]) => void) | undefined;
let capturedOnSelect: ((id: string) => void) | undefined;
let capturedOnVisibleLandmarksChange: ((landmarks: PinnedLocation[]) => void) | undefined;
let capturedOnViewportChange: ((viewport: MapViewportSnapshot) => void) | undefined;

vi.mock("../maps/MapCanvas", () => ({
  MapCanvas: ({
    pins,
    lines,
    onSelectMapPoi,
    onPin,
    onSelect,
    onVisibleLandmarksChange,
    onViewportChange,
  }: {
    pins: MapPin[];
    lines?: MapLines;
    onSelectMapPoi?: (location: PinnedLocation, visual?: PoiVisual) => void;
    onPin?: (point: [number, number]) => void;
    onSelect?: (id: string) => void;
    onVisibleLandmarksChange?: (landmarks: PinnedLocation[]) => void;
    onViewportChange?: (viewport: MapViewportSnapshot) => void;
  }) => {
    capturedPins = pins;
    capturedLines = lines;
    capturedOnSelectMapPoi = onSelectMapPoi;
    capturedOnPin = onPin;
    capturedOnSelect = onSelect;
    capturedOnVisibleLandmarksChange = onVisibleLandmarksChange;
    capturedOnViewportChange = onViewportChange;
    return (
      <div data-testid="mock-map-canvas">
        <button
          type="button"
          onClick={() =>
            onSelectMapPoi?.(
              {
                name: "Warszawa Zachodnia WKD",
                latitude: 52.21946,
                longitude: 20.96557,
                metadata: { category: "Halt", source: "openfreemap" },
              },
              { symbol: "rail", group: "Transit" },
            )
          }
        >
          Trigger POI click
        </button>
        <button
          type="button"
          onClick={() => onPin?.([21.03528, 52.21512])}
        >
          Trigger Pin drop
        </button>
      </div>
    );
  },
}));

const baseSnapshot: TripSnapshot = {
  trip: {
    id: "trip-1",
    title: "Warsaw Weekend",
    homeTimeZone: "Europe/Warsaw",
    startDate: "2027-05-14",
    endDate: "2027-05-16",
    revision: 1,
    createdAt: "2027-01-01T10:00:00Z",
    updatedAt: "2027-01-01T10:00:00Z",
    role: "owner",
    memberCount: 1,
  },
  days: [
    { date: "2027-05-14", stops: [] },
    { date: "2027-05-15", stops: [] },
    { date: "2027-05-16", stops: [] },
  ],
  savedPlaces: [],
  savedRoutes: [],
  generatedAt: "2027-01-01T10:00:00Z",
  snapshotVersion: 1,
};

function renderWorkspace(options?: {
  days?: TripDaySlot[];
  initialSavedPlaces?: SavedPlace[];
  initialCollections?: PlaceCollection[];
  panelMode?: "itinerary" | "saved";
  reverseGeocoding?: boolean;
  placeDetails?: boolean;
  routingEnabled?: boolean;
  travelLegs?: Record<string, TravelLeg>;
  onSetTravelMode?: (
    fromEndpoint: string,
    mode: "walking" | "cycling" | "driving" | "transit" | "skip",
    manualDurationMinutes?: number | null,
    toEndpoint?: string,
  ) => void;
  onAddLocation?: (location: PinnedLocation, dayDate: string) => void;
  onHideMap?: () => void;
  reverseMapLocation?: IllucApiClient["reverseMapLocation"];
  getMapPlaceDetail?: IllucApiClient["getMapPlaceDetail"];
  discoverMapLandmarks?: IllucApiClient["discoverMapLandmarks"];
}) {
  capturedPins = [];
  capturedLines = undefined;
  capturedOnSelectMapPoi = undefined;
  capturedOnPin = undefined;
  capturedOnSelect = undefined;
  capturedOnVisibleLandmarksChange = undefined;
  capturedOnViewportChange = undefined;
  let idCounter = 1;

  const days: TripDaySlot[] = options?.days ?? [
    { date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [] },
    { date: "2027-05-15", dayNumber: 2, isOutsideTripRange: false, stops: [] },
    { date: "2027-05-16", dayNumber: 3, isOutsideTripRange: false, stops: [] },
  ];

  let currentSnapshot: TripSnapshot = {
    ...baseSnapshot,
    days: days.map((slot) => ({
      date: slot.date,
      title: slot.title ?? null,
      notes: slot.notes ?? null,
      stops: [...slot.stops],
    })),
    savedPlaces: [...(options?.initialSavedPlaces ?? [])],
    collections: [...(options?.initialCollections ?? [])],
  };

  const onAddLocation = options?.onAddLocation ?? vi.fn();
  const onHideMap = options?.onHideMap ?? vi.fn();
  const onSetTravelMode = options?.onSetTravelMode ?? vi.fn();

  const writeSavedPlace = vi.fn().mockImplementation(async (_tripId, body, placeId?: string) => {
    const now = `2027-01-01T10:0${idCounter}:00Z`;
    const id = placeId ?? `saved-${idCounter++}`;
    const savedPlace: SavedPlace = {
      id,
      tripId: currentSnapshot.trip.id,
      location: body.location,
      notes: body.notes ?? null,
      createdAt: now,
      updatedAt: now,
    };
    const existing = currentSnapshot.savedPlaces ?? [];
    const nextPlaces = placeId
      ? existing.map((item) => (item.id === placeId ? savedPlace : item))
      : [...existing, savedPlace];
    currentSnapshot = {
      ...currentSnapshot,
      trip: { ...currentSnapshot.trip, revision: currentSnapshot.trip.revision + 1 },
      savedPlaces: nextPlaces,
    };
    return { savedPlace, snapshot: currentSnapshot };
  });

  const deleteSavedPlace = vi.fn().mockImplementation(async (_tripId, placeId: string) => {
    currentSnapshot = {
      ...currentSnapshot,
      trip: { ...currentSnapshot.trip, revision: currentSnapshot.trip.revision + 1 },
      savedPlaces: (currentSnapshot.savedPlaces ?? []).filter((item) => item.id !== placeId),
      collections: (currentSnapshot.collections ?? []).map((col) => ({
        ...col,
        placeIds: col.placeIds.filter((id) => id !== placeId),
      })),
    };
    return currentSnapshot;
  });

  const addSavedPlaceToItinerary = vi.fn().mockImplementation(
    async (_tripId, placeId: string, body: { dayDate: string; copyNotes?: boolean }) => {
      const place = (currentSnapshot.savedPlaces ?? []).find((item) => item.id === placeId)!;
      const stop: ItineraryStop = {
        id: `stop-${idCounter++}`,
        tripId: currentSnapshot.trip.id,
        dayDate: body.dayDate,
        position: 0,
        category: "activity" as const,
        title: place.location.name,
        savedPlaceId: place.id,
        location: place.location,
        notes: body.copyNotes ? (place.notes ?? null) : null,
        bookings: [],
        createdAt: "2027-01-01T10:00:00Z",
        updatedAt: "2027-01-01T10:00:00Z",
      };
      currentSnapshot = {
        ...currentSnapshot,
        trip: { ...currentSnapshot.trip, revision: currentSnapshot.trip.revision + 1 },
        days: currentSnapshot.days.map((day) =>
          day.date === body.dayDate ? { ...day, stops: [...day.stops, stop] } : day,
        ),
      };
      return { stop, snapshot: currentSnapshot };
    },
  );

  const createCollection = vi.fn().mockImplementation(
    async (_tripId, body: { name: string; placeIds?: string[] }) => {
      const created: PlaceCollection = {
        id: `col-${idCounter++}`,
        name: body.name,
        placeIds: [...(body.placeIds ?? [])],
      };
      currentSnapshot = {
        ...currentSnapshot,
        trip: { ...currentSnapshot.trip, revision: currentSnapshot.trip.revision + 1 },
        collections: [...(currentSnapshot.collections ?? []), created],
      };
      return currentSnapshot;
    },
  );

  const updateCollection = vi.fn().mockImplementation(
    async (_tripId, collectionId: string, body: { name: string; placeIds?: string[] }) => {
      currentSnapshot = {
        ...currentSnapshot,
        trip: { ...currentSnapshot.trip, revision: currentSnapshot.trip.revision + 1 },
        collections: (currentSnapshot.collections ?? []).map((col) =>
          col.id === collectionId
            ? { ...col, name: body.name, placeIds: [...(body.placeIds ?? col.placeIds)] }
            : col,
        ),
      };
      return currentSnapshot;
    },
  );

  const deleteCollection = vi.fn().mockImplementation(async (_tripId, collectionId: string) => {
    currentSnapshot = {
      ...currentSnapshot,
      trip: { ...currentSnapshot.trip, revision: currentSnapshot.trip.revision + 1 },
      collections: (currentSnapshot.collections ?? []).filter((col) => col.id !== collectionId),
    };
    return currentSnapshot;
  });

  const api = {
    reverseMapLocation:
      options?.reverseMapLocation ??
      vi.fn().mockResolvedValue({
        results: [
          {
            name: "Warszawa Zachodnia WKD",
            address: "Aleje Jerozolimskie 144, Warszawa",
            latitude: 52.21946,
            longitude: 20.96557,
          },
        ],
      }),
    getMapPlaceDetail: options?.getMapPlaceDetail ?? vi.fn().mockRejectedValue(new Error("not found")),
    discoverMapLandmarks: options?.discoverMapLandmarks ?? vi.fn().mockResolvedValue({ results: [] }),
    writeSavedPlace,
    deleteSavedPlace,
    addSavedPlaceToItinerary,
    createCollection,
    updateCollection,
    deleteCollection,
  } as unknown as IllucApiClient;

  function Harness() {
    const [snapshot, setSnapshot] = useState<TripSnapshot>(currentSnapshot);
    const syncedDays = days.map((slot) => ({
      ...slot,
      stops: snapshot.days.find((d) => d.date === slot.date)?.stops ?? slot.stops,
    }));
    return (
      <ThemeProvider>
        <TripPlanWorkspace
          api={api}
          panelMode={options?.panelMode}
          onHideMap={onHideMap}
          onSilentSnapshot={setSnapshot}
          config={{
            style: {
              mode: "openfreemap",
              url: "https://tiles.openfreemap.org/styles/liberty",
              attribution: ["OpenFreeMap", "© OpenMapTiles", "© OpenStreetMap contributors"],
            },
            capabilities: {
              geocoding: true,
              autocomplete: true,
              reverseGeocoding: options?.reverseGeocoding ?? true,
              places: options?.placeDetails ?? false,
              placeDetails: options?.placeDetails ?? false,
              placeEnrichment: options?.placeDetails ?? false,
              routing: options?.routingEnabled ?? false,
              optimizationPreview: false,
              savedPlaces: true,
              savedRoutes: true,
              manualPins: true,
            },
          }}
          retryConfig={vi.fn()}
          snapshot={snapshot}
          days={syncedDays}
          selectedDay="2027-05-14"
          defaultDay="2027-05-14"
          online
          busy={false}
          canEdit
          wide
          basemap
          onToggleBasemap={vi.fn()}
          travelLegs={options?.travelLegs}
          autoTravelEnabled={options?.routingEnabled ?? false}
          onSetTravelMode={onSetTravelMode}
          write={async (fn) => {
            const next = await fn();
            setSnapshot(next);
            return true;
          }}
          onConflict={vi.fn()}
          onSelectDay={vi.fn()}
          onMapSelect={vi.fn()}
          onClearSelection={vi.fn()}
          onViewStopInItinerary={vi.fn()}
          onAddStop={vi.fn()}
          onEditStop={vi.fn()}
          onMoveUpStop={vi.fn()}
          onMoveDownStop={vi.fn()}
          onReorderStop={vi.fn()}
          onMoveDayStop={vi.fn()}
          onDeleteStop={vi.fn()}
          onLocate={vi.fn()}
          onEditLocation={vi.fn()}
          onAddLocation={onAddLocation}
          onAddedSavedPlace={vi.fn()}
        />
      </ThemeProvider>
    );
  }

  render(<Harness />);
  return {
    onAddLocation,
    onHideMap,
    onSetTravelMode,
    api,
    writeSavedPlace,
    deleteSavedPlace,
    addSavedPlaceToItinerary,
    createCollection,
    updateCollection,
    deleteCollection,
  };
}

describe("TripPlanWorkspace POI marker, instant save, and Saved places split view", () => {
  it("automatically resolves address on POI click and supports day picker", async () => {
    const user = userEvent.setup();
    const onAddLocation = vi.fn();
    renderWorkspace({ onAddLocation });

    await user.click(screen.getByRole("button", { name: "Trigger POI click" }));
    expect(capturedOnSelectMapPoi).toBeDefined();

    const poiPin = capturedPins.find((pin) => pin.id === "place");
    expect(poiPin).toMatchObject({
      title: "Warszawa Zachodnia WKD",
      color: "#111111",
      variant: "poi",
      poiSymbol: "rail",
      saved: false,
    });

    const dock = screen.getByRole("region", { name: "Selected place details" });
    expect(within(dock).getByText("Warszawa Zachodnia WKD")).toBeVisible();
    expect(within(dock).getByText("Transit")).toBeVisible();
    expect(within(dock).getByText("Halt")).toBeVisible();

    expect(dock.querySelector("img")).toBeNull();
    expect(dock.querySelector('[data-category="transit"] svg')).toBeInTheDocument();
    expect(within(dock).getByRole("button", { name: "Save place" })).toHaveTextContent("Save");
    // Keep the address available on hover without adding a third line.
    expect(await within(dock).findByTitle("Aleje Jerozolimskie 144, Warszawa")).toBeVisible();
    expect(within(dock).queryByRole("button", { name: "Look up address" })).not.toBeInTheDocument();

    const addToDay = within(dock).getByRole("button", { name: "Add to day" });
    expect(addToDay).toHaveAttribute("aria-haspopup", "menu");
    await user.click(addToDay);

    const dayMenu = within(dock).getByRole("menu", { name: "Choose itinerary day" });
    await user.click(within(dayMenu).getByRole("menuitem", { name: /Day 2/i }));
    expect(onAddLocation).toHaveBeenCalledWith(
      expect.objectContaining({
        name: "Warszawa Zachodnia WKD",
        address: "Aleje Jerozolimskie 144, Warszawa",
      }),
      "2027-05-15",
    );
    expect(screen.queryByRole("region", { name: "Selected place details" })).not.toBeInTheDocument();
  });

  it("saves instantly in one click with Undo toast and reveals Edit details without a save modal", async () => {
    const user = userEvent.setup();
    const { writeSavedPlace, deleteSavedPlace } = renderWorkspace();

    await user.click(screen.getByRole("button", { name: "Trigger POI click" }));
    const dock = screen.getByRole("region", { name: "Selected place details" });
    await within(dock).findByTitle("Aleje Jerozolimskie 144, Warszawa");

    await user.click(within(dock).getByRole("button", { name: "Save place" }));

    expect(writeSavedPlace).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(await within(dock).findByRole("button", { name: "Saved" })).toHaveAttribute("aria-pressed", "true");
    expect(within(dock).getByRole("button", { name: "Edit details" })).toBeVisible();

    // Map pin switches to saved bookmark state
    expect(capturedPins.find((pin) => pin.id === "saved:saved-1")).toMatchObject({
      title: "Warszawa Zachodnia WKD",
      saved: true,
    });

    // Undo toast appears and restores unsaved state when clicked
    expect(screen.getByText("Saved to Warsaw Weekend")).toBeVisible();
    await user.click(screen.getByRole("button", { name: "Undo" }));
    expect(deleteSavedPlace).toHaveBeenCalledTimes(1);
    expect(await within(dock).findByRole("button", { name: "Save place" })).toBeVisible();

    // Save again and open Edit details to customize name & notes
    await user.click(within(dock).getByRole("button", { name: "Save place" }));
    await within(dock).findByRole("button", { name: "Edit details" });
    await user.click(within(dock).getByRole("button", { name: "Edit details" }));
    const dialog = screen.getByRole("dialog", { name: "Edit saved place" });
    expect(within(dialog).getByLabelText("Place name")).toHaveValue("Warszawa Zachodnia WKD");
    expect(within(dialog).getByLabelText("Address")).toHaveValue("Aleje Jerozolimskie 144, Warszawa");
  });

  it("allows saving immediately while reverse geocoding is still loading and enriches address afterward", async () => {
    const user = userEvent.setup();
    let resolveLookup!: (value: { results: PinnedLocation[] }) => void;
    const pendingLookup = new Promise<{ results: PinnedLocation[] }>((resolve) => {
      resolveLookup = resolve;
    });
    const { writeSavedPlace } = renderWorkspace({
      reverseMapLocation: vi.fn().mockReturnValue(pendingLookup),
    });

    await user.click(screen.getByRole("button", { name: "Trigger POI click" }));
    const dock = screen.getByRole("region", { name: "Selected place details" });
    expect(within(dock).getByText("Halt")).toBeVisible();
    expect(within(dock).queryByText("Finding address...")).not.toBeInTheDocument();

    // Save right away before address resolves
    await user.click(within(dock).getByRole("button", { name: "Save place" }));
    expect(await within(dock).findByRole("button", { name: "Saved" })).toBeVisible();
    expect(writeSavedPlace).toHaveBeenCalledTimes(1);

    // Address finishes loading -> silently enriches saved place
    resolveLookup({
      results: [
        {
          name: "Warszawa Zachodnia WKD",
          address: "Aleje Jerozolimskie 144, Warszawa",
          latitude: 52.21946,
          longitude: 20.96557,
        },
      ],
    });
    expect(await within(dock).findByTitle("Aleje Jerozolimskie 144, Warszawa")).toBeVisible();
    await waitFor(() => expect(writeSavedPlace).toHaveBeenCalledTimes(2));
  });

  it("recognizes already-saved places and prevents duplicate saves", async () => {
    const user = userEvent.setup();
    const { writeSavedPlace } = renderWorkspace({
      initialSavedPlaces: [
        {
          id: "existing-1",
          tripId: "trip-1",
          location: {
            name: "Warszawa Zachodnia WKD",
            address: "Aleje Jerozolimskie 144, Warszawa",
            latitude: 52.21946,
            longitude: 20.96557,
            metadata: { category: "Halt", source: "openfreemap" },
          },
          notes: "Platform 1",
          createdAt: "2027-01-01T10:00:00Z",
          updatedAt: "2027-01-01T10:00:00Z",
        },
      ],
    });

    await user.click(screen.getByRole("button", { name: "Trigger POI click" }));
    const dock = screen.getByRole("region", { name: "Selected place details" });
    expect(within(dock).getByRole("button", { name: "Saved" })).toBeVisible();
    expect(within(dock).queryByRole("button", { name: "Save place" })).not.toBeInTheDocument();
    expect(writeSavedPlace).not.toHaveBeenCalled();
  });

  it("drops a pin with automatic reverse geocoding and falls back to Dropped pin when address is unavailable", async () => {
    const user = userEvent.setup();
    const { writeSavedPlace } = renderWorkspace({
      reverseMapLocation: vi.fn().mockResolvedValue({ results: [] }),
    });

    await user.click(screen.getByRole("button", { name: "Trigger Pin drop" }));
    expect(capturedOnPin).toBeDefined();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();

    const dock = screen.getByRole("region", { name: "Selected place details" });
    expect(within(dock).getByText("Dropped pin")).toBeVisible();
    expect(await within(dock).findByText("52.21512, 21.03528")).toBeVisible();

    await user.click(within(dock).getByRole("button", { name: "Save place" }));
    expect(writeSavedPlace).toHaveBeenCalledWith(
      "trip-1",
      expect.objectContaining({
        location: expect.objectContaining({
          name: "Dropped pin",
          latitude: 52.21512,
          longitude: 21.03528,
        }),
      }),
    );
  });

  it("renders Saved places split view with bookmark pins, filter pills, and Hide map action", async () => {
    const user = userEvent.setup();
    const onHideMap = vi.fn();
    const { addSavedPlaceToItinerary } = renderWorkspace({
      panelMode: "saved",
      onHideMap,
      initialSavedPlaces: [
        {
          id: "sp-1",
          tripId: "trip-1",
          location: {
            name: "Palace on the Isle",
            address: "Agrykola 1, Warsaw",
            latitude: 52.21512,
            longitude: 21.03528,
            metadata: { category: "Museum" },
          },
          notes: "Walk through Lazienki Park",
          createdAt: "2027-01-01T10:00:00Z",
          updatedAt: "2027-01-01T10:00:00Z",
        },
      ],
    });

    const panel = screen.getByRole("complementary", { name: "Saved places" });
    expect(within(panel).getByText("Palace on the Isle")).toBeVisible();
    expect(panel.querySelector("img")).toBeNull();
    expect(within(panel).getByRole("button", { name: "All 1" })).toHaveAttribute("aria-pressed", "true");
    expect(capturedPins.find((pin) => pin.id === "saved:sp-1")).toMatchObject({
      title: "Palace on the Isle",
      saved: true,
    });

    await user.click(within(panel).getByRole("button", { name: "Add to day" }));
    await user.click(within(panel).getByRole("menuitem", { name: /Day 1/i }));
    expect(addSavedPlaceToItinerary).toHaveBeenCalledWith(
      "trip-1",
      "sp-1",
      expect.objectContaining({ dayDate: "2027-05-14", copyNotes: false }),
    );
    expect(await within(panel).findByRole("button", { name: /Day 1 · May 14/i })).toBeVisible();

    expect(within(panel).queryByRole("button", { name: "Hide map" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Hide map" }));
    expect(onHideMap).toHaveBeenCalledTimes(1);
  });

  it("renders inline travel legs and routed map geometry without straight-line fallbacks", async () => {
    const user = userEvent.setup();
    const stopA: ItineraryStop = {
      id: "stop-a",
      tripId: "trip-1",
      dayDate: "2027-05-14",
      position: 0,
      category: "activity",
      title: "Royal Castle",
      location: { name: "Royal Castle", latitude: 52.2479, longitude: 21.0144 },
      bookings: [],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    };
    const stopB: ItineraryStop = {
      id: "stop-b",
      tripId: "trip-1",
      dayDate: "2027-05-14",
      position: 1,
      category: "food",
      title: "Old Town Cafe",
      location: { name: "Old Town Cafe", latitude: 52.2498, longitude: 21.0122 },
      bookings: [],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    };

    // Without routed legs, no straight-line features are drawn on the map.
    const unrouted = renderWorkspace({
      days: [{ date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [stopA, stopB] }],
    });
    expect(capturedLines?.features).toEqual([]);
    expect(screen.queryByRole("img")).not.toBeInTheDocument();

    // Re-render with routed travel leg geometry from useDayTravel.
    document.body.innerHTML = "";
    const onSetTravelMode = vi.fn();
    renderWorkspace({
      routingEnabled: true,
      days: [{ date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [stopA, stopB] }],
      onSetTravelMode,
      travelLegs: {
        "stop-a": {
          date: "2027-05-14",
          fromEndpoint: "stop:stop-a",
          toEndpoint: "stop:stop-b",
          fromTitle: stopA.title,
          toTitle: stopB.title,
          mode: "walking",
          toStopId: "stop-b",
          durationSeconds: 480,
          distanceMeters: 620,
          status: "estimated",
          route: {
            order: [0, 1],
            distanceMeters: 620,
            durationSeconds: 480,
            geometry: {
              type: "MultiLineString",
              coordinates: [
                [
                  [21.0144, 52.2479],
                  [21.0135, 52.2488],
                  [21.0122, 52.2498],
                ],
              ],
            },
            legs: [{ fromIndex: 0, toIndex: 1, distanceMeters: 620, durationSeconds: 480 }],
            attribution: ["OpenRouteService"],
          },
        },
      },
    });

    expect(unrouted.api).toBeDefined();
    expect(capturedLines?.features).toHaveLength(1);
    expect(capturedLines?.features[0]?.properties?.offset).toBe(0);
    const itineraryPanel = screen.getByRole("complementary", { name: "Days" });
    expect(within(itineraryPanel).getByText(/8 min walk/i)).toBeVisible();
    expect(within(itineraryPanel).getByText(/620 m/i)).toBeVisible();

    await user.click(within(itineraryPanel).getByRole("button", { name: /Travel from Royal Castle to Old Town Cafe/i }));
    await user.click(screen.getByRole("menuitemradio", { name: "Driving" }));
    expect(onSetTravelMode).toHaveBeenCalledWith("stop:stop-a", "driving", null, "stop:stop-b");
  });

  it("supports creating collections, filtering by collection, and removing a place from a collection without unsaving", async () => {
    const user = userEvent.setup();
    const { updateCollection, deleteSavedPlace } = renderWorkspace({
      panelMode: "saved",
      initialSavedPlaces: [
        {
          id: "sp-1",
          tripId: "trip-1",
          location: {
            name: "Palace on the Isle",
            address: "Agrykola 1, Warsaw",
            latitude: 52.21512,
            longitude: 21.03528,
            metadata: { category: "Museum" },
          },
          createdAt: "2027-01-01T10:00:00Z",
          updatedAt: "2027-01-01T10:00:00Z",
        },
      ],
      initialCollections: [
        { id: "col-rainy", name: "Rainy day", placeIds: ["sp-1"] },
      ],
    });

    const panel = screen.getByRole("complementary", { name: "Saved places" });
    await user.click(within(panel).getByRole("button", { name: "Rainy day 1" }));
    expect(within(panel).getByText("Palace on the Isle")).toBeVisible();

    await user.click(within(panel).getByLabelText("More actions for Palace on the Isle"));
    await user.click(within(panel).getByRole("button", { name: "Remove from Rainy day" }));

    expect(updateCollection).toHaveBeenCalledWith(
      "trip-1",
      "col-rainy",
      expect.objectContaining({ name: "Rainy day", placeIds: [] }),
    );
    expect(deleteSavedPlace).not.toHaveBeenCalled();

    // Place still exists under All!
    await user.click(within(panel).getByRole("button", { name: "All 1" }));
    expect(within(panel).getByText("Palace on the Isle")).toBeVisible();
  });

  it("commits a preset after dragging and steps between presets with the keyboard", async () => {
    const user = userEvent.setup();
    const { onHideMap } = renderWorkspace();
    const stage = screen.getByRole("region", { name: "Trip map planner" });
    vi.spyOn(stage, "getBoundingClientRect").mockReturnValue(new DOMRect(0, 0, 1280, 800));
    const divider = screen.getByRole("separator", { name: "Resize side panel and map" });
    expect(divider).toHaveAttribute("aria-valuenow", "524");

    fireEvent.pointerDown(divider, { button: 0, clientX: 524, pointerId: 1 });
    fireEvent.pointerMove(window, { clientX: 602, pointerId: 1, altKey: true });
    expect(stage).toHaveAttribute("data-resizing", "true");
    expect(divider).toHaveAttribute("aria-valuenow", "640");
    fireEvent.pointerUp(window, { clientX: 602, pointerId: 1, altKey: true });
    expect(stage).not.toHaveAttribute("data-resizing");
    expect(window.localStorage.getItem("illuc.plan.panelWidth")).toBe("split");

    await user.dblClick(divider);
    expect(divider).toHaveAttribute("aria-valuenow", "524");
    expect(window.localStorage.getItem("illuc.plan.panelWidth")).toBe("default");

    divider.focus();
    await user.keyboard("{ArrowRight}{ArrowRight}");
    expect(onHideMap).toHaveBeenCalledTimes(1);
    expect(window.localStorage.getItem("illuc.plan.panelWidth")).toBe("split");

    divider.focus();
    await user.keyboard("{ArrowLeft}");
    expect(divider).toHaveAttribute("aria-valuenow", "524");
    expect(window.localStorage.getItem("illuc.plan.panelWidth")).toBe("default");

    await user.keyboard("{ArrowLeft}");
    expect(screen.getByRole("button", { name: "Expand Days panel" })).toBeVisible();
  });

  it("preserves the grab offset and cancels without saving", () => {
    renderWorkspace();
    const stage = screen.getByRole("region", { name: "Trip map planner" });
    vi.spyOn(stage, "getBoundingClientRect").mockReturnValue(new DOMRect(254, 0, 1280, 800));
    const divider = screen.getByRole("separator", { name: "Resize side panel and map" });
    fireEvent.pointerDown(divider, { button: 0, clientX: 786, pointerId: 1 });
    fireEvent.pointerMove(window, { clientX: 866, pointerId: 1 });
    expect(divider).toHaveAttribute("aria-valuenow", "640");
    expect(stage.style.getPropertyValue("--plan-width-target")).toBe("632px");
    fireEvent.pointerUp(window, { pointerId: 2 });
    expect(stage).toHaveAttribute("data-resizing", "true");
    fireEvent.keyDown(window, { key: "Escape" });
    fireEvent.pointerUp(window, { clientX: 866, pointerId: 1 });
    expect(divider).toHaveAttribute("aria-valuenow", "524");
    expect(stage).not.toHaveAttribute("data-resizing");
    expect(window.localStorage.getItem("illuc.plan.panelWidth")).toBeNull();
  });

  it("expands to full width or collapses the side panel when dragged toward either edge", () => {
    const { onHideMap } = renderWorkspace();
    const stage = screen.getByRole("region", { name: "Trip map planner" });
    vi.spyOn(stage, "getBoundingClientRect").mockReturnValue(new DOMRect(0, 0, 1106, 800));
    const divider = screen.getByRole("separator", { name: "Resize side panel and map" });

    fireEvent.pointerDown(divider, { button: 0, clientX: 524, pointerId: 2 });
    fireEvent.pointerMove(window, { clientX: 940, pointerId: 2 });
    expect(divider).toHaveAttribute("aria-valuetext", "Full width");
    expect(stage).toHaveAttribute("data-edge-collapse", "map");
    fireEvent.pointerUp(window, { clientX: 940, pointerId: 2 });
    expect(onHideMap).toHaveBeenCalledTimes(1);

    fireEvent.pointerDown(divider, { button: 0, clientX: 524, pointerId: 3 });
    fireEvent.pointerMove(window, { clientX: 350, pointerId: 3 });
    expect(divider).toHaveAttribute("aria-valuenow", "0");
    expect(divider).toHaveAttribute("aria-valuetext", "Collapsed");
    expect(stage).toHaveAttribute("data-edge-collapse", "panel");
    fireEvent.pointerMove(window, { clientX: 400, pointerId: 3 });
    expect(divider).toHaveAttribute("aria-valuenow", "524");
    expect(divider).toHaveAttribute("aria-valuetext", "Default");
    expect(stage).not.toHaveAttribute("data-edge-collapse");
    fireEvent.pointerMove(window, { clientX: 350, pointerId: 3 });
    expect(divider).toHaveAttribute("aria-valuenow", "0");
    expect(stage).toHaveAttribute("data-edge-collapse", "panel");
    fireEvent.pointerUp(window, { clientX: 350, pointerId: 3 });
    expect(screen.getByRole("button", { name: "Expand Days panel" })).toBeVisible();
  });

  it("adds immediately without a day menu when the trip has a single day", async () => {
    const user = userEvent.setup();
    const onAddLocation = vi.fn();
    renderWorkspace({
      days: [{ date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [] }],
      onAddLocation,
    });

    await user.click(screen.getByRole("button", { name: "Trigger POI click" }));
    const dock = screen.getByRole("region", { name: "Selected place details" });
    const addToDay = within(dock).getByRole("button", { name: "Add to day" });
    expect(addToDay).not.toHaveAttribute("aria-haspopup");
    await user.click(addToDay);

    expect(onAddLocation).toHaveBeenCalledWith(
      expect.objectContaining({ name: "Warszawa Zachodnia WKD" }),
      "2027-05-14",
    );
  });

  it("loads and renders landmark photo, summary, and practical facts on map POI click when placeDetails is enabled", async () => {
    const user = userEvent.setup();
    const getMapPlaceDetail = vi.fn().mockResolvedValue({
      name: "Warszawa Zachodnia WKD",
      address: "Aleje Jerozolimskie 144, Warszawa",
      latitude: 52.21946,
      longitude: 20.96557,
      metadata: {
        category: "halt",
        source: "osm",
        sourceId: "osm:node:555",
        attribution: ["© OpenStreetMap contributors", "Wikipedia", "Wikimedia Commons"],
        enrichment: {
          summary: "Commuter rail station serving western Warsaw on the WKD line.",
          imageUrl: "https://upload.wikimedia.org/wikipedia/commons/thumb/example/640px-station.jpg",
          imageAttribution: "Test Author / Wikimedia Commons",
          imageLicense: "CC BY-SA 4.0",
          imageSourceUrl: "https://commons.wikimedia.org/wiki/File:station.jpg",
          wikipediaUrl: "https://en.wikipedia.org/wiki/Warszawa_Zachodnia",
          openingHours: "24/7",
          website: "https://www.wkd.com.pl",
          wheelchair: "yes",
        },
      },
    });
    renderWorkspace({ placeDetails: true, getMapPlaceDetail });

    await user.click(screen.getByRole("button", { name: "Trigger POI click" }));
    expect(getMapPlaceDetail).toHaveBeenCalledWith(
      { name: "Warszawa Zachodnia WKD", latitude: 52.21946, longitude: 20.96557 },
      expect.any(AbortSignal),
    );

    const dock = screen.getByRole("region", { name: "Selected place details" });
    expect(await within(dock).findByText(/Commuter rail station serving western Warsaw/i)).toBeVisible();
    const img = within(dock).getByRole("img", { name: "Warszawa Zachodnia WKD" });
    expect(img).toHaveAttribute(
      "src",
      "https://upload.wikimedia.org/wikipedia/commons/thumb/example/640px-station.jpg",
    );
    expect(within(dock).getByRole("link", { name: "Read on Wikipedia" })).toHaveAttribute(
      "href",
      "https://en.wikipedia.org/wiki/Warszawa_Zachodnia",
    );
    expect(within(dock).getByRole("link", { name: "wkd.com.pl" })).toHaveAttribute(
      "href",
      "https://www.wkd.com.pl",
    );
    expect(within(dock).getByText("24/7")).toBeVisible();
    expect(within(dock).getByText("Wheelchair accessible")).toBeVisible();
    expect(within(dock).getByRole("link", { name: /Test Author \/ Wikimedia Commons · CC BY-SA 4.0/i })).toBeVisible();

    // If the image fails to load, the photo area is omitted cleanly while facts remain visible.
    fireEvent.error(img);
    expect(within(dock).queryByRole("img")).not.toBeInTheDocument();
    expect(within(dock).getByText(/Commuter rail station serving western Warsaw/i)).toBeVisible();
  });

  it("passes verified stop enrichment imageUrl onto circular stop map markers", () => {
    const stopWithPhoto: ItineraryStop = {
      id: "stop-esb",
      tripId: "trip-1",
      dayDate: "2027-05-14",
      position: 0,
      category: "activity",
      title: "Empire State Building",
      location: {
        name: "Empire State Building",
        latitude: 40.7484,
        longitude: -73.9857,
        metadata: {
          enrichment: {
            imageUrl: "https://upload.wikimedia.org/wikipedia/commons/1/10/Empire_State_Building.jpg",
            summary: "102-story Art Deco skyscraper in Midtown Manhattan.",
          },
        },
      },
      bookings: [],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    };

    renderWorkspace({
      days: [{ date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [stopWithPhoto] }],
    });

    const stopPin = capturedPins.find((pin) => pin.id === "stop-esb");
    expect(stopPin).toMatchObject({
      title: "Empire State Building",
      label: "1",
      imageUrl: "https://upload.wikimedia.org/wikipedia/commons/1/10/Empire_State_Building.jpg",
    });

    // Left pane itinerary stop card renders the verified photo thumbnail and omits it cleanly on load error.
    const itineraryPanel = screen.getByRole("complementary", { name: "Days" });
    const stopThumb = within(itineraryPanel).getByRole("img", { name: "Empire State Building" });
    expect(stopThumb).toHaveAttribute(
      "src",
      "https://upload.wikimedia.org/wikipedia/commons/1/10/Empire_State_Building.jpg",
    );
    fireEvent.error(stopThumb);
    expect(within(itineraryPanel).queryByRole("img", { name: "Empire State Building" })).not.toBeInTheDocument();
  });

  it("shows a loading skeleton while place details are fetching on demand", async () => {
    const user = userEvent.setup();
    let resolveDetail!: (value: PinnedLocation) => void;
    const pendingDetail = new Promise<PinnedLocation>((resolve) => {
      resolveDetail = resolve;
    });
    const getMapPlaceDetail = vi.fn().mockReturnValue(pendingDetail);
    renderWorkspace({ placeDetails: true, getMapPlaceDetail });

    await user.click(screen.getByRole("button", { name: "Trigger POI click" }));
    const dock = screen.getByRole("region", { name: "Selected place details" });
    expect(within(dock).getByRole("status", { name: "Loading place information" })).toBeVisible();

    resolveDetail({
      name: "Warszawa Zachodnia WKD",
      latitude: 52.21946,
      longitude: 20.96557,
      metadata: {
        enrichment: {
          summary: "Commuter rail station in Warsaw.",
          imageUrl: "https://upload.wikimedia.org/wikipedia/commons/wkd.jpg",
        },
      },
    });

    expect(await within(dock).findByText("Commuter rail station in Warsaw.")).toBeVisible();
    expect(within(dock).queryByRole("status", { name: "Loading place information" })).not.toBeInTheDocument();
  });

  it("renders verified photo thumbnails in Saved places rows and automatically pre-enriches unenriched saved places", async () => {
    const getMapPlaceDetail = vi.fn().mockResolvedValue({
      name: "The Met",
      address: "1000 5th Ave, New York, NY",
      latitude: 40.7794,
      longitude: -73.9632,
      metadata: {
        category: "Museum",
        enrichment: {
          summary: "The Metropolitan Museum of Art in New York City.",
          imageUrl: "https://upload.wikimedia.org/wikipedia/commons/met.jpg",
        },
      },
    });

    const { writeSavedPlace } = renderWorkspace({
      panelMode: "saved",
      placeDetails: true,
      getMapPlaceDetail,
      initialSavedPlaces: [
        {
          id: "sp-photo",
          tripId: "trip-1",
          location: {
            name: "Empire State Building",
            address: "20 W 34th St, New York, NY",
            latitude: 40.7484,
            longitude: -73.9857,
            metadata: {
              category: "Landmark",
              enrichment: {
                imageUrl: "https://upload.wikimedia.org/wikipedia/commons/esb.jpg",
              },
            },
          },
          createdAt: "2027-01-01T10:02:00Z",
          updatedAt: "2027-01-01T10:02:00Z",
        },
        {
          id: "sp-plain",
          tripId: "trip-1",
          location: {
            name: "The Met",
            address: "1000 5th Ave, New York, NY",
            latitude: 40.7794,
            longitude: -73.9632,
            metadata: { category: "Museum" },
          },
          createdAt: "2027-01-01T10:01:00Z",
          updatedAt: "2027-01-01T10:01:00Z",
        },
      ],
    });

    const panel = screen.getByRole("complementary", { name: "Saved places" });
    expect(within(panel).getByRole("img", { name: "Empire State Building" })).toHaveAttribute(
      "src",
      "https://upload.wikimedia.org/wikipedia/commons/esb.jpg",
    );
    expect(capturedPins.find((pin) => pin.id === "saved:sp-photo")?.imageUrl).toBe(
      "https://upload.wikimedia.org/wikipedia/commons/esb.jpg",
    );

    // Unenriched saved places automatically pre-enrich in the background and persist.
    await waitFor(() => expect(getMapPlaceDetail).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(writeSavedPlace).toHaveBeenCalledTimes(1));
    expect(await within(panel).findByRole("img", { name: "The Met" })).toHaveAttribute(
      "src",
      "https://upload.wikimedia.org/wikipedia/commons/met.jpg",
    );
  });

  it("renders multi-visit switcher pills in the stop inspector when the same place is scheduled across multiple days", async () => {
    const user = userEvent.setup();
    const day1Stop: ItineraryStop = {
      id: "stop-hotel-d1",
      tripId: "trip-1",
      dayDate: "2027-05-14",
      position: 0,
      category: "lodging",
      title: "Hotel Riu Plaza",
      start: { date: "2027-05-14", time: "15:00" },
      location: { name: "Hotel Riu Plaza", latitude: 40.7602, longitude: -73.9889 },
      bookings: [],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    };
    const day2Stop: ItineraryStop = {
      id: "stop-hotel-d2",
      tripId: "trip-1",
      dayDate: "2027-05-15",
      position: 0,
      category: "lodging",
      title: "Hotel Riu Plaza",
      start: { date: "2027-05-15", time: "09:00" },
      location: { name: "Hotel Riu Plaza", latitude: 40.7602, longitude: -73.9889 },
      bookings: [],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    };

    const onMapSelect = vi.fn();
    function MultiDayHarness() {
      const [selection, setSelection] = useState<{ stopId: string; point: [number, number] }>({
        stopId: "stop-hotel-d1",
        point: [-73.9889, 40.7602],
      });
      const days: TripDaySlot[] = [
        { date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [day1Stop] },
        { date: "2027-05-15", dayNumber: 2, isOutsideTripRange: false, stops: [day2Stop] },
      ];
      return (
        <ThemeProvider>
          <TripPlanWorkspace
            api={{} as IllucApiClient}
            onHideMap={vi.fn()}
            config={{
              style: { mode: "openfreemap", url: "https://tiles.openfreemap.org/styles/liberty", attribution: [] },
              capabilities: {
                geocoding: false,
                autocomplete: false,
                reverseGeocoding: false,
                places: false,
                placeDetails: false,
                placeEnrichment: false,
                routing: false,
                optimizationPreview: false,
                savedPlaces: true,
                savedRoutes: false,
                manualPins: true,
              },
            }}
            retryConfig={vi.fn()}
            snapshot={{
              ...baseSnapshot,
              days: [
                { date: "2027-05-14", stops: [day1Stop] },
                { date: "2027-05-15", stops: [day2Stop] },
              ],
            }}
            days={days}
            selectedDay="all"
            defaultDay="2027-05-14"
            selection={selection}
            online
            busy={false}
            canEdit
            wide
            basemap
            write={vi.fn().mockResolvedValue(true)}
            onConflict={vi.fn()}
            onSelectDay={vi.fn()}
            onMapSelect={(stop, point) => {
              onMapSelect(stop, point);
              setSelection({ stopId: stop.id, point });
            }}
            onClearSelection={vi.fn()}
            onViewStopInItinerary={vi.fn()}
            onAddStop={vi.fn()}
            onEditStop={vi.fn()}
            onMoveUpStop={vi.fn()}
            onMoveDownStop={vi.fn()}
            onReorderStop={vi.fn()}
            onMoveDayStop={vi.fn()}
            onDeleteStop={vi.fn()}
            onLocate={vi.fn()}
            onEditLocation={vi.fn()}
            onAddLocation={vi.fn()}
            onAddedSavedPlace={vi.fn()}
          />
        </ThemeProvider>
      );
    }

    render(<MultiDayHarness />);
    const dock = screen.getByRole("region", { name: "Selected place details" });
    const visitsGroup = within(dock).getByRole("group", { name: "Scheduled visits at this place" });
    expect(within(visitsGroup).getByText("2 visits")).toBeVisible();
    const day1Pill = within(visitsGroup).getByRole("button", { name: /Day 1 · #1 · 15:00/i });
    const day2Pill = within(visitsGroup).getByRole("button", { name: /Day 2 · #1 · 09:00/i });
    expect(day1Pill).toHaveAttribute("aria-pressed", "true");
    expect(day2Pill).toHaveAttribute("aria-pressed", "false");

    await user.click(day2Pill);
    expect(onMapSelect).toHaveBeenCalledWith(day2Stop, [-73.9889, 40.7602]);
    expect(day2Pill).toHaveAttribute("aria-pressed", "true");
  });

  it("pre-loads visible landmark photo pins without aborting when sibling stops resolve", async () => {
    const resolvers = new Map<string, (value: PinnedLocation) => void>();
    let abortedCount = 0;

    const getMapPlaceDetail = vi.fn(
      (query: { name?: string; latitude?: number; longitude?: number }, signal?: AbortSignal) =>
        new Promise<PinnedLocation>((resolve, reject) => {
          signal?.addEventListener("abort", () => {
            abortedCount += 1;
            reject(new DOMException("Aborted", "AbortError"));
          });
          resolvers.set(query.name ?? "", resolve);
        }),
    );

    const stopDay1: ItineraryStop = {
      id: "stop-moma",
      tripId: "trip-1",
      dayDate: "2027-05-14",
      position: 0,
      category: "activity",
      title: "MoMA",
      location: { name: "Museum of Modern Art", latitude: 40.7614, longitude: -73.9776 },
      bookings: [],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    };

    renderWorkspace({
      placeDetails: true,
      getMapPlaceDetail,
      days: [{ date: "2027-05-14", dayNumber: 1, isOutsideTripRange: false, stops: [stopDay1] }],
    });

    await waitFor(() => expect(resolvers.has("Museum of Modern Art")).toBe(true));

    act(() => {
      capturedOnVisibleLandmarksChange?.([
        {
          name: "Empire State Building",
          latitude: 40.74844,
          longitude: -73.98569,
          metadata: { category: "Tower", source: "openfreemap" },
        },
        {
          name: "Chrysler Building",
          latitude: 40.75165,
          longitude: -73.97551,
          metadata: { category: "Tower", source: "openfreemap" },
        },
      ]);
    });

    await waitFor(() => {
      expect(resolvers.has("Empire State Building")).toBe(true);
      expect(resolvers.has("Chrysler Building")).toBe(true);
    });

    // Resolve the trip stop first (updating stopEnrichmentCache & basePins) while landmarks are in flight.
    act(() => {
      resolvers.get("Museum of Modern Art")?.({
        name: "Museum of Modern Art",
        latitude: 40.7614,
        longitude: -73.9776,
        metadata: {
          enrichment: { imageUrl: "https://upload.wikimedia.org/wikipedia/commons/moma.jpg" },
        },
      });
    });

    // Neither in-flight landmark fetch should have been aborted by the state update.
    expect(abortedCount).toBe(0);

    act(() => {
      resolvers.get("Empire State Building")?.({
        name: "Empire State Building",
        latitude: 40.74844,
        longitude: -73.98569,
        metadata: {
          enrichment: { imageUrl: "https://upload.wikimedia.org/wikipedia/commons/esb.jpg" },
        },
      });
      resolvers.get("Chrysler Building")?.({
        name: "Chrysler Building",
        latitude: 40.75165,
        longitude: -73.97551,
        metadata: {
          enrichment: { imageUrl: "https://upload.wikimedia.org/wikipedia/commons/chrysler.jpg" },
        },
      });
    });

    await waitFor(() => {
      const landmarkPins = capturedPins.filter((pin) => pin.variant === "landmark");
      expect(landmarkPins.map((pin) => pin.title)).toEqual([
        "Empire State Building",
        "Chrysler Building",
      ]);
      expect(landmarkPins.map((pin) => pin.imageUrl)).toEqual([
        "https://upload.wikimedia.org/wikipedia/commons/esb.jpg",
        "https://upload.wikimedia.org/wikipedia/commons/chrysler.jpg",
      ]);
    });
  });

  it("discovers globally ranked viewport landmarks at city overview zoom and opens them on click", async () => {
    const discoverMapLandmarks = vi.fn().mockResolvedValue({
      results: [
        {
          name: "Times Square",
          latitude: 40.758,
          longitude: -73.9855,
          metadata: {
            category: "Attraction",
            source: "osm",
            sourceId: "osm:way:702540318",
            attribution: ["© OpenStreetMap contributors", "Wikipedia", "Wikimedia Commons"],
            enrichment: {
              summary: "Major commercial intersection and tourist destination in Midtown Manhattan",
              imageUrl: "https://upload.wikimedia.org/wikipedia/commons/times-square.jpg",
              imageAttribution: "Alice / Wikimedia Commons",
              wikipediaUrl: "https://en.wikipedia.org/wiki/Times_Square",
              wikidataId: "Q11259",
            },
          },
        },
        {
          name: "One World Trade Center",
          latitude: 40.7127,
          longitude: -74.0134,
          metadata: {
            category: "Attraction",
            source: "osm",
            sourceId: "osm:way:713565776",
            attribution: ["© OpenStreetMap contributors", "Wikipedia", "Wikimedia Commons"],
            enrichment: {
              summary: "Main building of the rebuilt World Trade Center complex in Lower Manhattan",
              imageUrl: "https://upload.wikimedia.org/wikipedia/commons/owtc.jpg",
              imageAttribution: "Bob / Wikimedia Commons",
              wikipediaUrl: "https://en.wikipedia.org/wiki/One_World_Trade_Center",
              wikidataId: "Q11245",
            },
          },
        },
      ],
    });
    const getMapPlaceDetail = vi.fn().mockResolvedValue({
      name: "Times Square",
      address: "Broadway, New York",
      latitude: 40.758,
      longitude: -73.9855,
      metadata: {
        enrichment: {
          summary:
            "Times Square is a major commercial intersection, tourist destination, entertainment hub, and neighborhood in Midtown Manhattan, New York City.",
          imageUrl: "https://upload.wikimedia.org/wikipedia/commons/times-square.jpg",
          wikipediaUrl: "https://en.wikipedia.org/wiki/Times_Square",
          wikidataId: "Q11259",
        },
      },
    });

    renderWorkspace({
      placeDetails: true,
      discoverMapLandmarks,
      getMapPlaceDetail,
    });

    act(() => {
      capturedOnViewportChange?.({
        bounds: { west: -74.02, south: 40.7, east: -73.95, north: 40.79 },
        zoom: 12.6,
      });
    });

    await waitFor(() => {
      expect(discoverMapLandmarks).toHaveBeenCalledTimes(1);
      const landmarkPins = capturedPins.filter((pin) => pin.variant === "landmark");
      expect(landmarkPins.map((pin) => pin.title)).toEqual([
        "Times Square",
        "One World Trade Center",
      ]);
      expect(landmarkPins.map((pin) => pin.imageUrl)).toEqual([
        "https://upload.wikimedia.org/wikipedia/commons/times-square.jpg",
        "https://upload.wikimedia.org/wikipedia/commons/owtc.jpg",
      ]);
    });

    // Clicking a discovered landmark opens its details panel immediately and hydrates full summary.
    const timesSquarePin = capturedPins.find((pin) => pin.title === "Times Square")!;
    act(() => {
      capturedOnSelect?.(timesSquarePin.id);
    });

    const dock = await screen.findByRole("region", { name: "Selected place details" });
    expect(within(dock).getByText("Times Square")).toBeVisible();
    await waitFor(() => {
      expect(getMapPlaceDetail).toHaveBeenCalledWith(
        { sourceId: "osm:way:702540318" },
        expect.any(AbortSignal),
      );
    });
  });
});
