import { useEffect, useMemo, useState } from "react";
import type { ApiClient } from "../../api/client";
import type { Ticket, Trip, TripBooking } from "../../api/types";

interface UseStopTicketLabelsProps {
  tripBookings: TripBooking[];
  api: ApiClient;
  trip: Trip;
}

export function useStopTicketLabels({
  tripBookings,
  api,
  trip,
}: UseStopTicketLabelsProps) {
  const [visibleTickets, setVisibleTickets] = useState<Ticket[]>([]);

  useEffect(() => {
    if (tripBookings.length === 0) return;
    let cancelled = false;
    api
      .listTickets(trip.id)
      .then((res) => {
        if (!cancelled) setVisibleTickets(res.tickets);
      })
      .catch(() => {
        // Ignore if offline or server does not support tickets endpoint.
      });
    return () => {
      cancelled = true;
    };
  }, [api, trip.id, tripBookings.length]);

  const ticketLabelsByBookingId = useMemo(() => {
    const map = new Map<string, string[]>();
    for (const ticket of visibleTickets) {
      const list = map.get(ticket.bookingId) ?? [];
      if (ticket.label.trim()) list.push(ticket.label.trim());
      map.set(ticket.bookingId, list);
    }
    return map;
  }, [visibleTickets]);

  return {
    ticketLabelsByBookingId,
  };
}
