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
import { mapGlassOverlayClass } from "../../maps/mapUiClasses";

const planEdgePillLeftClass =
  "plan-edge-pill--left absolute top-4 left-3 z-5 inline-flex items-center gap-1 min-h-11 pointer-coarse:min-h-12 " +
  "px-3.5 py-0 rounded-pill text-[0.875rem] font-[650] [transition:background-color_var(--transition-fast)] " +
  `hover:bg-surface-subtle ${mapGlassOverlayClass} ` +
  "[.plan-stage--island_&]:top-[54%] [.plan-stage--island_&]:left-0 " +
  "[.plan-stage--island_&]:w-auto [.plan-stage--island_&]:gap-[7px] [.plan-stage--island_&]:rounded-r-3xl " +
  "[.plan-stage--island_&]:bg-[var(--plan-floating-bg)] [.plan-stage--island_&]:border-[var(--plan-floating-border)]";

const planMapEdgeToggleClass =
  "plan-map-edge-toggle top-[54%] right-0 inline-flex h-16 items-center justify-center gap-[5px] " +
  "[transform:translateY(-50%)] border border-r-0 border-solid cursor-pointer rounded-l-[18px] " +
  "text-text-primary [box-shadow:-4px_4px_18px_rgba(0,0,0,0.11)] " +
  "[transition:background-color_var(--transition-fast),padding-right_var(--transition-fast),box-shadow_var(--transition-fast),border-color_var(--transition-fast)] " +
  "[[data-resolved-theme=dark]_&]:[box-shadow:-4px_4px_22px_rgba(0,0,0,0.44)] " +
  "focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-2";

const hideMapClass =
  "plan-map-edge-toggle--hide absolute z-6 w-8.5 p-0 bg-[var(--plan-floating-bg)] " +
  "border-[var(--plan-floating-border)] backdrop-filter-[blur(var(--glass-blur))_saturate(120%)]";

const showMapClass = "fixed z-16 py-0 pr-3 pl-2.5 bg-surface border-divider";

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
          className={planEdgePillLeftClass}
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
          className={`${planMapEdgeToggleClass} ${hideMapClass}`}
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
          className={`${planMapEdgeToggleClass} ${showMapClass}`}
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
