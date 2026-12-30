import { useCallback, useEffect, useRef, useState } from "react";
import { isApiError, type ApiClient } from "../../api/client";
import type { Ticket } from "../../api/types";
import type { TicketMediaType } from "./bookingsModel";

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

interface BookingTicketViewerOptions {
  api: ApiClient | null;
  tripId: string | null;
  online: boolean;
  tickets: Ticket[];
  ticketScopeKey: string;
  fetchTickets: () => Promise<void>;
  setActionError: (message: string | null) => void;
}

export function useBookingTicketViewer({
  api, tripId, online, tickets, ticketScopeKey, fetchTickets, setActionError,
}: BookingTicketViewerOptions) {
  const [viewerState, setViewerState] = useState<ViewerState | null>(null);
  const activeObjectUrlRef = useRef<string | null>(null);
  const viewerRequestIdRef = useRef(0);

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
    [api, tripId, online, ticketScopeKey, revokeActiveObjectUrl, fetchTickets, setActionError],
  );

  const closeViewer = useCallback(() => {
    viewerRequestIdRef.current += 1;
    revokeActiveObjectUrl();
    setViewerState(null);
  }, [revokeActiveObjectUrl]);

  return { viewer, loadTicketFile, closeViewer };
}
