import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { App } from "./App";
import type {
  CreateStopRequest,
  CreateTripRequest,
  ItineraryStop,
  MoveStopRequest,
  PinnedLocation,
  ReorderDayStopsRequest,
  Trip,
  TripSnapshot,
  UpdateStopRequest,
  UpdateTripRequest,
} from "./api/types";

interface MockBackendState {
  password: string;
  validToken: string;
  networkDown: boolean;
  trips: Map<string, { trip: Trip; stops: ItineraryStop[] }>;
  geocodingResults?: PinnedLocation[];
}

function jsonResponse(body: unknown, status = 200, headers?: Record<string, string>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json",
      ...headers,
    },
  });
}

function buildSnapshot(entry: { trip: Trip; stops: ItineraryStop[] }): TripSnapshot {
  const byDay = new Map<string, ItineraryStop[]>();
  for (const stop of entry.stops) {
    const list = byDay.get(stop.dayDate) ?? [];
    list.push(stop);
    byDay.set(stop.dayDate, list);
  }
  const days = [...byDay.entries()]
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([date, stops]) => ({
      date,
      stops: [...stops].sort((a, b) => a.position - b.position),
    }));

  return {
    trip: { ...entry.trip },
    days,
    snapshotVersion: 1,
    generatedAt: "2026-10-01T12:00:00Z",
  };
}

