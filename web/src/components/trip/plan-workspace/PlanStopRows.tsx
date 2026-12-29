import { Fragment,type CSSProperties } from "react";
import type {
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
import {
AlertIcon,
CategoryIcon,
HeartIcon,
NoteIcon,
TicketIcon,
} from "../../Icons";
import { PlaceThumbnail } from "../../maps/PlaceThumbnail";
import { StopActionsMenu } from "../StopActionsMenu";
import { TravelLegConnector } from "../TravelLegConnector";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { useStopDrag } from "../useStopDrag";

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
  const hasEyebrow = Boolean(
    timeRangeText ||
      showDuration ||
      showStayNights ||
      showDayOffset ||
      primaryBookingId ||
      isSavedStop,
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
        className={`plan-stop-row ${isSelected ? "plan-stop-row--selected" : ""}${
          hasRowConflict ? " plan-stop-row--conflict" : ""
        }${stopImageUrl ? " plan-stop-row--has-photo" : ""}`}
      >
        <button
          type="button"
          className="plan-stop-main"
          onPointerDown={
            canEdit && !busy
              ? (event) => begin(event, stop, fullIndex)
              : undefined
          }
          data-movable={(canEdit && !busy) || undefined}
          aria-pressed={isSelected}
          aria-label={
            !mapOpen && point && usableStyle && onShowStopOnMap
              ? `Show ${stop.title} on map`
              : undefined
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
          <span
            className="plan-stop-pin tabular"
            style={point ? { backgroundColor: dayTint } : undefined}
          >
            {point ? (
              fullIndex + 1
            ) : (
              <CategoryIcon category={stop.category} size={13} />
            )}
          </span>
          <span className="plan-stop-card">
            <span className="plan-stop-info">
              {hasEyebrow && (
                <span className="plan-stop-top-line">
                  {timeRangeText && (
                    <span className="plan-stop-time tabular">
                      {timeRangeText}
                    </span>
                  )}
                  {showDuration && (
                    <span className="plan-stop-duration tabular">
                      {timeRangeText && (
                        <span className="plan-stop-sep" aria-hidden="true">
                          ·
                        </span>
                      )}
                      <span>{durationLabel}</span>
                    </span>
                  )}
                  {showStayNights && stop.end?.date && (
                    <span className="plan-mini-pill plan-mini-pill--category tabular">
                      {stayNights}n · Out{" "}
                      {formatLocalDatePill(stop.end.date).monthDay}
                    </span>
                  )}
                  {showDayOffset && (
                    <span className="plan-mini-pill plan-mini-pill--sunset tabular">
                      {schedule.dayOffsetBadge}
                    </span>
                  )}
                  {primaryBookingId && (
                    <span className="plan-booked">
                      <TicketIcon size={11} />
                      Booked
                    </span>
                  )}
                  {isSavedStop && (
                    <span
                      className="plan-stop-saved-dot"
                      title="Saved place"
                      aria-label="Saved place"
                    >
                      <HeartIcon size={11} filled />
                    </span>
                  )}
                </span>
              )}
              <span className="plan-stop-title-row">
                <strong className="plan-stop-title">{stop.title}</strong>
              </span>
              {locationLabel && (
                <span className="plan-stop-meta">
                  <span>{locationLabel}</span>
                </span>
              )}
              {stop.notes && (
                <span className="plan-stop-note">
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
            </span>
            <PlaceThumbnail
              src={stopImageUrl}
              alt={stop.title}
              online={online}
              size="md"
              className="plan-stop-thumb"
            />
          </span>
        </button>

        <div className="plan-stop-trailing">
          <div className="plan-stop-actions">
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
        <li className="plan-conflict-resolve-row">
          {canEdit && onSortDayByTime && (
            <button
              type="button"
              className="btn-link"
              disabled={busy}
              onClick={() => onSortDayByTime(slot)}
            >
              Sort day by time
            </button>
          )}
          {canEdit && (
            <button
              type="button"
              className="btn-link"
              disabled={busy}
              onClick={() => onEditStop(stop)}
            >
              Edit time
            </button>
          )}
          {canEdit && (
            <button
              type="button"
              className="btn-link"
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
                  className="btn-link"
                  onClick={() => onKeepConflict(issue.id)}
                >
                  Keep conflict
                </button>
              ))}
        </li>
      )}

      {nextStop && onSetTravelMode && (
        <li className="plan-travel-row">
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
    </Fragment>
  );
}
