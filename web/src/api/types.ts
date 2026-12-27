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

export type WriteDayRequest = components["schemas"]["WriteDayRequest"];
export type PlaceCollection = components["schemas"]["PlaceCollection"];
export type TripBooking = components["schemas"]["TripBooking"];
export type WriteCollectionRequest = components["schemas"]["WriteCollectionRequest"];
export type WriteBookingRequest = components["schemas"]["WriteBookingRequest"];
export type Ticket = components["schemas"]["Ticket"];
export type TicketListResponse = components["schemas"]["TicketListResponse"];
export type WriteTicketRequest = components["schemas"]["WriteTicketRequest"];
