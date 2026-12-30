import { useState } from "react";
import type { IllucApiClient } from "../api/client";
import type { TripSnapshot } from "../api/types";
import type { ExploreItem } from "./exploreModel";

export function useExploreActions(
  api: IllucApiClient,
  snapshot: TripSnapshot,
  onSnapshotChange: (snapshot: TripSnapshot) => void,
) {
  const tripId = snapshot.trip.id;
  const [pendingKey, setPendingKey] = useState<string>();
  const [dismissalOverrides, setDismissalOverrides] = useState<{
    revision: number;
    values: Record<string, boolean>;
  }>({ revision: snapshot.trip.revision, values: {} });
  const [actionError, setActionError] = useState<string>();
  const [actionMessage, setActionMessage] = useState<string>();

  function resetFeedback() {
    setActionError(undefined);
    setActionMessage(undefined);
  }

  async function dismiss(item: ExploreItem, dismissed: boolean) {
    if (item.fallback) return false;
    resetFeedback();
    setPendingKey(item.key);
    try {
      await api.setTripExploreDismissal(tripId, { key: item.key, dismissed });
      setDismissalOverrides((current) => ({
        revision: snapshot.trip.revision,
        values: { ...(current.revision === snapshot.trip.revision ? current.values : {}), [item.key]: dismissed },
      }));
      setActionMessage(dismissed ? "Suggestion dismissed for you." : "Suggestion restored.");
      return true;
    } catch (error) {
      setActionError(error instanceof Error ? error.message : "Could not update this suggestion.");
      return false;
    } finally {
      setPendingKey(undefined);
    }
  }

  async function save(item: ExploreItem) {
    if (item.fallback) return;
    resetFeedback();
    setPendingKey(item.key);
    try {
      const result = await api.writeSavedPlace(tripId, {
        expectedRevision: snapshot.trip.revision,
        location: item.location,
      });
      onSnapshotChange(result.snapshot);
      setActionMessage(`Saved ${item.location.name} to this trip.`);
      return result.savedPlace.id;
    } catch (error) {
      setActionError(error instanceof Error ? error.message : "Could not save this place.");
    } finally {
      setPendingKey(undefined);
    }
  }

  return {
    pendingKey, dismissalOverrides, actionError, actionMessage,
    save, dismiss, resetFeedback,
  };
}
