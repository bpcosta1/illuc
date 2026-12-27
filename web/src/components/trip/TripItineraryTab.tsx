import { dayColor } from "../../lib/mapDayComparison";
import { Fragment, useMemo } from "react";
import { useStopDrag } from "./useStopDrag";
import iconUrl from "@assets/icon.svg";
import type {
  AddTripChoice,
  ItineraryStop,
  MapsConfig,
  RouteMode,
  StopCategory,
  TripBooking,
  TripSnapshot,
  TripStay,
  TripTransport,
} from "../../api/types";
import {
  buildDayContinuations,
  findDayScheduleConflicts,
  formatLocalDateLong,
  formatLocalDatePill,
  type TripDaySlot,
} from "../../lib/dates";
import { resolveDayOrigin, type ResolvedDayOrigin } from "../../lib/dayOrigin";
import { coordinates, resolvePrecedingOriginForStop } from "../../lib/maps";
import type { TravelLeg } from "../../lib/useDayTravel";
import { EditIcon } from "../Icons";
import { StopCard } from "../StopCard";
import { AddStopCategoryButton } from "./AddStopCategoryButton";
import { DayContinuationBanner } from "./DayDetailsEditor";
import { DayEventsTopSection } from "./DayEventsSection";
import { Attribution } from "../maps/Attribution";
import { TravelLegConnector } from "./TravelLegConnector";

interface TripItineraryTabProps {
  snapshot?: TripSnapshot;
  daySlots: TripDaySlot[];
  revision: number;
  tripZone?: string | null;
  tripBookings?: TripBooking[];
  travelLegs?: Record<string, TravelLeg>;
  autoTravelEnabled?: boolean;
  onSetTravelMode?: (fromStopId: string, mode: RouteMode | "skip") => void;
  onToggleAutoTravel?: () => void;
  onReorder: (stop: ItineraryStop, position: number, day: string) => void;
  activeSelectedDay: string;
  totalStops: number;
  defaultAddDayDate: string;
  busy: boolean;
  canEdit?: boolean;
  selectedStopId?: string;
  mapsConfig?: MapsConfig;
  onSelectDay: (day: string) => void;
  onAddChoice?: (dayDate: string, choice: AddTripChoice) => void;
  onAddStop: (dayDate: string, defaultCategory?: StopCategory) => void;
  onChangeOrigin?: (dayDate: string, resolved: ResolvedDayOrigin) => void;
  onOpenStay?: (stay: TripStay) => void;
  onOpenTransport?: (transport: TripTransport) => void;
  onEditDay?: (slot: TripDaySlot) => void;
  onSortDayByTime?: (slot: TripDaySlot) => void;
  onOpenBooking?: (bookingId: string, stopId?: string) => void;
  onShowOnMap: (stop: ItineraryStop) => void;
  onLocate: (stop: ItineraryStop) => void;
  onEdit: (stop: ItineraryStop) => void;
  onMoveUp: (stop: ItineraryStop) => void;
  onMoveDown: (stop: ItineraryStop) => void;
  onMoveDay: (stop: ItineraryStop) => void;
  onDelete: (stop: ItineraryStop) => void;
}

