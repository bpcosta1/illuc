import { useEffect, useId, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../api/client";
import type { FieldError, MapsConfig, Trip, TripSnapshot } from "../api/types";
import { useAuth } from "../lib/auth";
import { computeTripDayCount, formatDateRange, getBrowserTimeZone, isValidIanaTimeZone } from "../lib/dates";
import {
  clearDraftBackup,
  createEmptyTripDraft,
  draftToCreateTripRequest,
  draftToUpdateTripRequest,
  loadDraftBackup,
  saveDraftBackup,
  tripToDraft,
  validateTripDraft,
  type TripDraft,
} from "../lib/drafts";
import { formatTimeZoneFriendly } from "../lib/timezones";
import { AlertIcon, GlobeIcon, RefreshIcon } from "./Icons";
import { coordinates, useMapsConfig, type Coordinates } from "../lib/maps";
import { Attribution } from "./maps/Attribution";
import { LocationSearch } from "./maps/LocationSearch";
import { Modal } from "./Modal";
import { TimeZoneCombobox } from "./TimeZoneCombobox";

interface TripFormModalProps {
  mode: "create" | "edit";
  initialTrip?: Trip;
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
  mapsConfig,
  searchBias,
  onClose,
  onSaved,
  onReloadLatest,
}: TripFormModalProps) {
  const { api } = useAuth();
  const maps = useMapsConfig(api, mode === "create");
  const formId = useId();
  const backupKey =
    mode === "edit" && initialTrip ? `illuc.draft.trip.${initialTrip.id}` : "illuc.draft.trip.new";

  const [draft, setDraft] = useState<TripDraft>(() => {
    const restored = loadDraftBackup<TripDraft>(backupKey);
    if (restored) return restored;
    if (mode === "edit" && initialTrip) {
      return tripToDraft(initialTrip);
    }
    return createEmptyTripDraft(getBrowserTimeZone());
  });

  const [baseRevision, setBaseRevision] = useState<number>(initialTrip?.revision ?? 1);
  const [fieldErrors, setFieldErrors] = useState<FieldError[]>([]);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [conflict, setConflict] = useState<ConflictState | null>(null);
  const savedDestination = (conflict?.reloadedTrip ?? initialTrip)?.destination;
  const destination = draft.destination === undefined ? savedDestination : draft.destination;
  const zone = destination?.metadata?.timeZone;
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);

  useEffect(() => {
    saveDraftBackup(backupKey, draft);
  }, [backupKey, draft]);

  const errorFor = (field: string): string | undefined =>
    fieldErrors.find((item) => item.field === field)?.message;

  const handleCancel = () => {
    clearDraftBackup(backupKey);
    onClose();
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setSubmitError(null);

    const validationErrors = validateTripDraft(draft);
    if (validationErrors.length > 0) {
      setFieldErrors(validationErrors);
      return;
    }
    setFieldErrors([]);
    setSaving(true);

    try {
      const snapshot =
        mode === "create"
          ? await api.createTrip(draftToCreateTripRequest(draft))
          : await api.updateTrip(
              initialTrip!.id,
              draftToUpdateTripRequest(draft, baseRevision),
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
          ? "Set a destination or title. Dates and time zone can be added anytime."
          : "Update your trip details. Unsaved changes stay safe if a save fails."
      }
      onClose={handleCancel}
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
            disabled={saving || (Boolean(conflict) && !conflict?.reloadedTrip)}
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
          <div className="map-zone-suggestion" role="group" aria-label="Selected destination">
            <strong>{destination.name}</strong>
            {destination.address && <span>{destination.address}</span>}
            <Attribution labels={destination.metadata?.attribution} />
            <button type="button" className="btn-link" onClick={() => setDraft((prev) => ({ ...prev, destination: null }))}>
              Clear destination
            </button>
            {zone && isValidIanaTimeZone(zone) && zone !== draft.homeTimeZone && (
              <button type="button" className="btn-link" onClick={() => setDraft((prev) => ({ ...prev, homeTimeZone: zone }))}>
                Use {zone} as trip time zone
              </button>
            )}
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
            <input
              id={`${formId}-start`}
              type="date"
              className="input tabular"
              value={draft.startDate}
              onChange={(e) => setDraft((prev) => ({ ...prev, startDate: e.target.value }))}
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
            <input
              id={`${formId}-end`}
              type="date"
              className="input tabular"
              value={draft.endDate}
              min={draft.startDate || undefined}
              onChange={(e) => setDraft((prev) => ({ ...prev, endDate: e.target.value }))}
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
      </form>
    </Modal>
  );
}
