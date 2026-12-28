import type { ItineraryStop, TripStay, TripTransport, TripTransportSegment } from "../../api/types";
import {
  diffIsoDays,
  formatMomentInline,
  formatStopSchedule,
  getTodayIsoDate,
} from "../../lib/dates";
import {
  formatBookingSummaryLine,
  formatCompactDateSpan,
  formatLocalDateShort,
  matchesBookingsFilter,
  type IndexedStop,
  type NextRelevantTicket,
  type ResolvedBooking,
} from "./bookingsModel";

/**
 * A single chronological row in the unified Bookings list (Refs #6).
 *
 * When a confirmation links multiple stops (such as outbound and return flights),
 * each stop produces its own chronological row under the same confirmation so
 * departure and return appear at their true dates with local times.
 */
export interface BookingTimelineEvent {
  eventId: string;
  resolved: ResolvedBooking;
  stop?: ItineraryStop;
  stay?: TripStay;
  transport?: TripTransport;
  segment?: TripTransportSegment;
  dayNumber?: number | null;
  legLabel: string | null;
  title: string;
  effectiveStartDate: string | null;
  effectiveEndDate: string | null;
  effectiveSortTime: string;
  bucket: "today" | "upcoming" | "unscheduled" | "past";
  scheduleLine: string;
  routeLine: string | null;
  metaLine: string | null;
  hasDiscrepancy: boolean;
}

function classifyEventBucket(
  startDate: string | null,
  endDate: string | null,
  todayIso: string,
): BookingTimelineEvent["bucket"] {
  if (!startDate) return "unscheduled";
  const effectiveEnd = endDate ?? startDate;
  if (effectiveEnd < todayIso) return "past";
  if (startDate <= todayIso && effectiveEnd >= todayIso) return "today";
  return "upcoming";
}

function formatStopRouteLine(stop?: ItineraryStop): string | null {
  if (!stop) return null;
  const fromName = stop.location?.name?.trim();
  const toName = stop.arrivalLocation?.name?.trim();
  if (fromName && toName) return `${fromName} -> ${toName}`;
  if (stop.category === "lodging") {
    return stop.location?.address?.trim() || fromName || null;
  }
  return fromName || stop.location?.address?.trim() || null;
}

function formatStopLocalScheduleLine(
  stop: ItineraryStop,
  tripZone?: string | null,
): string {
  const parts: string[] = [];
  const startDate = stop.start?.date ?? stop.dayDate;
  const endDate = stop.end?.date ?? null;

  if (stop.category === "lodging" && startDate && endDate) {
    const nights = diffIsoDays(startDate, endDate);
    if (nights !== null && nights > 0) {
      parts.push(formatCompactDateSpan(startDate, endDate));
      parts.push(`${nights} ${nights === 1 ? "night" : "nights"}`);
      return parts.join(" · ");
    }
  }

  parts.push(formatLocalDateShort(startDate));
  const schedule = formatStopSchedule(stop.dayDate, stop.start, stop.end, tripZone);
  const timeRange = [schedule.startText, schedule.endText].filter(Boolean).join(" - ");
  if (timeRange) {
    parts.push(timeRange);
  }
  if (schedule.dayOffsetBadge) {
    parts.push(schedule.dayOffsetBadge);
  }
  return parts.join(" · ");
}

function legLabelForIndex(
  resolved: ResolvedBooking,
  index: number,
  total: number,
): string | null {
  if (total <= 1) return null;
  const isTransport =
    resolved.booking.category === "transport";
  if (isTransport && total === 2) {
    return index === 0 ? "Outbound" : "Return";
  }
  return isTransport ? `Leg ${index + 1} of ${total}` : `Part ${index + 1} of ${total}`;
}

function localTime(date?: string | null, time?: string | null, timeZone?: string | null) {
  if (!date) return "";
  return time ? formatMomentInline({ date, time, timeZone }, true) : formatLocalDateShort(date);
}

export function staySchedule(stay: TripStay) {
  return [
    localTime(stay.checkInDate, stay.checkInTime, stay.timeZone),
    localTime(stay.checkOutDate, stay.checkOutTime, stay.timeZone),
  ].filter(Boolean).join(" - ") || "Dates pending";
}

