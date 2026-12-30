import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, it, vi } from "vitest";
import { ApiError } from "../api/client";
import type { ItineraryStop, TripBooking, TripSnapshot } from "../api/types";
import { StopFormModal } from "./StopFormModal";

const api = vi.hoisted(() => ({ listTickets: vi.fn(), updateStop: vi.fn(), createStop: vi.fn() }));

vi.mock("../lib/auth", () => ({
  useAuth: () => ({ api, user: { id: "draft-author" } }),
}));

it("restores the original revision and link edits, then reapplies only changed fields", async () => {
  const user = userEvent.setup();
  const dayDate = "2027-05-15";
  const stop: ItineraryStop = {
    id: "draft-stop",
    tripId: "draft-trip",
    dayDate,
    position: 0,
    category: "activity",
    title: "Museum",
    notes: "Original notes",
    bookings: [],
    createdAt: "",
    updatedAt: "",
  };
  const booking: TripBooking = { id: "pass-booking", title: "Museum pass", category: "activity", stopIds: [] };
  const trip: TripSnapshot["trip"] = {
    id: stop.tripId,
    title: "Porto",
    revision: 3,
    role: "owner",
    memberCount: 2,
    createdAt: "",
    updatedAt: "",
  };
  const serverStop = { ...stop, notes: "Updated by another traveler" };
  const latest: TripSnapshot = {
    snapshotVersion: 1,
    generatedAt: "",
    trip: { ...trip, revision: 4 },
    days: [{ date: dayDate, stops: [serverStop] }],
    bookings: [booking],
  };
  api.listTickets.mockResolvedValue({ tickets: [] });
  api.updateStop.mockResolvedValue({ snapshot: latest, stop: serverStop });
  const props = {
    mode: "edit" as const,
    defaultDayDate: dayDate,
    savedPlaces: [],
    tripBookings: [booking],
    onClose: vi.fn(),
    onSaved: vi.fn(),
    onReloadLatest: vi.fn().mockResolvedValue(latest),
  };

  const form = render(<StopFormModal {...props} trip={trip} initialStop={stop} />);
  fireEvent.change(screen.getByDisplayValue("Museum"), { target: { value: "New museum title" } });
  await user.click(screen.getByRole("checkbox", { name: /Museum pass/ }));
  form.unmount();

  render(<StopFormModal {...props} trip={latest.trip} initialStop={serverStop} />);
  expect(screen.getByDisplayValue("New museum title")).toBeInTheDocument();
  expect(screen.getByRole("checkbox", { name: /Museum pass/ })).toBeChecked();
  expect(screen.getByText(/Your edit targeted rev 3, while the server is now at rev 4/)).toBeInTheDocument();
  expect(api.updateStop).not.toHaveBeenCalled();

  await user.click(screen.getByRole("button", { name: /Reload latest & keep my draft/i }));
  expect(await screen.findByText("Updated by another traveler")).toBeInTheDocument();
  await user.click(screen.getByRole("button", { name: /Save my draft to rev 4/i }));
  await waitFor(() => expect(api.updateStop).toHaveBeenCalledWith(trip.id, stop.id, {
    expectedRevision: 4,
    title: "New museum title",
    bookingChanges: { link: [booking.id], unlink: [], create: [] },
  }));
});

