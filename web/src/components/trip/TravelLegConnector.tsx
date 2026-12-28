import { useCallback, useRef, useState } from "react";
import { createPortal } from "react-dom";
import type { ItineraryStop, Location, RouteMode, TravelLegMode } from "../../api/types";
import { directionsProviderLabel } from "../../lib/directions";
import { stopEndpointKey, type DayOrigin } from "../../lib/dayOrigins";
import {
  buildDirectionsHandoff,
  formatTravelLegLabel,
  formatTravelMinutes,
  routeModes,
  stopExitLocation,
} from "../../lib/maps";
import {
  MANUAL_TRANSIT_PRESETS,
  type NeighborScheduleIssue,
} from "../../lib/schedulePlanning";
import { useDirectionsProvider } from "../../lib/theme";
import type { TravelLeg } from "../../lib/useDayTravel";
import { useFloatingMenu } from "../../lib/useFloatingMenu";
import {
  AlertIcon,
  BikeIcon,
  CarIcon,
  CheckIcon,
  ChevronDownIcon,
  ClockIcon,
  DirectionsIcon,
  WalkIcon,
} from "../Icons";

interface TravelLegConnectorProps {
  fromStop?: ItineraryStop;
  fromOrigin?: DayOrigin;
  toStop: ItineraryStop;
  leg?: TravelLeg;
  scheduleIssue?: NeighborScheduleIssue;
  conflictKept?: boolean;
  canEdit?: boolean;
  routingAvailable: boolean;
  autoEnabled: boolean;
  onSetMode: (
    fromEndpoint: string,
    mode: TravelLegMode,
    manualDurationMinutes?: number | null,
    toEndpoint?: string,
  ) => void;
  onEditStop?: (stop: ItineraryStop) => void;
  onMoveStop?: (stop: ItineraryStop) => void;
  onSortDayByTime?: () => void;
  onKeepConflict?: (issueId: string) => void;
  variant?: "compact" | "expanded";
}

function ModeIcon({ mode, size = 14 }: { mode: TravelLegMode; size?: number }) {
  if (mode === "cycling") return <BikeIcon size={size} />;
  if (mode === "driving") return <CarIcon size={size} />;
  if (mode === "transit" || mode === "skip") return <ClockIcon size={size} />;
  return <WalkIcon size={size} />;
}

