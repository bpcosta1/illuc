import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from "react";
import { createApiClient, isApiError, type ApiError, type IllucApiClient } from "../api/client";
import type {
  AcceptInvitationRequest,
  AcceptInvitationResponse,
  InitialSetupRequest,
  ServerInfoResponse,
  SessionInfo,
  UserProfile,
} from "../api/types";

const TOKEN_STORAGE_KEY = "illuc.sessionToken";

export type AuthStatus = "checking" | "unauthenticated" | "authenticated";

function readStoredToken(): string | null {
  try {
    const token = window.localStorage.getItem(TOKEN_STORAGE_KEY);
    return token && token.trim().length > 0 ? token : null;
  } catch {
    return null;
  }
}

function writeStoredToken(token: string | null): void {
  try {
    if (token) {
      window.localStorage.setItem(TOKEN_STORAGE_KEY, token);
    } else {
      window.localStorage.removeItem(TOKEN_STORAGE_KEY);
      for (const key of Object.keys(window.sessionStorage)) {
        if (key.startsWith("illuc.draft.")) window.sessionStorage.removeItem(key);
      }
    }
  } catch {
    // Ignore restricted storage errors.
  }
}

export function guessBrowserDeviceName(): string {
  if (typeof navigator === "undefined") return "Web browser";
  const ua = navigator.userAgent;
  const browser = ua.includes("Firefox")
    ? "Firefox"
    : ua.includes("Edg/")
      ? "Edge"
      : ua.includes("Chrome")
        ? "Chrome"
        : ua.includes("Safari")
          ? "Safari"
          : "Web browser";

  const os = ua.includes("Android")
    ? "Android"
    : ua.includes("iPhone") || ua.includes("iPad")
      ? "iOS"
      : ua.includes("Mac OS")
        ? "macOS"
        : ua.includes("Windows")
          ? "Windows"
          : ua.includes("Linux")
            ? "Linux"
            : "";

  return os ? `${browser} on ${os}` : browser;
}

interface AuthContextValue {
  status: AuthStatus;
  session: SessionInfo | null;
  user: UserProfile | null;
  isAdmin: boolean;
  needsSetup: boolean;
  serverInfo: ServerInfoResponse | null;
  connectionError: string | null;
  sessionNotice: string | null;
  api: IllucApiClient;
  completeSetup: (payload: InitialSetupRequest) => Promise<void>;
  signIn: (username: string, password: string, deviceName?: string) => Promise<void>;
  acceptInvitation: (
    token: string,
    payload: AcceptInvitationRequest,
  ) => Promise<AcceptInvitationResponse>;
  updateUserProfile: (user: UserProfile) => void;
  signOut: () => Promise<void>;
  clearNotice: () => void;
  retryCheck: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [token, setToken] = useState<string | null>(() => readStoredToken());
  const [status, setStatus] = useState<AuthStatus>("checking");
  const [session, setSession] = useState<SessionInfo | null>(null);
  const [serverInfo, setServerInfo] = useState<ServerInfoResponse | null>(null);
  const [connectionError, setConnectionError] = useState<string | null>(null);
  const [sessionNotice, setSessionNotice] = useState<string | null>(null);

  const handleUnauthorized = useCallback((_error: ApiError) => {
    writeStoredToken(null);
    setToken(null);
    setSession(null);
    setStatus("unauthenticated");
    setSessionNotice("Your session expired or was revoked. Sign in again to continue.");
  }, []);

  const api = useMemo(
    () =>
      createApiClient({
        getToken: () => token,
        onUnauthorized: handleUnauthorized,
      }),
    [token, handleUnauthorized],
  );

  const runStartupCheck = useCallback(
    async (client: IllucApiClient, activeToken: string | null, isCancelled?: () => boolean) => {
      try {
        const info = await client.getServerInfo();
        if (!isCancelled?.()) {
          setServerInfo(info);
          setConnectionError(null);
        }
      } catch (error) {
        if (!isCancelled?.() && isApiError(error) && (error.kind === "network" || error.kind === "server")) {
          setConnectionError(error.message);
        }
      }

      if (!activeToken) {
        if (!isCancelled?.()) {
          setSession(null);
          setStatus("unauthenticated");
        }
        return;
      }

      try {
        const current = await client.getCurrentSession();
        if (!isCancelled?.()) {
          setSession(current);
          setConnectionError(null);
          setStatus("authenticated");
        }
      } catch (error) {
        if (isCancelled?.()) return;
        if (isApiError(error) && error.kind === "unauthorized") {
          return;
        }
        setConnectionError(
          isApiError(error)
            ? error.message
            : "Unable to verify your session with the server.",
        );
        setStatus("unauthenticated");
      }
    },
    [],
  );

