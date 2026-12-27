import { useEffect, useId, useMemo, useRef, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../../api/client";
import type { FieldError, MapsConfig, PinnedLocation, Trip, TripSnapshot } from "../../api/types";
import { useAuth } from "../../lib/auth";
import {
  analyzeTripDateChange,
  computeTripDayCount,
  formatDateRange,
  formatLocalDateLong,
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
  CalendarIcon,
  CloseIcon,
  GlobeIcon,
  MapPinIcon,
  RefreshIcon,
  TrashIcon,
  UsersIcon,
} from "../Icons";
import { MomentField } from "../Pickers";
import { TimeZoneCombobox } from "../TimeZoneCombobox";
import { Attribution } from "../maps/Attribution";
import { LocationSearch } from "../maps/LocationSearch";
import { FixedConfirmationShiftNotice } from "./FixedConfirmationShiftNotice";

interface TripDetailsTabProps {
  snapshot: TripSnapshot;
  mapsConfig?: MapsConfig;
  searchBias?: Coordinates | null;
  basemap: boolean;
  autoTravelEnabled?: boolean;
  onToggleAutoTravel?: () => void;
  embedded?: boolean;
  canEdit?: boolean;
  isOwner?: boolean;
  online?: boolean;
  onToggleBasemap: () => void;
  onSaved: (snapshot: TripSnapshot) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
  onDeleteTrip: () => void;
  onOpenShare: () => void;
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
  basemap,
  autoTravelEnabled,
  onToggleAutoTravel,
  embedded = false,
  canEdit = true,
  isOwner = true,
  online = true,
  onToggleBasemap,
  onSaved,
  onReloadLatest,
  onDeleteTrip,
  onOpenShare,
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
  const plannedDayCount = computeTripDayCount(draft.startDate, draft.endDate);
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
  const usableStyle = mapsConfig?.style.mode !== "disabled" && Boolean(mapsConfig?.style.url);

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
      className={embedded ? "trip-details-embedded" : "container trip-tab-page trip-details-page"}
      aria-label="Trip details view"
    >
      <div className="trip-tab-toolbar">
        <div className="trip-details-heading">
          {!embedded && <h2 className="workspace-page-title">Trip details</h2>}
          {!canEdit && <p className="meta-text">View only - you cannot edit this trip.</p>}
        </div>
        <div className="trip-details-actions">
          <button type="button" className="btn btn-secondary btn-compact" onClick={onOpenShare}>
            <UsersIcon size={16} />
            <span>{isOwner ? "Manage members" : "View members"}</span>
          </button>
        </div>
      </div>

      <form
        id={formId}
        className="details-editor-form"
        onSubmit={(event) => void handleSubmit(event)}
        noValidate
      >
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
              {!conflict.reloadedTrip && (
                <button
                  type="button"
                  className="btn btn-primary btn-compact"
                  onClick={() => void handleReloadKeepDraft()}
                  disabled={reloading}
                >
                  <RefreshIcon size={16} />
                  <span>{reloading ? "Reloading..." : "Reload latest & keep my draft"}</span>
                </button>
              )}
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => void handleDiscardAndReload()}
                disabled={reloading}
              >
                Discard draft &amp; load latest
              </button>
            </div>
          </div>
        )}

        {submitError && (
          <div className="inline-banner inline-banner--error" role="alert">
            <AlertIcon size={18} />
            <span>{submitError}</span>
          </div>
        )}

        <div className="field">
          <label htmlFor={`${formId}-title`} className="field-label">
            Trip name
          </label>
          {canEdit ? (
            <input
              id={`${formId}-title`}
              type="text"
              className="input"
              value={draft.title}
              onChange={(event) => setDraft((prev) => ({ ...prev, title: event.target.value }))}
              placeholder="e.g. Warsaw 2026"
              maxLength={200}
              required
              aria-invalid={Boolean(errorFor("title"))}
              aria-describedby={errorFor("title") ? `${formId}-title-err` : undefined}
            />
          ) : (
            <div className="details-readonly-field">{trip.title}</div>
          )}
          {errorFor("title") && (
            <p id={`${formId}-title-err`} className="field-error" role="alert">
              {errorFor("title")}
            </p>
          )}
        </div>

        <div className="field">
          <span id={`${formId}-dest-label`} className="field-label">
            Destination
          </span>
          {destination ? (
            <div
              className="details-destination-field"
              role="group"
              aria-labelledby={`${formId}-dest-label`}
            >
              <MapPinIcon size={17} className="details-field-icon" />
              <div className="details-destination-value">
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
                    <span className="details-destination-sub">{destination.address}</span>
                  )}
              </div>
              {canEdit && (
                <button
                  type="button"
                  className="details-field-clear"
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
            <div className="details-readonly-field details-readonly-field--muted">
              <MapPinIcon size={16} className="details-field-icon" />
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
            <div className="details-destination-meta">
              <Attribution labels={destination.metadata?.attribution} />
              {canEdit && zone && isValidIanaTimeZone(zone) && zone !== draft.homeTimeZone && (
                <button
                  type="button"
                  className="btn-link"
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
              <p key={field} className="field-error" role="alert">
                {message}
              </p>
            ))}
        </div>

        <div className="field-grid-2">
          <div className="field">
            <label htmlFor={`${formId}-start`} className="field-label">
              Start date
            </label>
            {canEdit ? (
              <MomentField
                id={`${formId}-start`}
                type="date"
                value={draft.startDate}
                onChange={(value) => setDraft((prev) => ({ ...prev, startDate: value }))}
                aria-invalid={Boolean(errorFor("startDate"))}
              />
            ) : (
              <div className="details-readonly-field tabular">
                <CalendarIcon size={16} className="details-field-icon" />
                <span>{trip.startDate ? formatLocalDateLong(trip.startDate) : "Not set"}</span>
              </div>
            )}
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
            {canEdit ? (
              <MomentField
                id={`${formId}-end`}
                type="date"
                value={draft.endDate}
                min={draft.startDate || undefined}
                onChange={(value) => setDraft((prev) => ({ ...prev, endDate: value }))}
                aria-invalid={Boolean(errorFor("endDate"))}
              />
            ) : (
              <div className="details-readonly-field tabular">
                <CalendarIcon size={16} className="details-field-icon" />
                <span>{trip.endDate ? formatLocalDateLong(trip.endDate) : "Not set"}</span>
              </div>
            )}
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

        {canEdit &&
          dateChangeAnalysis.hasDateChange &&
          (canShiftFlexible ||
            affectedOutsideStops.length > 0 ||
            fixedShiftAnalysis.warningLines.length > 0) && (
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
                  {dateChangeAnalysis.fixedStops.length > 0 && (
                    <p className="field-hint">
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
                <p className="field-hint">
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

        <div className="field">
          <div className="field-label-row">
            <label htmlFor={`${formId}-tz`} className="field-label">
              Home time zone
            </label>
            {canEdit && draft.homeTimeZone !== browserTimeZone && (
              <button
                type="button"
                className="btn-link"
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
            <div className="details-readonly-field" title={trip.homeTimeZone ?? undefined}>
              <GlobeIcon size={16} className="details-field-icon" />
              <span>
                {trip.homeTimeZone
                  ? `${formatTimeZoneFriendly(trip.homeTimeZone)} (${trip.homeTimeZone})`
                  : "Not set"}
              </span>
            </div>
          )}
          {errorFor("homeTimeZone") && (
            <p id={`${formId}-tz-err`} className="field-error" role="alert">
              {errorFor("homeTimeZone")}
            </p>
          )}
        </div>

        <div className="field">
          <label htmlFor={`${formId}-description`} className="field-label">
            Notes &amp; description
          </label>
          {canEdit ? (
            <textarea
              id={`${formId}-description`}
              className="textarea"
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
            <div className="details-readonly-field details-readonly-field--multiline">
              {trip.description ? (
                <p className="details-notes-text">{trip.description}</p>
              ) : (
                <span className="muted-copy">No trip notes yet.</span>
              )}
            </div>
          )}
          {errorFor("description") && (
            <p className="field-error" role="alert">
              {errorFor("description")}
            </p>
          )}
        </div>

        {showActions && (
          <div className="details-form-actions">
            <button
              type="button"
              className="btn btn-secondary btn-compact"
              onClick={handleCancel}
              disabled={saving}
            >
              Cancel
            </button>
            <button
              type="submit"
              className="btn btn-primary btn-compact"
              disabled={saving || !online || (Boolean(conflict) && !conflict?.reloadedTrip)}
            >
              {saveButtonLabel}
            </button>
          </div>
        )}
      </form>

      {(usableStyle || mapsConfig?.capabilities.routing) && (
        <details className="map-privacy details-map-privacy">
          <summary>Map privacy, routing &amp; basemap</summary>
          <p>
            Basemap requests share your IP address and visible map area with the tile host.
            Searches share your query or area with the configured provider. Automatic travel
            estimates share only stop coordinates (never titles, notes, or bookings) with the
            routing provider.
          </p>
          <div className="map-action-row">
            {usableStyle && (
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={onToggleBasemap}
              >
                {basemap ? "Hide basemap" : "Show basemap"}
              </button>
            )}
            {mapsConfig?.capabilities.routing && onToggleAutoTravel && (
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                aria-pressed={Boolean(autoTravelEnabled)}
                onClick={onToggleAutoTravel}
              >
                {autoTravelEnabled
                  ? "Disable automatic travel times"
                  : "Enable automatic travel times"}
              </button>
            )}
          </div>
        </details>
      )}

      {isOwner && (
        <div className="details-danger-zone">
          <button
            type="button"
            className="details-delete-btn"
            onClick={onDeleteTrip}
          >
            <TrashIcon size={16} />
            <span>Delete trip</span>
          </button>
        </div>
      )}
    </div>
  );
}
