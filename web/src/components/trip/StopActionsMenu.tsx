import { Fragment, useRef, useState, type MouseEvent } from "react";
import type { ItineraryStop, TripBooking } from "../../api/types";
import { useFloatingMenu } from "../../lib/useFloatingMenu";
import { copyTextToClipboard } from "../../lib/clipboard";
import {
  CheckIcon,
  ClockIcon,
  ChevronDownIcon,
  CopyIcon,
  ChevronUpIcon,
  DirectionsIcon,
  EditIcon,
  ExternalLinkIcon,
  MapPinIcon,
  MoreIcon,
  SwapDaysIcon,
  TicketIcon,
  TrashIcon,
} from "../Icons";
import {
  stopActionsDangerClass,
  stopActionsLinkClass,
  stopActionsMenuClass,
  stopActionsPopoverClass,
} from "./stopActionsClasses";

const planIconBtnClass =
  "inline-flex h-8 w-8 items-center justify-center border-0 rounded-lg text-text-secondary bg-transparent " +
  "[&:hover:not(:disabled)]:text-text-primary [&:hover:not(:disabled)]:bg-surface-subtle disabled:cursor-not-allowed " +
  "disabled:opacity-35";

export function StopActionsMenu({
  stop,
  index,
  totalOnDay,
  busy,
  canEdit = true,
  directionsUrl,
  directionsLabel = "Directions",
  bookingId,
  linkedBookings,
  onOpenBooking,
  onLocate,
  onProgress,
  onMoveUp,
  onMoveDown,
  onMoveDay,
  onEdit,
  onDelete,
}: {
  stop: ItineraryStop;
  index: number;
  totalOnDay: number;
  busy: boolean;
  canEdit?: boolean;
  directionsUrl?: string | null;
  directionsLabel?: string;
  bookingId?: string;
  linkedBookings?: TripBooking[];
  onOpenBooking?: (bookingId: string) => void;
  onProgress?: () => void;
  onLocate?: (stop: ItineraryStop) => void;
  onMoveUp: (stop: ItineraryStop) => void;
  onMoveDown: (stop: ItineraryStop) => void;
  onMoveDay: (stop: ItineraryStop) => void;
  onEdit: (stop: ItineraryStop) => void;
  onDelete: (stop: ItineraryStop) => void;
}) {
  const ref = useRef<HTMLDetailsElement>(null);
  const [copied, setCopied] = useState<string>();
  const [open, setOpen] = useState(false);

  const triggerRef = useRef<HTMLElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  const topLayer = typeof HTMLElement !== "undefined" && typeof HTMLElement.prototype.showPopover === "function";
  const position = useFloatingMenu({
    open,
    triggerRef,
    menuRef,
    align: "end",
    fixed: topLayer,
    onClose: () => ref.current?.removeAttribute("open"),
  });

  const bookings = linkedBookings?.length ? linkedBookings : stop.bookings;
  const addresses = [
    { label: stop.arrivalLocation ? "Copy departure address" : "Copy address", value: stop.location?.address },
    { label: "Copy arrival address", value: stop.arrivalLocation?.address },
  ];
  const closeAfter =
    (action: (stop: ItineraryStop) => void) => (event: MouseEvent<HTMLButtonElement>) => {
      action(stop);
      ref.current?.removeAttribute("open");
      event.currentTarget.closest("details")?.querySelector("summary")?.focus();
    };

  const canOpenBooking = Boolean(bookingId && onOpenBooking);
  const hasStopDetails = Boolean(linkedBookings && (bookings.length || addresses.some(({ value }) => value)));
  if (!canEdit && !directionsUrl && !canOpenBooking && !hasStopDetails) {
    return null;
  }

  function copyAction(label: string, value: string) {
    return (
      <button key={label} type="button" aria-label={label} onClick={async () => {
        if (await copyTextToClipboard(value)) setCopied(label);
      }}>
        {copied === label ? <CheckIcon size={15} /> : <CopyIcon size={15} />}
        {copied === label ? "Copied" : label}
      </button>
    );
  }

  return (
    <details
      className={`${stopActionsMenuClass} [&:not(.plan-reading_*)_summary_svg]:[transform:rotate(90deg)]`}
      ref={ref}
      onBlur={(event) => {
        if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) {
          event.currentTarget.open = false;
        }
      }}
      onToggle={(event) => {
        if (event.target !== event.currentTarget) return;
        const expanded = event.currentTarget.open;
        setOpen(expanded);
        // Keep native disclosure semantics and tab order while escaping the
        // itinerary's scroll clipping, especially on short landscape screens.
        if (topLayer) {
          if (expanded) menuRef.current?.showPopover();
          else menuRef.current?.hidePopover();
        }
      }}
      data-open-above={position?.placement === "top" || undefined}
      onKeyDown={(event) => {
        if (event.key !== "Escape" || !ref.current?.open) return;
        event.preventDefault();
        ref.current.open = false;
        ref.current.querySelector("summary")?.focus();
      }}
    >
      <summary
        ref={triggerRef}
        role="button"
        className={planIconBtnClass}
        aria-label={`More actions for ${stop.title}`}
        title="Stop actions"
      >
        <MoreIcon size={17} />
      </summary>
      <div
        ref={menuRef}
        popover={topLayer ? "manual" : undefined}
        className={stopActionsPopoverClass}
        style={position?.style}
        role="group"
        aria-label={`Actions for ${stop.title}`}
      >
        {linkedBookings && <span className="sr-only" role="status">{copied && "Copied to clipboard"}</span>}
        {bookingId && !linkedBookings && onOpenBooking && (
          <button
            type="button"
            onClick={(event) => {
              onOpenBooking(bookingId);
              ref.current?.removeAttribute("open");
              event.currentTarget.closest("details")?.querySelector("summary")?.focus();
            }}
          >
            <TicketIcon size={15} />
            View booking
          </button>
        )}
        {linkedBookings && bookings.map((booking) => {
          const label = "title" in booking ? booking.title : booking.referenceCode;
          return (
            <Fragment key={booking.id}>
              {onOpenBooking && (
                <button type="button" onClick={closeAfter(() => onOpenBooking(booking.id))}>
                  <TicketIcon size={15} />
                  {bookings.length > 1 ? `View ${label}` : "View booking"}
                </button>
              )}
              {booking.referenceCode && copyAction(`Copy booking reference ${booking.referenceCode}`, booking.referenceCode)}
              {booking.url && (
                <a href={booking.url} target="_blank" rel="noopener noreferrer" className={stopActionsLinkClass}>
                  <ExternalLinkIcon size={15} />
                  Open booking link
                </a>
              )}
            </Fragment>
          );
        })}
        {linkedBookings && addresses.map(({ label, value }) => value && copyAction(label, value))}
        {directionsUrl && (
          <a
            href={directionsUrl}
            target="_blank"
            rel="noopener noreferrer"
            className={stopActionsLinkClass}
            onClick={() => ref.current?.removeAttribute("open")}
          >
            <DirectionsIcon size={15} />
            {directionsLabel}
          </a>
        )}
        {canEdit && (
          <>
            {onProgress && (
              <button type="button" disabled={busy} onClick={closeAfter(onProgress)}>
                <ClockIcon size={15} /> Update progress
              </button>
            )}
            {onLocate && (
              <button type="button" disabled={busy} onClick={closeAfter(onLocate)}>
                <MapPinIcon size={15} />
                {stop.location ? "Change location" : "Set location"}
              </button>
            )}
            <button type="button" disabled={busy || index === 0} onClick={closeAfter(onMoveUp)}>
              <ChevronUpIcon size={15} />
              Move up
            </button>
            <button
              type="button"
              disabled={busy || index >= totalOnDay - 1}
              onClick={closeAfter(onMoveDown)}
            >
              <ChevronDownIcon size={15} />
              Move down
            </button>
            <button type="button" disabled={busy} onClick={closeAfter(onMoveDay)}>
              <SwapDaysIcon size={15} />
              Move to another day
            </button>
            <button type="button" disabled={busy} onClick={closeAfter(onEdit)}>
              <EditIcon size={15} />
              Edit
            </button>
            <button
              type="button"
              className={stopActionsDangerClass}
              disabled={busy}
              onClick={closeAfter(onDelete)}
            >
              <TrashIcon size={15} />
              Delete
            </button>
          </>
        )}
      </div>
    </details>
  );
}
