import {
  normalizeBookingCategory,
  type BookingCategory,
  type ItineraryStop,
  type LocalMoment,
  type Ticket,
  type TripBooking,
  type TripMember,
  type TripSnapshot,
  type TripStay,
  type TripTransport,
  type TripTransportSegment,
  type UserSummary,
} from "../../api/types";
import {
  compareLocalMoments,
  diffIsoDays,
  formatLocalDateLong,
  formatMomentInline,
  formatStopSchedule,
  getTodayIsoDate,
  getBrowserTimeZone,
  zonedWallClockToEpochMs,
  isoDateToUtcDate,
  parseIsoDateParts,
  type TripDaySlot,
} from "../../lib/dates";

export type BookingsFilter = "all" | "mine" | "transport" | "stays" | "activities";

export type TicketMediaType = "application/pdf" | "image/jpeg" | "image/png";

export const MAX_TICKET_FILE_BYTES = 8 * 1024 * 1024; // 8 MiB

export const ALLOWED_TICKET_MEDIA_TYPES: readonly TicketMediaType[] = [
  "application/pdf",
  "image/jpeg",
  "image/png",
] as const;

export interface IndexedStop {
  stop: ItineraryStop;
  dayNumber: number | null;
  slotDate: string;
}

export interface DisplayBooking {
  id: string;
  title: string;
  category: BookingCategory;
  stopIds: string[];
  stayIds: string[];
  transportIds: string[];
  provider: string | null;
  referenceCode: string | null;
  url: string | null;
  notes: string | null;
  start?: LocalMoment;
  end?: LocalMoment;
  isLegacy: boolean;
  /** Original TripBooking when backed by the bookings endpoint. */
  sourceBooking?: TripBooking;
}

export interface BookingScheduleDiscrepancy {
  stop: ItineraryStop;
  bookedText: string;
  plannedText: string;
}

export interface ResolvedBooking {
  booking: DisplayBooking;
  linkedStops: IndexedStop[];
  linkedStays: TripStay[];
  linkedTransports: TripTransport[];
  tickets: Ticket[];
  effectiveStartDate: string | null;
  effectiveEndDate: string | null;
  effectiveSortTime: string;
  bucket: "today" | "upcoming" | "unscheduled" | "past";
  discrepancies: BookingScheduleDiscrepancy[];
}

export interface NextRelevantTicket {
  ticket: Ticket;
  resolved: ResolvedBooking;
  stop?: ItineraryStop;
  stay?: TripStay;
  transport?: TripTransport;
  segment?: TripTransportSegment;
}

export function buildStopIndex(
  daySlots: TripDaySlot[],
  snapshot?: TripSnapshot,
): Map<string, IndexedStop> {
  const index = new Map<string, IndexedStop>();
  for (const slot of daySlots) {
    for (const stop of slot.stops) {
      index.set(stop.id, {
        stop,
        dayNumber: slot.dayNumber,
        slotDate: slot.date,
      });
    }
  }
  if (snapshot) {
    for (const day of snapshot.days) {
      for (const stop of day.stops) {
        if (!index.has(stop.id)) {
          index.set(stop.id, {
            stop,
            dayNumber: null,
            slotDate: day.date,
          });
        }
      }
    }
  }
  return index;
}

