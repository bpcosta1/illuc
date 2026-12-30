import type { Dispatch,RefObject,SetStateAction } from "react";
import type { IllucApiClient } from "../../../api/client";
import type {
MapsConfig,
PinnedLocation,
PlaceCollection,
SavedPlace,
TripSnapshot,
} from "../../../api/types";
import { formatLocalDateLong,type TripDaySlot } from "../../../lib/dates";
import type { PoiVisual } from "../../../lib/mapPoi";
import {
findExistingSavedPlace,
type PlannedPlaceMatch,
} from "../../../lib/savedPlaces";
import type { TripWrite } from "../../maps/tripWrite";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import type { MapPlaceSelection,PlaceToast } from "./types";

interface CreatePlanSavedPlaceActionsProps {
  place: PinnedLocation | undefined;
  canEdit: boolean;
  online: TripPlanWorkspaceProps["online"];
  busy: boolean;
  capabilities: MapsConfig["capabilities"] | undefined;
  savedPlaces: SavedPlace[];
  setSelectedPlace: Dispatch<SetStateAction<MapPlaceSelection | undefined>>;
  activeSelectedPlace: MapPlaceSelection | undefined;
  placeVisual: PoiVisual | undefined;
  write: TripWrite;
  api: IllucApiClient;
  latestSnapshotRef: RefObject<TripSnapshot>;
  setSaveToast: Dispatch<SetStateAction<PlaceToast | null>>;
  saveToast: PlaceToast | null;
  setPlace: (
    location?: PinnedLocation,
    savedPlaceId?: string,
    visual?: PoiVisual,
    options?: { isDroppedPin?: boolean; clearSelection?: boolean },
  ) => void;
  days: TripDaySlot[];
  isSavedMode: boolean;
  onAddedSavedPlace: TripPlanWorkspaceProps["onAddedSavedPlace"];
}

