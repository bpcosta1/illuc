import type { TripInvitationInfo, TripMember } from "../../../api/types";
import { jsonResponse, type MockTripRequest } from "./mockTripData";

export function handleTripSharingRoutes({
  state,
  url,
  method,
  body,
  nextSequence,
  nextUuid,
}: MockTripRequest): Response | undefined {
  const membersMatch = /^\/api\/v1\/trips\/([^/]+)\/members$/.exec(
    url.pathname,
  );
  if (membersMatch) {
    const entry = state.trips.get(membersMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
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
      const tripInvitations: TripInvitationInfo[] = (
        entry.tripInvitations ?? []
      ).map(({ token: _unused, ...info }) => info);
      return jsonResponse({
        tripId: entry.trip.id,
        myRole: entry.trip.role,
        members,
        pendingInvitations,
        tripInvitations,
      });
    }
    return jsonResponse(
      { code: "not_found", message: "Direct member add is disabled." },
      404,
    );
  }

  const tripInvitationsMatch =
    /^\/api\/v1\/trips\/([^/]+)\/invitations(?:\/([^/]+))?$/.exec(url.pathname);
  if (tripInvitationsMatch) {
    const entry = state.trips.get(tripInvitationsMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const invitationId = tripInvitationsMatch[2];
    if (method === "GET" && !invitationId) {
      const invitations: TripInvitationInfo[] = (
        entry.tripInvitations ?? []
      ).map(({ token: _unused, ...info }) => info);
      return jsonResponse({ invitations });
    }
    if (method === "POST" && !invitationId) {
      const token = `illuc_trip_mock_${nextSequence()}`;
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
      entry.tripInvitations = [
        { ...info, token },
        ...(entry.tripInvitations ?? []),
      ];
      return jsonResponse(
        { invitation: info, token, invitePath: `/join/${token}` },
        201,
      );
    }
    if (method === "DELETE" && invitationId) {
      entry.tripInvitations = (entry.tripInvitations ?? []).filter(
        (i) => i.id !== invitationId,
      );
      return new Response(null, { status: 204 });
    }
  }

  const tripJoinPreviewMatch = /^\/api\/v1\/trip-invitations\/([^/]+)$/.exec(
    url.pathname,
  );
  if (tripJoinPreviewMatch && method === "GET") {
    const token = tripJoinPreviewMatch[1]!;
    for (const entry of state.trips.values()) {
      const inv = (entry.tripInvitations ?? []).find(
        (item) => item.token === token,
      );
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
    return jsonResponse(
      { code: "trip_invitation_not_found", message: "Invite not found." },
      404,
    );
  }

  const tripJoinAcceptMatch =
    /^\/api\/v1\/trip-invitations\/([^/]+)\/accept$/.exec(url.pathname);
  if (tripJoinAcceptMatch && method === "POST") {
    const token = tripJoinAcceptMatch[1]!;
    for (const entry of state.trips.values()) {
      const inv = (entry.tripInvitations ?? []).find(
        (item) => item.token === token,
      );
      if (inv) {
        const members = entry.members ?? [];
        const existingMember = members.find(
          (m) => m.user.id === state.currentUser.id,
        );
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
    return jsonResponse(
      { code: "trip_invitation_not_found", message: "Invite not found." },
      404,
    );
  }
}
