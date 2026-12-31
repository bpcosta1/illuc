import type { paths } from "./generated";
import type {
  ExploreDismissal,
  ExploreQuery,
  ExploreResponse,
} from "./explore";
import type {
  ApplyPlannerRequest,
  PlannerRequest,
  PlannerPreview,
  AcceptInvitationRequest,
  AcceptInvitationResponse,
  AcceptTripInvitationResponse,
  AddSavedPlaceToItineraryRequest,
  AdminCreateUserRequest,
  AdminResetPasswordRequest,
  AdminUpdateUserRequest,
  AdminUserInfo,
  AdminUserListResponse,
  ChangePasswordRequest,
  CreateInvitationRequest,
  CreatedInvitationResponse,
  CreateTripInvitationRequest,
  CreatedTripInvitationResponse,
  InitialSetupRequest,
  InvitationListResponse,
  InvitationPreview,
  MapSearchResponse,
  MapsConfig,
  PinnedLocation,
  RouteRequest,
  RouteResponse,
  TransitRouteRequest,
  TransitRouteResponse,
  SaveRouteRequest,
  SavedPlaceMutation,
  SavedRouteMutation,
  TransferTripOwnershipRequest,
  TripInvitationListResponse,
  TripInvitationPreview,
  TripMember,
  TripMembersResponse,
  TripWeatherResponse,
  UpdateAccountRequest,
  UpdateTripMemberRequest,
  UserDirectoryResponse,
  UserProfile,
  WriteSavedPlaceRequest,
  WriteDayRequest,
  WriteDayOriginRequest,
  WriteStayRequest,
  WriteTransportRequest,
  StayMutationResponse,
  TransportMutationResponse,
  WriteBookingRequest,
  WriteCollectionRequest,
  WriteTicketRequest,
  WriteTravelLegPreferenceRequest,
  TicketListResponse,
  ApiErrorResponse,
  CreateStopRequest,
  CreateTripRequest,
  FieldError,
  HealthResponse,
  LoginRequest,
  LoginResponse,
  MoveStopRequest,
  ReorderDayStopsRequest,
  ServerInfoResponse,
  SessionInfo,
  SessionListResponse,
  StopMutationResponse,
  TripListResponse,
  TripSnapshot,
  UpdateStatus,
  UpdateStopRequest,
  UpdateTripRequest,
} from "./types";

export type ApiErrorKind =
  | "network"
  | "unauthorized"
  | "forbidden"
  | "conflict"
  | "validation"
  | "not_found"
  | "gone"
  | "server";

export class ApiError extends Error {
  readonly kind: ApiErrorKind;
  readonly status: number | null;
  readonly code: string;
  readonly fields: FieldError[];
  readonly expectedRevision: number | null;
  readonly currentRevision: number | null;
  readonly retryAt: number | null;

  constructor(params: {
    kind: ApiErrorKind;
    status: number | null;
    code: string;
    message: string;
    fields?: FieldError[];
    expectedRevision?: number | null;
    currentRevision?: number | null;
    retryAt?: number | null;
  }) {
    super(params.message);
    this.name = "ApiError";
    this.kind = params.kind;
    this.status = params.status;
    this.code = params.code;
    this.fields = params.fields ?? [];
    this.expectedRevision = params.expectedRevision ?? null;
    this.currentRevision = params.currentRevision ?? null;
    this.retryAt = params.retryAt ?? null;
  }
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError;
}

export function isStaleRevisionError(error: unknown): error is ApiError {
  return (
    isApiError(error) &&
    error.kind === "conflict" &&
    (error.code === "stale_revision" || error.code === "http_409")
  );
}

export interface TripSnapshotResult {
  notModified: boolean;
  snapshot: TripSnapshot | null;
  etag: string | null;
}

export interface ApiClientConfig {
  getToken: () => string | null;
  onUnauthorized?: (error: ApiError) => void;
}

function classifyStatus(status: number, code: string): ApiErrorKind {
  if (status === 401) return "unauthorized";
  if (status === 403) return "forbidden";
  if (status === 409 || code === "stale_revision") return "conflict";
  if (status === 404) return "not_found";
  if (status === 410) return "gone";
  if (status === 400 || status === 422) return "validation";
  return "server";
}

