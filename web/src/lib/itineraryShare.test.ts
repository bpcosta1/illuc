import { describe, expect, it } from "vitest";
import type { TripSnapshot } from "../api/types";
import { buildTripDaySlots } from "./dates";
import {
  buildGmailShareUrl,
  buildItineraryIcs,
  buildMailtoShareUrl,
  buildTelegramShareUrl,
  buildWhatsAppShareUrl,
  DEFAULT_ITINERARY_SHARE_OPTIONS,
  formatItineraryShare,
} from "./itineraryShare";

function makeSnapshot(): TripSnapshot {
  return {
    snapshotVersion: 2,
    generatedAt: "2026-05-01T10:00:00Z",
    trip: {
      id: "trip-1",
      title: "Porto Weekend",
      destination: { name: "Porto, Portugal", latitude: 41.1579, longitude: -8.6291 },
      description: "Private trip note: surprise birthday budget 500 EUR",
      startDate: "2026-05-14",
      endDate: "2026-05-16",
      homeTimeZone: "Europe/Lisbon",
      revision: 3,
      createdAt: "2026-05-01T10:00:00Z",
      updatedAt: "2026-05-01T10:00:00Z",
      role: "owner",
      memberCount: 2,
    },
    days: [
      {
        date: "2026-05-14",
        title: "Arrival",
        notes: "Private day 1 note: pick up SIM card",
        stops: [
          {
            id: "stop-0",
            tripId: "trip-1",
            dayDate: "2026-05-14",
            position: 0,
            category: "food",
            title: "Dinner at Cantinho",
            start: { date: "2026-05-14", time: "20:00", timeZone: "Europe/Lisbon" },
            location: {
              name: "Cantinho do Avillez",
              address: "Rua Mouzinho da Silveira 166, Porto",
              latitude: 41.1432,
              longitude: -8.6138,
            },
            notes: "Private dinner note: mention allergy",
            bookings: [],
            createdAt: "2026-05-01T10:00:00Z",
            updatedAt: "2026-05-01T10:00:00Z",
          },
        ],
      },
      {
        date: "2026-05-15",
        title: "Old Town & River",
        notes: "Private day 2 note: bring cash for boat",
        stops: [
          {
            id: "stop-1",
            tripId: "trip-1",
            dayDate: "2026-05-15",
            position: 0,
            category: "food",
            title: "Coffee at Majestic",
            start: { date: "2026-05-15", time: "09:30", timeZone: "Europe/Lisbon" },
            end: { date: "2026-05-15", time: "10:30", timeZone: "Europe/Lisbon" },
            location: {
              name: "Cafe Majestic",
              address: "Rua de Santa Catarina 112, Porto",
              latitude: 41.1472,
              longitude: -8.6066,
            },
            notes: "Private stop note: table near the window",
            bookings: [
              {
                id: "legacy-ref-1",
                provider: "TheFork",
                referenceCode: "TF-SECRET-99",
                url: "https://private.example/booking/secret",
                notes: "Private booking note",
              },
            ],
            createdAt: "2026-05-01T10:00:00Z",
            updatedAt: "2026-05-01T10:00:00Z",
          },
          {
            id: "stop-2",
            tripId: "trip-1",
            dayDate: "2026-05-15",
            position: 1,
            category: "activity",
            title: "Livraria Lello",
            start: { date: "2026-05-15", time: "11:00", timeZone: "Europe/Lisbon" },
            durationMinutes: 75,
            location: {
              name: "Livraria Lello",
              address: "Rua das Carmelitas 144, Porto",
              latitude: 41.1468,
              longitude: -8.6149,
            },
            notes: "Private voucher code inside ticket PDF",
            bookings: [],
            createdAt: "2026-05-01T10:00:00Z",
            updatedAt: "2026-05-01T10:00:00Z",
          },
        ],
      },
    ],
    stays: [
      {
        id: "stay-1",
        tripId: "trip-1",
        title: "Hotel Ribeira",
        checkInDate: "2026-05-14",
        checkInTime: "15:00",
        checkOutDate: "2026-05-16",
        checkOutTime: "11:00",
        timeZone: "Europe/Lisbon",
        location: {
          name: "Hotel Ribeira",
          address: "Praca da Ribeira 1, Porto",
          latitude: 41.1406,
          longitude: -8.613,
        },
        notes: "Private door PIN 4482",
        tentative: false,
        needsReview: false,
        createdAt: "2026-05-01T10:00:00Z",
        updatedAt: "2026-05-01T10:00:00Z",
      },
    ],
    transports: [
      {
        id: "tr-1",
        tripId: "trip-1",
        title: "Douro River Train",
        mode: "train",
        showOnItinerary: true,
        notes: "Private seat preference note",
        segments: [
          {
            id: "seg-1",
            position: 0,
            mode: "train",
            carrier: "CP",
            serviceNumber: "IR 861",
            departureDate: "2026-05-15",
            departureTime: "14:15",
            departureTimeZone: "Europe/Lisbon",
            departureLocation: {
              name: "Sao Bento Station",
              address: "Praca de Almeida Garrett, Porto",
              latitude: 41.1456,
              longitude: -8.6107,
            },
            arrivalDate: "2026-05-15",
            arrivalTime: "15:45",
            arrivalTimeZone: "Europe/Lisbon",
            arrivalLocation: {
              name: "Regua Station",
              address: "Peso da Regua",
              latitude: 41.1614,
              longitude: -7.7873,
            },
          },
        ],
        createdAt: "2026-05-01T10:00:00Z",
        updatedAt: "2026-05-01T10:00:00Z",
      },
      {
        id: "tr-hidden",
        tripId: "trip-1",
        title: "Hidden Rental Car",
        mode: "car",
        showOnItinerary: false,
        segments: [
          {
            id: "seg-hidden",
            position: 0,
            mode: "car",
            departureDate: "2026-05-15",
            departureTime: "08:00",
          },
        ],
        createdAt: "2026-05-01T10:00:00Z",
        updatedAt: "2026-05-01T10:00:00Z",
      },
    ],
    bookings: [
      {
        id: "bk-1",
        title: "Livraria Lello Entry",
        category: "activity",
        provider: "Lello",
        referenceCode: "LELLO-7788",
        url: "https://private.example/ticket-issuer/7788",
        notes: "Private booking memo",
        stopIds: ["stop-2"],
        stayIds: [],
        transportIds: [],
      },
      {
        id: "bk-2",
        title: "CP Train Ticket",
        category: "transport",
        provider: "CP",
        referenceCode: "CP-9911",
        stopIds: [],
        stayIds: [],
        transportIds: ["tr-1"],
      },
    ],
    savedPlaces: [],
    collections: [],
    travelLegPreferences: [],
  };
}

