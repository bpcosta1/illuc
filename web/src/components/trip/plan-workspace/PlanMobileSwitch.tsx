import type { JSX } from "react";
import type { TripDaySlot } from "../../../lib/dates";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import { ListMapSwitch } from "../ListMapSwitch";

const planMobileBarSlotClass =
  "plan-mobile-bar-slot pointer-events-none absolute right-3 bottom-[max(12px,env(safe-area-inset-bottom))] left-3 " +
  "z-6 flex items-center justify-center gap-3";

interface PlanMobileSwitchProps {
  wide: boolean;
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
  activePhoneView,
  setPhoneView,
  isSavedMode,
  canEdit,
  shownDays,
  selectedDay,
  renderDayAdd,
}: PlanMobileSwitchProps) {
  if (wide) return null;
  return (
    <div className={planMobileBarSlotClass}>
      <ListMapSwitch view={activePhoneView} onChange={setPhoneView} />
      {!isSavedMode &&
        activePhoneView === "list" &&
        canEdit &&
        shownDays.length === 1 &&
        selectedDay !== "all" &&
        renderDayAdd(shownDays[0]!, "plan-mobile-add pointer-events-auto")}
    </div>
  );
}
