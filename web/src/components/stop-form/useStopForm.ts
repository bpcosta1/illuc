import { useEffect, useId, useMemo, useState } from "react";
import type {
  FieldError,
  ItineraryStop,
  PinnedLocation,
  SavedPlace,
  StopCategory,
  TravelLegPreference,
  Trip,
  TripBooking,
  TripSnapshot,
} from "../../api/types";
import { useAuth } from "../../lib/auth";
import { buildTripDaySlots } from "../../lib/dates";
import {
  clearDraftBackup,
  createEmptyStopDraft,
  loadDraftBackup,
  locationToDraft,
  saveDraftBackup,
  stopToDraft,
  type BookingDraft,
  type StopDraft,
} from "../../lib/drafts";
import type { EstimatePreviewLegs } from "../../lib/useDayTravel";
import { exploreGapPosition, type ExploreGapVisit } from "../../lib/exploreGaps";
import { createStopBookingActions } from "./createStopBookingActions";
import { createStopDraftActions } from "./createStopDraftActions";
import { createStopMutations } from "./createStopMutations";
import type { StopConflictState, StopDraftBackup } from "./types";
import { useStopSchedule } from "./useStopSchedule";
import { useStopTicketLabels } from "./useStopTicketLabels";

interface UseStopFormProps {
  mode: "create" | "edit";
  initialStop: ItineraryStop | undefined;
  trip: Trip;
  defaultDayDate: string;
  defaultCategory: StopCategory | undefined;
  initialLocation: PinnedLocation | undefined;
  initialSavedPlaceId: string | null | undefined;
  initialPosition: number | undefined;
  gapVisit?: ExploreGapVisit;
  tripBookings: TripBooking[];
  revealCoordinates: boolean | undefined;
  savedPlaces: SavedPlace[];
  days: TripSnapshot["days"];
  travelPreferences: readonly TravelLegPreference[] | undefined;
  estimatePreviewLegs: EstimatePreviewLegs | undefined;
  scheduleSnapshot: TripSnapshot | undefined;
  onTravelPreferenceSaved: ((snapshot: TripSnapshot) => void) | undefined;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot, savedStop: ItineraryStop) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

