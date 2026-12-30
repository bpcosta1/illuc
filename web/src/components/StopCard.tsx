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
import { btnLinkClass, pillClass } from "./uiClasses";

function getStopCardClass(mapSelected: boolean, scheduleConflict: boolean): string {
  const tone = mapSelected
    ? "border-action [box-shadow:0_0_0_1px_var(--color-action)]"
    : `${scheduleConflict ? "border-error-border" : "border-divider"} shadow-soft`;
  return `stop-card min-w-0 p-4 rounded-[18px] bg-surface border border-solid ${tone} flex flex-col gap-3 min-[768px]:p-[18px]`;
}

const stopMapButtonClass =
  "shrink-0 ml-auto aria-[pressed=true]:bg-selected aria-[pressed=true]:text-action";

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

const btnActionSubtleClass =
  "btn-action-subtle inline-flex items-center justify-center gap-1.5 min-h-11 min-w-11 px-3 py-0 rounded-field " +
  "border border-solid border-divider bg-surface text-text-primary text-[0.875rem] font-medium " +
  "[transition:background-color_var(--transition-fast),border-color_var(--transition-fast)] " +
  "enabled:hover:bg-surface-subtle enabled:hover:border-action disabled:opacity-40 disabled:cursor-not-allowed";

const inlineCopyBtnBaseClass =
  "inline-flex items-center gap-[5px] min-h-9 rounded-pill bg-surface text-text-primary text-[0.8125rem] font-medium " +
  "no-underline [transition:background-color_var(--transition-fast),border-color_var(--transition-fast)] hover:bg-selected";

const inlineCopyBtnClass = `${inlineCopyBtnBaseClass} px-3 py-0 border border-solid border-divider hover:border-action`;
const addressCopyBtnClass = `${inlineCopyBtnBaseClass} p-[5px] border-0 [&_svg]:mt-0`;

const locationRowClass = "flex items-start gap-2 text-text-primary [&_svg]:text-text-secondary [&_svg]:shrink-0 [&_svg]:mt-[3px]";
const locationCopyClass = "min-w-0 flex-1 flex flex-col gap-0.5";
const locationTitleLineClass = "flex items-center flex-wrap gap-2";
const locationTagClass =
  "text-[0.75rem] font-semibold uppercase tracking-[0.04em] px-2 py-0.5 rounded-pill bg-surface-subtle text-text-secondary";
const locationNameClass = "font-semibold wrap-anywhere";
const locationAddressRowClass = "flex items-center flex-nowrap gap-2";
const locationAddressClass = "text-[0.9375rem] text-text-secondary wrap-anywhere";
const locationCoordsClass = "text-[0.8125rem] text-text-secondary tabular-nums";

const bookingItemClass = "px-4 py-3 rounded-field bg-surface-subtle flex items-center justify-between gap-3 flex-wrap";
const bookingItemMainClass = "min-w-0 flex flex-wrap items-center gap-[8px_12px]";
const bookingProviderClass = "text-[0.875rem] font-semibold text-text-primary";
const bookingCodeClass =
  "font-mono text-[0.9375rem] font-semibold px-2 py-0.5 rounded-lg bg-surface border border-solid border-divider text-text-primary wrap-anywhere tabular-nums";