it("does not leave a stale backup when closed without changes", () => {
  const dayDate = "2027-05-15";
  const stop: ItineraryStop = {
    id: "clean-stop",
    tripId: "clean-trip",
    dayDate,
    position: 0,
    category: "activity",
    title: "Gallery",
    notes: "Original",
    bookings: [],
    createdAt: "",
    updatedAt: "",
  };
  const trip: TripSnapshot["trip"] = {
    id: stop.tripId,
    title: "Porto",
    revision: 3,
    role: "owner",
    memberCount: 2,
    createdAt: "",
    updatedAt: "",
  };
  api.listTickets.mockResolvedValue({ tickets: [] });
  const props = {
    mode: "edit" as const,
    defaultDayDate: dayDate,
    savedPlaces: [],
    tripBookings: [],
    onClose: vi.fn(),
    onSaved: vi.fn(),
    onReloadLatest: vi.fn(),
  };

  const first = render(<StopFormModal {...props} trip={trip} initialStop={stop} />);
  first.unmount();

  const updatedStop = { ...stop, title: "Updated on another phone" };
  render(<StopFormModal {...props} trip={{ ...trip, revision: 4 }} initialStop={updatedStop} />);
  expect(screen.getByDisplayValue("Updated on another phone")).toBeInTheDocument();
  expect(screen.queryByRole("alert")).not.toBeInTheDocument();
});

it.each([false, true])("validates the explicit gap position before saving a timed visit (stale: %s)", async (stale) => {
  const user = userEvent.setup();
  const date = "2027-05-10";
  const trip: TripSnapshot["trip"] = {
    id: "gap-draft-trip",
    title: "Lisbon",
    revision: 3,
    role: "owner",
    memberCount: 1,
    createdAt: "",
    updatedAt: "",
  };
  const moment = (time: string) => ({ date, time, timeZone: "Europe/Lisbon" });
  const stop = (id: string, title: string, position: number, time: string): ItineraryStop => ({
    id, title, position, tripId: trip.id, dayDate: date, category: "activity",
    start: moment(time), bookings: [], createdAt: "", updatedAt: "",
  });
  const after = stop("museum", "Tile Museum", 0, "10:30");
  const before = stop("castle", "Castle tour", 1, "11:30");
  const saved = stop("market", "Riverside Market", 1, "11:56");
  const days = [{ date, stops: [after, before] }];
  const latest: TripSnapshot = {
    snapshotVersion: 1,
    generatedAt: "",
    trip: { ...trip, revision: 4 },
    days: [{ date, stops: [after, saved, { ...before, position: 2 }] }],
  };
  api.createStop.mockReset();
  if (stale) {
    api.createStop.mockRejectedValueOnce(new ApiError({
      kind: "conflict", status: 409, code: "stale_revision", message: "Trip changed.",
      expectedRevision: 3, currentRevision: 4,
    }));
  } else {
    api.createStop.mockResolvedValueOnce({ snapshot: latest, stop: saved });
  }
  const onSaved = vi.fn();
  render(
    <StopFormModal
      mode="create"
      trip={trip}
      days={days}
      savedPlaces={[]}
      defaultDayDate={date}
      initialLocation={{ name: saved.title, latitude: 38.71, longitude: -9.14 }}
      gapVisit={{
        anchor: { date, afterStopId: after.id, beforeStopId: before.id },
        start: moment("11:56"),
        durationMinutes: 75,
      }}
      onClose={vi.fn()}
      onReloadLatest={vi.fn().mockResolvedValue(latest)}
      onSaved={onSaved}
    />,
  );
  expect(screen.getByLabelText("Duration (optional)")).toHaveValue(75);
  expect(api.createStop).not.toHaveBeenCalled();
  await user.click(screen.getByRole("button", { name: "Add to Monday" }));
  expect(api.createStop).toHaveBeenCalledWith(trip.id, expect.objectContaining({
    position: 1,
    start: moment("11:56"),
    durationMinutes: 75,
    expectedRevision: 3,
  }));
  if (stale) {
    await user.click(await screen.findByRole("button", { name: /Reload latest & keep my draft/i }));
    await user.click(await screen.findByRole("button", { name: /Save my draft to rev 4/i }));
    expect(await screen.findByText(/visits for this gap are no longer adjacent/)).toBeVisible();
    expect(api.createStop).toHaveBeenCalledTimes(1);
    expect(onSaved).not.toHaveBeenCalled();
  } else {
    expect(onSaved).toHaveBeenCalledWith(latest, saved);
  }
});
