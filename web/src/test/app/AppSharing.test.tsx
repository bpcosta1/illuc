import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { App } from "../../App";
import { installMockApi } from "./fixtures/installMockApi";

describe("App trip invitations and permissions", () => {
  it("accepts a trip-scoped invitation link and lands directly inside the shared trip", async () => {
    const user = userEvent.setup();
    const tripId = "77777777-7777-4777-8777-777777777777";
    installMockApi({
      invitePreview: {
        token: "illuc_inv_madeira",
        tripId,
        tripTitle: "Madeira Weekend",
        tripRole: "editor",
      },
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Madeira Weekend",
              description: "Levada walks",
              startDate: "2026-11-20",
              endDate: "2026-11-22",
              homeTimeZone: "Atlantic/Madeira",
              revision: 2,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "editor",
              memberCount: 2,
            },
            stops: [],
          },
        ],
      ]),
    });

    window.history.replaceState({}, "", "/invite/illuc_inv_madeira");
    render(<App />);

    await screen.findByRole("heading", { name: /Join Madeira Weekend/i });
    await user.type(screen.getByLabelText(/^Username$/i), "joao");
    await user.type(screen.getByLabelText(/^Password$/i), "joao-password-123");
    await user.type(screen.getByLabelText(/Confirm password/i), "joao-password-123");
    await user.click(screen.getByRole("button", { name: /Create account and open trip/i }));

    await screen.findByRole("heading", { name: "Madeira Weekend" });
  });

  it("enforces read-only UI for viewers and supports trip sharing and admin provisioning", async () => {
    const user = userEvent.setup();
    const viewerTripId = "88888888-8888-4888-8888-888888888888";
    installMockApi({
      trips: new Map([
        [
          viewerTripId,
          {
            trip: {
              id: viewerTripId,
              title: "Read Only Lisbon",
              description: "Shared view",
              startDate: "2026-10-10",
              endDate: "2026-10-10",
              homeTimeZone: "Europe/Lisbon",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "viewer",
              owner: { id: "other", username: "owner", displayName: "Owner" },
              memberCount: 2,
            },
            stops: [
              {
                id: "stop-ro",
                tripId: viewerTripId,
                dayDate: "2026-10-10",
                position: 0,
                category: "activity",
                title: "Alfama Walk",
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
    window.history.replaceState({}, "", `/trips/${viewerTripId}`);
    render(<App />);

    await screen.findByRole("heading", { name: "Read Only Lisbon" });
    expect(screen.queryByRole("button", { name: /Edit trip/i })).not.toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: /^Plan$/i }));
    expect(screen.queryByRole("button", { name: /^Add to /i })).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/More actions for Alfama Walk/i)).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Read Only Lisbon" }));
    const detailsDialog = await screen.findByRole("dialog", { name: /Trip details/i });
    expect(within(detailsDialog).queryByRole("button", { name: /^Delete trip$/i })).not.toBeInTheDocument();
    await user.click(within(detailsDialog).getByRole("button", { name: /Close dialog/i }));

    // Return to My trips and open global Settings via Account menu
    await user.click(screen.getByRole("link", { name: "Back to trips" }));
    await screen.findByRole("heading", { name: "My trips" });
    await user.click(screen.getByRole("button", { name: "Account menu" }));
    await user.click(screen.getByRole("button", { name: "Settings" }));
    await user.click(screen.getByRole("tab", { name: "Instance" }));
    const adminDialog = screen.getByRole("tabpanel", { name: "Instance" });
    await user.type(within(adminDialog).getByLabelText(/^Username$/i), "maria");
    await user.type(within(adminDialog).getByLabelText(/Initial password/i), "maria-pass-123");
    await user.click(within(adminDialog).getByRole("button", { name: /Create user/i }));
    await within(adminDialog).findByText(/Created account @maria/i);

    // Clicking the Illuc logo from Settings returns to the trips homepage via SPA navigation
    await user.click(screen.getByRole("link", { name: "Illuc home" }));
    await screen.findByRole("heading", { name: "My trips" });
    expect(window.location.pathname).toBe("/");

    // Opening the trip and clicking Back to trips in the topbar also returns home
    await user.click(screen.getByRole("button", { name: /Read Only Lisbon/i }));
    await screen.findByRole("heading", { name: "Read Only Lisbon" });
    await user.click(screen.getByRole("link", { name: "Back to trips" }));
    await screen.findByRole("heading", { name: "My trips" });
    expect(window.location.pathname).toBe("/");
  });

  it("shares trips only via shareable invite links (no direct username add) and requires existing user sign-in on /join/:token", async () => {
    const user = userEvent.setup();
    const tripId = "99990000-0000-4000-8000-000000000001";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Porto River Weekend",
              description: "Shareable trip",
              startDate: "2026-11-12",
              endDate: "2026-11-15",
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
    const view = render(<App />);
    await screen.findByRole("heading", { name: "Porto River Weekend" });

    // Open members popover from topbar avatar stack
    await user.click(screen.getByRole("button", { name: /Trip members/i }));
    const popover = await screen.findByRole("dialog", { name: "Trip members" });
    // No username search/add input exists on the trip page
    expect(within(popover).queryByLabelText(/username/i)).not.toBeInTheDocument();
    expect(within(popover).queryByRole("button", { name: /Add member/i })).not.toBeInTheDocument();

    // Create a shareable invite link
    await user.click(within(popover).getByRole("button", { name: /Create link/i }));
    await within(popover).findByText(/\/join\/illuc_trip_mock_/i);
    expect(within(popover).getByRole("link", { name: /WhatsApp/i })).toBeVisible();
    expect(within(popover).getByRole("button", { name: /Instagram/i })).toBeVisible();
    expect(within(popover).getByRole("link", { name: /Telegram/i })).toBeVisible();

    const createdToken = state.trips.get(tripId)!.tripInvitations![0]!.token;
    view.unmount();

    // Visiting /join/:token while signed out shows Sign in (NO registration/create-account form)
    window.localStorage.removeItem("illuc.sessionToken");
    state.currentUser = {
      id: "00000000-0000-4000-8000-bbbbbbbbbbbb",
      username: "joao",
      displayName: "Joao",
      role: "user",
      status: "active",
      createdAt: "2026-10-01T12:00:00Z",
    };
    state.username = "joao";
    state.password = "joao-pass-123";
    window.history.replaceState({}, "", `/join/${createdToken}`);

    render(<App />);
    await screen.findByText(/Sign in with your existing Illuc account to join this trip/i);
    expect(screen.queryByRole("button", { name: /Create account/i })).not.toBeInTheDocument();

    // Sign in as existing user Joao -> lands on TripJoinView -> accepts invite -> opens trip!
    await user.type(screen.getByLabelText(/^Username$/i), "joao");
    await user.type(screen.getByLabelText(/^Password$/i), "joao-pass-123");
    await user.click(screen.getByRole("button", { name: /^Sign in$/i }));

    await screen.findByRole("heading", { name: /Join Porto River Weekend/i });
    await user.click(screen.getByRole("button", { name: /Join Porto River Weekend/i }));
    await screen.findByRole("heading", { name: "Porto River Weekend" });
  });
});
