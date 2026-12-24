import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { App } from "./App";
import type { Trip, UpdateStatus } from "./api/types";
import { UPDATE_COMMAND } from "./lib/updates";

type UpdateResponseConfig =
  | { kind: "json"; status?: number; body: UpdateStatus }
  | { kind: "error"; status: number; body?: unknown }
  | { kind: "network_error" };

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function installUpdatesMockApi(options: {
  updateResponse: UpdateResponseConfig;
  trips?: Trip[];
  userRole?: "admin" | "user";
}) {
  const validToken = "tok-updates-1";
  const trips = options.trips ?? [];
  const userRole = options.userRole ?? "admin";
  let updatesCalls = 0;

  const fetchMock = vi.spyOn(globalThis, "fetch").mockImplementation(async (input, init) => {
    const rawUrl = typeof input === "string" ? input : input.toString();
    const url = new URL(rawUrl, "http://localhost");
    const method = (init?.method ?? "GET").toUpperCase();
    const headers = new Headers(init?.headers);

    if (url.pathname === "/api/v1/info" && method === "GET") {
      return jsonResponse({
        name: "Illuc",
        version: "1.2.0",
        apiVersions: ["v1"],
        authMode: "accounts",
        singleHousehold: false,
        needsSetup: false,
        registrationMode: "invite_only",
      });
    }

    const authHeader = headers.get("Authorization");
    if (authHeader !== `Bearer ${validToken}`) {
      return jsonResponse({ code: "unauthorized", message: "Unauthorized." }, 401);
    }

    if (url.pathname === "/api/v1/auth/session" && method === "GET") {
      return jsonResponse({
        sessionId: "sess-1",
        deviceName: "Test Browser",
        createdAt: "2026-10-01T12:00:00Z",
        lastUsedAt: "2026-10-01T12:05:00Z",
        expiresAt: "2026-11-01T12:00:00Z",
        current: true,
        user: {
          id: "00000000-0000-4000-8000-aaaaaaaaaaaa",
          username: userRole === "admin" ? "admin" : "traveler",
          displayName: userRole === "admin" ? "Admin" : "Traveler",
          role: userRole,
          status: "active",
          createdAt: "2026-10-01T12:00:00Z",
        },
      });
    }

    if (url.pathname === "/api/v1/updates" && method === "GET") {
      updatesCalls += 1;
      if (options.updateResponse.kind === "network_error") {
        throw new TypeError("Failed to fetch");
      }
      if (options.updateResponse.kind === "error") {
        return jsonResponse(
          options.updateResponse.body ?? { code: "server_error", message: "Server error" },
          options.updateResponse.status,
        );
      }
      return jsonResponse(options.updateResponse.body, options.updateResponse.status ?? 200);
    }

    if (url.pathname === "/api/v1/trips" && method === "GET") {
      return jsonResponse({
        trips: trips.map((trip) => ({ ...trip, stopCount: 0 })),
      });
    }

    const tripMatch = /^\/api\/v1\/trips\/([^/]+)$/.exec(url.pathname);
    if (tripMatch && method === "GET") {
      const trip = trips.find((t) => t.id === tripMatch[1]);
      if (!trip) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      return jsonResponse({
        trip,
        days: [],
        snapshotVersion: 1,
        generatedAt: "2026-10-01T12:00:00Z",
      });
    }

    return jsonResponse({ code: "not_found", message: `Unhandled ${method} ${url.pathname}` }, 404);
  });

  return {
    validToken,
    fetchMock,
    getUpdatesCalls: () => updatesCalls,
  };
}

