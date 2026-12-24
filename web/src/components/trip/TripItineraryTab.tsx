import { useStopDrag } from "./useStopDrag";
import iconUrl from "@assets/icon.svg";
import type { ItineraryStop, MapsConfig } from "../../api/types";
import {
  formatLocalDateLong,
  formatLocalDatePill,
  type TripDaySlot,
} from "../../lib/dates";
import { coordinates, dayColors } from "../../lib/maps";
import { PlusIcon } from "../Icons";
import { StopCard } from "../StopCard";

interface TripItineraryTabProps {
  daySlots: TripDaySlot[];
  revision: number;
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
  const visibleSlots = activeSelectedDay === "all" ? daySlots : daySlots.filter(slot => slot.date === activeSelectedDay);
  const canShowMap = Boolean(mapsConfig?.style.url);
  const canLocate = Boolean(mapsConfig?.capabilities.manualPins || mapsConfig?.capabilities.geocoding);

  return (
    <div className="container trip-tab-page itinerary-expanded-page" aria-label="Itinerary view" data-stop-panel data-dragging={drag ? true : undefined}>
      <div className="trip-tab-toolbar">
        <div>
          <h2 className="workspace-page-title">Itinerary</h2>
          <p className="meta-text tabular">
            {daySlots.length} {daySlots.length === 1 ? "day" : "days"} · {totalStops}{" "}
            {totalStops === 1 ? "stop" : "stops"}
          </p>
        </div>
        {canEdit && daySlots.length > 0 && (
          <div className="trip-tab-toolbar-actions">
            <button
              type="button"
              className="btn btn-primary btn-compact"
              onClick={() => onAddStop(defaultAddDayDate)}
            >
              <PlusIcon size={17} />
              <span>Add stop</span>
            </button>
          </div>
        )}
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
              ? "Add your first flight, hotel check-in, meal, or activity. You can also set trip dates in Details to outline every day ahead of time."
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
                    </div>
                    <h3 id={`day-heading-${slot.date}`} className="day-section-title tabular">
                      {longDate}
                    </h3>
                  </div>

                  {canEdit && (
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

                {slot.stops.length === 0 ? (
                  <div className="empty-day-card">
                    <p className="muted-copy">{drag ? "Drop stop here" : "No stops planned for this day yet."}</p>
                  </div>
                ) : (
                  <ol className="timeline-list">
                    {slot.stops.map((stop, idx) => (
                      <StopCard
                        key={stop.id}
                        stop={stop}
                        index={idx}
                        moving={drag?.id === stop.id}
                        dropBefore={gap === idx}
                        onPointerDown={canEdit && !busy ? event => begin(event, stop, idx) : undefined}
                        totalOnDay={slot.stops.length}
                        busy={busy}
                        canEdit={canEdit}
                        mapSelected={selectedStopId === stop.id}
                        mapColor={color}
                        onShowOnMap={
                          canShowMap && (coordinates(stop.location) || coordinates(stop.arrivalLocation))
                            ? onShowOnMap
                            : undefined
                        }
                        onLocate={canEdit && canLocate ? onLocate : undefined}
                        onEdit={onEdit}
                        onMoveUp={onMoveUp}
                        onMoveDown={onMoveDown}
                        onMoveDay={onMoveDay}
                        onDelete={onDelete}
                      />
                    ))}
                  </ol>
                )}
              </section>
            );
          })}
        </div>
      )}
    </div>
  );
}
