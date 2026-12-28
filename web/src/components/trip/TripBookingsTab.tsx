import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { isApiError, isStaleRevisionError, type ApiClient } from "../../api/client";
import {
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
import { getTodayIsoDate, type TripDaySlot } from "../../lib/dates";
import { coordinates } from "../../lib/maps";
import { Modal } from "../Modal";
import { ConfirmDialog } from "../ConfirmDialog";
import {
  AlertIcon,
  BookingCategoryIcon,
  CheckIcon,
  ChevronDownIcon,
  ChevronRightIcon,
  CopyIcon,
  ExternalLinkIcon,
  PlusIcon,
  RefreshIcon,
  TicketIcon,
  WifiOffIcon,
} from "../Icons";
import { BookingDetailDrawer } from "./BookingDetailDrawer";
import {
  BOOKING_ADD_OPTIONS,
  dispatchBookingAddAction,
  type BookingAddHandlers,
  type BookingAddKind,
} from "./bookingsEntryPoints";
import { BookingFormModal } from "./BookingFormModal";
import { TicketFormModal } from "./TicketFormModal";
import { TicketViewerModal } from "./TicketViewerModal";
import {
  buildStopIndex,
  canOpenTicket,
  formatFileSize,
  formatTicketMediaLabel,
  formatTodayGroupHeading,
  getInitials,
  getMemberDisplayName,
  matchesBookingsFilter,
  normalizeDisplayBookings,
  pickRelevantTickets,
  resolveBookings,
  sanitizeHttpUrl,
  type BookingsFilter,
  type TicketMediaType,
} from "./bookingsModel";
import {
  buildBookingTimelineEvents,
  findInlineNextPassEventId,
  shouldOfferMineFilter,
  type BookingTimelineEvent,
} from "./bookingsTimeline";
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
  filter?: BookingsFilter;
  onFilterChange?: (filter: BookingsFilter) => void;
  onSelectBooking?: (bookingId?: string, stopId?: string) => void;
  bookingAddHandlers?: Partial<Pick<BookingAddHandlers, "openStayEditor" | "openTransportationEditor">>;
  onViewStop?: (stop: ItineraryStop) => void;
  onReloadLatest?: () => Promise<TripSnapshot | null>;
  currentUserId?: string;
}

const FILTER_OPTIONS: ReadonlyArray<{ id: BookingsFilter; label: string }> = [
  { id: "all", label: "All" },
  { id: "mine", label: "Mine" },
];

