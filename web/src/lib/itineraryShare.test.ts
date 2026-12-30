import { describe, expect, it } from "vitest";
import type { TripSnapshot } from "../api/types";
import { buildTripDaySlots } from "./dates";
import {
  buildGmailShareUrl,
  buildMailtoShareUrl,
  buildRedactedItinerary,
  buildTelegramShareUrl,
  buildWhatsAppShareUrl,
  generateItineraryPdfBytes,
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
              name: "Café Majestic",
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
          address: "Praça da Ribeira 1, Porto",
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
              name: "São Bento Station",
              address: "Praça de Almeida Garrett, Porto",
              latitude: 41.1456,
              longitude: -8.6107,
            },
            arrivalDate: "2026-05-15",
            arrivalTime: "15:45",
            arrivalTimeZone: "Europe/Lisbon",
            arrivalLocation: {
              name: "Régua Station",
              address: "Peso da Régua",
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
    ],
    savedPlaces: [],
    collections: [],
    travelLegPreferences: [],
  };
}

describe("itineraryShare PDF generator", () => {
  it("builds a redacted single-day PDF containing times, addresses, and clickable Google Maps links while excluding notes, booking refs, and hidden transports", () => {
    const snapshot = makeSnapshot();
    const daySlots = buildTripDaySlots(
      snapshot.trip,
      snapshot.days,
      snapshot.stays,
      snapshot.transports,
    );

    const doc = buildRedactedItinerary(snapshot, daySlots, "day", "2026-05-15");
    expect(doc.filename).toBe("porto-weekend-day-2-2026-05-15.pdf");
    expect(doc.days).toHaveLength(1);
    expect(doc.totalStops).toBe(2);

    const pdfBytes = generateItineraryPdfBytes(doc);
    const pdfText = new TextDecoder("latin1").decode(pdfBytes);

    expect(pdfText.startsWith("%PDF-1.4\n")).toBe(true);
    expect(pdfText.trimEnd().endsWith("%%EOF")).toBe(true);
    expect(pdfText).toContain("xref\n");
    expect(pdfText).toContain("Porto Weekend");
    expect(pdfText).toContain("Coffee at Majestic");
    expect(pdfText).toContain("Livraria Lello");
    expect(pdfText).toContain("Douro River Train");
    expect(pdfText).toContain("Starting from Hotel Ribeira");
    expect(pdfText).toContain("09:30 - 10:30");
    expect(pdfText).toContain("Rua de Santa Catarina 112, Porto");
    expect(pdfText).toContain(
      "/URI (https://www.google.com/maps/dir/?api=1&destination=41.1472%2C-8.6066&travelmode=walking)",
    );

    // Strictly excluded private data
    expect(pdfText).not.toContain("Hidden Rental Car");
    expect(pdfText).not.toContain("Private trip note");
    expect(pdfText).not.toContain("Private day 2 note");
    expect(pdfText).not.toContain("Private stop note");
    expect(pdfText).not.toContain("Private door PIN");
    expect(pdfText).not.toContain("Private seat preference");
    expect(pdfText).not.toContain("LELLO-7788");
    expect(pdfText).not.toContain("TF-SECRET-99");
    expect(pdfText).not.toContain("private.example");
    expect(pdfText).not.toContain("Dinner at Cantinho");
  });

  it("paginates cleanly for full-trip exports with many stops", () => {
    const snapshot = makeSnapshot();
    const manyStops = Array.from({ length: 16 }, (_, idx) => ({
      id: `extra-${idx}`,
      tripId: "trip-1",
      dayDate: "2026-05-15",
      position: idx,
      category: "activity" as const,
      title: `Viewpoint Stop ${idx + 1}`,
      start: { date: "2026-05-15", time: `${String(8 + Math.floor(idx / 2)).padStart(2, "0")}:00`, timeZone: "Europe/Lisbon" },
      location: {
        name: `Viewpoint ${idx + 1}`,
        address: `Rua das Flores ${10 + idx}, Porto, Portugal`,
        latitude: 41.14 + idx * 0.001,
        longitude: -8.61,
      },
      bookings: [],
      createdAt: "2026-05-01T10:00:00Z",
      updatedAt: "2026-05-01T10:00:00Z",
    }));
    snapshot.days[1]!.stops = manyStops;

    const daySlots = buildTripDaySlots(
      snapshot.trip,
      snapshot.days,
      snapshot.stays,
      snapshot.transports,
    );
    const doc = buildRedactedItinerary(snapshot, daySlots, "trip", null);
    const pdfText = new TextDecoder("latin1").decode(generateItineraryPdfBytes(doc));

    expect(doc.filename).toBe("porto-weekend-itinerary.pdf");
    expect(pdfText).toMatch(/Page 1 of [2-9]/);
    expect(pdfText).toMatch(/Page 2 of [2-9]/);
  });

  it("builds valid share handoff URLs for WhatsApp, Gmail, mailto, and Telegram", () => {
    expect(buildWhatsAppShareUrl("Porto Day 2")).toBe("https://wa.me/?text=Porto%20Day%202");
    const gmail = buildGmailShareUrl("Porto Day 2", "Itinerary attached");
    expect(gmail).toContain("https://mail.google.com/mail/?");
    expect(gmail).toContain("su=Porto+Day+2");
    expect(buildMailtoShareUrl("Porto Day 2", "Itinerary attached")).toBe(
      "mailto:?subject=Porto%20Day%202&body=Itinerary%20attached",
    );
    expect(buildTelegramShareUrl("Porto Day 2")).toBe(
      "https://t.me/share/url?url=&text=Porto%20Day%202",
    );
  });
});
