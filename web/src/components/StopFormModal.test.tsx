import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, it, vi } from "vitest";
import type { ItineraryStop, TripBooking, TripSnapshot } from "../api/types";
import { StopFormModal } from "./StopFormModal";

const api = vi.hoisted(() => ({ listTickets: vi.fn(), updateStop: vi.fn() }));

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
