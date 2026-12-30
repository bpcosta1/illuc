import {
useCallback,
useEffect,
useRef,
useState,
type RefObject,
} from "react";
import { isApiError,type ApiClient } from "../../api/client";
import type { TripSnapshot } from "../../api/types";

export function useTripSnapshot(
  api: ApiClient,
  tripId: string,
  latestSnapshotRef: RefObject<TripSnapshot | null>,
  resolveInitialTab: (snapshot: TripSnapshot) => void,
) {
  const [snapshot, setSnapshot] = useState<TripSnapshot | null>(null);
  const etagRef = useRef<string | null>(null);

  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [mutating, setMutating] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);

  const flashStatus = useCallback((message: string) => {
    setStatusMessage(message);
    window.setTimeout(() => {
      setStatusMessage((prev) => (prev === message ? null : prev));
    }, 3200);
  }, []);

  const acceptSnapshot = useCallback(
    (next: TripSnapshot, etag?: string | null) => {
      if (
        latestSnapshotRef.current &&
        latestSnapshotRef.current.trip.revision > next.trip.revision
      ) {
        return latestSnapshotRef.current;
      }
      latestSnapshotRef.current = next;
      setSnapshot(next);
      etagRef.current = etag ?? `"rev-${next.trip.revision}"`;
      setConflictNotice(null);
      return next;
    },
    [latestSnapshotRef],
  );

  const fetchSnapshot = useCallback(
    async (options?: {
      force?: boolean;
      silent?: boolean;
    }): Promise<TripSnapshot | null> => {
      const force = options?.force ?? false;
      const silent = options?.silent ?? false;

      if (!silent) {
        setRefreshing(true);
      }
      setLoadError(null);
      setNotFound(false);

      try {
        const result = await api.getTripSnapshot(
          tripId,
          force ? null : etagRef.current,
        );
        if (result.notModified) return latestSnapshotRef.current;
        if (result.snapshot)
          return acceptSnapshot(result.snapshot, result.etag);
        return null;
      } catch (err) {
        if (isApiError(err) && err.kind === "not_found") {
          setNotFound(true);
        } else {
          setLoadError(
            isApiError(err)
              ? err.message
              : "Could not load this trip. Check your connection.",
          );
        }
        return null;
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [acceptSnapshot, api, latestSnapshotRef, tripId],
  );

  useEffect(() => {
    let cancelled = false;
    api
      .getTripSnapshot(tripId)
      .then((result) => {
        if (cancelled) return;
        if (result.snapshot) {
          acceptSnapshot(result.snapshot, result.etag);
          resolveInitialTab(result.snapshot);
          setLoadError(null);
          setNotFound(false);
        }
        setLoading(false);
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        if (isApiError(err) && err.kind === "not_found") {
          setNotFound(true);
        } else {
          setLoadError(
            isApiError(err)
              ? err.message
              : "Could not load this trip. Check your connection.",
          );
        }
        setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [acceptSnapshot, api, resolveInitialTab, tripId]);

  const applySnapshot = useCallback(
    (next: TripSnapshot) => {
      acceptSnapshot(next);
      setActionError(null);
    },
    [acceptSnapshot],
  );

  return {
    snapshot,
    loading,
    refreshing,
    mutating,
    setMutating,
    loadError,
    notFound,
    actionError,
    setActionError,
    conflictNotice,
    setConflictNotice,
    statusMessage,
    flashStatus,
    acceptSnapshot,
    fetchSnapshot,
    applySnapshot,
  };
}