export function createPlanSavedPlaceActions({
  place,
  canEdit,
  online,
  busy,
  capabilities,
  savedPlaces,
  setSelectedPlace,
  activeSelectedPlace,
  placeVisual,
  write,
  api,
  latestSnapshotRef,
  setSaveToast,
  saveToast,
  setPlace,
  days,
  isSavedMode,
  onAddedSavedPlace,
}: CreatePlanSavedPlaceActionsProps) {
  function handleSavePlaceNow() {
    if (!place || !canEdit || !online || busy || !capabilities?.savedPlaces)
      return;
    const existing = findExistingSavedPlace(place, savedPlaces);
    if (existing) {
      setSelectedPlace((prev) =>
        prev
          ? { ...prev, location: existing.location, savedPlaceId: existing.id }
          : undefined,
      );
      return;
    }

    const tokenAtClick = activeSelectedPlace?.token;
    const locationToSave = place;
    const visualAtClick = placeVisual;
    let created: SavedPlace | undefined;

    void write(async () => {
      const result = await api.writeSavedPlace(
        latestSnapshotRef.current.trip.id,
        {
          expectedRevision: latestSnapshotRef.current.trip.revision,
          location: locationToSave,
        },
      );
      created = result.savedPlace;
      return result.snapshot;
    }, "").then((success) => {
      if (!success || !created) return;
      const savedItem = created;
      setSelectedPlace((prev) => {
        if (prev && prev.token === tokenAtClick) {
          return {
            ...prev,
            location: savedItem.location,
            savedPlaceId: savedItem.id,
          };
        }
        return prev;
      });
      setSaveToast({
        kind: "saved",
        message: `Saved to ${latestSnapshotRef.current.trip.title}`,
        savedPlaceId: savedItem.id,
        location: savedItem.location,
        visual: visualAtClick,
      });
    });
  }

  function handleUnsavePlaceNow(target: SavedPlace) {
    if (!canEdit || !online || busy) return;
    const visualAtClick = placeVisual;
    void write(
      () =>
        api.deleteSavedPlace(
          latestSnapshotRef.current.trip.id,
          target.id,
          latestSnapshotRef.current.trip.revision,
        ),
      "",
    ).then((success) => {
      if (!success) return;
      setSelectedPlace((prev) =>
        prev && prev.savedPlaceId === target.id
          ? { ...prev, location: target.location, savedPlaceId: undefined }
          : prev,
      );
      setSaveToast({
        kind: "removed",
        message: `Removed "${target.location.name}"`,
        location: target.location,
        notes: target.notes,
        visual: visualAtClick,
      });
    });
  }

  function handleUndoToast() {
    if (!saveToast || !online || busy) return;
    const activeToast = saveToast;
    if (activeToast.kind === "saved") {
      void write(
        () =>
          api.deleteSavedPlace(
            latestSnapshotRef.current.trip.id,
            activeToast.savedPlaceId,
            latestSnapshotRef.current.trip.revision,
          ),
        "",
      ).then((success) => {
        if (!success) return;
        setSaveToast(null);
        setSelectedPlace((prev) =>
          prev && prev.savedPlaceId === activeToast.savedPlaceId
            ? {
                ...prev,
                location: activeToast.location,
                savedPlaceId: undefined,
              }
            : prev,
        );
      });
      return;
    }

    let restored: SavedPlace | undefined;
    void write(async () => {
      const result = await api.writeSavedPlace(
        latestSnapshotRef.current.trip.id,
        {
          expectedRevision: latestSnapshotRef.current.trip.revision,
          location: activeToast.location,
          notes: activeToast.notes ?? undefined,
        },
      );
      restored = result.savedPlace;
      return result.snapshot;
    }, "").then((success) => {
      if (!success || !restored) return;
      const item = restored;
      setSaveToast(null);
      setPlace(item.location, item.id, activeToast.visual, {
        clearSelection: true,
      });
    });
  }

  function handleAddSavedPlaceToDay(
    target: SavedPlace,
    dayDate: string,
    copyNotes = false,
  ) {
    if (busy || !online) return;
    const slot = days.find((item) => item.date === dayDate);
    const label = slot?.dayNumber
      ? `Day ${slot.dayNumber}`
      : formatLocalDateLong(dayDate);
    void write(
      async () =>
        (
          await api.addSavedPlaceToItinerary(
            latestSnapshotRef.current.trip.id,
            target.id,
            {
              expectedRevision: latestSnapshotRef.current.trip.revision,
              dayDate,
              copyNotes,
            },
          )
        ).snapshot,
      `Added "${target.location.name}" to ${label}.`,
    ).then((success) => {
      if (success && !isSavedMode) {
        onAddedSavedPlace(dayDate);
      }
    });
  }

  function handleRemoveFromCollection(
    target: SavedPlace,
    collection: PlaceCollection,
  ) {
    if (busy || !online) return;
    void write(
      () =>
        api.updateCollection(latestSnapshotRef.current.trip.id, collection.id, {
          expectedRevision: latestSnapshotRef.current.trip.revision,
          name: collection.name,
          placeIds: collection.placeIds.filter((id) => id !== target.id),
        }),
      `Removed "${target.location.name}" from ${collection.name}.`,
    );
  }

  function handleLinkSuggestedStop(
    target: SavedPlace,
    match: PlannedPlaceMatch,
  ) {
    if (busy || !online) return;
    void write(
      async () =>
        (
          await api.updateStop(
            latestSnapshotRef.current.trip.id,
            match.stop.id,
            {
              expectedRevision: latestSnapshotRef.current.trip.revision,
              savedPlaceId: target.id,
            },
          )
        ).snapshot,
      `Linked "${match.stop.title}" to ${target.location.name}.`,
    );
  }

  return {
    handleSavePlaceNow,
    handleUnsavePlaceNow,
    handleUndoToast,
    handleAddSavedPlaceToDay,
    handleRemoveFromCollection,
    handleLinkSuggestedStop,
  };
}
