import { Fragment,type CSSProperties,type ReactNode } from "react";
import { btnLinkClass } from "../../uiClasses";
import type {
DayWeather,
ItineraryStop,
MapsConfig,
PinnedLocation,
PlaceEnrichment,
RouteMode,
SavedPlace,
TripBooking,
TripSnapshot,
} from "../../../api/types";
import {
buildDayContinuations,
diffIsoDays,
findBookingTimeDiscrepancy,
findDayScheduleConflicts,
formatLocalDatePill,
formatStopSchedule,
type TripDaySlot,
} from "../../../lib/dates";
import { exploreGapPosition, freeMinutesBetween, type ExploreGapAnchor } from "../../../lib/exploreGaps";
import type { ResolvedDayOrigin } from "../../../lib/dayOrigin";
import { stopEndpointKey,type DayOrigin } from "../../../lib/dayOrigins";
import {
findMatchingSavedPlaceForStop,
resolveStopImageUrl,
} from "../../../lib/mapPinLayout";
import type { PoiVisual } from "../../../lib/mapPoi";
import {
buildDirectionsHandoff,
coordinates,
resolvePrecedingOriginForStop,
} from "../../../lib/maps";
import {
evaluateDaySchedule,
formatVisitDuration,
travelPairKey,
} from "../../../lib/schedulePlanning";
import { useTheme } from "../../../lib/theme";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import type { TravelLeg } from "../../../lib/useDayTravel";
import { getStopWeatherCue } from "../../../lib/weather";
import {
AlertIcon,
CategoryIcon,
  CompassIcon,
HeartIcon,
NoteIcon,
TicketIcon,
WeatherConditionIcon,
} from "../../Icons";
import { PlaceThumbnail } from "../../maps/PlaceThumbnail";
import { StopActionsMenu } from "../StopActionsMenu";
import { TravelLegConnector } from "../TravelLegConnector";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { useStopDrag } from "../useStopDrag";

const stopRowClass =
  "plan-stop-row relative flex items-stretch min-h-14 border-0 rounded-none px-0 py-[5px] bg-transparent " +
  "[transition:background-color_var(--transition-fast),box-shadow_var(--transition-fast)] shadow-none";

const planStopSurfaceClass =
  "plan-stop-surface relative flex w-full items-start gap-[var(--stop-gap)] p-0 min-w-0 flex-1 min-h-12 " +
  "[&[data-movable]]:cursor-grab [&[data-movable]]:select-none [.plan-stop-row[data-moving]_&]:opacity-35";

const planStopMainClass =
  "plan-stop-main flex w-full flex-col gap-[3px] p-0 border-0 rounded-none text-left text-text-primary " +
  "bg-transparent static focus-visible:outline-none after:content-[''] after:absolute after:inset-0 after:z-1 after:rounded-2xl";

const planStopPinClass =
  "grid h-[var(--stop-pin)] w-[var(--stop-pin)] flex-none place-items-center rounded-[50%] text-[0.8125rem] " +
  "font-[750] text-on-action bg-action relative z-1 [@media(pointer:coarse)]:z-2 mx-0 mt-3 mb-0 isolate " +
  "[box-shadow:0_0_0_3px_var(--plan-dense-bg,var(--color-surface))] " +
  "[transition:transform_var(--transition-fast),box-shadow_var(--transition-fast)] [&[style]]:text-white " +
  "[.plan-stop-surface[data-movable]_&]:touch-none [.plan-reading_.plan-stop-row--selected_&]:outline-0 " +
  "[.plan-reading_.plan-stop-row--selected_&]:[box-shadow:0_0_0_2.5px_var(--color-surface),0_0_0_4.5px_var(--day-color,var(--color-action))]";

