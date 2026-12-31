import iconUrl from "@assets/icon.svg";
import type { Dispatch,ReactNode,RefObject,SetStateAction } from "react";
import type {
DayWeather,
MapsConfig,
PinnedLocation,
PlaceEnrichment,
SavedPlace,
TripBooking,
TripSnapshot,
} from "../../../api/types";
import {
buildDayContinuations,
findDayScheduleConflicts,
type TripDaySlot,
} from "../../../lib/dates";
import { resolveDayOrigin } from "../../../lib/dayOrigin";
import { stopEndpointKey } from "../../../lib/dayOrigins";
import type { ExploreGapAnchor } from "../../../lib/exploreGaps";
import { dayColor } from "../../../lib/mapDayComparison";
import type { PoiVisual } from "../../../lib/mapPoi";
import { coordinates,type Coordinates } from "../../../lib/maps";
import {
evaluateDaySchedule,
travelPairKey,
} from "../../../lib/schedulePlanning";
import { useTheme } from "../../../lib/theme";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import type { TravelLeg } from "../../../lib/useDayTravel";
import { Attribution } from "../../maps/Attribution";
import { AddStopCategoryButton } from "../AddStopCategoryButton";
import { DayContinuationBanner } from "../DayDetailsEditor";
import { DayEventsTopSection } from "../DayEventsSection";
import { PlannerSuggestion } from "../planner/PlannerSuggestion";
import type { usePlanner } from "../planner/usePlanner";
import { GapDayHeading } from "../gap/GapControls";
import { PlanDateStrip } from "../PlanDateStrip";
import { TravelLegConnector } from "../TravelLegConnector";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { useStopDrag } from "../useStopDrag";
import { PlanStopRows } from "./PlanStopRows";
import type { EditPlace } from "./types";

import {
  btnClass,
  emptyJournalIconClass,
  fieldHintClass,
  mutedCopyClass,
} from "../../uiClasses";
import { planPaneHeaderClass, planReadingClass } from "./planPaneClasses";

const planDayCardClass =
  "plan-day-card bg-transparent border-0 flex flex-col gap-3 rounded-2xl p-0 [.plan-day-card+&]:pt-7 " +
  "[.plan-day-card+&]:border-t [.plan-day-card+&]:[border-top-style:solid] [.plan-day-card+&]:border-t-divider " +
  "[.plan-day-card+&]:rounded-none";

const planDayEmptyClass =
  "mx-1 my-0.5 text-[0.8125rem] text-text-secondary [.plan-panel-scroll[data-dragging]_&]:px-2 " +
  "[.plan-panel-scroll[data-dragging]_&]:py-8 [.plan-panel-scroll[data-dragging]_&]:text-center " +
  "[.plan-panel-scroll[data-dragging]_&]:border [.plan-panel-scroll[data-dragging]_&]:border-dashed " +
  "[.plan-panel-scroll[data-dragging]_&]:border-text-secondary [.plan-panel-scroll[data-dragging]_&]:rounded-2xl";

