import type { Dispatch,JSX,RefObject,SetStateAction } from "react";
import type { IllucApiClient } from "../../../api/client";
import type {
ItineraryStop,
MapsConfig,
PinnedLocation,
SavedPlace,
TripSnapshot,
} from "../../../api/types";
import { formatLocalDateLong,type TripDaySlot } from "../../../lib/dates";
import { dayColor } from "../../../lib/mapDayComparison";
import { type Coordinates } from "../../../lib/maps";
import type { ResolvedTripSearchScope } from "../../../lib/searchScope";
import { GlobeIcon,SlidersIcon } from "../../Icons";
import { LocationSearch } from "../../maps/LocationSearch";
import type { MapCanvasControls } from "../../maps/MapCanvas";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import type { EditPlace } from "./types";

interface PlanSearchToolsProps {
  mapOpen: boolean;
  wide: boolean;
  leftOpen: boolean;
  showMapControls: boolean;
  searchEnabled: boolean;
  savedPlaces: SavedPlace[];
  api: IllucApiClient;
  online: TripPlanWorkspaceProps["online"];
  capabilities: MapsConfig["capabilities"] | undefined;
  resolvedScope: ResolvedTripSearchScope;
  bias: Coordinates | null;
  mapVisible: boolean;
  mapPhase: "loading" | "ready" | "failed";
  mapControlsRef: RefObject<MapCanvasControls | null>;
  effectiveFocusSearchToken: number;
  selectPin: (id: string) => void;
  choosePlace: (location: PinnedLocation) => void;
  locatingStop: ItineraryStop | undefined;
  isSavedMode: boolean;
  hasSavedMapTools: boolean;
  mapToolsRef: RefObject<HTMLDetailsElement | null>;
  days: TripDaySlot[];
  onVisibleMapDatesChange: TripPlanWorkspaceProps["onVisibleMapDatesChange"];
  mapDayIds: string[];
  exploreOpen: boolean;
  setExploreOpen: Dispatch<SetStateAction<boolean>>;
  renderExplore: () => JSX.Element | null;
  exploreResults: PinnedLocation[];
  clearExplore: () => void;
  hasDistantEndpoints: boolean;
  configError: string | undefined;
  retryConfig: () => void;
  canEdit: boolean;
  setEdit: Dispatch<SetStateAction<EditPlace | undefined>>;
  snapshot: TripSnapshot;
  useIndexStyle: boolean;
  dropPin: (point: Coordinates) => void;
  onEditLocation: TripPlanWorkspaceProps["onEditLocation"];
  onLocate: TripPlanWorkspaceProps["onLocate"];
  pinMode: boolean;
  setPinMode: Dispatch<SetStateAction<boolean>>;
}