export function TripItineraryTab({
  snapshot,
  daySlots,
  revision,
  tripZone,
  tripBookings = [],
  travelLegs = {},
  autoTravelEnabled = true,
  onSetTravelMode,
  onToggleAutoTravel,
  onReorder,
  activeSelectedDay: committedDay,
  totalStops,
  defaultAddDayDate,
  busy,
  canEdit = true,
  selectedStopId,
  mapsConfig,
  onSelectDay,
  onAddChoice,
  onAddStop,
  onChangeOrigin,
  onOpenStay,
  onOpenTransport,
  onEditDay,
  onSortDayByTime,
  onOpenBooking,
  onShowOnMap,
  onLocate,
  onEdit,
  onMoveUp,
  onMoveDown,
  onMoveDay,
  onDelete,
}: TripItineraryTabProps) {
  const { drag, begin } = useStopDrag(canEdit && !busy, revision, onReorder);
  const activeSelectedDay = drag?.preview ?? committedDay;
  const visibleSlots =
    activeSelectedDay === "all"
      ? daySlots
      : daySlots.filter((slot) => slot.date === activeSelectedDay);
  const canShowMap = Boolean(mapsConfig?.style.url);
  const canLocate = Boolean(
    mapsConfig?.capabilities.manualPins || mapsConfig?.capabilities.geocoding,
  );
  const routingAvailable = Boolean(mapsConfig?.capabilities.routing);

  const continuationsByDate = useMemo(() => buildDayContinuations(daySlots), [daySlots]);

  const bookingsByStopId = useMemo(() => {
    const map = new Map<string, TripBooking[]>();
    for (const booking of tripBookings) {
      for (const stopId of booking.stopIds) {
        const list = map.get(stopId) ?? [];
        list.push(booking);
        map.set(stopId, list);
      }
    }
    return map;
  }, [tripBookings]);

  return (
    <div
      className="container trip-tab-page itinerary-expanded-page"
      aria-label="Itinerary view"
      data-stop-panel
      data-dragging={drag ? true : undefined}
    >
      <div className="trip-tab-toolbar">
        <div>
          <h2 className="workspace-page-title">Itinerary</h2>
          <p className="meta-text tabular">
            {daySlots.length} {daySlots.length === 1 ? "day" : "days"} · {totalStops}{" "}
            {totalStops === 1 ? "stop" : "stops"}
          </p>
        </div>
      </div>

      {daySlots.length > 0 && (
        <nav className="itinerary-day-pills" aria-label="Filter itinerary by day">
          <button
            type="button"
            className={`plan-day-chip ${activeSelectedDay === "all" ? "plan-day-chip--active" : ""}`}
            aria-current={activeSelectedDay === "all" ? "page" : undefined}
            onClick={() => onSelectDay("all")}
          >
            <span>All days</span>
            <span className="plan-day-chip-count tabular">{totalStops}</span>
          </button>

          {daySlots.map((slot, idx) => {
            const pill = formatLocalDatePill(slot.date);
            const active = activeSelectedDay === slot.date;
            return (
              <button
                key={slot.date}
                data-preview-day={slot.date}
                type="button"
                className={`plan-day-chip ${active ? "plan-day-chip--active" : ""}`}
                aria-current={active ? "page" : undefined}
                onClick={() => onSelectDay(slot.date)}
              >
                <i
                  className="day-color-dot"
                  aria-hidden="true"
                  style={{ backgroundColor: dayColor(idx) }}
                />
                <span className="tabular">
                  {slot.dayNumber ? `Day ${slot.dayNumber}` : pill.weekday} · {pill.monthDay}
                </span>
                <span className="plan-day-chip-count tabular">{slot.stops.length}</span>
              </button>
            );
          })}
        </nav>
      )}

      {daySlots.length === 0 ? (
        <div className="empty-journal-card">
          <img src={iconUrl} alt="" width={48} height={48} className="empty-journal-icon" />
          <h3 className="empty-journal-title">No stops yet</h3>
          <p className="empty-journal-copy">
            {canEdit
              ? "Add your first flight, hotel check-in, meal, or activity. You can also set trip dates from Edit trip."
              : "No itinerary stops have been added to this trip yet."}
          </p>
          {canEdit && (
            <AddStopCategoryButton
              disabled={busy}
              onSelectChoice={onAddChoice ? (choice) => onAddChoice(defaultAddDayDate, choice) : undefined}
              onSelectCategory={(category) => onAddStop(defaultAddDayDate, category)}
            />
          )}
        </div>
      ) : (
        <div className="day-sections">
          {visibleSlots.map((slot) => {
            const color = dayColor(daySlots.indexOf(slot));
            const gap = drag?.target?.day === slot.date ? drag.target.gap : undefined;
            const longDate = formatLocalDateLong(slot.date);
            const displayedStops = slot.stops;
            const conflicts = findDayScheduleConflicts(slot.stops);
            const continuations = continuationsByDate.get(slot.date) ?? [];
            const topContinuations = continuations.filter((item) => item.kind !== "staying");
            const nightStays = continuations.filter((item) => item.kind === "staying");
            const dayOrigin = snapshot ? resolveDayOrigin(snapshot, slot.date) : null;

            return (
              <section
                key={slot.date}
                className="day-section"
                data-drop-day={slot.date}
                data-drop-end={gap === slot.stops.length || undefined}
                aria-labelledby={`day-heading-${slot.date}`}
              >
                <div className="day-section-header">
                  <div className="day-section-title-wrap">
                    <div className="day-section-badges">
                      {slot.dayNumber && (
                        <span className="pill pill--selected tabular">Day {slot.dayNumber}</span>
                      )}
                      {slot.isOutsideTripRange && (
                        <span className="pill pill--sunset">Outside trip dates</span>
                      )}
                      {slot.title && <span className="meta-text tabular">{longDate}</span>}
                    </div>
                    <div className="day-heading-line">
                      <h3 id={`day-heading-${slot.date}`} className="day-section-title tabular">
                        {slot.title || longDate}
                      </h3>
                      {canEdit && onEditDay && (
                        <button
                          type="button"
                          className="plan-icon-btn"
                          aria-label={`Edit details for ${longDate}`}
                          title="Edit day title and note"
                          onClick={() => onEditDay(slot)}
                        >
                          <EditIcon size={15} />
                        </button>
                      )}
                    </div>
                    {slot.notes && <p className="day-section-note">{slot.notes}</p>}
                  </div>
                </div>

                {snapshot && (
                  <DayEventsTopSection
                    snapshot={snapshot}
                    dayDate={slot.date}
                    stopsOnDay={displayedStops}
                    tripZone={tripZone}
                    tripBookings={tripBookings}
                    canEdit={canEdit}
                    onChangeOrigin={onChangeOrigin}
                    onOpenStay={onOpenStay}
                    onOpenTransport={onOpenTransport}
                    onOpenBooking={onOpenBooking}
                  />
                )}

                {topContinuations.length > 0 && (
                  <div className="day-continuations-list">
                    {topContinuations.map((continuation) => (
                      <DayContinuationBanner
                        key={`${continuation.kind}:${continuation.stop.id}`}
                        continuation={continuation}
                        tripZone={tripZone}
                        linkedBooking={bookingsByStopId.get(continuation.stop.id)?.[0]}
                        onOpenStop={(stop) => (canEdit ? onEdit(stop) : onShowOnMap(stop))}
                        onOpenBooking={onOpenBooking}
                      />
                    ))}
                  </div>
                )}

                {displayedStops[0] && onSetTravelMode && topContinuations.map(({ stop, kind }) => {
                  const first = displayedStops[0];
                  const leg = travelLegs[stop.id];
                  if (!first || kind !== "arrival") return null;
                  return (
                    <TravelLegConnector
                      key={stop.id}
                      fromStop={stop}
                      toStop={first}
                      leg={leg?.toStopId === first.id ? leg : undefined}
                      routingAvailable={routingAvailable}
                      autoEnabled={autoTravelEnabled}
                      onSetMode={onSetTravelMode}
                      variant="expanded"
                    />
                  );
                })}
                {displayedStops.length === 0 ? (
                  <div className="empty-day-card">
                    <p className="muted-copy">
                      {drag ? "Drop stop here" : "No stops planned for this day yet."}
                    </p>
                  </div>
                ) : (
                  <ol className="timeline-list">
                    {displayedStops.map((stop, idx) => {
                      const fullIndex = slot.stops.indexOf(stop);
                      const nextStop = displayedStops[idx + 1];
                      const arrivalStops = topContinuations
                        .filter((item) => item.kind === "arrival")
                        .map((item) => item.stop);
                      const preceding = resolvePrecedingOriginForStop(
                        slot.date,
                        displayedStops,
                        idx,
                        arrivalStops,
                        dayOrigin,
                      );
                      const inboundLeg = preceding.fromStopId
                        ? travelLegs[preceding.fromStopId]
                        : undefined;
                      const plannedMode: RouteMode =
                        inboundLeg &&
                        inboundLeg.toStopId === stop.id &&
                        inboundLeg.mode !== "skip"
                          ? inboundLeg.mode
                          : "walking";
                      const rawLeg = travelLegs[stop.id];
                      const matchingLeg =
                        rawLeg && nextStop && rawLeg.toStopId === nextStop.id ? rawLeg : undefined;

                      return (
                        <Fragment key={stop.id}>
                          <StopCard
                            stop={stop}
                            index={fullIndex >= 0 ? fullIndex : idx}
                            moving={drag?.id === stop.id}
                            dropBefore={gap === fullIndex}
                            onPointerDown={
                              canEdit && !busy
                                ? (event) => begin(event, stop, fullIndex)
                                : undefined
                            }
                            totalOnDay={slot.stops.length}
                            busy={busy}
                            canEdit={canEdit}
                            tripZone={tripZone}
                            previousExit={preceding.origin}
                            plannedMode={plannedMode}
                            linkedBookings={bookingsByStopId.get(stop.id)}
                            scheduleConflict={conflicts.get(stop.id)}
                            mapSelected={selectedStopId === stop.id}
                            mapColor={color}
                            onShowOnMap={
                              canShowMap &&
                              (coordinates(stop.location) || coordinates(stop.arrivalLocation))
                                ? onShowOnMap
                                : undefined
                            }
                            onLocate={canEdit && canLocate ? onLocate : undefined}
                            onOpenBooking={onOpenBooking}
                            onSortDayByTime={
                              onSortDayByTime ? () => onSortDayByTime(slot) : undefined
                            }
                            onEdit={onEdit}
                            onMoveUp={onMoveUp}
                            onMoveDown={onMoveDown}
                            onMoveDay={onMoveDay}
                            onDelete={onDelete}
                          />
                          {nextStop && onSetTravelMode && (
                            <li className="timeline-travel-item">
                              <TravelLegConnector
                                fromStop={stop}
                                toStop={nextStop}
                                leg={matchingLeg}
                                routingAvailable={routingAvailable}
                                autoEnabled={autoTravelEnabled}
                                onSetMode={onSetTravelMode}
                                variant="expanded"
                              />
                            </li>
                          )}
                        </Fragment>
                      );
                    })}
                  </ol>
                )}

                {canEdit && (
                  <AddStopCategoryButton
                    dayLabel={longDate}
                    disabled={busy}
                    onSelectChoice={onAddChoice ? (choice) => onAddChoice(slot.date, choice) : undefined}
                    onSelectCategory={(category) => onAddStop(slot.date, category)}
                  />
                )}

                {nightStays.length > 0 && (
                  <div className="day-continuations-list day-continuations-list--stays">
                    {nightStays.map((continuation) => (
                      <DayContinuationBanner
                        key={`${continuation.kind}:${continuation.stop.id}`}
                        continuation={continuation}
                        tripZone={tripZone}
                        linkedBooking={bookingsByStopId.get(continuation.stop.id)?.[0]}
                        onOpenStop={(stop) => (canEdit ? onEdit(stop) : onShowOnMap(stop))}
                        onOpenBooking={onOpenBooking}
                      />
                    ))}
                  </div>
                )}
              </section>
            );
          })}
        </div>
      )}

      <Attribution labels={Object.values(travelLegs).flatMap(leg => leg.route?.attribution ?? [])} />
      {routingAvailable && onToggleAutoTravel && (
        <details className="map-privacy">
          <summary>Travel estimates &amp; coordinate sharing</summary>
          <p>
            Automatic travel times share only stop coordinates with the routing provider (never
            titles, notes, or bookings).
          </p>
          <button
            type="button"
            className="btn btn-secondary btn-compact"
            aria-pressed={autoTravelEnabled}
            onClick={onToggleAutoTravel}
          >
            {autoTravelEnabled
              ? "Disable automatic travel times"
              : "Enable automatic travel times"}
          </button>
        </details>
      )}
    </div>
  );
}