interface PlanItineraryProps {
  days: TripDaySlot[];
  singleSelectedSlot: TripDaySlot | null;
  panelScrolled: boolean;
  selectedDay: string;
  dayStrip: RefObject<HTMLDivElement | null>;
  onVisibleMapDatesChange: TripPlanWorkspaceProps["onVisibleMapDatesChange"];
  onSelectDay: TripPlanWorkspaceProps["onSelectDay"];
  renderDayHeaderContent: (slot: TripDaySlot) => ReactNode;
  panelScrollRef: RefObject<HTMLDivElement | null>;
  drag: ReturnType<typeof useStopDrag>["drag"];
  onScrollTopChange: TripPlanWorkspaceProps["onScrollTopChange"];
  setScrollShadowState: Dispatch<
    SetStateAction<{ key: string; scrolled: boolean }>
  >;
  scrollShadowKey: string;
  isUndatedTrip: boolean;
  canEdit: boolean;
  onSetDates: TripPlanWorkspaceProps["onSetDates"];
  onGoToSaved: TripPlanWorkspaceProps["onGoToSaved"];
  busy: boolean;
  onAddChoice: TripPlanWorkspaceProps["onAddChoice"];
  defaultDay: string;
  onAddStop: TripPlanWorkspaceProps["onAddStop"];
  committedDay: string;
  shownDays: TripDaySlot[];
  collapsedDays: Set<string>;
  originsByDate: TripPlanWorkspaceProps["originsByDate"];
  effectiveLegsByPairKey: ReadonlyMap<string, TravelLeg>;
  bookedStopIds: Set<string>;
  snapshot: TripSnapshot;
  continuationsByDate: ReturnType<typeof buildDayContinuations>;
  onChangeOrigin: TripPlanWorkspaceProps["onChangeOrigin"];
  onOpenStay: TripPlanWorkspaceProps["onOpenStay"];
  onOpenTransport: TripPlanWorkspaceProps["onOpenTransport"];
  onOpenBooking: TripPlanWorkspaceProps["onOpenBooking"];
  bookingsByStopId: Map<string, TripBooking[]>;
  onMapSelect: TripPlanWorkspaceProps["onMapSelect"];
  onEditStop: TripPlanWorkspaceProps["onEditStop"];
  onSetTravelMode: TripPlanWorkspaceProps["onSetTravelMode"];
  keptConflicts: TripPlanWorkspaceProps["keptConflicts"];
  capabilities: MapsConfig["capabilities"] | undefined;
  autoTravelEnabled: boolean;
  onMoveDayStop: TripPlanWorkspaceProps["onMoveDayStop"];
  onKeepConflict: TripPlanWorkspaceProps["onKeepConflict"];
  selection: TripPlanWorkspaceProps["selection"];
  travelLegs: Record<string, TravelLeg>;
  directionsProvider: ReturnType<typeof useTheme>["directionsProvider"];
  online: TripPlanWorkspaceProps["online"];
  stopEnrichmentCache: Record<string, PlaceEnrichment>;
  savedEnrichmentCache: Record<string, PlaceEnrichment>;
  savedPlaces: SavedPlace[];
  begin: ReturnType<typeof useStopDrag>["begin"];
  mapOpen: boolean;
  usableStyle: boolean;
  onShowStopOnMap: TripPlanWorkspaceProps["onShowStopOnMap"];
  setPlace: (
    location?: PinnedLocation,
    savedPlaceId?: string,
    visual?: PoiVisual,
    options?: { isDroppedPin?: boolean; clearSelection?: boolean },
  ) => void;
  wide: boolean;
  setPhoneView: (next: PhoneWorkspaceView) => void;
  onLocate: TripPlanWorkspaceProps["onLocate"];
  onMoveUpStop: TripPlanWorkspaceProps["onMoveUpStop"];
  onMoveDownStop: TripPlanWorkspaceProps["onMoveDownStop"];
  onDeleteStop: TripPlanWorkspaceProps["onDeleteStop"];
  onSortDayByTime: TripPlanWorkspaceProps["onSortDayByTime"];
  showMapControls: boolean;
  travelCredits: string[];
  configError: string | undefined;
  retryConfig: () => void;
  mapVisible: boolean;
  mapPhase: "loading" | "ready" | "failed";
  setEdit: Dispatch<SetStateAction<EditPlace | undefined>>;
  bias: Coordinates | null;
  weatherByDate?: ReadonlyMap<string, DayWeather>;
  onOpenWeather?: (date: string) => void;
  onGoToExplore: TripPlanWorkspaceProps["onGoToExplore"];
  openPlanner?: ReturnType<typeof usePlanner>["open"];
  onOpenExploreGap?: (anchor: ExploreGapAnchor) => void;
  activeGap?: { anchor: ExploreGapAnchor; content: ReactNode };
}

