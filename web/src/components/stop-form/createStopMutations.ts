import type { Dispatch, FormEvent, SetStateAction } from "react";
import type { ApiClient } from "../../api/client";
import { isApiError, isStaleRevisionError } from "../../api/client";
import type {
  FieldError,
  ItineraryStop,
  TravelLegMode,
  Trip,
  TripSnapshot,
} from "../../api/types";
import { chronologicalInsertIndex } from "../../lib/dates";
import { exploreGapPosition, type ExploreGapVisit } from "../../lib/exploreGaps";
import {
  changedDraftFields,
  clearDraftBackup,
  createEmptyStopDraft,
  parseStopDraft,
  stopToDraft,
  type BookingDraft,
  type StopDraft,
} from "../../lib/drafts";
import type { StopConflictState } from "./types";

interface CreateStopMutationsOptions {
  onTravelPreferenceSaved: ((snapshot: TripSnapshot) => void) | undefined;
  saving: boolean;
  setSaving: Dispatch<SetStateAction<boolean>>;
  setSubmitError: Dispatch<SetStateAction<string | null>>;
  api: ApiClient;
  trip: Trip;
  baseRevision: number;
  setBaseRevision: Dispatch<SetStateAction<number>>;
  setConflict: Dispatch<SetStateAction<StopConflictState | null>>;
  newBookings: BookingDraft[];
  conflict: StopConflictState | null;
  draft: StopDraft;
  setShowCoordinates: Dispatch<SetStateAction<boolean>>;
  setFieldErrors: Dispatch<SetStateAction<FieldError[]>>;
  mode: "create" | "edit";
  original: StopDraft | null;
  linkedBookingIds: Set<string>;
  initialLinkedBookingIds: Set<string>;
  days: TripSnapshot["days"];
  initialStop: ItineraryStop | undefined;
  backupKey: string;
  onSaved: (snapshot: TripSnapshot, savedStop: ItineraryStop) => void;
  setReloading: Dispatch<SetStateAction<boolean>>;
  onReloadLatest: () => Promise<TripSnapshot | null>;
  setInitialLinkedBookingIds: Dispatch<SetStateAction<Set<string>>>;
  setLinkedBookingIds: Dispatch<SetStateAction<Set<string>>>;
  onClose: () => void;
  setDraft: Dispatch<SetStateAction<StopDraft>>;
  setOriginal: Dispatch<SetStateAction<StopDraft | null>>;
  defaultDayDate: string;
  initialPosition: number | undefined;
  gapVisit?: ExploreGapVisit;
  setNewBookings: Dispatch<SetStateAction<BookingDraft[]>>;
}

