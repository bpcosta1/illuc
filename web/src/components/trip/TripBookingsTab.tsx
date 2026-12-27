import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { isApiError, isStaleRevisionError, type ApiClient } from "../../api/client";
import {
  BOOKING_CATEGORY_LABELS,
  type BookingCategory,
  type ItineraryStop,
  type Ticket,
  type TripBooking,
  type TripMember,
  type TripSnapshot,
  type TripStay,
  type TripTransport,
  type UserSummary,
} from "../../api/types";
import { useAuth } from "../../lib/auth";
import { copyTextToClipboard } from "../../lib/clipboard";
import {
  formatLocalDateLong,
  formatStopSchedule,
  getTodayIsoDate,
  type TripDaySlot,
} from "../../lib/dates";
import { coordinates } from "../../lib/maps";
import { Modal } from "../Modal";
import { ConfirmDialog } from "../ConfirmDialog";
import {
  AlertIcon,
  BedIcon,
  BookingCategoryIcon,
  CheckIcon,
  ChevronDownIcon,
  ChevronRightIcon,
  CopyIcon,
  EditIcon,
  ExternalLinkIcon,
  ListIcon,
  LockIcon,
  MapPinIcon,
  MoreIcon,
  PlaneIcon,
  PlusIcon,
  RefreshIcon,
  TicketIcon,
  TrashIcon,
  WifiOffIcon,
} from "../Icons";
import { BookingFormModal } from "./BookingFormModal";
import { TicketFormModal } from "./TicketFormModal";
import { TicketViewerModal } from "./TicketViewerModal";
import {
  buildStopIndex,
  formatBookingDetailSchedule,
  formatBookingSecondaryLine,
  formatBookingSummaryLine,
  formatFileSize,
  formatTicketMediaLabel,
  formatTodayGroupHeading,
  getInitials,
  getMemberDisplayName,
  isTicketForUser,
  canOpenTicket,
  matchesBookingsFilter,
  normalizeDisplayBookings,
  pickRelevantTickets,
  resolveBookings,
  sanitizeHttpUrl,
  type BookingsFilter,
  type ResolvedBooking,
  type TicketMediaType,
} from "./bookingsModel";
import "./bookings.css";

export interface TripBookingsTabProps {
  daySlots: TripDaySlot[];
  canEdit?: boolean;
  onEditStop: (stop: ItineraryStop) => void;
  onShowOnMap: (stop: ItineraryStop) => void;
  api?: ApiClient;
  snapshot?: TripSnapshot;
  onSnapshot?: (snapshot: TripSnapshot) => void;
  online?: boolean;
  selectedBookingId?: string;
  selectedStopId?: string;
  onAddStay?: (date: string) => void;
  onEditStay?: (stay: TripStay) => void;
  onAddTransport?: (date: string) => void;
  onEditTransport?: (transport: TripTransport) => void;
  onViewStop?: (stop: ItineraryStop) => void;
  onReloadLatest?: () => Promise<TripSnapshot | null>;
  currentUserId?: string;
}

const FILTER_OPTIONS: ReadonlyArray<{ id: BookingsFilter; label: string }> = [
  { id: "all", label: "All tickets" },
  { id: "mine", label: "For you" },
];

function useOptionalAuth() {
  try {
    return useAuth();
  } catch {
    return null;
  }
}

function getDefaultCategoryForFilter(filter: BookingsFilter): BookingCategory {
  if (filter === "transport") return "transport";
  if (filter === "stays") return "stay";
  return "activity";
}

function getBookingAddressSummary(resolved: ResolvedBooking): string | null {
  const { booking, linkedStops, linkedStays, linkedTransports } = resolved;
  if (booking.category === "transport" && linkedTransports.length > 0) {
    const first = linkedTransports[0]!;
    const from = first.segments[0]?.departureLocation?.name;
    const to = first.segments[first.segments.length - 1]?.arrivalLocation?.name;
    if (from && to) return `${from} -> ${to}`;
    return from || to || null;
  }
  if (booking.category === "stay" && linkedStays.length > 0) {
    const stay = linkedStays[0]!;
    return stay.location?.address || stay.location?.name || null;
  }
  if (linkedStops.length === 0) return null;
  const first = linkedStops[0]!.stop;
  if (booking.category === "transport") {
    const from = first.location?.name;
    const to = first.arrivalLocation?.name;
    if (from && to) return `${from} -> ${to}`;
    return from || to || null;
  }
  return first.location?.address || first.location?.name || null;
}

interface ScopedTicketsState {
  scopeKey: string;
  items: Ticket[];
  loading: boolean;
  error: string | null;
  supported: boolean;
}

interface ViewerState {
  scopeKey: string;
  ticket: Ticket;
  bookingTitle: string;
  holderLabel: string;
  objectUrl: string | null;
  mediaType: TicketMediaType | null;
  loading: boolean;
  error: string | null;
}

interface SelectionInteractionState {
  forPropId: string | undefined;
  chosenBookingId: string | null;
  chosenFilter: BookingsFilter;
  filterOverriddenForProp: boolean;
  pastExpanded: boolean | null;
}

