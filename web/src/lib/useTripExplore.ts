import { useEffect, useMemo, useState } from "react";
import type { IllucApiClient } from "../api/client";
import type { ExploreQuery, ExploreResponse } from "../api/explore";

interface ExploreLoadState {
  key: string;
  response?: ExploreResponse;
  error?: string;
  loading: boolean;
}

export function useTripExplore({
  active,
  api,
  online,
  query,
  revision,
  tripId,
}: {
  active: boolean;
  api: IllucApiClient;
  online: boolean;
  query: ExploreQuery;
  revision: number;
  tripId: string;
}) {
  const queryKey = useMemo(
    () => JSON.stringify([tripId, revision, query.date, query.afterStopId, query.beforeStopId, query.rainy, online]),
    [
      tripId,
      revision,
      query.afterStopId,
      query.beforeStopId,
      query.date,
      query.rainy,
      online,
    ],
  );
  const [state, setState] = useState<ExploreLoadState | null>(null);

  useEffect(() => {
    if (!active || !online) return;

    const controller = new AbortController();
    void api
      .getTripExplore(tripId, query, controller.signal)
      .then((response) => {
        if (!controller.signal.aborted) {
          setState({ key: queryKey, response, loading: false });
        }
      })
      .catch((error: unknown) => {
        if (controller.signal.aborted) return;
        setState({
          key: queryKey,
          error:
            error instanceof Error
              ? error.message
              : "Explore suggestions are unavailable right now.",
          loading: false,
        });
      });

    return () => controller.abort();
  }, [active, api, online, query, queryKey, tripId]);

  const current = active && online && state?.key === queryKey ? state : null;
  return {
    response: current?.response,
    error: active && !online
      ? "You are offline. Your unplanned Saved places are still available."
      : current?.error,
    loading: active && online && (!current || current.loading),
  };
}
