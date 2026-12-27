import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError, type IllucApiClient } from "../api/client";
import type {
  CreateStopRequest,
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  SavedPlace,
  Trip,
  TripSnapshot,
  UpdateStopRequest,
} from "../api/types";
import { resolveTripSearchScope } from "../lib/searchScope";
import { StopFormModal } from "./StopFormModal";

let mockedApi: Partial<IllucApiClient> = {};

vi.mock("../lib/auth", () => ({
  useAuth: () => ({
    api: mockedApi as IllucApiClient,
    session: {
      id: "sess-1",
      userId: "user-1",
      username: "alex",
      displayName: "Alex",
      role: "admin",
      deviceLabel: null,
      expiresAt: "2030-01-01T00:00:00Z",
      lastSeenAt: "2027-01-01T00:00:00Z",
      createdAt: "2027-01-01T00:00:00Z",
      current: true,
    },
    status: "authenticated",
    serverInfo: null,
    error: null,
    login: vi.fn(),
    completeSetup: vi.fn(),
    acceptInvitation: vi.fn(),
    signOut: vi.fn(),
    refreshSession: vi.fn(),
    updateLocalUser: vi.fn(),
  }),
}));

const nycDestination: PinnedLocation = {
  name: "New York",
  address: "New York, NY, USA",
  latitude: 40.75,
  longitude: -73.98,
};

const trip: Trip = {
  id: "trip-ny",
  title: "New York Trip",
  description: null,
  startDate: "2027-05-15",
  endDate: "2027-05-16",
  homeTimeZone: "America/New_York",
  destination: nycDestination,
  role: "owner",
  memberCount: 1,
  revision: 3,
  createdAt: "2027-01-01T00:00:00Z",
  updatedAt: "2027-01-01T00:00:00Z",
};

const lisToJfkFlight: ItineraryStop = {
  id: "flight-1",
  tripId: "trip-ny",
  dayDate: "2027-05-15",
  position: 0,
  category: "flight",
  title: "TP 209 LIS -> JFK",
  location: {
    name: "Lisbon Airport (LIS)",
    address: "Lisbon, Portugal",
    latitude: 38.77,
    longitude: -9.13,
  },
  arrivalLocation: {
    name: "JFK Airport (JFK)",
    address: "Queens, New York, NY",
    latitude: 40.64,
    longitude: -73.78,
  },
  bookings: [],
  createdAt: "2027-01-01T00:00:00Z",
  updatedAt: "2027-01-01T00:00:00Z",
};

const mapsConfig: MapsConfig = {
  style: { mode: "openfreemap", url: "https://tiles.example.test/style.json", attribution: [] },
  capabilities: {
    geocoding: true,
    autocomplete: true,
    reverseGeocoding: true,
    places: true,
    placeDetails: true,
    routing: false,
    optimizationPreview: false,
    manualPins: true,
    savedPlaces: true,
    savedRoutes: true,
  },
};

const empireStateResult: PinnedLocation = {
  name: "Empire State Building",
  address: "20 W 34th St, New York, NY 10001",
  latitude: 40.7484,
  longitude: -73.9857,
  metadata: {
    category: "attraction",
    timeZone: "America/New_York",
    source: "geoapify",
    sourceId: "geo:esb",
    attribution: ["Powered by Geoapify", "© OpenStreetMap contributors"],
  },
};

const savedTower: SavedPlace = {
  id: "sp-tower",
  tripId: "trip-ny",
  location: {
    name: "Trump Tower",
    address: "725 5th Ave, New York, NY",
    latitude: 40.7624,
    longitude: -73.9738,
    metadata: {
      category: "building",
      timeZone: "America/New_York",
      source: "osm",
      sourceId: "osm:way:1001",
      attribution: ["© OpenStreetMap contributors"],
    },
  },
  notes: "Atrium view",
  createdAt: "2027-01-01T00:00:00Z",
  updatedAt: "2027-01-01T00:00:00Z",
};

function createSnapshot(stops: ItineraryStop[] = [lisToJfkFlight]): TripSnapshot {
  return {
    snapshotVersion: 1,
    generatedAt: "2027-01-01T00:00:00Z",
    trip,
    days: [{ date: "2027-05-15", stops }],
    savedPlaces: [savedTower],
  };
}

function renderWithAuth(api: Partial<IllucApiClient>, ui: React.ReactElement) {
  mockedApi = api;
  return render(ui);
}

