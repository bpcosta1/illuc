import { createPortal } from "react-dom";
import type { IllucApiClient } from "../../api/client";
import type {
  AddTripChoice,
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  StopCategory,
  TravelLegMode,
  TripSnapshot,
  TripStay,
  TripTransport,
  TripWeatherResponse,
} from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import type { ResolvedDayOrigin } from "../../lib/dayOrigin";
import type { DayOrigin } from "../../lib/dayOrigins";
import type { ExploreGapVisit } from "../../lib/exploreGaps";
import type { ExploreItem } from "../../lib/exploreModel";
import type { Coordinates } from "../../lib/maps";
import type { ResolvedTripSearchScope } from "../../lib/searchScope";
import type { PhoneWorkspaceView } from "../../lib/tripWorkspaceNav";
import type { EstimatePreviewLegs, TravelLeg } from "../../lib/useDayTravel";
import { Attribution } from "../maps/Attribution";
import type { MapCameraSnapshot } from "../maps/MapCanvas";
import type { TripWrite } from "../maps/tripWrite";
import { DayWeatherDetailDialog } from "./DayWeatherDetailDialog";
import { PlanGapExplorePanel } from "./PlanGapExplore";
import { PlannerDialog } from "./planner/PlannerDialog";
import { PlanItinerary } from "./plan-workspace/PlanItinerary";
import { PlanMapLayer } from "./plan-workspace/PlanMapLayer";
import { PlanMapCredits, PlanMapFooter } from "./plan-workspace/PlanMapOverlays";
import { PlanMapTools } from "./plan-workspace/PlanMapTools";
import { PlanMobileSwitch } from "./plan-workspace/PlanMobileSwitch";
import { PlanPlaceDialogs } from "./plan-workspace/PlanPlaceDialogs";
import { PlanSavedPlaces } from "./plan-workspace/PlanSavedPlaces";
import { PlanSearchTools } from "./plan-workspace/PlanSearchTools";
import { PlanSplitControls } from "./plan-workspace/PlanSplitControls";
import { PlanWorkspaceSidePanels } from "./plan-workspace/PlanWorkspacePanels";
import type { MapPlaceSelection } from "./plan-workspace/types";
import { usePlanWorkspaceController } from "./plan-workspace/usePlanWorkspaceController";
import type { SavedPlacesFilter } from "./SavedPlaceControls";

export type TripMapPlaceSelections = Partial<
  Record<"plan" | "saved", MapPlaceSelection>
>;

export interface TripPlanWorkspaceProps {
  api: IllucApiClient;
  config?: MapsConfig;
  configError?: string;
  retryConfig: () => void;
  snapshot: TripSnapshot;
  days: TripDaySlot[];
  selectedDay: string;
  defaultDay: string;
  searchScope?: ResolvedTripSearchScope;
  selection?: { stopId: string; point: Coordinates };
  locatingStop?: ItineraryStop;
  online: boolean;
  busy: boolean;
  canEdit?: boolean;
  wide: boolean;
  basemap: boolean;
  mapOpen?: boolean;
  onShowMap?: () => void;
  onShowStopOnMap?: (stop: ItineraryStop) => void;
  panelMode?: "plan" | "itinerary" | "saved";
  phoneView?: PhoneWorkspaceView;
  onPhoneViewChange?: (view: PhoneWorkspaceView) => void;
  initialCamera?: MapCameraSnapshot | null;
  onCameraSnapshotChange?: (snapshot: MapCameraSnapshot) => void;
  onSetDates?: () => void;
  onGoToSaved?: () => void;
  onGoToExplore?: (dayDate: string, afterStopId?: string, indoor?: boolean) => void;
  onScheduleGapVisit?: (item: ExploreItem, visit: ExploreGapVisit) => void;
  gapVisitsSaved?: number;
  onRefreshGap?: () => Promise<TripSnapshot | null>;
  savedScrollTop?: number;
  onScrollTopChange?: (tab: "plan" | "saved", top: number) => void;
  savedFilter?: SavedPlacesFilter;
  onSavedFilterChange?: (filter: SavedPlacesFilter) => void;
  savedSearch?: string;
  onSavedSearchChange?: (search: string) => void;
  focusSearchToken?: number;
  initialSavedPlaceId?: string;
  retainedPlaceSelections?: TripMapPlaceSelections;
  onPlaceSelectionsChange?: (selections: TripMapPlaceSelections) => void;
  onSilentSnapshot?: (snapshot: TripSnapshot) => void;
  onToggleBasemap?: () => void;
  estimatePreviewLegs?: EstimatePreviewLegs;
  travelLegs?: Record<string, TravelLeg>;
  travelLegsByPairKey?: ReadonlyMap<string, TravelLeg>;
  travelLegsByDate?: ReadonlyMap<string, TravelLeg[]>;
  originsByDate?: ReadonlyMap<string, DayOrigin>;
  keptConflicts?: ReadonlySet<string>;
  onKeepConflict?: (issueId: string) => void;
  visibleMapDates?: string[];
  onVisibleMapDatesChange?: (dates?: string[]) => void;
  autoTravelEnabled?: boolean;
  onSetTravelMode?: (
    fromEndpoint: string,
    mode: TravelLegMode,
    manualDurationMinutes?: number | null,
    toEndpoint?: string,
  ) => void;
  onToggleAutoTravel?: () => void;
  onEditDay?: (slot: TripDaySlot) => void;
  onShareDay?: (slot: TripDaySlot) => void;
  onSortDayByTime?: (slot: TripDaySlot) => void;
  onOpenBooking?: (bookingId: string, stopId?: string) => void;
  feedback?: string;
  reload?: () => Promise<TripSnapshot | null>;
  write: TripWrite;
  onConflict: () => void;
  onSelectDay: (day: string) => void;
  onHideMap: () => void;
  onMapSelect: (stop: ItineraryStop, point: Coordinates) => void;
  onClearSelection: () => void;
  onViewStopInItinerary: (stop: ItineraryStop) => void;
  onAddChoice?: (dayDate: string, choice: AddTripChoice) => void;
  onAddStop: (dayDate: string, defaultCategory?: StopCategory) => void;
  onChangeOrigin?: (dayDate: string, resolved: ResolvedDayOrigin) => void;
  onOpenStay?: (stay: TripStay) => void;
  onOpenTransport?: (transport: TripTransport) => void;
  onEditStop: (stop: ItineraryStop) => void;
  onMoveUpStop: (stop: ItineraryStop) => void;
  onMoveDownStop: (stop: ItineraryStop) => void;
  onReorderStop: (
    stop: ItineraryStop,
    targetIndex: number,
    day: string,
  ) => void;
  onMoveDayStop: (stop: ItineraryStop) => void;
  onDeleteStop: (stop: ItineraryStop) => void;
  onLocate: (stop?: ItineraryStop) => void;
  onEditLocation: (stop: ItineraryStop, location?: PinnedLocation) => void;
  onAddLocation: (location: PinnedLocation, dayDate: string) => void;
  onAddedSavedPlace: (day: string) => void;
  weather?: TripWeatherResponse | null;
}

