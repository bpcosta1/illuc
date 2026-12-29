import type { Dispatch,RefObject,SetStateAction } from "react";
import type {
MapsConfig,
PlaceCollection,
PlaceEnrichment,
SavedPlace,
TripSnapshot,
} from "../../../api/types";
import type { TripDaySlot } from "../../../lib/dates";
import { type Coordinates } from "../../../lib/maps";
import {
buildSavedPlaceEntries,
type PlannedPlaceMatch,
} from "../../../lib/savedPlaces";
import { useTheme } from "../../../lib/theme";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import { BookmarkIcon,PlusIcon } from "../../Icons";
import {
SavedFilterControls,
type SavedPlacesFilter,
} from "../SavedPlaceControls";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { SavedPlaceRow } from "./SavedPlaceRow";
import type { CollectionEditor,DeletePlace,EditPlace } from "./types";

interface PlanSavedPlacesProps {
  panelScrolled: boolean;
  canEdit: boolean;
  wide: boolean;
  mapOpen: boolean;
  onShowMap: TripPlanWorkspaceProps["onShowMap"];
  setPhoneView: (next: PhoneWorkspaceView) => void;
  setFocusSearchCounter: Dispatch<SetStateAction<number>>;
  panelScrollRef: RefObject<HTMLDivElement | null>;
  onScrollTopChange: TripPlanWorkspaceProps["onScrollTopChange"];
  setScrollShadowState: Dispatch<
    SetStateAction<{ key: string; scrolled: boolean }>
  >;
  scrollShadowKey: string;
  isUndatedTrip: boolean;
  onSetDates: TripPlanWorkspaceProps["onSetDates"];
  savedPlaces: SavedPlace[];
  collections: PlaceCollection[];
  activeSavedFilter: SavedPlacesFilter;
  setActiveSavedFilter: (filter: SavedPlacesFilter) => void;
  activeSavedSearch: string;
  setActiveSavedSearch: (search: string) => void;
  savedCounts: {
    all: number;
    unfiled: number;
    planned: number;
    unplanned: number;
    collections: Map<string, number>;
    categories: [string, number][];
  };
  online: TripPlanWorkspaceProps["online"];
  busy: boolean;
  setCollectionModal: Dispatch<SetStateAction<CollectionEditor>>;
  setDeleting: Dispatch<SetStateAction<DeletePlace | undefined>>;
  snapshot: TripSnapshot;
  filteredSavedEntries: ReturnType<typeof buildSavedPlaceEntries>;
  activeCollection: PlaceCollection | null;
  selectedSavedPlace: SavedPlace | undefined;
  days: TripDaySlot[];
  stopEnrichmentCache: Record<string, PlaceEnrichment>;
  savedEnrichmentCache: Record<string, PlaceEnrichment>;
  directionsProvider: ReturnType<typeof useTheme>["directionsProvider"];
  selectPin: (id: string) => void;
  onViewStopInItinerary: TripPlanWorkspaceProps["onViewStopInItinerary"];
  handleLinkSuggestedStop: (
    target: SavedPlace,
    match: PlannedPlaceMatch,
  ) => void;
  handleAddSavedPlaceToDay: (
    target: SavedPlace,
    dayDate: string,
    copyNotes?: boolean,
  ) => void;
  setTargetDay: Dispatch<SetStateAction<string>>;
  defaultDay: string;
  setCopyNoteOnAdd: Dispatch<SetStateAction<boolean>>;
  setAddingSaved: Dispatch<SetStateAction<SavedPlace | undefined>>;
  setCollectionsForPlace: Dispatch<SetStateAction<SavedPlace | null>>;
  handleRemoveFromCollection: (
    target: SavedPlace,
    collection: PlaceCollection,
  ) => void;
  setEditorMessage: Dispatch<SetStateAction<string>>;
  setEdit: Dispatch<SetStateAction<EditPlace | undefined>>;
  configError: string | undefined;
  retryConfig: () => void;
  capabilities: MapsConfig["capabilities"] | undefined;
  mapVisible: boolean;
  mapPhase: "loading" | "ready" | "failed";
  bias: Coordinates | null;
}

