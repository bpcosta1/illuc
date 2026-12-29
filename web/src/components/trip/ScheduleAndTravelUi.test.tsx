import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { ItineraryStop, TravelLegMode, TripBooking } from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import { stopEndpointKey } from "../../lib/dayOrigins";
import { travelPairKey } from "../../lib/schedulePlanning";
import type { TravelLeg } from "../../lib/useDayTravel";
import { DayTravelSummary } from "./TravelTotalsBanner";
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
  it("groups walking and cycling by mode and preserves the incomplete estimate warning", () => {
    const toggle = vi.fn();
    const legs = (["walking", "cycling", "walking", "driving"] as const).map((mode, index) => ({
      mode,
      fromEndpoint: "stop:" + index,
      toEndpoint: "stop:" + (index + 1),
      toStopId: String(index + 1),
      status: mode === "driving" ? "failed" as const : "estimated" as const,
      durationSeconds: [540, 420, 840, null][index] ?? null,
      distanceMeters: null,
    }));
    render(<DayTravelSummary legs={legs} stopCount={5} collapsed={false} onToggle={toggle} />);
    const summary = screen.getByRole("button", { expanded: true });
    expect(summary).toHaveAccessibleName(/5 stops.*Walking 23 min.*Cycling 7 min.*1 leg unestimated/);
    expect(summary).not.toHaveAccessibleName(/Driving/);
    fireEvent.click(summary);
    expect(toggle).toHaveBeenCalledOnce();
  });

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
    expect(screen.getByRole("menuitem", { name: /Directions from Morning cafe to Castle entry/ }))
      .toHaveAttribute("href", expect.stringContaining("google.com/maps/dir/"));
    expect(screen.getByRole("menuitemradio", { name: "Driving" })).toBeVisible();
    expect(screen.getByRole("menuitemradio", { name: "Cycling" })).toBeVisible();
    expect(screen.getByRole("menuitemradio", { name: "Skip this leg" })).toBeVisible();

    const minutesInput = screen.getByLabelText("Manual public transport minutes");
    fireEvent.change(minutesInput, { target: { value: "25" } });
    fireEvent.click(screen.getByRole("button", { name: "Apply" }));

    expect(onSetMode).toHaveBeenCalledWith("stop:s1", "transit", 25, "stop:s2");
  });

  it("keeps uncertain timing compact and makes the explanation and actions available", () => {
    const source = makeStop({ id: "cafe", title: "Cafe" });
    const target = makeStop({ id: "park", title: "Park" });
    const keep = vi.fn();
    render(
      <TravelLegConnector
        fromStop={source}
        toStop={target}
        routingAvailable
        autoEnabled
        onSetMode={vi.fn()}
        onKeepConflict={keep}
        scheduleIssue={{
          id: "unknown", kind: "unknown_duration", severity: "unknown", direction: "leg",
          fromEndpoint: "stop:cafe", fromTitle: source.title, toEndpoint: "stop:park",
          toTitle: target.title, toStopId: target.id, sourceIsFixed: false, targetIsFixed: false,
          message: "Duration not set for Cafe.",
        }}
      />,
    );
    const disclosure = screen.getByRole("button", { name: "Duration missing", expanded: false });
    expect(screen.queryByText("Duration not set for Cafe.")).toBeNull();
    fireEvent.click(disclosure);
    expect(screen.getByText("Duration not set for Cafe.")).toBeVisible();
    fireEvent.click(screen.getByRole("button", { name: "Keep conflict" }));
    expect(keep).toHaveBeenCalledWith("unknown");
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

  it("opens the route time estimate menu upwards when near the bottom of the viewport", () => {
    const fromStop = makeStop({
      id: "s-bottom-1",
      title: "Hotel",
      location: { name: "Hotel", latitude: 40.75, longitude: -73.99 },
    });
    const toStop = makeStop({
      id: "s-bottom-2",
      title: "Park",
      location: { name: "Park", latitude: 40.754, longitude: -73.984 },
    });
    const leg: TravelLeg = {
      date: "2026-05-15",
      fromEndpoint: stopEndpointKey("s-bottom-1"),
      toEndpoint: stopEndpointKey("s-bottom-2"),
      toStopId: "s-bottom-2",
      fromTitle: "Hotel",
      toTitle: "Park",
      mode: "walking",
      durationSeconds: 960,
      distanceMeters: 1030,
      status: "estimated",
    };

    const originalInnerHeight = window.innerHeight;
    Object.defineProperty(window, "innerHeight", { configurable: true, value: 800 });

    render(
      <TravelLegConnector
        fromStop={fromStop}
        toStop={toStop}
        leg={leg}
        routingAvailable
        autoEnabled
        onSetMode={vi.fn()}
      />,
    );

    const trigger = screen.getByRole("button", { name: /Travel from Hotel to Park/i });
    vi.spyOn(trigger, "getBoundingClientRect").mockReturnValue({
      x: 40,
      y: 720,
      top: 720,
      bottom: 754,
      left: 40,
      right: 220,
      width: 180,
      height: 34,
      toJSON: () => ({}),
    });

    fireEvent.click(trigger);

    const menu = screen.getByRole("menu", { name: /Travel mode to Park/i });
    expect(menu).toHaveAttribute("data-placement", "top");

    Object.defineProperty(window, "innerHeight", { configurable: true, value: originalInnerHeight });
  });

  it("renders live public transport line badges, leg breakdown, typical schedule note, and transit directions link", () => {
    const onSetMode = vi.fn();
    const fromStop = makeStop({
      id: "esb",
      title: "Empire State Building",
      location: { name: "Empire State Building", latitude: 40.7484, longitude: -73.9857 },
    });
    const toStop = makeStop({
      id: "moma",
      title: "MoMA",
      location: { name: "MoMA", latitude: 40.7614, longitude: -73.9776 },
    });

    const transitLeg: TravelLeg = {
      date: "2027-05-15",
      fromEndpoint: stopEndpointKey("esb"),
      toEndpoint: stopEndpointKey("moma"),
      toStopId: "moma",
      fromTitle: "Empire State Building",
      toTitle: "MoMA",
      fromLocation: fromStop.location,
      toLocation: toStop.location,
      mode: "transit",
      manualDurationMinutes: null,
      durationSeconds: 1080,
      distanceMeters: null,
      status: "estimated",
      transitRoute: {
        durationSeconds: 1080,
        walkingDurationSeconds: 420,
        walkingDistanceMeters: 520,
        transfers: 0,
        scheduleType: "typical",
        legs: [
          { mode: "walk", durationSeconds: 240, distanceMeters: 260, toName: "34 St-Herald Sq" },
          {
            mode: "subway",
            durationSeconds: 360,
            line: "D",
            lineColor: "#EB6800",
            lineTextColor: "#FFFFFF",
            headsign: "Norwood-205 St",
            fromName: "34 St-Herald Sq",
            toName: "47-50 Sts-Rockefeller Ctr",
            stopCount: 2,
          },
          { mode: "walk", durationSeconds: 180, distanceMeters: 260, fromName: "47-50 Sts-Rockefeller Ctr" },
        ],
        geometry: {
          type: "MultiLineString",
          coordinates: [
            [[-73.9857, 40.7484], [-73.9878, 40.7497]],
            [[-73.9878, 40.7497], [-73.9813, 40.7586]],
            [[-73.9813, 40.7586], [-73.9776, 40.7614]],
          ],
        },
        attribution: ["Transitous", "© OpenStreetMap contributors"],
      },
    };

    render(
      <TravelLegConnector
        fromStop={fromStop}
        toStop={toStop}
        leg={transitLeg}
        routingAvailable={false}
        transitAvailable
        autoEnabled
        onSetMode={onSetMode}
      />,
    );

    const trigger = screen.getByRole("button", {
      name: /Travel from Empire State Building to MoMA: D · 2 stops · 18 min/i,
    });
    expect(trigger).toHaveTextContent("D");
    expect(trigger).toHaveTextContent("2 stops");
    expect(trigger).toHaveTextContent("18 min");

    fireEvent.click(trigger);

    const menu = screen.getByRole("menu", { name: /Travel mode to MoMA/i });
    expect(within(menu).getByText("Typical schedule")).toBeVisible();
    expect(within(menu).getByText("18 min · Direct")).toBeVisible();
    expect(within(menu).getByText("34 St-Herald Sq -> 47-50 Sts-Rockefeller Ctr")).toBeVisible();
    expect(within(menu).getByRole("link", { name: "Transitous" })).toHaveAttribute(
      "href",
      "https://transitous.org/sources/",
    );
    const directions = within(menu).getByRole("menuitem", {
      name: /Directions from Empire State Building to MoMA/i,
    });
    expect(directions).toHaveAttribute("href", expect.stringContaining("travelmode=transit"));
    expect(directions).toHaveAttribute("href", expect.stringContaining("origin="));

    fireEvent.click(within(menu).getByRole("menuitemradio", { name: "Public transport" }));
    expect(onSetMode).toHaveBeenCalledWith("stop:esb", "transit", null, "stop:moma");
  });
});
