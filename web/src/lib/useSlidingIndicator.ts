import { useLayoutEffect, useRef, useState, type CSSProperties, type RefObject } from "react";

export interface UseSlidingIndicatorOptions {
  containerRef: RefObject<HTMLElement | null>;
  activeSelector: string;
  /** Dependency key that triggers re-measurement when the active item changes. */
  activeKey: string;
  /** Fixed indicator width (centered beneath active item), or omit to match item width. */
  fixedWidth?: number;
  /** Disable measurement when the indicator is not rendered (e.g. non-floating header). */
  enabled?: boolean;
}

export interface SlidingIndicatorState {
  ready: boolean;
  animated: boolean;
  style: CSSProperties;
}

/**
 * Tracks the active item inside a tablist or segmented control and returns GPU-composited
 * transform/width styles for a smooth sliding indicator without animating on initial mount.
 */
export function useSlidingIndicator({
  containerRef,
  activeSelector,
  activeKey,
  fixedWidth,
  enabled = true,
}: UseSlidingIndicatorOptions): SlidingIndicatorState {
  const [metrics, setMetrics] = useState<{ left: number; width: number } | null>(null);
  const [animated, setAnimated] = useState(false);
  const hasMeasuredRef = useRef(false);

  useLayoutEffect(() => {
    if (!enabled) {
      hasMeasuredRef.current = false;
      return;
    }

    const container = containerRef.current;
    if (!container) return;

    let rafId = 0;

    const measure = () => {
      const activeEl = container.querySelector<HTMLElement>(activeSelector);
      if (!activeEl) return;

      const itemWidth = activeEl.offsetWidth;
      if (itemWidth <= 0) return;

      const width = fixedWidth ? Math.min(fixedWidth, itemWidth) : itemWidth;
      const left = activeEl.offsetLeft + (itemWidth - width) / 2;

      setMetrics((prev) =>
        prev && Math.abs(prev.left - left) < 0.5 && Math.abs(prev.width - width) < 0.5
          ? prev
          : { left, width },
      );

      if (!hasMeasuredRef.current) {
        cancelAnimationFrame(rafId);
        rafId = requestAnimationFrame(() => {
          hasMeasuredRef.current = true;
          setAnimated(true);
        });
      }
    };

    measure();

    let resizeObserver: ResizeObserver | undefined;
    if (typeof ResizeObserver !== "undefined") {
      resizeObserver = new ResizeObserver(measure);
      resizeObserver.observe(container);
    }
    window.addEventListener("resize", measure);

    return () => {
      cancelAnimationFrame(rafId);
      resizeObserver?.disconnect();
      window.removeEventListener("resize", measure);
    };
  }, [containerRef, activeSelector, activeKey, fixedWidth, enabled]);

  const ready = enabled && metrics !== null;

  return {
    ready,
    animated: ready && animated,
    style: metrics
      ? {
          width: `${metrics.width}px`,
          transform: `translate3d(${metrics.left}px, 0, 0)`,
        }
      : {},
  };
}