export function normalizeDisplayBookings(
  daySlots: TripDaySlot[],
  snapshot?: TripSnapshot,
): { bookings: DisplayBooking[]; isLegacyMode: boolean } {
  if (snapshot && Array.isArray(snapshot.bookings)) {
    const bookings: DisplayBooking[] = snapshot.bookings.map((item) => ({
        id: item.id,
        title: item.title,
        category: normalizeBookingCategory(item.category),
        stopIds: [...item.stopIds],
        stayIds: [...(item.stayIds ?? [])],
        transportIds: [...(item.transportIds ?? [])],
        provider: item.provider ?? null,
        referenceCode: item.referenceCode ?? null,
        url: item.url ?? null,
        notes: item.notes ?? null,
        start: item.start,
        end: item.end,
        isLegacy: false,
        sourceBooking: item,
      }));

    // A stay or journey can exist before a confirmation or pass is attached.
    const linkedStays = new Set(bookings.flatMap((booking) => booking.stayIds));
    const linkedTransports = new Set(bookings.flatMap((booking) => booking.transportIds));
    function addStandalone(item: TripStay | TripTransport, category: "stay" | "transport") {
      bookings.push({
        id: `${category}:${item.id}`,
        category,
        title: item.title,
        stopIds: [],
        stayIds: category === "stay" ? [item.id] : [],
        transportIds: category === "transport" ? [item.id] : [],
        provider: null,
        referenceCode: null,
        url: null,
        notes: item.notes ?? null,
        isLegacy: false,
      });
    }
    for (const stay of snapshot.stays ?? []) {
      if (!linkedStays.has(stay.id)) addStandalone(stay, "stay");
    }
    for (const transport of snapshot.transports ?? []) {
      if (!linkedTransports.has(transport.id)) addStandalone(transport, "transport");
    }
    return { bookings, isLegacyMode: false };
  }

  // Legacy fallback: aggregate stop.bookings from daySlots (or snapshot.days).
  const legacyItems: DisplayBooking[] = [];
  const seenIds = new Set<string>();
  const sourceStops: ItineraryStop[] =
    daySlots.length > 0
      ? daySlots.flatMap((slot) => slot.stops)
      : (snapshot?.days.flatMap((day) => day.stops) ?? []);

  for (const stop of sourceStops) {
    for (const ref of stop.bookings) {
      const uniqueId = seenIds.has(ref.id) ? `${stop.id}:${ref.id}` : ref.id;
      seenIds.add(uniqueId);
      legacyItems.push({
        id: uniqueId,
        title: stop.title,
        category: normalizeBookingCategory(stop.category),
        stopIds: [stop.id],
        stayIds: [],
        transportIds: [],
        provider: ref.provider ?? null,
        referenceCode: ref.referenceCode,
        url: ref.url ?? null,
        notes: ref.notes ?? null,
        start: stop.start ?? undefined,
        end: stop.end ?? undefined,
        isLegacy: true,
      });
    }
  }

  return {
    isLegacyMode: true,
    bookings: legacyItems,
  };
}

function compareStopsChronologically(a: IndexedStop, b: IndexedStop): number {
  const dateA = a.stop.start?.date ?? a.stop.dayDate;
  const dateB = b.stop.start?.date ?? b.stop.dayDate;
  if (dateA !== dateB) return dateA.localeCompare(dateB);
  const timeA = a.stop.start?.time ?? "99:99";
  const timeB = b.stop.start?.time ?? "99:99";
  if (timeA !== timeB) return timeA.localeCompare(timeB);
  return a.stop.position - b.stop.position;
}

