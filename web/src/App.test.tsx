import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { App } from "./App";
import type {
  AdminUserInfo,
  CreateStopRequest,
  CreateTripRequest,
  InvitationInfo,
  ItineraryStop,
  MoveStopRequest,
  PinnedLocation,
  PlaceCollection,
  ReorderDayStopsRequest,
  SavedPlace,
  Trip,
  TripBooking,
  TripInvitationInfo,
  TripMember,
  TripSnapshot,
  TripTransport,
  WriteTransportRequest,
  UpdateStopRequest,
  UpdateTripRequest,
  UserProfile,
  WriteBookingRequest,
  WriteCollectionRequest,
  WriteDayRequest,
} from "./api/types";
import { addDaysToIsoDate, chronologicalInsertIndex, diffIsoDays, isFixedScheduleStop } from "./lib/dates";

interface MockTripEntry {
  trip: Trip;
  stops: ItineraryStop[];
  dayMeta?: Map<string, { title?: string | null; notes?: string | null }>;
  savedPlaces?: SavedPlace[];
  collections?: PlaceCollection[];
  bookings?: TripBooking[];
  transports?: TripTransport[];
  members?: TripMember[];
  tripInvitations?: Array<TripInvitationInfo & { token: string }>;
}

interface MockBackendState {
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
}

function jsonResponse(body: unknown, status = 200, headers?: Record<string, string>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json",
      ...headers,
    },
  });
}