async function parseErrorResponse(response: Response): Promise<ApiError> {
  const status = response.status;
  let payload: Partial<ApiErrorResponse> | null = null;
  const contentType = response.headers.get("content-type") ?? "";

  if (contentType.includes("application/json")) {
    try {
      payload = (await response.json()) as Partial<ApiErrorResponse>;
    } catch {
      payload = null;
    }
  }

  const code = typeof payload?.code === "string" && payload.code.length > 0
    ? payload.code
    : `http_${status}`;

  const fallbackMessage =
    status === 401
      ? "Authentication is required."
      : status === 403
        ? "You do not have permission to perform this action."
        : status === 404
          ? "The requested item could not be found."
          : status === 410
            ? "This link is no longer valid."
            : status === 409
              ? "This trip was modified on another device."
              : status >= 500
                ? "The Illuc server returned an unexpected error. Try again shortly."
                : "The request could not be completed.";

  const message =
    typeof payload?.message === "string" && payload.message.trim().length > 0
      ? payload.message
      : fallbackMessage;

  const retryAfter = response.headers.get("Retry-After");
  const retryAt = retryAfter && /^\d+$/.test(retryAfter)
    ? Date.now() + Number(retryAfter) * 1000
    : Date.parse(retryAfter ?? "");
  return new ApiError({
    retryAt: Number.isFinite(retryAt) ? retryAt : null,
    kind: classifyStatus(status, code),
    status,
    code,
    message,
    fields: Array.isArray(payload?.fields) ? payload.fields : [],
    expectedRevision:
      typeof payload?.expectedRevision === "number" ? payload.expectedRevision : null,
    currentRevision:
      typeof payload?.currentRevision === "number" ? payload.currentRevision : null,
  });
}

