import type { components } from "./generated";

export type HealthResponse = components["schemas"]["HealthResponse"];
export type ServerInfoResponse = components["schemas"]["ServerInfoResponse"];
export type UpdateStatus = components["schemas"]["UpdateStatus"];
export type UpdateAvailabilityStatus = UpdateStatus["status"];
export type FieldError = components["schemas"]["FieldError"];
export type ApiErrorResponse = components["schemas"]["ApiErrorResponse"];

export type InstanceRole = components["schemas"]["InstanceRole"];
export type UserStatus = components["schemas"]["UserStatus"];
export type TripRole = components["schemas"]["TripRole"];
export type TripCollaboratorRole = components["schemas"]["TripCollaboratorRole"];
export type InvitationStatus = components["schemas"]["InvitationStatus"];

export type UserSummary = components["schemas"]["UserSummary"];
export type UserProfile = components["schemas"]["UserProfile"];
export type AdminUserInfo = components["schemas"]["AdminUserInfo"];
export type AdminUserListResponse = components["schemas"]["AdminUserListResponse"];
export type UserDirectoryResponse = components["schemas"]["UserDirectoryResponse"];

export type InitialSetupRequest = components["schemas"]["InitialSetupRequest"];
export type LoginRequest = components["schemas"]["LoginRequest"];
export type LoginResponse = components["schemas"]["LoginResponse"];
export type SessionInfo = components["schemas"]["SessionInfo"];
export type SessionListResponse = components["schemas"]["SessionListResponse"];
export type UpdateAccountRequest = components["schemas"]["UpdateAccountRequest"];
export type ChangePasswordRequest = components["schemas"]["ChangePasswordRequest"];
export type AdminCreateUserRequest = components["schemas"]["AdminCreateUserRequest"];
export type AdminUpdateUserRequest = components["schemas"]["AdminUpdateUserRequest"];
export type AdminResetPasswordRequest = components["schemas"]["AdminResetPasswordRequest"];

export type InvitationTripSummary = components["schemas"]["InvitationTripSummary"];
export type InvitationInfo = components["schemas"]["InvitationInfo"];
export type InvitationListResponse = components["schemas"]["InvitationListResponse"];
export type CreateInvitationRequest = components["schemas"]["CreateInvitationRequest"];
export type CreatedInvitationResponse = components["schemas"]["CreatedInvitationResponse"];
export type InvitationPreview = components["schemas"]["InvitationPreview"];
export type AcceptInvitationRequest = components["schemas"]["AcceptInvitationRequest"];
export type AcceptInvitationResponse = components["schemas"]["AcceptInvitationResponse"];

export type TripMember = components["schemas"]["TripMember"];
export type TripMembersResponse = components["schemas"]["TripMembersResponse"];
export type TripInvitationInfo = components["schemas"]["TripInvitationInfo"];
export type CreateTripInvitationRequest = components["schemas"]["CreateTripInvitationRequest"];
export type CreatedTripInvitationResponse = components["schemas"]["CreatedTripInvitationResponse"];
export type TripInvitationListResponse = components["schemas"]["TripInvitationListResponse"];
export type TripInvitationPreview = components["schemas"]["TripInvitationPreview"];
export type AcceptTripInvitationResponse = components["schemas"]["AcceptTripInvitationResponse"];
export type UpdateTripMemberRequest = components["schemas"]["UpdateTripMemberRequest"];
export type TransferTripOwnershipRequest = components["schemas"]["TransferTripOwnershipRequest"];

export type Trip = components["schemas"]["Trip"];
export type TripSummary = components["schemas"]["TripSummary"];
export type TripListResponse = components["schemas"]["TripListResponse"];
export type CreateTripRequest = components["schemas"]["CreateTripRequest"];
export type UpdateTripRequest = components["schemas"]["UpdateTripRequest"];

export type StopCategory = components["schemas"]["StopCategory"];
export type BookingCategory = components["schemas"]["BookingCategory"];
export type TransportMode = components["schemas"]["TransportMode"];
export type DayOriginMode = components["schemas"]["DayOriginMode"];
export type DayOrigin = components["schemas"]["DayOrigin"];
export type WriteDayOriginRequest = components["schemas"]["WriteDayOriginRequest"];
export type TripStay = components["schemas"]["TripStay"];
export type WriteStayRequest = components["schemas"]["WriteStayRequest"];
export type StayMutationResponse = components["schemas"]["StayMutationResponse"];
export type TripTransportSegment = components["schemas"]["TripTransportSegment"];
export type WriteTransportSegmentRequest = components["schemas"]["WriteTransportSegmentRequest"];
export type TripTransport = components["schemas"]["TripTransport"];
export type WriteTransportRequest = components["schemas"]["WriteTransportRequest"];
export type TransportMutationResponse = components["schemas"]["TransportMutationResponse"];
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
export type TravelLegMode = components["schemas"]["TravelLegMode"];
export type TravelLegPreference = components["schemas"]["TravelLegPreference"];
export type WriteTravelLegPreferenceRequest = components["schemas"]["WriteTravelLegPreferenceRequest"];

/** Four top-level item choices offered when adding to a trip or day. */
export type AddTripChoice = "activity" | "food" | "stay" | "transport";