export function detectScheduleDiscrepancies(
  booking: DisplayBooking,
  linkedStops: IndexedStop[],
): BookingScheduleDiscrepancy[] {
  if (booking.isLegacy || (!booking.start && !booking.end) || linkedStops.length === 0) {
    return [];
  }

  const ordered = [...linkedStops].sort(compareStopsChronologically);
  const discrepancies: BookingScheduleDiscrepancy[] = [];

  if (ordered.length === 1) {
    const stop = ordered[0]!.stop;
    const mismatchStartDate = Boolean(booking.start && booking.start.date !== stop.dayDate);
    const mismatchStartTime = Boolean(
      booking.start &&
        stop.start &&
        (booking.start.date !== stop.start.date || booking.start.time !== stop.start.time),
    );
    const mismatchEnd = Boolean(
      booking.end &&
        stop.end &&
        (booking.end.date !== stop.end.date || booking.end.time !== stop.end.time),
    );

    if (mismatchStartDate || mismatchStartTime || mismatchEnd) {
      const bookedParts = [
        booking.start ? formatMomentInline(booking.start, true, Boolean(booking.start.timeZone)) : null,
        booking.end ? formatMomentInline(booking.end, true, Boolean(booking.end.timeZone)) : null,
      ].filter(Boolean);
      const plannedParts = [
        stop.start
          ? formatMomentInline(stop.start, true, Boolean(stop.start.timeZone))
          : formatLocalDateShort(stop.dayDate),
        stop.end ? formatMomentInline(stop.end, true, Boolean(stop.end.timeZone)) : null,
      ].filter(Boolean);
      discrepancies.push({
        stop,
        bookedText: bookedParts.join(" - "),
        plannedText: plannedParts.join(" - "),
      });
    }
    return discrepancies;
  }

  // Multi-stop reservation (for example outbound + return flights):
  // Compare confirmed start against earliest stop and confirmed end against latest stop.
  const firstStop = ordered[0]!.stop;
  const lastStop = ordered[ordered.length - 1]!.stop;

  if (booking.start) {
    const startDateMismatch = booking.start.date !== firstStop.dayDate;
    const startTimeMismatch = Boolean(
      firstStop.start &&
        (booking.start.date !== firstStop.start.date || booking.start.time !== firstStop.start.time),
    );
    if (startDateMismatch || startTimeMismatch) {
      discrepancies.push({
        stop: firstStop,
        bookedText: formatMomentInline(booking.start, true, Boolean(booking.start.timeZone)),
        plannedText: firstStop.start
          ? formatMomentInline(firstStop.start, true, Boolean(firstStop.start.timeZone))
          : formatLocalDateShort(firstStop.dayDate),
      });
    }
  }

  if (booking.end) {
    const lastPlannedEnd = lastStop.end ?? lastStop.start;
    const endDateMismatch = booking.end.date !== (lastPlannedEnd?.date ?? lastStop.dayDate);
    const endTimeMismatch = Boolean(
      lastPlannedEnd &&
        (booking.end.date !== lastPlannedEnd.date || booking.end.time !== lastPlannedEnd.time),
    );
    if ((endDateMismatch || endTimeMismatch) && !discrepancies.some((item) => item.stop.id === lastStop.id)) {
      discrepancies.push({
        stop: lastStop,
        bookedText: formatMomentInline(booking.end, true, Boolean(booking.end.timeZone)),
        plannedText: lastPlannedEnd
          ? formatMomentInline(lastPlannedEnd, true, Boolean(lastPlannedEnd.timeZone))
          : formatLocalDateShort(lastStop.dayDate),
      });
    }
  }

  return discrepancies;
}

export function resolveBookings(
  bookings: DisplayBooking[],
  stopIndex: Map<string, IndexedStop>,
  tickets: Ticket[],
  todayIso: string = getTodayIsoDate(),
  stays: readonly TripStay[] = [],
  transports: readonly TripTransport[] = [],
): ResolvedBooking[] {
  const stayById = new Map<string, TripStay>();
  for (const stay of stays) stayById.set(stay.id, stay);
  const transportById = new Map<string, TripTransport>();
  for (const transport of transports) transportById.set(transport.id, transport);

  const ticketsByBooking = new Map<string, Ticket[]>();
  for (const ticket of tickets) {
    const list = ticketsByBooking.get(ticket.bookingId) ?? [];
    list.push(ticket);
    ticketsByBooking.set(ticket.bookingId, list);
  }

  const resolved: ResolvedBooking[] = bookings.map((booking) => {
    const linkedStops = booking.stopIds
      .map((stopId) => stopIndex.get(stopId))
      .filter((entry): entry is IndexedStop => Boolean(entry))
      .sort(compareStopsChronologically);

    const linkedStays = booking.stayIds
      .map((stayId) => stayById.get(stayId))
      .filter((stay): stay is TripStay => Boolean(stay))
      .sort((a, b) => (a.checkInDate ?? "9999-99-99").localeCompare(b.checkInDate ?? "9999-99-99"));

    const linkedTransports = booking.transportIds
      .map((transportId) => transportById.get(transportId))
      .filter((transport): transport is TripTransport => Boolean(transport))
      .sort((a, b) =>
        (a.segments[0]?.departureDate ?? "9999-99-99").localeCompare(
          b.segments[0]?.departureDate ?? "9999-99-99",
        ),
      );

    const startCandidates: string[] = [];
    const endCandidates: string[] = [];

    if (booking.start?.date) startCandidates.push(booking.start.date);
    if (booking.end?.date) endCandidates.push(booking.end.date);

    for (const linked of linkedStops) {
      startCandidates.push(linked.stop.start?.date ?? linked.stop.dayDate);
      endCandidates.push(linked.stop.end?.date ?? linked.stop.start?.date ?? linked.stop.dayDate);
    }
    for (const stay of linkedStays) {
      if (stay.checkInDate) startCandidates.push(stay.checkInDate);
      if (stay.checkOutDate) endCandidates.push(stay.checkOutDate);
      else if (stay.checkInDate) endCandidates.push(stay.checkInDate);
    }
    for (const transport of linkedTransports) {
      for (const seg of transport.segments) {
        if (seg.departureDate) startCandidates.push(seg.departureDate);
        if (seg.arrivalDate) endCandidates.push(seg.arrivalDate);
        else if (seg.departureDate) endCandidates.push(seg.departureDate);
      }
    }

    startCandidates.sort();
    endCandidates.sort();

    const effectiveStartDate = startCandidates[0] ?? null;
    const effectiveEndDate = endCandidates[endCandidates.length - 1] ?? effectiveStartDate;
    const effectiveSortTime =
      booking.start?.time ??
      linkedStops[0]?.stop.start?.time ??
      linkedTransports[0]?.segments[0]?.departureTime ??
      linkedStays[0]?.checkInTime ??
      "99:99";

    let bucket: ResolvedBooking["bucket"];
    if (!effectiveStartDate) {
      bucket = "unscheduled";
    } else if (effectiveEndDate && effectiveEndDate < todayIso) {
      bucket = "past";
    } else if (effectiveStartDate === todayIso) {
      bucket = "today";
    } else {
      bucket = "upcoming";
    }

    return {
      booking,
      linkedStops,
      linkedStays,
      linkedTransports,
      tickets: ticketsByBooking.get(booking.id) ?? [],
      effectiveStartDate,
      effectiveEndDate,
      effectiveSortTime,
      bucket,
      discrepancies: detectScheduleDiscrepancies(booking, linkedStops),
    };
  });

  resolved.sort((a, b) => {
    const dateA = a.effectiveStartDate ?? "9999-99-99";
    const dateB = b.effectiveStartDate ?? "9999-99-99";
    if (dateA !== dateB) return dateA.localeCompare(dateB);
    if (a.effectiveSortTime !== b.effectiveSortTime) {
      return a.effectiveSortTime.localeCompare(b.effectiveSortTime);
    }
    return a.booking.title.localeCompare(b.booking.title);
  });

  return resolved;
}