describe("StopFormModal search scope, place metadata preservation, replacement, and errors", () => {
  beforeEach(() => {
    window.sessionStorage.clear();
  });

  it("sends New York scope (never Lisbon) on LIS -> JFK fixture, preserves full provider metadata on save, and handles Anywhere", async () => {
    const user = userEvent.setup();
    const searchCalls: Array<Record<string, unknown>> = [];
    let capturedCreate: CreateStopRequest | null = null;

    const api: Partial<IllucApiClient> = {
      listTickets: vi.fn(async () => ({ tickets: [] })),
      searchMapLocations: vi.fn(async (_mode, params) => {
        searchCalls.push(params as Record<string, unknown>);
        return { results: [empireStateResult] };
      }),
      createStop: vi.fn(async (_tripId, body) => {
        capturedCreate = body;
        const created: ItineraryStop = {
          id: "stop-created",
          tripId: trip.id,
          dayDate: body.dayDate,
          position: 1,
          category: body.category ?? "activity",
          title: body.title,
          location: body.location ?? null,
          arrivalLocation: body.arrivalLocation ?? null,
          savedPlaceId: body.savedPlaceId ?? null,
          bookings: [],
          createdAt: "2027-01-01T00:00:00Z",
          updatedAt: "2027-01-01T00:00:00Z",
        };
        return { stop: created, snapshot: createSnapshot([lisToJfkFlight, created]) };
      }),
    };

    const snapshot = createSnapshot();
    const scope = resolveTripSearchScope(
      snapshot,
      [{ date: "2027-05-15", dayNumber: 1, isOutsideTripRange: false, stops: [lisToJfkFlight] }],
      "2027-05-15",
    );
    const onSaved = vi.fn();

    renderWithAuth(
      api,
      <StopFormModal
        mode="create"
        trip={trip}
        days={snapshot.days}
        savedPlaces={snapshot.savedPlaces ?? []}
        defaultDayDate="2027-05-15"
        mapsConfig={mapsConfig}
        searchScope={scope}
        onClose={vi.fn()}
        onSaved={onSaved}
        onReloadLatest={vi.fn(async () => snapshot)}
      />,
    );

    const searchBox = screen.getByRole("combobox", { name: "Place or address" });
    await user.type(searchBox, "Tower");

    await waitFor(() => expect(searchCalls.length).toBeGreaterThanOrEqual(1));
    expect(searchCalls[0]?.latitude).toBe(40.75);
    expect(searchCalls[0]?.longitude).toBe(-73.98);
    expect(searchCalls[0]?.west).toBeDefined();
    expect(searchCalls[0]?.north).toBeDefined();

    // Switching to Anywhere omits coordinates and bounds.
    await user.click(screen.getByRole("button", { name: "Anywhere" }));
    await waitFor(() => expect(searchCalls.length).toBeGreaterThanOrEqual(2));
    expect(searchCalls.at(-1)?.latitude).toBeUndefined();
    expect(searchCalls.at(-1)?.longitude).toBeUndefined();
    expect(searchCalls.at(-1)?.west).toBeUndefined();

    // Selecting provider result preserves name, address, coordinates, attribution, and timeZone (NOT street as name!).
    const option = await screen.findByRole("option", { name: /Empire State Building/ });
    await user.click(option);

    await user.click(screen.getByRole("button", { name: /Add to/ }));
    await waitFor(() => expect(capturedCreate).not.toBeNull());

    expect(capturedCreate!.location).toEqual(empireStateResult);
    expect(capturedCreate!.location?.name).toBe("Empire State Building");
    expect(capturedCreate!.location?.address).toBe("20 W 34th St, New York, NY 10001");
    expect(capturedCreate!.location?.metadata?.sourceId).toBe("geo:esb");
    expect(capturedCreate!.location?.metadata?.timeZone).toBe("America/New_York");
    expect(capturedCreate!.location?.metadata?.attribution).toEqual([
      "Powered by Geoapify",
      "© OpenStreetMap contributors",
    ]);
  });

  it("preserves savedPlaceId when choosing a saved place, keeps pin when renaming visit, and detaches stale coordinates when replacing location", async () => {
    const user = userEvent.setup();
    let capturedCreate: CreateStopRequest | null = null;
    let capturedUpdate: UpdateStopRequest | null = null;

    const api: Partial<IllucApiClient> = {
      listTickets: vi.fn(async () => ({ tickets: [] })),
      searchMapLocations: vi.fn(async () => ({ results: [] })),
      createStop: vi.fn(async (_tripId, body) => {
        capturedCreate = body;
        const created: ItineraryStop = {
          id: "stop-saved",
          tripId: trip.id,
          dayDate: body.dayDate,
          position: 1,
          category: body.category ?? "activity",
          title: body.title,
          location: body.location ?? null,
          savedPlaceId: body.savedPlaceId ?? null,
          bookings: [],
          createdAt: "2027-01-01T00:00:00Z",
          updatedAt: "2027-01-01T00:00:00Z",
        };
        return { stop: created, snapshot: createSnapshot([lisToJfkFlight, created]) };
      }),
      updateStop: vi.fn(async (_tripId, stopId, body) => {
        capturedUpdate = body;
        const updated: ItineraryStop = {
          id: stopId,
          tripId: trip.id,
          dayDate: body.dayDate ?? "2027-05-15",
          position: 1,
          category: body.category ?? "activity",
          title: body.title ?? "Renamed",
          location: body.location ?? null,
          savedPlaceId: body.savedPlaceId ?? null,
          bookings: [],
          createdAt: "2027-01-01T00:00:00Z",
          updatedAt: "2027-01-01T00:00:00Z",
        };
        return { stop: updated, snapshot: createSnapshot([lisToJfkFlight, updated]) };
      }),
    };

    const snapshot = createSnapshot();
    const { unmount } = renderWithAuth(
      api,
      <StopFormModal
        mode="create"
        trip={trip}
        days={snapshot.days}
        savedPlaces={[savedTower]}
        defaultDayDate="2027-05-15"
        mapsConfig={mapsConfig}
        onClose={vi.fn()}
        onSaved={vi.fn()}
        onReloadLatest={vi.fn(async () => snapshot)}
      />,
    );

    const searchBox = screen.getByRole("combobox", { name: "Place or address" });
    await user.type(searchBox, "tow");
    const savedOption = await screen.findByRole("option", { name: /Trump Tower/ });
    await user.click(savedOption);

    // Rename the visit title -> pin & savedPlaceId must stay intact!
    const titleInput = screen.getByLabelText(/Stop name/);
    await user.clear(titleInput);
    await user.type(titleInput, "Morning coffee at Tower");

    await user.click(screen.getByRole("button", { name: /Add to/ }));
    await waitFor(() => expect(capturedCreate).not.toBeNull());
    expect(capturedCreate!.title).toBe("Morning coffee at Tower");
    expect(capturedCreate!.savedPlaceId).toBe("sp-tower");
    expect(capturedCreate!.location?.latitude).toBe(40.7624);
    expect(capturedCreate!.location?.longitude).toBe(-73.9738);
    expect(capturedCreate!.location?.metadata?.sourceId).toBe("osm:way:1001");

    unmount();
    window.sessionStorage.clear();

    // Now reopen in edit mode and replace location A -> free-text B: stale coordinates & metadata must detach!
    const existingStop: ItineraryStop = {
      id: "stop-saved",
      tripId: trip.id,
      dayDate: "2027-05-15",
      position: 1,
      category: "activity",
      title: "Morning coffee at Tower",
      location: savedTower.location,
      savedPlaceId: "sp-tower",
      bookings: [],
      createdAt: "2027-01-01T00:00:00Z",
      updatedAt: "2027-01-01T00:00:00Z",
    };

    renderWithAuth(
      api,
      <StopFormModal
        mode="edit"
        trip={trip}
        days={snapshot.days}
        savedPlaces={[savedTower]}
        defaultDayDate="2027-05-15"
        initialStop={existingStop}
        mapsConfig={mapsConfig}
        onClose={vi.fn()}
        onSaved={vi.fn()}
        onReloadLatest={vi.fn(async () => snapshot)}
      />,
    );

    const editSearchBox = screen.getByRole("combobox", { name: "Place or address" });
    await user.clear(editSearchBox);
    await user.type(editSearchBox, "Central Park South");
    await user.click(screen.getByRole("button", { name: "Save stop" }));

    await waitFor(() => expect(capturedUpdate).not.toBeNull());
    expect(capturedUpdate!.location).toEqual({
      name: "Central Park South",
      address: null,
      latitude: null,
      longitude: null,
    });
    expect(capturedUpdate!.savedPlaceId).toBeNull();
  });

  it("shows provider failure distinctly from empty results", async () => {
    const user = userEvent.setup();
    const api: Partial<IllucApiClient> = {
      listTickets: vi.fn(async () => ({ tickets: [] })),
      searchMapLocations: vi.fn(async () => {
        throw new ApiError({
          kind: "server",
          code: "maps_upstream_error",
          status: 502,
          message: "Upstream error",
        });
      }),
    };

    renderWithAuth(
      api,
      <StopFormModal
        mode="create"
        trip={trip}
        days={[]}
        savedPlaces={[]}
        defaultDayDate="2027-05-15"
        mapsConfig={mapsConfig}
        onClose={vi.fn()}
        onSaved={vi.fn()}
        onReloadLatest={vi.fn(async () => createSnapshot())}
      />,
    );

    const searchBox = screen.getByRole("combobox", { name: "Place or address" });
    await user.type(searchBox, "Tower");

    const alert = await screen.findByRole("alert");
    expect(alert.textContent).toContain("map service did not respond");
    expect(screen.queryByText(/No places found/)).not.toBeInTheDocument();
  });
});
