import { useEffect, useId, useMemo, useRef, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../../api/client";
import type { FieldError, MapsConfig, PinnedLocation, Trip, TripSnapshot } from "../../api/types";
import { useAuth } from "../../lib/auth";
import {
  analyzeTripDateChange,
  formatDateRange,
  getBrowserTimeZone,
  isValidIanaTimeZone,
} from "../../lib/dates";
import {
  clearDraftBackup,
  draftToUpdateTripRequest,
  tripToDraft,
  validateTripDraft,
  type TripDraft,
} from "../../lib/drafts";
import { coordinates, type Coordinates } from "../../lib/maps";
import { analyzeFixedConfirmationShift } from "../../lib/schedulePlanning";
import { formatTimeZoneFriendly } from "../../lib/timezones";
import {
  AlertIcon,
  CloseIcon,
  GlobeIcon,
  MapPinIcon,
  RefreshIcon,
  TrashIcon,
} from "../Icons";
import { DateRangeField } from "../DateRangePicker";
import { TimeZoneCombobox } from "../TimeZoneCombobox";
import { Attribution } from "../maps/Attribution";
import { LocationSearch } from "../maps/LocationSearch";
import { FixedConfirmationShiftNotice } from "./FixedConfirmationShiftNotice";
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
  containerClass,
  fieldClass,
  fieldErrorClass,
  fieldHintClass,
  fieldLabelClass,
  fieldLabelRowClass,
  inlineBannerClass,
  inputClass,
  metaTextClass,
  mutedCopyClass,
  textareaClass,
} from "../uiClasses";

const detailsReadonlyFieldClass =
  "flex items-center gap-[9px] min-h-[var(--field-height)] px-[11px] py-1.5 border border-solid border-divider " +
  "rounded-field bg-surface-subtle text-text-primary text-[0.875rem] leading-[1.4]";

const detailsDestinationFieldClass =
  "flex items-center gap-[9px] min-h-[var(--field-height)] px-[11px] py-1.5 border border-solid border-divider " +
  "rounded-field bg-canvas text-text-primary text-[0.875rem] leading-[1.4]";

const detailsFieldClearClass =
  "flex-none w-7 h-7 grid place-items-center border-0 rounded-lg bg-transparent text-text-secondary " +
  "[transition:background-color_var(--transition-fast),color_var(--transition-fast)] [&:hover]:bg-surface-subtle " +
  "[&:hover]:text-text-primary";

const detailsDeleteBtnClass =
  "flex-none inline-flex items-center justify-center gap-[7px] min-h-8.5 px-[13px] py-0 border border-solid " +
  "border-danger-border rounded-pill bg-surface text-danger text-[0.8125rem] font-[620] " +
  "[transition:background-color_var(--transition-fast),border-color_var(--transition-fast),color_var(--transition-fast)] " +
  "[&:hover]:bg-danger [&:hover]:border-danger [&:hover]:text-white " +
  "[:root[data-resolved-theme=dark]_&:hover]:text-[#111111]";

interface TripDetailsTabProps {
  snapshot: TripSnapshot;
  mapsConfig?: MapsConfig;
  searchBias?: Coordinates | null;
  embedded?: boolean;
  canEdit?: boolean;
  isOwner?: boolean;
  online?: boolean;
  onSaved: (snapshot: TripSnapshot) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
  onDeleteTrip: () => void;
  onDirtyChange?: (dirty: boolean) => void;
}

interface ConflictState {
  expectedRevision: number | null;
  currentRevision: number | null;
  message: string;
  reloadedTrip: Trip | null;
}

function sameDestination(
  draftDestination: PinnedLocation | null | undefined,
  savedDestination: PinnedLocation | null | undefined,
): boolean {
  if (draftDestination === undefined) return true;
  if (draftDestination === null && (savedDestination === null || savedDestination === undefined)) {
    return true;
  }
  if (!draftDestination || !savedDestination) return false;
  return (
    draftDestination.name === savedDestination.name &&
    (draftDestination.address ?? null) === (savedDestination.address ?? null) &&
    draftDestination.latitude === savedDestination.latitude &&
    draftDestination.longitude === savedDestination.longitude &&
    (draftDestination.metadata?.sourceId ?? null) === (savedDestination.metadata?.sourceId ?? null)
  );
}

