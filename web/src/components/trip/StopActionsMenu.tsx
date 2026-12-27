import { useRef, type MouseEvent } from "react";
import type { ItineraryStop } from "../../api/types";
import {
  ChevronDownIcon,
  ChevronUpIcon,
  DirectionsIcon,
  EditIcon,
  MoreIcon,
  SwapDaysIcon,
  TicketIcon,
  TrashIcon,
} from "../Icons";

export function StopActionsMenu({
  stop,
  index,
  totalOnDay,
  busy,
  canEdit = true,
  directionsUrl,
  directionsLabel = "Directions",
  bookingId,
  onOpenBooking,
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
  onOpenBooking?: (bookingId: string) => void;
  onMoveUp: (stop: ItineraryStop) => void;
  onMoveDown: (stop: ItineraryStop) => void;
  onMoveDay: (stop: ItineraryStop) => void;
  onEdit: (stop: ItineraryStop) => void;
  onDelete: (stop: ItineraryStop) => void;
}) {
  const ref = useRef<HTMLDetailsElement>(null);
  const closeAfter =
    (action: (stop: ItineraryStop) => void) => (event: MouseEvent<HTMLButtonElement>) => {
      action(stop);
      ref.current?.removeAttribute("open");
      event.currentTarget.closest("details")?.querySelector("summary")?.focus();
    };

  if (!canEdit && !directionsUrl && !(bookingId && onOpenBooking)) {
    return null;
  }

  return (
    <details
      className="stop-actions-menu"
      ref={ref}
      onKeyDown={(event) => {
        if (event.key !== "Escape" || !ref.current?.open) return;
        event.preventDefault();
        ref.current.open = false;
        ref.current.querySelector("summary")?.focus();
      }}
    >
      <summary
        role="button"
        className="plan-icon-btn"
        aria-label={`More actions for ${stop.title}`}
        title="Stop actions"
      >
        <MoreIcon size={17} />
      </summary>
      <div className="stop-actions-popover" role="group" aria-label={`Actions for ${stop.title}`}>
        {bookingId && onOpenBooking && (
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
        {directionsUrl && (
          <a
            href={directionsUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="stop-actions-link"
            onClick={() => ref.current?.removeAttribute("open")}
          >
            <DirectionsIcon size={15} />
            {directionsLabel}
          </a>
        )}
        {canEdit && (
          <>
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
