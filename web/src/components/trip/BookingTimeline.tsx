import type { ReactNode } from "react";
import { ChevronDownIcon, TicketIcon } from "../Icons";
import { formatTodayGroupHeading, type BookingsFilter } from "./bookingsModel";
import type { BookingTimelineEvent } from "./bookingsTimeline";
import { secondaryButtonClass } from "./bookingControlStyles";

const sectionClass = "flex flex-col gap-3";
const subgroupLabelClass = "m-0 text-[0.875rem] font-semibold text-text-secondary";

interface BookingTimelineProps {
  todayIso: string;
  todayEvents: BookingTimelineEvent[];
  upcomingEvents: BookingTimelineEvent[];
  unscheduledEvents: BookingTimelineEvent[];
  pastEvents: BookingTimelineEvent[];
  isPastOpen: boolean;
  onTogglePast: (open: boolean) => void;
  hasBookings: boolean;
  filter: BookingsFilter;
  isLegacyMode: boolean;
  onShowAll: () => void;
  renderEventRow: (event: BookingTimelineEvent) => ReactNode;
}

function emptyStateCopy(filter: BookingsFilter, isLegacyMode: boolean) {
  if (filter === "mine") {
    return "No passes are assigned to you yet. Upload a pass and assign yourself as a holder, or ask a trip editor to share yours.";
  }
  if (isLegacyMode) {
    return "Add confirmation codes, pass links, or reservation numbers to any stop to see them collected here for quick access.";
  }
  return "File reservations, stays, transportation confirmations, and passes here before or after placing them on your plan.";
}

function EventRows({
  events,
  renderEventRow,
}: {
  events: BookingTimelineEvent[];
  renderEventRow: BookingTimelineProps["renderEventRow"];
}) {
  return <ul className="m-0 flex list-none flex-col p-0">{events.map(renderEventRow)}</ul>;
}

export function BookingTimeline({
  todayIso, todayEvents, upcomingEvents, unscheduledEvents, pastEvents, isPastOpen,
  onTogglePast, hasBookings, filter, isLegacyMode, onShowAll, renderEventRow,
}: BookingTimelineProps) {
  if (todayEvents.length + upcomingEvents.length + unscheduledEvents.length + pastEvents.length === 0) {
    return (
      <div className="mx-auto mt-4 flex w-full max-w-[560px] flex-col items-center gap-4 rounded-surface border border-solid border-divider bg-surface px-6 py-10 text-center shadow-soft">
        <TicketIcon size={36} />
        <h3 className="m-0 text-2xl leading-tight font-bold text-text-primary">
          {!hasBookings ? "No bookings yet" : "No matching bookings"}
        </h3>
        <p className="m-0 max-w-[420px] text-text-secondary">{emptyStateCopy(filter, isLegacyMode)}</p>
        <div className="flex flex-wrap items-center justify-center gap-3">
          {filter !== "all" && hasBookings && (
            <button
              type="button"
              className={`${secondaryButtonClass} min-h-12 px-5 text-[0.875rem]`}
              onClick={onShowAll}
            >
              Show all
            </button>
          )}
        </div>
      </div>
    );
  }

  return (
    <div className="flex min-w-0 flex-col gap-5">
      {(todayEvents.length > 0 || upcomingEvents.length > 0) && (
        <section className={sectionClass} aria-label="Upcoming bookings">
          {todayEvents.length > 0 && (
            <div className="flex flex-col gap-2">
              <p className={subgroupLabelClass}>{formatTodayGroupHeading(todayIso)}</p>
              <EventRows events={todayEvents} renderEventRow={renderEventRow} />
            </div>
          )}

          {upcomingEvents.length > 0 && (
            <div className="flex flex-col gap-2">
              {todayEvents.length > 0 && (
                <p className={subgroupLabelClass}>Upcoming</p>
              )}
              <EventRows events={upcomingEvents} renderEventRow={renderEventRow} />
            </div>
          )}
        </section>
      )}

      {unscheduledEvents.length > 0 && (
        <section className={sectionClass} aria-label="Unscheduled bookings">
          <p className={subgroupLabelClass}>Unscheduled</p>
          <EventRows events={unscheduledEvents} renderEventRow={renderEventRow} />
        </section>
      )}

      {pastEvents.length > 0 && (
        <details
          className="group border-solid [border-width:1px_0_0] border-divider pt-3"
          open={isPastOpen}
          onToggle={(event) => onTogglePast(event.currentTarget.open)}
        >
          <summary className="flex min-h-11 cursor-pointer list-none items-center justify-between gap-2 rounded-field px-2 py-1 text-[0.9375rem] font-semibold text-text-secondary [&::-webkit-details-marker]:hidden [&:hover]:bg-surface-subtle [&:hover]:text-text-primary">
            <span>Past</span>
            <span className="inline-flex [transition:transform_var(--transition-fast)] group-open:[transform:rotate(180deg)]" aria-hidden="true">
              <ChevronDownIcon size={18} />
            </span>
          </summary>
          <EventRows events={pastEvents} renderEventRow={renderEventRow} />
        </details>
      )}
    </div>
  );
}
