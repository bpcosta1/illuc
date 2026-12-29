import { useMemo, useState } from "react";
import type { ApiClient } from "../../api/client";
import type { ItineraryStop, TripSnapshot, TripStay, TripTransport } from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import { coordinates } from "../../lib/maps";
import { BookingDetailDrawer } from "./BookingDetailDrawer";
import { BookingDeletionDialogs, BookingMutationDialogs } from "./BookingMutationDialogs";
import { BookingNextPass } from "./BookingNextPass";
import { BookingNotices } from "./BookingNotices";
import { BookingPassChoices } from "./BookingPassChoices";
import { BookingsToolbar } from "./BookingsToolbar";
import { BookingTimeline } from "./BookingTimeline";
import { BookingTimelineRow } from "./BookingTimelineRow";
import { dispatchBookingAddAction, type BookingAddHandlers, type BookingAddKind } from "./bookingsEntryPoints";
import { normalizeDisplayBookings, type BookingsFilter } from "./bookingsModel";
import { TicketViewerModal } from "./TicketViewerModal";
import { useBookingFeedback } from "./useBookingFeedback";
import { useBookingMutations } from "./useBookingMutations";
import { useBookingParticipants } from "./useBookingParticipants";
import { useBookingTickets } from "./useBookingTickets";
import { useBookingTicketViewer } from "./useBookingTicketViewer";
import { useBookingTimeline } from "./useBookingTimeline";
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
  const { bookings: displayBookings, isLegacyMode } = useMemo(
    () => normalizeDisplayBookings(daySlots, snapshot),
    [daySlots, snapshot],
  );

  const tripId = snapshot?.trip.id ?? null;
  const tripZone = snapshot?.trip.homeTimeZone ?? null;
  const tripRole = snapshot?.trip.role ?? null;
  const { api, members, currentUser, currentUserId, describeHolders, describeSharing } =
    useBookingParticipants({ apiProp, snapshot, online, isLegacyMode, currentUserIdProp });

  const canManageBookings = Boolean(
    !isLegacyMode &&
      api &&
      snapshot &&
      (canEdit !== undefined ? canEdit : tripRole !== "viewer"),
  );

  const effectiveCanEditStops = Boolean(
    canEdit !== undefined ? canEdit : snapshot ? tripRole !== "viewer" : true,
  );

  const { ticketScopeKey, tickets, ticketsLoading, ticketsError, ticketsSupported, fetchTickets } =
    useBookingTickets({
      api, tripId, tripRevision: snapshot?.trip.revision ?? 0, currentUserId, online, isLegacyMode,
    });

  const timeline = useBookingTimeline({
    daySlots, snapshot, displayBookings, tickets, currentUserId,
    memberCount: Math.max(snapshot?.trip.memberCount ?? 1, members.length),
    ticketsSupported, isLegacyMode, selectedBookingId, selectedStopId,
    controlledFilter, onSelectBooking, onFilterChange,
  });
  const {
    openEntry, openBookingId, openStopId, openEvent, handleOpenBookingDrawer, handleCloseBookingDrawer,
    stopIndex, shortcutStop, shortcutScope, showShortcutTickets, setExpandTicketScope,
    openBookingTickets, activeVisibleTickets, nextTickets, inlineNextPassEventId,
  } = timeline;

  const {
    copiedId, handleCopy, statusMessage, flashStatus, actionError, setActionError,
    conflictNotice, setConflictNotice, reloading, handleReloadLatest,
  } = useBookingFeedback({ api, tripId, online, onReloadLatest, onSnapshot, fetchTickets });

  const mutations = useBookingMutations({
    api, snapshot, online, tickets, openBookingId, handleCloseBookingDrawer,
    onSnapshot, fetchTickets, flashStatus, setConflictNotice,
  });
  const { setBookingEditor, setTicketEditor } = mutations;

  const { viewer, loadTicketFile, closeViewer } = useBookingTicketViewer({
    api, tripId, online, tickets, ticketScopeKey, fetchTickets, setActionError,
  });
  const [showTicketChoices, setShowTicketChoices] = useState(false);
  const nextTicket = nextTickets[0];

  const handleAddAction = (kind: BookingAddKind) => {
    dispatchBookingAddAction(kind, {
      openReservationForm: (defaultCategory) =>
        setBookingEditor({ mode: "create", defaultCategory }),
      openPassForm: () => setTicketEditor({ mode: "create" }),
      openStayEditor: onAddStay ? () => onAddStay(snapshot?.trip.startDate ?? "") : bookingAddHandlers?.openStayEditor,
      openTransportationEditor: onAddTransport ? () => onAddTransport(snapshot?.trip.startDate ?? "") : bookingAddHandlers?.openTransportationEditor,
    });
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

  return (
    <div className="container mx-auto flex w-full flex-col gap-5 px-(--gutter) pt-5 pb-10" aria-label="Bookings view">
      <BookingsToolbar
        offerMineFilter={timeline.offerMineFilter}
        canManageBookings={canManageBookings}
        online={online}
        filter={timeline.filter}
        ticketsSupported={ticketsSupported}
        onSelectFilter={timeline.handleSelectFilter}
        onAdd={handleAddAction}
      />
      <BookingNotices
        online={online}
        isLegacyMode={isLegacyMode}
        hasSnapshot={Boolean(snapshot)}
        ticketsSupported={ticketsSupported}
        ticketsLoading={ticketsLoading}
        ticketsError={ticketsError}
        statusMessage={statusMessage}
        actionError={actionError}
        conflictNotice={conflictNotice}
        reloading={reloading}
        canReload={Boolean(api && tripId)}
        onReload={handleReloadLatest}
        onDismissError={() => setActionError(null)}
        onRetryTickets={fetchTickets}
      />
      <BookingTimeline
        todayIso={timeline.todayIso}
        todayEvents={timeline.todayEvents}
        upcomingEvents={timeline.upcomingEvents}
        unscheduledEvents={timeline.unscheduledEvents}
        pastEvents={timeline.pastEvents}
        isPastOpen={timeline.isPastOpen}
        onTogglePast={timeline.setPastExpanded}
        hasBookings={timeline.hasBookings}
        filter={timeline.filter}
        isLegacyMode={isLegacyMode}
        onShowAll={() => timeline.handleSelectFilter("all")}
        renderEventRow={(event) => (
          <BookingTimelineRow
            key={event.eventId}
            event={event}
            selected={openEvent?.eventId === event.eventId}
            copiedId={copiedId}
            onCopy={handleCopy}
            onOpen={handleOpenBookingDrawer}
            nextPass={event.eventId === inlineNextPassEventId && nextTicket && (
              <BookingNextPass
                nextTicket={nextTicket}
                matchingCount={nextTickets.length}
                holder={describeHolders(nextTicket.ticket).primaryName}
                online={online}
                onChoose={() => setShowTicketChoices(true)}
                onOpenFile={loadTicketFile}
              />
            )}
          />
        )}
      />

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
          onCopyReference={handleCopy}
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
          onDeleteBooking={mutations.bookingDeletion.open}
          onAddTicket={(bookingId) => setTicketEditor({ mode: "create", bookingId })}
          onArchiveUnavailable={mutations.unavailableUploads.open}
          onOpenTicketFile={loadTicketFile}
          onEditTicket={(ticket) => setTicketEditor({ mode: "edit", ticket })}
          onDeleteTicket={mutations.ticketDeletion.open}
        />
      )}

      <span className="sr-only" role="status" aria-live="polite">
        {copiedId ? "Copied booking reference to clipboard." : ""}
      </span>

      <BookingMutationDialogs
        mutations={mutations}
        api={api}
        snapshot={snapshot}
        daySlots={daySlots}
        online={online}
        members={members}
        currentUser={currentUser}
        onSnapshot={onSnapshot}
        onReloadLatest={onReloadLatest}
        onOpenBooking={handleOpenBookingDrawer}
        flashStatus={flashStatus}
        fetchTickets={fetchTickets}
      />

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
        <BookingPassChoices
          nextTickets={nextTickets}
          online={online}
          getHolderName={(ticket) => describeHolders(ticket).primaryName}
          onClose={() => setShowTicketChoices(false)}
          onOpenFile={loadTicketFile}
        />
      )}
      <BookingDeletionDialogs mutations={mutations} />
    </div>
  );
}
