import { DateRangeField } from "./DateRangePicker";
import { useEffect, useId, useMemo, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../api/client";
import type { FieldError, MapsConfig, Trip, TripSnapshot } from "../api/types";
import { useAuth } from "../lib/auth";
import {
  analyzeTripDateChange,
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
import {
  btnClass,
  btnLinkClass,
  checkboxRowClass,
  conflictCardActionsClass,
  conflictCardClass,
  conflictCardCopyClass,
  conflictCardHeaderClass,
  conflictCardTitleClass,
  conflictServerSummaryClass,
  conflictSummaryLabelClass,
  conflictSummaryNoteClass,
  conflictSummaryValueClass,
  dialogActionsClass,
  fieldClass,
  fieldErrorClass,
  fieldHintClass,
  fieldLabelClass,
  fieldLabelRowClass,
  formStackClass,
  inlineBannerClass,
  inputClass,
  requiredMarkClass,
  textareaClass,
} from "./uiClasses";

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
        <div className={dialogActionsClass}>
          <button type="button" className={btnClass("secondary")} onClick={handleCancel} disabled={saving}>
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className={btnClass("primary")}
            disabled={saving || !confirmed || (Boolean(conflict) && !conflict?.reloadedTrip)}
          >
            {saveButtonLabel}
          </button>
        </div>
      }
    >
      <form id={formId} onSubmit={(e) => void handleSubmit(e)} className={formStackClass} noValidate>
        {conflict && (
          <div className={conflictCardClass} role="alert">
            <div className={conflictCardHeaderClass}>
              <AlertIcon size={20} />
              <div>
                <h3 className={conflictCardTitleClass}>Trip updated on another device</h3>
                <p className={conflictCardCopyClass}>
                  {conflict.reloadedTrip
                    ? `Latest server version (rev ${conflict.reloadedTrip.revision}) is loaded below. Your draft is still intact - review and save your draft, or discard it.`
                    : `Your edit was based on rev ${conflict.expectedRevision ?? baseRevision}${
                        conflict.currentRevision ? `, while the server is now at rev ${conflict.currentRevision}` : ""
                      }. Your draft has been kept.`}
                </p>
              </div>
            </div>

            {conflict.reloadedTrip && (
              <div className={conflictServerSummaryClass}>
                <p className={conflictSummaryLabelClass}>Latest saved on server</p>
                <p className={conflictSummaryValueClass}>
                  <strong>{conflict.reloadedTrip.title}</strong> ·{" "}
                  {formatDateRange(conflict.reloadedTrip.startDate, conflict.reloadedTrip.endDate)}
                  {conflict.reloadedTrip.homeTimeZone
                    ? ` · ${formatTimeZoneFriendly(conflict.reloadedTrip.homeTimeZone)}`
                    : ""}
                </p>
                {conflict.reloadedTrip.description && (
                  <p className={conflictSummaryNoteClass}>{conflict.reloadedTrip.description}</p>
                )}
              </div>
            )}

            <div className={conflictCardActionsClass}>
              {!conflict.reloadedTrip && onReloadLatest && (
                <button
                  type="button"
                  className={btnClass("primary")}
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
                  className={btnClass("secondary")}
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
          <div className={inlineBannerClass("error")} role="alert">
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
          <div className="mt-2 px-3 py-2.5 border border-solid border-divider rounded-xl bg-surface-subtle flex flex-col gap-1.5 text-[0.8125rem] text-text-secondary" role="group" aria-label="Selected destination">
            <div className="trip-destination-confirm-main">
              <strong>{destination.name}</strong>
              {destination.address && <span>{destination.address}</span>}
              <Attribution labels={destination.metadata?.attribution} />
            </div>
            <div className="trip-destination-confirm-actions">
              {zone && isValidIanaTimeZone(zone) && zone !== draft.homeTimeZone ? (
                <button
                  type="button"
                  className={btnClass("secondary", { compact: true })}
                  onClick={() => setDraft((prev) => ({ ...prev, homeTimeZone: zone }))}
                >
                  <GlobeIcon size={14} />
                  <span>Use {formatTimeZoneFriendly(zone)} ({zone})</span>
                </button>
              ) : zone && isValidIanaTimeZone(zone) && zone === draft.homeTimeZone ? (
                <span className={fieldHintClass}>
                  Time zone confirmed: {formatTimeZoneFriendly(zone)} ({zone})
                </span>
              ) : null}
              <button
                type="button"
                className={btnLinkClass()}
                onClick={() => setDraft((prev) => ({ ...prev, destination: null }))}
              >
                Clear destination
              </button>
            </div>
          </div>
        )}
        {fieldErrors.filter(({ field }) => field === "destination" || field.startsWith("destination.")).map(({ field, message }) => (
          <p key={field} className={fieldErrorClass} role="alert">{message}</p>
        ))}
        <div className={fieldClass}>
          <label htmlFor={`${formId}-title`} className={fieldLabelClass}>
            Trip name <span className={requiredMarkClass}>*</span>
          </label>
          <input
            id={`${formId}-title`}
            type="text"
            className={inputClass()}
            value={draft.title}
            onChange={(e) => setDraft((prev) => ({ ...prev, title: e.target.value }))}
            placeholder="e.g. Lisbon to Tokyo Autumn"
            maxLength={200}
            required
            aria-invalid={Boolean(errorFor("title"))}
            aria-describedby={errorFor("title") ? `${formId}-title-err` : undefined}
          />
          {errorFor("title") && (
            <p id={`${formId}-title-err`} className={fieldErrorClass} role="alert">
              {errorFor("title")}
            </p>
          )}
        </div>

        <DateRangeField
          id={`${formId}-dates`}
          label="Dates"
          startDate={draft.startDate}
          endDate={draft.endDate}
          onChange={({ startDate, endDate }) =>
            setDraft((prev) => ({ ...prev, startDate, endDate }))
          }
          error={errorFor("startDate") ?? errorFor("endDate")}
          aria-invalid={Boolean(errorFor("startDate") || errorFor("endDate"))}
        />

        {mode === "edit" &&
          dateChangeAnalysis?.hasDateChange &&
          (canShiftFlexible || (fixedShiftAnalysis?.warningLines.length ?? 0) > 0) && (
            <div className="flex flex-col gap-2.5 px-3.5 py-3 rounded-[14px] border border-solid border-divider bg-surface-subtle" role="region" aria-label="Date change preview">
              <strong>Date change preview</strong>
              {canShiftFlexible && (
                <div className="flex flex-col gap-2" role="radiogroup" aria-label="How to handle existing stops">
                  <label className={checkboxRowClass}>
                    <input
                      type="radio"
                      name={`${formId}-shift-mode`}
                      checked={!shiftFlexibleDays}
                      onChange={() => setShiftFlexibleDays(false)}
                    />
                    <span>Keep existing calendar dates (default)</span>
                  </label>
                  <label className={checkboxRowClass}>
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

        <div className={fieldClass}>
          <div className={fieldLabelRowClass}>
            <label htmlFor={`${formId}-tz`} className={fieldLabelClass}>
              Home time zone
            </label>
            {draft.homeTimeZone !== browserTimeZone && (
              <button
                type="button"
                className={btnLinkClass()}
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
          <p id={`${formId}-tz-hint`} className={fieldHintClass}>
            Default time zone for new stops. Each stop can still use its own departure and arrival
            zones.
          </p>
          {errorFor("homeTimeZone") && (
            <p id={`${formId}-tz-err`} className={fieldErrorClass} role="alert">
              {errorFor("homeTimeZone")}
            </p>
          )}
        </div>

        <div className={fieldClass}>
          <label htmlFor={`${formId}-description`} className={fieldLabelClass}>
            Notes & overview
          </label>
          <textarea
            id={`${formId}-description`}
            className={textareaClass}
            rows={4}
            value={draft.description}
            onChange={(e) => setDraft((prev) => ({ ...prev, description: e.target.value }))}
            placeholder="Flight goals, neighborhoods to stay in, or packing reminders..."
            maxLength={4000}
            aria-invalid={Boolean(errorFor("description"))}
          />
          {errorFor("description") && (
            <p className={fieldErrorClass} role="alert">
              {errorFor("description")}
            </p>
          )}
        </div>
        {mode === "create" && (
          <div className="px-3.5 py-3 border border-solid border-divider rounded-[14px] bg-surface-subtle grid gap-1.5" role="region" aria-label="Trip creation summary">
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
            <label className={checkboxRowClass}>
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
