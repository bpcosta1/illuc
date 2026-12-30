import { useRef, type RefObject } from "react";
import type { ExploreGapAnchor } from "../../../lib/exploreGaps";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import type { PlanGapExploreState } from "./usePlanGapExplore";

export function useGapNavigation({
  stage,
  reading,
  state,
  wide,
  phoneView,
  setPhoneView,
  showMap,
}: {
  stage: RefObject<HTMLElement | null>;
  reading: RefObject<HTMLDivElement | null>;
  state: PlanGapExploreState;
  wide: boolean;
  phoneView: PhoneWorkspaceView;
  setPhoneView: (view: PhoneWorkspaceView) => void;
  showMap: () => void;
}) {
  const openingScroll = useRef<number | null>(null);
  const listScroll = useRef<number | null>(null);

  function focus(selector: string) {
    requestAnimationFrame(() => stage.current?.querySelector<HTMLButtonElement>(selector)?.focus({ preventScroll: true }));
  }

  return {
    open(anchor: ExploreGapAnchor) {
      openingScroll.current = reading.current?.scrollTop ?? null;
      state.open(anchor);
      if (wide) {
        showMap();
        focus('[aria-label="Dismiss gap preview"]');
      } else {
        focus('[data-gap-explore-panel] button[aria-label="Close gap ideas"]');
        requestAnimationFrame(() => {
          const scroller = reading.current;
          const after = document.getElementById(`itinerary-stop-${anchor.afterStopId}`);
          if (scroller && after) {
            scroller.scrollTop += after.getBoundingClientRect().top - scroller.getBoundingClientRect().top - 8;
          }
        });
      }
    },
    expand() {
      state.setExpanded(true);
      if (wide) showMap();
      focus('[data-gap-explore-panel] button[aria-label="Close gap ideas"]');
    },
    toggleMap() {
      if (phoneView === "map") {
        setPhoneView("list");
        requestAnimationFrame(() => {
          if (reading.current && listScroll.current !== null) reading.current.scrollTop = listScroll.current;
        });
      } else {
        listScroll.current = reading.current?.scrollTop ?? null;
        showMap();
        setPhoneView("map");
      }
    },
    dismiss() {
      const afterId = state.anchor?.afterStopId;
      if (!wide && phoneView === "map") setPhoneView("list");
      state.close();
      requestAnimationFrame(() => {
        if (reading.current && openingScroll.current !== null) reading.current.scrollTop = openingScroll.current;
        if (afterId) document.getElementById(`explore-gap-${afterId}`)?.focus({ preventScroll: true });
      });
    },
    collapse() {
      state.setExpanded(false);
      focus("[data-gap-expand]");
    },
  };
}
