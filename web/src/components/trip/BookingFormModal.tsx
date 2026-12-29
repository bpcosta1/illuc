import { useId, useMemo, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError, type ApiClient } from "../../api/client";
import {
  BOOKING_CATEGORIES,
  BOOKING_CATEGORY_LABELS,
  STOP_CATEGORY_LABELS,
  normalizeBookingCategory,
  type BookingCategory,
  type LocalMoment,
  type TripBooking,
  type TripSnapshot,
  type WriteBookingRequest,
} from "../../api/types";
import {
  formatLocalDateLong,
  formatStopSchedule,
  isValidIanaTimeZone,
  parseIsoDateParts,
  type TripDaySlot,
} from "../../lib/dates";
import { AlertIcon, BookingCategoryIcon, ClockIcon, GlobeIcon, RefreshIcon, WifiOffIcon } from "../Icons";
import { Modal } from "../Modal";
import { MomentField } from "../Pickers";
import { TimeZoneCombobox } from "../TimeZoneCombobox";
import {
  uniqueStrings,
  validateBookingMoments,
  validateHttpUrlInput,
} from "./bookingsModel";
import {
  bookingCheckClass,
} from "./bookingCheckClasses";

interface MomentDraft {
  enabled: boolean;
  date: string;
  time: string;
  timeZone: string;
}

interface BookingFormModalProps {
  mode: "create" | "edit";
  api: ApiClient;
  snapshot: TripSnapshot;
  daySlots: TripDaySlot[];
  initialBooking?: TripBooking;
  defaultCategory?: BookingCategory;
  online: boolean;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot, savedBookingId?: string) => void;
  onReloadedSnapshot?: (snapshot: TripSnapshot) => void;
  onReloadLatest?: () => Promise<TripSnapshot | null>;
}

const ISO_TIME_RE = /^([01]\d|2[0-3]):([0-5]\d)$/;

function createMomentDraft(moment: LocalMoment | undefined, fallbackDate: string, fallbackZone: string): MomentDraft {
  if (!moment) {
    return {
      enabled: false,
      date: fallbackDate,
      time: "",
      timeZone: fallbackZone,
    };
  }
  return {
    enabled: true,
    date: moment.date,
    time: moment.time,
    timeZone: moment.timeZone ?? fallbackZone,
  };
}

function parseMomentDraft(
  draft: MomentDraft,
  label: string,
): { ok: true; value?: LocalMoment } | { ok: false; error: string } {
  if (!draft.enabled) return { ok: true, value: undefined };
  const date = draft.date.trim();
  const time = draft.time.trim();
  const timeZone = draft.timeZone.trim();

  if (!parseIsoDateParts(date)) {
    return { ok: false, error: `${label} date must use YYYY-MM-DD format.` };
  }
  if (!ISO_TIME_RE.test(time)) {
    return { ok: false, error: `${label} time must use 24-hour HH:MM format.` };
  }
  if (timeZone && !isValidIanaTimeZone(timeZone)) {
    return { ok: false, error: `${label} time zone is not a valid IANA time zone.` };
  }
  return {
    ok: true,
    value: {
      date,
      time,
      ...(timeZone ? { timeZone } : {}),
    },
  };
}

