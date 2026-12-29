import iconUrl from "@assets/icon.svg";
import type { Dispatch,ReactNode,RefObject,SetStateAction } from "react";
import type {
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
import { PlanDateStrip } from "../PlanDateStrip";
import { TravelLegConnector } from "../TravelLegConnector";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { useStopDrag } from "../useStopDrag";
import { PlanStopRows } from "./PlanStopRows";
import type { EditPlace } from "./types";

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
}: PlanItineraryProps) {
  return (
    <div className="plan-pane-shell" data-stop-panel>
      {(days.length > 0 || singleSelectedSlot) && (
        <div
          className="plan-pane-fixed-header"
          data-scrolled={panelScrolled || undefined}
        >
          <div className="plan-reading-inner plan-pane-header-inner">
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
              <div className="plan-pane-day-summary">
                {renderDayHeaderContent(singleSelectedSlot)}
              </div>
            )}
          </div>
        </div>
      )}
      <div
        ref={panelScrollRef}
        className="plan-panel-scroll plan-reading"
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
        <div className="plan-reading-inner">
          {days.length === 0 ? (
            <div className="plan-empty-card">
              <img
                src={iconUrl}
                alt=""
                width={40}
                height={40}
                className="empty-journal-icon"
              />
              <h2 className="plan-empty-title">
                {isUndatedTrip ? "No dates set yet" : "No stops yet"}
              </h2>
              <p className="muted-copy">
                {isUndatedTrip
                  ? canEdit
                    ? "Collect places in Saved while dates are open, or set trip dates when you are ready to plan day by day."
                    : "Trip dates have not been set yet."
                  : canEdit
                    ? "Add your first flight, hotel, meal, or activity."
                    : "No stops have been added to this trip yet."}
              </p>
              {isUndatedTrip && (
                <div className="undated-empty-actions">
                  {canEdit && onSetDates && (
                    <button
                      type="button"
                      className="btn btn-primary btn-compact"
                      onClick={onSetDates}
                    >
                      Set dates
                    </button>
                  )}
                  {onGoToSaved && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-compact"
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
            <div key={committedDay} className="plan-day-cards">
              {shownDays.map((slot) => {
                const dayIndex = days.indexOf(slot);
                const dayTint = dayColor(dayIndex);
                const isCollapsed = !drag && collapsedDays.has(slot.date);
                const gap =
                  drag?.target?.day === slot.date ? drag.target.gap : undefined;
                const displayedStops = slot.stops;
                const conflicts = findDayScheduleConflicts(slot.stops);
                const dayOrigin = originsByDate?.get(slot.date) ?? null;
                const dayEvaluation = evaluateDaySchedule({
                  dayDate: slot.date,
                  stops: displayedStops,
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
                const firstStop = displayedStops[0];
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
                    className="plan-day-card"
                    data-drop-day={slot.date}
                    data-drop-end={gap === slot.stops.length || undefined}
                    aria-labelledby={`plan-day-heading-${slot.date}`}
                  >
                    {!isHeaderFixed && renderDayHeaderContent(slot)}

                    <div
                      className="plan-day-collapse"
                      data-collapsed={isCollapsed || undefined}
                      aria-hidden={isCollapsed || undefined}
                      inert={isCollapsed || undefined}
                    >
                      <div className="plan-day-collapse-inner">
                        <div className="plan-day-card-body">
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
                            <div className="day-continuations-list">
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
                          {displayedStops.length === 0 ? (
                            <p className="plan-day-empty">
                              {drag
                                ? "Drop stop here"
                                : "No stops planned for this day yet."}
                            </p>
                          ) : (
                            <ol className="plan-stop-list">
                              {displayedStops.map((stop, idx) => {
                                return (
                                  <PlanStopRows
                                    key={stop.id}
                                    slot={slot}
                                    stop={stop}
                                    snapshot={snapshot}
                                    selection={selection}
                                    idx={idx}
                                    displayedStops={displayedStops}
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
                                  />
                                );
                              })}
                            </ol>
                          )}

                          {nightStays.length > 0 && (
                            <div className="day-continuations-list day-continuations-list--stays">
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
          {!showMapControls && <Attribution labels={travelCredits} />}
          {shownDays.some((slot) => slot.stops.length > 1) &&
            (capabilities?.routing === false || !autoTravelEnabled) && (
              <p className="field-hint">
                {autoTravelEnabled
                  ? "Travel estimates are unavailable."
                  : "Automatic travel estimates are off."}{" "}
                Open Directions from any stop.
              </p>
            )}
          {!showMapControls && configError && (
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
