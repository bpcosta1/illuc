import { MomentField } from "./Pickers";
import { useEffect, useId, useMemo, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../api/client";
import type { FieldError, MapsConfig, Trip, TripSnapshot } from "../api/types";
import { useAuth } from "../lib/auth";
import {
  analyzeTripDateChange,
  computeTripDayCount,
  formatDateRange,
  getBrowserTimeZone,
  isValidIanaTimeZone,
} from "../lib/dates";
import {
  clearDraftBackup,
  changedDraftFields,
  createEmptyTripDraft,
  draftToCreateTripRequest,
  draftToUpdateTripRequest,
  loadDraftBackup,
  saveDraftBackup,
  tripToDraft,
  validateTripDraft,
  type TripDraft,
} from "../lib/drafts";
import { analyzeFixedConfirmationShift } from "../lib/schedulePlanning";
import { formatTimeZoneFriendly } from "../lib/timezones";
import { AlertIcon, GlobeIcon, RefreshIcon } from "./Icons";
import { coordinates, useMapsConfig, type Coordinates } from "../lib/maps";
import { Attribution } from "./maps/Attribution";
import { LocationSearch } from "./maps/LocationSearch";
import { Modal } from "./Modal";
import { TimeZoneCombobox } from "./TimeZoneCombobox";
import { FixedConfirmationShiftNotice } from "./trip/FixedConfirmationShiftNotice";

interface TripFormModalProps {
  mode: "create" | "edit";
  initialTrip?: Trip;
  snapshot?: TripSnapshot;
  mapsConfig?: MapsConfig;
  searchBias?: Coordinates | null;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot) => void;
  onReloadLatest?: () => Promise<TripSnapshot | null>;
}

interface ConflictState {
  expectedRevision: number | null;
  currentRevision: number | null;
  message: string;
  reloadedTrip: Trip | null;
}