export function PlanSavedPlaces({
  panelScrolled,
  canEdit,
  wide,
  mapOpen,
  onShowMap,
  setPhoneView,
  setFocusSearchCounter,
  panelScrollRef,
  onScrollTopChange,
  setScrollShadowState,
  scrollShadowKey,
  isUndatedTrip,
  onSetDates,
  savedPlaces,
  collections,
  activeSavedFilter,
  setActiveSavedFilter,
  activeSavedSearch,
  setActiveSavedSearch,
  savedCounts,
  online,
  busy,
  setCollectionModal,
  setDeleting,
  snapshot,
  filteredSavedEntries,
  activeCollection,
  selectedSavedPlace,
  days,
  stopEnrichmentCache,
  savedEnrichmentCache,
  directionsProvider,
  selectPin,
  onViewStopInItinerary,
  handleLinkSuggestedStop,
  handleAddSavedPlaceToDay,
  setTargetDay,
  defaultDay,
  setCopyNoteOnAdd,
  setAddingSaved,
  setCollectionsForPlace,
  handleRemoveFromCollection,
  setEditorMessage,
  setEdit,
  configError,
  retryConfig,
  capabilities,
  mapVisible,
  mapPhase,
  bias,
}: PlanSavedPlacesProps) {
  return (
    <div className="plan-pane-shell">
      <div
        className="plan-pane-fixed-header"
        data-scrolled={panelScrolled || undefined}
      >
        <div className="plan-reading-inner">
          <div className="flex items-center justify-between gap-3">
            {canEdit ? (
              <button
                type="button"
                className="btn btn-primary btn-compact plan-panel-cta"
                onClick={() => {
                  if (wide && !mapOpen) onShowMap?.();
                  else if (!wide) setPhoneView("map");
                  setFocusSearchCounter((v) => v + 1);
                }}
              >
                <PlusIcon size={15} />
                <span>Save place</span>
              </button>
            ) : (
              <span className="plan-panel-date-summary">Saved ideas</span>
            )}
          </div>
        </div>
      </div>

      <div
        ref={panelScrollRef}
        className="plan-panel-scroll plan-reading saved-split-scroll"
        onScroll={(event) => {
          const top = event.currentTarget.scrollTop;
          onScrollTopChange?.("saved", top);
          const nextScrolled = top > 2;
          setScrollShadowState((prev) =>
            prev.key === scrollShadowKey && prev.scrolled === nextScrolled
              ? prev
              : { key: scrollShadowKey, scrolled: nextScrolled },
          );
        }}
      >
        <div className="plan-reading-inner">
          {isUndatedTrip && (
            <div
              className="undated-trip-banner"
              role="region"
              aria-label="Undated trip"
            >
              <div className="undated-trip-banner-copy">
                <strong>No dates set yet</strong>
                <span>
                  Collect ideas here, then add dates when you are ready to plan.
                </span>
              </div>
              {canEdit && onSetDates && (
                <button
                  type="button"
                  className="btn btn-primary btn-compact"
                  onClick={onSetDates}
                >
                  Set dates
                </button>
              )}
            </div>
          )}

          {(savedPlaces.length > 0 || collections.length > 0) && (
            <SavedFilterControls
              filter={activeSavedFilter}
              onFilterChange={setActiveSavedFilter}
              search={activeSavedSearch}
              onSearchChange={setActiveSavedSearch}
              counts={savedCounts}
              collections={collections}
              canEdit={canEdit}
              online={online}
              busy={busy}
              compact
              onCreateCollection={() => setCollectionModal({ mode: "create" })}
              onRenameCollection={(collection) =>
                setCollectionModal({ mode: "rename", collection })
              }
              onDeleteCollection={(collection) =>
                setDeleting({ collection, revision: snapshot.trip.revision })
              }
            />
          )}

          {savedPlaces.length === 0 ? (
            <div className="plan-empty-card">
              <BookmarkIcon size={32} />
              <h3 className="plan-empty-title">No saved places yet</h3>
              <p className="muted-copy">
                {canEdit
                  ? "Search for a place, click on the map, or drop a pin to save ideas for this trip."
                  : "No saved places have been added to this trip yet."}
              </p>
            </div>
          ) : filteredSavedEntries.length === 0 ? (
            <div className="saved-split-empty">
              <p className="muted-copy">
                {activeSavedSearch.trim()
                  ? `No saved places match "${activeSavedSearch.trim()}".`
                  : activeCollection
                    ? `No places in "${activeCollection.name}" yet.`
                    : activeSavedFilter === "unfiled"
                      ? "Every saved place belongs to a collection."
                      : activeSavedFilter === "unplanned"
                        ? "Every saved place is already in your itinerary."
                        : "No saved places match this filter."}
              </p>
              <div className="saved-empty-filter-actions">
                {activeSavedSearch.trim() && (
                  <button
                    type="button"
                    className="btn btn-secondary btn-compact"
                    onClick={() => setActiveSavedSearch("")}
                  >
                    Clear search
                  </button>
                )}
                {activeSavedFilter !== "all" && (
                  <button
                    type="button"
                    className="btn btn-secondary btn-compact"
                    onClick={() => setActiveSavedFilter("all")}
                  >
                    Show all ({savedCounts.all})
                  </button>
                )}
              </div>
            </div>
          ) : (
            <ul className="list-none m-0 p-0 flex flex-col">
              {filteredSavedEntries.map(
                ({
                  place: item,
                  plannedMatches,
                  suggestedMatches,
                  collections: placeCollections,
                }) => {
                  return (
                    <SavedPlaceRow
                      key={item.id}
                      selectedSavedPlace={selectedSavedPlace}
                      item={item}
                      online={online}
                      days={days}
                      stopEnrichmentCache={stopEnrichmentCache}
                      savedEnrichmentCache={savedEnrichmentCache}
                      directionsProvider={directionsProvider}
                      selectPin={selectPin}
                      activeCollection={activeCollection}
                      placeCollections={placeCollections}
                      plannedMatches={plannedMatches}
                      onViewStopInItinerary={onViewStopInItinerary}
                      canEdit={canEdit}
                      suggestedMatches={suggestedMatches}
                      busy={busy}
                      handleLinkSuggestedStop={handleLinkSuggestedStop}
                      handleAddSavedPlaceToDay={handleAddSavedPlaceToDay}
                      setTargetDay={setTargetDay}
                      defaultDay={defaultDay}
                      setCopyNoteOnAdd={setCopyNoteOnAdd}
                      setAddingSaved={setAddingSaved}
                      mapOpen={mapOpen}
                      setCollectionsForPlace={setCollectionsForPlace}
                      handleRemoveFromCollection={handleRemoveFromCollection}
                      setEditorMessage={setEditorMessage}
                      setEdit={setEdit}
                      snapshot={snapshot}
                      setDeleting={setDeleting}
                    />
                  );
                },
              )}
            </ul>
          )}

          {configError && (
            <button
              className="btn btn-secondary"
              type="button"
              onClick={retryConfig}
            >
              Retry map settings
            </button>
          )}
          {canEdit &&
            capabilities?.manualPins &&
            (!mapVisible || mapPhase === "failed") && (
              <button
                type="button"
                className="btn btn-secondary"
                onClick={() =>
                  setEdit({
                    point: bias ?? null,
                    revision: snapshot.trip.revision,
                  })
                }
              >
                Enter coordinates
              </button>
            )}
        </div>
      </div>
    </div>
  );
}
