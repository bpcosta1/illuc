import { useState, type PointerEventHandler } from "react";
import {
  STOP_CATEGORY_LABELS,
  type ItineraryStop,
  type Location,
  type RouteMode,
  type TripBooking,
} from "../api/types";
import { copyTextToClipboard } from "../lib/clipboard";
import { Attribution } from "./maps/Attribution";
import { PlaceThumbnail } from "./maps/PlaceThumbnail";
import {
  diffIsoDays,
  findBookingTimeDiscrepancy,
  formatLocalDatePill,
  formatStopSchedule,
  type StopScheduleConflict,
} from "../lib/dates";
import { buildDirectionsHandoff } from "../lib/maps";
import {
  formatVisitDuration,
  type NeighborScheduleIssue,
} from "../lib/schedulePlanning";
import { useDirectionsProvider } from "../lib/theme";
import {
  AlertIcon,
  ArrowRightIcon,
  CategoryIcon,
  CheckIcon,
  ClockIcon,
  CopyIcon,
  DirectionsIcon,
  ExternalLinkIcon,
  MapPinIcon,
  NoteIcon,
  TicketIcon,
} from "./Icons";
import { StopActionsMenu } from "./trip/StopActionsMenu";

const stopCardClass =
  "stop-card [&_.location-address-row]:flex-nowrap [&_.location-address-row_.inline-copy-btn]:p-[5px] " +
  "[&_.location-address-row_.inline-copy-btn]:border-0 [&_.location-address-row_.inline-copy-btn_svg]:mt-0";

const stopTicketPillClass =
  "inline-flex items-center gap-[5px] min-h-7 px-2.5 py-0 rounded-pill border border-solid border-divider " +
  "bg-surface-subtle text-text-primary text-[0.75rem] font-semibold whitespace-nowrap " +
  "[transition:background-color_var(--transition-fast)] [&:hover]:bg-selected";

const stopCardHeaderToolsClass =
  "inline-flex items-center gap-1 ml-auto shrink-0 [&_.btn-action-subtle]:border-0 [&_.btn-action-subtle]:min-w-8.5 " +
  "[&_.btn-action-subtle]:w-8.5 [&_.btn-action-subtle]:h-9 [&_.btn-action-subtle]:p-0";

const stopConflictBannerClass =
  "flex items-center flex-wrap gap-[6px_10px] px-3 py-2 rounded-[10px] bg-error-surface border border-solid " +
  "border-error-border text-[0.8125rem] text-text-primary [&_.btn-link]:min-h-7 [&_.btn-link]:px-1.5 " +
  "[&_.btn-link]:py-0 [&_.btn-link]:text-[0.8125rem]";