export function TripFormModal({
  mode,
  initialTrip,
  snapshot,
  mapsConfig,
  searchBias,
  onClose,
  onSaved,
  onReloadLatest,
}: TripFormModalProps) {
  const { api, user } = useAuth();
  const maps = useMapsConfig(api, mode === "create");
  const formId = useId();
  const backupKey = `illuc.draft.trip.${user?.id ?? "local"}.${initialTrip?.id ?? "new"}`;
  const [backup] = useState(() => loadDraftBackup<{
    draft: TripDraft;
    original: TripDraft | null;
    baseRevision: number;
  }>(backupKey));
  const [original, setOriginal] = useState(() =>
    backup?.original ?? (initialTrip ? tripToDraft(initialTrip) : null),
  );
  const [draft, setDraft] = useState<TripDraft>(() =>
    backup?.draft ?? original ?? createEmptyTripDraft(getBrowserTimeZone()),
  );
  const [shiftFlexibleDays, setShiftFlexibleDays] = useState(false);
  const [baseRevision, setBaseRevision] = useState<number>(backup?.baseRevision ?? initialTrip?.revision ?? 1);
  const [fieldErrors, setFieldErrors] = useState<FieldError[]>([]);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [conflict, setConflict] = useState<ConflictState | null>(() =>
    backup && initialTrip && backup.baseRevision !== initialTrip.revision ? {
      expectedRevision: backup.baseRevision,
      currentRevision: initialTrip.revision,
      message: "This trip changed since you started your draft.",
      reloadedTrip: null,
    } : null,
  );
  const savedDestination = (conflict?.reloadedTrip ?? initialTrip)?.destination;
  const destination = draft.destination === undefined ? savedDestination : draft.destination;
  const zone = destination?.metadata?.timeZone;
  const confirmationKey = JSON.stringify([destination ?? null, draft.homeTimeZone]);
  const [confirmedKey, setConfirmedKey] = useState<string | null>(null);
  const confirmed = mode !== "create" || confirmedKey === confirmationKey;
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);

  const dateChangeAnalysis = useMemo(() => {
    if (mode !== "edit" || !snapshot) return null;
    return analyzeTripDateChange(
      conflict?.reloadedTrip ?? snapshot.trip,
      snapshot.days,
      snapshot.bookings,
      draft.startDate,
      draft.endDate,
    );
  }, [mode, snapshot, conflict?.reloadedTrip, draft.startDate, draft.endDate]);

  const canShiftFlexible = Boolean(
    dateChangeAnalysis?.hasDateChange &&
      dateChangeAnalysis.startDeltaDays &&
      dateChangeAnalysis.flexibleStops.length > 0,
  );
  const effectiveShiftFlexible = canShiftFlexible && shiftFlexibleDays;

  const fixedShiftAnalysis = useMemo(() => {
    if (mode !== "edit" || !snapshot) return null;
    return analyzeFixedConfirmationShift(
      conflict?.reloadedTrip ?? snapshot.trip,
      snapshot.days,
      snapshot.bookings,
      draft.startDate,
      draft.endDate,
      effectiveShiftFlexible,
      snapshot,
    );
  }, [mode, snapshot, conflict?.reloadedTrip, draft.startDate, draft.endDate, effectiveShiftFlexible]);

  useEffect(() => {
    const dirty = original
      ? JSON.stringify(draft) !== JSON.stringify(original)
      : Boolean(
          draft.title.trim() ||
            draft.description.trim() ||
            draft.startDate ||
            draft.endDate ||
            draft.destination,
        );
    if (!dirty) {
      clearDraftBackup(backupKey);
      return;
    }
    saveDraftBackup(backupKey, { draft, original, baseRevision });
  }, [backupKey, draft, original, baseRevision]);

  const errorFor = (field: string): string | undefined =>
    fieldErrors.find((item) => item.field === field)?.message;

  const handleCancel = () => {
    clearDraftBackup(backupKey);
    onClose();
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (saving || !confirmed || (conflict && !conflict.reloadedTrip)) return;
    setSubmitError(null);

    const validationErrors = validateTripDraft(draft);
    if (validationErrors.length > 0) {
      setFieldErrors(validationErrors);
      return;
    }
    setFieldErrors([]);
    setSaving(true);

    try {
      const fullUpdate = draftToUpdateTripRequest(
        draft,
        baseRevision,
        effectiveShiftFlexible ? { shiftFlexibleDays: true } : undefined,
      );
      const update = original ? {
        ...changedDraftFields(fullUpdate, draftToUpdateTripRequest(original, baseRevision)),
        ...(effectiveShiftFlexible ? { shiftFlexibleDays: true } : {}),
        expectedRevision: baseRevision,
      } : fullUpdate;
      const snapshot =
        mode === "create"
          ? await api.createTrip(draftToCreateTripRequest(draft))
          : await api.updateTrip(
              initialTrip!.id,
              update,
            );
      clearDraftBackup(backupKey);
      onSaved(snapshot);
    } catch (error) {
      if (isStaleRevisionError(error)) {
        setConflict({
          expectedRevision: error.expectedRevision ?? baseRevision,
          currentRevision: error.currentRevision,
          message: error.message,
          reloadedTrip: null,
        });
      } else if (isApiError(error)) {
        if (error.fields.length > 0) {
          setFieldErrors(error.fields);
        }
        setSubmitError(error.message);
      } else {
        setSubmitError("Could not save the trip. Your draft is still here - try again.");
      }
    } finally {
      setSaving(false);
    }
  };

  const handleReloadKeepDraft = async () => {
    if (!onReloadLatest) return;
    setReloading(true);
    setSubmitError(null);
    try {
      const fresh = await onReloadLatest();
      if (fresh) {
        setBaseRevision(fresh.trip.revision);
        setConflict((prev) =>
          prev
            ? {
                ...prev,
                currentRevision: fresh.trip.revision,
                reloadedTrip: fresh.trip,
              }
            : null,
        );
      }
    } catch (error) {
      setSubmitError(
        isApiError(error) ? error.message : "Could not reload the latest trip version.",
      );
    } finally {
      setReloading(false);
    }
  };

  const handleDiscardAndReload = async () => {
    if (!onReloadLatest) {
      handleCancel();
      return;
    }
    setReloading(true);
    setSubmitError(null);
    try {
      const fresh = await onReloadLatest();
      if (fresh) {
        const nextDraft = tripToDraft(fresh.trip);
        setDraft(nextDraft);
        setOriginal(nextDraft);
        setBaseRevision(fresh.trip.revision);
        setConflict(null);
        setFieldErrors([]);
      }
    } catch (error) {
      setSubmitError(
        isApiError(error) ? error.message : "Could not reload the latest trip version.",
      );
    } finally {
      setReloading(false);
    }
  };

  const browserTimeZone = getBrowserTimeZone();
  const plannedDayCount = computeTripDayCount(draft.startDate, draft.endDate);

  const saveButtonLabel = saving
    ? "Saving..."
    : mode === "create"
      ? "Create trip"
      : conflict?.reloadedTrip
        ? `Save my draft to rev ${baseRevision}`
        : "Save changes";

  return (
    <Modal
      title={mode === "create" ? "New trip" : "Edit trip"}
      subtitle={
        mode === "create"
          ? "Choose a destination or enter a trip name. You can set dates later."
          : "Update your trip details. Unsaved changes stay safe if a save fails."
      }
      onClose={saving ? () => undefined : onClose}
      size="medium"
      footer={
        <div className="dialog-actions">
          <button type="button" className="btn btn-secondary" onClick={handleCancel} disabled={saving}>
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className="btn btn-primary"
            disabled={saving || !confirmed || (Boolean(conflict) && !conflict?.reloadedTrip)}
          >
            {saveButtonLabel}
          </button>
        </div>
      }
    >
      <form id={formId} onSubmit={(e) => void handleSubmit(e)} className="form-stack" noValidate>
        {conflict && (
          <div className="conflict-card" role="alert">
            <div className="conflict-card-header">
              <AlertIcon size={20} />
              <div>
                <h3 className="conflict-card-title">Trip updated on another device</h3>
                <p className="conflict-card-copy">
                  {conflict.reloadedTrip
                    ? `Latest server version (rev ${conflict.reloadedTrip.revision}) is loaded below. Your draft is still intact - review and save your draft, or discard it.`
                    : `Your edit was based on rev ${conflict.expectedRevision ?? baseRevision}${
                        conflict.currentRevision ? `, while the server is now at rev ${conflict.currentRevision}` : ""
                      }. Your draft has been kept.`}
                </p>
              </div>
            </div>

            {conflict.reloadedTrip && (
              <div className="conflict-server-summary">
                <p className="conflict-summary-label">Latest saved on server</p>
                <p className="conflict-summary-value">
                  <strong>{conflict.reloadedTrip.title}</strong> ·{" "}
                  {formatDateRange(conflict.reloadedTrip.startDate, conflict.reloadedTrip.endDate)}
                  {conflict.reloadedTrip.homeTimeZone
                    ? ` · ${formatTimeZoneFriendly(conflict.reloadedTrip.homeTimeZone)}`
                    : ""}
                </p>
                {conflict.reloadedTrip.description && (
                  <p className="conflict-summary-note">{conflict.reloadedTrip.description}</p>
                )}
              </div>
            )}

            <div className="conflict-card-actions">
              {!conflict.reloadedTrip && onReloadLatest && (
                <button
                  type="button"
                  className="btn btn-primary"
                  onClick={() => void handleReloadKeepDraft()}
                  disabled={reloading}
                >
                  <RefreshIcon size={16} />
                  <span>{reloading ? "Reloading..." : "Reload latest & keep my draft"}</span>
                </button>
              )}
              {onReloadLatest && (
                <button
                  type="button"
                  className="btn btn-secondary"
                  onClick={() => void handleDiscardAndReload()}
                  disabled={reloading}
                >
                  Discard draft & load latest
                </button>
              )}
            </div>
          </div>
        )}

        {submitError && (
          <div className="inline-banner inline-banner--error" role="alert">
            <AlertIcon size={18} />
            <span>{submitError}</span>
          </div>
        )}

        <LocationSearch api={api} capabilities={(mapsConfig ?? maps.config)?.capabilities} bias={coordinates(destination) ?? searchBias}
          label={destination ? "Change destination" : "Find a destination"} onSelect={(location) => {
            setDraft((prev) => ({
              ...prev,
              title: !prev.title.trim() || (destination && prev.title === destination.name) ? location.name : prev.title,
              destination: location,
            }));
          }} />
        {destination && (
          <div className="map-zone-suggestion trip-destination-confirm" role="group" aria-label="Selected destination">
            <div className="trip-destination-confirm-main">
              <strong>{destination.name}</strong>
              {destination.address && <span>{destination.address}</span>}
              <Attribution labels={destination.metadata?.attribution} />
            </div>
            <div className="trip-destination-confirm-actions">
              {zone && isValidIanaTimeZone(zone) && zone !== draft.homeTimeZone ? (
                <button
                  type="button"
                  className="btn btn-secondary btn-compact"
                  onClick={() => setDraft((prev) => ({ ...prev, homeTimeZone: zone }))}
                >
                  <GlobeIcon size={14} />
                  <span>Use {formatTimeZoneFriendly(zone)} ({zone})</span>
                </button>
              ) : zone && isValidIanaTimeZone(zone) && zone === draft.homeTimeZone ? (
                <span className="field-hint">
                  Time zone confirmed: {formatTimeZoneFriendly(zone)} ({zone})
                </span>
              ) : null}
              <button
                type="button"
                className="btn-link"
                onClick={() => setDraft((prev) => ({ ...prev, destination: null }))}
              >
                Clear destination
              </button>
            </div>
          </div>
        )}
        {fieldErrors.filter(({ field }) => field === "destination" || field.startsWith("destination.")).map(({ field, message }) => (
          <p key={field} className="field-error" role="alert">{message}</p>
        ))}
        <div className="field">
          <label htmlFor={`${formId}-title`} className="field-label">
            Trip name <span className="required-mark">*</span>
          </label>
          <input
            id={`${formId}-title`}
            type="text"
            className="input"
            value={draft.title}
            onChange={(e) => setDraft((prev) => ({ ...prev, title: e.target.value }))}
            placeholder="e.g. Lisbon to Tokyo Autumn"
            maxLength={200}
            required
            aria-invalid={Boolean(errorFor("title"))}
            aria-describedby={errorFor("title") ? `${formId}-title-err` : undefined}
          />
          {errorFor("title") && (
            <p id={`${formId}-title-err`} className="field-error" role="alert">
              {errorFor("title")}
            </p>
          )}
        </div>

        <div className="field-grid-2">
          <div className="field">
            <label htmlFor={`${formId}-start`} className="field-label">
              Start date
            </label>
            <MomentField
              id={`${formId}-start`}
              type="date"
              value={draft.startDate}
              onChange={(value) => setDraft((prev) => ({ ...prev, startDate: value }))}
              aria-invalid={Boolean(errorFor("startDate"))}
            />
            {errorFor("startDate") && (
              <p className="field-error" role="alert">
                {errorFor("startDate")}
              </p>
            )}
          </div>

          <div className="field">
            <label htmlFor={`${formId}-end`} className="field-label">
              End date
            </label>
            <MomentField
              id={`${formId}-end`}
              type="date"
              value={draft.endDate}
              min={draft.startDate || undefined}
              onChange={(value) => setDraft((prev) => ({ ...prev, endDate: value }))}
              aria-invalid={Boolean(errorFor("endDate"))}
            />
            {errorFor("endDate") && (
              <p className="field-error" role="alert">
                {errorFor("endDate")}
              </p>
            )}
          </div>
        </div>

        {plannedDayCount && (
          <p className="field-hint tabular">
            Trip length: {plannedDayCount} {plannedDayCount === 1 ? "day" : "days"}
          </p>
        )}

        {mode === "edit" &&
          dateChangeAnalysis?.hasDateChange &&
          (canShiftFlexible || (fixedShiftAnalysis?.warningLines.length ?? 0) > 0) && (
            <div className="date-shift-preview" role="region" aria-label="Date change preview">
              <strong>Date change preview</strong>
              {canShiftFlexible && (
                <div className="date-shift-options" role="radiogroup" aria-label="How to handle existing stops">
                  <label className="checkbox-row">
                    <input
                      type="radio"
                      name={`${formId}-shift-mode`}
                      checked={!shiftFlexibleDays}
                      onChange={() => setShiftFlexibleDays(false)}
                    />
                    <span>Keep existing calendar dates (default)</span>
                  </label>
                  <label className="checkbox-row">
                    <input
                      type="radio"
                      name={`${formId}-shift-mode`}
                      checked={shiftFlexibleDays}
                      onChange={() => setShiftFlexibleDays(true)}
                    />
                    <span>
                      Shift {dateChangeAnalysis.flexibleStops.length} flexible{" "}
                      {dateChangeAnalysis.flexibleStops.length === 1 ? "stop" : "stops"} by{" "}
                      {dateChangeAnalysis.startDeltaDays! > 0
                        ? `+${dateChangeAnalysis.startDeltaDays}`
                        : dateChangeAnalysis.startDeltaDays}{" "}
                      {Math.abs(dateChangeAnalysis.startDeltaDays!) === 1 ? "day" : "days"}
                    </span>
                  </label>
                </div>
              )}
              {fixedShiftAnalysis && fixedShiftAnalysis.warningLines.length > 0 && (
                <FixedConfirmationShiftNotice warnings={fixedShiftAnalysis.warningLines} />
              )}
            </div>
          )}

        <div className="field">
          <div className="field-label-row">
            <label htmlFor={`${formId}-tz`} className="field-label">
              Home time zone
            </label>
            {draft.homeTimeZone !== browserTimeZone && (
              <button
                type="button"
                className="btn-link"
                onClick={() =>
                  setDraft((prev) => ({ ...prev, homeTimeZone: browserTimeZone }))
                }
              >
                <GlobeIcon size={14} />
                <span>Use current zone</span>
              </button>
            )}
          </div>
          <TimeZoneCombobox
            id={`${formId}-tz`}
            value={draft.homeTimeZone}
            onChange={(nextZone) => setDraft((prev) => ({ ...prev, homeTimeZone: nextZone }))}
            referenceDate={draft.startDate || null}
            placeholder="Search city or country (e.g. Poland, Warsaw, Tokyo)"
            ariaInvalid={Boolean(errorFor("homeTimeZone"))}
            ariaDescribedBy={
              errorFor("homeTimeZone") ? `${formId}-tz-err` : `${formId}-tz-hint`
            }
          />
          <p id={`${formId}-tz-hint`} className="field-hint">
            Default time zone for new stops. Each stop can still use its own departure and arrival
            zones.
          </p>
          {errorFor("homeTimeZone") && (
            <p id={`${formId}-tz-err`} className="field-error" role="alert">
              {errorFor("homeTimeZone")}
            </p>
          )}
        </div>

        <div className="field">
          <label htmlFor={`${formId}-description`} className="field-label">
            Notes & overview
          </label>
          <textarea
            id={`${formId}-description`}
            className="textarea"
            rows={4}
            value={draft.description}
            onChange={(e) => setDraft((prev) => ({ ...prev, description: e.target.value }))}
            placeholder="Flight goals, neighborhoods to stay in, or packing reminders..."
            maxLength={4000}
            aria-invalid={Boolean(errorFor("description"))}
          />
          {errorFor("description") && (
            <p className="field-error" role="alert">
              {errorFor("description")}
            </p>
          )}
        </div>
        {mode === "create" && (
          <div className="trip-create-confirmation" role="region" aria-label="Trip creation summary">
            <div className="trip-create-confirm-row">
              <span className="trip-create-confirm-label">Destination</span>
              <span className="trip-create-confirm-value">
                {destination ? destination.name : "Not set (manual entry available anytime)"}
              </span>
            </div>
            <div className="trip-create-confirm-row">
              <span className="trip-create-confirm-label">Time zone</span>
              <span className="trip-create-confirm-value">
                {draft.homeTimeZone
                  ? `${formatTimeZoneFriendly(draft.homeTimeZone)} (${draft.homeTimeZone})`
                  : "Not set"}
              </span>
            </div>
            <div className="trip-create-confirm-row">
              <span className="trip-create-confirm-label">Dates</span>
              <span className="trip-create-confirm-value">
                {draft.startDate || draft.endDate
                  ? formatDateRange(draft.startDate || null, draft.endDate || null)
                  : "Undated - opens in Saved to collect ideas first"}
              </span>
            </div>
            <label className="checkbox-row">
              <input
                type="checkbox"
                checked={confirmed}
                onChange={(event) => setConfirmedKey(event.target.checked ? confirmationKey : null)}
              />
              <span>Confirm destination and time zone</span>
            </label>
          </div>
        )}
      </form>
    </Modal>
  );
}
