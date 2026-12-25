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
        <div className="dialog-actions">
          <button
            type="button"
            className="btn btn-secondary"
            onClick={onClose}
            disabled={saving}
          >
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className="btn btn-primary"
            disabled={saving || !online || conflictRev !== null}
          >
            {saving ? "Saving..." : "Save day"}
          </button>
        </div>
      }
    >
      <form id={formId} className="form-stack" onSubmit={(e) => void handleSubmit(e)}>
        {conflictRev !== null ? (
          <div className="conflict-card" role="alert">
            <div className="conflict-card-header">
              <AlertIcon size={18} />
              <div>
                <h3 className="conflict-card-title">Itinerary changed elsewhere</h3>
                <p className="conflict-card-copy">
                  Reload revision {conflictRev} to save your day details safely. Your draft is kept.
                </p>
              </div>
            </div>
            <button
              type="button"
              className="btn btn-primary btn-compact"
              disabled={reloading}
              onClick={() => void handleReload()}
            >
              <RefreshIcon size={15} />
              <span>{reloading ? "Reloading..." : "Reload latest & keep draft"}</span>
            </button>
          </div>
        ) : (
          error && (
            <div className="inline-banner inline-banner--error" role="alert">
              <AlertIcon size={18} />
              <span>{error}</span>
            </div>
          )
        )}

        <div className="field">
          <label htmlFor={`${formId}-title`} className="field-label">
            Day title
          </label>
          <input
            id={`${formId}-title`}
            type="text"
            className="input"
            value={title}
            onChange={(event) => setTitle(event.target.value)}
            placeholder="e.g. Old town & riverside, or Rest day"
            maxLength={120}
          />
        </div>

        <div className="field">
          <label htmlFor={`${formId}-notes`} className="field-label">
            Day note
          </label>
          <textarea
            id={`${formId}-notes`}
            className="textarea"
            rows={3}
            value={notes}
            onChange={(event) => setNotes(event.target.value)}
            placeholder="Comfy shoes today, museum booking reminder, or weather backup..."
            maxLength={4000}
          />
          <p className="field-hint">Shared trip note - visible to all trip members.</p>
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
    <div className={`day-continuation day-continuation--${kind}`}>
      <button
        type="button"
        className="day-continuation-main"
        onClick={() => onOpenStop(stop)}
      >
        <span className="day-continuation-icon" aria-hidden="true">
          {kind === "arrival" ? (
            <CategoryIcon category={stop.category} size={15} />
          ) : (
            <BedIcon size={15} />
          )}
        </span>
        <span className="day-continuation-copy">
          <span className="day-continuation-kicker tabular">{badgeText}</span>
          <strong className="day-continuation-title">{stop.title}</strong>
          {detailText && <span className="day-continuation-meta">{detailText}</span>}
        </span>
      </button>

      {bookingId && onOpenBooking && (
        <button
          type="button"
          className="stop-ticket-pill"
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
