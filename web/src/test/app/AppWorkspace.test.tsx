import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { App } from "../../App";
import { installMockApi } from "./fixtures/installMockApi";

describe("App plan and saved places workspace", () => {
  it("supports the Saved places tab with filtering, search, day picker, and map toggle", async () => {
    const user = userEvent.setup();
    const tripId = "99999999-9999-4999-8999-999999999999";
    installMockApi({
      geocodingResults: [
        {
          name: "Palace on the Isle",
          address: "Agrykola 1, Warsaw, Poland",
          latitude: 52.21512,
          longitude: 21.03528,
        },
      ],
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Varsóvia 2026",
              description: null,
              startDate: "2026-12-03",
              endDate: "2026-12-05",
              homeTimeZone: "Europe/Warsaw",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [
              {
                id: "stop-old-town",
                tripId,
                dayDate: "2026-12-03",
                position: 0,
                category: "activity",
                title: "Old Town Market Square",
                savedPlaceId: "sp-old-town",
                location: {
                  name: "Old Town Market Square",
                  address: "Old Town",
                  latitude: 52.2496,
                  longitude: 21.0122,
                },
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
            ],
            savedPlaces: [
              {
                id: "sp-old-town",
                tripId,
                location: {
                  name: "Old Town Market Square",
                  address: "Old Town",
                  latitude: 52.2496,
                  longitude: 21.0122,
                  metadata: { category: "Landmark" },
                },
                notes: "Go after sunset for the Christmas lights.",
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
              {
                id: "sp-lazienki",
                tripId,
                location: {
                  name: "Łazienki Park",
                  address: "Ujazdów",
                  latitude: 52.215,
                  longitude: 21.035,
                  metadata: { category: "Park" },
                },
                notes: "Walk down to the Palace on the Isle.",
                createdAt: "2026-10-02T10:00:00Z",
                updatedAt: "2026-10-02T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);
    render(<App />);
    await screen.findByRole("heading", { name: "Varsóvia 2026" });

    // Navigation shell has 4 always-visible tabs without permanent counts.
    const tabs = screen.getAllByRole("tab").map((tab) => tab.textContent?.trim());
    expect(tabs).toEqual(["Plan", "Explore", "Saved", "Bookings"]);

    await user.click(screen.getByRole("tab", { name: /^Saved$/i }));
    expect(document.querySelector(".trip-workspace-shell--floating")).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Saved places map" })).toHaveClass("plan-stage--island");
    expect(screen.getByRole("complementary", { name: "Saved places" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Hide map" })).toBeVisible();
    expect(screen.getByRole("button", { name: "All 2" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: "Unplanned 1" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Planned 1" })).toBeVisible();
    expect(screen.getByRole("button", { name: /Day 1 · Dec 3/i })).toBeVisible();

    // Filter to Unplanned -> hides Old Town Market Square
    await user.click(screen.getByRole("button", { name: "Unplanned 1" }));
    expect(screen.getByText("Łazienki Park")).toBeVisible();
    expect(screen.queryByText("Old Town Market Square")).not.toBeInTheDocument();

    // Add Łazienki Park to Day 2 directly via inline day picker
    await user.click(screen.getByRole("button", { name: "Add to day" }));
    const dayMenu = screen.getByRole("menu", { name: /Add Łazienki Park to itinerary/i });
    await user.click(within(dayMenu).getByRole("menuitem", { name: /Day 2/i }));

    await waitFor(() => {
      expect(screen.getByRole("button", { name: "Unplanned 0" })).toBeVisible();
      expect(screen.getByRole("button", { name: "Planned 2" })).toBeVisible();
    });

    // Hiding the map collapses it across both Saved and Plan while keeping Saved in its floating pane
    await user.click(screen.getByRole("button", { name: "Hide map" }));
    expect(screen.getByRole("region", { name: "Saved places map" })).toHaveAttribute("data-map-open", "false");
    expect(screen.getByRole("complementary", { name: "Saved places" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Show map" })).toBeVisible();
    expect(screen.queryByRole("button", { name: "Hide map" })).not.toBeInTheDocument();

    await user.click(screen.getByRole("tab", { name: /^Plan$/i }));
    expect(screen.getByRole("button", { name: "Show map" })).toBeVisible();
    expect(screen.queryByRole("button", { name: "Hide map" })).not.toBeInTheDocument();

    // Returning to Saved and clicking Save place re-opens the map with search focused
    await user.click(screen.getByRole("tab", { name: /^Saved$/i }));
    await user.click(screen.getByRole("button", { name: "Save place" }));
    const mapSearch = await screen.findByRole("combobox", { name: "Search places" });
    await waitFor(() => expect(mapSearch).toHaveFocus());
    expect(screen.getByRole("button", { name: "Hide map" })).toBeVisible();
  });

  it("supports the combined itinerary and map and workspace tabs", async () => {
    const user = userEvent.setup();
    const tripId = "66666666-6666-4666-8666-666666666666";
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText },
      configurable: true,
    });

    installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Kyoto Rail Loop",
              description: "Scenic autumn loop",
              startDate: "2026-11-10",
              endDate: "2026-11-11",
              homeTimeZone: "Asia/Tokyo",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            bookings: [
              {
                id: "bk-1",
                title: "JL 44 to Kansai",
                category: "transport",
                stopIds: ["stop-flight"],
                provider: "Japan Airlines",
                referenceCode: "JAL889",
                url: "https://example.com/jal889",
                notes: "Seat 12A",
                start: { date: "2026-11-10", time: "08:30", timeZone: "Asia/Tokyo" },
                end: { date: "2026-11-10", time: "10:15", timeZone: "Asia/Tokyo" },
              },
            ],
            stops: [
              {
                id: "stop-flight",
                tripId,
                dayDate: "2026-11-10",
                position: 0,
                category: "flight",
                title: "JL 44 to Kansai",
                start: { date: "2026-11-10", time: "08:30", timeZone: "Asia/Tokyo" },
                end: { date: "2026-11-10", time: "10:15", timeZone: "Asia/Tokyo" },
                location: { name: "Haneda Airport", latitude: 35.5494, longitude: 139.7798 },
                arrivalLocation: { name: "Kansai Airport", latitude: 34.4347, longitude: 135.244 },
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
              {
                id: "stop-food",
                tripId,
                dayDate: "2026-11-10",
                position: 1,
                category: "food",
                title: "Ramen Alley Dinner",
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);
    await screen.findByRole("heading", { name: "Kyoto Rail Loop" });

    // The Plan tab opens beside the map
    expect(screen.getByRole("tab", { name: /^Plan$/i })).toHaveAttribute("aria-selected", "true");
    await user.click(screen.getByRole("button", { name: "Collapse Days panel" }));
    const grip = screen.getByRole("button", { name: "Expand Days panel" });
    const panel = document.getElementById(grip.getAttribute("aria-controls")!);
    expect(grip.textContent).toBe("");
    expect(panel).toHaveAttribute("inert");
    expect(screen.queryByRole("complementary", { name: "Days" })).toBeNull();
    await user.click(grip);
    expect(panel).not.toHaveAttribute("inert");
    expect(screen.getByRole("button", { name: "Collapse Days panel" })).toBeInTheDocument();

    expect(screen.queryByRole("complementary", { name: "Places and explore" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", {name: /Routes|Expand Places panel|Refresh itinerary|Calculate route/})).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Explore places for Tue, Nov 10, 2026" })).toBeVisible();
    expect(screen.queryByRole("button", { name: /^Transport\b/i })).not.toBeInTheDocument();

    // Direct View booking shortcut on the stop opens Bookings inside the floating workspace shell with its drawer open
    await user.click(screen.getAllByRole("button", { name: /View (booking|ticket)/i })[0]!);
    expect(screen.getByRole("tab", { name: /^Bookings$/i })).toHaveAttribute("aria-selected", "true");
    expect(document.querySelector(".trip-workspace-shell--floating.trip-workspace-shell--plan")).toBeInTheDocument();
    expect(document.querySelector(".trip-tab-indicator")).toBeInTheDocument();
    const drawer = await screen.findByRole("dialog", { name: /Booking details for JL 44 to Kansai/i });
    expect(within(drawer).getByText("JAL889")).toBeInTheDocument();
    expect(within(drawer).getAllByText("Japan Airlines").length).toBeGreaterThan(0);
    await user.click(within(drawer).getByRole("button", { name: "Copy booking reference JAL889" }));
    expect(writeText).toHaveBeenCalledWith("JAL889");
    await user.click(within(drawer).getByRole("button", { name: "Close booking details" }));

    // Clicking the trip title opens Edit trip details modal with editable description and delete trip button
    await user.click(screen.getByRole("button", { name: "Kyoto Rail Loop" }));
    const editModal = await screen.findByRole("dialog", { name: /Edit trip/i });
    expect(within(editModal).getByLabelText(/Notes & description/i)).toHaveValue("Scenic autumn loop");
    expect(within(editModal).getByRole("button", { name: /^Delete trip$/i })).toBeInTheDocument();
  });
});
