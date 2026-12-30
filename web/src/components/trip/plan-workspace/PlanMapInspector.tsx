import type { Dispatch, RefObject, SetStateAction } from "react";
import type {
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  PlaceEnrichment,
  SavedPlace,
  TripSnapshot,
} from "../../../api/types";
import type { TripDaySlot } from "../../../lib/dates";
import { findMatchingSavedPlaceForStop } from "../../../lib/mapPinLayout";
import type { PoiVisual } from "../../../lib/mapPoi";
import { buildDirectionsHandoff, useMapRequest } from "../../../lib/maps";
import type { PlannedPlaceMatch } from "../../../lib/savedPlaces";
import type { MapPin } from "../../maps/MapCanvas";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { PlanPlaceInspector } from "./PlanPlaceInspector";
import { PlanStopInspector } from "./PlanStopInspector";
import type { EditPlace } from "./types";

const planInspectorCardClass =
  "plan-inspector-card pointer-events-auto w-fit max-w-[min(680px,100%)] min-w-[min(480px,100%)] " +
  "backdrop-filter-[blur(var(--glass-blur))_saturate(var(--glass-saturation))] bg-[var(--color-glass-panel-bg)] " +
  "border border-solid border-divider rounded-[20px] px-3.5 py-3 wrap-anywhere " +
  "[box-shadow:0_12px_34px_rgba(15,15,15,0.14),0_2px_6px_rgba(15,15,15,0.06)] " +
  "[[data-resolved-theme=dark]_&]:[box-shadow:0_14px_38px_rgba(0,0,0,0.45),0_2px_8px_rgba(0,0,0,0.28)] " +
  "[@media_(prefers-reduced-transparency:_reduce)]:backdrop-filter-none " +
  "[@media_(prefers-reduced-transparency:_reduce)]:bg-surface [@container_(max-width:540px)]:w-full " +
  "[@container_(max-width:540px)]:min-w-0 [@container_(max-width:540px)]:p-3";

interface PlanMapInspectorProps {
  inspectorOpen: boolean;
  place: PinnedLocation | undefined;
  selectedStop: ItineraryStop | undefined;
  selectedStopPin: MapPin | undefined;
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
  placeCategoryGroup:
    | "Sights"
    | "Food"
    | "Nature"
    | "Transit"
    | "Shops"
    | "Hotels"
    | undefined;
  activePoiVisual: PoiVisual | undefined;
  showPlaceCategoryGroup: boolean;
  placeCategoryLabel: string | undefined;
  hasPlaceCategoryMeta: boolean;
  lookingUpAddress: boolean;
  selectedPlacePlannedBadge: string | null;
  detourMeters: number;
  selectedSavedPlace: SavedPlace | undefined;
  hasPlaceExtra: boolean;
  showVisiblePlaceStatus: boolean;
  placeStatus: string;
  selectedPlaceDirections: ReturnType<typeof buildDirectionsHandoff>;
  busy: boolean;
  handleUnsavePlaceNow: (target: SavedPlace) => void;
  handleSavePlaceNow: () => void;
  setEditorMessage: Dispatch<SetStateAction<string>>;
  setEdit: Dispatch<SetStateAction<EditPlace | undefined>>;
  snapshot: TripSnapshot;
  selectedPlacePlannedMatches: PlannedPlaceMatch[];
  setPlace: (
    location?: PinnedLocation,
    savedPlaceId?: string,
    visual?: PoiVisual,
    options?: { isDroppedPin?: boolean; clearSelection?: boolean },
  ) => void;
  dayPickerRef: RefObject<HTMLDivElement | null>;
  hasMultipleDays: boolean;
  dayMenuOpen: boolean;
  setDayMenuPlace: Dispatch<SetStateAction<PinnedLocation | null>>;
  days: TripDaySlot[];
  handleAddSavedPlaceToDay: (
    target: SavedPlace,
    dayDate: string,
    copyNotes?: boolean,
  ) => void;
  setTargetDay: Dispatch<SetStateAction<string>>;
  defaultDay: string;
  setCopyNoteOnAdd: Dispatch<SetStateAction<boolean>>;
  setAddingSaved: Dispatch<SetStateAction<SavedPlace | undefined>>;
  request: ReturnType<typeof useMapRequest>;
  setPlaceStatus: Dispatch<SetStateAction<string>>;
  setLookingUpAddress: Dispatch<SetStateAction<boolean>>;
  onAddLocation: TripPlanWorkspaceProps["onAddLocation"];
  activeTargetDay: string;
  setLoadingPlaceDetail: Dispatch<SetStateAction<boolean>>;
  savedEnrichmentCache: Record<string, PlaceEnrichment>;
  loadingPlaceDetail: boolean;
}

