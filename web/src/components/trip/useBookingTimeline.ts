import { useCallback, useEffect, useMemo, useState } from "react";
import type { Ticket, TripSnapshot } from "../../api/types";
import { getTodayIsoDate, type TripDaySlot } from "../../lib/dates";
import {
  buildStopIndex,
  canOpenTicket,
  matchesBookingsFilter,
  pickRelevantTickets,
  resolveBookings,
  type BookingsFilter,
  type DisplayBooking,
} from "./bookingsModel";
import {
  buildBookingTimelineEvents,
  findInlineNextPassEventId,
  shouldOfferMineFilter,
  type BookingTimelineEvent,
} from "./bookingsTimeline";

interface SelectionInteractionState {
  forPropId: string | undefined;
  forPropStopId: string | undefined;
  openBookingId: string | null;
  openStopId: string | undefined;
  chosenFilter: BookingsFilter;
  filterOverriddenForProp: boolean;
  pastExpanded: boolean | null;
}

interface BookingTimelineOptions {
  daySlots: TripDaySlot[];
  snapshot?: TripSnapshot;
  displayBookings: DisplayBooking[];
  tickets: Ticket[];
  currentUserId: string | null;
  memberCount: number;
  ticketsSupported: boolean;
  isLegacyMode: boolean;
  selectedBookingId?: string;
  selectedStopId?: string;
  controlledFilter?: BookingsFilter;
  onSelectBooking?: (bookingId?: string, stopId?: string) => void;
  onFilterChange?: (filter: BookingsFilter) => void;
}

export function useBookingTimeline({
  daySlots, snapshot, displayBookings, tickets, currentUserId, memberCount,
  ticketsSupported, isLegacyMode, selectedBookingId, selectedStopId,
  controlledFilter, onSelectBooking, onFilterChange,
}: BookingTimelineOptions) {
  const tripZone = snapshot?.trip.homeTimeZone ?? null;
  const [selectionState, setSelectionState] = useState<SelectionInteractionState>(() => ({
    forPropId: selectedBookingId,
    forPropStopId: selectedStopId,
    openBookingId: selectedBookingId ?? null,
    openStopId: selectedStopId,
    chosenFilter: controlledFilter ?? "all",
    filterOverriddenForProp: false,
    pastExpanded: null,
  }));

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
    () => shouldOfferMineFilter(allResolved, currentUserId, memberCount),
    [allResolved, currentUserId, memberCount],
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

  const { today: todayEvents, upcoming: upcomingEvents, unscheduled: unscheduledEvents, past: pastEvents } =
    useMemo(() => {
      const byBucket: Record<BookingTimelineEvent["bucket"], BookingTimelineEvent[]> = {
        today: [],
        upcoming: [],
        unscheduled: [],
        past: [],
      };
      for (const event of timelineEvents) {
        byBucket[event.bucket].push(event);
      }
      return byBucket;
    }, [timelineEvents]);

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
  const [expandTicketScope, setExpandTicketScope] = useState<string>();
  useEffect(() => {
    const clock = window.setInterval(() => setTicketClock(Date.now()), 15_000);
    return () => window.clearInterval(clock);
  }, []);

  const nextTickets = useMemo(() => {
    if (isLegacyMode || !ticketsSupported || (filter !== "all" && filter !== "mine")) return [];
    return pickRelevantTickets(filteredEntries, currentUserId, ticketClock, tripZone ?? undefined);
  }, [isLegacyMode, ticketsSupported, filter, filteredEntries, currentUserId, ticketClock, tripZone]);

  const inlineNextPassEventId = useMemo(
    () => findInlineNextPassEventId(timelineEvents, nextTickets),
    [timelineEvents, nextTickets],
  );

  const updateSelection = useCallback((changes: Partial<SelectionInteractionState>) => {
    setSelectionState((prev) => ({
      ...prev,
      ...changes,
      forPropId: selectedBookingId,
      forPropStopId: selectedStopId,
    }));
  }, [selectedBookingId, selectedStopId]);

  const handleOpenBookingDrawer = useCallback(
    (bookingId: string, stopId?: string) => {
      updateSelection({ openBookingId: bookingId, openStopId: stopId });
      onSelectBooking?.(bookingId, stopId);
    },
    [updateSelection, onSelectBooking],
  );

  const handleCloseBookingDrawer = useCallback(() => {
    updateSelection({ openBookingId: null, openStopId: undefined });
    onSelectBooking?.(undefined, undefined);
  }, [updateSelection, onSelectBooking]);

  const handleSelectFilter = (nextFilter: BookingsFilter) => {
    onFilterChange?.(nextFilter);
    updateSelection({ chosenFilter: nextFilter, filterOverriddenForProp: true });
  };

  const setPastExpanded = (pastExpanded: boolean) => updateSelection({ pastExpanded });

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

  const matchingEvents = timelineEvents.filter((event) => event.resolved.booking.id === openBookingId);
  const openEvent = matchingEvents.find((event) => event.stop?.id === openStopId) ?? matchingEvents[0];

  return {
    todayIso, todayEvents, upcomingEvents, unscheduledEvents, pastEvents, hasBookings: allResolved.length > 0,
    offerMineFilter, filter, handleSelectFilter, isPastOpen, setPastExpanded,
    openEntry, openBookingId, openStopId, openEvent, handleOpenBookingDrawer, handleCloseBookingDrawer,
    stopIndex, shortcutStop, shortcutScope, showShortcutTickets, setExpandTicketScope,
    openBookingTickets, activeVisibleTickets, nextTickets, inlineNextPassEventId,
  };
}