export function TripPlanWorkspace(props: TripPlanWorkspaceProps) {
  const {
    isSavedMode,
    wide,
    leftOpen,
    mapOpen,
    sidePanelId,
    collapsePanelRef,
    activePhoneView,
    changePanelVisibility,
    stageProps,
    itineraryProps,
    savedPlacesProps,
    mapLayerProps,
    mapToolsProps,
    searchToolsProps,
    splitControlsProps,
    footerProps,
    creditsProps,
    mobileSwitchProps,
    dialogsProps,
    weatherDialogProps,
    plannerMap,
    plannerDialog,
    gapPanelProps,
    gapUnavailableProps,
  } = usePlanWorkspaceController(props);

  const panelContent = isSavedMode ? (
    <PlanSavedPlaces {...savedPlacesProps} />
  ) : (
    <PlanItinerary {...itineraryProps} />
  );

  return (
    <section {...stageProps}>
      <PlanMapLayer {...mapLayerProps} />
      <PlanMapTools {...mapToolsProps} />
      <PlanSearchTools {...searchToolsProps} />
      <div className={plannerMap ? "invisible" : "contents"}>
        <PlanWorkspaceSidePanels
          wide={wide}
          leftOpen={leftOpen}
          mapOpen={mapOpen}
          sidePanelId={sidePanelId}
          isSavedMode={isSavedMode}
          collapsePanelRef={collapsePanelRef}
          activePhoneView={activePhoneView}
          changePanelVisibility={changePanelVisibility}
          content={panelContent}
        />
        <PlanSplitControls {...splitControlsProps} />
        <PlanMapFooter {...footerProps} />
      </div>
      {plannerMap && (
        <div className="absolute bottom-[calc(var(--plan-panel-bottom)+12px)] left-[var(--map-inset-left)] right-6 z-5 flex justify-center">
          <div className="flex flex-wrap items-center gap-4 rounded-pill bg-surface px-4 py-3 text-xs font-semibold shadow-card">
            {plannerMap.hasCurrent && <span className="inline-flex items-center gap-2"><span className="w-7 border-0 border-t-[3px] border-dashed border-[#748090]" />Current route</span>}
            {plannerMap.hasSuggested && <span className="inline-flex items-center gap-2"><span className="w-7 border-0 border-t-[3px] border-solid border-[#185ac8]" />Suggested route</span>}
            {!plannerMap.hasSuggested && "Numbered stops show the suggested order"}
          </div>
        </div>
      )}
      {plannerDialog && (wide
        ? <PlannerDialog {...plannerDialog} />
        : createPortal(<PlannerDialog {...plannerDialog} />, document.body))}
      {!gapPanelProps?.showingMap && <PlanMapCredits {...creditsProps} />}
      {(!gapPanelProps || wide) && <PlanMobileSwitch {...mobileSwitchProps} />}
      {gapPanelProps && (
        <PlanGapExplorePanel
          {...gapPanelProps}
          credits={gapPanelProps.showingMap
            ? <PlanMapCredits {...creditsProps} embedded />
            : !wide && <Attribution labels={creditsProps.travelCredits} />}
        />
      )}
      {gapUnavailableProps && (
        <div className="absolute z-20 bottom-24 left-4 right-4 flex max-w-[26rem] items-center justify-between gap-3 rounded-2xl border border-solid border-divider bg-surface px-4 py-2 text-sm text-text-primary shadow-card" role="status">
          The visits in this gap changed. Choose another gap to explore.
          <button type="button" className="min-h-10 rounded-pill border border-solid border-divider bg-surface px-3 text-sm text-text-primary" onClick={gapUnavailableProps.onClose}>Close</button>
        </div>
      )}
      <PlanPlaceDialogs {...dialogsProps} />
      {weatherDialogProps && <DayWeatherDetailDialog {...weatherDialogProps} />}
    </section>
  );
}
