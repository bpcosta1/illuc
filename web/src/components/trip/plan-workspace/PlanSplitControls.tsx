import type {
KeyboardEvent as ReactKeyboardEvent,
PointerEvent as ReactPointerEvent,
RefObject,
} from "react";
import type { PanelDragResult } from "../../../lib/planPanelLayout";
import {
getPanelDetents,
resolvePanelDetent,
} from "../../../lib/planPanelLayout";
import {
BookmarkIcon,
ChevronLeftIcon,
ChevronRightIcon,
ListIcon,
MapIcon,
} from "../../Icons";

interface PlanSplitControlsProps {
  canResizePanel: boolean;
  sidePanelId: string;
  stageWidth: number;
  panelDetents: ReturnType<typeof getPanelDetents>;
  resizeDrag: PanelDragResult | null;
  committedDetent: ReturnType<typeof resolvePanelDetent>;
  handleResizePointerDown: (event: ReactPointerEvent<HTMLDivElement>) => void;
  handleResizeReset: () => void;
  handleResizeKeyDown: (event: ReactKeyboardEvent<HTMLDivElement>) => void;
  wide: boolean;
  mapOpen: boolean;
  leftOpen: boolean;
  expandPanelRef: RefObject<HTMLButtonElement | null>;
  isSavedMode: boolean;
  changePanelVisibility: (open: boolean) => void;
  hideMapRef: RefObject<HTMLButtonElement | null>;
  closeMap: () => void;
  showMapRef: RefObject<HTMLButtonElement | null>;
  openMap: () => void;
}

export function PlanSplitControls({
  canResizePanel,
  sidePanelId,
  stageWidth,
  panelDetents,
  resizeDrag,
  committedDetent,
  handleResizePointerDown,
  handleResizeReset,
  handleResizeKeyDown,
  wide,
  mapOpen,
  leftOpen,
  expandPanelRef,
  isSavedMode,
  changePanelVisibility,
  hideMapRef,
  closeMap,
  showMapRef,
  openMap,
}: PlanSplitControlsProps) {
  return (
    <>
      {/* Draggable split divider */}
      {canResizePanel && (
        <div
          role="separator"
          aria-orientation="vertical"
          aria-label="Resize side panel and map"
          aria-controls={sidePanelId}
          aria-valuemin={0}
          aria-valuemax={stageWidth || panelDetents.at(-1)!.width}
          aria-valuenow={
            resizeDrag?.edgeCollapse === "panel"
              ? 0
              : (resizeDrag?.edgeCollapse === "map" && stageWidth) ||
                (resizeDrag?.detent ?? committedDetent).width
          }
          aria-valuetext={
            resizeDrag?.edgeCollapse === "map"
              ? "Full width"
              : resizeDrag?.edgeCollapse === "panel"
                ? "Collapsed"
                : (resizeDrag?.detent ?? committedDetent).label
          }
          tabIndex={0}
          className="plan-resize-handle absolute z-[4] grid w-5 cursor-col-resize touch-none place-items-center outline-none group/divider"
          data-dragging={resizeDrag ? "true" : undefined}
          title="Drag or use arrow keys to resize · Double-click to reset"
          onPointerDown={handleResizePointerDown}
          onDoubleClick={handleResizeReset}
          onKeyDown={handleResizeKeyDown}
        >
          <span
            className="pointer-events-none grid h-11 w-3 place-items-center rounded-full border border-solid border-[var(--plan-floating-border)] bg-[var(--plan-floating-bg)] shadow-glass backdrop-blur-[var(--glass-blur)] backdrop-saturate-120 transition-[height,background-color,border-color,box-shadow] duration-200 ease-out motion-reduce:transition-none group-hover/divider:h-14 group-hover/divider:border-divider group-hover/divider:bg-surface group-focus-visible/divider:h-14 group-focus-visible/divider:border-divider group-focus-visible/divider:bg-surface group-focus-visible/divider:outline-2 group-focus-visible/divider:outline-offset-2 group-focus-visible/divider:outline-action group-data-[dragging=true]/divider:h-14 group-data-[dragging=true]/divider:border-action/25 group-data-[dragging=true]/divider:bg-surface"
            aria-hidden="true"
          >
            <span className="h-4 w-0.5 rounded-full bg-text-secondary/55 transition-[height,background-color] duration-200 ease-out motion-reduce:transition-none group-hover/divider:h-6 group-hover/divider:bg-action group-focus-visible/divider:h-6 group-focus-visible/divider:bg-action group-data-[dragging=true]/divider:h-[26px] group-data-[dragging=true]/divider:bg-action" />
          </span>
        </div>
      )}

      {wide && mapOpen && !leftOpen && (
        <button
          type="button"
          ref={expandPanelRef}
          className="plan-edge-pill plan-edge-pill--left"
          aria-label={
            isSavedMode ? "Expand Saved places panel" : "Expand Days panel"
          }
          onClick={() => changePanelVisibility(true)}
        >
          {isSavedMode ? <BookmarkIcon size={17} /> : <ListIcon size={17} />}
          <span>{isSavedMode ? "Saved places" : "List"}</span>
          <ChevronRightIcon size={16} />
        </button>
      )}

      {/* Docked Right-Edge Slider to Collapse / Expand Map (Desktop only) */}
      {wide && mapOpen && (
        <button
          ref={hideMapRef}
          type="button"
          className="plan-map-edge-toggle plan-map-edge-toggle--hide"
          aria-label="Hide map"
          title="Hide map"
          data-tooltip="Hide map"
          onClick={closeMap}
        >
          <ChevronRightIcon size={18} />
        </button>
      )}

      {wide && !mapOpen && (
        <button
          ref={showMapRef}
          type="button"
          className="plan-map-edge-toggle plan-map-edge-toggle--show"
          aria-label="Show map"
          title="Show map"
          data-tooltip="Show map"
          onClick={openMap}
        >
          <ChevronLeftIcon size={17} />
          <MapIcon size={16} />
        </button>
      )}
    </>
  );
}
