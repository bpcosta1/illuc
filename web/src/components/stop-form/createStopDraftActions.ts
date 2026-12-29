import type { Dispatch, SetStateAction } from "react";
import type {
  PinnedLocation,
  SavedPlace,
  StopCategory,
  Trip,
} from "../../api/types";
import { addDaysToIsoDate } from "../../lib/dates";
import {
  locationToDraft,
  type LocationDraft,
  type StopDraft,
} from "../../lib/drafts";

interface CreateStopDraftActionsOptions {
  setDraft: Dispatch<SetStateAction<StopDraft>>;
  mode: "create" | "edit";
  trip: Trip;
  setShowCategoryPicker: Dispatch<SetStateAction<boolean>>;
  setShowArrivalLocation: Dispatch<SetStateAction<boolean>>;
  linkedSavedPlace: SavedPlace | undefined;
}

export function createStopDraftActions({
  setDraft,
  mode,
  trip,
  setShowCategoryPicker,
  setShowArrivalLocation,
  linkedSavedPlace,
}: CreateStopDraftActionsOptions) {
  const updateLocation = (
    key: "location" | "arrivalLocation",
    patch: Partial<LocationDraft>,
  ) => {
    setDraft((prev) => ({
      ...prev,
      ...(key === "location" &&
      (patch.name !== undefined ||
        patch.latitude !== undefined ||
        patch.longitude !== undefined)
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
        (!prev.title.trim() ||
          (mode === "create" && prev.title === prev.location.name))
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
          timeZone:
            prev.end.timeZone || prev.start.timeZone || trip.homeTimeZone || "",
        };
      }
      return next;
    });
    setShowCategoryPicker(false);
    if (category === "flight" || category === "transit") {
      setShowArrivalLocation(true);
    }
  };

  const handleCustomAddressChange = (
    key: "location" | "arrivalLocation",
    raw: string,
  ) => {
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

  return {
    updateLocation,
    pickLocation,
    handleCategoryChange,
    handleCustomAddressChange,
    handleCopySavedNote,
  };
}
