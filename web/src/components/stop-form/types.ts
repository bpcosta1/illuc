import type {
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  SavedPlace,
  StopCategory,
  TravelLegPreference,
  Trip,
  TripBooking,
  TripSnapshot,
} from "../../api/types";
import type { BookingDraft, StopDraft } from "../../lib/drafts";
import type { ExploreGapVisit } from "../../lib/exploreGaps";
import type { Coordinates } from "../../lib/maps";
import type { ResolvedTripSearchScope } from "../../lib/searchScope";
import type { EstimatePreviewLegs } from "../../lib/useDayTravel";

export interface StopFormModalProps {
  mode: "create" | "edit";
  trip: Trip;
  scheduleSnapshot?: TripSnapshot;
  days?: TripSnapshot["days"];
  savedPlaces: SavedPlace[];
  tripBookings?: TripBooking[];
  estimatePreviewLegs?: EstimatePreviewLegs;
  onTravelPreferenceSaved?: (snapshot: TripSnapshot) => void;
  travelPreferences?: readonly TravelLegPreference[];
  defaultDayDate: string;
  defaultCategory?: StopCategory;
  initialStop?: ItineraryStop;
  initialLocation?: PinnedLocation;
  initialSavedPlaceId?: string | null;
  initialPosition?: number;
  gapVisit?: ExploreGapVisit;
  revealCoordinates?: boolean;
  mapsConfig?: MapsConfig;
  searchBias?: Coordinates | null;
  searchScope?: ResolvedTripSearchScope;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot, savedStop: ItineraryStop) => void;
  onOpenBooking?: (bookingId: string) => void;
  onMoveStop?: (stop: ItineraryStop) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

export interface StopConflictState {
  expectedRevision: number | null;
  currentRevision: number | null;
  reloadedSnapshot: TripSnapshot | null;
  serverStop: ItineraryStop | null;
  deletedOnServer: boolean;
}

export interface StopDraftBackup {
  draft: StopDraft;
  original: StopDraft | null;
  baseRevision: number;
  initialLinkedBookingIds: string[];
  linkedBookingIds: string[];
  newBookings: BookingDraft[];
}
