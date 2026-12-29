import { Fragment, useRef, useState, type MouseEvent } from "react";
import type { ItineraryStop, TripBooking } from "../../api/types";
import { copyTextToClipboard } from "../../lib/clipboard";
import {
  CheckIcon,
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

const stopActionsLinkClass =
  "[.stop-actions-popover_&]:flex [.stop-actions-popover_&]:items-center [.stop-actions-popover_&]:gap-2 " +
  "[.stop-actions-popover_&]:min-h-10 [.stop-actions-popover_&]:px-[9px] [.stop-actions-popover_&]:py-0 " +
  "[.stop-actions-popover_&]:rounded-lg [.stop-actions-popover_&]:text-text-primary " +
  "[.stop-actions-popover_&]:no-underline [.stop-actions-popover_&]:[font-size:inherit] " +
  "[.stop-actions-popover_&:hover]:bg-surface-subtle [.stop-actions-popover_&:focus-visible]:bg-surface-subtle";

const planIconBtnClass =
  "inline-flex h-8 w-8 items-center justify-center border-0 rounded-lg text-text-secondary bg-transparent " +
  "[&:hover:not(:disabled)]:text-text-primary [&:hover:not(:disabled)]:bg-surface-subtle disabled:cursor-not-allowed " +
  "disabled:opacity-35";

const stopActionsPopoverClass =
  "stop-actions-popover [.plan-reading_&]:w-[min(250px,100cqw)] [.plan-reading_&]:max-h-[min(260px,32dvh)] " +
  "[.plan-reading_&]:overflow-auto [.plan-reading_&]:overscroll-contain " +
  "[.plan-reading_.stop-actions-menu[data-open-above]_&]:[inset:auto_0_calc(100%_+_4px)_auto]";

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
  onLocate?: (stop: ItineraryStop) => void;
  onMoveUp: (stop: ItineraryStop) => void;
  onMoveDown: (stop: ItineraryStop) => void;
  onMoveDay: (stop: ItineraryStop) => void;
  onEdit: (stop: ItineraryStop) => void;
  onDelete: (stop: ItineraryStop) => void;
}) {
  const ref = useRef<HTMLDetailsElement>(null);
  const [copied, setCopied] = useState<string>();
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
      className="stop-actions-menu [&:not(.plan-reading_*)_summary_svg]:[transform:rotate(90deg)]"
      ref={ref}
      onToggle={(event) => {
        const menu = event.currentTarget;
        if (!menu.open) return;
        const scroller = menu.closest(".plan-reading");
        const bounds = menu.getBoundingClientRect();
        const available = scroller?.getBoundingClientRect();
        menu.toggleAttribute("data-open-above", Boolean(available && available.bottom - bounds.bottom < bounds.top - available.top));
      }}
      onKeyDown={(event) => {
        if (event.key !== "Escape" || !ref.current?.open) return;
        event.preventDefault();
        ref.current.open = false;
        ref.current.querySelector("summary")?.focus();
      }}
    >
      <summary
        role="button"
        className={planIconBtnClass}
        aria-label={`More actions for ${stop.title}`}
        title="Stop actions"
      >
        <MoreIcon size={17} />
      </summary>
      <div className={stopActionsPopoverClass} role="group" aria-label={`Actions for ${stop.title}`}>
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
              className="stop-actions-danger"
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