export function BookingFormModal({
  mode,
  api,
  snapshot,
  daySlots,
  initialBooking,
  defaultCategory = "activity",
  online,
  onClose,
  onSaved,
  onReloadedSnapshot,
  onReloadLatest,
}: BookingFormModalProps) {
  const formId = useId();
  const defaultDate = daySlots[0]?.date ?? snapshot.trip.startDate ?? "";
  const defaultZone = snapshot.trip.homeTimeZone ?? "";

  const [baseRevision, setBaseRevision] = useState(snapshot.trip.revision);
  const [title, setTitle] = useState(initialBooking?.title ?? "");
  const [category, setCategory] = useState<BookingCategory>(
    initialBooking ? normalizeBookingCategory(initialBooking.category) : defaultCategory,
  );
  const [provider, setProvider] = useState(initialBooking?.provider ?? "");
  const [referenceCode, setReferenceCode] = useState(initialBooking?.referenceCode ?? "");
  const [url, setUrl] = useState(initialBooking?.url ?? "");
  const [notes, setNotes] = useState(initialBooking?.notes ?? "");
  const [selectedStopIds, setSelectedStopIds] = useState<string[]>(
    () => [...(initialBooking?.stopIds ?? [])],
  );
  const [selectedStayIds, setSelectedStayIds] = useState<string[]>(
    () => [...(initialBooking?.stayIds ?? [])],
  );
  const [selectedTransportIds, setSelectedTransportIds] = useState<string[]>(
    () => [...(initialBooking?.transportIds ?? [])],
  );
  const [startDraft, setStartDraft] = useState<MomentDraft>(() =>
    createMomentDraft(initialBooking?.start, defaultDate, defaultZone),
  );
  const [endDraft, setEndDraft] = useState<MomentDraft>(() =>
    createMomentDraft(initialBooking?.end, initialBooking?.start?.date ?? defaultDate, defaultZone),
  );

  const [validationError, setValidationError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [staleConflict, setStaleConflict] = useState<{
    message: string;
    currentRevision: number | null;
  } | null>(null);
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);

  const stopGroups = useMemo(() => {
    const groups: Array<{
      date: string;
      dayNumber: number | null;
      stops: TripDaySlot["stops"];
    }> = [];
    for (const slot of daySlots) {
      if (slot.stops.length > 0) {
        groups.push({
          date: slot.date,
          dayNumber: slot.dayNumber,
          stops: slot.stops,
        });
      }
    }
    if (groups.length === 0) {
      for (const day of snapshot.days) {
        if (day.stops.length > 0) {
          groups.push({
            date: day.date,
            dayNumber: null,
            stops: day.stops,
          });
        }
      }
    }
    return groups;
  }, [daySlots, snapshot.days]);

  const toggleStop = (stopId: string) => {
    setSelectedStopIds((prev) =>
      prev.includes(stopId) ? prev.filter((id) => id !== stopId) : [...prev, stopId],
    );
  };

  const toggleStay = (stayId: string) => {
    setSelectedStayIds((prev) =>
      prev.includes(stayId) ? prev.filter((id) => id !== stayId) : [...prev, stayId],
    );
  };

  const toggleTransport = (transportId: string) => {
    setSelectedTransportIds((prev) =>
      prev.includes(transportId)
        ? prev.filter((id) => id !== transportId)
        : [...prev, transportId],
    );
  };

  const handleReloadLatest = async () => {
    if (!online || reloading) return;
    setReloading(true);
    setSubmitError(null);
    try {
      const latest = onReloadLatest
        ? await onReloadLatest()
        : (await api.getTripSnapshot(snapshot.trip.id)).snapshot;
      if (latest) {
        setBaseRevision(latest.trip.revision);
        setStaleConflict(null);
        onReloadedSnapshot?.(latest);
      }
    } catch (err) {
      setSubmitError(isApiError(err) ? err.message : "Could not reload the latest trip data.");
    } finally {
      setReloading(false);
    }
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (saving) return;

    setValidationError(null);
    setSubmitError(null);

    if (!online) {
      setSubmitError("You are offline. Reconnect before saving booking changes.");
      return;
    }

    const trimmedTitle = title.trim();
    if (!trimmedTitle) {
      setValidationError("Booking title is required.");
      return;
    }

    const parsedUrl = validateHttpUrlInput(url);
    if (!parsedUrl.ok) {
      setValidationError(parsedUrl.error);
      return;
    }

    const parsedStart = parseMomentDraft(startDraft, "Confirmed start");
    if (!parsedStart.ok) {
      setValidationError(parsedStart.error);
      return;
    }

    const parsedEnd = parseMomentDraft(endDraft, "Confirmed end");
    if (!parsedEnd.ok) {
      setValidationError(parsedEnd.error);
      return;
    }

    const rangeError = validateBookingMoments(parsedStart.value, parsedEnd.value);
    if (rangeError) {
      setValidationError(rangeError);
      return;
    }

    const payload: WriteBookingRequest = {
      expectedRevision: baseRevision,
      title: trimmedTitle,
      category,
      stopIds: uniqueStrings(selectedStopIds),
      stayIds: uniqueStrings(selectedStayIds),
      transportIds: uniqueStrings(selectedTransportIds),
      provider: provider.trim() || null,
      referenceCode: referenceCode.trim() || null,
      url: parsedUrl.value,
      notes: notes.trim() || null,
      ...(parsedStart.value ? { start: parsedStart.value } : {}),
      ...(parsedEnd.value ? { end: parsedEnd.value } : {}),
    };

    const previousIds = new Set((snapshot.bookings ?? []).map((item) => item.id));

    setSaving(true);
    try {
      const updated =
        mode === "edit" && initialBooking
          ? await api.updateBooking(snapshot.trip.id, initialBooking.id, payload)
          : await api.createBooking(snapshot.trip.id, payload);

      const savedId =
        mode === "edit" && initialBooking
          ? initialBooking.id
          : updated.bookings?.find((item) => !previousIds.has(item.id))?.id ??
            updated.bookings?.[updated.bookings.length - 1]?.id;

      onSaved(updated, savedId);
      onClose();
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setStaleConflict({
          message:
            "This trip was updated elsewhere. Reload the latest version to save your booking without overwriting other changes.",
          currentRevision: err.currentRevision,
        });
      } else {
        setSubmitError(isApiError(err) ? err.message : "Could not save this booking.");
      }
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title={mode === "edit" ? "Edit booking" : "Add booking"}
      subtitle={
        mode === "edit"
          ? "Update confirmation details, times, or linked itinerary stops."
          : "File a reservation now and link it to one or more stops whenever you are ready."
      }
      onClose={saving ? () => undefined : onClose}
      size="wide"
      footer={
        <div className="dialog-actions">
          <button type="button" className="btn btn-secondary" onClick={onClose} disabled={saving}>
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className="btn btn-primary"
            disabled={saving || !online}
          >
            {saving ? "Saving..." : mode === "edit" ? "Save changes" : "Save booking"}
          </button>
        </div>
      }
    >
      <form id={formId} className="form-stack" onSubmit={(e) => void handleSubmit(e)} noValidate>
        {!online && (
          <div className="inline-banner" role="status">
            <WifiOffIcon size={18} />
            <span>You are offline. Reconnect to save booking changes.</span>
          </div>
        )}

        {staleConflict && (
          <div className="inline-banner inline-banner--error" role="alert">
            <AlertIcon size={18} />
            <div style={{ flex: 1 }}>
              <span>{staleConflict.message}</span>
            </div>
            <button
              type="button"
              className="btn btn-secondary btn-compact"
              onClick={() => void handleReloadLatest()}
              disabled={reloading || !online}
            >
              <RefreshIcon size={15} />
              <span>{reloading ? "Reloading..." : "Reload latest"}</span>
            </button>
          </div>
        )}

        {(validationError || submitError) && (
          <div className="inline-banner inline-banner--error" role="alert">
            <AlertIcon size={18} />
            <span>{validationError ?? submitError}</span>
          </div>
        )}

        <div className="field">
          <label htmlFor={`${formId}-title`} className="field-label">
            Title
          </label>
          <input
            id={`${formId}-title`}
            data-initial-focus=""
            type="text"
            className="input"
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            placeholder="e.g. Palácio da Bolsa, TAP Porto to Paris, Hotel Ribeira"
            maxLength={200}
            required
          />
        </div>

        <fieldset className="form-section">
          <legend className="field-label">Category</legend>
          <div className="category-grid" role="radiogroup" aria-label="Booking category">
            {BOOKING_CATEGORIES.map((cat) => {
              const selected = category === cat;
              return (
                <button
                  key={cat}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  className={`category-pill${selected ? " category-pill--selected" : ""}`}
                  onClick={() => setCategory(cat)}
                >
                  <BookingCategoryIcon category={cat} size={16} />
                  <span>{BOOKING_CATEGORY_LABELS[cat]}</span>
                </button>
              );
            })}
          </div>
        </fieldset>

        <div className="field-grid-2">
          <div className="field">
            <label htmlFor={`${formId}-provider`} className="field-label">
              Provider or subtitle
            </label>
            <input
              id={`${formId}-provider`}
              type="text"
              className="input"
              value={provider}
              onChange={(e) => setProvider(e.target.value)}
              placeholder="e.g. Guided tour, TAP Air Portugal, CP"
              maxLength={200}
            />
          </div>

          <div className="field">
            <label htmlFor={`${formId}-ref`} className="field-label">
              Booking reference
            </label>
            <input
              id={`${formId}-ref`}
              type="text"
              className="input tabular"
              style={{ fontFamily: "var(--font-mono)" }}
              value={referenceCode}
              onChange={(e) => setReferenceCode(e.target.value)}
              placeholder="e.g. PB-58291"
              maxLength={120}
            />
          </div>
        </div>

        <div className="field">
          <label htmlFor={`${formId}-url`} className="field-label">
            Manage booking link
          </label>
          <input
            id={`${formId}-url`}
            type="url"
            className="input"
            value={url}
            onChange={(e) => setUrl(e.target.value)}
            placeholder="https://..."
          />
          <p className="field-hint">
            Optional shared reservation link. Upload private boarding passes or gated tickets in
            Tickets.
          </p>
        </div>

        <fieldset className="form-section">
          <legend className="field-label">Linked itinerary items (optional)</legend>
          <p className="field-hint">
            Link zero, one, or multiple stays, journeys, or visits under one confirmation. Deleting
            or unlinking any event keeps this booking intact.
          </p>
          {stopGroups.length === 0 &&
          (snapshot.stays?.length ?? 0) === 0 &&
          (snapshot.transports?.length ?? 0) === 0 ? (
            <p className="field-hint">
              No itinerary events yet. You can save this booking unscheduled and link it later.
            </p>
          ) : (
            <div className="flex flex-col gap-3 max-h-60 overflow-y-auto p-3 rounded-field border border-solid border-divider
                   bg-surface-subtle" role="group" aria-label="Linked itinerary items">
              {(snapshot.stays ?? []).length > 0 && (
                <div className="flex flex-col gap-1.5">
                  <span className="text-[0.75rem] font-bold uppercase tracking-[0.04em] text-text-secondary">Stays</span>
                  {(snapshot.stays ?? []).map((stay) => (
                    <label key={stay.id} className={bookingCheckClass}>
                      <input
                        type="checkbox"
                        checked={selectedStayIds.includes(stay.id)}
                        onChange={() => toggleStay(stay.id)}
                      />
                      <span className="flex flex-col gap-0.5 min-w-0 flex-1">
                        <span className="text-[0.9375rem] font-semibold text-text-primary">{stay.title}</span>
                        <span className="text-[0.8125rem] text-text-secondary tabular">
                          {[stay.checkInDate, stay.checkOutDate].filter(Boolean).join(" - ") ||
                            "Stay"}
                        </span>
                      </span>
                    </label>
                  ))}
                </div>
              )}

              {(snapshot.transports ?? []).length > 0 && (
                <div className="flex flex-col gap-1.5">
                  <span className="text-[0.75rem] font-bold uppercase tracking-[0.04em] text-text-secondary">Transportation</span>
                  {(snapshot.transports ?? []).map((transport) => (
                    <label key={transport.id} className={bookingCheckClass}>
                      <input
                        type="checkbox"
                        checked={selectedTransportIds.includes(transport.id)}
                        onChange={() => toggleTransport(transport.id)}
                      />
                      <span className="flex flex-col gap-0.5 min-w-0 flex-1">
                        <span className="text-[0.9375rem] font-semibold text-text-primary">{transport.title}</span>
                        <span className="text-[0.8125rem] text-text-secondary tabular">
                          {transport.segments.length}{" "}
                          {transport.segments.length === 1 ? "segment" : "segments"}
                          {transport.segments[0]?.departureDate
                            ? ` · ${transport.segments[0].departureDate}`
                            : ""}
                        </span>
                      </span>
                    </label>
                  ))}
                </div>
              )}

              {stopGroups.map((group) => (
                <div key={group.date} className="flex flex-col gap-1.5">
                  <span className="text-[0.75rem] font-bold uppercase tracking-[0.04em] text-text-secondary">
                    {group.dayNumber ? `Day ${group.dayNumber} · ` : ""}
                    {formatLocalDateLong(group.date)}
                  </span>
                  {group.stops.map((stop) => {
                    const checked = selectedStopIds.includes(stop.id);
                    const schedule = formatStopSchedule(
                      stop.dayDate,
                      stop.start,
                      stop.end,
                      snapshot.trip.homeTimeZone,
                    );
                    const timeSummary = [schedule.startText, schedule.endText]
                      .filter(Boolean)
                      .join(" - ");
                    return (
                      <label key={stop.id} className={bookingCheckClass}>
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={() => toggleStop(stop.id)}
                        />
                        <span className="flex flex-col gap-0.5 min-w-0 flex-1">
                          <span className="text-[0.9375rem] font-semibold text-text-primary">{stop.title}</span>
                          <span className="text-[0.8125rem] text-text-secondary tabular">
                            {STOP_CATEGORY_LABELS[stop.category]}
                            {timeSummary ? ` · ${timeSummary}` : ""}
                          </span>
                        </span>
                      </label>
                    );
                  })}
                </div>
              ))}
            </div>
          )}
        </fieldset>

        <fieldset className="form-section">
          <legend className="field-label">
            <span style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
              <ClockIcon size={16} />
              <span>Confirmed booking times (optional)</span>
            </span>
          </legend>
          <p className="field-hint">
            Store issued reservation times to flag discrepancies if your itinerary changes.
          </p>

          <div className="moment-box">
            <div className="moment-box-top">
              <label className="checkbox-row">
                <input
                  type="checkbox"
                  checked={startDraft.enabled}
                  onChange={(e) =>
                    setStartDraft((prev) => ({
                      ...prev,
                      enabled: e.target.checked,
                      date: prev.date || defaultDate,
                      timeZone: prev.timeZone || defaultZone,
                    }))
                  }
                />
                <span>Confirmed start time</span>
              </label>
            </div>

            {startDraft.enabled && (
              <div className="moment-fields">
                <div className="field-grid-2">
                  <div className="field">
                    <label htmlFor={`${formId}-start-date`} className="field-label">
                      Start date
                    </label>
                    <MomentField
                      id={`${formId}-start-date`}
                      type="date"
                      value={startDraft.date}
                      onChange={(value) => setStartDraft((prev) => ({ ...prev, date: value }))}
                    />
                  </div>
                  <div className="field">
                    <label htmlFor={`${formId}-start-time`} className="field-label">
                      Start time
                    </label>
                    <MomentField
                      id={`${formId}-start-time`}
                      type="time"
                      value={startDraft.time}
                      onChange={(value) => setStartDraft((prev) => ({ ...prev, time: value }))}
                    />
                  </div>
                </div>
                <div className="field">
                  <label htmlFor={`${formId}-start-tz`} className="field-label">
                    Start time zone
                  </label>
                  <TimeZoneCombobox
                    id={`${formId}-start-tz`}
                    value={startDraft.timeZone}
                    onChange={(value) => setStartDraft((prev) => ({ ...prev, timeZone: value }))}
                    referenceDate={startDraft.date || defaultDate}
                    placeholder="Search city or country..."
                  />
                </div>
              </div>
            )}
          </div>

          <div className="moment-box">
            <div className="moment-box-top">
              <label className="checkbox-row">
                <input
                  type="checkbox"
                  checked={endDraft.enabled}
                  onChange={(e) =>
                    setEndDraft((prev) => ({
                      ...prev,
                      enabled: e.target.checked,
                      date: prev.date || startDraft.date || defaultDate,
                      timeZone: prev.timeZone || startDraft.timeZone || defaultZone,
                    }))
                  }
                />
                <span>Confirmed end or arrival time</span>
              </label>
            </div>

            {endDraft.enabled && (
              <div className="moment-fields">
                <div className="field-grid-2">
                  <div className="field">
                    <label htmlFor={`${formId}-end-date`} className="field-label">
                      End date
                    </label>
                    <MomentField
                      id={`${formId}-end-date`}
                      type="date"
                      value={endDraft.date}
                      onChange={(value) => setEndDraft((prev) => ({ ...prev, date: value }))}
                    />
                  </div>
                  <div className="field">
                    <label htmlFor={`${formId}-end-time`} className="field-label">
                      End time
                    </label>
                    <MomentField
                      id={`${formId}-end-time`}
                      type="time"
                      value={endDraft.time}
                      onChange={(value) => setEndDraft((prev) => ({ ...prev, time: value }))}
                    />
                  </div>
                </div>
                <div className="field">
                  <div className="field-label-row">
                    <label htmlFor={`${formId}-end-tz`} className="field-label">
                      End time zone
                    </label>
                    {startDraft.enabled &&
                      startDraft.timeZone &&
                      endDraft.timeZone !== startDraft.timeZone && (
                        <button
                          type="button"
                          className="btn-link"
                          onClick={() =>
                            setEndDraft((prev) => ({ ...prev, timeZone: startDraft.timeZone }))
                          }
                        >
                          <GlobeIcon size={14} />
                          <span>Same as start</span>
                        </button>
                      )}
                  </div>
                  <TimeZoneCombobox
                    id={`${formId}-end-tz`}
                    value={endDraft.timeZone}
                    onChange={(value) => setEndDraft((prev) => ({ ...prev, timeZone: value }))}
                    referenceDate={endDraft.date || startDraft.date || defaultDate}
                    placeholder="Search city or country..."
                  />
                </div>
              </div>
            )}
          </div>
        </fieldset>

        <div className="field">
          <label htmlFor={`${formId}-notes`} className="field-label">
            Notes
          </label>
          <textarea
            id={`${formId}-notes`}
            className="textarea"
            rows={3}
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
            placeholder="Baggage allowance, check-in desk, meeting point..."
            maxLength={4000}
          />
          <p className="field-hint">Visible to all members of this trip.</p>
        </div>
      </form>
    </Modal>
  );
}
