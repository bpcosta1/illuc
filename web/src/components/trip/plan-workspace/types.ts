import type {
PinnedLocation,
PlaceCollection,
SavedPlace,
} from "../../../api/types";
import type { PoiVisual } from "../../../lib/mapPoi";
import type { Coordinates } from "../../../lib/maps";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";

export interface MapPlaceSelection {
  token: number;
  location: PinnedLocation;
  savedPlaceId?: string;
  visual?: PoiVisual;
  isDroppedPin?: boolean;
  selection: TripPlanWorkspaceProps["selection"];
}

export type EditPlace = {
  point: Coordinates | null;
  place?: SavedPlace;
  revision: number;
};

export type DeletePlace = {
  place?: SavedPlace;
  collection?: PlaceCollection;
  revision: number;
};

export type CollectionEditor =
  | { mode: "create" }
  | { mode: "rename"; collection: PlaceCollection }
  | null;

export type PlaceToast =
  | {
      kind: "saved";
      message: string;
      savedPlaceId: string;
      location: PinnedLocation;
      visual?: PoiVisual;
    }
  | {
      kind: "removed";
      message: string;
      location: PinnedLocation;
      notes?: string | null;
      visual?: PoiVisual;
    };

export const noPlaces: SavedPlace[] = [];
