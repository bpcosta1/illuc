import { useState } from "react";
import { STOP_CATEGORY_LABELS, type ItineraryStop, type Location } from "../api/types";
import { copyTextToClipboard } from "../lib/clipboard";
import { Attribution } from "./maps/Attribution";
import { formatStopSchedule } from "../lib/dates";
import {
  ArrowRightIcon,
  CategoryIcon,
  CheckIcon,
  ChevronDownIcon,
  ChevronUpIcon,
  ClockIcon,
  CopyIcon,
  EditIcon,
  ExternalLinkIcon,
  MapPinIcon,
  NoteIcon,
  SwapDaysIcon,
  TicketIcon,
  TrashIcon,
} from "./Icons";

interface StopCardProps {
  stop: ItineraryStop;
  index: number;
  totalOnDay: number;
  busy: boolean;
  mapSelected?: boolean;
  mapColor?: string;
  onShowOnMap?: (stop: ItineraryStop) => void;
  onLocate?: (stop: ItineraryStop) => void;
  onEdit: (stop: ItineraryStop) => void;
  onMoveUp: (stop: ItineraryStop) => void;
  onMoveDown: (stop: ItineraryStop) => void;
  onMoveDay: (stop: ItineraryStop) => void;
  onDelete: (stop: ItineraryStop) => void;
}

function formatCoords(location: Location): string | null {
  if (location.latitude == null || location.longitude == null) return null;
  return `${location.latitude.toFixed(4)}, ${location.longitude.toFixed(4)}`;
}

