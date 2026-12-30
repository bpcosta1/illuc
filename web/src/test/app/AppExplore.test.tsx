import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import type { ExploreResponse, ExploreSuggestion } from "../../api/explore";
import type { PinnedLocation, TripWeatherResponse } from "../../api/types";
import { unplannedSavedFallback } from "../../lib/exploreModel";
import { App } from "../../App";
import { installMockApi } from "./fixtures/installMockApi";
import type { MockTripEntry } from "./fixtures/mockTripData";

const tripId = "99999999-9999-4999-8999-999999999991";

function location(name: string, longitude = -9.14, latitude = 38.72): PinnedLocation {
  return {
    name,
    address: "Baixa, Lisboa",
    longitude,
    latitude,
    metadata: { attribution: ["OpenStreetMap contributors"] },
  };
}

function suggestion(
  key: string,
  name: string,
  options: Partial<ExploreSuggestion> = {},
): ExploreSuggestion {
  return {
    key,
    location: location(name),
    category: "sights",
    section: "highlights",
    reason: "A well known stop near your planned route.",
    indoor: true,
    free: false,
    dismissed: false,
    ...options,
  };
}

function tripEntry(role: "owner" | "editor" | "viewer" = "owner", weather?: TripWeatherResponse): MockTripEntry {
  return {
    trip: {
      id: tripId,
      title: "Lisbon Week",
      description: null,
      destination: location("Lisbon"),
      startDate: "2026-12-03",
      endDate: "2026-12-05",
      homeTimeZone: "Europe/Lisbon",
      revision: 1,
      createdAt: "2026-10-01T10:00:00Z",
      updatedAt: "2026-10-01T10:00:00Z",
      role,
      memberCount: 1,
    },
    stops: [],
    savedPlaces: [
      {
        id: "saved-garden",
        tripId,
        location: location("Garden lookout", -9.145, 38.723),
        notes: "Already saved for the trip.",
        createdAt: "2026-10-01T10:00:00Z",
        updatedAt: "2026-10-01T10:00:00Z",
      },
    ],
    weather,
  };
}

function openApp(tab = "plan", day = "2026-12-03") {
  window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
  window.history.replaceState({}, "", `/trips/${tripId}?tab=${tab}&day=${day}`);
  render(<App />);
}

function exploreCalls(fetchMock: ReturnType<typeof installMockApi>["fetchMock"]) {
  return fetchMock.mock.calls
    .map(([input]) => new URL(typeof input === "string" ? input : input.toString(), "http://localhost"))
    .filter((url) => url.pathname.endsWith("/explore"));
}