  useEffect(() => {
    let cancelled = false;
    const initialToken = readStoredToken();
    const startupClient = createApiClient({
      getToken: () => initialToken,
      onUnauthorized: handleUnauthorized,
    });

    const bootstrap = async () => {
      try {
        const info = await startupClient.getServerInfo();
        if (!cancelled) {
          setServerInfo(info);
          setConnectionError(null);
        }
      } catch (error) {
        if (
          !cancelled &&
          isApiError(error) &&
          (error.kind === "network" || error.kind === "server")
        ) {
          setConnectionError(error.message);
        }
      }

      if (!initialToken) {
        if (!cancelled) {
          setSession(null);
          setStatus("unauthenticated");
        }
        return;
      }

      try {
        const current = await startupClient.getCurrentSession();
        if (!cancelled) {
          setSession(current);
          setConnectionError(null);
          setStatus("authenticated");
        }
      } catch (error) {
        if (cancelled) return;
        if (isApiError(error) && error.kind === "unauthorized") {
          return;
        }
        setConnectionError(
          isApiError(error)
            ? error.message
            : "Unable to verify your session with the server.",
        );
        setStatus("unauthenticated");
      }
    };

    void bootstrap();
    return () => {
      cancelled = true;
    };
  }, [handleUnauthorized]);

  const retryCheck = useCallback(async () => {
    setStatus("checking");
    setConnectionError(null);
    await runStartupCheck(api, token);
  }, [api, runStartupCheck, token]);

  const applyAuthenticatedSession = useCallback(
    (
      response: {
        token: string;
        sessionId: string;
        deviceName?: string | null;
        createdAt: string;
        expiresAt: string;
        user: UserProfile;
      },
      fallbackDeviceName: string,
    ) => {
      writeStoredToken(response.token);
      setToken(response.token);
      setConnectionError(null);
      setSession({
        sessionId: response.sessionId,
        deviceName: response.deviceName ?? fallbackDeviceName,
        createdAt: response.createdAt,
        lastUsedAt: response.createdAt,
        expiresAt: response.expiresAt,
        current: true,
        user: response.user,
      });
      setStatus("authenticated");
    },
    [],
  );

  const completeSetup = useCallback(
    async (payload: InitialSetupRequest) => {
      setSessionNotice(null);
      const trimmedDevice = payload.deviceName?.trim() || guessBrowserDeviceName();
      const response = await api.completeSetup({
        ...payload,
        deviceName: trimmedDevice || null,
      });
      applyAuthenticatedSession(response, trimmedDevice);
      setServerInfo((prev) => (prev ? { ...prev, needsSetup: false } : prev));
      if (!serverInfo) {
        api
          .getServerInfo()
          .then((info) => setServerInfo(info))
          .catch(() => undefined);
      }
    },
    [api, applyAuthenticatedSession, serverInfo],
  );

  const signIn = useCallback(
    async (username: string, password: string, deviceName?: string) => {
      setSessionNotice(null);
      const trimmedDevice = deviceName?.trim() || guessBrowserDeviceName();
      const response = await api.login({
        username: username.trim(),
        password,
        deviceName: trimmedDevice || null,
      });

      applyAuthenticatedSession(response, trimmedDevice);

      if (!serverInfo) {
        api
          .getServerInfo()
          .then((info) => setServerInfo(info))
          .catch(() => undefined);
      }
    },
    [api, applyAuthenticatedSession, serverInfo],
  );

  const acceptInvitation = useCallback(
    async (inviteToken: string, payload: AcceptInvitationRequest) => {
      setSessionNotice(null);
      const trimmedDevice = payload.deviceName?.trim() || guessBrowserDeviceName();
      const response = await api.acceptInvitation(inviteToken, {
        ...payload,
        deviceName: trimmedDevice || null,
      });
      applyAuthenticatedSession(response, trimmedDevice);
      if (!serverInfo) {
        api
          .getServerInfo()
          .then((info) => setServerInfo(info))
          .catch(() => undefined);
      }
      return response;
    },
    [api, applyAuthenticatedSession, serverInfo],
  );

  const updateUserProfile = useCallback((nextUser: UserProfile) => {
    setSession((prev) => (prev ? { ...prev, user: nextUser } : prev));
  }, []);

  const signOut = useCallback(async () => {
    try {
      if (token) {
        await api.logout();
      }
    } catch {
      // Clear local session even if the server already revoked or is unreachable.
    } finally {
      writeStoredToken(null);
      setToken(null);
      setSession(null);
      setStatus("unauthenticated");
      setSessionNotice("You have signed out on this device.");
    }
  }, [api, token]);

  const clearNotice = useCallback(() => {
    setSessionNotice(null);
  }, []);

  const user = session?.user ?? null;
  const isAdmin = user?.role === "admin";
  const needsSetup = Boolean(serverInfo?.needsSetup);

  const value = useMemo<AuthContextValue>(
    () => ({
      status,
      session,
      user,
      isAdmin,
      needsSetup,
      serverInfo,
      connectionError,
      sessionNotice,
      api,
      completeSetup,
      signIn,
      acceptInvitation,
      updateUserProfile,
      signOut,
      clearNotice,
      retryCheck,
    }),
    [
      status,
      session,
      user,
      isAdmin,
      needsSetup,
      serverInfo,
      connectionError,
      sessionNotice,
      api,
      completeSetup,
      signIn,
      acceptInvitation,
      updateUserProfile,
      signOut,
      clearNotice,
      retryCheck,
    ],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext);
  if (!value) {
    throw new Error("useAuth must be used within AuthProvider");
  }
  return value;
}
