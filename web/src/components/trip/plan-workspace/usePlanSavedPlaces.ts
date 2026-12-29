import { useMemo,useState } from "react";
import type { SavedPlace,TripSnapshot } from "../../../api/types";
import type { TripDaySlot } from "../../../lib/dates";
import {
buildSavedPlaceEntries,
computeSavedFilterCounts,
filterSavedPlaceEntries,
} from "../../../lib/savedPlaces";
import type { SavedPlacesFilter } from "../SavedPlaceControls";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";

interface UsePlanSavedPlacesProps {
  savedFilter: SavedPlacesFilter;
  onSavedFilterChange: TripPlanWorkspaceProps["onSavedFilterChange"];
  savedSearch: string | undefined;
  onSavedSearchChange: TripPlanWorkspaceProps["onSavedSearchChange"];
  snapshot: TripSnapshot;
  savedPlaces: SavedPlace[];
  days: TripDaySlot[];
}

export function usePlanSavedPlaces({
  savedFilter,
  onSavedFilterChange,
  savedSearch,
  onSavedSearchChange,
  snapshot,
  savedPlaces,
  days,
}: UsePlanSavedPlacesProps) {
  const [internalSavedFilter, setInternalSavedFilter] =
    useState<SavedPlacesFilter>(savedFilter);
  const activeSavedFilter = onSavedFilterChange
    ? savedFilter
    : internalSavedFilter;
  const setActiveSavedFilter = onSavedFilterChange ?? setInternalSavedFilter;
  const [internalSavedSearch, setInternalSavedSearch] = useState("");
  const activeSavedSearch = savedSearch ?? internalSavedSearch;
  const setActiveSavedSearch = onSavedSearchChange ?? setInternalSavedSearch;

  const collections = useMemo(
    () => snapshot.collections ?? [],
    [snapshot.collections],
  );
  const activeCollection = useMemo(() => {
    if (!activeSavedFilter.startsWith("collection:")) return null;
    const id = activeSavedFilter.slice("collection:".length);
    return collections.find((col) => col.id === id) ?? null;
  }, [collections, activeSavedFilter]);

  const savedEntries = useMemo(
    () => buildSavedPlaceEntries(savedPlaces, days, collections),
    [savedPlaces, days, collections],
  );

  const savedCounts = useMemo(
    () => computeSavedFilterCounts(savedEntries, collections),
    [savedEntries, collections],
  );

  const filteredSavedEntries = useMemo(
    () =>
      filterSavedPlaceEntries(
        savedEntries,
        activeSavedFilter,
        activeSavedSearch,
      ),
    [savedEntries, activeSavedFilter, activeSavedSearch],
  );

  return {
    activeSavedFilter,
    setActiveSavedFilter,
    activeSavedSearch,
    setActiveSavedSearch,
    collections,
    activeCollection,
    savedCounts,
    filteredSavedEntries,
  };
}
