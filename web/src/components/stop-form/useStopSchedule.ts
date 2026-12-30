import { useMemo, type Dispatch, type SetStateAction } from "react";
import type {
  ItineraryStop,
  TravelLegPreference,
  Trip,
  TripBooking,
  TripSnapshot,
} from "../../api/types";
import { chronologicalInsertIndex, formatStopSchedule } from "../../lib/dates";
import { parseStopDraft, type StopDraft } from "../../lib/drafts";
import {
  addMinutesToLocalMoment,
  computeDurationMinutes,
  getBookedStopIdSet,
  previewCandidateNeighbors,
  resolveEffectiveEndMoment,
  type NeighborScheduleIssue,
} from "../../lib/schedulePlanning";
import { useCandidateTravel } from "../../lib/useCandidateTravel";
import type { EstimatePreviewLegs } from "../../lib/useDayTravel";

interface UseStopScheduleProps {
  draft: StopDraft;
  tripBookings: TripBooking[];
  linkedBookingIds: Set<string>;
  initialStop: ItineraryStop | undefined;
  trip: Trip;
  days: TripSnapshot["days"];
  travelPreferences: readonly TravelLegPreference[] | undefined;
  estimatePreviewLegs: EstimatePreviewLegs | undefined;
  scheduleSnapshot: TripSnapshot | undefined;
  mode: "create" | "edit";
  original: StopDraft | null;
  preferredPosition?: number;
  setDraft: Dispatch<SetStateAction<StopDraft>>;
  setShowExtendedSchedule: Dispatch<SetStateAction<boolean>>;
}

export function useStopSchedule({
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
  preferredPosition,
  setDraft,
  setShowExtendedSchedule,
}: UseStopScheduleProps) {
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

  const candidate = useMemo<ItineraryStop>(() => {
    const parsed = parseStopDraft({ ...draft, bookings: [] }).createPayload(0);
    return {
      start: parsed.start,
      end: parsed.end,
      durationMinutes: parsed.durationMinutes,
      location: parsed.location,
      arrivalLocation: parsed.arrivalLocation,
      savedPlaceId: parsed.savedPlaceId,
      notes: parsed.notes,
      id: initialStop?.id ?? "draft-candidate",
      tripId: trip.id,
      dayDate: draft.dayDate,
      position: initialStop?.position ?? 0,
      category: draft.category,
      title: draft.title.trim() || "This visit",
      bookings: initialStop?.bookings ?? [],
      createdAt: initialStop?.createdAt ?? "",
      updatedAt: initialStop?.updatedAt ?? "",
    };
  }, [draft, initialStop, trip.id]);
  const plannedEnd = resolveEffectiveEndMoment(candidate);
  const targetDayStops =
    days.find((day) => day.date === draft.dayDate)?.stops ?? [];
  const others = targetDayStops.filter((stop) => stop.id !== candidate.id);
  const sameDay = initialStop?.dayDate === candidate.dayDate;
  const startChanged =
    candidate.start != null &&
    JSON.stringify(candidate.start) !== JSON.stringify(initialStop?.start);
  const position = preferredPosition ?? (
    candidate.start && (startChanged || !sameDay)
      ? chronologicalInsertIndex(others, candidate.start)
      : sameDay
        ? (initialStop?.position ?? others.length)
        : others.length);
  const previewLegs = useCandidateTravel(
    candidate,
    targetDayStops,
    days,
    position,
    travelPreferences,
    estimatePreviewLegs,
    scheduleSnapshot,
  );
  const neighborPreview = previewCandidateNeighbors({
    candidate,
    targetDayStops,
    allDays: days,
    snapshot: scheduleSnapshot,
    explicitPosition: position,
    travelLegsByKey: previewLegs ?? new Map(),
    preferences: travelPreferences,
    bookedStopIds,
    tripHomeTimeZone: trip.homeTimeZone,
  });

  const bookingTimingWarnings = useMemo(() => {
    if (mode !== "edit" || !initialStop || !original) return [];
    const hasLinked =
      linkedBookingIds.size > 0 || initialStop.bookings.length > 0;
    if (!hasLinked) return [];
    const changedTiming =
      draft.dayDate !== original.dayDate ||
      JSON.stringify(draft.start) !== JSON.stringify(original.start) ||
      JSON.stringify(draft.end) !== JSON.stringify(original.end);
    if (!changedTiming) return [];
    return [
      "Changing dates or times on this stop updates your itinerary plan only. Confirmed booking times and tickets stay preserved unless you edit the booking directly.",
    ];
  }, [
    mode,
    initialStop,
    original,
    linkedBookingIds.size,
    draft.dayDate,
    draft.start,
    draft.end,
  ]);

  const applyDurationMinutes = (durationMinutes: string) => {
    setDraft((prev) => ({
      ...prev,
      durationMinutes,
      end: durationMinutes.trim() ? { ...prev.end, enabled: false } : prev.end,
    }));
  };

  const clearPlannedDuration = () =>
    setDraft((prev) => ({ ...prev, durationMinutes: "" }));

  const handleAdjustFromPreview = (issue: NeighborScheduleIssue) => {
    const shift = issue.shortfallMinutes ?? issue.overlapMinutes;
    if (!shift || shift <= 0) {
      setShowExtendedSchedule(true);
      return;
    }
    setDraft((prev) => {
      if (!prev.start.enabled || !prev.start.date || !prev.start.time)
        return prev;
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
            durationMinutes: prev.end.enabled ? "" : String(shorter),
            end: {
              enabled: prev.end.enabled,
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

  return {
    schedulePreview,
    parsedDurationMinutes,
    plannedEnd,
    neighborPreview,
    bookingTimingWarnings,
    applyDurationMinutes,
    clearPlannedDuration,
    handleAdjustFromPreview,
  };
}
