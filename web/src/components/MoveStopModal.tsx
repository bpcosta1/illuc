import { MomentField } from "./Pickers";
import { useId, useMemo, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../api/client";
import type { ItineraryStop, TravelLegMode, TravelLegPreference, TripSnapshot } from "../api/types";
import { useAuth } from "../lib/auth";
import {
  formatLocalDateLong,
  formatLocalDatePill,
  formatStopSchedule,
  isFixedScheduleStop,
  parseIsoDateParts,
  previewMovedStopSchedule,
  type TripDaySlot,
} from "../lib/dates";
import {
  getBookedStopIdSet,
  previewCandidateNeighbors,
} from "../lib/schedulePlanning";
import type { EstimatePreviewLegs } from "../lib/useDayTravel";
import { useCandidateTravel } from "../lib/useCandidateTravel";
import { AlertIcon, ArrowRightIcon, ClockIcon, RefreshIcon } from "./Icons";
import { Modal } from "./Modal";
import { FixedConfirmationShiftNotice } from "./trip/FixedConfirmationShiftNotice";
import { ScheduleImpactPreview } from "./trip/ScheduleImpactPreview";

interface MoveStopModalProps {
  snapshot: TripSnapshot;
  daySlots: TripDaySlot[];
  stop: ItineraryStop;
  estimatePreviewLegs?: EstimatePreviewLegs;
  onTravelPreferenceSaved?: (snapshot: TripSnapshot) => void;
  travelPreferences?: readonly TravelLegPreference[];
  initialTargetDay?: string;
  initialTargetPosition?: number;
  onClose: () => void;
  onMoved: (snapshot: TripSnapshot, targetDayDate: string) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

export function MoveStopModal({
  snapshot,
  daySlots,
  stop,
  estimatePreviewLegs,
  onTravelPreferenceSaved,
  travelPreferences,
  initialTargetDay,
  initialTargetPosition,
  onClose,
  onMoved,
  onReloadLatest,
}: MoveStopModalProps) {
  const { api } = useAuth();
  const formId = useId();

  const [targetDayDate, setTargetDayDate] = useState(initialTargetDay ?? stop.dayDate);
  const [placement, setPlacement] = useState<"end" | "start" | "custom">(
    initialTargetPosition !== undefined ? "custom" : "end",
  );
  const [clearTimes, setClearTimes] = useState(false);
  const [bookingReviewed, setBookingReviewed] = useState(false);
  const [keptConflicts, setKeptConflicts] = useState<Set<string>>(() => new Set());
  const [baseRevision, setBaseRevision] = useState(snapshot.trip.revision);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [conflictRev, setConflictRev] = useState<number | null>(null);

  const validTargetDate = Boolean(parseIsoDateParts(targetDayDate.trim()));
  const cleanTargetDay = targetDayDate.trim();
  const changingDay = validTargetDate && cleanTargetDay !== stop.dayDate;

  const bookedStopIds = useMemo(() => getBookedStopIdSet(snapshot.bookings), [snapshot.bookings]);

  const linkedBookings = useMemo(() => {
    const tripBookings = (snapshot.bookings ?? []).filter((b) => b.stopIds.includes(stop.id));
    if (tripBookings.length > 0) return tripBookings;
    return stop.bookings.map((b) => ({
      id: b.id,
      title: stop.title,
      provider: b.provider,
      referenceCode: b.referenceCode,
    }));
  }, [snapshot.bookings, stop]);

  const isFixedStop = isFixedScheduleStop(stop, bookedStopIds);
  const showFixedNotice = changingDay && isFixedStop;
  const requiresBookingReview = changingDay && linkedBookings.length > 0;

  const movePreview = useMemo(() => {
    if (!validTargetDate) return null;
    return previewMovedStopSchedule(stop, cleanTargetDay);
  }, [stop, cleanTargetDay, validTargetDate]);

  const targetDayOthers = useMemo(
    () =>
      daySlots
        .find((day) => day.date === cleanTargetDay)
        ?.stops.filter((item) => item.id !== stop.id) ?? [],
    [daySlots, cleanTargetDay, stop.id],
  );

  const targetPosition =
    placement === "custom" && initialTargetPosition !== undefined
      ? Math.max(0, Math.min(initialTargetPosition, targetDayOthers.length))
      : placement === "start"
        ? 0
        : targetDayOthers.length;

  const candidate = useMemo<ItineraryStop | null>(() => validTargetDate ? {
    ...stop,
    dayDate: cleanTargetDay,
    position: targetPosition,
    start: clearTimes ? null : movePreview?.nextStart ?? stop.start ?? null,
    end: clearTimes ? null : movePreview?.nextEnd ?? stop.end ?? null,
  } : null, [validTargetDate, stop, cleanTargetDay, targetPosition, clearTimes, movePreview]);
  const preferences = travelPreferences ?? snapshot.travelLegPreferences;
  const previewLegs = useCandidateTravel(
    candidate, targetDayOthers, snapshot.days, targetPosition, preferences, estimatePreviewLegs, snapshot
  );
  const neighborPreview = candidate && previewCandidateNeighbors({
    candidate,
    targetDayStops: targetDayOthers,
    allDays: snapshot.days,
    snapshot,
    explicitPosition: targetPosition,
    travelLegsByKey: previewLegs ?? new Map(),
    preferences,
    bookedStopIds,
    tripHomeTimeZone: snapshot.trip.homeTimeZone,
  });

  async function savePreviewMode(fromEndpoint: string, toEndpoint: string, mode: TravelLegMode, manualDurationMinutes?: number | null) {
    if (!onTravelPreferenceSaved || busy) return;
    setBusy(true);
    setError(null);
    try {
      const updated = await api.upsertTravelLegPreference(snapshot.trip.id, {
        expectedRevision: baseRevision, fromEndpoint, toEndpoint, mode, manualDurationMinutes,
      });
      setBaseRevision(updated.trip.revision);
      onTravelPreferenceSaved(updated);
    } catch (error) {
      if (isStaleRevisionError(error)) setConflictRev(error.currentRevision);
      setError(isApiError(error) ? error.message : "Could not save travel mode.");
    } finally {
      setBusy(false);
    }
  }

  const currentSchedule = useMemo(
    () => formatStopSchedule(stop.dayDate, stop.start, stop.end, snapshot.trip.homeTimeZone),
    [stop, snapshot.trip.homeTimeZone],
  );

  const nextSchedule = useMemo(() => {
    if (!movePreview?.hasTimes || clearTimes) return null;
    return formatStopSchedule(
      cleanTargetDay,
      movePreview.nextStart,
      movePreview.nextEnd,
      snapshot.trip.homeTimeZone,
    );
  }, [cleanTargetDay, clearTimes, movePreview, snapshot.trip.homeTimeZone]);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (!validTargetDate) {
      setError("Choose a destination day.");
      return;
    }
    if (requiresBookingReview && !bookingReviewed) {
      setError("Confirm that you have reviewed the linked reservation before moving this stop.");
      return;
    }

    setBusy(true);
    setError(null);
    try {
      const others =
        daySlots
          .find((day) => day.date === cleanTargetDay)
          ?.stops.filter((item) => item.id !== stop.id) ?? [];
      const position =
        placement === "custom" && initialTargetPosition !== undefined
          ? Math.max(0, Math.min(initialTargetPosition, others.length))
          : placement === "start"
            ? 0
            : others.length;

      if (!changingDay && position === stop.position && !clearTimes) {
        onClose();
        return;
      }

      if (!changingDay && !clearTimes) {
        const stopIds = others.map((item) => item.id);
        stopIds.splice(position, 0, stop.id);
        const updated = await api.reorderDayStops(snapshot.trip.id, {
          expectedRevision: baseRevision,
          dayDate: cleanTargetDay,
          stopIds,
        });
        onMoved(updated, cleanTargetDay);
        return;
      }

      const updated = await api.moveStop(snapshot.trip.id, stop.id, {
        expectedRevision: baseRevision,
        targetDayDate: cleanTargetDay,
        targetPosition: position,
        clearTimes,
      });
      onMoved(updated, cleanTargetDay);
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

  const currentRangeText = [currentSchedule.startText, currentSchedule.endText]
    .filter(Boolean)
    .join(" -> ");
  const nextRangeText = nextSchedule
    ? [nextSchedule.startText, nextSchedule.endText].filter(Boolean).join(" -> ")
    : null;

  return (
    <Modal
      title="Move stop to another day"
      subtitle={stop.title}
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
            disabled={
              busy ||
              conflictRev !== null ||
              (requiresBookingReview && !bookingReviewed) ||
              Boolean(movePreview?.invalidOrder && !clearTimes)
            }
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
              <span>Reload latest &amp; retry</span>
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
                    onClick={() => {
                      setTargetDayDate(slot.date);
                      if (slot.date !== initialTargetDay && placement === "custom") {
                        setPlacement("end");
                      }
                    }}
                  >
                    <span className="move-day-main">
                      <strong>
                        {slot.dayNumber ? `Day ${slot.dayNumber}` : pill.weekday} · {pill.monthDay}
                        {slot.title ? ` · ${slot.title}` : ""}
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
            onChange={(value) => {
              setTargetDayDate(value);
              if (value !== initialTargetDay && placement === "custom") {
                setPlacement("end");
              }
            }}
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

        {movePreview?.hasTimes && changingDay && (
          <div className="flex flex-col gap-2.5 px-3.5 py-3 rounded-[14px] border border-solid border-divider bg-surface-subtle" role="region" aria-label="Schedule preview">
            <div className="flex items-center gap-1.5 text-[0.875rem]">
              <ClockIcon size={15} />
              <strong>Schedule preview</strong>
            </div>

            {clearTimes ? (
              <p className="muted-copy">
                Scheduled times will be removed. This stop will move to{" "}
                <strong>{formatLocalDateLong(cleanTargetDay)}</strong> as an untimed stop.
              </p>
            ) : (
              <div className="flex flex-col gap-1.5 tabular">
                <div className="flex items-center justify-between flex-wrap gap-[6px_12px] text-[0.84375rem]">
                  <span className="meta-text">Current</span>
                  <span>
                    {formatLocalDatePill(stop.dayDate).monthDay} · {currentRangeText}
                  </span>
                </div>
                <div className="flex items-center justify-between flex-wrap gap-[6px_12px] text-[0.84375rem] text-text-primary">
                  <span className="meta-text">
                    <ArrowRightIcon size={13} /> New
                  </span>
                  <span>
                    <strong>
                      {formatLocalDatePill(cleanTargetDay).monthDay} · {nextRangeText}
                    </strong>
                    {nextSchedule?.dayOffsetBadge && (
                      <span className="pill pill--sunset"> {nextSchedule.dayOffsetBadge}</span>
                    )}
                    {nextSchedule?.durationText && (
                      <span className="pill"> {nextSchedule.durationText}</span>
                    )}
                  </span>
                </div>
                <p className="field-hint">
                  Clock times, time zones, and overnight offsets are preserved.
                </p>
              </div>
            )}

            {!clearTimes && movePreview.warnings.length > 0 && (
              <div className="inline-banner inline-banner--error" role="alert">
                <AlertIcon size={16} />
                <div>
                  {movePreview.warnings.map((warning) => (
                    <p key={warning} className="m-0 text-[0.8125rem]">
                      {warning}
                    </p>
                  ))}
                </div>
              </div>
            )}

            <label className="checkbox-row">
              <input
                type="checkbox"
                checked={clearTimes}
                onChange={(event) => setClearTimes(event.target.checked)}
              />
              <span>Remove scheduled times when moving</span>
            </label>
          </div>
        )}

        {neighborPreview && (neighborPreview.previousIssue || neighborPreview.nextIssue) && (
          <ScheduleImpactPreview
            preview={neighborPreview}
            keptIds={keptConflicts}
            onChangeMode={onTravelPreferenceSaved && !busy ? savePreviewMode : undefined}
            onKeepConflict={(issueId) =>
              setKeptConflicts((prev) => new Set(prev).add(issueId))
            }
          />
        )}

        {showFixedNotice && (
          <FixedConfirmationShiftNotice
            title={linkedBookings.length > 0 ? "Linked booking" : "Fixed travel or stay"}
            warnings={[
              linkedBookings.length > 0
                ? `Moving this stop updates your itinerary only. It never changes your issued reservation or tickets (${linkedBookings
                    .map((item) => item.referenceCode || item.provider || item.title)
                    .filter(Boolean)
                    .join(", ")}).`
                : `This ${stop.category} stop is treated as a fixed schedule item. Moving its day updates your itinerary plan only and does not alter any confirmed reservation.`,
            ]}
            requireAcknowledge={requiresBookingReview}
            acknowledged={bookingReviewed}
            onAcknowledgeChange={setBookingReviewed}
            acknowledgeLabel="I reviewed this booking and want to move the planned stop"
          />
        )}
      </form>
    </Modal>
  );
}
