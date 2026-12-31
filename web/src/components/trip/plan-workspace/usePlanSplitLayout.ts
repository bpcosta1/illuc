import {
useCallback,
useEffect,
useMemo,
useRef,
useState,
type CSSProperties,
type KeyboardEvent as ReactKeyboardEvent,
type MouseEvent as ReactMouseEvent,
type PointerEvent as ReactPointerEvent,
} from "react";
import {
getPanelBounds,
getPanelDetents,
readStoredPanelWidth,
resolvePanelDetent,
resolvePanelDrag,
writeStoredPanelWidth,
type PanelDetentId,
type PanelDragResult,
} from "../../../lib/planPanelLayout";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";

const DRAG_SLOP = 4;
const REOPEN_DISTANCE = 32;

interface UsePlanSplitLayoutProps {
  phoneView: TripPlanWorkspaceProps["phoneView"];
  onPhoneViewChange: TripPlanWorkspaceProps["onPhoneViewChange"];
  mapOpen: boolean;
  wide: boolean;
  onHideMap: TripPlanWorkspaceProps["onHideMap"];
  onShowMap: TripPlanWorkspaceProps["onShowMap"];
}

export function usePlanSplitLayout({
  phoneView,
  onPhoneViewChange,
  mapOpen,
  wide,
  onHideMap,
  onShowMap,
}: UsePlanSplitLayoutProps) {
  const stageRef = useRef<HTMLElement>(null);
  const collapsePanelRef = useRef<HTMLButtonElement>(null);
  const expandPanelRef = useRef<HTMLButtonElement>(null);
  const showMapRef = useRef<HTMLButtonElement>(null);
  const hideMapRef = useRef<HTMLButtonElement>(null);
  const [leftOpen, setLeftOpen] = useState(() => {
    try {
      return localStorage.getItem("illuc.plan.leftOpen") !== "false";
    } catch {
      return true;
    }
  });
  const [stageWidth, setStageWidth] = useState(0);
  const [stageHeight, setStageHeight] = useState(0);
  const [panelPreference, setPanelPreference] = useState(readStoredPanelWidth);
  const [resizeDrag, setResizeDrag] = useState<PanelDragResult | null>(null);
  const resizeCleanupRef = useRef<(() => void) | null>(null);
  const suppressExpandClick = useRef(false);
  const [internalPhoneView, setInternalPhoneView] =
    useState<PhoneWorkspaceView>("list");
  const activePhoneView: PhoneWorkspaceView = phoneView ?? internalPhoneView;
  const setPhoneView = useCallback(
    (next: PhoneWorkspaceView) => {
      if (onPhoneViewChange) onPhoneViewChange(next);
      else setInternalPhoneView(next);
    },
    [onPhoneViewChange],
  );
  useEffect(() => {
    try {
      localStorage.setItem("illuc.plan.leftOpen", String(leftOpen));
    } catch {
      /* Storage may be disabled. */
    }
  }, [leftOpen]);

  useEffect(() => {
    const element = stageRef.current;
    if (!element || typeof ResizeObserver === "undefined") return;
    const observer = new ResizeObserver((entries) => {
      const { width, height } = entries[0]?.contentRect ?? element.getBoundingClientRect();
      if (width > 0) setStageWidth(Math.round(width));
      if (height > 0) setStageHeight(Math.round(height));
    });
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  useEffect(
    () => () => {
      resizeCleanupRef.current?.();
    },
    [],
  );

  const panelBounds = getPanelBounds(stageWidth);
  const panelDetents = useMemo(() => getPanelDetents(stageWidth), [stageWidth]);
  const committedDetent = resolvePanelDetent(panelPreference, panelDetents);
  const panelWidth = resizeDrag?.width ?? committedDetent.width;
  const canResizePanel = mapOpen && wide && leftOpen && panelBounds.canResize;

  const changePanelVisibility = useCallback((open: boolean) => {
    const trigger = document.activeElement;
    setLeftOpen(open);
    requestAnimationFrame(() => {
      // Do not steal focus if the traveler already moved into map search.
      if (document.activeElement !== trigger && document.activeElement !== document.body) return;
      (open ? collapsePanelRef : expandPanelRef).current?.focus({ preventScroll: true });
    });
  }, []);

  const closeMap = useCallback(() => {
    onHideMap();
    requestAnimationFrame(() => showMapRef.current?.focus());
  }, [onHideMap]);

  const openMap = () => {
    onShowMap?.();
    requestAnimationFrame(() => hideMapRef.current?.focus());
  };

  const commitPanelDetent = useCallback((preference: PanelDetentId) => {
    setPanelPreference(preference);
    writeStoredPanelWidth(preference);
  }, []);

  const handleResizeReset = useCallback(() => {
    commitPanelDetent("default");
  }, [commitPanelDetent]);

  const handleExpandClick = (event: ReactMouseEvent<HTMLButtonElement>) => {
    // A captured pointer can emit a click even after a cancelled drag.
    if (event.detail === 0 || !suppressExpandClick.current) changePanelVisibility(true);
  };

  const handleResizePointerDown = useCallback(
    (event: ReactPointerEvent<HTMLElement>) => {
      if (event.button !== 0 || resizeCleanupRef.current) return;
      const stage = stageRef.current;
      if (!stage) return;
      const rect = stage.getBoundingClientRect();
      const measuredStageWidth = Math.round(rect.width) || stageWidth;
      const opening = event.currentTarget === expandPanelRef.current;
      if (!opening && !getPanelBounds(measuredStageWidth).canResize) return;
      suppressExpandClick.current = false;

      event.preventDefault();
      const handleEl = event.currentTarget;
      handleEl.focus({ preventScroll: true });
      if (measuredStageWidth > 0) setStageWidth(measuredStageWidth);

      const initialDetent = resolvePanelDetent(
        panelPreference,
        getPanelDetents(measuredStageWidth),
      );
      const grabOffset = event.clientX - rect.left - initialDetent.width;
      const startX = event.clientX;
      const panel = opening ? stage.querySelector<HTMLElement>(".plan-panel--left") : null;
      const travel = panel ? panel.offsetLeft + panel.offsetWidth : 0;
      let latest: PanelDragResult = {
        width: initialDetent.width,
        detent: initialDetent,
        edgeCollapse: null,
      };
      let moved = false;

      const pointerId = event.pointerId;
      try {
        handleEl.setPointerCapture(pointerId);
      } catch {
        // Synthetic pointer events may not have an active pointer id.
      }

      const previousCursor = document.body.style.cursor;
      document.body.style.cursor = "col-resize";

      const cleanup = () => {
        if (opening) {
          stage.style.removeProperty("--plan-collapse");
          delete stage.dataset.revealing;
        }
        window.removeEventListener("pointermove", onMove);
        window.removeEventListener("pointerup", onUp);
        window.removeEventListener("pointercancel", onCancel);
        window.removeEventListener("keydown", onKey);
        window.removeEventListener("blur", onCancel);
        handleEl.removeEventListener("lostpointercapture", onCancel);
        document.body.style.cursor = previousCursor;
        if (handleEl.hasPointerCapture?.(pointerId))
          handleEl.releasePointerCapture(pointerId);
        resizeCleanupRef.current = null;
      };

      const update = (clientX: number) => {
        const currentRect = stage.getBoundingClientRect();
        const liveStageWidth =
          Math.round(currentRect.width) || measuredStageWidth;
        const rawWidth = clientX - currentRect.left - grabOffset;
        latest = resolvePanelDrag(rawWidth, liveStageWidth, latest);
      };

      const onMove = (moveEvent: PointerEvent) => {
        if (
          moveEvent.pointerId !== pointerId ||
          (!moved && Math.abs(moveEvent.clientX - startX) < DRAG_SLOP)
        )
          return;
        moved = true;
        if (opening) {
          suppressExpandClick.current = true;
          const progress = (moveEvent.clientX - startX) / Math.max(1, travel);
          stage.dataset.revealing = "true";
          stage.style.setProperty("--plan-collapse", String(1 - Math.min(1, Math.max(0, progress))));
          return;
        }
        update(moveEvent.clientX);
        setResizeDrag(latest);
      };

      const onUp = (upEvent: PointerEvent) => {
        if (upEvent.pointerId !== pointerId) return;
        cleanup();
        if (opening) {
          const distance = upEvent.clientX - startX;
          suppressExpandClick.current = moved || Math.abs(distance) >= DRAG_SLOP;
          if (distance >= REOPEN_DISTANCE) changePanelVisibility(true);
          return;
        }
        setResizeDrag(null);
        if (!moved && Math.abs(upEvent.clientX - startX) < DRAG_SLOP) return;
        update(upEvent.clientX);
        if (latest.edgeCollapse === "panel") {
          changePanelVisibility(false);
        } else if (latest.edgeCollapse === "map") {
          closeMap();
        } else {
          commitPanelDetent(latest.detent.id);
        }
      };

      const onCancel = (cancelEvent: Event) => {
        if ("pointerId" in cancelEvent && cancelEvent.pointerId !== pointerId)
          return;
        cleanup();
        if (opening) suppressExpandClick.current = true;
        setResizeDrag(null);
      };

      const onKey = (keyEvent: KeyboardEvent) => {
        if (keyEvent.key === "Escape") {
          keyEvent.preventDefault();
          onCancel(keyEvent);
        }
      };

      resizeCleanupRef.current = cleanup;
      window.addEventListener("pointermove", onMove);
      window.addEventListener("pointerup", onUp);
      window.addEventListener("pointercancel", onCancel);
      window.addEventListener("keydown", onKey);
      window.addEventListener("blur", onCancel);
      handleEl.addEventListener("lostpointercapture", onCancel);
    },
    [
      changePanelVisibility,
      closeMap,
      commitPanelDetent,
      stageWidth,
      panelPreference,
    ],
  );

  const handleResizeKeyDown = useCallback(
    (event: ReactKeyboardEvent<HTMLDivElement>) => {
      if (resizeCleanupRef.current) return;
      const index = panelDetents.indexOf(committedDetent);
      switch (event.key) {
        case "ArrowLeft": {
          const previous = panelDetents[index - 1];
          if (previous) commitPanelDetent(previous.id);
          else changePanelVisibility(false);
          break;
        }
        case "ArrowRight": {
          const next = panelDetents[index + 1];
          if (next) commitPanelDetent(next.id);
          else closeMap();
          break;
        }
        case "Home":
          commitPanelDetent(panelDetents[0].id);
          break;
        case "End":
          closeMap();
          break;
        case "0":
          handleResizeReset();
          break;
        default:
          return;
      }
      event.preventDefault();
    },
    [
      changePanelVisibility,
      closeMap,
      commitPanelDetent,
      committedDetent,
      handleResizeReset,
      panelDetents,
    ],
  );

  const stageStyle = useMemo(
    () =>
      ({
        "--plan-width-target": `${panelWidth}px`,
        "--map-inset-left": wide
          ? `calc(12px + (min(var(--plan-width), ${panelBounds.maxWidth}px) + 36px) * (1 - var(--plan-collapse)))`
          : "12px",
        "--map-inset-right": "12px",
        "--map-zoom-top": "66px",
      }) as CSSProperties,
    [wide, panelBounds.maxWidth, panelWidth],
  );

  return {
    stageRef,
    collapsePanelRef,
    expandPanelRef,
    showMapRef,
    hideMapRef,
    leftOpen,
    stageWidth,
    stageHeight,
    resizeDrag,
    activePhoneView,
    setPhoneView,
    panelDetents,
    committedDetent,
    panelWidth,
    canResizePanel,
    changePanelVisibility,
    closeMap,
    openMap,
    handleResizeReset,
    handleResizePointerDown,
    handleExpandClick,
    handleResizeKeyDown,
    stageStyle,
  };
}
