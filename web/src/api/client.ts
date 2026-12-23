import type {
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
  | "conflict"
  | "validation"
  | "not_found"
  | "server";

export class ApiError extends Error {
  readonly kind: ApiErrorKind;
  readonly status: number | null;
  readonly code: string;
  readonly fields: FieldError[];
  readonly expectedRevision: number | null;
  readonly currentRevision: number | null;

  constructor(params: {
    kind: ApiErrorKind;
    status: number | null;
    code: string;
    message: string;
    fields?: FieldError[];
    expectedRevision?: number | null;
    currentRevision?: number | null;
  }) {
    super(params.message);
    this.name = "ApiError";
    this.kind = params.kind;
    this.status = params.status;
    this.code = params.code;
    this.fields = params.fields ?? [];
    this.expectedRevision = params.expectedRevision ?? null;
    this.currentRevision = params.currentRevision ?? null;
  }
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError;
}

export function isStaleRevisionError(error: unknown): error is ApiError {
  return isApiError(error) && error.kind === "conflict";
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
  if (status === 409 || code === "stale_revision") return "conflict";
  if (status === 404) return "not_found";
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
      : status === 404
        ? "The requested item could not be found."
        : status === 409
          ? "This trip was modified on another device."
          : status >= 500
            ? "The Illuc server returned an unexpected error. Try again shortly."
            : "The request could not be completed.";

  const message =
    typeof payload?.message === "string" && payload.message.trim().length > 0
      ? payload.message
      : fallbackMessage;

  return new ApiError({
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
  async function rawRequest(
    path: string,
    init: {
      method?: string;
      body?: unknown;
      auth?: boolean;
      headers?: Record<string, string>;
    } = {},
  ): Promise<Response> {
    const { method = "GET", body, auth = true, headers = {} } = init;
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
        headers: requestHeaders,
        body: body !== undefined ? JSON.stringify(body) : undefined,
      });
    } catch {
      throw new ApiError({
        kind: "network",
        status: null,
        code: "network_error",
        message: "Cannot reach the Illuc server. Check your connection and try again.",
      });
    }

    if (!response.ok && response.status !== 304) {
      const error = await parseErrorResponse(response);
      if (error.kind === "unauthorized" && auth) {
        config.onUnauthorized?.(error);
      }
      throw error;
    }

    return response;
  }

  async function requestJson<T>(
    path: string,
    init?: {
      method?: string;
      body?: unknown;
      auth?: boolean;
      headers?: Record<string, string>;
    },
  ): Promise<T> {
    const response = await rawRequest(path, init);
    return (await response.json()) as T;
  }

  return {
    getHealth(): Promise<HealthResponse> {
      return requestJson<HealthResponse>("/health", { auth: false });
    },

    getServerInfo(): Promise<ServerInfoResponse> {
      return requestJson<ServerInfoResponse>("/api/v1/info", { auth: false });
    },

    getUpdateStatus(): Promise<UpdateStatus> {
      return requestJson<UpdateStatus>("/api/v1/updates");
    },

    login(payload: LoginRequest): Promise<LoginResponse> {
      return requestJson<LoginResponse>("/api/v1/auth/login", {
        method: "POST",
        body: payload,
        auth: false,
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
