import { useEffect, useRef, useState, type PointerEvent } from "react";
import type { ItineraryStop } from "../../api/types";

type Destination = { day: string; gap: number };
type Drag = { id: string; preview?: string; target?: Destination };

function destinationAt(element: Element | null, y: number): Destination | undefined {
  const section = element?.closest<HTMLElement>("[data-drop-day]");
  const day = section?.dataset.dropDay;
  if (!section || !day) return;
  const rows = Array.from(section.querySelectorAll("[data-stop-row]"));
  const gap = rows.findIndex(row => {
    const rect = row.getBoundingClientRect();
    return y < rect.top + rect.height / 2;
  });
  return { day, gap: gap < 0 ? rows.length : gap };
}

export function useStopDrag(
  enabled: boolean,
  revision: number,
  onDrop: (stop: ItineraryStop, position: number, day: string) => void,
) {
  const [drag, setDrag] = useState<Drag>();
  const cancel = useRef<() => void>(undefined);
  useEffect(() => () => cancel.current?.(), [enabled, revision]);

  function begin(event: PointerEvent<HTMLElement>, stop: ItineraryStop, index: number) {
    if (!enabled || !event.isPrimary || event.button !== 0) return;
    const origin = event.target as Element;
    if (origin.closest("a, summary, button") && !origin.closest(".plan-stop-main")) return;
    // Leave ordinary touch swipes available for scrolling the itinerary.
    if (event.pointerType === "touch" && !origin.closest(".plan-stop-pin, .timeline-node")) return;
    const panel = event.currentTarget.closest<HTMLElement>("[data-stop-panel]");
    if (!panel) return;
    const fullList = panel.classList.contains("trip-tab-page");
    const scroll = fullList
      ? document.scrollingElement ?? document.documentElement
      : panel.querySelector<HTMLElement>("[data-stop-scroll]") ?? panel;
    const calendar = panel.querySelector<HTMLElement>(".index-calendar, .itinerary-day-pills, .plan-pane-fixed-header");
    cancel.current?.();
    const { pointerId, clientX, clientY } = event;
    let x = clientX, y = clientY;
    let ghost: HTMLElement | undefined;
    let frame = 0;
    let labelWidth = 0;
    let hover: string | undefined;
    let since = 0;
    let preview: string | undefined;
    let target: Destination | undefined;
    const controller = new AbortController();
    const options = { signal: controller.signal };

    const track = (now: number) => {
      const hit = document.elementFromPoint(x, y);
      const inside = panel.contains(hit);
      const chip = inside ? hit?.closest<HTMLElement>("[data-preview-day]") : null;
      const date = chip?.dataset.previewDay;
      if (hover !== date) {
        hover = date;
        since = now;
      }
      let changed = false;
      if (date && date !== preview && now - since >= 320) {
        preview = date;
        scroll.scrollTop = fullList ? scroll.scrollTop + panel.getBoundingClientRect().top : 0;
        changed = true;
      }
      if (inside) {
        const strip = hit?.closest<HTMLElement>(".index-days, .itinerary-day-pills, .plan-date-scroll");
        if (strip) {
          const rect = strip.getBoundingClientRect();
          strip.scrollLeft += x < rect.left + 18 ? -5 : x > rect.right - 18 ? 5 : 0;
        } else {
          const bottom = fullList ? window.innerHeight : scroll.getBoundingClientRect().bottom;
          const top = calendar?.getBoundingClientRect().bottom ?? 0;
          scroll.scrollTop += y > bottom - 42 ? 8 : y >= top && y < top + 32 ? -8 : 0;
        }
      }
      const next = inside ? destinationAt(hit, y) : undefined;
      if (changed || next?.day !== target?.day || next?.gap !== target?.gap) {
        target = next;
        setDrag({ id: stop.id, preview, target });
      }
      frame = requestAnimationFrame(track);
    };

    const move = (e: globalThis.PointerEvent) => {
      if (e.pointerId !== pointerId) return;
      x = e.clientX;
      y = e.clientY;
      if (!ghost) {
        if (Math.hypot(x - clientX, y - clientY) < 6) return;
        panel.setPointerCapture(pointerId);
        ghost = document.createElement("div");
        ghost.className = "stop-drag-label";
        ghost.textContent = stop.title;
        document.body.append(ghost);
        labelWidth = ghost.offsetWidth;
        setDrag({ id: stop.id });
        frame = requestAnimationFrame(track);
      }
      const left = Math.max(8, Math.min(x + 16, window.innerWidth - labelWidth - 8));
      const top = y > 70 ? y - 58 : y + 14;
      ghost.style.transform = `translate(${left}px, ${top}px)`;
    };

    function finish() {
      controller.abort();
      cancelAnimationFrame(frame);
      ghost?.remove();
      cancel.current = undefined;
      setDrag(undefined);
    }

    const release = (e: globalThis.PointerEvent) => {
      if (e.pointerId !== pointerId) return;
      const hit = document.elementFromPoint(e.clientX, e.clientY);
      const drop = ghost && panel.contains(hit) ? destinationAt(hit, e.clientY) : undefined;
      finish();
      if (!drop) return;
      // The visible list still includes the source until the server confirms the move.
      const offset = drop.day === stop.dayDate && index < drop.gap ? 1 : 0;
      onDrop(stop, drop.gap - offset, drop.day);
    };

    cancel.current = finish;
    window.addEventListener("pointermove", move, options);
    window.addEventListener("pointerup", release, options);
    window.addEventListener("pointercancel", finish, options);
    window.addEventListener("blur", finish, options);
    window.addEventListener("keydown", e => {
      if (e.key === "Escape") finish();
    }, options);
  }
  return { drag, begin };
}
