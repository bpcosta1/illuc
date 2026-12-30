import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { App } from "../../App";
import { installMockApi } from "./fixtures/installMockApi";

describe("App trip details and destination editing", () => {
  it("edits trip details from the trip header with dirty actions, unsaved guard, 409 recovery, and delete", { timeout: 15_000 }, async () => {
    const user = userEvent.setup();
    const tripId = "44444444-4444-4444-8444-444444444444";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Azores Coastal Escape",
              description: "Initial plan",
              startDate: null,
              endDate: null,
              homeTimeZone: null,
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
    await screen.findByRole("heading", { name: "Azores Coastal Escape" });

    // Edit trip details opens from the trip title, without Manage members or Map privacy blocks
    expect(screen.queryByRole("tab", { name: /^Details$/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Trip options" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Trip settings" }));
    const settingsDialog = await screen.findByRole("dialog", { name: /Trip settings/i });
    await user.click(within(settingsDialog).getByRole("button", { name: /Close dialog/i }));

    await user.click(screen.getByRole("button", { name: "Azores Coastal Escape" }));
    const detailsModal = await screen.findByRole("dialog", { name: /Edit trip/i });
    expect(within(detailsModal).queryByRole("button", { name: /Manage members/i })).not.toBeInTheDocument();
    expect(within(detailsModal).queryByText(/Map privacy/i)).not.toBeInTheDocument();
    expect(within(detailsModal).queryByRole("button", { name: /Save changes/i })).not.toBeInTheDocument();
    expect(within(detailsModal).queryByRole("button", { name: /^Cancel$/i })).not.toBeInTheDocument();

    const titleInput = within(detailsModal).getByLabelText(/Trip name/i);
    await user.clear(titleInput);
    await user.type(
      titleInput,
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    // Save changes & Cancel appear once dirty
    expect(within(detailsModal).getByRole("button", { name: /Save changes/i })).toBeVisible();
    expect(within(detailsModal).getByRole("button", { name: /^Cancel$/i })).toBeVisible();

    // Closing modal with unsaved changes prompts confirmation; Keep editing keeps draft intact
    await user.click(within(detailsModal).getByRole("button", { name: /Close dialog/i }));
    const leaveDialog = await screen.findByRole("dialog", { name: /Discard unsaved changes\?/i });
    await user.click(within(leaveDialog).getByRole("button", { name: /Keep editing/i }));
    expect(within(detailsModal).getByLabelText(/Trip name/i)).toHaveValue(
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    // Simulate another device advancing revision from 1 -> 2
    state.trips.get(tripId)!.trip.revision = 2;
    state.trips.get(tripId)!.trip.title = "Azores Server Title";

    await user.click(within(detailsModal).getByRole("button", { name: /Save changes/i }));
    await within(detailsModal).findByText(/Trip updated on another device/i);
    expect(within(detailsModal).getByLabelText(/Trip name/i)).toHaveValue(
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    await user.click(within(detailsModal).getByRole("button", { name: /Reload latest & keep my draft/i }));
    await within(within(detailsModal).getByRole("alert")).findByText(/Azores Server Title/i);
    await user.click(within(detailsModal).getByRole("button", { name: /Save my draft to rev 2/i }));

    await screen.findByRole("heading", {
      name: "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    });

    // Re-open Edit trip modal from trip title and delete trip from Danger zone -> returns to empty journal
    await user.click(
      screen.getByRole("button", {
        name: "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
      }),
    );
    const reopenedModal = await screen.findByRole("dialog", { name: /Edit trip/i });
    const dangerZone = within(reopenedModal).getByRole("region", { name: /Danger zone/i });
    await user.click(within(dangerZone).getByRole("button", { name: /^Delete trip$/i }));
    const confirmDialog = await screen.findByRole("dialog", { name: /Delete trip\?/i });
    await user.click(within(confirmDialog).getByRole("button", { name: /Delete trip/i }));

    await screen.findByRole("heading", { name: /Where to next\?/i });
  });

  it("searches and persists Warsaw, Poland (Europe/Warsaw) via 'Pol' and keeps modal open on Escape", { timeout: 15_000 }, async () => {
    const user = userEvent.setup();
    const { state } = installMockApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);
    await screen.findByRole("heading", { name: /Where to next\?/i });

    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Trip name/i), "Summer in Warsaw");
    await user.click(within(dialog).getByRole("button", { name: /Dates/i }));
    const datePopover = await screen.findByRole("dialog", { name: /Choose dates/i });
    await user.type(within(datePopover).getByLabelText(/Start date/i), "2026-07-15");
    await user.type(within(datePopover).getByLabelText(/End date/i), "2026-07-18");
    await user.click(within(datePopover).getByRole("button", { name: "Done" }));

    const tzInput = within(dialog).getByLabelText(/Home time zone/i);
    await user.click(tzInput);
    await user.clear(tzInput);
    await user.type(tzInput, "Pol");

    const listbox = await screen.findByRole("listbox", { name: /Time zones/i });
    const options = within(listbox).getAllByRole("option");
    expect(options[0]).toHaveTextContent(/Warsaw, Poland/i);
    expect(options[0]).toHaveTextContent(/Europe\/Warsaw/);
    expect(options[0]).toHaveTextContent(/UTC\+2/);

    // Escape closes only the dropdown, keeping the modal open
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("listbox", { name: /Time zones/i })).not.toBeInTheDocument();
    expect(screen.getByRole("dialog")).toBeInTheDocument();

    // Type Pol again and select with keyboard Enter
    await user.clear(tzInput);
    await user.type(tzInput, "Pol");
    await screen.findByRole("listbox", { name: /Time zones/i });
    await user.keyboard("{Enter}");

    expect(tzInput).toHaveValue("Warsaw, Poland");
    await user.click(within(dialog).getByRole("checkbox", { name: "Confirm destination and time zone" }));
    await user.click(within(dialog).getByRole("button", { name: /Create trip/i }));

    await screen.findByRole("heading", { name: "Summer in Warsaw" });
    await user.click(screen.getByRole("button", { name: "Summer in Warsaw" }));
    const detailsDialog = await screen.findByRole("dialog", { name: /Edit trip/i });
    expect(within(detailsDialog).getByLabelText(/Home time zone/i)).toHaveValue("Warsaw, Poland");
    const savedTrip = [...state.trips.values()][0]?.trip;
    expect(savedTrip?.homeTimeZone).toBe("Europe/Warsaw");
  });

  it("preserves a custom trip title when selecting a destination with none previously set", async () => {
    const user = userEvent.setup();
    installMockApi({
      geocodingResults: [
        {
          name: "Warsaw",
          address: "Warsaw, Poland",
          latitude: 52.2297,
          longitude: 21.0122,
          metadata: {
            source: "local",
            sourceId: "warsaw-1",
            timeZone: "Europe/Warsaw",
            attribution: ["Fixture map"],
          },
        },
      ],
    });
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);
    await screen.findByRole("heading", { name: /Where to next\?/i });

    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    const titleInput = within(dialog).getByLabelText(/Trip name/i);
    await user.type(titleInput, "Autumn Family Visit");

    const searchInput = await within(dialog).findByLabelText(/Find a destination/i);
    await user.type(searchInput, "Warsaw");
    await user.click(within(dialog).getByRole("button", { name: /^Search$/i }));
    const resultBtn = await within(dialog).findByRole("option", { name: /Warsaw/i });
    await user.click(resultBtn);

    expect(titleInput).toHaveValue("Autumn Family Visit");
    expect(within(dialog).getByRole("group", { name: "Selected destination" })).toHaveTextContent("Warsaw");
  });
});
