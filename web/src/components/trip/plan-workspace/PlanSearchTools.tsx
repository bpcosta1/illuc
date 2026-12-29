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
import { btnClass, btnLinkClass } from "../../uiClasses";
import type { EditPlace } from "./types";

const planTopBarSlotClass =
  "plan-top-bar-slot absolute top-3 left-[var(--map-inset-left,12px)] right-[var(--map-inset-right,12px)] z-4 flex flex-col " +
  "items-center gap-2 pointer-events-none px-2 [transition:left_var(--transition-base),right_var(--transition-base)] " +
  "[&:is([hidden])]:hidden [.plan-stage--island_&]:p-0 " +
  "[@media_(max-width:_959px)]:left-2 [@media_(max-width:_959px)]:right-2 [@media_(max-width:_959px)]:px-0 " +
  "[@media_(max-width:_959px)]:[.plan-stage--island_&]:left-3 " +
  "[@media_(max-width:_959px)]:[.plan-stage--island_&]:right-3";

const planInstructionPillClass =
  "pointer-events-auto flex flex-wrap items-center justify-center gap-[6px_10px] px-3.5 py-2 rounded-2xl " +
  "bg-surface border border-solid border-action shadow-dialog text-[0.8125rem] text-text-primary max-w-[min(560px,100%)]";

const planInstructionActionsClass = "inline-flex items-center flex-wrap gap-1.5";

const planSearchToolsClass =
  "flex [align-items:start] justify-center gap-2.5 w-[min(100%,536px)] [&:not(:has(.plan-top-bar))]:justify-end " +
  "[@media_(max-width:_959px)]:gap-2";

const planMapDisclosureClass =
  "[&_summary]:items-center [&_summary]:gap-1.5 [&_summary]:min-h-8 [&_summary]:cursor-pointer " +
  "[&_summary]:text-[.8125rem] [&_summary]:font-[650] [&_summary]:text-text-primary [&_summary]:shadow-card " +
  "plan-map-disclosure relative pointer-events-auto [&>summary]:grid [&>summary]:place-items-center " +
  "[&>summary]:w-[var(--plan-control-size)] [&>summary]:h-[var(--plan-control-size)] [&>summary]:p-0 [&>summary]:border [&>summary]:border-solid " +
  "[&>summary]:border-[var(--plan-floating-border)] [&>summary]:rounded-pill [&>summary]:bg-[var(--plan-floating-bg)] " +
  "[&>summary]:backdrop-filter-[blur(var(--glass-blur))_saturate(120%)] " +
  "[&>summary:is(:hover,:focus-visible)]:bg-surface [&[open]>summary]:bg-surface";

const planMapDisclosureContentClass =
  "bg-surface text-text-primary border border-solid border-divider rounded-2xl p-3 shadow-card overflow-auto " +
  "pointer-events-auto absolute z-1 grid " +
  "plan-map-disclosure-content left-auto right-0 top-[calc(100%_+_8px)] transform-none " +
  "w-[min(340px,calc(100vw_-_86px))] max-h-[min(56dvh,500px)] gap-2 " +
  "[.plan-stage--island[data-wide-map-controls=true]_&]:right-13.5 " +
  "[.plan-stage--island[data-wide-map-controls=true]_&]:w-[min(306px,calc(100vw_-_var(--map-inset-left)_-_72px))] " +
  "[@media_(max-width:_959px)]:right-12.5";

const planDayBadgeClass =
  "hidden flex-none items-center rounded-pill px-2 py-0.5 text-[0.75rem] font-bold text-white " +
  "[.plan-map-day-choice_&]:inline-flex [.plan-map-day-choice_&]:text-white [.plan-day-card-header_&]:inline-flex " +
  "[.plan-day-card-header_&]:text-white";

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
          className={`${planTopBarSlotClass} ${wide && !leftOpen ? "plan-top-bar-slot--inset" : ""}`}
          hidden={!showMapControls}
        >
          <div className={planSearchToolsClass}>
            {(searchEnabled || savedPlaces.length > 0) && (
              <div className="plan-top-bar pointer-events-auto inline-flex items-center flex-wrap justify-center rounded-pill max-w-full bg-transparent border-0 p-0 shadow-none gap-2 w-[min(100%,560px)] [&_.field-hint:empty]:hidden [&_.field-label]:absolute [&_.field-label]:[clip-path:inset(50%)] flex-[1_1_0] min-w-0">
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
                className={planMapDisclosureClass}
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
                  className={planMapDisclosureContentClass}
                  aria-label="Map tools"
                >
                  {!isSavedMode &&
                    days.length > 1 &&
                    onVisibleMapDatesChange && (
                      <fieldset className="grid grid-cols-[minmax(0,1fr)] gap-1.5 m-0 min-w-0 border-0 p-0 [&_legend]:font-bold [&_legend]:p-0 [&_legend]:mb-[5px]">
                        <legend>Map days</legend>
                        <div className="flex flex-wrap gap-[4px_12px]">
                          <button
                            type="button"
                            className={btnLinkClass()}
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
                            className={btnLinkClass()}
                            onClick={() => onVisibleMapDatesChange()}
                          >
                            Follow editing day
                          </button>
                        </div>
                        {days.map((slot, index) => (
                          <label
                            className="plan-map-day-choice flex items-center gap-2 cursor-pointer"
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
                              className={planDayBadgeClass}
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
                      className="[&>summary]:py-2 [&>summary]:text-[.875rem] [&>summary]:font-[620] [&>summary]:cursor-pointer"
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
                      className={btnClass("secondary", { compact: true })}
                      onClick={clearExplore}
                    >
                      Clear results
                    </button>
                  )}
                  {hasDistantEndpoints && mapPhase === "ready" && (
                    <button
                      type="button"
                      className={btnClass("secondary", { compact: true })}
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
                      className={btnClass("secondary", { compact: true })}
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
                        className={btnClass("secondary", { compact: true })}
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
                      <div className="flex flex-wrap gap-[4px_12px]">
                        <button
                          type="button"
                          className={btnLinkClass()}
                          onClick={() => mapControlsRef.current?.midtown(false)}
                        >
                          Midtown test camera
                        </button>
                        <button
                          type="button"
                          className={btnLinkClass()}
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
            <div className={planInstructionPillClass} role="status">
              <strong>Set location for {locatingStop.title}</strong>
              <span>Click the map or search for a place.</span>
              <div className={planInstructionActionsClass}>
                {mapVisible && mapPhase === "ready" && (
                  <button
                    type="button"
                    className={btnClass("primary", { compact: true })}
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
                  className={btnClass("secondary", { compact: true })}
                  onClick={() => onEditLocation(locatingStop)}
                >
                  Edit coordinates manually
                </button>
                <button
                  type="button"
                  className={btnLinkClass()}
                  onClick={() => onLocate()}
                >
                  Cancel
                </button>
              </div>
            </div>
          )}

          {pinMode && !locatingStop && (
            <div className={planInstructionPillClass} role="status">
              <span>Click the map to drop a pin</span>
              <div className={planInstructionActionsClass}>
                <button
                  type="button"
                  className={btnClass("primary", { compact: true })}
                  onClick={() => {
                    const center = mapControlsRef.current?.getCenter();
                    if (center) dropPin(center);
                  }}
                >
                  Pin map center
                </button>
                <button
                  type="button"
                  className={btnLinkClass()}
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
