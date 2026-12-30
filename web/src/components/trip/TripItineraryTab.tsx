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
  TravelLegMode,
  TripBooking,
  TripSnapshot,
  TripStay,
  TripTransport,
} from "../../api/types";
import {
  buildDayContinuations,
  findDayScheduleConflicts,
  formatDateRange,
  formatLocalDateLong,
  formatLocalDatePill,
  type TripDaySlot,
} from "../../lib/dates";
import { resolveDayOrigin, type ResolvedDayOrigin } from "../../lib/dayOrigin";
import { stopEndpointKey, type DayOrigin } from "../../lib/dayOrigins";
import { coordinates, resolvePrecedingOriginForStop } from "../../lib/maps";
import {
  evaluateDaySchedule,
  getBookedStopIdSet,
  travelPairKey,
} from "../../lib/schedulePlanning";
import type { TravelLeg } from "../../lib/useDayTravel";
import { EditIcon } from "../Icons";
import { StopCard } from "../StopCard";
import { AddStopCategoryButton } from "./AddStopCategoryButton";
import { DayContinuationBanner } from "./DayDetailsEditor";
import { DayEventsTopSection } from "./DayEventsSection";
import { Attribution } from "../maps/Attribution";
import {
  btnClass,
  emptyJournalCardClass,
  emptyJournalCopyClass,
  emptyJournalIconClass,
  emptyJournalTitleClass,
  metaTextClass,
  mutedCopyClass,
  pillClass,
} from "../uiClasses";
import { TravelLegConnector } from "./TravelLegConnector";
import { TravelTotalsBanner } from "./TravelTotalsBanner";

const planDayChipClass =
  "inline-flex min-h-9 flex-none items-center gap-1.5 rounded-pill px-[11px] py-0 text-[0.8125rem] font-semibold " +
  "whitespace-nowrap text-text-primary bg-surface border border-solid border-divider " +
  "[transition:background-color_var(--transition-fast),border-color_var(--transition-fast)] " +
  "[&:hover:not([aria-current=page])]:bg-surface-subtle " +
  "[.index-days_&]:[box-shadow:inset_0_-3px_var(--day-color,transparent)] " +
  "aria-[current=page]:bg-[var(--day-color,var(--color-action))] aria-[current=page]:border-action " +
  "aria-[current=page]:text-white";

const planIconBtnClass =
  "inline-flex h-8 w-8 items-center justify-center border-0 rounded-lg text-text-secondary bg-transparent " +
  "[&:hover:not(:disabled)]:text-text-primary [&:hover:not(:disabled)]:bg-surface-subtle disabled:cursor-not-allowed " +
  "disabled:opacity-35";

interface TripItineraryTabProps {
  snapshot?: TripSnapshot;
  daySlots: TripDaySlot[];
  revision: number;
  tripZone?: string | null;
  tripStartDate?: string | null;
  tripEndDate?: string | null;
  isUndated?: boolean;
  tripBookings?: TripBooking[];
  travelLegs?: Record<string, TravelLeg>;
  travelLegsByPairKey?: ReadonlyMap<string, TravelLeg>;
  travelLegsByDate?: ReadonlyMap<string, TravelLeg[]>;
  originsByDate?: ReadonlyMap<string, DayOrigin>;
  keptConflicts?: ReadonlySet<string>;
  onKeepConflict?: (issueId: string) => void;
  autoTravelEnabled?: boolean;
  onSetTravelMode?: (
    fromEndpoint: string,
    mode: TravelLegMode,
    manualDurationMinutes?: number | null,
    toEndpoint?: string,
  ) => void;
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
  onSetDates?: () => void;
  onGoToSaved?: () => void;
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
  tripStartDate,
  tripEndDate,
  isUndated = false,
  tripBookings = [],
  travelLegs = {},
  travelLegsByPairKey,
  travelLegsByDate,
  originsByDate,
  keptConflicts,
  onKeepConflict,
  autoTravelEnabled = true,
  onSetTravelMode,
  onReorder,
  activeSelectedDay: committedDay,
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
  onSetDates,
  onGoToSaved,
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