describe("itineraryShare", () => {
  it("formats a single day for WhatsApp with times, addresses, and directions while excluding notes and booking references by default", () => {
    const snapshot = makeSnapshot();
    const daySlots = buildTripDaySlots(
      snapshot.trip,
      snapshot.days,
      snapshot.stays,
      snapshot.transports,
    );

    const result = formatItineraryShare(
      snapshot,
      daySlots,
      "day",
      "2026-05-15",
      "whatsapp",
      DEFAULT_ITINERARY_SHARE_OPTIONS,
    );

    expect(result.dayCount).toBe(1);
    expect(result.subject).toContain("Porto Weekend");
    expect(result.subject).toContain("Day 2");
    expect(result.text).toContain("*Porto Weekend*");
    expect(result.text).toContain("*Day 2 - Fri, May 15, 2026: Old Town & River*");
    expect(result.text).toContain("Starting from Hotel Ribeira");
    expect(result.text).toContain("Praca da Ribeira 1, Porto");
    expect(result.text).toContain("14:15 - 15:45 - *Douro River Train*");
    expect(result.text).toContain("1. 09:30 - 10:30 - *Coffee at Majestic*");
    expect(result.text).toContain("Cafe Majestic, Rua de Santa Catarina 112, Porto");
    expect(result.text).toContain("2. 11:00 (1h 15m) - *Livraria Lello*");
    expect(result.text).toContain("https://www.google.com/maps/dir/?api=1&destination=41.1472%2C-8.6066&travelmode=walking");

    // Excluded by default: hidden transports, private notes, booking references, private URLs
    expect(result.text).not.toContain("Hidden Rental Car");
    expect(result.text).not.toContain("Private trip note");
    expect(result.text).not.toContain("Private day 2 note");
    expect(result.text).not.toContain("Private stop note");
    expect(result.text).not.toContain("Private door PIN");
    expect(result.text).not.toContain("Private seat preference");
    expect(result.text).not.toContain("LELLO-7788");
    expect(result.text).not.toContain("TF-SECRET-99");
    expect(result.text).not.toContain("CP-9911");
    expect(result.text).not.toContain("private.example");
    // Does not include day 1 stops
    expect(result.text).not.toContain("Dinner at Cantinho");
  });

  it("includes notes and booking references only when explicitly opted in, and never leaks booking URLs", () => {
    const snapshot = makeSnapshot();
    const daySlots = buildTripDaySlots(
      snapshot.trip,
      snapshot.days,
      snapshot.stays,
      snapshot.transports,
    );

    const result = formatItineraryShare(
      snapshot,
      daySlots,
      "day",
      "2026-05-15",
      "plain",
      {
        includeDirections: false,
        includeNotes: true,
        includeBookingReferences: true,
        directionsProvider: "google",
      },
    );

    expect(result.text).toContain("Private trip note");
    expect(result.text).toContain("Private day 2 note: bring cash for boat");
    expect(result.text).toContain("Note: Private stop note: table near the window");
    expect(result.text).toContain("Ref: TheFork TF-SECRET-99");
    expect(result.text).toContain("Ref: Lello LELLO-7788");
    expect(result.text).toContain("Ref: CP CP-9911");
    expect(result.text).not.toContain("https://www.google.com/maps/dir/");
    expect(result.text).not.toContain("private.example");
    expect(result.text).not.toContain("*Porto Weekend*");
  });

  it("supports whole-trip Markdown export and respects the chosen directions provider", () => {
    const snapshot = makeSnapshot();
    const daySlots = buildTripDaySlots(
      snapshot.trip,
      snapshot.days,
      snapshot.stays,
      snapshot.transports,
    );

    const result = formatItineraryShare(
      snapshot,
      daySlots,
      "trip",
      null,
      "markdown",
      {
        ...DEFAULT_ITINERARY_SHARE_OPTIONS,
        directionsProvider: "osm",
      },
    );

    expect(result.dayCount).toBe(3);
    expect(result.text).toContain("# Porto Weekend");
    expect(result.text).toContain("## Day 1 - Thu, May 14, 2026: Arrival");
    expect(result.text).toContain("## Day 2 - Fri, May 15, 2026: Old Town & River");
    expect(result.text).toContain("## Day 3 - Sat, May 16, 2026");
    expect(result.text).toContain("Check-in 15:00 - **Hotel Ribeira**");
    expect(result.text).toContain("Check-out 11:00 - **Hotel Ribeira**");
    expect(result.text).toContain("[Directions](https://www.openstreetmap.org/directions?to=41.1472,-8.6066)");
  });

  it("builds valid share URLs for WhatsApp, Gmail, mailto, and Telegram", () => {
    const wa = buildWhatsAppShareUrl("Hello *Porto*");
    expect(wa).toBe("https://wa.me/?text=Hello%20*Porto*");

    const gmail = buildGmailShareUrl("Porto Day 2", "09:30 Coffee");
    expect(gmail).toContain("https://mail.google.com/mail/?");
    expect(gmail).toContain("view=cm");
    expect(gmail).toContain("su=Porto+Day+2");
    expect(gmail).toContain("body=09%3A30+Coffee");

    const mailto = buildMailtoShareUrl("Porto Day 2", "09:30 Coffee");
    expect(mailto).toBe("mailto:?subject=Porto%20Day%202&body=09%3A30%20Coffee");

    const tg = buildTelegramShareUrl("09:30 Coffee");
    expect(tg).toBe("https://t.me/share/url?url=&text=09%3A30%20Coffee");
  });

  it("generates RFC 5545 iCalendar (.ics) output with privacy defaults", () => {
    const snapshot = makeSnapshot();
    const daySlots = buildTripDaySlots(
      snapshot.trip,
      snapshot.days,
      snapshot.stays,
      snapshot.transports,
    );

    const ics = buildItineraryIcs(
      snapshot,
      daySlots,
      "day",
      "2026-05-15",
      DEFAULT_ITINERARY_SHARE_OPTIONS,
      new Date("2026-05-01T12:00:00Z"),
    );

    expect(ics).toContain("BEGIN:VCALENDAR\r\n");
    expect(ics).toContain("SUMMARY:Coffee at Majestic\r\n");
    expect(ics).toContain("DTSTART;TZID=Europe/Lisbon:20260515T093000\r\n");
    expect(ics).toContain("DTEND;TZID=Europe/Lisbon:20260515T103000\r\n");
    expect(ics).toContain("SUMMARY:Livraria Lello\r\n");
    expect(ics).toContain("DTEND;TZID=Europe/Lisbon:20260515T121500\r\n");
    expect(ics).toContain("SUMMARY:Douro River Train\r\n");
    expect(ics).not.toContain("Hidden Rental Car");
    expect(ics).not.toContain("LELLO-7788");
    expect(ics).not.toContain("Private stop note");
    expect(ics).toContain("END:VCALENDAR\r\n");
  });
});