function buildSnapshot(entry: MockTripEntry): TripSnapshot {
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
        stops: [...(byDay.get(date) ?? [])].sort((a, b) => a.position - b.position),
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

function installMockApi(initial?: Partial<MockBackendState>) {
  // Exercise the map workspace without loading external tiles.
  window.localStorage.setItem("illuc.plan.mapOpen", "true");
  let idSeq = 1;
  const nextUuid = () => {
    const n = String(idSeq++).padStart(12, "0");
    return `00000000-0000-4000-8000-${n}`;
  };

  const defaultUser: UserProfile = {
    id: "00000000-0000-4000-8000-aaaaaaaaaaaa",
    username: "admin",
    displayName: "Admin",
    role: "admin",
    status: "active",
    createdAt: "2026-10-01T12:00:00Z",
  };

  const state: MockBackendState = {
    needsSetup: false,
    setupToken: "setup-token-1234",
    username: "admin",
    password: "household-secret",
    currentUser: defaultUser,
    validToken: "tok-live-1",
    networkDown: false,
    trips: new Map(),
    adminUsers: [
      {
        ...defaultUser,
        updatedAt: "2026-10-01T12:00:00Z",
        activeSessionCount: 1,
      },
      {
        id: "00000000-0000-4000-8000-bbbbbbbbbbbb",
        username: "joao",
        displayName: "Joao",
        role: "user",
        status: "active",
        createdAt: "2026-10-01T12:00:00Z",
        updatedAt: "2026-10-01T12:00:00Z",
        activeSessionCount: 0,
      },
    ],
    invitations: [],
    ...initial,
  };

  const fetchMock = vi.spyOn(globalThis, "fetch").mockImplementation(async (input, init) => {
    if (state.networkDown) {
      throw new TypeError("Failed to fetch");
    }

    const rawUrl = typeof input === "string" ? input : input.toString();
    const url = new URL(rawUrl, "http://localhost");
    const method = (init?.method ?? "GET").toUpperCase();
    const headers = new Headers(init?.headers);
    const bodyText = typeof init?.body === "string" ? init.body : null;
    const body = bodyText ? (JSON.parse(bodyText) as Record<string, unknown>) : null;

    if (url.pathname === "/api/v1/info" && method === "GET") {
      return jsonResponse({
        name: "Illuc",
        version: "0.1.0",
        apiVersions: ["v1"],
        authMode: "accounts",
        singleHousehold: false,
        needsSetup: state.needsSetup,
        registrationMode: "invite_only",
      });
    }

    if (url.pathname === "/api/v1/auth/setup" && method === "POST") {
      if (!state.needsSetup) {
        return jsonResponse(
          { code: "setup_already_completed", message: "Initial setup has already been completed." },
          409,
        );
      }
      if (body?.setupToken !== state.setupToken) {
        return jsonResponse(
          { code: "invalid_setup_token", message: "Invalid setup token." },
          401,
        );
      }
      const createdUser: UserProfile = {
        id: defaultUser.id,
        username: String(body?.username ?? "admin").toLowerCase(),
        displayName: String(body?.displayName ?? body?.username ?? "Admin"),
        role: "admin",
        status: "active",
        createdAt: "2026-10-01T12:00:00Z",
      };
      state.currentUser = createdUser;
      state.username = createdUser.username;
      state.password = String(body?.password ?? state.password);
      state.needsSetup = false;
      return jsonResponse(
        {
          token: state.validToken,
          sessionId: "sess-1",
          deviceName: (body?.deviceName as string | null) ?? "Test Browser",
          createdAt: "2026-10-01T12:00:00Z",
          expiresAt: "2026-11-01T12:00:00Z",
          user: createdUser,
        },
        201,
      );
    }

    if (url.pathname === "/api/v1/auth/login" && method === "POST") {
      if (
        String(body?.username ?? "").trim().toLowerCase() !== state.username.toLowerCase() ||
        body?.password !== state.password
      ) {
        return jsonResponse({ code: "invalid_credentials", message: "Invalid credentials." }, 401);
      }
      return jsonResponse({
        token: state.validToken,
        sessionId: "sess-1",
        deviceName: (body?.deviceName as string | null) ?? "Test Browser",
        createdAt: "2026-10-01T12:00:00Z",
        expiresAt: "2026-11-01T12:00:00Z",
        user: state.currentUser,
      });
    }

    const invitePreviewMatch = /^\/api\/v1\/invitations\/([^/]+)$/.exec(url.pathname);
    if (invitePreviewMatch && method === "GET") {
      if (!state.invitePreview || invitePreviewMatch[1] !== state.invitePreview.token) {
        return jsonResponse({ code: "invitation_not_found", message: "Invitation not found." }, 404);
      }
      return jsonResponse({
        valid: true,
        expiresAt: "2026-11-01T12:00:00Z",
        invitedBy: {
          id: defaultUser.id,
          username: defaultUser.username,
          displayName: defaultUser.displayName,
        },
        trip: state.invitePreview.tripId
          ? { id: state.invitePreview.tripId, title: state.invitePreview.tripTitle ?? "Shared Trip" }
          : null,
        tripRole: state.invitePreview.tripRole ?? null,
      });
    }

    const inviteAcceptMatch = /^\/api\/v1\/invitations\/([^/]+)\/accept$/.exec(url.pathname);
    if (inviteAcceptMatch && method === "POST") {
      if (!state.invitePreview || inviteAcceptMatch[1] !== state.invitePreview.token) {
        return jsonResponse({ code: "invitation_not_found", message: "Invitation not found." }, 404);
      }
      const acceptedUser: UserProfile = {
        id: nextUuid(),
        username: String(body?.username ?? "guest").toLowerCase(),
        displayName: String(body?.displayName ?? body?.username ?? "Guest"),
        role: "user",
        status: "active",
        createdAt: "2026-10-01T12:00:00Z",
      };
      state.currentUser = acceptedUser;
      return jsonResponse(
        {
          token: state.validToken,
          sessionId: "sess-invite-1",
          deviceName: (body?.deviceName as string | null) ?? "Test Browser",
          createdAt: "2026-10-01T12:00:00Z",
          expiresAt: "2026-11-01T12:00:00Z",
          user: acceptedUser,
          joinedTripId: state.invitePreview.tripId ?? null,
        },
        201,
      );
    }

    // All remaining endpoints require bearer auth
    const authHeader = headers.get("Authorization");
    if (authHeader !== `Bearer ${state.validToken}`) {
      return jsonResponse({ code: "unauthorized", message: "Unauthorized." }, 401);
    }

    if (url.pathname === "/api/v1/auth/session" && method === "GET") {
      return jsonResponse({
        sessionId: "sess-1",
        deviceName: "Test Browser",
        createdAt: "2026-10-01T12:00:00Z",
        lastUsedAt: "2026-10-01T12:05:00Z",
        expiresAt: "2026-11-01T12:00:00Z",
        current: true,
        user: state.currentUser,
      });
    }

    if (url.pathname === "/api/v1/users" && method === "GET") {
      const q = (url.searchParams.get("q") ?? "").toLowerCase();
      const list = (state.adminUsers ?? [])
        .filter((u) => u.status === "active" && (!q || u.username.includes(q) || u.displayName.toLowerCase().includes(q)))
        .map((u) => ({ id: u.id, username: u.username, displayName: u.displayName }));
      return jsonResponse({ users: list });
    }

    if (url.pathname === "/api/v1/admin/users" && method === "GET") {
      return jsonResponse({ users: state.adminUsers ?? [] });
    }

    if (url.pathname === "/api/v1/admin/users" && method === "POST") {
      const created: AdminUserInfo = {
        id: nextUuid(),
        username: String(body?.username ?? "").toLowerCase(),
        displayName: String(body?.displayName ?? body?.username ?? ""),
        role: (body?.role as "admin" | "user") ?? "user",
        status: "active",
        createdAt: "2026-10-01T12:00:00Z",
        updatedAt: "2026-10-01T12:00:00Z",
        activeSessionCount: 0,
      };
      state.adminUsers = [...(state.adminUsers ?? []), created];
      return jsonResponse(created, 201);
    }

    if (url.pathname === "/api/v1/admin/invitations" && method === "GET") {
      return jsonResponse({ invitations: state.invitations ?? [] });
    }

    if (url.pathname === "/api/v1/admin/invitations" && method === "POST") {
      const token = `illuc_inv_mock_${idSeq++}`;
      const tripId = (body?.tripId as string | null) ?? null;
      const tripEntry = tripId ? state.trips.get(tripId) : undefined;
      const inv: InvitationInfo = {
        id: nextUuid(),
        status: "pending",
        createdBy: {
          id: state.currentUser.id,
          username: state.currentUser.username,
          displayName: state.currentUser.displayName,
        },
        trip: tripEntry ? { id: tripEntry.trip.id, title: tripEntry.trip.title } : null,
        tripRole: (body?.tripRole as "editor" | "viewer" | null) ?? null,
        note: (body?.note as string | null) ?? null,
        expiresAt: "2026-11-01T12:00:00Z",
        createdAt: "2026-10-01T12:00:00Z",
      };
      state.invitations = [inv, ...(state.invitations ?? [])];
      return jsonResponse({ invitation: inv, token, invitePath: `/invite/${token}` }, 201);
    }

    if (url.pathname === "/api/v1/auth/sessions" && method === "GET") {
      return jsonResponse({
        sessions: [
          {
            sessionId: "sess-1",
            deviceName: "Test Browser",
            createdAt: "2026-10-01T12:00:00Z",
            lastUsedAt: "2026-10-01T12:05:00Z",
            expiresAt: "2026-11-01T12:00:00Z",
            current: true,
          },
        ],
      });
    }

    if (url.pathname === "/api/v1/auth/logout" && method === "POST") {
      return new Response(null, { status: 204 });
    }

    if (url.pathname === "/api/v1/maps/config" && method === "GET") {
      const searchEnabled = Boolean(state.geocodingResults);
      return jsonResponse({
        style: { mode: "disabled", attribution: [] },
        capabilities: {
          geocoding: searchEnabled, autocomplete: searchEnabled, reverseGeocoding: false, places: false,
          placeDetails: false, routing: false, optimizationPreview: false,
          manualPins: true, savedPlaces: true, savedRoutes: true,
        },
      });
    }

    if ((url.pathname === "/api/v1/maps/geocode" || url.pathname === "/api/v1/maps/autocomplete") && method === "GET") {
      return jsonResponse({ results: state.geocodingResults ?? [] });
    }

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

    const membersMatch = /^\/api\/v1\/trips\/([^/]+)\/members$/.exec(url.pathname);
    if (membersMatch) {
      const entry = state.trips.get(membersMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const members: TripMember[] = entry.members ?? [
        {
          user: {
            id: state.currentUser.id,
            username: state.currentUser.username,
            displayName: state.currentUser.displayName,
          },
          role: entry.trip.role,
          joinedAt: entry.trip.createdAt,
        },
      ];
      if (method === "GET") {
        const pendingInvitations = (state.invitations ?? []).filter(
          (inv) => inv.status === "pending" && inv.trip?.id === entry.trip.id,
        );
        const tripInvitations: TripInvitationInfo[] = (entry.tripInvitations ?? []).map(
          ({ token: _unused, ...info }) => info,
        );
        return jsonResponse({
          tripId: entry.trip.id,
          myRole: entry.trip.role,
          members,
          pendingInvitations,
          tripInvitations,
        });
      }
      return jsonResponse({ code: "not_found", message: "Direct member add is disabled." }, 404);
    }

    const tripInvitationsMatch = /^\/api\/v1\/trips\/([^/]+)\/invitations(?:\/([^/]+))?$/.exec(
      url.pathname,
    );
    if (tripInvitationsMatch) {
      const entry = state.trips.get(tripInvitationsMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const invitationId = tripInvitationsMatch[2];
      if (method === "GET" && !invitationId) {
        const invitations: TripInvitationInfo[] = (entry.tripInvitations ?? []).map(
          ({ token: _unused, ...info }) => info,
        );
        return jsonResponse({ invitations });
      }
      if (method === "POST" && !invitationId) {
        const token = `illuc_trip_mock_${idSeq++}`;
        const info: TripInvitationInfo = {
          id: nextUuid(),
          role: (body?.role as "editor" | "viewer") ?? "editor",
          createdBy: {
            id: state.currentUser.id,
            username: state.currentUser.username,
            displayName: state.currentUser.displayName,
          },
          expiresAt: "2026-11-01T12:00:00Z",
          createdAt: "2026-10-01T12:00:00Z",
          usesCount: 0,
        };
        entry.tripInvitations = [{ ...info, token }, ...(entry.tripInvitations ?? [])];
        return jsonResponse({ invitation: info, token, invitePath: `/join/${token}` }, 201);
      }
      if (method === "DELETE" && invitationId) {
        entry.tripInvitations = (entry.tripInvitations ?? []).filter((i) => i.id !== invitationId);
        return new Response(null, { status: 204 });
      }
    }

    const tripJoinPreviewMatch = /^\/api\/v1\/trip-invitations\/([^/]+)$/.exec(url.pathname);
    if (tripJoinPreviewMatch && method === "GET") {
      const token = tripJoinPreviewMatch[1]!;
      for (const entry of state.trips.values()) {
        const inv = (entry.tripInvitations ?? []).find((item) => item.token === token);
        if (inv) {
          const existingMember = (entry.members ?? []).find(
            (m) => m.user.id === state.currentUser.id,
          );
          return jsonResponse({
            valid: true,
            tripId: entry.trip.id,
            tripTitle: entry.trip.title,
            startDate: entry.trip.startDate ?? null,
            endDate: entry.trip.endDate ?? null,
            role: inv.role,
            expiresAt: inv.expiresAt,
            invitedBy: inv.createdBy,
            alreadyMember: Boolean(existingMember),
            currentRole: existingMember?.role ?? null,
          });
        }
      }
      return jsonResponse({ code: "trip_invitation_not_found", message: "Invite not found." }, 404);
    }

    const tripJoinAcceptMatch = /^\/api\/v1\/trip-invitations\/([^/]+)\/accept$/.exec(url.pathname);
    if (tripJoinAcceptMatch && method === "POST") {
      const token = tripJoinAcceptMatch[1]!;
      for (const entry of state.trips.values()) {
        const inv = (entry.tripInvitations ?? []).find((item) => item.token === token);
        if (inv) {
          const members = entry.members ?? [];
          const existingMember = members.find((m) => m.user.id === state.currentUser.id);
          if (!existingMember) {
            entry.members = [
              ...members,
              {
                user: {
                  id: state.currentUser.id,
                  username: state.currentUser.username,
                  displayName: state.currentUser.displayName,
                },
                role: inv.role,
                joinedAt: "2026-10-01T12:00:00Z",
              },
            ];
            entry.trip.role = inv.role;
            entry.trip.memberCount = entry.members.length;
            entry.trip.revision += 1;
            inv.usesCount += 1;
          }
          return jsonResponse({
            tripId: entry.trip.id,
            role: existingMember?.role ?? inv.role,
            alreadyMember: Boolean(existingMember),
          });
        }
      }
      return jsonResponse({ code: "trip_invitation_not_found", message: "Invite not found." }, 404);
    }

    const tripMatch = /^\/api\/v1\/trips\/([^/]+)$/.exec(url.pathname);
    if (tripMatch) {
      const tripId = tripMatch[1]!;
      const entry = state.trips.get(tripId);
      if (!entry) {
        return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      }

      if (method === "GET") {
        const etag = `"rev-${entry.trip.revision}"`;
        if (headers.get("If-None-Match") === etag) {
          return new Response(null, { status: 304, headers: { ETag: etag } });
        }
        return jsonResponse(buildSnapshot(entry), 200, { ETag: etag });
      }

      if (method === "PATCH") {
        const req = body as unknown as UpdateTripRequest;
        if (req.expectedRevision !== entry.trip.revision) {
          return jsonResponse(
            {
              code: "stale_revision",
              message: `Trip was modified since revision ${req.expectedRevision} (current revision is ${entry.trip.revision}).`,
              expectedRevision: req.expectedRevision,
              currentRevision: entry.trip.revision,
            },
            409,
          );
        }
        const prevStartDate = entry.trip.startDate;
        const nextStartDate = req.startDate !== undefined ? req.startDate : entry.trip.startDate;
        const delta =
          req.shiftFlexibleDays && prevStartDate && nextStartDate
            ? diffIsoDays(prevStartDate, nextStartDate)
            : null;
        if (delta && delta !== 0) {
          const linkedBookingStopIds = new Set<string>();
          for (const bk of entry.bookings ?? []) {
            for (const sid of bk.stopIds) linkedBookingStopIds.add(sid);
          }
          for (const stop of entry.stops) {
            if (isFixedScheduleStop(stop, linkedBookingStopIds)) continue;
            stop.dayDate = addDaysToIsoDate(stop.dayDate, delta) ?? stop.dayDate;
            if (stop.start) {
              stop.start = {
                ...stop.start,
                date: addDaysToIsoDate(stop.start.date, delta) ?? stop.start.date,
              };
            }
            if (stop.end) {
              stop.end = {
                ...stop.end,
                date: addDaysToIsoDate(stop.end.date, delta) ?? stop.end.date,
              };
            }
          }
        }
        entry.trip = {
          ...entry.trip,
          title: req.title ?? entry.trip.title,
          description: req.description !== undefined ? req.description : entry.trip.description,
          startDate: nextStartDate,
          endDate: req.endDate !== undefined ? req.endDate : entry.trip.endDate,
          homeTimeZone:
            req.homeTimeZone !== undefined ? req.homeTimeZone : entry.trip.homeTimeZone,
          revision: entry.trip.revision + 1,
          updatedAt: "2026-10-01T13:00:00Z",
        };
        return jsonResponse(buildSnapshot(entry), 200, {
          ETag: `"rev-${entry.trip.revision}"`,
        });
      }

      if (method === "DELETE") {
        const expected = Number(url.searchParams.get("expectedRevision"));
        if (expected !== entry.trip.revision) {
          return jsonResponse(
            {
              code: "stale_revision",
              message: "Trip revision mismatch.",
              expectedRevision: expected,
              currentRevision: entry.trip.revision,
            },
            409,
          );
        }
        state.trips.delete(tripId);
        return new Response(null, { status: 204 });
      }
    }

    const transportMatch = /^\/api\/v1\/trips\/([^/]+)\/transports$/.exec(url.pathname);
    if (transportMatch && method === "POST") {
      const entry = state.trips.get(transportMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const req = body as unknown as WriteTransportRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse({ code: "stale_revision", message: "Stale revision.", currentRevision: entry.trip.revision }, 409);
      }
      const transport: TripTransport = {
        id: nextUuid(),
        tripId: entry.trip.id,
        title: req.title,
        mode: req.mode,
        showOnItinerary: req.showOnItinerary ?? true,
        notes: req.notes,
        segments: req.segments.map((segment, position) => ({ ...segment, id: nextUuid(), position })),
        createdAt: entry.trip.createdAt,
        updatedAt: entry.trip.updatedAt,
      };
      entry.transports = [...(entry.transports ?? []), transport];
      entry.trip.revision += 1;
      return jsonResponse({ transport, snapshot: buildSnapshot(entry) }, 201);
    }

    const createStopMatch = /^\/api\/v1\/trips\/([^/]+)\/stops$/.exec(url.pathname);
    if (createStopMatch && method === "POST") {
      const entry = state.trips.get(createStopMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const req = body as unknown as CreateStopRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: `Trip was modified since revision ${req.expectedRevision} (current revision is ${entry.trip.revision}).`,
            expectedRevision: req.expectedRevision,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      const sameDay = entry.stops
        .filter((s) => s.dayDate === req.dayDate)
        .sort((a, b) => a.position - b.position);
      const insertAt =
        req.position ??
        (req.start ? chronologicalInsertIndex(sameDay, req.start) : sameDay.length);
      const stop: ItineraryStop = {
        id: nextUuid(),
        tripId: entry.trip.id,
        dayDate: req.dayDate,
        position: insertAt,
        category: req.category,
        title: req.title,
        savedPlaceId: req.savedPlaceId ?? null,
        start: req.start ?? null,
        end: req.end ?? null,
        location: req.location ?? null,
        arrivalLocation: req.arrivalLocation ?? null,
        notes: req.notes ?? null,
        bookings: (req.bookings ?? []).map((b) => ({
          id: b.id ?? nextUuid(),
          provider: b.provider ?? null,
          referenceCode: b.referenceCode,
          url: b.url ?? null,
          notes: b.notes ?? null,
        })),
        createdAt: "2026-10-01T12:00:00Z",
        updatedAt: "2026-10-01T12:00:00Z",
      };
      for (const draft of req.bookingChanges?.create ?? []) {
        const id = nextUuid();
        const bookingCategory =
          stop.category === "lodging"
            ? "stay"
            : stop.category === "flight" || stop.category === "transit"
              ? "transport"
              : stop.category;
        entry.bookings = [...(entry.bookings ?? []), {
          ...draft, id, title: stop.title, category: bookingCategory, stopIds: [stop.id],
          start: stop.start ?? undefined, end: stop.end ?? undefined,
        }];
        if (draft.referenceCode) stop.bookings.push({ ...draft, id, referenceCode: draft.referenceCode });
      }
      sameDay.splice(insertAt, 0, stop);
      sameDay.forEach((row, pos) => {
        row.position = pos;
      });
      entry.stops.push(stop);
      entry.trip.revision += 1;
      return jsonResponse({ stop, snapshot: buildSnapshot(entry) }, 201, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }

    const reorderMatch = /^\/api\/v1\/trips\/([^/]+)\/stops\/reorder$/.exec(url.pathname);
    if (reorderMatch && method === "POST") {
      const entry = state.trips.get(reorderMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const req = body as unknown as ReorderDayStopsRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: "Stale revision.",
            expectedRevision: req.expectedRevision,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      req.stopIds.forEach((id, pos) => {
        const stop = entry.stops.find((s) => s.id === id);
        if (stop) stop.position = pos;
      });
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
    }

    const moveMatch = /^\/api\/v1\/trips\/([^/]+)\/stops\/([^/]+)\/move$/.exec(url.pathname);
    if (moveMatch && method === "POST") {
      const entry = state.trips.get(moveMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const stop = entry.stops.find((s) => s.id === moveMatch[2]);
      if (!stop) return jsonResponse({ code: "not_found", message: "Stop not found." }, 404);
      const req = body as unknown as MoveStopRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: "Stale revision.",
            expectedRevision: req.expectedRevision,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      const sourceDay = stop.dayDate;
      const deltaDays = diffIsoDays(sourceDay, req.targetDayDate) ?? 0;
      stop.dayDate = req.targetDayDate;
      if (req.clearTimes) {
        stop.start = null;
        stop.end = null;
      } else if (deltaDays !== 0) {
        if (stop.start) {
          stop.start = {
            ...stop.start,
            date: addDaysToIsoDate(stop.start.date, deltaDays) ?? stop.start.date,
          };
        }
        if (stop.end) {
          stop.end = {
            ...stop.end,
            date: addDaysToIsoDate(stop.end.date, deltaDays) ?? stop.end.date,
          };
        }
      }
      const targetOthers = entry.stops
        .filter((s) => s.dayDate === req.targetDayDate && s.id !== stop.id)
        .sort((a, b) => a.position - b.position);
      const insertAt = req.targetPosition ?? targetOthers.length;
      targetOthers.splice(insertAt, 0, stop);
      targetOthers.forEach((s, idx) => {
        s.position = idx;
      });
      if (sourceDay !== req.targetDayDate) {
        entry.stops
          .filter((s) => s.dayDate === sourceDay)
          .sort((a, b) => a.position - b.position)
          .forEach((s, idx) => {
            s.position = idx;
          });
      }
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
    }

    const stopMatch = /^\/api\/v1\/trips\/([^/]+)\/stops\/([^/]+)$/.exec(url.pathname);
    if (stopMatch) {
      const entry = state.trips.get(stopMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const stopIndex = entry.stops.findIndex((s) => s.id === stopMatch[2]);
      if (stopIndex === -1) {
        return jsonResponse({ code: "not_found", message: "Stop not found." }, 404);
      }

      if (method === "PATCH") {
        const req = body as unknown as UpdateStopRequest;
        if (req.expectedRevision !== entry.trip.revision) {
          return jsonResponse(
            {
              code: "stale_revision",
              message: `Trip was modified since revision ${req.expectedRevision} (current revision is ${entry.trip.revision}).`,
              expectedRevision: req.expectedRevision,
              currentRevision: entry.trip.revision,
            },
            409,
          );
        }
        const existing = entry.stops[stopIndex]!;
        const updated: ItineraryStop = {
          ...existing,
          dayDate: req.dayDate ?? existing.dayDate,
          category: req.category ?? existing.category,
          title: req.title ?? existing.title,
          start: req.start !== undefined ? req.start : existing.start,
          end: req.end !== undefined ? req.end : existing.end,
          location: req.location !== undefined ? req.location : existing.location,
          arrivalLocation:
            req.arrivalLocation !== undefined ? req.arrivalLocation : existing.arrivalLocation,
          notes: req.notes !== undefined ? req.notes : existing.notes,
          bookings:
            req.bookings !== undefined
              ? req.bookings.map((b) => ({
                  id: b.id ?? nextUuid(),
                  provider: b.provider ?? null,
                  referenceCode: b.referenceCode,
                  url: b.url ?? null,
                  notes: b.notes ?? null,
                }))
              : existing.bookings,
          updatedAt: "2026-10-01T14:00:00Z",
        };
        entry.stops[stopIndex] = updated;
        if (req.position !== undefined || updated.dayDate !== existing.dayDate) {
          for (const date of new Set([existing.dayDate, updated.dayDate])) {
            const rows = entry.stops.filter(item => item.dayDate === date && item !== updated)
              .sort((a, b) => a.position - b.position);
            if (date === updated.dayDate) rows.splice(req.position ?? rows.length, 0, updated);
            rows.forEach((row, position) => { row.position = position; });
          }
        }
        entry.trip.revision += 1;
        return jsonResponse({ stop: updated, snapshot: buildSnapshot(entry) }, 200, {
          ETag: `"rev-${entry.trip.revision}"`,
        });
      }

      if (method === "DELETE") {
        const expected = Number(url.searchParams.get("expectedRevision"));
        if (expected !== entry.trip.revision) {
          return jsonResponse(
            {
              code: "stale_revision",
              message: "Stale revision.",
              expectedRevision: expected,
              currentRevision: entry.trip.revision,
            },
            409,
          );
        }
        const [removed] = entry.stops.splice(stopIndex, 1);
        if (removed) {
          entry.stops
            .filter((s) => s.dayDate === removed.dayDate)
            .sort((a, b) => a.position - b.position)
            .forEach((s, idx) => {
              s.position = idx;
            });
        }
        entry.trip.revision += 1;
        return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
      }
    }

    const savedPlacesAddMatch = /^\/api\/v1\/trips\/([^/]+)\/saved-places\/([^/]+)\/add-to-itinerary$/.exec(url.pathname);
    if (savedPlacesAddMatch && method === "POST") {
      const entry = state.trips.get(savedPlacesAddMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const place = (entry.savedPlaces ?? []).find((item) => item.id === savedPlacesAddMatch[2]);
      if (!place) return jsonResponse({ code: "not_found", message: "Saved place not found." }, 404);
      const dayDate = String(body?.dayDate ?? "");
      const sameDay = entry.stops.filter((s) => s.dayDate === dayDate);
      const stop: ItineraryStop = {
        id: nextUuid(),
        tripId: entry.trip.id,
        dayDate,
        position: sameDay.length,
        category: "activity",
        title: place.location.name,
        savedPlaceId: place.id,
        location: place.location,
        notes: body?.copyNotes ? (place.notes ?? null) : null,
        bookings: [],
        createdAt: "2026-10-01T12:00:00Z",
        updatedAt: "2026-10-01T12:00:00Z",
      };
      entry.stops.push(stop);
      entry.trip.revision += 1;
      return jsonResponse({ stop, snapshot: buildSnapshot(entry) }, 201, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }

    const savedPlaceMatch = /^\/api\/v1\/trips\/([^/]+)\/saved-places(?:\/([^/]+))?$/.exec(url.pathname);
    if (savedPlaceMatch) {
      const entry = state.trips.get(savedPlaceMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const placeId = savedPlaceMatch[2];
      if ((method === "POST" && !placeId) || (method === "PUT" && placeId)) {
        const savedPlace: SavedPlace = {
          id: placeId ?? nextUuid(),
          tripId: entry.trip.id,
          location: body?.location as PinnedLocation,
          notes: (body?.notes as string | undefined) ?? undefined,
          createdAt: "2026-10-01T12:00:00Z",
          updatedAt: "2026-10-01T12:00:00Z",
        };
        const existing = entry.savedPlaces ?? [];
        entry.savedPlaces = placeId
          ? existing.map((item) => (item.id === placeId ? savedPlace : item))
          : [...existing, savedPlace];
        entry.trip.revision += 1;
        return jsonResponse({ savedPlace, snapshot: buildSnapshot(entry) }, placeId ? 200 : 201, {
          ETag: `"rev-${entry.trip.revision}"`,
        });
      }
      if (method === "DELETE" && placeId) {
        entry.savedPlaces = (entry.savedPlaces ?? []).filter((item) => item.id !== placeId);
        entry.trip.revision += 1;
        return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
      }
    }

    const dayMetaMatch = /^\/api\/v1\/trips\/([^/]+)\/days\/([^/]+)$/.exec(url.pathname);
    if (dayMetaMatch && method === "PUT") {
      const entry = state.trips.get(dayMetaMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const req = body as unknown as WriteDayRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: "Stale revision.",
            expectedRevision: req.expectedRevision,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      if (!entry.dayMeta) entry.dayMeta = new Map();
      const date = decodeURIComponent(dayMetaMatch[2]!);
      if (!req.title && !req.notes) {
        entry.dayMeta.delete(date);
      } else {
        entry.dayMeta.set(date, { title: req.title ?? null, notes: req.notes ?? null });
      }
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
    }

    const collectionMatch = /^\/api\/v1\/trips\/([^/]+)\/collections(?:\/([^/]+))?$/.exec(url.pathname);
    if (collectionMatch) {
      const entry = state.trips.get(collectionMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const colId = collectionMatch[2];
      if (method === "POST" && !colId) {
        const req = body as unknown as WriteCollectionRequest;
        if (req.expectedRevision !== entry.trip.revision) {
          return jsonResponse({ code: "stale_revision", message: "Stale revision.", currentRevision: entry.trip.revision }, 409);
        }
        const created: PlaceCollection = {
          id: nextUuid(),
          name: req.name,
          placeIds: [...(req.placeIds ?? [])],
        };
        entry.collections = [...(entry.collections ?? []), created];
        entry.trip.revision += 1;
        return jsonResponse(buildSnapshot(entry), 201, { ETag: `"rev-${entry.trip.revision}"` });
      }
      if (method === "PUT" && colId) {
        const req = body as unknown as WriteCollectionRequest;
        if (req.expectedRevision !== entry.trip.revision) {
          return jsonResponse({ code: "stale_revision", message: "Stale revision.", currentRevision: entry.trip.revision }, 409);
        }
        entry.collections = (entry.collections ?? []).map((col) =>
          col.id === colId ? { ...col, name: req.name, placeIds: [...(req.placeIds ?? col.placeIds)] } : col,
        );
        entry.trip.revision += 1;
        return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
      }
      if (method === "DELETE" && colId) {
        entry.collections = (entry.collections ?? []).filter((col) => col.id !== colId);
        entry.trip.revision += 1;
        return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
      }
    }

    const bookingMatch = /^\/api\/v1\/trips\/([^/]+)\/bookings(?:\/([^/]+))?$/.exec(url.pathname);
    if (bookingMatch) {
      const entry = state.trips.get(bookingMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const bookingId = bookingMatch[2];
      if (method === "POST" && !bookingId) {
        const req = body as unknown as WriteBookingRequest;
        if (req.expectedRevision !== entry.trip.revision) {
          return jsonResponse({ code: "stale_revision", message: "Stale revision.", currentRevision: entry.trip.revision }, 409);
        }
        const created: TripBooking = {
          id: nextUuid(),
          title: req.title,
          category: req.category,
          stopIds: [...(req.stopIds ?? [])],
          provider: req.provider ?? null,
          referenceCode: req.referenceCode ?? null,
          url: req.url ?? null,
          notes: req.notes ?? null,
          start: req.start,
          end: req.end,
        };
        entry.bookings = [...(entry.bookings ?? []), created];
        entry.trip.revision += 1;
        return jsonResponse(buildSnapshot(entry), 201, { ETag: `"rev-${entry.trip.revision}"` });
      }
      if (method === "PUT" && bookingId) {
        const req = body as unknown as WriteBookingRequest;
        if (req.expectedRevision !== entry.trip.revision) {
          return jsonResponse({ code: "stale_revision", message: "Stale revision.", currentRevision: entry.trip.revision }, 409);
        }
        entry.bookings = (entry.bookings ?? []).map((item) =>
          item.id === bookingId
            ? {
                ...item,
                title: req.title,
                category: req.category,
                stopIds: [...(req.stopIds ?? [])],
                provider: req.provider ?? null,
                referenceCode: req.referenceCode ?? null,
                url: req.url ?? null,
                notes: req.notes ?? null,
                start: req.start,
                end: req.end,
              }
            : item,
        );
        entry.trip.revision += 1;
        return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
      }
      if (method === "DELETE" && bookingId) {
        entry.bookings = (entry.bookings ?? []).filter((item) => item.id !== bookingId);
        entry.trip.revision += 1;
        return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
      }
    }

    const ticketsMatch = /^\/api\/v1\/trips\/([^/]+)\/tickets$/.exec(url.pathname);
    if (ticketsMatch && method === "GET") {
      return jsonResponse({ tickets: [] });
    }

    return jsonResponse({ code: "not_found", message: `Unhandled ${method} ${url.pathname}` }, 404);
  });

  return { state, fetchMock };
}

describe("Illuc web client integration flows", () => {
  it("distinguishes connection failures from wrong passwords, signs in, shows empty journal, and signs out", async () => {
    const user = userEvent.setup();
    const { state } = installMockApi({ networkDown: true });

    render(<App />);

    // Connection failure shown distinctly from wrong password
    await screen.findByText(/Server unreachable/i);
    expect(screen.getByAltText(/Sunlit coastal hills/i)).toBeInTheDocument();

    // Bring server online and retry
    state.networkDown = false;
    await user.click(screen.getByRole("button", { name: /Retry/i }));
    await screen.findByText(/Connected to Illuc v0.1.0/i);

    // Wrong password shows auth error (not server unreachable)
    const usernameInput = screen.getByLabelText(/^Username$/i);
    const passwordInput = screen.getByLabelText(/^Password$/i);
    await user.type(usernameInput, "admin");
    await user.type(passwordInput, "wrong-pass");
    await user.click(screen.getByRole("button", { name: /^Sign in$/i }));
    await screen.findByText(/Wrong username or password/i);

    // Correct credentials open empty journal with "Where to next?" and no fake trips
    await user.clear(passwordInput);
    await user.type(passwordInput, "household-secret");
    await user.click(screen.getByRole("button", { name: /^Sign in$/i }));

    await screen.findByRole("heading", { name: /Where to next\?/i });
    expect(window.localStorage.getItem("illuc.sessionToken")).toBe("tok-live-1");

    window.sessionStorage.setItem("illuc.draft.trip.new", "private");
    await user.click(screen.getByRole("button", { name: /Sign out/i }));
    await screen.findByRole("heading", { name: /Sign in to Illuc/i });
    expect(window.sessionStorage.getItem("illuc.draft.trip.new")).toBeNull();
    expect(window.localStorage.getItem("illuc.sessionToken")).toBeNull();
  });

  it("creates a trip and an overnight journey, then reorders, moves and deletes visits", { timeout: 45_000 }, async () => {
    const user = userEvent.setup();
    installMockApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);

    await screen.findByRole("heading", { name: /Where to next\?/i });

    // Create a 2-day trip using the single Dates range picker
    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Trip name/i), "Lisbon to Tokyo Autumn");
    await user.click(within(dialog).getByRole("button", { name: /Dates/i }));
    const datePopover = await screen.findByRole("dialog", { name: /Choose dates/i });
    await user.type(within(datePopover).getByLabelText(/Start date/i), "2026-10-10");
    await user.type(within(datePopover).getByLabelText(/End date/i), "2026-10-11");
    await user.click(within(datePopover).getByRole("button", { name: "Done" }));
    const tzInput = within(dialog).getByLabelText(/Home time zone/i);
    await user.clear(tzInput);
    await user.type(tzInput, "Europe/Lisbon");
    await user.click(within(dialog).getByRole("checkbox", { name: "Confirm destination and time zone" }));
    await user.click(within(dialog).getByRole("button", { name: /Create trip/i }));

    // Trip detail opens in Plan view with both calendar days (including empty day 2)
    await screen.findByRole("heading", { name: "Lisbon to Tokyo Autumn" });
    expect(screen.getAllByText(/No stops planned for this day yet/i)).toHaveLength(2);

    // Collapse the map to edit the full day-by-day itinerary view
    await user.click(screen.getByRole("button", { name: "Hide map" }));

    const addToSaturday = () => user.click(screen.getByRole("button", { name: /Add to Sat, Oct 10, 2026/i }));
    const dayMenu = () => screen.findByRole("menu", { name: /Add to Sat, Oct 10, 2026/i });
    await addToSaturday();
    const categoryMenu = await dayMenu();
    expect(within(categoryMenu).getAllByRole("menuitem")).toHaveLength(4);
    await user.click(within(categoryMenu).getByRole("menuitem", { name: /^Transportation$/i }));

    const journeyDialog = await screen.findByRole("dialog");
    await user.type(within(journeyDialog).getByLabelText(/Journey title/i), "TP 1042 to Haneda");
    await user.click(within(journeyDialog).getByRole("radio", { name: /^Plane$/i }));
    expect(within(journeyDialog).getByLabelText(/Show on itinerary/i)).toBeChecked();
    await user.type(within(journeyDialog).getByLabelText(/Departure time \(optional\)/i), "22:15");
    const arrivalDate = within(journeyDialog).getByLabelText(/^Arrival date$/i);
    await user.clear(arrivalDate);
    await user.type(arrivalDate, "2026-10-11");
    await user.type(within(journeyDialog).getByLabelText(/Arrival time \(optional\)/i), "17:40");
    const arrivalZone = within(journeyDialog).getByLabelText(/^Arrival time zone$/i);
    await user.clear(arrivalZone);
    await user.type(arrivalZone, "Asia/Tokyo");
    await user.tab();
    await user.click(within(journeyDialog).getByRole("button", { name: /^Add transportation$/i }));

    await screen.findAllByText("TP 1042 to Haneda");
    await user.click(screen.getByRole("button", { name: /All days/i }));
    expect(screen.getByText(/Arrives 17:40/i)).toBeInTheDocument();

    await addToSaturday();
    await user.click(within(await dayMenu()).getByRole("menuitem", { name: /^Activity$/i }));
    const firstVisit = await screen.findByRole("dialog");
    await user.type(within(firstVisit).getByLabelText(/Stop name/i), "Airport observation deck");
    await user.click(within(firstVisit).getByRole("button", { name: /^Add to Saturday$/i }));
    await screen.findByText("Airport observation deck");

    await addToSaturday();
    await user.click(within(await dayMenu()).getByRole("menuitem", { name: /^Activity$/i }));
    const secondDialog = await screen.findByRole("dialog");
    await user.type(within(secondDialog).getByLabelText(/Stop name/i), "Airport Express Train");
    await user.click(within(secondDialog).getByRole("button", { name: /^Add to (Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)$/i }));

    await screen.findByText("Airport Express Train");

    // Reorder: move Airport Express Train up above the observation deck
    let trainMenu = screen.getByLabelText("More actions for Airport Express Train").closest("details")!;
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    expect(within(trainMenu).getByRole("button", { name: "Move up" })).toBeEnabled();
    await user.keyboard("{Escape}");
    expect(trainMenu).not.toHaveAttribute("open");
    expect(screen.getByLabelText("More actions for Airport Express Train")).toHaveFocus();
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    await user.click(within(trainMenu).getByRole("button", { name: "Move up" }));
    await waitFor(() => {
      const stops = screen.getByRole("complementary", { name: "Days" })
        .querySelectorAll(".plan-stop-title");
      expect(Array.from(stops, (stop) => stop.textContent)).toEqual(["Airport Express Train", "Airport observation deck"]);
    });

    // Move Airport Express Train to Day 2 (2026-10-11)
    trainMenu = screen.getByLabelText("More actions for Airport Express Train").closest("details")!;
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    expect(within(trainMenu).getByRole("button", { name: "Move up" })).toBeDisabled();
    await user.keyboard("{Escape}");
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    await user.click(within(trainMenu).getByRole("button", { name: "Move to another day" }));
    const moveDialog = await screen.findByRole("dialog");
    await user.click(within(moveDialog).getByRole("button", { name: /Day 2 · Oct 11/i }));
    await user.click(within(moveDialog).getByRole("button", { name: /^Move stop$/i }));

    await waitFor(() => {
      expect(screen.queryByText(/No stops planned for this day yet/i)).not.toBeInTheDocument();
    });

    // Delete Airport Express Train with confirmation dialog
    trainMenu = screen.getByLabelText("More actions for Airport Express Train").closest("details")!;
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    await user.click(within(trainMenu).getByRole("button", { name: "Delete" }));
    const confirmDelete = await screen.findByRole("dialog");
    await user.click(within(confirmDelete).getByRole("button", { name: /Delete stop/i }));

    await waitFor(() => {
      expect(screen.queryByText("Airport Express Train")).not.toBeInTheDocument();
    });

    await user.click(screen.getByRole("tab", { name: /^Bookings$/i }));
    await user.click(screen.getByRole("button", { name: /^Add$/i }));
    await user.click(screen.getByRole("menuitem", { name: /^Transportation/i }));
    const filedJourney = await screen.findByRole("dialog");
    expect(within(filedJourney).getByLabelText(/Show on itinerary/i)).not.toBeChecked();
    await user.click(within(filedJourney).getByRole("radio", { name: /^Train$/i }));
    await user.type(within(filedJourney).getByLabelText(/Journey title/i), "Reserved airport train");
    await user.click(within(filedJourney).getByRole("button", { name: /^Add transportation$/i }));
    await screen.findByText("Reserved airport train");
    await user.click(screen.getByRole("tab", { name: /^Plan$/i }));
    expect(screen.queryByText("Reserved airport train")).not.toBeInTheDocument();
  });

  it("preserves unsaved stop drafts on 409 stale_revision conflict and recovers cleanly after reload", { timeout: 15_000 }, async () => {
    const user = userEvent.setup();
    const tripId = "22222222-2222-4222-8222-222222222222";
    const stopId = "33333333-3333-4333-8333-333333333333";

    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Kyoto Weekend",
              description: "Temples and tea",
              startDate: "2026-11-05",
              endDate: "2026-11-06",
              homeTimeZone: "Asia/Tokyo",
              revision: 2,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [
              {
                id: stopId,
                tripId,
                dayDate: "2026-11-05",
                position: 0,
                category: "food",
                title: "Nishiki Market Lunch",
                notes: "Original note",
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);

    await screen.findByText("Nishiki Market Lunch");

    // Open stop editor and edit title & notes
    await user.click(screen.getByLabelText("More actions for Nishiki Market Lunch"));
    await user.click(screen.getByRole("button", { name: "Edit" }));
    const dialog = await screen.findByRole("dialog");
    const titleInput = within(dialog).getByLabelText(/Stop name/i);
    const notesInput = within(dialog).getByLabelText(/^Notes$/i);
    await user.clear(titleInput);
    await user.type(titleInput, "Nishiki Market Tasting Walk");
    await user.clear(notesInput);
    await user.type(notesInput, "Try yuba and roasted chestnuts");

    // Simulate another device bumping trip revision from 2 -> 3 on the server before user saves
    const serverEntry = state.trips.get(tripId)!;
    serverEntry.trip.revision = 3;
    serverEntry.stops[0]!.notes = "Updated from Android phone";

    // Attempt save -> triggers 409 stale_revision
    await user.click(within(dialog).getByRole("button", { name: /Save stop/i }));

    // Conflict recovery UI appears AND the user's draft is preserved intact!
    await within(dialog).findByText(/Itinerary changed on another device/i);
    expect(within(dialog).getByLabelText(/Stop name/i)).toHaveValue("Nishiki Market Tasting Walk");
    expect(within(dialog).getByLabelText(/^Notes$/i)).toHaveValue("Try yuba and roasted chestnuts");

    // Reload latest & keep my draft -> shows latest server note while preserving user's draft
    await user.click(
      within(dialog).getByRole("button", { name: /Reload latest & keep my draft/i }),
    );
    await within(dialog).findByText(/Updated from Android phone/i);
    expect(within(dialog).getByLabelText(/Stop name/i)).toHaveValue("Nishiki Market Tasting Walk");

    // Save draft onto rev 3 -> succeeds and updates to rev 4
    await user.click(within(dialog).getByRole("button", { name: /Save my draft to rev 3/i }));

    await screen.findByText("Nishiki Market Tasting Walk");
    expect(document.querySelector('[data-revision="4"]')).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Hide map" }));
    expect(screen.getByText("Try yuba and roasted chestnuts")).toBeInTheDocument();
  });

  it("switches between light and dark themes cleanly", async () => {
    const user = userEvent.setup();
    installMockApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    render(<App />);
    await user.click(await screen.findByRole("button", {name: "Account menu"}));
    await user.click(screen.getByRole("button", {name: "Settings"}));
    expect(window.location.pathname).toBe("/settings");
    await user.click(screen.getByRole("tab", {name: "Appearance"}));
    await user.click(screen.getByRole("button", {name: "Light"}));
    expect(document.documentElement.dataset.resolvedTheme).toBe("light");
    await user.click(screen.getByRole("button", {name: "Dark"}));
    expect(document.documentElement.dataset.resolvedTheme).toBe("dark");
  });

  it("previews, persists and resets map settings independently of the app theme", async () => {
    const user = userEvent.setup();
    installMockApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", "/settings");
    const view = render(<App />);
    const open = async () => user.click(await screen.findByRole("tab", { name: "Maps & directions" }));
    const click = (name: string) => user.click(screen.getByRole("button", { name }));
    await user.click(await screen.findByRole("tab", { name: "Appearance" }));
    await click("Light");
    await user.click(screen.getByRole("switch", { name: "Reduce transparency" }));
    expect(document.documentElement.dataset.reduceTransparency).toBe("true");
    await open();
    expect(screen.getByRole("img", { name: "Porcelain with Pop icons, Balanced density" })).toBeVisible();
    const expand = (name: RegExp) => user.click(screen.getByRole("button", { name, expanded: false }));
    await expand(/^Base map/);
    await click("Graphite");
    await expand(/^Place icons/);
    await click("Glow");
    await expand(/^Label density/);
    await click("Detailed");
    await expand(/^Place names & categories/);
    await click("Transit");
    await click("Expand map preview");
    expect(screen.getByRole("button", { name: "Collapse map preview" })).toHaveAttribute("aria-expanded", "true");
    await user.click(screen.getByRole("switch", { name: "Show place names" }));
    view.unmount();
    render(<App />);
    await open();
    expect(screen.getByRole("img", { name: "Graphite with Glow icons, Detailed density" })).toBeVisible();
    await expand(/^Place names & categories/);
    expect(screen.getByRole("switch")).not.toBeChecked();
    expect(screen.getByRole("button", { name: "Transit" })).toHaveAttribute("aria-pressed", "false");
    await click("Reset map");
    expect(screen.getByRole("switch")).toBeChecked();
    expect(screen.getByRole("button", { name: "Transit" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("img", { name: "Porcelain with Pop icons, Balanced density" })).toBeVisible();
    await user.click(screen.getByRole("tab", { name: "Appearance" }));
    expect(screen.getByRole("switch", { name: "Reduce transparency" })).toBeChecked();
    expect(screen.getByRole("button", { name: "Light" })).toHaveAttribute("aria-pressed", "true");
  });

  it("edits trip details from the trip header with dirty actions, unsaved guard, 409 recovery, and delete", { timeout: 15_000 }, async () => {
    const user = userEvent.setup();
    const tripId = "44444444-4444-4444-8444-444444444444";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Azores Coastal Escape",
              description: "Initial plan",
              startDate: null,
              endDate: null,
              homeTimeZone: null,
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);
    await screen.findByRole("heading", { name: "Azores Coastal Escape" });

    // Edit trip details opens from the trip title, without Manage members or Map privacy blocks
    expect(screen.queryByRole("tab", { name: /^Details$/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Trip options" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Trip settings" }));
    const settingsDialog = await screen.findByRole("dialog", { name: /Trip settings/i });
    await user.click(within(settingsDialog).getByRole("button", { name: /Close dialog/i }));

    await user.click(screen.getByRole("button", { name: "Azores Coastal Escape" }));
    const detailsModal = await screen.findByRole("dialog", { name: /Edit trip/i });
    expect(within(detailsModal).queryByRole("button", { name: /Manage members/i })).not.toBeInTheDocument();
    expect(within(detailsModal).queryByText(/Map privacy/i)).not.toBeInTheDocument();
    expect(within(detailsModal).queryByRole("button", { name: /Save changes/i })).not.toBeInTheDocument();
    expect(within(detailsModal).queryByRole("button", { name: /^Cancel$/i })).not.toBeInTheDocument();

    const titleInput = within(detailsModal).getByLabelText(/Trip name/i);
    await user.clear(titleInput);
    await user.type(
      titleInput,
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    // Save changes & Cancel appear once dirty
    expect(within(detailsModal).getByRole("button", { name: /Save changes/i })).toBeVisible();
    expect(within(detailsModal).getByRole("button", { name: /^Cancel$/i })).toBeVisible();

    // Closing modal with unsaved changes prompts confirmation; Keep editing keeps draft intact
    await user.click(within(detailsModal).getByRole("button", { name: /Close dialog/i }));
    const leaveDialog = await screen.findByRole("dialog", { name: /Discard unsaved changes\?/i });
    await user.click(within(leaveDialog).getByRole("button", { name: /Keep editing/i }));
    expect(within(detailsModal).getByLabelText(/Trip name/i)).toHaveValue(
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    // Simulate another device advancing revision from 1 -> 2
    state.trips.get(tripId)!.trip.revision = 2;
    state.trips.get(tripId)!.trip.title = "Azores Server Title";

    await user.click(within(detailsModal).getByRole("button", { name: /Save changes/i }));
    await within(detailsModal).findByText(/Trip updated on another device/i);
    expect(within(detailsModal).getByLabelText(/Trip name/i)).toHaveValue(
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    await user.click(within(detailsModal).getByRole("button", { name: /Reload latest & keep my draft/i }));
    await within(within(detailsModal).getByRole("alert")).findByText(/Azores Server Title/i);
    await user.click(within(detailsModal).getByRole("button", { name: /Save my draft to rev 2/i }));

    await screen.findByRole("heading", {
      name: "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    });

    // Re-open Edit trip modal from trip title and delete trip from Danger zone -> returns to empty journal
    await user.click(
      screen.getByRole("button", {
        name: "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
      }),
    );
    const reopenedModal = await screen.findByRole("dialog", { name: /Edit trip/i });
    const dangerZone = within(reopenedModal).getByRole("region", { name: /Danger zone/i });
    await user.click(within(dangerZone).getByRole("button", { name: /^Delete trip$/i }));
    const confirmDialog = await screen.findByRole("dialog", { name: /Delete trip\?/i });
    await user.click(within(confirmDialog).getByRole("button", { name: /Delete trip/i }));

    await screen.findByRole("heading", { name: /Where to next\?/i });
  });

  it("supports the Saved places tab with filtering, search, day picker, and map toggle", async () => {
    const user = userEvent.setup();
    const tripId = "99999999-9999-4999-8999-999999999999";
    installMockApi({
      geocodingResults: [
        {
          name: "Palace on the Isle",
          address: "Agrykola 1, Warsaw, Poland",
          latitude: 52.21512,
          longitude: 21.03528,
        },
      ],
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Varsóvia 2026",
              description: null,
              startDate: "2026-12-03",
              endDate: "2026-12-05",
              homeTimeZone: "Europe/Warsaw",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [
              {
                id: "stop-old-town",
                tripId,
                dayDate: "2026-12-03",
                position: 0,
                category: "activity",
                title: "Old Town Market Square",
                savedPlaceId: "sp-old-town",
                location: {
                  name: "Old Town Market Square",
                  address: "Old Town",
                  latitude: 52.2496,
                  longitude: 21.0122,
                },
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
            ],
            savedPlaces: [
              {
                id: "sp-old-town",
                tripId,
                location: {
                  name: "Old Town Market Square",
                  address: "Old Town",
                  latitude: 52.2496,
                  longitude: 21.0122,
                  metadata: { category: "Landmark" },
                },
                notes: "Go after sunset for the Christmas lights.",
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
              {
                id: "sp-lazienki",
                tripId,
                location: {
                  name: "Łazienki Park",
                  address: "Ujazdów",
                  latitude: 52.215,
                  longitude: 21.035,
                  metadata: { category: "Park" },
                },
                notes: "Walk down to the Palace on the Isle.",
                createdAt: "2026-10-02T10:00:00Z",
                updatedAt: "2026-10-02T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);
    render(<App />);
    await screen.findByRole("heading", { name: "Varsóvia 2026" });

    // Navigation shell has 3 always-visible tabs without permanent counts: Plan, Saved, Bookings
    const tabs = screen.getAllByRole("tab").map((tab) => tab.textContent?.trim());
    expect(tabs).toEqual(["Plan", "Saved", "Bookings"]);

    await user.click(screen.getByRole("tab", { name: /^Saved$/i }));
    expect(document.querySelector(".trip-workspace-shell--floating")).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Saved places map" })).toHaveClass("plan-stage--island");
    expect(screen.getByRole("complementary", { name: "Saved places" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Hide map" })).toBeVisible();
    expect(screen.getByRole("button", { name: "All 2" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: "Unplanned 1" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Planned 1" })).toBeVisible();
    expect(screen.getByRole("button", { name: /Day 1 · Dec 3/i })).toBeVisible();

    // Filter to Unplanned -> hides Old Town Market Square
    await user.click(screen.getByRole("button", { name: "Unplanned 1" }));
    expect(screen.getByText("Łazienki Park")).toBeVisible();
    expect(screen.queryByText("Old Town Market Square")).not.toBeInTheDocument();

    // Add Łazienki Park to Day 2 directly via inline day picker
    await user.click(screen.getByRole("button", { name: "Add to day" }));
    const dayMenu = screen.getByRole("menu", { name: /Add Łazienki Park to itinerary/i });
    await user.click(within(dayMenu).getByRole("menuitem", { name: /Day 2/i }));

    await waitFor(() => {
      expect(screen.getByRole("button", { name: "Unplanned 0" })).toBeVisible();
      expect(screen.getByRole("button", { name: "Planned 2" })).toBeVisible();
    });

    // Hiding the map collapses it across both Saved and Plan while keeping Saved in its floating pane
    await user.click(screen.getByRole("button", { name: "Hide map" }));
    expect(screen.getByRole("region", { name: "Saved places map" })).toHaveAttribute("data-map-open", "false");
    expect(screen.getByRole("complementary", { name: "Saved places" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Show map" })).toBeVisible();
    expect(screen.queryByRole("button", { name: "Hide map" })).not.toBeInTheDocument();

    await user.click(screen.getByRole("tab", { name: /^Plan$/i }));
    expect(screen.getByRole("button", { name: "Show map" })).toBeVisible();
    expect(screen.queryByRole("button", { name: "Hide map" })).not.toBeInTheDocument();

    // Returning to Saved and clicking Save place re-opens the map with search focused
    await user.click(screen.getByRole("tab", { name: /^Saved$/i }));
    await user.click(screen.getByRole("button", { name: "Save place" }));
    const mapSearch = await screen.findByRole("combobox", { name: "Search places" });
    await waitFor(() => expect(mapSearch).toHaveFocus());
    expect(screen.getByRole("button", { name: "Hide map" })).toBeVisible();
  });

  it("keeps stop draft intact after a failed save due to network error and succeeds on retry", async () => {
    const user = userEvent.setup();
    const tripId = "55555555-5555-4555-8555-555555555555";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Sintra Day Trip",
              description: null,
              startDate: "2026-10-14",
              endDate: "2026-10-14",
              homeTimeZone: "Europe/Lisbon",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);
    await screen.findByRole("heading", { name: "Sintra Day Trip" });

    await user.click(screen.getAllByRole("button", { name: /^Add to /i })[0]!);
    const catMenu = await screen.findByRole("menu", { name: /^Add to /i });
    await user.click(within(catMenu).getByRole("menuitem", { name: /^Activity$/i }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Stop name/i), "Quinta da Regaleira");
    await user.type(within(dialog).getByLabelText(/^Notes$/i), "Bring rain jacket");

    // Simulate offline/network error during save
    state.networkDown = true;
    await user.click(within(dialog).getByRole("button", { name: /^Add to (Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)$/i }));

    await within(dialog).findByText(/Cannot reach the Illuc server/i);
    expect(within(dialog).getByLabelText(/Stop name/i)).toHaveValue("Quinta da Regaleira");
    expect(within(dialog).getByLabelText(/^Notes$/i)).toHaveValue("Bring rain jacket");

    // Reconnect and retry save without retyping
    state.networkDown = false;
    await user.click(within(dialog).getByRole("button", { name: /^Add to (Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)$/i }));

    await screen.findByText("Quinta da Regaleira");
    await user.click(screen.getByRole("button", { name: "Hide map" }));
    expect(screen.getByText("Bring rain jacket")).toBeInTheDocument();
  });

  it("searches and persists Warsaw, Poland (Europe/Warsaw) via 'Pol' and keeps modal open on Escape", async () => {
    const user = userEvent.setup();
    const { state } = installMockApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);
    await screen.findByRole("heading", { name: /Where to next\?/i });

    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Trip name/i), "Summer in Warsaw");
    await user.click(within(dialog).getByRole("button", { name: /Dates/i }));
    const datePopover = await screen.findByRole("dialog", { name: /Choose dates/i });
    await user.type(within(datePopover).getByLabelText(/Start date/i), "2026-07-15");
    await user.type(within(datePopover).getByLabelText(/End date/i), "2026-07-18");
    await user.click(within(datePopover).getByRole("button", { name: "Done" }));

    const tzInput = within(dialog).getByLabelText(/Home time zone/i);
    await user.click(tzInput);
    await user.clear(tzInput);
    await user.type(tzInput, "Pol");

    const listbox = await screen.findByRole("listbox", { name: /Time zones/i });
    const options = within(listbox).getAllByRole("option");
    expect(options[0]).toHaveTextContent(/Warsaw, Poland/i);
    expect(options[0]).toHaveTextContent(/Europe\/Warsaw/);
    expect(options[0]).toHaveTextContent(/UTC\+2/);

    // Escape closes only the dropdown, keeping the modal open
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("listbox", { name: /Time zones/i })).not.toBeInTheDocument();
    expect(screen.getByRole("dialog")).toBeInTheDocument();

    // Type Pol again and select with keyboard Enter
    await user.clear(tzInput);
    await user.type(tzInput, "Pol");
    await screen.findByRole("listbox", { name: /Time zones/i });
    await user.keyboard("{Enter}");

    expect(tzInput).toHaveValue("Warsaw, Poland");
    await user.click(within(dialog).getByRole("checkbox", { name: "Confirm destination and time zone" }));
    await user.click(within(dialog).getByRole("button", { name: /Create trip/i }));

    await screen.findByRole("heading", { name: "Summer in Warsaw" });
    await user.click(screen.getByRole("button", { name: "Summer in Warsaw" }));
    const detailsDialog = await screen.findByRole("dialog", { name: /Edit trip/i });
    expect(within(detailsDialog).getByLabelText(/Home time zone/i)).toHaveValue("Warsaw, Poland");
    const savedTrip = [...state.trips.values()][0]?.trip;
    expect(savedTrip?.homeTimeZone).toBe("Europe/Warsaw");
  });

  it("preserves a custom trip title when selecting a destination with none previously set", async () => {
    const user = userEvent.setup();
    installMockApi({
      geocodingResults: [
        {
          name: "Warsaw",
          address: "Warsaw, Poland",
          latitude: 52.2297,
          longitude: 21.0122,
          metadata: {
            source: "local",
            sourceId: "warsaw-1",
            timeZone: "Europe/Warsaw",
            attribution: ["Fixture map"],
          },
        },
      ],
    });
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);
    await screen.findByRole("heading", { name: /Where to next\?/i });

    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    const titleInput = within(dialog).getByLabelText(/Trip name/i);
    await user.type(titleInput, "Autumn Family Visit");

    const searchInput = await within(dialog).findByLabelText(/Find a destination/i);
    await user.type(searchInput, "Warsaw");
    await user.click(within(dialog).getByRole("button", { name: /^Search$/i }));
    const resultBtn = await within(dialog).findByRole("option", { name: /Warsaw/i });
    await user.click(resultBtn);

    expect(titleInput).toHaveValue("Autumn Family Visit");
    expect(within(dialog).getByRole("group", { name: "Selected destination" })).toHaveTextContent("Warsaw");
  });

  it("features the next trip and keeps past trips behind a date filter", async () => {
    const user = userEvent.setup();
    const trips = new Map<string, { trip: Trip; stops: ItineraryStop[] }>();
    for (const [title, date] of [["Kyoto", "2099-12-01"], ["Porto", "2099-06-01"], ["Rome", "2001-01-01"]] as const) {
      trips.set(title, { stops: [], trip: {
        id: title, title, startDate: date, endDate: date, revision: 1, role: "owner", memberCount: 1,
        createdAt: "2001-01-01T10:00:00Z", updatedAt: "2001-01-01T10:00:00Z",
      } });
    }
    installMockApi({ trips });
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    render(<App />);
    expect(await screen.findByRole("button", { name: /Next trip Porto/ })).toBeVisible();
    expect(screen.queryByText("Rome")).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Past 1" }));
    expect(screen.getByText("Rome")).toBeVisible();
    expect(screen.queryByText("Porto")).not.toBeInTheDocument();
  });

  it("supports the combined itinerary and map and workspace tabs", async () => {
    const user = userEvent.setup();
    const tripId = "66666666-6666-4666-8666-666666666666";
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText },
      configurable: true,
    });

    installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Kyoto Rail Loop",
              description: "Scenic autumn loop",
              startDate: "2026-11-10",
              endDate: "2026-11-11",
              homeTimeZone: "Asia/Tokyo",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            bookings: [
              {
                id: "bk-1",
                title: "JL 44 to Kansai",
                category: "transport",
                stopIds: ["stop-flight"],
                provider: "Japan Airlines",
                referenceCode: "JAL889",
                url: "https://example.com/jal889",
                notes: "Seat 12A",
                start: { date: "2026-11-10", time: "08:30", timeZone: "Asia/Tokyo" },
                end: { date: "2026-11-10", time: "10:15", timeZone: "Asia/Tokyo" },
              },
            ],
            stops: [
              {
                id: "stop-flight",
                tripId,
                dayDate: "2026-11-10",
                position: 0,
                category: "flight",
                title: "JL 44 to Kansai",
                start: { date: "2026-11-10", time: "08:30", timeZone: "Asia/Tokyo" },
                end: { date: "2026-11-10", time: "10:15", timeZone: "Asia/Tokyo" },
                location: { name: "Haneda Airport", latitude: 35.5494, longitude: 139.7798 },
                arrivalLocation: { name: "Kansai Airport", latitude: 34.4347, longitude: 135.244 },
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
              {
                id: "stop-food",
                tripId,
                dayDate: "2026-11-10",
                position: 1,
                category: "food",
                title: "Ramen Alley Dinner",
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);
    await screen.findByRole("heading", { name: "Kyoto Rail Loop" });

    // The Plan tab opens beside the map
    expect(screen.getByRole("tab", { name: /^Plan$/i })).toHaveAttribute("aria-selected", "true");
    await user.click(screen.getByRole("button", { name: "Collapse Days panel" }));
    expect(screen.getByRole("button", { name: "Expand Days panel" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Expand Days panel" }));
    expect(screen.getByRole("button", { name: "Collapse Days panel" })).toBeInTheDocument();

    expect(screen.queryByRole("complementary", { name: "Places and explore" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", {name: /Routes|Explore|Expand Places panel|Refresh itinerary|Calculate route/})).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Transport\b/i })).not.toBeInTheDocument();

    // Direct View booking shortcut on the stop opens Bookings inside the floating workspace shell with its drawer open
    await user.click(screen.getAllByRole("button", { name: /View (booking|ticket)/i })[0]!);
    expect(screen.getByRole("tab", { name: /^Bookings$/i })).toHaveAttribute("aria-selected", "true");
    expect(document.querySelector(".trip-workspace-shell--floating.trip-workspace-shell--plan")).toBeInTheDocument();
    expect(document.querySelector(".trip-tab-indicator")).toBeInTheDocument();
    const drawer = await screen.findByRole("dialog", { name: /Booking details for JL 44 to Kansai/i });
    expect(within(drawer).getByText("JAL889")).toBeInTheDocument();
    expect(within(drawer).getAllByText("Japan Airlines").length).toBeGreaterThan(0);
    await user.click(within(drawer).getByRole("button", { name: "Copy booking reference JAL889" }));
    expect(writeText).toHaveBeenCalledWith("JAL889");
    await user.click(within(drawer).getByRole("button", { name: "Close booking details" }));

    // Clicking the trip title opens Edit trip details modal with editable description and delete trip button
    await user.click(screen.getByRole("button", { name: "Kyoto Rail Loop" }));
    const editModal = await screen.findByRole("dialog", { name: /Edit trip/i });
    expect(within(editModal).getByLabelText(/Notes & description/i)).toHaveValue("Scenic autumn loop");
    expect(within(editModal).getByRole("button", { name: /^Delete trip$/i })).toBeInTheDocument();
  });

  it("completes initial administrator setup when needsSetup is true", async () => {
    const user = userEvent.setup();
    installMockApi({ needsSetup: true, setupToken: "setup-secret-999" });

    render(<App />);
    await screen.findByRole("heading", { name: /Set up Illuc/i });

    await user.type(screen.getByLabelText(/Setup token/i), "setup-secret-999");
    await user.type(screen.getByLabelText(/Administrator username/i), "bruno");
    await user.type(screen.getByLabelText(/Display name/i), "Bruno Costa");
    await user.type(screen.getByLabelText(/^Password$/i), "strong-password-123");
    await user.type(screen.getByLabelText(/Confirm password/i), "strong-password-123");
    await user.click(screen.getByRole("button", { name: /Create administrator account/i }));

    await screen.findByRole("heading", { name: /Where to next\?/i });
    expect(window.localStorage.getItem("illuc.sessionToken")).toBe("tok-live-1");
  });

  it("accepts a trip-scoped invitation link and lands directly inside the shared trip", async () => {
    const user = userEvent.setup();
    const tripId = "77777777-7777-4777-8777-777777777777";
    installMockApi({
      invitePreview: {
        token: "illuc_inv_madeira",
        tripId,
        tripTitle: "Madeira Weekend",
        tripRole: "editor",
      },
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Madeira Weekend",
              description: "Levada walks",
              startDate: "2026-11-20",
              endDate: "2026-11-22",
              homeTimeZone: "Atlantic/Madeira",
              revision: 2,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "editor",
              memberCount: 2,
            },
            stops: [],
          },
        ],
      ]),
    });

    window.history.replaceState({}, "", "/invite/illuc_inv_madeira");
    render(<App />);

    await screen.findByRole("heading", { name: /Join Madeira Weekend/i });
    await user.type(screen.getByLabelText(/^Username$/i), "joao");
    await user.type(screen.getByLabelText(/^Password$/i), "joao-password-123");
    await user.type(screen.getByLabelText(/Confirm password/i), "joao-password-123");
    await user.click(screen.getByRole("button", { name: /Create account and open trip/i }));

    await screen.findByRole("heading", { name: "Madeira Weekend" });
  });

  it("enforces read-only UI for viewers and supports trip sharing and admin provisioning", async () => {
    const user = userEvent.setup();
    const viewerTripId = "88888888-8888-4888-8888-888888888888";
    installMockApi({
      trips: new Map([
        [
          viewerTripId,
          {
            trip: {
              id: viewerTripId,
              title: "Read Only Lisbon",
              description: "Shared view",
              startDate: "2026-10-10",
              endDate: "2026-10-10",
              homeTimeZone: "Europe/Lisbon",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "viewer",
              owner: { id: "other", username: "owner", displayName: "Owner" },
              memberCount: 2,
            },
            stops: [
              {
                id: "stop-ro",
                tripId: viewerTripId,
                dayDate: "2026-10-10",
                position: 0,
                category: "activity",
                title: "Alfama Walk",
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${viewerTripId}`);
    render(<App />);

    await screen.findByRole("heading", { name: "Read Only Lisbon" });
    expect(screen.queryByRole("button", { name: /Edit trip/i })).not.toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: /^Plan$/i }));
    expect(screen.queryByRole("button", { name: /^Add to /i })).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/More actions for Alfama Walk/i)).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Read Only Lisbon" }));
    const detailsDialog = await screen.findByRole("dialog", { name: /Trip details/i });
    expect(within(detailsDialog).queryByRole("button", { name: /^Delete trip$/i })).not.toBeInTheDocument();
    await user.click(within(detailsDialog).getByRole("button", { name: /Close dialog/i }));

    // Return to My trips and open global Settings via Account menu
    await user.click(screen.getByRole("link", { name: "Back to trips" }));
    await screen.findByRole("heading", { name: "My trips" });
    await user.click(screen.getByRole("button", { name: "Account menu" }));
    await user.click(screen.getByRole("button", { name: "Settings" }));
    await user.click(screen.getByRole("tab", { name: "Instance" }));
    const adminDialog = screen.getByRole("tabpanel", { name: "Instance" });
    await user.type(within(adminDialog).getByLabelText(/^Username$/i), "maria");
    await user.type(within(adminDialog).getByLabelText(/Initial password/i), "maria-pass-123");
    await user.click(within(adminDialog).getByRole("button", { name: /Create user/i }));
    await within(adminDialog).findByText(/Created account @maria/i);

    // Clicking the Illuc logo from Settings returns to the trips homepage via SPA navigation
    await user.click(screen.getByRole("link", { name: "Illuc home" }));
    await screen.findByRole("heading", { name: "My trips" });
    expect(window.location.pathname).toBe("/");

    // Opening the trip and clicking Back to trips in the topbar also returns home
    await user.click(screen.getByRole("button", { name: /Read Only Lisbon/i }));
    await screen.findByRole("heading", { name: "Read Only Lisbon" });
    await user.click(screen.getByRole("link", { name: "Back to trips" }));
    await screen.findByRole("heading", { name: "My trips" });
    expect(window.location.pathname).toBe("/");
  });

  it("shares trips only via shareable invite links (no direct username add) and requires existing user sign-in on /join/:token", async () => {
    const user = userEvent.setup();
    const tripId = "99990000-0000-4000-8000-000000000001";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Porto River Weekend",
              description: "Shareable trip",
              startDate: "2026-11-12",
              endDate: "2026-11-15",
              homeTimeZone: "Europe/Lisbon",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);
    const view = render(<App />);
    await screen.findByRole("heading", { name: "Porto River Weekend" });

    // Open members popover from topbar avatar stack
    await user.click(screen.getByRole("button", { name: /Trip members/i }));
    const popover = await screen.findByRole("dialog", { name: "Trip members" });
    // No username search/add input exists on the trip page
    expect(within(popover).queryByLabelText(/username/i)).not.toBeInTheDocument();
    expect(within(popover).queryByRole("button", { name: /Add member/i })).not.toBeInTheDocument();

    // Create a shareable invite link
    await user.click(within(popover).getByRole("button", { name: /Create link/i }));
    await within(popover).findByText(/\/join\/illuc_trip_mock_/i);
    expect(within(popover).getByRole("link", { name: /WhatsApp/i })).toBeVisible();
    expect(within(popover).getByRole("button", { name: /Instagram/i })).toBeVisible();
    expect(within(popover).getByRole("link", { name: /Telegram/i })).toBeVisible();

    const createdToken = state.trips.get(tripId)!.tripInvitations![0]!.token;
    view.unmount();

    // Visiting /join/:token while signed out shows Sign in (NO registration/create-account form)
    window.localStorage.removeItem("illuc.sessionToken");
    state.currentUser = {
      id: "00000000-0000-4000-8000-bbbbbbbbbbbb",
      username: "joao",
      displayName: "Joao",
      role: "user",
      status: "active",
      createdAt: "2026-10-01T12:00:00Z",
    };
    state.username = "joao";
    state.password = "joao-pass-123";
    window.history.replaceState({}, "", `/join/${createdToken}`);

    render(<App />);
    await screen.findByText(/Sign in with your existing Illuc account to join this trip/i);
    expect(screen.queryByRole("button", { name: /Create account/i })).not.toBeInTheDocument();

    // Sign in as existing user Joao -> lands on TripJoinView -> accepts invite -> opens trip!
    await user.type(screen.getByLabelText(/^Username$/i), "joao");
    await user.type(screen.getByLabelText(/^Password$/i), "joao-pass-123");
    await user.click(screen.getByRole("button", { name: /^Sign in$/i }));

    await screen.findByRole("heading", { name: /Join Porto River Weekend/i });
    await user.click(screen.getByRole("button", { name: /Join Porto River Weekend/i }));
    await screen.findByRole("heading", { name: "Porto River Weekend" });
  });

  it("supports editing day titles and notes, preserves times on same-day reorder with conflict resolution, and previews cross-day moves", { timeout: 20_000 }, async () => {
    const user = userEvent.setup();
    const tripId = "aaaa1111-1111-4111-8111-111111111111";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Rome Heritage Walk",
              description: null,
              startDate: "2026-09-10",
              endDate: "2026-09-12",
              homeTimeZone: "Europe/Rome",
              revision: 1,
              createdAt: "2026-08-01T10:00:00Z",
              updatedAt: "2026-08-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [
              {
                id: "stop-morning",
                tripId,
                dayDate: "2026-09-10",
                position: 0,
                category: "activity",
                title: "Colosseum Tour",
                start: { date: "2026-09-10", time: "09:00", timeZone: "Europe/Rome" },
                end: { date: "2026-09-10", time: "11:00", timeZone: "Europe/Rome" },
                bookings: [],
                createdAt: "2026-08-01T10:00:00Z",
                updatedAt: "2026-08-01T10:00:00Z",
              },
              {
                id: "stop-lunch",
                tripId,
                dayDate: "2026-09-10",
                position: 1,
                category: "food",
                title: "Trastevere Lunch",
                start: { date: "2026-09-10", time: "13:00", timeZone: "Europe/Rome" },
                bookings: [],
                createdAt: "2026-08-01T10:00:00Z",
                updatedAt: "2026-08-01T10:00:00Z",
              },
            ],
            bookings: [],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);
    render(<App />);
    await screen.findByRole("heading", { name: "Rome Heritage Walk" });
    await user.click(screen.getByRole("button", { name: "Hide map" }));

    // Show all days so Day 2 (an empty rest day) is visible, then edit its title & note
    await user.click(screen.getByRole("button", { name: /All days/i }));
    await user.click(screen.getByRole("button", { name: /Edit details for Fri, Sep 11, 2026/i }));
    const dayModal = await screen.findByRole("dialog", { name: /Edit day details/i });
    await user.type(within(dayModal).getByLabelText(/Day title/i), "Rest & gelato day");
    await user.type(within(dayModal).getByLabelText(/Day note/i), "Keep afternoon open.");
    await user.click(within(dayModal).getByRole("button", { name: /Save day/i }));
    expect(await screen.findByText(/Rest & gelato day/i)).toBeVisible();
    expect(screen.getByText("Keep afternoon open.")).toBeVisible();

    // Move Trastevere Lunch up above Colosseum Tour -> preserves both times and flags conflict
    const lunchActions = screen.getByLabelText("More actions for Trastevere Lunch");
    await user.click(lunchActions);
    await user.click(within(lunchActions.closest("details")!).getByRole("button", { name: "Move up" }));

    expect(await screen.findByText(/09:00 follows 13:00/i)).toBeVisible();
    // Both times are preserved after same-day reorder!
    const storedStops = state.trips.get(tripId)!.stops;
    expect(storedStops.find((s) => s.id === "stop-lunch")?.start?.time).toBe("13:00");
    expect(storedStops.find((s) => s.id === "stop-morning")?.start?.time).toBe("09:00");

    // Clicking "Sort by time" resolves the chronological conflict
    await user.click(screen.getByRole("button", { name: /Sort by time/i }));
    await waitFor(() => {
      expect(screen.queryByText(/09:00 follows 13:00/i)).not.toBeInTheDocument();
    });

    // Cross-day move preview shows shifted dates and preserves times by default
    const morningActions = screen.getByLabelText("More actions for Colosseum Tour");
    await user.click(morningActions);
    await user.click(within(morningActions.closest("details")!).getByRole("button", { name: "Move to another day" }));
    const moveDialog = await screen.findByRole("dialog", { name: /Move stop/i });
    await user.click(within(moveDialog).getByRole("button", { name: /Day 2 · Sep 11/i }));
    expect(within(moveDialog).getByText(/Sep 11 · 09:00/i)).toBeVisible();
    await user.click(within(moveDialog).getByRole("button", { name: /^Move stop$/i }));

    await waitFor(() => {
      const moved = state.trips.get(tripId)!.stops.find((s) => s.id === "stop-morning");
      expect(moved?.dayDate).toBe("2026-09-11");
      expect(moved?.start?.date).toBe("2026-09-11");
      expect(moved?.start?.time).toBe("09:00");
    });

    // Trip date shift preview in Edit trip modal shifts flexible stops when opted in
    await user.click(screen.getByRole("button", { name: "Rome Heritage Walk" }));
    const tripDialog = await screen.findByRole("dialog", { name: /Edit trip/i });
    await user.click(within(tripDialog).getByRole("button", { name: /^Dates$/i }));
    const editDatePopover = await screen.findByRole("dialog", { name: /Choose dates/i });
    const startInput = within(editDatePopover).getByLabelText(/Start date/i);
    const endInput = within(editDatePopover).getByLabelText(/End date/i);
    await user.clear(startInput);
    await user.type(startInput, "2026-09-12");
    await user.clear(endInput);
    await user.type(endInput, "2026-09-14");
    await user.click(within(editDatePopover).getByRole("button", { name: "Done" }));

    expect(within(tripDialog).getByText(/Date change preview/i)).toBeVisible();
    await user.click(within(tripDialog).getByLabelText(/Shift 2 flexible stops/i));
    await user.click(within(tripDialog).getByRole("button", { name: /Save changes/i }));

    await waitFor(() => {
      const shiftedLunch = state.trips.get(tripId)!.stops.find((s) => s.id === "stop-lunch");
      expect(shiftedLunch?.dayDate).toBe("2026-09-12");
      expect(shiftedLunch?.start?.date).toBe("2026-09-12");
    });
  });

  it("inserts a new timed stop chronologically between existing stops on the same day", async () => {
    const user = userEvent.setup();
    const tripId = "bbbb2222-2222-4222-8222-222222222222";
    installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Porto Day",
              description: null,
              startDate: "2026-10-10",
              endDate: "2026-10-10",
              homeTimeZone: "Europe/Lisbon",
              revision: 1,
              createdAt: "2026-08-01T10:00:00Z",
              updatedAt: "2026-08-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [
              {
                id: "stop-9am",
                tripId,
                dayDate: "2026-10-10",
                position: 0,
                category: "food",
                title: "Morning Coffee",
                start: { date: "2026-10-10", time: "09:00", timeZone: "Europe/Lisbon" },
                bookings: [],
                createdAt: "2026-08-01T10:00:00Z",
                updatedAt: "2026-08-01T10:00:00Z",
              },
              {
                id: "stop-2pm",
                tripId,
                dayDate: "2026-10-10",
                position: 1,
                category: "activity",
                title: "Afternoon Museum",
                start: { date: "2026-10-10", time: "14:00", timeZone: "Europe/Lisbon" },
                bookings: [],
                createdAt: "2026-08-01T10:00:00Z",
                updatedAt: "2026-08-01T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);
    render(<App />);
    await screen.findByRole("heading", { name: "Porto Day" });
    await user.click(screen.getByRole("button", { name: "Hide map" }));

    // Add a stop at 11:30 -> should be placed between Morning Coffee (09:00) and Afternoon Museum (14:00).
    await user.click(screen.getByRole("button", { name: /^Add to /i }));
    const catMenu = await screen.findByRole("menu", { name: /^Add to /i });
    await user.click(within(catMenu).getByRole("menuitem", { name: /^Activity$/i }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Stop name/i), "Midday Walk");
    await user.click(within(dialog).getByLabelText(/Time of stop/i));
    await user.click(within(screen.getByRole("listbox", { name: "Hour" })).getByRole("option", { name: "11" }));
    await user.click(within(screen.getByRole("listbox", { name: "Minute" })).getByRole("option", { name: "30" }));
    await user.click(screen.getByRole("button", { name: "Set 11:30" }));
    await user.click(within(dialog).getByRole("button", { name: /^Add to /i }));

    await screen.findByText("Midday Walk");
    const stops = screen.getByRole("complementary", { name: "Days" })
      .querySelectorAll(".plan-stop-title");
    expect(Array.from(stops, (stop) => stop.textContent)).toEqual(["Morning Coffee", "Midday Walk", "Afternoon Museum"]);
  });
});
