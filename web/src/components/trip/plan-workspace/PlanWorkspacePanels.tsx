import type { ReactNode, RefObject } from "react";
import type { AddTripChoice, StopCategory } from "../../../api/types";
import { formatLocalDateLong, type TripDaySlot } from "../../../lib/dates";
import type { TravelLeg } from "../../../lib/useDayTravel";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import { ChevronLeftIcon, EditIcon, ShareIcon } from "../../Icons";
import { AddStopCategoryButton } from "../AddStopCategoryButton";
import { DayTravelSummary } from "../TravelTotalsBanner";
import {
  editDayClass,
  planCollapseBtnClass,
  planDayDateClass,
  planPanelLeftClass,
} from "./planWorkspaceClasses";

export function PlanDayAdd({
  slot,
  className,
  busy,
  onAddChoice,
  onAddStop,
}: {
  slot: TripDaySlot;
  className: string;
  busy: boolean;
  onAddChoice?: (dayDate: string, choice: AddTripChoice) => void;
  onAddStop: (dayDate: string, defaultCategory?: StopCategory) => void;
}) {
  return (
    <div className={className}>
      <AddStopCategoryButton
        dayLabel={formatLocalDateLong(slot.date)}
        label="Add stop"
        disabled={busy}
        onSelectChoice={
          onAddChoice ? (choice) => onAddChoice(slot.date, choice) : undefined
        }
        onSelectCategory={(category) => onAddStop(slot.date, category)}
      />
    </div>
  );
}

export function PlanDayHeaderContent({
  slot,
  dayIndex,
  selectedDay,
  dayLegs,
  isCollapsed,
  canEdit,
  busy,
  onToggleDayCollapsed,
  onEditDay,
  onShareDay,
  onAddChoice,
  onAddStop,
}: {
  slot: TripDaySlot;
  dayIndex: number;
  selectedDay: string;
  dayLegs: TravelLeg[];
  isCollapsed: boolean;
  canEdit: boolean;
  busy: boolean;
  onToggleDayCollapsed: (date: string) => void;
  onEditDay?: (slot: TripDaySlot) => void;
  onShareDay?: (slot: TripDaySlot) => void;
  onAddChoice?: (dayDate: string, choice: AddTripChoice) => void;
  onAddStop: (dayDate: string, defaultCategory?: StopCategory) => void;
}) {
  const longDate = formatLocalDateLong(slot.date);
  const dayHeading =
    selectedDay === "all" ? longDate : `Day ${slot.dayNumber ?? dayIndex + 1}`;

  return (
    <>
      <header className="plan-day-card-header flex [align-items:start] gap-3 flex-nowrap justify-between [@container_(max-width:380px)]:gap-1.5">
        <div className="min-w-0 flex-1">
          {selectedDay === "all" && slot.title && (
            <p className="mx-0 mt-0 mb-1 text-[0.8125rem] text-text-secondary tabular-nums">
              {longDate}
            </p>
          )}
          {slot.isOutsideTripRange && (
            <span className="rounded-pill px-1.5 py-px text-[0.6875rem] font-bold text-[color:var(--color-sunset-text)] bg-[var(--color-sunset-surface)]">
              Outside trip dates
            </span>
          )}
          <h2 id={`plan-day-heading-${slot.date}`} className={planDayDateClass}>
            {slot.title || dayHeading}
          </h2>
          <DayTravelSummary
            stopCount={slot.stops.length}
            legs={dayLegs}
            collapsed={isCollapsed}
            onToggle={() => onToggleDayCollapsed(slot.date)}
          />
        </div>
        <div className="inline-flex items-center gap-2 [@container_(max-width:380px)]:gap-1">
          {onShareDay && (
            <button
              type="button"
              className={editDayClass}
              aria-label={`Share itinerary for ${longDate}`}
              title="Share or export day"
              onClick={() => onShareDay(slot)}
            >
              <ShareIcon size={17} />
            </button>
          )}
          {canEdit && onEditDay && (
            <button
              type="button"
              className={editDayClass}
              aria-label={`Edit details for ${longDate}`}
              title="Edit day title and note"
              onClick={() => onEditDay(slot)}
            >
              <EditIcon size={17} />
            </button>
          )}
          {canEdit && (
            <PlanDayAdd
              slot={slot}
              className={`plan-day-add${selectedDay !== "all" ? " [@media_(max-width:_959px)]:hidden" : ""}`}
              busy={busy}
              onAddChoice={onAddChoice}
              onAddStop={onAddStop}
            />
          )}
        </div>
      </header>
      {slot.notes && (
        <p className="m-0 text-[0.9rem] leading-[1.48] wrap-anywhere whitespace-pre-wrap text-text-secondary">
          {slot.notes}
        </p>
      )}
    </>
  );
}

export function PlanWorkspaceSidePanels({
  wide,
  leftOpen,
  mapOpen,
  sidePanelId,
  isSavedMode,
  collapsePanelRef,
  activePhoneView,
  changePanelVisibility,
  content,
}: {
  wide: boolean;
  leftOpen: boolean;
  mapOpen: boolean;
  sidePanelId: string;
  isSavedMode: boolean;
  collapsePanelRef: RefObject<HTMLButtonElement | null>;
  activePhoneView: PhoneWorkspaceView;
  changePanelVisibility: (open: boolean) => void;
  content: ReactNode;
}) {
  return (
    <>
      {wide && (leftOpen || !mapOpen) && (
        <aside
          id={sidePanelId}
          className={`absolute z-5 flex flex-col min-w-0 ${planPanelLeftClass}`}
          aria-label={isSavedMode ? "Saved places" : "Days"}
        >
          {content}
          {mapOpen && (
            <button
              ref={collapsePanelRef}
              type="button"
              className={planCollapseBtnClass}
              aria-label={
                isSavedMode
                  ? "Collapse Saved places panel"
                  : "Collapse Days panel"
              }
              title={
                isSavedMode
                  ? "Collapse Saved places panel"
                  : "Collapse Days panel"
              }
              onClick={() => changePanelVisibility(false)}
            >
              <ChevronLeftIcon size={18} />
            </button>
          )}
        </aside>
      )}

      {/* Mobile Overlay Sheet (< 960px) */}
      {!wide && activePhoneView === "list" && (
        <div
          className="absolute inset-0 z-5 flex flex-col overflow-hidden bg-surface"
          role="region"
          aria-label={isSavedMode ? "Saved places panel" : "Days panel"}
        >
          {content}
        </div>
      )}
    </>
  );
}
