import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { App } from "../App";
import type { AdminUserInfo, InvitationInfo, SessionInfo, UserProfile } from "../api/types";

interface SettingsFixtureOptions {
  role?: "admin" | "user";
  sessions?: SessionInfo[];
}

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function installSettingsApi(options: SettingsFixtureOptions = {}) {
  const role = options.role ?? "admin";
  let currentUser: UserProfile = {
    id: "00000000-0000-4000-8000-000000000001",
    username: role === "admin" ? "mia" : "joao",
    displayName: role === "admin" ? "Mia Costa" : "Joao Silva",
    role,
    status: "active",
    createdAt: "2026-10-01T12:00:00Z",
  };

  let sessions: SessionInfo[] = options.sessions ?? [
    {
      sessionId: "sess-desktop",
      deviceName: "Chrome on macOS",
      createdAt: "2026-10-01T12:00:00Z",
      lastUsedAt: "2026-10-02T10:00:00Z",
      expiresAt: "2026-11-01T12:00:00Z",
      current: true,
    },
    {
      sessionId: "sess-phone",
      deviceName: "Pixel 9",
      createdAt: "2026-10-01T14:00:00Z",
      lastUsedAt: "2026-10-02T08:00:00Z",
      expiresAt: "2026-10-30T12:00:00Z",
      current: false,
    },
  ];

  const adminUsers: AdminUserInfo[] = [
    {
      ...currentUser,
      updatedAt: "2026-10-01T12:00:00Z",
      activeSessionCount: sessions.length,
    },
    {
      id: "00000000-0000-4000-8000-000000000002",
      username: "ana",
      displayName: "Ana Lopes",
      role: "user",
      status: "active",
      createdAt: "2026-10-01T12:00:00Z",
      updatedAt: "2026-10-01T12:00:00Z",
      activeSessionCount: 1,
    },
  ];

  let invitations: InvitationInfo[] = [];

  vi.spyOn(globalThis, "fetch").mockImplementation(async (input, init) => {
    const rawUrl = typeof input === "string" ? input : input.toString();
    const url = new URL(rawUrl, "http://localhost");
    const method = (init?.method ?? "GET").toUpperCase();
    const bodyText = typeof init?.body === "string" ? init.body : null;
    const body = bodyText ? (JSON.parse(bodyText) as Record<string, unknown>) : null;

    if (url.pathname === "/api/v1/info" && method === "GET") {
      return jsonResponse({
        name: "Illuc",
        version: "0.2.0",
        apiVersions: ["v1"],
        authMode: "accounts",
        singleHousehold: false,
        needsSetup: false,
        registrationMode: "invite_only",
      });
    }

    if (url.pathname === "/api/v1/auth/session" && method === "GET") {
      return jsonResponse({
        ...sessions[0]!,
        user: currentUser,
      });
    }

    if (url.pathname === "/api/v1/account" && method === "PATCH") {
      currentUser = {
        ...currentUser,
        displayName: String(body?.displayName ?? currentUser.displayName),
      };
      return jsonResponse(currentUser);
    }

    if (url.pathname === "/api/v1/account/password" && method === "POST") {
      if (body?.currentPassword !== "old-password") {
        return jsonResponse({ code: "unauthorized", message: "Wrong password." }, 401);
      }
      sessions = sessions.filter((item) => item.current);
      return new Response(null, { status: 204 });
    }

    if (url.pathname === "/api/v1/auth/sessions" && method === "GET") {
      return jsonResponse({ sessions });
    }

    const revokeSessionMatch = /^\/api\/v1\/auth\/sessions\/([^/]+)$/.exec(url.pathname);
    if (revokeSessionMatch && method === "DELETE") {
      sessions = sessions.filter((item) => item.sessionId !== revokeSessionMatch[1]);
      return new Response(null, { status: 204 });
    }

    if (url.pathname === "/api/v1/maps/config" && method === "GET") {
      return jsonResponse({
        style: { mode: "openfreemap", url: "https://tiles.openfreemap.org/styles/liberty", attribution: [] },
        capabilities: {
          geocoding: false,
          autocomplete: false,
          reverseGeocoding: false,
          places: false,
          placeDetails: false,
          routing: false,
          optimizationPreview: false,
          manualPins: true,
          savedPlaces: true,
          savedRoutes: true,
        },
      });
    }

    if (url.pathname === "/api/v1/admin/users" && method === "GET") {
      return jsonResponse({ users: adminUsers });
    }

    if (url.pathname === "/api/v1/admin/invitations" && method === "GET") {
      return jsonResponse({ invitations });
    }

    if (url.pathname === "/api/v1/admin/invitations" && method === "POST") {
      const inv: InvitationInfo = {
        id: "inv-1",
        status: "pending",
        createdBy: {
          id: currentUser.id,
          username: currentUser.username,
          displayName: currentUser.displayName,
        },
        trip: null,
        tripRole: null,
        note: (body?.note as string | null) ?? null,
        expiresAt: "2026-11-01T12:00:00Z",
        createdAt: "2026-10-01T12:00:00Z",
      };
      invitations = [inv, ...invitations];
      return jsonResponse({ invitation: inv, token: "tok-inv-1", invitePath: "/invite/tok-inv-1" }, 201);
    }

    if (url.pathname === "/api/v1/trips" && method === "GET") {
      return jsonResponse({ trips: [] });
    }

    return jsonResponse({ code: "not_found", message: `Unhandled ${method} ${url.pathname}` }, 404);
  });
}

