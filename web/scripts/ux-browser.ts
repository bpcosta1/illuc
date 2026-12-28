import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { extname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium, type Page } from "playwright";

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

interface MockTrip {
  id: string;
  title: string;
  description: string | null;
  startDate: string | null;
  endDate: string | null;
  homeTimeZone: string | null;
  revision: number;
  createdAt: string;
  updatedAt: string;
  role: "owner" | "editor" | "viewer";
  memberCount: number;
}

interface MockStop {
  id: string;
  tripId: string;
  dayDate: string;
  position: number;
  category: string;
  title: string;
  start: { date: string; time: string; timeZone?: string | null } | null;
  end: { date: string; time: string; timeZone?: string | null } | null;
  location: { name: string; address?: string | null; latitude?: number | null; longitude?: number | null } | null;
  arrivalLocation: { name: string; address?: string | null; latitude?: number | null; longitude?: number | null } | null;
  notes: string | null;
  bookings: Array<{
    id: string;
    provider?: string | null;
    referenceCode: string;
    url?: string | null;
    notes?: string | null;
  }>;
  createdAt: string;
  updatedAt: string;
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
  const trips = new Map<string, { trip: MockTrip; stops: MockStop[] }>();

  const buildSnapshot = (entry: { trip: MockTrip; stops: MockStop[] }) => {
    const byDay = new Map<string, MockStop[]>();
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
      generatedAt: "2026-07-01T12:00:00Z",
    };
  };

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
        trips: [...trips.values()].map((e) => ({ ...e.trip, stopCount: e.stops.length })),
      });
    }
    if (p === "/api/v1/trips" && method === "POST") {
      const id = `00000000-0000-4000-8000-${String(idSeq++).padStart(12, "0")}`;
      const trip: MockTrip = {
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
      const entry = { trip, stops: [] as MockStop[] };
      trips.set(id, entry);
      return json(buildSnapshot(entry), 201);
    }

    const tripMatch = /^\/api\/v1\/trips\/([^/]+)$/.exec(p);
    if (tripMatch && method === "GET") {
      const entry = trips.get(tripMatch[1]!);
      if (!entry) return json({ code: "not_found", message: "Not found" }, 404);
      return json(buildSnapshot(entry));
    }

    const stopCreateMatch = /^\/api\/v1\/trips\/([^/]+)\/stops$/.exec(p);
    if (stopCreateMatch && method === "POST") {
      const entry = trips.get(stopCreateMatch[1]!);
      if (!entry) return json({ code: "not_found", message: "Not found" }, 404);
      const stop: MockStop = {
        id: `10000000-0000-4000-8000-${String(idSeq++).padStart(12, "0")}`,
        tripId: entry.trip.id,
        dayDate: String(body?.dayDate ?? "2026-07-15"),
        position: entry.stops.length,
        category: String(body?.category ?? "activity"),
        title: String(body?.title ?? ""),
        start: (body?.start as MockStop["start"]) ?? null,
        end: (body?.end as MockStop["end"]) ?? null,
        location: (body?.location as MockStop["location"]) ?? null,
        arrivalLocation: (body?.arrivalLocation as MockStop["arrivalLocation"]) ?? null,
        notes: (body?.notes as string | null) ?? null,
        bookings: ((body?.bookingChanges as {create?: MockStop["bookings"]})?.create ?? []).map((b) => ({
          ...b,
          id: b.id || `20000000-0000-4000-8000-${String(idSeq++).padStart(12, "0")}`,
        })),
        createdAt: "2026-07-01T12:00:00Z",
        updatedAt: "2026-07-01T12:00:00Z",
      };
      entry.stops.push(stop);
      entry.trip.revision += 1;
      return json({ stop, snapshot: buildSnapshot(entry) }, 201);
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

  async function theme(name: "Light" | "Dark") {
    await page.getByRole("button", { name: "Account menu" }).click();
    await page.getByRole("button", { name: "Settings" }).click();
    await page.getByRole("tab", { name: "Appearance" }).click();
    await page.getByRole("button", { name, exact: true }).click();
    await page.waitForFunction(value => document.documentElement.dataset.resolvedTheme === value, name.toLowerCase());
    await inspectLayout(page, "settings-" + name);
    await page.goBack();
  }
  await theme("Dark");

  // 2. Create Trip modal in dark mode -> type "Pol" -> Warsaw, Poland (Europe/Warsaw, UTC+2) first!
  await page.getByRole("button", { name: "New trip" }).first().click();
  const dialog = page.getByRole("dialog");
  await dialog.waitFor();
  await dialog.getByLabel(/Trip name/).fill("Warsaw to Tokyo Summer");
  await dialog.getByLabel(/Start date/).fill("2026-07-15");
  await dialog.getByRole("button", { name: "Choose date" }).last().click();
  const calendar = page.getByRole("grid");
  await calendar.waitFor();
  await inspectLayout(page, "trip-end-calendar-dark");
  await calendar.getByText("18", { exact: true }).click();
  assert.equal(await dialog.getByLabel(/End date/).inputValue(), "2026-07-18");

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
  await page.getByText("Warsaw, Poland").waitFor({state: "attached"});

  // 3. Add an overnight flight using departure & arrival TimeZoneComboboxes
  await page.getByRole("button", { name: /Add stop on .*Jul 15/ }).first().click();
  await dialog.waitFor();
  if (await dialog.getByText("Enter manually").isVisible()) await dialog.getByText("Enter manually").click();
  await dialog.getByRole("radio", { name: "Flight" }).click();
  await dialog.getByLabel(/Stop title/).fill("LO 79 Warsaw to Narita");
  await dialog.getByLabel(/Include departure time/).check();
  const timeInputs = dialog.getByLabel("Local time");
  await timeInputs.nth(0).fill("22:50");

  await dialog.getByLabel(/Include arrival time/).check();
  await dialog.getByRole("button", { name: "Set arrival +1 day" }).click();
  await timeInputs.nth(1).fill("18:30");

  // Search arrival zone by alias "Kyoto" -> Tokyo, Japan (Asia/Tokyo, UTC+9)
  const stopTzInputs = dialog.getByRole("combobox", { name: "Time zone" });
  assert.equal(await stopTzInputs.nth(0).inputValue(), "Warsaw, Poland");
  await stopTzInputs.nth(1).scrollIntoViewIfNeeded();
  await stopTzInputs.nth(1).click();
  await stopTzInputs.nth(1).fill("Kyoto");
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
  assert.equal(await stopTzInputs.nth(1).inputValue(), "Tokyo, Japan");

  await dialog.getByLabel(/Departure place name/).fill("Warsaw Chopin Airport (WAW)");
  await dialog.getByLabel(/Arrival place name/).fill("Narita International Airport (NRT)");
  await dialog.getByRole("button", { name: "Add booking" }).click();
  await dialog.getByLabel(/Reference code/).fill("WAW79K");
  await dialog.getByLabel(/Provider/).fill("LOT Polish Airlines");
  await dialog.getByRole("button", { name: /^Add to / }).click();

  await page.locator(".plan-stop-title").filter({ hasText: "LO 79 Warsaw to Narita" }).waitFor();
  await inspectLayout(page, "05-plan-detail-dark");
  await page.getByRole("button", { name: "Hide map" }).click();
  await inspectLayout(page, "06-trip-detail-dark");

  // Copy booking code works
  await page.getByRole("button", { name: "Copy booking reference WAW79K" }).click();
  const copied = await page.evaluate(() => navigator.clipboard.readText());
  assert.equal(copied, "WAW79K");

  await page.getByRole("button", { name: "Account menu" }).click();
  await page.getByRole("button", { name: "Settings" }).click();
  await inspectLayout(page, "settings-account");
  await page.getByRole("tab", { name: "Devices" }).click();
  const sessionsText = await page.getByRole("tabpanel").textContent();
  assert(!sessionsText?.toLowerCase().includes("bearer"));
  await inspectLayout(page, "07-sessions-dark");
  await page.goBack();
  await theme("Light");
  await inspectLayout(page, "08-trip-detail-light");

  // 4. Mobile 375x812 verification (trip detail + edit trip combobox + stop editor combobox)
  await page.setViewportSize({ width: 375, height: 812 });
  await theme("Dark");
  await page.waitForFunction(() => document.documentElement.dataset.resolvedTheme === "dark");
  await inspectLayout(page, "09-trip-detail-mobile-dark");
  await theme("Light");
  await page.waitForFunction(() => document.documentElement.dataset.resolvedTheme === "light");
  await inspectLayout(page, "10-trip-detail-mobile-light");

  await page.getByRole("button", { name: "Edit trip" }).click();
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