const planStopCardClass =
  "flex-1 min-w-0 flex items-start gap-3 pt-[11px] pr-[76px] pointer-coarse:pr-24 pointer-coarse:min-h-12 pb-[11px] pl-3.5 rounded-2xl border border-solid " +
  "border-[color-mix(in_srgb,var(--color-divider)_80%,transparent)] bg-surface [box-shadow:0_1px_2px_rgba(16,16,16,0.03)] " +
  "[transition:border-color_var(--transition-fast),background-color_var(--transition-fast),box-shadow_var(--transition-fast)] " +
  "[.plan-panel-scroll.plan-reading:not([data-dragging])_.plan-stop-row:hover:not(.plan-stop-row--selected,.plan-stop-row--conflict)_&]:border-[var(--color-field-border-hover)] " +
  "[.plan-panel-scroll.plan-reading:not([data-dragging])_.plan-stop-row:hover:not(.plan-stop-row--selected,.plan-stop-row--conflict)_&]:shadow-soft " +
  "[.plan-stop-row:has(.stop-actions-menu[open]):not(.plan-stop-row--selected,.plan-stop-row--conflict)_&]:border-[var(--color-field-border-hover)] " +
  "[.plan-stop-row:has(.stop-actions-menu[open]):not(.plan-stop-row--selected,.plan-stop-row--conflict)_&]:shadow-soft " +
  "[.plan-reading_.plan-stop-row--selected_&]:border-[color-mix(in_srgb,var(--day-color,var(--color-action))_58%,var(--color-divider))] " +
  "[.plan-reading_.plan-stop-row--selected_&]:[box-shadow:0_0_0_1px_color-mix(in_srgb,var(--day-color,var(--color-action))_42%,transparent),var(--shadow-soft)] " +
  "[.plan-reading_.plan-stop-row--conflict_&]:bg-error-surface " +
  "[.plan-reading_.plan-stop-row--conflict_&]:border-[color-mix(in_srgb,var(--color-error-border)_55%,var(--color-divider))] " +
  "[.plan-stop-row:has(.plan-stop-main:focus-visible)_&]:outline-2 [.plan-stop-row:has(.plan-stop-main:focus-visible)_&]:outline-solid " +
  "[.plan-stop-row:has(.plan-stop-main:focus-visible)_&]:outline-action [.plan-stop-row:has(.plan-stop-main:focus-visible)_&]:outline-offset-2 " +
  "[@container_(max-width:380px)]:pt-2.5 [@container_(max-width:380px)]:pb-2.5 " +
  "[@container_(max-width:380px)]:pl-[11px] [@container_(max-width:380px)]:gap-2.5 " +
  "[@container_(min-width:660px)]:pt-[13px] " +
  "[@container_(min-width:660px)]:pb-[13px] [@container_(min-width:660px)]:pl-4 [@container_(min-width:660px)]:gap-4 " +
  "[@media_(max-width:_959px)]:[@container_(min-width:_340px)_and_(max-width:_380px)]:pt-2.5 " +
  "[@media_(max-width:_959px)]:[@container_(min-width:_340px)_and_(max-width:_380px)]:pb-2.5 " +
  "[@media_(max-width:_959px)]:[@container_(min-width:_340px)_and_(max-width:_380px)]:pl-3";

const planStopNoteClass =
  "inline-flex items-start gap-[5px] text-[0.8125rem] leading-[1.4] wrap-anywhere text-text-secondary opacity-100 " +
  "mt-0.5 [&_svg]:mt-[3px] [&_svg]:flex-none [&_svg]:text-text-secondary [&>span]:[display:-webkit-box] " +
  "[&>span]:[-webkit-line-clamp:2] [&>span]:[-webkit-box-orient:vertical] [&>span]:overflow-hidden";

const planStopThumbClass =
  "self-center mt-px [@container_(max-width:320px)]:hidden [@container_(max-width:380px)]:w-13.5 [@container_(max-width:380px)]:h-13.5 " +
  "[@container_(max-width:380px)]:rounded-[11px] [@container_(min-width:660px)]:w-18 " +
  "[@container_(min-width:660px)]:h-18 [@container_(min-width:660px)]:rounded-[14px]";

const planStopActionsClass =
  "items-center gap-0.5 flex justify-end p-0 border-0 pointer-coarse:[&_summary]:w-11 pointer-coarse:[&_summary]:h-11 [&_summary]:h-8.5 [&_summary]:w-8 [&_summary]:border-0 " +
  "[&_summary]:rounded-[10px] [&_summary_svg]:transform-none";