describe("trip Explore workspace", () => {
  it("loads only after opening Explore, filters, dismisses, saves, and opens the existing stop editor", async () => {
    const user = userEvent.setup();
    const entry = tripEntry();
    entry.stops = [{
      id: "planned-stop",
      tripId,
      dayDate: "2026-12-03",
      position: 0,
      category: "activity",
      title: "Morning museum",
      location: location("Morning museum"),
      bookings: [],
      createdAt: "2026-10-01T10:00:00Z",
      updatedAt: "2026-10-01T10:00:00Z",
    }];
    const response: ExploreResponse = {
      partial: false,
      results: [
        suggestion("food:tasca", "Tasca da Rua", {
          category: "food",
          section: "local_food",
          reason: "A small local tasca near the day route.",
          foodTip: "Try the grilled sardines when they are in season.",
          distanceMeters: 420,
          hoursStatus: "open",
        }),
        suggestion("sights:garden", "Garden lookout", {
          savedPlaceId: "saved-garden",
          section: "saved",
          reason: "Already saved to this trip.",
          free: true,
        }),
      ],
    };
    const { state, fetchMock } = installMockApi({
      trips: new Map([[tripId, entry]]),
      exploreResponse: response,
    });
    openApp();
    await screen.findByRole("heading", { name: "Lisbon Week" });
    expect(screen.getAllByRole("tab").map((tab) => tab.textContent?.trim())).toEqual([
      "Plan",
      "Explore",
      "Saved",
      "Bookings",
    ]);
    expect(exploreCalls(fetchMock)).toHaveLength(0);

    await user.click(screen.getByRole("button", { name: "Explore near Morning museum" }));
    expect(await screen.findByText("Try the grilled sardines when they are in season.")).toBeVisible();
    expect(exploreCalls(fetchMock).some((url) =>
      url.searchParams.get("date") === "2026-12-03" && url.searchParams.get("afterStopId") === "planned-stop",
    )).toBe(true);

    await user.click(screen.getByRole("button", { name: "Outdoors" }));
    expect(screen.getByText("No suggestions match these filters.")).toBeVisible();
    await user.click(screen.getByRole("button", { name: "Clear filters" }));
    expect(screen.getByRole("button", { name: "Outdoors" })).toHaveAttribute("aria-pressed", "false");
    await user.click(screen.getByRole("button", { name: "Show Tasca da Rua on map" }));
    const tascaCard = screen.getByRole("button", { name: "Show Tasca da Rua on map" }).closest("article");
    expect(tascaCard).not.toBeNull();
    expect(within(tascaCard!).getByRole("button", { name: "Show Tasca da Rua on map" })).toHaveAttribute("aria-pressed", "true");
    await user.click(within(tascaCard!).getByRole("button", { name: /^Dismiss$/ }));
    expect(screen.queryByText("Tasca da Rua")).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Dismissed" }));
    expect(screen.getByRole("button", { name: "Show Tasca da Rua on map" })).toBeVisible();
    await user.click(screen.getByRole("button", { name: /^Restore$/ }));
    expect(screen.queryByRole("button", { name: "Show Tasca da Rua on map" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Dismissed" }));

    await user.click(screen.getByRole("button", { name: "Save" }));
    await screen.findByText(/Saved Tasca da Rua to this trip/);

    const gardenCard = screen.getByRole("button", { name: "Show Garden lookout on map" }).closest("article");
    expect(gardenCard).not.toBeNull();
    await user.click(within(gardenCard!).getByRole("button", { name: "Add to day" }));
    const editor = await screen.findByRole("dialog", { name: "Add stop" });
    expect(within(editor).getByLabelText(/Stop name/)).toHaveValue("Garden lookout");
    await user.click(within(editor).getByRole("button", { name: /^Add to /i }));
    await waitFor(() => {
      const savedStop = state.trips.get(tripId)?.stops.find((stop) => stop.title === "Garden lookout");
      expect(savedStop?.savedPlaceId).toBe("saved-garden");
      expect(savedStop?.dayDate).toBe("2026-12-03");
    });

    await user.click(screen.getByRole("tab", { name: /^Saved$/i }));
    expect(within(screen.getByRole("complementary", { name: "Saved places" })).getByText("Tasca da Rua")).toBeInTheDocument();
  });

  it("passes the selected rainy forecast, refreshes on revision, and hides stale results", async () => {
    const user = userEvent.setup();
    const weather: TripWeatherResponse = {
      tripId,
      fetchedAt: new Date().toISOString(),
      attribution: ["Open-Meteo"],
      days: [{
        date: "2026-12-03",
        kind: "forecast",
        locationLabel: "Lisbon",
        latitude: 38.72,
        longitude: -9.14,
        weatherCode: 61,
        tempMinC: 12,
        tempMaxC: 17,
        precipitationProbabilityPct: 70,
      }],
    };
    const { fetchMock } = installMockApi({
      trips: new Map([[tripId, tripEntry("owner", weather)]]),
      exploreResponse: (_id, entry) => ({
        partial: false,
        results: [suggestion(`revision:${entry.trip.revision}`, entry.trip.revision === 1 ? "First idea" : "Fresh idea")],
      }),
    });
    openApp();
    await screen.findByRole("heading", { name: "Lisbon Week" });
    await user.click(screen.getByRole("tab", { name: /^Explore$/i }));
    const first = await screen.findByText("First idea");
    expect(first).toBeVisible();
    expect(exploreCalls(fetchMock).some((url) =>
      url.searchParams.get("date") === "2026-12-03" && url.searchParams.get("rainy") === "true",
    )).toBe(true);

    await user.click(screen.getByRole("button", { name: "Save" }));
    await screen.findByText(/Saved First idea to this trip/);
    await screen.findByText("Fresh idea");
    expect(screen.queryByText("First idea")).not.toBeInTheDocument();
    expect(exploreCalls(fetchMock).some((url) => url.searchParams.get("rainy") === "true")).toBe(true);
  });

  it("keeps stays out of the fallback even when only their saved-place link remains", () => {
    const entry = tripEntry();
    const stays = [{
      id: "stay", tripId, title: "Lodging", savedPlaceId: "saved-garden", tentative: false, needsReview: false,
      createdAt: entry.trip.createdAt, updatedAt: entry.trip.updatedAt,
    }];
    expect(unplannedSavedFallback({ ...entry, days: [], stays, snapshotVersion: 1, generatedAt: entry.trip.updatedAt })).toEqual([]);
  });

  it("falls back to unplanned Saved places when the Explore endpoint is unavailable", async () => {
    installMockApi({
      trips: new Map([[tripId, tripEntry()]]),
      exploreFailure: { status: 404, code: "not_found", message: "Explore is not supported by this server." },
    });
    openApp("explore");
    await screen.findByRole("heading", { name: "Lisbon Week" });
    expect(await screen.findByText("Garden lookout")).toBeVisible();
    expect(screen.getByRole("button", { name: "Open Saved" })).toBeVisible();
  });

  it("lets viewers dismiss and restore suggestions without showing trip mutation actions", async () => {
    const user = userEvent.setup();
    const viewerResponse = {
      partial: false,
      results: [suggestion("saved:viewer", "Viewer idea")],
    } satisfies ExploreResponse;
    const viewerSetup = installMockApi({
      trips: new Map([[tripId, tripEntry("viewer")]]),
      exploreResponse: viewerResponse,
    });
    openApp("explore");
    await screen.findByText("Viewer idea");
    expect(screen.getByRole("button", { name: /^Dismiss$/ })).toBeEnabled();
    expect(screen.queryByRole("button", { name: "Save" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add to day" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /^Dismiss$/ }));
    await screen.findByText("Suggestion dismissed for you.");
    expect(viewerSetup.state.exploreDismissals?.get(`${tripId}:${viewerSetup.state.currentUser.id}:saved:viewer`)).toBe(true);
    await user.click(screen.getByRole("button", { name: "Dismissed" }));
    expect(screen.getByRole("button", { name: "Show Viewer idea on map" })).toBeVisible();
    await user.click(screen.getByRole("button", { name: /^Restore$/ }));
    await screen.findByText("Suggestion restored.");
    expect(screen.queryByRole("button", { name: "Show Viewer idea on map" })).not.toBeInTheDocument();
  });
});
