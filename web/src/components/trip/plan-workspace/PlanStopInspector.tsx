import type { Dispatch, SetStateAction } from "react";
import type {
  ItineraryStop,
  MapsConfig,
  PlaceEnrichment,
} from "../../../api/types";
import { findMatchingSavedPlaceForStop } from "../../../lib/mapPinLayout";
import { buildDirectionsHandoff } from "../../../lib/maps";
import {
  CategoryIcon,
  CloseIcon,
  DirectionsIcon,
  EditIcon,
  HeartIcon,
  MapPinIcon,
  TicketIcon,
} from "../../Icons";
import { Attribution } from "../../maps/Attribution";
import type { MapPin } from "../../maps/MapCanvas";
import { PlaceEnrichmentCard } from "../../maps/PlaceEnrichmentCard";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { isGenericPlaceName } from "./placeIdentity";

const planDockRowClass =
  "flex min-w-0 items-center gap-3.5 [@container_(max-width:540px)]:grid " +
  "[@container_(max-width:540px)]:grid-cols-[auto_minmax(0,1fr)_auto] [@container_(max-width:540px)]:items-center " +
  "[@container_(max-width:540px)]:gap-2.5 [.plan-inspector-card--place_&]:gap-2.5 " +
  "[@container_(min-width:460px)]:[.plan-inspector-card--place_&]:flex";

const planDockBadgeClass =
  "plan-dock-badge grid h-10 w-10 flex-none place-items-center rounded-xl text-[color:var(--dock-badge-fg)] " +
  "bg-[var(--dock-badge-bg)] [@container_(max-width:540px)]:column-start-1 [@container_(max-width:540px)]:row-start-1 " +
  "[@container_(max-width:540px)]:h-9.5 [@container_(max-width:540px)]:w-9.5 [.plan-inspector-card--place_&]:h-8.5 " +
  "[.plan-inspector-card--place_&]:w-8.5 [.plan-inspector-card--place_&]:rounded-[10px]";

const planDockCopyClass =
  "flex min-w-0 flex-1 flex-col gap-[3px] [@container_(max-width:540px)]:column-start-2 " +
  "[@container_(max-width:540px)]:row-start-1 [.plan-inspector-card--place_&]:flex-auto";

const planInspectorTitleClass =
  "plan-inspector-title overflow-hidden text-[0.96875rem] leading-[1.25] font-bold tracking-[-0.02em] text-ellipsis " +
  "whitespace-nowrap text-text-primary [@container_(max-width:540px)]:whitespace-normal " +
  "[.plan-inspector-card--place_&]:text-[0.8125rem] [.plan-inspector-card--place_&]:tracking-[-0.025em] " +
  "[.plan-inspector-card--place_&]:whitespace-normal";

const planDockMetaClass =
  "flex min-w-0 flex-wrap items-center gap-[5px] text-[0.8125rem] leading-[1.3] text-text-secondary " +
  "[.plan-inspector-card--place_&]:text-[0.6875rem]";

const planDockAddressClass =
  "max-w-60 min-w-0 overflow-hidden text-ellipsis whitespace-nowrap [@container_(max-width:540px)]:max-w-full " +
  "[@container_(max-width:540px)]:whitespace-normal";

const planDockActionsClass =
  "plan-dock-actions ml-[var(--spacing,0.25rem)] flex flex-none items-center gap-2 " +
  "[@container_(max-width:540px)]:[grid-column:1_/_-1] [@container_(max-width:540px)]:row-start-2 " +
  "[@container_(max-width:540px)]:ml-0 [.plan-inspector-card--place_&]:ml-0 [.plan-inspector-card--place_&]:gap-1.5";

const planDockBtnClass =
  "plan-dock-btn inline-flex min-h-10 items-center justify-center gap-1.5 px-[13px] py-0 border border-solid " +
  "border-divider cursor-pointer rounded-full text-[0.8125rem] font-semibold whitespace-nowrap text-text-primary " +
  "[text-decoration-line:none] bg-surface [transition:background_150ms_ease,border-color_150ms_ease] " +
  "[&:hover:not(:disabled)]:bg-surface-subtle aria-pressed:border-text-secondary aria-pressed:bg-surface-subtle";