const planTravelRowClass =
  "plan-travel-row relative list-none flex items-center gap-3 py-1.5 pr-0 pl-[calc(var(--stop-pin)_+_var(--stop-gap))] " +
  "min-h-12.5 [@container_(min-width:660px)]:min-h-13.5";

interface PlanStopRowsProps {
  slot: TripDaySlot;
  stop: ItineraryStop;
  snapshot: TripSnapshot;
  selection: TripPlanWorkspaceProps["selection"];
  idx: number;
  displayedStops: ItineraryStop[];
  topContinuations: ReturnType<typeof buildDayContinuations> extends Map<
    string,
    infer T
  >
    ? T
    : never;
  resolvedOrigin: ResolvedDayOrigin;
  originLeg: TravelLeg | undefined;
  travelLegs: Record<string, TravelLeg>;
  bookingsByStopId: Map<string, TripBooking[]>;
  onSetTravelMode: TripPlanWorkspaceProps["onSetTravelMode"];
  conflicts: ReturnType<typeof findDayScheduleConflicts>;
  dayOrigin: DayOrigin | null;
  directionsProvider: ReturnType<typeof useTheme>["directionsProvider"];
  effectiveLegsByPairKey: ReadonlyMap<string, TravelLeg>;
  dayEvaluation: ReturnType<typeof evaluateDaySchedule>;
  keptConflicts: TripPlanWorkspaceProps["keptConflicts"];
  online: TripPlanWorkspaceProps["online"];
  stopEnrichmentCache: Record<string, PlaceEnrichment>;
  savedEnrichmentCache: Record<string, PlaceEnrichment>;
  savedPlaces: SavedPlace[];
  canEdit: boolean;
  drag: ReturnType<typeof useStopDrag>["drag"];
  gap: number | undefined;
  dayTint: string;
  busy: boolean;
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
  onMapSelect: TripPlanWorkspaceProps["onMapSelect"];
  wide: boolean;
  setPhoneView: (next: PhoneWorkspaceView) => void;
  onEditStop: TripPlanWorkspaceProps["onEditStop"];
  onOpenBooking: TripPlanWorkspaceProps["onOpenBooking"];
  capabilities: MapsConfig["capabilities"] | undefined;
  onLocate: TripPlanWorkspaceProps["onLocate"];
  onMoveUpStop: TripPlanWorkspaceProps["onMoveUpStop"];
  onMoveDownStop: TripPlanWorkspaceProps["onMoveDownStop"];
  onMoveDayStop: TripPlanWorkspaceProps["onMoveDayStop"];
  onDeleteStop: TripPlanWorkspaceProps["onDeleteStop"];
  onSortDayByTime: TripPlanWorkspaceProps["onSortDayByTime"];
  onKeepConflict: TripPlanWorkspaceProps["onKeepConflict"];
  autoTravelEnabled: boolean;
  dayWeather?: DayWeather | null;
  onOpenWeather?: (date: string) => void;
  onProgress?: () => void;
  onExploreNearby?: TripPlanWorkspaceProps["onGoToExplore"];
  onOpenExploreGap?: (anchor: ExploreGapAnchor) => void;
  activeGap?: { anchor: ExploreGapAnchor; content: ReactNode };
}

