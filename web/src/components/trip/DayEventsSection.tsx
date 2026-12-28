import type {
  ItineraryStop,
  RouteMode,
  TripBooking,
  TripSnapshot,
  TripStay,
  TripTransport,
} from "../../api/types";
import { diffIsoDays, formatMomentInline } from "../../lib/dates";
import {
  deriveDayStayEvents,
  deriveDayTransportEvents,
  formatStayNights,
  formatTransportModeLabel,
  resolveDayOrigin,
  type DayTransportSegmentEntry,
  type ResolvedDayOrigin,
} from "../../lib/dayOrigin";
import { buildDirectionsHandoff } from "../../lib/maps";
import { useTheme } from "../../lib/theme";
import {
  AlertIcon,
  BedIcon,
  DirectionsIcon,
  MapPinIcon,
  TicketIcon,
  TransportModeIcon,
} from "../Icons";

export interface DayEventsSectionProps {
  snapshot: TripSnapshot;
  dayDate: string;
  stopsOnDay: ItineraryStop[];
  tripZone?: string | null;
  tripBookings?: TripBooking[];
  plannedFirstMode?: RouteMode;
  canEdit?: boolean;
  onChangeOrigin?: (dayDate: string, resolved: ResolvedDayOrigin) => void;
  onOpenStay?: (stay: TripStay) => void;
  onOpenTransport?: (transport: TripTransport) => void;
  onOpenBooking?: (bookingId: string) => void;
}

/**
 * Compact derived day rows for stays (morning origin, check-in, check-out)
 * and visible multi-segment transportation (departures & overnight arrivals).
 * Never duplicates stops and never treats stay check-out time as departure time.
 */
