import { segmentRoute, segmentSchedule, staySchedule } from "./bookingsTimeline";
import { useEffect, useRef } from "react";
import {
  BOOKING_CATEGORY_LABELS,
  type ItineraryStop,
  type Ticket,
  type TripBooking,
  type TripStay,
  type TripTransport,
} from "../../api/types";
import { formatLocalDateLong, formatStopSchedule } from "../../lib/dates";
import { coordinates } from "../../lib/maps";
import {
  AlertIcon,
  BookingCategoryIcon,
  CheckIcon,
  CloseIcon,
  CopyIcon,
  EditIcon,
  ExternalLinkIcon,
  ListIcon,
  LockIcon,
  MapPinIcon,
  MoreIcon,
  PlusIcon,
  TicketIcon,
  TrashIcon,
} from "../Icons";
import { bookingBadgeClass, bookingPillActionClass, ticketListClass } from "./bookingControlStyles";
import { fieldHintClass, metaTextClass, pillClass } from "../uiClasses";
import {
  formatBookingDetailSchedule,
  formatFileSize,
  formatTicketMediaLabel,
  isTicketForUser,
  sanitizeHttpUrl,
  type ResolvedBooking,
} from "./bookingsModel";

const overflowTriggerClass =
  "inline-flex size-10 cursor-pointer list-none items-center justify-center rounded-pill border border-solid " +
  "border-transparent bg-transparent text-text-secondary " +
  "[transition:background-color_var(--transition-fast),color_var(--transition-fast)] " +
  "[&::-webkit-details-marker]:hidden [&:hover]:bg-surface-subtle [&:hover]:text-text-primary " +
  "group-open/booking-menu:bg-surface-subtle group-open/booking-menu:text-text-primary";

const overflowPopoverClass =
  "absolute right-0 top-[calc(100%_+_6px)] z-40 min-w-52.5 p-1.5 rounded-2xl border border-solid border-divider " +
  "bg-surface shadow-dialog flex flex-col gap-0.5";

const overflowActionLayout =
  "flex items-center gap-2.5 w-full min-h-10 px-3 py-0 border-0 rounded-field bg-transparent " +
  "text-[0.875rem] text-left no-underline cursor-pointer [transition:background-color_var(--transition-fast)] " +
  "[&:hover:not(:disabled)]:bg-surface-subtle disabled:opacity-[0.45] disabled:cursor-not-allowed";
const overflowActionClass = `${overflowActionLayout} text-text-primary font-medium`;
const overflowRemoveActionClass = `${overflowActionLayout} text-[color:var(--color-error)] font-semibold`;

interface HolderInfo {
  primaryName: string;
  avatarText: string;
  isAssignedToMe: boolean;
}

export interface BookingDetailDrawerProps {
  entry: ResolvedBooking;
  tripZone?: string | null;
  tripRole?: string | null;
  currentUserId: string | null;
  online: boolean;
  canManageBookings: boolean;
  onEditStay?: (stay: TripStay) => void;
  onEditTransport?: (transport: TripTransport) => void;
  effectiveCanEditStops: boolean;
  ticketsSupported: boolean;
  ticketsLoading: boolean;
  activeVisibleTickets: Ticket[];
  totalBookingTickets: number;
  shortcutStop?: ItineraryStop;
  highlightedStopId?: string;
  showShortcutTickets: boolean;
  copiedId: string | null;
  stopIndex: Map<string, { stop: ItineraryStop; dayNumber: number | null; slotDate: string }>;
  describeHolders: (ticket: Ticket) => HolderInfo;
  describeSharing: (ticket: Ticket) => string;
  onClose: () => void;
  onCopyReference: (id: string, value: string) => void;
  onExpandAllBookingTickets: () => void;
  onViewLinkedStop: (stop: ItineraryStop) => void;
  onEditStop: (stop: ItineraryStop) => void;
  onShowOnMap: (stop: ItineraryStop) => void;
  onEditBooking: (booking: TripBooking) => void;
  onDeleteBooking: (booking: TripBooking) => void;
  onAddTicket: (bookingId: string) => void;
  onArchiveUnavailable: (bookingId: string) => void;
  onOpenTicketFile: (ticket: Ticket, bookingTitle: string, holderLabel: string) => void;
  onEditTicket: (ticket: Ticket) => void;
  onDeleteTicket: (ticket: Ticket) => void;
}