export function createApiClient(config: ApiClientConfig) {
  let providerCooldown: ApiError | null = null;

  interface RequestOptions {
    method?: string;
    body?: unknown;
    auth?: boolean;
    headers?: Record<string, string>;
    signal?: AbortSignal;
    provider?: boolean;
  }

  async function rawRequest(path: string, init: RequestOptions = {}): Promise<Response> {
    const { method = "GET", body, auth = true, headers = {}, signal, provider } = init;
    signal?.throwIfAborted();
    if (provider && providerCooldown && (providerCooldown.retryAt ?? 0) > Date.now()) {
      throw providerCooldown;
    }
    const requestHeaders: Record<string, string> = {
      Accept: "application/json",
      ...headers,
    };

    if (body !== undefined) {
      requestHeaders["Content-Type"] = "application/json";
    }

    if (auth) {
      const token = config.getToken();
      if (token) {
        requestHeaders.Authorization = `Bearer ${token}`;
      }
    }

    let response: Response;
    try {
      response = await fetch(path, {
        method,
        signal,
        headers: requestHeaders,
        body: body !== undefined ? JSON.stringify(body) : undefined,
      });
    } catch {
      signal?.throwIfAborted();
      throw new ApiError({
        kind: "network",
        status: null,
        code: "network_error",
        message: "Cannot reach the Illuc server. Check your connection and try again.",
      });
    }

    if (!response.ok && response.status !== 304) {
      const error = await parseErrorResponse(response);
      if (provider && error.status === 429) {
        providerCooldown = new ApiError({
          kind: error.kind,
          code: error.code,
          status: 429,
          retryAt: error.retryAt ?? Date.now() + 30_000,
          message: "Map services are busy.",
        });
        throw providerCooldown;
      }
      if (error.kind === "unauthorized" && auth) {
        config.onUnauthorized?.(error);
      }
      throw error;
    }

    return response;
  }

  async function requestJson<T>(path: string, init?: RequestOptions): Promise<T> {
    const response = await rawRequest(path, init);
    return (await response.json()) as T;
  }

  function mapQuery<T>(
    endpoint: string,
    params: Record<string, string | number | undefined>,
    signal?: AbortSignal,
  ): Promise<T> {
    const query = new URLSearchParams();
    for (const [key, value] of Object.entries(params)) {
      if (value !== undefined) query.set(key, String(value));
    }
    return requestJson(`/api/v1/maps/${endpoint}?${query}`, { signal, provider: true });
  }

  function tripCollection(tripId: string, collection: "saved-places" | "saved-routes", id?: string) {
    const suffix = id ? `/${encodeURIComponent(id)}` : "";
    return `/api/v1/trips/${encodeURIComponent(tripId)}/${collection}${suffix}`;
  }

  return {
    previewPlanner(tripId: string, body: PlannerRequest, signal?: AbortSignal): Promise<PlannerPreview> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/planner/preview`, { method: "POST", body, signal });
    },

    applyPlanner(tripId: string, body: ApplyPlannerRequest): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/planner/apply`, { method: "POST", body });
    },

    getTripExplore(
      tripId: string,
      query: ExploreQuery = {},
      signal?: AbortSignal,
    ): Promise<ExploreResponse> {
      const params = new URLSearchParams();
      if (query.date) params.set("date", query.date);
      if (query.afterStopId) params.set("afterStopId", query.afterStopId);
      if (query.beforeStopId) params.set("beforeStopId", query.beforeStopId);
      if (query.rainy !== undefined) params.set("rainy", String(query.rainy));
      const suffix = params.size ? `?${params.toString()}` : "";
      return requestJson(
        `/api/v1/trips/${encodeURIComponent(tripId)}/explore${suffix}`,
        { signal },
      );
    },

    setTripExploreDismissal(
      tripId: string,
      body: ExploreDismissal,
    ): Promise<void> {
      return rawRequest(`/api/v1/trips/${encodeURIComponent(tripId)}/explore/dismissal`, {
        method: "PUT",
        body,
      }).then(() => undefined);
    },

    getMapsConfig(signal?: AbortSignal): Promise<MapsConfig> {
      return requestJson("/api/v1/maps/config", { signal });
    },

    searchMapLocations(
      mode: "geocode" | "autocomplete",
      params: paths["/api/v1/maps/geocode"]["get"]["parameters"]["query"],
      signal: AbortSignal,
    ): Promise<MapSearchResponse> {
      return mapQuery(mode, params, signal);
    },

    reverseMapLocation(
      params: paths["/api/v1/maps/reverse"]["get"]["parameters"]["query"],
      signal: AbortSignal,
    ): Promise<MapSearchResponse> {
      return mapQuery("reverse", params, signal);
    },

    searchMapPlaces(
      params: NonNullable<paths["/api/v1/maps/places"]["get"]["parameters"]["query"]>,
      signal: AbortSignal,
    ): Promise<MapSearchResponse> {
      return mapQuery("places", params, signal);
    },

    getMapPlaceDetail(
      query: string | NonNullable<paths["/api/v1/maps/places/detail"]["get"]["parameters"]["query"]>,
      signal: AbortSignal,
    ): Promise<PinnedLocation> {
      const params = typeof query === "string" ? { sourceId: query } : query;
      return mapQuery("places/detail", params, signal);
    },

    discoverMapLandmarks(
      params: NonNullable<paths["/api/v1/maps/landmarks"]["get"]["parameters"]["query"]>,
      signal: AbortSignal,
    ): Promise<MapSearchResponse> {
      return mapQuery("landmarks", params, signal);
    },

    calculateRoute(body: RouteRequest, signal: AbortSignal): Promise<RouteResponse> {
      return requestJson("/api/v1/routes", { method: "POST", body, signal, provider: true });
    },

    previewTransitRoute(body: TransitRouteRequest, signal: AbortSignal): Promise<TransitRouteResponse> {
      return requestJson("/api/v1/maps/transit", { method: "POST", body, signal, provider: true });
    },

    writeSavedPlace(
      tripId: string,
      body: WriteSavedPlaceRequest,
      id?: string,
    ): Promise<SavedPlaceMutation> {
      return requestJson(tripCollection(tripId, "saved-places", id), {
        method: id ? "PUT" : "POST", body,
      });
    },

    deleteSavedPlace(tripId: string, id: string, revision: number): Promise<TripSnapshot> {
      return requestJson(tripCollection(tripId, "saved-places", id), {
        method: "DELETE", headers: { "If-Match": `"rev-${revision}"` },
      });
    },

    addSavedPlaceToItinerary(
      tripId: string,
      id: string,
      body: AddSavedPlaceToItineraryRequest,
    ): Promise<StopMutationResponse> {
      return requestJson(`${tripCollection(tripId, "saved-places", id)}/add-to-itinerary`, {
        method: "POST", body,
      });
    },

    saveRoute(tripId: string, body: SaveRouteRequest): Promise<SavedRouteMutation> {
      return requestJson(tripCollection(tripId, "saved-routes"), {
        method: "POST", body, provider: true,
      });
    },

    deleteSavedRoute(tripId: string, id: string, revision: number): Promise<TripSnapshot> {
      return requestJson(tripCollection(tripId, "saved-routes", id), {
        method: "DELETE", headers: { "If-Match": `"rev-${revision}"` },
      });
    },

    getHealth(): Promise<HealthResponse> {
      return requestJson<HealthResponse>("/health", { auth: false });
    },

    getServerInfo(): Promise<ServerInfoResponse> {
      return requestJson<ServerInfoResponse>("/api/v1/info", { auth: false });
    },

    getUpdateStatus(): Promise<UpdateStatus> {
      return requestJson<UpdateStatus>("/api/v1/updates");
    },

    completeSetup(payload: InitialSetupRequest): Promise<LoginResponse> {
      return requestJson<LoginResponse>("/api/v1/auth/setup", {
        method: "POST",
        body: payload,
        auth: false,
      });
    },

    login(payload: LoginRequest): Promise<LoginResponse> {
      return requestJson<LoginResponse>("/api/v1/auth/login", {
        method: "POST",
        body: payload,
        auth: false,
      });
    },

    previewInvitation(token: string): Promise<InvitationPreview> {
      return requestJson<InvitationPreview>(`/api/v1/invitations/${encodeURIComponent(token)}`, {
        auth: false,
      });
    },

    acceptInvitation(
      token: string,
      payload: AcceptInvitationRequest,
    ): Promise<AcceptInvitationResponse> {
      return requestJson<AcceptInvitationResponse>(
        `/api/v1/invitations/${encodeURIComponent(token)}/accept`,
        {
          method: "POST",
          body: payload,
          auth: false,
        },
      );
    },

    updateAccount(payload: UpdateAccountRequest): Promise<UserProfile> {
      return requestJson<UserProfile>("/api/v1/account", {
        method: "PATCH",
        body: payload,
      });
    },

    async changePassword(payload: ChangePasswordRequest): Promise<void> {
      await rawRequest("/api/v1/account/password", {
        method: "POST",
        body: payload,
      });
    },

    searchUsers(query?: string): Promise<UserDirectoryResponse> {
      const suffix = query && query.trim().length > 0
        ? `?q=${encodeURIComponent(query.trim())}`
        : "";
      return requestJson<UserDirectoryResponse>(`/api/v1/users${suffix}`);
    },

    listAdminUsers(): Promise<AdminUserListResponse> {
      return requestJson<AdminUserListResponse>("/api/v1/admin/users");
    },

    createAdminUser(payload: AdminCreateUserRequest): Promise<AdminUserInfo> {
      return requestJson<AdminUserInfo>("/api/v1/admin/users", {
        method: "POST",
        body: payload,
      });
    },

    updateAdminUser(userId: string, payload: AdminUpdateUserRequest): Promise<AdminUserInfo> {
      return requestJson<AdminUserInfo>(`/api/v1/admin/users/${encodeURIComponent(userId)}`, {
        method: "PATCH",
        body: payload,
      });
    },

    async resetAdminUserPassword(
      userId: string,
      payload: AdminResetPasswordRequest,
    ): Promise<void> {
      await rawRequest(`/api/v1/admin/users/${encodeURIComponent(userId)}/reset-password`, {
        method: "POST",
        body: payload,
      });
    },

    listAdminInvitations(tripId?: string): Promise<InvitationListResponse> {
      const suffix = tripId ? `?tripId=${encodeURIComponent(tripId)}` : "";
      return requestJson<InvitationListResponse>(`/api/v1/admin/invitations${suffix}`);
    },

    createAdminInvitation(payload: CreateInvitationRequest): Promise<CreatedInvitationResponse> {
      return requestJson<CreatedInvitationResponse>("/api/v1/admin/invitations", {
        method: "POST",
        body: payload,
      });
    },

    async revokeAdminInvitation(invitationId: string): Promise<void> {
      await rawRequest(`/api/v1/admin/invitations/${encodeURIComponent(invitationId)}`, {
        method: "DELETE",
      });
    },

    listTripMembers(tripId: string): Promise<TripMembersResponse> {
      return requestJson<TripMembersResponse>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/members`,
      );
    },

    listTripInvitations(tripId: string): Promise<TripInvitationListResponse> {
      return requestJson<TripInvitationListResponse>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/invitations`,
      );
    },

    createTripInvitation(
      tripId: string,
      payload: CreateTripInvitationRequest,
    ): Promise<CreatedTripInvitationResponse> {
      return requestJson<CreatedTripInvitationResponse>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/invitations`,
        {
          method: "POST",
          body: payload,
        },
      );
    },

    async revokeTripInvitation(tripId: string, invitationId: string): Promise<void> {
      await rawRequest(
        `/api/v1/trips/${encodeURIComponent(tripId)}/invitations/${encodeURIComponent(invitationId)}`,
        {
          method: "DELETE",
        },
      );
    },

    previewTripInvitation(token: string): Promise<TripInvitationPreview> {
      return requestJson<TripInvitationPreview>(
        `/api/v1/trip-invitations/${encodeURIComponent(token)}`,
      );
    },

    acceptTripInvitation(token: string): Promise<AcceptTripInvitationResponse> {
      return requestJson<AcceptTripInvitationResponse>(
        `/api/v1/trip-invitations/${encodeURIComponent(token)}/accept`,
        {
          method: "POST",
        },
      );
    },

    updateTripMember(
      tripId: string,
      userId: string,
      payload: UpdateTripMemberRequest,
    ): Promise<TripMember> {
      return requestJson<TripMember>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/members/${encodeURIComponent(userId)}`,
        {
          method: "PATCH",
          body: payload,
        },
      );
    },

    async removeTripMember(tripId: string, userId: string, revokeInvitations = false): Promise<void> {
      await rawRequest(
        `/api/v1/trips/${encodeURIComponent(tripId)}/members/${encodeURIComponent(userId)}?revokeInvitations=${revokeInvitations}`,
        {
          method: "DELETE",
        },
      );
    },

    transferTripOwnership(
      tripId: string,
      payload: TransferTripOwnershipRequest,
    ): Promise<TripMembersResponse> {
      return requestJson<TripMembersResponse>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/transfer-ownership`,
        {
          method: "POST",
          body: payload,
        },
      );
    },

    async leaveTrip(tripId: string): Promise<void> {
      await rawRequest(`/api/v1/trips/${encodeURIComponent(tripId)}/leave`, {
        method: "POST",
      });
    },

    getCurrentSession(): Promise<SessionInfo> {
      return requestJson<SessionInfo>("/api/v1/auth/session");
    },

    listSessions(): Promise<SessionListResponse> {
      return requestJson<SessionListResponse>("/api/v1/auth/sessions");
    },

    async logout(): Promise<void> {
      await rawRequest("/api/v1/auth/logout", { method: "POST" });
    },

    async revokeSession(sessionId: string): Promise<void> {
      await rawRequest(`/api/v1/auth/sessions/${encodeURIComponent(sessionId)}`, {
        method: "DELETE",
      });
    },

    listTrips(): Promise<TripListResponse> {
      return requestJson<TripListResponse>("/api/v1/trips");
    },

    createTrip(payload: CreateTripRequest): Promise<TripSnapshot> {
      return requestJson<TripSnapshot>("/api/v1/trips", {
        method: "POST",
        body: payload,
      });
    },

    async getTripSnapshot(
      tripId: string,
      ifNoneMatch?: string | null,
    ): Promise<TripSnapshotResult> {
      const headers: Record<string, string> = {};
      if (ifNoneMatch) {
        headers["If-None-Match"] = ifNoneMatch;
      }
      const response = await rawRequest(`/api/v1/trips/${encodeURIComponent(tripId)}`, {
        headers,
      });
      const etag = response.headers.get("etag");
      if (response.status === 304) {
        return { notModified: true, snapshot: null, etag };
      }
      const snapshot = (await response.json()) as TripSnapshot;
      return { notModified: false, snapshot, etag };
    },

    getTripWeather(
      tripId: string,
      options?: { signal?: AbortSignal },
    ): Promise<TripWeatherResponse> {
      return requestJson<TripWeatherResponse>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/weather`,
        { signal: options?.signal },
      );
    },

    updateTrip(tripId: string, payload: UpdateTripRequest): Promise<TripSnapshot> {
      return requestJson<TripSnapshot>(`/api/v1/trips/${encodeURIComponent(tripId)}`, {
        method: "PATCH",
        body: payload,
      });
    },

    async deleteTrip(tripId: string, expectedRevision: number): Promise<void> {
      await rawRequest(
        `/api/v1/trips/${encodeURIComponent(tripId)}?expectedRevision=${encodeURIComponent(String(expectedRevision))}`,
        {
          method: "DELETE",
        },
      );
    },

    updateDay(tripId: string, date: string, payload: WriteDayRequest): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/days/${encodeURIComponent(date)}`, {
        method: "PUT",
        body: payload,
      });
    },

    updateDayOrigin(
      tripId: string,
      date: string,
      payload: WriteDayOriginRequest,
    ): Promise<TripSnapshot> {
      return requestJson(
        `/api/v1/trips/${encodeURIComponent(tripId)}/days/${encodeURIComponent(date)}/origin`,
        {
          method: "PUT",
          body: payload,
        },
      );
    },

    createStay(tripId: string, payload: WriteStayRequest): Promise<StayMutationResponse> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/stays`, {
        method: "POST",
        body: payload,
      });
    },

    updateStay(
      tripId: string,
      stayId: string,
      payload: WriteStayRequest,
    ): Promise<StayMutationResponse> {
      return requestJson(
        `/api/v1/trips/${encodeURIComponent(tripId)}/stays/${encodeURIComponent(stayId)}`,
        {
          method: "PUT",
          body: payload,
        },
      );
    },

    deleteStay(tripId: string, stayId: string, expectedRevision: number): Promise<TripSnapshot> {
      return requestJson(
        `/api/v1/trips/${encodeURIComponent(tripId)}/stays/${encodeURIComponent(stayId)}?expectedRevision=${encodeURIComponent(String(expectedRevision))}`,
        {
          method: "DELETE",
        },
      );
    },

    createTransport(
      tripId: string,
      payload: WriteTransportRequest,
    ): Promise<TransportMutationResponse> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/transports`, {
        method: "POST",
        body: payload,
      });
    },

    updateTransport(
      tripId: string,
      transportId: string,
      payload: WriteTransportRequest,
    ): Promise<TransportMutationResponse> {
      return requestJson(
        `/api/v1/trips/${encodeURIComponent(tripId)}/transports/${encodeURIComponent(transportId)}`,
        {
          method: "PUT",
          body: payload,
        },
      );
    },

    deleteTransport(
      tripId: string,
      transportId: string,
      expectedRevision: number,
    ): Promise<TripSnapshot> {
      return requestJson(
        `/api/v1/trips/${encodeURIComponent(tripId)}/transports/${encodeURIComponent(transportId)}?expectedRevision=${encodeURIComponent(String(expectedRevision))}`,
        {
          method: "DELETE",
        },
      );
    },

    upsertTravelLegPreference(
      tripId: string,
      payload: WriteTravelLegPreferenceRequest,
    ): Promise<TripSnapshot> {
      return requestJson<TripSnapshot>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/travel-legs`,
        {
          method: "PUT",
          body: payload,
        },
      );
    },

    deleteTravelLegPreference(
      tripId: string,
      fromEndpoint: string,
      toEndpoint: string,
      expectedRevision: number,
    ): Promise<TripSnapshot> {
      const query = new URLSearchParams({
        fromEndpoint,
        toEndpoint,
        expectedRevision: String(expectedRevision),
      });
      return requestJson<TripSnapshot>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/travel-legs?${query.toString()}`,
        {
          method: "DELETE",
        },
      );
    },

    createCollection(tripId: string, payload: WriteCollectionRequest): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/collections`, {
        method: "POST",
        body: payload,
      });
    },

    updateCollection(tripId: string, collectionId: string, payload: WriteCollectionRequest): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/collections/${encodeURIComponent(collectionId)}`, {
        method: "PUT",
        body: payload,
      });
    },

    deleteCollection(tripId: string, collectionId: string, expectedRevision: number): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/collections/${encodeURIComponent(collectionId)}?expectedRevision=${expectedRevision}`, {
        method: "DELETE",
      });
    },

    createBooking(tripId: string, payload: WriteBookingRequest): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/bookings`, {
        method: "POST",
        body: payload,
      });
    },

    updateBooking(tripId: string, bookingId: string, payload: WriteBookingRequest): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/bookings/${encodeURIComponent(bookingId)}`, {
        method: "PUT",
        body: payload,
      });
    },

    deleteBooking(tripId: string, bookingId: string, expectedRevision: number): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/bookings/${encodeURIComponent(bookingId)}?expectedRevision=${expectedRevision}`, {
        method: "DELETE",
      });
    },

    listTickets(tripId: string): Promise<TicketListResponse> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/tickets`);
    },

    createTicket(tripId: string, bookingId: string | null, payload: WriteTicketRequest): Promise<TripSnapshot> {
      const path = `/api/v1/trips/${encodeURIComponent(tripId)}`;
      return requestJson(bookingId ? `${path}/bookings/${encodeURIComponent(bookingId)}/tickets` : `${path}/tickets`, {
        method: "POST",
        body: payload,
      });
    },

    updateTicket(tripId: string, ticketId: string, payload: WriteTicketRequest): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/tickets/${encodeURIComponent(ticketId)}`, {
        method: "PUT",
        body: payload,
      });
    },

    deleteTicket(tripId: string, ticketId: string, expectedRevision: number): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/tickets/${encodeURIComponent(ticketId)}?expectedRevision=${expectedRevision}`, {
        method: "DELETE",
      });
    },

    archiveUnavailableTickets(tripId: string, bookingId: string, expectedRevision: number): Promise<TripSnapshot> {
      return requestJson(`/api/v1/trips/${encodeURIComponent(tripId)}/bookings/${encodeURIComponent(bookingId)}/tickets/unavailable?expectedRevision=${expectedRevision}`, {
        method: "DELETE",
      });
    },

    async getTicketFile(tripId: string, ticketId: string): Promise<Blob> {
      const response = await rawRequest(`/api/v1/trips/${encodeURIComponent(tripId)}/tickets/${encodeURIComponent(ticketId)}/file`, {
        headers: { Accept: "application/pdf, image/jpeg, image/png" },
      });
      return response.blob();
    },

    createStop(tripId: string, payload: CreateStopRequest): Promise<StopMutationResponse> {
      return requestJson<StopMutationResponse>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/stops`,
        {
          method: "POST",
          body: payload,
        },
      );
    },

    updateStop(
      tripId: string,
      stopId: string,
      payload: UpdateStopRequest,
    ): Promise<StopMutationResponse> {
      return requestJson<StopMutationResponse>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/stops/${encodeURIComponent(stopId)}`,
        {
          method: "PATCH",
          body: payload,
        },
      );
    },

    moveStop(tripId: string, stopId: string, payload: MoveStopRequest): Promise<TripSnapshot> {
      return requestJson<TripSnapshot>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/stops/${encodeURIComponent(stopId)}/move`,
        {
          method: "POST",
          body: payload,
        },
      );
    },

    reorderDayStops(tripId: string, payload: ReorderDayStopsRequest): Promise<TripSnapshot> {
      return requestJson<TripSnapshot>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/stops/reorder`,
        {
          method: "POST",
          body: payload,
        },
      );
    },

    deleteStop(
      tripId: string,
      stopId: string,
      expectedRevision: number,
    ): Promise<TripSnapshot> {
      return requestJson<TripSnapshot>(
        `/api/v1/trips/${encodeURIComponent(tripId)}/stops/${encodeURIComponent(stopId)}?expectedRevision=${encodeURIComponent(String(expectedRevision))}`,
        {
          method: "DELETE",
        },
      );
    },
  };
}

export type IllucApiClient = ReturnType<typeof createApiClient>;
export type ApiClient = IllucApiClient;
