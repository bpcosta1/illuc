import { useId, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError, type IllucApiClient } from "../../api/client";
import type { ItineraryStop, TripBooking, TripSnapshot } from "../../api/types";
import {
  formatLocalDateLong,
  formatLocalDatePill,
  formatMomentInline,
  type DayContinuation,
  type TripDaySlot,
} from "../../lib/dates";
import {
  AlertIcon,
  BedIcon,
  CategoryIcon,
  RefreshIcon,
  TicketIcon,
} from "../Icons";
import { Modal } from "../Modal";
import {
  btnClass,
  conflictCardClass,
  conflictCardCopyClass,
  conflictCardHeaderClass,
  conflictCardTitleClass,
  dialogActionsClass,
  fieldClass,
  fieldHintClass,
  fieldLabelClass,
  formStackClass,
  inlineBannerClass,
  inputClass,
  textareaClass,
} from "../uiClasses";

const dayContinuationClass =
  "flex items-center gap-2.5 px-3 py-2.5 rounded-[14px] border border-solid border-divider bg-surface-subtle";

const stopTicketPillClass =
  "inline-flex items-center gap-[5px] min-h-7 px-2.5 py-0 rounded-pill border border-solid border-divider " +
  "bg-surface-subtle text-text-primary text-[0.75rem] font-semibold whitespace-nowrap " +
  "[transition:background-color_var(--transition-fast)] [&:hover]:bg-selected";

interface DayDetailsModalProps {
  api: IllucApiClient;
  snapshot: TripSnapshot;
  slot: TripDaySlot;
  online: boolean;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

export function DayDetailsModal({
  api,
  snapshot,
  slot,
  online,
  onClose,
  onSaved,
  onReloadLatest,
}: DayDetailsModalProps) {
  const formId = useId();
  const [title, setTitle] = useState(slot.title ?? "");
  const [notes, setNotes] = useState(slot.notes ?? "");
  const [baseRevision, setBaseRevision] = useState(snapshot.trip.revision);
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [conflictRev, setConflictRev] = useState<number | null>(null);

  const dayLabel = slot.dayNumber
    ? `Day ${slot.dayNumber} · ${formatLocalDateLong(slot.date)}`
    : formatLocalDateLong(slot.date);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (saving || !online) return;
    setSaving(true);
    setError(null);
    try {
      const updated = await api.updateDay(snapshot.trip.id, slot.date, {
        expectedRevision: baseRevision,
        title: title.trim() || null,
        notes: notes.trim() || null,
      });
      onSaved(updated);
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setConflictRev(err.currentRevision);
        setError(err.message);
      } else {
        setError(isApiError(err) ? err.message : "Could not save day details.");
      }
    } finally {
      setSaving(false);
    }
  };

  const handleReload = async () => {
    setReloading(true);
    setError(null);
    try {
      const fresh = await onReloadLatest();
      if (fresh) {
        setBaseRevision(fresh.trip.revision);
        setConflictRev(null);
      }
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not reload the latest itinerary.");
    } finally {
      setReloading(false);
    }
  };

  return (
    <Modal
      title="Edit day details"
      subtitle={dayLabel}
      size="compact"
      onClose={() => {
        if (!saving) onClose();
      }}
      footer={
        <div className={dialogActionsClass}>
          <button
            type="button"
            className={btnClass("secondary")}
            onClick={onClose}
            disabled={saving}
          >
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className={btnClass("primary")}
            disabled={saving || !online || conflictRev !== null}
          >
            {saving ? "Saving..." : "Save day"}
          </button>
        </div>
      }
    >
      <form id={formId} className={formStackClass} onSubmit={(e) => void handleSubmit(e)}>
        {conflictRev !== null ? (
          <div className={conflictCardClass} role="alert">
            <div className={conflictCardHeaderClass}>
              <AlertIcon size={18} />
              <div>
                <h3 className={conflictCardTitleClass}>Itinerary changed elsewhere</h3>
                <p className={conflictCardCopyClass}>
                  Reload revision {conflictRev} to save your day details safely. Your draft is kept.
                </p>
              </div>
            </div>
            <button
              type="button"
              className={btnClass("primary", { compact: true })}
              disabled={reloading}
              onClick={() => void handleReload()}
            >
              <RefreshIcon size={15} />
              <span>{reloading ? "Reloading..." : "Reload latest & keep draft"}</span>
            </button>
          </div>
        ) : (
          error && (
            <div className={inlineBannerClass("error")} role="alert">
              <AlertIcon size={18} />
              <span>{error}</span>
            </div>
          )
        )}

        <div className={fieldClass}>
          <label htmlFor={`${formId}-title`} className={fieldLabelClass}>
            Day title
          </label>
          <input
            id={`${formId}-title`}
            type="text"
            className={inputClass()}
            value={title}
            onChange={(event) => setTitle(event.target.value)}
            placeholder="e.g. Old town & riverside, or Rest day"
            maxLength={120}
          />
        </div>

        <div className={fieldClass}>
          <label htmlFor={`${formId}-notes`} className={fieldLabelClass}>
            Day note
          </label>
          <textarea
            id={`${formId}-notes`}
            className={textareaClass}
            rows={3}
            value={notes}
            onChange={(event) => setNotes(event.target.value)}
            placeholder="Comfy shoes today, museum booking reminder, or weather backup..."
            maxLength={4000}
          />
          <p className={fieldHintClass}>Shared trip note - visible to all trip members.</p>
        </div>
      </form>
    </Modal>
  );
}

