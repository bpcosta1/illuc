import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { ItineraryStop, TravelLegMode, TripBooking } from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import { stopEndpointKey } from "../../lib/dayOrigins";
import { travelPairKey } from "../../lib/schedulePlanning";
import type { TravelLeg } from "../../lib/useDayTravel";
import { TravelLegConnector } from "./TravelLegConnector";
import { TripItineraryTab } from "./TripItineraryTab";

function makeStop(overrides: Partial<ItineraryStop> & { id: string; title: string }): ItineraryStop {
  return {
    tripId: "trip-1",
    dayDate: "2026-05-15",
    position: 0,
    category: "activity",
    start: null,
    end: null,
    durationMinutes: null,
    location: null,
    arrivalLocation: null,
    notes: null,
    bookings: [],
    createdAt: "2026-05-01T00:00:00Z",
    updatedAt: "2026-05-01T00:00:00Z",
    ...overrides,
  };
}

describe("TravelLegConnector and itinerary parity (#4)", () => {
  it("retains mode alternatives and manual public transport input when walking fails or routing is disabled", () => {
    const onSetMode = vi.fn<
      (
        fromEndpoint: string,
        mode: TravelLegMode,
        manualDurationMinutes?: number | null,
        toEndpoint?: string,
      ) => void
    >();
    const fromStop = makeStop({
      id: "s1",
      title: "Morning cafe",
      location: { name: "Cafe", latitude: 38.71, longitude: -9.14 },
    });
    const toStop = makeStop({
      id: "s2",
      title: "Castle entry",
      location: { name: "Castle", latitude: 38.72, longitude: -9.13 },
    });

    const failedLeg: TravelLeg = {
      date: "2026-05-15",
      fromEndpoint: stopEndpointKey("s1"),
      toEndpoint: stopEndpointKey("s2"),
      toStopId: "s2",
      fromTitle: "Morning cafe",
      toTitle: "Castle entry",
      mode: "walking",
      manualDurationMinutes: null,
      durationSeconds: null,
      distanceMeters: null,
      status: "failed",
      missingReason: "route_failed",
    };

    render(
      <TravelLegConnector
        fromStop={fromStop}
        toStop={toStop}
        leg={failedLeg}
        routingAvailable={false}
        autoEnabled={false}
        onSetMode={onSetMode}
      />,
    );

    const trigger = screen.getByRole("button", { name: /Travel from Morning cafe to Castle entry/i });
    expect(trigger).toHaveTextContent(/Walking route unavailable/i);

    fireEvent.click(trigger);

    // All alternatives remain available even on route failure / routing disabled
    expect(screen.getByRole("menuitemradio", { name: "Driving" })).toBeVisible();
    expect(screen.getByRole("menuitemradio", { name: "Cycling" })).toBeVisible();
    expect(screen.getByRole("menuitemradio", { name: "Skip this leg" })).toBeVisible();

    const minutesInput = screen.getByLabelText("Manual public transport minutes");
    fireEvent.change(minutesInput, { target: { value: "25" } });
    fireEvent.click(screen.getByRole("button", { name: "Apply" }));

    expect(onSetMode).toHaveBeenCalledWith("stop:s1", "transit", 25, "stop:s2");
  });

  it("shows equivalent 8-minute shortfall warning and actions in both single-day and all-day views", () => {
    const breakfast = makeStop({
      id: "s-breakfast",
      title: "Breakfast",
      category: "food",
      position: 0,
      start: { date: "2026-05-15", time: "10:00", timeZone: "Europe/Lisbon" },
      end: { date: "2026-05-15", time: "11:00", timeZone: "Europe/Lisbon" },
      durationMinutes: 60,
      location: { name: "Cafe", latitude: 38.71, longitude: -9.14 },
    });
    const museum = makeStop({
      id: "s-museum",
      title: "Booked museum",
      category: "activity",
      position: 1,
      start: { date: "2026-05-15", time: "11:10", timeZone: "Europe/Lisbon" },
      location: { name: "Museum", latitude: 38.72, longitude: -9.13 },
    });
    const booking: TripBooking = {
      id: "b1",
      title: "Museum timed ticket",
      category: "activity",
      stopIds: ["s-museum"],
    };
    const daySlots: TripDaySlot[] = [
      {
        date: "2026-05-15",
        dayNumber: 1,
        isOutsideTripRange: false,
        stops: [breakfast, museum],
      },
      {
        date: "2026-05-16",
        dayNumber: 2,
        isOutsideTripRange: false,
        stops: [],
      },
    ];
    const leg: TravelLeg = {
      date: "2026-05-15",
      fromEndpoint: stopEndpointKey("s-breakfast"),
      toEndpoint: stopEndpointKey("s-museum"),
      toStopId: "s-museum",
      fromTitle: "Breakfast",
      toTitle: "Booked museum",
      mode: "walking",
      durationSeconds: 18 * 60,
      distanceMeters: 1450,
      status: "estimated",
      shortfallMinutes: 8,
    };
    const legsByPairKey = new Map<string, TravelLeg>([
      [travelPairKey(leg.fromEndpoint, leg.toEndpoint), leg],
    ]);
    const legsByDate = new Map<string, TravelLeg[]>([["2026-05-15", [leg]]]);

    const onKeepConflict = vi.fn();

    const { rerender } = render(
      <TripItineraryTab
        daySlots={daySlots}
        revision={1}
        tripZone="Europe/Lisbon"
        tripBookings={[booking]}
        travelLegsByPairKey={legsByPairKey}
        travelLegsByDate={legsByDate}
        onSetTravelMode={vi.fn()}
        onKeepConflict={onKeepConflict}
        onReorder={vi.fn()}
        activeSelectedDay="2026-05-15"
        totalStops={2}
        defaultAddDayDate="2026-05-15"
        busy={false}
        onSelectDay={vi.fn()}
        onAddStop={vi.fn()}
        onShowOnMap={vi.fn()}
        onLocate={vi.fn()}
        onEdit={vi.fn()}
        onMoveUp={vi.fn()}
        onMoveDown={vi.fn()}
        onMoveDay={vi.fn()}
        onDelete={vi.fn()}
      />,
    );

    // Single-day view shows the 8-minute shortfall + Edit / Move / Change mode / Keep conflict
    const singleDayText = screen.getByText(/8 min short for Booked museum/i);
    expect(singleDayText).toBeVisible();
    const banner = singleDayText.closest(".travel-leg-issue-banner") as HTMLElement;
    expect(within(banner).getByRole("button", { name: "Edit" })).toBeVisible();
    expect(within(banner).getByRole("button", { name: "Move" })).toBeVisible();
    expect(within(banner).getByRole("button", { name: "Change mode" })).toBeVisible();
    expect(within(banner).getByRole("button", { name: "Keep conflict" })).toBeVisible();

    // All-day view shows the exact same warning and controls
    rerender(
      <TripItineraryTab
        daySlots={daySlots}
        revision={1}
        tripZone="Europe/Lisbon"
        tripBookings={[booking]}
        travelLegsByPairKey={legsByPairKey}
        travelLegsByDate={legsByDate}
        onSetTravelMode={vi.fn()}
        onKeepConflict={onKeepConflict}
        onReorder={vi.fn()}
        activeSelectedDay="all"
        totalStops={2}
        defaultAddDayDate="2026-05-15"
        busy={false}
        onSelectDay={vi.fn()}
        onAddStop={vi.fn()}
        onShowOnMap={vi.fn()}
        onLocate={vi.fn()}
        onEdit={vi.fn()}
        onMoveUp={vi.fn()}
        onMoveDown={vi.fn()}
        onMoveDay={vi.fn()}
        onDelete={vi.fn()}
      />,
    );

    expect(screen.getByText(/8 min short for Booked museum/i)).toBeVisible();
    fireEvent.click(screen.getByRole("button", { name: "Keep conflict" }));
    expect(onKeepConflict).toHaveBeenCalledTimes(1);
  });
});