interface StopCardProps {
  stop: ItineraryStop;
  index: number;
  moving?: boolean;
  dropBefore?: boolean;
  onPointerDown?: PointerEventHandler<HTMLLIElement>;
  totalOnDay: number;
  busy: boolean;
  canEdit?: boolean;
  tripZone?: string | null;
  previousExit?: Location | null;
  plannedMode?: RouteMode;
  linkedBookings?: TripBooking[];
  scheduleConflict?: StopScheduleConflict;
  scheduleIssues?: NeighborScheduleIssue[];
  keptConflicts?: ReadonlySet<string>;
  onKeepConflict?: (issueId: string) => void;
  mapSelected?: boolean;
  mapColor?: string;
  onShowOnMap?: (stop: ItineraryStop) => void;
  onLocate?: (stop: ItineraryStop) => void;
  onOpenBooking?: (bookingId: string, stopId?: string) => void;
  onSortDayByTime?: () => void;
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
  moving,
  dropBefore,
  onPointerDown,
  totalOnDay,
  busy,
  canEdit = true,
  tripZone,
  previousExit,
  plannedMode = "walking",
  linkedBookings = [],
  scheduleConflict,
  scheduleIssues = [],
  keptConflicts,
  onKeepConflict,
  mapSelected,
  mapColor,
  onShowOnMap,
  onLocate,
  onOpenBooking,
  onSortDayByTime,
  onEdit,
  onMoveUp,
  onMoveDown,
  onMoveDay,
  onDelete,
}: StopCardProps) {
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const schedule = formatStopSchedule(stop.dayDate, stop.start, stop.end, tripZone);
  const isRouteStop = Boolean(stop.arrivalLocation);
  const directionsProvider = useDirectionsProvider();
  const directions = buildDirectionsHandoff(
    stop.location ?? stop.arrivalLocation,
    previousExit,
    plannedMode,
    directionsProvider,
  );
  const directionsUrl = directions?.url ?? null;
  const directionsLabel = directions?.label ?? "Directions";

  const primaryBookingId = linkedBookings[0]?.id ?? stop.bookings[0]?.id;
  const bookingDiscrepancies = linkedBookings
    .map((booking) => ({ booking, message: findBookingTimeDiscrepancy(stop, booking) }))
    .filter((entry): entry is { booking: TripBooking; message: string } => Boolean(entry.message));

  const stayNights =
    stop.category === "lodging" && stop.end?.date
      ? diffIsoDays(stop.start?.date || stop.dayDate, stop.end.date)
      : null;

  const handleCopy = async (id: string, value: string) => {
    const ok = await copyTextToClipboard(value);
    if (!ok) return;
    setCopiedId(id);
    window.setTimeout(() => {
      setCopiedId((prev) => (prev === id ? null : prev));
    }, 1800);
  };

  return (
    <li
      className="timeline-item"
      data-stop-row
      data-moving={moving || undefined}
      data-drop-before={dropBefore || undefined}
      data-movable={onPointerDown ? true : undefined}
      onPointerDown={onPointerDown}
    >
      <div className="timeline-rail" aria-hidden="true">
        <span className={`timeline-node timeline-node--${stop.category}`}>
          {mapColor ? (
            <span className="timeline-number" style={{ backgroundColor: mapColor }}>
              {index + 1}
            </span>
          ) : (
            <CategoryIcon category={stop.category} size={17} />
          )}
        </span>
        {index < totalOnDay - 1 && <span className="timeline-connector" />}
      </div>

      <article
        className={`${stopCardClass}${mapSelected ? " stop-card--map-selected" : ""}${
          scheduleConflict ? " border-error-border" : ""
        }`}
        id={`itinerary-stop-${stop.id}`}
        tabIndex={-1}
        aria-label={stop.title}
      >
        <div className="stop-card-header">
          <div className="stop-card-title-group">
            <div className="stop-card-badges">
              {(schedule.startText || schedule.endText) && (
                <div className="stop-schedule tabular">
                  <ClockIcon size={16} />
                  <div className="stop-schedule-values">
                    {schedule.startText && (
                      <span>
                        {stop.category === "lodging" ? `Check-in ${schedule.startText}` : schedule.startText}
                      </span>
                    )}
                    {schedule.startText && schedule.endText && (
                      <span className="stop-schedule-sep" aria-hidden="true">
                        <ArrowRightIcon size={15} />
                      </span>
                    )}
                    {schedule.endText && (
                      <span>
                        {stop.category === "lodging" ? `Check-out ${schedule.endText}` : schedule.endText}
                      </span>
                    )}
                  </div>
                </div>
              )}
              <span className={`pill pill--category pill--${stop.category}`}>
                {STOP_CATEGORY_LABELS[stop.category]}
              </span>
              {stayNights !== null && stayNights > 0 && stop.end?.date && (
                <span className="pill tabular">
                  {stayNights} {stayNights === 1 ? "night" : "nights"} · Check-out{" "}
                  {formatLocalDatePill(stop.end.date).monthDay}
                </span>
              )}
              {schedule.dayOffsetBadge && !(stayNights !== null && stayNights > 0) && (
                <span className="pill pill--sunset tabular">{schedule.dayOffsetBadge}</span>
              )}
              {schedule.durationText && !(stayNights !== null && stayNights > 0) && (
                <span className="pill tabular">{schedule.durationText}</span>
              )}
              {!schedule.durationText &&
                stop.durationMinutes != null &&
                stop.durationMinutes > 0 &&
                !(stayNights !== null && stayNights > 0) && (
                  <span className="pill tabular">
                    {formatVisitDuration(stop.durationMinutes)}
                  </span>
                )}
              {primaryBookingId && onOpenBooking && (
                <button
                  type="button"
                  className={stopTicketPillClass}
                  onClick={() => onOpenBooking(primaryBookingId, stop.id)}
                >
                  <TicketIcon size={13} />
                  <span>
                    {linkedBookings.length > 1
                      ? `View bookings (${linkedBookings.length})`
                      : "View booking"}
                  </span>
                </button>
              )}
            </div>
            <h4 className="stop-card-title">{stop.title}</h4>
          </div>

          <div className={stopCardHeaderToolsClass}>
            <PlaceThumbnail
              src={stop.location?.metadata?.enrichment?.imageUrl}
              alt={stop.title}
              size="sm"
              className="mr-1"
            />
            {directionsUrl && (
              <a
                href={directionsUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="btn-action-subtle inline-flex items-center justify-center no-underline text-inherit"
                aria-label={
                  directions?.includesOrigin
                    ? `Directions to ${stop.title}`
                    : `Open destination ${stop.title}`
                }
                title={directionsLabel}
              >
                <DirectionsIcon size={17} />
              </a>
            )}
            {onShowOnMap && (
              <button
                type="button"
                className="btn-action-subtle stop-map-button"
                aria-label={`Show ${stop.title} on map`}
                aria-pressed={Boolean(mapSelected)}
                onClick={() => onShowOnMap(stop)}
              >
                <MapPinIcon size={18} />
              </button>
            )}
            {!onShowOnMap && canEdit && onLocate && (
              <button
                type="button"
                className="btn-action-subtle stop-map-button"
                onClick={() => onLocate(stop)}
                aria-label={`Set location for ${stop.title}`}
                title="Set location"
              >
                <MapPinIcon size={18} />
              </button>
            )}
            <StopActionsMenu
              stop={stop}
              index={index}
              totalOnDay={totalOnDay}
              busy={busy}
              canEdit={canEdit}
              directionsUrl={directionsUrl}
              directionsLabel={directionsLabel}
              bookingId={primaryBookingId}
              onOpenBooking={onOpenBooking}
              onMoveUp={onMoveUp}
              onMoveDown={onMoveDown}
              onMoveDay={onMoveDay}
              onEdit={onEdit}
              onDelete={onDelete}
            />
          </div>
        </div>

        {scheduleIssues.length > 0 ? (
          scheduleIssues.map((issue) => {
            const kept = Boolean(keptConflicts?.has(issue.id));
            if (kept) {
              return (
                <div key={issue.id} className="travel-leg-kept-row" role="status">
                  <span className="pill tabular">
                    {issue.shortfallMinutes != null
                      ? `Conflict kept · ${issue.shortfallMinutes} min short`
                      : "Conflict kept"}
                  </span>
                </div>
              );
            }
            return (
              <div key={issue.id} className={stopConflictBannerClass} role="status">
                <AlertIcon size={15} />
                <span>{issue.message}</span>
                {canEdit && onSortDayByTime && issue.kind === "out_of_order" && (
                  <button
                    type="button"
                    className="btn-link"
                    disabled={busy}
                    onClick={onSortDayByTime}
                  >
                    Sort by time
                  </button>
                )}
                {canEdit && (
                  <button
                    type="button"
                    className="btn-link"
                    disabled={busy}
                    onClick={() => onEdit(stop)}
                  >
                    Edit time
                  </button>
                )}
                {canEdit && (
                  <button
                    type="button"
                    className="btn-link"
                    disabled={busy}
                    onClick={() => onMoveDay(stop)}
                  >
                    Move day
                  </button>
                )}
                {onKeepConflict && (
                  <button
                    type="button"
                    className="btn-link"
                    onClick={() => onKeepConflict(issue.id)}
                  >
                    Keep conflict
                  </button>
                )}
              </div>
            );
          })
        ) : (
          scheduleConflict && (
            <div className={stopConflictBannerClass} role="status">
              <AlertIcon size={15} />
              <span>{scheduleConflict.message}</span>
              {canEdit && onSortDayByTime && (
                <button
                  type="button"
                  className="btn-link"
                  disabled={busy}
                  onClick={onSortDayByTime}
                >
                  Sort by time
                </button>
              )}
              {canEdit && (
                <button
                  type="button"
                  className="btn-link"
                  disabled={busy}
                  onClick={() => onEdit(stop)}
                >
                  Edit time
                </button>
              )}
            </div>
          )
        )}

        {bookingDiscrepancies.map(({ booking, message }) => (
          <div key={booking.id} className={stopConflictBannerClass} role="status">
            <AlertIcon size={15} />
            <span>{message}</span>
            {onOpenBooking && (
              <button
                type="button"
                className="btn-link"
                onClick={() => onOpenBooking(booking.id, stop.id)}
              >
                Review booking
              </button>
            )}
          </div>
        ))}

        {(stop.location || stop.arrivalLocation) && (
          <div className="stop-locations">
            {stop.location && (
              <div className="location-row">
                <MapPinIcon size={16} />
                <div className="location-copy">
                  {(isRouteStop || stop.location.name !== stop.title) && (
                    <div className="location-title-line">
                      {isRouteStop && <span className="location-tag">From</span>}
                      <strong className="location-name">{stop.location.name}</strong>
                    </div>
                  )}
                  {stop.location.address &&
                    (!(isRouteStop || stop.location.name !== stop.title) ||
                      stop.location.address.trim() !== stop.location.name.trim()) && (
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
                            <span className="sr-only">Copy</span>
                          </>
                        )}
                      </button>
                    </div>
                  )}
                  <Attribution labels={stop.location.metadata?.attribution} />
                  {!stop.location.address && formatCoords(stop.location) && (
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
                  {stop.arrivalLocation.address &&
                    stop.arrivalLocation.address.trim() !== stop.arrivalLocation.name.trim() && (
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
                            <span className="sr-only">Copy</span>
                          </>
                        )}
                      </button>
                    </div>
                  )}
                  <Attribution labels={stop.arrivalLocation.metadata?.attribution} />
                  {!stop.arrivalLocation.address && formatCoords(stop.arrivalLocation) && (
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

        {(linkedBookings.length > 0 || stop.bookings.length > 0) && (
          <div className="stop-bookings">
            <div className="stop-bookings-heading">
              <TicketIcon size={15} />
              <span>
                {(linkedBookings.length || stop.bookings.length) === 1
                  ? "Booking"
                  : `${linkedBookings.length || stop.bookings.length} bookings`}
              </span>
            </div>
            <ul className="booking-list">
              {linkedBookings.length > 0
                ? linkedBookings.map((booking) => (
                    <li key={booking.id} className="booking-item">
                      <div className="booking-item-main">
                        {booking.provider && (
                          <span className="booking-provider">{booking.provider}</span>
                        )}
                        {booking.referenceCode ? (
                          <code className="booking-code tabular">{booking.referenceCode}</code>
                        ) : (
                          <span>{booking.title}</span>
                        )}
                        {booking.notes && <span className="booking-note">{booking.notes}</span>}
                      </div>
                      <div className="booking-item-actions">
                        {onOpenBooking && (
                          <button
                            type="button"
                            className="inline-copy-btn"
                            onClick={() => onOpenBooking(booking.id, stop.id)}
                          >
                            <TicketIcon size={14} />
                            <span>Open</span>
                          </button>
                        )}
                        {booking.referenceCode && (
                          <button
                            type="button"
                            className="inline-copy-btn"
                            onClick={() => void handleCopy(booking.id, booking.referenceCode!)}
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
                                <span className="sr-only">Copy</span>
                              </>
                            )}
                          </button>
                        )}
                        {booking.url && (
                          <a
                            href={booking.url}
                            target="_blank"
                            rel="noopener noreferrer"
                            className="inline-copy-btn"
                            aria-label={`Open booking link for ${booking.provider || booking.title}`}
                          >
                            <ExternalLinkIcon size={14} />
                            <span>Link</span>
                          </a>
                        )}
                      </div>
                    </li>
                  ))
                : stop.bookings.map((booking) => (
                    <li key={booking.id} className="booking-item">
                      <div className="booking-item-main">
                        {booking.provider && (
                          <span className="booking-provider">{booking.provider}</span>
                        )}
                        <code className="booking-code tabular">{booking.referenceCode}</code>
                        {booking.notes && <span className="booking-note">{booking.notes}</span>}
                      </div>
                      <div className="booking-item-actions">
                        {onOpenBooking && (
                          <button
                            type="button"
                            className="inline-copy-btn"
                            onClick={() => onOpenBooking(booking.id, stop.id)}
                          >
                            <TicketIcon size={14} />
                            <span>Open</span>
                          </button>
                        )}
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
                              <span className="sr-only">Copy</span>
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
                            <span>Link</span>
                          </a>
                        )}
                      </div>
                    </li>
                  ))}
            </ul>
          </div>
        )}

        <span className="sr-only" role="status" aria-live="polite">
          {copiedId ? "Copied to clipboard." : ""}
        </span>
      </article>
    </li>
  );
}
