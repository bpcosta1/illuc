import { describe, expect, it } from "vitest";
import {
  createEmptyBookingDraft,
  createEmptyStopDraft,
  createEmptyTripDraft,
  draftToCreateTripRequest,
  draftToUpdateTripRequest,
  tripToDraft,
  parseStopDraft,
  validateTripDraft,
} from "./drafts";

describe("draft validation and serialization", () => {
  it("validates trip drafts and serializes cleared optional fields as explicit null", () => {
    const invalid = createEmptyTripDraft("");
    invalid.startDate = "2026-10-15";
    invalid.endDate = "2026-10-10";
    invalid.homeTimeZone = "Invalid/Zone";

    const errors = validateTripDraft(invalid);
    expect(errors.map((e) => e.field)).toEqual(["title", "endDate", "homeTimeZone"]);

    const valid = createEmptyTripDraft("Europe/Lisbon");
    valid.title = "  Autumn Coast  ";
    valid.description = "   ";
    valid.startDate = "2026-10-10";
    valid.endDate = "";

    expect(validateTripDraft(valid)).toEqual([]);
    expect(draftToUpdateTripRequest(valid, 4)).toEqual({
      expectedRevision: 4,
      title: "Autumn Coast",
      description: null,
      startDate: "2026-10-10",
      endDate: null,
      homeTimeZone: "Europe/Lisbon",
    });
  });

  it("rejects impossible dates and times entered directly into the picker fields", () => {
    const trip = createEmptyTripDraft("");
    trip.title = "Spring";
    trip.startDate = "2027-02-29";
    expect(validateTripDraft(trip).map(error => error.field)).toEqual(["startDate"]);

    const stop = createEmptyStopDraft("2028-02-29", "");
    stop.title = "Lunch";
    stop.start = { enabled: true, date: "2028-02-30", time: "24:00", timeZone: "" };
    expect(parseStopDraft(stop).errors.map(error => error.field)).toEqual(["start.date", "start.time"]);
    stop.start.date = stop.dayDate;
    stop.start.time = "09:60";
    expect(parseStopDraft(stop).errors.map(error => error.field)).toEqual(["start.time"]);
  });

  it("only sends destination changes and carries the selected location in new trips", () => {
    const destination = {
      name: "Lisbon", latitude: 38.7223, longitude: -9.1393,
      metadata: { attribution: ["Fixture attribution"] },
    };
    const draft = tripToDraft({
      id: "trip", title: "Portugal", revision: 1, destination,
      createdAt: "2026-10-10T00:00:00Z", updatedAt: "2026-10-10T00:00:00Z",
      role: "owner", memberCount: 1,
    });
    expect(draftToUpdateTripRequest(draft, 1)).not.toHaveProperty("destination");
    expect(draftToUpdateTripRequest({ ...draft, destination: null }, 1)).toHaveProperty("destination", null);
    expect(draftToCreateTripRequest({ ...draft, destination })).toHaveProperty("destination", destination);
  });

  it("validates stop coordinates pairing, moment ordering, and booking URLs", () => {
    const draft = createEmptyStopDraft("2026-10-10", "Europe/Lisbon");
    draft.title = "Flight to Tokyo";
    draft.category = "flight";
    draft.start = { enabled: true, date: "2026-10-10", time: "22:15", timeZone: "Europe/Lisbon" };
    draft.end = { enabled: true, date: "2026-10-10", time: "21:00", timeZone: "Europe/Lisbon" };
    draft.location = { name: "Lisbon Airport", address: "Terminal 1", latitude: "38.77", longitude: "" };
    draft.bookings = [
      {
        ...createEmptyBookingDraft(),
        provider: "TAP",
        referenceCode: "",
        url: "ftp://example.com/ticket",
      },
    ];

    const parsed = parseStopDraft(draft);
    const fields = parsed.errors.map((e) => e.field);
    expect(fields).toContain("end");
    expect(fields).toContain("location");
    expect(fields).toContain("bookings[0].referenceCode");
    expect(fields).toContain("bookings[0].url");
  });

  it("builds valid stop payloads preserving existing booking IDs and omitting empty booking rows", () => {
    const draft = createEmptyStopDraft("2026-10-10", "Europe/Lisbon");
    draft.title = "Overnight Flight";
    draft.category = "flight";
    draft.start = { enabled: true, date: "2026-10-10", time: "22:15", timeZone: "Europe/Lisbon" };
    draft.end = { enabled: true, date: "2026-10-11", time: "17:40", timeZone: "Asia/Tokyo" };
    draft.location = {
      name: "Lisbon Airport",
      address: "Alameda das Comunidades Portuguesas",
      latitude: "38.7756",
      longitude: "-9.1354",
    };
    draft.arrivalLocation = {
      name: "Haneda Airport",
      address: "Terminal 3",
      latitude: "",
      longitude: "",
    };
    draft.notes = "Check in opens 3h before departure.";
    draft.bookings = [
      {
        clientKey: "b1",
        id: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
        provider: "ANA",
        referenceCode: "NH882K",
        url: "https://example.com/booking/NH882K",
        notes: "Seat 14A",
      },
      createEmptyBookingDraft(),
    ];

    const parsed = parseStopDraft(draft);
    expect(parsed.errors).toEqual([]);
    const payload = parsed.updatePayload(3);
    expect(payload.expectedRevision).toBe(3);
    expect(payload.location?.latitude).toBe(38.7756);
    expect(payload.arrivalLocation?.name).toBe("Haneda Airport");
    expect(payload.bookings).toHaveLength(1);
    expect(payload.bookings?.[0]?.id).toBe("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
  });

  it("preserves savedPlaceId on stop payloads and serializes shiftFlexibleDays on trip updates", () => {
    const draft = createEmptyStopDraft("2026-10-10", "Europe/Lisbon");
    draft.title = "LX Factory";
    draft.savedPlaceId = "sp-lx-1";
    const parsed = parseStopDraft(draft);
    expect(parsed.errors).toEqual([]);
    expect(parsed.createPayload(2).savedPlaceId).toBe("sp-lx-1");
    expect(parsed.updatePayload(2).savedPlaceId).toBe("sp-lx-1");

    const tripDraft = createEmptyTripDraft("Europe/Lisbon");
    tripDraft.title = "Lisbon";
    tripDraft.startDate = "2026-10-12";
    tripDraft.endDate = "2026-10-15";
    expect(draftToUpdateTripRequest(tripDraft, 3)).not.toHaveProperty("shiftFlexibleDays");
    expect(draftToUpdateTripRequest(tripDraft, 3, { shiftFlexibleDays: true })).toMatchObject({
      expectedRevision: 3,
      shiftFlexibleDays: true,
    });
  });
});