export function useStopForm({
  mode,
  initialStop,
  trip,
  defaultDayDate,
  defaultCategory,
  initialLocation,
  initialSavedPlaceId,
  initialPosition,
  gapVisit,
  tripBookings,
  revealCoordinates,
  savedPlaces,
  days,
  travelPreferences,
  estimatePreviewLegs,
  scheduleSnapshot,
  onTravelPreferenceSaved,
  onClose,
  onSaved,
  onReloadLatest,
}: UseStopFormProps) {
  const { api, user } = useAuth();
  const formId = useId();
  const backupKey =
    mode === "edit" && initialStop
      ? `illuc.draft.stop.${user?.id ?? "local"}.${trip.id}.${initialStop.id}`
      : gapVisit
        ? `illuc.draft.stop.${user?.id ?? "local"}.${trip.id}.gap.${gapVisit.anchor.afterStopId}.${gapVisit.anchor.beforeStopId}.${initialLocation?.latitude}.${initialLocation?.longitude}`
        : `illuc.draft.stop.${user?.id ?? "local"}.${trip.id}.new`;
  const [backup] = useState(() => loadDraftBackup<StopDraftBackup>(backupKey));
  const [original, setOriginal] = useState(
    () =>
      backup?.original ??
      (initialStop ? stopToDraft(initialStop, trip.homeTimeZone ?? "") : null),
  );

  const [draft, setDraft] = useState<StopDraft>(() => {
    const restored = backup?.draft;
    if (restored) return restored;
    const base =
      mode === "edit" && initialStop
        ? stopToDraft(initialStop, trip.homeTimeZone ?? "")
        : createEmptyStopDraft(
            defaultDayDate || trip.startDate || "",
            trip.homeTimeZone ?? "",
          );
    if (gapVisit) {
      base.durationMinutes = String(gapVisit.durationMinutes);
      if (gapVisit.start) {
        base.start = { ...gapVisit.start, enabled: true, timeZone: gapVisit.start.timeZone ?? "" };
      }
    }
    const withCategory =
      mode === "create" && defaultCategory
        ? {
            ...base,
            category:
              defaultCategory === "other" ? "activity" : defaultCategory,
          }
        : {
            ...base,
            category: base.category === "other" ? "activity" : base.category,
          };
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
      tripBookings
        .filter((booking) => booking.stopIds.includes(initialStop.id))
        .map((b) => b.id),
    );
  });

  const [linkedBookingIds, setLinkedBookingIds] = useState<Set<string>>(
    () => new Set(backup?.linkedBookingIds ?? initialLinkedBookingIds),
  );
  const [newBookings, setNewBookings] = useState<BookingDraft[]>(
    backup?.newBookings ?? [],
  );
  const { ticketLabelsByBookingId } = useStopTicketLabels({
    tripBookings,
    api,
    trip,
  });

  const isTransport =
    draft.category === "flight" || draft.category === "transit";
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
    () =>
      isTransport ||
      isLodging ||
      hasExistingEndOrCustomZone ||
      Boolean(draft.end.enabled),
  );
  const showScheduleSection =
    isTransport || isLodging || showExtendedSchedule || draft.end.enabled;
  const [keptConflicts, setKeptConflicts] = useState<Set<string>>(
    () => new Set(),
  );

  const selectedDate = draft.dayDate
    ? new Date(draft.dayDate + "T00:00:00Z")
    : null;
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

  const [baseRevision, setBaseRevision] = useState<number>(
    backup?.baseRevision ?? trip.revision,
  );
  const [fieldErrors, setFieldErrors] = useState<FieldError[]>([]);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [conflict, setConflict] = useState<StopConflictState | null>(() =>
    backup && backup.baseRevision !== trip.revision
      ? {
          expectedRevision: backup.baseRevision,
          currentRevision: trip.revision,
          reloadedSnapshot: null,
          serverStop: initialStop ?? null,
          deletedOnServer: false,
        }
      : null,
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
      draft,
      original,
      baseRevision,
      newBookings,
      initialLinkedBookingIds: [...initialLinkedBookingIds],
      linkedBookingIds: [...linkedBookingIds],
    });
  }, [
    backupKey,
    draft,
    original,
    baseRevision,
    newBookings,
    initialLinkedBookingIds,
    linkedBookingIds,
  ]);

  const linkedSavedPlace = useMemo(
    () =>
      draft.savedPlaceId
        ? savedPlaces.find((item) => item.id === draft.savedPlaceId)
        : undefined,
    [draft.savedPlaceId, savedPlaces],
  );

  const errorFor = (field: string): string | undefined =>
    fieldErrors.find((item) => item.field === field)?.message;

  const {
    schedulePreview,
    parsedDurationMinutes,
    plannedEnd,
    neighborPreview,
    bookingTimingWarnings,
    applyDurationMinutes,
    clearPlannedDuration,
    handleAdjustFromPreview,
  } = useStopSchedule({
    draft,
    tripBookings,
    linkedBookingIds,
    initialStop,
    trip,
    days,
    travelPreferences,
    estimatePreviewLegs,
    scheduleSnapshot,
    mode,
    original,
    preferredPosition: gapVisit && draft.dayDate === gapVisit.anchor.date
      ? exploreGapPosition(days, gapVisit.anchor)
      : undefined,
    setDraft,
    setShowExtendedSchedule,
  });

  const handleCancel = () => {
    clearDraftBackup(backupKey);
    onClose();
  };

  const {
    updateLocation,
    pickLocation,
    handleCategoryChange,
    handleCustomAddressChange,
    handleCopySavedNote,
  } = createStopDraftActions({
    setDraft,
    mode,
    trip,
    setShowCategoryPicker,
    setShowArrivalLocation,
    linkedSavedPlace,
  });

  const { updateNewBooking, removeNewBooking, toggleLinkedBooking } =
    createStopBookingActions({
      setNewBookings,
      setLinkedBookingIds,
    });

  const {
    savePreviewMode,
    handleSubmit,
    handleReloadKeepDraft,
    handleDiscardAndReload,
  } = createStopMutations({
    onTravelPreferenceSaved,
    saving,
    setSaving,
    setSubmitError,
    api,
    trip,
    baseRevision,
    setBaseRevision,
    setConflict,
    newBookings,
    conflict,
    draft,
    setShowCoordinates,
    setFieldErrors,
    mode,
    original,
    linkedBookingIds,
    initialLinkedBookingIds,
    days,
    initialStop,
    backupKey,
    onSaved,
    setReloading,
    onReloadLatest,
    setInitialLinkedBookingIds,
    setLinkedBookingIds,
    onClose,
    setDraft,
    setOriginal,
    defaultDayDate,
    initialPosition,
    gapVisit,
    setNewBookings,
  });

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

  return {
    api,
    formId,
    draft,
    setDraft,
    linkedBookingIds,
    newBookings,
    setNewBookings,
    ticketLabelsByBookingId,
    isTransport,
    isLodging,
    tripDaySlots,
    showCategoryPicker,
    setShowCategoryPicker,
    showCoordinates,
    setShowCoordinates,
    showArrivalLocation,
    setShowArrivalLocation,
    setShowExtendedSchedule,
    showScheduleSection,
    keptConflicts,
    setKeptConflicts,
    dateLabel,
    baseRevision,
    submitError,
    conflict,
    saving,
    reloading,
    linkedSavedPlace,
    errorFor,
    schedulePreview,
    parsedDurationMinutes,
    plannedEnd,
    neighborPreview,
    savePreviewMode,
    bookingTimingWarnings,
    applyDurationMinutes,
    clearPlannedDuration,
    handleAdjustFromPreview,
    handleCancel,
    updateLocation,
    pickLocation,
    handleCategoryChange,
    handleCustomAddressChange,
    handleCopySavedNote,
    updateNewBooking,
    removeNewBooking,
    toggleLinkedBooking,
    handleSubmit,
    handleReloadKeepDraft,
    handleDiscardAndReload,
    submitLabel,
    startLabel,
    endLabel,
  };
}