export function PlanSearchTools({
  mapOpen,
  wide,
  leftOpen,
  showMapControls,
  searchEnabled,
  savedPlaces,
  api,
  online,
  capabilities,
  resolvedScope,
  bias,
  mapVisible,
  mapPhase,
  mapControlsRef,
  effectiveFocusSearchToken,
  selectPin,
  choosePlace,
  locatingStop,
  isSavedMode,
  hasSavedMapTools,
  mapToolsRef,
  days,
  onVisibleMapDatesChange,
  mapDayIds,
  exploreOpen,
  setExploreOpen,
  renderExplore,
  exploreResults,
  clearExplore,
  hasDistantEndpoints,
  configError,
  retryConfig,
  canEdit,
  setEdit,
  snapshot,
  useIndexStyle,
  dropPin,
  onEditLocation,
  onLocate,
  pinMode,
  setPinMode,
}: PlanSearchToolsProps) {
  return (
    <>
      {mapOpen && (
        <div
          className={`plan-top-bar-slot ${wide && !leftOpen ? "plan-top-bar-slot--inset" : ""}`}
          hidden={!showMapControls}
        >
          <div className="plan-search-tools">
            {(searchEnabled || savedPlaces.length > 0) && (
              <div className="plan-top-bar">
                <LocationSearch
                  api={api}
                  capabilities={online ? capabilities : undefined}
                  scope={resolvedScope}
                  bias={bias}
                  getViewportBounds={
                    mapVisible && mapPhase === "ready"
                      ? () => mapControlsRef.current?.getBounds() ?? null
                      : undefined
                  }
                  shortcut={showMapControls}
                  showPlatformShortcuts
                  focusToken={effectiveFocusSearchToken || undefined}
                  savedPlaces={savedPlaces}
                  onSelectSaved={(id) => selectPin(`saved:${id}`)}
                  onSelect={choosePlace}
                  label="Search places"
                />
              </div>
            )}

            {!locatingStop && (!isSavedMode || hasSavedMapTools) && (
              <details
                className="plan-map-disclosure"
                ref={mapToolsRef}
                onKeyDown={(event) => {
                  if (event.key !== "Escape" || !event.currentTarget.open)
                    return;
                  event.preventDefault();
                  event.currentTarget.open = false;
                  event.currentTarget.querySelector("summary")?.focus();
                }}
              >
                <summary role="button" aria-label="Map tools" title="Map tools">
                  <SlidersIcon size={20} />
                </summary>
                <div
                  className="plan-map-disclosure-content"
                  aria-label="Map tools"
                >
                  {!isSavedMode &&
                    days.length > 1 &&
                    onVisibleMapDatesChange && (
                      <fieldset className="plan-map-day-options">
                        <legend>Map days</legend>
                        <div className="plan-map-day-actions">
                          <button
                            type="button"
                            className="btn-link"
                            onClick={() =>
                              onVisibleMapDatesChange(
                                days.map((slot) => slot.date),
                              )
                            }
                          >
                            Show all days
                          </button>
                          <button
                            type="button"
                            className="btn-link"
                            onClick={() => onVisibleMapDatesChange()}
                          >
                            Follow editing day
                          </button>
                        </div>
                        {days.map((slot, index) => (
                          <label
                            className="plan-map-day-choice"
                            key={slot.date}
                          >
                            <input
                              type="checkbox"
                              checked={mapDayIds.includes(slot.date)}
                              disabled={
                                mapDayIds.length === 1 &&
                                mapDayIds[0] === slot.date
                              }
                              style={{ accentColor: dayColor(index) }}
                              onChange={(event) =>
                                onVisibleMapDatesChange(
                                  event.target.checked
                                    ? [...mapDayIds, slot.date]
                                    : mapDayIds.filter(
                                        (date) => date !== slot.date,
                                      ),
                                )
                              }
                            />
                            <span
                              className="plan-day-badge"
                              style={{ backgroundColor: dayColor(index) }}
                            >
                              {index + 1}
                            </span>
                            {formatLocalDateLong(slot.date)}
                          </label>
                        ))}
                      </fieldset>
                    )}
                  {capabilities?.places && online && (
                    <details
                      className="plan-map-utility"
                      open={exploreOpen}
                      onToggle={(event) =>
                        setExploreOpen(event.currentTarget.open)
                      }
                    >
                      <summary>Find nearby places</summary>
                      {exploreOpen && renderExplore()}
                    </details>
                  )}
                  {exploreResults.length > 0 && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-compact"
                      onClick={clearExplore}
                    >
                      Clear results
                    </button>
                  )}
                  {hasDistantEndpoints && mapPhase === "ready" && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-compact"
                      onClick={() => {
                        mapControlsRef.current?.fitAllPins();
                        mapToolsRef.current?.removeAttribute("open");
                      }}
                    >
                      <GlobeIcon size={16} />
                      Show full journey
                    </button>
                  )}
                  {configError && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-compact"
                      onClick={retryConfig}
                    >
                      Retry map settings
                    </button>
                  )}
                  {(!wide || !leftOpen) &&
                    canEdit &&
                    capabilities?.manualPins &&
                    (!mapVisible || mapPhase === "failed") && (
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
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
                  {import.meta.env.DEV &&
                    useIndexStyle &&
                    mapPhase === "ready" && (
                      <div className="plan-map-day-actions">
                        <button
                          type="button"
                          className="btn-link"
                          onClick={() => mapControlsRef.current?.midtown(false)}
                        >
                          Midtown test camera
                        </button>
                        <button
                          type="button"
                          className="btn-link"
                          onClick={() => mapControlsRef.current?.midtown(true)}
                        >
                          Midtown zoom in
                        </button>
                      </div>
                    )}
                </div>
              </details>
            )}
          </div>

          {locatingStop && (
            <div className="plan-instruction-pill" role="status">
              <strong>Set location for {locatingStop.title}</strong>
              <span>Click the map or search for a place.</span>
              <div className="plan-instruction-actions">
                {mapVisible && mapPhase === "ready" && (
                  <button
                    type="button"
                    className="btn btn-primary btn-compact"
                    onClick={() => {
                      const center = mapControlsRef.current?.getCenter();
                      if (center) dropPin(center);
                    }}
                  >
                    Pin map center
                  </button>
                )}
                <button
                  type="button"
                  className="btn btn-secondary btn-compact"
                  onClick={() => onEditLocation(locatingStop)}
                >
                  Edit coordinates manually
                </button>
                <button
                  type="button"
                  className="btn-link"
                  onClick={() => onLocate()}
                >
                  Cancel
                </button>
              </div>
            </div>
          )}

          {pinMode && !locatingStop && (
            <div className="plan-instruction-pill" role="status">
              <span>Click the map to drop a pin</span>
              <div className="plan-instruction-actions">
                <button
                  type="button"
                  className="btn btn-primary btn-compact"
                  onClick={() => {
                    const center = mapControlsRef.current?.getCenter();
                    if (center) dropPin(center);
                  }}
                >
                  Pin map center
                </button>
                <button
                  type="button"
                  className="btn-link"
                  onClick={() => setPinMode(false)}
                >
                  Cancel
                </button>
              </div>
            </div>
          )}
        </div>
      )}
    </>
  );
}
