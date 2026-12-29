import type { UserProfile } from "../../../api/types";
import { jsonResponse, type MockTripRequest } from "./mockTripData";

export function handlePublicRoutes({
  state,
  url,
  method,
  body,
  defaultUser,
  nextUuid,
}: MockTripRequest): Response | undefined {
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
        {
          code: "setup_already_completed",
          message: "Initial setup has already been completed.",
        },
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
      String(body?.username ?? "")
        .trim()
        .toLowerCase() !== state.username.toLowerCase() ||
      body?.password !== state.password
    ) {
      return jsonResponse(
        { code: "invalid_credentials", message: "Invalid credentials." },
        401,
      );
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

  const invitePreviewMatch = /^\/api\/v1\/invitations\/([^/]+)$/.exec(
    url.pathname,
  );
  if (invitePreviewMatch && method === "GET") {
    if (
      !state.invitePreview ||
      invitePreviewMatch[1] !== state.invitePreview.token
    ) {
      return jsonResponse(
        { code: "invitation_not_found", message: "Invitation not found." },
        404,
      );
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
        ? {
            id: state.invitePreview.tripId,
            title: state.invitePreview.tripTitle ?? "Shared Trip",
          }
        : null,
      tripRole: state.invitePreview.tripRole ?? null,
    });
  }

  const inviteAcceptMatch = /^\/api\/v1\/invitations\/([^/]+)\/accept$/.exec(
    url.pathname,
  );
  if (inviteAcceptMatch && method === "POST") {
    if (
      !state.invitePreview ||
      inviteAcceptMatch[1] !== state.invitePreview.token
    ) {
      return jsonResponse(
        { code: "invitation_not_found", message: "Invitation not found." },
        404,
      );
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
}
