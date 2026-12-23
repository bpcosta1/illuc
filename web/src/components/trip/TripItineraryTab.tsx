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
  visibleSlots: TripDaySlot[];
  activeSelectedDay: string;
  totalStops: number;
  defaultAddDayDate: string;
  busy: boolean;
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
  visibleSlots,
  activeSelectedDay,
  totalStops,
  defaultAddDayDate,
  busy,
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
  const canShowMap = Boolean(mapsConfig?.style.url);
  const canLocate = Boolean(mapsConfig?.capabilities.manualPins || mapsConfig?.capabilities.geocoding);

  return (
    <div className="container trip-tab-page" aria-label="Itinerary view">
      <div className="trip-tab-toolbar">
        <div>
          <h2 className="section-title">Itinerary</h2>
          <p className="meta-text tabular">
            {daySlots.length} {daySlots.length === 1 ? "day" : "days"} · {totalStops}{" "}
            {totalStops === 1 ? "stop" : "stops"}
          </p>
        </div>
        <button
          type="button"
          className="btn btn-primary btn-compact"
          onClick={() => onAddStop(defaultAddDayDate)}
        >
          <PlusIcon size={17} />
          <span>Add stop</span>
        </button>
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
            Add your first flight, hotel check-in, meal, or activity. You can also set trip dates in
            Edit trip to outline every day ahead of time.
          </p>
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => onAddStop(defaultAddDayDate)}
          >
            <PlusIcon size={18} />
            <span>Add stop</span>
          </button>
        </div>
      ) : (
        <div className="day-sections">
          {visibleSlots.map((slot) => {
            const color = dayColors[daySlots.indexOf(slot) % dayColors.length];
            const longDate = formatLocalDateLong(slot.date);
            return (
              <section
                key={slot.date}
                className="day-section"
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

                  <button
                    type="button"
                    className="btn btn-secondary btn-compact"
                    onClick={() => onAddStop(slot.date)}
                    aria-label={`Add stop on ${longDate}`}
                  >
                    <PlusIcon size={16} />
                    <span>Add stop</span>
                  </button>
                </div>

                {slot.stops.length === 0 ? (
                  <div className="empty-day-card">
                    <p className="muted-copy">No stops planned for this day yet.</p>
                    <button
                      type="button"
                      className="btn btn-secondary btn-compact"
                      onClick={() => onAddStop(slot.date)}
                    >
                      <PlusIcon size={16} />
                      <span>Add stop</span>
                    </button>
                  </div>
                ) : (
                  <ol className="timeline-list">
                    {slot.stops.map((stop, idx) => (
                      <StopCard
                        key={stop.id}
                        stop={stop}
                        index={idx}
                        totalOnDay={slot.stops.length}
                        busy={busy}
                        mapSelected={selectedStopId === stop.id}
                        mapColor={color}
                        onShowOnMap={
                          canShowMap && (coordinates(stop.location) || coordinates(stop.arrivalLocation))
                            ? onShowOnMap
                            : undefined
                        }
                        onLocate={canLocate ? onLocate : undefined}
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
