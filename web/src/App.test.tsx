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
  ReorderDayStopsRequest,
  SavedPlace,
  Trip,
  TripMember,
  TripSnapshot,
  UpdateStopRequest,
  UpdateTripRequest,
  UserProfile,
} from "./api/types";

interface MockBackendState {
  needsSetup: boolean;
  setupToken: string;
  username: string;
  password: string;
  currentUser: UserProfile;
  validToken: string;
  networkDown: boolean;
  trips: Map<string, { trip: Trip; stops: ItineraryStop[]; savedPlaces?: SavedPlace[]; members?: TripMember[] }>;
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

function buildSnapshot(entry: { trip: Trip; stops: ItineraryStop[]; savedPlaces?: SavedPlace[] }): TripSnapshot {
  const byDay = new Map<string, ItineraryStop[]>();
  for (const stop of entry.stops) {
    const list = byDay.get(stop.dayDate) ?? [];
    list.push(stop);
    byDay.set(stop.dayDate, list);
  }
  const days = [...byDay.entries()]
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([date, stops]) => ({
      date,
      stops: [...stops].sort((a, b) => a.position - b.position),
    }));

  return {
    trip: { ...entry.trip },
    days,
    savedPlaces: [...(entry.savedPlaces ?? [])],
    snapshotVersion: 1,
    generatedAt: "2026-10-01T12:00:00Z",
  };
}