export function canOpenTicket(ticket: Ticket, currentUserId: string | null): boolean {
  return Boolean(currentUserId && (ticket.uploaderId === currentUserId || ticket.recipientIds.includes(currentUserId)));
}

export function isTicketForUser(ticket: Ticket, currentUserId: string | null): boolean {
  return canOpenTicket(ticket, currentUserId) &&
    (ticket.holderIds.length === 0 || ticket.holderIds.includes(currentUserId!));
}

export function matchesBookingsFilter(
  entry: ResolvedBooking,
  filter: BookingsFilter,
  currentUserId: string | null,
): boolean {
  switch (filter) {
    case "all":
      return true;
    case "mine":
      return entry.tickets.some((ticket) => isTicketForUser(ticket, currentUserId));
    case "transport":
      return entry.booking.category === "transport";
    case "stays":
      return entry.booking.category === "stay";
    case "activities":
      return (
        entry.booking.category === "activity" ||
        entry.booking.category === "food" ||
        entry.booking.category === "other"
      );
  }
}

export function pickRelevantTickets(
  entries: ResolvedBooking[],
  currentUserId: string | null,
  now = Date.now(),
  tripZone = getBrowserTimeZone(),
  stopId?: string,
): NextRelevantTicket[] {
  const instant = (moment: LocalMoment | undefined | null) =>
    moment ? zonedWallClockToEpochMs({ ...moment, timeZone: moment.timeZone || tripZone }) : null;
  const eventWindow = (date: string, start?: LocalMoment | null, end?: LocalMoment | null) => ({
    start: instant(start ?? { date, time: "00:00", timeZone: end?.timeZone }) ?? Number.POSITIVE_INFINITY,
    end: instant(end ?? start ?? { date, time: "23:59", timeZone: null }) ?? Number.NEGATIVE_INFINITY,
  });

  const candidates = entries.flatMap((resolved) => resolved.tickets.flatMap((ticket) => {
    if (!isTicketForUser(ticket, currentUserId)) return [];
    if ((ticket.validFrom && now < Date.parse(ticket.validFrom)) ||
        (ticket.validUntil && now >= Date.parse(ticket.validUntil))) return [];
    if (stopId && ticket.stopId && ticket.stopId !== stopId) return [];

    const hasExplicitTarget = Boolean(
      ticket.stopId || ticket.stayId || ticket.transportId || ticket.transportSegmentId,
    );

    const windows: Array<
      ReturnType<typeof eventWindow> & {
        stop?: ItineraryStop;
        stay?: TripStay;
        transport?: TripTransport;
        segment?: TripTransportSegment;
      }
    > = [];

    if (!ticket.stayId && !ticket.transportId && !ticket.transportSegmentId) {
      const linked = resolved.linkedStops.filter(({ stop }) => (
        (!stopId || stop.id === stopId) && (!ticket.stopId || stop.id === ticket.stopId)
      ));
      for (const { stop } of linked) {
        windows.push({ ...eventWindow(stop.dayDate, stop.start, stop.end), stop });
      }
    }

    if (!stopId && !ticket.stopId && !ticket.transportId && !ticket.transportSegmentId) {
      const matchingStays = resolved.linkedStays.filter(
        (stay) => !ticket.stayId || stay.id === ticket.stayId,
      );
      for (const stay of matchingStays) {
        const startDate = stay.checkInDate ?? stay.checkOutDate;
        if (!startDate) continue;
        const startMoment = stay.checkInDate && stay.checkInTime
          ? { date: stay.checkInDate, time: stay.checkInTime, timeZone: stay.timeZone }
          : null;
        const endDate = stay.checkOutDate ?? startDate;
        const endMoment = stay.checkOutDate && stay.checkOutTime
          ? { date: stay.checkOutDate, time: stay.checkOutTime, timeZone: stay.timeZone }
          : { date: endDate, time: "23:59", timeZone: stay.timeZone };
        windows.push({ ...eventWindow(startDate, startMoment, endMoment), stay });
      }
    }

    if (!stopId && !ticket.stopId && !ticket.stayId) {
      const matchingTransports = resolved.linkedTransports.filter(
        (transport) => !ticket.transportId || transport.id === ticket.transportId,
      );
      for (const transport of matchingTransports) {
        const segments = transport.segments.filter(
          (seg) => !ticket.transportSegmentId || seg.id === ticket.transportSegmentId,
        );
        for (const seg of segments) {
          const depDate = seg.departureDate ?? seg.arrivalDate;
          if (!depDate) continue;
          const startMoment = seg.departureDate && seg.departureTime
            ? { date: seg.departureDate, time: seg.departureTime, timeZone: seg.departureTimeZone }
            : null;
          const arrDate = seg.arrivalDate ?? depDate;
          const endMoment = seg.arrivalDate && seg.arrivalTime
            ? { date: seg.arrivalDate, time: seg.arrivalTime, timeZone: seg.arrivalTimeZone }
            : { date: arrDate, time: "23:59", timeZone: seg.arrivalTimeZone ?? seg.departureTimeZone };
          windows.push({ ...eventWindow(depDate, startMoment, endMoment), transport, segment: seg });
        }
      }
    }

    const bookingDate = resolved.booking.start?.date ?? resolved.booking.end?.date;
    if (windows.length === 0 && !hasExplicitTarget && !stopId && bookingDate) {
      windows.push({ ...eventWindow(bookingDate, resolved.booking.start, resolved.booking.end) });
    }
    const next = windows.filter((window) => window.end >= now).sort((a, b) => a.start - b.start)[0];
    if (!next) return [];
    return [{
      ticket,
      resolved,
      stop: next.stop,
      stay: next.stay,
      transport: next.transport,
      segment: next.segment,
      holder: ticket.holderIds.length === 0 ? 1 : 0,
      start: next.start,
      specificity: hasExplicitTarget ? 0 : 1,
    }];
  }));
  const compare = (a: typeof candidates[number], b: typeof candidates[number]) =>
    a.holder - b.holder || a.start - b.start || a.specificity - b.specificity;
  candidates.sort(compare);
  return candidates.filter((candidate) => compare(candidate, candidates[0]!) === 0);
}

