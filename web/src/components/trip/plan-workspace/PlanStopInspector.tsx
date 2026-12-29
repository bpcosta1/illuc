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
            <span className="text-[11px] font-semibold text-text-secondary mr-0.5 tabular">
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
                  className={`inline-flex items-center gap-1.5 h-6 px-2 rounded-full border text-[11.5px] font-semibold tabular cursor-pointer transition-colors ${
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
      <div className="plan-dock-row">
        <span
          className="plan-dock-badge relative"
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
        <div className="plan-dock-copy">
          <strong className="plan-inspector-title" title={selectedStop.title}>
            {selectedStop.title}
          </strong>
          {(stopScheduleText || stopLocationSub) && (
            <div className="plan-dock-meta">
              {stopScheduleText && (
                <span className="tabular">{stopScheduleText}</span>
              )}
              {stopScheduleText && stopLocationSub && (
                <span className="plan-dock-sep" aria-hidden="true">
                  ·
                </span>
              )}
              {stopLocationSub && (
                <span className="plan-dock-address" title={stopLocationSub}>
                  {stopLocationSub}
                </span>
              )}
            </div>
          )}
          {inspectorCredits && inspectorCredits.length > 0 && (
            <div className="plan-dock-extra">
              <Attribution labels={inspectorCredits} />
            </div>
          )}
        </div>
        <div className="plan-dock-actions plan-dock-actions--labeled">
          {selectedStopDirections && (
            <a
              href={selectedStopDirections.url}
              target="_blank"
              rel="noopener noreferrer"
              className="plan-dock-btn"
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
              className="plan-dock-btn"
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
              className="plan-dock-btn"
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
              className="plan-dock-primary"
              onClick={() => onEditStop(selectedStop)}
            >
              <EditIcon size={15} />
              <span>Edit stop</span>
            </button>
          )}
          {!canEdit && wide && (
            <button
              type="button"
              className="plan-dock-primary"
              onClick={() => onViewStopInItinerary(selectedStop)}
            >
              <span>View stop</span>
            </button>
          )}
        </div>
        <button
          type="button"
          className="plan-dock-close"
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
