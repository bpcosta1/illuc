import { useCallback, useEffect, useMemo, useState } from "react";
import type { ApiClient } from "../../api/client";
import type { Ticket, TripMember, TripSnapshot, UserSummary } from "../../api/types";
import { useAuth } from "../../lib/auth";
import { getInitials, getMemberDisplayName } from "./bookingsModel";

function useOptionalAuth() {
  try {
    return useAuth();
  } catch {
    return null;
  }
}

interface BookingParticipantsOptions {
  apiProp?: ApiClient;
  snapshot?: TripSnapshot;
  online: boolean;
  isLegacyMode: boolean;
  currentUserIdProp?: string;
}

export function useBookingParticipants({
  apiProp, snapshot, online, isLegacyMode, currentUserIdProp,
}: BookingParticipantsOptions) {
  const auth = useOptionalAuth();
  const authApi = auth?.api ?? null;
  const authUser = auth?.user ?? null;
  const api = apiProp ?? authApi;

  const tripId = snapshot?.trip.id ?? null;
  const tripRevision = snapshot?.trip.revision ?? 0;
  const tripMemberCount = snapshot?.trip.memberCount ?? 1;
  const tripRole = snapshot?.trip.role ?? null;
  const tripOwner = snapshot?.trip.owner ?? null;

  const [sessionUser, setSessionUser] = useState<UserSummary | null>(null);
  const [membersState, setMembersState] = useState<{ tripId: string | null; list: TripMember[] }>({
    tripId: null,
    list: [],
  });

  const members = useMemo(
    () => (membersState.tripId === tripId ? membersState.list : []),
    [membersState, tripId],
  );

  const membersById = useMemo(() => {
    const map = new Map<string, TripMember>();
    for (const member of members) {
      map.set(member.user.id, member);
    }
    return map;
  }, [members]);

  const currentUser: UserSummary | null = useMemo(() => {
    if (authUser) {
      return {
        id: authUser.id,
        username: authUser.username,
        displayName: authUser.displayName,
      };
    }
    if (currentUserIdProp) {
      const fromMembers = membersById.get(currentUserIdProp)?.user;
      if (fromMembers) return fromMembers;
      return { id: currentUserIdProp, username: "me", displayName: "You" };
    }
    if (sessionUser) return sessionUser;
    if (tripRole === "owner" && tripOwner) {
      return tripOwner;
    }
    return null;
  }, [authUser, currentUserIdProp, membersById, sessionUser, tripRole, tripOwner]);

  const currentUserId = currentUser?.id ?? null;

  useEffect(() => {
    if (authUser || currentUserIdProp || !api || !online) return;
    if (typeof api.getCurrentSession !== "function") return;
    let cancelled = false;
    void api
      .getCurrentSession()
      .then((session) => {
        if (!cancelled && session?.user) {
          setSessionUser({
            id: session.user.id,
            username: session.user.username,
            displayName: session.user.displayName,
          });
        }
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [api, authUser, currentUserIdProp, online]);

  useEffect(() => {
    if (!api || !tripId || !online || isLegacyMode) return;
    if (typeof api.listTripMembers !== "function") return;
    let cancelled = false;
    void api
      .listTripMembers(tripId)
      .then((response) => {
        if (!cancelled && Array.isArray(response?.members)) {
          setMembersState({ tripId, list: response.members });
        }
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [api, tripId, tripRevision, tripMemberCount, online, isLegacyMode]);

  const describeHolders = useCallback(
    (ticket: Ticket): { primaryName: string; avatarText: string; isAssignedToMe: boolean } => {
      const isAssignedToMe = Boolean(currentUserId && ticket.holderIds.includes(currentUserId));
      if (ticket.holderIds.length === 0) {
        return {
          primaryName: ticket.label,
          avatarText: getInitials(ticket.label),
          isAssignedToMe: false,
        };
      }
      const names = ticket.holderIds.map((id) =>
        getMemberDisplayName(id, membersById, currentUser),
      );
      return {
        primaryName: names.join(", "),
        avatarText: getInitials(names[0]!),
        isAssignedToMe,
      };
    },
    [currentUserId, membersById, currentUser],
  );

  const describeSharing = useCallback(
    (ticket: Ticket): string => {
      const otherRecipients = ticket.recipientIds.filter((id) => id !== ticket.uploaderId);
      const isUploader = Boolean(currentUserId && ticket.uploaderId === currentUserId);
      if (!isUploader) {
        const uploaderName = getMemberDisplayName(ticket.uploaderId, membersById, currentUser);
        return `Shared by ${uploaderName}`;
      }
      if (otherRecipients.length === 0) {
        return "Only you can open";
      }
      if (otherRecipients.length === 1) {
        return `Shared with ${getMemberDisplayName(otherRecipients[0]!, membersById, currentUser)}`;
      }
      return `Shared with ${otherRecipients.length} travelers`;
    },
    [currentUserId, membersById, currentUser],
  );

  return { api, members, currentUser, currentUserId, describeHolders, describeSharing };
}
