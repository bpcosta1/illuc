import type { Dispatch,RefObject,SetStateAction } from "react";
import type { ItineraryStop,MapsConfig } from "../../../api/types";
import { CloseIcon,FitPinsIcon,MapPinIcon,PlusIcon } from "../../Icons";
import type {
MapCameraView,
MapCanvasControls,
MapPin,
} from "../../maps/MapCanvas";

const planMapToolsClass =
  "plan-map-tools border-[var(--plan-floating-border)] rounded-[25px] overflow-auto [scrollbar-width:thin] " +
  "bg-[var(--plan-floating-bg)] backdrop-filter-[blur(var(--glass-blur))_saturate(120%)] [&_button]:w-12 " +
  "[&_button]:h-12 [&_button]:border-b [&_button]:[border-bottom-style:solid] [&_button]:border-b-divider " +
  "[&_button:last-child]:border-b-0 [@media_(max-width:_959px)]:right-3 [@media_(max-width:_959px)]:[&_button]:w-11 " +
  "[@media_(max-width:_959px)]:[&_button]:h-11 [@media_(max-width:_959px)_and_(max-height:_610px)]:[&_button]:h-9";

interface PlanMapToolsProps {
  showMapControls: boolean;
  mapVisible: boolean;
  mapPhase: "loading" | "ready" | "failed";
  mapControlsRef: RefObject<MapCanvasControls | null>;
  mapCameraView: MapCameraView;
  pins: MapPin[];
  canEdit: boolean;
  capabilities: MapsConfig["capabilities"] | undefined;
  locatingStop: ItineraryStop | undefined;
  pinMode: boolean;
  setPinMode: Dispatch<SetStateAction<boolean>>;
}

export function PlanMapTools({
  showMapControls,
  mapVisible,
  mapPhase,
  mapControlsRef,
  mapCameraView,
  pins,
  canEdit,
  capabilities,
  locatingStop,
  pinMode,
  setPinMode,
}: PlanMapToolsProps) {
  return (
    <>
      {showMapControls && mapVisible && mapPhase === "ready" && (
        <div className={planMapToolsClass} role="group" aria-label="Map actions">
          <button
            type="button"
            className="plan-top-pill-btn"
            aria-label="Zoom in"
            title="Zoom in"
            onClick={() => mapControlsRef.current?.zoomIn()}
          >
            <PlusIcon size={17} />
          </button>
          <button
            type="button"
            className="plan-top-pill-btn"
            aria-label="Zoom out"
            title="Zoom out"
            onClick={() => mapControlsRef.current?.zoomOut()}
          >
            <svg
              width="17"
              height="17"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="1.9"
              strokeLinecap="round"
              aria-hidden="true"
            >
              <path d="M5 12h14" />
            </svg>
          </button>
          <div className="plan-map-tools-sep hidden" aria-hidden="true" />
          <button
            type="button"
            className="plan-top-pill-btn plan-map-3d-btn"
            aria-label={
              mapCameraView.pitch >= 10
                ? "Switch to 2D view"
                : "Switch to 3D view"
            }
            aria-pressed={mapCameraView.pitch >= 10}
            title="Toggle 3D view (right-click and drag to change perspective)"
            onClick={() => mapControlsRef.current?.toggle3D()}
          >
            3D
          </button>
          <button
            type="button"
            className="plan-top-pill-btn"
            aria-label="Reset map north"
            title="Reset map orientation to north"
            onClick={() => mapControlsRef.current?.resetNorth()}
          >
            <svg
              width="17"
              height="17"
              viewBox="0 0 24 24"
              fill="none"
              aria-hidden="true"
              className="plan-map-compass-icon"
              style={{ transform: `rotate(${-mapCameraView.bearing}deg)` }}
            >
              <path
                d="M12 3 19 21l-7-4-7 4 7-18Z"
                stroke="currentColor"
                strokeWidth="1.8"
                strokeLinejoin="round"
              />
              <path d="M12 3v14l-7 4Z" fill="currentColor" />
            </svg>
          </button>
          <div className="plan-map-tools-sep hidden" aria-hidden="true" />
          <button
            type="button"
            className="plan-top-pill-btn"
            aria-label="Fit pins"
            title="Fit pins"
            disabled={!pins.length}
            onClick={() => mapControlsRef.current?.fitPins()}
          >
            <FitPinsIcon />
          </button>
          {canEdit && capabilities?.manualPins && !locatingStop && (
            <button
              type="button"
              className="plan-top-pill-btn"
              aria-pressed={pinMode}
              title={pinMode ? "Cancel pin" : "Drop pin"}
              aria-label={pinMode ? "Cancel pin" : "Drop pin"}
              onClick={() => setPinMode((prev) => !prev)}
            >
              {pinMode ? <CloseIcon /> : <MapPinIcon />}
            </button>
          )}
        </div>
      )}
    </>
  );
}
