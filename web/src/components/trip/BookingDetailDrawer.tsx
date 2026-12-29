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
import {
  formatBookingDetailSchedule,
  formatFileSize,
  formatTicketMediaLabel,
  isTicketForUser,
  sanitizeHttpUrl,
  type ResolvedBooking,
} from "./bookingsModel";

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
      className="booking-drawer-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) {
          onClose();
        }
      }}
    >
      <div
        ref={drawerRef}
        className="booking-drawer-panel"
        role="dialog"
        aria-modal="true"
        aria-label={`Booking details for ${activeBooking.title}`}
      >
        <div className="booking-detail-top">
          <div className="booking-detail-badges">
            <span className={`pill pill--category pill--${activeBooking.category}`}>
              <BookingCategoryIcon category={activeBooking.category} size={14} />
              <span>{BOOKING_CATEGORY_LABELS[activeBooking.category]}</span>
            </span>
            {activeBooking.isLegacy && <span className="pill">Stop reference</span>}
          </div>

          <div className="booking-drawer-top-actions">
            {canManageBookings && activeBooking.sourceBooking && (
              <details className="booking-overflow-menu" ref={bookingMenuRef}>
                <summary
                  role="button"
                  aria-label={`More actions for ${activeBooking.title}`}
                  title="Booking actions"
                >
                  <MoreIcon size={18} />
                </summary>
                <div
                  className="booking-overflow-popover"
                  role="group"
                  aria-label={`Actions for ${activeBooking.title}`}
                >
                  <button
                    type="button"
                    className="booking-overflow-item"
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
                      className="booking-overflow-item"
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
                  <hr className="booking-overflow-divider" />
                  <button
                    type="button"
                    className="booking-overflow-item booking-overflow-item--danger"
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
              className="booking-drawer-close"
              aria-label="Close booking details"
              title="Close"
              onClick={onClose}
            >
              <CloseIcon size={18} />
            </button>
          </div>
        </div>

        <div className="booking-detail-header">
          <h3 className="booking-detail-title">{activeBooking.title}</h3>
          {activeSchedule && (
            <p className="booking-detail-schedule tabular">{activeSchedule}</p>
          )}
          {activeAddress && entry.linkedStops.length <= 1 && (
            <p className="booking-detail-address">{activeAddress}</p>
          )}
        </div>

        {entry.discrepancies.length > 0 && (
          <div className="booking-detail-discrepancy" role="alert">
            <span className="booking-detail-discrepancy-title">
              <AlertIcon size={16} />
              <span>Confirmed time differs from plan</span>
            </span>
            <ul className="booking-detail-discrepancy-list tabular">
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
          <div className="booking-linked-stops">
            <button
              type="button"
              className="booking-itinerary-btn"
              onClick={() => onViewLinkedStop(singleLinkedStop.stop)}
            >
              <ListIcon size={16} />
              <span>View in plan</span>
            </button>
            {(effectiveCanEditStops || singleLinkedHasCoords) && (
              <div className="booking-ref-actions">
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
          <div className="booking-linked-stops">
            <span className="booking-ref-label">
              Linked events under this confirmation ({entry.linkedStops.length})
            </span>
            <ul className="booking-linked-stop-list">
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
                    className={`booking-linked-stop-row${isHighlighted ? " booking-linked-stop-row--highlighted" : ""}`}
                  >
                    <div className="booking-linked-stop-info">
                      <span className="booking-linked-stop-title">
                        <span className={bookingBadgeClass}>{legLabel}</span>{" "}
                        {stop.title}
                      </span>
                      <span className="booking-linked-stop-meta tabular">
                        {dayNumber ? `Day ${dayNumber} · ` : ""}
                        {formatLocalDateLong(stop.dayDate)}
                        {timeText ? ` · ${timeText}` : ""}
                        {schedule.dayOffsetBadge ? ` ${schedule.dayOffsetBadge}` : ""}
                      </span>
                      {routeText && (
                        <span className="booking-linked-stop-meta">{routeText}</span>
                      )}
                    </div>
                    <div className="booking-linked-stop-actions">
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
          <section key={stay.id} className="booking-linked-stops">
            {stay.title !== activeBooking.title && <strong>{stay.title}</strong>}
            <p className="tabular">{staySchedule(stay)}</p>
            <p>{stay.location?.address ?? stay.location?.name}</p>
            {canManageBookings && onEditStay && (
              <button type="button" className={bookingPillActionClass} disabled={!online}
                onClick={() => onEditStay(stay)}>Edit stay</button>
            )}
          </section>
        ))}
        {entry.linkedTransports.map((transport) => (
          <section key={transport.id} className="booking-linked-stops">
            {transport.title !== activeBooking.title && <strong>{transport.title}</strong>}
            {transport.segments.map((segment) => (
              <div key={segment.id}>
                <strong>{segmentRoute(segment)}</strong>
                <p className="tabular">{segmentSchedule(segment)}</p>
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
          <div className="booking-linked-stops">
            <p className="field-hint">Not linked to a plan stop yet.</p>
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
            <hr className="booking-detail-divider" />
            <div className="booking-ref-section">
              <div className="booking-ref-row">
                <div className="booking-ref-copy-group">
                  <span className="booking-ref-label">Confirmation reference</span>
                  {activeBooking.provider && (
                    <span className="booking-provider">{activeBooking.provider}</span>
                  )}
                  {activeBooking.referenceCode ? (
                    <code className="booking-ref-code tabular">
                      {activeBooking.referenceCode}
                    </code>
                  ) : (
                    <span className="meta-text">No reference code</span>
                  )}
                </div>

                <div className="booking-ref-actions">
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
                <div className="booking-notes-block">
                  <span className="booking-ref-label">Notes (shared with trip)</span>
                  <p className="booking-notes-text">{activeBooking.notes}</p>
                </div>
              )}
            </div>
          </>
        )}

        {activeBooking.sourceBooking && (
          <>
            <hr className="booking-detail-divider" />
            <section className="booking-tickets-section" aria-label="Passes">
              <div className="booking-tickets-header">
                <h4 className="booking-tickets-heading">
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
                <p className="tickets-empty-copy">
                  Pass uploads are not enabled on this server version. Confirmation references
                  and links above remain available.
                </p>
              ) : ticketsLoading && activeVisibleTickets.length === 0 ? (
                <p className="tickets-empty-copy">Loading passes...</p>
              ) : showShortcutTickets && activeVisibleTickets.length === 0 ? (
                <p className="tickets-empty-copy">No current pass matches this event.</p>
              ) : activeVisibleTickets.length === 0 ? (
                <p className="tickets-empty-copy">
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
                      <li key={ticket.id} className="ticket-row">
                        <div className="ticket-row-lead">
                          <div className="ticket-row-copy">
                            <span className="ticket-holder-line">
                              <span className="ticket-holder-name">
                                {holderInfo.primaryName}
                              </span>
                              {forMe && <span className={bookingBadgeClass}>Mine</span>}
                            </span>
                            <span className="ticket-meta-line tabular">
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
                            <span className="ticket-access-line">
                              <LockIcon size={12} />
                              <span>{sharingLabel}</span>
                            </span>
                          </div>
                        </div>

                        <div className="ticket-row-actions">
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
                            <details className="booking-overflow-menu">
                              <summary
                                role="button"
                                aria-label={`More actions for ticket ${ticket.label}`}
                                title="Pass actions"
                              >
                                <MoreIcon size={17} />
                              </summary>
                              <div
                                className="booking-overflow-popover"
                                role="group"
                                aria-label={`Actions for ticket ${ticket.label}`}
                              >
                                {canManageBookings && (
                                  <button
                                    type="button"
                                    className="booking-overflow-item"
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
                                <hr className="booking-overflow-divider" />
                                <button
                                  type="button"
                                  className="booking-overflow-item booking-overflow-item--danger"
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
                <p className="tickets-access-footnote">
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
