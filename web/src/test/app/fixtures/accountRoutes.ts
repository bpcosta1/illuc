import type { AdminUserInfo, InvitationInfo } from "../../../api/types";
import { jsonResponse, type MockTripRequest } from "./mockTripData";

export function handleAccountRoutes({
  state,
  url,
  method,
  body,
  nextSequence,
  nextUuid,
}: MockTripRequest): Response | undefined {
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
      .filter(
        (u) =>
          u.status === "active" &&
          (!q ||
            u.username.includes(q) ||
            u.displayName.toLowerCase().includes(q)),
      )
      .map((u) => ({
        id: u.id,
        username: u.username,
        displayName: u.displayName,
      }));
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
    const token = `illuc_inv_mock_${nextSequence()}`;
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
      trip: tripEntry
        ? { id: tripEntry.trip.id, title: tripEntry.trip.title }
        : null,
      tripRole: (body?.tripRole as "editor" | "viewer" | null) ?? null,
      note: (body?.note as string | null) ?? null,
      expiresAt: "2026-11-01T12:00:00Z",
      createdAt: "2026-10-01T12:00:00Z",
    };
    state.invitations = [inv, ...(state.invitations ?? [])];
    return jsonResponse(
      { invitation: inv, token, invitePath: `/invite/${token}` },
      201,
    );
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
    const weatherEnabled =
      state.weatherCapability ??
      Boolean(
        state.weatherResponse ||
          [...state.trips.values()].some((entry) => Boolean(entry.weather)),
      );
    return jsonResponse({
      style: { mode: "disabled", attribution: [] },
      capabilities: {
        geocoding: searchEnabled,
        autocomplete: searchEnabled,
        reverseGeocoding: false,
        places: false,
        placeDetails: false,
        routing: false,
        optimizationPreview: false,
        manualPins: true,
        savedPlaces: true,
        savedRoutes: true,
        weather: weatherEnabled,
      },
    });
  }

  if (
    (url.pathname === "/api/v1/maps/geocode" ||
      url.pathname === "/api/v1/maps/autocomplete") &&
    method === "GET"
  ) {
    return jsonResponse({ results: state.geocodingResults ?? [] });
  }
}