describe("Software updates notice integration", () => {
  it("does not request or render update notices while unauthenticated", async () => {
    const { getUpdatesCalls } = installUpdatesMockApi({
      updateResponse: {
        kind: "json",
        body: {
          installedVersion: "1.2.0",
          latestVersion: "1.3.0",
          status: "available",
          channel: "latest",
          pinned: false,
        },
      },
    });

    render(<App />);
    await screen.findByRole("heading", { name: /Sign in to Illuc/i });
    expect(getUpdatesCalls()).toBe(0);
    expect(screen.queryByRole("heading", { name: /Software updates/i })).not.toBeInTheDocument();
  });

  it("shows update notice on authenticated Trips page, supports copying, and does not interrupt trip planning", async () => {
    const user = userEvent.setup();
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText },
    });

    const trip: Trip = {
      id: "11111111-1111-4111-8111-111111111111",
      title: "Lisbon Autumn",
      description: "Coastal trams and pastel de nata",
      startDate: "2026-10-10",
      endDate: "2026-10-12",
      homeTimeZone: "Europe/Lisbon",
      revision: 1,
      createdAt: "2026-10-01T10:00:00Z",
      updatedAt: "2026-10-01T10:00:00Z",
      role: "owner",
      memberCount: 1,
    };

    const { validToken, getUpdatesCalls } = installUpdatesMockApi({
      trips: [trip],
      updateResponse: {
        kind: "json",
        body: {
          installedVersion: "1.2.0",
          latestVersion: "1.3.0",
          status: "available",
          channel: "latest",
          pinned: false,
          releaseUrl: "https://github.com/example/illuc/releases/tag/v1.3.0",
        },
      },
    });

    window.localStorage.setItem("illuc.sessionToken", validToken);
    render(<App />);

    await screen.findByRole("heading", { name: "Software updates" });
    expect(screen.getByText("Installed version: v1.2.0")).toBeInTheDocument();
    expect(screen.getByText("Update available")).toBeInTheDocument();
    expect(screen.getByText("Illuc v1.3.0")).toBeInTheDocument();
    expect(screen.getByText("A new stable release is available.")).toBeInTheDocument();
    expect(screen.getByText("To update your self-hosted instance, run:")).toBeInTheDocument();
    expect(screen.getByText(UPDATE_COMMAND)).toBeInTheDocument();

    // Copy command
    await user.click(screen.getByRole("button", { name: /Copy update command/i }));
    expect(writeText).toHaveBeenCalledWith(UPDATE_COMMAND);

    // Open trip -> update notice must not appear while planning itinerary
    await user.click(screen.getByRole("button", { name: /Lisbon Autumn/i }));
    await screen.findByRole("heading", { name: "Lisbon Autumn" });
    expect(screen.queryByRole("heading", { name: "Software updates" })).not.toBeInTheDocument();

    // Return to Trips -> shows cached update notice immediately without refetching inside throttle window
    await user.click(screen.getByRole("button", { name: /Back to trips/i }));
    await screen.findByRole("heading", { name: "Software updates" });
    expect(getUpdatesCalls()).toBe(1);
  });

  it("shows pinned instructions on Trips page when deployment is pinned", async () => {
    const { validToken } = installUpdatesMockApi({
      updateResponse: {
        kind: "json",
        body: {
          installedVersion: "1.2.0",
          latestVersion: "1.3.0",
          status: "available",
          channel: "v1.2.0@sha256:abcdef",
          pinned: true,
        },
      },
    });

    window.localStorage.setItem("illuc.sessionToken", validToken);
    render(<App />);

    await screen.findByRole("heading", { name: "Software updates" });
    expect(screen.getByText(/pinned image tag or digest/i)).toBeInTheDocument();
    expect(screen.getByText(UPDATE_COMMAND)).toBeInTheDocument();
  });

  it.each(["current", "disabled", "unavailable", "checking"] as const)(
    "hides notice without alarms when status is %s",
    async (status) => {
      const { validToken, getUpdatesCalls } = installUpdatesMockApi({
        updateResponse: {
          kind: "json",
          body: {
            installedVersion: "1.2.0",
            latestVersion: status === "current" ? "1.2.0" : undefined,
            status,
            channel: "latest",
            pinned: false,
          },
        },
      });

      window.localStorage.setItem("illuc.sessionToken", validToken);
      render(<App />);

      await screen.findByRole("heading", { name: /Where to next\?/i });
      await waitFor(() => expect(getUpdatesCalls()).toBe(1));
      expect(screen.queryByRole("heading", { name: "Software updates" })).not.toBeInTheDocument();
      expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    },
  );

  it.each([
    { label: "500 error", updateResponse: { kind: "error" as const, status: 500 } },
    { label: "404 endpoint missing", updateResponse: { kind: "error" as const, status: 404 } },
    { label: "network error", updateResponse: { kind: "network_error" as const } },
  ])("shows no false alarm or error banner on $label", async ({ updateResponse }) => {
    const { validToken, getUpdatesCalls } = installUpdatesMockApi({ updateResponse });

    window.localStorage.setItem("illuc.sessionToken", validToken);
    render(<App />);

    await screen.findByRole("heading", { name: /Where to next\?/i });
    await waitFor(() => expect(getUpdatesCalls()).toBe(1));
    expect(screen.queryByRole("heading", { name: "Software updates" })).not.toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("hides software update notice for non-admin users", async () => {
    const { validToken } = installUpdatesMockApi({
      userRole: "user",
      updateResponse: {
        kind: "json",
        body: {
          installedVersion: "1.2.0",
          latestVersion: "1.3.0",
          status: "available",
          channel: "latest",
          pinned: false,
        },
      },
    });

    window.localStorage.setItem("illuc.sessionToken", validToken);
    render(<App />);

    await screen.findByRole("heading", { name: /Where to next\?/i });
    expect(screen.queryByRole("heading", { name: "Software updates" })).not.toBeInTheDocument();
  });
});
