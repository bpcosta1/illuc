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
} from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import type { ResolvedDayOrigin } from "../../lib/dayOrigin";
import type { DayOrigin } from "../../lib/dayOrigins";
import type { Coordinates } from "../../lib/maps";
import type { ResolvedTripSearchScope } from "../../lib/searchScope";
import type { PhoneWorkspaceView } from "../../lib/tripWorkspaceNav";
import type { TravelLeg } from "../../lib/useDayTravel";
import type { MapCameraSnapshot } from "../maps/MapCanvas";
import type { TripWrite } from "../maps/tripWrite";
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
      <PlanMapCredits {...creditsProps} />
      <PlanMobileSwitch {...mobileSwitchProps} />
      <PlanPlaceDialogs {...dialogsProps} />
    </section>
  );
}