function isTripDraftDirty(draft: TripDraft, trip: Trip): boolean {
  return (
    draft.title !== trip.title ||
    draft.description !== (trip.description ?? "") ||
    draft.startDate !== (trip.startDate ?? "") ||
    draft.endDate !== (trip.endDate ?? "") ||
    draft.homeTimeZone !== (trip.homeTimeZone ?? "") ||
    !sameDestination(draft.destination, trip.destination)
  );
}

export function TripDetailsTab({
  snapshot,
  mapsConfig,
  searchBias,
  embedded = false,
  canEdit = true,
  isOwner = true,
  online = true,
  onSaved,
  onReloadLatest,
  onDeleteTrip,
  onDirtyChange,
}: TripDetailsTabProps) {
  const { api } = useAuth();
  const { trip } = snapshot;
  const formId = useId();
  const backupKey = `illuc.draft.trip.${trip.id}`;

  const [draft, setDraft] = useState<TripDraft>(() => tripToDraft(trip));
  const [shiftFlexibleDays, setShiftFlexibleDays] = useState(false);
  const [baseRevision, setBaseRevision] = useState<number>(trip.revision);
  const [fieldErrors, setFieldErrors] = useState<FieldError[]>([]);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [conflict, setConflict] = useState<ConflictState | null>(null);
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);

  const syncedRef = useRef({ tripId: trip.id, revision: trip.revision });
  const isDirty = useMemo(
    () => (canEdit ? isTripDraftDirty(draft, conflict?.reloadedTrip ?? trip) : false),
    [canEdit, draft, conflict?.reloadedTrip, trip],
  );

  // Sync draft when trip changes externally and there are no unsaved edits or conflict.
  useEffect(() => {
    const tripChanged = syncedRef.current.tripId !== trip.id;
    const revChanged = syncedRef.current.revision !== trip.revision;
    if (tripChanged) {
      syncedRef.current = { tripId: trip.id, revision: trip.revision };
      setDraft(tripToDraft(trip));
      setBaseRevision(trip.revision);
      setFieldErrors([]);
      setSubmitError(null);
      setConflict(null);
      return;
    }
    if (revChanged && !isDirty && !conflict) {
      syncedRef.current = { tripId: trip.id, revision: trip.revision };
      setDraft(tripToDraft(trip));
      setBaseRevision(trip.revision);
    }
  }, [trip, isDirty, conflict]);

  const hasUnsaved = Boolean(canEdit && (isDirty || conflict));

  useEffect(() => {
    onDirtyChange?.(hasUnsaved);
    return () => onDirtyChange?.(false);
  }, [hasUnsaved, onDirtyChange]);

  useEffect(() => {
    if (!hasUnsaved) return;
    const handleBeforeUnload = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", handleBeforeUnload);
    return () => window.removeEventListener("beforeunload", handleBeforeUnload);
  }, [hasUnsaved]);

  const savedDestination = (conflict?.reloadedTrip ?? trip).destination;
  const destination = draft.destination === undefined ? savedDestination : draft.destination;
  const zone = destination?.metadata?.timeZone;
  const browserTimeZone = getBrowserTimeZone();
  const dateChangeAnalysis = useMemo(
    () =>
      analyzeTripDateChange(
        conflict?.reloadedTrip ?? trip,
        snapshot.days,
        snapshot.bookings,
        draft.startDate,
        draft.endDate,
      ),
    [conflict?.reloadedTrip, trip, snapshot.days, snapshot.bookings, draft.startDate, draft.endDate],
  );
  const canShiftFlexible = Boolean(
    dateChangeAnalysis.hasDateChange &&
      dateChangeAnalysis.startDeltaDays &&
      dateChangeAnalysis.flexibleStops.length > 0,
  );
  const effectiveShiftFlexible = canShiftFlexible && shiftFlexibleDays;
  const fixedShiftAnalysis = useMemo(
    () =>
      analyzeFixedConfirmationShift(
        conflict?.reloadedTrip ?? trip,
        snapshot.days,
        snapshot.bookings,
        draft.startDate,
        draft.endDate,
        effectiveShiftFlexible,
      ),
    [
      conflict?.reloadedTrip,
      trip,
      snapshot.days,
      snapshot.bookings,
      draft.startDate,
      draft.endDate,
      effectiveShiftFlexible,
    ],
  );
  const affectedOutsideStops = effectiveShiftFlexible
    ? dateChangeAnalysis.outsideIfShifted
    : dateChangeAnalysis.outsideIfKept;
  const searchEnabled = Boolean(
    online && (mapsConfig?.capabilities.autocomplete || mapsConfig?.capabilities.geocoding),
  );

  const errorFor = (field: string): string | undefined =>
    fieldErrors.find((item) => item.field === field)?.message;

  const handleCancel = () => {
    clearDraftBackup(backupKey);
    const baseline = conflict?.reloadedTrip ?? trip;
    setDraft(tripToDraft(baseline));
    setShiftFlexibleDays(false);
    setBaseRevision(baseline.revision);
    setFieldErrors([]);
    setSubmitError(null);
    setConflict(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (!canEdit || saving) return;
    setSubmitError(null);

    const validationErrors = validateTripDraft(draft);
    if (validationErrors.length > 0) {
      setFieldErrors(validationErrors);
      return;
    }

    setFieldErrors([]);
    setSaving(true);

    try {
      const updated = await api.updateTrip(
        trip.id,
        draftToUpdateTripRequest(
          draft,
          baseRevision,
          effectiveShiftFlexible ? { shiftFlexibleDays: true } : undefined,
        ),
      );
      clearDraftBackup(backupKey);
      syncedRef.current = { tripId: updated.trip.id, revision: updated.trip.revision };
      setDraft(tripToDraft(updated.trip));
      setShiftFlexibleDays(false);
      setBaseRevision(updated.trip.revision);
      setConflict(null);
      setSubmitError(null);
      onSaved(updated);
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
        setSubmitError("Could not save trip details. Your changes are still here - try again.");
      }
    } finally {
      setSaving(false);
    }
  };

  const handleReloadKeepDraft = async () => {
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
    setReloading(true);
    setSubmitError(null);
    try {
      const fresh = await onReloadLatest();
      if (fresh) {
        syncedRef.current = { tripId: fresh.trip.id, revision: fresh.trip.revision };
        setDraft(tripToDraft(fresh.trip));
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

  const saveButtonLabel = saving
    ? "Saving..."
    : conflict?.reloadedTrip
      ? `Save my draft to rev ${baseRevision}`
      : "Save changes";

  const showActions = canEdit && (isDirty || saving || Boolean(conflict));

  return (
    <div
      className={embedded ? "flex flex-col gap-5" : `${containerClass} pb-[var(--space-10)] flex flex-col gap-[var(--space-5)] max-w-205 pt-8 [@media_(max-width:_720px)]:pt-5`}
      aria-label="Trip details view"
    >
      {(!embedded || !canEdit) && (
        <div className="flex items-center justify-between flex-wrap gap-3">
          <div className="flex flex-col gap-1">
            {!embedded && <h2 className="m-0 text-[clamp(1.75rem,3vw,2.25rem)] leading-[1.12] font-[730] tracking-[-0.05em] text-text-primary">Trip details</h2>}
            {!canEdit && <p className={metaTextClass}>View only - you cannot edit this trip.</p>}
          </div>
        </div>
      )}

      <form
        id={formId}
        className="flex flex-col gap-[15px]"
        onSubmit={(event) => void handleSubmit(event)}
        noValidate
      >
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
              {!conflict.reloadedTrip && (
                <button
                  type="button"
                  className={btnClass("primary", { compact: true })}
                  onClick={() => void handleReloadKeepDraft()}
                  disabled={reloading}
                >
                  <RefreshIcon size={16} />
                  <span>{reloading ? "Reloading..." : "Reload latest & keep my draft"}</span>
                </button>
              )}
              <button
                type="button"
                className={btnClass("secondary", { compact: true })}
                onClick={() => void handleDiscardAndReload()}
                disabled={reloading}
              >
                Discard draft &amp; load latest
              </button>
            </div>
          </div>
        )}

        {submitError && (
          <div className={inlineBannerClass("error")} role="alert">
            <AlertIcon size={18} />
            <span>{submitError}</span>
          </div>
        )}

        <div className={fieldClass}>
          <label htmlFor={`${formId}-title`} className={fieldLabelClass}>
            Trip name
          </label>
          {canEdit ? (
            <input
              id={`${formId}-title`}
              type="text"
              className={inputClass()}
              value={draft.title}
              onChange={(event) => setDraft((prev) => ({ ...prev, title: event.target.value }))}
              placeholder="e.g. Warsaw 2026"
              maxLength={200}
              required
              aria-invalid={Boolean(errorFor("title"))}
              aria-describedby={errorFor("title") ? `${formId}-title-err` : undefined}
            />
          ) : (
            <div className={detailsReadonlyFieldClass}>{trip.title}</div>
          )}
          {errorFor("title") && (
            <p id={`${formId}-title-err`} className={fieldErrorClass} role="alert">
              {errorFor("title")}
            </p>
          )}
        </div>

        <div className={fieldClass}>
          <span id={`${formId}-dest-label`} className={fieldLabelClass}>
            Destination
          </span>
          {destination ? (
            <div
              className={detailsDestinationFieldClass}
              role="group"
              aria-labelledby={`${formId}-dest-label`}
            >
              <MapPinIcon size={17} className="flex-none text-text-secondary" />
              <div className="flex-1 min-w-0 flex flex-col gap-px wrap-anywhere">
                <span>
                  {destination.address &&
                  destination.address.toLowerCase() !== destination.name.toLowerCase() &&
                  destination.address.toLowerCase().startsWith(destination.name.toLowerCase())
                    ? destination.address
                    : destination.name}
                </span>
                {destination.address &&
                  destination.address.toLowerCase() !== destination.name.toLowerCase() &&
                  !destination.address.toLowerCase().startsWith(destination.name.toLowerCase()) && (
                    <span className="text-[0.78125rem] leading-[1.35] text-text-secondary">{destination.address}</span>
                  )}
              </div>
              {canEdit && (
                <button
                  type="button"
                  className={detailsFieldClearClass}
                  aria-label="Clear destination"
                  title="Clear destination"
                  onClick={() => setDraft((prev) => ({ ...prev, destination: null }))}
                >
                  <CloseIcon size={16} />
                </button>
              )}
            </div>
          ) : canEdit && searchEnabled ? (
            <LocationSearch
              api={api}
              capabilities={mapsConfig?.capabilities}
              bias={coordinates(destination) ?? searchBias}
              label="Destination"
              hideLabel
              placeholder="Search for a city or destination"
              onSelect={(location) => setDraft((prev) => ({ ...prev, destination: location }))}
            />
          ) : (
            <div className={`${detailsReadonlyFieldClass} text-text-secondary`}>
              <MapPinIcon size={16} className="flex-none text-text-secondary" />
              <span>
                {canEdit
                  ? online
                    ? "Destination search is unavailable on this server."
                    : "Reconnect to search for a destination."
                  : "Not set"}
              </span>
            </div>
          )}

          {destination && (
            <div className="flex items-center flex-wrap gap-[4px_12px]">
              <Attribution labels={destination.metadata?.attribution} />
              {canEdit && zone && isValidIanaTimeZone(zone) && zone !== draft.homeTimeZone && (
                <button
                  type="button"
                  className={btnLinkClass()}
                  onClick={() => setDraft((prev) => ({ ...prev, homeTimeZone: zone }))}
                >
                  Use {zone} as trip time zone
                </button>
              )}
            </div>
          )}

          {fieldErrors
            .filter(({ field }) => field === "destination" || field.startsWith("destination."))
            .map(({ field, message }) => (
              <p key={field} className={fieldErrorClass} role="alert">
                {message}
              </p>
            ))}
        </div>

        <DateRangeField
          id={`${formId}-dates`}
          label="Dates"
          startDate={draft.startDate}
          endDate={draft.endDate}
          readOnly={!canEdit}
          onChange={({ startDate, endDate }) =>
            setDraft((prev) => ({ ...prev, startDate, endDate }))
          }
          error={errorFor("startDate") ?? errorFor("endDate")}
          aria-invalid={Boolean(errorFor("startDate") || errorFor("endDate"))}
        />

        {canEdit &&
          dateChangeAnalysis.hasDateChange &&
          (canShiftFlexible ||
            affectedOutsideStops.length > 0 ||
            fixedShiftAnalysis.warningLines.length > 0) && (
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
                  {dateChangeAnalysis.fixedStops.length > 0 && (
                    <p className={fieldHintClass}>
                      Flights, transit, stays, and booked stops ({dateChangeAnalysis.fixedStops.length})
                      always stay on their current dates.
                    </p>
                  )}
                </div>
              )}

              {fixedShiftAnalysis.warningLines.length > 0 && (
                <FixedConfirmationShiftNotice warnings={fixedShiftAnalysis.warningLines} />
              )}

              {affectedOutsideStops.length > 0 && (
                <p className={fieldHintClass}>
                  {affectedOutsideStops.length}{" "}
                  {affectedOutsideStops.length === 1 ? "stop falls" : "stops fall"} outside the new
                  trip dates:{" "}
                  {affectedOutsideStops
                    .slice(0, 3)
                    .map((stop) => stop.title)
                    .join(", ")}
                  {affectedOutsideStops.length > 3
                    ? ` and ${affectedOutsideStops.length - 3} more`
                    : ""}
                  . They stay visible on the itinerary marked as outside trip dates.
                </p>
              )}
            </div>
          )}

        <div className={fieldClass}>
          <div className={fieldLabelRowClass}>
            <label htmlFor={`${formId}-tz`} className={fieldLabelClass}>
              Home time zone
            </label>
            {canEdit && draft.homeTimeZone !== browserTimeZone && (
              <button
                type="button"
                className={btnLinkClass()}
                onClick={() => setDraft((prev) => ({ ...prev, homeTimeZone: browserTimeZone }))}
              >
                <GlobeIcon size={14} />
                <span>Use current zone</span>
              </button>
            )}
          </div>
          {canEdit ? (
            <TimeZoneCombobox
              id={`${formId}-tz`}
              value={draft.homeTimeZone}
              onChange={(nextZone) => setDraft((prev) => ({ ...prev, homeTimeZone: nextZone }))}
              referenceDate={draft.startDate || null}
              placeholder="Search city or country (e.g. Poland, Warsaw, Tokyo)"
              ariaInvalid={Boolean(errorFor("homeTimeZone"))}
              ariaDescribedBy={errorFor("homeTimeZone") ? `${formId}-tz-err` : undefined}
            />
          ) : (
            <div className={detailsReadonlyFieldClass} title={trip.homeTimeZone ?? undefined}>
              <GlobeIcon size={16} className="flex-none text-text-secondary" />
              <span>
                {trip.homeTimeZone
                  ? `${formatTimeZoneFriendly(trip.homeTimeZone)} (${trip.homeTimeZone})`
                  : "Not set"}
              </span>
            </div>
          )}
          {errorFor("homeTimeZone") && (
            <p id={`${formId}-tz-err`} className={fieldErrorClass} role="alert">
              {errorFor("homeTimeZone")}
            </p>
          )}
        </div>

        <div className={fieldClass}>
          <label htmlFor={`${formId}-description`} className={fieldLabelClass}>
            Notes &amp; description
          </label>
          {canEdit ? (
            <textarea
              id={`${formId}-description`}
              className={textareaClass}
              rows={4}
              value={draft.description}
              onChange={(event) =>
                setDraft((prev) => ({ ...prev, description: event.target.value }))
              }
              placeholder="Flight goals, neighborhoods to stay in, or packing reminders..."
              maxLength={4000}
              aria-invalid={Boolean(errorFor("description"))}
            />
          ) : (
            <div className={`${detailsReadonlyFieldClass} items-start min-h-21 py-[9px]`}>
              {trip.description ? (
                <p className="m-0 whitespace-pre-wrap wrap-anywhere">{trip.description}</p>
              ) : (
                <span className={mutedCopyClass}>No trip notes yet.</span>
              )}
            </div>
          )}
          {errorFor("description") && (
            <p className={fieldErrorClass} role="alert">
              {errorFor("description")}
            </p>
          )}
        </div>

        {showActions && (
          <div className="flex items-center justify-end gap-2.5 pt-2 border-t [border-top-style:solid] border-t-divider">
            <button
              type="button"
              className={btnClass("secondary", { compact: true })}
              onClick={handleCancel}
              disabled={saving}
            >
              Cancel
            </button>
            <button
              type="submit"
              className={btnClass("primary", { compact: true })}
              disabled={saving || !online || (Boolean(conflict) && !conflict?.reloadedTrip)}
            >
              {saveButtonLabel}
            </button>
          </div>
        )}
      </form>

      {isOwner && (
        <section className="mt-2 px-4 py-3.5 border border-solid border-danger-border rounded-[14px] bg-danger-surface flex flex-col gap-2.5" aria-label="Danger zone">
          <div className="flex items-center justify-between gap-3.5 flex-wrap">
            <div className="flex flex-col gap-0.5 min-w-0 flex-[1_1_200px]">
              <h3 className="m-0 text-[0.8125rem] font-[680] tracking-[-0.005em] text-danger">Danger zone</h3>
              <p className="m-0 text-[0.78125rem] leading-[1.4] text-text-secondary">
                Permanently delete this trip along with all stops, saved places, and bookings.
              </p>
            </div>
            <button
              type="button"
              className={detailsDeleteBtnClass}
              onClick={onDeleteTrip}
            >
              <TrashIcon size={15} />
              <span>Delete trip</span>
            </button>
          </div>
        </section>
      )}
    </div>
  );
}
