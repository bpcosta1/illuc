import type { JSX,RefObject } from "react";
import type { TripDaySlot } from "../../../lib/dates";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import type { SlidingIndicatorState } from "../../../lib/useSlidingIndicator";
import { ListIcon,MapIcon } from "../../Icons";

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
        <div className="plan-mobile-bar-slot">
          <div
            ref={mobileBarRef}
            className="map-segments plan-mobile-bar"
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
            renderDayAdd(shownDays[0]!, "plan-mobile-add")}
        </div>
      )}
    </>
  );
}
