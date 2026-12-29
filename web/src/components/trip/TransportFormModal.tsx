import { useId, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../../api/client";
import {
  TRANSPORT_MODES,
  TRANSPORT_MODE_LABELS,
  type FieldError,
  type Location,
  type MapsConfig,
  type PinnedLocation,
  type SavedPlace,
  type TransportMode,
  type Trip,
  type TripBooking,
  type TripSnapshot,
  type TripTransport,
  type TripTransportSegment,
  type WriteTransportRequest,
} from "../../api/types";
import { useAuth } from "../../lib/auth";
import { getTodayIsoDate, isValidIanaTimeZone } from "../../lib/dates";
import type { Coordinates } from "../../lib/maps";
import type { ResolvedTripSearchScope } from "../../lib/searchScope";
import { ConfirmDialog } from "../ConfirmDialog";
import {
  AlertIcon,
  PlusIcon,
  RefreshIcon,
  TransportModeIcon,
  TrashIcon,
} from "../Icons";
import { LocationSearch } from "../maps/LocationSearch";
import { Modal } from "../Modal";
import { MomentField } from "../Pickers";
import { TimeZoneCombobox } from "../TimeZoneCombobox";
import {
  bookingCheckClass,
} from "./bookingCheckClasses";
import {
  btnClass,
  btnLinkClass,
  categoryGridClass,
  categoryPillClass,
  checkboxRowClass,
  conflictCardClass,
  conflictCardCopyClass,
  conflictCardHeaderClass,
  conflictCardTitleClass,
  dialogActionsClass,
  fieldClass,
  fieldErrorClass,
  fieldGrid2Class,
  fieldHintClass,
  fieldLabelClass,
  fieldLabelRowClass,
  formSectionClass,
  formStackClass,
  inlineBannerClass,
  inputClass,
  momentBoxClass,
  momentBoxTopClass,
  textareaClass,
} from "../uiClasses";

interface SegmentDraft {
  clientKey: string;
  id?: string;
  mode: TransportMode | "";
  customModeLabel: string;
  carrier: string;
  serviceNumber: string;
  departureDate: string;
  departureTime: string;
  departureTimeZone: string;
  arrivalDate: string;
  arrivalTime: string;
  arrivalTimeZone: string;
  departureLocation: Location | null;
  arrivalLocation: Location | null;
  notes: string;
}

export interface TransportFormModalProps {
  mode: "create" | "edit";
  trip: Trip;
  savedPlaces: SavedPlace[];
  tripBookings?: TripBooking[];
  defaultDate?: string;
  /** Defaults to true from itinerary/day, false when filed from Bookings. */
  defaultShowOnItinerary?: boolean;
  initialTransport?: TripTransport;
  mapsConfig?: MapsConfig;
  searchBias?: Coordinates | null;
  searchScope?: ResolvedTripSearchScope;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot, transport: TripTransport) => void;
  onDeleted?: (snapshot: TripSnapshot) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

let segCounter = 0;
function nextSegKey() {
  segCounter += 1;
  return `seg-draft-${segCounter}`;
}

function createBlankSegment(defaultDate: string, defaultZone: string): SegmentDraft {
  return {
    clientKey: nextSegKey(),
    mode: "",
    customModeLabel: "",
    carrier: "",
    serviceNumber: "",
    departureDate: defaultDate,
    departureTime: "",
    departureTimeZone: defaultZone,
    arrivalDate: defaultDate,
    arrivalTime: "",
    arrivalTimeZone: defaultZone,
    departureLocation: null,
    arrivalLocation: null,
    notes: "",
  };
}

function segmentToDraft(seg: TripTransportSegment): SegmentDraft {
  return {
    clientKey: seg.id || nextSegKey(),
    id: seg.id,
    mode: seg.mode ?? "",
    customModeLabel: seg.customModeLabel ?? "",
    carrier: seg.carrier ?? "",
    serviceNumber: seg.serviceNumber ?? "",
    departureDate: seg.departureDate ?? "",
    departureTime: seg.departureTime ?? "",
    departureTimeZone: seg.departureTimeZone ?? "",
    arrivalDate: seg.arrivalDate ?? "",
    arrivalTime: seg.arrivalTime ?? "",
    arrivalTimeZone: seg.arrivalTimeZone ?? "",
    departureLocation: seg.departureLocation ?? null,
    arrivalLocation: seg.arrivalLocation ?? null,
    notes: seg.notes ?? "",
  };
}

export function TransportFormModal({
  mode,
  trip,
  savedPlaces,
  tripBookings = [],
  defaultDate,
  defaultShowOnItinerary = true,
  initialTransport,
  mapsConfig,
  searchBias,
  searchScope,
  onClose,
  onSaved,
  onDeleted,
  onReloadLatest,
}: TransportFormModalProps) {
  const { api } = useAuth();
  const formId = useId();
  const fallbackDate = defaultDate ?? trip.startDate ?? getTodayIsoDate();
  const fallbackZone = trip.homeTimeZone ?? "";

  const [baseRevision, setBaseRevision] = useState(trip.revision);
  const [title, setTitle] = useState(initialTransport?.title ?? "");
  const [transportMode, setTransportMode] = useState<TransportMode>(
    initialTransport?.mode ?? "plane",
  );
  const [customModeLabel, setCustomModeLabel] = useState(initialTransport?.customModeLabel ?? "");
  const [showOnItinerary, setShowOnItinerary] = useState(
    initialTransport ? initialTransport.showOnItinerary : defaultShowOnItinerary,
  );
  const [notes, setNotes] = useState(initialTransport?.notes ?? "");
  const [segments, setSegments] = useState<SegmentDraft[]>(() => {
    if (initialTransport && initialTransport.segments.length > 0) {
      return [...initialTransport.segments]
        .sort((a, b) => a.position - b.position)
        .map(segmentToDraft);
    }
    return [createBlankSegment(fallbackDate, fallbackZone)];
  });

  const [initialLinkedBookingIds, setInitialLinkedBookingIds] = useState<Set<string>>(() => {
    if (mode !== "edit" || !initialTransport) return new Set();
    return new Set(
      tripBookings
        .filter((b) => (b.transportIds ?? []).includes(initialTransport.id))
        .map((b) => b.id),
    );
  });
  const [linkedBookingIds, setLinkedBookingIds] = useState<Set<string>>(
    () => new Set(initialLinkedBookingIds),
  );

  const [fieldErrors, setFieldErrors] = useState<FieldError[]>([]);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [conflictRev, setConflictRev] = useState<number | null>(null);
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);

  const errorFor = (field: string) => fieldErrors.find((e) => e.field === field)?.message;

  const updateSegment = (clientKey: string, patch: Partial<SegmentDraft>) => {
    setSegments((prev) =>
      prev.map((seg) => (seg.clientKey === clientKey ? { ...seg, ...patch } : seg)),
    );
  };

  const addSegment = () => {
    const last = segments[segments.length - 1];
    const nextDate = last?.arrivalDate || last?.departureDate || fallbackDate;
    const nextZone = last?.arrivalTimeZone || last?.departureTimeZone || fallbackZone;
    setSegments((prev) => [
      ...prev,
      {
        ...createBlankSegment(nextDate, nextZone),
        departureLocation: last?.arrivalLocation ?? null,
      },
    ]);
  };

  const removeSegment = (clientKey: string) => {
    setSegments((prev) => (prev.length <= 1 ? prev : prev.filter((s) => s.clientKey !== clientKey)));
  };

  const toggleBooking = (id: string) => {
    setLinkedBookingIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const handleReload = async () => {
    setReloading(true);
    setSubmitError(null);
    try {
      const fresh = await onReloadLatest();
      if (fresh) {
        setBaseRevision(fresh.trip.revision);
        if (mode === "edit" && initialTransport) {
          const latestLinks = new Set(
            (fresh.bookings ?? [])
              .filter((b) => (b.transportIds ?? []).includes(initialTransport.id))
              .map((b) => b.id),
          );
          setInitialLinkedBookingIds(latestLinks);
        }
        setConflictRev(null);
      }
    } catch (err) {
      setSubmitError(isApiError(err) ? err.message : "Could not reload the latest trip.");
    } finally {
      setReloading(false);
    }
  };

  const deriveTitle = () => {
    if (title.trim()) return title.trim();
    const first = segments[0];
    const last = segments[segments.length - 1];
    const from = first?.departureLocation?.name?.trim();
    const to = last?.arrivalLocation?.name?.trim();
    if (from && to) return `${from} -> ${to}`;
    if (from) return from;
    if (to) return to;
    return "";
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (saving || conflictRev !== null) return;
    setSubmitError(null);
    const errors: FieldError[] = [];

    const resolvedTitle = deriveTitle();
    if (!resolvedTitle) {
      errors.push({ field: "title", message: "Enter a journey title or endpoints." });
    }

    segments.forEach((seg, idx) => {
      if (seg.departureTime.trim() && !seg.departureDate.trim()) {
        errors.push({
          field: `segments[${idx}].departureTime`,
          message: "Set departure date when departure time is provided.",
        });
      }
      if (seg.arrivalTime.trim() && !seg.arrivalDate.trim()) {
        errors.push({
          field: `segments[${idx}].arrivalTime`,
          message: "Set arrival date when arrival time is provided.",
        });
      }
      if (seg.departureTimeZone.trim() && !isValidIanaTimeZone(seg.departureTimeZone.trim())) {
        errors.push({
          field: `segments[${idx}].departureTimeZone`,
          message: "Choose a valid IANA time zone.",
        });
      }
      if (seg.arrivalTimeZone.trim() && !isValidIanaTimeZone(seg.arrivalTimeZone.trim())) {
        errors.push({
          field: `segments[${idx}].arrivalTimeZone`,
          message: "Choose a valid IANA time zone.",
        });
      }
    });

    if (errors.length > 0) {
      setFieldErrors(errors);
      return;
    }

    setFieldErrors([]);
    setSaving(true);

    const link = [...linkedBookingIds].filter((id) => mode === "create" || !initialLinkedBookingIds.has(id));
    const unlink = mode === "create" ? [] : [...initialLinkedBookingIds].filter((id) => !linkedBookingIds.has(id));

    const payload: WriteTransportRequest = {
      expectedRevision: baseRevision,
      title: resolvedTitle,
      mode: transportMode,
      customModeLabel: transportMode === "custom" ? customModeLabel.trim() || null : null,
      showOnItinerary,
      notes: notes.trim() || null,
      segments: segments.map((seg) => ({
        ...(seg.id ? { id: seg.id } : {}),
        mode: seg.mode || null,
        customModeLabel: seg.mode === "custom" ? seg.customModeLabel.trim() || null : null,
        carrier: seg.carrier.trim() || null,
        serviceNumber: seg.serviceNumber.trim() || null,
        departureDate: seg.departureDate.trim() || null,
        departureTime: seg.departureTime.trim() || null,
        departureTimeZone: seg.departureTimeZone.trim() || null,
        arrivalDate: seg.arrivalDate.trim() || null,
        arrivalTime: seg.arrivalTime.trim() || null,
        arrivalTimeZone: seg.arrivalTimeZone.trim() || null,
        departureLocation: seg.departureLocation?.name.trim() ? seg.departureLocation : null,
        arrivalLocation: seg.arrivalLocation?.name.trim() ? seg.arrivalLocation : null,
        notes: seg.notes.trim() || null,
      })),
      ...(link.length || unlink.length ? { bookingChanges: { link, unlink } } : {}),
    };

    try {
      const response =
        mode === "edit" && initialTransport
          ? await api.updateTransport(trip.id, initialTransport.id, payload)
          : await api.createTransport(trip.id, payload);
      onSaved(response.snapshot, response.transport);
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setConflictRev(err.currentRevision ?? baseRevision + 1);
      } else if (isApiError(err)) {
        if (err.fields.length > 0) setFieldErrors(err.fields);
        setSubmitError(err.message);
      } else {
        setSubmitError(
          "Could not save this transportation journey. Your draft is still here - try again.",
        );
      }
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async () => {
    if (!initialTransport || saving) return;
    setSaving(true);
    setSubmitError(null);
    try {
      const updated = await api.deleteTransport(trip.id, initialTransport.id, baseRevision);
      setConfirmDelete(false);
      onDeleted?.(updated);
      onClose();
    } catch (err) {
      setConfirmDelete(false);
      if (isStaleRevisionError(err)) {
        setConflictRev(err.currentRevision ?? baseRevision + 1);
      } else {
        setSubmitError(isApiError(err) ? err.message : "Could not delete this transportation.");
      }
    } finally {
      setSaving(false);
    }
  };

  const pickEndpoint = (
    clientKey: string,
    which: "departureLocation" | "arrivalLocation",
    place: PinnedLocation,
  ) => {
    updateSegment(clientKey, {
      [which]: {
        name: place.name,
        address: place.address ?? null,
        latitude: place.latitude ?? null,
        longitude: place.longitude ?? null,
        ...(place.metadata ? { metadata: place.metadata } : {}),
      },
      ...(which === "departureLocation" &&
      place.metadata?.timeZone &&
      isValidIanaTimeZone(place.metadata.timeZone)
        ? { departureTimeZone: place.metadata.timeZone }
        : {}),
      ...(which === "arrivalLocation" &&
      place.metadata?.timeZone &&
      isValidIanaTimeZone(place.metadata.timeZone)
        ? { arrivalTimeZone: place.metadata.timeZone }
        : {}),
    });
  };

  const changeEndpointText = (
    clientKey: string,
    which: "departureLocation" | "arrivalLocation",
    text: string,
  ) => {
    updateSegment(clientKey, {
      [which]: text.trim() ? { name: text } : null,
    });
  };

  return (
    <>
      <Modal
        title={mode === "create" ? "Add transportation" : "Edit transportation"}
        subtitle={trip.title}
        size="wide"
        onClose={() => {
          if (!saving) onClose();
        }}
        footer={
          <div className={dialogActionsClass} style={{ justifyContent: "space-between", width: "100%" }}>
            <div>
              {mode === "edit" && initialTransport && onDeleted && (
                <button
                  type="button"
                  className={btnClass("secondary", { className: "btn-danger-text" })}
                  disabled={saving}
                  onClick={() => setConfirmDelete(true)}
                >
                  <TrashIcon size={16} />
                  <span>Delete</span>
                </button>
              )}
            </div>
            <div style={{ display: "flex", gap: 8 }}>
              <button
                type="button"
                className={btnClass("secondary")}
                onClick={onClose}
                disabled={saving}
              >
                Cancel
              </button>
              <button
                type="submit"
                form={formId}
                className={btnClass("primary")}
                disabled={saving || conflictRev !== null}
              >
                <TransportModeIcon mode={transportMode} size={16} />
                <span>
                  {saving
                    ? "Saving..."
                    : mode === "create"
                      ? "Add transportation"
                      : "Save transportation"}
                </span>
              </button>
            </div>
          </div>
        }
      >
        <form id={formId} className={formStackClass} onSubmit={(e) => void handleSubmit(e)} noValidate>
          {conflictRev !== null && (
            <div className={conflictCardClass} role="alert">
              <div className={conflictCardHeaderClass}>
                <AlertIcon size={18} />
                <div>
                  <h3 className={conflictCardTitleClass}>Itinerary changed elsewhere</h3>
                  <p className={conflictCardCopyClass}>
                    Reload revision {conflictRev} to save your transportation safely. Your draft is
                    kept.
                  </p>
                </div>
              </div>
              <button
                type="button"
                className={btnClass("primary", { compact: true })}
                disabled={reloading}
                onClick={() => void handleReload()}
              >
                <RefreshIcon size={15} />
                <span>{reloading ? "Reloading..." : "Reload latest & keep draft"}</span>
              </button>
            </div>
          )}

          {submitError && (
            <div className={inlineBannerClass("error")} role="alert">
              <AlertIcon size={18} />
              <span>{submitError}</span>
            </div>
          )}

          <fieldset className={formSectionClass}>
            <legend className={fieldLabelClass}>Mode</legend>
            <div className={categoryGridClass} role="radiogroup" aria-label="Transportation mode">
              {TRANSPORT_MODES.map((m) => {
                const selected = transportMode === m;
                return (
                  <button
                    key={m}
                    type="button"
                    role="radio"
                    aria-checked={selected}
                    className={categoryPillClass(selected)}
                    onClick={() => setTransportMode(m)}
                  >
                    <TransportModeIcon mode={m} size={16} />
                    <span>{TRANSPORT_MODE_LABELS[m]}</span>
                  </button>
                );
              })}
            </div>
            {transportMode === "unspecified" && (
              <p className={fieldHintClass}>
                Migrated from legacy transit without a known mode. Choose a mode above or keep
                unspecified.
              </p>
            )}
            {transportMode === "custom" && (
              <div className={fieldClass}>
                <label htmlFor={`${formId}-custom-mode`} className={fieldLabelClass}>
                  Custom mode label
                </label>
                <input
                  id={`${formId}-custom-mode`}
                  type="text"
                  className={inputClass()}
                  value={customModeLabel}
                  onChange={(e) => setCustomModeLabel(e.target.value)}
                  placeholder="e.g. Cable car, Shuttle, Helicopter"
                  maxLength={80}
                />
              </div>
            )}
          </fieldset>

          <div className={fieldClass}>
            <label htmlFor={`${formId}-title`} className={fieldLabelClass}>
              Journey title
            </label>
            <input
              id={`${formId}-title`}
              type="text"
              className={inputClass()}
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g. Lisbon to New York, Eurostar London to Paris"
              maxLength={200}
              aria-invalid={Boolean(errorFor("title"))}
            />
            {errorFor("title") && <p className={fieldErrorClass}>{errorFor("title")}</p>}
          </div>

          <label className={checkboxRowClass}>
            <input
              type="checkbox"
              checked={showOnItinerary}
              onChange={(e) => setShowOnItinerary(e.target.checked)}
            />
            <span>Show on itinerary</span>
          </label>
          <p className={fieldHintClass} style={{ marginTop: -8 }}>
            Keep this off to store a flight or ticket in Bookings without cluttering your day
            timeline.
          </p>

          <fieldset className={formSectionClass}>
            <div className={fieldLabelRowClass}>
              <legend className={fieldLabelClass}>
                Segments ({segments.length})
              </legend>
              {segments.length < 20 && (
                <button type="button" className={btnLinkClass()} onClick={addSegment}>
                  <PlusIcon size={14} />
                  <span>Add segment</span>
                </button>
              )}
            </div>

            <div className={formStackClass}>
              {segments.map((seg, idx) => (
                <div key={seg.clientKey} className={momentBoxClass}>
                  <div className={momentBoxTopClass}>
                    <strong>Segment {idx + 1}</strong>
                    {segments.length > 1 && (
                      <button
                        type="button"
                        className={btnLinkClass()}
                        onClick={() => removeSegment(seg.clientKey)}
                      >
                        Remove
                      </button>
                    )}
                  </div>

                  <div className={fieldGrid2Class}>
                    <div className={fieldClass}>
                      <label htmlFor={`${formId}-carrier-${idx}`} className={fieldLabelClass}>
                        Carrier (optional)
                      </label>
                      <input
                        id={`${formId}-carrier-${idx}`}
                        type="text"
                        className={inputClass()}
                        value={seg.carrier}
                        onChange={(e) => updateSegment(seg.clientKey, { carrier: e.target.value })}
                        placeholder="e.g. TAP Air Portugal, CP"
                        maxLength={200}
                      />
                    </div>
                    <div className={fieldClass}>
                      <label htmlFor={`${formId}-svc-${idx}`} className={fieldLabelClass}>
                        Flight / train number
                      </label>
                      <input
                        id={`${formId}-svc-${idx}`}
                        type="text"
                        className={inputClass({ className: "tabular-nums" })}
                        value={seg.serviceNumber}
                        onChange={(e) =>
                          updateSegment(seg.clientKey, { serviceNumber: e.target.value })
                        }
                        placeholder="e.g. TP 209"
                        maxLength={64}
                      />
                    </div>
                  </div>

                  <div className={fieldClass}>
                    <label htmlFor={`${formId}-dep-loc-${idx}`} className={fieldLabelClass}>
                      Departure endpoint
                    </label>
                    <LocationSearch
                      api={api}
                      capabilities={mapsConfig?.capabilities}
                      savedPlaces={savedPlaces}
                      bias={searchBias}
                      scope={searchScope}
                      allowCustomInput
                      hideLabel
                      label="Departure endpoint"
                      value={seg.departureLocation?.name ?? ""}
                      onValueChange={(text) =>
                        changeEndpointText(seg.clientKey, "departureLocation", text)
                      }
                      onSelectSaved={(savedId) => {
                        const found = savedPlaces.find((p) => p.id === savedId);
                        if (found) pickEndpoint(seg.clientKey, "departureLocation", found.location);
                      }}
                      onSelect={(place) => pickEndpoint(seg.clientKey, "departureLocation", place)}
                      placeholder="Airport, station, port, or address..."
                    />
                  </div>

                  <div className={fieldGrid2Class}>
                    <div className={fieldClass}>
                      <label htmlFor={`${formId}-dep-date-${idx}`} className={fieldLabelClass}>
                        Departure date
                      </label>
                      <MomentField
                        id={`${formId}-dep-date-${idx}`}
                        type="date"
                        value={seg.departureDate}
                        onChange={(value) =>
                          updateSegment(seg.clientKey, {
                            departureDate: value,
                            arrivalDate:
                              !seg.arrivalDate || seg.arrivalDate === seg.departureDate
                                ? value
                                : seg.arrivalDate,
                          })
                        }
                      />
                    </div>
                    <div className={fieldClass}>
                      <label htmlFor={`${formId}-dep-time-${idx}`} className={fieldLabelClass}>
                        Departure time (optional)
                      </label>
                      <MomentField
                        id={`${formId}-dep-time-${idx}`}
                        type="time"
                        value={seg.departureTime}
                        onChange={(value) => updateSegment(seg.clientKey, { departureTime: value })}
                      />
                      {errorFor(`segments[${idx}].departureTime`) && (
                        <p className={fieldErrorClass}>{errorFor(`segments[${idx}].departureTime`)}</p>
                      )}
                    </div>
                  </div>

                  <div className={fieldClass}>
                    <label htmlFor={`${formId}-dep-tz-${idx}`} className={fieldLabelClass}>
                      Departure time zone
                    </label>
                    <TimeZoneCombobox
                      id={`${formId}-dep-tz-${idx}`}
                      value={seg.departureTimeZone}
                      onChange={(value) =>
                        updateSegment(seg.clientKey, { departureTimeZone: value })
                      }
                      referenceDate={seg.departureDate || fallbackDate}
                      placeholder="Search departure city or zone..."
                    />
                  </div>

                  <div className={fieldClass}>
                    <label htmlFor={`${formId}-arr-loc-${idx}`} className={fieldLabelClass}>
                      Arrival endpoint
                    </label>
                    <LocationSearch
                      api={api}
                      capabilities={mapsConfig?.capabilities}
                      savedPlaces={savedPlaces}
                      bias={searchBias}
                      scope={searchScope}
                      allowCustomInput
                      hideLabel
                      label="Arrival endpoint"
                      value={seg.arrivalLocation?.name ?? ""}
                      onValueChange={(text) =>
                        changeEndpointText(seg.clientKey, "arrivalLocation", text)
                      }
                      onSelectSaved={(savedId) => {
                        const found = savedPlaces.find((p) => p.id === savedId);
                        if (found) pickEndpoint(seg.clientKey, "arrivalLocation", found.location);
                      }}
                      onSelect={(place) => pickEndpoint(seg.clientKey, "arrivalLocation", place)}
                      placeholder="Arrival airport, station, port, or address..."
                    />
                  </div>

                  <div className={fieldGrid2Class}>
                    <div className={fieldClass}>
                      <label htmlFor={`${formId}-arr-date-${idx}`} className={fieldLabelClass}>
                        Arrival date
                      </label>
                      <MomentField
                        id={`${formId}-arr-date-${idx}`}
                        type="date"
                        value={seg.arrivalDate}
                        onChange={(value) => updateSegment(seg.clientKey, { arrivalDate: value })}
                      />
                      {errorFor(`segments[${idx}].arrivalDate`) && (
                        <p className={fieldErrorClass}>{errorFor(`segments[${idx}].arrivalDate`)}</p>
                      )}
                    </div>
                    <div className={fieldClass}>
                      <label htmlFor={`${formId}-arr-time-${idx}`} className={fieldLabelClass}>
                        Arrival time (optional)
                      </label>
                      <MomentField
                        id={`${formId}-arr-time-${idx}`}
                        type="time"
                        value={seg.arrivalTime}
                        onChange={(value) => updateSegment(seg.clientKey, { arrivalTime: value })}
                      />
                      {errorFor(`segments[${idx}].arrivalTime`) && (
                        <p className={fieldErrorClass}>{errorFor(`segments[${idx}].arrivalTime`)}</p>
                      )}
                      {errorFor(`segments[${idx}].arrival`) && (
                        <p className={fieldErrorClass}>{errorFor(`segments[${idx}].arrival`)}</p>
                      )}
                    </div>
                  </div>

                  <div className={fieldClass}>
                    <label htmlFor={`${formId}-arr-tz-${idx}`} className={fieldLabelClass}>
                      Arrival time zone
                    </label>
                    <TimeZoneCombobox
                      id={`${formId}-arr-tz-${idx}`}
                      value={seg.arrivalTimeZone}
                      onChange={(value) => updateSegment(seg.clientKey, { arrivalTimeZone: value })}
                      referenceDate={seg.arrivalDate || seg.departureDate || fallbackDate}
                      placeholder="Search arrival city or zone..."
                    />
                  </div>
                </div>
              ))}
            </div>
          </fieldset>

          {tripBookings.length > 0 && (
            <fieldset className={formSectionClass}>
              <legend className={fieldLabelClass}>Linked confirmations (optional)</legend>
              <div className="flex flex-col gap-3 max-h-60 overflow-y-auto p-3 rounded-field border border-solid
                     border-divider bg-surface-subtle" role="group" aria-label="Linked confirmations">
                {tripBookings.map((booking) => (
                  <label key={booking.id} className={bookingCheckClass}>
                    <input
                      type="checkbox"
                      checked={linkedBookingIds.has(booking.id)}
                      onChange={() => toggleBooking(booking.id)}
                    />
                    <span className="flex flex-col gap-0.5 min-w-0 flex-1">
                      <span className="text-[0.9375rem] font-semibold text-text-primary">{booking.title}</span>
                      {booking.referenceCode && (
                        <span className="text-[0.8125rem] text-text-secondary tabular-nums">{booking.referenceCode}</span>
                      )}
                    </span>
                  </label>
                ))}
              </div>
            </fieldset>
          )}

          <div className={fieldClass}>
            <label htmlFor={`${formId}-notes`} className={fieldLabelClass}>
              Notes
            </label>
            <textarea
              id={`${formId}-notes`}
              className={textareaClass}
              rows={2}
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              placeholder="Terminal, platform, baggage, seat numbers..."
              maxLength={10000}
            />
          </div>
        </form>
      </Modal>

      {confirmDelete && initialTransport && (
        <ConfirmDialog
          title={`Delete "${initialTransport.title}"?`}
          message="This removes the transportation journey. Any linked booking confirmations and boarding passes remain intact in Bookings."
          confirmLabel="Delete"
          destructive
          busy={saving}
          onConfirm={() => void handleDelete()}
          onCancel={() => setConfirmDelete(false)}
        />
      )}
    </>
  );
}
