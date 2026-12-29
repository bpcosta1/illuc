import type { JSX,RefObject } from "react";
import type { TripDaySlot } from "../../../lib/dates";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import type { SlidingIndicatorState } from "../../../lib/useSlidingIndicator";
import { ListIcon,MapIcon } from "../../Icons";
import { mapSegmentsClass } from "../../maps/mapUiClasses";

const planMobileBarSlotClass =
  "plan-mobile-bar-slot pointer-events-none absolute right-3 bottom-[max(12px,env(safe-area-inset-bottom))] left-3 " +
  "z-6 flex justify-center [@media_(max-width:_959px)]:gap-3 [@media_(max-width:_959px)]:items-center";

const planMobileBarClass =
  "plan-mobile-bar pointer-events-auto min-h-12 w-[min(260px,100%)] shadow-dialog border border-solid border-divider " +
  "[&_button]:min-h-12 [&_button]:flex-1 [@media_(max-width:_959px)]:w-auto [@media_(max-width:_959px)]:p-1 " +
  "[@media_(max-width:_959px)]:rounded-pill [@media_(max-width:_959px)]:bg-[var(--plan-floating-bg)] " +
  "[@media_(max-width:_959px)]:border-[var(--plan-floating-border)] " +
  "[@media_(max-width:_959px)]:backdrop-filter-[blur(var(--glass-blur))_saturate(120%)] " +
  "[@media_(max-width:_959px)]:[&_button]:flex [@media_(max-width:_959px)]:[&_button]:items-center " +
  "[@media_(max-width:_959px)]:[&_button]:justify-center [@media_(max-width:_959px)]:[&_button]:gap-[7px] " +
  "[@media_(max-width:_959px)]:[&_button]:min-w-22 [@media_(max-width:_959px)]:[&_button]:px-3 " +
  "[@media_(max-width:_959px)]:[&_button]:py-0 [@media_(max-width:_959px)]:[&_button]:rounded-pill " +
  "[@media_(max-width:_959px)]:[&_button]:min-h-11 " +
  "[@media_(max-width:_959px)]:[&:not([data-indicator-ready=true])_button[aria-pressed=true]]:shadow-soft " +
  "[@media_(max-width:_959px)]:[&:not([data-indicator-ready=true])_button[aria-pressed=true]]:text-text-primary " +
  "[@media_(max-width:_959px)]:[&:not([data-indicator-ready=true])_button[aria-pressed=true]]:bg-surface";

interface PlanMobileSwitchProps {
  wide: boolean;
  mobileBarRef: RefObject<HTMLDivElement | null>;
  mobileSwitchIndicator: SlidingIndicatorState;
  activePhoneView: PhoneWorkspaceView;
  setPhoneView: (next: PhoneWorkspaceView) => void;
  isSavedMode: boolean;
  canEdit: boolean;
  shownDays: TripDaySlot[];
  selectedDay: string;
  renderDayAdd: (slot: TripDaySlot, className: string) => JSX.Element;
}

export function PlanMobileSwitch({
  wide,
  mobileBarRef,
  mobileSwitchIndicator,
  activePhoneView,
  setPhoneView,
  isSavedMode,
  canEdit,
  shownDays,
  selectedDay,
  renderDayAdd,
}: PlanMobileSwitchProps) {
  return (
    <>
      {/* Single Mobile List / Map Switch (< 960px) */}
      {!wide && (
        <div className={planMobileBarSlotClass}>
          <div
            ref={mobileBarRef}
            className={`${mapSegmentsClass} ${planMobileBarClass}`}
            role="group"
            aria-label="Switch between list and map"
            data-indicator-ready={mobileSwitchIndicator.ready || undefined}
          >
            <span
              className="plan-mobile-bar-thumb"
              aria-hidden="true"
              data-ready={mobileSwitchIndicator.ready || undefined}
              data-animated={mobileSwitchIndicator.animated || undefined}
              style={mobileSwitchIndicator.style}
            />
            <button
              type="button"
              aria-pressed={activePhoneView === "list"}
              onClick={() => setPhoneView("list")}
            >
              <ListIcon size={18} />
              List
            </button>
            <button
              type="button"
              aria-pressed={activePhoneView === "map"}
              onClick={() => setPhoneView("map")}
            >
              <MapIcon size={18} />
              Map
            </button>
          </div>
          {!isSavedMode &&
            activePhoneView === "list" &&
            canEdit &&
            shownDays.length === 1 &&
            selectedDay !== "all" &&
            renderDayAdd(shownDays[0]!, "plan-mobile-add pointer-events-auto")}
        </div>
      )}
    </>
  );
}