function installMockApi(initial?: Partial<MockBackendState>) {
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
      const entry = {
        trip,
        stops: [] as ItineraryStop[],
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
        return jsonResponse({
          tripId: entry.trip.id,
          myRole: entry.trip.role,
          members,
          pendingInvitations,
        });
      }
      if (method === "POST") {
        const target = (state.adminUsers ?? []).find(
          (u) => u.username === String(body?.username ?? "").toLowerCase(),
        );
        if (!target) return jsonResponse({ code: "user_not_found", message: "User not found." }, 404);
        const member: TripMember = {
          user: { id: target.id, username: target.username, displayName: target.displayName },
          role: (body?.role as "editor" | "viewer") ?? "editor",
          joinedAt: "2026-10-01T12:00:00Z",
        };
        entry.members = [...members, member];
        entry.trip.memberCount = entry.members.length;
        entry.trip.revision += 1;
        return jsonResponse(member, 201);
      }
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
        entry.trip = {
          ...entry.trip,
          title: req.title ?? entry.trip.title,
          description: req.description !== undefined ? req.description : entry.trip.description,
          startDate: req.startDate !== undefined ? req.startDate : entry.trip.startDate,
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
      const sameDay = entry.stops.filter((s) => s.dayDate === req.dayDate);
      const stop: ItineraryStop = {
        id: nextUuid(),
        tripId: entry.trip.id,
        dayDate: req.dayDate,
        position: req.position ?? sameDay.length,
        category: req.category,
        title: req.title,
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
      stop.dayDate = req.targetDayDate;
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
        location: place.location,
        notes: place.notes ?? null,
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

  it("supports creating a trip, adding an overnight flight with bookings, reordering, moving across days, and deleting", { timeout: 45_000 }, async () => {
    const user = userEvent.setup();
    installMockApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);

    await screen.findByRole("heading", { name: /Where to next\?/i });

    // Create a 2-day trip
    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Trip name/i), "Lisbon to Tokyo Autumn");
    await user.type(within(dialog).getByLabelText(/Start date/i), "2026-10-10");
    await user.type(within(dialog).getByLabelText(/End date/i), "2026-10-11");
    const tzInput = within(dialog).getByLabelText(/Home time zone/i);
    await user.clear(tzInput);
    await user.type(tzInput, "Europe/Lisbon");
    await user.click(within(dialog).getByRole("button", { name: /Create trip/i }));

    // Trip detail opens in Plan view with both calendar days (including empty day 2)
    await screen.findByRole("heading", { name: "Lisbon to Tokyo Autumn" });
    expect(screen.getAllByText(/No stops planned for this day yet/i)).toHaveLength(2);

    // Collapse the map to edit the full day-by-day itinerary view
    await user.click(screen.getByRole("button", { name: "Hide map" }));

    // Add an overnight flight on Day 1
    await user.click(screen.getByRole("button", { name: /Add stop on Sat, Oct 10, 2026/i }));
    const stopDialog = await screen.findByRole("dialog");
    await user.click(within(stopDialog).getByRole("radio", { name: /Flight/i }));
    await user.type(within(stopDialog).getByLabelText(/Stop title/i), "TP 1042 to Haneda");

    await user.click(within(stopDialog).getByLabelText(/Include departure time/i));
    const timeInputs = within(stopDialog).getAllByLabelText(/Local time/i);
    await user.clear(timeInputs[0]!);
    await user.type(timeInputs[0]!, "22:15");

    await user.click(within(stopDialog).getByLabelText(/Include arrival time/i));
    await user.click(within(stopDialog).getByRole("button", { name: /Set arrival \+1 day/i }));
    const updatedTimeInputs = within(stopDialog).getAllByLabelText(/Local time/i);
    await user.clear(updatedTimeInputs[1]!);
    await user.type(updatedTimeInputs[1]!, "17:40");
    const tzInputs = within(stopDialog).getAllByLabelText(/^Time zone$/i);
    await user.clear(tzInputs[1]!);
    await user.type(tzInputs[1]!, "Asia/Tokyo");

    await user.type(within(stopDialog).getByLabelText(/Departure place name/i), "Lisbon Airport");
    await user.type(within(stopDialog).getByLabelText(/^Address$/i), "Terminal 1, Lisbon");
    await user.type(within(stopDialog).getByLabelText(/Arrival place name/i), "Haneda Airport");
    await user.click(within(stopDialog).getByText("Add a note"));
    await user.type(within(stopDialog).getByLabelText(/^Notes$/i), "Board at Gate 42");

    await user.click(within(stopDialog).getByRole("button", { name: /Add booking/i }));
    await user.type(within(stopDialog).getByLabelText(/Reference code/i), "ZX94KP");
    await user.type(within(stopDialog).getByLabelText(/Provider/i), "TAP Air Portugal");

    await user.click(within(stopDialog).getByRole("button", { name: /^Add to (Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)$/i }));

    // Verify rendered flight schedule, +1 day badge, duration, locations, notes, and booking code
    await screen.findByText("TP 1042 to Haneda");
    expect(screen.getByText("22:15 GMT+1")).toBeInTheDocument();
    expect(screen.getByText("17:40 GMT+9")).toBeInTheDocument();
    expect(screen.getByText("+1 day")).toBeInTheDocument();
    expect(screen.getByText("11h 25m")).toBeInTheDocument();
    expect(screen.getByText("Lisbon Airport")).toBeInTheDocument();
    expect(screen.getByText("Haneda Airport")).toBeInTheDocument();
    expect(screen.getByText("Board at Gate 42")).toBeInTheDocument();
    expect(screen.getByText("ZX94KP")).toBeInTheDocument();

    // Add a second stop on Day 1 so we can test non-gesture reordering
    await user.click(screen.getByRole("button", { name: /Add stop on Sat, Oct 10, 2026/i }));
    const secondDialog = await screen.findByRole("dialog");
    await user.type(within(secondDialog).getByLabelText(/Stop title/i), "Airport Express Train");
    await user.click(within(secondDialog).getByRole("button", { name: /^Add to (Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)$/i }));

    await screen.findByText("Airport Express Train");

    // Reorder: move Airport Express Train up above TP 1042
    let trainMenu = screen.getByLabelText("More actions for Airport Express Train").closest("details")!;
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    expect(within(trainMenu).getByRole("button", { name: "Move up" })).toBeEnabled();
    await user.keyboard("{Escape}");
    expect(trainMenu).not.toHaveAttribute("open");
    expect(screen.getByLabelText("More actions for Airport Express Train")).toHaveFocus();
    await user.click(screen.getByLabelText("More actions for Airport Express Train"));
    await user.click(within(trainMenu).getByRole("button", { name: "Move up" }));
    await waitFor(() => {
      const headings = screen.getAllByRole("heading", { level: 4 }).map((h) => h.textContent);
      expect(headings).toEqual(["Airport Express Train", "TP 1042 to Haneda"]);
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
    const titleInput = within(dialog).getByLabelText(/Stop title/i);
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
    expect(within(dialog).getByLabelText(/Stop title/i)).toHaveValue("Nishiki Market Tasting Walk");
    expect(within(dialog).getByLabelText(/^Notes$/i)).toHaveValue("Try yuba and roasted chestnuts");

    // Reload latest & keep my draft -> shows latest server note while preserving user's draft
    await user.click(
      within(dialog).getByRole("button", { name: /Reload latest & keep my draft/i }),
    );
    await within(dialog).findByText(/Updated from Android phone/i);
    expect(within(dialog).getByLabelText(/Stop title/i)).toHaveValue("Nishiki Market Tasting Walk");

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
    const open = async () => user.click(await screen.findByRole("tab", { name: "Appearance" }));
    const click = (name: string) => user.click(screen.getByRole("button", { name }));
    await open();
    expect(screen.getByRole("img", { name: "Porcelain with Pop icons, Balanced density" })).toBeVisible();
    await click("Light");
    await click("Graphite");
    await click("Glow");
    await click("Detailed");
    await click("Transit");
    await click("Expand map preview");
    expect(screen.getByRole("button", { name: "Collapse map preview" })).toHaveAttribute("aria-expanded", "true");
    await user.click(screen.getByRole("switch", { name: "Show place names" }));
    view.unmount();
    render(<App />);
    await open();
    expect(screen.getByRole("img", { name: "Graphite with Glow icons, Detailed density" })).toBeVisible();
    expect(screen.getByRole("switch")).not.toBeChecked();
    expect(screen.getByRole("button", { name: "Transit" })).toHaveAttribute("aria-pressed", "false");
    await click("Reset map");
    expect(screen.getByRole("switch")).toBeChecked();
    expect(screen.getByRole("button", { name: "Transit" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("img", { name: "Porcelain with Pop icons, Balanced density" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Light" })).toHaveAttribute("aria-pressed", "true");
  });

  it("edits trip details inline on Details tab with dirty actions, unsaved guard, 409 recovery, and delete", { timeout: 15_000 }, async () => {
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

    // Edit trip button is removed from the sidebar/header
    expect(screen.queryByRole("button", { name: /Edit trip/i })).not.toBeInTheDocument();

    // Open Details tab - Save changes and Cancel are hidden until something changes
    await user.click(screen.getByRole("tab", { name: /^Details$/i }));
    expect(screen.queryByRole("button", { name: /Save changes/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Cancel$/i })).not.toBeInTheDocument();

    const titleInput = screen.getByLabelText(/Trip name/i);
    await user.clear(titleInput);
    await user.type(
      titleInput,
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    // Save changes & Cancel appear once dirty
    expect(screen.getByRole("button", { name: /Save changes/i })).toBeVisible();
    expect(screen.getByRole("button", { name: /^Cancel$/i })).toBeVisible();

    // Leaving Details with unsaved changes prompts confirmation; Keep editing keeps draft intact
    await user.click(screen.getByRole("tab", { name: /^Itinerary$/i }));
    const leaveDialog = await screen.findByRole("dialog", { name: /Discard unsaved changes\?/i });
    await user.click(within(leaveDialog).getByRole("button", { name: /Keep editing/i }));
    expect(screen.getByLabelText(/Trip name/i)).toHaveValue(
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    // Simulate another device advancing revision from 1 -> 2
    state.trips.get(tripId)!.trip.revision = 2;
    state.trips.get(tripId)!.trip.title = "Azores Server Title";

    await user.click(screen.getByRole("button", { name: /Save changes/i }));
    await screen.findByText(/Trip updated on another device/i);
    expect(screen.getByLabelText(/Trip name/i)).toHaveValue(
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    await user.click(screen.getByRole("button", { name: /Reload latest & keep my draft/i }));
    await within(screen.getByRole("alert")).findByText(/Azores Server Title/i);
    await user.click(screen.getByRole("button", { name: /Save my draft to rev 2/i }));

    await screen.findByRole("heading", {
      name: "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    });
    expect(screen.queryByRole("button", { name: /Save changes/i })).not.toBeInTheDocument();

    // Delete trip with confirmation dialog from Details bottom section -> returns to empty journal
    await user.click(screen.getByRole("button", { name: /^Delete trip$/i }));
    const confirmDialog = await screen.findByRole("dialog");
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

    // Saved places tab sits directly after Itinerary
    const tabs = screen.getAllByRole("tab").map((tab) => tab.textContent?.replace(/\d+$/, "").trim());
    expect(tabs).toEqual(["Itinerary", "Saved places", "Transports", "Bookings", "Details"]);

    await user.click(screen.getByRole("tab", { name: /Saved places/i }));
    expect(screen.getByRole("heading", { name: "Saved places" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Hide map" })).toBeVisible();
    expect(screen.getByRole("button", { name: "All (2)" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: "Unplanned (1)" })).toBeVisible();
    expect(screen.getByRole("button", { name: "In itinerary (1)" })).toBeVisible();
    expect(screen.getByRole("button", { name: /Day 1 · Dec 3/i })).toBeVisible();

    // Filter to Unplanned -> hides Old Town Market Square
    await user.click(screen.getByRole("button", { name: "Unplanned (1)" }));
    expect(screen.getByText("Łazienki Park")).toBeVisible();
    expect(screen.queryByText("Old Town Market Square")).not.toBeInTheDocument();

    // Add Łazienki Park to Day 2 directly via inline day picker
    await user.click(screen.getByRole("button", { name: "Add to day" }));
    const dayMenu = screen.getByRole("menu", { name: /Add Łazienki Park to itinerary/i });
    await user.click(within(dayMenu).getByRole("menuitem", { name: /Day 2/i }));

    await waitFor(() => {
      expect(screen.getByRole("button", { name: "Unplanned (0)" })).toBeVisible();
      expect(screen.getByRole("button", { name: "In itinerary (2)" })).toBeVisible();
    });

    // Hiding the map collapses it across both Saved places and Itinerary
    await user.click(screen.getByRole("button", { name: "Hide map" }));
    expect(screen.getByRole("button", { name: "Show map" })).toBeVisible();
    expect(screen.queryByRole("button", { name: "Hide map" })).not.toBeInTheDocument();

    await user.click(screen.getByRole("tab", { name: /Itinerary/i }));
    expect(screen.getByRole("button", { name: "Show map" })).toBeVisible();
    expect(screen.queryByRole("button", { name: "Hide map" })).not.toBeInTheDocument();

    // Returning to Saved places and clicking Save a place re-opens the map with search focused
    await user.click(screen.getByRole("tab", { name: /Saved places/i }));
    await user.click(screen.getByRole("button", { name: "Save a place" }));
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

    await user.click(screen.getAllByRole("button", { name: /Add stop/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Stop title/i), "Quinta da Regaleira");
    await user.click(within(dialog).getByText("Add a note"));
    await user.type(within(dialog).getByLabelText(/^Notes$/i), "Bring rain jacket");

    // Simulate offline/network error during save
    state.networkDown = true;
    await user.click(within(dialog).getByRole("button", { name: /^Add to (Saturday|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday)$/i }));

    await within(dialog).findByText(/Cannot reach the Illuc server/i);
    expect(within(dialog).getByLabelText(/Stop title/i)).toHaveValue("Quinta da Regaleira");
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
    await user.type(within(dialog).getByLabelText(/Start date/i), "2026-07-15");
    await user.type(within(dialog).getByLabelText(/End date/i), "2026-07-18");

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
    await user.click(within(dialog).getByRole("button", { name: /Create trip/i }));

    await screen.findByRole("heading", { name: "Summer in Warsaw" });
    expect(screen.getByText("Warsaw, Poland")).toBeInTheDocument();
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
                bookings: [
                  {
                    id: "bk-1",
                    provider: "Japan Airlines",
                    referenceCode: "JAL889",
                    url: "https://example.com/jal889",
                    notes: "Seat 12A",
                  },
                ],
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

    // The itinerary opens beside the map
    expect(screen.getByRole("tab", { name: /^Itinerary$/i })).toHaveAttribute("aria-selected", "true");
    await user.click(screen.getByRole("button", { name: "Collapse Days panel" }));
    expect(screen.getByRole("button", { name: "Expand Days panel" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Expand Days panel" }));
    expect(screen.getByRole("button", { name: "Collapse Days panel" })).toBeInTheDocument();

    expect(screen.queryByRole("complementary", { name: "Places and explore" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", {name: /Routes|Explore|Expand Places panel|Refresh itinerary/})).not.toBeInTheDocument();

    // Transports tab filters to flights and transit stops only
    await user.click(screen.getByRole("tab", { name: /Transports/i }));
    expect(screen.getByText("JL 44 to Kansai")).toBeInTheDocument();
    expect(screen.queryByText("Ramen Alley Dinner")).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: /Add transport/i }));
    const transportDialog = await screen.findByRole("dialog");
    expect(within(transportDialog).getByRole("radio", { name: /Flight/i })).toBeChecked();
    await user.click(within(transportDialog).getByRole("button", { name: /Close dialog/i }));

    // Bookings tab aggregates booking references with 1-click Copy and Open URL
    await user.click(screen.getByRole("tab", { name: /Bookings/i }));
    expect(screen.getByText("JAL889")).toBeInTheDocument();
    expect(screen.getByText("Japan Airlines")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Open booking link for Japan Airlines/i })).toHaveAttribute(
      "href",
      "https://example.com/jal889",
    );
    await user.click(screen.getByRole("button", { name: "Copy booking reference JAL889" }));
    expect(writeText).toHaveBeenCalledWith("JAL889");
    await screen.findByText("Copied");

    // Details tab shows editable description and delete trip button
    await user.click(screen.getByRole("tab", { name: /^Details$/i }));
    expect(screen.getByLabelText(/Notes & description/i)).toHaveValue("Scenic autumn loop");
    expect(screen.getByRole("button", { name: /^Delete trip$/i })).toBeInTheDocument();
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
    expect(screen.getByText("View only")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Edit trip/i })).not.toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: /^Itinerary$/i }));
    expect(screen.queryByRole("button", { name: /Add stop/i })).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/More actions for Alfama Walk/i)).not.toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: /^Details$/i }));
    expect(screen.queryByRole("button", { name: /^Delete trip$/i })).not.toBeInTheDocument();

    // Admin dialog from account menu
    await user.click(screen.getByRole("button", { name: /Account menu/i }));
    await user.click(screen.getByRole("button", {name: "Settings"}));
    await user.click(screen.getByRole("tab", {name: "Instance"}));
    const adminDialog = screen.getByRole("tabpanel", {name: "Instance"});
    await user.type(within(adminDialog).getByLabelText(/^Username$/i), "maria");
    await user.type(within(adminDialog).getByLabelText(/Initial password/i), "maria-pass-123");
    await user.click(within(adminDialog).getByRole("button", { name: /Create user/i }));
    await within(adminDialog).findByText(/Created account @maria/i);

    // Clicking the Illuc logo from Settings returns to the trips homepage via SPA navigation
    await user.click(screen.getByRole("link", { name: "Illuc home" }));
    await screen.findByRole("heading", { name: "My trips" });
    expect(window.location.pathname).toBe("/");

    // Opening the trip and clicking the Illuc logo in the sidebar also returns home
    await user.click(screen.getByRole("button", { name: /Read Only Lisbon/i }));
    await screen.findByRole("heading", { name: "Read Only Lisbon" });
    await user.click(screen.getByRole("link", { name: "Illuc home" }));
    await screen.findByRole("heading", { name: "My trips" });
    expect(window.location.pathname).toBe("/");
  });
});