const weekdayShortDayMonth = new Intl.DateTimeFormat("en-GB", {
  weekday: "short",
  day: "numeric",
  month: "short",
  timeZone: "UTC",
});

const weekdayLongDayMonth = new Intl.DateTimeFormat("en-GB", {
  weekday: "long",
  day: "numeric",
  month: "short",
  timeZone: "UTC",
});

const dayMonthFormatter = new Intl.DateTimeFormat("en-GB", {
  day: "numeric",
  month: "short",
  timeZone: "UTC",
});

export function formatLocalDateShort(isoDate: string): string {
  const utc = isoDateToUtcDate(isoDate);
  if (!utc) return isoDate;
  return weekdayShortDayMonth.format(utc);
}

export function formatTodayGroupHeading(isoDate: string): string {
  const utc = isoDateToUtcDate(isoDate);
  if (!utc) return `Today · ${isoDate}`;
  return `Today · ${weekdayLongDayMonth.format(utc)}`;
}

export function formatCompactDateSpan(startDate: string, endDate: string): string {
  const startUtc = isoDateToUtcDate(startDate);
  const endUtc = isoDateToUtcDate(endDate);
  if (!startUtc || !endUtc) return `${startDate} - ${endDate}`;
  if (startDate === endDate) return dayMonthFormatter.format(startUtc);

  const startParts = parseIsoDateParts(startDate);
  const endParts = parseIsoDateParts(endDate);
  if (startParts && endParts && startParts.year === endParts.year && startParts.month === endParts.month) {
    const monthName = new Intl.DateTimeFormat("en-GB", {
      month: "short",
      timeZone: "UTC",
    }).format(startUtc);
    return `${startParts.day}-${endParts.day} ${monthName}`;
  }
  return `${dayMonthFormatter.format(startUtc)} - ${dayMonthFormatter.format(endUtc)}`;
}

