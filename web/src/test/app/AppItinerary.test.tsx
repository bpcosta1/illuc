import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { App } from "../../App";
import { installMockApi } from "./fixtures/installMockApi";

describe("App itinerary editing and scheduling", () => {
  it("creates a trip and an overnight journey, then reorders, moves and deletes visits", { timeout: 45_000 }, async () => {
    const user = userEvent.setup();
    installMockApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);

    await screen.findByRole("heading", { name: /Where to next\?/i });

    // Create a 2-day trip using the single Dates range picker
    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Trip name/i), "Lisbon to Tokyo Autumn");
    await user.click(within(dialog).getByRole("button", { name: /Dates/i }));
    const datePopover = await screen.findByRole("dialog", { name: /Choose dates/i });
    await user.type(within(datePopover).getByLabelText(/Start date/i), "2026-10-10");
    await user.type(within(datePopover).getByLabelText(/End date/i), "2026-10-11");
    await user.click(within(datePopover).getByRole("button", { name: "Done" }));
    const tzInput = within(dialog).getByLabelText(/Home time zone/i);
    await user.clear(tzInput);
    await user.type(tzInput, "Europe/Lisbon");
    await user.click(within(dialog).getByRole("checkbox", { name: "Confirm destination and time zone" }));
    await user.click(within(dialog).getByRole("button", { name: /Create trip/i }));

    // Trip detail opens in Plan view with both calendar days (including empty day 2)
    await screen.findByRole("heading", { name: "Lisbon to Tokyo Autumn" });
    expect(screen.getAllByText(/No stops planned for this day yet/i)).toHaveLength(2);

    // Collapse the map to edit the full day-by-day itinerary view
    await user.click(screen.getByRole("button", { name: "Hide map" }));

    const addToSaturday = () => user.click(screen.getByRole("button", { name: /Add to Sat, Oct 10, 2026/i }));
    const dayMenu = () => screen.findByRole("menu", { name: /Add to Sat, Oct 10, 2026/i });
    await addToSaturday();
    const categoryMenu = await dayMenu();
    expect(within(categoryMenu).getAllByRole("menuitem")).toHaveLength(4);
    await user.click(within(categoryMenu).getByRole("menuitem", { name: /^Transportation$/i }));

    const journeyDialog = await screen.findByRole("dialog");
    await user.type(within(journeyDialog).getByLabelText(/Journey title/i), "TP 1042 to Haneda");
    await user.click(within(journeyDialog).getByRole("radio", { name: /^Plane$/i }));
    expect(within(journeyDialog).getByLabelText(/Show on itinerary/i)).toBeChecked();
    await user.type(within(journeyDialog).getByLabelText(/Departure time \(optional\)/i), "22:15");
    const arrivalDate = within(journeyDialog).getByLabelText(/^Arrival date$/i);
    await user.clear(arrivalDate);
    await user.type(arrivalDate, "2026-10-11");
    await user.type(within(journeyDialog).getByLabelText(/Arrival time \(optional\)/i), "17:40");
    const arrivalZone = within(journeyDialog).getByLabelText(/^Arrival time zone$/i);
    await user.clear(arrivalZone);
    await user.type(arrivalZone, "Asia/Tokyo");
    await user.tab();
    await user.click(within(journeyDialog).getByRole("button", { name: /^Add transportation$/i }));

    await screen.findAllByText("TP 1042 to Haneda");
    await user.click(screen.getByRole("button", { name: /All days/i }));
    expect(screen.getByText(/Arrives 17:40/i)).toBeInTheDocument();

    await addToSaturday();
    await user.click(within(await dayMenu()).getByRole("menuitem", { name: /^Activity$/i }));
    const firstVisit = await screen.findByRole("dialog");
    await user.type(within(firstVisit).getByLabelText(/Stop name/i), "Airport observation deck");
    await user.click(within(firstVisit).getByRole("button", { name: /^Add to Saturday$/i }));
    await screen.findByText("Airport observation deck");

    await addToSaturday();
    await user.click(within(await dayMenu()).getByRole("menuitem", { name: /^Activity$/i }));
    const secondDialog = await screen.findByRole("dialog");
    await user.type(within(secondDialog).getByLabelText(/Stop name/i), "Airport Express Train");
    await user.click(within(secondDialog).getByRole("button", { name: /^Add to (Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)$/i }));

    await screen.findByText("Airport Express Train");

    // Reorder: move Airport Express Train up above the observation deck
    let trainMenu = screen.getByLabelText("More actions for Airport Express Train").closest("details")!;
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    expect(within(trainMenu).getByRole("button", { name: "Move up" })).toBeEnabled();
    await user.keyboard("{Escape}");
    expect(trainMenu).not.toHaveAttribute("open");
    expect(screen.getByLabelText("More actions for Airport Express Train")).toHaveFocus();
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    await user.click(within(trainMenu).getByRole("button", { name: "Move up" }));
    await waitFor(() => {
      const stops = screen.getByRole("complementary", { name: "Days" })
        .querySelectorAll(".plan-stop-title");
      expect(Array.from(stops, (stop) => stop.textContent)).toEqual(["Airport Express Train", "Airport observation deck"]);
    });

    // Move Airport Express Train to Day 2 (2026-10-11)
    trainMenu = screen.getByLabelText("More actions for Airport Express Train").closest("details")!;
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    expect(within(trainMenu).getByRole("button", { name: "Move up" })).toBeDisabled();
    await user.keyboard("{Escape}");
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    await user.click(within(trainMenu).getByRole("button", { name: "Move to another day" }));
    const moveDialog = await screen.findByRole("dialog");
    await user.click(within(moveDialog).getByRole("button", { name: /Day 2 · Oct 11/i }));
    await user.click(within(moveDialog).getByRole("button", { name: /^Move stop$/i }));

    await waitFor(() => {
      expect(screen.queryByText(/No stops planned for this day yet/i)).not.toBeInTheDocument();
    });

    // Delete Airport Express Train with confirmation dialog
    trainMenu = screen.getByLabelText("More actions for Airport Express Train").closest("details")!;
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    await user.click(within(trainMenu).getByRole("button", { name: "Delete" }));
    const confirmDelete = await screen.findByRole("dialog");
    await user.click(within(confirmDelete).getByRole("button", { name: /Delete stop/i }));

    await waitFor(() => {
      expect(screen.queryByText("Airport Express Train")).not.toBeInTheDocument();
    });

    await user.click(screen.getByRole("tab", { name: /^Bookings$/i }));
    await user.click(screen.getByRole("button", { name: /^Add$/i }));
    await user.click(screen.getByRole("menuitem", { name: /^Transportation/i }));
    const filedJourney = await screen.findByRole("dialog");
    expect(within(filedJourney).getByLabelText(/Show on itinerary/i)).not.toBeChecked();
    await user.click(within(filedJourney).getByRole("radio", { name: /^Train$/i }));
    await user.type(within(filedJourney).getByLabelText(/Journey title/i), "Reserved airport train");
    await user.click(within(filedJourney).getByRole("button", { name: /^Add transportation$/i }));
    await screen.findByText("Reserved airport train");
    await user.click(screen.getByRole("tab", { name: /^Plan$/i }));
    expect(screen.queryByText("Reserved airport train")).not.toBeInTheDocument();
  });

  it("supports editing day titles and notes, preserves times on same-day reorder with conflict resolution, and previews cross-day moves", { timeout: 20_000 }, async () => {
    const user = userEvent.setup();
    const tripId = "aaaa1111-1111-4111-8111-111111111111";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Rome Heritage Walk",
              description: null,
              startDate: "2026-09-10",
              endDate: "2026-09-12",
              homeTimeZone: "Europe/Rome",
              revision: 1,
              createdAt: "2026-08-01T10:00:00Z",
              updatedAt: "2026-08-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [
              {
                id: "stop-morning",
                tripId,
                dayDate: "2026-09-10",
                position: 0,
                category: "activity",
                title: "Colosseum Tour",
                start: { date: "2026-09-10", time: "09:00", timeZone: "Europe/Rome" },
                end: { date: "2026-09-10", time: "11:00", timeZone: "Europe/Rome" },
                bookings: [],
                createdAt: "2026-08-01T10:00:00Z",
                updatedAt: "2026-08-01T10:00:00Z",
              },
              {
                id: "stop-lunch",
                tripId,
                dayDate: "2026-09-10",
                position: 1,
                category: "food",
                title: "Trastevere Lunch",
                start: { date: "2026-09-10", time: "13:00", timeZone: "Europe/Rome" },
                bookings: [],
                createdAt: "2026-08-01T10:00:00Z",
                updatedAt: "2026-08-01T10:00:00Z",
              },
            ],
            bookings: [],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);
    render(<App />);
    await screen.findByRole("heading", { name: "Rome Heritage Walk" });
    await user.click(screen.getByRole("button", { name: "Hide map" }));

    // Show all days so Day 2 (an empty rest day) is visible, then edit its title & note
    await user.click(screen.getByRole("button", { name: /All days/i }));
    await user.click(screen.getByRole("button", { name: /Edit details for Fri, Sep 11, 2026/i }));
    const dayModal = await screen.findByRole("dialog", { name: /Edit day details/i });
    await user.type(within(dayModal).getByLabelText(/Day title/i), "Rest & gelato day");
    await user.type(within(dayModal).getByLabelText(/Day note/i), "Keep afternoon open.");
    await user.click(within(dayModal).getByRole("button", { name: /Save day/i }));
    expect(await screen.findByRole("heading", { name: /Rest & gelato day/i })).toBeVisible();
    expect(screen.getByText("Keep afternoon open.")).toBeVisible();

    // Move Trastevere Lunch up above Colosseum Tour -> preserves both times and flags conflict
    const lunchActions = screen.getByLabelText("More actions for Trastevere Lunch");
    await user.click(lunchActions);
    await user.click(within(lunchActions.closest("details")!).getByRole("button", { name: "Move up" }));

    expect(await screen.findByText(/09:00 follows 13:00/i)).toBeVisible();
    // Both times are preserved after same-day reorder!
    const storedStops = state.trips.get(tripId)!.stops;
    expect(storedStops.find((s) => s.id === "stop-lunch")?.start?.time).toBe("13:00");
    expect(storedStops.find((s) => s.id === "stop-morning")?.start?.time).toBe("09:00");

    // Clicking "Sort by time" resolves the chronological conflict
    await user.click(screen.getByRole("button", { name: /Sort by time/i }));
    await waitFor(() => {
      expect(screen.queryByText(/09:00 follows 13:00/i)).not.toBeInTheDocument();
    });

    // Cross-day move preview shows shifted dates and preserves times by default
    const morningActions = screen.getByLabelText("More actions for Colosseum Tour");
    await user.click(morningActions);
    await user.click(within(morningActions.closest("details")!).getByRole("button", { name: "Move to another day" }));
    const moveDialog = await screen.findByRole("dialog", { name: /Move stop/i });
    await user.click(within(moveDialog).getByRole("button", { name: /Day 2 · Sep 11/i }));
    expect(within(moveDialog).getByText(/Sep 11 · 09:00/i)).toBeVisible();
    await user.click(within(moveDialog).getByRole("button", { name: /^Move stop$/i }));

    await waitFor(() => {
      const moved = state.trips.get(tripId)!.stops.find((s) => s.id === "stop-morning");
      expect(moved?.dayDate).toBe("2026-09-11");
      expect(moved?.start?.date).toBe("2026-09-11");
      expect(moved?.start?.time).toBe("09:00");
    });

    // Trip date shift preview in Edit trip modal shifts flexible stops when opted in
    await user.click(screen.getByRole("button", { name: "Rome Heritage Walk" }));
    const tripDialog = await screen.findByRole("dialog", { name: /Edit trip/i });
    await user.click(within(tripDialog).getByRole("button", { name: /^Dates$/i }));
    const editDatePopover = await screen.findByRole("dialog", { name: /Choose dates/i });
    const startInput = within(editDatePopover).getByLabelText(/Start date/i);
    const endInput = within(editDatePopover).getByLabelText(/End date/i);
    await user.clear(startInput);
    await user.type(startInput, "2026-09-12");
    await user.clear(endInput);
    await user.type(endInput, "2026-09-14");
    await user.click(within(editDatePopover).getByRole("button", { name: "Done" }));

    expect(within(tripDialog).getByText(/Date change preview/i)).toBeVisible();
    await user.click(within(tripDialog).getByLabelText(/Shift 2 flexible stops/i));
    await user.click(within(tripDialog).getByRole("button", { name: /Save changes/i }));

    await waitFor(() => {
      const shiftedLunch = state.trips.get(tripId)!.stops.find((s) => s.id === "stop-lunch");
      expect(shiftedLunch?.dayDate).toBe("2026-09-12");
      expect(shiftedLunch?.start?.date).toBe("2026-09-12");
    });
  });

  it("inserts a new timed stop chronologically between existing stops on the same day", async () => {
    const user = userEvent.setup();
    const tripId = "bbbb2222-2222-4222-8222-222222222222";
    installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Porto Day",
              description: null,
              startDate: "2026-10-10",
              endDate: "2026-10-10",
              homeTimeZone: "Europe/Lisbon",
              revision: 1,
              createdAt: "2026-08-01T10:00:00Z",
              updatedAt: "2026-08-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [
              {
                id: "stop-9am",
                tripId,
                dayDate: "2026-10-10",
                position: 0,
                category: "food",
                title: "Morning Coffee",
                start: { date: "2026-10-10", time: "09:00", timeZone: "Europe/Lisbon" },
                bookings: [],
                createdAt: "2026-08-01T10:00:00Z",
                updatedAt: "2026-08-01T10:00:00Z",
              },
              {
                id: "stop-2pm",
                tripId,
                dayDate: "2026-10-10",
                position: 1,
                category: "activity",
                title: "Afternoon Museum",
                start: { date: "2026-10-10", time: "14:00", timeZone: "Europe/Lisbon" },
                bookings: [],
                createdAt: "2026-08-01T10:00:00Z",
                updatedAt: "2026-08-01T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);
    render(<App />);
    await screen.findByRole("heading", { name: "Porto Day" });
    await user.click(screen.getByRole("button", { name: "Hide map" }));

    // Add a stop at 11:30 -> should be placed between Morning Coffee (09:00) and Afternoon Museum (14:00).
    await user.click(screen.getByRole("button", { name: /^Add to /i }));
    const catMenu = await screen.findByRole("menu", { name: /^Add to /i });
    await user.click(within(catMenu).getByRole("menuitem", { name: /^Activity$/i }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Stop name/i), "Midday Walk");
    await user.click(within(dialog).getByLabelText(/Time of stop/i));
    await user.click(within(screen.getByRole("listbox", { name: "Hour" })).getByRole("option", { name: "11" }));
    await user.click(within(screen.getByRole("listbox", { name: "Minute" })).getByRole("option", { name: "30" }));
    await user.click(screen.getByRole("button", { name: "Set 11:30" }));
    await user.click(within(dialog).getByRole("button", { name: /^Add to /i }));

    await screen.findByText("Midday Walk");
    const stops = screen.getByRole("complementary", { name: "Days" })
      .querySelectorAll(".plan-stop-title");
    expect(Array.from(stops, (stop) => stop.textContent)).toEqual(["Morning Coffee", "Midday Walk", "Afternoon Museum"]);
  });
});
