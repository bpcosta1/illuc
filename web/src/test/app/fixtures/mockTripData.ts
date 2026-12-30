import type {
  AdminUserInfo,
  InvitationInfo,
  ItineraryStop,
  PinnedLocation,
  PlaceCollection,
  SavedPlace,
  Trip,
  TripBooking,
  TripInvitationInfo,
  TripMember,
  TripSnapshot,
  TripTransport,
  TripWeatherResponse,
  UserProfile,
} from "../../../api/types";
import type { ExploreResponse } from "../../../api/explore";

export interface MockTripEntry {
  trip: Trip;
  stops: ItineraryStop[];
  dayMeta?: Map<string, { title?: string | null; notes?: string | null }>;
  savedPlaces?: SavedPlace[];
  collections?: PlaceCollection[];
  bookings?: TripBooking[];
  transports?: TripTransport[];
  members?: TripMember[];
  tripInvitations?: Array<TripInvitationInfo & { token: string }>;
  weather?: TripWeatherResponse | ((entry: MockTripEntry) => TripWeatherResponse);
}

export interface MockBackendState {
  needsSetup: boolean;
  setupToken: string;
  username: string;
  password: string;
  currentUser: UserProfile;
  validToken: string;
  networkDown: boolean;
  trips: Map<string, MockTripEntry>;
  adminUsers?: AdminUserInfo[];
  invitations?: InvitationInfo[];
  invitePreview?: {
    token: string;
    tripId?: string;
    tripTitle?: string;
    tripRole?: "editor" | "viewer";
  };
  geocodingResults?: PinnedLocation[];
  weatherCapability?: boolean;
  weatherResponse?: (tripId: string, entry: MockTripEntry) => Response;
  exploreResponse?: ExploreResponse | ((tripId: string, entry: MockTripEntry, query: URLSearchParams) => ExploreResponse);
  exploreFailure?: { status: number; code: string; message: string };
  exploreDismissals?: Map<string, boolean>;
}

export function jsonResponse(
  body: unknown,
  status = 200,
  headers?: Record<string, string>,
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json",
      ...headers,
    },
  });
}

export function buildSnapshot(entry: MockTripEntry): TripSnapshot {
  const byDay = new Map<string, ItineraryStop[]>();
  for (const stop of entry.stops) {
    const list = byDay.get(stop.dayDate) ?? [];
    list.push(stop);
    byDay.set(stop.dayDate, list);
  }
  const allDates = new Set<string>([
    ...byDay.keys(),
    ...(entry.dayMeta ? entry.dayMeta.keys() : []),
  ]);
  const days = [...allDates]
    .sort((a, b) => a.localeCompare(b))
    .map((date) => {
      const meta = entry.dayMeta?.get(date);
      return {
        date,
        title: meta?.title ?? null,
        notes: meta?.notes ?? null,
        stops: [...(byDay.get(date) ?? [])].sort(
          (a, b) => a.position - b.position,
        ),
      };
    });

  return {
    trip: { ...entry.trip },
    days,
    savedPlaces: [...(entry.savedPlaces ?? [])],
    collections: [...(entry.collections ?? [])],
    ...(entry.bookings !== undefined ? { bookings: [...entry.bookings] } : {}),
    transports: entry.transports ?? [],
    snapshotVersion: 2,
    generatedAt: "2026-10-01T12:00:00Z",
  };
}

export interface MockTripRequest {
  state: MockBackendState;
  defaultUser: UserProfile;
  nextSequence: () => number;
  nextUuid: () => string;
  url: URL;
  method: string;
  headers: Headers;
  body: Record<string, unknown> | null;
}
