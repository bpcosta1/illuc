import type { RefObject } from "react";
import type { TripSnapshot } from "../../api/types";
import { BookmarkIcon, CompassIcon, ListIcon, TicketIcon } from "../../components/Icons";
import type { TripDestination } from "../../lib/tripWorkspaceNav";
import type { SlidingIndicatorState } from "../../lib/useSlidingIndicator";
import { floatingSurfaceClasses } from "./headerClasses";

const tabClasses =
  "trip-tab-btn relative m-0 inline-flex min-h-12 min-w-0 cursor-pointer items-center justify-center gap-[7px] rounded-full border-0 bg-transparent px-2 text-[0.9375rem] font-[550] whitespace-nowrap text-text-secondary [transition:background_150ms_ease,color_150ms_ease] [&>svg]:hidden [&:hover]:bg-surface-subtle aria-selected:bg-transparent aria-selected:[&:hover]:bg-transparent aria-selected:font-bold aria-selected:text-text-primary aria-selected:after:absolute aria-selected:after:bottom-0 aria-selected:after:left-1/2 aria-selected:after:h-[3px] aria-selected:after:w-11 aria-selected:after:-translate-x-1/2 aria-selected:after:rounded-sm aria-selected:after:bg-current aria-selected:after:content-[''] [@media(max-width:900px)]:gap-[5px] [@media(max-width:360px)]:gap-1 [@media(max-width:360px)]:px-1 [@media(max-width:360px)]:text-[0.875rem] min-[960px]:min-h-[50px] min-[960px]:rounded-[18px]";

interface TripSectionTabsProps {
  snapshot: TripSnapshot | null;
  tabsRef: RefObject<HTMLElement | null>;
  tabIndicator: SlidingIndicatorState;
  workspaceTab: TripDestination;
  switchWorkspaceTab: (nextTab: TripDestination) => void;
  floatingHeader: boolean;
}

export function TripSectionTabs({
  snapshot,
  tabsRef,
  tabIndicator,
  workspaceTab,
  switchWorkspaceTab,
  floatingHeader,
}: TripSectionTabsProps) {
  return (
    <>
      {snapshot && (
        <nav
          ref={tabsRef}
          className={`trip-workspace-tabs relative grid min-w-0 grid-cols-4 items-center justify-center gap-1 [@media(max-width:959px)]:w-full [@media(max-width:959px)]:[grid-area:2/1/3/-1] [@media(max-width:520px)]:gap-0.5 min-[960px]:col-start-2 min-[960px]:gap-0 min-[960px]:px-3 ${floatingSurfaceClasses}`}
          role="tablist"
          aria-label="Trip sections"
          data-indicator-ready={tabIndicator.ready || undefined}
          onKeyDown={(event) => {
            if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
            const tabs = Array.from(
              event.currentTarget.querySelectorAll<HTMLButtonElement>(
                "[role=tab]",
              ),
            );
            const activeIndex = tabs.indexOf(
              document.activeElement as HTMLButtonElement,
            );
            if (activeIndex < 0) return;
            event.preventDefault();
            const nextIndex = event.key === "Home" ? 0 : event.key === "End" ? tabs.length - 1 :
              (activeIndex +
                (event.key === "ArrowRight" ? 1 : -1) +
                tabs.length) %
              tabs.length;
            tabs[nextIndex]?.focus();
            tabs[nextIndex]?.click();
          }}
        >
          <button
            type="button"
            role="tab"
            aria-selected={workspaceTab === "plan"}
            tabIndex={workspaceTab === "plan" ? 0 : -1}
            className={tabClasses}
            onClick={() => switchWorkspaceTab("plan")}
          >
            <ListIcon size={16} />
            <span>Plan</span>
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={workspaceTab === "explore"}
            tabIndex={workspaceTab === "explore" ? 0 : -1}
            className={tabClasses}
            onClick={() => switchWorkspaceTab("explore")}
          >
            <CompassIcon size={16} />
            <span>Explore</span>
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={workspaceTab === "saved"}
            tabIndex={workspaceTab === "saved" ? 0 : -1}
            className={tabClasses}
            onClick={() => switchWorkspaceTab("saved")}
          >
            <BookmarkIcon size={16} />
            <span>Saved</span>
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={workspaceTab === "bookings"}
            tabIndex={workspaceTab === "bookings" ? 0 : -1}
            className={tabClasses}
            onClick={() => switchWorkspaceTab("bookings")}
          >
            <TicketIcon size={16} />
            <span>Bookings</span>
          </button>
          {floatingHeader && (
            <span
              className="trip-tab-indicator"
              aria-hidden="true"
              data-ready={tabIndicator.ready || undefined}
              data-animated={tabIndicator.animated || undefined}
              style={tabIndicator.style}
            />
          )}
        </nav>
      )}
    </>
  );
}