export function PlanItinerary({
  days,
  singleSelectedSlot,
  panelScrolled,
  selectedDay,
  dayStrip,
  onVisibleMapDatesChange,
  onSelectDay,
  renderDayHeaderContent,
  panelScrollRef,
  drag,
  onScrollTopChange,
  setScrollShadowState,
  scrollShadowKey,
  isUndatedTrip,
  canEdit,
  onSetDates,
  onGoToSaved,
  busy,
  onAddChoice,
  defaultDay,
  onAddStop,
  committedDay,
  shownDays,
  collapsedDays,
  originsByDate,
  effectiveLegsByPairKey,
  bookedStopIds,
  snapshot,
  continuationsByDate,
  onChangeOrigin,
  onOpenStay,
  onOpenTransport,
  onOpenBooking,
  bookingsByStopId,
  onMapSelect,
  onEditStop,
  onSetTravelMode,
  keptConflicts,
  capabilities,
  autoTravelEnabled,
  onMoveDayStop,
  onKeepConflict,
  selection,
  travelLegs,
  directionsProvider,
  online,
  stopEnrichmentCache,
  savedEnrichmentCache,
  savedPlaces,
  begin,
  mapOpen,
  usableStyle,
  onShowStopOnMap,
  setPlace,
  wide,
  setPhoneView,
  onLocate,
  onMoveUpStop,
  onMoveDownStop,
  onDeleteStop,
  onSortDayByTime,
  showMapControls,
  travelCredits,
  configError,
  retryConfig,
  mapVisible,
  mapPhase,
  setEdit,
  bias,
  weatherByDate,
  onOpenWeather,
  onGoToExplore,
  openPlanner,
  onOpenExploreGap,
  activeGap,
}: PlanItineraryProps) {
  const gapDay = !wide && activeGap ? days.find((day) => day.date === activeGap.anchor.date) : undefined;
  return (
    <div className="flex-1 min-h-0 flex flex-col rounded-[inherit] overflow-hidden @container" data-stop-panel>
      {gapDay && <GapDayHeading day={gapDay} />}
      {!gapDay && (days.length > 0 || singleSelectedSlot) && (
        <div
          className={planPaneHeaderClass}
          data-scrolled={panelScrolled || undefined}
        >
          <div className="w-[min(100%,892px)] mx-auto flex flex-col gap-5">
            <PlanDateStrip
              days={days}
              selectedDay={selectedDay}
              scrollRef={dayStrip}
              onSelectAll={() => {
                onVisibleMapDatesChange?.();
                onSelectDay("all");
              }}
              onSelectDay={(dayDate) => onSelectDay(dayDate)}
            />
            {singleSelectedSlot && (
              <div className="flex flex-col gap-2">
                {renderDayHeaderContent(singleSelectedSlot)}
              </div>
            )}
          </div>
        </div>
      )}
      <div
        ref={panelScrollRef}
        className={`plan-panel-scroll min-h-0 flex-1 overflow-y-auto @container [&>*]:min-w-0 [&>*]:flex-none ${planReadingClass} ${gapDay ? "pb-[55dvh]! pt-1!" : ""}`}
        data-stop-scroll
        data-dragging={drag ? true : undefined}
        onScroll={(event) => {
          const top = event.currentTarget.scrollTop;
          onScrollTopChange?.("plan", top);
          const nextScrolled = top > 2;
          setScrollShadowState((prev) =>
            prev.key === scrollShadowKey && prev.scrolled === nextScrolled
              ? prev
              : { key: scrollShadowKey, scrolled: nextScrolled },
          );
        }}
      >
        <div className="w-[min(100%,892px)] mx-auto flex flex-col gap-5">
          {days.length === 0 ? (
            <div className="bg-surface border border-solid border-divider flex flex-col gap-2 rounded-2xl px-4 py-5 items-center text-center">
              <img
                src={iconUrl}
                alt=""
                width={40}
                height={40}
                className={emptyJournalIconClass}
              />
              <h2 className="m-0 text-[1.0625rem] font-bold">
                {isUndatedTrip ? "No dates set yet" : "No stops yet"}
              </h2>
              <p className={mutedCopyClass}>
                {isUndatedTrip
                  ? canEdit
                    ? "Collect places in Saved while dates are open, or set trip dates when you are ready to plan day by day."
                    : "Trip dates have not been set yet."
                  : canEdit
                    ? "Add your first flight, hotel, meal, or activity."
                    : "No stops have been added to this trip yet."}
              </p>
              {isUndatedTrip && (
                <div className="mb-[var(--spacing,0.25rem)] flex flex-wrap items-center justify-center gap-2">
                  {canEdit && onSetDates && (
                    <button
                      type="button"
                      className={btnClass("primary", { compact: true })}
                      onClick={onSetDates}
                    >
                      Set dates
                    </button>
                  )}
                  {onGoToSaved && (
                    <button
                      type="button"
                      className={btnClass("secondary", { compact: true })}
                      onClick={onGoToSaved}
                    >
                      Go to Saved
                    </button>
                  )}
                </div>
              )}
              {canEdit && (
                <AddStopCategoryButton
                  disabled={busy}
                  onSelectChoice={
                    onAddChoice
                      ? (choice) => onAddChoice(defaultDay, choice)
                      : undefined
                  }
                  onSelectCategory={(category) =>
                    onAddStop(defaultDay, category)
                  }
                />
              )}
            </div>
          ) : (
            <div key={committedDay} className="plan-day-cards flex flex-col gap-8">
              {shownDays.map((slot) => {
                const dayIndex = days.indexOf(slot);
                const dayTint = dayColor(dayIndex);
                const isCollapsed = !drag && collapsedDays.has(slot.date);
                const gap =
                  drag?.target?.day === slot.date ? drag.target.gap : undefined;
                // Keep skipped visits editable in their original positions, but bypass them on the route.
                const activeStops = slot.stops.filter((stop) => stop.progress !== "skipped");
                const conflicts = findDayScheduleConflicts(activeStops);
                const dayOrigin = originsByDate?.get(slot.date) ?? null;
                const dayEvaluation = evaluateDaySchedule({
                  dayDate: slot.date,
                  stops: activeStops,
                  dayOrigin,
                  travelLegsByKey: effectiveLegsByPairKey,
                  bookedStopIds,
                  tripHomeTimeZone: snapshot.trip.homeTimeZone,
                });
                const continuations = continuationsByDate.get(slot.date) ?? [];
                const topContinuations = continuations.filter(
                  (item) => item.kind !== "staying",
                );
                const nightStays = continuations.filter(
                  (item) => item.kind === "staying",
                );
                const resolvedOrigin = resolveDayOrigin(snapshot, slot.date);
                const firstStop = activeStops[0];
                const originLegKey =
                  dayOrigin && firstStop
                    ? travelPairKey(
                        dayOrigin.endpointKey,
                        stopEndpointKey(firstStop.id),
                      )
                    : null;
                const originLeg = originLegKey
                  ? effectiveLegsByPairKey.get(originLegKey)
                  : undefined;
                const originIssue = originLegKey
                  ? dayEvaluation.issuesByLegKey.get(originLegKey)
                  : undefined;

                const isHeaderFixed = singleSelectedSlot?.date === slot.date;

                return (
                  <section
                    key={slot.date}
                    className={planDayCardClass}
                    data-drop-day={slot.date}
                    data-drop-end={gap === slot.stops.length || undefined}
                    aria-labelledby={`plan-day-heading-${slot.date}`}
                  >
                    {!isHeaderFixed && renderDayHeaderContent(slot)}
                    {slot.notes && (
                      <p className="m-0 text-[0.9rem] leading-[1.48] wrap-anywhere whitespace-pre-wrap text-text-secondary">
                        {slot.notes}
                      </p>
                    )}

                    <div
                      className="plan-day-collapse"
                      data-collapsed={isCollapsed || undefined}
                      aria-hidden={isCollapsed || undefined}
                      inert={isCollapsed || undefined}
                    >
                      <div className="plan-day-collapse-inner">
                        <div className="flex flex-col gap-3">
                          {openPlanner && slot.stops.length > 0 && (
                            <PlannerSuggestion day={slot} weather={weatherByDate?.get(slot.date)}
                              conflict={dayEvaluation.allIssues.some((issue) => issue.severity === "conflict" && !keptConflicts?.has(issue.id))}
                              open={() => openPlanner(slot)}
                              indoor={onGoToExplore && ((stopId) => onGoToExplore(slot.date, stopId, true))}
                            />
                          )}
                          <DayEventsTopSection
                            snapshot={snapshot}
                            dayDate={slot.date}
                            tripZone={snapshot.trip.homeTimeZone}
                            tripBookings={snapshot.bookings ?? []}
                            canEdit={canEdit}
                            onChangeOrigin={onChangeOrigin}
                            onOpenStay={onOpenStay}
                            onOpenTransport={onOpenTransport}
                            onOpenBooking={onOpenBooking}
                          />
                          {topContinuations.length > 0 && (
                            <div className="flex flex-col gap-2">
                              {topContinuations.map((continuation) => (
                                <DayContinuationBanner
                                  key={`${continuation.kind}:${continuation.stop.id}`}
                                  continuation={continuation}
                                  tripZone={snapshot.trip.homeTimeZone}
                                  linkedBooking={
                                    bookingsByStopId.get(
                                      continuation.stop.id,
                                    )?.[0]
                                  }
                                  onOpenStop={(stop) => {
                                    const pt =
                                      continuation.kind === "arrival"
                                        ? coordinates(stop.arrivalLocation)
                                        : coordinates(stop.location);
                                    if (pt) onMapSelect(stop, pt);
                                    else if (canEdit) onEditStop(stop);
                                  }}
                                  onOpenBooking={onOpenBooking}
                                />
                              ))}
                            </div>
                          )}

                          {firstStop && onSetTravelMode && dayOrigin && (
                            <TravelLegConnector
                              key={dayOrigin.endpointKey}
                              fromOrigin={dayOrigin}
                              fromStop={dayOrigin.sourceStop}
                              toStop={firstStop}
                              leg={originLeg}
                              scheduleIssue={originIssue}
                              conflictKept={Boolean(
                                originIssue &&
                                  keptConflicts?.has(originIssue.id),
                              )}
                              canEdit={canEdit}
                              routingAvailable={Boolean(capabilities?.routing)}
                              transitAvailable={Boolean(
                                capabilities?.transitRouting,
                              )}
                              autoEnabled={autoTravelEnabled}
                              onSetMode={onSetTravelMode}
                              onEditStop={onEditStop}
                              onMoveStop={onMoveDayStop}
                              onKeepConflict={onKeepConflict}
                            />
                          )}
                          {slot.stops.length === 0 ? (
                            <p className={planDayEmptyClass}>
                              {drag
                                ? "Drop stop here"
                                : "No stops planned for this day yet."}
                            </p>
                          ) : (
                            <ol className="plan-stop-list m-0 flex list-none flex-col gap-0 p-0">
                              {slot.stops.map((stop) => {
                                return (
                                  <PlanStopRows
                                    key={stop.id}
                                    slot={slot}
                                    stop={stop}
                                    snapshot={snapshot}
                                    selection={selection}
                                    idx={activeStops.indexOf(stop)}
                                    displayedStops={activeStops}
                                    topContinuations={topContinuations}
                                    resolvedOrigin={resolvedOrigin}
                                    originLeg={originLeg}
                                    travelLegs={travelLegs}
                                    bookingsByStopId={bookingsByStopId}
                                    onSetTravelMode={onSetTravelMode}
                                    conflicts={conflicts}
                                    dayOrigin={dayOrigin}
                                    directionsProvider={directionsProvider}
                                    effectiveLegsByPairKey={
                                      effectiveLegsByPairKey
                                    }
                                    dayEvaluation={dayEvaluation}
                                    keptConflicts={keptConflicts}
                                    online={online}
                                    stopEnrichmentCache={stopEnrichmentCache}
                                    savedEnrichmentCache={savedEnrichmentCache}
                                    savedPlaces={savedPlaces}
                                    canEdit={canEdit}
                                    drag={drag}
                                    gap={gap}
                                    dayTint={dayTint}
                                    busy={busy}
                                    begin={begin}
                                    mapOpen={mapOpen}
                                    usableStyle={usableStyle}
                                    onShowStopOnMap={onShowStopOnMap}
                                    setPlace={setPlace}
                                    onMapSelect={onMapSelect}
                                    wide={wide}
                                    setPhoneView={setPhoneView}
                                    onEditStop={onEditStop}
                                    onOpenBooking={onOpenBooking}
                                    capabilities={capabilities}
                                    onLocate={onLocate}
                                    onMoveUpStop={onMoveUpStop}
                                    onMoveDownStop={onMoveDownStop}
                                    onMoveDayStop={onMoveDayStop}
                                    onDeleteStop={onDeleteStop}
                                    onSortDayByTime={onSortDayByTime}
                                    onKeepConflict={onKeepConflict}
                                    autoTravelEnabled={autoTravelEnabled}
                                    dayWeather={weatherByDate?.get(slot.date) ?? null}
                                    onOpenWeather={onOpenWeather}
                                    onExploreNearby={onGoToExplore}
                                    onProgress={openPlanner && (() => openPlanner(slot, stop))}
                                    onOpenExploreGap={onOpenExploreGap}
                                    activeGap={activeGap}
                                  />
                                );
                              })}
                            </ol>
                          )}

                          {nightStays.length > 0 && (
                            <div className="flex flex-col gap-2 mt-1.5">
                              {nightStays.map((continuation) => (
                                <DayContinuationBanner
                                  key={`${continuation.kind}:${continuation.stop.id}`}
                                  continuation={continuation}
                                  tripZone={snapshot.trip.homeTimeZone}
                                  linkedBooking={
                                    bookingsByStopId.get(
                                      continuation.stop.id,
                                    )?.[0]
                                  }
                                  onOpenStop={(stop) => {
                                    const pt =
                                      continuation.kind === "arrival"
                                        ? coordinates(stop.arrivalLocation)
                                        : coordinates(stop.location);
                                    if (pt) onMapSelect(stop, pt);
                                    else if (canEdit) onEditStop(stop);
                                  }}
                                  onOpenBooking={onOpenBooking}
                                />
                              ))}
                            </div>
                          )}
                        </div>
                      </div>
                    </div>
                  </section>
                );
              })}
            </div>
          )}
          {!showMapControls && !gapDay && <Attribution labels={travelCredits} />}
          {shownDays.some((slot) => slot.stops.length > 1) &&
            (capabilities?.routing === false || !autoTravelEnabled) && (
              <p className={fieldHintClass}>
                {autoTravelEnabled
                  ? "Travel estimates are unavailable."
                  : "Automatic travel estimates are off."}{" "}
                Open Directions from any stop.
              </p>
            )}
          {!showMapControls && configError && (
            <button
              className={btnClass("secondary")}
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
                className={btnClass("secondary")}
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
