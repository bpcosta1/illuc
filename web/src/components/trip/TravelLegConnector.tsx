import { useCallback, useRef, useState } from "react";
import { createPortal } from "react-dom";
import type {
  ItineraryStop,
  Location,
  RouteMode,
  TransitLeg,
  TransitRoute,
  TravelLegMode,
} from "../../api/types";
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
  TrainIcon,
  WalkIcon,
} from "../Icons";
import { Attribution } from "../maps/Attribution";
import { btnClass, btnLinkClass, inputClass, pillClass } from "../uiClasses";

const travelLegDirectionsLinkClass =
  "inline-flex items-center gap-[5px] min-h-8.5 text-[0.8125rem] font-semibold text-text-primary no-underline px-2.5 py-0 rounded-full [transition:background_150ms_ease] [&:hover]:bg-surface-subtle";

const travelLegMenuItemClass =
  "flex items-center gap-[9px] w-full min-h-9.5 px-2.5 py-0 border-0 rounded-[9px] bg-transparent text-text-primary " +
  "text-[0.875rem] font-[520] text-left no-underline cursor-pointer [&:hover]:bg-surface-subtle aria-checked:bg-surface-subtle aria-checked:font-[640] " +
  "focus-visible:bg-surface-subtle";

const travelLegMenuClass =
  "travel-leg-menu fixed z-80 w-[min(296px,calc(100vw_-_24px))] max-h-[min(68dvh,480px)] overflow-y-auto " +
  "overscroll-contain [scrollbar-width:thin] [scrollbar-color:var(--scrollbar-thumb)_transparent] p-[5px] " +
  "rounded-[14px] border border-solid border-divider bg-surface shadow-dialog flex flex-col gap-0.5";

const travelLegClass =
  "inline-flex items-center gap-[5px] min-h-7 px-2 py-0.5 border border-solid border-transparent rounded-pill " +
  "bg-transparent text-text-secondary text-[0.8125rem] font-[520] " +
  "[transition:background-color_var(--transition-fast),color_var(--transition-fast)] " +
  "[.plan-reading_&]:gap-1.5 [.plan-reading_&]:min-h-8.5 [.plan-reading_&]:px-[11px] " +
  "[.plan-reading_&]:bg-surface-subtle";

const travelLegUncertaintyClass =
  "inline-flex items-center gap-[5px] min-h-9 bg-transparent border-0 px-1 py-0 text-text-secondary text-[.8125rem] " +
  "[&:hover]:text-text-primary [&[aria-expanded=true]_svg:last-child]:rotate-[180deg]";

const travelLegTriggerClass =
  `${travelLegClass} travel-leg-trigger [&:hover]:bg-surface-subtle [&:hover]:text-text-primary ` +
  "[.plan-reading_&:hover]:bg-selected";

interface TravelLegConnectorProps {
  fromStop?: ItineraryStop;
  fromOrigin?: DayOrigin;
  toStop: ItineraryStop;
  leg?: TravelLeg;
  scheduleIssue?: NeighborScheduleIssue;
  conflictKept?: boolean;
  canEdit?: boolean;
  routingAvailable: boolean;
  transitAvailable?: boolean;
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
  if (mode === "transit") return <TrainIcon size={size} />;
  if (mode === "skip") return <ClockIcon size={size} />;
  return <WalkIcon size={size} />;
}

function transitModeFallbackLabel(mode: TransitLeg["mode"]): string {
  switch (mode) {
    case "subway":
      return "Metro";
    case "bus":
      return "Bus";
    case "tram":
      return "Tram";
    case "rail":
      return "Train";
    case "ferry":
      return "Ferry";
    default:
      return "Transit";
  }
}

function transitBadgeStyle(leg: TransitLeg): { backgroundColor: string; color: string } | undefined {
  if (!leg.lineColor) return undefined;
  return {
    backgroundColor: leg.lineColor,
    color: leg.lineTextColor ?? "#ffffff",
  };
}