export function segmentSchedule(segment: TripTransportSegment) {
  return [
    localTime(segment.departureDate, segment.departureTime, segment.departureTimeZone),
    localTime(segment.arrivalDate, segment.arrivalTime, segment.arrivalTimeZone),
  ].filter(Boolean).join(" → ") || "Dates pending";
}

export function segmentRoute(segment: TripTransportSegment) {
  return [segment.departureLocation?.name, segment.arrivalLocation?.name].filter(Boolean).join(" → ");
}

export function buildBookingTimelineEvents(
  resolvedBookings: readonly ResolvedBooking[],
  todayIso: string = getTodayIsoDate(),
  tripZone?: string | null,
): BookingTimelineEvent[] {
  const events: BookingTimelineEvent[] = [];

  for (const resolved of resolvedBookings) {
    const { booking, linkedStops, tickets, discrepancies } = resolved;

    const before = events.length;
    for (const stay of resolved.linkedStays) {
      const start = stay.checkInDate ?? null;
      const end = stay.checkOutDate ?? null;
      events.push({
        eventId: `${booking.id}:stay:${stay.id}`,
        resolved, stay, title: stay.title, legLabel: null,
        effectiveStartDate: start, effectiveEndDate: end,
        effectiveSortTime: stay.checkInTime ?? "99:99",
        bucket: classifyEventBucket(start, end, todayIso),
        scheduleLine: staySchedule(stay),
        routeLine: stay.location?.address ?? null,
        metaLine: booking.title !== stay.title ? booking.title : booking.provider,
        hasDiscrepancy: false,
      });
    }
    for (const transport of resolved.linkedTransports) {
      transport.segments.forEach((segment, index) => {
        const start = segment.departureDate ?? null;
        const end = segment.arrivalDate ?? start;
        events.push({
          eventId: `${booking.id}:segment:${segment.id}`,
          resolved, transport, segment, title: transport.title,
          legLabel: transport.segments.length > 1 ? `Leg ${index + 1} of ${transport.segments.length}` : null,
          effectiveStartDate: start, effectiveEndDate: end,
          effectiveSortTime: segment.departureTime ?? "99:99",
          bucket: classifyEventBucket(start, end, todayIso),
          scheduleLine: segmentSchedule(segment),
          routeLine: segmentRoute(segment) || null,
          metaLine: [segment.carrier, segment.serviceNumber,
            booking.title !== transport.title && booking.title,
            !transport.showOnItinerary && "Bookings only"].filter(Boolean).join(" · ") || null,
          hasDiscrepancy: false,
        });
      });
    }

    if (linkedStops.length > 1 || events.length > before) {
      linkedStops.forEach((indexed: IndexedStop, index: number) => {
        const stop = indexed.stop;
        const startDate = stop.start?.date ?? stop.dayDate;
        const endDate = stop.end?.date ?? stop.start?.date ?? stop.dayDate;
        const sortTime = stop.start?.time ?? "99:99";
        const legLabel = legLabelForIndex(resolved, index, linkedStops.length);
        const routeLine = formatStopRouteLine(stop);
        const stopTickets = tickets.filter((t) => !t.stopId || t.stopId === stop.id);

        const metaParts: string[] = [];
        if (booking.provider) metaParts.push(booking.provider);
        if (booking.title && booking.title !== stop.title) metaParts.push(booking.title);
        if (stopTickets.length > 0) {
          metaParts.push(`${stopTickets.length} ${stopTickets.length === 1 ? "pass" : "passes"}`);
        }

        events.push({
          eventId: `${booking.id}:${stop.id}`,
          resolved,
          stop,
          dayNumber: indexed.dayNumber,
          legLabel,
          title: stop.title || booking.title,
          effectiveStartDate: startDate,
          effectiveEndDate: endDate,
          effectiveSortTime: sortTime,
          bucket: classifyEventBucket(startDate, endDate, todayIso),
          scheduleLine: formatStopLocalScheduleLine(stop, tripZone),
          routeLine,
          metaLine: metaParts.length > 0 ? metaParts.join(" · ") : null,
          hasDiscrepancy: discrepancies.some((d) => d.stop.id === stop.id),
        });
      });
      continue;
    }

    const singleStop = linkedStops[0]?.stop;
    const routeLine = formatStopRouteLine(singleStop);
    const scheduleLine = singleStop
      ? formatStopLocalScheduleLine(singleStop, tripZone)
      : formatBookingSummaryLine(resolved, tripZone);

    const metaParts: string[] = [];
    if (booking.provider && !scheduleLine.includes(booking.provider)) {
      metaParts.push(booking.provider);
    }
    if (tickets.length > 0) {
      metaParts.push(`${tickets.length} ${tickets.length === 1 ? "pass" : "passes"}`);
    } else if (linkedStops.length === 0 && !booking.isLegacy) {
      metaParts.push("Not on itinerary");
    }

    events.push({
      eventId: booking.id,
      resolved,
      stop: singleStop,
      dayNumber: linkedStops[0]?.dayNumber ?? null,
      legLabel: null,
      title: booking.title,
      effectiveStartDate: resolved.effectiveStartDate,
      effectiveEndDate: resolved.effectiveEndDate,
      effectiveSortTime: resolved.effectiveSortTime,
      bucket: resolved.bucket,
      scheduleLine,
      routeLine,
      metaLine: metaParts.length > 0 ? metaParts.join(" · ") : null,
      hasDiscrepancy: discrepancies.length > 0,
    });
  }

  events.sort((a, b) => {
    const dateA = a.effectiveStartDate ?? "9999-99-99";
    const dateB = b.effectiveStartDate ?? "9999-99-99";
    if (dateA !== dateB) return dateA.localeCompare(dateB);
    if (a.effectiveSortTime !== b.effectiveSortTime) {
      return a.effectiveSortTime.localeCompare(b.effectiveSortTime);
    }
    return a.title.localeCompare(b.title);
  });

  return events;
}

