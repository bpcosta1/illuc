import type {
ItineraryStop,
PinnedLocation,
StopCategory,
TripSnapshot,
TripStay,
TripTransport,
} from "../../api/types";
import type { ResolvedDayOrigin } from "../../lib/dayOrigin";
import type { ExploreGapVisit } from "../../lib/exploreGaps";
import type { Coordinates } from "../../lib/maps";

export type StopEditorState =
  | {
      mode: "create";
      defaultDayDate: string;
      defaultCategory?: StopCategory;
      initialLocation?: PinnedLocation;
      initialSavedPlaceId?: string | null;
      position?: number;
      gapVisit?: ExploreGapVisit;
    }
  | {
      mode: "edit";
      stop: ItineraryStop;
      initialLocation?: PinnedLocation;
      showCoordinates?: boolean;
    };

export type StayEditorState =
  | { mode: "create"; defaultCheckInDate: string }
  | { mode: "edit"; stay: TripStay };

export type TransportEditorState =
  | { mode: "create"; defaultDate: string; defaultShowOnItinerary: boolean }
  | { mode: "edit"; transport: TripTransport };

export interface DayOriginEditorState {
  dayDate: string;
  resolved: ResolvedDayOrigin;
}

export interface MoveStopState {
  stop: ItineraryStop;
  initialTargetDay?: string;
  initialTargetPosition?: number;
}

export type FetchTripSnapshot = (options?: {
  force?: boolean;
  silent?: boolean;
}) => Promise<TripSnapshot | null>;

export interface StopSelection {
  stopId: string;
  point: Coordinates;
}
