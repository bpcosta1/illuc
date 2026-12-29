import { useId, useMemo, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../../api/client";
import type {
  FieldError,
  MapsConfig,
  PinnedLocation,
  SavedPlace,
  Trip,
  TripBooking,
  TripSnapshot,
  TripStay,
  WriteStayRequest,
} from "../../api/types";
import { useAuth } from "../../lib/auth";
import { addDaysToIsoDate, getTodayIsoDate, isValidIanaTimeZone } from "../../lib/dates";
import { formatStayNights } from "../../lib/dayOrigin";
import type { Coordinates } from "../../lib/maps";
import type { ResolvedTripSearchScope } from "../../lib/searchScope";
import { ConfirmDialog } from "../ConfirmDialog";
import {
  AlertIcon,
  BedIcon,
  ClockIcon,
  RefreshIcon,
  TrashIcon,
} from "../Icons";
import { Attribution } from "../maps/Attribution";
import { LocationSearch } from "../maps/LocationSearch";
import { Modal } from "../Modal";
import { MomentField } from "../Pickers";
import { TimeZoneCombobox } from "../TimeZoneCombobox";
import {
  bookingCheckClass,
} from "./bookingCheckClasses";
import {
  btnClass,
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
  formSectionClass,
  formStackClass,
  inlineBannerClass,
  inputClass,
  textareaClass,
} from "../uiClasses";

export interface StayFormModalProps {
  mode: "create" | "edit";
  trip: Trip;
  savedPlaces: SavedPlace[];
  tripBookings?: TripBooking[];
  defaultCheckInDate?: string;
  initialStay?: TripStay;
  mapsConfig?: MapsConfig;
  searchBias?: Coordinates | null;
  searchScope?: ResolvedTripSearchScope;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot, stay: TripStay) => void;
  onDeleted?: (snapshot: TripSnapshot) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

export function StayFormModal({
  mode,
  trip,
  savedPlaces,
  tripBookings = [],
  defaultCheckInDate,
  initialStay,
  mapsConfig,
  searchBias,
  searchScope,
  onClose,
  onSaved,
  onDeleted,
  onReloadLatest,
}: StayFormModalProps) {
  const { api } = useAuth();
  const formId = useId();

  const initialInDate =
    initialStay?.checkInDate ?? defaultCheckInDate ?? trip.startDate ?? getTodayIsoDate();
  const initialOutDate =
    initialStay?.checkOutDate ??
    (mode === "create" && initialInDate ? addDaysToIsoDate(initialInDate, 1) ?? "" : "");

  const [baseRevision, setBaseRevision] = useState(trip.revision);
  const [title, setTitle] = useState(initialStay?.title ?? "");
  const [checkInDate, setCheckInDate] = useState(
    mode === "edit" ? (initialStay?.checkInDate ?? "") : initialInDate,
  );
  const [checkInTime, setCheckInTime] = useState(initialStay?.checkInTime ?? "");
  const [checkOutDate, setCheckOutDate] = useState(
    mode === "edit" ? (initialStay?.checkOutDate ?? "") : initialOutDate,
  );
  const [checkOutTime, setCheckOutTime] = useState(initialStay?.checkOutTime ?? "");
  const [timeZone, setTimeZone] = useState(initialStay?.timeZone ?? trip.homeTimeZone ?? "");
  const [tentative, setTentative] = useState(initialStay?.tentative ?? false);
  const [notes, setNotes] = useState(initialStay?.notes ?? "");

  const [locationName, setLocationName] = useState(initialStay?.location?.name ?? "");
  const [locationAddress, setLocationAddress] = useState(initialStay?.location?.address ?? "");
  const [locationLat, setLocationLat] = useState<number | null>(
    initialStay?.location?.latitude ?? null,
  );
  const [locationLng, setLocationLng] = useState<number | null>(
    initialStay?.location?.longitude ?? null,
  );
  const [locationMetadata, setLocationMetadata] = useState(initialStay?.location?.metadata);
  const [savedPlaceId, setSavedPlaceId] = useState<string | null>(
    initialStay?.savedPlaceId ?? null,
  );

  const [initialLinkedBookingIds, setInitialLinkedBookingIds] = useState<Set<string>>(() => {
    if (mode !== "edit" || !initialStay) return new Set();
    return new Set(
      tripBookings
        .filter((b) => (b.stayIds ?? []).includes(initialStay.id))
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

  const nightsLabel = useMemo(
    () => formatStayNights(checkInDate || null, checkOutDate || null),
    [checkInDate, checkOutDate],
  );

  const errorFor = (field: string) => fieldErrors.find((e) => e.field === field)?.message;

  const pickProperty = (place: PinnedLocation, pickedSavedId: string | null = null) => {
    setLocationName(place.name);
    setLocationAddress(place.address ?? "");
    setLocationLat(place.latitude ?? null);
    setLocationLng(place.longitude ?? null);
    setLocationMetadata(place.metadata);
    setSavedPlaceId(pickedSavedId);
    if (!title.trim() || (mode === "create" && title === locationName)) {
      setTitle(place.name.slice(0, 200));
    }
    if (!timeZone && place.metadata?.timeZone && isValidIanaTimeZone(place.metadata.timeZone)) {
      setTimeZone(place.metadata.timeZone);
    }
  };

  const handlePropertyTextChange = (raw: string) => {
    setLocationName(raw);
    setLocationAddress("");
    setLocationLat(null);
    setLocationLng(null);
    setLocationMetadata(undefined);
    setSavedPlaceId(null);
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
        if (mode === "edit" && initialStay) {
          const latestLinks = new Set(
            (fresh.bookings ?? [])
              .filter((b) => (b.stayIds ?? []).includes(initialStay.id))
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

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (saving || conflictRev !== null) return;
    setSubmitError(null);
    const errors: FieldError[] = [];

    const trimmedTitle = title.trim() || locationName.trim();
    if (!trimmedTitle) {
      errors.push({ field: "title", message: "Enter a property or stay name." });
    }
    if (!tentative && !initialStay?.needsReview && !checkInDate.trim()) {
      errors.push({
        field: "checkInDate",
        message: "Choose a check-in date or mark this stay as tentative.",
      });
    }
    if (checkInTime.trim() && !checkInDate.trim()) {
      errors.push({ field: "checkInTime", message: "Choose a check-in date before setting a time." });
    }
    if (checkOutTime.trim() && !checkOutDate.trim()) {
      errors.push({ field: "checkOutTime", message: "Choose a check-out date before setting a time." });
    }
    if (checkInDate.trim() && checkOutDate.trim() && checkOutDate.trim() < checkInDate.trim()) {
      errors.push({
        field: "checkOutDate",
        message: "Check-out date cannot be earlier than check-in date.",
      });
    }
    if (timeZone.trim() && !isValidIanaTimeZone(timeZone.trim())) {
      errors.push({ field: "timeZone", message: "Choose a valid IANA time zone." });
    }

    if (errors.length > 0) {
      setFieldErrors(errors);
      return;
    }

    setFieldErrors([]);
    setSaving(true);

    const link = [...linkedBookingIds].filter((id) => mode === "create" || !initialLinkedBookingIds.has(id));
    const unlink = mode === "create" ? [] : [...initialLinkedBookingIds].filter((id) => !linkedBookingIds.has(id));

    const payload: WriteStayRequest = {
      expectedRevision: baseRevision,
      title: trimmedTitle,
      checkInDate: checkInDate.trim() || null,
      checkInTime: checkInTime.trim() || null,
      checkOutDate: checkOutDate.trim() || null,
      checkOutTime: checkOutTime.trim() || null,
      timeZone: timeZone.trim() || null,
      tentative,
      location: locationName.trim()
        ? {
            name: locationName.trim(),
            address: locationAddress.trim() || null,
            latitude: locationLat,
            longitude: locationLng,
            ...(locationMetadata ? { metadata: locationMetadata } : {}),
          }
        : null,
      savedPlaceId,
      notes: notes.trim() || null,
      ...(link.length || unlink.length ? { bookingChanges: { link, unlink } } : {}),
    };

    try {
      const response =
        mode === "edit" && initialStay
          ? await api.updateStay(trip.id, initialStay.id, payload)
          : await api.createStay(trip.id, payload);
      onSaved(response.snapshot, response.stay);
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setConflictRev(err.currentRevision ?? baseRevision + 1);
      } else if (isApiError(err)) {
        if (err.fields.length > 0) setFieldErrors(err.fields);
        setSubmitError(err.message);
      } else {
        setSubmitError("Could not save this stay. Your changes are still here - try again.");
      }
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async () => {
    if (!initialStay || saving) return;
    setSaving(true);
    setSubmitError(null);
    try {
      const updated = await api.deleteStay(trip.id, initialStay.id, baseRevision);
      setConfirmDelete(false);
      onDeleted?.(updated);
      onClose();
    } catch (err) {
      setConfirmDelete(false);
      if (isStaleRevisionError(err)) {
        setConflictRev(err.currentRevision ?? baseRevision + 1);
      } else {
        setSubmitError(isApiError(err) ? err.message : "Could not delete this stay.");
      }
    } finally {
      setSaving(false);
    }
  };

  return (
    <>
      <Modal
        title={mode === "create" ? "Add stay" : "Edit stay"}
        subtitle={nightsLabel ? `${trip.title} · ${nightsLabel}` : trip.title}
        size="wide"
        onClose={() => {
          if (!saving) onClose();
        }}
        footer={
          <div className={dialogActionsClass} style={{ justifyContent: "space-between", width: "100%" }}>
            <div>
              {mode === "edit" && initialStay && onDeleted && (
                <button
                  type="button"
                  className={btnClass("secondary", { className: "btn-danger-text" })}
                  disabled={saving}
                  onClick={() => setConfirmDelete(true)}
                >
                  <TrashIcon size={16} />
                  <span>Delete stay</span>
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
                <BedIcon size={16} />
                <span>{saving ? "Saving..." : mode === "create" ? "Add stay" : "Save stay"}</span>
              </button>
            </div>
          </div>
        }
      >
        <form id={formId} className={formStackClass} onSubmit={(e) => void handleSubmit(e)} noValidate>
          {initialStay?.needsReview && (
            <div className={inlineBannerClass()} role="status">
              <AlertIcon size={18} />
              <span>
                This migrated stay is missing a check-out date. Add dates when ready, or mark it
                tentative.
              </span>
            </div>
          )}

          {conflictRev !== null && (
            <div className={conflictCardClass} role="alert">
              <div className={conflictCardHeaderClass}>
                <AlertIcon size={18} />
                <div>
                  <h3 className={conflictCardTitleClass}>Itinerary changed elsewhere</h3>
                  <p className={conflictCardCopyClass}>
                    Reload revision {conflictRev} to save your stay without overwriting other
                    changes. Your draft is kept.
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

          <div className={fieldClass}>
            <label htmlFor={`${formId}-property`} className={fieldLabelClass}>
              Property
            </label>
            <LocationSearch
              api={api}
              capabilities={mapsConfig?.capabilities}
              savedPlaces={savedPlaces}
              bias={searchBias}
              scope={searchScope}
              allowCustomInput
              hideLabel
              label="Property"
              value={locationName}
              onValueChange={handlePropertyTextChange}
              onSelectSaved={(savedId) => {
                const found = savedPlaces.find((p) => p.id === savedId);
                if (found) pickProperty(found.location, found.id);
              }}
              onSelect={(place) => pickProperty(place, null)}
              placeholder="Search hotel, apartment, or address..."
            />
            <Attribution labels={locationMetadata?.attribution} />
          </div>

          <div className={fieldClass}>
            <label htmlFor={`${formId}-title`} className={fieldLabelClass}>
              Stay label
            </label>
            <input
              id={`${formId}-title`}
              type="text"
              className={inputClass()}
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g. Hotel Ribeira, Midtown Apartment"
              maxLength={200}
              aria-invalid={Boolean(errorFor("title"))}
            />
            {errorFor("title") && <p className={fieldErrorClass}>{errorFor("title")}</p>}
          </div>

          <fieldset className={formSectionClass}>
            <legend className={fieldLabelClass}>
              <span style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
                <ClockIcon size={16} />
                <span>Dates &amp; optional local times</span>
              </span>
            </legend>

            <label className={checkboxRowClass}>
              <input
                type="checkbox"
                checked={tentative}
                onChange={(e) => setTentative(e.target.checked)}
              />
              <span>Tentative stay (dates or property not final yet)</span>
            </label>

            <div className={fieldGrid2Class}>
              <div className={fieldClass}>
                <label htmlFor={`${formId}-checkin-date`} className={fieldLabelClass}>
                  Check-in date
                </label>
                <MomentField
                  id={`${formId}-checkin-date`}
                  type="date"
                  value={checkInDate}
                  onChange={(value) => {
                    setCheckInDate(value);
                    if (value && (!checkOutDate || checkOutDate < value)) {
                      setCheckOutDate(addDaysToIsoDate(value, 1) ?? value);
                    }
                  }}
                />
                {errorFor("checkInDate") && <p className={fieldErrorClass}>{errorFor("checkInDate")}</p>}
              </div>

              <div className={fieldClass}>
                <label htmlFor={`${formId}-checkin-time`} className={fieldLabelClass}>
                  Check-in time (optional)
                </label>
                <MomentField
                  id={`${formId}-checkin-time`}
                  type="time"
                  value={checkInTime}
                  onChange={setCheckInTime}
                />
                {errorFor("checkInTime") && <p className={fieldErrorClass}>{errorFor("checkInTime")}</p>}
              </div>
            </div>

            <div className={fieldGrid2Class}>
              <div className={fieldClass}>
                <label htmlFor={`${formId}-checkout-date`} className={fieldLabelClass}>
                  Check-out date
                </label>
                <MomentField
                  id={`${formId}-checkout-date`}
                  type="date"
                  value={checkOutDate}
                  onChange={setCheckOutDate}
                />
                {errorFor("checkOutDate") && (
                  <p className={fieldErrorClass}>{errorFor("checkOutDate")}</p>
                )}
              </div>

              <div className={fieldClass}>
                <label htmlFor={`${formId}-checkout-time`} className={fieldLabelClass}>
                  Check-out time (optional)
                </label>
                <MomentField
                  id={`${formId}-checkout-time`}
                  type="time"
                  value={checkOutTime}
                  onChange={setCheckOutTime}
                />
                {errorFor("checkOutTime") && (
                  <p className={fieldErrorClass}>{errorFor("checkOutTime")}</p>
                )}
              </div>
            </div>

            <div className={fieldClass}>
              <label htmlFor={`${formId}-tz`} className={fieldLabelClass}>
                Local time zone (optional)
              </label>
              <TimeZoneCombobox
                id={`${formId}-tz`}
                value={timeZone}
                onChange={setTimeZone}
                referenceDate={checkInDate || trip.startDate || getTodayIsoDate()}
                placeholder="Search city or country..."
              />
              {errorFor("timeZone") && <p className={fieldErrorClass}>{errorFor("timeZone")}</p>}
              <p className={fieldHintClass}>
                Starting morning origin defaults to this property on the mornings after check-in
                through check-out day inclusive. Check-out time is never treated as your departure
                time.
              </p>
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
              rows={3}
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              placeholder="Room preferences, key pickup instructions, luggage storage..."
              maxLength={10000}
            />
          </div>
        </form>
      </Modal>

      {confirmDelete && initialStay && (
        <ConfirmDialog
          title={`Delete "${initialStay.title}"?`}
          message="This removes the stay from the itinerary. Any linked booking confirmations and passes remain intact in Bookings."
          confirmLabel="Delete stay"
          destructive
          busy={saving}
          onConfirm={() => void handleDelete()}
          onCancel={() => setConfirmDelete(false)}
        />
      )}
    </>
  );
}