export function PlanMapInspector({
  inspectorOpen,
  place,
  selectedStop,
  selectedStopPin,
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
  placeCategoryGroup,
  activePoiVisual,
  showPlaceCategoryGroup,
  placeCategoryLabel,
  hasPlaceCategoryMeta,
  lookingUpAddress,
  selectedPlacePlannedBadge,
  detourMeters,
  selectedSavedPlace,
  hasPlaceExtra,
  showVisiblePlaceStatus,
  placeStatus,
  selectedPlaceDirections,
  busy,
  handleUnsavePlaceNow,
  handleSavePlaceNow,
  setEditorMessage,
  setEdit,
  snapshot,
  selectedPlacePlannedMatches,
  setPlace,
  dayPickerRef,
  hasMultipleDays,
  dayMenuOpen,
  setDayMenuPlace,
  days,
  handleAddSavedPlaceToDay,
  setTargetDay,
  defaultDay,
  setCopyNoteOnAdd,
  setAddingSaved,
  request,
  setPlaceStatus,
  setLookingUpAddress,
  onAddLocation,
  activeTargetDay,
  setLoadingPlaceDetail,
  savedEnrichmentCache,
  loadingPlaceDetail,
}: PlanMapInspectorProps) {
  return (
    <>
      {inspectorOpen && (
        <div
          className={`${planInspectorCardClass} ${place ? "plan-inspector-card--place min-w-0 rounded-[17px] px-[11px] py-[9px] [&_button:disabled]:cursor-not-allowed [&_button:disabled]:opacity-55 [@container_(min-width:460px)]:w-fit" : ""}`}
          role="region"
          aria-label="Selected place details"
        >
          {selectedStop && !place ? (
            <PlanStopInspector
              selectedStopPin={selectedStopPin}
              selectedStop={selectedStop}
              selectPin={selectPin}
              selectedStopSavedMatch={selectedStopSavedMatch}
              stopScheduleText={stopScheduleText}
              stopLocationSub={stopLocationSub}
              inspectorCredits={inspectorCredits}
              selectedStopDirections={selectedStopDirections}
              selectedStopBookingId={selectedStopBookingId}
              onOpenBooking={onOpenBooking}
              canEdit={canEdit}
              capabilities={capabilities}
              setPinMode={setPinMode}
              onLocate={onLocate}
              onEditStop={onEditStop}
              wide={wide}
              onViewStopInItinerary={onViewStopInItinerary}
              onClearSelection={onClearSelection}
              selectedStopEnrichment={selectedStopEnrichment}
              online={online}
              settledDetailIds={settledDetailIds}
            />
          ) : place ? (
            <PlanPlaceInspector
              placeCategoryGroup={placeCategoryGroup}
              activePoiVisual={activePoiVisual}
              place={place}
              showPlaceCategoryGroup={showPlaceCategoryGroup}
              placeCategoryLabel={placeCategoryLabel}
              hasPlaceCategoryMeta={hasPlaceCategoryMeta}
              lookingUpAddress={lookingUpAddress}
              selectedPlacePlannedBadge={selectedPlacePlannedBadge}
              detourMeters={detourMeters}
              selectedSavedPlace={selectedSavedPlace}
              hasPlaceExtra={hasPlaceExtra}
              inspectorCredits={inspectorCredits}
              showVisiblePlaceStatus={showVisiblePlaceStatus}
              placeStatus={placeStatus}
              selectedPlaceDirections={selectedPlaceDirections}
              canEdit={canEdit}
              capabilities={capabilities}
              busy={busy}
              online={online}
              handleUnsavePlaceNow={handleUnsavePlaceNow}
              handleSavePlaceNow={handleSavePlaceNow}
              setEditorMessage={setEditorMessage}
              setEdit={setEdit}
              snapshot={snapshot}
              selectedPlacePlannedMatches={selectedPlacePlannedMatches}
              setPlace={setPlace}
              onEditStop={onEditStop}
              dayPickerRef={dayPickerRef}
              hasMultipleDays={hasMultipleDays}
              dayMenuOpen={dayMenuOpen}
              setDayMenuPlace={setDayMenuPlace}
              days={days}
              handleAddSavedPlaceToDay={handleAddSavedPlaceToDay}
              setTargetDay={setTargetDay}
              defaultDay={defaultDay}
              setCopyNoteOnAdd={setCopyNoteOnAdd}
              setAddingSaved={setAddingSaved}
              request={request}
              setPlaceStatus={setPlaceStatus}
              setLookingUpAddress={setLookingUpAddress}
              onAddLocation={onAddLocation}
              activeTargetDay={activeTargetDay}
              setLoadingPlaceDetail={setLoadingPlaceDetail}
              savedEnrichmentCache={savedEnrichmentCache}
              loadingPlaceDetail={loadingPlaceDetail}
              settledDetailIds={settledDetailIds}
            />
          ) : null}
        </div>
      )}
    </>
  );
}