export function TravelLegConnector({
  fromStop,
  fromOrigin,
  toStop,
  leg,
  scheduleIssue,
  conflictKept = false,
  canEdit = true,
  routingAvailable,
  autoEnabled,
  onSetMode,
  onEditStop,
  onMoveStop,
  onSortDayByTime,
  onKeepConflict,
  variant = "compact",
}: TravelLegConnectorProps) {
  const [open, setOpen] = useState(false);
  const [expandedIssue, setExpandedIssue] = useState<string>();
  const triggerRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  const [customTransitInput, setCustomTransitInput] = useState<string | null>(null);
  const transitMinutesInput =
    customTransitInput ?? (leg?.manualDurationMinutes ? String(leg.manualDurationMinutes) : "20");
  const rootRef = useRef<HTMLDivElement>(null);
  const directionsProvider = useDirectionsProvider();

  const handleCloseMenu = useCallback(() => {
    setOpen(false);
  }, []);

  const floating = useFloatingMenu({
    open,
    triggerRef,
    menuRef,
    align: "start",
    offset: 6,
    preferredMaxHeight: 420,
    flipThreshold: 320,
    onClose: handleCloseMenu,
  });

  const fromEndpoint =
    leg?.fromEndpoint ??
    fromOrigin?.endpointKey ??
    (fromStop ? stopEndpointKey(fromStop.id) : "");
  const toEndpoint = leg?.toEndpoint ?? stopEndpointKey(toStop.id);
  const fromTitle = leg?.fromTitle ?? fromOrigin?.title ?? fromStop?.title ?? "Previous stop";
  const activeMode: TravelLegMode = leg?.mode ?? "walking";
  const routeModeForHandoff: RouteMode =
    activeMode === "cycling" || activeMode === "driving" ? activeMode : "walking";

  const origin: Location | null =
    leg?.fromLocation ??
    fromOrigin?.location ??
    (fromStop ? stopExitLocation(fromStop, toStop.dayDate) : null);
  const destination = leg?.toLocation ?? toStop.location ?? toStop.arrivalLocation ?? null;
  const useRouteOrigin = activeMode !== "transit" && activeMode !== "skip";
  const directions = destination && (origin || !useRouteOrigin)
    ? buildDirectionsHandoff(destination, useRouteOrigin ? origin : null, routeModeForHandoff, directionsProvider)
    : null;

  const isStayOrigin = fromOrigin?.kind === "stay";
  const hasRoute = Boolean(leg?.status === "estimated" && leg.route);
  const hasManualTransit = Boolean(
    leg?.status === "manual" && leg.manualDurationMinutes != null,
  );
  const isSkipped = activeMode === "skip" || leg?.status === "skipped";
  const isLoading = leg?.status === "loading";
  const isFailed = leg?.status === "failed";
  const isMissingLocation = leg?.status === "missing_location";
  const isDisabled = leg?.status === "disabled";

  // Keep the connector visible whenever we have a leg, origin, conflict, or directions link.
  if (!leg && !directions && !scheduleIssue && !fromOrigin) return null;

  const primaryLabel = (() => {
    const prefix = isStayOrigin ? `From ${fromTitle} · ` : "";
    if (isSkipped) return `${prefix}Travel skipped`;
    if (hasManualTransit && leg?.manualDurationMinutes != null) {
      return `${prefix}${formatTravelMinutes(leg.manualDurationMinutes * 60)} transit (manual)`;
    }
    if (hasRoute && leg?.route && (activeMode === "walking" || activeMode === "cycling" || activeMode === "driving")) {
      return `${prefix}${formatTravelLegLabel(activeMode, leg.route)}`;
    }
    if (isLoading) return `${prefix}Calculating ${routeModes[routeModeForHandoff].toLowerCase()}...`;
    if (isFailed) return `${prefix}${routeModes[routeModeForHandoff]} route unavailable`;
    if (isMissingLocation) return `${prefix}Unestimated · missing pin`;
    if (isDisabled || !routingAvailable || !autoEnabled) {
      return `${prefix}${routeModes[routeModeForHandoff]} · unestimated`;
    }
    return `${prefix}${routeModes[routeModeForHandoff]}`;
  })();

  const providerName = directionsProviderLabel(directionsProvider);
  const parsedManualMinutes = Number(transitMinutesInput);
  const validManualMinutes =
    Number.isInteger(parsedManualMinutes) &&
    parsedManualMinutes >= 1 &&
    parsedManualMinutes <= 1440;

  const applyChoice = (mode: TravelLegMode, manualMinutes?: number | null) => {
    if (!fromEndpoint) return;
    onSetMode(fromEndpoint, mode, manualMinutes ?? null, toEndpoint);
    setCustomTransitInput(null);
    setOpen(false);
  };

  const hasPicker = Boolean(canEdit && fromEndpoint);
  const directionsLink = directions && (
    <a
      href={directions.url}
      target="_blank"
      rel="noopener noreferrer"
      className={hasPicker ? "travel-leg-menu-item" : "travel-leg-directions-link"}
      role={hasPicker ? "menuitem" : undefined}
      aria-label={
        directions.includesOrigin
          ? `Directions from ${fromTitle} to ${toStop.title} in ${providerName}`
          : `Open destination ${toStop.title} in ${providerName}`
      }
      title={
        directions.includesOrigin
          ? `Open directions in ${providerName}`
          : `Open destination in ${providerName} (origin not supported)`
      }
      onClick={(event) => event.stopPropagation()}
    >
      <DirectionsIcon size={14} />
      <span>{directions.label}</span>
    </a>
  );
  const uncertain = scheduleIssue?.severity === "unknown" && !conflictKept;
  const showIssue = !uncertain || expandedIssue === scheduleIssue?.id;
  const issueLabel = scheduleIssue?.kind === "unknown_duration" ? "Duration missing"
    : scheduleIssue?.kind === "unknown_zone" ? "Time zone missing" : "Check travel time";

  return (
    <div
      className={`travel-leg-connector travel-leg-connector--${variant}`}
      ref={rootRef}
    >
      <div className="travel-leg-main-row">
        {hasPicker ? (
          <div className="travel-leg-picker">
            <button
              type="button"
              className={`travel-leg-trigger tabular${
                isFailed || isMissingLocation ? " travel-leg-trigger--warn" : ""
              }`}
              ref={triggerRef}
              aria-haspopup="menu"
              aria-expanded={open}
              aria-label={`Travel from ${fromTitle} to ${toStop.title}: ${primaryLabel}`}
              onClick={(event) => {
                event.stopPropagation();
                setOpen((prev) => !prev);
              }}
            >
              <ModeIcon mode={activeMode} size={14} />
              <span>{primaryLabel}</span>
              <ChevronDownIcon size={13} />
            </button>

            {open && typeof document !== "undefined" &&
              createPortal(
                <div
                  ref={menuRef}
                  className="travel-leg-menu"
                  data-placement={floating?.placement ?? "bottom"}
                  style={floating?.style}
                  role="menu"
                  aria-label={`Travel mode to ${toStop.title}`}
                  onClick={(event) => event.stopPropagation()}
                >
                  <div className="travel-leg-menu-heading">
                    Travel from {fromTitle} to {toStop.title}
                  </div>
                  {(["walking", "cycling", "driving"] as RouteMode[]).map((modeOption) => (
                    <button
                      key={modeOption}
                      type="button"
                      role="menuitemradio"
                      aria-checked={activeMode === modeOption}
                      className={`travel-leg-menu-item ${activeMode === modeOption ? "travel-leg-menu-item--active" : ""}`}
                      onClick={() => applyChoice(modeOption)}
                    >
                      <ModeIcon mode={modeOption} size={15} />
                      <span>{routeModes[modeOption]}</span>
                      {activeMode === modeOption && (
                        <CheckIcon size={14} className="travel-leg-check" />
                      )}
                    </button>
                  ))}

                  {directionsLink}
                  <div className="travel-leg-menu-divider" />
                  <div className="travel-leg-transit-section">
                    <span className="travel-leg-menu-subheading">
                      Public transport (manual minutes)
                    </span>
                    <div className="travel-leg-transit-presets">
                      {MANUAL_TRANSIT_PRESETS.map((minutes) => (
                        <button
                          key={minutes}
                          type="button"
                          className={`pill tabular${
                            activeMode === "transit" && leg?.manualDurationMinutes === minutes
                              ? " pill--selected"
                              : ""
                          }`}
                          onClick={() => applyChoice("transit", minutes)}
                        >
                          {minutes}m
                        </button>
                      ))}
                    </div>
                    <div className="travel-leg-transit-custom">
                      <input
                        type="number"
                        min={1}
                        max={1440}
                        step={1}
                        aria-label="Manual public transport minutes"
                        className="input input--compact tabular"
                        value={transitMinutesInput}
                        onChange={(event) => setCustomTransitInput(event.target.value)}
                      />
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
                        disabled={!validManualMinutes}
                        onClick={() => applyChoice("transit", parsedManualMinutes)}
                      >
                        Apply
                      </button>
                    </div>
                  </div>

                  <div className="travel-leg-menu-divider" />
                  <button
                    type="button"
                    role="menuitemradio"
                    aria-checked={isSkipped}
                    className={`travel-leg-menu-item ${isSkipped ? "travel-leg-menu-item--active" : ""}`}
                    onClick={() => applyChoice(isSkipped ? "walking" : "skip")}
                  >
                    <ClockIcon size={15} />
                    <span>{isSkipped ? "Restore travel estimate" : "Skip this leg"}</span>
                    {isSkipped && <CheckIcon size={14} className="travel-leg-check" />}
                  </button>
                </div>,
                document.body,
              )}
          </div>
        ) : (
          <span className="travel-leg-static tabular">
            <ModeIcon mode={activeMode} size={14} />
            <span>{primaryLabel}</span>
          </span>
        )}

        {!hasPicker && directionsLink}
        {uncertain && (
          <button
            type="button"
            className="travel-leg-uncertainty"
            aria-expanded={showIssue}
            title={scheduleIssue.message}
            onClick={() => setExpandedIssue(showIssue ? undefined : scheduleIssue.id)}
          >
            <AlertIcon size={14} />
            {issueLabel}
            <ChevronDownIcon size={13} />
          </button>
        )}

        {!scheduleIssue && leg?.shortfallMinutes != null && (
          <span
            className="pill pill--sunset tabular"
            title="Travel takes longer than the time between these stops"
          >
            {leg.shortfallMinutes} min short
          </span>
        )}
      </div>

      {scheduleIssue && showIssue && (
        conflictKept ? (
          <div className="travel-leg-kept-row" role="status">
            <span className="pill tabular">
              {scheduleIssue.shortfallMinutes != null
                ? `Conflict kept · ${scheduleIssue.shortfallMinutes} min short`
                : "Conflict kept"}
            </span>
          </div>
        ) : (
          <div
            className={`travel-leg-issue-banner travel-leg-issue-banner--${scheduleIssue.severity}`}
            role="status"
          >
            <div className="travel-leg-issue-copy">
              <AlertIcon size={14} />
              <span>{scheduleIssue.message}</span>
            </div>
            <div className="travel-leg-issue-actions">
              {canEdit && onSortDayByTime && scheduleIssue.kind === "out_of_order" && (
                <button
                  type="button"
                  className="btn-link"
                  onClick={(event) => {
                    event.stopPropagation();
                    onSortDayByTime();
                  }}
                >
                  Sort by time
                </button>
              )}
              {canEdit && onEditStop && (
                <button
                  type="button"
                  className="btn-link"
                  onClick={(event) => {
                    event.stopPropagation();
                    onEditStop(fromStop ?? toStop);
                  }}
                >
                  Edit
                </button>
              )}
              {canEdit && onMoveStop && (
                <button
                  type="button"
                  className="btn-link"
                  onClick={(event) => {
                    event.stopPropagation();
                    onMoveStop(toStop);
                  }}
                >
                  Move
                </button>
              )}
              {canEdit && fromEndpoint && (
                <button
                  type="button"
                  className="btn-link"
                  onClick={(event) => {
                    event.stopPropagation();
                    setOpen(true);
                  }}
                >
                  Change mode
                </button>
              )}
              {onKeepConflict && (
                <button
                  type="button"
                  className="btn-link"
                  onClick={(event) => {
                    event.stopPropagation();
                    onKeepConflict(scheduleIssue.id);
                  }}
                >
                  Keep conflict
                </button>
              )}
            </div>
          </div>
        )
      )}
    </div>
  );
}
