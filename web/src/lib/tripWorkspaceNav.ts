export type TripDestination = "plan" | "explore" | "saved" | "bookings";
export type PhoneWorkspaceView = "list" | "map";

export interface TripNavState {
  tab?: TripDestination;
  view?: PhoneWorkspaceView;
  day?: string;
  bookingId?: string;
  stopId?: string;
}

const VALID_DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

export function parseTripDestinationParam(raw: string | null): TripDestination | undefined {
  if (!raw) return undefined;
  switch (raw.toLowerCase()) {
    case "plan":
    case "itinerary":
      return "plan";
    case "explore":
      return "explore";
    case "saved":
      return "saved";
    case "bookings":
    case "tickets":
      return "bookings";
    default:
      return undefined;
  }
}

export function parseTripNavSearch(search: string): TripNavState {
  const params = new URLSearchParams(search);
  const tab = parseTripDestinationParam(params.get("tab"));
  const rawView = params.get("view");
  const view: PhoneWorkspaceView | undefined =
    rawView === "list" || rawView === "map" ? rawView : undefined;
  const rawDay = params.get("day");
  const day =
    rawDay === "all" || (rawDay && VALID_DATE_RE.test(rawDay)) ? rawDay : undefined;
  const bookingId = params.get("booking")?.trim() || undefined;
  const stopId = params.get("stop")?.trim() || undefined;
  return { tab, view, day, bookingId, stopId };
}

export function buildTripNavSearch(state: TripNavState): string {
  const params = new URLSearchParams();
  if (state.tab) {
    params.set("tab", state.tab);
  }
  if (state.view === "map") {
    params.set("view", "map");
  }
  if (state.day) {
    params.set("day", state.day);
  }
  if (state.tab === "bookings" && state.bookingId) {
    params.set("booking", state.bookingId);
    if (state.stopId) {
      params.set("stop", state.stopId);
    }
  }
  const encoded = params.toString();
  return encoded ? `?${encoded}` : "";
}

export function isUndatedEmptyTrip(
  trip: { startDate?: string | null; endDate?: string | null },
  dayCount: number,
): boolean {
  return !trip.startDate && !trip.endDate && dayCount === 0;
}

export function resolveInitialTripDestination(
  trip: { startDate?: string | null; endDate?: string | null },
  dayCount: number,
  urlTab?: TripDestination,
): TripDestination {
  if (urlTab) return urlTab;
  return isUndatedEmptyTrip(trip, dayCount) ? "saved" : "plan";
}

/**
 * Resolves the default day date for creating a stop without ever silently
 * falling back to today's calendar date on an undated trip.
 */
export function resolveDefaultAddDayDate(
  daySlots: readonly { date: string }[],
  activeSelectedDay: string,
  tripStartDate?: string | null,
): string {
  if (activeSelectedDay && activeSelectedDay !== "all") {
    return activeSelectedDay;
  }
  if (daySlots[0]?.date) {
    return daySlots[0].date;
  }
  return tripStartDate ?? "";
}