export const ADD_TRIP_CHOICES: readonly AddTripChoice[] = [
  "activity",
  "food",
  "stay",
  "transport",
] as const;

export const ADD_TRIP_CHOICE_LABELS: Record<AddTripChoice, string> = {
  activity: "Activity",
  food: "Food & drink",
  stay: "Stay",
  transport: "Transportation",
};

/** Visit-only stop categories exposed in the day visit editor (Other maps to Activity). */
export const VISIT_STOP_CATEGORIES: readonly ("activity" | "food")[] = [
  "activity",
  "food",
] as const;

export const STOP_CATEGORIES: readonly StopCategory[] = [
  "activity",
  "food",
] as const;

export const STOP_CATEGORY_LABELS: Record<StopCategory, string> = {
  activity: "Activity",
  flight: "Transportation",
  transit: "Transportation",
  lodging: "Stay",
  food: "Food & drink",
  other: "Activity",
};

export const BOOKING_CATEGORIES: readonly BookingCategory[] = [
  "stay",
  "transport",
  "activity",
  "food",
  "other",
] as const;

export const BOOKING_CATEGORY_LABELS: Record<BookingCategory, string> = {
  stay: "Stay",
  transport: "Transportation",
  activity: "Activity",
  food: "Food & drink",
  other: "Other",
};

export function normalizeBookingCategory(value?: string | null): BookingCategory {
  switch (value) {
    case "stay":
    case "lodging":
      return "stay";
    case "transport":
    case "flight":
    case "transit":
      return "transport";
    case "activity":
      return "activity";
    case "food":
      return "food";
    default:
      return "other";
  }
}

export const TRANSPORT_MODES: readonly Exclude<TransportMode, "unspecified">[] = [
  "plane",
  "train",
  "bus",
  "boat",
  "car",
  "custom",
] as const;

export const TRANSPORT_MODE_LABELS: Record<TransportMode, string> = {
  plane: "Plane",
  train: "Train",
  bus: "Bus",
  boat: "Ferry / Boat",
  car: "Car",
  custom: "Custom",
  unspecified: "Unspecified",
};

export type MapsConfig = components["schemas"]["MapsConfig"];
export type MapStyle = components["schemas"]["MapStyle"];
export type MapPlaceCategory = components["schemas"]["MapPlaceCategory"];
export type PlaceEnrichment = components["schemas"]["PlaceEnrichment"];
export type PinnedLocation = components["schemas"]["PinnedLocation"];
export type MapSearchResponse = components["schemas"]["MapSearchResponse"];
export type RouteMode = components["schemas"]["RouteMode"];
export type RouteRequest = components["schemas"]["RouteRequest"];
export type RouteResponse = components["schemas"]["RouteResponse"];
export type RouteLeg = components["schemas"]["RouteLeg"];
export type CalculatedRoute = components["schemas"]["CalculatedRoute"];
export type TransitCoordinate = components["schemas"]["TransitCoordinate"];
export type TransitRouteRequest = components["schemas"]["TransitRouteRequest"];
export type TransitLegMode = components["schemas"]["TransitLegMode"];
export type TransitScheduleType = components["schemas"]["TransitScheduleType"];
export type TransitLeg = components["schemas"]["TransitLeg"];
export type TransitRoute = components["schemas"]["TransitRoute"];
export type TransitRouteResponse = components["schemas"]["TransitRouteResponse"];
export type SavedPlace = components["schemas"]["SavedPlace"];
export type SavedRoute = components["schemas"]["SavedRoute"];
export type WriteSavedPlaceRequest = components["schemas"]["WriteSavedPlaceRequest"];
export type AddSavedPlaceToItineraryRequest = components["schemas"]["AddSavedPlaceToItineraryRequest"];
export type SaveRouteRequest = components["schemas"]["SaveRouteRequest"];
export type SavedPlaceMutation = components["schemas"]["SavedPlaceMutation"];
export type SavedRouteMutation = components["schemas"]["SavedRouteMutation"];

export type WriteDayRequest = components["schemas"]["WriteDayRequest"];
export type PlaceCollection = components["schemas"]["PlaceCollection"];
export type TripBooking = components["schemas"]["TripBooking"];
export type WriteCollectionRequest = components["schemas"]["WriteCollectionRequest"];
export type WriteBookingRequest = components["schemas"]["WriteBookingRequest"];
export type Ticket = components["schemas"]["Ticket"];
export type TicketListResponse = components["schemas"]["TicketListResponse"];
export type WriteTicketRequest = components["schemas"]["WriteTicketRequest"];

export type WeatherKind = components["schemas"]["WeatherKind"];
export type WeatherHourlyPoint = components["schemas"]["WeatherHourlyPoint"];
export type DayWeather = components["schemas"]["DayWeather"];
export type TripWeatherResponse = components["schemas"]["TripWeatherResponse"];

export type PlannerRequest = components["schemas"]["PlannerRequest"];
export type ApplyPlannerRequest = components["schemas"]["ApplyPlannerRequest"];
export type PlannerPreview = components["schemas"]["PlannerPreview"];
export type PlannerOption = components["schemas"]["PlannerOption"];
export type PlannerRow = components["schemas"]["PlannerRow"];
export type PlannerProgress = components["schemas"]["PlannerProgress"];