const planDockPrimaryClass =
  "plan-dock-primary inline-flex h-9.5 items-center justify-center gap-1.5 rounded-pill px-[15px] py-0 text-on-action " +
  "bg-action border border-solid border-transparent font-sans font-semibold text-[0.84375rem] leading-[1] " +
  "cursor-pointer whitespace-nowrap " +
  "[transition:background-color_var(--transition-fast),transform_var(--transition-fast)] " +
  "[&:hover:not(:disabled)]:bg-action-hover [&:active:not(:disabled)]:bg-action-active focus-visible:outline-2 " +
  "focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-2 " +
  "[@container_(max-width:540px)]:[.plan-dock-actions_&]:w-full " +
  "[@container_(max-width:540px)]:[.plan-dock-actions_&]:flex-1 [.plan-inspector-card--place_&]:h-8 " +
  "[.plan-inspector-card--place_&]:px-[11px] [.plan-inspector-card--place_&]:py-0 " +
  "[.plan-inspector-card--place_&]:text-[0.75rem] [@container_(max-width:459px)]:[.plan-inspector-card--place_&]:h-10";

const planDockCloseClass =
  "h-8.5 w-8.5 flex-none rounded-pill grid cursor-pointer place-items-center p-0 text-text-secondary bg-transparent " +
  "border-0 [transition:background-color_var(--transition-fast),color_var(--transition-fast)] " +
  "[&:hover]:text-text-primary [&:hover]:bg-surface-subtle focus-visible:outline-2 focus-visible:outline-solid " +
  "focus-visible:outline-action focus-visible:outline-offset-2 [@container_(max-width:540px)]:column-start-3 " +
  "[@container_(max-width:540px)]:row-start-1 [@container_(max-width:540px)]:self-start " +
  "[.plan-inspector-card--place_&]:h-8 [.plan-inspector-card--place_&]:w-8 " +
  "[@container_(min-width:460px)]:[.plan-inspector-card--place_&]:self-center " +
  "[@container_(max-width:459px)]:[.plan-inspector-card--place_&]:h-10 " +
  "[@container_(max-width:459px)]:[.plan-inspector-card--place_&]:w-10";

interface PlanStopInspectorProps {
  selectedStopPin: MapPin | undefined;
  selectedStop: ItineraryStop;
  selectPin: (id: string) => void;
  selectedStopSavedMatch: ReturnType<typeof findMatchingSavedPlaceForStop>;
  stopScheduleText: string;
  stopLocationSub: string | undefined;
  inspectorCredits: string[] | undefined;
  selectedStopDirections: ReturnType<typeof buildDirectionsHandoff>;
  selectedStopBookingId: string | undefined;
  onOpenBooking: TripPlanWorkspaceProps["onOpenBooking"];
  canEdit: boolean;
  capabilities: MapsConfig["capabilities"] | undefined;
  setPinMode: Dispatch<SetStateAction<boolean>>;
  onLocate: TripPlanWorkspaceProps["onLocate"];
  onEditStop: TripPlanWorkspaceProps["onEditStop"];
  wide: boolean;
  onViewStopInItinerary: TripPlanWorkspaceProps["onViewStopInItinerary"];
  onClearSelection: TripPlanWorkspaceProps["onClearSelection"];
  selectedStopEnrichment: PlaceEnrichment | undefined;
  online: TripPlanWorkspaceProps["online"];
  settledDetailIds: ReadonlySet<string>;
}