export function formatBookingSummaryLine(
  resolved: ResolvedBooking,
  tripZone?: string | null,
): string {
  const { booking, linkedStops } = resolved;
  const parts: string[] = [];

  if (booking.category === "stay" && resolved.effectiveStartDate && resolved.effectiveEndDate) {
    const nights = diffIsoDays(resolved.effectiveStartDate, resolved.effectiveEndDate);
    if (nights !== null && nights > 0) {
      parts.push(formatCompactDateSpan(resolved.effectiveStartDate, resolved.effectiveEndDate));
      parts.push(`${nights} ${nights === 1 ? "night" : "nights"}`);
      return parts.join(" · ");
    }
  }

  const startMoment = booking.start ?? linkedStops[0]?.stop.start ?? null;
  const endMoment = booking.end ?? linkedStops[linkedStops.length - 1]?.stop.end ?? null;
  const baseDate = resolved.effectiveStartDate;

  if (baseDate) {
    if (resolved.bucket === "today" && startMoment) {
      parts.push(formatMomentInline(startMoment, false, Boolean(startMoment.timeZone && startMoment.timeZone !== tripZone)));
    } else if (startMoment) {
      parts.push(formatLocalDateShort(startMoment.date));
      parts.push(
        formatMomentInline(
          startMoment,
          false,
          Boolean(startMoment.timeZone && startMoment.timeZone !== tripZone),
        ),
      );
    } else {
      parts.push(formatLocalDateShort(baseDate));
    }
  }

  if (booking.provider) {
    parts.push(booking.provider);
  } else if (endMoment && startMoment && endMoment.date !== startMoment.date) {
    const schedule = formatStopSchedule(startMoment.date, startMoment, endMoment, tripZone);
    if (schedule.dayOffsetBadge) parts.push(schedule.dayOffsetBadge);
  }

  if (parts.length === 0) {
    return "Unscheduled";
  }

  return parts.join(" · ");
}