export function DayEventsTopSection({
  snapshot,
  dayDate,
  stopsOnDay,
  tripZone,
  tripBookings = [],
  plannedFirstMode = "walking",
  canEdit = true,
  onChangeOrigin,
  onOpenStay,
  onOpenTransport,
  onOpenBooking,
}: DayEventsSectionProps) {
  const { directionsProvider } = useTheme();
  const origin = resolveDayOrigin(snapshot, dayDate);
  const stayEvents = deriveDayStayEvents(snapshot.stays, dayDate);
  const transportEvents = deriveDayTransportEvents(snapshot.transports, dayDate);

  const firstStop = stopsOnDay[0];
  const firstStopLocation = firstStop?.location ?? firstStop?.arrivalLocation ?? null;
  const directionsToFirst =
    origin.location && firstStopLocation
      ? buildDirectionsHandoff(
          firstStopLocation,
          origin.location,
          plannedFirstMode,
          directionsProvider,
        )
      : null;

  const findBookingForStay = (stayId: string) =>
    tripBookings.find((b) => (b.stayIds ?? []).includes(stayId));
  const findBookingForTransport = (transportId: string) =>
    tripBookings.find((b) => (b.transportIds ?? []).includes(transportId));

  const showOriginRow =
    origin.source !== "none" &&
    origin.source !== "override_none" &&
    Boolean(origin.label);

  const showUnsetOrigin =
    canEdit && Boolean(onChangeOrigin) &&
    (origin.source === "override_none" ||
      (origin.source === "none" && (snapshot.stays?.length || snapshot.transports?.length) && stopsOnDay.length > 0));

  const hasAny =
    showOriginRow ||
    showUnsetOrigin ||
    transportEvents.overnightArrivals.length > 0 ||
    stayEvents.checkOuts.length > 0 ||
    transportEvents.departures.length > 0 ||
    stayEvents.checkIns.length > 0;

  if (!hasAny) return null;

  return (
    <div className="day-continuations-list" data-day-events-top={dayDate}>
      {/* Morning starting origin row */}
      {showOriginRow && (
        <div className="day-continuation day-continuation--origin" data-origin-source={origin.source}>
          <button
            type="button"
            className="day-continuation-main"
            onClick={() => {
              if (origin.stay && onOpenStay) onOpenStay(origin.stay);
              else if (origin.arrival && onOpenTransport) onOpenTransport(origin.arrival.transport);
              else if (canEdit && onChangeOrigin) onChangeOrigin(dayDate, origin);
            }}
          >
            <span className="day-continuation-icon" aria-hidden="true">
              {origin.source === "overnight_arrival" && origin.arrival ? (
                <TransportModeIcon
                  mode={origin.arrival.segment.mode ?? origin.arrival.transport.mode}
                  size={15}
                />
              ) : origin.stay ? (
                <BedIcon size={15} />
              ) : (
                <MapPinIcon size={15} />
              )}
            </span>
            <span className="day-continuation-copy">
              <span className="day-continuation-kicker">
                {origin.source === "overnight_arrival"
                  ? "Morning arrival"
                  : origin.isOverridden
                    ? "Starting point (custom)"
                    : "Morning starting point"}
                {origin.isTentative ? " · Tentative" : ""}
              </span>
              <strong className="day-continuation-title">
                Starting from {origin.label}
              </strong>
              {(origin.location?.address || origin.hasOverlap) && (
                <span className="day-continuation-meta">
                  {[
                    origin.location?.address,
                    origin.hasOverlap
                      ? `${origin.overlappingStays.length} overlapping stays - choose starting point`
                      : null,
                  ]
                    .filter(Boolean)
                    .join(" · ")}
                </span>
              )}
            </span>
          </button>

          <div style={{ display: "inline-flex", alignItems: "center", gap: 6, flexShrink: 0 }}>
            {directionsToFirst && (
              <a
                href={directionsToFirst.url}
                target="_blank"
                rel="noopener noreferrer"
                className="stop-ticket-pill"
                aria-label={`${directionsToFirst.label} from ${origin.label} to ${firstStop?.title ?? "first stop"}`}
              >
                <DirectionsIcon size={13} />
                <span>{directionsToFirst.label}</span>
              </a>
            )}
            {canEdit && onChangeOrigin && (
              <button
                type="button"
                className="stop-ticket-pill"
                onClick={() => onChangeOrigin(dayDate, origin)}
              >
                <span>Change</span>
              </button>
            )}
          </div>
        </div>
      )}

      {showUnsetOrigin && (
        <div className="day-continuation day-continuation--origin">
          <div className="day-continuation-main" style={{ cursor: "default" }}>
            <span className="day-continuation-icon" aria-hidden="true">
              <MapPinIcon size={15} />
            </span>
            <span className="day-continuation-copy">
              <span className="day-continuation-kicker">
                {origin.source === "override_none" ? "Starting point hidden for this day" : "No starting point set"}
              </span>
            </span>
          </div>
          <button
            type="button"
            className="stop-ticket-pill"
            onClick={() => onChangeOrigin?.(dayDate, origin)}
          >
            <span>Change</span>
          </button>
        </div>
      )}

      {/* Overnight arrivals landing on this day */}
      {transportEvents.overnightArrivals.map((entry) => (
        <TransportEventRow
          key={`arr:${entry.segment.id}`}
          entry={entry}
          kind="arrival"
          tripZone={tripZone}
          booking={findBookingForTransport(entry.transport.id)}
          onOpenTransport={onOpenTransport}
          onOpenBooking={onOpenBooking}
        />
      ))}

      {/* Checkout rows (informational; never treated as departure time) */}
      {stayEvents.checkOuts.map((stay) => {
        const booking = findBookingForStay(stay.id);
        const showZone = Boolean(stay.timeZone && stay.timeZone !== tripZone);
        const timeText =
          stay.checkOutDate && stay.checkOutTime
            ? formatMomentInline(
                { date: stay.checkOutDate, time: stay.checkOutTime, timeZone: stay.timeZone },
                false,
                showZone,
              )
            : null;
        return (
          <div key={`checkout:${stay.id}`} className="day-continuation day-continuation--checkout">
            <button
              type="button"
              className="day-continuation-main"
              onClick={() => onOpenStay?.(stay)}
            >
              <span className="day-continuation-icon" aria-hidden="true">
                <BedIcon size={15} />
              </span>
              <span className="day-continuation-copy">
                <span className="day-continuation-kicker tabular">
                  {timeText ? `Check-out ${timeText}` : "Check-out"}
                  {stay.tentative ? " · Tentative" : ""}
                </span>
                <strong className="day-continuation-title">{stay.title}</strong>
                {stay.location?.address && (
                  <span className="day-continuation-meta">{stay.location.address}</span>
                )}
              </span>
            </button>
            {booking && onOpenBooking && (
              <button
                type="button"
                className="stop-ticket-pill"
                onClick={() => onOpenBooking(booking.id)}
              >
                <TicketIcon size={13} />
                <span>Booking</span>
              </button>
            )}
          </div>
        );
      })}

      {/* Visible transportation departures on this day */}
      {transportEvents.departures.map((entry) => (
        <TransportEventRow
          key={`dep:${entry.segment.id}`}
          entry={entry}
          kind="departure"
          tripZone={tripZone}
          booking={findBookingForTransport(entry.transport.id)}
          onOpenTransport={onOpenTransport}
          onOpenBooking={onOpenBooking}
        />
      ))}

      {/* Stay check-ins on this day */}
      {stayEvents.checkIns.map((stay) => {
        const booking = findBookingForStay(stay.id);
        const showZone = Boolean(stay.timeZone && stay.timeZone !== tripZone);
        const timeText =
          stay.checkInDate && stay.checkInTime
            ? formatMomentInline(
                { date: stay.checkInDate, time: stay.checkInTime, timeZone: stay.timeZone },
                false,
                showZone,
              )
            : null;
        const nights = formatStayNights(stay.checkInDate, stay.checkOutDate);
        return (
          <div key={`checkin:${stay.id}`} className="day-continuation day-continuation--staying">
            <button
              type="button"
              className="day-continuation-main"
              onClick={() => onOpenStay?.(stay)}
            >
              <span className="day-continuation-icon" aria-hidden="true">
                {stay.needsReview ? <AlertIcon size={15} /> : <BedIcon size={15} />}
              </span>
              <span className="day-continuation-copy">
                <span className="day-continuation-kicker tabular">
                  {timeText ? `Check-in ${timeText}` : "Check-in"}
                  {nights ? ` · ${nights}` : ""}
                  {stay.tentative ? " · Tentative" : ""}
                  {stay.needsReview ? " · Needs review" : ""}
                </span>
                <strong className="day-continuation-title">{stay.title}</strong>
                {(stay.location?.address || (stay.location?.name && stay.location.name !== stay.title)) && (
                  <span className="day-continuation-meta">
                    {stay.location.address || stay.location.name}
                  </span>
                )}
              </span>
            </button>
            {booking && onOpenBooking && (
              <button
                type="button"
                className="stop-ticket-pill"
                onClick={() => onOpenBooking(booking.id)}
              >
                <TicketIcon size={13} />
                <span>Booking</span>
              </button>
            )}
          </div>
        );
      })}
    </div>
  );
}