interface DayContinuationBannerProps {
  continuation: DayContinuation;
  tripZone?: string | null;
  linkedBooking?: TripBooking;
  onOpenStop: (stop: ItineraryStop) => void;
  onOpenBooking?: (bookingId: string) => void;
}

export function DayContinuationBanner({
  continuation,
  tripZone,
  linkedBooking,
  onOpenStop,
  onOpenBooking,
}: DayContinuationBannerProps) {
  const { kind, stop, sourceDayNumber, checkoutDate } = continuation;
  const endMoment = stop.end;
  const showZone = Boolean(endMoment?.timeZone && endMoment.timeZone !== tripZone);
  const timeText = endMoment ? formatMomentInline(endMoment, false, showZone) : null;
  const sourceLabel = sourceDayNumber
    ? `From Day ${sourceDayNumber}`
    : `From ${formatLocalDatePill(stop.dayDate).monthDay}`;
  const checkoutPill = checkoutDate ? formatLocalDatePill(checkoutDate) : null;

  const badgeText =
    kind === "arrival"
      ? timeText
        ? `Arrives ${timeText}`
        : "Arrival"
      : kind === "checkout"
        ? timeText
          ? `Check-out ${timeText}`
          : "Check-out"
        : "Staying tonight";

  const detailText =
    kind === "arrival"
      ? [stop.arrivalLocation?.name, sourceLabel].filter(Boolean).join(" · ")
      : kind === "staying"
        ? [
            stop.location?.address || stop.location?.name,
            checkoutPill ? `Check-out ${checkoutPill.weekday}, ${checkoutPill.monthDay}` : null,
          ]
            .filter(Boolean)
            .join(" · ")
        : [stop.location?.name !== stop.title ? stop.location?.name : stop.location?.address, sourceLabel]
            .filter(Boolean)
            .join(" · ");

  const bookingId = linkedBooking?.id ?? stop.bookings[0]?.id;

  return (
    <div className={`${dayContinuationClass} day-continuation--${kind}`}>
      <button
        type="button"
        className="flex-1 min-w-0 flex items-start gap-2.5 p-0 border-0 bg-transparent text-inherit text-left"
        onClick={() => onOpenStop(stop)}
      >
        <span className="flex-none w-7 h-7 rounded-[9px] bg-surface border border-solid border-divider text-text-primary grid place-items-center mt-px" aria-hidden="true">
          {kind === "arrival" ? (
            <CategoryIcon category={stop.category} size={15} />
          ) : (
            <BedIcon size={15} />
          )}
        </span>
        <span className="flex-1 min-w-0 flex flex-col gap-0.5">
          <span className="text-[0.75rem] font-[650] text-text-secondary tabular-nums">{badgeText}</span>
          <strong className="text-[0.9rem] font-[650] text-text-primary wrap-anywhere">{stop.title}</strong>
          {detailText && <span className="text-[0.8125rem] text-text-secondary wrap-anywhere">{detailText}</span>}
        </span>
      </button>

      {bookingId && onOpenBooking && (
        <button
          type="button"
          className={stopTicketPillClass}
          onClick={(event) => {
            event.stopPropagation();
            onOpenBooking(bookingId);
          }}
        >
          <TicketIcon size={13} />
          <span>View booking</span>
        </button>
      )}
    </div>
  );
}
