import type { components } from "./generated";

export type HealthResponse = components["schemas"]["HealthResponse"];
export type ServerInfoResponse = components["schemas"]["ServerInfoResponse"];
export type UpdateStatus = components["schemas"]["UpdateStatus"];
export type UpdateAvailabilityStatus = UpdateStatus["status"];
export type FieldError = components["schemas"]["FieldError"];
export type ApiErrorResponse = components["schemas"]["ApiErrorResponse"];

export type LoginRequest = components["schemas"]["LoginRequest"];
export type LoginResponse = components["schemas"]["LoginResponse"];
export type SessionInfo = components["schemas"]["SessionInfo"];
export type SessionListResponse = components["schemas"]["SessionListResponse"];

export type Trip = components["schemas"]["Trip"];
export type TripSummary = components["schemas"]["TripSummary"];
export type TripListResponse = components["schemas"]["TripListResponse"];
export type CreateTripRequest = components["schemas"]["CreateTripRequest"];
export type UpdateTripRequest = components["schemas"]["UpdateTripRequest"];

export type StopCategory = components["schemas"]["StopCategory"];
export type LocalMoment = components["schemas"]["LocalMoment"];
export type Location = components["schemas"]["Location"];
export type BookingReferenceInput = components["schemas"]["BookingReferenceInput"];
export type BookingReference = components["schemas"]["BookingReference"];
export type ItineraryStop = components["schemas"]["ItineraryStop"];
export type ItineraryDay = components["schemas"]["ItineraryDay"];
export type TripSnapshot = components["schemas"]["TripSnapshot"];
export type AllTripsSnapshotResponse = components["schemas"]["AllTripsSnapshotResponse"];

export type CreateStopRequest = components["schemas"]["CreateStopRequest"];
export type UpdateStopRequest = components["schemas"]["UpdateStopRequest"];
export type MoveStopRequest = components["schemas"]["MoveStopRequest"];
export type ReorderDayStopsRequest = components["schemas"]["ReorderDayStopsRequest"];
export type StopMutationResponse = components["schemas"]["StopMutationResponse"];

export const STOP_CATEGORIES: readonly StopCategory[] = [
  "activity",
  "flight",
  "transit",
  "lodging",
  "food",
  "other",
] as const;

export const STOP_CATEGORY_LABELS: Record<StopCategory, string> = {
  activity: "Activity",
  flight: "Flight",
  transit: "Transit",
  lodging: "Lodging",
  food: "Food & drink",
  other: "Other",
};

export type MapsConfig = components["schemas"]["MapsConfig"];
export type MapStyle = components["schemas"]["MapStyle"];
export type MapPlaceCategory = components["schemas"]["MapPlaceCategory"];
export type PinnedLocation = components["schemas"]["PinnedLocation"];
export type MapSearchResponse = components["schemas"]["MapSearchResponse"];
export type RouteMode = components["schemas"]["RouteMode"];
export type RouteRequest = components["schemas"]["RouteRequest"];
export type RouteResponse = components["schemas"]["RouteResponse"];
export type RouteLeg = components["schemas"]["RouteLeg"];
export type CalculatedRoute = components["schemas"]["CalculatedRoute"];
export type SavedPlace = components["schemas"]["SavedPlace"];
export type SavedRoute = components["schemas"]["SavedRoute"];
export type WriteSavedPlaceRequest = components["schemas"]["WriteSavedPlaceRequest"];
export type AddSavedPlaceToItineraryRequest = components["schemas"]["AddSavedPlaceToItineraryRequest"];
export type SaveRouteRequest = components["schemas"]["SaveRouteRequest"];
export type SavedPlaceMutation = components["schemas"]["SavedPlaceMutation"];
export type SavedRouteMutation = components["schemas"]["SavedRouteMutation"];
