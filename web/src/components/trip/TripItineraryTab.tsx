import { Fragment, useMemo } from "react";
import { useStopDrag } from "./useStopDrag";
import iconUrl from "@assets/icon.svg";
import type { ItineraryStop, MapsConfig, RouteMode, TripBooking } from "../../api/types";
import {
  buildDayContinuations,
  findDayScheduleConflicts,
  formatLocalDateLong,
  formatLocalDatePill,
  type TripDaySlot,
} from "../../lib/dates";
import { coordinates, dayColors, stopExitLocation } from "../../lib/maps";
import type { TravelLeg } from "../../lib/useDayTravel";
import { EditIcon, PlaneIcon, PlusIcon } from "../Icons";
import { StopCard } from "../StopCard";
import { DayContinuationBanner } from "./DayDetailsEditor";
import { Attribution } from "../maps/Attribution";
import { TravelLegConnector } from "./TravelLegConnector";

interface TripItineraryTabProps {
  daySlots: TripDaySlot[];
  revision: number;
  tripZone?: string | null;
  tripBookings?: TripBooking[];
  travelLegs?: Record<string, TravelLeg>;
  autoTravelEnabled?: boolean;
  onSetTravelMode?: (fromStopId: string, mode: RouteMode | "skip") => void;
  onToggleAutoTravel?: () => void;
  transportOnly?: boolean;
  onTransportOnlyChange?: (next: boolean) => void;
  onReorder: (stop: ItineraryStop, position: number, day: string) => void;
  activeSelectedDay: string;
  totalStops: number;
  defaultAddDayDate: string;
  busy: boolean;
  canEdit?: boolean;
  selectedStopId?: string;
  mapsConfig?: MapsConfig;
  onSelectDay: (day: string) => void;
  onAddStop: (dayDate: string) => void;
  onEditDay?: (slot: TripDaySlot) => void;
  onSortDayByTime?: (slot: TripDaySlot) => void;
  onOpenBooking?: (bookingId: string) => void;
  onShowOnMap: (stop: ItineraryStop) => void;
  onLocate: (stop: ItineraryStop) => void;
  onEdit: (stop: ItineraryStop) => void;
  onMoveUp: (stop: ItineraryStop) => void;
  onMoveDown: (stop: ItineraryStop) => void;
  onMoveDay: (stop: ItineraryStop) => void;
  onDelete: (stop: ItineraryStop) => void;
}

export function TripItineraryTab({
  daySlots,
  revision,
  tripZone,
  tripBookings = [],
  travelLegs = {},
  autoTravelEnabled = true,
  onSetTravelMode,
  onToggleAutoTravel,
  transportOnly = false,
  onTransportOnlyChange,
  onReorder,
  activeSelectedDay: committedDay,
  totalStops,
  defaultAddDayDate,
  busy,
  canEdit = true,
  selectedStopId,
  mapsConfig,
  onSelectDay,
  onAddStop,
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
  const { drag, begin } = useStopDrag(canEdit && !busy && !transportOnly, revision, onReorder);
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

  const transportCount = useMemo(
    () =>
      daySlots.reduce(
        (sum, slot) =>
          sum +
          slot.stops.filter((stop) => stop.category === "flight" || stop.category === "transit")
            .length,
        0,
      ),
    [daySlots],
  );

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
        <div className="trip-tab-toolbar-actions">
          {onTransportOnlyChange && daySlots.length > 0 && (
            <button
              type="button"
              className={`saved-filter-pill ${transportOnly ? "saved-filter-pill--active" : ""}`}
              aria-pressed={transportOnly}
              onClick={() => onTransportOnlyChange(!transportOnly)}
            >
              <PlaneIcon size={14} />
              <span>Transport{transportCount > 0 ? ` (${transportCount})` : ""}</span>
            </button>
          )}
          {canEdit && daySlots.length > 0 && (
            <button
              type="button"
              className="btn btn-primary btn-compact"
              aria-label={visibleSlots.length === 1 ? `Add stop on ${formatLocalDateLong(visibleSlots[0]!.date)}` : undefined}
              onClick={() => onAddStop(visibleSlots.length === 1 ? visibleSlots[0]!.date : defaultAddDayDate)}
            >
              <PlusIcon size={17} />
              <span>Add stop</span>
            </button>
          )}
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
                  style={{ backgroundColor: dayColors[idx % dayColors.length] }}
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
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => onAddStop(defaultAddDayDate)}
            >
              <PlusIcon size={18} />
              <span>Add stop</span>
            </button>
          )}
        </div>
      ) : (
        <div className="day-sections">
          {visibleSlots.map((slot) => {
            const color = dayColors[daySlots.indexOf(slot) % dayColors.length];
            const gap = drag?.target?.day === slot.date ? drag.target.gap : undefined;
            const longDate = formatLocalDateLong(slot.date);
            const displayedStops = transportOnly
              ? slot.stops.filter((stop) => stop.category === "flight" || stop.category === "transit")
              : slot.stops;
            const conflicts = findDayScheduleConflicts(slot.stops);
            const continuations = (continuationsByDate.get(slot.date) ?? []).filter(
              (item) => !transportOnly || item.kind === "arrival",
            );
            const topContinuations = continuations.filter((item) => item.kind !== "staying");
            const nightStays = continuations.filter((item) => item.kind === "staying");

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

                  {canEdit && visibleSlots.length > 1 && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-compact"
                      onClick={() => onAddStop(slot.date)}
                      aria-label={`Add stop on ${longDate}`}
                    >
                      <PlusIcon size={16} />
                      <span>Add stop</span>
                    </button>
                  )}
                </div>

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

                {!transportOnly && displayedStops[0] && onSetTravelMode && topContinuations.map(({ stop, kind }) => {
                  const first = displayedStops[0];
                  const leg = travelLegs[stop.id];
                  if (!first || kind !== "arrival" || leg?.toStopId !== first.id) return null;
                  return (
                    <TravelLegConnector
                      key={stop.id}
                      fromStop={stop}
                      toStop={first}
                      leg={leg}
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
                      {transportOnly
                        ? "No flights or transit legs on this day."
                        : drag
                          ? "Drop stop here"
                          : "No stops planned for this day yet."}
                    </p>
                  </div>
                ) : (
                  <ol className="timeline-list">
                    {displayedStops.map((stop, idx) => {
                      const fullIndex = slot.stops.indexOf(stop);
                      const nextStop = displayedStops[idx + 1];
                      const prevStop = idx > 0 ? displayedStops[idx - 1] : undefined;
                      const rawLeg = !transportOnly ? travelLegs[stop.id] : undefined;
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
                              canEdit && !busy && !transportOnly
                                ? (event) => begin(event, stop, fullIndex)
                                : undefined
                            }
                            totalOnDay={slot.stops.length}
                            busy={busy}
                            canEdit={canEdit}
                            tripZone={tripZone}
                            previousExit={stopExitLocation(prevStop)}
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
                          {nextStop && matchingLeg && onSetTravelMode && (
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
