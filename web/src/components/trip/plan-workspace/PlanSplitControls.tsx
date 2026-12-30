import type { KeyboardEvent, MouseEvent, PointerEvent, RefObject } from "react";
import type {
  getPanelDetents,
  PanelDragResult,
  resolvePanelDetent,
} from "../../../lib/planPanelLayout";
import { ChevronLeftIcon, ChevronRightIcon, MapIcon } from "../../Icons";

const gripClass =
  "pointer-events-none grid h-12 w-3.5 place-items-center rounded-full border border-solid " +
  "border-[var(--plan-floating-border)] bg-[var(--plan-floating-bg)] shadow-glass " +
  "backdrop-blur-[var(--glass-blur)] backdrop-saturate-120 transition-[width,height,background-color,border-color] " +
  "duration-[var(--duration-fast)] ease-out motion-reduce:transition-none " +
  "group-hover/divider:h-14 group-hover/divider:bg-surface group-focus-visible/divider:h-14 " +
  "group-focus-visible/divider:bg-surface group-focus-visible/divider:outline-2 " +
  "group-focus-visible/divider:outline-offset-2 group-focus-visible/divider:outline-action";

const gripLineClass =
  "block h-[11px] w-0.5 rounded-full bg-text-secondary/75 transition-[transform,rotate,translate,background-color] " +
  "duration-[var(--duration-fast)] ease-out motion-reduce:transition-none " +
  "group-hover/divider:bg-action group-focus-visible/divider:bg-action " +
  "group-hover/divider:translate-x-[3px] group-focus-visible/divider:translate-x-[3px]";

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
  handleResizePointerDown: (event: PointerEvent<HTMLElement>) => void;
  handleResizeReset: () => void;
  handleResizeKeyDown: (event: KeyboardEvent<HTMLDivElement>) => void;
  wide: boolean;
  mapOpen: boolean;
  leftOpen: boolean;
  expandPanelRef: RefObject<HTMLButtonElement | null>;
  isSavedMode: boolean;
  handleExpandClick: (event: MouseEvent<HTMLButtonElement>) => void;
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
  handleExpandClick,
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
            className={`${gripClass} group-data-[dragging=true]/divider:h-14 group-data-[dragging=true]/divider:bg-surface`}
            aria-hidden="true"
          >
            <span className="h-5 w-0.5 rounded-full bg-text-secondary/75 transition-[height,background-color] duration-200 ease-out motion-reduce:transition-none group-hover/divider:h-6 group-hover/divider:bg-action group-focus-visible/divider:h-6 group-focus-visible/divider:bg-action group-data-[dragging=true]/divider:h-[26px] group-data-[dragging=true]/divider:bg-action" />
          </span>
        </div>
      )}

      {wide && mapOpen && !leftOpen && (
        <button
          type="button"
          ref={expandPanelRef}
          className="plan-expand-handle group/divider absolute z-5 flex h-[72px] w-12 touch-none items-center border-0 bg-transparent p-0 pl-[5px] outline-none cursor-grab active:cursor-grabbing"
          aria-controls={sidePanelId}
          aria-expanded={false}
          aria-label={isSavedMode ? "Expand Saved places panel" : "Expand Days panel"}
          onPointerDown={handleResizePointerDown}
          onClick={handleExpandClick}
        >
          <span
            aria-hidden="true"
            className={`${gripClass} group-hover/divider:w-[30px] group-focus-visible/divider:w-[30px]`}
          >
            <span>
              <span className={`${gripLineClass} origin-[50%_10px] group-hover/divider:-rotate-[35deg] group-focus-visible/divider:-rotate-[35deg]`} />
              <span className={`${gripLineClass} -mt-0.5 origin-[50%_1px] group-hover/divider:rotate-[35deg] group-focus-visible/divider:rotate-[35deg]`} />
            </span>
          </span>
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