export function PlanStopRows({
  slot,
  stop,
  snapshot,
  selection,
  idx,
  displayedStops,
  topContinuations,
  resolvedOrigin,
  originLeg,
  travelLegs,
  bookingsByStopId,
  onSetTravelMode,
  conflicts,
  dayOrigin,
  directionsProvider,
  effectiveLegsByPairKey,
  dayEvaluation,
  keptConflicts,
  online,
  stopEnrichmentCache,
  savedEnrichmentCache,
  savedPlaces,
  canEdit,
  drag,
  gap,
  dayTint,
  busy,
  begin,
  mapOpen,
  usableStyle,
  onShowStopOnMap,
  setPlace,
  onMapSelect,
  wide,
  setPhoneView,
  onEditStop,
  onOpenBooking,
  capabilities,
  onLocate,
  onMoveUpStop,
  onMoveDownStop,
  onMoveDayStop,
  onDeleteStop,
  onSortDayByTime,
  onKeepConflict,
  autoTravelEnabled,
  dayWeather,
  onOpenWeather,
  onProgress,
  onExploreNearby,
  onOpenExploreGap,
  activeGap,
}: PlanStopRowsProps) {
  const fullIndex = slot.stops.indexOf(stop);
  const schedule = formatStopSchedule(
    stop.dayDate,
    stop.start,
    stop.end,
    snapshot.trip.homeTimeZone,
  );
  const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
  const isSelected = selection?.stopId === stop.id;
  const prevStop = idx > 0 ? displayedStops[idx - 1] : undefined;
  const nextStop = idx < 0 ? undefined : displayedStops[idx + 1];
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
  const inboundLeg =
    idx === 0 && originLeg
      ? originLeg
      : preceding.fromStopId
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
  const stopBookings = bookingsByStopId.get(stop.id) ?? [];
  const primaryBookingId = stopBookings[0]?.id ?? stop.bookings[0]?.id;
  const stopConflict = onSetTravelMode ? undefined : conflicts.get(stop.id);
  const bookingDiscrepancy = stopBookings
    .map((item) => findBookingTimeDiscrepancy(stop, item))
    .find(Boolean);
  const stayNights =
    stop.category === "lodging" && stop.end?.date
      ? diffIsoDays(stop.start?.date || stop.dayDate, stop.end.date)
      : null;
  const durationLabel =
    schedule.durationText ||
    (stop.durationMinutes ? formatVisitDuration(stop.durationMinutes) : null);
  const directions = buildDirectionsHandoff(
    stop.location ?? stop.arrivalLocation,
    preceding.origin ?? (idx === 0 ? dayOrigin?.location : null),
    plannedMode,
    directionsProvider,
  );
  const directionsUrl = directions?.url ?? null;
  const directionsLabel = directions?.label ?? "Directions";
  const nextLegKey = nextStop
    ? travelPairKey(stopEndpointKey(stop.id), stopEndpointKey(nextStop.id))
    : null;
  const rawLeg = nextLegKey
    ? (effectiveLegsByPairKey.get(nextLegKey) ?? travelLegs[stop.id])
    : undefined;
  const matchingLeg =
    rawLeg && nextStop && rawLeg.toStopId === nextStop.id ? rawLeg : undefined;
  const gapAnchor = nextStop && onOpenExploreGap
    ? { date: slot.date, afterStopId: stop.id, beforeStopId: nextStop.id }
    : undefined;
  const freeMinutes = gapAnchor && nextStop && exploreGapPosition(snapshot.days, gapAnchor) !== undefined
    ? freeMinutesBetween(stop, nextStop, matchingLeg)
    : undefined;
  const isActiveGap = Boolean(activeGap && gapAnchor &&
    activeGap.anchor.afterStopId === gapAnchor.afterStopId && activeGap.anchor.beforeStopId === gapAnchor.beforeStopId);
  const nextLegIssue = nextLegKey
    ? dayEvaluation.issuesByLegKey.get(nextLegKey)
    : undefined;
  const renderedOnConnectorFromEndpoint =
    onSetTravelMode && prevStop
      ? stopEndpointKey(prevStop.id)
      : onSetTravelMode && idx === 0 && dayOrigin
        ? dayOrigin.endpointKey
        : null;
  const unrenderedStopIssues = (
    dayEvaluation.issuesByStopId.get(stop.id) ?? []
  ).filter(
    (issue) =>
      !renderedOnConnectorFromEndpoint ||
      issue.fromEndpoint !== renderedOnConnectorFromEndpoint,
  );
  const hasRowConflict = Boolean(
    stopConflict ||
      unrenderedStopIssues.some((issue) => !keptConflicts?.has(issue.id)),
  );
  const stopImageUrl = resolveStopImageUrl(stop, {
    online,
    stopEnrichmentCache,
    savedEnrichmentCache,
    savedPlaces,
  });
  const isSavedStop = Boolean(findMatchingSavedPlaceForStop(stop, savedPlaces));
  const timeRangeText = [schedule.startText, schedule.endText]
    .filter(Boolean)
    .join(" - ");
  const showDuration = Boolean(
    durationLabel && !(stayNights !== null && stayNights > 0),
  );
  const showStayNights = Boolean(
    stayNights !== null && stayNights > 0 && stop.end?.date,
  );
  const showDayOffset = Boolean(
    schedule.dayOffsetBadge && !(stayNights !== null && stayNights > 0),
  );
  const stopWeatherCue = stop.progress !== "skipped" && getStopWeatherCue(stop, dayWeather);
  const hasEyebrow = Boolean(
    timeRangeText ||
      showDuration ||
      showStayNights ||
      showDayOffset ||
      primaryBookingId ||
      isSavedStop ||
      stopWeatherCue,
  );
  const locationLabel =
    stop.location?.name &&
    (stop.arrivalLocation?.name ||
      stop.location.name !== stop.title ||
      stop.location.address)
      ? stop.arrivalLocation?.name
        ? `${stop.location.name} -> ${stop.arrivalLocation.name}`
        : stop.location.address || stop.location.name
      : null;

  return (
    <Fragment key={stop.id}>
      <li
        id={`itinerary-stop-${stop.id}`}
        tabIndex={-1}
        aria-roledescription={canEdit ? "reorderable stop" : undefined}
        data-stop-row
        data-moving={drag?.id === stop.id || undefined}
        data-drop-before={gap === fullIndex || undefined}
        style={{ "--day-color": dayTint } as CSSProperties}
        className={`${stopRowClass} ${isSelected ? "plan-stop-row--selected" : ""}${
          hasRowConflict ? " plan-stop-row--conflict" : ""
        }`}
      >
        <div
          className={planStopSurfaceClass}
          data-movable={(canEdit && !busy) || undefined}
          onPointerDown={
            canEdit && !busy
              ? (event) => begin(event, stop, fullIndex)
              : undefined
          }
        >
          <span
            className={`${planStopPinClass} tabular-nums`}
            style={point ? { backgroundColor: dayTint } : undefined}
            aria-hidden="true"
          >
            {point ? (
              fullIndex + 1
            ) : (
              <CategoryIcon category={stop.category} size={13} />
            )}
          </span>
          <div className={planStopCardClass}>
            <div className="flex min-w-0 flex-1 flex-col gap-[3px] pt-0">
              {hasEyebrow && (
                <div className="flex flex-wrap items-center gap-[4px_6px] max-w-none mb-px">
                  {timeRangeText && (
                    <span className="text-[0.78125rem] font-[650] text-text-primary leading-[1.3] tracking-[-0.01em] tabular-nums">
                      {timeRangeText}
                    </span>
                  )}
                  {showDuration && (
                    <span className="inline-flex items-center gap-[5px] text-[0.75rem] font-medium leading-[1.3] text-text-secondary tabular-nums">
                      {timeRangeText && (
                        <span className="opacity-55" aria-hidden="true">
                          ·
                        </span>
                      )}
                      <span>{durationLabel}</span>
                    </span>
                  )}
                  {showStayNights && stop.end?.date && (
                    <span className="rounded-pill px-1.5 py-px text-[0.6875rem] font-bold text-text-secondary bg-surface-subtle border border-solid border-divider tabular-nums">
                      {stayNights}n · Out{" "}
                      {formatLocalDatePill(stop.end.date).monthDay}
                    </span>
                  )}
                  {showDayOffset && (
                    <span className="rounded-pill px-1.5 py-px text-[0.6875rem] font-bold text-[color:var(--color-sunset-text)] bg-[var(--color-sunset-surface)] tabular-nums">
                      {schedule.dayOffsetBadge}
                    </span>
                  )}
                  {primaryBookingId && (
                    <span className="inline-flex items-center gap-1 w-fit px-1.5 py-[2.5px] rounded-[6px] bg-selected text-text-primary text-[0.6875rem] font-[650] leading-none">
                      <TicketIcon size={11} />
                      Booked
                    </span>
                  )}
                  {isSavedStop && (
                    <span
                      className="inline-flex items-center justify-center text-[#be123c] ml-px"
                      title="Saved place"
                      aria-label="Saved place"
                    >
                      <HeartIcon size={11} filled />
                    </span>
                  )}
                  {stopWeatherCue && (
                    <button
                      type="button"
                      className="relative z-2 inline-flex items-center gap-1 px-1.5 py-[2.5px] rounded-pill border border-solid border-divider bg-surface-subtle text-text-secondary text-[0.6875rem] font-[580] leading-none tabular-nums [transition:background-color_var(--transition-fast),color_var(--transition-fast)] hover:bg-selected hover:text-text-primary focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-1"
                      aria-label={stopWeatherCue.ariaLabel}
                      onClick={() => onOpenWeather?.(slot.date)}
                    >
                      <WeatherConditionIcon icon={stopWeatherCue.icon} size={11} />
                      <span>{stopWeatherCue.label}</span>
                    </button>
                  )}
                </div>
              )}
              <button
                type="button"
                className={planStopMainClass}
                aria-pressed={isSelected}
                aria-label={
                  !mapOpen && point && usableStyle && onShowStopOnMap
                    ? `Show ${stop.title} on map`
                    : undefined
                }
                aria-labelledby={
                  !mapOpen && point && usableStyle && onShowStopOnMap
                    ? undefined
                    : `plan-stop-title-${stop.id}`
                }
                onClick={() => {
                  if (!mapOpen && point && usableStyle && onShowStopOnMap) {
                    onShowStopOnMap(stop);
                  } else if (mapOpen && point) {
                    setPlace(undefined);
                    onMapSelect(stop, point);
                    if (!wide) setPhoneView("map");
                  } else if (canEdit) {
                    onEditStop(stop);
                  }
                }}
              >
                <span className="flex flex-wrap items-baseline gap-[4px_6px]">
                  <strong
                    id={`plan-stop-title-${stop.id}`}
                    className="plan-stop-title text-[0.96875rem] leading-[1.28] font-[660] wrap-anywhere tracking-[-0.022em] text-text-primary"
                  >
                    {stop.title}
                  </strong>
                  {stop.progress && stop.progress !== "planned" && (
                    <span className="rounded-pill bg-selected px-2 py-0.5 text-xs font-semibold">
                      {stop.progress === "delayed" ? `Leaving at ${stop.departureTime}` :
                        stop.progress === "skipped" ? "Skipped" : "Completed"}
                    </span>
                  )}
                </span>
                {locationLabel && (
                  <span className="block items-center gap-[var(--spacing,0.25rem)] text-[0.8125rem] wrap-anywhere text-text-secondary leading-[1.38] [&_svg]:hidden">
                    <span>{locationLabel}</span>
                  </span>
                )}
                {stop.notes && (
                  <span className={planStopNoteClass}>
                    <NoteIcon size={12} />
                    <span>{stop.notes}</span>
                  </span>
                )}
                {stopConflict && (
                  <span className="inline-flex items-center gap-1.25 text-[0.78125rem] font-semibold [color:var(--color-error)]">
                    <AlertIcon size={12} />
                    <span>{stopConflict.message}</span>
                  </span>
                )}
                {unrenderedStopIssues.map((issue) => (
                  <span
                    key={issue.id}
                    className="inline-flex items-center gap-1.25 text-[0.78125rem] font-semibold [color:var(--color-error)]"
                  >
                    <AlertIcon size={12} />
                    <span>
                      {keptConflicts?.has(issue.id)
                        ? "Conflict kept"
                        : issue.message}
                    </span>
                  </span>
                ))}
                {bookingDiscrepancy && (
                  <span className="inline-flex items-center gap-1.25 text-[0.78125rem] font-semibold [color:var(--color-error)]">
                    <AlertIcon size={12} />
                    <span>{bookingDiscrepancy}</span>
                  </span>
                )}
              </button>
            </div>
            <PlaceThumbnail
              src={stopImageUrl}
              alt={stop.title}
              online={online}
              size="md"
              className={planStopThumbClass}
            />
          </div>
        </div>

        <div className="flex flex-none items-center gap-[var(--spacing,0.25rem)] absolute top-[9px] right-[5px] z-2 pointer-coarse:top-[7px]">
          <div className={planStopActionsClass}>
            {onExploreNearby && (
              <button
                type="button"
                className="press-feedback inline-flex h-8 min-w-8 pointer-coarse:size-11 items-center justify-center rounded-[10px] border-0 bg-transparent text-text-secondary hover:bg-selected hover:text-text-primary focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action"
                aria-label={`Explore near ${stop.title}`}
                title="Explore nearby"
                onClick={() => onExploreNearby(slot.date, stop.id)}
              >
                <CompassIcon size={15} />
              </button>
            )}
            <StopActionsMenu
              stop={stop}
              index={fullIndex}
              totalOnDay={slot.stops.length}
              busy={busy}
              canEdit={canEdit}
              directionsUrl={directionsUrl}
              directionsLabel={directionsLabel}
              linkedBookings={stopBookings}
              onOpenBooking={
                onOpenBooking ? (id) => onOpenBooking(id, stop.id) : undefined
              }
              onLocate={
                canEdit && (capabilities?.manualPins || capabilities?.geocoding)
                  ? onLocate
                  : undefined
              }
              onProgress={onProgress}
              onMoveUp={onMoveUpStop}
              onMoveDown={onMoveDownStop}
              onMoveDay={onMoveDayStop}
              onEdit={onEditStop}
              onDelete={onDeleteStop}
            />
          </div>
        </div>
      </li>

      {(stopConflict ||
        unrenderedStopIssues.some(
          (issue) => !keptConflicts?.has(issue.id),
        )) && (
        <li className="flex list-none items-center gap-2 pt-0 pr-0 pb-1.5 pl-11.5 flex-wrap">
          {canEdit && onSortDayByTime && (
            <button
              type="button"
              className={btnLinkClass()}
              disabled={busy}
              onClick={() => onSortDayByTime(slot)}
            >
              Sort day by time
            </button>
          )}
          {canEdit && (
            <button
              type="button"
              className={btnLinkClass()}
              disabled={busy}
              onClick={() => onEditStop(stop)}
            >
              Edit time
            </button>
          )}
          {canEdit && (
            <button
              type="button"
              className={btnLinkClass()}
              disabled={busy}
              onClick={() => onMoveDayStop(stop)}
            >
              Move day
            </button>
          )}
          {onKeepConflict &&
            unrenderedStopIssues
              .filter((issue) => !keptConflicts?.has(issue.id))
              .map((issue) => (
                <button
                  key={issue.id}
                  type="button"
                  className={btnLinkClass()}
                  onClick={() => onKeepConflict(issue.id)}
                >
                  Keep conflict
                </button>
              ))}
        </li>
      )}

      {nextStop && onSetTravelMode && !(isActiveGap && activeGap?.content) && (
        <li className={planTravelRowClass}>
          <TravelLegConnector
            fromStop={stop}
            toStop={nextStop}
            leg={matchingLeg}
            scheduleIssue={nextLegIssue}
            conflictKept={Boolean(
              nextLegIssue && keptConflicts?.has(nextLegIssue.id),
            )}
            canEdit={canEdit}
            routingAvailable={Boolean(capabilities?.routing)}
            transitAvailable={Boolean(capabilities?.transitRouting)}
            autoEnabled={autoTravelEnabled}
            onSetMode={onSetTravelMode}
            onEditStop={onEditStop}
            onMoveStop={onMoveDayStop}
            onSortDayByTime={
              onSortDayByTime ? () => onSortDayByTime(slot) : undefined
            }
            onKeepConflict={onKeepConflict}
            variant="compact"
          />
        </li>
      )}
      {isActiveGap ? activeGap?.content : freeMinutes && gapAnchor && onOpenExploreGap && (
        <li className={planTravelRowClass}>
          <button
            type="button"
            id={`explore-gap-${stop.id}`}
            className="inline-flex min-h-9 pointer-coarse:min-h-11 items-center gap-1.5 rounded-pill border border-solid border-divider bg-surface px-3 text-[0.75rem] font-semibold text-text-secondary hover:bg-selected focus-visible:outline-2 focus-visible:outline-action"
            onClick={() => onOpenExploreGap(gapAnchor)}
          >
            <CompassIcon size={14} /> Explore gap · {formatVisitDuration(freeMinutes)} free
          </button>
        </li>
      )}
    </Fragment>
  );
}
