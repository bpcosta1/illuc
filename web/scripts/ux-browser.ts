import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { extname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium, type Page } from "playwright";
import type { Trip, TripBooking, TripSnapshot, TripTransport, WriteBookingRequest, WriteTransportRequest } from "../src/api/types";

const scriptDir = fileURLToPath(new URL(".", import.meta.url));
const distDir = resolve(scriptDir, "../dist");
const screenshotDir = process.env.ILLUC_SCREENSHOTS;

const MIME_TYPES: Record<string, string> = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".json": "application/json; charset=utf-8",
  ".ico": "image/x-icon",
};

interface MockTripEntry {
  trip: Trip;
  transports: TripTransport[];
  bookings: TripBooking[];
}

async function startStaticServer() {
  const server = createServer(async (req, res) => {
    const reqUrl = new URL(req.url ?? "/", "http://127.0.0.1");
    const safePath = reqUrl.pathname === "/" ? "/index.html" : reqUrl.pathname;
    const candidate = resolve(distDir, `.${safePath}`);
    const filePath = candidate.startsWith(distDir) ? candidate : join(distDir, "index.html");

    try {
      const content = await readFile(filePath);
      res.writeHead(200, { "Content-Type": MIME_TYPES[extname(filePath)] ?? "application/octet-stream" });
      res.end(content);
    } catch {
      const indexHtml = await readFile(join(distDir, "index.html"));
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end(indexHtml);
    }
  });

  await new Promise<void>((resolveListen) => {
    server.listen(0, "127.0.0.1", () => resolveListen());
  });
  const address = server.address();
  assert(address && typeof address === "object");
  return { server, baseUrl: `http://127.0.0.1:${address.port}` };
}

async function inspectLayout(page: Page, name: string) {
  if (screenshotDir) {
    await page.screenshot({ path: `${screenshotDir}/${name}.png`, animations: "disabled" });
  }
  const hasOverflow = await page.evaluate(
    () => document.documentElement.scrollWidth > window.innerWidth,
  );
  assert.equal(hasOverflow, false, `Horizontal overflow detected in ${name}`);
}

async function assertListboxWithinViewport(page: Page, contextName: string) {
  const listbox = page.getByRole("listbox", { name: "Time zones" });
  await listbox.waitFor();
  const box = await listbox.boundingBox();
  const viewport = page.viewportSize();
  const optionCount = await listbox.getByRole("option").count();
  assert(box && viewport, `Missing listbox bounding box in ${contextName}`);
  assert(box.width >= 240, `Listbox too narrow (${box.width}px) in ${contextName}`);
  const minExpectedHeight = optionCount >= 2 ? 100 : 48;
  assert(
    box.height >= minExpectedHeight,
    `Listbox clipped too short (${box.height}px for ${optionCount} options) in ${contextName}`,
  );
  assert(box.x >= 0, `Listbox clipped on left (${box.x}) in ${contextName}`);
  assert(box.y >= 0, `Listbox clipped on top (${box.y}) in ${contextName}`);
  assert(
    box.x + box.width <= viewport.width + 1,
    `Listbox overflows right (${box.x + box.width} > ${viewport.width}) in ${contextName}`,
  );
  assert(
    box.y + box.height <= viewport.height + 1,
    `Listbox clipped at bottom (${box.y + box.height} > ${viewport.height}) in ${contextName}`,
  );
}

const { server, baseUrl } = await startStaticServer();
const browser = await chromium.launch();

