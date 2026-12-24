import { MomentField } from "./Pickers";
import { useId, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../api/client";
import type { ItineraryStop, TripSnapshot } from "../api/types";
import { useAuth } from "../lib/auth";
import { parseIsoDateParts, formatLocalDateLong, formatLocalDatePill, type TripDaySlot } from "../lib/dates";
import { AlertIcon, RefreshIcon } from "./Icons";
import { Modal } from "./Modal";

interface MoveStopModalProps {
  snapshot: TripSnapshot;
  daySlots: TripDaySlot[];
  stop: ItineraryStop;
  onClose: () => void;
  onMoved: (snapshot: TripSnapshot, targetDayDate: string) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

export function MoveStopModal({
  snapshot,
  daySlots,
  stop,
  onClose,
  onMoved,
  onReloadLatest,
}: MoveStopModalProps) {
  const { api } = useAuth();
  const formId = useId();

  const [targetDayDate, setTargetDayDate] = useState(stop.dayDate);
  const [placement, setPlacement] = useState<"end" | "start">("end");
  const [baseRevision, setBaseRevision] = useState(snapshot.trip.revision);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [conflictRev, setConflictRev] = useState<number | null>(null);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (!parseIsoDateParts(targetDayDate.trim())) {
      setError("Choose a destination day.");
      return;
    }

    setBusy(true);
    setError(null);
    try {
      const dayDate = targetDayDate.trim();
      const others = daySlots.find(day => day.date === dayDate)?.stops.filter(item => item.id !== stop.id) ?? [];
      const position = placement === "start" ? 0 : others.length;
      if (dayDate === stop.dayDate && position === stop.position) {
        onClose();
        return;
      }
      const updated = await api.updateStop(snapshot.trip.id, stop.id, {
        expectedRevision: baseRevision,
        dayDate, position, start: null, end: null,
      });
      onMoved(updated.snapshot, dayDate);
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setConflictRev(err.currentRevision);
        setError(err.message);
      } else {
        setError(isApiError(err) ? err.message : "Could not move this stop.");
      }
    } finally {
      setBusy(false);
    }
  };

  const handleReload = async () => {
    setBusy(true);
    setError(null);
    try {
      const fresh = await onReloadLatest();
      if (fresh) {
        setBaseRevision(fresh.trip.revision);
        setConflictRev(null);
      }
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not refresh the latest trip revision.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      title="Move stop to another day"
      subtitle={stop.start || stop.end ? `${stop.title} · Moving clears the scheduled time` : stop.title}
      onClose={onClose}
      size="compact"
      footer={
        <div className="dialog-actions">
          <button type="button" className="btn btn-secondary" onClick={onClose} disabled={busy}>
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className="btn btn-primary"
            disabled={busy || conflictRev !== null}
          >
            {busy ? "Moving..." : "Move stop"}
          </button>
        </div>
      }
    >
      <form id={formId} onSubmit={(e) => void handleSubmit(e)} className="form-stack">
        {conflictRev !== null ? (
          <div className="conflict-card" role="alert">
            <div className="conflict-card-header">
              <AlertIcon size={18} />
              <div>
                <h3 className="conflict-card-title">Itinerary changed elsewhere</h3>
                <p className="conflict-card-copy">
                  Reload revision {conflictRev} to move this stop safely. Your chosen day is kept.
                </p>
              </div>
            </div>
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => void handleReload()}
              disabled={busy}
            >
              <RefreshIcon size={16} />
              <span>Reload latest & retry</span>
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

        {daySlots.length > 0 && (
          <div className="field">
            <span className="field-label">Trip days</span>
            <div className="move-day-list">
              {daySlots.map((slot) => {
                const pill = formatLocalDatePill(slot.date);
                const selected = targetDayDate === slot.date;
                return (
                  <button
                    key={slot.date}
                    type="button"
                    className={`move-day-option ${selected ? "move-day-option--selected" : ""}`}
                    onClick={() => setTargetDayDate(slot.date)}
                  >
                    <span className="move-day-main">
                      <strong>
                        {slot.dayNumber ? `Day ${slot.dayNumber}` : pill.weekday} · {pill.monthDay}
                      </strong>
                      <span className="muted-inline">{formatLocalDateLong(slot.date)}</span>
                    </span>
                    <span className="pill tabular">
                      {slot.stops.length} {slot.stops.length === 1 ? "stop" : "stops"}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
        )}

        <div className="field">
          <label htmlFor={`${formId}-date`} className="field-label">
            Or choose any calendar date
          </label>
          <MomentField
            id={`${formId}-date`}
            type="date"
            value={targetDayDate}
            onChange={(value) => setTargetDayDate(value)}
            required
          />
        </div>

        <fieldset className="field">
          <legend className="field-label">Placement on that day</legend>
          <div className="segmented">
            <button
              type="button"
              className={`segmented-btn ${placement === "start" ? "segmented-btn--selected" : ""}`}
              onClick={() => setPlacement("start")}
            >
              Start of day
            </button>
            <button
              type="button"
              className={`segmented-btn ${placement === "end" ? "segmented-btn--selected" : ""}`}
              onClick={() => setPlacement("end")}
            >
              End of day
            </button>
          </div>
        </fieldset>
      </form>
    </Modal>
  );
}