export function createStopMutations({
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
}: CreateStopMutationsOptions) {
  async function savePreviewMode(
    fromEndpoint: string,
    toEndpoint: string,
    mode: TravelLegMode,
    manualDurationMinutes?: number | null,
  ) {
    if (!onTravelPreferenceSaved || saving) return;
    setSaving(true);
    setSubmitError(null);
    try {
      const updated = await api.upsertTravelLegPreference(trip.id, {
        expectedRevision: baseRevision,
        fromEndpoint,
        toEndpoint,
        mode,
        manualDurationMinutes,
      });
      setBaseRevision(updated.trip.revision);
      onTravelPreferenceSaved(updated);
    } catch (error) {
      if (isStaleRevisionError(error)) {
        setConflict({
          expectedRevision: baseRevision,
          currentRevision: error.currentRevision,
          reloadedSnapshot: null,
          serverStop: null,
          deletedOnServer: false,
        });
      }
      setSubmitError(
        isApiError(error) ? error.message : "Could not save travel mode.",
      );
    } finally {
      setSaving(false);
    }
  }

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
      if (
        allErrors.some(
          (e) => e.field.includes("latitude") || e.field.includes("longitude"),
        )
      ) {
        setShowCoordinates(true);
      }
      setFieldErrors(allErrors);
      return;
    }
    setFieldErrors([]);
    setSaving(true);

    try {
      const shouldCreate =
        mode === "create" || Boolean(conflict?.deletedOnServer);
      const createBody = parsed.createPayload(baseRevision);
      const fullUpdate = parsed.updatePayload(baseRevision);
      const updateBody = original
        ? {
            ...changedDraftFields(
              fullUpdate,
              parseStopDraft({ ...original, bookings: [] }).updatePayload(
                baseRevision,
              ),
            ),
            expectedRevision: baseRevision,
          }
        : fullUpdate;
      // Do not overwrite independent trip bookings via legacy stop booking lists.
      delete createBody.bookings;
      delete updateBody.bookings;

      // Save the stop, link edits and new reservations under one revision. A failed
      // link or booking must never leave a second stop behind on a retry.
      const link = [...linkedBookingIds].filter(
        (id) => shouldCreate || !initialLinkedBookingIds.has(id),
      );
      const unlink = shouldCreate
        ? []
        : [...initialLinkedBookingIds].filter(
            (id) => !linkedBookingIds.has(id),
          );
      const create = newBookings
        .map((item) => ({
          provider: item.provider.trim() || undefined,
          referenceCode: item.referenceCode.trim() || undefined,
          url: item.url.trim() || undefined,
          notes: item.notes.trim() || undefined,
        }))
        .filter(
          (item) =>
            item.provider || item.referenceCode || item.url || item.notes,
        );
      const bookingChanges =
        link.length || unlink.length || create.length
          ? { link, unlink, create }
          : undefined;
      const currentDays = conflict?.reloadedSnapshot?.days ?? days;
      const targetDayStops = (
        currentDays.find((d) => d.date === createBody.dayDate)?.stops ?? []
      ).filter((s) => shouldCreate || s.id !== initialStop?.id);
      if (shouldCreate && gapVisit && createBody.dayDate === gapVisit.anchor.date) {
        const position = exploreGapPosition(currentDays, gapVisit.anchor);
        if (position === undefined) {
          setSubmitError("The visits for this gap are no longer adjacent. Choose another day or reopen the gap from Plan.");
          return;
        }
        createBody.position = position;
      } else if (shouldCreate && !createBody.start && createBody.dayDate === defaultDayDate && initialPosition !== undefined) {
        createBody.position = Math.min(initialPosition, targetDayStops.length);
      }
      if (shouldCreate && createBody.start && createBody.position == null) {
        createBody.position = chronologicalInsertIndex(
          targetDayStops,
          createBody.start,
        );
      } else if (!shouldCreate && (updateBody.start || updateBody.dayDate)) {
        const latestStop = conflict?.serverStop ?? initialStop;
        const start =
          updateBody.start === undefined ? latestStop?.start : updateBody.start;
        if (start) {
          const targetDate =
            updateBody.dayDate ?? latestStop?.dayDate ?? createBody.dayDate;
          const targetStops = (
            days.find((d) => d.date === targetDate)?.stops ?? []
          ).filter((s) => s.id !== initialStop?.id);
          updateBody.position = chronologicalInsertIndex(targetStops, start);
        }
      }
      const response = shouldCreate
        ? await api.createStop(trip.id, { ...createBody, bookingChanges })
        : await api.updateStop(trip.id, initialStop!.id, {
            ...updateBody,
            bookingChanges,
          });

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
          setFieldErrors(
            error.fields.map((item) => ({
              ...item,
              field: item.field.replace(
                /^bookingChanges\.create/,
                "newBookings",
              ),
            })),
          );
        }
        setSubmitError(error.message);
      } else {
        setSubmitError(
          "Could not save this stop. Your draft is still here - try again.",
        );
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
          ? (fresh.days
              .flatMap((d) => d.stops)
              .find((s) => s.id === initialStop.id) ?? null)
          : null;
      const availableBookingIds = new Set(
        (fresh.bookings ?? []).map((item) => item.id),
      );
      if (matchingStop) {
        const latestLinks = new Set(
          (fresh.bookings ?? [])
            .filter((item) => item.stopIds.includes(matchingStop.id))
            .map((item) => item.id),
        );
        const additions = [...linkedBookingIds].filter(
          (id) =>
            !initialLinkedBookingIds.has(id) && availableBookingIds.has(id),
        );
        const removals = new Set(
          [...initialLinkedBookingIds].filter(
            (id) => !linkedBookingIds.has(id),
          ),
        );
        const rebased = new Set(
          [...latestLinks, ...additions].filter((id) => !removals.has(id)),
        );
        setInitialLinkedBookingIds(latestLinks);
        setLinkedBookingIds(rebased);
      } else {
        setInitialLinkedBookingIds(new Set());
        setLinkedBookingIds(
          new Set(
            [...linkedBookingIds].filter((id) => availableBookingIds.has(id)),
          ),
        );
      }

      setBaseRevision(fresh.trip.revision);
      setConflict((prev) =>
        prev
          ? {
              ...prev,
              currentRevision: fresh.trip.revision,
              reloadedSnapshot: fresh,
              serverStop: matchingStop,
              deletedOnServer:
                mode === "edit" && Boolean(initialStop) && !matchingStop,
            }
          : null,
      );
    } catch (error) {
      setSubmitError(
        isApiError(error)
          ? error.message
          : "Could not reload the latest trip itinerary.",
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

      if (gapVisit) {
        clearDraftBackup(backupKey);
        onClose();
        return;
      }

      if (mode === "edit" && initialStop) {
        const matchingStop =
          fresh.days
            .flatMap((d) => d.stops)
            .find((s) => s.id === initialStop.id) ?? null;
        if (!matchingStop) {
          clearDraftBackup(backupKey);
          onClose();
          return;
        }
        const serverDraft = stopToDraft(
          matchingStop,
          fresh.trip.homeTimeZone ?? "",
        );
        const serverLinks = new Set(
          (fresh.bookings ?? [])
            .filter((item) => item.stopIds.includes(matchingStop.id))
            .map((item) => item.id),
        );
        setDraft(serverDraft);
        setOriginal(serverDraft);
        setInitialLinkedBookingIds(serverLinks);
        setLinkedBookingIds(serverLinks);
      } else {
        setDraft(
          createEmptyStopDraft(
            defaultDayDate || fresh.trip.startDate || "",
            fresh.trip.homeTimeZone ?? "",
          ),
        );
        setLinkedBookingIds(new Set());
      }
      setNewBookings([]);
      setBaseRevision(fresh.trip.revision);
      setConflict(null);
      setFieldErrors([]);
    } catch (error) {
      setSubmitError(
        isApiError(error)
          ? error.message
          : "Could not reload the latest trip itinerary.",
      );
    } finally {
      setReloading(false);
    }
  };

  return {
    savePreviewMode,
    handleSubmit,
    handleReloadKeepDraft,
    handleDiscardAndReload,
  };
}