export function formatBookingSecondaryLine(resolved: ResolvedBooking): string | null {
  const { booking, linkedStops, linkedStays, linkedTransports, tickets } = resolved;
  const parts: string[] = [];
  const totalLinkedEvents = linkedStops.length + linkedStays.length + linkedTransports.length;

  if (booking.category === "transport") {
    const firstTransport = linkedTransports[0];
    const firstSeg = firstTransport?.segments[0];
    const lastSeg = firstTransport?.segments[firstTransport.segments.length - 1];
    const firstStop = linkedStops[0]?.stop;
    const fromName = firstSeg?.departureLocation?.name ?? firstStop?.location?.name;
    const toName = lastSeg?.arrivalLocation?.name ?? firstStop?.arrivalLocation?.name;
    if (fromName && toName) {
      parts.push(`${fromName} -> ${toName}`);
    } else if (fromName) {
      parts.push(fromName);
    }
    if (booking.referenceCode) {
      parts.push(parts.length > 0 ? booking.referenceCode : `Ref ${booking.referenceCode}`);
    }
  } else if (booking.category === "stay") {
    const firstStay = linkedStays[0];
    const firstStop = linkedStops[0]?.stop;
    if (firstStay?.location?.address) {
      parts.push(firstStay.location.address);
    } else if (firstStop?.location?.address) {
      parts.push(firstStop.location.address);
    } else if (booking.provider) {
      parts.push(booking.provider);
    }
  }

  if (tickets.length > 0) {
    parts.push(`${tickets.length} ${tickets.length === 1 ? "ticket" : "tickets"}`);
  } else if (totalLinkedEvents > 1) {
    parts.push(`${totalLinkedEvents} linked items`);
  } else if (totalLinkedEvents === 0 && !booking.isLegacy) {
    parts.push("Not linked to itinerary");
  }

  return parts.length > 0 ? parts.join(" · ") : null;
}

export function getMemberDisplayName(
  userId: string,
  membersById: Map<string, TripMember>,
  currentUser?: UserSummary | null,
): string {
  const member = membersById.get(userId);
  if (member) {
    return member.user.displayName?.trim() || member.user.username;
  }
  if (currentUser && currentUser.id === userId) {
    return currentUser.displayName?.trim() || currentUser.username;
  }
  return "Trip member";
}

export function getInitials(name: string): string {
  const cleaned = name.trim();
  if (!cleaned) return "?";
  const words = cleaned.split(/\s+/).filter(Boolean);
  if (words.length === 1) {
    return words[0]!.slice(0, 2).toUpperCase();
  }
  return `${words[0]![0] ?? ""}${words[1]![0] ?? ""}`.toUpperCase();
}

export function formatTicketMediaLabel(ticket: Ticket): string {
  if (ticket.mediaType === "application/pdf") return "PDF";
  if (ticket.mediaType === "image/jpeg") return "JPEG";
  if (ticket.mediaType === "image/png") return "PNG";
  if (ticket.url) return "Issuer link";
  return "Ticket";
}

export function formatFileSize(bytes?: number | null): string | null {
  if (typeof bytes !== "number" || !Number.isFinite(bytes) || bytes <= 0) return null;
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export function sanitizeHttpUrl(raw?: string | null): string | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  try {
    const parsed = new URL(trimmed);
    if ((parsed.protocol === "https:" || parsed.protocol === "http:") && !parsed.username && !parsed.password) {
      return parsed.toString();
    }
    return null;
  } catch {
    return null;
  }
}

export function validateHttpUrlInput(raw: string): { ok: true; value: string | null } | { ok: false; error: string } {
  const trimmed = raw.trim();
  if (!trimmed) return { ok: true, value: null };
  const safe = sanitizeHttpUrl(trimmed);
  if (!safe) {
    return { ok: false, error: "Enter a valid http:// or https:// link without embedded credentials." };
  }
  return { ok: true, value: safe };
}

export function inferTicketMediaType(file: File, headerBytes?: Uint8Array): TicketMediaType | null {
  const normalizedType = file.type.trim().toLowerCase();
  if (normalizedType === "application/pdf") return "application/pdf";
  if (normalizedType === "image/jpeg" || normalizedType === "image/jpg") return "image/jpeg";
  if (normalizedType === "image/png") return "image/png";

  // Reject explicitly disallowed MIME types even if extension looks deceptive.
  if (normalizedType && normalizedType !== "application/octet-stream") {
    return null;
  }

  // Fallback to magic bytes when browser omits MIME type.
  if (headerBytes && headerBytes.length >= 4) {
    if (
      headerBytes[0] === 0x25 &&
      headerBytes[1] === 0x50 &&
      headerBytes[2] === 0x44 &&
      headerBytes[3] === 0x46
    ) {
      return "application/pdf";
    }
    if (headerBytes[0] === 0xff && headerBytes[1] === 0xd8 && headerBytes[2] === 0xff) {
      return "image/jpeg";
    }
    if (
      headerBytes.length >= 8 &&
      headerBytes[0] === 0x89 &&
      headerBytes[1] === 0x50 &&
      headerBytes[2] === 0x4e &&
      headerBytes[3] === 0x47
    ) {
      return "image/png";
    }
  }

  const lowerName = file.name.toLowerCase();
  if (lowerName.endsWith(".pdf")) return "application/pdf";
  if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")) return "image/jpeg";
  if (lowerName.endsWith(".png")) return "image/png";
  return null;
}

