import { useEffect, useRef, useState } from "react";
import type { ItineraryStop, RouteMode } from "../../api/types";
import { directionsProviderLabel } from "../../lib/directions";
import {
  buildDirectionsHandoff,
  formatTravelLegLabel,
  routeModes,
  stopExitLocation,
} from "../../lib/maps";
import { useDirectionsProvider } from "../../lib/theme";
import type { TravelLeg } from "../../lib/useDayTravel";
import {
  BikeIcon,
  CarIcon,
  CheckIcon,
  ChevronDownIcon,
  DirectionsIcon,
  WalkIcon,
} from "../Icons";

interface TravelLegConnectorProps {
  fromStop: ItineraryStop;
  toStop: ItineraryStop;
  leg?: TravelLeg;
  routingAvailable: boolean;
  autoEnabled: boolean;
  onSetMode: (fromStopId: string, mode: RouteMode | "skip") => void;
  variant?: "compact" | "expanded";
}

function ModeIcon({ mode, size = 14 }: { mode: RouteMode; size?: number }) {
  if (mode === "cycling") return <BikeIcon size={size} />;
  if (mode === "driving") return <CarIcon size={size} />;
  return <WalkIcon size={size} />;
}

export function TravelLegConnector({
  fromStop,
  toStop,
  leg,
  routingAvailable,
  autoEnabled,
  onSetMode,
  variant = "compact",
}: TravelLegConnectorProps) {
  const [open, setOpen] = useState(false);
  const rootRef = useRef<HTMLDivElement>(null);
  const directionsProvider = useDirectionsProvider();

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (event: PointerEvent) => {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) {
        setOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") setOpen(false);
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  const activeMode: RouteMode = !leg || leg.mode === "skip" ? "walking" : leg.mode;
  const hasRoute = Boolean(leg && leg.mode !== "skip" && leg.route);
  const canChangeMode = Boolean(leg && routingAvailable && autoEnabled);

  const origin = stopExitLocation(fromStop, toStop.dayDate);
  const destination = toStop.location ?? toStop.arrivalLocation;
  const directions =
    origin && destination
      ? buildDirectionsHandoff(destination, origin, activeMode, directionsProvider)
      : null;

  // Hide the connector only when neither an estimate nor a Directions link can be shown.
  if (!hasRoute && !directions) return null;

  const label = hasRoute ? formatTravelLegLabel(activeMode, leg!.route!) : null;
  const providerName = directionsProviderLabel(directionsProvider);

  return (
    <div
      className={`travel-leg-connector travel-leg-connector--${variant}`}
      ref={rootRef}
    >
      {hasRoute && label && (
        canChangeMode ? (
          <div className="travel-leg-picker">
            <button
              type="button"
              className="travel-leg-trigger tabular"
              aria-haspopup="menu"
              aria-expanded={open}
              aria-label={`Travel from ${fromStop.title} to ${toStop.title}: ${label}`}
              onClick={(event) => {
                event.stopPropagation();
                setOpen((prev) => !prev);
              }}
            >
              <ModeIcon mode={activeMode} size={14} />
              <span>{label}</span>
              <ChevronDownIcon size={13} />
            </button>

            {open && (
              <div
                className="travel-leg-menu"
                role="menu"
                aria-label={`Travel mode to ${toStop.title}`}
                onClick={(event) => event.stopPropagation()}
              >
                <div className="travel-leg-menu-heading">Travel to {toStop.title}</div>
                {(["walking", "cycling", "driving"] as RouteMode[]).map((modeOption) => (
                  <button
                    key={modeOption}
                    type="button"
                    role="menuitemradio"
                    aria-checked={activeMode === modeOption}
                    className={`travel-leg-menu-item ${activeMode === modeOption ? "travel-leg-menu-item--active" : ""}`}
                    onClick={() => {
                      onSetMode(fromStop.id, modeOption);
                      setOpen(false);
                    }}
                  >
                    <ModeIcon mode={modeOption} size={15} />
                    <span>{routeModes[modeOption]}</span>
                    {activeMode === modeOption && (
                      <CheckIcon size={14} className="travel-leg-check" />
                    )}
                  </button>
                ))}
              </div>
            )}
          </div>
        ) : (
          <span className="travel-leg-static tabular">
            <ModeIcon mode={activeMode} size={14} />
            <span>{label}</span>
          </span>
        )
      )}

      {directions && (
        <a
          href={directions.url}
          target="_blank"
          rel="noopener noreferrer"
          className="travel-leg-directions-link"
          aria-label={
            directions.includesOrigin
              ? `Directions from ${fromStop.title} to ${toStop.title} in ${providerName}`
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
      )}

      {leg?.shortfallMinutes != null && (
        <span
          className="pill pill--sunset tabular"
          title="Travel takes longer than the time between these stops"
        >
          {leg.shortfallMinutes} min short
        </span>
      )}
    </div>
  );
}
