import type {
  CreateTripRequest,
  ItineraryStop,
  Trip,
} from "../../../api/types";
import {
  buildSnapshot,
  jsonResponse,
  type MockTripEntry,
  type MockTripRequest,
} from "./mockTripData";

export function handleTripListRoutes({
  state,
  url,
  method,
  body,
  nextUuid,
}: MockTripRequest): Response | undefined {
  if (url.pathname === "/api/v1/trips" && method === "GET") {
    const trips = [...state.trips.values()].map((entry) => ({
      ...entry.trip,
      stopCount: entry.stops.length,
    }));
    return jsonResponse({ trips });
  }

  if (url.pathname === "/api/v1/trips" && method === "POST") {
    const req = body as unknown as CreateTripRequest;
    const now = "2026-10-01T12:00:00Z";
    const trip: Trip = {
      id: nextUuid(),
      title: req.title,
      description: req.description ?? null,
      startDate: req.startDate ?? null,
      endDate: req.endDate ?? null,
      homeTimeZone: req.homeTimeZone ?? null,
      revision: 1,
      createdAt: now,
      updatedAt: now,
      role: "owner",
      owner: {
        id: state.currentUser.id,
        username: state.currentUser.username,
        displayName: state.currentUser.displayName,
      },
      memberCount: 1,
    };
    const entry: MockTripEntry = {
      trip,
      stops: [] as ItineraryStop[],
      dayMeta: new Map(),
      collections: [],
      bookings: [],
      members: [
        {
          user: {
            id: state.currentUser.id,
            username: state.currentUser.username,
            displayName: state.currentUser.displayName,
          },
          role: "owner" as const,
          joinedAt: now,
        },
      ],
    };
    state.trips.set(trip.id, entry);
    return jsonResponse(buildSnapshot(entry), 201, { ETag: '"rev-1"' });
  }
}
