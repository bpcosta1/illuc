import { MomentField } from "./Pickers";
import { useEffect, useId, useMemo, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../api/client";
import {
  STOP_CATEGORY_LABELS,
  VISIT_STOP_CATEGORIES,
  type FieldError,
  type ItineraryStop,
  type MapsConfig,
  type PinnedLocation,
  type SavedPlace,
  type StopCategory,
  type Ticket,
  type TravelLegMode,
  type TravelLegPreference,
  type Trip,
  type TripBooking,
  type TripSnapshot,
} from "../api/types";
import { useAuth } from "../lib/auth";
import {
  addDaysToIsoDate,
  buildTripDaySlots,
  chronologicalInsertIndex,
  formatLocalDateLong,
  formatStopSchedule,
  isValidIanaTimeZone,
} from "../lib/dates";
import {
  clearDraftBackup,
  changedDraftFields,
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
  CopyIcon,
  ExternalLinkIcon,
  GlobeIcon,
  MapPinIcon,
  PlusIcon,
  RefreshIcon,
  TicketIcon,
  TrashIcon,
} from "./Icons";
import { coordinates, type Coordinates } from "../lib/maps";
import {
  VISIT_DURATION_PRESETS,
  addMinutesToLocalMoment,
  computeDurationMinutes,
  formatVisitDuration,
  getBookedStopIdSet,
  previewCandidateNeighbors,
  type NeighborScheduleIssue,
} from "../lib/schedulePlanning";
import type { ResolvedTripSearchScope } from "../lib/searchScope";
import type { TravelLeg } from "../lib/useDayTravel";
import { Attribution } from "./maps/Attribution";
import { LocationSearch } from "./maps/LocationSearch";
import { Modal } from "./Modal";
import { TimeZoneCombobox } from "./TimeZoneCombobox";
import { FixedConfirmationShiftNotice } from "./trip/FixedConfirmationShiftNotice";
import { ScheduleImpactPreview } from "./trip/ScheduleImpactPreview";

interface StopFormModalProps {
  mode: "create" | "edit";
  trip: Trip;
  scheduleSnapshot?: TripSnapshot;
  days?: TripSnapshot["days"];
  savedPlaces: SavedPlace[];
  tripBookings?: TripBooking[];
  travelLegsByPairKey?: ReadonlyMap<string, TravelLeg>;
  travelPreferences?: readonly TravelLegPreference[];
  defaultDayDate: string;
  defaultCategory?: StopCategory;
  initialStop?: ItineraryStop;
  initialLocation?: PinnedLocation;
  initialSavedPlaceId?: string | null;
  revealCoordinates?: boolean;
  mapsConfig?: MapsConfig;
  searchBias?: Coordinates | null;
  searchScope?: ResolvedTripSearchScope;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot, savedStop: ItineraryStop) => void;
  onOpenBooking?: (bookingId: string) => void;
  onSetTravelMode?: (
    fromEndpoint: string,
    mode: TravelLegMode,
    manualDurationMinutes?: number | null,
    toEndpoint?: string,
  ) => void;
  onMoveStop?: (stop: ItineraryStop) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

interface StopConflictState {
  expectedRevision: number | null;
  currentRevision: number | null;
  reloadedSnapshot: TripSnapshot | null;
  serverStop: ItineraryStop | null;
  deletedOnServer: boolean;
}

interface StopDraftBackup {
  draft: StopDraft;
  original: StopDraft | null;
  baseRevision: number;
  initialLinkedBookingIds: string[];
  linkedBookingIds: string[];
  newBookings: BookingDraft[];
}

export function StopFormModal({
  mode,
  trip,
  scheduleSnapshot,
  days = [],
  savedPlaces,
  tripBookings = [],
  travelLegsByPairKey,
  travelPreferences,
  defaultDayDate,
  defaultCategory,
  initialStop,
  initialLocation,
  initialSavedPlaceId,
  revealCoordinates,
  mapsConfig,
  searchBias,
  searchScope,
  onClose,
  onSaved,
  onOpenBooking,
  onSetTravelMode,
  onMoveStop,
  onReloadLatest,
}: StopFormModalProps) {
  const { api, user } = useAuth();
  const formId = useId();
  const backupKey =
    mode === "edit" && initialStop
      ? `illuc.draft.stop.${user?.id ?? "local"}.${trip.id}.${initialStop.id}`
      : `illuc.draft.stop.${user?.id ?? "local"}.${trip.id}.new`;
  const [backup] = useState(() => loadDraftBackup<StopDraftBackup>(backupKey));
  const [original, setOriginal] = useState(() => backup?.original ??
    (initialStop ? stopToDraft(initialStop, trip.homeTimeZone ?? "") : null));

  const [draft, setDraft] = useState<StopDraft>(() => {
    const restored = backup?.draft;
    if (restored) return restored;
    const base =
      (mode === "edit" && initialStop
        ? stopToDraft(initialStop, trip.homeTimeZone ?? "")
        : createEmptyStopDraft(
            defaultDayDate || trip.startDate || "",
            trip.homeTimeZone ?? "",
          ));
    const withCategory =
      mode === "create" && defaultCategory
        ? { ...base, category: defaultCategory === "other" ? "activity" : defaultCategory }
        : { ...base, category: base.category === "other" ? "activity" : base.category };
    if (!initialLocation) {
      return initialSavedPlaceId !== undefined
        ? { ...withCategory, savedPlaceId: initialSavedPlaceId }
        : withCategory;
    }
    return {
      ...withCategory,
      title: withCategory.title || initialLocation.name,
      dayDate: mode === "create" ? defaultDayDate : withCategory.dayDate,
      location: locationToDraft(initialLocation),
      savedPlaceId: initialSavedPlaceId ?? withCategory.savedPlaceId ?? null,
    };
  });

  // Track which existing trip bookings are linked to this stop (separate from inline new bookings).
  const [initialLinkedBookingIds, setInitialLinkedBookingIds] = useState(() => {
    if (backup) return new Set(backup.initialLinkedBookingIds);
    if (mode !== "edit" || !initialStop) return new Set<string>();
    return new Set(
      tripBookings.filter((booking) => booking.stopIds.includes(initialStop.id)).map((b) => b.id),
    );
  });

  const [linkedBookingIds, setLinkedBookingIds] = useState<Set<string>>(
    () => new Set(backup?.linkedBookingIds ?? initialLinkedBookingIds),
  );
  const [newBookings, setNewBookings] = useState<BookingDraft[]>(backup?.newBookings ?? []);
  const [visibleTickets, setVisibleTickets] = useState<Ticket[]>([]);

  useEffect(() => {
    if (tripBookings.length === 0) return;
    let cancelled = false;
    api
      .listTickets(trip.id)
      .then((res) => {
        if (!cancelled) setVisibleTickets(res.tickets);
      })
      .catch(() => {
        // Ignore if offline or server does not support tickets endpoint.
      });
    return () => {
      cancelled = true;
    };
  }, [api, trip.id, tripBookings.length]);

  const ticketLabelsByBookingId = useMemo(() => {
    const map = new Map<string, string[]>();
    for (const ticket of visibleTickets) {
      const list = map.get(ticket.bookingId) ?? [];
      if (ticket.label.trim()) list.push(ticket.label.trim());
      map.set(ticket.bookingId, list);
    }
    return map;
  }, [visibleTickets]);

  const isTransport = draft.category === "flight" || draft.category === "transit";
  const isLodging = draft.category === "lodging";

  const tripDaySlots = useMemo(() => buildTripDaySlots(trip, []), [trip]);
  const [showCategoryPicker, setShowCategoryPicker] = useState(false);
  const [showCoordinates, setShowCoordinates] = useState<boolean>(() =>
    Boolean(
      revealCoordinates ||
        initialLocation ||
        initialStop?.location?.latitude != null ||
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
  const hasExistingEndOrCustomZone = Boolean(
    initialStop?.end ||
      (initialStop?.start?.timeZone &&
        trip.homeTimeZone &&
        initialStop.start.timeZone !== trip.homeTimeZone),
  );
  const [showExtendedSchedule, setShowExtendedSchedule] = useState<boolean>(
    () => isTransport || isLodging || hasExistingEndOrCustomZone || Boolean(draft.end.enabled),
  );
  const showScheduleSection = isTransport || isLodging || showExtendedSchedule || draft.end.enabled;
  const [keptConflicts, setKeptConflicts] = useState<Set<string>>(() => new Set());

  const selectedDate = draft.dayDate ? new Date(draft.dayDate + "T00:00:00Z") : null;
  const weekday = selectedDate?.toLocaleDateString("en-US", {
    weekday: "long",
    timeZone: "UTC",
  });
  const dateLabel = selectedDate?.toLocaleDateString("en-GB", {
    weekday: "short",
    day: "numeric",
    month: "short",
    timeZone: "UTC",
  });

  const [baseRevision, setBaseRevision] = useState<number>(backup?.baseRevision ?? trip.revision);
  const [fieldErrors, setFieldErrors] = useState<FieldError[]>([]);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [conflict, setConflict] = useState<StopConflictState | null>(() =>
    backup && backup.baseRevision !== trip.revision ? {
      expectedRevision: backup.baseRevision,
      currentRevision: trip.revision,
      reloadedSnapshot: null,
      serverStop: initialStop ?? null,
      deletedOnServer: false,
    } : null,
  );
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);

  useEffect(() => {
    const linksChanged =
      linkedBookingIds.size !== initialLinkedBookingIds.size ||
      [...linkedBookingIds].some((id) => !initialLinkedBookingIds.has(id));
    const fieldsChanged = original
      ? JSON.stringify(draft) !== JSON.stringify(original)
      : Boolean(
          draft.title.trim() ||
            draft.notes.trim() ||
            draft.location.name.trim() ||
            draft.arrivalLocation.name.trim() ||
            draft.start.enabled ||
            draft.end.enabled,
        );
    if (!fieldsChanged && !linksChanged && newBookings.length === 0) {
      clearDraftBackup(backupKey);
      return;
    }
    saveDraftBackup<StopDraftBackup>(backupKey, {
      draft, original, baseRevision, newBookings,
      initialLinkedBookingIds: [...initialLinkedBookingIds],
      linkedBookingIds: [...linkedBookingIds],
    });
  }, [backupKey, draft, original, baseRevision, newBookings, initialLinkedBookingIds, linkedBookingIds]);

  const linkedSavedPlace = useMemo(
    () => (draft.savedPlaceId ? savedPlaces.find((item) => item.id === draft.savedPlaceId) : undefined),
    [draft.savedPlaceId, savedPlaces],
  );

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

  const parsedDurationMinutes = useMemo(() => {
    const trimmed = draft.durationMinutes.trim();
    if (!trimmed) return null;
    const num = Number(trimmed);
    return Number.isInteger(num) && num >= 1 && num <= 10080 ? num : null;
  }, [draft.durationMinutes]);

  const bookedStopIds = useMemo(() => {
    const ids = getBookedStopIdSet(tripBookings);
    if (linkedBookingIds.size > 0 || (initialStop?.bookings.length ?? 0) > 0) {
      ids.add(initialStop?.id ?? "draft-candidate");
    }
    return ids;
  }, [tripBookings, linkedBookingIds, initialStop]);

  const neighborPreview = useMemo(() => {
    const candidateId = initialStop?.id ?? "draft-candidate";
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
    const candidate: ItineraryStop = {
      id: candidateId,
      tripId: trip.id,
      dayDate: draft.dayDate,
      position: initialStop?.position ?? 0,
      category: draft.category,
      title: draft.title.trim() || "This stop",
      notes: draft.notes.trim() || null,
      start: startMoment,
      end: endMoment,
      durationMinutes: parsedDurationMinutes,
      location: initialStop?.location ?? null,
      arrivalLocation: initialStop?.arrivalLocation ?? null,
      savedPlaceId: draft.savedPlaceId ?? null,
      bookings: initialStop?.bookings ?? [],
      createdAt: initialStop?.createdAt ?? "2026-01-01T00:00:00Z",
      updatedAt: initialStop?.updatedAt ?? "2026-01-01T00:00:00Z",
    };
    const targetDayStops = days.find((d) => d.date === draft.dayDate)?.stops ?? [];
    return previewCandidateNeighbors({
      candidate,
      targetDayStops,
      allDays: days,
      snapshot: scheduleSnapshot,
      travelLegsByKey: travelLegsByPairKey ?? new Map(),
      preferences: travelPreferences,
      bookedStopIds,
      tripHomeTimeZone: trip.homeTimeZone,
    });
  }, [
    initialStop,
    draft.dayDate,
    draft.category,
    draft.title,
    draft.notes,
    draft.start,
    draft.end,
    draft.savedPlaceId,
    parsedDurationMinutes,
    days,
    scheduleSnapshot,
    travelLegsByPairKey,
    travelPreferences,
    bookedStopIds,
    trip.id,
    trip.homeTimeZone,
  ]);

  const bookingTimingWarnings = useMemo(() => {
    if (mode !== "edit" || !initialStop || !original) return [];
    const hasLinked = linkedBookingIds.size > 0 || initialStop.bookings.length > 0;
    if (!hasLinked) return [];
    const changedTiming =
      draft.dayDate !== original.dayDate ||
      JSON.stringify(draft.start) !== JSON.stringify(original.start) ||
      JSON.stringify(draft.end) !== JSON.stringify(original.end);
    if (!changedTiming) return [];
    return [
      "Changing dates or times on this stop updates your itinerary plan only. Confirmed booking times and tickets stay preserved unless you edit the booking directly.",
    ];
  }, [mode, initialStop, original, linkedBookingIds.size, draft.dayDate, draft.start, draft.end]);

  const applyDurationMinutes = (rawMinutes: string) => {
    const trimmed = rawMinutes.trim();
    const num = Number(trimmed);
    const valid = trimmed !== "" && Number.isInteger(num) && num >= 1 && num <= 10080;
    setDraft((prev) => {
      if (!valid) {
        return { ...prev, durationMinutes: rawMinutes };
      }
      if (prev.start.enabled && prev.start.date && prev.start.time) {
        const computed = addMinutesToLocalMoment(
          {
            date: prev.start.date,
            time: prev.start.time,
            timeZone: prev.start.timeZone.trim() || null,
          },
          num,
        );
        if (computed) {
          return {
            ...prev,
            durationMinutes: String(num),
            end: {
              enabled: true,
              date: computed.date,
              time: computed.time,
              timeZone: computed.timeZone ?? prev.start.timeZone,
            },
          };
        }
      }
      return { ...prev, durationMinutes: String(num) };
    });
  };

  const clearPlannedDuration = () => {
    setDraft((prev) => ({
      ...prev,
      durationMinutes: "",
      end: prev.start.enabled ? { ...prev.end, enabled: false } : prev.end,
    }));
  };

  const handleAdjustFromPreview = (issue: NeighborScheduleIssue) => {
    const shift = issue.shortfallMinutes ?? issue.overlapMinutes;
    if (!shift || shift <= 0) {
      setShowExtendedSchedule(true);
      return;
    }
    setDraft((prev) => {
      if (!prev.start.enabled || !prev.start.date || !prev.start.time) return prev;
      const startMoment = {
        date: prev.start.date,
        time: prev.start.time,
        timeZone: prev.start.timeZone.trim() || null,
      };
      if (issue.direction === "previous") {
        const nextStart = addMinutesToLocalMoment(startMoment, shift);
        if (!nextStart) return prev;
        const nextEnd =
          prev.end.enabled && prev.end.date && prev.end.time
            ? addMinutesToLocalMoment(
                {
                  date: prev.end.date,
                  time: prev.end.time,
                  timeZone: prev.end.timeZone.trim() || null,
                },
                shift,
              )
            : null;
        return {
          ...prev,
          dayDate: nextStart.date,
          start: {
            ...prev.start,
            date: nextStart.date,
            time: nextStart.time,
            timeZone: nextStart.timeZone ?? prev.start.timeZone,
          },
          end: nextEnd
            ? {
                ...prev.end,
                date: nextEnd.date,
                time: nextEnd.time,
                timeZone: nextEnd.timeZone ?? prev.end.timeZone,
              }
            : prev.end,
        };
      }
      // Next neighbor conflict: shorten duration if possible, else pull start earlier.
      const currentDuration =
        prev.end.enabled && prev.end.date && prev.end.time
          ? computeDurationMinutes(startMoment, {
              date: prev.end.date,
              time: prev.end.time,
              timeZone: prev.end.timeZone.trim() || null,
            })
          : parsedDurationMinutes;
      if (currentDuration && currentDuration - shift >= 15) {
        const shorter = currentDuration - shift;
        const nextEnd = addMinutesToLocalMoment(startMoment, shorter);
        if (nextEnd) {
          return {
            ...prev,
            durationMinutes: String(shorter),
            end: {
              enabled: true,
              date: nextEnd.date,
              time: nextEnd.time,
              timeZone: nextEnd.timeZone ?? prev.start.timeZone,
            },
          };
        }
      }
      const earlierStart = addMinutesToLocalMoment(startMoment, -shift);
      if (!earlierStart) return prev;
      const earlierEnd =
        prev.end.enabled && prev.end.date && prev.end.time
          ? addMinutesToLocalMoment(
              {
                date: prev.end.date,
                time: prev.end.time,
                timeZone: prev.end.timeZone.trim() || null,
              },
              -shift,
            )
          : null;
      return {
        ...prev,
        dayDate: earlierStart.date,
        start: {
          ...prev.start,
          date: earlierStart.date,
          time: earlierStart.time,
          timeZone: earlierStart.timeZone ?? prev.start.timeZone,
        },
        end: earlierEnd
          ? {
              ...prev.end,
              date: earlierEnd.date,
              time: earlierEnd.time,
              timeZone: earlierEnd.timeZone ?? prev.end.timeZone,
            }
          : prev.end,
      };
    });
  };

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
      ...(key === "location" && (patch.name !== undefined || patch.latitude !== undefined || patch.longitude !== undefined)
        ? { savedPlaceId: null }
        : {}),
      [key]: {
        ...prev[key],
        ...(patch.latitude !== undefined || patch.longitude !== undefined
          ? { metadata: undefined }
          : {}),
        ...patch,
      },
    }));
  };

  const pickLocation = (
    key: "location" | "arrivalLocation",
    location: PinnedLocation,
    savedPlaceId: string | null = null,
  ) => {
    setDraft((prev) => ({
      ...prev,
      ...(key === "location" ? { savedPlaceId } : {}),
      [key]: locationToDraft(location),
      title:
        key === "location" &&
        (!prev.title.trim() || (mode === "create" && prev.title === prev.location.name))
          ? location.name.slice(0, 200)
          : prev.title,
    }));
  };

  const handleCategoryChange = (category: StopCategory) => {
    setDraft((prev) => {
      const next = { ...prev, category };
      if (category === "lodging" && !prev.end.enabled) {
        const checkoutDate = addDaysToIsoDate(prev.dayDate, 1) ?? prev.dayDate;
        next.end = {
          ...prev.end,
          date: prev.end.date > prev.dayDate ? prev.end.date : checkoutDate,
          time: prev.end.time || "11:00",
          timeZone: prev.end.timeZone || prev.start.timeZone || trip.homeTimeZone || "",
        };
      }
      return next;
    });
    setShowCategoryPicker(false);
    if (category === "flight" || category === "transit") {
      setShowArrivalLocation(true);
    }
  };

  const handleCustomAddressChange = (key: "location" | "arrivalLocation", raw: string) => {
    setDraft((prev) => {
      // Editing the location text replaces any previously attached pin and detaches
      // stale coordinates, address, provider metadata, and saved place identity.
      const nextLoc: LocationDraft = {
        name: raw,
        address: "",
        latitude: "",
        longitude: "",
        metadata: undefined,
      };
      return {
        ...prev,
        ...(key === "location" ? { savedPlaceId: null } : {}),
        [key]: nextLoc,
      };
    });
  };

  const handleCopySavedNote = () => {
    const savedNote = linkedSavedPlace?.notes?.trim();
    if (!savedNote) return;
    setDraft((prev) => {
      const existing = prev.notes.trim();
      if (!existing) return { ...prev, notes: savedNote };
      if (existing.includes(savedNote)) return prev;
      return { ...prev, notes: `${existing}\n${savedNote}` };
    });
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
              <button
                type="button"
                className="btn-link"
                onClick={() =>
                  setDraft((prev) => ({
                    ...prev,
                    [moment]: { ...prev[moment], timeZone: zone },
                  }))
                }
              >
                Use time zone for {moment === "start" ? "start" : "end"}
              </button>
            )}
          </div>
        )}
      </>
    );
  };

  const updateNewBooking = (clientKey: string, patch: Partial<BookingDraft>) => {
    setNewBookings((prev) =>
      prev.map((item) => (item.clientKey === clientKey ? { ...item, ...patch } : item)),
    );
  };

  const removeNewBooking = (clientKey: string) => {
    setNewBookings((prev) => prev.filter((item) => item.clientKey !== clientKey));
  };

  const toggleLinkedBooking = (bookingId: string) => {
    setLinkedBookingIds((prev) => {
      const next = new Set(prev);
      if (next.has(bookingId)) next.delete(bookingId);
      else next.add(bookingId);
      return next;
    });
  };

  const validateNewBookings = (): FieldError[] => {
    const errors: FieldError[] = [];
    newBookings.forEach((item, index) => {
      const provider = item.provider.trim();
      const referenceCode = item.referenceCode.trim();
      const url = item.url.trim();
      const notes = item.notes.trim();
      if (!provider && !referenceCode && !url && !notes) return;
      if (referenceCode.length > 120) {
        errors.push({
          field: `newBookings[${index}].referenceCode`,
          message: "Keep booking references under 120 characters.",
        });
      }
      if (url) {
        try {
          const parsed = new URL(url);
          if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
            errors.push({
              field: `newBookings[${index}].url`,
              message: "Booking URL must start with http:// or https://.",
            });
          }
        } catch {
          errors.push({
            field: `newBookings[${index}].url`,
            message: "Enter a valid URL starting with http:// or https://.",
          });
        }
      }
    });
    return errors;
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (saving || (conflict && !conflict.reloadedSnapshot)) return;
    setSubmitError(null);

    const parsed = parseStopDraft({ ...draft, bookings: [] });
    const bookingErrors = validateNewBookings();
    const allErrors = [...parsed.errors, ...bookingErrors];
    if (allErrors.length > 0) {
      if (allErrors.some((e) => e.field.includes("latitude") || e.field.includes("longitude"))) {
        setShowCoordinates(true);
      }
      setFieldErrors(allErrors);
      return;
    }
    setFieldErrors([]);
    setSaving(true);

    try {
      const shouldCreate = mode === "create" || Boolean(conflict?.deletedOnServer);
      const createBody = parsed.createPayload(baseRevision);
      const fullUpdate = parsed.updatePayload(baseRevision);
      const updateBody = original
        ? { ...changedDraftFields(fullUpdate, parseStopDraft({ ...original, bookings: [] }).updatePayload(baseRevision)), expectedRevision: baseRevision }
        : fullUpdate;
      // Do not overwrite independent trip bookings via legacy stop booking lists.
      delete createBody.bookings;
      delete updateBody.bookings;

      // Save the stop, link edits and new reservations under one revision. A failed
      // link or booking must never leave a second stop behind on a retry.
      const link = [...linkedBookingIds].filter(id => shouldCreate || !initialLinkedBookingIds.has(id));
      const unlink = shouldCreate ? [] : [...initialLinkedBookingIds].filter(id => !linkedBookingIds.has(id));
      const create = newBookings.map(item => ({
        provider: item.provider.trim() || undefined,
        referenceCode: item.referenceCode.trim() || undefined,
        url: item.url.trim() || undefined,
        notes: item.notes.trim() || undefined,
      })).filter(item => item.provider || item.referenceCode || item.url || item.notes);
      const bookingChanges = link.length || unlink.length || create.length ? { link, unlink, create } : undefined;
      const targetDayStops = (days.find((d) => d.date === createBody.dayDate)?.stops ?? []).filter(
        (s) => shouldCreate || s.id !== initialStop?.id,
      );
      if (shouldCreate && createBody.start && createBody.position == null) {
        createBody.position = chronologicalInsertIndex(targetDayStops, createBody.start);
      } else if (!shouldCreate && (updateBody.start || updateBody.dayDate)) {
        const latestStop = conflict?.serverStop ?? initialStop;
        const start = updateBody.start === undefined ? latestStop?.start : updateBody.start;
        if (start) {
          const targetDate = updateBody.dayDate ?? latestStop?.dayDate ?? createBody.dayDate;
          const targetStops = (days.find((d) => d.date === targetDate)?.stops ?? []).filter((s) => s.id !== initialStop?.id);
          updateBody.position = chronologicalInsertIndex(targetStops, start);
        }
      }
      const response = shouldCreate
        ? await api.createStop(trip.id, { ...createBody, bookingChanges })
        : await api.updateStop(trip.id, initialStop!.id, { ...updateBody, bookingChanges });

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
          setFieldErrors(error.fields.map(item => ({ ...item, field: item.field.replace(/^bookingChanges\.create/, "newBookings") })));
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
      const availableBookingIds = new Set((fresh.bookings ?? []).map((item) => item.id));
      if (matchingStop) {
        const latestLinks = new Set(
          (fresh.bookings ?? []).filter((item) => item.stopIds.includes(matchingStop.id)).map((item) => item.id),
        );
        const additions = [...linkedBookingIds].filter(
          (id) => !initialLinkedBookingIds.has(id) && availableBookingIds.has(id),
        );
        const removals = new Set([...initialLinkedBookingIds].filter((id) => !linkedBookingIds.has(id)));
        const rebased = new Set([...latestLinks, ...additions].filter((id) => !removals.has(id)));
        setInitialLinkedBookingIds(latestLinks);
        setLinkedBookingIds(rebased);
      } else {
        setInitialLinkedBookingIds(new Set());
        setLinkedBookingIds(new Set([...linkedBookingIds].filter((id) => availableBookingIds.has(id))));
      }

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
        const serverDraft = stopToDraft(matchingStop, fresh.trip.homeTimeZone ?? "");
        const serverLinks = new Set((fresh.bookings ?? []).filter((item) => item.stopIds.includes(matchingStop.id)).map((item) => item.id));
        setDraft(serverDraft);
        setOriginal(serverDraft);
        setInitialLinkedBookingIds(serverLinks);
        setLinkedBookingIds(serverLinks);
      } else {
        setDraft(createEmptyStopDraft(defaultDayDate || fresh.trip.startDate || "", fresh.trip.homeTimeZone ?? ""));
        setLinkedBookingIds(new Set());
      }
      setNewBookings([]);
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
        ? weekday
          ? `Add to ${weekday}`
          : "Add stop"
        : "Save stop";

  const startLabel = isTransport
    ? "Include departure time"
    : isLodging
      ? "Include check-in time"
      : "Include start time";
  const endLabel = isTransport
    ? "Include arrival time"
    : isLodging
      ? "Include check-out date & time"
      : "Include end time";

  return (
    <Modal
      title={mode === "create" ? "Add stop" : "Edit stop"}
      subtitle={mode === "edit" ? trip.title : undefined}
      onClose={saving ? () => undefined : onClose}
      size="wide"
      footer={
        <div className="dialog-actions">
          <button
            type="button"
            className="btn btn-secondary"
            onClick={handleCancel}
            disabled={saving}
          >
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className="btn btn-primary"
            disabled={saving || (Boolean(conflict) && !conflict?.reloadedSnapshot)}
          >
            {mode === "create" && <PlusIcon size={18} />}
            <span>{submitLabel}</span>
          </button>
        </div>
      }
    >
      <form
        id={formId}
        onSubmit={(e) => void handleSubmit(e)}
        className={`form-stack stop-editor ${mode === "create" ? "stop-create" : ""}`}
        noValidate
      >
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
                      : `Loaded rev ${conflict.reloadedSnapshot.trip.revision}. Compare the latest stop below. Saving reapplies your changed fields and booking links.`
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

        {/* Compact Category header bar (pre-selected before opening; switchable here) */}
        <div className="stop-category-bar">
          <span className="stop-category-current">
            <CategoryIcon category={draft.category} size={16} />
            <span>{STOP_CATEGORY_LABELS[draft.category]}</span>
          </span>
          <button
            type="button"
            className="btn-link"
            aria-expanded={showCategoryPicker}
            onClick={() => setShowCategoryPicker((prev) => !prev)}
          >
            {showCategoryPicker ? "Done" : "Change category"}
          </button>
        </div>

        {showCategoryPicker && (
          <div className="category-grid" role="radiogroup" aria-label="Stop category">
            {((VISIT_STOP_CATEGORIES as readonly StopCategory[]).includes(draft.category)
              ? VISIT_STOP_CATEGORIES
              : [...VISIT_STOP_CATEGORIES, draft.category]
            ).map((category) => {
              const selected = draft.category === category;
              return (
                <button
                  key={category}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  className={`category-pill ${selected ? "category-pill--selected" : ""}`}
                  onClick={() => handleCategoryChange(category)}
                >
                  <CategoryIcon category={category} size={18} />
                  <span>{STOP_CATEGORY_LABELS[category]}</span>
                </button>
              );
            })}
          </div>
        )}

        {/* Unified Place or address (search saved/live OR type any custom address directly) */}
        <fieldset className="form-section">
          <div className="form-section-header">
            <legend className="form-section-title">
              <MapPinIcon size={17} />
              <span>{isTransport ? "Departure & arrival places" : "Place or address"}</span>
            </legend>
            <div className="form-section-toggles">
              {!isTransport && (
                <button
                  type="button"
                  className="btn-link"
                  onClick={() => setShowArrivalLocation((v) => !v)}
                >
                  {showArrivalLocation ? "Hide arrival" : "+ Arrival"}
                </button>
              )}
              <button
                type="button"
                className="btn-link"
                onClick={() => setShowCoordinates((v) => !v)}
              >
                {showCoordinates ? "Hide coords" : "+ Coords"}
              </button>
            </div>
          </div>

          <LocationSearch
            api={api}
            capabilities={mapsConfig?.capabilities}
            scope={searchScope}
            bias={searchScope?.defaultArea?.center ?? coordinates(initialStop?.location) ?? searchBias}
            savedPlaces={savedPlaces}
            allowCustomInput
            hideLabel
            label={isTransport ? "Departure place or address" : "Place or address"}
            placeholder={
              isTransport
                ? "Search or type departure station, airport, or address"
                : "Search or type any place or address"
            }
            value={draft.location.name}
            onValueChange={(next) => handleCustomAddressChange("location", next)}
            onSelectSaved={(savedId) => {
              const found = savedPlaces.find((item) => item.id === savedId);
              if (found) pickLocation("location", found.location, found.id);
            }}
            onSelect={(location) => pickLocation("location", location, null)}
          />
          {(draft.location.address || (draft.location.latitude && draft.location.longitude)) && (
            <div className="selected-place-summary" role="status">
              <div className="selected-place-summary-copy">
                <strong>{draft.location.name}</strong>
                {draft.location.address && draft.location.address !== draft.location.name && (
                  <span>{draft.location.address}</span>
                )}
              </div>
              <button
                type="button"
                className="btn-link"
                onClick={() => handleCustomAddressChange("location", "")}
              >
                Clear place
              </button>
            </div>
          )}
          {linkedSavedPlace && <p className="field-hint">Linked to saved place: {linkedSavedPlace.location.name}</p>}
          {suggestZone("location", "start")}
          {errorFor("location") && (
            <p className="field-error" role="alert">
              {errorFor("location")}
            </p>
          )}
          {errorFor("location.name") && (
            <p className="field-error" role="alert">
              {errorFor("location.name")}
            </p>
          )}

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

          {showArrivalLocation && (
            <div className="sub-panel">
              <p className="sub-panel-title">Arrival place</p>
              <LocationSearch
                api={api}
                capabilities={mapsConfig?.capabilities}
                scope={searchScope}
                bias={searchScope?.defaultArea?.center ?? coordinates(initialStop?.arrivalLocation) ?? searchBias}
                savedPlaces={savedPlaces}
                allowCustomInput
                hideLabel
                label="Arrival place or address"
                placeholder="Search or type arrival station, airport, or address"
                value={draft.arrivalLocation.name}
                onValueChange={(next) => handleCustomAddressChange("arrivalLocation", next)}
                onSelectSaved={(savedId) => {
                  const found = savedPlaces.find((item) => item.id === savedId);
                  if (found) pickLocation("arrivalLocation", found.location);
                }}
                onSelect={(location) => pickLocation("arrivalLocation", location)}
              />
              {(draft.arrivalLocation.address ||
                (draft.arrivalLocation.latitude && draft.arrivalLocation.longitude)) && (
                <div className="selected-place-summary" role="status">
                  <div className="selected-place-summary-copy">
                    <strong>{draft.arrivalLocation.name}</strong>
                    {draft.arrivalLocation.address &&
                      draft.arrivalLocation.address !== draft.arrivalLocation.name && (
                        <span>{draft.arrivalLocation.address}</span>
                      )}
                  </div>
                  <button
                    type="button"
                    className="btn-link"
                    onClick={() => handleCustomAddressChange("arrivalLocation", "")}
                  >
                    Clear place
                  </button>
                </div>
              )}
              {suggestZone("arrivalLocation", "end")}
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

        {/* Stop title */}
        <div className="field">
          <label htmlFor={`${formId}-title`} className="field-label">
            Stop name <span className="required-mark">*</span>
          </label>
          <input
            id={`${formId}-title`}
            data-initial-focus
            type="text"
            className="input"
            value={draft.title}
            onChange={(e) => setDraft((prev) => ({ ...prev, title: e.target.value }))}
            placeholder={
              draft.category === "flight"
                ? "e.g. TP 1042 Lisbon to Tokyo"
                : draft.category === "transit"
                  ? "e.g. Porto to Lisbon train"
                  : draft.category === "lodging"
                    ? "e.g. Porto River Hotel"
                    : "e.g. Palácio da Bolsa"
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

        {/* Trip day picker & optional time */}
        <div className="field-grid-2">
          <div className="field">
            <label htmlFor={`${formId}-day`} className="field-label">
              Trip day <span className="required-mark">*</span>
            </label>
            {tripDaySlots.length > 0 ? (
              <select
                id={`${formId}-day`}
                className="input"
                value={draft.dayDate}
                aria-invalid={Boolean(errorFor("dayDate"))}
                onChange={(e) => {
                  const dayDate = e.target.value;
                  setDraft((prev) => ({
                    ...prev,
                    dayDate,
                    start:
                      prev.start.date === prev.dayDate ? { ...prev.start, date: dayDate } : prev.start,
                    end: prev.end.date === prev.dayDate ? { ...prev.end, date: dayDate } : prev.end,
                  }));
                }}
              >
                {!tripDaySlots.some((slot) => slot.date === draft.dayDate) && draft.dayDate && (
                  <option value={draft.dayDate}>{formatLocalDateLong(draft.dayDate)}</option>
                )}
                {tripDaySlots.map((slot) => (
                  <option key={slot.date} value={slot.date}>
                    {slot.dayNumber ? `Day ${slot.dayNumber} · ` : ""}
                    {formatLocalDateLong(slot.date)}
                  </option>
                ))}
              </select>
            ) : (
              <MomentField
                id={`${formId}-day`}
                type="date"
                aria-label="Itinerary day"
                value={draft.dayDate}
                required
                compactLabel={dateLabel || "Choose day"}
                aria-invalid={Boolean(errorFor("dayDate"))}
                onChange={(dayDate) =>
                  setDraft((prev) => ({
                    ...prev,
                    dayDate,
                    start:
                      prev.start.date === prev.dayDate ? { ...prev.start, date: dayDate } : prev.start,
                    end: prev.end.date === prev.dayDate ? { ...prev.end, date: dayDate } : prev.end,
                  }))
                }
              />
            )}
            {errorFor("dayDate") && (
              <p className="field-error" role="alert">
                {errorFor("dayDate")}
              </p>
            )}
          </div>

          <div className="field">
            <label htmlFor={`${formId}-time`} className="field-label">
              {isTransport ? "Departure time" : isLodging ? "Check-in time" : "Time (optional)"}
            </label>
            <MomentField
              id={`${formId}-time`}
              type="time"
              aria-label="Time of stop"
              value={draft.start.enabled ? draft.start.time : ""}
              compactLabel={
                draft.start.enabled && draft.start.time
                  ? draft.start.time
                  : "Optional"
              }
              onChange={(time) =>
                setDraft((prev) => {
                  const nextStart = {
                    ...prev.start,
                    time,
                    enabled: Boolean(time),
                    date: prev.start.date || prev.dayDate,
                    timeZone: prev.start.timeZone || trip.homeTimeZone || "",
                  };
                  const dur = Number(prev.durationMinutes.trim());
                  const hasValidDur =
                    prev.durationMinutes.trim() !== "" &&
                    Number.isInteger(dur) &&
                    dur >= 1 &&
                    dur <= 10080;
                  let nextEnd = prev.end;
                  if (time && hasValidDur) {
                    const computed = addMinutesToLocalMoment(
                      {
                        date: nextStart.date,
                        time,
                        timeZone: nextStart.timeZone.trim() || null,
                      },
                      dur,
                    );
                    if (computed) {
                      nextEnd = {
                        enabled: true,
                        date: computed.date,
                        time: computed.time,
                        timeZone: computed.timeZone ?? nextStart.timeZone,
                      };
                    }
                  }
                  return {
                    ...prev,
                    start: nextStart,
                    end: nextEnd,
                  };
                })
              }
            />
          </div>
        </div>

        {/* Planned duration & optional end/zone toggle for meals, activities, and flexible visits */}
        {!isLodging && (
          <div className="field">
            <div className="field-label-row">
              <label htmlFor={`${formId}-duration`} className="field-label">
                Duration (optional)
              </label>
              <div className="form-section-toggles">
                {draft.durationMinutes.trim() && (
                  <button
                    type="button"
                    className="btn-link"
                    onClick={clearPlannedDuration}
                  >
                    Clear duration
                  </button>
                )}
                {!isTransport && (
                  <button
                    type="button"
                    className="btn-link"
                    aria-expanded={showScheduleSection}
                    onClick={() => setShowExtendedSchedule((prev) => !prev)}
                  >
                    {showScheduleSection ? "Hide end time & zone" : "+ End time & time zone"}
                  </button>
                )}
              </div>
            </div>
            <div className="duration-presets-row">
              {VISIT_DURATION_PRESETS.map((minutes) => {
                const selected = parsedDurationMinutes === minutes;
                return (
                  <button
                    key={minutes}
                    type="button"
                    className={`pill tabular${selected ? " pill--selected" : ""}`}
                    aria-pressed={selected}
                    onClick={() => applyDurationMinutes(String(minutes))}
                  >
                    {formatVisitDuration(minutes)}
                  </button>
                );
              })}
              <input
                id={`${formId}-duration`}
                type="number"
                min={1}
                max={10080}
                step={1}
                className="input input--compact duration-custom-input tabular"
                aria-label="Duration in minutes"
                placeholder="Min"
                value={draft.durationMinutes}
                onChange={(e) => applyDurationMinutes(e.target.value)}
                aria-invalid={Boolean(errorFor("durationMinutes"))}
              />
            </div>
            <p className="field-hint">
              {draft.start.enabled && draft.start.time
                ? draft.end.enabled && draft.end.time
                  ? `Planned end: ${draft.end.date !== draft.dayDate ? `${draft.end.date} ` : ""}${draft.end.time}`
                  : "Pick a duration or set an explicit end time to verify travel fit with neighboring stops."
                : "You can save an expected duration even without a start time."}
            </p>
            {errorFor("durationMinutes") && (
              <p className="field-error" role="alert">
                {errorFor("durationMinutes")}
              </p>
            )}
          </div>
        )}

        {bookingTimingWarnings.length > 0 && (
          <FixedConfirmationShiftNotice
            title="Confirmed booking times stay preserved"
            warnings={bookingTimingWarnings}
          />
        )}

        {(neighborPreview.previousIssue || neighborPreview.nextIssue) && (
          <ScheduleImpactPreview
            preview={neighborPreview}
            keptIds={keptConflicts}
            onKeepConflict={(issueId) =>
              setKeptConflicts((prev) => new Set(prev).add(issueId))
            }
            onAdjustTime={handleAdjustFromPreview}
            onMoveStop={
              initialStop && onMoveStop
                ? () => {
                    onClose();
                    onMoveStop(initialStop);
                  }
                : undefined
            }
            onChangeMode={
              initialStop && onSetTravelMode
                ? (fromEndpoint, toEndpoint, nextMode, manualMinutes) =>
                    onSetTravelMode(fromEndpoint, nextMode, manualMinutes, toEndpoint)
                : undefined
            }
          />
        )}

        {/* Local times and time zones */}
        {showScheduleSection && (
        <fieldset className="form-section">
          <div className="form-section-header">
            <legend className="form-section-title">
              <ClockIcon size={17} />
              <span>
                {isTransport
                  ? "Departure & arrival times"
                  : isLodging
                    ? "Check-in & check-out"
                    : "Schedule details"}
              </span>
            </legend>
          </div>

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
                  <span>{startLabel}</span>
                </label>

                {draft.start.enabled && (
                  <div className="moment-fields">
                    <div className="field-grid-2">
                      <div className="field">
                        <label htmlFor={`${formId}-start-date`} className="field-label">
                          Local date
                        </label>
                        <MomentField
                          id={`${formId}-start-date`}
                          type="date"
                          value={draft.start.date}
                          onChange={(value) =>
                            setDraft((prev) => ({
                              ...prev,
                              start: { ...prev.start, date: value },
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
                        <MomentField
                          id={`${formId}-start-time`}
                          type="time"
                          value={draft.start.time}
                          onChange={(value) =>
                            setDraft((prev) => ({
                              ...prev,
                              start: { ...prev.start, time: value },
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
                        const defaultEndDate =
                          isLodging && draft.dayDate
                            ? addDaysToIsoDate(draft.dayDate, 1) ?? draft.dayDate
                            : draft.start.date || draft.dayDate;
                        setDraft((prev) => ({
                          ...prev,
                          end: {
                            ...prev.end,
                            enabled,
                            date: prev.end.date || defaultEndDate,
                            time: prev.end.time || (isLodging ? "11:00" : "10:30"),
                            timeZone:
                              prev.end.timeZone || prev.start.timeZone || trip.homeTimeZone || "",
                          },
                        }));
                      }}
                    />
                    <span>{endLabel}</span>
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
                      {isLodging ? "Check-out +1 night" : "Set arrival +1 day"}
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
                        <MomentField
                          id={`${formId}-end-date`}
                          type="date"
                          value={draft.end.date}
                          onChange={(value) =>
                            setDraft((prev) => {
                              const nextEnd = { ...prev.end, date: value };
                              const nextDur =
                                prev.start.enabled && prev.start.date && prev.start.time && value && nextEnd.time
                                  ? computeDurationMinutes(
                                      {
                                        date: prev.start.date,
                                        time: prev.start.time,
                                        timeZone: prev.start.timeZone.trim() || null,
                                      },
                                      {
                                        date: value,
                                        time: nextEnd.time,
                                        timeZone: nextEnd.timeZone.trim() || null,
                                      },
                                    )
                                  : null;
                              return {
                                ...prev,
                                end: nextEnd,
                                durationMinutes: nextDur != null ? String(nextDur) : prev.durationMinutes,
                              };
                            })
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
                        <MomentField
                          id={`${formId}-end-time`}
                          type="time"
                          value={draft.end.time}
                          onChange={(value) =>
                            setDraft((prev) => {
                              const nextEnd = { ...prev.end, time: value };
                              const nextDur =
                                prev.start.enabled && prev.start.date && prev.start.time && nextEnd.date && value
                                  ? computeDurationMinutes(
                                      {
                                        date: prev.start.date,
                                        time: prev.start.time,
                                        timeZone: prev.start.timeZone.trim() || null,
                                      },
                                      {
                                        date: nextEnd.date,
                                        time: value,
                                        timeZone: nextEnd.timeZone.trim() || null,
                                      },
                                    )
                                  : null;
                              return {
                                ...prev,
                                end: nextEnd,
                                durationMinutes: nextDur != null ? String(nextDur) : prev.durationMinutes,
                              };
                            })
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
                              <span>Same as start</span>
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
        )}

        {/* Link ticket / booking */}
        <fieldset className="form-section">
          <div className="form-section-header">
            <legend className="form-section-title">
              <TicketIcon size={17} />
              <span>Link ticket</span>
            </legend>
            <button
              type="button"
              className="btn btn-secondary btn-compact"
              onClick={() => setNewBookings((prev) => [...prev, createEmptyBookingDraft()])}
            >
              <PlusIcon size={16} />
              <span>Add reference</span>
            </button>
          </div>

          {tripBookings.length > 0 && (
            <ul className="booking-link-list" aria-label="Trip tickets and bookings">
              {tripBookings.map((booking) => {
                const checked = linkedBookingIds.has(booking.id);
                const ticketLabels = ticketLabelsByBookingId.get(booking.id) ?? [];
                const ticketSummary =
                  ticketLabels.length > 0
                    ? ticketLabels.length === 1
                      ? `Ticket: ${ticketLabels[0]}`
                      : `${ticketLabels.length} tickets (${ticketLabels.slice(0, 2).join(", ")}${ticketLabels.length > 2 ? "..." : ""})`
                    : null;
                return (
                  <li key={booking.id} className="booking-link-item">
                    <label className="checkbox-row booking-link-checkbox">
                      <input
                        type="checkbox"
                        checked={checked}
                        onChange={() => toggleLinkedBooking(booking.id)}
                      />
                      <span className="booking-link-copy">
                        <strong>{booking.title}</strong>
                        <span className="meta-text">
                          {[ticketSummary, booking.provider, booking.referenceCode]
                            .filter(Boolean)
                            .join(" · ")}
                        </span>
                      </span>
                    </label>
                    {onOpenBooking && (
                      <button
                        type="button"
                        className="btn-link"
                        onClick={() => {
                          onClose();
                          onOpenBooking(booking.id);
                        }}
                      >
                        <ExternalLinkIcon size={13} />
                        <span>Open</span>
                      </button>
                    )}
                  </li>
                );
              })}
            </ul>
          )}

          {tripBookings.length === 0 && newBookings.length === 0 && (
            <p className="field-hint">
              Link an existing ticket from the Tickets tab, or add a confirmation reference here.
              Tickets stay saved even if you remove this stop.
            </p>
          )}

          {newBookings.length > 0 && (
            <div className="booking-draft-list">
              {newBookings.map((booking, index) => (
                <div key={booking.clientKey} className="booking-draft-card">
                  <div className="booking-draft-header">
                    <span className="booking-draft-badge">New booking {index + 1}</span>
                    <button
                      type="button"
                      className="btn btn-ghost-danger btn-compact"
                      onClick={() => removeNewBooking(booking.clientKey)}
                      aria-label={`Remove new booking ${index + 1}`}
                    >
                      <TrashIcon size={15} />
                      <span>Remove</span>
                    </button>
                  </div>

                  <div className="field-grid-2">
                    <div className="field">
                      <label htmlFor={`${formId}-bk-ref-${index}`} className="field-label">
                        Reference code
                      </label>
                      <input
                        id={`${formId}-bk-ref-${index}`}
                        type="text"
                        className="input mono-input"
                        value={booking.referenceCode}
                        onChange={(e) =>
                          updateNewBooking(booking.clientKey, { referenceCode: e.target.value })
                        }
                        placeholder="e.g. ZX94KP"
                        maxLength={120}
                      />
                      {errorFor(`newBookings[${index}].referenceCode`) && (
                        <p className="field-error" role="alert">
                          {errorFor(`newBookings[${index}].referenceCode`)}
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
                          updateNewBooking(booking.clientKey, { provider: e.target.value })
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
                        onChange={(e) =>
                          updateNewBooking(booking.clientKey, { url: e.target.value })
                        }
                        placeholder="https://..."
                        maxLength={2048}
                      />
                      {errorFor(`newBookings[${index}].url`) && (
                        <p className="field-error" role="alert">
                          {errorFor(`newBookings[${index}].url`)}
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
                          updateNewBooking(booking.clientKey, { notes: e.target.value })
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

        {/* Visit Notes - last input in the form */}
        <div className="field">
          <div className="field-label-row">
            <label htmlFor={`${formId}-notes`} className="field-label">
              Notes
            </label>
            {linkedSavedPlace?.notes && (
              <button
                type="button"
                className="btn-link"
                onClick={handleCopySavedNote}
              >
                <CopyIcon size={14} />
                <span>Copy saved note</span>
              </button>
            )}
          </div>
          <textarea
            id={`${formId}-notes`}
            className="textarea"
            rows={3}
            value={draft.notes}
            onChange={(e) => setDraft((prev) => ({ ...prev, notes: e.target.value }))}
            placeholder="Meeting point, entrance, or reminders..."
            maxLength={10000}
          />
          <p className="field-hint">
            Visible to all trip members.
          </p>
          {errorFor("notes") && (
            <p className="field-error" role="alert">
              {errorFor("notes")}
            </p>
          )}
        </div>
      </form>
    </Modal>
  );
}