export function StopCard({
  stop,
  index,
  totalOnDay,
  busy,
  mapSelected,
  mapColor,
  onShowOnMap,
  onLocate,
  onEdit,
  onMoveUp,
  onMoveDown,
  onMoveDay,
  onDelete,
}: StopCardProps) {
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const schedule = formatStopSchedule(stop.dayDate, stop.start, stop.end);
  const isRouteStop = Boolean(stop.arrivalLocation);

  const handleCopy = async (id: string, value: string) => {
    const ok = await copyTextToClipboard(value);
    if (!ok) return;
    setCopiedId(id);
    window.setTimeout(() => {
      setCopiedId((prev) => (prev === id ? null : prev));
    }, 1800);
  };

  return (
    <li className="timeline-item">
      <div className="timeline-rail" aria-hidden="true">
        <span className={`timeline-node timeline-node--${stop.category}`}>
          {onShowOnMap ? <span className="timeline-number" style={{ backgroundColor: mapColor }}>{index + 1}</span> : <CategoryIcon category={stop.category} size={17} />}
        </span>
        {index < totalOnDay - 1 && <span className="timeline-connector" />}
      </div>

      <article className={`stop-card${mapSelected ? " stop-card--map-selected" : ""}`} id={`itinerary-stop-${stop.id}`} tabIndex={-1} aria-label={stop.title}>
        <div className="stop-card-header">
          <div className="stop-card-title-group">
            <div className="stop-card-badges">
              <span className={`pill pill--category pill--${stop.category}`}>
                {STOP_CATEGORY_LABELS[stop.category]}
              </span>
              {schedule.dayOffsetBadge && (
                <span className="pill pill--sunset tabular">{schedule.dayOffsetBadge}</span>
              )}
              {schedule.durationText && (
                <span className="pill tabular">{schedule.durationText}</span>
              )}
            </div>
            <h4 className="stop-card-title">{stop.title}</h4>
          </div>
          {onShowOnMap && <button type="button" className="btn-action-subtle stop-map-button" aria-label={`Show ${stop.title} on map`} aria-pressed={Boolean(mapSelected)} onClick={() => onShowOnMap(stop)}><MapPinIcon size={18} /></button>}
          {!onShowOnMap && onLocate && (
            <button type="button" className="btn-action-subtle stop-map-button" onClick={() => onLocate(stop)} aria-label={`Set location for ${stop.title}`} title="Set location"><MapPinIcon size={18} /></button>
          )}
        </div>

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
          <div className="stop-locations">
            {stop.location && (
              <div className="location-row">
                <MapPinIcon size={16} />
                <div className="location-copy">
                  <div className="location-title-line">
                    {isRouteStop && <span className="location-tag">From</span>}
                    <strong className="location-name">{stop.location.name}</strong>
                  </div>
                  {stop.location.address && (
                    <div className="location-address-row">
                      <span className="location-address">{stop.location.address}</span>
                      <button
                        type="button"
                        className="inline-copy-btn"
                        onClick={() => void handleCopy(`loc-${stop.id}`, stop.location!.address!)}
                        aria-label={`Copy address for ${stop.location.name}`}
                      >
                        {copiedId === `loc-${stop.id}` ? (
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
                    </div>
                  )}
                  <Attribution labels={stop.location.metadata?.attribution} />
                  {formatCoords(stop.location) && (
                    <span className="location-coords tabular">{formatCoords(stop.location)}</span>
                  )}
                </div>
              </div>
            )}

            {stop.arrivalLocation && (
              <div className="location-row">
                <MapPinIcon size={16} />
                <div className="location-copy">
                  <div className="location-title-line">
                    <span className="location-tag location-tag--arrival">To</span>
                    <strong className="location-name">{stop.arrivalLocation.name}</strong>
                  </div>
                  {stop.arrivalLocation.address && (
                    <div className="location-address-row">
                      <span className="location-address">{stop.arrivalLocation.address}</span>
                      <button
                        type="button"
                        className="inline-copy-btn"
                        onClick={() =>
                          void handleCopy(`arr-${stop.id}`, stop.arrivalLocation!.address!)
                        }
                        aria-label={`Copy arrival address for ${stop.arrivalLocation.name}`}
                      >
                        {copiedId === `arr-${stop.id}` ? (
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
                    </div>
                  )}
                  <Attribution labels={stop.arrivalLocation.metadata?.attribution} />
                  {formatCoords(stop.arrivalLocation) && (
                    <span className="location-coords tabular">
                      {formatCoords(stop.arrivalLocation)}
                    </span>
                  )}
                </div>
              </div>
            )}
          </div>
        )}

        {stop.notes && (
          <div className="stop-notes">
            <NoteIcon size={16} />
            <p className="stop-notes-text">{stop.notes}</p>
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

        <div className="stop-card-actions" role="group" aria-label={`Actions for ${stop.title}`}>
          <div className="stop-order-controls">
            <button
              type="button"
              className="btn-action-subtle"
              onClick={() => onMoveUp(stop)}
              disabled={busy || index === 0}
              aria-label={`Move ${stop.title} up`}
              title="Move up"
            >
              <ChevronUpIcon size={18} />
              <span className="sr-only">Move up</span>
            </button>
            <button
              type="button"
              className="btn-action-subtle"
              onClick={() => onMoveDown(stop)}
              disabled={busy || index >= totalOnDay - 1}
              aria-label={`Move ${stop.title} down`}
              title="Move down"
            >
              <ChevronDownIcon size={18} />
              <span className="sr-only">Move down</span>
            </button>
            <button
              type="button"
              className="btn-action-subtle"
              onClick={() => onMoveDay(stop)}
              disabled={busy}
              aria-label={`Move ${stop.title} to another day`}
            >
              <SwapDaysIcon size={16} />
              <span>Move day</span>
            </button>
          </div>

          <div className="stop-edit-controls">
            <button
              type="button"
              className="btn-action-subtle"
              onClick={() => onEdit(stop)}
              disabled={busy}
              aria-label={`Edit ${stop.title}`}
            >
              <EditIcon size={16} />
              <span>Edit</span>
            </button>
            <button
              type="button"
              className="btn-action-subtle btn-action-subtle--danger"
              onClick={() => onDelete(stop)}
              disabled={busy}
              aria-label={`Delete ${stop.title}`}
            >
              <TrashIcon size={16} />
              <span>Delete</span>
            </button>
          </div>
        </div>
        <span className="sr-only" role="status" aria-live="polite">
          {copiedId ? "Copied to clipboard." : ""}
        </span>
      </article>
    </li>
  );
}
