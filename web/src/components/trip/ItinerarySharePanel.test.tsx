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
  it("excludes notes and booking references by default and builds WhatsApp, Gmail, Email, and Telegram links", async () => {
    const user = userEvent.setup();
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

    const preview = screen.getByLabelText("Itinerary preview");
    expect(preview.textContent).toContain("10:00 - 12:00 - *Sao Jorge Castle*");
    expect(preview.textContent).toContain("R. de Santa Cruz do Castelo, Lisbon");
    expect(preview.textContent).toContain("https://www.google.com/maps/dir/");
    expect(preview.textContent).not.toContain("Private castle note");
    expect(preview.textContent).not.toContain("CASTLE-XYZ");
    expect(preview.textContent).not.toContain("Pasteis de Belem");

    const whatsappLink = screen.getByRole("link", { name: "WhatsApp" });
    expect(whatsappLink.getAttribute("href")).toMatch(/^https:\/\/wa\.me\/\?text=/);

    const gmailLink = screen.getByRole("link", { name: "Gmail" });
    expect(gmailLink.getAttribute("href")).toMatch(/^https:\/\/mail\.google\.com\/mail\/\?/);

    const emailLink = screen.getByRole("link", { name: "Email" });
    expect(emailLink.getAttribute("href")).toMatch(/^mailto:\?subject=/);

    const telegramLink = screen.getByRole("link", { name: "Telegram" });
    expect(telegramLink.getAttribute("href")).toMatch(/^https:\/\/t\.me\/share\/url\?/);

    // Opt in to notes and booking references
    await user.click(screen.getByLabelText("Include notes"));
    await user.click(screen.getByLabelText("Include booking references"));

    expect(preview.textContent).toContain("Private castle note");
    expect(preview.textContent).toContain("Ref: TicketOffice CASTLE-XYZ");

    // Switch to Whole trip and Markdown preview
    await user.click(screen.getByRole("button", { name: /Whole trip/ }));
    await user.click(screen.getByRole("button", { name: "Markdown" }));

    expect(preview.textContent).toContain("# Lisbon Escape");
    expect(preview.textContent).toContain("Pasteis de Belem");
    expect(preview.textContent).toContain("[Directions](https://www.google.com/maps/dir/");
  });

  it("triggers file downloads for .txt, .md, and .ics exports", async () => {
    const user = userEvent.setup();
    const downloadSpy = vi
      .spyOn(itineraryShare, "downloadTextFile")
      .mockImplementation(() => {});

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

    await user.click(screen.getByRole("button", { name: "Text (.txt)" }));
    await user.click(screen.getByRole("button", { name: "Markdown (.md)" }));
    await user.click(screen.getByRole("button", { name: "Calendar (.ics)" }));

    expect(downloadSpy).toHaveBeenCalledTimes(3);
    expect(downloadSpy.mock.calls[0]?.[0]).toBe("lisbon-escape-2026-06-10.txt");
    expect(downloadSpy.mock.calls[1]?.[0]).toBe("lisbon-escape-2026-06-10.md");
    expect(downloadSpy.mock.calls[2]?.[0]).toBe("lisbon-escape-2026-06-10.ics");
    downloadSpy.mockRestore();
  });
});
