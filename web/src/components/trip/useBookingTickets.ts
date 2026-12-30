import { useCallback, useEffect, useMemo, useState } from "react";
import { isApiError, type ApiClient } from "../../api/client";
import type { Ticket } from "../../api/types";

interface ScopedTicketsState {
  scopeKey: string;
  items: Ticket[];
  loading: boolean;
  error: string | null;
  supported: boolean;
}

interface BookingTicketsOptions {
  api: ApiClient | null;
  tripId: string | null;
  tripRevision: number;
  currentUserId: string | null;
  online: boolean;
  isLegacyMode: boolean;
}

export function useBookingTickets({
  api, tripId, tripRevision, currentUserId, online, isLegacyMode,
}: BookingTicketsOptions) {
  const [ticketsState, setTicketsState] = useState<ScopedTicketsState>({
    scopeKey: "",
    items: [],
    loading: false,
    error: null,
    supported: true,
  });

  const ticketScopeKey = `${tripId ?? ""}:${currentUserId ?? ""}`;

  const tickets = useMemo(
    () => (ticketsState.scopeKey === ticketScopeKey ? ticketsState.items : []),
    [ticketsState, ticketScopeKey],
  );
  const ticketsLoading = ticketsState.scopeKey === ticketScopeKey ? ticketsState.loading : false;
  const ticketsError = ticketsState.scopeKey === ticketScopeKey ? ticketsState.error : null;
  const ticketsSupported =
    ticketsState.scopeKey === ticketScopeKey ? ticketsState.supported : true;

  const loadTickets = useCallback(async (showLoading: boolean, signal?: AbortSignal) => {
    if (!api || !tripId || !online || isLegacyMode) return;

    const emptyState = {
      scopeKey: ticketScopeKey,
      items: [],
      loading: false,
      error: null,
      supported: true,
    };
    if (typeof api.listTickets !== "function") {
      setTicketsState({ ...emptyState, supported: false });
      return;
    }

    if (showLoading) {
      setTicketsState((prev) => ({
        ...emptyState,
        items: prev.scopeKey === ticketScopeKey ? prev.items : [],
        loading: true,
      }));
    }

    try {
      const response = await api.listTickets(tripId);
      if (signal?.aborted) return;
      setTicketsState({
        ...emptyState,
        items: Array.isArray(response?.tickets) ? response.tickets : [],
      });
    } catch (err) {
      if (signal?.aborted) return;
      if (isApiError(err) && (err.status === 404 || err.status === 405 || err.status === 501)) {
        setTicketsState({ ...emptyState, supported: false });
      } else if (isApiError(err) && err.status === 403) {
        setTicketsState({ ...emptyState, error: err.message });
      } else {
        setTicketsState((prev) => ({
          ...emptyState,
          items: prev.scopeKey === ticketScopeKey ? prev.items : [],
          error: isApiError(err) ? err.message : "Could not load your private passes.",
        }));
      }
    }
  }, [api, tripId, online, isLegacyMode, ticketScopeKey]);

  const fetchTickets = useCallback(() => loadTickets(true), [loadTickets]);

  useEffect(() => {
    const controller = new AbortController();
    void loadTickets(false, controller.signal);
    return () => controller.abort();
  }, [loadTickets, tripRevision]);

  return { ticketScopeKey, tickets, ticketsLoading, ticketsError, ticketsSupported, fetchTickets };
}