function installMockApi(initial?: Partial<MockBackendState>) {
  let idSeq = 1;
  const nextUuid = () => {
    const n = String(idSeq++).padStart(12, "0");
    return `00000000-0000-4000-8000-${n}`;
  };

  const state: MockBackendState = {
    password: "household-secret",
    validToken: "tok-live-1",
    networkDown: false,
    trips: new Map(),
    ...initial,
  };

  const fetchMock = vi.spyOn(globalThis, "fetch").mockImplementation(async (input, init) => {
    if (state.networkDown) {
      throw new TypeError("Failed to fetch");
    }

    const rawUrl = typeof input === "string" ? input : input.toString();
    const url = new URL(rawUrl, "http://localhost");
    const method = (init?.method ?? "GET").toUpperCase();
    const headers = new Headers(init?.headers);
    const bodyText = typeof init?.body === "string" ? init.body : null;
    const body = bodyText ? (JSON.parse(bodyText) as Record<string, unknown>) : null;

    if (url.pathname === "/api/v1/info" && method === "GET") {
      return jsonResponse({
        name: "Illuc",
        version: "0.1.0",
        apiVersions: ["v1"],
        authMode: "instance_password",
        singleHousehold: true,
      });
    }

    if (url.pathname === "/api/v1/auth/login" && method === "POST") {
      if (body?.password !== state.password) {
        return jsonResponse({ code: "invalid_credentials", message: "Invalid password." }, 401);
      }
      return jsonResponse({
        token: state.validToken,
        sessionId: "sess-1",
        deviceName: (body?.deviceName as string | null) ?? "Test Browser",
        createdAt: "2026-10-01T12:00:00Z",
        expiresAt: "2026-11-01T12:00:00Z",
      });
    }

    // All remaining endpoints require bearer auth
    const authHeader = headers.get("Authorization");
    if (authHeader !== `Bearer ${state.validToken}`) {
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
      });
    }

    if (url.pathname === "/api/v1/auth/sessions" && method === "GET") {
      return jsonResponse({
        sessions: [
          {
            sessionId: "sess-1",
            deviceName: "Test Browser",
            createdAt: "2026-10-01T12:00:00Z",
            lastUsedAt: "2026-10-01T12:05:00Z",
            expiresAt: "2026-11-01T12:00:00Z",
            current: true,
          },
        ],
      });
    }

    if (url.pathname === "/api/v1/auth/logout" && method === "POST") {
      return new Response(null, { status: 204 });
    }

    if (url.pathname === "/api/v1/maps/config" && method === "GET") {
      const searchEnabled = Boolean(state.geocodingResults);
      return jsonResponse({
        style: { mode: "disabled", attribution: [] },
        capabilities: {
          geocoding: searchEnabled, autocomplete: searchEnabled, reverseGeocoding: false, places: false,
          placeDetails: false, routing: false, optimizationPreview: false,
          manualPins: true, savedPlaces: true, savedRoutes: true,
        },
      });
    }

    if ((url.pathname === "/api/v1/maps/geocode" || url.pathname === "/api/v1/maps/autocomplete") && method === "GET") {
      return jsonResponse({ results: state.geocodingResults ?? [] });
    }

    if (url.pathname === "/api/v1/trips" && method === "GET") {
      const trips = [...state.trips.values()].map((entry) => ({
        ...entry.trip,
        stopCount: entry.stops.length,
      }));
      return jsonResponse({ trips });
    }

    if (url.pathname === "/api/v1/trips" && method === "POST") {
      const req = body as unknown as CreateTripRequest;
      const now = "2026-10-01T12:00:00Z";
      const trip: Trip = {
        id: nextUuid(),
        title: req.title,
        description: req.description ?? null,
        startDate: req.startDate ?? null,
        endDate: req.endDate ?? null,
        homeTimeZone: req.homeTimeZone ?? null,
        revision: 1,
        createdAt: now,
        updatedAt: now,
      };
      const entry = { trip, stops: [] as ItineraryStop[] };
      state.trips.set(trip.id, entry);
      return jsonResponse(buildSnapshot(entry), 201, { ETag: '"rev-1"' });
    }

    const tripMatch = /^\/api\/v1\/trips\/([^/]+)$/.exec(url.pathname);
    if (tripMatch) {
      const tripId = tripMatch[1]!;
      const entry = state.trips.get(tripId);
      if (!entry) {
        return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      }

      if (method === "GET") {
        const etag = `"rev-${entry.trip.revision}"`;
        if (headers.get("If-None-Match") === etag) {
          return new Response(null, { status: 304, headers: { ETag: etag } });
        }
        return jsonResponse(buildSnapshot(entry), 200, { ETag: etag });
      }

      if (method === "PATCH") {
        const req = body as unknown as UpdateTripRequest;
        if (req.expectedRevision !== entry.trip.revision) {
          return jsonResponse(
            {
              code: "stale_revision",
              message: `Trip was modified since revision ${req.expectedRevision} (current revision is ${entry.trip.revision}).`,
              expectedRevision: req.expectedRevision,
              currentRevision: entry.trip.revision,
            },
            409,
          );
        }
        entry.trip = {
          ...entry.trip,
          title: req.title ?? entry.trip.title,
          description: req.description !== undefined ? req.description : entry.trip.description,
          startDate: req.startDate !== undefined ? req.startDate : entry.trip.startDate,
          endDate: req.endDate !== undefined ? req.endDate : entry.trip.endDate,
          homeTimeZone:
            req.homeTimeZone !== undefined ? req.homeTimeZone : entry.trip.homeTimeZone,
          revision: entry.trip.revision + 1,
          updatedAt: "2026-10-01T13:00:00Z",
        };
        return jsonResponse(buildSnapshot(entry), 200, {
          ETag: `"rev-${entry.trip.revision}"`,
        });
      }

      if (method === "DELETE") {
        const expected = Number(url.searchParams.get("expectedRevision"));
        if (expected !== entry.trip.revision) {
          return jsonResponse(
            {
              code: "stale_revision",
              message: "Trip revision mismatch.",
              expectedRevision: expected,
              currentRevision: entry.trip.revision,
            },
            409,
          );
        }
        state.trips.delete(tripId);
        return new Response(null, { status: 204 });
      }
    }

    const createStopMatch = /^\/api\/v1\/trips\/([^/]+)\/stops$/.exec(url.pathname);
    if (createStopMatch && method === "POST") {
      const entry = state.trips.get(createStopMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const req = body as unknown as CreateStopRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: `Trip was modified since revision ${req.expectedRevision} (current revision is ${entry.trip.revision}).`,
            expectedRevision: req.expectedRevision,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      const sameDay = entry.stops.filter((s) => s.dayDate === req.dayDate);
      const stop: ItineraryStop = {
        id: nextUuid(),
        tripId: entry.trip.id,
        dayDate: req.dayDate,
        position: req.position ?? sameDay.length,
        category: req.category,
        title: req.title,
        start: req.start ?? null,
        end: req.end ?? null,
        location: req.location ?? null,
        arrivalLocation: req.arrivalLocation ?? null,
        notes: req.notes ?? null,
        bookings: (req.bookings ?? []).map((b) => ({
          id: b.id ?? nextUuid(),
          provider: b.provider ?? null,
          referenceCode: b.referenceCode,
          url: b.url ?? null,
          notes: b.notes ?? null,
        })),
        createdAt: "2026-10-01T12:00:00Z",
        updatedAt: "2026-10-01T12:00:00Z",
      };
      entry.stops.push(stop);
      entry.trip.revision += 1;
      return jsonResponse({ stop, snapshot: buildSnapshot(entry) }, 201, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }

    const reorderMatch = /^\/api\/v1\/trips\/([^/]+)\/stops\/reorder$/.exec(url.pathname);
    if (reorderMatch && method === "POST") {
      const entry = state.trips.get(reorderMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const req = body as unknown as ReorderDayStopsRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: "Stale revision.",
            expectedRevision: req.expectedRevision,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      req.stopIds.forEach((id, pos) => {
        const stop = entry.stops.find((s) => s.id === id);
        if (stop) stop.position = pos;
      });
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
    }

    const moveMatch = /^\/api\/v1\/trips\/([^/]+)\/stops\/([^/]+)\/move$/.exec(url.pathname);
    if (moveMatch && method === "POST") {
      const entry = state.trips.get(moveMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const stop = entry.stops.find((s) => s.id === moveMatch[2]);
      if (!stop) return jsonResponse({ code: "not_found", message: "Stop not found." }, 404);
      const req = body as unknown as MoveStopRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: "Stale revision.",
            expectedRevision: req.expectedRevision,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      const sourceDay = stop.dayDate;
      stop.dayDate = req.targetDayDate;
      const targetOthers = entry.stops
        .filter((s) => s.dayDate === req.targetDayDate && s.id !== stop.id)
        .sort((a, b) => a.position - b.position);
      const insertAt = req.targetPosition ?? targetOthers.length;
      targetOthers.splice(insertAt, 0, stop);
      targetOthers.forEach((s, idx) => {
        s.position = idx;
      });
      if (sourceDay !== req.targetDayDate) {
        entry.stops
          .filter((s) => s.dayDate === sourceDay)
          .sort((a, b) => a.position - b.position)
          .forEach((s, idx) => {
            s.position = idx;
          });
      }
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
    }

    const stopMatch = /^\/api\/v1\/trips\/([^/]+)\/stops\/([^/]+)$/.exec(url.pathname);
    if (stopMatch) {
      const entry = state.trips.get(stopMatch[1]!);
      if (!entry) return jsonResponse({ code: "not_found", message: "Trip not found." }, 404);
      const stopIndex = entry.stops.findIndex((s) => s.id === stopMatch[2]);
      if (stopIndex === -1) {
        return jsonResponse({ code: "not_found", message: "Stop not found." }, 404);
      }

      if (method === "PATCH") {
        const req = body as unknown as UpdateStopRequest;
        if (req.expectedRevision !== entry.trip.revision) {
          return jsonResponse(
            {
              code: "stale_revision",
              message: `Trip was modified since revision ${req.expectedRevision} (current revision is ${entry.trip.revision}).`,
              expectedRevision: req.expectedRevision,
              currentRevision: entry.trip.revision,
            },
            409,
          );
        }
        const existing = entry.stops[stopIndex]!;
        const updated: ItineraryStop = {
          ...existing,
          dayDate: req.dayDate ?? existing.dayDate,
          category: req.category ?? existing.category,
          title: req.title ?? existing.title,
          start: req.start !== undefined ? req.start : existing.start,
          end: req.end !== undefined ? req.end : existing.end,
          location: req.location !== undefined ? req.location : existing.location,
          arrivalLocation:
            req.arrivalLocation !== undefined ? req.arrivalLocation : existing.arrivalLocation,
          notes: req.notes !== undefined ? req.notes : existing.notes,
          bookings:
            req.bookings !== undefined
              ? req.bookings.map((b) => ({
                  id: b.id ?? nextUuid(),
                  provider: b.provider ?? null,
                  referenceCode: b.referenceCode,
                  url: b.url ?? null,
                  notes: b.notes ?? null,
                }))
              : existing.bookings,
          updatedAt: "2026-10-01T14:00:00Z",
        };
        entry.stops[stopIndex] = updated;
        entry.trip.revision += 1;
        return jsonResponse({ stop: updated, snapshot: buildSnapshot(entry) }, 200, {
          ETag: `"rev-${entry.trip.revision}"`,
        });
      }

      if (method === "DELETE") {
        const expected = Number(url.searchParams.get("expectedRevision"));
        if (expected !== entry.trip.revision) {
          return jsonResponse(
            {
              code: "stale_revision",
              message: "Stale revision.",
              expectedRevision: expected,
              currentRevision: entry.trip.revision,
            },
            409,
          );
        }
        const [removed] = entry.stops.splice(stopIndex, 1);
        if (removed) {
          entry.stops
            .filter((s) => s.dayDate === removed.dayDate)
            .sort((a, b) => a.position - b.position)
            .forEach((s, idx) => {
              s.position = idx;
            });
        }
        entry.trip.revision += 1;
        return jsonResponse(buildSnapshot(entry), 200, { ETag: `"rev-${entry.trip.revision}"` });
      }
    }

    return jsonResponse({ code: "not_found", message: `Unhandled ${method} ${url.pathname}` }, 404);
  });

  return { state, fetchMock };
}

describe("Illuc web client integration flows", () => {
  it("distinguishes connection failures from wrong passwords, signs in, shows empty journal, and signs out", async () => {
    const user = userEvent.setup();
    const { state } = installMockApi({ networkDown: true });

    render(<App />);

    // Connection failure shown distinctly from wrong password
    await screen.findByText(/Server unreachable/i);
    expect(screen.getByAltText(/Sunlit coastal hills/i)).toBeInTheDocument();

    // Bring server online and retry
    state.networkDown = false;
    await user.click(screen.getByRole("button", { name: /Retry/i }));
    await screen.findByText(/Connected to Illuc v0.1.0/i);

    // Wrong password shows auth error (not server unreachable)
    const passwordInput = screen.getByLabelText(/Instance password/i);
    await user.type(passwordInput, "wrong-pass");
    await user.click(screen.getByRole("button", { name: /^Sign in$/i }));
    await screen.findByText(/Wrong instance password/i);

    // Correct password opens empty journal with "Where to next?" and no fake trips
    await user.clear(passwordInput);
    await user.type(passwordInput, "household-secret");
    await user.click(screen.getByRole("button", { name: /^Sign in$/i }));

    await screen.findByRole("heading", { name: /Where to next\?/i });
    expect(window.localStorage.getItem("illuc.sessionToken")).toBe("tok-live-1");

    window.sessionStorage.setItem("illuc.draft.trip.new", "private");
    await user.click(screen.getByRole("button", { name: /Sign out/i }));
    await screen.findByRole("heading", { name: /Sign in to Illuc/i });
    expect(window.sessionStorage.getItem("illuc.draft.trip.new")).toBeNull();
    expect(window.localStorage.getItem("illuc.sessionToken")).toBeNull();
  });

  it("supports creating a trip, adding an overnight flight with bookings, reordering, moving across days, and deleting", { timeout: 15_000 }, async () => {
    const user = userEvent.setup();
    installMockApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);

    await screen.findByRole("heading", { name: /Where to next\?/i });

    // Create a 2-day trip
    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Trip name/i), "Lisbon to Tokyo Autumn");
    await user.type(within(dialog).getByLabelText(/Start date/i), "2026-10-10");
    await user.type(within(dialog).getByLabelText(/End date/i), "2026-10-11");
    const tzInput = within(dialog).getByLabelText(/Home time zone/i);
    await user.clear(tzInput);
    await user.type(tzInput, "Europe/Lisbon");
    await user.click(within(dialog).getByRole("button", { name: /Create trip/i }));

    // Trip detail opens in Plan view with both calendar days (including empty day 2)
    await screen.findByRole("heading", { name: "Lisbon to Tokyo Autumn" });
    expect(screen.getAllByText(/No stops planned for this day yet/i)).toHaveLength(2);

    // Switch to Itinerary tab for full day-by-day schedule editing
    await user.click(screen.getByRole("tab", { name: /^Itinerary$/i }));

    // Add an overnight flight on Day 1
    await user.click(screen.getByRole("button", { name: /Add stop on Sat, Oct 10, 2026/i }));
    const stopDialog = await screen.findByRole("dialog");
    await user.click(within(stopDialog).getByRole("radio", { name: /Flight/i }));
    await user.type(within(stopDialog).getByLabelText(/Stop title/i), "TP 1042 to Haneda");

    await user.click(within(stopDialog).getByLabelText(/Include departure time/i));
    const timeInputs = within(stopDialog).getAllByLabelText(/Local time/i);
    await user.clear(timeInputs[0]!);
    await user.type(timeInputs[0]!, "22:15");

    await user.click(within(stopDialog).getByLabelText(/Include arrival time/i));
    await user.click(within(stopDialog).getByRole("button", { name: /Set arrival \+1 day/i }));
    const updatedTimeInputs = within(stopDialog).getAllByLabelText(/Local time/i);
    await user.clear(updatedTimeInputs[1]!);
    await user.type(updatedTimeInputs[1]!, "17:40");
    const tzInputs = within(stopDialog).getAllByLabelText(/^Time zone$/i);
    await user.clear(tzInputs[1]!);
    await user.type(tzInputs[1]!, "Asia/Tokyo");

    await user.type(within(stopDialog).getByLabelText(/Departure place name/i), "Lisbon Airport");
    await user.type(within(stopDialog).getByLabelText(/^Address$/i), "Terminal 1, Lisbon");
    await user.type(within(stopDialog).getByLabelText(/Arrival place name/i), "Haneda Airport");
    await user.type(within(stopDialog).getByLabelText(/^Notes$/i), "Board at Gate 42");

    await user.click(within(stopDialog).getByRole("button", { name: /Add booking/i }));
    await user.type(within(stopDialog).getByLabelText(/Reference code/i), "ZX94KP");
    await user.type(within(stopDialog).getByLabelText(/Provider/i), "TAP Air Portugal");

    await user.click(within(stopDialog).getByRole("button", { name: /^Add stop$/i }));

    // Verify rendered flight schedule, +1 day badge, duration, locations, notes, and booking code
    await screen.findByText("TP 1042 to Haneda");
    expect(screen.getByText("22:15 Europe/Lisbon")).toBeInTheDocument();
    expect(screen.getByText("17:40 Asia/Tokyo")).toBeInTheDocument();
    expect(screen.getByText("+1 day")).toBeInTheDocument();
    expect(screen.getByText("11h 25m")).toBeInTheDocument();
    expect(screen.getByText("Lisbon Airport")).toBeInTheDocument();
    expect(screen.getByText("Haneda Airport")).toBeInTheDocument();
    expect(screen.getByText("Board at Gate 42")).toBeInTheDocument();
    expect(screen.getByText("ZX94KP")).toBeInTheDocument();

    // Add a second stop on Day 1 so we can test non-gesture reordering
    await user.click(screen.getByRole("button", { name: /Add stop on Sat, Oct 10, 2026/i }));
    const secondDialog = await screen.findByRole("dialog");
    await user.type(within(secondDialog).getByLabelText(/Stop title/i), "Airport Express Train");
    await user.click(within(secondDialog).getByRole("button", { name: /^Add stop$/i }));

    await screen.findByText("Airport Express Train");

    // Reorder: move Airport Express Train up above TP 1042
    await user.click(screen.getByRole("button", { name: /Move Airport Express Train up/i }));
    await waitFor(() => {
      const headings = screen.getAllByRole("heading", { level: 4 }).map((h) => h.textContent);
      expect(headings).toEqual(["Airport Express Train", "TP 1042 to Haneda"]);
    });

    // Move Airport Express Train to Day 2 (2026-10-11)
    await user.click(
      screen.getByRole("button", { name: /Move Airport Express Train to another day/i }),
    );
    const moveDialog = await screen.findByRole("dialog");
    await user.click(within(moveDialog).getByRole("button", { name: /Day 2 · Oct 11/i }));
    await user.click(within(moveDialog).getByRole("button", { name: /^Move stop$/i }));

    await waitFor(() => {
      expect(screen.queryByText(/No stops planned for this day yet/i)).not.toBeInTheDocument();
    });

    // Delete Airport Express Train with confirmation dialog
    await user.click(screen.getByRole("button", { name: /Delete Airport Express Train/i }));
    const confirmDelete = await screen.findByRole("dialog");
    await user.click(within(confirmDelete).getByRole("button", { name: /Delete stop/i }));

    await waitFor(() => {
      expect(screen.queryByText("Airport Express Train")).not.toBeInTheDocument();
    });
  });

  it("preserves unsaved stop drafts on 409 stale_revision conflict and recovers cleanly after reload", async () => {
    const user = userEvent.setup();
    const tripId = "22222222-2222-4222-8222-222222222222";
    const stopId = "33333333-3333-4333-8333-333333333333";

    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Kyoto Weekend",
              description: "Temples and tea",
              startDate: "2026-11-05",
              endDate: "2026-11-06",
              homeTimeZone: "Asia/Tokyo",
              revision: 2,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
            },
            stops: [
              {
                id: stopId,
                tripId,
                dayDate: "2026-11-05",
                position: 0,
                category: "food",
                title: "Nishiki Market Lunch",
                notes: "Original note",
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);

    await screen.findByText("Nishiki Market Lunch");

    // Open stop editor and edit title & notes
    await user.click(screen.getByRole("button", { name: /Edit Nishiki Market Lunch/i }));
    const dialog = await screen.findByRole("dialog");
    const titleInput = within(dialog).getByLabelText(/Stop title/i);
    const notesInput = within(dialog).getByLabelText(/^Notes$/i);
    await user.clear(titleInput);
    await user.type(titleInput, "Nishiki Market Tasting Walk");
    await user.clear(notesInput);
    await user.type(notesInput, "Try yuba and roasted chestnuts");

    // Simulate another device bumping trip revision from 2 -> 3 on the server before user saves
    const serverEntry = state.trips.get(tripId)!;
    serverEntry.trip.revision = 3;
    serverEntry.stops[0]!.notes = "Updated from Android phone";

    // Attempt save -> triggers 409 stale_revision
    await user.click(within(dialog).getByRole("button", { name: /Save stop/i }));

    // Conflict recovery UI appears AND the user's draft is preserved intact!
    await within(dialog).findByText(/Itinerary changed on another device/i);
    expect(within(dialog).getByLabelText(/Stop title/i)).toHaveValue("Nishiki Market Tasting Walk");
    expect(within(dialog).getByLabelText(/^Notes$/i)).toHaveValue("Try yuba and roasted chestnuts");

    // Reload latest & keep my draft -> shows latest server note while preserving user's draft
    await user.click(
      within(dialog).getByRole("button", { name: /Reload latest & keep my draft/i }),
    );
    await within(dialog).findByText(/Updated from Android phone/i);
    expect(within(dialog).getByLabelText(/Stop title/i)).toHaveValue("Nishiki Market Tasting Walk");

    // Save draft onto rev 3 -> succeeds and updates to rev 4
    await user.click(within(dialog).getByRole("button", { name: /Save my draft to rev 3/i }));

    await screen.findByText("Nishiki Market Tasting Walk");
    expect(document.querySelector('[data-revision="4"]')).toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: /^Itinerary$/i }));
    expect(screen.getByText("Try yuba and roasted chestnuts")).toBeInTheDocument();
  });

  it("switches between light and dark themes cleanly", async () => {
    const user = userEvent.setup();
    installMockApi();

    render(<App />);
    await screen.findByRole("heading", { name: /Sign in to Illuc/i });

    const themeBtn = screen.getByRole("button", { name: /Auto theme/i });
    await user.click(themeBtn);
    expect(document.documentElement.dataset.resolvedTheme).toBe("light");

    await user.click(screen.getByRole("button", { name: /Light theme/i }));
    expect(document.documentElement.dataset.resolvedTheme).toBe("dark");
  });

  it("recovers trip edit drafts after 409 stale_revision conflict and confirms trip deletion", async () => {
    const user = userEvent.setup();
    const tripId = "44444444-4444-4444-8444-444444444444";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Azores Coastal Escape",
              description: "Initial plan",
              startDate: null,
              endDate: null,
              homeTimeZone: null,
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
            },
            stops: [],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);
    await screen.findByRole("heading", { name: "Azores Coastal Escape" });

    // Edit trip while server advances to revision 2
    await user.click(screen.getByRole("button", { name: /Edit trip/i }));
    const dialog = await screen.findByRole("dialog");
    const titleInput = within(dialog).getByLabelText(/Trip name/i);
    await user.clear(titleInput);
    await user.type(
      titleInput,
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    state.trips.get(tripId)!.trip.revision = 2;
    state.trips.get(tripId)!.trip.title = "Azores Server Title";

    await user.click(within(dialog).getByRole("button", { name: /Save changes/i }));
    await within(dialog).findByText(/Trip updated on another device/i);
    expect(within(dialog).getByLabelText(/Trip name/i)).toHaveValue(
      "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    );

    await user.click(
      within(dialog).getByRole("button", { name: /Reload latest & keep my draft/i }),
    );
    await within(dialog).findByText(/Azores Server Title/i);
    await user.click(within(dialog).getByRole("button", { name: /Save my draft to rev 2/i }));

    await screen.findByRole("heading", {
      name: "Azores Coastal Escape with Extremely Long Destination Subtitle Across Multiple Islands",
    });

    // Delete trip with confirmation dialog from Details tab -> returns to empty journal
    await user.click(screen.getByRole("tab", { name: /^Details$/i }));
    await user.click(screen.getByRole("button", { name: /^Delete$/i }));
    const confirmDialog = await screen.findByRole("dialog");
    await user.click(within(confirmDialog).getByRole("button", { name: /Delete trip/i }));

    await screen.findByRole("heading", { name: /Where to next\?/i });
  });

  it("keeps stop draft intact after a failed save due to network error and succeeds on retry", async () => {
    const user = userEvent.setup();
    const tripId = "55555555-5555-4555-8555-555555555555";
    const { state } = installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Sintra Day Trip",
              description: null,
              startDate: "2026-10-14",
              endDate: "2026-10-14",
              homeTimeZone: "Europe/Lisbon",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
            },
            stops: [],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);
    await screen.findByRole("heading", { name: "Sintra Day Trip" });

    await user.click(screen.getAllByRole("button", { name: /Add stop/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Stop title/i), "Quinta da Regaleira");
    await user.type(within(dialog).getByLabelText(/^Notes$/i), "Bring rain jacket");

    // Simulate offline/network error during save
    state.networkDown = true;
    await user.click(within(dialog).getByRole("button", { name: /^Add stop$/i }));

    await within(dialog).findByText(/Cannot reach the Illuc server/i);
    expect(within(dialog).getByLabelText(/Stop title/i)).toHaveValue("Quinta da Regaleira");
    expect(within(dialog).getByLabelText(/^Notes$/i)).toHaveValue("Bring rain jacket");

    // Reconnect and retry save without retyping
    state.networkDown = false;
    await user.click(within(dialog).getByRole("button", { name: /^Add stop$/i }));

    await screen.findByText("Quinta da Regaleira");
    await user.click(screen.getByRole("tab", { name: /^Itinerary$/i }));
    expect(screen.getByText("Bring rain jacket")).toBeInTheDocument();
  });

  it("searches and persists Warsaw, Poland (Europe/Warsaw) via 'Pol' and keeps modal open on Escape", async () => {
    const user = userEvent.setup();
    const { state } = installMockApi();
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);
    await screen.findByRole("heading", { name: /Where to next\?/i });

    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Trip name/i), "Summer in Warsaw");
    await user.type(within(dialog).getByLabelText(/Start date/i), "2026-07-15");
    await user.type(within(dialog).getByLabelText(/End date/i), "2026-07-18");

    const tzInput = within(dialog).getByLabelText(/Home time zone/i);
    await user.click(tzInput);
    await user.clear(tzInput);
    await user.type(tzInput, "Pol");

    const listbox = await screen.findByRole("listbox", { name: /Time zones/i });
    const options = within(listbox).getAllByRole("option");
    expect(options[0]).toHaveTextContent(/Warsaw, Poland/i);
    expect(options[0]).toHaveTextContent(/Europe\/Warsaw/);
    expect(options[0]).toHaveTextContent(/UTC\+2/);

    // Escape closes only the dropdown, keeping the modal open
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("listbox", { name: /Time zones/i })).not.toBeInTheDocument();
    expect(screen.getByRole("dialog")).toBeInTheDocument();

    // Type Pol again and select with keyboard Enter
    await user.clear(tzInput);
    await user.type(tzInput, "Pol");
    await screen.findByRole("listbox", { name: /Time zones/i });
    await user.keyboard("{Enter}");

    expect(tzInput).toHaveValue("Warsaw, Poland");
    await user.click(within(dialog).getByRole("button", { name: /Create trip/i }));

    await screen.findByRole("heading", { name: "Summer in Warsaw" });
    expect(screen.getByText("Warsaw, Poland")).toBeInTheDocument();
    const savedTrip = [...state.trips.values()][0]?.trip;
    expect(savedTrip?.homeTimeZone).toBe("Europe/Warsaw");
  });

  it("preserves a custom trip title when selecting a destination with none previously set", async () => {
    const user = userEvent.setup();
    installMockApi({
      geocodingResults: [
        {
          name: "Warsaw",
          address: "Warsaw, Poland",
          latitude: 52.2297,
          longitude: 21.0122,
          metadata: {
            source: "local",
            sourceId: "warsaw-1",
            timeZone: "Europe/Warsaw",
            attribution: ["Fixture map"],
          },
        },
      ],
    });
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");

    render(<App />);
    await screen.findByRole("heading", { name: /Where to next\?/i });

    await user.click(screen.getAllByRole("button", { name: /New trip/i })[0]!);
    const dialog = await screen.findByRole("dialog");
    const titleInput = within(dialog).getByLabelText(/Trip name/i);
    await user.type(titleInput, "Autumn Family Visit");

    const searchInput = await within(dialog).findByLabelText(/Find a destination/i);
    await user.type(searchInput, "Warsaw");
    await user.click(within(dialog).getByRole("button", { name: /^Search$/i }));
    const resultBtn = await within(dialog).findByRole("button", { name: /Warsaw/i });
    await user.click(resultBtn);

    expect(titleInput).toHaveValue("Autumn Family Visit");
    expect(within(dialog).getByRole("group", { name: "Selected destination" })).toHaveTextContent("Warsaw");
  });

  it("supports map-first Plan view with collapsible floating panels and workspace tabs", async () => {
    const user = userEvent.setup();
    const tripId = "66666666-6666-4666-8666-666666666666";
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText },
      configurable: true,
    });

    installMockApi({
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Kyoto Rail Loop",
              description: "Scenic autumn loop",
              startDate: "2026-11-10",
              endDate: "2026-11-11",
              homeTimeZone: "Asia/Tokyo",
              revision: 1,
              createdAt: "2026-10-01T10:00:00Z",
              updatedAt: "2026-10-01T10:00:00Z",
            },
            stops: [
              {
                id: "stop-flight",
                tripId,
                dayDate: "2026-11-10",
                position: 0,
                category: "flight",
                title: "JL 44 to Kansai",
                start: { date: "2026-11-10", time: "08:30", timeZone: "Asia/Tokyo" },
                end: { date: "2026-11-10", time: "10:15", timeZone: "Asia/Tokyo" },
                location: { name: "Haneda Airport", latitude: 35.5494, longitude: 139.7798 },
                arrivalLocation: { name: "Kansai Airport", latitude: 34.4347, longitude: 135.244 },
                bookings: [
                  {
                    id: "bk-1",
                    provider: "Japan Airlines",
                    referenceCode: "JAL889",
                    url: "https://example.com/jal889",
                    notes: "Seat 12A",
                  },
                ],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
              {
                id: "stop-food",
                tripId,
                dayDate: "2026-11-10",
                position: 1,
                category: "food",
                title: "Ramen Alley Dinner",
                bookings: [],
                createdAt: "2026-10-01T10:00:00Z",
                updatedAt: "2026-10-01T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);
    await screen.findByRole("heading", { name: "Kyoto Rail Loop" });

    // Default landing tab is Plan with collapsible left and right panels
    expect(screen.getByRole("tab", { name: /^Plan$/i })).toHaveAttribute("aria-selected", "true");
    await user.click(screen.getByRole("button", { name: "Collapse Days panel" }));
    expect(screen.getByRole("button", { name: "Expand Days panel" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Expand Days panel" }));
    expect(screen.getByRole("button", { name: "Collapse Days panel" })).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Collapse Places panel" }));
    expect(screen.getByRole("button", { name: "Expand Places panel" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Expand Places panel" }));
    expect(screen.getByRole("button", { name: "Collapse Places panel" })).toBeInTheDocument();

    // Transports tab filters to flights and transit stops only
    await user.click(screen.getByRole("tab", { name: /Transports/i }));
    expect(screen.getByText("JL 44 to Kansai")).toBeInTheDocument();
    expect(screen.queryByText("Ramen Alley Dinner")).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: /Add transport/i }));
    const transportDialog = await screen.findByRole("dialog");
    expect(within(transportDialog).getByRole("radio", { name: /Flight/i })).toBeChecked();
    await user.click(within(transportDialog).getByRole("button", { name: /Close dialog/i }));

    // Bookings tab aggregates booking references with 1-click Copy and Open URL
    await user.click(screen.getByRole("tab", { name: /Bookings/i }));
    expect(screen.getByText("JAL889")).toBeInTheDocument();
    expect(screen.getByText("Japan Airlines")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Open booking link for Japan Airlines/i })).toHaveAttribute(
      "href",
      "https://example.com/jal889",
    );
    await user.click(screen.getByRole("button", { name: "Copy booking reference JAL889" }));
    expect(writeText).toHaveBeenCalledWith("JAL889");
    await screen.findByText("Copied");

    // Details tab shows description and settings
    await user.click(screen.getByRole("tab", { name: /^Details$/i }));
    expect(screen.getByText("Scenic autumn loop")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^Delete$/i })).toBeInTheDocument();
  });
});
