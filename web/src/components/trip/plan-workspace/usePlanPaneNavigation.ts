import { useEffect,useRef,useState } from "react";
import type { TripSnapshot } from "../../../api/types";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { useStopDrag } from "../useStopDrag";

interface UsePlanPaneNavigationProps {
  canEdit: boolean;
  busy: boolean;
  snapshot: TripSnapshot;
  onReorderStop: TripPlanWorkspaceProps["onReorderStop"];
  committedDay: string;
  isSavedMode: boolean;
  leftOpen: boolean;
  activePhoneView: PhoneWorkspaceView;
  wide: boolean;
  savedScrollTop: number | undefined;
  mapOpen: boolean;
}

export function usePlanPaneNavigation({
  canEdit,
  busy,
  snapshot,
  onReorderStop,
  committedDay,
  isSavedMode,
  leftOpen,
  activePhoneView,
  wide,
  savedScrollTop,
  mapOpen,
}: UsePlanPaneNavigationProps) {
  const panelScrollRef = useRef<HTMLDivElement>(null);
  const [collapsedDays, setCollapsedDays] = useState<Set<string>>(
    () => new Set(),
  );
  const { drag, begin } = useStopDrag(
    canEdit && !busy,
    snapshot.trip.revision,
    (stop, position, date) => {
      if (collapsedDays.has(date)) toggleDayCollapsed(date);
      onReorderStop(stop, position, date);
    },
  );
  const selectedDay = drag?.preview ?? committedDay;
  const scrollShadowKey = isSavedMode ? "saved" : selectedDay;
  const [scrollShadowState, setScrollShadowState] = useState<{
    key: string;
    scrolled: boolean;
  }>({
    key: scrollShadowKey,
    scrolled: false,
  });
  const panelScrolled =
    scrollShadowState.key === scrollShadowKey && scrollShadowState.scrolled;
  const dayStrip = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const strip = dayStrip.current;
    const active = strip?.querySelector<HTMLElement>('[aria-current="page"]');
    if (!strip || !active) return;
    const offset =
      active.getBoundingClientRect().left - strip.getBoundingClientRect().left;
    if (offset < 0 || offset + active.offsetWidth > strip.clientWidth) {
      strip.scrollLeft += offset - (strip.clientWidth - active.offsetWidth) / 2;
    }
  }, [selectedDay, leftOpen, activePhoneView, wide]);

  useEffect(() => {
    const scroller = panelScrollRef.current;
    if (!scroller) return;
    scroller.scrollTop = savedScrollTop ?? 0;
  }, [isSavedMode, activePhoneView, wide, leftOpen, mapOpen, savedScrollTop]);

  function toggleDayCollapsed(date: string) {
    setCollapsedDays((prev) => {
      const next = new Set(prev);
      if (next.has(date)) next.delete(date);
      else next.add(date);
      return next;
    });
  }

  return {
    panelScrollRef,
    collapsedDays,
    drag,
    begin,
    selectedDay,
    scrollShadowKey,
    setScrollShadowState,
    panelScrolled,
    dayStrip,
    toggleDayCollapsed,
  };
}