function formatTransitSummaryText(route: TransitRoute): string {
  const transitLegs = route.legs.filter((item) => item.mode !== "walk");
  const lines = transitLegs
    .slice(0, 2)
    .map((item) => item.line || transitModeFallbackLabel(item.mode));
  const extraCount = Math.max(0, transitLegs.length - 2);
  const lineSummary = lines.length
    ? `${lines.join(" -> ")}${extraCount > 0 ? ` +${extraCount}` : ""}`
    : "Transit";
  const singleStopCount =
    transitLegs.length === 1 && transitLegs[0]?.stopCount
      ? ` · ${transitLegs[0].stopCount} ${transitLegs[0].stopCount === 1 ? "stop" : "stops"}`
      : "";
  return `${lineSummary}${singleStopCount} · ${formatTravelMinutes(route.durationSeconds)}`;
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
  transitAvailable = false,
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
    preferredMaxHeight: 480,
    flipThreshold: 340,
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
  const handoffMode: RouteMode | "transit" =
    activeMode === "transit" ? "transit" : routeModeForHandoff;

  const origin: Location | null =
    leg?.fromLocation ??
    fromOrigin?.location ??
    (fromStop ? stopExitLocation(fromStop, toStop.dayDate) : null);
  const destination = leg?.toLocation ?? toStop.location ?? toStop.arrivalLocation ?? null;
  const useRouteOrigin = activeMode !== "skip";
  const directions = destination && (origin || !useRouteOrigin)
    ? buildDirectionsHandoff(destination, useRouteOrigin ? origin : null, handoffMode, directionsProvider)
    : null;

  const isStayOrigin = fromOrigin?.kind === "stay";
  const hasRoute = Boolean(leg?.status === "estimated" && leg.route);
  const transitRoute = activeMode === "transit" ? leg?.transitRoute : undefined;
  const hasTransitRoute = Boolean(leg?.status === "estimated" && transitRoute);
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

  const prefix = isStayOrigin ? `From ${fromTitle} · ` : "";
  const transitLegs = transitRoute
    ? transitRoute.legs.filter((item) => item.mode !== "walk")
    : [];

  const primaryLabel = (() => {
    if (isSkipped) return `${prefix}Travel skipped`;
    if (hasManualTransit && leg?.manualDurationMinutes != null) {
      return `${prefix}${formatTravelMinutes(leg.manualDurationMinutes * 60)} transit (manual)`;
    }
    if (hasTransitRoute && transitRoute) {
      return `${prefix}${formatTransitSummaryText(transitRoute)}`;
    }
    if (hasRoute && leg?.route && (activeMode === "walking" || activeMode === "cycling" || activeMode === "driving")) {
      return `${prefix}${formatTravelLegLabel(activeMode, leg.route)}`;
    }
    if (activeMode === "transit") {
      if (isLoading) return `${prefix}Checking transit...`;
      if (isFailed) return `${prefix}Transit unavailable`;
      if (isMissingLocation) return `${prefix}Unestimated · missing pin`;
      return `${prefix}Transit · set time`;
    }
    if (isLoading) return `${prefix}Calculating ${routeModes[routeModeForHandoff].toLowerCase()}...`;
    if (isFailed) return `${prefix}${routeModes[routeModeForHandoff]} route unavailable`;
    if (isMissingLocation) return `${prefix}Unestimated · missing pin`;
    if (isDisabled || !routingAvailable || !autoEnabled) {
      return `${prefix}${routeModes[routeModeForHandoff]} · No estimate`;
    }
    return `${prefix}${routeModes[routeModeForHandoff]}`;
  })();

  const triggerLabelContent =
    hasTransitRoute && transitRoute ? (
      <span className="inline-flex items-center gap-1.5 min-w-0 flex-wrap">
        {isStayOrigin && <span className="truncate">From {fromTitle} ·</span>}
        <span className="inline-flex items-center gap-1">
          {transitLegs.slice(0, 2).map((step, index) => {
            const customStyle = transitBadgeStyle(step);
            return (
              <span key={`${step.line ?? step.mode}-${index}`} className="inline-flex items-center gap-1">
                {index > 0 && (
                  <span aria-hidden="true" className="text-text-secondary/70 text-[10px]">
                    -&gt;
                  </span>
                )}
                <span
                  style={customStyle}
                  className={`inline-flex items-center justify-center rounded px-1.5 py-[1px] text-[10.5px] font-bold leading-tight tracking-tight ${
                    customStyle ? "" : "bg-text-primary/10 text-text-primary"
                  }`}
                >
                  {step.line || transitModeFallbackLabel(step.mode)}
                </span>
              </span>
            );
          })}
          {transitLegs.length > 2 && (
            <span className="text-[10.5px] font-semibold text-text-secondary">
              +{transitLegs.length - 2}
            </span>
          )}
        </span>
        {transitLegs.length === 1 && transitLegs[0]?.stopCount != null && (
          <span className="text-text-secondary">
            · {transitLegs[0].stopCount} {transitLegs[0].stopCount === 1 ? "stop" : "stops"}
          </span>
        )}
        <span>· {formatTravelMinutes(transitRoute.durationSeconds)}</span>
      </span>
    ) : (
      <span>{primaryLabel}</span>
    );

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
      className={hasPicker ? travelLegMenuItemClass : travelLegDirectionsLinkClass}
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
      className={`relative inline-flex items-center flex-wrap gap-2 travel-leg-connector--${variant}`}
      ref={rootRef}
    >
      <div className="flex flex-wrap items-center gap-2">
        {hasPicker ? (
          <div className="relative inline-flex">
            <button
              type="button"
              className={`${travelLegTriggerClass} tabular-nums${
                isFailed || isMissingLocation ? " border-divider" : ""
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
              {triggerLabelContent}
              <ChevronDownIcon size={13} />
            </button>

            {open && typeof document !== "undefined" &&
              createPortal(
                <div
                  ref={menuRef}
                  className={travelLegMenuClass}
                  data-placement={floating?.placement ?? "bottom"}
                  style={floating?.style}
                  role="menu"
                  aria-label={`Travel mode to ${toStop.title}`}
                  onClick={(event) => event.stopPropagation()}
                >
                  <div className="px-2.5 pt-1.5 pb-1 text-[0.72rem] font-[620] text-text-secondary">
                    Travel from {fromTitle} to {toStop.title}
                  </div>
                  {(["walking", "cycling", "driving"] as RouteMode[]).map((modeOption) => (
                    <button
                      key={modeOption}
                      type="button"
                      role="menuitemradio"
                      aria-checked={activeMode === modeOption}
                      className={travelLegMenuItemClass}
                      onClick={() => applyChoice(modeOption)}
                    >
                      <ModeIcon mode={modeOption} size={15} />
                      <span>{routeModes[modeOption]}</span>
                      {activeMode === modeOption && (
                        <CheckIcon size={14} className="ml-auto" />
                      )}
                    </button>
                  ))}
                  {transitAvailable && (
                    <button
                      type="button"
                      role="menuitemradio"
                      aria-checked={activeMode === "transit" && !hasManualTransit}
                      className={travelLegMenuItemClass}
                      onClick={() => applyChoice("transit", null)}
                    >
                      <TrainIcon size={15} />
                      <span>Public transport</span>
                      {activeMode === "transit" && !hasManualTransit && (
                        <CheckIcon size={14} className="ml-auto" />
                      )}
                    </button>
                  )}

                  {hasTransitRoute && transitRoute && (
                    <div className="mx-1.5 my-1.5 rounded-lg border border-divider bg-surface-subtle/70 p-2.5 text-[12px]">
                      <div className="flex items-center justify-between gap-2 pb-1.5 mb-1.5 border-b border-divider/60">
                        <span className="font-semibold text-text-primary tabular-nums">
                          {formatTravelMinutes(transitRoute.durationSeconds)} ·{" "}
                          {transitRoute.transfers === 0
                            ? "Direct"
                            : `${transitRoute.transfers} ${transitRoute.transfers === 1 ? "transfer" : "transfers"}`}
                        </span>
                        {transitRoute.scheduleType === "typical" && (
                          <span className="rounded-full bg-text-primary/8 px-1.5 py-0.5 text-[10.5px] font-medium text-text-secondary">
                            Typical schedule
                          </span>
                        )}
                      </div>
                      <ol className="m-0 p-0 list-none space-y-1.5">
                        {transitRoute.legs.map((step, index) => {
                          if (step.mode === "walk") {
                            return (
                              <li
                                key={`walk-${index}`}
                                className="flex items-center justify-between gap-2 text-[11.5px] text-text-secondary"
                              >
                                <span className="inline-flex items-center gap-1.5 min-w-0">
                                  <WalkIcon size={12} className="shrink-0 opacity-75" />
                                  <span className="truncate">
                                    Walk {formatTravelMinutes(step.durationSeconds)}
                                    {step.toName ? ` to ${step.toName}` : ""}
                                  </span>
                                </span>
                              </li>
                            );
                          }
                          const customStyle = transitBadgeStyle(step);
                          return (
                            <li
                              key={`transit-${step.line ?? step.mode}-${index}`}
                              className="flex items-start justify-between gap-2 text-[11.5px]"
                            >
                              <div className="flex items-start gap-1.5 min-w-0">
                                <span
                                  style={customStyle}
                                  className={`mt-0.5 inline-flex shrink-0 items-center justify-center rounded px-1.5 py-[1px] text-[10.5px] font-bold leading-tight ${
                                    customStyle ? "" : "bg-text-primary/12 text-text-primary"
                                  }`}
                                >
                                  {step.line || transitModeFallbackLabel(step.mode)}
                                </span>
                                <div className="min-w-0">
                                  <div className="font-medium text-text-primary truncate">
                                    {step.fromName && step.toName
                                      ? `${step.fromName} -> ${step.toName}`
                                      : step.headsign || transitModeFallbackLabel(step.mode)}
                                  </div>
                                  {step.headsign && step.fromName && step.toName && (
                                    <div className="text-[11px] text-text-secondary truncate">
                                      Towards {step.headsign}
                                    </div>
                                  )}
                                </div>
                              </div>
                              <span className="shrink-0 text-[11px] text-text-secondary tabular-nums whitespace-nowrap">
                                {step.stopCount != null
                                  ? `${step.stopCount} ${step.stopCount === 1 ? "stop" : "stops"} · `
                                  : ""}
                                {formatTravelMinutes(step.durationSeconds)}
                              </span>
                            </li>
                          );
                        })}
                      </ol>
                      {transitRoute.attribution.length > 0 && (
                        <div className="mt-2 pt-1.5 border-t border-divider/50">
                          <Attribution labels={transitRoute.attribution} />
                        </div>
                      )}
                    </div>
                  )}

                  {directionsLink}
                  <div className="travel-leg-menu-divider" />
                  <div className="flex flex-col gap-1.5 px-2.5 py-1.5">
                    <span className="text-[0.75rem] font-semibold text-text-secondary">
                      {transitAvailable
                        ? "Manual transit override (minutes)"
                        : "Public transport (manual minutes)"}
                    </span>
                    <div className="flex flex-wrap gap-1">
                      {MANUAL_TRANSIT_PRESETS.map((minutes) => (
                        <button
                          key={minutes}
                          type="button"
                          className={pillClass(
                            activeMode === "transit" && leg?.manualDurationMinutes === minutes
                              ? "selected"
                              : "default",
                            "tabular-nums",
                          )}
                          onClick={() => applyChoice("transit", minutes)}
                        >
                          {minutes}m
                        </button>
                      ))}
                    </div>
                    <div className="flex items-center gap-1.5">
                      <input
                        type="number"
                        min={1}
                        max={1440}
                        step={1}
                        aria-label="Manual public transport minutes"
                        className={inputClass({
                          size: "compact",
                          width: "w-[74px]",
                          minHeight: "min-h-[30px]",
                          padding: "px-1.5 py-0.5",
                          className: "tabular-nums",
                        })}
                        value={transitMinutesInput}
                        onChange={(event) => setCustomTransitInput(event.target.value)}
                      />
                      <button
                        type="button"
                        className={btnClass("secondary", { compact: true })}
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
                    className={travelLegMenuItemClass}
                    onClick={() => applyChoice(isSkipped ? "walking" : "skip")}
                  >
                    <ClockIcon size={15} />
                    <span>{isSkipped ? "Restore travel estimate" : "Skip this leg"}</span>
                    {isSkipped && <CheckIcon size={14} className="ml-auto" />}
                  </button>
                </div>,
                document.body,
              )}
          </div>
        ) : (
          <span className={`${travelLegClass} tabular-nums`}>
            <ModeIcon mode={activeMode} size={14} />
            {triggerLabelContent}
          </span>
        )}

        {!hasPicker && directionsLink}
        {uncertain && (
          <button
            type="button"
            className={travelLegUncertaintyClass}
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
            className={pillClass("sunset", "tabular-nums")}
            title="Travel takes longer than the time between these stops"
          >
            {leg.shortfallMinutes} min short
          </span>
        )}
      </div>

      {scheduleIssue && showIssue && (
        conflictKept ? (
          <div className="mt-1" role="status">
            <span className={pillClass("default", "tabular-nums")}>
              {scheduleIssue.shortfallMinutes != null
                ? `Conflict kept · ${scheduleIssue.shortfallMinutes} min short`
                : "Conflict kept"}
            </span>
          </div>
        ) : (
          <div
            className="travel-leg-issue-banner flex flex-col gap-1 mt-1.5 px-2.5 py-1.5 rounded-field border border-solid border-divider bg-surface-subtle text-[0.8125rem]"
            role="status"
          >
            <div className="flex items-start gap-1.5 text-text-primary">
              <AlertIcon size={14} />
              <span>{scheduleIssue.message}</span>
            </div>
            <div className="flex flex-wrap items-center gap-2.5 text-[0.8125rem]">
              {canEdit && onSortDayByTime && scheduleIssue.kind === "out_of_order" && (
                <button
                  type="button"
                  className={btnLinkClass()}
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
                  className={btnLinkClass()}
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
                  className={btnLinkClass()}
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
                  className={btnLinkClass()}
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
                  className={btnLinkClass()}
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
