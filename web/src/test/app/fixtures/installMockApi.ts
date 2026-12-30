import { vi } from "vitest";
import type { UserProfile } from "../../../api/types";
import { handleAccountRoutes } from "./accountRoutes";
import { handleBookingsRoutes } from "./bookingsRoutes";
import { handleExploreRoutes } from "./exploreRoutes";
import { handleItineraryRoutes } from "./itineraryRoutes";
import {
  jsonResponse,
  type MockBackendState,
  type MockTripRequest,
} from "./mockTripData";
import { handlePublicRoutes } from "./publicRoutes";
import { handleSavedPlacesRoutes } from "./savedPlacesRoutes";
import { handleTripDetailRoutes } from "./tripDetailRoutes";
import { handleTripListRoutes } from "./tripListRoutes";
import { handleTripSharingRoutes } from "./tripSharingRoutes";

export function installMockApi(initial?: Partial<MockBackendState>) {
  // Exercise the map workspace without loading external tiles.
  window.localStorage.setItem("illuc.plan.mapOpen", "true");
  let idSeq = 1;
  const nextSequence = () => idSeq++;
  const nextUuid = () => {
    const n = String(nextSequence()).padStart(12, "0");
    return `00000000-0000-4000-8000-${n}`;
  };

  const defaultUser: UserProfile = {
    id: "00000000-0000-4000-8000-aaaaaaaaaaaa",
    username: "admin",
    displayName: "Admin",
    role: "admin",
    status: "active",
    createdAt: "2026-10-01T12:00:00Z",
  };

  const state: MockBackendState = {
    needsSetup: false,
    setupToken: "setup-token-1234",
    username: "admin",
    password: "household-secret",
    currentUser: defaultUser,
    validToken: "tok-live-1",
    networkDown: false,
    trips: new Map(),
    adminUsers: [
      {
        ...defaultUser,
        updatedAt: "2026-10-01T12:00:00Z",
        activeSessionCount: 1,
      },
      {
        id: "00000000-0000-4000-8000-bbbbbbbbbbbb",
        username: "joao",
        displayName: "Joao",
        role: "user",
        status: "active",
        createdAt: "2026-10-01T12:00:00Z",
        updatedAt: "2026-10-01T12:00:00Z",
        activeSessionCount: 0,
      },
    ],
    invitations: [],
    ...initial,
  };

  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockImplementation(async (input, init) => {
      if (state.networkDown) {
        throw new TypeError("Failed to fetch");
      }

      const rawUrl = typeof input === "string" ? input : input.toString();
      const url = new URL(rawUrl, "http://localhost");
      const method = (init?.method ?? "GET").toUpperCase();
      const headers = new Headers(init?.headers);
      const bodyText = typeof init?.body === "string" ? init.body : null;
      const body = bodyText
        ? (JSON.parse(bodyText) as Record<string, unknown>)
        : null;

      const request: MockTripRequest = {
        state,
        defaultUser,
        nextSequence,
        nextUuid,
        url,
        method,
        headers,
        body,
      };
      const publicResponse = handlePublicRoutes(request);
      if (publicResponse) return publicResponse;

      // All remaining endpoints require bearer auth
      const authHeader = headers.get("Authorization");
      if (authHeader !== `Bearer ${state.validToken}`) {
        return jsonResponse(
          { code: "unauthorized", message: "Unauthorized." },
          401,
        );
      }

      return (
        handleAccountRoutes(request) ??
        handleTripListRoutes(request) ??
        handleTripSharingRoutes(request) ??
        handleExploreRoutes(request) ??
        handleTripDetailRoutes(request) ??
        handleItineraryRoutes(request) ??
        handleSavedPlacesRoutes(request) ??
        handleBookingsRoutes(request) ??
        jsonResponse(
          { code: "not_found", message: `Unhandled ${method} ${url.pathname}` },
          404,
        )
      );
    });

  return { state, fetchMock };
}
