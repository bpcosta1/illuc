import { useState } from "react";
import { isApiError, isStaleRevisionError, type ApiClient } from "../../api/client";
import type { BookingCategory, Ticket, TripBooking, TripSnapshot } from "../../api/types";

interface BookingMutationOptions {
  api: ApiClient | null;
  snapshot?: TripSnapshot;
  online: boolean;
  tickets: Ticket[];
  openBookingId: string | null;
  handleCloseBookingDrawer: () => void;
  onSnapshot?: (snapshot: TripSnapshot) => void;
  fetchTickets: () => Promise<void>;
  flashStatus: (message: string) => void;
  setConflictNotice: (message: string) => void;
}

export function useBookingMutations({
  api, snapshot, online, tickets, openBookingId, handleCloseBookingDrawer,
  onSnapshot, fetchTickets, flashStatus, setConflictNotice,
}: BookingMutationOptions) {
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
  const [archiveBookingId, setArchiveBookingId] = useState<string | null>(null);
  const [archiving, setArchiving] = useState(false);
  const [archiveError, setArchiveError] = useState<string | null>(null);

  const attachedTicketCount = deletingBooking
    ? tickets.filter((ticket) => ticket.bookingId === deletingBooking.id).length
    : 0;

  const handleConfirmDeleteBooking = async () => {
    if (!deletingBooking || !api || !snapshot || deletingBusy) return;
    if (!online) {
      setDeleteBookingError("You are offline. Reconnect before deleting this booking.");
      return;
    }

    if (attachedTicketCount > 0) {
      setDeleteBookingError(
        `Remove all ${attachedTicketCount} attached ${attachedTicketCount === 1 ? "ticket" : "tickets"} before deleting this booking.`,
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

  const handleArchiveUnavailable = () => {
    if (!archiveBookingId || !api || !snapshot || archiving) return;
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
  };

  return {
    bookingEditor, setBookingEditor, ticketEditor, setTicketEditor,
    bookingDeletion: {
      booking: deletingBooking, attachedTicketCount, busy: deletingBusy, error: deleteBookingError,
      confirm: handleConfirmDeleteBooking,
      open: (booking: TripBooking) => {
        setDeleteBookingError(null);
        setDeletingBooking(booking);
      },
      close: () => {
        setDeletingBooking(null);
        setDeleteBookingError(null);
      },
    },
    ticketDeletion: {
      ticket: deletingTicket, busy: deleteTicketBusy, error: deleteTicketError,
      confirm: handleConfirmDeleteTicket,
      open: (ticket: Ticket) => {
        setDeleteTicketError(null);
        setDeletingTicket(ticket);
      },
      close: () => {
        setDeletingTicket(null);
        setDeleteTicketError(null);
      },
    },
    unavailableUploads: {
      bookingId: archiveBookingId, busy: archiving, error: archiveError,
      confirm: handleArchiveUnavailable,
      open: (bookingId: string) => {
        setArchiveError(null);
        setArchiveBookingId(bookingId);
      },
      close: () => setArchiveBookingId(null),
    },
  };
}
