import type { ExploreDismissal, ExploreResponse } from "../../../api/explore";
import { jsonResponse, type MockTripRequest } from "./mockTripData";

export function handleExploreRoutes({
  state,
  url,
  method,
  body,
}: MockTripRequest): Response | undefined {
  const dismissalMatch = /^\/api\/v1\/trips\/([^/]+)\/explore\/dismissal$/.exec(url.pathname);
  if (dismissalMatch && method === "PUT") {
    const tripId = dismissalMatch[1]!;
    if (!state.trips.has(tripId)) {
      return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
    }
    const request = body as unknown as ExploreDismissal;
    state.exploreDismissals ??= new Map();
    state.exploreDismissals.set(`${tripId}:${state.currentUser.id}:${request.key}`, request.dismissed);
    return new Response(null, { status: 204 });
  }

  const exploreMatch = /^\/api\/v1\/trips\/([^/]+)\/explore$/.exec(url.pathname);
  if (!exploreMatch || method !== "GET") return undefined;
  const tripId = exploreMatch[1]!;
  const entry = state.trips.get(tripId);
  if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
  if (state.exploreFailure) {
    return jsonResponse(
      { code: state.exploreFailure.code, message: state.exploreFailure.message },
      state.exploreFailure.status,
    );
  }

  const configured = state.exploreResponse;
  const response = typeof configured === "function"
    ? configured(tripId, entry, url.searchParams)
    : configured ?? { results: [], partial: false };
  state.exploreDismissals ??= new Map();
  const withPersonalDismissals: ExploreResponse = {
    ...response,
    results: response.results.map((item) => ({
      ...item,
      dismissed: state.exploreDismissals?.get(`${tripId}:${state.currentUser.id}:${item.key}`) ?? item.dismissed,
    })),
  };
  return jsonResponse(withPersonalDismissals);
}
