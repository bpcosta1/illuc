import { useEffect, useRef, useState } from "react";
import type { ItineraryStop, RouteMode } from "../../api/types";
import {
  buildDirectionsUrl,
  formatTravelLegLabel,
  routeModes,
  stopExitLocation,
} from "../../lib/maps";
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

  if (!leg) return null;

  const isSkipped = leg.mode === "skip";
  const activeMode: RouteMode = leg.mode === "skip" ? "walking" : leg.mode;
  const hasRoute = Boolean(!isSkipped && leg.route);
  const canChangeMode = routingAvailable && autoEnabled;

  // When routing is disabled or failed without a saved route, never invent travel times.
  if (!hasRoute && !isSkipped && !canChangeMode) return null;
  if (!hasRoute && !isSkipped) return null;

  const label = isSkipped
    ? "Travel skipped"
    : formatTravelLegLabel(activeMode, leg.route!);
  const directionsUrl = buildDirectionsUrl(
    toStop.location,
    stopExitLocation(fromStop),
    activeMode,
  );

  return (
    <div
      className={`travel-leg-connector travel-leg-connector--${variant}`}
      ref={rootRef}
    >
      {canChangeMode ? (
        <div className="travel-leg-picker">
          <button
            type="button"
            className={`travel-leg-trigger tabular ${isSkipped ? "travel-leg-trigger--skipped" : ""}`}
            aria-haspopup="menu"
            aria-expanded={open}
            aria-label={`Travel from ${fromStop.title} to ${toStop.title}: ${label}`}
            onClick={(event) => {
              event.stopPropagation();
              setOpen((prev) => !prev);
            }}
          >
            {!isSkipped && <ModeIcon mode={activeMode} size={14} />}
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
              {(["walking", "cycling", "driving"] as RouteMode[]).map((modeOption) => (
                <button
                  key={modeOption}
                  type="button"
                  role="menuitemradio"
                  aria-checked={leg.mode === modeOption}
                  className="travel-leg-menu-item"
                  onClick={() => {
                    onSetMode(fromStop.id, modeOption);
                    setOpen(false);
                  }}
                >
                  <ModeIcon mode={modeOption} size={15} />
                  <span>{routeModes[modeOption]}</span>
                  {leg.mode === modeOption && <CheckIcon size={14} className="travel-leg-check" />}
                </button>
              ))}
              <button
                type="button"
                role="menuitemradio"
                aria-checked={isSkipped}
                className="travel-leg-menu-item"
                onClick={() => {
                  onSetMode(fromStop.id, "skip");
                  setOpen(false);
                }}
              >
                <span>Skip leg</span>
                {isSkipped && <CheckIcon size={14} className="travel-leg-check" />}
              </button>
              {directionsUrl && (
                <a
                  href={directionsUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  role="menuitem"
                  className="travel-leg-menu-item travel-leg-menu-link"
                  onClick={() => setOpen(false)}
                >
                  <DirectionsIcon size={15} />
                  <span>Directions</span>
                </a>
              )}
            </div>
          )}
        </div>
      ) : (
        <span className="travel-leg-static tabular">
          <ModeIcon mode={activeMode} size={14} />
          <span>{label}</span>
        </span>
      )}

      {leg.shortfallMinutes != null && (
        <span className="pill pill--sunset tabular" title="Travel takes longer than the time between these stops">
          {leg.shortfallMinutes} min short
        </span>
      )}
      {variant === "expanded" && directionsUrl && (
        <a
          href={directionsUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="travel-leg-directions-link"
          aria-label={`Directions from ${fromStop.title} to ${toStop.title}`}
        >
          <DirectionsIcon size={13} />
          <span>Directions</span>
        </a>
      )}
    </div>
  );
}
