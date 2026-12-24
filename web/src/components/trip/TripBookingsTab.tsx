import { useMemo, useState } from "react";
import {
  STOP_CATEGORY_LABELS,
  type BookingReference,
  type ItineraryStop,
} from "../../api/types";
import { copyTextToClipboard } from "../../lib/clipboard";
import { formatLocalDateLong, formatStopSchedule, type TripDaySlot } from "../../lib/dates";
import { coordinates } from "../../lib/maps";
import {
  CheckIcon,
  ClockIcon,
  CopyIcon,
  EditIcon,
  ExternalLinkIcon,
  MapPinIcon,
  TicketIcon,
} from "../Icons";

interface TripBookingsTabProps {
  daySlots: TripDaySlot[];
  canEdit?: boolean;
  onEditStop: (stop: ItineraryStop) => void;
  onShowOnMap: (stop: ItineraryStop) => void;
}

interface AggregatedBooking {
  booking: BookingReference;
  stop: ItineraryStop;
  dayNumber: number | null;
}

export function TripBookingsTab({
  daySlots,
  canEdit = true,
  onEditStop,
  onShowOnMap,
}: TripBookingsTabProps) {
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const bookings = useMemo<AggregatedBooking[]>(() => {
    const items: AggregatedBooking[] = [];
    for (const slot of daySlots) {
      for (const stop of slot.stops) {
        for (const booking of stop.bookings) {
          items.push({ booking, stop, dayNumber: slot.dayNumber });
        }
      }
    }
    return items;
  }, [daySlots]);

  const handleCopy = async (id: string, value: string) => {
    const ok = await copyTextToClipboard(value);
    if (!ok) return;
    setCopiedId(id);
    window.setTimeout(() => {
      setCopiedId((prev) => (prev === id ? null : prev));
    }, 1800);
  };

  return (
    <div className="container trip-tab-page" aria-label="Bookings view">
      <div className="trip-tab-toolbar">
        <div>
          <h2 className="section-title">Tickets &amp; Bookings</h2>
          <p className="meta-text tabular">
            {bookings.length} {bookings.length === 1 ? "booking reference" : "booking references"}
          </p>
        </div>
      </div>

      {bookings.length === 0 ? (
        <div className="empty-journal-card">
          <TicketIcon size={36} />
          <h3 className="empty-journal-title">No booking references yet</h3>
          <p className="empty-journal-copy">
            Add confirmation codes, ticket links, or reservation numbers to any stop to see them
            collected here for quick offline access.
          </p>
        </div>
      ) : (
        <ul className="bookings-grid">
          {bookings.map(({ booking, stop, dayNumber }) => {
            const schedule = formatStopSchedule(stop.dayDate, stop.start, stop.end);
            const hasCoords = Boolean(coordinates(stop.location) || coordinates(stop.arrivalLocation));
            return (
              <li key={`${stop.id}:${booking.id}`} className="booking-card">
                <div className="booking-card-top">
                  <div className="booking-card-badges">
                    <span className={`pill pill--category pill--${stop.category}`}>
                      {STOP_CATEGORY_LABELS[stop.category]}
                    </span>
                    <span className="pill tabular">
                      {dayNumber ? `Day ${dayNumber} · ` : ""}
                      {formatLocalDateLong(stop.dayDate)}
                    </span>
                  </div>
                  <h3 className="booking-card-stop">{stop.title}</h3>
                  {(schedule.startText || schedule.endText) && (
                    <div className="booking-card-time tabular">
                      <ClockIcon size={14} />
                      <span>
                        {[schedule.startText, schedule.endText].filter(Boolean).join(" - ")}
                      </span>
                    </div>
                  )}
                </div>

                <div className="booking-card-ref">
                  {booking.provider && (
                    <span className="booking-provider">{booking.provider}</span>
                  )}
                  <div className="booking-card-code-row">
                    <code className="booking-code booking-code--large tabular">
                      {booking.referenceCode}
                    </code>
                    <div className="booking-item-actions">
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
                        onClick={() => void handleCopy(booking.id, booking.referenceCode)}
                        aria-label={`Copy booking reference ${booking.referenceCode}`}
                      >
                        {copiedId === booking.id ? (
                          <>
                            <CheckIcon size={15} />
                            <span>Copied</span>
                          </>
                        ) : (
                          <>
                            <CopyIcon size={15} />
                            <span>Copy</span>
                          </>
                        )}
                      </button>
                      {booking.url && (
                        <a
                          href={booking.url}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="btn btn-secondary btn-compact"
                          aria-label={`Open booking link for ${booking.provider || booking.referenceCode}`}
                        >
                          <ExternalLinkIcon size={15} />
                          <span>Open URL</span>
                        </a>
                      )}
                    </div>
                  </div>
                  {booking.notes && <p className="muted-copy">{booking.notes}</p>}
                </div>

                {(canEdit || hasCoords) && (
                  <div className="booking-card-footer">
                    {canEdit && (
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
                        onClick={() => onEditStop(stop)}
                      >
                        <EditIcon size={15} />
                        <span>Edit stop</span>
                      </button>
                    )}
                    {hasCoords && (
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
                        onClick={() => onShowOnMap(stop)}
                      >
                        <MapPinIcon size={15} />
                        <span>Show on map</span>
                      </button>
                    )}
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
      <span className="sr-only" role="status" aria-live="polite">
        {copiedId ? "Copied booking reference to clipboard." : ""}
      </span>
    </div>
  );
}
