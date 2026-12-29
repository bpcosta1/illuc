import { useCallback, useState } from "react";
import { isApiError, type ApiClient } from "../../api/client";
import type { TripSnapshot } from "../../api/types";
import { copyTextToClipboard } from "../../lib/clipboard";

interface BookingFeedbackOptions {
  api: ApiClient | null;
  tripId: string | null;
  online: boolean;
  onReloadLatest?: () => Promise<TripSnapshot | null>;
  onSnapshot?: (snapshot: TripSnapshot) => void;
  fetchTickets: () => Promise<void>;
}

export function useBookingFeedback({
  api, tripId, online, onReloadLatest, onSnapshot, fetchTickets,
}: BookingFeedbackOptions) {
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const [reloading, setReloading] = useState(false);

  const flashStatus = useCallback((message: string) => {
    setStatusMessage(message);
    window.setTimeout(() => {
      setStatusMessage((prev) => (prev === message ? null : prev));
    }, 3200);
  }, []);

  const handleCopy = async (id: string, value: string) => {
    const ok = await copyTextToClipboard(value);
    if (!ok) return;
    setCopiedId(id);
    window.setTimeout(() => {
      setCopiedId((prev) => (prev === id ? null : prev));
    }, 1800);
  };

  const handleReloadLatest = useCallback(async (): Promise<TripSnapshot | null> => {
    if (!api || !tripId || !online) return null;
    setReloading(true);
    setActionError(null);
    try {
      const latest = onReloadLatest
        ? await onReloadLatest()
        : (await api.getTripSnapshot(tripId)).snapshot;
      if (latest) {
        onSnapshot?.(latest);
        setConflictNotice(null);
        await fetchTickets();
      }
      return latest;
    } catch (err) {
      setActionError(isApiError(err) ? err.message : "Could not reload the latest trip data.");
      return null;
    } finally {
      setReloading(false);
    }
  }, [api, tripId, online, onReloadLatest, onSnapshot, fetchTickets]);

  return {
    copiedId, handleCopy, statusMessage, flashStatus, actionError, setActionError,
    conflictNotice, setConflictNotice, reloading, handleReloadLatest,
  };
}
