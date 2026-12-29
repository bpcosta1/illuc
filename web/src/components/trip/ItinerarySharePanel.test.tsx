import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { TripSnapshot } from "../../api/types";
import { buildTripDaySlots } from "../../lib/dates";
import * as itineraryShare from "../../lib/itineraryShare";
import { ItinerarySharePanel } from "./ItinerarySharePanel";

function makeTestSnapshot(): TripSnapshot {
  return {
    snapshotVersion: 2,
    generatedAt: "2026-05-01T00:00:00Z",
    trip: {
      id: "trip-share-1",
      title: "Lisbon Escape",
      destination: { name: "Lisbon", latitude: 38.7223, longitude: -9.1393 },
      description: "Private trip memo",
      startDate: "2026-06-10",
      endDate: "2026-06-11",
      homeTimeZone: "Europe/Lisbon",
      revision: 1,
      createdAt: "2026-05-01T00:00:00Z",
      updatedAt: "2026-05-01T00:00:00Z",
      role: "viewer",
      memberCount: 2,
    },
    days: [
      {
        date: "2026-06-10",
        title: "Alfama",
        notes: "Private day note",
        stops: [
          {
            id: "s-1",
            tripId: "trip-share-1",
            dayDate: "2026-06-10",
            position: 0,
            category: "activity",
            title: "Sao Jorge Castle",
            start: { date: "2026-06-10", time: "10:00", timeZone: "Europe/Lisbon" },
            end: { date: "2026-06-10", time: "12:00", timeZone: "Europe/Lisbon" },
            location: {
              name: "Castelo de S. Jorge",
              address: "R. de Santa Cruz do Castelo, Lisbon",
              latitude: 38.7139,
              longitude: -9.1334,
            },
            notes: "Private castle note",
            bookings: [],
            createdAt: "2026-05-01T00:00:00Z",
            updatedAt: "2026-05-01T00:00:00Z",
          },
        ],
      },
      {
        date: "2026-06-11",
        title: "Belem",
        stops: [
          {
            id: "s-2",
            tripId: "trip-share-1",
            dayDate: "2026-06-11",
            position: 0,
            category: "food",
            title: "Pasteis de Belem",
            start: { date: "2026-06-11", time: "09:30", timeZone: "Europe/Lisbon" },
            location: {
              name: "Pasteis de Belem",
              address: "Rua de Belem 84, Lisbon",
              latitude: 38.6975,
              longitude: -9.2032,
            },
            bookings: [],
            createdAt: "2026-05-01T00:00:00Z",
            updatedAt: "2026-05-01T00:00:00Z",
          },
        ],
      },
    ],
    stays: [],
    transports: [],
    bookings: [
      {
        id: "b-1",
        title: "Castle Entry",
        category: "activity",
        provider: "TicketOffice",
        referenceCode: "CASTLE-XYZ",
        stopIds: ["s-1"],
        stayIds: [],
        transportIds: [],
      },
    ],
    savedPlaces: [],
    collections: [],
    travelLegPreferences: [],
  };
}

describe("ItinerarySharePanel", () => {
  it("keeps the UI minimal with PDF download and brand app share buttons and zero privacy/format toggles", async () => {
    const user = userEvent.setup();
    const downloadSpy = vi
      .spyOn(itineraryShare, "downloadItineraryPdf")
      .mockImplementation(() => {});
    const openSpy = vi.spyOn(window, "open").mockImplementation(() => null);

    const snapshot = makeTestSnapshot();
    const daySlots = buildTripDaySlots(snapshot.trip, snapshot.days);

    render(
      <ItinerarySharePanel
        snapshot={snapshot}
        daySlots={daySlots}
        initialScope="day"
        initialDayDate="2026-06-10"
      />,
    );

    // No checkboxes, no text/markdown/ical export clutter
    expect(screen.queryAllByRole("checkbox")).toHaveLength(0);
    expect(screen.queryByText(/Markdown/i)).toBeNull();
    expect(screen.queryByText(/\.ics/i)).toBeNull();

    // PDF filename + Download button
    expect(screen.getByText("lisbon-escape-day-1-2026-06-10.pdf")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Download" }));
    expect(downloadSpy).toHaveBeenCalledTimes(1);

    // Direct app share triggers PDF download + opens app
    await user.click(screen.getByRole("button", { name: "WhatsApp" }));
    expect(downloadSpy).toHaveBeenCalledTimes(2);
    expect(openSpy).toHaveBeenCalledWith(
      expect.stringMatching(/^https:\/\/wa\.me\/\?text=/),
      "_blank",
      "noopener,noreferrer",
    );

    await user.click(screen.getByRole("button", { name: "Gmail" }));
    expect(openSpy).toHaveBeenCalledWith(
      expect.stringMatching(/^https:\/\/mail\.google\.com\/mail\/\?/),
      "_blank",
      "noopener,noreferrer",
    );

    await user.click(screen.getByRole("button", { name: "Telegram" }));
    expect(openSpy).toHaveBeenCalledWith(
      expect.stringMatching(/^https:\/\/t\.me\/share\/url\?/),
      "_blank",
      "noopener,noreferrer",
    );

    downloadSpy.mockRestore();
    openSpy.mockRestore();
  });

  it("allows switching between full trip and specific days when allowDaySwitch is enabled", async () => {
    const user = userEvent.setup();
    const snapshot = makeTestSnapshot();
    const daySlots = buildTripDaySlots(snapshot.trip, snapshot.days);

    render(
      <ItinerarySharePanel
        snapshot={snapshot}
        daySlots={daySlots}
        initialScope="trip"
        allowDaySwitch
      />,
    );

    expect(screen.getByText("lisbon-escape-itinerary.pdf")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /Day 2/ }));
    expect(screen.getByText("lisbon-escape-day-2-2026-06-11.pdf")).toBeInTheDocument();
  });
});