const bookingNoteClass = "text-[0.875rem] text-text-secondary wrap-anywhere";
const bookingItemActionsClass = "flex items-center gap-2";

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
      className="timeline-item grid grid-cols-[36px_minmax(0,1fr)] gap-3 items-stretch min-[768px]:grid-cols-[44px_minmax(0,1fr)] min-[768px]:gap-4"
      data-stop-row
      data-moving={moving || undefined}
      data-drop-before={dropBefore || undefined}
      data-movable={onPointerDown ? true : undefined}
      onPointerDown={onPointerDown}
    >
      <div className="flex flex-col items-center pt-5" aria-hidden="true">
        <span className="timeline-node w-9 h-9 rounded-pill inline-flex items-center justify-center bg-selected text-action border border-solid border-divider shrink-0">
          {mapColor ? (
            <span
              className="text-white rounded-full grid place-items-center w-full h-full text-[0.8125rem] font-[750]"
              style={{ backgroundColor: mapColor }}
            >
              {index + 1}
            </span>
          ) : (
            <CategoryIcon category={stop.category} size={17} />
          )}
        </span>
        {index < totalOnDay - 1 && <span className="w-[2px] flex-1 min-h-6 mt-2 bg-divider rounded-[2px]" />}
      </div>

      <article
        className={getStopCardClass(Boolean(mapSelected), Boolean(scheduleConflict))}
        id={`itinerary-stop-${stop.id}`}
        tabIndex={-1}
        aria-label={stop.title}
      >
        <div className="stop-card-header flex justify-between gap-2 items-start">
          <div className="min-w-0 flex flex-col gap-1">
            <div className="flex items-center flex-wrap gap-2">
              {(schedule.startText || schedule.endText) && (
                <div className="flex items-start gap-2 text-text-primary text-[0.9375rem] font-medium [&_svg]:text-action [&_svg]:shrink-0 [&_svg]:mt-[3px] tabular-nums">
                  <ClockIcon size={16} />
                  <div className="flex flex-wrap items-center gap-2">
                    {schedule.startText && (
                      <span>
                        {stop.category === "lodging" ? `Check-in ${schedule.startText}` : schedule.startText}
                      </span>
                    )}
                    {schedule.startText && schedule.endText && (
                      <span className="inline-flex items-center text-text-secondary" aria-hidden="true">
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
              <span className={pillClass("category", `pill--${stop.category}`)}>
                {STOP_CATEGORY_LABELS[stop.category]}
              </span>
              {stayNights !== null && stayNights > 0 && stop.end?.date && (
                <span className={pillClass("default", "tabular-nums")}>
                  {stayNights} {stayNights === 1 ? "night" : "nights"} · Check-out{" "}
                  {formatLocalDatePill(stop.end.date).monthDay}
                </span>
              )}
              {schedule.dayOffsetBadge && !(stayNights !== null && stayNights > 0) && (
                <span className={pillClass("sunset", "tabular-nums")}>{schedule.dayOffsetBadge}</span>
              )}
              {schedule.durationText && !(stayNights !== null && stayNights > 0) && (
                <span className={pillClass("default", "tabular-nums")}>{schedule.durationText}</span>
              )}
              {!schedule.durationText &&
                stop.durationMinutes != null &&
                stop.durationMinutes > 0 &&
                !(stayNights !== null && stayNights > 0) && (
                  <span className={pillClass("default", "tabular-nums")}>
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
            <h4 className="m-0 text-[1rem] leading-[1.35] font-semibold text-text-primary wrap-anywhere">{stop.title}</h4>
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
                className={`${btnActionSubtleClass} no-underline text-inherit`}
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
                className={`${btnActionSubtleClass} ${stopMapButtonClass}`}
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
                className={`${btnActionSubtleClass} ${stopMapButtonClass}`}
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
                <div key={issue.id} className="mt-1" role="status">
                  <span className={pillClass("default", "tabular-nums")}>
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
                    className={btnLinkClass()}
                    disabled={busy}
                    onClick={onSortDayByTime}
                  >
                    Sort by time
                  </button>
                )}
                {canEdit && (
                  <button
                    type="button"
                    className={btnLinkClass()}
                    disabled={busy}
                    onClick={() => onEdit(stop)}
                  >
                    Edit time
                  </button>
                )}
                {canEdit && (
                  <button
                    type="button"
                    className={btnLinkClass()}
                    disabled={busy}
                    onClick={() => onMoveDay(stop)}
                  >
                    Move day
                  </button>
                )}
                {onKeepConflict && (
                  <button
                    type="button"
                    className={btnLinkClass()}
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
                  className={btnLinkClass()}
                  disabled={busy}
                  onClick={onSortDayByTime}
                >
                  Sort by time
                </button>
              )}
              {canEdit && (
                <button
                  type="button"
                  className={btnLinkClass()}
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
                className={btnLinkClass()}
                onClick={() => onOpenBooking(booking.id, stop.id)}
              >
                Review booking
              </button>
            )}
          </div>
        ))}

        {(stop.location || stop.arrivalLocation) && (
          <div className="flex flex-col gap-3">
            {stop.location && (
              <div className={locationRowClass}>
                <MapPinIcon size={16} />
                <div className={locationCopyClass}>
                  {(isRouteStop || stop.location.name !== stop.title) && (
                    <div className={locationTitleLineClass}>
                      {isRouteStop && <span className={locationTagClass}>From</span>}
                      <strong className={locationNameClass}>{stop.location.name}</strong>
                    </div>
                  )}
                  {stop.location.address &&
                    (!(isRouteStop || stop.location.name !== stop.title) ||
                      stop.location.address.trim() !== stop.location.name.trim()) && (
                    <div className={locationAddressRowClass}>
                      <span className={locationAddressClass}>{stop.location.address}</span>
                      <button
                        type="button"
                        className={addressCopyBtnClass}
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
                    <span className={locationCoordsClass}>{formatCoords(stop.location)}</span>
                  )}
                </div>
              </div>
            )}

            {stop.arrivalLocation && (
              <div className={locationRowClass}>
                <MapPinIcon size={16} />
                <div className={locationCopyClass}>
                  <div className={locationTitleLineClass}>
                    <span className="text-[0.75rem] font-semibold uppercase tracking-[0.04em] px-2 py-0.5 rounded-pill bg-selected text-text-primary">
                      To
                    </span>
                    <strong className={locationNameClass}>{stop.arrivalLocation.name}</strong>
                  </div>
                  {stop.arrivalLocation.address &&
                    stop.arrivalLocation.address.trim() !== stop.arrivalLocation.name.trim() && (
                    <div className={locationAddressRowClass}>
                      <span className={locationAddressClass}>{stop.arrivalLocation.address}</span>
                      <button
                        type="button"
                        className={addressCopyBtnClass}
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
                    <span className={locationCoordsClass}>
                      {formatCoords(stop.arrivalLocation)}
                    </span>
                  )}
                </div>
              </div>
            )}
          </div>
        )}

        {stop.notes && (
          <div className="flex items-start gap-2 text-text-secondary [&_svg]:shrink-0 [&_svg]:mt-1">
            <NoteIcon size={16} />
            <p className="m-0 text-text-primary text-[0.9375rem] leading-[1.55] whitespace-pre-wrap wrap-anywhere">
              {stop.notes}
            </p>
          </div>
        )}

        {(linkedBookings.length > 0 || stop.bookings.length > 0) && (
          <div className="flex flex-col gap-2 pt-3 border-t [border-top-style:solid] border-t-divider">
            <div className="flex items-center gap-1.5 text-[0.8125rem] font-semibold text-text-secondary uppercase tracking-[0.04em]">
              <TicketIcon size={15} />
              <span>
                {(linkedBookings.length || stop.bookings.length) === 1
                  ? "Booking"
                  : `${linkedBookings.length || stop.bookings.length} bookings`}
              </span>
            </div>
            <ul className="list-none m-0 p-0 flex flex-col gap-2">
              {linkedBookings.length > 0
                ? linkedBookings.map((booking) => (
                    <li key={booking.id} className={bookingItemClass}>
                      <div className={bookingItemMainClass}>
                        {booking.provider && (
                          <span className={bookingProviderClass}>{booking.provider}</span>
                        )}
                        {booking.referenceCode ? (
                          <code className={bookingCodeClass}>{booking.referenceCode}</code>
                        ) : (
                          <span>{booking.title}</span>
                        )}
                        {booking.notes && <span className={bookingNoteClass}>{booking.notes}</span>}
                      </div>
                      <div className={bookingItemActionsClass}>
                        {onOpenBooking && (
                          <button
                            type="button"
                            className={inlineCopyBtnClass}
                            onClick={() => onOpenBooking(booking.id, stop.id)}
                          >
                            <TicketIcon size={14} />
                            <span>Open</span>
                          </button>
                        )}
                        {booking.referenceCode && (
                          <button
                            type="button"
                            className={inlineCopyBtnClass}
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
                            className={inlineCopyBtnClass}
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
                    <li key={booking.id} className={bookingItemClass}>
                      <div className={bookingItemMainClass}>
                        {booking.provider && (
                          <span className={bookingProviderClass}>{booking.provider}</span>
                        )}
                        <code className={bookingCodeClass}>{booking.referenceCode}</code>
                        {booking.notes && <span className={bookingNoteClass}>{booking.notes}</span>}
                      </div>
                      <div className={bookingItemActionsClass}>
                        {onOpenBooking && (
                          <button
                            type="button"
                            className={inlineCopyBtnClass}
                            onClick={() => onOpenBooking(booking.id, stop.id)}
                          >
                            <TicketIcon size={14} />
                            <span>Open</span>
                          </button>
                        )}
                        <button
                          type="button"
                          className={inlineCopyBtnClass}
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
                            className={inlineCopyBtnClass}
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
