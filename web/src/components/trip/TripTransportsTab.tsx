import { useMemo, useState } from "react";
import { STOP_CATEGORY_LABELS, type ItineraryStop } from "../../api/types";
import { copyTextToClipboard } from "../../lib/clipboard";
import { formatLocalDateLong, formatStopSchedule, type TripDaySlot } from "../../lib/dates";
import { coordinates } from "../../lib/maps";
import {
  ArrowRightIcon,
  CategoryIcon,
  CheckIcon,
  ClockIcon,
  CopyIcon,
  EditIcon,
  ExternalLinkIcon,
  MapPinIcon,
  PlaneIcon,
  PlusIcon,
  TicketIcon,
} from "../Icons";

interface TripTransportsTabProps {
  daySlots: TripDaySlot[];
  defaultAddDayDate: string;
  canEdit?: boolean;
  onAddTransport: (dayDate: string) => void;
  onEditStop: (stop: ItineraryStop) => void;
  onShowOnMap: (stop: ItineraryStop) => void;
}

export function TripTransportsTab({
  daySlots,
  defaultAddDayDate,
  canEdit = true,
  onAddTransport,
  onEditStop,
  onShowOnMap,
}: TripTransportsTabProps) {
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const transports = useMemo(() => {
    const items: Array<{ stop: ItineraryStop; dayNumber: number | null }> = [];
    for (const slot of daySlots) {
      for (const stop of slot.stops) {
        if (stop.category === "flight" || stop.category === "transit") {
          items.push({ stop, dayNumber: slot.dayNumber });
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
    <div className="container trip-tab-page" aria-label="Transports view">
      <div className="trip-tab-toolbar">
        <div>
          <h2 className="section-title">Transports</h2>
          <p className="meta-text tabular">
            {transports.length} {transports.length === 1 ? "flight or transit leg" : "flights and transit legs"}
          </p>
        </div>
        {canEdit && transports.length > 0 && <button
          type="button"
          className="btn btn-primary btn-compact"
          onClick={() => onAddTransport(defaultAddDayDate)}
        >
          <PlusIcon size={17} />
          <span>Add transport</span>
        </button>}
      </div>

      {transports.length === 0 ? (
        <div className="empty-journal-card">
          <PlaneIcon size={36} />
          <h3 className="empty-journal-title">No flights or transit stops yet</h3>
          <p className="empty-journal-copy">
            {canEdit
              ? "Add flights, trains, ferries, or transfers to keep departure times, arrival time zones, and confirmation codes together."
              : "No flights or transit stops have been added to this trip yet."}
          </p>
          {canEdit && (
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => onAddTransport(defaultAddDayDate)}
            >
              <PlusIcon size={18} />
              <span>Add transport</span>
            </button>
          )}
        </div>
      ) : (
        <ul className="transports-list">
          {transports.map(({ stop, dayNumber }) => {
            const schedule = formatStopSchedule(stop.dayDate, stop.start, stop.end);
            const hasCoords = Boolean(coordinates(stop.location) || coordinates(stop.arrivalLocation));
            return (
              <li key={stop.id} className="transport-card">
                <div className="transport-card-top">
                  <div className="transport-card-badges">
                    <span className={`pill pill--category pill--${stop.category}`}>
                      <CategoryIcon category={stop.category} size={14} />
                      <span>{STOP_CATEGORY_LABELS[stop.category]}</span>
                    </span>
                    <span className="pill tabular">
                      {dayNumber ? `Day ${dayNumber} · ` : ""}
                      {formatLocalDateLong(stop.dayDate)}
                    </span>
                    {schedule.dayOffsetBadge && (
                      <span className="pill pill--sunset tabular">{schedule.dayOffsetBadge}</span>
                    )}
                    {schedule.durationText && (
                      <span className="pill tabular">{schedule.durationText}</span>
                    )}
                  </div>
                  <div className="transport-card-actions">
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
                  </div>
                </div>

                <h3 className="transport-card-title">{stop.title}</h3>

                {(schedule.startText || schedule.endText) && (
                  <div className="stop-schedule tabular">
                    <ClockIcon size={16} />
                    <div className="stop-schedule-values">
                      {schedule.startText && <span>{schedule.startText}</span>}
                      {schedule.startText && schedule.endText && (
                        <span className="stop-schedule-sep" aria-hidden="true">
                          <ArrowRightIcon size={15} />
                        </span>
                      )}
                      {schedule.endText && <span>{schedule.endText}</span>}
                    </div>
                  </div>
                )}

                {(stop.location || stop.arrivalLocation) && (
                  <div className={`transport-route-grid${stop.location && stop.arrivalLocation ? " transport-route-grid--complete" : ""}`}>
                    {stop.location && (
                      <div className="transport-endpoint">
                        <span className="location-tag">From</span>
                        <strong>{stop.location.name}</strong>
                        {stop.location.address && (
                          <span className="meta-text">{stop.location.address}</span>
                        )}
                      </div>
                    )}
                    {stop.location && stop.arrivalLocation && (
                      <span className="transport-route-direction" aria-label="to"><ArrowRightIcon size={18} /></span>
                    )}
                    {stop.arrivalLocation && (
                      <div className="transport-endpoint">
                        <span className="location-tag location-tag--arrival">To</span>
                        <strong>{stop.arrivalLocation.name}</strong>
                        {stop.arrivalLocation.address && (
                          <span className="meta-text">{stop.arrivalLocation.address}</span>
                        )}
                      </div>
                    )}
                  </div>
                )}

                {stop.bookings.length > 0 && (
                  <div className="stop-bookings">
                    <div className="stop-bookings-heading">
                      <TicketIcon size={15} />
                      <span>
                        {stop.bookings.length === 1
                          ? "Booking reference"
                          : `${stop.bookings.length} booking references`}
                      </span>
                    </div>
                    <ul className="booking-list">
                      {stop.bookings.map((booking) => (
                        <li key={booking.id} className="booking-item">
                          <div className="booking-item-main">
                            {booking.provider && (
                              <span className="booking-provider">{booking.provider}</span>
                            )}
                            <code className="booking-code tabular">{booking.referenceCode}</code>
                            {booking.notes && <span className="booking-note">{booking.notes}</span>}
                          </div>
                          <div className="booking-item-actions">
                            <button
                              type="button"
                              className="inline-copy-btn"
                              onClick={() => void handleCopy(booking.id, booking.referenceCode)}
                              aria-label={`Copy booking reference ${booking.referenceCode}`}
                            >
                              {copiedId === booking.id ? (
                                <>
                                  <CheckIcon size={14} />
                                  <span>Copied</span>
                                </>
                              ) : (
                                <>
                                  <CopyIcon size={14} />
                                  <span>Copy</span>
                                </>
                              )}
                            </button>
                            {booking.url && (
                              <a
                                href={booking.url}
                                target="_blank"
                                rel="noopener noreferrer"
                                className="inline-copy-btn"
                                aria-label={`Open booking link for ${booking.provider || booking.referenceCode}`}
                              >
                                <ExternalLinkIcon size={14} />
                                <span>Open</span>
                              </a>
                            )}
                          </div>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