/**
 * Selects the single chronological event row where the next relevant pass
 * (computed by #2's `pickRelevantTickets`) should appear inline.
 */
export function findInlineNextPassEventId(
  events: readonly BookingTimelineEvent[],
  nextTickets: readonly NextRelevantTicket[],
): string | null {
  const lead = nextTickets[0];
  if (!lead) return null;

  if (lead.stay || lead.segment) {
    const target = events.find((event) =>
      event.resolved.booking.id === lead.resolved.booking.id &&
      ((lead.stay && event.stay?.id === lead.stay.id) ||
        (lead.segment && event.segment?.id === lead.segment.id)),
    );
    if (target) return target.eventId;
  }
  if (lead.stop) {
    const exact = events.find(
      (ev) => ev.resolved.booking.id === lead.resolved.booking.id && ev.stop?.id === lead.stop?.id,
    );
    if (exact) return exact.eventId;
  }

  const activeMatch = events.find(
    (ev) => ev.resolved.booking.id === lead.resolved.booking.id && ev.bucket !== "past",
  );
  if (activeMatch) return activeMatch.eventId;

  const fallback = events.find((ev) => ev.resolved.booking.id === lead.resolved.booking.id);
  return fallback?.eventId ?? null;
}

/**
 * Only offer the "Mine" filter when it actually helps distinguish the current
 * traveler's passes from the full trip list.
 */
export function shouldOfferMineFilter(
  resolvedBookings: readonly ResolvedBooking[],
  currentUserId: string | null,
  memberCount: number,
): boolean {
  if (resolvedBookings.length === 0 || !currentUserId) return false;
  const mineCount = resolvedBookings.filter((entry) =>
    matchesBookingsFilter(entry, "mine", currentUserId),
  ).length;
  if (mineCount > 0 && mineCount < resolvedBookings.length) return true;
  if (memberCount > 1 && mineCount === 0 && resolvedBookings.some((entry) =>
    entry.tickets.some((ticket) => ticket.holderIds.some((id) => id !== currentUserId)),
  )) {
    return true;
  }
  return false;
}