export function TripBookingsTab({
  daySlots,
  canEdit,
  onEditStop,
  onShowOnMap,
  api: apiProp,
  snapshot,
  onSnapshot,
  online = true,
  selectedBookingId,
  selectedStopId,
  onAddStay,
  onEditStay,
  onAddTransport,
  onEditTransport,
  onViewStop,
  onReloadLatest,
  currentUserId: currentUserIdProp,
}: TripBookingsTabProps) {
  const auth = useOptionalAuth();
  const authApi = auth?.api ?? null;
  const authUser = auth?.user ?? null;
  const api = apiProp ?? authApi;

  const tripId = snapshot?.trip.id ?? null;
  const tripRevision = snapshot?.trip.revision ?? 0;
  const tripMemberCount = snapshot?.trip.memberCount ?? 1;
  const tripZone = snapshot?.trip.homeTimeZone ?? null;
  const tripRole = snapshot?.trip.role ?? null;
  const tripOwner = snapshot?.trip.owner ?? null;
  const defaultAddDayDate = daySlots[0]?.date ?? snapshot?.trip.startDate ?? getTodayIsoDate();

  const [sessionUser, setSessionUser] = useState<UserSummary | null>(null);
  const [membersState, setMembersState] = useState<{ tripId: string | null; list: TripMember[] }>({
    tripId: null,
    list: [],
  });
  const [ticketsState, setTicketsState] = useState<ScopedTicketsState>({
    scopeKey: "",
    items: [],
    loading: false,
    error: null,
    supported: true,
  });

  const [selectionState, setSelectionState] = useState<SelectionInteractionState>(() => ({
    forPropId: selectedBookingId,
    chosenBookingId: selectedBookingId ?? null,
    chosenFilter: "all",
    filterOverriddenForProp: false,
    pastExpanded: null,
  }));

  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const [reloading, setReloading] = useState(false);

  // Modals & confirmations
  const [bookingEditor, setBookingEditor] = useState<
    { mode: "create"; defaultCategory: BookingCategory } | { mode: "edit"; booking: TripBooking } | null
  >(null);
  const [deletingBooking, setDeletingBooking] = useState<TripBooking | null>(null);
  const [deleteBookingError, setDeleteBookingError] = useState<string | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);

  const [ticketEditor, setTicketEditor] = useState<
    | { mode: "create"; bookingId?: string }
    | { mode: "edit"; ticket: Ticket }
    | null
  >(null);
  const [deletingTicket, setDeletingTicket] = useState<Ticket | null>(null);
  const [deleteTicketError, setDeleteTicketError] = useState<string | null>(null);
  const [deleteTicketBusy, setDeleteTicketBusy] = useState(false);

  const [viewerState, setViewerState] = useState<ViewerState | null>(null);
  const activeObjectUrlRef = useRef<string | null>(null);
  const viewerRequestIdRef = useRef(0);
  const detailCardRef = useRef<HTMLElement | null>(null);
  const bookingMenuRef = useRef<HTMLDetailsElement | null>(null);

  const { bookings: displayBookings, isLegacyMode } = useMemo(
    () => normalizeDisplayBookings(daySlots, snapshot),
    [daySlots, snapshot],
  );

  const canManageBookings = Boolean(
    !isLegacyMode &&
      api &&
      snapshot &&
      (canEdit !== undefined ? canEdit : tripRole !== "viewer"),
  );

  const effectiveCanEditStops = Boolean(
    canEdit !== undefined ? canEdit : snapshot ? tripRole !== "viewer" : true,
  );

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
  const ticketScopeKey = `${tripId ?? ""}:${currentUserId ?? ""}`;

  const tickets = useMemo(
    () => (ticketsState.scopeKey === ticketScopeKey ? ticketsState.items : []),
    [ticketsState, ticketScopeKey],
  );
  const ticketsLoading = ticketsState.scopeKey === ticketScopeKey ? ticketsState.loading : false;
  const ticketsError = ticketsState.scopeKey === ticketScopeKey ? ticketsState.error : null;
  const ticketsSupported =
    ticketsState.scopeKey === ticketScopeKey ? ticketsState.supported : true;
  const viewer = viewerState && viewerState.scopeKey === ticketScopeKey &&
    tickets.some((item) => item.id === viewerState.ticket.id) ? viewerState : null;

  const revokeActiveObjectUrl = useCallback(() => {
    if (activeObjectUrlRef.current) {
      URL.revokeObjectURL(activeObjectUrlRef.current);
      activeObjectUrlRef.current = null;
    }
  }, []);

  // Revoke any active blob URL on unmount or when trip/user scope changes.
  useEffect(() => {
    return () => {
      revokeActiveObjectUrl();
    };
  }, [ticketScopeKey, revokeActiveObjectUrl]);

  const viewerRevoked = Boolean(viewerState && !viewer);
  useEffect(() => {
    if (viewerRevoked) {
      viewerRequestIdRef.current += 1;
      revokeActiveObjectUrl();
    }
  }, [viewerRevoked, revokeActiveObjectUrl]);

  // Resolve current session user when rendered outside AuthProvider.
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

  // Load trip members for holder & recipient attribution and pickers.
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

  const fetchTickets = useCallback(async () => {
    if (!api || !tripId || !online || isLegacyMode) return;
    if (typeof api.listTickets !== "function") {
      setTicketsState({
        scopeKey: ticketScopeKey,
        items: [],
        loading: false,
        error: null,
        supported: false,
      });
      return;
    }

    setTicketsState((prev) => ({
      scopeKey: ticketScopeKey,
      items: prev.scopeKey === ticketScopeKey ? prev.items : [],
      loading: true,
      error: null,
      supported: true,
    }));

    try {
      const response = await api.listTickets(tripId);
      setTicketsState({
        scopeKey: ticketScopeKey,
        items: Array.isArray(response?.tickets) ? response.tickets : [],
        loading: false,
        error: null,
        supported: true,
      });
    } catch (err) {
      if (isApiError(err) && (err.status === 404 || err.status === 405 || err.status === 501)) {
        setTicketsState({
          scopeKey: ticketScopeKey,
          items: [],
          loading: false,
          error: null,
          supported: false,
        });
      } else if (isApiError(err) && err.status === 403) {
        setTicketsState({
          scopeKey: ticketScopeKey,
          items: [],
          loading: false,
          error: err.message,
          supported: true,
        });
      } else {
        setTicketsState((prev) => ({
          scopeKey: ticketScopeKey,
          items: prev.scopeKey === ticketScopeKey ? prev.items : [],
          loading: false,
          error: isApiError(err) ? err.message : "Could not load your private tickets.",
          supported: true,
        }));
      }
    }
  }, [api, tripId, online, isLegacyMode, ticketScopeKey]);

  useEffect(() => {
    if (!api || !tripId || !online || isLegacyMode) return;
    let cancelled = false;

    const load = async () => {
      if (typeof api.listTickets !== "function") {
        if (!cancelled) {
          setTicketsState({
            scopeKey: ticketScopeKey,
            items: [],
            loading: false,
            error: null,
            supported: false,
          });
        }
        return;
      }

      try {
        const response = await api.listTickets(tripId);
        if (cancelled) return;
        setTicketsState({
          scopeKey: ticketScopeKey,
          items: Array.isArray(response?.tickets) ? response.tickets : [],
          loading: false,
          error: null,
          supported: true,
        });
      } catch (err) {
        if (cancelled) return;
        if (isApiError(err) && (err.status === 404 || err.status === 405 || err.status === 501)) {
          setTicketsState({
            scopeKey: ticketScopeKey,
            items: [],
            loading: false,
            error: null,
            supported: false,
          });
        } else if (isApiError(err) && err.status === 403) {
          setTicketsState({
            scopeKey: ticketScopeKey,
            items: [],
            loading: false,
            error: err.message,
            supported: true,
          });
        } else {
          setTicketsState((prev) => ({
            scopeKey: ticketScopeKey,
            items: prev.scopeKey === ticketScopeKey ? prev.items : [],
            loading: false,
            error: isApiError(err) ? err.message : "Could not load your private tickets.",
            supported: true,
          }));
        }
      }
    };

    void load();
    return () => {
      cancelled = true;
    };
  }, [api, tripId, tripRevision, online, isLegacyMode, ticketScopeKey]);

  const todayIso = getTodayIsoDate();
  const stopIndex = useMemo(() => buildStopIndex(daySlots, snapshot), [daySlots, snapshot]);
  const allResolved = useMemo(
    () =>
      resolveBookings(
        displayBookings,
        stopIndex,
        tickets,
        todayIso,
        snapshot?.stays ?? [],
        snapshot?.transports ?? [],
      ),
    [displayBookings, stopIndex, tickets, todayIso, snapshot?.stays, snapshot?.transports],
  );

  // Derive active filter & selected ID smoothly when selectedBookingId prop changes.
  const propTarget = useMemo(
    () => (selectedBookingId ? allResolved.find((entry) => entry.booking.id === selectedBookingId) ?? null : null),
    [selectedBookingId, allResolved],
  );

  const propChanged = selectionState.forPropId !== selectedBookingId;

  const filter: BookingsFilter = useMemo(() => {
    if (
      selectedBookingId &&
      propTarget &&
      (propChanged || !selectionState.filterOverriddenForProp) &&
      !matchesBookingsFilter(propTarget, selectionState.chosenFilter, currentUserId)
    ) {
      return "all";
    }
    return selectionState.chosenFilter;
  }, [
    selectedBookingId,
    propTarget,
    propChanged,
    selectionState.filterOverriddenForProp,
    selectionState.chosenFilter,
    currentUserId,
  ]);

  const effectiveSelectedId = propChanged
    ? (selectedBookingId ?? selectionState.chosenBookingId)
    : selectionState.chosenBookingId;

  const filteredEntries = useMemo(
    () => allResolved.filter((entry) => matchesBookingsFilter(entry, filter, currentUserId)),
    [allResolved, filter, currentUserId],
  );

  const todayEntries = useMemo(
    () => filteredEntries.filter((entry) => entry.bucket === "today"),
    [filteredEntries],
  );
  const upcomingEntries = useMemo(
    () => filteredEntries.filter((entry) => entry.bucket === "upcoming"),
    [filteredEntries],
  );
  const unscheduledEntries = useMemo(
    () => filteredEntries.filter((entry) => entry.bucket === "unscheduled"),
    [filteredEntries],
  );
  const pastEntries = useMemo(
    () => filteredEntries.filter((entry) => entry.bucket === "past"),
    [filteredEntries],
  );

  const hasCurrentOrUnscheduled =
    todayEntries.length > 0 || upcomingEntries.length > 0 || unscheduledEntries.length > 0;
  const forceOpenPastForProp = Boolean(propChanged && propTarget?.bucket === "past");
  const isPastOpen = forceOpenPastForProp
    ? true
    : (selectionState.pastExpanded ?? !hasCurrentOrUnscheduled);

  const activeEntry = useMemo(() => {
    if (filteredEntries.length === 0) return null;
    return (
      filteredEntries.find((entry) => entry.booking.id === effectiveSelectedId) ??
      filteredEntries[0]!
    );
  }, [filteredEntries, effectiveSelectedId]);

  const [ticketClock, setTicketClock] = useState(Date.now);
  const [showTicketChoices, setShowTicketChoices] = useState(false);
  const [expandTicketScope, setExpandTicketScope] = useState<string>();
  const [archiveBookingId, setArchiveBookingId] = useState<string | null>(null);
  const [archiving, setArchiving] = useState(false);
  const [archiveError, setArchiveError] = useState<string | null>(null);
  useEffect(() => {
    const clock = window.setInterval(() => setTicketClock(Date.now()), 15_000);
    return () => window.clearInterval(clock);
  }, []);
  const nextTickets = useMemo(() => {
    if (isLegacyMode || !ticketsSupported || (filter !== "all" && filter !== "mine")) return [];
    return pickRelevantTickets(filteredEntries, currentUserId, ticketClock, tripZone ?? undefined);
  }, [isLegacyMode, ticketsSupported, filter, filteredEntries, currentUserId, ticketClock, tripZone]);
  const nextTicket = nextTickets[0];

  const flashStatus = useCallback((message: string) => {
    setStatusMessage(message);
    window.setTimeout(() => {
      setStatusMessage((prev) => (prev === message ? null : prev));
    }, 3200);
  }, []);

  const handleCopy = async (id: string, value: string) => {
    const ok = await copyTextToClipboard(value);
    if (!ok) return;
    setCopiedId(id);
    window.setTimeout(() => {
      setCopiedId((prev) => (prev === id ? null : prev));
    }, 1800);
  };

  const handleReloadLatest = useCallback(async (): Promise<TripSnapshot | null> => {
    if (!api || !tripId || !online) return null;
    setReloading(true);
    setActionError(null);
    try {
      const latest = onReloadLatest
        ? await onReloadLatest()
        : (await api.getTripSnapshot(tripId)).snapshot;
      if (latest) {
        onSnapshot?.(latest);
        setConflictNotice(null);
        await fetchTickets();
      }
      return latest;
    } catch (err) {
      setActionError(isApiError(err) ? err.message : "Could not reload the latest trip data.");
      return null;
    } finally {
      setReloading(false);
    }
  }, [api, tripId, online, onReloadLatest, onSnapshot, fetchTickets]);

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
      const names = ticket.holderIds.map((id) => getMemberDisplayName(id, membersById, currentUser));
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

  const loadTicketFile = useCallback(
    async (ticket: Ticket, bookingTitle: string, holderLabel: string) => {
      if (!api || !tripId) return;
      if (!online) {
        setActionError("You are offline. Reconnect to open remote ticket files.");
        return;
      }

      const requestId = ++viewerRequestIdRef.current;
      revokeActiveObjectUrl();
      setActionError(null);
      setViewerState({
        scopeKey: ticketScopeKey,
        ticket,
        bookingTitle,
        holderLabel,
        objectUrl: null,
        mediaType: ticket.mediaType ?? null,
        loading: true,
        error: null,
      });

      try {
        const blob = await api.getTicketFile(tripId, ticket.id);
        if (viewerRequestIdRef.current !== requestId) return;
        const objectUrl = URL.createObjectURL(blob);
        activeObjectUrlRef.current = objectUrl;
        const resolvedType =
          blob.type === "application/pdf" ||
          blob.type === "image/jpeg" ||
          blob.type === "image/png"
            ? (blob.type as TicketMediaType)
            : ticket.mediaType ?? null;

        setViewerState({
          scopeKey: ticketScopeKey,
          ticket,
          bookingTitle,
          holderLabel,
          objectUrl,
          mediaType: resolvedType,
          loading: false,
          error: null,
        });
      } catch (err) {
        if (viewerRequestIdRef.current !== requestId) return;
        let message = isApiError(err) ? err.message : "Could not open this ticket file.";
        if (isApiError(err) && err.status === 403) {
          message = "You no longer have permission to open this ticket.";
          void fetchTickets();
        } else if (isApiError(err) && err.status === 404) {
          message = "This ticket was replaced or removed. Refreshing your tickets...";
          void fetchTickets();
        }
        setViewerState((prev) =>
          prev && prev.scopeKey === ticketScopeKey
            ? { ...prev, loading: false, error: message }
            : null,
        );
      }
    },
    [api, tripId, online, ticketScopeKey, revokeActiveObjectUrl, fetchTickets],
  );

  const closeViewer = useCallback(() => {
    viewerRequestIdRef.current += 1;
    revokeActiveObjectUrl();
    setViewerState(null);
  }, [revokeActiveObjectUrl]);

  const handleConfirmDeleteBooking = async () => {
    if (!deletingBooking || !api || !snapshot || deletingBusy) return;
    if (!online) {
      setDeleteBookingError("You are offline. Reconnect before deleting this booking.");
      return;
    }

    const visibleTicketsForBooking = tickets.filter((t) => t.bookingId === deletingBooking.id);
    if (visibleTicketsForBooking.length > 0) {
      setDeleteBookingError(
        `Remove all ${visibleTicketsForBooking.length} attached ${visibleTicketsForBooking.length === 1 ? "ticket" : "tickets"} before deleting this booking.`,
      );
      return;
    }

    setDeletingBusy(true);
    setDeleteBookingError(null);
    try {
      const updated = await api.deleteBooking(
        snapshot.trip.id,
        deletingBooking.id,
        snapshot.trip.revision,
      );
      onSnapshot?.(updated);
      setDeletingBooking(null);
      if (effectiveSelectedId === deletingBooking.id) {
        setSelectionState((prev) => ({
          ...prev,
          forPropId: selectedBookingId,
          chosenBookingId: null,
        }));
      }
      flashStatus(`Deleted "${deletingBooking.title}".`);
      void fetchTickets();
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setDeleteBookingError(
          "This trip changed elsewhere. Close this dialog and reload the latest version before deleting.",
        );
        setConflictNotice("Trip bookings changed elsewhere. Reload to get the latest version.");
      } else {
        setDeleteBookingError(
          isApiError(err) ? err.message : "Could not delete this booking.",
        );
      }
    } finally {
      setDeletingBusy(false);
    }
  };

  const handleConfirmDeleteTicket = async () => {
    if (!deletingTicket || !api || !snapshot || deleteTicketBusy) return;
    if (!online) {
      setDeleteTicketError("You are offline. Reconnect before deleting this ticket.");
      return;
    }

    setDeleteTicketBusy(true);
    setDeleteTicketError(null);
    try {
      const updated = await api.deleteTicket(
        snapshot.trip.id,
        deletingTicket.id,
        snapshot.trip.revision,
      );
      onSnapshot?.(updated);
      setDeletingTicket(null);
      flashStatus(`Deleted ticket "${deletingTicket.label}".`);
      await fetchTickets();
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setDeleteTicketError(
          "This trip changed elsewhere. Reload the latest version before deleting this ticket.",
        );
        setConflictNotice("Trip data changed elsewhere. Reload to get the latest version.");
      } else {
        setDeleteTicketError(
          isApiError(err) ? err.message : "Could not delete this ticket.",
        );
      }
    } finally {
      setDeleteTicketBusy(false);
    }
  };

  const handleSelectBooking = (bookingId: string) => {
    setSelectionState((prev) => ({
      ...prev,
      forPropId: selectedBookingId,
      chosenBookingId: bookingId,
    }));
    if (
      typeof window !== "undefined" &&
      window.matchMedia &&
      !window.matchMedia("(min-width: 920px)").matches
    ) {
      detailCardRef.current?.scrollIntoView?.({ behavior: "smooth", block: "nearest" });
    }
  };

  const handleSelectFilter = (nextFilter: BookingsFilter) => {
    setSelectionState((prev) => ({
      ...prev,
      forPropId: selectedBookingId,
      chosenFilter: nextFilter,
      filterOverriddenForProp: true,
    }));
  };

  const handleViewLinkedStop = (stop: ItineraryStop) => {
    if (onViewStop) {
      onViewStop(stop);
      return;
    }
    if (coordinates(stop.location) || coordinates(stop.arrivalLocation)) {
      onShowOnMap(stop);
      return;
    }
    if (effectiveCanEditStops) {
      onEditStop(stop);
    }
  };

  const renderBookingRow = (entry: ResolvedBooking) => {
    const isSelected = activeEntry?.booking.id === entry.booking.id;
    const summaryLine = formatBookingSummaryLine(entry, tripZone);
    const secondaryLine = formatBookingSecondaryLine(entry);
    return (
      <li
        key={entry.booking.id}
        className={`bookings-row-item${isSelected ? " bookings-row-item--selected" : ""}`}
      >
        <button
          type="button"
          className={`booking-row-btn${isSelected ? " booking-row-btn--selected" : ""}`}
          aria-pressed={isSelected}
          onClick={() => handleSelectBooking(entry.booking.id)}
        >
          <span className="booking-row-icon" aria-hidden="true">
            <BookingCategoryIcon category={entry.booking.category} size={20} />
          </span>
          <span className="booking-row-body">
            <span className="booking-row-title-line">
              <span className="booking-row-title">{entry.booking.title}</span>
              {entry.discrepancies.length > 0 && (
                <span className="booking-row-badge">Time differs</span>
              )}
            </span>
            <span className="booking-row-subtitle tabular">{summaryLine}</span>
            {secondaryLine && <span className="booking-row-meta tabular">{secondaryLine}</span>}
          </span>
          <ChevronRightIcon size={18} className="booking-row-chevron" />
        </button>
      </li>
    );
  };

  const activeBooking = activeEntry?.booking ?? null;
  const activeSafeUrl = sanitizeHttpUrl(activeBooking?.url);
  const activeAddress = activeEntry ? getBookingAddressSummary(activeEntry) : null;
  const activeSchedule = activeEntry ? formatBookingDetailSchedule(activeEntry, tripZone) : null;
  const bookingTickets = (activeEntry?.tickets ?? []).filter((ticket) => canOpenTicket(ticket, currentUserId));
  const shortcutStop = activeEntry?.booking.id === selectedBookingId && selectedStopId
    ? stopIndex.get(selectedStopId)?.stop : undefined;
  const shortcutScope = shortcutStop ? `${activeEntry?.booking.id}:${shortcutStop.id}` : undefined;
  const showShortcutTickets = Boolean(shortcutStop && shortcutScope !== expandTicketScope);
  const activeVisibleTickets = showShortcutTickets && activeEntry
    ? pickRelevantTickets([activeEntry], currentUserId, ticketClock, tripZone ?? undefined, shortcutStop?.id).map(({ ticket }) => ticket)
    : bookingTickets;

  const nextTicketHolderInfo = nextTicket ? describeHolders(nextTicket.ticket) : null;
  const nextTicketSafeUrl = nextTicket ? sanitizeHttpUrl(nextTicket.ticket.url) : null;
  const nextTicketIsFile = Boolean(nextTicket?.ticket.mediaType);

  const singleLinkedStop =
    activeEntry && activeEntry.linkedStops.length === 1 ? activeEntry.linkedStops[0]! : null;
  const singleLinkedHasCoords = Boolean(
    singleLinkedStop &&
      (coordinates(singleLinkedStop.stop.location) ||
        coordinates(singleLinkedStop.stop.arrivalLocation)),
  );

  const emptyStateCopy = useMemo(() => {
    if (filter === "mine") {
      return "No tickets are assigned to you yet. Upload a ticket and assign yourself as a holder, or ask a trip editor to share yours.";
    }
    if (filter === "transport") {
      return "No flight or transit reservations yet. Add a booking here or add a transport stop to the itinerary.";
    }
    if (filter === "stays") {
      return "No hotel or lodging bookings yet.";
    }
    if (filter === "activities") {
      return "No activity or dining bookings yet.";
    }
    if (isLegacyMode) {
      return "Add confirmation codes, ticket links, or reservation numbers to any stop to see them collected here for quick access.";
    }
    return "File flight confirmations, hotel reservations, and admission tickets here before or after placing them on your itinerary.";
  }, [filter, isLegacyMode]);

  return (
    <div className="container trip-tab-page bookings-page" aria-label="Tickets view">
      <div className="bookings-header">
        <div className="bookings-header-copy">
          <h2 className="bookings-page-title">Tickets</h2>
          <p className="meta-text tabular">
            {allResolved.length} {allResolved.length === 1 ? "ticket" : "tickets"}
            {tickets.length > 0
              ? ` · ${tickets.length} ${tickets.length === 1 ? "file" : "files"}`
              : ""}
          </p>
        </div>

        <div className="bookings-header-actions">
          {effectiveCanEditStops && onAddStay && (
            <button
              type="button"
              className="bookings-secondary-pill-btn"
              onClick={() => onAddStay(defaultAddDayDate)}
              disabled={!online}
            >
              <BedIcon size={16} />
              <span>Add stay</span>
            </button>
          )}
          {effectiveCanEditStops && onAddTransport && (
            <button
              type="button"
              className="bookings-secondary-pill-btn"
              onClick={() => onAddTransport(defaultAddDayDate)}
              disabled={!online}
            >
              <PlaneIcon size={16} />
              <span>Add transportation</span>
            </button>
          )}
          {canManageBookings && ticketsSupported && (
            <button
              type="button"
              className="bookings-secondary-pill-btn"
              onClick={() => setTicketEditor({ mode: "create" })}
              disabled={!online}
            >
              <TicketIcon size={16} />
              <span>Upload ticket</span>
            </button>
          )}
          {canManageBookings && (
            <button
              type="button"
              className="bookings-add-btn"
              onClick={() =>
                setBookingEditor({
                  mode: "create",
                  defaultCategory: getDefaultCategoryForFilter(filter),
                })
              }
              disabled={!online}
            >
              <PlusIcon size={17} />
              <span>Add ticket</span>
            </button>
          )}
        </div>
      </div>

      <div className="bookings-filter-bar">
        <div className="bookings-filter-pills" role="group" aria-label="Filter tickets">
          {FILTER_OPTIONS.map((option) => {
            const active = filter === option.id;
            return (
              <button
                key={option.id}
                type="button"
                className={`bookings-filter-pill${active ? " bookings-filter-pill--active" : ""}`}
                aria-pressed={active}
                onClick={() => handleSelectFilter(option.id)}
              >
                {option.label}
              </button>
            );
          })}
        </div>
      </div>

      {(!online || statusMessage || actionError || conflictNotice || ticketsError || isLegacyMode) && (
        <div className="bookings-banners">
          {!online && (
            <div className="bookings-notice" role="status">
              <span className="bookings-notice-lead">
                <WifiOffIcon size={17} />
                <span>
                  You are offline. Saved booking references stay available to copy, while editing
                  bookings and opening remote ticket files require a connection.
                </span>
              </span>
            </div>
          )}

          {isLegacyMode && snapshot && (
            <div className="bookings-notice" role="status">
              <span className="bookings-notice-lead">
                <TicketIcon size={17} />
                <span>
                  Showing booking references from itinerary stops (legacy server compatibility
                  mode).
                </span>
              </span>
            </div>
          )}

          {conflictNotice && (
            <div className="bookings-notice bookings-notice--error" role="alert">
              <span className="bookings-notice-lead">
                <AlertIcon size={17} />
                <span>{conflictNotice}</span>
              </span>
              {api && tripId && (
                <button
                  type="button"
                  className="btn btn-secondary btn-compact"
                  onClick={() => void handleReloadLatest()}
                  disabled={reloading || !online}
                >
                  <RefreshIcon size={15} />
                  <span>{reloading ? "Reloading..." : "Reload latest"}</span>
                </button>
              )}
            </div>
          )}

          {actionError && (
            <div className="bookings-notice bookings-notice--error" role="alert">
              <span className="bookings-notice-lead">
                <AlertIcon size={17} />
                <span>{actionError}</span>
              </span>
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => setActionError(null)}
              >
                Dismiss
              </button>
            </div>
          )}

          {ticketsError && (
            <div className="bookings-notice bookings-notice--error" role="alert">
              <span className="bookings-notice-lead">
                <AlertIcon size={17} />
                <span>{ticketsError}</span>
              </span>
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => void fetchTickets()}
                disabled={ticketsLoading || !online}
              >
                <RefreshIcon size={15} />
                <span>Retry</span>
              </button>
            </div>
          )}

          {statusMessage && (
            <div className="bookings-notice" role="status" aria-live="polite">
              <span className="bookings-notice-lead">
                <CheckIcon size={17} />
                <span>{statusMessage}</span>
              </span>
            </div>
          )}
        </div>
      )}

      {filteredEntries.length === 0 ? (
        <div className="empty-journal-card">
          <TicketIcon size={36} />
          <h3 className="empty-journal-title">
            {allResolved.length === 0 ? "No bookings yet" : "No matching bookings"}
          </h3>
          <p className="empty-journal-copy">{emptyStateCopy}</p>
          <div className="bookings-empty-actions">
            {filter !== "all" && allResolved.length > 0 && (
              <button
                type="button"
                className="btn btn-secondary"
                onClick={() => handleSelectFilter("all")}
              >
                Show all bookings
              </button>
            )}
            {filter === "transport" && effectiveCanEditStops && onAddTransport && (
              <button
                type="button"
                className="btn btn-secondary"
                onClick={() => onAddTransport(defaultAddDayDate)}
                disabled={!online}
              >
                <PlaneIcon size={17} />
                <span>Add transport</span>
              </button>
            )}
            {canManageBookings && (
              <button
                type="button"
                className="btn btn-primary"
                onClick={() =>
                  setBookingEditor({
                    mode: "create",
                    defaultCategory: getDefaultCategoryForFilter(filter),
                  })
                }
                disabled={!online}
              >
                <PlusIcon size={17} />
                <span>Add booking</span>
              </button>
            )}
            {canManageBookings && ticketsSupported && (
              <button
                type="button"
                className="btn btn-secondary"
                onClick={() => setTicketEditor({ mode: "create" })}
                disabled={!online}
              >
                <TicketIcon size={17} />
                <span>Add ticket</span>
              </button>
            )}
          </div>
        </div>
      ) : (
        <div className="bookings-split">
          <div className="bookings-list-column">
            {nextTicket && nextTicketHolderInfo && (
              <section className="next-ticket-card" aria-label="My next ticket">
                <div className="next-ticket-top">
                  <span className="next-ticket-eyebrow">
                    <TicketIcon size={16} />
                    <span>My next ticket</span>
                  </span>
                  <span className="next-ticket-status">
                    {nextTickets.length > 1 ? `${nextTickets.length} matching tickets` : !online
                      ? "Offline - reconnect to open"
                      : nextTicketIsFile
                        ? `${formatTicketMediaLabel(nextTicket.ticket)}${formatFileSize(nextTicket.ticket.sizeBytes) ? ` · ${formatFileSize(nextTicket.ticket.sizeBytes)}` : ""}`
                        : "Issuer link"}
                  </span>
                </div>
                <div className="next-ticket-main">
                  <h3 className="next-ticket-title">{nextTicket.resolved.booking.title}</h3>
                  <p className="next-ticket-meta tabular">
                    {nextTicket.stop
                      ? `${nextTicket.stop.title} · ${formatLocalDateLong(nextTicket.stop.dayDate)}`
                      : formatBookingSummaryLine(nextTicket.resolved, tripZone)}
                    {nextTickets.length === 1 && nextTicketHolderInfo.primaryName !== nextTicket.ticket.label &&
                      ` · ${nextTicket.ticket.label}`}
                  </p>
                </div>
                <hr className="next-ticket-divider" />
                <div className="next-ticket-footer">
                  <span className="next-ticket-holder">{nextTicketHolderInfo.primaryName}</span>
                  <div className="next-ticket-actions">
                    <button
                      type="button"
                      className="next-ticket-details-btn"
                      onClick={() => handleSelectBooking(nextTicket.resolved.booking.id)}
                    >
                      Details
                    </button>
                    {nextTickets.length > 1 ? (
                      <button type="button" className="next-ticket-open-btn" onClick={() => setShowTicketChoices(true)}>
                        Choose ticket
                      </button>
                    ) : nextTicketIsFile ? (
                      <button
                        type="button"
                        className="next-ticket-open-btn"
                        disabled={!online}
                        onClick={() =>
                          void loadTicketFile(
                            nextTicket.ticket,
                            nextTicket.resolved.booking.title,
                            nextTicketHolderInfo.primaryName,
                          )
                        }
                      >
                        <TicketIcon size={16} />
                        <span>Open my ticket</span>
                      </button>
                    ) : nextTicketSafeUrl ? (
                      <a
                        href={nextTicketSafeUrl}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="next-ticket-open-btn"
                      >
                        <ExternalLinkIcon size={15} />
                        <span>Open in issuer app</span>
                      </a>
                    ) : null}
                  </div>
                </div>
              </section>
            )}

            {(todayEntries.length > 0 || upcomingEntries.length > 0) && (
              <section className="bookings-section" aria-label="Upcoming bookings">
                <h3 className="bookings-section-heading">Upcoming</h3>

                {todayEntries.length > 0 && (
                  <div className="bookings-subgroup">
                    <p className="bookings-subgroup-label">
                      {formatTodayGroupHeading(todayIso)}
                    </p>
                    <ul className="bookings-rows">{todayEntries.map(renderBookingRow)}</ul>
                  </div>
                )}

                {upcomingEntries.length > 0 && (
                  <div className="bookings-subgroup">
                    {todayEntries.length > 0 && (
                      <p className="bookings-subgroup-label">Stays &amp; onward travel</p>
                    )}
                    <ul className="bookings-rows">{upcomingEntries.map(renderBookingRow)}</ul>
                  </div>
                )}
              </section>
            )}

            {unscheduledEntries.length > 0 && (
              <section className="bookings-section" aria-label="Unscheduled bookings">
                <h3 className="bookings-section-heading">Unscheduled</h3>
                <ul className="bookings-rows">{unscheduledEntries.map(renderBookingRow)}</ul>
              </section>
            )}

            {pastEntries.length > 0 && (
              <details
                className="bookings-past-details"
                open={isPastOpen}
                onToggle={(event) => {
                  const isOpen = (event.currentTarget as HTMLDetailsElement).open;
                  setSelectionState((prev) => ({
                    ...prev,
                    forPropId: selectedBookingId,
                    pastExpanded: isOpen,
                  }));
                }}
              >
                <summary className="bookings-past-summary">
                  <span>Past ({pastEntries.length})</span>
                  <span className="bookings-past-chevron" aria-hidden="true">
                    <ChevronDownIcon size={18} />
                  </span>
                </summary>
                <ul className="bookings-rows">{pastEntries.map(renderBookingRow)}</ul>
              </details>
            )}
          </div>

          {activeEntry && activeBooking && (
            <aside
              ref={detailCardRef}
              className="booking-detail-card"
              aria-label={`Booking details for ${activeBooking.title}`}
            >
              <div className="booking-detail-top">
                <div className="booking-detail-badges">
                  <span className={`pill pill--category pill--${activeBooking.category}`}>
                    <BookingCategoryIcon category={activeBooking.category} size={14} />
                    <span>{BOOKING_CATEGORY_LABELS[activeBooking.category]}</span>
                  </span>
                  {activeBooking.isLegacy && <span className="pill">Stop reference</span>}
                </div>

                {canManageBookings && activeBooking.sourceBooking && (
                  <details className="booking-overflow-menu" ref={bookingMenuRef}>
                    <summary
                      role="button"
                      aria-label={`More actions for ${activeBooking.title}`}
                      title="Booking actions"
                    >
                      <MoreIcon size={18} />
                    </summary>
                    <div
                      className="booking-overflow-popover"
                      role="group"
                      aria-label={`Actions for ${activeBooking.title}`}
                    >
                      <button
                        type="button"
                        className="booking-overflow-item"
                        disabled={!online}
                        onClick={() => {
                          bookingMenuRef.current?.removeAttribute("open");
                          setBookingEditor({
                            mode: "edit",
                            booking: activeBooking.sourceBooking!,
                          });
                        }}
                      >
                        <EditIcon size={15} />
                        <span>Edit booking</span>
                      </button>
                      {ticketsSupported && (
                        <button
                          type="button"
                          className="booking-overflow-item"
                          disabled={!online}
                          onClick={() => {
                            bookingMenuRef.current?.removeAttribute("open");
                            setTicketEditor({
                              mode: "create",
                              bookingId: activeBooking.id,
                            });
                          }}
                        >
                          <TicketIcon size={15} />
                          <span>Add ticket</span>
                        </button>
                      )}
                      <hr className="booking-overflow-divider" />
                      <button
                        type="button"
                        className="booking-overflow-item booking-overflow-item--danger"
                        disabled={!online}
                        onClick={() => {
                          bookingMenuRef.current?.removeAttribute("open");
                          setDeleteBookingError(null);
                          setDeletingBooking(activeBooking.sourceBooking!);
                        }}
                      >
                        <TrashIcon size={15} />
                        <span>Delete booking</span>
                      </button>
                    </div>
                  </details>
                )}
              </div>

              <div className="booking-detail-header">
                <h3 className="booking-detail-title">{activeBooking.title}</h3>
                {activeSchedule && (
                  <p className="booking-detail-schedule tabular">{activeSchedule}</p>
                )}
                {activeAddress && <p className="booking-detail-address">{activeAddress}</p>}
              </div>

              {activeEntry.discrepancies.length > 0 && (
                <div className="booking-detail-discrepancy" role="alert">
                  <span className="booking-detail-discrepancy-title">
                    <AlertIcon size={16} />
                    <span>Confirmed time differs from itinerary plan</span>
                  </span>
                  <ul className="booking-detail-discrepancy-list tabular">
                    {activeEntry.discrepancies.map((item) => (
                      <li key={item.stop.id}>
                        <strong>{item.stop.title}</strong>: Booked {item.bookedText} - Planned{" "}
                        {item.plannedText}
                      </li>
                    ))}
                  </ul>
                </div>
              )}

              {singleLinkedStop && (
                <div className="booking-linked-stops">
                  <button
                    type="button"
                    className="booking-itinerary-btn"
                    onClick={() => handleViewLinkedStop(singleLinkedStop.stop)}
                  >
                    <ListIcon size={16} />
                    <span>View in itinerary</span>
                  </button>
                  {(effectiveCanEditStops || singleLinkedHasCoords) && (
                    <div className="booking-ref-actions">
                      {effectiveCanEditStops && (
                        <button
                          type="button"
                          className="booking-pill-action"
                          onClick={() => onEditStop(singleLinkedStop.stop)}
                        >
                          <EditIcon size={14} />
                          <span>Edit stop</span>
                        </button>
                      )}
                      {singleLinkedHasCoords && (
                        <button
                          type="button"
                          className="booking-pill-action"
                          onClick={() => onShowOnMap(singleLinkedStop.stop)}
                        >
                          <MapPinIcon size={14} />
                          <span>Show on map</span>
                        </button>
                      )}
                    </div>
                  )}
                </div>
              )}

              {activeEntry.linkedStops.length > 1 && (
                <div className="booking-linked-stops">
                  <span className="booking-ref-label">
                    Linked itinerary stops ({activeEntry.linkedStops.length})
                  </span>
                  <ul className="booking-linked-stop-list">
                    {activeEntry.linkedStops.map(({ stop, dayNumber }) => {
                      const schedule = formatStopSchedule(
                        stop.dayDate,
                        stop.start,
                        stop.end,
                        tripZone,
                      );
                      const timeText = [schedule.startText, schedule.endText]
                        .filter(Boolean)
                        .join(" - ");
                      const hasCoords = Boolean(
                        coordinates(stop.location) || coordinates(stop.arrivalLocation),
                      );
                      return (
                        <li key={stop.id} className="booking-linked-stop-row">
                          <div className="booking-linked-stop-info">
                            <span className="booking-linked-stop-title">{stop.title}</span>
                            <span className="booking-linked-stop-meta tabular">
                              {dayNumber ? `Day ${dayNumber} · ` : ""}
                              {formatLocalDateLong(stop.dayDate)}
                              {timeText ? ` · ${timeText}` : ""}
                            </span>
                          </div>
                          <div className="booking-linked-stop-actions">
                            <button
                              type="button"
                              className="booking-pill-action"
                              onClick={() => handleViewLinkedStop(stop)}
                            >
                              <ListIcon size={14} />
                              <span>View</span>
                            </button>
                            {hasCoords && (
                              <button
                                type="button"
                                className="booking-pill-action"
                                onClick={() => onShowOnMap(stop)}
                                aria-label={`Show ${stop.title} on map`}
                              >
                                <MapPinIcon size={14} />
                              </button>
                            )}
                          </div>
                        </li>
                      );
                    })}
                  </ul>
                </div>
              )}

              {activeEntry.linkedStays.length > 0 && (
                <div className="booking-linked-stops">
                  <span className="booking-ref-label">
                    Linked stays ({activeEntry.linkedStays.length})
                  </span>
                  <ul className="booking-linked-stop-list">
                    {activeEntry.linkedStays.map((stay) => (
                      <li key={stay.id} className="booking-linked-stop-row">
                        <div className="booking-linked-stop-info">
                          <span className="booking-linked-stop-title">{stay.title}</span>
                          <span className="booking-linked-stop-meta tabular">
                            {[stay.checkInDate, stay.checkOutDate].filter(Boolean).join(" - ") ||
                              "Date not set"}
                            {stay.tentative ? " · Tentative" : ""}
                          </span>
                        </div>
                        {onEditStay && effectiveCanEditStops && (
                          <button
                            type="button"
                            className="booking-pill-action"
                            onClick={() => onEditStay(stay)}
                          >
                            <EditIcon size={14} />
                            <span>Edit stay</span>
                          </button>
                        )}
                      </li>
                    ))}
                  </ul>
                </div>
              )}

              {activeEntry.linkedTransports.length > 0 && (
                <div className="booking-linked-stops">
                  <span className="booking-ref-label">
                    Linked transportation ({activeEntry.linkedTransports.length})
                  </span>
                  <ul className="booking-linked-stop-list">
                    {activeEntry.linkedTransports.map((transport) => (
                      <li key={transport.id} className="booking-linked-stop-row">
                        <div className="booking-linked-stop-info">
                          <span className="booking-linked-stop-title">{transport.title}</span>
                          <span className="booking-linked-stop-meta tabular">
                            {transport.segments.length}{" "}
                            {transport.segments.length === 1 ? "segment" : "segments"}
                            {!transport.showOnItinerary ? " · Hidden from itinerary" : ""}
                          </span>
                        </div>
                        {onEditTransport && effectiveCanEditStops && (
                          <button
                            type="button"
                            className="booking-pill-action"
                            onClick={() => onEditTransport(transport)}
                          >
                            <EditIcon size={14} />
                            <span>Edit</span>
                          </button>
                        )}
                      </li>
                    ))}
                  </ul>
                </div>
              )}

              {activeEntry.linkedStops.length === 0 &&
                activeEntry.linkedStays.length === 0 &&
                activeEntry.linkedTransports.length === 0 &&
                !activeBooking.isLegacy && (
                <div className="booking-linked-stops">
                  <p className="field-hint">Not linked to an itinerary item yet.</p>
                  {canManageBookings && activeBooking.sourceBooking && (
                    <button
                      type="button"
                      className="booking-pill-action"
                      disabled={!online}
                      onClick={() =>
                        setBookingEditor({
                          mode: "edit",
                          booking: activeBooking.sourceBooking!,
                        })
                      }
                    >
                      <ListIcon size={14} />
                      <span>Link to itinerary</span>
                    </button>
                  )}
                </div>
              )}

              {(activeBooking.referenceCode ||
                activeBooking.provider ||
                activeSafeUrl ||
                activeBooking.notes) && (
                <>
                  <hr className="booking-detail-divider" />
                  <div className="booking-ref-section">
                    <div className="booking-ref-row">
                      <div className="booking-ref-copy-group">
                        <span className="booking-ref-label">Booking reference</span>
                        {activeBooking.provider && (
                          <span className="booking-provider">{activeBooking.provider}</span>
                        )}
                        {activeBooking.referenceCode ? (
                          <code className="booking-ref-code tabular">
                            {activeBooking.referenceCode}
                          </code>
                        ) : (
                          <span className="meta-text">No reference code</span>
                        )}
                      </div>

                      <div className="booking-ref-actions">
                        {activeBooking.referenceCode && (
                          <button
                            type="button"
                            className="booking-pill-action"
                            onClick={() =>
                              void handleCopy(activeBooking.id, activeBooking.referenceCode!)
                            }
                            aria-label={`Copy booking reference ${activeBooking.referenceCode}`}
                          >
                            {copiedId === activeBooking.id ? (
                              <>
                                <CheckIcon size={15} />
                                <span>Copied</span>
                              </>
                            ) : (
                              <>
                                <CopyIcon size={15} />
                                <span>Copy</span>
                              </>
                            )}
                          </button>
                        )}
                        {activeSafeUrl && (
                          <a
                            href={activeSafeUrl}
                            target="_blank"
                            rel="noopener noreferrer"
                            className="booking-pill-action"
                            aria-label={`Open booking link for ${activeBooking.provider || activeBooking.referenceCode || activeBooking.title}`}
                          >
                            <ExternalLinkIcon size={15} />
                            <span>Open URL</span>
                          </a>
                        )}
                      </div>
                    </div>

                    {activeBooking.notes && (
                      <div className="booking-notes-block">
                        <span className="booking-ref-label">Notes (shared with trip)</span>
                        <p className="booking-notes-text">{activeBooking.notes}</p>
                      </div>
                    )}
                  </div>
                </>
              )}

              {!activeBooking.isLegacy && (
                <>
                  <hr className="booking-detail-divider" />
                  <section className="booking-tickets-section" aria-label="Tickets">
                    <div className="booking-tickets-header">
                      <h4 className="booking-tickets-heading">{showShortcutTickets ? `Tickets for ${shortcutStop?.title}` : "Tickets"}</h4>
                      {showShortcutTickets && bookingTickets.length > activeVisibleTickets.length && (
                        <button type="button" className="booking-pill-action" onClick={() => setExpandTicketScope(shortcutScope)}>Show all booking tickets</button>
                      )}
                      {tripRole === "owner" && ticketsSupported && activeBooking.sourceBooking && (
                        <button type="button" className="booking-pill-action" disabled={!online}
                          onClick={() => { setArchiveError(null); setArchiveBookingId(activeBooking.id); }}>
                          Delete unavailable uploads
                        </button>
                      )}
                      {canManageBookings && ticketsSupported && (
                        <button
                          type="button"
                          className="booking-pill-action"
                          disabled={!online}
                          onClick={() =>
                            setTicketEditor({ mode: "create", bookingId: activeBooking.id })
                          }
                        >
                          <PlusIcon size={15} />
                          <span>Add ticket</span>
                        </button>
                      )}
                    </div>

                    {!ticketsSupported ? (
                      <p className="tickets-empty-copy">
                        Ticket uploads are not enabled on this server version. Booking references
                        and links above remain available.
                      </p>
                    ) : ticketsLoading && activeVisibleTickets.length === 0 ? (
                      <p className="tickets-empty-copy">Loading tickets...</p>
                    ) : showShortcutTickets && activeVisibleTickets.length === 0 ? (
                      <p className="tickets-empty-copy">No current ticket matches this stop.</p>
                    ) : activeVisibleTickets.length === 0 ? (
                      <p className="tickets-empty-copy">
                        No tickets visible to your account for this booking yet. A booking reference
                        is not a boarding pass - upload an original PDF, JPEG, or PNG or add an
                        issuer link.
                      </p>
                    ) : (
                      <ul className="ticket-list">
                        {activeVisibleTickets.map((ticket) => {
                          const holderInfo = describeHolders(ticket);
                          const sharingLabel = describeSharing(ticket);
                          const mediaLabel = formatTicketMediaLabel(ticket);
                          const sizeText = formatFileSize(ticket.sizeBytes);
                          const safeTicketUrl = sanitizeHttpUrl(ticket.url);
                          const isFileTicket = Boolean(ticket.mediaType);
                          const isUploader = Boolean(
                              currentUserId &&
                              ticket.uploaderId === currentUserId,
                          );
                          const forMe = isTicketForUser(ticket, currentUserId);

                          return (
                            <li key={ticket.id} className="ticket-row">
                              <div className="ticket-row-lead">
                                <span className="ticket-avatar" aria-hidden="true">
                                  {holderInfo.avatarText}
                                </span>
                                <div className="ticket-row-copy">
                                  <span className="ticket-holder-line">
                                    <span className="ticket-holder-name">
                                      {holderInfo.primaryName}
                                    </span>
                                    {forMe && (
                                      <span className="booking-row-badge">Mine</span>
                                    )}
                                  </span>
                                  <span className="ticket-meta-line tabular">
                                    {ticket.holderIds.length > 0 ? `${ticket.label} · ` : ""}
                                    {mediaLabel}
                                    {ticket.stopId && ` · ${stopIndex.get(ticket.stopId)?.stop.title ?? "Unlinked segment"}`}
                                    {sizeText ? ` · ${sizeText}` : ""}
                                  </span>
                                  <span className="ticket-access-line">
                                    <LockIcon size={12} />
                                    <span>{sharingLabel}</span>
                                  </span>
                                </div>
                              </div>

                              <div className="ticket-row-actions">
                                {isFileTicket ? (
                                  <button
                                    type="button"
                                    className="booking-pill-action"
                                    disabled={!online}
                                    onClick={() =>
                                      void loadTicketFile(
                                        ticket,
                                        activeBooking.title,
                                        holderInfo.primaryName,
                                      )
                                    }
                                    aria-label={`Open ${ticket.label} for ${holderInfo.primaryName}`}
                                  >
                                    <TicketIcon size={15} />
                                    <span>Open</span>
                                  </button>
                                ) : safeTicketUrl ? (
                                  <a
                                    href={safeTicketUrl}
                                    target="_blank"
                                    rel="noopener noreferrer"
                                    className="booking-pill-action"
                                    aria-label={`Open ${ticket.label} in issuer app`}
                                  >
                                    <ExternalLinkIcon size={15} />
                                    <span>Open link</span>
                                  </a>
                                ) : null}

                                {isUploader && (
                                  <details className="booking-overflow-menu">
                                    <summary
                                      role="button"
                                      aria-label={`More actions for ticket ${ticket.label}`}
                                      title="Ticket actions"
                                    >
                                      <MoreIcon size={17} />
                                    </summary>
                                    <div
                                      className="booking-overflow-popover"
                                      role="group"
                                      aria-label={`Actions for ticket ${ticket.label}`}
                                    >
                                      {canManageBookings && <button
                                        type="button"
                                        className="booking-overflow-item"
                                        disabled={!online}
                                        onClick={(event) => {
                                          event.currentTarget.closest("details")?.removeAttribute("open");
                                          setTicketEditor({ mode: "edit", ticket });
                                        }}
                                      >
                                        <EditIcon size={15} />
                                        <span>Edit sharing or replace</span>
                                      </button>}
                                      <hr className="booking-overflow-divider" />
                                      <button
                                        type="button"
                                        className="booking-overflow-item booking-overflow-item--danger"
                                        disabled={!online}
                                        onClick={(event) => {
                                          event.currentTarget.closest("details")?.removeAttribute("open");
                                          setDeleteTicketError(null);
                                          setDeletingTicket(ticket);
                                        }}
                                      >
                                        <TrashIcon size={15} />
                                        <span>Delete ticket</span>
                                      </button>
                                    </div>
                                  </details>
                                )}
                              </div>
                            </li>
                          );
                        })}
                      </ul>
                    )}

                    {ticketsSupported && (
                      <p className="tickets-access-footnote">
                        {activeVisibleTickets.length > 0
                          ? "Each traveler can only open tickets shared with them. Only the uploader can replace or delete a ticket."
                          : "Tickets are private to their uploader and selected recipients."}
                      </p>
                    )}
                  </section>
                </>
              )}
            </aside>
          )}
        </div>
      )}

      {((snapshot?.stays?.length ?? 0) > 0 || (snapshot?.transports?.length ?? 0) > 0) && (
        <section className="bookings-section" aria-label="Trip stays and transportation">
          <h3 className="bookings-section-heading">Stays &amp; transportation</h3>
          <ul className="bookings-rows">
            {(snapshot?.stays ?? []).map((stay) => (
              <li key={`stay-card:${stay.id}`} className="bookings-row-item">
                <button
                  type="button"
                  className="booking-row-btn"
                  onClick={() => onEditStay?.(stay)}
                  disabled={!onEditStay}
                >
                  <span className="booking-row-icon" aria-hidden="true">
                    <BedIcon size={18} />
                  </span>
                  <span className="booking-row-body">
                    <span className="booking-row-title-line">
                      <span className="booking-row-title">{stay.title}</span>
                      {stay.tentative && <span className="booking-row-badge">Tentative</span>}
                      {stay.needsReview && <span className="booking-row-badge">Needs review</span>}
                    </span>
                    <span className="booking-row-subtitle tabular">
                      {[stay.checkInDate, stay.checkOutDate].filter(Boolean).join(" - ") ||
                        "Dates not set"}
                    </span>
                    {stay.location?.address && (
                      <span className="booking-row-meta">{stay.location.address}</span>
                    )}
                  </span>
                  <ChevronRightIcon size={18} className="booking-row-chevron" />
                </button>
              </li>
            ))}
            {(snapshot?.transports ?? []).map((transport) => (
              <li key={`transport-card:${transport.id}`} className="bookings-row-item">
                <button
                  type="button"
                  className="booking-row-btn"
                  onClick={() => onEditTransport?.(transport)}
                  disabled={!onEditTransport}
                >
                  <span className="booking-row-icon" aria-hidden="true">
                    <PlaneIcon size={18} />
                  </span>
                  <span className="booking-row-body">
                    <span className="booking-row-title-line">
                      <span className="booking-row-title">{transport.title}</span>
                      {!transport.showOnItinerary && (
                        <span className="booking-row-badge">Hidden from itinerary</span>
                      )}
                    </span>
                    <span className="booking-row-subtitle tabular">
                      {transport.segments.length}{" "}
                      {transport.segments.length === 1 ? "segment" : "segments"}
                      {transport.segments[0]?.departureDate
                        ? ` · ${transport.segments[0].departureDate}`
                        : ""}
                    </span>
                  </span>
                  <ChevronRightIcon size={18} className="booking-row-chevron" />
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}

      <span className="sr-only" role="status" aria-live="polite">
        {copiedId ? "Copied booking reference to clipboard." : ""}
      </span>

      {bookingEditor && api && snapshot && (
        <BookingFormModal
          mode={bookingEditor.mode}
          api={api}
          snapshot={snapshot}
          daySlots={daySlots}
          initialBooking={bookingEditor.mode === "edit" ? bookingEditor.booking : undefined}
          defaultCategory={bookingEditor.mode === "create" ? bookingEditor.defaultCategory : undefined}
          online={online}
          onClose={() => setBookingEditor(null)}
          onReloadedSnapshot={(latest) => {
            onSnapshot?.(latest);
            void fetchTickets();
          }}
          onSaved={(updated, savedId) => {
            onSnapshot?.(updated);
            if (savedId) {
              setSelectionState((prev) => ({
                ...prev,
                forPropId: selectedBookingId,
                chosenBookingId: savedId,
              }));
            }
            flashStatus(
              bookingEditor.mode === "edit" ? "Booking updated." : "Booking added.",
            );
            void fetchTickets();
          }}
          onReloadLatest={onReloadLatest}
        />
      )}

      {ticketEditor && api && snapshot && (
        <TicketFormModal
          mode={ticketEditor.mode}
          api={api}
          snapshot={snapshot}
          daySlots={daySlots}
          members={members}
          currentUser={currentUser}
          online={online}
          initialBookingId={ticketEditor.mode === "create" ? ticketEditor.bookingId : undefined}
          initialTicket={ticketEditor.mode === "edit" ? ticketEditor.ticket : undefined}
          onClose={() => setTicketEditor(null)}
          onIntermediateSnapshot={(updated) => {
            onSnapshot?.(updated);
          }}
          onSaved={(updated, bookingId) => {
            onSnapshot?.(updated);
            setSelectionState((prev) => ({
              ...prev,
              forPropId: selectedBookingId,
              chosenBookingId: bookingId,
            }));
            flashStatus(
              ticketEditor.mode === "edit" ? "Ticket updated." : "Ticket added.",
            );
            void fetchTickets();
          }}
          onReloadLatest={onReloadLatest}
        />
      )}

      {viewer && (
        <TicketViewerModal
          ticket={viewer.ticket}
          bookingTitle={viewer.bookingTitle}
          holderLabel={viewer.holderLabel}
          objectUrl={viewer.objectUrl}
          mediaType={viewer.mediaType}
          loading={viewer.loading}
          error={viewer.error}
          onRetry={() =>
            void loadTicketFile(viewer.ticket, viewer.bookingTitle, viewer.holderLabel)
          }
          onClose={closeViewer}
        />
      )}

      {showTicketChoices && nextTickets.length > 1 && (
        <Modal title="Choose ticket" onClose={() => setShowTicketChoices(false)}>
          <ul className="ticket-list">
            {nextTickets.map(({ ticket, resolved, stop }) => {
              const holder = describeHolders(ticket).primaryName;
              const url = sanitizeHttpUrl(ticket.url);
              const sourceLabel = url
                ? "Issuer link (external)"
                : `Original ${formatTicketMediaLabel(ticket)}${online ? "" : " (offline)"}`;
              const label = [
                ticket.label,
                holder === ticket.label ? null : holder,
                stop?.title ?? resolved.booking.title,
                sourceLabel,
              ].filter(Boolean).join(" · ");
              return <li key={ticket.id}>
                {url ? (
                  <a className="booking-pill-action" href={url} target="_blank" rel="noopener noreferrer">
                    <ExternalLinkIcon size={14} />
                    <span>{label}</span>
                  </a>
                ) : (
                  <button type="button" className="booking-pill-action" disabled={!online} onClick={() => {
                    setShowTicketChoices(false);
                    void loadTicketFile(ticket, resolved.booking.title, holder);
                  }}>{label}</button>
                )}
              </li>;
            })}
          </ul>
        </Modal>
      )}

      {archiveBookingId && (
        <ConfirmDialog
          title="Delete unavailable uploads?"
          message="Permanently remove uploads from former members and viewers on this booking. The booking and its itinerary links stay in place."
          confirmLabel="Delete uploads"
          destructive
          busy={archiving}
          error={archiveError}
          onCancel={() => setArchiveBookingId(null)}
          onConfirm={() => {
            if (!api || !snapshot || archiving) return;
            setArchiving(true);
            setArchiveError(null);
            void api.archiveUnavailableTickets(snapshot.trip.id, archiveBookingId, snapshot.trip.revision)
              .then((updated) => {
                onSnapshot?.(updated);
                setArchiveBookingId(null);
                void fetchTickets();
              })
              .catch((err: unknown) => setArchiveError(isApiError(err) ? err.message : "Could not delete uploads."))
              .finally(() => setArchiving(false));
          }}
        />
      )}

      {deletingBooking && (
        <ConfirmDialog
          title={`Delete "${deletingBooking.title}"?`}
          message={
            tickets.some((t) => t.bookingId === deletingBooking.id)
              ? "This booking still has attached tickets. Delete all tickets on this booking first before removing the booking."
              : "This removes the booking from the trip while leaving linked itinerary stops in place."
          }
          confirmLabel="Delete booking"
          destructive
          busy={deletingBusy}
          error={deleteBookingError}
          onConfirm={() => void handleConfirmDeleteBooking()}
          onCancel={() => {
            setDeletingBooking(null);
            setDeleteBookingError(null);
          }}
        />
      )}

      {deletingTicket && (
        <ConfirmDialog
          title={`Delete ticket "${deletingTicket.label}"?`}
          message="This removes the ticket for everyone who had access. Copies already saved offline on other devices cannot be recalled."
          confirmLabel="Delete ticket"
          destructive
          busy={deleteTicketBusy}
          error={deleteTicketError}
          onConfirm={() => void handleConfirmDeleteTicket()}
          onCancel={() => {
            setDeletingTicket(null);
            setDeleteTicketError(null);
          }}
        />
      )}
    </div>
  );
}
