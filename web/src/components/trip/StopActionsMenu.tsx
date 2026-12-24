import { useRef, type MouseEvent } from "react";
import type { ItineraryStop } from "../../api/types";
import { ChevronDownIcon, ChevronUpIcon, EditIcon, MoreIcon, SwapDaysIcon, TrashIcon } from "../Icons";

export function StopActionsMenu({
  stop, index, totalOnDay, busy, onMoveUp, onMoveDown, onMoveDay, onEdit, onDelete,
}: {
  stop: ItineraryStop;
  index: number;
  totalOnDay: number;
  busy: boolean;
  onMoveUp: (stop: ItineraryStop) => void;
  onMoveDown: (stop: ItineraryStop) => void;
  onMoveDay: (stop: ItineraryStop) => void;
  onEdit: (stop: ItineraryStop) => void;
  onDelete: (stop: ItineraryStop) => void;
}) {
  const ref = useRef<HTMLDetailsElement>(null);
  const closeAfter = (action: (stop: ItineraryStop) => void) => (event: MouseEvent<HTMLButtonElement>) => {
    action(stop);
    ref.current?.removeAttribute("open");
    event.currentTarget.closest("details")?.querySelector("summary")?.focus();
  };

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
      <summary role="button" className="plan-icon-btn" aria-label={`More actions for ${stop.title}`} title="Stop actions">
        <MoreIcon size={17} />
      </summary>
      <div className="stop-actions-popover" role="group" aria-label={`Actions for ${stop.title}`}>
        <button type="button" disabled={busy || index === 0} onClick={closeAfter(onMoveUp)}><ChevronUpIcon size={15} />Move up</button>
        <button type="button" disabled={busy || index >= totalOnDay - 1} onClick={closeAfter(onMoveDown)}><ChevronDownIcon size={15} />Move down</button>
        <button type="button" disabled={busy} onClick={closeAfter(onMoveDay)}><SwapDaysIcon size={15} />Move to another day</button>
        <button type="button" disabled={busy} onClick={closeAfter(onEdit)}><EditIcon size={15} />Edit</button>
        <button type="button" className="stop-actions-danger" disabled={busy} onClick={closeAfter(onDelete)}><TrashIcon size={15} />Delete</button>
      </div>
    </details>
  );
}
