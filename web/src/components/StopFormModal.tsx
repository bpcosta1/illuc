import { useEffect, useId, useMemo, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../api/client";
import {
  STOP_CATEGORIES,
  STOP_CATEGORY_LABELS,
  type FieldError,
  type ItineraryStop,
  type MapsConfig,
  type PinnedLocation,
  type StopCategory,
  type Trip,
  type TripSnapshot,
} from "../api/types";
import { useAuth } from "../lib/auth";
import {
  addDaysToIsoDate,
  formatLocalDatePill,
  formatStopSchedule,
  getTodayIsoDate,
} from "../lib/dates";
import {
  clearDraftBackup,
  createEmptyBookingDraft,
  createEmptyStopDraft,
  loadDraftBackup,
  locationToDraft,
  parseStopDraft,
  saveDraftBackup,
  stopToDraft,
  type BookingDraft,
  type LocationDraft,
  type StopDraft,
} from "../lib/drafts";
import {
  AlertIcon,
  ArrowRightIcon,
  CategoryIcon,
  ClockIcon,
  GlobeIcon,
  MapPinIcon,
  PlusIcon,
  RefreshIcon,
  TicketIcon,
  TrashIcon,
} from "./Icons";
import { isValidIanaTimeZone } from "../lib/dates";
import { coordinates, type Coordinates } from "../lib/maps";
import { Attribution } from "./maps/Attribution";
import { LocationSearch } from "./maps/LocationSearch";
import { Modal } from "./Modal";
import { TimeZoneCombobox } from "./TimeZoneCombobox";

interface StopFormModalProps {
  mode: "create" | "edit";
  trip: Trip;
  availableDays: string[];
  defaultDayDate: string;
  defaultCategory?: StopCategory;
  initialStop?: ItineraryStop;
  initialLocation?: PinnedLocation;
  revealCoordinates?: boolean;
  mapsConfig?: MapsConfig;
  searchBias?: Coordinates | null;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot, savedStop: ItineraryStop) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

interface StopConflictState {
  expectedRevision: number | null;
  currentRevision: number | null;
  reloadedSnapshot: TripSnapshot | null;
  serverStop: ItineraryStop | null;
  deletedOnServer: boolean;
}

export function StopFormModal({
  mode,
  trip,
  availableDays,
  defaultDayDate,
  defaultCategory,
  initialStop,
  initialLocation,
  revealCoordinates,
  mapsConfig,
  searchBias,
  onClose,
  onSaved,
  onReloadLatest,
}: StopFormModalProps) {
  const { api } = useAuth();
  const formId = useId();
  const backupKey =
    mode === "edit" && initialStop
      ? `illuc.draft.stop.${trip.id}.${initialStop.id}`
      : `illuc.draft.stop.${trip.id}.new`;

  const [draft, setDraft] = useState<StopDraft>(() => {
    const restored = loadDraftBackup<StopDraft>(backupKey);
    const base = restored ?? (mode === "edit" && initialStop
      ? stopToDraft(initialStop, trip.homeTimeZone ?? "")
      : createEmptyStopDraft(defaultDayDate || trip.startDate || getTodayIsoDate(), trip.homeTimeZone ?? ""));
    const withCategory = mode === "create" && !restored && defaultCategory
      ? { ...base, category: defaultCategory }
      : base;
    if (!initialLocation) return withCategory;
    return {
      ...withCategory,
      title: withCategory.title || initialLocation.name,
      dayDate: mode === "create" ? defaultDayDate : withCategory.dayDate,
      location: locationToDraft(initialLocation),
    };
  });

  const [baseRevision, setBaseRevision] = useState<number>(trip.revision);
  const [showCoordinates, setShowCoordinates] = useState<boolean>(() =>
    Boolean(
      revealCoordinates || initialLocation || initialStop?.location?.latitude != null ||
        initialStop?.location?.longitude != null ||
        initialStop?.arrivalLocation?.latitude != null ||
        initialStop?.arrivalLocation?.longitude != null,
    ),
  );
  const [showArrivalLocation, setShowArrivalLocation] = useState<boolean>(() =>
    Boolean(
      initialStop?.arrivalLocation ||
        initialStop?.category === "flight" ||
        initialStop?.category === "transit" ||
        defaultCategory === "flight" ||
        defaultCategory === "transit",
    ),
  );

  const [fieldErrors, setFieldErrors] = useState<FieldError[]>([]);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [conflict, setConflict] = useState<StopConflictState | null>(null);
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);

  useEffect(() => {
    saveDraftBackup(backupKey, draft);
  }, [backupKey, draft]);

  const errorFor = (field: string): string | undefined =>
    fieldErrors.find((item) => item.field === field)?.message;

  const schedulePreview = useMemo(() => {
    const startMoment =
      draft.start.enabled && draft.start.date && draft.start.time
        ? {
            date: draft.start.date,
            time: draft.start.time,
            timeZone: draft.start.timeZone.trim() || null,
          }
        : null;
    const endMoment =
      draft.end.enabled && draft.end.date && draft.end.time
        ? {
            date: draft.end.date,
            time: draft.end.time,
            timeZone: draft.end.timeZone.trim() || null,
          }
        : null;
    if (!startMoment && !endMoment) return null;
    return formatStopSchedule(draft.dayDate, startMoment, endMoment);
  }, [draft.dayDate, draft.start, draft.end]);

  const handleCancel = () => {
    clearDraftBackup(backupKey);
    onClose();
  };

  const updateLocation = (
    key: "location" | "arrivalLocation",
    patch: Partial<LocationDraft>,
  ) => {
    setDraft((prev) => ({
      ...prev,
      [key]: {
        ...prev[key],
        ...(patch.latitude !== undefined || patch.longitude !== undefined ? { metadata: undefined } : {}),
        ...patch,
      },
    }));
  };

  const pickLocation = (key: "location" | "arrivalLocation", location: PinnedLocation) => {
    updateLocation(key, locationToDraft(location));
    setShowCoordinates(true);
  };

  const suggestZone = (key: "location" | "arrivalLocation", moment: "start" | "end") => {
    const zone = draft[key].metadata?.timeZone;
    return (
      <>
        <Attribution labels={draft[key].metadata?.attribution} />
        {zone && isValidIanaTimeZone(zone) && (
          <div className="map-zone-suggestion">
            <span>Suggested time zone · {zone}</span>
            {draft[moment].enabled && draft[moment].timeZone !== zone && (
              <button type="button" className="btn-link" onClick={() => setDraft((prev) => ({
                ...prev, [moment]: { ...prev[moment], timeZone: zone },
              }))}>Use time zone for {moment === "start" ? "start" : "end"}</button>
            )}
          </div>
        )}
      </>
    );
  };

  const updateBooking = (clientKey: string, patch: Partial<BookingDraft>) => {
    setDraft((prev) => ({
      ...prev,
      bookings: prev.bookings.map((item) =>
        item.clientKey === clientKey ? { ...item, ...patch } : item,
      ),
    }));
  };

  const removeBooking = (clientKey: string) => {
    setDraft((prev) => ({
      ...prev,
      bookings: prev.bookings.filter((item) => item.clientKey !== clientKey),
    }));
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setSubmitError(null);

    const parsed = parseStopDraft(draft);
    if (parsed.errors.length > 0) {
      setFieldErrors(parsed.errors);
      return;
    }
    setFieldErrors([]);
    setSaving(true);

    try {
      const shouldCreate = mode === "create" || Boolean(conflict?.deletedOnServer);
      const response = shouldCreate
        ? await api.createStop(trip.id, parsed.createPayload(baseRevision))
        : await api.updateStop(trip.id, initialStop!.id, parsed.updatePayload(baseRevision));

      clearDraftBackup(backupKey);
      onSaved(response.snapshot, response.stop);
    } catch (error) {
      if (isStaleRevisionError(error)) {
        setConflict({
          expectedRevision: error.expectedRevision ?? baseRevision,
          currentRevision: error.currentRevision,
          reloadedSnapshot: null,
          serverStop: null,
          deletedOnServer: false,
        });
      } else if (isApiError(error)) {
        if (error.fields.length > 0) {
          setFieldErrors(error.fields);
        }
        setSubmitError(error.message);
      } else {
        setSubmitError("Could not save this stop. Your draft is still here - try again.");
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
      if (!fresh) return;

      const matchingStop =
        mode === "edit" && initialStop
          ? fresh.days.flatMap((d) => d.stops).find((s) => s.id === initialStop.id) ?? null
          : null;

      setBaseRevision(fresh.trip.revision);
      setConflict((prev) =>
        prev
          ? {
              ...prev,
              currentRevision: fresh.trip.revision,
              reloadedSnapshot: fresh,
              serverStop: matchingStop,
              deletedOnServer: mode === "edit" && Boolean(initialStop) && !matchingStop,
            }
          : null,
      );
    } catch (error) {
      setSubmitError(
        isApiError(error) ? error.message : "Could not reload the latest trip itinerary.",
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
      if (!fresh) return;

      if (mode === "edit" && initialStop) {
        const matchingStop =
          fresh.days.flatMap((d) => d.stops).find((s) => s.id === initialStop.id) ?? null;
        if (!matchingStop) {
          clearDraftBackup(backupKey);
          onClose();
          return;
        }
        setDraft(stopToDraft(matchingStop, fresh.trip.homeTimeZone ?? ""));
      }
      setBaseRevision(fresh.trip.revision);
      setConflict(null);
      setFieldErrors([]);
    } catch (error) {
      setSubmitError(
        isApiError(error) ? error.message : "Could not reload the latest trip itinerary.",
      );
    } finally {
      setReloading(false);
    }
  };

  const submitLabel = saving
    ? "Saving..."
    : conflict?.reloadedSnapshot
      ? conflict.deletedOnServer
        ? `Recreate stop on rev ${baseRevision}`
        : `Save my draft to rev ${baseRevision}`
      : mode === "create"
        ? "Add stop"
        : "Save stop";

  return (
    <Modal
      title={mode === "create" ? "Add stop" : "Edit stop"}
      subtitle={trip.title}
      onClose={handleCancel}
      size="wide"
      footer={
        <div className="dialog-actions">
          <button type="button" className="btn btn-secondary" onClick={handleCancel} disabled={saving}>
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className="btn btn-primary"
            disabled={saving || (Boolean(conflict) && !conflict?.reloadedSnapshot)}
          >
            {submitLabel}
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
                <h3 className="conflict-card-title">Itinerary changed on another device</h3>
                <p className="conflict-card-copy">
                  {conflict.reloadedSnapshot
                    ? conflict.deletedOnServer
                      ? `Loaded rev ${conflict.reloadedSnapshot.trip.revision}. This stop was removed on another device, so saving will add your draft back as a new stop.`
                      : `Loaded rev ${conflict.reloadedSnapshot.trip.revision}. Your draft is safe below - save it to the latest revision, or discard it.`
                    : `Your edit targeted rev ${conflict.expectedRevision ?? baseRevision}${
                        conflict.currentRevision
                          ? `, while the server is now at rev ${conflict.currentRevision}`
                          : ""
                      }. Your stop draft is untouched.`}
                </p>
              </div>
            </div>

            {conflict.serverStop && (
              <div className="conflict-server-summary">
                <p className="conflict-summary-label">Latest saved stop on server</p>
                <p className="conflict-summary-value">
                  <strong>{conflict.serverStop.title}</strong> · Day {conflict.serverStop.dayDate}
                  {conflict.serverStop.location ? ` · ${conflict.serverStop.location.name}` : ""}
                </p>
                {conflict.serverStop.notes && (
                  <p className="conflict-summary-note">{conflict.serverStop.notes}</p>
                )}
              </div>
            )}

            <div className="conflict-card-actions">
              {!conflict.reloadedSnapshot && (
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
              <button
                type="button"
                className="btn btn-secondary"
                onClick={() => void handleDiscardAndReload()}
                disabled={reloading}
              >
                Discard draft & load latest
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

        {/* Category & basics */}
        <fieldset className="form-section">
          <legend className="form-section-title">Category</legend>
          <div className="category-grid" role="radiogroup" aria-label="Stop category">
            {STOP_CATEGORIES.map((category) => {
              const selected = draft.category === category;
              return (
                <button
                  key={category}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  className={`category-pill ${selected ? "category-pill--selected" : ""}`}
                  onClick={() => {
                    setDraft((prev) => ({ ...prev, category }));
                    if (category === "flight" || category === "transit") {
                      setShowArrivalLocation(true);
                    }
                  }}
                >
                  <CategoryIcon category={category} size={18} />
                  <span>{STOP_CATEGORY_LABELS[category]}</span>
                </button>
              );
            })}
          </div>
        </fieldset>

        <div className="field-grid-main-date">
          <div className="field">
            <label htmlFor={`${formId}-title`} className="field-label">
              Stop title <span className="required-mark">*</span>
            </label>
            <input
              id={`${formId}-title`}
              type="text"
              className="input"
              value={draft.title}
              onChange={(e) => setDraft((prev) => ({ ...prev, title: e.target.value }))}
              placeholder={
                draft.category === "flight"
                  ? "e.g. TP 1042 Lisbon to Tokyo"
                  : draft.category === "lodging"
                    ? "e.g. Check in at Hotel Koe"
                    : "e.g. Morning walk in Alfama"
              }
              maxLength={200}
              required
              aria-invalid={Boolean(errorFor("title"))}
            />
            {errorFor("title") && (
              <p className="field-error" role="alert">
                {errorFor("title")}
              </p>
            )}
          </div>

          <div className="field">
            <label htmlFor={`${formId}-dayDate`} className="field-label">
              Itinerary day <span className="required-mark">*</span>
            </label>
            <input
              id={`${formId}-dayDate`}
              type="date"
              className="input tabular"
              value={draft.dayDate}
              onChange={(e) => {
                const nextDay = e.target.value;
                setDraft((prev) => ({
                  ...prev,
                  dayDate: nextDay,
                  start: prev.start.enabled ? prev.start : { ...prev.start, date: nextDay },
                  end: prev.end.enabled ? prev.end : { ...prev.end, date: nextDay },
                }));
              }}
              required
              aria-invalid={Boolean(errorFor("dayDate"))}
            />
            {errorFor("dayDate") && (
              <p className="field-error" role="alert">
                {errorFor("dayDate")}
              </p>
            )}
          </div>
        </div>

        {availableDays.length > 1 && availableDays.length <= 14 && (
          <div className="quick-days" aria-label="Quick trip day selection">
            {availableDays.map((day, idx) => {
              const pill = formatLocalDatePill(day);
              const active = draft.dayDate === day;
              return (
                <button
                  key={day}
                  type="button"
                  className={`pill-btn ${active ? "pill-btn--selected" : ""}`}
                  onClick={() =>
                    setDraft((prev) => ({
                      ...prev,
                      dayDate: day,
                      start: prev.start.enabled ? prev.start : { ...prev.start, date: day },
                      end: prev.end.enabled ? prev.end : { ...prev.end, date: day },
                    }))
                  }
                >
                  <span className="tabular">
                    Day {idx + 1} · {pill.monthDay}
                  </span>
                </button>
              );
            })}
          </div>
        )}

        {/* Local times and time zones */}
        <fieldset className="form-section">
          <legend className="form-section-title">
            <ClockIcon size={17} />
            <span>Local times & time zones</span>
          </legend>

          {schedulePreview && (schedulePreview.startText || schedulePreview.endText) && (
            <div className="schedule-preview tabular">
              <span>{schedulePreview.startText ?? "No start"}</span>
              {schedulePreview.endText && (
                <>
                  <span className="schedule-arrow" aria-hidden="true">
                    <ArrowRightIcon size={15} />
                  </span>
                  <span>{schedulePreview.endText}</span>
                </>
              )}
              {schedulePreview.dayOffsetBadge && (
                <span className="pill pill--sunset">{schedulePreview.dayOffsetBadge}</span>
              )}
              {schedulePreview.durationText && (
                <span className="pill">{schedulePreview.durationText}</span>
              )}
            </div>
          )}

          <div className="moment-box">
            <label className="checkbox-row">
              <input
                type="checkbox"
                checked={draft.start.enabled}
                onChange={(e) => {
                  const enabled = e.target.checked;
                  setDraft((prev) => ({
                    ...prev,
                    start: {
                      ...prev.start,
                      enabled,
                      date: prev.start.date || prev.dayDate,
                      timeZone: prev.start.timeZone || trip.homeTimeZone || "",
                    },
                  }));
                }}
              />
              <span>
                {draft.category === "flight" || draft.category === "transit"
                  ? "Include departure time"
                  : "Include start time"}
              </span>
            </label>

            {draft.start.enabled && (
              <div className="moment-fields">
                <div className="field-grid-2">
                  <div className="field">
                    <label htmlFor={`${formId}-start-date`} className="field-label">
                      Local date
                    </label>
                    <input
                      id={`${formId}-start-date`}
                      type="date"
                      className="input tabular"
                      value={draft.start.date}
                      onChange={(e) =>
                        setDraft((prev) => ({
                          ...prev,
                          start: { ...prev.start, date: e.target.value },
                        }))
                      }
                    />
                    {errorFor("start.date") && (
                      <p className="field-error" role="alert">
                        {errorFor("start.date")}
                      </p>
                    )}
                  </div>

                  <div className="field">
                    <label htmlFor={`${formId}-start-time`} className="field-label">
                      Local time
                    </label>
                    <input
                      id={`${formId}-start-time`}
                      type="time"
                      className="input tabular"
                      value={draft.start.time}
                      onChange={(e) =>
                        setDraft((prev) => ({
                          ...prev,
                          start: { ...prev.start, time: e.target.value },
                        }))
                      }
                    />
                    {errorFor("start.time") && (
                      <p className="field-error" role="alert">
                        {errorFor("start.time")}
                      </p>
                    )}
                  </div>
                </div>

                <div className="field">
                  <div className="field-label-row">
                    <label htmlFor={`${formId}-start-tz`} className="field-label">
                      Time zone
                    </label>
                    {trip.homeTimeZone && draft.start.timeZone !== trip.homeTimeZone && (
                      <button
                        type="button"
                        className="btn-link"
                        onClick={() =>
                          setDraft((prev) => ({
                            ...prev,
                            start: { ...prev.start, timeZone: trip.homeTimeZone ?? "" },
                          }))
                        }
                      >
                        <GlobeIcon size={14} />
                        <span>Use trip zone</span>
                      </button>
                    )}
                  </div>
                  <TimeZoneCombobox
                    id={`${formId}-start-tz`}
                    value={draft.start.timeZone}
                    onChange={(nextZone) =>
                      setDraft((prev) => ({
                        ...prev,
                        start: { ...prev.start, timeZone: nextZone },
                      }))
                    }
                    referenceDate={draft.start.date || draft.dayDate}
                    placeholder="Search departure city or country..."
                    ariaInvalid={Boolean(errorFor("start.timeZone"))}
                  />
                  {errorFor("start.timeZone") && (
                    <p className="field-error" role="alert">
                      {errorFor("start.timeZone")}
                    </p>
                  )}
                </div>
              </div>
            )}
          </div>

          <div className="moment-box">
            <div className="moment-box-top">
              <label className="checkbox-row">
                <input
                  type="checkbox"
                  checked={draft.end.enabled}
                  onChange={(e) => {
                    const enabled = e.target.checked;
                    setDraft((prev) => ({
                      ...prev,
                      end: {
                        ...prev.end,
                        enabled,
                        date: prev.end.date || prev.start.date || prev.dayDate,
                        timeZone:
                          prev.end.timeZone || prev.start.timeZone || trip.homeTimeZone || "",
                      },
                    }));
                  }}
                />
                <span>
                  {draft.category === "flight" || draft.category === "transit"
                    ? "Include arrival time"
                    : "Include end time"}
                </span>
              </label>

              {draft.end.enabled && draft.start.enabled && draft.start.date && (
                <button
                  type="button"
                  className="btn-link"
                  onClick={() => {
                    const nextDay = addDaysToIsoDate(draft.start.date, 1);
                    if (nextDay) {
                      setDraft((prev) => ({
                        ...prev,
                        end: { ...prev.end, date: nextDay },
                      }));
                    }
                  }}
                >
                  Set arrival +1 day
                </button>
              )}
            </div>

            {draft.end.enabled && (
              <div className="moment-fields">
                <div className="field-grid-2">
                  <div className="field">
                    <label htmlFor={`${formId}-end-date`} className="field-label">
                      Local date
                    </label>
                    <input
                      id={`${formId}-end-date`}
                      type="date"
                      className="input tabular"
                      value={draft.end.date}
                      onChange={(e) =>
                        setDraft((prev) => ({
                          ...prev,
                          end: { ...prev.end, date: e.target.value },
                        }))
                      }
                    />
                    {errorFor("end.date") && (
                      <p className="field-error" role="alert">
                        {errorFor("end.date")}
                      </p>
                    )}
                  </div>

                  <div className="field">
                    <label htmlFor={`${formId}-end-time`} className="field-label">
                      Local time
                    </label>
                    <input
                      id={`${formId}-end-time`}
                      type="time"
                      className="input tabular"
                      value={draft.end.time}
                      onChange={(e) =>
                        setDraft((prev) => ({
                          ...prev,
                          end: { ...prev.end, time: e.target.value },
                        }))
                      }
                    />
                    {errorFor("end.time") && (
                      <p className="field-error" role="alert">
                        {errorFor("end.time")}
                      </p>
                    )}
                  </div>
                </div>

                <div className="field">
                  <div className="field-label-row">
                    <label htmlFor={`${formId}-end-tz`} className="field-label">
                      Time zone
                    </label>
                    {draft.start.enabled &&
                      draft.start.timeZone &&
                      draft.end.timeZone !== draft.start.timeZone && (
                        <button
                          type="button"
                          className="btn-link"
                          onClick={() =>
                            setDraft((prev) => ({
                              ...prev,
                              end: { ...prev.end, timeZone: prev.start.timeZone },
                            }))
                          }
                        >
                          <GlobeIcon size={14} />
                          <span>Same as departure</span>
                        </button>
                      )}
                  </div>
                  <TimeZoneCombobox
                    id={`${formId}-end-tz`}
                    value={draft.end.timeZone}
                    onChange={(nextZone) =>
                      setDraft((prev) => ({
                        ...prev,
                        end: { ...prev.end, timeZone: nextZone },
                      }))
                    }
                    referenceDate={draft.end.date || draft.dayDate}
                    placeholder="Search arrival city or country..."
                    ariaInvalid={Boolean(errorFor("end.timeZone"))}
                  />
                  {errorFor("end.timeZone") && (
                    <p className="field-error" role="alert">
                      {errorFor("end.timeZone")}
                    </p>
                  )}
                </div>
              </div>
            )}

            {errorFor("end") && (
              <p className="field-error" role="alert">
                {errorFor("end")}
              </p>
            )}
          </div>
        </fieldset>

        {/* Locations */}
        <fieldset className="form-section">
          <div className="form-section-header">
            <legend className="form-section-title">
              <MapPinIcon size={17} />
              <span>
                {draft.category === "flight" || draft.category === "transit"
                  ? "Departure & arrival places"
                  : "Place & address"}
              </span>
            </legend>
            <div className="form-section-toggles">
              <button
                type="button"
                className="btn-link"
                onClick={() => setShowArrivalLocation((v) => !v)}
              >
                {showArrivalLocation ? "Hide arrival place" : "+ Arrival place"}
              </button>
              <button
                type="button"
                className="btn-link"
                onClick={() => setShowCoordinates((v) => !v)}
              >
                {showCoordinates ? "Hide coordinates" : "+ Coordinates"}
              </button>
            </div>
          </div>

          <LocationSearch api={api} capabilities={mapsConfig?.capabilities}
            bias={coordinates(initialStop?.location) ?? searchBias} label="Find a stop location"
            onSelect={(location) => pickLocation("location", location)} />
          {suggestZone("location", "start")}
          <div className="field-grid-2">
            <div className="field">
              <label htmlFor={`${formId}-loc-name`} className="field-label">
                {showArrivalLocation ? "Departure place name" : "Place name"}
              </label>
              <input
                id={`${formId}-loc-name`}
                type="text"
                className="input"
                value={draft.location.name}
                onChange={(e) => updateLocation("location", { name: e.target.value })}
                placeholder="e.g. Lisbon Airport (LIS)"
                maxLength={200}
              />
              {errorFor("location.name") && (
                <p className="field-error" role="alert">
                  {errorFor("location.name")}
                </p>
              )}
            </div>

            <div className="field">
              <label htmlFor={`${formId}-loc-addr`} className="field-label">
                Address
              </label>
              <input
                id={`${formId}-loc-addr`}
                type="text"
                className="input"
                value={draft.location.address}
                onChange={(e) => updateLocation("location", { address: e.target.value })}
                placeholder="Street, terminal, or city"
                maxLength={500}
              />
            </div>
          </div>

          {showCoordinates && (
            <div className="field-grid-2">
              <div className="field">
                <label htmlFor={`${formId}-loc-lat`} className="field-label">
                  Latitude
                </label>
                <input
                  id={`${formId}-loc-lat`}
                  type="text"
                  inputMode="decimal"
                  className="input tabular"
                  value={draft.location.latitude}
                  onChange={(e) => updateLocation("location", { latitude: e.target.value })}
                  placeholder="38.7756"
                />
                {errorFor("location.latitude") && (
                  <p className="field-error" role="alert">
                    {errorFor("location.latitude")}
                  </p>
                )}
              </div>
              <div className="field">
                <label htmlFor={`${formId}-loc-lng`} className="field-label">
                  Longitude
                </label>
                <input
                  id={`${formId}-loc-lng`}
                  type="text"
                  inputMode="decimal"
                  className="input tabular"
                  value={draft.location.longitude}
                  onChange={(e) => updateLocation("location", { longitude: e.target.value })}
                  placeholder="-9.1354"
                />
                {errorFor("location.longitude") && (
                  <p className="field-error" role="alert">
                    {errorFor("location.longitude")}
                  </p>
                )}
              </div>
            </div>
          )}
          {errorFor("location") && (
            <p className="field-error" role="alert">
              {errorFor("location")}
            </p>
          )}

          {showArrivalLocation && (
            <div className="sub-panel">
              <p className="sub-panel-title">Arrival place</p>
              <LocationSearch api={api} capabilities={mapsConfig?.capabilities}
                bias={coordinates(initialStop?.arrivalLocation) ?? searchBias} label="Find an arrival location"
                onSelect={(location) => pickLocation("arrivalLocation", location)} />
              {suggestZone("arrivalLocation", "end")}
              <div className="field-grid-2">
                <div className="field">
                  <label htmlFor={`${formId}-arr-name`} className="field-label">
                    Arrival place name
                  </label>
                  <input
                    id={`${formId}-arr-name`}
                    type="text"
                    className="input"
                    value={draft.arrivalLocation.name}
                    onChange={(e) => updateLocation("arrivalLocation", { name: e.target.value })}
                    placeholder="e.g. Haneda Airport (HND)"
                    maxLength={200}
                  />
                  {errorFor("arrivalLocation.name") && (
                    <p className="field-error" role="alert">
                      {errorFor("arrivalLocation.name")}
                    </p>
                  )}
                </div>

                <div className="field">
                  <label htmlFor={`${formId}-arr-addr`} className="field-label">
                    Arrival address
                  </label>
                  <input
                    id={`${formId}-arr-addr`}
                    type="text"
                    className="input"
                    value={draft.arrivalLocation.address}
                    onChange={(e) => updateLocation("arrivalLocation", { address: e.target.value })}
                    placeholder="Terminal, station, or street"
                    maxLength={500}
                  />
                </div>
              </div>

              {showCoordinates && (
                <div className="field-grid-2">
                  <div className="field">
                    <label htmlFor={`${formId}-arr-lat`} className="field-label">
                      Arrival latitude
                    </label>
                    <input
                      id={`${formId}-arr-lat`}
                      type="text"
                      inputMode="decimal"
                      className="input tabular"
                      value={draft.arrivalLocation.latitude}
                      onChange={(e) =>
                        updateLocation("arrivalLocation", { latitude: e.target.value })
                      }
                      placeholder="35.5494"
                    />
                  </div>
                  <div className="field">
                    <label htmlFor={`${formId}-arr-lng`} className="field-label">
                      Arrival longitude
                    </label>
                    <input
                      id={`${formId}-arr-lng`}
                      type="text"
                      inputMode="decimal"
                      className="input tabular"
                      value={draft.arrivalLocation.longitude}
                      onChange={(e) =>
                        updateLocation("arrivalLocation", { longitude: e.target.value })
                      }
                      placeholder="139.7798"
                    />
                  </div>
                </div>
              )}
              {errorFor("arrivalLocation") && (
                <p className="field-error" role="alert">
                  {errorFor("arrivalLocation")}
                </p>
              )}
            </div>
          )}
        </fieldset>

        {/* Notes */}
        <div className="field">
          <label htmlFor={`${formId}-notes`} className="field-label">
            Notes
          </label>
          <textarea
            id={`${formId}-notes`}
            className="textarea"
            rows={3}
            value={draft.notes}
            onChange={(e) => setDraft((prev) => ({ ...prev, notes: e.target.value }))}
            placeholder="Gate instructions, door codes, luggage notes, or recommendations..."
            maxLength={10000}
          />
          {errorFor("notes") && (
            <p className="field-error" role="alert">
              {errorFor("notes")}
            </p>
          )}
        </div>

        {/* Bookings */}
        <fieldset className="form-section">
          <div className="form-section-header">
            <legend className="form-section-title">
              <TicketIcon size={17} />
              <span>Booking references</span>
            </legend>
            <button
              type="button"
              className="btn btn-secondary btn-compact"
              onClick={() =>
                setDraft((prev) => ({
                  ...prev,
                  bookings: [...prev.bookings, createEmptyBookingDraft()],
                }))
              }
            >
              <PlusIcon size={16} />
              <span>Add booking</span>
            </button>
          </div>

          {draft.bookings.length === 0 ? (
            <p className="field-hint">
              Add confirmation codes, airline locators, hotel reservations, or ticket links.
            </p>
          ) : (
            <div className="booking-draft-list">
              {draft.bookings.map((booking, index) => (
                <div key={booking.clientKey} className="booking-draft-card">
                  <div className="booking-draft-header">
                    <span className="booking-draft-badge">Booking {index + 1}</span>
                    <button
                      type="button"
                      className="btn btn-ghost-danger btn-compact"
                      onClick={() => removeBooking(booking.clientKey)}
                      aria-label={`Remove booking ${index + 1}`}
                    >
                      <TrashIcon size={15} />
                      <span>Remove</span>
                    </button>
                  </div>

                  <div className="field-grid-2">
                    <div className="field">
                      <label htmlFor={`${formId}-bk-ref-${index}`} className="field-label">
                        Reference code <span className="required-mark">*</span>
                      </label>
                      <input
                        id={`${formId}-bk-ref-${index}`}
                        type="text"
                        className="input mono-input"
                        value={booking.referenceCode}
                        onChange={(e) =>
                          updateBooking(booking.clientKey, { referenceCode: e.target.value })
                        }
                        placeholder="e.g. ZX94KP"
                        maxLength={120}
                      />
                      {errorFor(`bookings[${index}].referenceCode`) && (
                        <p className="field-error" role="alert">
                          {errorFor(`bookings[${index}].referenceCode`)}
                        </p>
                      )}
                    </div>

                    <div className="field">
                      <label htmlFor={`${formId}-bk-prov-${index}`} className="field-label">
                        Provider
                      </label>
                      <input
                        id={`${formId}-bk-prov-${index}`}
                        type="text"
                        className="input"
                        value={booking.provider}
                        onChange={(e) =>
                          updateBooking(booking.clientKey, { provider: e.target.value })
                        }
                        placeholder="e.g. TAP Air Portugal"
                        maxLength={200}
                      />
                    </div>
                  </div>

                  <div className="field-grid-2">
                    <div className="field">
                      <label htmlFor={`${formId}-bk-url-${index}`} className="field-label">
                        Booking link
                      </label>
                      <input
                        id={`${formId}-bk-url-${index}`}
                        type="url"
                        className="input"
                        value={booking.url}
                        onChange={(e) => updateBooking(booking.clientKey, { url: e.target.value })}
                        placeholder="https://..."
                        maxLength={2048}
                      />
                      {errorFor(`bookings[${index}].url`) && (
                        <p className="field-error" role="alert">
                          {errorFor(`bookings[${index}].url`)}
                        </p>
                      )}
                    </div>

                    <div className="field">
                      <label htmlFor={`${formId}-bk-notes-${index}`} className="field-label">
                        Booking note
                      </label>
                      <input
                        id={`${formId}-bk-notes-${index}`}
                        type="text"
                        className="input"
                        value={booking.notes}
                        onChange={(e) =>
                          updateBooking(booking.clientKey, { notes: e.target.value })
                        }
                        placeholder="Seat 14A, free cancellation until Oct 1"
                        maxLength={2000}
                      />
                    </div>
                  </div>
                </div>
              ))}
            </div>
          )}
        </fieldset>
      </form>
    </Modal>
  );
}