export function bytesToBase64(bytes: Uint8Array): string {
  const chunkSize = 0x8000;
  let binary = "";
  for (let offset = 0; offset < bytes.length; offset += chunkSize) {
    const chunk = bytes.subarray(offset, offset + chunkSize);
    binary += String.fromCharCode(...chunk);
  }
  return btoa(binary);
}

export async function readAndValidateTicketFile(
  file: File,
): Promise<
  | { ok: true; mediaType: TicketMediaType; contentBase64: string; sizeBytes: number }
  | { ok: false; error: string }
> {
  if (file.size <= 0) {
    return { ok: false, error: "This file is empty. Choose a valid PDF, JPEG, or PNG file." };
  }
  if (file.size > MAX_TICKET_FILE_BYTES) {
    return { ok: false, error: "File exceeds the 8 MiB size limit." };
  }

  let buffer: ArrayBuffer;
  try {
    buffer = await file.arrayBuffer();
  } catch {
    return { ok: false, error: "Could not read the selected file." };
  }

  const bytes = new Uint8Array(buffer);
  if (bytes.byteLength <= 0) {
    return { ok: false, error: "This file is empty. Choose a valid PDF, JPEG, or PNG file." };
  }
  if (bytes.byteLength > MAX_TICKET_FILE_BYTES) {
    return { ok: false, error: "File exceeds the 8 MiB size limit." };
  }

  const mediaType = inferTicketMediaType(file, bytes.subarray(0, 12));
  if (!mediaType) {
    return { ok: false, error: "Only PDF, JPEG, and PNG files are supported." };
  }

  return {
    ok: true,
    mediaType,
    contentBase64: bytesToBase64(bytes),
    sizeBytes: bytes.byteLength,
  };
}

export function validateBookingMoments(
  start?: LocalMoment,
  end?: LocalMoment,
): string | null {
  if (start && end) {
    const diff = compareLocalMoments(start, end);
    if (diff !== null && diff < 0) {
      return "End time cannot be earlier than start time.";
    }
  }
  return null;
}

export function formatBookingDetailSchedule(
  resolved: ResolvedBooking,
  tripZone?: string | null,
): string | null {
  const { booking, linkedStops } = resolved;
  const start = booking.start ?? linkedStops[0]?.stop.start ?? null;
  const end = booking.end ?? linkedStops[linkedStops.length - 1]?.stop.end ?? null;
  const parts: string[] = [];

  if (booking.category === "stay" && resolved.effectiveStartDate && resolved.effectiveEndDate) {
    const nights = diffIsoDays(resolved.effectiveStartDate, resolved.effectiveEndDate);
    if (nights !== null && nights > 0) {
      parts.push(formatCompactDateSpan(resolved.effectiveStartDate, resolved.effectiveEndDate));
      parts.push(`${nights} ${nights === 1 ? "night" : "nights"}`);
    }
  }

  if (parts.length === 0) {
    if (start) {
      parts.push(formatLocalDateShort(start.date));
      const schedule = formatStopSchedule(start.date, start, end, tripZone);
      const timeRange = [schedule.startText, schedule.endText].filter(Boolean).join(" - ");
      if (timeRange) parts.push(timeRange);
      if (schedule.dayOffsetBadge) parts.push(schedule.dayOffsetBadge);
    } else if (resolved.effectiveStartDate) {
      parts.push(formatLocalDateLong(resolved.effectiveStartDate));
    }
  }

  if (booking.provider) {
    parts.push(booking.provider);
  }

  return parts.length > 0 ? parts.join(" · ") : null;
}

export function uniqueStrings(values: readonly string[]): string[] {
  return [...new Set(values)];
}
