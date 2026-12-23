import { useCallback, useEffect, useRef, useState } from "react";
import type { IllucApiClient } from "../api/client";
import type { UpdateStatus } from "../api/types";
import { isValidUpdateStatusPayload } from "./updates";

export const UPDATE_POLL_INTERVAL_MS = 15 * 60 * 1000;
export const UPDATE_CHECKING_RETRY_MS = 15 * 1000;
export const UPDATE_MIN_REFRESH_GAP_MS = 60 * 1000;
const MAX_CHECKING_RETRIES = 3;

interface CachedUpdateState {
  status: UpdateStatus | null;
  lastAttemptAt: number;
  inFlight: boolean;
  checkingRetries: number;
}

// Scoped to the active API client instance so navigation between Trips and Trip detail
// preserves state and throttling without leaking across sessions or tests.
const cacheByClient = new WeakMap<IllucApiClient, CachedUpdateState>();

function getOrCreateCache(api: IllucApiClient): CachedUpdateState {
  let entry = cacheByClient.get(api);
  if (!entry) {
    entry = {
      status: null,
      lastAttemptAt: 0,
      inFlight: false,
      checkingRetries: 0,
    };
    cacheByClient.set(api, entry);
  }
  return entry;
}

export interface UseUpdateStatusOptions {
  api: IllucApiClient;
  online: boolean;
  pollIntervalMs?: number;
  checkingRetryMs?: number;
  minRefreshGapMs?: number;
}

export function useUpdateStatus({
  api,
  online,
  pollIntervalMs = UPDATE_POLL_INTERVAL_MS,
  checkingRetryMs = UPDATE_CHECKING_RETRY_MS,
  minRefreshGapMs = UPDATE_MIN_REFRESH_GAP_MS,
}: UseUpdateStatusOptions): UpdateStatus | null {
  const [updateStatus, setUpdateStatus] = useState<UpdateStatus | null>(
    () => getOrCreateCache(api).status,
  );
  const mountedRef = useRef(true);
  const timerRef = useRef<number | null>(null);
  const wasOfflineRef = useRef(!online);

  const clearScheduledTimer = useCallback(() => {
    if (timerRef.current !== null) {
      window.clearTimeout(timerRef.current);
      timerRef.current = null;
    }
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      clearScheduledTimer();
    };
  }, [clearScheduledTimer]);

  useEffect(() => {
    if (!online) {
      wasOfflineRef.current = true;
      clearScheduledTimer();
      return;
    }

    const entry = getOrCreateCache(api);
    let cancelled = false;

    const scheduleNext = () => {
      clearScheduledTimer();
      if (cancelled || !mountedRef.current) return;
      if (typeof document !== "undefined" && document.visibilityState === "hidden") {
        return;
      }

      const delay =
        entry.status?.status === "checking" && entry.checkingRetries <= MAX_CHECKING_RETRIES
          ? checkingRetryMs
          : pollIntervalMs;

      timerRef.current = window.setTimeout(() => {
        timerRef.current = null;
        void runCheck({ force: true });
      }, delay);
    };

    const runCheck = async (options: { force?: boolean } = {}) => {
      if (cancelled || !mountedRef.current) return;
      if (typeof document !== "undefined" && document.visibilityState === "hidden") {
        return;
      }

      const now = Date.now();
      if (entry.inFlight) return;

      const elapsed = now - entry.lastAttemptAt;
      if (!options.force && entry.lastAttemptAt > 0 && elapsed < minRefreshGapMs) {
        if (!cancelled && mountedRef.current) {
          setUpdateStatus(entry.status);
          scheduleNext();
        }
        return;
      }

      entry.inFlight = true;
      entry.lastAttemptAt = now;

      try {
        const result = await api.getUpdateStatus();
        if (isValidUpdateStatusPayload(result)) {
          entry.status = result;
          entry.checkingRetries =
            result.status === "checking" ? entry.checkingRetries + 1 : 0;
        } else {
          entry.status = null;
          entry.checkingRetries = 0;
        }
      } catch {
        // Never surface update check errors or stale alerts to planning flows.
        entry.status = null;
        entry.checkingRetries = 0;
      } finally {
        entry.inFlight = false;
      }

      if (!cancelled && mountedRef.current) {
        setUpdateStatus(entry.status);
        scheduleNext();
      }
    };

    const reconnected = wasOfflineRef.current;
    wasOfflineRef.current = false;
    void runCheck({ force: reconnected && entry.lastAttemptAt === 0 });

    const handleReturn = () => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") {
        clearScheduledTimer();
        return;
      }
      void runCheck();
    };

    const handleVisibilityChange = () => {
      if (document.visibilityState === "hidden") {
        clearScheduledTimer();
      } else {
        handleReturn();
      }
    };

    document.addEventListener("visibilitychange", handleVisibilityChange);
    window.addEventListener("focus", handleReturn);

    return () => {
      cancelled = true;
      clearScheduledTimer();
      document.removeEventListener("visibilitychange", handleVisibilityChange);
      window.removeEventListener("focus", handleReturn);
    };
  }, [api, online, pollIntervalMs, checkingRetryMs, minRefreshGapMs, clearScheduledTimer]);

  return online ? updateStatus : null;
}
