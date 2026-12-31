import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import type { PlannerPreview, PlannerRequest, TripRole } from "../../api/types";
import { App } from "../../App";
import { installMockApi } from "./fixtures/installMockApi";
import { buildSnapshot, jsonResponse, type MockTripEntry } from "./fixtures/mockTripData";

const tripId = "99999999-9999-4999-8999-999999999991";
const date = "2027-05-14";
const stamp = "2027-05-10T00:00:00Z";
const preview: PlannerPreview = {
  current: [
    { stopId: "0", startTime: "10:00", durationMinutes: 30, fixed: true },
    { stopId: "1", startTime: "11:00", durationMinutes: 30, fixed: false },
    { stopId: "2", startTime: "12:30", durationMinutes: 45, fixed: true },
  ],
  options: [],
};
preview.options.push({
  id: "proposal", title: "Shorten viewpoint visit", reason: "Arrive before your booking.",
  changedStopIds: ["0", "1"],
  rows: [
    { ...preview.current[0]!, progress: "delayed", departureTime: "11:45" },
    { ...preview.current[1]!, startTime: "12:00", durationMinutes: 20 },
    preview.current[2]!,
  ],
});

function setup(role: TripRole = "owner", stale = false) {
  const entry: MockTripEntry = {
    trip: {
      id: tripId, title: "Porto day", role, memberCount: 2,
      revision: 3, startDate: date, endDate: date, homeTimeZone: "Europe/Lisbon",
      createdAt: stamp, updatedAt: stamp,
    },
    stops: ["Station", "Viewpoint", "Palace"].map((title, i) => ({
      id: String(i), title, position: i, dayDate: date, tripId, category: "activity",
      start: { time: preview.current[i]!.startTime!, date, timeZone: "Europe/Lisbon" },
      durationMinutes: preview.current[i]!.durationMinutes, createdAt: stamp, updatedAt: stamp,
      bookings: i === 2 ? [{ id: "reservation", referenceCode: "EXAMPLE" }] : [],
    })),
  };
  const { fetchMock } = installMockApi({ trips: new Map([[tripId, entry]]) });
  const base = fetchMock.getMockImplementation()!;
  const requests: PlannerRequest[] = [];
  const applied: unknown[] = [];
  fetchMock.mockImplementation(async (input, init) => {
    const path = input.toString();
    if (path.endsWith("/planner/preview")) {
      requests.push(JSON.parse(String(init?.body)));
      return jsonResponse(preview);
    }
    if (path.endsWith("/planner/apply")) {
      applied.push(JSON.parse(String(init?.body)));
      if (stale) return jsonResponse({ code: "stale_revision", message: "The trip changed." }, 409);
      entry.trip.revision++;
      Object.assign(entry.stops[0]!, { progress: "delayed", departureTime: "11:45" });
      return jsonResponse(buildSnapshot(entry));
    }
    return base(input, init);
  });
  localStorage.setItem("illuc.sessionToken", "tok-live-1");
  history.replaceState({}, "", `/trips/${tripId}?tab=plan&day=${date}`);
  render(<App />);
  return { requests, applied };
}

describe("Smart planner", () => {
  it("keeps reservations fixed and applies only the reviewed option", async () => {
    const user = userEvent.setup();
    const { requests, applied } = setup();
    await user.click(await screen.findByLabelText("More actions for Station"));
    await user.click(within(screen.getByRole("group", { name: "Actions for Station" }))
      .getByRole("button", { name: "Update progress" }));
    const dialog = within(await screen.findByRole("dialog"));
    await user.click(dialog.getByRole("button", { name: "Delayed" }));
    const time = dialog.getByLabelText("New departure");
    expect(time).toHaveValue("10:45");
    await user.clear(time);
    await user.type(time, "11:45");
    expect(dialog.queryByRole("checkbox", { name: /Palace/ })).not.toBeInTheDocument();
    await user.click(dialog.getByRole("checkbox", { name: /Viewpoint/ }));
    await user.click(dialog.getByRole("button", { name: "Preview changes" }));
    const apply = await dialog.findByRole("button", { name: "Apply changes" });
    expect(requests).toEqual([{
      expectedRevision: 3, dayDate: date, flexibleStopIds: ["1"], allowRouting: false,
      rainyHours: [], stopId: "0", progress: "delayed", departureTime: "11:45",
    }]);
    expect(applied).toEqual([]);
    await user.click(apply);
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(applied).toEqual([{ expectedRevision: 3, optionId: "proposal" }]);
    expect(screen.getByText("Leaving at 11:45")).toBeInTheDocument();
  });

  it("lets an editor discard changes without mutating the itinerary", async () => {
    const user = userEvent.setup();
    const { requests, applied } = setup("editor");
    const trigger = await screen.findByRole("button", { name: /Plan this day/ });
    await user.click(trigger);
    await user.click(screen.getByRole("button", { name: "Preview changes" }));
    await screen.findByRole("button", { name: "Apply changes" });
    await user.keyboard("{Escape}");
    expect(requests[0]?.flexibleStopIds).toEqual([]);
    expect(applied).toEqual([]);
    expect(trigger).toHaveFocus();
  });

  it("preserves the reviewed plan and selected visits after a revision conflict", async () => {
    const user = userEvent.setup();
    const { applied } = setup("owner", true);
    await user.click(await screen.findByRole("button", { name: /Plan this day/ }));
    const dialog = within(screen.getByRole("dialog"));
    await user.click(dialog.getByRole("checkbox", { name: /Viewpoint/ }));
    await user.click(dialog.getByRole("button", { name: "Preview changes" }));
    await user.click(await dialog.findByRole("button", { name: "Apply changes" }));
    expect(await dialog.findByRole("alert")).toHaveTextContent("Changes were not applied");
    expect(applied).toHaveLength(1);
    await user.click(dialog.getByRole("button", { name: "Adjust" }));
    expect(dialog.getByRole("checkbox", { name: /Viewpoint/ })).toBeChecked();
    await user.click(dialog.getByRole("button", { name: "Cancel" }));
    expect(screen.queryByText("Leaving at 11:45")).not.toBeInTheDocument();
  });

  it("does not offer planning actions to viewers", async () => {
    setup("viewer");
    await screen.findByText("Station");
    expect(screen.queryByRole("button", { name: /Plan this day/ })).not.toBeInTheDocument();
    expect(screen.queryByText("Update progress")).not.toBeInTheDocument();
  });
});
