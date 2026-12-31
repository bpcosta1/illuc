import type { ReactNode, RefObject } from "react";
import type { AddTripChoice, DayWeather, StopCategory } from "../../../api/types";
import { formatLocalDateLong, type TripDaySlot } from "../../../lib/dates";
import { useTheme } from "../../../lib/theme";
import type { TravelLeg } from "../../../lib/useDayTravel";
import type { PhoneWorkspaceView } from "../../../lib/tripWorkspaceNav";
import { ChevronLeftIcon, CompassIcon, EditIcon, RouteIcon, ShareIcon } from "../../Icons";
import { AddStopCategoryButton } from "../AddStopCategoryButton";
import { DayWeatherPill } from "../DayWeatherPill";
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
  dayWeather,
  destinationName,
  onOpenWeather,
  onExplore,
  onPlan,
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
  dayWeather?: DayWeather | null;
  destinationName?: string | null;
  onOpenWeather?: (date: string) => void;
  onExplore?: () => void;
  onPlan?: () => void;
  isCollapsed: boolean;
  canEdit: boolean;
  busy: boolean;
  onToggleDayCollapsed: (date: string) => void;
  onEditDay?: (slot: TripDaySlot) => void;
  onShareDay?: (slot: TripDaySlot) => void;
  onAddChoice?: (dayDate: string, choice: AddTripChoice) => void;
  onAddStop: (dayDate: string, defaultCategory?: StopCategory) => void;
}) {
  const { resolvedTemperatureUnit } = useTheme();
  const longDate = formatLocalDateLong(slot.date);
  const dayHeading =
    selectedDay === "all" ? longDate : `Day ${slot.dayNumber ?? dayIndex + 1}`;

  return (
    <header className="plan-day-card-header flex items-start gap-3 flex-nowrap justify-between [@container_(max-width:380px)]:gap-1.5">
      <div className="min-w-0 flex-1 [@media(min-width:640px)_and_(max-height:480px)]:flex [@media(min-width:640px)_and_(max-height:480px)]:items-center [@media(min-width:640px)_and_(max-height:480px)]:gap-3">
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
        <div className="flex flex-wrap items-center gap-x-2.5 gap-y-1 mt-0.5">
          <DayTravelSummary
            stopCount={slot.stops.length}
            legs={dayLegs}
            collapsed={isCollapsed}
            onToggle={() => onToggleDayCollapsed(slot.date)}
          />
          {dayWeather && onOpenWeather && (
            <DayWeatherPill
              weather={dayWeather}
              destinationName={destinationName}
              unit={resolvedTemperatureUnit}
              onOpen={() => onOpenWeather(slot.date)}
            />
          )}
          {onPlan && (
            <button type="button" aria-label={`Plan this day, ${longDate}`} onClick={onPlan}
              className="press-feedback inline-flex min-h-8 pointer-coarse:min-h-11 items-center gap-1 rounded-pill border border-solid border-divider bg-surface px-2.5 text-xs font-semibold text-text-secondary hover:bg-selected hover:text-text-primary">
              <RouteIcon size={14} /> Planner
            </button>
          )}
          {onExplore && (
            <button
              type="button"
              className="press-feedback inline-flex min-h-8 pointer-coarse:min-h-11 items-center gap-1 rounded-pill border border-solid border-divider bg-surface px-2.5 text-[0.75rem] font-semibold text-text-secondary hover:bg-selected hover:text-text-primary focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-2"
              aria-label={`Explore places for ${longDate}`}
              onClick={onExplore}
            >
              <CompassIcon size={13} /> Explore
            </button>
          )}
        </div>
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
      {wide && (
        <aside
          id={sidePanelId}
          inert={mapOpen && !leftOpen}
          aria-hidden={mapOpen && !leftOpen}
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
          className="absolute inset-0 z-5 flex flex-col overflow-hidden bg-surface pb-[calc(66px_+_max(12px,env(safe-area-inset-bottom)))]"
          role="region"
          aria-label={isSavedMode ? "Saved places panel" : "Days panel"}
        >
          {content}
        </div>
      )}
    </>
  );
}