  const effectiveLegsByPairKey = useMemo(() => {
    if (travelLegsByPairKey) return travelLegsByPairKey;
    const map = new Map<string, TravelLeg>();
    for (const leg of Object.values(travelLegs)) {
      map.set(travelPairKey(leg.fromEndpoint, leg.toEndpoint), leg);
    }
    return map;
  }, [travelLegsByPairKey, travelLegs]);

  const bookedStopIds = useMemo(() => getBookedStopIdSet(tripBookings), [tripBookings]);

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

  const activeDateSummary =
    activeSelectedDay !== "all"
      ? formatLocalDateLong(activeSelectedDay)
      : tripStartDate || tripEndDate
        ? formatDateRange(tripStartDate, tripEndDate)
        : daySlots.length > 0
          ? formatDateRange(daySlots[0]!.date, daySlots[daySlots.length - 1]!.date)
          : null;

  return (
    <div
      className="w-full mx-auto px-[var(--gutter)] trip-tab-page pb-[var(--space-10)] flex flex-col gap-[var(--space-5)] max-w-255 pt-8 [@media_(max-width:_720px)]:pt-5 min-[960px]:pr-[max(var(--space-6),72px)]"
      aria-label="Plan view"
      data-stop-panel
      data-dragging={drag ? true : undefined}
    >
      {activeDateSummary && (
        <div className="flex items-center justify-between gap-2">
          <span className="text-[0.9375rem] font-[650] text-text-secondary tabular-nums">{activeDateSummary}</span>
        </div>
      )}

      {daySlots.length > 0 && (
        <nav className="itinerary-day-pills flex-none flex items-center gap-1.5 overflow-x-auto pb-0.5 [scrollbar-width:thin]" aria-label="Filter itinerary by day">
          <button
            type="button"
            className={planDayChipClass}
            aria-current={activeSelectedDay === "all" ? "page" : undefined}
            onClick={() => onSelectDay("all")}
          >
            <span>All days</span>
          </button>

          {daySlots.map((slot, idx) => {
            const pill = formatLocalDatePill(slot.date);
            const active = activeSelectedDay === slot.date;
            return (
              <button
                key={slot.date}
                data-preview-day={slot.date}
                type="button"
                className={planDayChipClass}
                aria-current={active ? "page" : undefined}
                onClick={() => onSelectDay(slot.date)}
              >
                <i
                  className="w-2 h-2 rounded-full flex-none"
                  aria-hidden="true"
                  style={{ backgroundColor: dayColor(idx) }}
                />
                <span className="tabular-nums">
                  {slot.dayNumber ? `Day ${slot.dayNumber}` : pill.weekday} · {pill.monthDay}
                </span>
              </button>
            );
          })}
        </nav>
      )}

      {daySlots.length === 0 ? (
        <div className={emptyJournalCardClass}>
          <img src={iconUrl} alt="" width={48} height={48} className={emptyJournalIconClass} />
          <h3 className={emptyJournalTitleClass}>
            {isUndated ? "No dates set yet" : "No stops yet"}
          </h3>
          <p className={emptyJournalCopyClass}>
            {isUndated
              ? canEdit
                ? "Collect places in Saved while dates are open, or set trip dates when you are ready to plan day by day."
                : "Trip dates have not been set yet."
              : canEdit
                ? "Add your first flight, hotel check-in, meal, or activity."
                : "No itinerary stops have been added to this trip yet."}
          </p>
          <div className="mb-[var(--spacing,0.25rem)] flex flex-wrap items-center justify-center gap-2">
            {canEdit && isUndated && onSetDates && (
              <button type="button" className={btnClass("primary")} onClick={onSetDates}>
                Set dates
              </button>
            )}
            {isUndated && onGoToSaved && (
              <button type="button" className={btnClass("secondary")} onClick={onGoToSaved}>
                Go to Saved
              </button>
            )}
          </div>
          {canEdit && (
            <AddStopCategoryButton
              disabled={busy}
              onSelectChoice={onAddChoice ? (choice) => onAddChoice(defaultAddDayDate, choice) : undefined}
              onSelectCategory={(category) => onAddStop(defaultAddDayDate, category)}
            />
          )}
        </div>
      ) : (
        <div className="flex flex-col gap-8">
          {visibleSlots.map((slot) => {
            const color = dayColor(daySlots.indexOf(slot));
            const gap = drag?.target?.day === slot.date ? drag.target.gap : undefined;
            const longDate = formatLocalDateLong(slot.date);
            const displayedStops = slot.stops;
            const conflicts = findDayScheduleConflicts(slot.stops);
            const dayOrigin = originsByDate?.get(slot.date) ?? null;
            const dayLegs = travelLegsByDate?.get(slot.date) ?? [];
            const dayEvaluation = evaluateDaySchedule({
              dayDate: slot.date,
              stops: displayedStops,
              dayOrigin,
              travelLegsByKey: effectiveLegsByPairKey,
              bookedStopIds,
              tripHomeTimeZone: tripZone,
            });
            const continuations = continuationsByDate.get(slot.date) ?? [];
            const topContinuations = continuations.filter((item) => item.kind !== "staying");
            const nightStays = continuations.filter((item) => item.kind === "staying");
            const resolvedOrigin = snapshot ? resolveDayOrigin(snapshot, slot.date) : null;
            const firstStop = displayedStops[0];
            const originLegKey =
              dayOrigin && firstStop
                ? travelPairKey(dayOrigin.endpointKey, stopEndpointKey(firstStop.id))
                : null;
            const originLeg = originLegKey ? effectiveLegsByPairKey.get(originLegKey) : undefined;
            const originIssue = originLegKey ? dayEvaluation.issuesByLegKey.get(originLegKey) : undefined;

            return (
              <section
                key={slot.date}
                className="flex flex-col gap-4"
                data-drop-day={slot.date}
                data-drop-end={gap === slot.stops.length || undefined}
                aria-labelledby={`day-heading-${slot.date}`}
              >
                <div className="flex items-end justify-between gap-4 flex-wrap pb-3 border-b [border-bottom-style:solid] border-b-divider">
                  <div className="flex flex-col gap-2">
                    <div className="flex items-center gap-2 flex-wrap">
                      {slot.dayNumber && (
                        <span className={pillClass("selected", "tabular-nums")}>Day {slot.dayNumber}</span>
                      )}
                      {slot.isOutsideTripRange && (
                        <span className={pillClass("sunset")}>Outside trip dates</span>
                      )}
                      {slot.title && <span className={`${metaTextClass} tabular-nums`}>{longDate}</span>}
                    </div>
                    <div className="flex items-center gap-1.5">
                      <h3 id={`day-heading-${slot.date}`} className="m-0 text-[1.25rem] leading-[1.3] font-semibold tabular-nums">
                        {slot.title || longDate}
                      </h3>
                      {canEdit && onEditDay && (
                        <button
                          type="button"
                          className={planIconBtnClass}
                          aria-label={`Edit details for ${longDate}`}
                          title="Edit day title and note"
                          onClick={() => onEditDay(slot)}
                        >
                          <EditIcon size={15} />
                        </button>
                      )}
                    </div>
                    {slot.notes && <p className="m-0 text-[0.9rem] leading-[1.48] text-text-secondary whitespace-pre-wrap wrap-anywhere">{slot.notes}</p>}
                    {dayLegs.length > 0 && <TravelTotalsBanner legs={dayLegs} />}
                  </div>
                </div>

                {snapshot && (
                  <DayEventsTopSection
                    snapshot={snapshot}
                    dayDate={slot.date}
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
                  <div className="flex flex-col gap-2">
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

                {firstStop && onSetTravelMode && dayOrigin && (
                  <TravelLegConnector
                    key={dayOrigin.endpointKey}
                    fromOrigin={dayOrigin}
                    fromStop={dayOrigin.sourceStop}
                    toStop={firstStop}
                    leg={originLeg}
                    scheduleIssue={originIssue}
                    conflictKept={Boolean(originIssue && keptConflicts?.has(originIssue.id))}
                    canEdit={canEdit}
                    routingAvailable={routingAvailable}
                    transitAvailable={Boolean(mapsConfig?.capabilities.transitRouting)}
                    autoEnabled={autoTravelEnabled}
                    onSetMode={onSetTravelMode}
                    onEditStop={onEdit}
                    onMoveStop={onMoveDay}
                    onKeepConflict={onKeepConflict}
                    variant="expanded"
                  />
                )}
                {displayedStops.length === 0 ? (
                  <div className="px-6 py-5 rounded-surface bg-surface border border-dashed border-divider flex items-center justify-between gap-4 flex-wrap">
                    <p className={mutedCopyClass}>
                      {drag ? "Drop stop here" : "No stops planned for this day yet."}
                    </p>
                  </div>
                ) : (
                  <ol className="list-none m-0 p-0 flex flex-col gap-4">
                    {displayedStops.map((stop, idx) => {
                      const fullIndex = slot.stops.indexOf(stop);
                      const prevStop = idx > 0 ? displayedStops[idx - 1] : undefined;
                      const nextStop = displayedStops[idx + 1];
                      const arrivalStops = topContinuations
                        .filter((item) => item.kind === "arrival")
                        .map((item) => item.stop);
                      const preceding = resolvePrecedingOriginForStop(
                        slot.date,
                        displayedStops,
                        idx,
                        arrivalStops,
                        resolvedOrigin,
                      );
                      const inboundLeg = idx === 0 && originLeg ? originLeg : preceding.fromStopId
                        ? travelLegs[preceding.fromStopId]
                        : undefined;
                      const plannedMode: RouteMode =
                        inboundLeg &&
                        inboundLeg.toStopId === stop.id &&
                        (inboundLeg.mode === "walking" ||
                          inboundLeg.mode === "cycling" ||
                          inboundLeg.mode === "driving")
                          ? inboundLeg.mode
                          : "walking";
                      const nextLegKey = nextStop
                        ? travelPairKey(stopEndpointKey(stop.id), stopEndpointKey(nextStop.id))
                        : null;
                      const rawLeg = nextLegKey
                        ? effectiveLegsByPairKey.get(nextLegKey) ?? travelLegs[stop.id]
                        : undefined;
                      const matchingLeg =
                        rawLeg && nextStop && rawLeg.toStopId === nextStop.id ? rawLeg : undefined;
                      const nextLegIssue = nextLegKey
                        ? dayEvaluation.issuesByLegKey.get(nextLegKey)
                        : undefined;
                      const renderedOnConnectorFromEndpoint =
                        onSetTravelMode && prevStop
                          ? stopEndpointKey(prevStop.id)
                          : onSetTravelMode && idx === 0 && dayOrigin
                            ? dayOrigin.endpointKey
                            : null;
                      const cardIssues = (dayEvaluation.issuesByStopId.get(stop.id) ?? []).filter(
                        (issue) =>
                          !renderedOnConnectorFromEndpoint ||
                          issue.fromEndpoint !== renderedOnConnectorFromEndpoint,
                      );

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
                            previousExit={preceding.origin ?? (idx === 0 ? dayOrigin?.location : null)}
                            plannedMode={plannedMode}
                            linkedBookings={bookingsByStopId.get(stop.id)}
                            scheduleConflict={
                              onSetTravelMode ? undefined : conflicts.get(stop.id)
                            }
                            scheduleIssues={cardIssues}
                            keptConflicts={keptConflicts}
                            onKeepConflict={onKeepConflict}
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
                            <li className="list-none relative pt-0 pr-0 pb-3 pl-12">
                              <TravelLegConnector
                                fromStop={stop}
                                toStop={nextStop}
                                leg={matchingLeg}
                                scheduleIssue={nextLegIssue}
                                conflictKept={Boolean(
                                  nextLegIssue && keptConflicts?.has(nextLegIssue.id),
                                )}
                                canEdit={canEdit}
                                routingAvailable={routingAvailable}
                                transitAvailable={Boolean(mapsConfig?.capabilities.transitRouting)}
                                autoEnabled={autoTravelEnabled}
                                onSetMode={onSetTravelMode}
                                onEditStop={onEdit}
                                onMoveStop={onMoveDay}
                                onSortDayByTime={
                                  onSortDayByTime ? () => onSortDayByTime(slot) : undefined
                                }
                                onKeepConflict={onKeepConflict}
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
                  <div className="flex flex-col gap-2 mt-1.5">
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
    </div>
  );
}
