import {
  useEffect,
  useLayoutEffect,
  useState,
  type CSSProperties,
  type RefObject,
} from "react";

export interface UseFloatingMenuOptions {
  open: boolean;
  triggerRef: RefObject<HTMLElement | null>;
  menuRef: RefObject<HTMLElement | null>;
  /** Extra container elements whose descendants should not trigger outside-click close. */
  ignoreRefs?: Array<RefObject<HTMLElement | null>>;
  align?: "start" | "end";
  offset?: number;
  viewportPadding?: number;
  preferredMaxHeight?: number;
  /** Minimum height below before preferring to flip upwards when more space exists above. */
  flipThreshold?: number;
  /** Keep position within viewport using fixed coordinates (default true). */
  fixed?: boolean;
  onClose: () => void;
}

export interface FloatingMenuPosition {
  placement: "bottom" | "top";
  style: CSSProperties;
}

/**
 * Computes smart-flipping, viewport-clamped positioning for dropdown menus and popovers
 * and wires outside-pointer and Escape-key dismissal.
 */
export function useFloatingMenu({
  open,
  triggerRef,
  menuRef,
  ignoreRefs,
  align = "start",
  offset = 6,
  viewportPadding = 10,
  preferredMaxHeight = 420,
  flipThreshold = 260,
  fixed = true,
  onClose,
}: UseFloatingMenuOptions): FloatingMenuPosition | null {
  const [position, setPosition] = useState<FloatingMenuPosition | null>(null);

  useLayoutEffect(() => {
    if (!open) return;

    const update = () => {
      const triggerEl = triggerRef.current;
      if (!triggerEl) return;

      const rect = triggerEl.getBoundingClientRect();
      const viewportW = window.innerWidth;
      const viewportH = window.innerHeight;

      if (rect.width === 0 && rect.height === 0) return;

      // Measure actual menu dimensions when mounted; fall back to sensible estimates.
      const menuEl = menuRef.current;
      const measuredHeight = menuEl ? menuEl.scrollHeight : 0;
      const neededHeight = measuredHeight > 0 ? Math.min(measuredHeight + 4, preferredMaxHeight) : flipThreshold;

      // Also consider nearest scrollable ancestor (e.g. left itinerary pane) so menus flip
      // upwards before getting pushed against the bottom edge of a floating card.
      let boundTop = viewportPadding;
      let boundBottom = viewportH - viewportPadding;
      const scrollAncestor = triggerEl.closest<HTMLElement>("[data-floating-boundary], .plan-panel, .trip-members-popover");
      if (scrollAncestor) {
        const ancestorRect = scrollAncestor.getBoundingClientRect();
        boundTop = Math.max(boundTop, ancestorRect.top + 6);
        boundBottom = Math.min(boundBottom, ancestorRect.bottom - 6);
      }

      const spaceBelow = Math.min(viewportH - viewportPadding, boundBottom) - rect.bottom - offset;
      const spaceAbove = rect.top - Math.max(viewportPadding, boundTop) - offset;
      const viewportSpaceBelow = viewportH - viewportPadding - rect.bottom - offset;
      const viewportSpaceAbove = rect.top - viewportPadding - offset;

      const effectiveAbove = fixed ? viewportSpaceAbove : spaceAbove;

      // Flip upwards if the menu doesn't fit below (within panel or viewport) and above has more room.
      const openAbove =
        (spaceBelow < neededHeight || viewportSpaceBelow < neededHeight) &&
        effectiveAbove > Math.min(spaceBelow, viewportSpaceBelow);

      if (!fixed) {
        setPosition({
          placement: openAbove ? "top" : "bottom",
          style: {},
        });
        return;
      }

      const maxHeight = Math.max(
        140,
        Math.min(preferredMaxHeight, openAbove ? viewportSpaceAbove : viewportSpaceBelow),
      );

      const menuWidth = menuEl ? Math.max(menuEl.offsetWidth, 200) : 250;
      let left = align === "end" ? rect.right - menuWidth : rect.left;
      left = Math.min(
        Math.max(viewportPadding, left),
        Math.max(viewportPadding, viewportW - menuWidth - viewportPadding),
      );

      if (openAbove) {
        setPosition({
          placement: "top",
          style: {
            position: "fixed",
            left,
            bottom: viewportH - rect.top + offset,
            top: "auto",
            right: "auto",
            maxHeight,
          },
        });
      } else {
        setPosition({
          placement: "bottom",
          style: {
            position: "fixed",
            left,
            top: rect.bottom + offset,
            bottom: "auto",
            right: "auto",
            maxHeight,
          },
        });
      }
    };

    update();
    const rafId = requestAnimationFrame(update);
    window.addEventListener("resize", update);
    window.addEventListener("scroll", update, true);
    return () => {
      cancelAnimationFrame(rafId);
      window.removeEventListener("resize", update);
      window.removeEventListener("scroll", update, true);
    };
  }, [open, triggerRef, menuRef, align, offset, viewportPadding, preferredMaxHeight, flipThreshold, fixed]);

  useEffect(() => {
    if (!open) return;

    const handlePointerDown = (event: PointerEvent) => {
      const target = event.target as Node | null;
      if (!target) return;
      if (triggerRef.current?.contains(target)) return;
      if (menuRef.current?.contains(target)) return;
      if (ignoreRefs?.some((ref) => ref.current?.contains(target))) return;
      onClose();
    };

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        event.stopPropagation();
        onClose();
        triggerRef.current?.focus();
      }
    };

    document.addEventListener("pointerdown", handlePointerDown);
    document.addEventListener("keydown", handleKeyDown, true);
    return () => {
      document.removeEventListener("pointerdown", handlePointerDown);
      document.removeEventListener("keydown", handleKeyDown, true);
    };
  }, [open, triggerRef, menuRef, ignoreRefs, onClose]);

  return open ? position : null;
}