export function PlanStopInspector({
  selectedStopPin,
  selectedStop,
  selectPin,
  selectedStopSavedMatch,
  stopScheduleText,
  stopLocationSub,
  inspectorCredits,
  selectedStopDirections,
  selectedStopBookingId,
  onOpenBooking,
  canEdit,
  capabilities,
  setPinMode,
  onLocate,
  onEditStop,
  wide,
  onViewStopInItinerary,
  onClearSelection,
  selectedStopEnrichment,
  online,
  settledDetailIds,
}: PlanStopInspectorProps) {
  return (
    <>
      {selectedStopPin?.occurrences &&
        selectedStopPin.occurrences.length > 1 && (
          <div
            className="mb-2 pb-2 border-b border-divider flex items-center gap-1.5 flex-wrap"
            role="group"
            aria-label="Scheduled visits at this place"
          >
            <span className="text-[11px] font-semibold text-text-secondary mr-0.5 tabular-nums">
              {selectedStopPin.occurrences.length} visits
            </span>
            {selectedStopPin.occurrences.map((occ) => {
              const isCurrent = occ.stopId === selectedStop.id;
              return (
                <button
                  key={occ.id}
                  type="button"
                  aria-pressed={isCurrent}
                  onClick={() => selectPin(occ.id)}
                  className={`inline-flex items-center gap-1.5 h-6 px-2 rounded-full border text-[11.5px] font-semibold tabular-nums cursor-pointer transition-colors ${
                    isCurrent
                      ? "bg-action text-on-action border-action"
                      : "bg-surface-subtle text-text-primary border-divider hover:bg-selected"
                  }`}
                >
                  <span
                    className="w-2 h-2 rounded-full shrink-0"
                    style={{
                      backgroundColor: occ.color,
                      boxShadow: isCurrent
                        ? "0 0 0 1.5px rgba(255,255,255,0.85)"
                        : undefined,
                    }}
                    aria-hidden="true"
                  />
                  <span>
                    Day {occ.dayNumber} · #{occ.stopNumber}
                    {occ.timeText ? ` · ${occ.timeText}` : ""}
                  </span>
                </button>
              );
            })}
          </div>
        )}
      <div className={planDockRowClass}>
        <span
          className={`${planDockBadgeClass} relative`}
          data-category="default"
          aria-hidden="true"
        >
          <CategoryIcon category={selectedStop.category} size={19} />
          {selectedStopSavedMatch && (
            <span className="absolute -bottom-1 -right-1 grid place-items-center w-4 h-4 rounded-full bg-[#be123c] text-white border-[1.5px] border-surface">
              <HeartIcon size={8} filled />
            </span>
          )}
        </span>
        <div className={planDockCopyClass}>
          <strong className={planInspectorTitleClass} title={selectedStop.title}>
            {selectedStop.title}
          </strong>
          {(stopScheduleText || stopLocationSub) && (
            <div className={planDockMetaClass}>
              {stopScheduleText && (
                <span className="tabular-nums">{stopScheduleText}</span>
              )}
              {stopScheduleText && stopLocationSub && (
                <span className="opacity-55 select-none" aria-hidden="true">
                  ·
                </span>
              )}
              {stopLocationSub && (
                <span className={planDockAddressClass} title={stopLocationSub}>
                  {stopLocationSub}
                </span>
              )}
            </div>
          )}
          {inspectorCredits && inspectorCredits.length > 0 && (
            <div className="mt-0.5 flex flex-col gap-0.5 [&_.field-hint]:m-0 [&_.field-hint]:text-[0.75rem]">
              <Attribution labels={inspectorCredits} />
            </div>
          )}
        </div>
        <div className={`${planDockActionsClass} flex flex-wrap items-center gap-2`}>
          {selectedStopDirections && (
            <a
              href={selectedStopDirections.url}
              target="_blank"
              rel="noopener noreferrer"
              className={planDockBtnClass}
              aria-label={selectedStopDirections.label}
              title={selectedStopDirections.label}
            >
              <DirectionsIcon size={15} />
              <span>{selectedStopDirections.label}</span>
            </a>
          )}
          {selectedStopBookingId && onOpenBooking && (
            <button
              type="button"
              className={planDockBtnClass}
              aria-label="View ticket"
              title="View ticket"
              onClick={() =>
                onOpenBooking(selectedStopBookingId, selectedStop?.id)
              }
            >
              <TicketIcon size={15} />
              <span>Ticket</span>
            </button>
          )}
          {canEdit && capabilities?.manualPins && (
            <button
              type="button"
              className={planDockBtnClass}
              aria-label="Change location"
              title="Change location on map"
              onClick={() => {
                setPinMode(false);
                onLocate(selectedStop);
              }}
            >
              <MapPinIcon size={15} />
              <span>Move pin</span>
            </button>
          )}
          {canEdit && (
            <button
              type="button"
              className={planDockPrimaryClass}
              onClick={() => onEditStop(selectedStop)}
            >
              <EditIcon size={15} />
              <span>Edit stop</span>
            </button>
          )}
          {!canEdit && wide && (
            <button
              type="button"
              className={planDockPrimaryClass}
              onClick={() => onViewStopInItinerary(selectedStop)}
            >
              <span>View stop</span>
            </button>
          )}
        </div>
        <button
          type="button"
          className={planDockCloseClass}
          aria-label="Close details"
          title="Close details"
          onClick={onClearSelection}
        >
          <CloseIcon size={16} />
        </button>
      </div>
      <PlaceEnrichmentCard
        enrichment={selectedStopEnrichment}
        placeName={selectedStop.location?.name ?? selectedStop.title}
        online={online}
        loading={Boolean(
          online &&
            capabilities?.placeDetails &&
            !selectedStopEnrichment &&
            selectedStop.location?.latitude != null &&
            selectedStop.location?.longitude != null &&
            (selectedStop.location.metadata?.sourceId ||
              !isGenericPlaceName(
                selectedStop.location.name || selectedStop.title,
              )) &&
            !settledDetailIds.has(`stop:${selectedStop.id}`),
        )}
      />
    </>
  );
}