function useOptionalAuth() {
  try {
    return useAuth();
  } catch {
    return null;
  }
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
  forPropStopId: string | undefined;
  openBookingId: string | null;
  openStopId: string | undefined;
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
  filter: controlledFilter,
  onFilterChange,
  onSelectBooking,
  bookingAddHandlers,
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
    forPropStopId: selectedStopId,
    openBookingId: selectedBookingId ?? null,
    openStopId: selectedStopId,
    chosenFilter: controlledFilter ?? "all",
    filterOverriddenForProp: false,
    pastExpanded: null,
  }));

  const [addMenuOpen, setAddMenuOpen] = useState(false);
  const addMenuRef = useRef<HTMLDivElement>(null);
  const addButtonRef = useRef<HTMLButtonElement>(null);

  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const [reloading, setReloading] = useState(false);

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

  useEffect(() => {
    if (!addMenuOpen) return;
    const items = Array.from(addMenuRef.current?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]') ?? []);
    items[0]?.focus();
    const onPointerDown = (event: PointerEvent) => {
      if (addMenuRef.current && !addMenuRef.current.contains(event.target as Node)) {
        setAddMenuOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        setAddMenuOpen(false);
        addButtonRef.current?.focus();
        return;
      }
      if (!addMenuRef.current?.contains(document.activeElement) || items.length === 0) return;
      const activeIndex = items.findIndex((item) => item === document.activeElement);
      const destination = {
        ArrowDown: (activeIndex + 1) % items.length,
        ArrowUp: (activeIndex + items.length - 1) % items.length,
        Home: 0,
        End: items.length - 1,
      };
      if (Object.hasOwn(destination, event.key)) {
        event.preventDefault();
        items[destination[event.key as keyof typeof destination]]?.focus();
      }
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [addMenuOpen]);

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
  const viewer =
    viewerState &&
    viewerState.scopeKey === ticketScopeKey &&
    tickets.some((item) => item.id === viewerState.ticket.id)
      ? viewerState
      : null;

  const revokeActiveObjectUrl = useCallback(() => {
    if (activeObjectUrlRef.current) {
      URL.revokeObjectURL(activeObjectUrlRef.current);
      activeObjectUrlRef.current = null;
    }
  }, []);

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
          error: isApiError(err) ? err.message : "Could not load your private passes.",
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
            error: isApiError(err) ? err.message : "Could not load your private passes.",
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

  const offerMineFilter = useMemo(
    () => shouldOfferMineFilter(allResolved, currentUserId, Math.max(tripMemberCount, members.length)),
    [allResolved, currentUserId, tripMemberCount, members.length],
  );

  const propTarget = useMemo(
    () =>
      selectedBookingId
        ? allResolved.find((entry) => entry.booking.id === selectedBookingId) ?? null
        : null,
    [selectedBookingId, allResolved],
  );

  const propChanged =
    selectionState.forPropId !== selectedBookingId ||
    selectionState.forPropStopId !== selectedStopId;

  const requestedFilter = controlledFilter ?? selectionState.chosenFilter;
  const filter: BookingsFilter = useMemo(() => {
    if (!offerMineFilter && requestedFilter === "mine") {
      return "all";
    }
    if (
      selectedBookingId &&
      propTarget &&
      (propChanged || !selectionState.filterOverriddenForProp) &&
      !matchesBookingsFilter(propTarget, requestedFilter, currentUserId)
    ) {
      return "all";
    }
    return requestedFilter;
  }, [
    offerMineFilter,
    requestedFilter,
    selectedBookingId,
    propTarget,
    propChanged,
    selectionState.filterOverriddenForProp,
    currentUserId,
  ]);

  const openBookingId = propChanged
    ? (selectedBookingId ?? null)
    : selectionState.openBookingId;
  const openStopId = propChanged ? selectedStopId : selectionState.openStopId;

  const filteredEntries = useMemo(
    () => allResolved.filter((entry) => matchesBookingsFilter(entry, filter, currentUserId)),
    [allResolved, filter, currentUserId],
  );

  const timelineEvents = useMemo(
    () => buildBookingTimelineEvents(filteredEntries, todayIso, tripZone),
    [filteredEntries, todayIso, tripZone],
  );

  const todayEvents = useMemo(
    () => timelineEvents.filter((event) => event.bucket === "today"),
    [timelineEvents],
  );
  const upcomingEvents = useMemo(
    () => timelineEvents.filter((event) => event.bucket === "upcoming"),
    [timelineEvents],
  );
  const unscheduledEvents = useMemo(
    () => timelineEvents.filter((event) => event.bucket === "unscheduled"),
    [timelineEvents],
  );
  const pastEvents = useMemo(
    () => timelineEvents.filter((event) => event.bucket === "past"),
    [timelineEvents],
  );

  const hasCurrentOrUnscheduled =
    todayEvents.length > 0 || upcomingEvents.length > 0 || unscheduledEvents.length > 0;
  const forceOpenPastForProp = Boolean(propChanged && propTarget?.bucket === "past");
  const isPastOpen = forceOpenPastForProp
    ? true
    : (selectionState.pastExpanded ?? !hasCurrentOrUnscheduled);

  const openEntry = useMemo(() => {
    if (!openBookingId) return null;
    return allResolved.find((entry) => entry.booking.id === openBookingId) ?? null;
  }, [allResolved, openBookingId]);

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

  const inlineNextPassEventId = useMemo(
    () => findInlineNextPassEventId(timelineEvents, nextTickets),
    [timelineEvents, nextTickets],
  );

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

  const loadTicketFile = useCallback(
    async (ticket: Ticket, bookingTitle: string, holderLabel: string) => {
      if (!api || !tripId) return;
      if (!online) {
        setActionError("You are offline. Reconnect to open remote pass files.");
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
        let message = isApiError(err) ? err.message : "Could not open this pass file.";
        if (isApiError(err) && err.status === 403) {
          message = "You no longer have permission to open this ticket.";
          void fetchTickets();
        } else if (isApiError(err) && err.status === 404) {
          message = "This ticket was replaced or removed. Refreshing your passes...";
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

  const handleOpenBookingDrawer = useCallback(
    (bookingId: string, stopId?: string) => {
      setSelectionState((prev) => ({
        ...prev,
        forPropId: selectedBookingId,
        forPropStopId: selectedStopId,
        openBookingId: bookingId,
        openStopId: stopId,
      }));
      onSelectBooking?.(bookingId, stopId);
    },
    [selectedBookingId, selectedStopId, onSelectBooking],
  );

  const handleCloseBookingDrawer = useCallback(() => {
    setSelectionState((prev) => ({
      ...prev,
      forPropId: selectedBookingId,
      forPropStopId: selectedStopId,
      openBookingId: null,
      openStopId: undefined,
    }));
    onSelectBooking?.(undefined, undefined);
  }, [selectedBookingId, selectedStopId, onSelectBooking]);

  const handleSelectFilter = (nextFilter: BookingsFilter) => {
    onFilterChange?.(nextFilter);
    setSelectionState((prev) => ({
      ...prev,
      forPropId: selectedBookingId,
      forPropStopId: selectedStopId,
      chosenFilter: nextFilter,
      filterOverriddenForProp: true,
    }));
  };

  const handleAddAction = (kind: BookingAddKind) => {
    setAddMenuOpen(false);
    addButtonRef.current?.focus();
    dispatchBookingAddAction(kind, {
      openReservationForm: (defaultCategory) =>
        setBookingEditor({ mode: "create", defaultCategory }),
      openPassForm: () => setTicketEditor({ mode: "create" }),
      openStayEditor: onAddStay ? () => onAddStay(snapshot?.trip.startDate ?? "") : bookingAddHandlers?.openStayEditor,
      openTransportationEditor: onAddTransport ? () => onAddTransport(snapshot?.trip.startDate ?? "") : bookingAddHandlers?.openTransportationEditor,
    });
  };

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
      if (openBookingId === deletingBooking.id) {
        handleCloseBookingDrawer();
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

  const handleViewLinkedStop = (stop: ItineraryStop) => {
    handleCloseBookingDrawer();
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

  const nextTicketHolderInfo = nextTicket ? describeHolders(nextTicket.ticket) : null;
  const nextTicketSafeUrl = nextTicket ? sanitizeHttpUrl(nextTicket.ticket.url) : null;
  const nextTicketIsFile = Boolean(nextTicket?.ticket.mediaType);

  const openBookingTickets = (openEntry?.tickets ?? []).filter((ticket) =>
    canOpenTicket(ticket, currentUserId),
  );
  const shortcutStop =
    openEntry && openStopId && openEntry.booking.id === selectedBookingId
      ? stopIndex.get(openStopId)?.stop
      : undefined;
  const shortcutScope = shortcutStop ? `${openEntry?.booking.id}:${shortcutStop.id}` : undefined;
  const showShortcutTickets = Boolean(shortcutStop && shortcutScope !== expandTicketScope);
  const activeVisibleTickets =
    showShortcutTickets && openEntry
      ? pickRelevantTickets(
          [openEntry],
          currentUserId,
          ticketClock,
          tripZone ?? undefined,
          shortcutStop?.id,
        ).map(({ ticket }) => ticket)
      : openBookingTickets;

  const availableAddOptions = useMemo(
    () =>
      BOOKING_ADD_OPTIONS.filter(
        (option) => option.kind !== "file_link" || ticketsSupported,
      ),
    [ticketsSupported],
  );

  const matchingEvents = timelineEvents.filter((event) => event.resolved.booking.id === openBookingId);
  const openEvent = matchingEvents.find((event) => event.stop?.id === openStopId) ?? matchingEvents[0];

  const renderEventRow = (event: BookingTimelineEvent) => {
    const { resolved } = event;
    const isOpen = openEvent?.eventId === event.eventId;
    const hasInlineNextPass =
      event.eventId === inlineNextPassEventId && Boolean(nextTicket && nextTicketHolderInfo);
    const refCode = resolved.booking.referenceCode;
    const copyKey = `row:${event.eventId}`;

    return (
      <li
        key={event.eventId}
        className={`bookings-row-item${isOpen ? " bookings-row-item--selected" : ""}${
          hasInlineNextPass ? " bookings-row-item--next" : ""
        }`}
      >
        <div className="booking-row-card">
          <div className="booking-row-top">
            <button
              type="button"
              className={`booking-row-btn${isOpen ? " booking-row-btn--selected" : ""}`}
              aria-haspopup="dialog"
              aria-expanded={isOpen}
              onClick={() => handleOpenBookingDrawer(resolved.booking.id, event.stop?.id)}
            >
              <span className="booking-row-icon" aria-hidden="true">
                <BookingCategoryIcon category={resolved.booking.category} size={20} />
              </span>
              <span className="booking-row-body">
                <span className="booking-row-title-line">
                  <span className="booking-row-title">{event.title}</span>
                  {event.legLabel && (
                    <span className="booking-row-badge">{event.legLabel}</span>
                  )}
                  {event.hasDiscrepancy && (
                    <span className="booking-row-badge">Time differs</span>
                  )}
                </span>
                <span className="booking-row-subtitle tabular">{event.scheduleLine}</span>
                {(event.routeLine || event.metaLine) && (
                  <span className="booking-row-meta tabular">
                    {[event.routeLine, event.metaLine].filter(Boolean).join(" · ")}
                  </span>
                )}
              </span>
              <ChevronRightIcon size={18} className="booking-row-chevron" />
            </button>

            {refCode && (
              <div className="booking-row-ref-strip">
                <code className="booking-row-ref-code tabular">{refCode}</code>
                <button
                  type="button"
                  className="booking-row-copy-btn"
                  aria-label={`Copy booking reference ${refCode}`}
                  onClick={(e) => {
                    e.stopPropagation();
                    void handleCopy(copyKey, refCode);
                  }}
                >
                  {copiedId === copyKey ? (
                    <>
                      <CheckIcon size={14} />
                      <span>Copied</span>
                    </>
                  ) : (
                    <>
                      <CopyIcon size={14} />
                      <span>Copy</span>
                    </>
                  )}
                </button>
              </div>
            )}
          </div>

          {hasInlineNextPass && nextTicket && nextTicketHolderInfo && (
            <div className="booking-inline-pass" role="region" aria-label="Next pass">
              <div className="booking-inline-pass-info">
                <span className="booking-inline-pass-eyebrow">
                  <TicketIcon size={15} />
                  <span>Next pass</span>
                </span>
                <span className="booking-inline-pass-meta tabular">
                  {nextTicketHolderInfo.primaryName}
                  {nextTickets.length > 1
                    ? ` · ${nextTickets.length} matching passes`
                    : !online
                      ? " · Offline - reconnect to open"
                      : nextTicketIsFile
                        ? ` · ${formatTicketMediaLabel(nextTicket.ticket)}${formatFileSize(nextTicket.ticket.sizeBytes) ? ` · ${formatFileSize(nextTicket.ticket.sizeBytes)}` : ""}`
                        : " · Issuer link (online)"}
                </span>
              </div>

              <div className="booking-inline-pass-actions">
                {nextTickets.length > 1 ? (
                  <button
                    type="button"
                    className="next-ticket-open-btn"
                    onClick={() => setShowTicketChoices(true)}
                  >
                    Choose pass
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
                    <TicketIcon size={15} />
                    <span>Open pass</span>
                  </button>
                ) : online && nextTicketSafeUrl ? (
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
          )}
        </div>
      </li>
    );
  };

  const emptyStateCopy = useMemo(() => {
    if (filter === "mine") {
      return "No passes are assigned to you yet. Upload a pass and assign yourself as a holder, or ask a trip editor to share yours.";
    }
    if (isLegacyMode) {
      return "Add confirmation codes, pass links, or reservation numbers to any stop to see them collected here for quick access.";
    }
    return "File reservations, stays, transportation confirmations, and passes here before or after placing them on your plan.";
  }, [filter, isLegacyMode]);

  return (
    <div className="container trip-tab-page bookings-page" aria-label="Bookings view">
      {(offerMineFilter || canManageBookings) && (
        <div className="bookings-toolbar">
          {offerMineFilter ? (
            <div className="bookings-filter-pills" role="group" aria-label="Filter bookings">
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
          ) : (
            <span />
          )}

          {canManageBookings && (
            <div className="bookings-add-anchor" ref={addMenuRef}>
              <button
                ref={addButtonRef}
                type="button"
                className="bookings-add-btn"
                aria-haspopup="menu"
                aria-expanded={addMenuOpen}
                onClick={() => setAddMenuOpen((prev) => !prev)}
                disabled={!online}
              >
                <PlusIcon size={17} />
                <span>Add</span>
              </button>
              {addMenuOpen && (
                <div className="bookings-add-popover" role="menu" aria-label="Add to Bookings">
                  {availableAddOptions.map((option) => (
                    <button
                      key={option.kind}
                      type="button"
                      role="menuitem"
                      className="bookings-add-menu-item"
                      onClick={() => handleAddAction(option.kind)}
                    >
                      <span className="bookings-add-menu-label">{option.label}</span>
                      <span className="bookings-add-menu-desc">{option.description}</span>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}
        </div>
      )}

      {(!online ||
        statusMessage ||
        actionError ||
        conflictNotice ||
        ticketsError ||
        isLegacyMode ||
        (!ticketsSupported && !isLegacyMode)) && (
        <div className="bookings-banners">
          {!online && (
            <div className="bookings-notice" role="status">
              <span className="bookings-notice-lead">
                <WifiOffIcon size={17} />
                <span>
                  You are offline. Saved confirmation references stay available to copy, while
                  editing bookings and opening remote pass files require a connection.
                </span>
              </span>
            </div>
          )}

          {!ticketsSupported && !isLegacyMode && (
            <div className="bookings-notice" role="status">
              <span className="bookings-notice-lead">
                <TicketIcon size={17} />
                <span>
                  Pass uploads are not enabled on this server version. Confirmation references and
                  links remain available.
                </span>
              </span>
            </div>
          )}

          {isLegacyMode && snapshot && (
            <div className="bookings-notice" role="status">
              <span className="bookings-notice-lead">
                <TicketIcon size={17} />
                <span>
                  Showing confirmation references from plan stops (legacy server compatibility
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

      {timelineEvents.length === 0 ? (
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
                Show all
              </button>
            )}
          </div>
        </div>
      ) : (
        <div className="bookings-list-single">
          {(todayEvents.length > 0 || upcomingEvents.length > 0) && (
            <section className="bookings-section" aria-label="Upcoming bookings">
              {todayEvents.length > 0 && (
                <div className="bookings-subgroup">
                  <p className="bookings-subgroup-label">{formatTodayGroupHeading(todayIso)}</p>
                  <ul className="bookings-rows">{todayEvents.map(renderEventRow)}</ul>
                </div>
              )}

              {upcomingEvents.length > 0 && (
                <div className="bookings-subgroup">
                  {todayEvents.length > 0 && (
                    <p className="bookings-subgroup-label">Upcoming</p>
                  )}
                  <ul className="bookings-rows">{upcomingEvents.map(renderEventRow)}</ul>
                </div>
              )}
            </section>
          )}

          {unscheduledEvents.length > 0 && (
            <section className="bookings-section" aria-label="Unscheduled bookings">
              <p className="bookings-subgroup-label">Unscheduled</p>
              <ul className="bookings-rows">{unscheduledEvents.map(renderEventRow)}</ul>
            </section>
          )}

          {pastEvents.length > 0 && (
            <details
              className="bookings-past-details"
              open={isPastOpen}
              onToggle={(event) => {
                const isOpen = (event.currentTarget as HTMLDetailsElement).open;
                setSelectionState((prev) => ({
                  ...prev,
                  forPropId: selectedBookingId,
                  forPropStopId: selectedStopId,
                  pastExpanded: isOpen,
                }));
              }}
            >
              <summary className="bookings-past-summary">
                <span>Past</span>
                <span className="bookings-past-chevron" aria-hidden="true">
                  <ChevronDownIcon size={18} />
                </span>
              </summary>
              <ul className="bookings-rows">{pastEvents.map(renderEventRow)}</ul>
            </details>
          )}
        </div>
      )}

      {openEntry && (
        <BookingDetailDrawer
          onEditStay={onEditStay}
          onEditTransport={onEditTransport}
          entry={openEntry}
          tripZone={tripZone}
          tripRole={tripRole}
          currentUserId={currentUserId}
          online={online}
          canManageBookings={canManageBookings}
          effectiveCanEditStops={effectiveCanEditStops}
          ticketsSupported={ticketsSupported}
          ticketsLoading={ticketsLoading}
          activeVisibleTickets={activeVisibleTickets}
          totalBookingTickets={openBookingTickets.length}
          shortcutStop={shortcutStop}
          highlightedStopId={openStopId}
          showShortcutTickets={showShortcutTickets}
          copiedId={copiedId}
          stopIndex={stopIndex}
          describeHolders={describeHolders}
          describeSharing={describeSharing}
          onClose={handleCloseBookingDrawer}
          onCopyReference={(id, val) => void handleCopy(id, val)}
          onExpandAllBookingTickets={() => setExpandTicketScope(shortcutScope)}
          onViewLinkedStop={handleViewLinkedStop}
          onEditStop={(stop) => {
            handleCloseBookingDrawer();
            onEditStop(stop);
          }}
          onShowOnMap={(stop) => {
            handleCloseBookingDrawer();
            onShowOnMap(stop);
          }}
          onEditBooking={(booking) => setBookingEditor({ mode: "edit", booking })}
          onDeleteBooking={(booking) => {
            setDeleteBookingError(null);
            setDeletingBooking(booking);
          }}
          onAddTicket={(bookingId) => setTicketEditor({ mode: "create", bookingId })}
          onArchiveUnavailable={(bookingId) => {
            setArchiveError(null);
            setArchiveBookingId(bookingId);
          }}
          onOpenTicketFile={(ticket, title, holder) =>
            void loadTicketFile(ticket, title, holder)
          }
          onEditTicket={(ticket) => setTicketEditor({ mode: "edit", ticket })}
          onDeleteTicket={(ticket) => {
            setDeleteTicketError(null);
            setDeletingTicket(ticket);
          }}
        />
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
          defaultCategory={
            bookingEditor.mode === "create" ? bookingEditor.defaultCategory : undefined
          }
          online={online}
          onClose={() => setBookingEditor(null)}
          onReloadedSnapshot={(latest) => {
            onSnapshot?.(latest);
            void fetchTickets();
          }}
          onSaved={(updated, savedId) => {
            onSnapshot?.(updated);
            if (savedId) {
              handleOpenBookingDrawer(savedId);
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
            handleOpenBookingDrawer(bookingId);
            flashStatus(
              ticketEditor.mode === "edit" ? "Pass updated." : "Pass added.",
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
        <Modal title="Choose pass" onClose={() => setShowTicketChoices(false)}>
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
              ]
                .filter(Boolean)
                .join(" · ");
              return (
                <li key={ticket.id}>
                  {url ? (
                    <a
                      className="booking-pill-action"
                      href={url}
                      target="_blank"
                      rel="noopener noreferrer"
                    >
                      <ExternalLinkIcon size={14} />
                      <span>{label}</span>
                    </a>
                  ) : (
                    <button
                      type="button"
                      className="booking-pill-action"
                      disabled={!online}
                      onClick={() => {
                        setShowTicketChoices(false);
                        void loadTicketFile(ticket, resolved.booking.title, holder);
                      }}
                    >
                      {label}
                    </button>
                  )}
                </li>
              );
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
            void api
              .archiveUnavailableTickets(snapshot.trip.id, archiveBookingId, snapshot.trip.revision)
              .then((updated) => {
                onSnapshot?.(updated);
                setArchiveBookingId(null);
                void fetchTickets();
              })
              .catch((err: unknown) =>
                setArchiveError(isApiError(err) ? err.message : "Could not delete uploads."),
              )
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
              : "This removes the booking from the trip while leaving linked plan stops in place."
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