describe("SettingsView revamp", () => {
  it("supports inline profile updates, collapsible password change, and live device summaries", { timeout: 15_000 }, async () => {
    const user = userEvent.setup();
    installSettingsApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", "/settings");

    render(<App />);

    const accountPanel = await screen.findByRole("tabpanel", { name: "Account" });
    expect(within(accountPanel).getByRole("heading", { name: "Mia Costa" })).toBeVisible();
    expect(within(accountPanel).getByText("@mia · Administrator")).toBeVisible();

    // Update display name inline
    const displayNameInput = within(accountPanel).getByLabelText("Display name");
    await user.clear(displayNameInput);
    await user.type(displayNameInput, "Mia Alves");
    await user.click(within(accountPanel).getByRole("button", { name: "Save profile" }));
    await within(accountPanel).findByText("Profile updated.");
    expect(within(accountPanel).getByRole("heading", { name: "Mia Alves" })).toBeVisible();

    // Password disclosure starts collapsed and opens on demand
    expect(within(accountPanel).queryByLabelText("Current password")).not.toBeInTheDocument();
    const passwordToggle = within(accountPanel).getByRole("button", { name: /Password/i });
    expect(passwordToggle).toHaveAttribute("aria-expanded", "false");
    await user.click(passwordToggle);
    expect(passwordToggle).toHaveAttribute("aria-expanded", "true");
    expect(
      within(accountPanel).getByText("Changing your password signs you out on all other devices."),
    ).toBeVisible();

    await user.type(within(accountPanel).getByLabelText("Current password"), "old-password");
    await user.type(within(accountPanel).getByLabelText("New password"), "new-strong-pass");
    await user.type(within(accountPanel).getByLabelText("Confirm new password"), "new-strong-pass");
    await user.click(within(accountPanel).getByRole("button", { name: "Update password" }));
    await within(accountPanel).findByText(/Password changed\./i);

    // Clicking the Devices row navigates to Devices and shows the single remaining session
    await user.click(within(accountPanel).getByRole("button", { name: /^Devices/i }));
    const devicesPanel = await screen.findByRole("tabpanel", { name: "Devices" });
    await within(devicesPanel).findByText("1 active session");
    expect(within(devicesPanel).getByText("Chrome on macOS")).toBeVisible();
    expect(within(devicesPanel).getByText("This device")).toBeVisible();
  });

  it("confirms revoking another device inline and updates Account summary", async () => {
    const user = userEvent.setup();
    installSettingsApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", "/settings");

    render(<App />);

    await user.click(await screen.findByRole("tab", { name: "Devices" }));
    const devicesPanel = screen.getByRole("tabpanel", { name: "Devices" });
    await within(devicesPanel).findByText("2 active sessions");
    expect(within(devicesPanel).getByText("Pixel 9")).toBeVisible();

    // First click reveals inline confirmation rather than revoking immediately
    await user.click(within(devicesPanel).getByRole("button", { name: "Revoke session for Pixel 9" }));
    expect(within(devicesPanel).getByText("Sign out this device?")).toBeVisible();

    // Cancel backs out cleanly
    await user.click(within(devicesPanel).getByRole("button", { name: "Cancel" }));
    expect(within(devicesPanel).queryByText("Sign out this device?")).not.toBeInTheDocument();

    // Confirm revokes the session
    await user.click(within(devicesPanel).getByRole("button", { name: "Revoke session for Pixel 9" }));
    await user.click(within(devicesPanel).getByRole("button", { name: "Confirm" }));
    await within(devicesPanel).findByText("Signed out Pixel 9.");
    expect(within(devicesPanel).queryByText("Pixel 9")).not.toBeInTheDocument();
    expect(within(devicesPanel).getByText("1 active session")).toBeVisible();

    // Returning to Account reflects the updated single session
    await user.click(screen.getByRole("tab", { name: "Account" }));
    const accountPanel = screen.getByRole("tabpanel", { name: "Account" });
    expect(within(accountPanel).getByText("Only this browser is signed in.")).toBeVisible();
  });

  it("navigates from At a glance visual summary tiles and keeps them in sync with Appearance", async () => {
    const user = userEvent.setup();
    installSettingsApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", "/settings");

    render(<App />);

    const accountPanel = await screen.findByRole("tabpanel", { name: "Account" });
    await user.click(within(accountPanel).getByRole("button", { name: /Appearance/i }));

    const appearancePanel = screen.getByRole("tabpanel", { name: "Appearance" });
    await user.click(within(appearancePanel).getByRole("button", { name: "Dark" }));
    expect(within(appearancePanel).queryByRole("region", { name: "Map appearance" })).toBeNull();
    await user.click(screen.getByRole("tab", { name: "Account" }));
    await user.click(within(accountPanel).getByRole("button", { name: /Maps & directions/ }));
    expect(screen.getByRole("tab", { name: "Maps & directions" })).toHaveFocus();
    const maps = within(screen.getByRole("tabpanel", { name: "Maps & directions" }));
    await user.click(maps.getByRole("button", { name: /^Base map/ }));
    await user.click(maps.getByRole("button", { name: "Coast" }));
    await user.click(maps.getByRole("button", { name: /^Place icons/ }));
    await user.click(maps.getByRole("button", { name: "Ink" }));

    // Return to Account and confirm the visual summary reflects the new preferences
    await user.click(screen.getByRole("tab", { name: "Account" }));
    const refreshedAccount = screen.getByRole("tabpanel", { name: "Account" });
    expect(within(refreshedAccount).getByText("Dark theme")).toBeVisible();
    expect(within(refreshedAccount).getByText("Coast map · Ink icons")).toBeVisible();

    // Jump straight to Instance from the Instance summary tile
    await user.click(within(refreshedAccount).getByRole("button", { name: /Instance/i }));
    const instancePanel = await screen.findByRole("tabpanel", { name: "Instance" });
    await within(instancePanel).findByText("2 accounts");
  });

  it("renders server identity overview for non-admin members without admin forms", async () => {
    const user = userEvent.setup();
    installSettingsApi({ role: "user" });
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", "/settings");

    render(<App />);

    await user.click(await screen.findByRole("tab", { name: "Instance" }));
    const instancePanel = screen.getByRole("tabpanel", { name: "Instance" });
    expect(within(instancePanel).getByRole("heading", { name: "Illuc" })).toBeVisible();
    expect(within(instancePanel).getByText("Member")).toBeVisible();
    expect(within(instancePanel).getByText("Invite only")).toBeVisible();
    expect(within(instancePanel).queryByText(/Provision user account/i)).not.toBeInTheDocument();
  });

  it("lets the user choose their preferred directions provider in Maps & directions and persists it", async () => {
    const user = userEvent.setup();
    window.localStorage.removeItem("illuc.directionsProvider");
    installSettingsApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", "/settings");

    const view = render(<App />);

    await user.click(await screen.findByRole("tab", { name: "Maps & directions" }));
    const mapsPanel = screen.getByRole("tabpanel", { name: "Maps & directions" });

    // Defaults to Google Maps
    expect(within(mapsPanel).getByRole("button", { name: /^Google Maps/i })).toHaveAttribute(
      "aria-pressed",
      "true",
    );

    // Selecting Apple Maps persists to localStorage
    await user.click(within(mapsPanel).getByRole("button", { name: /^Apple Maps/i }));
    expect(within(mapsPanel).getByRole("button", { name: /^Apple Maps/i })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    expect(window.localStorage.getItem("illuc.directionsProvider")).toBe("apple");

    // Survives remount
    view.unmount();
    render(<App />);
    await user.click(await screen.findByRole("tab", { name: "Maps & directions" }));
    const reloadedMaps = screen.getByRole("tabpanel", { name: "Maps & directions" });
    expect(within(reloadedMaps).getByRole("button", { name: /^Apple Maps/i })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
  });

  it("supports keyboard navigation across the settings sidebar tabs", async () => {
    const user = userEvent.setup();
    installSettingsApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", "/settings");

    render(<App />);

    const accountTab = await screen.findByRole("tab", { name: "Account" });
    accountTab.focus();
    await user.keyboard("{ArrowDown}");
    await waitFor(() => {
      expect(screen.getByRole("tab", { name: "Devices" })).toHaveAttribute("aria-selected", "true");
    });
    await user.keyboard("{End}");
    expect(screen.getByRole("tab", { name: "Instance" })).toHaveAttribute("aria-selected", "true");
    await user.keyboard("{Home}");
    expect(screen.getByRole("tab", { name: "Account" })).toHaveAttribute("aria-selected", "true");
  });

  it("lets the user choose temperature units in Appearance with locale auto-detection and persists it", async () => {
    const user = userEvent.setup();
    vi.spyOn(navigator, "language", "get").mockReturnValue("en-US");
    window.localStorage.removeItem("illuc.temperatureUnit");
    installSettingsApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", "/settings");

    const view = render(<App />);

    await user.click(await screen.findByRole("tab", { name: "Appearance" }));
    const unitsSection = screen.getByRole("region", { name: "Temperature units" });

    expect(within(unitsSection).getByText("Auto (°F)")).toBeVisible();
    expect(within(unitsSection).getByRole("button", { name: "Auto" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );

    await user.click(within(unitsSection).getByRole("button", { name: "Celsius (°C)" }));
    expect(within(unitsSection).getByRole("button", { name: "Celsius (°C)" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    expect(window.localStorage.getItem("illuc.temperatureUnit")).toBe("celsius");

    view.unmount();
    render(<App />);
    await user.click(await screen.findByRole("tab", { name: "Appearance" }));
    const reloadedUnits = screen.getByRole("region", { name: "Temperature units" });
    expect(within(reloadedUnits).getByRole("button", { name: "Celsius (°C)" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
  });
});