function getBookingAddressSummary(resolved: ResolvedBooking): string | null {
  const { booking, linkedStops } = resolved;
  if (linkedStops.length === 0) return null;
  const first = linkedStops[0]!.stop;
  if (booking.category === "transport") {
    const from = first.location?.name;
    const to = first.arrivalLocation?.name;
    if (from && to) return `${from} -> ${to}`;
    return from || to || null;
  }
  return first.location?.address || first.location?.name || null;
}

export function BookingDetailDrawer({
  entry,
  tripZone,
  tripRole,
  currentUserId,
  online,
  canManageBookings,
  onEditStay,
  onEditTransport,
  effectiveCanEditStops,
  ticketsSupported,
  ticketsLoading,
  activeVisibleTickets,
  totalBookingTickets,
  shortcutStop,
  highlightedStopId,
  showShortcutTickets,
  copiedId,
  stopIndex,
  describeHolders,
  describeSharing,
  onClose,
  onCopyReference,
  onExpandAllBookingTickets,
  onViewLinkedStop,
  onEditStop,
  onShowOnMap,
  onEditBooking,
  onDeleteBooking,
  onAddTicket,
  onArchiveUnavailable,
  onOpenTicketFile,
  onEditTicket,
  onDeleteTicket,
}: BookingDetailDrawerProps) {
  const drawerRef = useRef<HTMLDivElement>(null);
  const closeBtnRef = useRef<HTMLButtonElement>(null);
  const bookingMenuRef = useRef<HTMLDetailsElement>(null);
  const onCloseRef = useRef(onClose);
  const previousFocusRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    onCloseRef.current = onClose;
  }, [onClose]);

  useEffect(() => {
    previousFocusRef.current = document.activeElement as HTMLElement | null;
    closeBtnRef.current?.focus();

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        // Ignore if a nested modal/dialog is open above this drawer.
        const openDialogs = document.querySelectorAll('[role="dialog"]');
        const lastDialog = openDialogs[openDialogs.length - 1];
        if (lastDialog && drawerRef.current && lastDialog !== drawerRef.current) {
          return;
        }
        event.preventDefault();
        onCloseRef.current();
      }
    };
    document.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("keydown", handleKeyDown);
      if (previousFocusRef.current?.isConnected) {
        previousFocusRef.current.focus();
      }
    };
  }, []);

  const activeBooking = entry.booking;
  const activeSafeUrl = sanitizeHttpUrl(activeBooking.url);
  const activeAddress = getBookingAddressSummary(entry);
  const activeSchedule = formatBookingDetailSchedule(entry, tripZone);
  const singleLinkedStop = entry.linkedStops.length === 1 ? entry.linkedStops[0]! : null;
  const singleLinkedHasCoords = Boolean(
    singleLinkedStop &&
      (coordinates(singleLinkedStop.stop.location) ||
        coordinates(singleLinkedStop.stop.arrivalLocation)),
  );

  return (
    <div
      className="booking-drawer-backdrop fixed inset-0 z-70 bg-[rgba(0,0,0,0.42)] flex justify-end items-stretch
        [@media_(max-width:_640px)]:items-end [@media_(max-width:_640px)]:justify-center"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) {
          onClose();
        }
      }}
    >
      <div
        ref={drawerRef}
        className="booking-drawer-panel w-[min(500px,100vw)] max-h-dvh overflow-y-auto bg-surface text-text-primary border-l
          [border-left-style:solid] border-l-divider p-6 flex flex-col gap-5 shadow-dialog
          [@media_(max-width:_640px)]:w-full [@media_(max-width:_640px)]:max-h-[92dvh]
          [@media_(max-width:_640px)]:border-l-0 [@media_(max-width:_640px)]:border-t
          [@media_(max-width:_640px)]:[border-top-style:solid] [@media_(max-width:_640px)]:border-t-divider
          [@media_(max-width:_640px)]:rounded-t-3xl [@media_(max-width:_640px)]:p-5"
        role="dialog"
        aria-modal="true"
        aria-label={`Booking details for ${activeBooking.title}`}
      >
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-center gap-2 flex-wrap">
            <span className={pillClass("category", `pill--${activeBooking.category}`)}>
              <BookingCategoryIcon category={activeBooking.category} size={14} />
              <span>{BOOKING_CATEGORY_LABELS[activeBooking.category]}</span>
            </span>
            {activeBooking.isLegacy && <span className={pillClass()}>Stop reference</span>}
          </div>

          <div className="flex items-center gap-1.5">
            {canManageBookings && activeBooking.sourceBooking && (
              <details className="group/booking-menu relative" ref={bookingMenuRef}>
                <summary
                  className={overflowTriggerClass}
                  role="button"
                  aria-label={`More actions for ${activeBooking.title}`}
                  title="Booking actions"
                >
                  <MoreIcon size={18} />
                </summary>
                <div
                  className={overflowPopoverClass}
                  role="group"
                  aria-label={`Actions for ${activeBooking.title}`}
                >
                  <button
                    type="button"
                    className={overflowActionClass}
                    disabled={!online}
                    onClick={() => {
                      bookingMenuRef.current?.removeAttribute("open");
                      onEditBooking(activeBooking.sourceBooking!);
                    }}
                  >
                    <EditIcon size={15} />
                    <span>Edit booking</span>
                  </button>
                  {ticketsSupported && (
                    <button
                      type="button"
                      className={overflowActionClass}
                      disabled={!online}
                      onClick={() => {
                        bookingMenuRef.current?.removeAttribute("open");
                        onAddTicket(activeBooking.id);
                      }}
                    >
                      <TicketIcon size={15} />
                      <span>Add file or link</span>
                    </button>
                  )}
                  <hr className="mx-1.5 my-1 border-0 border-t [border-top-style:solid] border-divider" />
                  <button
                    type="button"
                    className={overflowRemoveActionClass}
                    disabled={!online}
                    onClick={() => {
                      bookingMenuRef.current?.removeAttribute("open");
                      onDeleteBooking(activeBooking.sourceBooking!);
                    }}
                  >
                    <TrashIcon size={15} />
                    <span>Delete booking</span>
                  </button>
                </div>
              </details>
            )}
            <button
              ref={closeBtnRef}
              type="button"
              className="inline-flex items-center justify-center min-w-11 min-h-11 rounded-full border border-solid
                border-divider bg-surface text-text-primary cursor-pointer [&:hover]:bg-surface-subtle"
              aria-label="Close booking details"
              title="Close"
              onClick={onClose}
            >
              <CloseIcon size={18} />
            </button>
          </div>
        </div>

        <div className="flex flex-col gap-1.5">
          <h3 className="m-0 text-[1.5rem] leading-[1.22] font-[750] tracking-[-0.025em] text-text-primary wrap-anywhere">{activeBooking.title}</h3>
          {activeSchedule && (
            <p className="m-0 text-[0.9375rem] leading-[1.45] text-text-secondary tabular-nums">{activeSchedule}</p>
          )}
          {activeAddress && entry.linkedStops.length <= 1 && (
            <p className="m-0 text-[0.9375rem] leading-[1.45] text-text-secondary">{activeAddress}</p>
          )}
        </div>

        {entry.discrepancies.length > 0 && (
          <div className="flex flex-col gap-1.5 px-4 py-3 rounded-field border border-solid border-error-border
                 bg-surface-subtle text-[0.875rem] leading-[1.45] text-text-primary" role="alert">
            <span className="inline-flex items-center gap-1.5 font-semibold">
              <AlertIcon size={16} />
              <span>Confirmed time differs from plan</span>
            </span>
            <ul className="m-0 pl-5 flex flex-col gap-1 text-text-secondary tabular-nums">
              {entry.discrepancies.map((item) => (
                <li key={item.stop.id}>
                  <strong>{item.stop.title}</strong>: Booked {item.bookedText} - Planned{" "}
                  {item.plannedText}
                </li>
              ))}
            </ul>
          </div>
        )}

        {singleLinkedStop && (
          <div className="flex flex-col gap-2">
            <button
              type="button"
              className="inline-flex items-center justify-center gap-2 w-full min-h-11 px-4 py-0 rounded-pill border
                border-solid border-divider bg-surface text-text-primary text-[0.9375rem] font-semibold
                [transition:background-color_var(--transition-fast),border-color_var(--transition-fast)]
                [&:hover]:bg-surface-subtle [&:hover]:border-action"
              onClick={() => onViewLinkedStop(singleLinkedStop.stop)}
            >
              <ListIcon size={16} />
              <span>View in plan</span>
            </button>
            {(effectiveCanEditStops || singleLinkedHasCoords) && (
              <div className="flex items-center gap-2 flex-wrap">
                {effectiveCanEditStops && (
                  <button
                    type="button"
                    className={bookingPillActionClass}
                    onClick={() => onEditStop(singleLinkedStop.stop)}
                  >
                    <EditIcon size={14} />
                    <span>Edit stop</span>
                  </button>
                )}
                {singleLinkedHasCoords && (
                  <button
                    type="button"
                    className={bookingPillActionClass}
                    onClick={() => onShowOnMap(singleLinkedStop.stop)}
                  >
                    <MapPinIcon size={14} />
                    <span>Show on map</span>
                  </button>
                )}
              </div>
            )}
          </div>
        )}

        {entry.linkedStops.length > 1 && (
          <div className="flex flex-col gap-2">
            <span className="text-[0.8125rem] font-medium text-text-secondary">
              Linked events under this confirmation ({entry.linkedStops.length})
            </span>
            <ul className="list-none m-0 p-0 flex flex-col gap-2">
              {entry.linkedStops.map(({ stop, dayNumber }, index) => {
                const isTransport =
                  activeBooking.category === "transport";
                const legLabel =
                  isTransport && entry.linkedStops.length === 2
                    ? index === 0
                      ? "Outbound"
                      : "Return"
                    : `Leg ${index + 1}`;
                const schedule = formatStopSchedule(
                  stop.dayDate,
                  stop.start,
                  stop.end,
                  tripZone,
                );
                const timeText = [schedule.startText, schedule.endText]
                  .filter(Boolean)
                  .join(" - ");
                const routeText =
                  stop.location?.name && stop.arrivalLocation?.name
                    ? `${stop.location.name} -> ${stop.arrivalLocation.name}`
                    : stop.location?.name ?? null;
                const hasCoords = Boolean(
                  coordinates(stop.location) || coordinates(stop.arrivalLocation),
                );
                const isHighlighted = highlightedStopId === stop.id;
                return (
                  <li
                    key={stop.id}
                    className={`flex items-center justify-between gap-3 flex-wrap px-4 py-3 rounded-field border border-solid ${isHighlighted ? "border-action bg-selected" : "border-divider bg-surface-subtle"}`}
                  >
                    <div className="flex flex-col gap-0.5 min-w-0 flex-1">
                      <span className="text-[0.9375rem] font-semibold text-text-primary">
                        <span className={bookingBadgeClass}>{legLabel}</span>{" "}
                        {stop.title}
                      </span>
                      <span className="text-[0.8125rem] text-text-secondary tabular-nums">
                        {dayNumber ? `Day ${dayNumber} · ` : ""}
                        {formatLocalDateLong(stop.dayDate)}
                        {timeText ? ` · ${timeText}` : ""}
                        {schedule.dayOffsetBadge ? ` ${schedule.dayOffsetBadge}` : ""}
                      </span>
                      {routeText && (
                        <span className="text-[0.8125rem] text-text-secondary">{routeText}</span>
                      )}
                    </div>
                    <div className="flex items-center gap-2 flex-wrap">
                      <button
                        type="button"
                        className={bookingPillActionClass}
                        onClick={() => onViewLinkedStop(stop)}
                      >
                        <ListIcon size={14} />
                        <span>View</span>
                      </button>
                      {hasCoords && (
                        <button
                          type="button"
                          className={bookingPillActionClass}
                          onClick={() => onShowOnMap(stop)}
                          aria-label={`Show ${stop.title} on map`}
                        >
                          <MapPinIcon size={14} />
                        </button>
                      )}
                    </div>
                  </li>
                );
              })}
            </ul>
          </div>
        )}

        {entry.linkedStays.map((stay) => (
          <section key={stay.id} className="flex flex-col gap-2">
            {stay.title !== activeBooking.title && <strong>{stay.title}</strong>}
            <p className="tabular-nums">{staySchedule(stay)}</p>
            <p>{stay.location?.address ?? stay.location?.name}</p>
            {canManageBookings && onEditStay && (
              <button type="button" className={bookingPillActionClass} disabled={!online}
                onClick={() => onEditStay(stay)}>Edit stay</button>
            )}
          </section>
        ))}
        {entry.linkedTransports.map((transport) => (
          <section key={transport.id} className="flex flex-col gap-2">
            {transport.title !== activeBooking.title && <strong>{transport.title}</strong>}
            {transport.segments.map((segment) => (
              <div key={segment.id}>
                <strong>{segmentRoute(segment)}</strong>
                <p className="tabular-nums">{segmentSchedule(segment)}</p>
                <p>{[segment.carrier, segment.serviceNumber].filter(Boolean).join(" ")}</p>
              </div>
            ))}
            {canManageBookings && onEditTransport && (
              <button type="button" className={bookingPillActionClass} disabled={!online}
                onClick={() => onEditTransport(transport)}>Edit transportation</button>
            )}
          </section>
        ))}
        {entry.linkedStops.length === 0 && !entry.linkedStays.length && !entry.linkedTransports.length && !activeBooking.isLegacy && (
          <div className="flex flex-col gap-2">
            <p className={fieldHintClass}>Not linked to a plan stop yet.</p>
            {canManageBookings && activeBooking.sourceBooking && (
              <button
                type="button"
                className={bookingPillActionClass}
                disabled={!online}
                onClick={() => onEditBooking(activeBooking.sourceBooking!)}
              >
                <ListIcon size={14} />
                <span>Link to stop</span>
              </button>
            )}
          </div>
        )}

        {(activeBooking.referenceCode ||
          activeBooking.provider ||
          activeSafeUrl ||
          activeBooking.notes) && (
          <>
            <hr className="m-0 border-0 border-t [border-top-style:solid] border-divider" />
            <div className="flex flex-col gap-3">
              <div className="flex items-center justify-between gap-3 flex-wrap">
                <div className="flex flex-col gap-1 min-w-0">
                  <span className="text-[0.8125rem] font-medium text-text-secondary">Confirmation reference</span>
                  {activeBooking.provider && (
                    <span className="text-[0.875rem] font-semibold text-text-primary">{activeBooking.provider}</span>
                  )}
                  {activeBooking.referenceCode ? (
                    <code className="font-mono text-[1.25rem] leading-[1.3] font-semibold tracking-[0.02em] text-text-primary
                            wrap-anywhere tabular-nums">
                      {activeBooking.referenceCode}
                    </code>
                  ) : (
                    <span className={metaTextClass}>No reference code</span>
                  )}
                </div>

                <div className="flex items-center gap-2 flex-wrap">
                  {activeBooking.referenceCode && (
                    <button
                      type="button"
                      className={bookingPillActionClass}
                      onClick={() =>
                        onCopyReference(activeBooking.id, activeBooking.referenceCode!)
                      }
                      aria-label={`Copy booking reference ${activeBooking.referenceCode}`}
                    >
                      {copiedId === activeBooking.id ? (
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
                  )}
                  {activeSafeUrl && (
                    <a
                      href={activeSafeUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      className={bookingPillActionClass}
                      aria-label={`Open booking link for ${activeBooking.provider || activeBooking.referenceCode || activeBooking.title}`}
                    >
                      <ExternalLinkIcon size={15} />
                      <span>Open link</span>
                    </a>
                  )}
                </div>
              </div>

              {activeBooking.notes && (
                <div className="flex flex-col gap-1">
                  <span className="text-[0.8125rem] font-medium text-text-secondary">Notes (shared with trip)</span>
                  <p className="m-0 text-[0.9375rem] leading-[1.5] text-text-primary whitespace-pre-wrap wrap-anywhere">{activeBooking.notes}</p>
                </div>
              )}
            </div>
          </>
        )}

        {activeBooking.sourceBooking && (
          <>
            <hr className="m-0 border-0 border-t [border-top-style:solid] border-divider" />
            <section className="flex flex-col gap-3" aria-label="Passes">
              <div className="flex items-center justify-between gap-3 flex-wrap">
                <h4 className="m-0 text-[1.125rem] font-bold tracking-[-0.015em] text-text-primary">
                  {showShortcutTickets ? `Passes for ${shortcutStop?.title}` : "Passes & files"}
                </h4>
                {showShortcutTickets && totalBookingTickets > activeVisibleTickets.length && (
                  <button
                    type="button"
                    className={bookingPillActionClass}
                    onClick={onExpandAllBookingTickets}
                  >
                    Show all booking passes
                  </button>
                )}
                {tripRole === "owner" && ticketsSupported && activeBooking.sourceBooking && (
                  <button
                    type="button"
                    className={bookingPillActionClass}
                    disabled={!online}
                    onClick={() => onArchiveUnavailable(activeBooking.id)}
                  >
                    Delete unavailable uploads
                  </button>
                )}
                {canManageBookings && ticketsSupported && (
                  <button
                    type="button"
                    className={bookingPillActionClass}
                    disabled={!online}
                    onClick={() => onAddTicket(activeBooking.id)}
                  >
                    <PlusIcon size={15} />
                    <span>Add file or link</span>
                  </button>
                )}
              </div>

              {!ticketsSupported ? (
                <p className="m-0 p-4 rounded-field bg-surface-subtle text-text-secondary text-[0.875rem] leading-[1.45]">
                  Pass uploads are not enabled on this server version. Confirmation references
                  and links above remain available.
                </p>
              ) : ticketsLoading && activeVisibleTickets.length === 0 ? (
                <p className="m-0 p-4 rounded-field bg-surface-subtle text-text-secondary text-[0.875rem] leading-[1.45]">Loading passes...</p>
              ) : showShortcutTickets && activeVisibleTickets.length === 0 ? (
                <p className="m-0 p-4 rounded-field bg-surface-subtle text-text-secondary text-[0.875rem] leading-[1.45]">No current pass matches this event.</p>
              ) : activeVisibleTickets.length === 0 ? (
                <p className="m-0 p-4 rounded-field bg-surface-subtle text-text-secondary text-[0.875rem] leading-[1.45]">
                  No passes visible to your account for this booking yet. A confirmation code
                  is not a boarding pass - upload an original PDF, JPEG, or PNG or add an
                  issuer link.
                </p>
              ) : (
                <ul className={ticketListClass}>
                  {activeVisibleTickets.map((ticket) => {
                    const holderInfo = describeHolders(ticket);
                    const sharingLabel = describeSharing(ticket);
                    const mediaLabel = formatTicketMediaLabel(ticket);
                    const sizeText = formatFileSize(ticket.sizeBytes);
                    const safeTicketUrl = sanitizeHttpUrl(ticket.url);
                    const isFileTicket = Boolean(ticket.mediaType);
                    const isUploader = Boolean(
                      currentUserId && ticket.uploaderId === currentUserId,
                    );
                    const forMe = isTicketForUser(ticket, currentUserId);

                    return (
                      <li key={ticket.id} className="flex items-center justify-between gap-3 p-4 rounded-2xl border
                                            border-solid border-divider bg-surface flex-wrap">
                        <div className="flex items-center gap-3 min-w-0 flex-1">
                          <div className="flex flex-col gap-0.5 min-w-0">
                            <span className="flex items-center gap-1.5 flex-wrap">
                              <span className="text-[0.9375rem] font-bold text-text-primary wrap-anywhere">
                                {holderInfo.primaryName}
                              </span>
                              {forMe && <span className={bookingBadgeClass}>Mine</span>}
                            </span>
                            <span className="text-[0.8125rem] text-text-secondary wrap-anywhere tabular-nums">
                              {ticket.holderIds.length > 0 ? `${ticket.label} · ` : ""}
                              {isFileTicket
                                ? online
                                  ? mediaLabel
                                  : `${mediaLabel} · Offline`
                                : "Issuer link (online)"}
                              {ticket.stopId &&
                                ` · ${stopIndex.get(ticket.stopId)?.stop.title ?? "Unlinked segment"}`}
                              {sizeText ? ` · ${sizeText}` : ""}
                            </span>
                            <span className="inline-flex items-center gap-[5px] text-[0.75rem] text-text-secondary">
                              <LockIcon size={12} />
                              <span>{sharingLabel}</span>
                            </span>
                          </div>
                        </div>

                        <div className="flex items-center gap-2 shrink-0">
                          {isFileTicket ? (
                            <button
                              type="button"
                              className={bookingPillActionClass}
                              disabled={!online}
                              onClick={() =>
                                onOpenTicketFile(
                                  ticket,
                                  activeBooking.title,
                                  holderInfo.primaryName,
                                )
                              }
                              aria-label={`Open ${ticket.label} for ${holderInfo.primaryName}`}
                            >
                              <TicketIcon size={15} />
                              <span>Open</span>
                            </button>
                          ) : safeTicketUrl ? (
                            <a
                              href={safeTicketUrl}
                              target="_blank"
                              rel="noopener noreferrer"
                              className={bookingPillActionClass}
                              aria-label={`Open ${ticket.label} in issuer app`}
                            >
                              <ExternalLinkIcon size={15} />
                              <span>Open in issuer app</span>
                            </a>
                          ) : null}

                          {isUploader && (
                            <details className="group/booking-menu relative">
                              <summary
                                className={overflowTriggerClass}
                                role="button"
                                aria-label={`More actions for ticket ${ticket.label}`}
                                title="Pass actions"
                              >
                                <MoreIcon size={17} />
                              </summary>
                              <div
                                className={overflowPopoverClass}
                                role="group"
                                aria-label={`Actions for ticket ${ticket.label}`}
                              >
                                {canManageBookings && (
                                  <button
                                    type="button"
                                    className={overflowActionClass}
                                    disabled={!online}
                                    onClick={(event) => {
                                      event.currentTarget
                                        .closest("details")
                                        ?.removeAttribute("open");
                                      onEditTicket(ticket);
                                    }}
                                  >
                                    <EditIcon size={15} />
                                    <span>Edit sharing or replace</span>
                                  </button>
                                )}
                                <hr className="mx-1.5 my-1 border-0 border-t [border-top-style:solid] border-divider" />
                                <button
                                  type="button"
                                  className={overflowRemoveActionClass}
                                  disabled={!online}
                                  onClick={(event) => {
                                    event.currentTarget
                                      .closest("details")
                                      ?.removeAttribute("open");
                                    onDeleteTicket(ticket);
                                  }}
                                >
                                  <TrashIcon size={15} />
                                  <span>Delete ticket</span>
                                </button>
                              </div>
                            </details>
                          )}
                        </div>
                      </li>
                    );
                  })}
                </ul>
              )}

              {ticketsSupported && (
                <p className="m-0 text-[0.8125rem] leading-[1.45] text-text-secondary">
                  {activeVisibleTickets.length > 0
                    ? "Each traveler can only open passes shared with them. Only the uploader can replace or delete a pass."
                    : "Passes are private to their uploader and selected recipients."}
                </p>
              )}
            </section>
          </>
        )}
      </div>
    </div>
  );
}