try {
  const context = await browser.newContext({
    viewport: { width: 1360, height: 850 },
    permissions: ["clipboard-read", "clipboard-write"],
  });
  const page = await context.newPage();
  page.setDefaultTimeout(7500);

  const pageErrors: Error[] = [];
  page.on("pageerror", (err) => pageErrors.push(err));

  let idSeq = 1;
  const nextId = () => `00000000-0000-4000-8000-${String(idSeq++).padStart(12, "0")}`;
  const trips = new Map<string, MockTripEntry>();
  const buildSnapshot = (entry: MockTripEntry): TripSnapshot => ({
    ...entry,
    days: [],
    snapshotVersion: 1,
    generatedAt: "2026-07-01T12:00:00Z",
  });

  await page.route("**/api/v1/**", async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    const p = url.pathname;
    const method = req.method().toUpperCase();
    const body = req.postData() ? (JSON.parse(req.postData()!) as Record<string, unknown>) : null;
    const json = (data: unknown, status = 200) =>
      route.fulfill({ status, contentType: "application/json", body: JSON.stringify(data) });

    if (p === "/api/v1/info") {
      return json({
        name: "Illuc",
        version: "0.2.0",
        apiVersions: ["v1"],
        authMode: "accounts",
        singleHousehold: false,
        needsSetup: false,
        registrationMode: "invite_only",
      });
    }
    if (p === "/api/v1/auth/login" && method === "POST") {
      return json({
        token: "tok-ux-1",
        sessionId: "sess-1",
        deviceName: (body?.deviceName as string) || "Chromium",
        createdAt: "2026-07-01T12:00:00Z",
        expiresAt: "2026-08-01T12:00:00Z",
        user: {
          id: "u-admin",
          username: "admin",
          displayName: "Admin",
          role: "admin",
          status: "active",
          createdAt: "2026-07-01T12:00:00Z",
        },
      });
    }
    if (p === "/api/v1/auth/session") {
      return json({
        sessionId: "sess-1",
        deviceName: "Chrome on Linux",
        createdAt: "2026-07-01T12:00:00Z",
        lastUsedAt: "2026-07-01T12:05:00Z",
        expiresAt: "2026-08-01T12:00:00Z",
        current: true,
        user: {
          id: "u-admin",
          username: "admin",
          displayName: "Admin",
          role: "admin",
          status: "active",
          createdAt: "2026-07-01T12:00:00Z",
        },
      });
    }
    if (p === "/api/v1/auth/sessions") {
      return json({
        sessions: [
          {
            sessionId: "sess-1",
            deviceName: "Chrome on Linux",
            createdAt: "2026-07-01T12:00:00Z",
            lastUsedAt: "2026-07-01T12:05:00Z",
            expiresAt: "2026-08-01T12:00:00Z",
            current: true,
          },
          {
            sessionId: "sess-2",
            deviceName: "Pixel 9",
            createdAt: "2026-07-01T10:00:00Z",
            lastUsedAt: "2026-07-01T11:30:00Z",
            expiresAt: "2026-08-01T10:00:00Z",
            current: false,
          },
        ],
      });
    }
    if (p === "/api/v1/updates") {
      return json({
        installedVersion: "0.2.0",
        latestVersion: "0.2.0",
        status: "current",
        channel: "latest",
        pinned: false,
      });
    }
    if (p === "/api/v1/maps/config") {
      return json({
        style: {
          mode: "openfreemap",
          url: "https://tiles.openfreemap.org/styles/liberty",
          attribution: ["OpenFreeMap", "© OpenMapTiles", "© OpenStreetMap contributors"],
        },
        capabilities: {
          geocoding: false, autocomplete: false, reverseGeocoding: false, places: false,
          placeDetails: false, routing: false, optimizationPreview: false,
          manualPins: true, savedPlaces: true, savedRoutes: true,
        },
      });
    }
    if (p === "/api/v1/trips" && method === "GET") {
      return json({
        trips: [...trips.values()].map((entry) => ({ ...entry.trip, stopCount: 0 })),
      });
    }
    if (p === "/api/v1/trips" && method === "POST") {
      const id = nextId();
      const trip: Trip = {
        id,
        title: String(body?.title ?? ""),
        description: (body?.description as string | null) ?? null,
        startDate: (body?.startDate as string | null) ?? null,
        endDate: (body?.endDate as string | null) ?? null,
        homeTimeZone: (body?.homeTimeZone as string | null) ?? null,
        revision: 1,
        createdAt: "2026-07-01T12:00:00Z",
        updatedAt: "2026-07-01T12:00:00Z",
        role: "owner",
        memberCount: 1,
      };
      const entry: MockTripEntry = { trip, transports: [], bookings: [] };
      trips.set(id, entry);
      return json(buildSnapshot(entry), 201);
    }

    const tripMembersMatch = /^\/api\/v1\/trips\/([^/]+)\/members$/.exec(p);
    if (tripMembersMatch && method === "GET") {
      return json({
        tripId: tripMembersMatch[1],
        myRole: "owner",
        members: [{ user: { id: "admin-1", username: "admin", displayName: "Admin" }, role: "owner", joinedAt: "2026-07-14T12:00:00Z" }],
        pendingInvitations: [],
      });
    }
    const tripMatch = /^\/api\/v1\/trips\/([^/]+)$/.exec(p);
    if (tripMatch && method === "GET") {
      const entry = trips.get(tripMatch[1]!);
      if (!entry) return json({ code: "not_found", message: "Not found" }, 404);
      return json(buildSnapshot(entry));
    }

    const transportCreateMatch = /^\/api\/v1\/trips\/([^/]+)\/transports$/.exec(p);
    if (transportCreateMatch && method === "POST") {
      const entry = trips.get(transportCreateMatch[1]!);
      if (!entry) return json({ code: "not_found", message: "Not found" }, 404);
      const request = req.postDataJSON() as WriteTransportRequest;
      assert.equal(request.expectedRevision, entry.trip.revision);
      const transport: TripTransport = {
        id: nextId(),
        tripId: entry.trip.id,
        title: request.title,
        mode: request.mode,
        showOnItinerary: request.showOnItinerary ?? true,
        notes: request.notes,
        segments: request.segments.map((segment, position) => ({ ...segment, id: nextId(), position })),
        createdAt: entry.trip.createdAt,
        updatedAt: entry.trip.updatedAt,
      };
      entry.transports.push(transport);
      entry.trip.revision += 1;
      return json({ transport, snapshot: buildSnapshot(entry) }, 201);
    }

    const bookingsMatch = /^\/api\/v1\/trips\/([^/]+)\/bookings$/.exec(p);
    if (bookingsMatch && method === "POST") {
      const entry = trips.get(bookingsMatch[1]!);
      if (!entry) return json({ code: "not_found", message: "Not found" }, 404);
      const { expectedRevision, ...booking } = req.postDataJSON() as WriteBookingRequest;
      assert.equal(expectedRevision, entry.trip.revision);
      entry.bookings.push({ ...booking, id: nextId(), stopIds: booking.stopIds ?? [] });
      entry.trip.revision += 1;
      return json(buildSnapshot(entry), 201);
    }

    return json({ code: "not_found", message: `Unhandled ${method} ${p}` }, 404);
  });

  const mapFixture = {
    version: 8,
    sources: {
      fixture: {
        type: "geojson",
        data: { type: "FeatureCollection", features: [] },
        attribution: '<a href="https://openfreemap.org">OpenFreeMap</a> © OpenMapTiles © OpenStreetMap contributors',
      },
    },
    layers: [{ id: "fixture-background", type: "background", paint: { "background-color": "#182827" } }],
  };
  await page.route("https://tiles.openfreemap.org/styles/liberty", (route) => route.fulfill({ json: mapFixture }));
  await page.route(/\/assets\/map-(liberty-dark|index-light)-[^/]+\.json$/, (route) => route.fulfill({ json: mapFixture }));

  // 1. Login screen + password visibility toggle
  await page.goto(baseUrl);
  const usernameInput = page.getByLabel("Username", { exact: true });
  const passwordInput = page.getByLabel("Password", { exact: true });
  await usernameInput.waitFor();
  await usernameInput.fill("admin");
  await passwordInput.fill("my-household-secret");
  assert.equal(await passwordInput.getAttribute("type"), "password");
  await page.getByRole("button", { name: "Show password" }).click();
  assert.equal(await passwordInput.getAttribute("type"), "text");
  await page.getByRole("button", { name: "Hide password" }).click();
  assert.equal(await passwordInput.getAttribute("type"), "password");
  await inspectLayout(page, "01-login-light");

  // Sign in -> empty journal
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.getByRole("heading", { name: "Where to next?" }).waitFor();
  await inspectLayout(page, "02-empty-journal-light");

  async function openSettings() {
    if (new URL(page.url()).pathname.startsWith("/trips/")) {
      await page.getByRole("link", { name: "Back to trips" }).click();
      await page.getByRole("heading", { name: /My trips|Where to next\?/ }).waitFor();
    }
    await page.getByRole("button", { name: "Account menu" }).click();
    await page.getByRole("button", { name: "Settings" }).click();
  }

  async function theme(name: "Light" | "Dark") {
    const tripUrl = new URL(page.url());
    await openSettings();
    await page.getByRole("tab", { name: "Appearance" }).click();
    await page.getByRole("button", { name, exact: true }).click();
    await page.waitForFunction(value => document.documentElement.dataset.resolvedTheme === value, name.toLowerCase());
    await inspectLayout(page, `settings-${name}-${page.viewportSize()?.width}`);
    await page.getByRole("tab", { name: "Maps & directions" }).click();
    await page.getByRole("button", { name: /^Base map/ }).click();
    await page.getByRole("button", { name: "Porcelain", exact: true }).waitFor();
    await inspectLayout(page, `maps-settings-${name}-${page.viewportSize()?.width}`);
    await page.goBack();
    if (tripUrl.pathname.startsWith("/trips/")) {
      await page.goto(tripUrl.href);
      await page.getByRole("tablist", { name: "Trip sections" }).waitFor();
    }
  }
  await theme("Dark");

  // 2. Create Trip modal in dark mode -> type "Pol" -> Warsaw, Poland (Europe/Warsaw, UTC+2) first!
  await page.getByRole("button", { name: "New trip" }).first().click();
  const dialog = page.getByRole("dialog");
  await dialog.waitFor();
  await dialog.getByLabel(/Trip name/).fill("Warsaw to Tokyo Summer");
  await dialog.getByRole("button", { name: /^Dates$/ }).click();
  const datePopover = page.getByRole("dialog", { name: /Choose dates/ });
  await datePopover.getByLabel(/Start date/).fill("2026-07-15");
  const calendar = datePopover.getByRole("grid");
  await calendar.waitFor();
  await inspectLayout(page, "trip-end-calendar-dark");
  await datePopover.getByLabel(/End date/).fill("2026-07-18");
  assert.equal(await datePopover.getByLabel(/End date/).inputValue(), "2026-07-18");
  await datePopover.getByRole("button", { name: "Done" }).click();

  const homeTz = dialog.getByRole("combobox", { name: "Home time zone" });
  await homeTz.click();
  await homeTz.fill("Pol");

  await assertListboxWithinViewport(page, "create-trip-dark-pol");
  const options = page.getByRole("listbox", { name: "Time zones" }).getByRole("option");
  const firstOptionText = await options.first().textContent();
  assert(
    firstOptionText?.includes("Warsaw, Poland") &&
      firstOptionText?.includes("Europe/Warsaw") &&
      firstOptionText?.includes("UTC+2"),
    `Expected Warsaw, Poland (Europe/Warsaw, UTC+2) first for 'Pol', got: ${firstOptionText}`,
  );
  await inspectLayout(page, "03-create-trip-dark-pol-combobox");

  // Press Escape -> dropdown closes, modal stays open!
  await page.keyboard.press("Escape");
  assert.equal(await page.getByRole("listbox", { name: "Time zones" }).count(), 0);
  assert.equal(await dialog.count(), 1, "Modal must remain open when Escape closes combobox");

  // Clear button -> type "Warszawa" -> Enter selects Europe/Warsaw without submitting form
  await dialog.getByRole("button", { name: "Clear time zone" }).click();
  await homeTz.type("Warszawa");
  await page.getByRole("listbox", { name: "Time zones" }).waitFor();
  await page.keyboard.press("Enter");
  assert.equal(await dialog.count(), 1, "Enter on combobox must not submit modal form");
  assert.equal(await homeTz.inputValue(), "Warsaw, Poland");

  // Save trip and verify IANA persistence
  await dialog.getByRole("checkbox", { name: "Confirm destination and time zone" }).check();
  await dialog.getByRole("button", { name: "Create trip" }).click();
  await page.getByRole("heading", { name: "Warsaw to Tokyo Summer" }).waitFor();
  const savedTrip = [...trips.values()][0]?.trip;
  assert.equal(savedTrip?.homeTimeZone, "Europe/Warsaw");

  // 3. Add an overnight flight using the transportation editor.
  await page.getByRole("button", { name: "Add to Wed, Jul 15, 2026" }).click();
  const dayMenu = page.getByRole("menu", { name: "Add to Wed, Jul 15, 2026" });
  await dayMenu.getByRole("menuitem", { name: "Transportation" }).click();
  await dialog.waitFor();
  await dialog.getByRole("radio", { name: "Plane" }).click();
  const journeyTitle = "LO 79 Warsaw to Narita";
  await dialog.getByLabel("Journey title").fill(journeyTitle);
  await dialog.getByLabel("Departure time (optional)").fill("22:50");
  await dialog.getByLabel("Arrival date").fill("2026-07-16");
  await dialog.getByLabel("Arrival time (optional)").fill("18:30");

  // Search arrival zone by alias "Kyoto" -> Tokyo, Japan (Asia/Tokyo, UTC+9)
  const departureZone = dialog.getByRole("combobox", { name: "Departure time zone" });
  const arrivalZone = dialog.getByRole("combobox", { name: "Arrival time zone" });
  assert.equal(await departureZone.inputValue(), "Warsaw, Poland");
  await arrivalZone.fill("Kyoto");
  await assertListboxWithinViewport(page, "stop-editor-dark-arrival-tz");
  const arrivalFirst = await page
    .getByRole("listbox", { name: "Time zones" })
    .getByRole("option")
    .first()
    .textContent();
  assert(
    arrivalFirst?.includes("Tokyo, Japan") &&
      arrivalFirst?.includes("Asia/Tokyo") &&
      arrivalFirst?.includes("UTC+9"),
    `Expected Tokyo, Japan (Asia/Tokyo, UTC+9) first for 'Kyoto', got: ${arrivalFirst}`,
  );
  await inspectLayout(page, "04-stop-editor-dark-arrival-tz");
  await page.keyboard.press("Enter");
  assert.equal(await arrivalZone.inputValue(), "Tokyo, Japan");

  await dialog.getByRole("combobox", { name: "Departure endpoint" }).fill("Warsaw Chopin Airport (WAW)");
  await dialog.getByRole("combobox", { name: "Arrival endpoint" }).fill("Narita International Airport (NRT)");
  await dialog.getByRole("button", { name: "Add transportation" }).click();
  await page.getByText(journeyTitle, { exact: true }).first().waitFor();
  const segment = [...trips.values()][0]?.transports[0]?.segments[0];
  assert.equal(segment?.departureTimeZone, "Europe/Warsaw");
  assert.equal(segment?.arrivalTimeZone, "Asia/Tokyo");
  assert.equal(segment?.arrivalDate, "2026-07-16");

  await inspectLayout(page, "05-plan-detail-dark");
  await page.getByRole("button", { name: "Hide map" }).click();
  await inspectLayout(page, "06-trip-detail-dark");

  // Link a booking to the journey and verify its reference can be copied.
  await page.getByRole("tab", { name: "Bookings" }).click();
  await page.getByRole("button", { name: "Add", exact: true }).click();
  await page.getByRole("menuitem", { name: /^Reservation/ }).click();
  await dialog.getByLabel("Title", { exact: true }).fill("LOT flight confirmation");
  await dialog.getByLabel("Booking reference").fill("WAW79K");
  await dialog.getByLabel("Provider or subtitle").fill("LOT Polish Airlines");
  await dialog.getByRole("checkbox", { name: new RegExp(journeyTitle) }).check();
  await dialog.getByRole("button", { name: "Save booking" }).click();
  const bookingDetails = page.getByRole("dialog", { name: "Booking details for LOT flight confirmation" });
  await bookingDetails.waitFor();
  await inspectLayout(page, "booking-details-dark");
  await bookingDetails.getByRole("button", { name: "Copy booking reference WAW79K" }).click();
  const copied = await page.evaluate(() => navigator.clipboard.readText());
  assert.equal(copied, "WAW79K");
  const [bookedTrip] = trips.values();
  assert.deepEqual(bookedTrip?.bookings[0]?.transportIds, [bookedTrip?.transports[0]?.id]);
  await bookingDetails.getByRole("button", { name: "Close booking details" }).click();

  await page.getByRole("tab", { name: "Plan" }).click();
  await openSettings();
  await inspectLayout(page, "settings-account");
  await page.getByRole("tab", { name: "Devices" }).click();
  await page.getByText("Pixel 9", { exact: true }).waitFor();
  const sessionsText = await page.getByRole("tabpanel").textContent();
  assert(!sessionsText?.toLowerCase().includes("bearer"));
  await inspectLayout(page, "07-sessions-dark");
  await page.goBack();
  await page.getByRole("button", { name: "Warsaw to Tokyo Summer" }).click();
  await page.getByRole("tablist", { name: "Trip sections" }).waitFor();
  await theme("Light");
  await inspectLayout(page, "08-trip-detail-light");

  // 4. Mobile trip detail and time zone picker verification at 375×812.
  await page.setViewportSize({ width: 375, height: 812 });
  await theme("Dark");
  await page.waitForFunction(() => document.documentElement.dataset.resolvedTheme === "dark");
  await inspectLayout(page, "09-trip-detail-mobile-dark");
  await theme("Light");
  await page.waitForFunction(() => document.documentElement.dataset.resolvedTheme === "light");
  await inspectLayout(page, "10-trip-detail-mobile-light");

  await page.getByRole("heading", { name: "Warsaw to Tokyo Summer" }).getByRole("button").click();
  await dialog.waitFor();
  const mobileHomeTz = dialog.getByRole("combobox", { name: "Home time zone" });
  await mobileHomeTz.click();
  await mobileHomeTz.fill("Sao Paulo");
  await assertListboxWithinViewport(page, "mobile-edit-trip-combobox");
  const saoFirst = await page
    .getByRole("listbox", { name: "Time zones" })
    .getByRole("option")
    .first()
    .textContent();
  assert(
    saoFirst?.includes("São Paulo, Brazil") && saoFirst?.includes("America/Sao_Paulo"),
    `Expected São Paulo, Brazil first for 'Sao Paulo', got: ${saoFirst}`,
  );
  await inspectLayout(page, "11-mobile-combobox-light");

  await page.getByRole("button", { name: "Close dialog" }).click();
  await page.getByRole("button", { name: "Discard changes", exact: true }).click();
  await dialog.waitFor({ state: "hidden" });
  await page.setViewportSize({ width: 320, height: 640 });
  await inspectLayout(page, "12-trip-detail-320px");
  const headerRows = await page.locator(".trip-header").evaluate((header) => {
    const tops = new Set(Array.from(header.querySelectorAll(":scope > *"), (item) => Math.round(item.getBoundingClientRect().top)));
    return tops.size;
  });
  assert(headerRows <= 2, `Trip header should use at most two rows at 320px, got ${headerRows}`);
  const tabsFit = await page.getByRole("tablist", { name: "Trip sections" }).evaluate((tabs) =>
    Array.from(tabs.querySelectorAll("[role=tab]")).every((tab) => {
      const { left, right } = tab.getBoundingClientRect();
      return left >= 0 && right <= window.innerWidth;
    }),
  );
  assert(tabsFit, "All three trip sections should be visible at 320px");

  assert.deepEqual(pageErrors, []);
  console.log("Playwright UX & timezone combobox QA passed.");
} finally {
  await browser.close();
  server.close();
}
