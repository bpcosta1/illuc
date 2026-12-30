import { describe, expect, it } from "vitest";
import {
  buildTripNavSearch,
  isUndatedEmptyTrip,
  parseTripDestinationParam,
  parseTripNavSearch,
  resolveDefaultAddDayDate,
  resolveInitialTripDestination,
} from "./tripWorkspaceNav";

describe("tripWorkspaceNav", () => {
  it("parses canonical and legacy destination params", () => {
    expect(parseTripDestinationParam("plan")).toBe("plan");
    expect(parseTripDestinationParam("itinerary")).toBe("plan");
    expect(parseTripDestinationParam("explore")).toBe("explore");
    expect(parseTripDestinationParam("saved")).toBe("saved");
    expect(parseTripDestinationParam("bookings")).toBe("bookings");
    expect(parseTripDestinationParam("tickets")).toBe("bookings");
    expect(parseTripDestinationParam("unknown")).toBeUndefined();
    expect(parseTripDestinationParam(null)).toBeUndefined();
  });

  it("round-trips query search state for browser history", () => {
    expect(buildTripNavSearch({ tab: "plan", view: "list" })).toBe("?tab=plan");
    expect(buildTripNavSearch({ tab: "explore", day: "2027-05-14" })).toBe(
      "?tab=explore&day=2027-05-14",
    );
    expect(buildTripNavSearch({ tab: "saved", view: "map", day: "2027-05-14" })).toBe(
      "?tab=saved&view=map&day=2027-05-14",
    );
    expect(
      buildTripNavSearch({
        tab: "bookings",
        view: "map",
        bookingId: "bk-1",
        stopId: "stop-2",
      }),
    ).toBe("?tab=bookings&view=map&booking=bk-1&stop=stop-2");

    expect(parseTripNavSearch("?tab=bookings&view=map&booking=bk-1&stop=stop-2")).toEqual({
      tab: "bookings",
      view: "map",
      day: undefined,
      bookingId: "bk-1",
      stopId: "stop-2",
    });
  });

  it("lands undated empty trips in Saved and dated or populated trips in Plan", () => {
    expect(isUndatedEmptyTrip({ startDate: null, endDate: null }, 0)).toBe(true);
    expect(isUndatedEmptyTrip({ startDate: "2027-05-14", endDate: null }, 0)).toBe(false);
    expect(isUndatedEmptyTrip({ startDate: null, endDate: null }, 1)).toBe(false);

    expect(resolveInitialTripDestination({ startDate: null, endDate: null }, 0)).toBe("saved");
    expect(resolveInitialTripDestination({ startDate: null, endDate: null }, 0, "bookings")).toBe(
      "bookings",
    );
    expect(resolveInitialTripDestination({ startDate: "2027-05-14", endDate: "2027-05-16" }, 3)).toBe(
      "plan",
    );
  });

  it("never falls back to today when resolving default add day on an undated trip", () => {
    expect(resolveDefaultAddDayDate([], "all", null)).toBe("");
    expect(resolveDefaultAddDayDate([], "all", "2027-05-14")).toBe("2027-05-14");
    expect(resolveDefaultAddDayDate([{ date: "2027-05-15" }], "all", null)).toBe("2027-05-15");
    expect(resolveDefaultAddDayDate([{ date: "2027-05-15" }], "2027-05-16", null)).toBe(
      "2027-05-16",
    );
  });
});
