import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { App } from "../../App";
import { installMockApi } from "./fixtures/installMockApi";

describe("App stop draft recovery", () => {
  it("preserves unsaved stop drafts on 409 stale_revision conflict and recovers cleanly after reload", { timeout: 15_000 }, async () => {
    const user = userEvent.setup();
    const tripId = "22222222-2222-4222-8222-222222222222";
    const stopId = "33333333-3333-4333-8333-333333333333";

    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Kyoto Weekend",
              description: "Temples and tea",
              startDate: "2026-11-05",
              endDate: "2026-11-06",
              homeTimeZone: "Asia/Tokyo",
              revision: 2,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [
              {
                id: stopId,
                tripId,
                dayDate: "2026-11-05",
                position: 0,
                category: "food",
                title: "Nishiki Market Lunch",
                notes: "Original note",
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

    await screen.findByText("Nishiki Market Lunch");

    // Open stop editor and edit title & notes
    await user.click(screen.getByLabelText("More actions for Nishiki Market Lunch"));
    await user.click(screen.getByRole("button", { name: "Edit" }));
    const dialog = await screen.findByRole("dialog");
    const titleInput = within(dialog).getByLabelText(/Stop name/i);
    const notesInput = within(dialog).getByLabelText(/^Notes$/i);
    await user.clear(titleInput);
    await user.type(titleInput, "Nishiki Market Tasting Walk");
    await user.clear(notesInput);
    await user.type(notesInput, "Try yuba and roasted chestnuts");

    // Simulate another device bumping trip revision from 2 -> 3 on the server before user saves
    const serverEntry = state.trips.get(tripId)!;
    serverEntry.trip.revision = 3;
    serverEntry.stops[0]!.notes = "Updated from Android phone";

    // Attempt save -> triggers 409 stale_revision
    await user.click(within(dialog).getByRole("button", { name: /Save stop/i }));

    // Conflict recovery UI appears AND the user's draft is preserved intact!
    await within(dialog).findByText(/Itinerary changed on another device/i);
    expect(within(dialog).getByLabelText(/Stop name/i)).toHaveValue("Nishiki Market Tasting Walk");
    expect(within(dialog).getByLabelText(/^Notes$/i)).toHaveValue("Try yuba and roasted chestnuts");

    // Reload latest & keep my draft -> shows latest server note while preserving user's draft
    await user.click(
      within(dialog).getByRole("button", { name: /Reload latest & keep my draft/i }),
    );
    await within(dialog).findByText(/Updated from Android phone/i);
    expect(within(dialog).getByLabelText(/Stop name/i)).toHaveValue("Nishiki Market Tasting Walk");

    // Save draft onto rev 3 -> succeeds and updates to rev 4
    await user.click(within(dialog).getByRole("button", { name: /Save my draft to rev 3/i }));

    await screen.findByText("Nishiki Market Tasting Walk");
    expect(document.querySelector('[data-revision="4"]')).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Hide map" }));
    expect(screen.getByText("Try yuba and roasted chestnuts")).toBeInTheDocument();
  });

  it("keeps stop draft intact after a failed save due to network error and succeeds on retry", async () => {
    const user = userEvent.setup();
    const tripId = "55555555-5555-4555-8555-555555555555";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Sintra Day Trip",
              description: null,
              startDate: "2026-10-14",
              endDate: "2026-10-14",
              homeTimeZone: "Europe/Lisbon",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);
    await screen.findByRole("heading", { name: "Sintra Day Trip" });

    await user.click(screen.getAllByRole("button", { name: /^Add to /i })[0]!);
    const catMenu = await screen.findByRole("menu", { name: /^Add to /i });
    await user.click(within(catMenu).getByRole("menuitem", { name: /^Activity$/i }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Stop name/i), "Quinta da Regaleira");
    await user.type(within(dialog).getByLabelText(/^Notes$/i), "Bring rain jacket");

    // Simulate offline/network error during save
    state.networkDown = true;
    await user.click(within(dialog).getByRole("button", { name: /^Add to (Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)$/i }));

    await within(dialog).findByText(/Cannot reach the Illuc server/i);
    expect(within(dialog).getByLabelText(/Stop name/i)).toHaveValue("Quinta da Regaleira");
    expect(within(dialog).getByLabelText(/^Notes$/i)).toHaveValue("Bring rain jacket");

    // Reconnect and retry save without retyping
    state.networkDown = false;
    await user.click(within(dialog).getByRole("button", { name: /^Add to (Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)$/i }));

    await screen.findByText("Quinta da Regaleira");
    await user.click(screen.getByRole("button", { name: "Hide map" }));
    expect(screen.getByText("Bring rain jacket")).toBeInTheDocument();
  });
});