function TransportEventRow({
  entry,
  kind,
  tripZone,
  booking,
  onOpenTransport,
  onOpenBooking,
}: {
  entry: DayTransportSegmentEntry;
  kind: "departure" | "arrival";
  tripZone?: string | null;
  booking?: TripBooking;
  onOpenTransport?: (transport: TripTransport) => void;
  onOpenBooking?: (bookingId: string) => void;
}) {
  const { transport, segment, segmentIndex, segmentCount } = entry;
  const effectiveMode = segment.mode ?? transport.mode;
  const modeLabel = formatTransportModeLabel(
    effectiveMode,
    segment.customModeLabel ?? transport.customModeLabel,
  );
  const depZoneDiff = Boolean(segment.departureTimeZone && segment.departureTimeZone !== tripZone);
  const arrZoneDiff = Boolean(segment.arrivalTimeZone && segment.arrivalTimeZone !== tripZone);
  const depText =
    segment.departureDate && segment.departureTime
      ? formatMomentInline(
          {
            date: segment.departureDate,
            time: segment.departureTime,
            timeZone: segment.departureTimeZone,
          },
          false,
          depZoneDiff,
        )
      : null;
  const arrText =
    segment.arrivalDate && segment.arrivalTime
      ? formatMomentInline(
          {
            date: segment.arrivalDate,
            time: segment.arrivalTime,
            timeZone: segment.arrivalTimeZone,
          },
          false,
          arrZoneDiff,
        )
      : null;

  const dayDiff =
    segment.departureDate && segment.arrivalDate
      ? diffIsoDays(segment.departureDate, segment.arrivalDate)
      : null;
  const offsetBadge = dayDiff && dayDiff > 0 ? `+${dayDiff}d` : null;

  const kicker =
    kind === "arrival"
      ? [arrText ? `Arrives ${arrText}` : "Arrival", modeLabel].join(" · ")
      : [
          modeLabel,
          depText && arrText
            ? `${depText} -> ${arrText}${offsetBadge ? ` (${offsetBadge})` : ""}`
            : depText || arrText,
          segmentCount > 1 ? `Leg ${segmentIndex + 1}/${segmentCount}` : null,
        ]
          .filter(Boolean)
          .join(" · ");

  const routeText =
    segment.departureLocation?.name && segment.arrivalLocation?.name
      ? `${segment.departureLocation.name} -> ${segment.arrivalLocation.name}`
      : segment.arrivalLocation?.name || segment.departureLocation?.name || null;

  const carrierText = [segment.carrier, segment.serviceNumber].filter(Boolean).join(" ");

  return (
    <div className={`day-continuation day-continuation--${kind === "arrival" ? "arrival" : "transport"}`}>
      <button
        type="button"
        className="day-continuation-main"
        onClick={() => onOpenTransport?.(transport)}
      >
        <span className="day-continuation-icon" aria-hidden="true">
          <TransportModeIcon mode={effectiveMode} size={15} />
        </span>
        <span className="day-continuation-copy">
          <span className="day-continuation-kicker tabular">{kicker}</span>
          <strong className="day-continuation-title">{transport.title}</strong>
          {(routeText || carrierText) && (
            <span className="day-continuation-meta">
              {[routeText, carrierText].filter(Boolean).join(" · ")}
            </span>
          )}
        </span>
      </button>
      {booking && onOpenBooking && (
        <button
          type="button"
          className="stop-ticket-pill"
          onClick={() => onOpenBooking(booking.id)}
        >
          <TicketIcon size={13} />
          <span>Booking</span>
        </button>
      )}
    </div>
  );
}
