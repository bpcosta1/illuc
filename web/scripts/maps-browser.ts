import assert from "node:assert/strict";
import { checkPlannerLayout } from "./planner-browser";
import { checkExploreLayout } from "./explore-browser";
import { createServer } from "node:http";
import { mkdir, readFile } from "node:fs/promises";
import { extname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium, type Page } from "playwright";
import type { StyleSpecification } from "maplibre-gl";
import type {
  CalculatedRoute, CreateTripRequest, ItineraryStop, MapsConfig, PinnedLocation, RouteRequest, SavedPlace, SavedRoute, TripSnapshot, UpdateTripRequest,
} from "../src/api/types";

const dist = fileURLToPath(new URL("../dist/", import.meta.url));
const screenshots = process.env.ILLUC_SCREENSHOTS;
const firstDay = "2027-05-10";
const secondDay = "2027-05-11";
const timestamp = "2027-01-01T10:00:00Z";
const defaultTiles = "https://tiles.openfreemap.org/styles/liberty";
const openFreeMapCredits = [
  ["OpenFreeMap", "https://openfreemap.org/"],
  ["© OpenMapTiles", "https://openmaptiles.org/"],
  ["© OpenStreetMap contributors", "https://www.openstreetmap.org/copyright"],
] as const;
const attribution = ["Powered by Geoapify", "© OpenStreetMap contributors"];
const mime: Record<string, string> = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".webp": "image/webp" };

const points: Record<string, PinnedLocation> = {
  gate: { name: "Castle Gate", longitude: 21.008, latitude: 52.249 },
  museum: { name: "City Museum", longitude: 21.026, latitude: 52.249 },
  cafe: { name: "Old Town Café", longitude: 21.011, latitude: 52.245 },
  hotel: { name: "Riverside Hotel", longitude: 21.035, latitude: 52.239 },
  garden: { name: "Botanical Garden", longitude: 21.026, latitude: 52.225 },
};
const discovered: PinnedLocation = {
  name: "Riverside Bakery", address: "3 River Street", longitude: 21.023, latitude: 52.252,
  metadata: { sourceId: "bakery", source: "Geoapify", attribution, category: "food", timeZone: "Europe/Warsaw" },
};

const replacementDestination: PinnedLocation = {
  name: "Royal Łazienki", address: "Warsaw", longitude: 21.035, latitude: 52.215,
  metadata: { sourceId: "park", source: "Geoapify", attribution },
};

function fixtureStop(id: string, position: number, date: string): ItineraryStop {
  return {
    id, tripId: "weekend", dayDate: date, position, category: "activity", title: points[id]!.name, location: points[id],
    bookings: id === "hotel" ? [{ id: "booking", referenceCode: "RIVER25" }] : [],
    start: id === "gate" ? { date, time: "09:00", timeZone: "Europe/Warsaw" } : null,
    createdAt: timestamp, updatedAt: timestamp,
  };
}

function fixtureSnapshot(): TripSnapshot {
  return {
    trip: {
      id: "weekend", title: "A weekend in Warsaw", homeTimeZone: "Europe/Warsaw",
      startDate: firstDay, endDate: secondDay, revision: 1, createdAt: timestamp, updatedAt: timestamp,
      role: "owner", memberCount: 3,
    },
    days: [
      { date: firstDay, stops: ["gate", "museum", "cafe", "hotel"].map((item, index) => fixtureStop(item, index, firstDay)) },
      { date: secondDay, stops: [fixtureStop("garden", 0, secondDay)] },
    ],
    savedPlaces: [], savedRoutes: [], generatedAt: timestamp, snapshotVersion: 1,
  };
}

const mapStyle: StyleSpecification = {
  version: 8,
  sources: {
    city: {
      type: "geojson", attribution: "Local cartography fixture",
      data: {
        type: "FeatureCollection",
        features: [
          { type: "Feature", properties: { kind: "water" }, geometry: {
            type: "LineString", coordinates: [[21.08, 52.19], [21.045, 52.23], [21.028, 52.247], [21.014, 52.279], [21.01, 52.31]],
          } },
          { type: "Feature", properties: { kind: "park" }, geometry: { type: "Polygon", coordinates: [
            [[20.992, 52.227], [21.004, 52.225], [21.01, 52.238], [20.998, 52.239], [20.992, 52.227]],
          ] } },
          { type: "Feature", properties: { kind: "poi", name_en: "Copernicus Science Centre", subclass: "science_museum", class: "museum" }, geometry: {
            type: "Point", coordinates: [21.026, 52.237],
          } },
          ...Array.from({ length: 16 }, (_, index) => {
            const lng = 20.966 + index * 0.006;
            const lat = 52.198 + index * 0.005;
            return [
              { type: "Feature" as const, properties: { kind: "road" }, geometry: { type: "LineString" as const, coordinates: [[lng, 52.193], [lng + 0.009, 52.29]] } },
              { type: "Feature" as const, properties: { kind: "road" }, geometry: { type: "LineString" as const, coordinates: [[20.96, lat], [21.081, lat + 0.008]] } },
            ];
          }).flat(),
        ],
      },
    },
  },
  layers: [
    { id: "land", type: "background", paint: { "background-color": "#eeeee3" } },
    { id: "parks", type: "fill", source: "city", filter: ["==", ["get", "kind"], "park"], paint: { "fill-color": "#c7dfbe" } },
    { id: "roads", type: "line", source: "city", filter: ["==", ["get", "kind"], "road"], paint: { "line-color": "#fffdf1", "line-width": 3 } },
    { id: "river", type: "line", source: "city", filter: ["==", ["get", "kind"], "water"], paint: { "line-color": "#a8d1d9", "line-width": 25 } },
    { id: "poi_r1", type: "circle", source: "city", filter: ["==", ["get", "kind"], "poi"], paint: { "circle-radius": 10, "circle-color": "#7b4f2c" } },
  ],
};

function plannedRoute(stops: Pick<ItineraryStop, "location">[], order: number[], durationSeconds: number): CalculatedRoute {
  const links = order.slice(1).map((toIndex, index) => {
    const from = stops[order[index]!]!.location!;
    const to = stops[toIndex]!.location!;
    return [[from.longitude!, from.latitude!], [to.longitude!, from.latitude!], [to.longitude!, to.latitude!]];
  });
  return {
    order, geometry: { type: "MultiLineString", coordinates: links }, attribution,
    legs: order.slice(1).map((toIndex, index) => ({
      fromIndex: order[index]!, toIndex, durationSeconds: durationSeconds / 3, distanceMeters: 900,
    })),
    durationSeconds, distanceMeters: 2700,
  };
}

const server = createServer(async (request, response) => {
  const path = new URL(request.url ?? "/", "http://localhost").pathname;
  const file = path.startsWith("/assets/") ? resolve(dist, `.${path}`) : join(dist, "index.html");
  if (!file.startsWith(dist)) { response.writeHead(404).end(); return; }
  try {
    response.writeHead(200, { "Content-Type": mime[extname(file)] ?? "application/octet-stream" });
    response.end(await readFile(file));
  } catch {
    response.end();
  }
});
await new Promise<void>((ready) => server.listen(0, "127.0.0.1", ready));
const address = server.address();
assert(address && typeof address !== "string");
const origin = `http://127.0.0.1:${address.port}`;
const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
if (screenshots) await mkdir(screenshots, { recursive: true });

async function screenshot(page: Page, name: string) {
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), `Overflow in ${name}`);
  if (screenshots) await page.screenshot({ path: join(screenshots, `${name}.png`), animations: "disabled" });
}

async function openSavedPlace(page: Page, name: string) {
  await page.getByRole("combobox", { name: "Search places" }).click();
  await page.getByRole("option", {name: new RegExp(name)}).click();
}

type Basemap = "openfreemap" | "custom" | "disabled" | "broken" | "webgl";

async function setup({ providerEnabled = false, basemap = "custom", phone = false, initialDestination, realOpenFreeMap = false, title = "A weekend in Warsaw" }: {
  providerEnabled?: boolean; basemap?: Basemap; phone?: boolean; initialDestination?: PinnedLocation; realOpenFreeMap?: boolean; title?: string;
}) {
  const context = await browser.newContext({
    viewport: phone ? { width: 390, height: 844 } : { width: 1440, height: 940 },
    hasTouch: phone, isMobile: phone, colorScheme: phone || realOpenFreeMap ? "dark" : "light", serviceWorkers: "block",
  });
  await context.addInitScript((disableWebGl) => {
    localStorage.setItem("illuc.sessionToken", "fixture-session");
    if (disableWebGl) {
      const original = HTMLCanvasElement.prototype.getContext;
      HTMLCanvasElement.prototype.getContext = function (this: HTMLCanvasElement, type: string, ...args: unknown[]) {
        if (type.startsWith("webgl")) return null;
        return Reflect.apply(original, this, [type, ...args]);
      } as typeof original;
    }
  }, basemap === "webgl");
  let snapshot = fixtureSnapshot();
  snapshot.trip.title = title;
  if (initialDestination) snapshot.trip.destination = initialDestination;
  let created: TripSnapshot | undefined;
  let simulateConflict = false;
  let limitSearch = false;
  let delayedRoute: Promise<void> | undefined;
  const routeRequests: RouteRequest[] = [];
  const lookups: URL[] = [];
  const outside: string[] = [];
  const allowedExternal: string[] = [];
  let styleLoads = 0;
  let latestRevisionRead = 0;
  const errors: Error[] = [];
  const caps: MapsConfig["capabilities"] = {
    geocoding: providerEnabled, autocomplete: providerEnabled, reverseGeocoding: providerEnabled, places: providerEnabled, placeDetails: providerEnabled,
    routing: providerEnabled, optimizationPreview: providerEnabled, manualPins: true, savedPlaces: true, savedRoutes: true,
  };
  const page = await context.newPage();
  page.setDefaultTimeout(7500);
  if (realOpenFreeMap) {
    page.on("request", (request) => {
      try {
        if (new URL(request.url()).origin === "https://tiles.openfreemap.org") allowedExternal.push(request.url());
      } catch { /* Local or data URL. */ }
    });
  }
  if (process.env.ILLUC_DEBUG_MAPS) {
    page.on("console", (message) => console.log(message.type(), message.text()));
    page.on("requestfailed", (request) => console.log(request.url(), request.failure()?.errorText));
  }
  page.on("pageerror", (error) => errors.push(error));
  await context.route("**/*", async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const p = url.pathname;
    const method = request.method();
    const json = (body: unknown, status = 200, headers?: Record<string, string>) => route.fulfill({ json: body, status, headers });

    if (realOpenFreeMap && url.origin === "https://tiles.openfreemap.org") {
      return route.continue();
    }
    const bundledStyle = !realOpenFreeMap && p.startsWith("/assets/map-index-light-");
    if (bundledStyle || url.href === defaultTiles || p === "/map-fixture.json") {
      styleLoads++;
      assert.equal(request.headers().authorization, undefined);
      if (basemap === "broken") return json({ message: "Invalid style" }, 503);
      const style = bundledStyle || url.href === defaultTiles ? {
        ...mapStyle,
        sources: {
          city: {
            ...mapStyle.sources.city,
            attribution: openFreeMapCredits.map(([label, href]) => {
              const prefix = label.startsWith("© OpenStreetMap") ? "Data from " : "";
              return `${prefix}<a href="${href}">${label}</a>`;
            }).join(" "),
          },
        },
      } : mapStyle;
      return json(style, 200, { "Access-Control-Allow-Origin": "*" });
    }
    if (url.origin !== origin) {
      outside.push(url.href);
      return route.abort();
    }
    if (!p.startsWith("/api/v1/")) return route.continue();
    if (p === "/api/v1/info") return json({ name: "Illuc", version: "0.1.0", apiVersions: ["v1"], authMode: "accounts", singleHousehold: false, needsSetup: false, registrationMode: "invite_only" });
    assert.equal(request.headers().authorization, "Bearer fixture-session");
    if (p === "/api/v1/auth/session") {
      return json({
        sessionId: "fixture", deviceName: "Chromium", createdAt: timestamp, lastUsedAt: timestamp, current: true,
        user: { id: "u-fixture", username: "admin", displayName: "Admin", role: "admin", status: "active", createdAt: timestamp },
      });
    }
    if (p === "/api/v1/trips/weekend/tickets" && method === "GET") return json({ tickets: [] });
    if (p === "/api/v1/trips/weekend/members") {
      return json({
        tripId: "weekend",
        myRole: "owner",
        members: ["Mia Costa", "Jo Silva", "Ana Lopes"].map((displayName, i) => ({
          user: { displayName, username: "member" + i, id: "member" + i }, role: i ? "editor" : "owner", joinedAt: timestamp,
        })),
        pendingInvitations: [],
        tripInvitations: [],
      });
    }
    if (p === "/api/v1/trips") {
      if (method === "POST") {
        const { destination, ...details } = request.postDataJSON() as CreateTripRequest;
        created = {
          trip: {
            ...details, ...(destination && { destination }),
            id: "new-trip", revision: 1, createdAt: timestamp, updatedAt: timestamp,
            role: "owner", memberCount: 1,
          },
          days: [], savedPlaces: [], savedRoutes: [], snapshotVersion: 1, generatedAt: timestamp,
        };
        return json(created, 201);
      }
      return json({ trips: [
        { ...snapshot.trip, stopCount: snapshot.days.flatMap((day) => day.stops).length },
        ...(created ? [{ ...created.trip, stopCount: 0 }] : []),
      ] });
    }
    if (p === "/api/v1/trips/new-trip" && created) {
      if (method === "GET") return json(created);
      if (method === "PATCH") {
        const { expectedRevision, destination, ...details } = request.postDataJSON() as UpdateTripRequest;
        const { destination: existing, ...trip } = created.trip;
        assert.equal(expectedRevision, trip.revision);
        const nextDestination = destination === undefined ? existing : destination;
        created.trip = {
          ...trip, ...details, revision: trip.revision + 1,
          ...(nextDestination && { destination: nextDestination }),
        };
        return json(created);
      }
    }
    if (p === "/api/v1/trips/weekend") {
      if (method === "GET") {
        latestRevisionRead = snapshot.trip.revision;
        return json(snapshot);
      }
    }
    if (p === "/api/v1/maps/config") {
      const style: MapsConfig["style"] = basemap === "disabled" ? { mode: "disabled", attribution: [] } :
        basemap === "openfreemap" ? { mode: "openfreemap", url: defaultTiles, attribution: ["OpenFreeMap", "© OpenMapTiles", "© OpenStreetMap contributors"] } :
          { mode: "custom", url: "/map-fixture.json", attribution: ["Warsaw local style"] };
      return json({ style, capabilities: caps });
    }
    if (p.startsWith("/api/v1/maps/")) {
      lookups.push(url);
      assert(providerEnabled, "Keyless workflow made a provider call");
      assert.equal(url.searchParams.has("apiKey"), false);
      if (p.endsWith("detail")) return json(discovered);
      if (p.endsWith("reverse")) return json({ results: [discovered] });
      if (p.endsWith("places")) {
        assert.equal(url.searchParams.get("category"), "food");
        assert(Number(url.searchParams.get("east")) > Number(url.searchParams.get("west")));
        return json({ results: [discovered] });
      }
      if (url.searchParams.get("q") === "Bakery") {
        return json({ results: [discovered, { ...replacementDestination, name: "Old Town Bakery", address: "12 Market Square" }] });
      }
      if (url.searchParams.get("q") === "Royal") return json({ results: [replacementDestination] });
      if (limitSearch) return json({ code: "rate_limited", message: "Throttled." }, 429, { "Retry-After": "30" });
      if (url.searchParams.get("q") === "Slow") {
        await new Promise((ready) => setTimeout(ready, 850));
        return json({ results: [{ ...discovered, name: "Stale result" }] }).catch(() => undefined);
      }
      return json({ results: [discovered] });
    }
    const body = request.postDataJSON() ?? {};
    const allStops = snapshot.days.flatMap((day) => day.stops);
    const resolveWaypoints = (payload: RouteRequest) => payload.waypoints.map((point) => {
      const match = allStops.find((stop) => point.stopId
        ? stop.id === point.stopId
        : stop.location?.longitude === point.longitude && stop.location?.latitude === point.latitude);
      assert(match, "Unknown route endpoint");
      return match;
    });
    if (p === "/api/v1/routes") {
      assert(providerEnabled);
      const payload: RouteRequest = body;
      const stops = payload.tripId ? resolveWaypoints(payload) : payload.waypoints.map((waypoint) => {
        assert(waypoint.latitude != null && waypoint.longitude != null && !waypoint.stopId);
        return { location: { name: "Route point", latitude: waypoint.latitude, longitude: waypoint.longitude } };
      });
      if (payload.tripId) {
        routeRequests.push(payload);
        assert.equal(payload.expectedRevision, snapshot.trip.revision);
      } else {
        assert.equal(payload.optimize, false);
      }
      const duration = { walking: 1260, cycling: 720, driving: 480 }[body.mode as RouteRequest["mode"]];
      const result = plannedRoute(stops, stops.map((_, index) => index), duration);
      const reply = {
        route: result,
        optimizationPreview: body.optimize ? plannedRoute(stops, [0, 2, 1, 3], 960) : undefined,
        tripRevision: snapshot.trip.revision,
      };
      if (delayedRoute) {
        const delay = delayedRoute;
        delayedRoute = undefined;
        await delay;
        return json(reply).catch(() => undefined);
      }
      return json(reply);
    }
    const revision = method === "DELETE" ? Number(request.headers()["if-match"]?.match(/rev-(\d+)/)?.[1]) : body.expectedRevision;
    if (simulateConflict) {
      simulateConflict = false;
      snapshot.trip.revision++;
    }
    if (revision !== snapshot.trip.revision) {
      return json({ code: "stale_revision", message: "Trip changed.", expectedRevision: revision, currentRevision: snapshot.trip.revision }, 409);
    }
    snapshot = { ...snapshot, trip: { ...snapshot.trip, revision: snapshot.trip.revision + 1 } };
    if (p === "/api/v1/trips/weekend/travel-legs" && method === "PUT") {
      const { fromEndpoint, toEndpoint, mode, manualDurationMinutes } = body;
      assert(fromEndpoint.startsWith("stop:") && toEndpoint.startsWith("stop:"));
      assert.notEqual(fromEndpoint, toEndpoint);
      snapshot.travelLegPreferences = [
        ...(snapshot.travelLegPreferences ?? []).filter((item) =>
          item.fromEndpoint !== fromEndpoint || item.toEndpoint !== toEndpoint),
        { fromEndpoint, toEndpoint, mode, manualDurationMinutes, updatedAt: timestamp },
      ];
      return json(snapshot);
    }
    if (p.endsWith("/saved-routes") && method === "POST") {
      const stops = resolveWaypoints(body.route);
      const savedRoute: SavedRoute = {
        id: "route-1", tripId: snapshot.trip.id, name: body.name, mode: body.route.mode,
        waypoints: stops.map((stop) => ({ stopId: stop.id, latitude: stop.location!.latitude!, longitude: stop.location!.longitude!, fixed: false })),
        route: plannedRoute(stops, stops.map((_, index) => index), 1260), createdAt: timestamp,
      };
      snapshot.savedRoutes = [savedRoute];
      return json({ savedRoute, snapshot }, 201);
    }
    if (p.endsWith("/saved-routes/route-1") && method === "DELETE") {
      snapshot.savedRoutes = [];
      return json(snapshot);
    }
    if (p.endsWith("/saved-places") && method === "POST" || p.endsWith("/saved-places/place-1") && method === "PUT") {
      const savedPlace: SavedPlace = {
        id: "place-1", tripId: snapshot.trip.id, location: body.location, notes: body.notes,
        createdAt: timestamp, updatedAt: timestamp,
      };
      snapshot.savedPlaces = [savedPlace];
      return json({ savedPlace, snapshot }, method === "POST" ? 201 : 200);
    }
    if (p.endsWith("/saved-places/place-1") && method === "DELETE") {
      snapshot.savedPlaces = [];
      return json(snapshot);
    }
    if (p.endsWith("/stops/reorder")) {
      const day = snapshot.days.find((item) => item.date === body.dayDate)!;
      day.stops = body.stopIds.map((id: string, position: number) => ({ ...allStops.find((stop) => stop.id === id)!, position }));
      return json(snapshot);
    }
    if (p.endsWith("/add-to-itinerary") || p.endsWith("/stops")) {
      const day = snapshot.days.find((item) => item.date === body.dayDate)!;
      const place = p.endsWith("/add-to-itinerary") ? snapshot.savedPlaces![0] : undefined;
      const loc = place?.location ?? body.location;
      const stop: ItineraryStop = {
        id: "new-stop", tripId: "weekend", dayDate: day.date, position: body.position ?? day.stops.length, title: place?.location.name ?? body.title,
        start: body.start, durationMinutes: body.durationMinutes,
        location: loc, category: "other", bookings: [], notes: body.copyNotes ? place?.notes : body.notes, savedPlaceId: place?.id ?? body.savedPlaceId, createdAt: timestamp, updatedAt: timestamp,
      };
      day.stops.splice(stop.position, 0, stop);
      day.stops.forEach((item, index) => { item.position = index; });
      return json({ stop, snapshot }, 201);
    }
    if (p.endsWith("/move") && method === "POST") {
      const stop = allStops.find(item => p.endsWith("/" + item.id + "/move"))!;
      const destination = snapshot.days.find(day => day.date === body.targetDayDate)!;
      for (const day of snapshot.days) day.stops = day.stops.filter(item => item !== stop);
      if (body.clearTimes) {
        stop.start = null;
        stop.end = null;
      } else if (stop.start) stop.start.date = destination.date;
      stop.dayDate = destination.date;
      destination.stops.splice(body.targetPosition ?? destination.stops.length, 0, stop);
      for (const day of snapshot.days) day.stops.forEach((item, index) => { item.position = index; });
      return json(snapshot);
    }
    if (p.includes("/stops/") && method === "PATCH" && body.position !== undefined) {
      const stop = allStops.find(item => p.endsWith("/" + item.id))!;
      const destination = snapshot.days.find(day => day.date === body.dayDate)!;
      for (const day of snapshot.days) day.stops = day.stops.filter(item => item !== stop);
      Object.assign(stop, { dayDate: body.dayDate ?? stop.dayDate });
      if ("start" in body) stop.start = body.start;
      if ("end" in body) stop.end = body.end;
      destination.stops.splice(body.position, 0, stop);
      for (const day of snapshot.days) day.stops.forEach((item, index) => { item.position = index; });
      return json({ stop, snapshot });
    }
    if (p.endsWith("/stops/museum") && method === "PATCH") {
      const stop = allStops.find((item) => item.id === "museum")!;
      if ("location" in body) stop.location = body.location;
      if ("title" in body) stop.title = body.title;
      return json({ stop, snapshot });
    }
    return json({ code: "not_found", message: `Unhandled ${method} ${p}` }, 404);
  });
  await page.goto(`${origin}/trips/weekend`);
  await page.getByRole("heading", { name: title, exact: true }).waitFor();
  return {
    context, page, errors, lookups, outside, allowedExternal, routeRequests,
    snapshot: () => snapshot,
    created: () => created,
    styleLoads: () => styleLoads,
    latestRevisionRead: () => latestRevisionRead,
    conflict: () => { simulateConflict = true; },
    limit: () => { limitSearch = true; },
    delayRoute: () => {
      let release = () => {};
      delayedRoute = new Promise<void>((resolve) => { release = resolve; });
      return release;
    },
  };
}

try {
  for (const phone of [false, true]) {
    const fixture = await setup({ phone, providerEnabled: true });
    await checkPlannerLayout(fixture.page, phone, fixture.snapshot(), screenshot);
    assert.deepEqual(fixture.errors, []);
    assert.deepEqual(fixture.outside, []);
    await fixture.context.close();
  }
  for (const phone of [false, true]) {
    const fixture = await setup({ phone, providerEnabled: true, initialDestination: points.gate });
    await checkExploreLayout(fixture.page, phone, discovered, points.garden!, fixture.snapshot(), screenshot);
    assert.deepEqual(fixture.errors, []);
    assert.deepEqual(fixture.outside, []);
    await fixture.context.close();
  }

  const dragging = await setup({});
  const planner = dragging.page;
  const rows = planner.locator(".plan-stop-row");
  const gate = planner.locator("#itinerary-stop-gate .plan-stop-main");
  const membersControl = planner.getByRole("button", { name: /^Trip members/ });
  await membersControl.click();
  const membersDialog = planner.getByRole("dialog", { name: "Trip members", exact: true });
  for (const name of ["Mia Costa", "Jo Silva", "Ana Lopes"]) {
    await membersDialog.getByText(name, { exact: true }).waitFor();
  }
  await membersDialog.getByRole("button", { name: "Close members" }).click();
  await gate.hover();
  await screenshot(planner, "stop-hover");
  await planner.mouse.down();
  const dayTwo = planner.locator(`[data-preview-day="${secondDay}"]`);
  await dayTwo.hover();
  await rows.filter({ hasText: "Botanical Garden" }).waitFor();
  await planner.keyboard.press("Escape");
  await planner.mouse.up();
  await gate.waitFor();
  assert.equal(dragging.snapshot().trip.revision, 1);

  await gate.hover();
  await planner.mouse.down();
  const museum = (await rows.nth(1).boundingBox())!;
  await planner.mouse.move(museum.x + 70, museum.y + museum.height * .75, { steps: 6 });
  await planner.locator("[data-drop-before]").waitFor();
  await planner.mouse.up();
  await planner.locator('[data-revision="2"]').waitFor();
  assert.deepEqual(dragging.snapshot().days[0]!.stops.map(stop => stop.id), ["museum", "gate", "cafe", "hotel"]);
  assert.equal(dragging.snapshot().days[0]!.stops[1]!.start?.time, "09:00");
  assert.equal(dragging.snapshot().days[0]!.stops[1]!.end ?? null, null);

  await gate.hover();
  await planner.mouse.down();
  await dayTwo.hover();
  await rows.filter({ hasText: "Botanical Garden" }).waitFor();
  const garden = (await rows.first().boundingBox())!;
  await planner.mouse.move(garden.x + 80, garden.y + 14);
  await planner.locator("[data-drop-before]").waitFor();
  await screenshot(planner, "stop-drag");
  await planner.mouse.up();
  await planner.getByRole("button", { name: "Move stop", exact: true }).click();
  await planner.locator('[data-revision="3"]').waitFor();
  assert.deepEqual(dragging.snapshot().days[1]!.stops.map(stop => stop.id), ["gate", "garden"]);
  assert.equal(await dayTwo.getAttribute("aria-current"), "page");
  await planner.getByRole("button", { name: "Hide map" }).click();
  await gate.hover();
  await planner.mouse.down();
  await planner.locator(`[data-preview-day="${firstDay}"]`).hover();
  await rows.filter({ hasText: "City Museum" }).waitFor();
  await rows.filter({ hasText: "Old Town Café" }).hover();
  await planner.mouse.up();
  await planner.getByRole("button", { name: "Move stop", exact: true }).click();
  await planner.locator('[data-revision="4"]').waitFor();
  assert.deepEqual(dragging.snapshot().days[0]!.stops.map(stop => stop.id), ["museum", "gate", "cafe", "hotel"]);
  assert.deepEqual(dragging.errors, []);
  await dragging.context.close();

  const keyless = await setup({ basemap: "openfreemap" });
  const { page } = keyless;
  const map = page.getByRole("region", { name: "Trip map planner" });
  const leftPanel = map.getByRole("complementary", { name: "Days" });
  const divider = map.getByRole("separator", { name: "Resize side panel and map" });
  const panelWidth = async () => Number(await divider.getAttribute("aria-valuenow"));
  await divider.waitFor();
  const originalWidth = await panelWidth();
  await divider.press("ArrowRight");
  assert(await panelWidth() > originalWidth, "The keyboard did not widen the Plan panel");
  await divider.press("ArrowLeft");
  assert.equal(await panelWidth(), originalWidth);
  assert.equal(await map.getByRole("complementary", { name: "Places and explore" }).count(), 0);
  await map.getByRole("button", { name: "Fit pins" }).waitFor().catch(async (error: unknown) => {
    console.error(await map.innerText(), keyless.styleLoads(), keyless.errors);
    await screenshot(page, "maps-load-failure");
    throw error;
  });
  for (const [label, href] of openFreeMapCredits) {
    const link = map.getByRole("link", { name: label, exact: true });
    await link.waitFor();
    assert.equal(await link.getAttribute("href"), href);
  }
  const credits = map.locator(".plan-map-credits");
  const creditsToggle = credits.locator("summary");
  await creditsToggle.click();
  await map.getByRole("link", { name: /OSM Liberty style license/i }).waitFor();
  await creditsToggle.click();
  await leftPanel.getByRole("button", { name: /All days/ }).click();
  for (const point of Object.values(points)) {
    await map.getByRole("button", { name: `Map pin for ${point.name}`, exact: true }).waitFor();
  }
  await screenshot(page, "maps-desktop-keyless");

  // Clickable map POI on OpenFreeMap canvas in keyless mode (zero external requests)
  const keylessCanvas = map.locator(".maplibregl-canvas");
  const canvasBox = (await keylessCanvas.boundingBox())!;
  const museumBox = (await map.getByRole("button", { name: "Map pin for City Museum", exact: true }).boundingBox())!;
  const gardenBox = (await map.getByRole("button", { name: "Map pin for Botanical Garden", exact: true }).boundingBox())!;
  const initialPoiPos = {
    x: Math.round((museumBox.x + museumBox.width / 2 + gardenBox.x + gardenBox.width / 2) / 2 - canvasBox.x),
    y: Math.round((museumBox.y + museumBox.height / 2 + gardenBox.y + gardenBox.height / 2) / 2 - canvasBox.y),
  };
  await keylessCanvas.click({ position: initialPoiPos, force: true });
  const poiInspector = map.getByRole("region", { name: "Selected place details" });
  await poiInspector.getByText("Copernicus Science Centre", { exact: true }).waitFor();
  await poiInspector.getByText("Sights", { exact: true }).waitFor();
  await poiInspector.getByText("Science museum", { exact: true }).waitFor();
  const poiPin = map.getByRole("button", { name: "Map pin for Copernicus Science Centre", exact: true });
  await poiPin.waitFor();
  assert(await poiPin.evaluate((el) => el.classList.contains("map-marker--poi")),
    "Selected POI must use the teardrop POI marker style");
  assert.equal(await poiPin.getAttribute("data-name"), "Copernicus Science Centre");
  assert.equal(await poiInspector.locator("img").count(), 0);
  await poiInspector.locator('[data-category="sights"] svg').waitFor();
  assert.equal(await poiPin.getAttribute("data-poi-symbol"), "museum",
    "Selected POI marker must show the matching category icon");
  const inspectorBox = await poiInspector.boundingBox();
  const creditsBox = await credits.boundingBox();
  assert(inspectorBox && creditsBox && inspectorBox.y + inspectorBox.height < creditsBox.y,
    "Place details must leave the map attribution and route legend unobstructed");
  for (const [label] of openFreeMapCredits) {
    assert.equal(await map.getByRole("link", { name: label, exact: true }).count(), 1);
  }
  const cameraBefore = await map.locator(".map-viewport").getAttribute("data-map-center");
  const zoomBefore = await map.locator(".map-viewport").getAttribute("data-map-zoom");
  await screenshot(page, "maps-poi-selected");
  await poiInspector.getByRole("button", { name: "Add to day", exact: true }).click();
  const dayMenu = poiInspector.getByRole("menu", { name: "Choose itinerary day" });
  await dayMenu.getByRole("menuitem", { name: /Day 2/ }).waitFor();
  await screenshot(page, "maps-poi-day-menu");
  await page.keyboard.press("Escape");
  await dayMenu.waitFor({ state: "hidden" });
  await poiInspector.getByRole("button", { name: "Save place", exact: true }).click();
  const savedBookmark = poiInspector.getByRole("button", { name: "Saved", exact: true });
  await savedBookmark.waitFor();
  assert.equal(await savedBookmark.getAttribute("aria-pressed"), "true");
  assert.equal(keyless.snapshot().savedPlaces?.[0]?.location.name, "Copernicus Science Centre");
  const cameraAfter = await map.locator(".map-viewport").getAttribute("data-map-center");
  const zoomAfter = await map.locator(".map-viewport").getAttribute("data-map-zoom");
  assert.equal(cameraAfter, cameraBefore, "Map center changed after saving a POI");
  assert.equal(zoomAfter, zoomBefore, "Map zoom changed after saving a POI");
  await poiInspector.getByRole("button", { name: "Add to day" }).click();
  await dayMenu.waitFor();
  await page.keyboard.press("Escape");
  await dayMenu.waitFor({ state: "hidden" });
  await savedBookmark.click();
  await poiInspector.getByRole("button", { name: "Save place", exact: true }).waitFor();
  assert.equal(keyless.snapshot().savedPlaces?.length, 0);
  await poiInspector.getByRole("button", { name: "Close details" }).click();
  await poiInspector.waitFor({ state: "hidden" });

  // Collapsing and expanding floating side panels
  await map.getByRole("button", { name: "Collapse Days panel" }).click();
  await map.getByRole("button", { name: "Expand Days panel" }).waitFor();
  await map.getByRole("button", { name: "Expand Days panel" }).click();

  // Tickets tab, removal of Transport filter, Trip settings modal, Edit trip via title, and returning to the map.
  await page.getByRole("tab", { name: "Bookings", exact: true }).click();
  await page.getByText("RIVER25", { exact: true }).waitFor();
  await page.getByRole("tab", { name: "Plan", exact: true }).click();
  assert.equal(await leftPanel.getByRole("button", { name: "Transport", exact: true }).count(), 0);
  await page.getByRole("button", { name: "Trip settings", exact: true }).click();
  await page.getByRole("dialog", { name: "Trip settings" }).waitFor();
  await page.getByRole("button", { name: "Close dialog" }).click();
  await page.getByRole("button", { name: "A weekend in Warsaw", exact: true }).click();
  await page.getByRole("button", { name: "Delete trip", exact: true }).waitFor();
  await page.getByRole("button", { name: "Close dialog" }).click();
  await map.getByRole("button", { name: "Hide map" }).click();
  await page.getByRole("button", { name: "Show City Museum on map" }).click();

  // Jumped back to Plan with City Museum focused
  const pin = map.getByRole("button", { name: "Map pin for City Museum" });
  await pin.waitFor();
  assert.equal(await pin.getAttribute("aria-pressed"), "true");
  await pin.click();
  await page.waitForFunction(() => document.activeElement?.id === "itinerary-stop-museum");

  await leftPanel.getByRole("button", { name: /Day 1/ }).first().click();
  assert.equal(await map.getByRole("button", { name: "Map pin for Botanical Garden" }).count(), 0);
  await map.getByRole("button", { name: "Map pin for City Museum" }).click();
  await map.getByRole("button", { name: "Change location" }).click();
  await map.getByRole("button", { name: "Pin map center" }).click();
  let dialog = page.getByRole("dialog");
  await dialog.getByLabel("Latitude", { exact: true }).waitFor();
  await dialog.getByLabel("Latitude", { exact: true }).fill("52.2503");
  await dialog.getByRole("button", { name: "Save stop", exact: true }).click();
  await dialog.waitFor({ state: "hidden" });
  assert.equal(keyless.snapshot().days[0]?.stops[1]?.location?.latitude, 52.2503);

  await map.getByRole("button", { name: "Drop pin", exact: true }).click().catch(async (error: unknown) => {
    await screenshot(page, "maps-drop-pin-failure");
    console.error(keyless.errors, await page.locator("body").innerText());
    throw error;
  });
  const dragPanel = await leftPanel.boundingBox();
  const pinCanvas = await keylessCanvas.boundingBox();
  assert(dragPanel && pinCanvas);
  const uncoveredCenter = (dragPanel.x + dragPanel.width + pinCanvas.x + pinCanvas.width) / 2;
  await keylessCanvas.click({ position: { x: uncoveredCenter - pinCanvas.x, y: pinCanvas.height / 2 }, force: true });
  await poiInspector.getByRole("button", { name: "Save place", exact: true }).click();
  await poiInspector.getByRole("button", { name: "Edit details", exact: true }).click();
  dialog = page.getByRole("dialog", { name: "Edit saved place" });
  await dialog.getByLabel("Place name").fill("Coffee by the river");
  keyless.conflict();
  await dialog.getByRole("button", { name: "Save changes", exact: true }).click();
  await dialog.getByText(/trip changed elsewhere/i).waitFor();
  await dialog.getByRole("button", { name: "Reload latest and keep draft" }).click();
  await dialog.getByText(/Latest trip loaded/).waitFor();
  assert.equal(await dialog.getByLabel("Place name").inputValue(), "Coffee by the river");
  await dialog.getByRole("button", { name: "Save changes", exact: true }).click();
  await dialog.waitFor({ state: "hidden" });
  await openSavedPlace(page, "Coffee by the river");
  assert(keyless.latestRevisionRead() > 1);
  await poiInspector.getByRole("button", { name: "Edit details" }).click();
  await page.getByRole("dialog").getByLabel("Place name").fill("Riverside coffee");
  await page.getByRole("dialog").getByLabel("Research note").fill("Outdoor tables");
  await page.getByRole("dialog").getByRole("button", { name: "Save changes" }).click();
  await openSavedPlace(page, "Riverside coffee");
  await poiInspector.getByRole("button", { name: "Add to day" }).click();
  await dayMenu.waitFor();
  await screenshot(page, "day-choices");
  await dayMenu.getByRole("menuitem", { name: /Day 2/ }).click();
  await leftPanel.getByText("Riverside coffee", { exact: true }).waitFor();
  assert.equal(keyless.snapshot().savedPlaces?.length, 1);
  await openSavedPlace(page, "Riverside coffee");
  await poiInspector.getByRole("button", { name: "Saved", exact: true }).click();
  await poiInspector.getByRole("button", { name: "Save place", exact: true }).waitFor();
  assert.equal(keyless.snapshot().savedPlaces?.length, 0);
  assert.deepEqual(keyless.lookups, []);
  assert.deepEqual(keyless.errors, []);
  assert.deepEqual(keyless.outside, []);
  await keyless.context.close();

  const withProvider = await setup({ providerEnabled: true });
  const providerPage = withProvider.page;
  const providerMap = providerPage.getByRole("region", { name: "Trip map planner" });
  const providerLeft = providerMap.getByRole("complementary", { name: "Days" });
  assert.equal(await providerMap.getByRole("button", { name: /Saved routes|Expand Places panel/ }).count(), 0);
  await providerMap.getByRole("button", { name: "Fit pins" }).waitFor();
  await providerMap.getByText("Warsaw local style").waitFor();
  await providerLeft.getByRole("button", { name: /Day 1/ }).first().click();
  await providerLeft.getByRole("button", { name: /^Add to/ }).click();
  await providerLeft.getByRole("menuitem", { name: "Activity", exact: true }).click();
  dialog = providerPage.getByRole("dialog");
  await dialog.getByLabel(/Trip day/).waitFor();
  await dialog.getByLabel("Time of stop").click();
  await screenshot(providerPage, "stop-time");
  await providerPage.getByRole("listbox", { name: "Hour" }).getByRole("option", { name: "14" }).click();
  await providerPage.getByRole("listbox", { name: "Minute" }).getByRole("option", { name: "30" }).click();
  await providerPage.getByRole("button", { name: "Set 14:30" }).click();
  const placeInput = dialog.getByRole("combobox", { name: "Place or address", exact: true });
  await placeInput.fill("Bakery");
  await dialog.getByRole("option", { name: /Old Town Bakery/ }).waitFor();
  await placeInput.press("ArrowDown");
  await screenshot(providerPage, "add-stop-search");
  await dialog.getByRole("option", { name: "Riverside Bakery 3 River Street", exact: true }).click();
  assert.equal(await dialog.getByLabel(/Stop name/).inputValue(), discovered.name);
  await dialog.getByRole("button", { name: "Close dialog" }).click();
  await providerLeft.getByLabel("More actions for City Museum").click();
  await providerLeft.getByRole("button", { name: "Edit", exact: true }).click();
  dialog = providerPage.getByRole("dialog");
  await dialog.getByRole("combobox", { name: "Place or address", exact: true }).fill("Bakery");
  await dialog.getByRole("option", { name: "Riverside Bakery 3 River Street", exact: true }).click();
  assert.equal(await dialog.getByRole("combobox", { name: "Place or address", exact: true }).inputValue(), discovered.name);
  assert.equal(await dialog.getByLabel(/Stop name/).inputValue(), "City Museum");
  await dialog.getByRole("button", { name: "Close dialog" }).click();
  await providerPage.getByRole("button", { name: "A weekend in Warsaw", exact: true }).click();
  await providerPage.getByRole("combobox", { name: "Destination", exact: true }).fill("Bakery");
  await providerPage.getByRole("option", { name: "Riverside Bakery 3 River Street", exact: true }).click();
  assert.equal(await providerPage.getByLabel(/Trip name/).inputValue(), "A weekend in Warsaw");
  await providerPage.getByRole("button", { name: "Cancel", exact: true }).click();
  await providerPage.getByRole("button", { name: "Close dialog" }).click();
  const search = providerMap.getByRole("combobox", { name: "Search places" });
  await providerPage.keyboard.press("Control+k");
  assert(await search.evaluate(element => element === document.activeElement));
  await Promise.all([
    providerPage.waitForRequest((request) => request.url().includes("autocomplete?q=Slow"), { timeout: 7500 }),
    search.fill("Slow"),
  ]);
  await search.fill("Bakery");
  const result = providerMap.getByRole("option", { name: /Riverside Bakery 3 River Street/ });
  await result.waitFor();
  await search.press("ArrowDown");
  assert.equal(await result.getAttribute("aria-selected"), "true");
  await search.press("ArrowDown");
  const second = providerMap.getByRole("option", { name: /Old Town Bakery/ });
  assert.equal(await second.getAttribute("aria-selected"), "true");
  await search.press("ArrowUp");
  assert.equal(await result.getAttribute("aria-selected"), "true");
  await screenshot(providerPage, "place-search");
  await search.press("Enter");
  await providerMap.getByText("Suggested time zone · Europe/Warsaw").waitFor();
  assert.equal(await providerMap.getByText("Stale result", { exact: true }).count(), 0);
  // Center the area on all four stops in the active day, not its first departure.
  assert(withProvider.lookups.some((url) => url.pathname.endsWith("/autocomplete") &&
    url.searchParams.get("latitude") === "52.2455" && url.searchParams.get("longitude") === "21.02"),
    JSON.stringify(withProvider.lookups.map(url => url.search)));
  await providerMap.getByRole("region", { name: "Selected place details" }).getByRole("button", { name: "Close details" }).first().click();
  await providerMap.getByRole("button", { name: "Drop pin" }).click();
  await providerMap.getByRole("button", { name: "Pin map center" }).click();
  const droppedPin = providerMap.getByRole("region", { name: "Selected place details" });
  await droppedPin.getByText(discovered.name, { exact: true }).waitFor();
  assert(withProvider.lookups.some((url) => url.pathname.endsWith("/reverse") &&
    url.searchParams.has("latitude") && url.searchParams.has("longitude")));
  await droppedPin.getByRole("button", { name: "Close details" }).click();

  // Inline estimates provide directions and a persistent travel mode picker.
  const firstLegBtn = providerLeft.getByRole("button", { name: /Travel from Castle Gate to City Museum: 7 min/ });
  await firstLegBtn.waitFor();
  assert.equal(await providerLeft.getByRole("heading", { name: "Day route" }).count(), 0);
  assert.equal(await providerLeft.getByRole("button", { name: "Calculate route" }).count(), 0);
  const firstTravelLeg = providerLeft.getByRole("button", { name: /Travel from Castle Gate to City Museum/ });
  await firstTravelLeg.click();
  const firstDirectionsLink = providerPage.getByRole("menuitem", { name: /Directions from Castle Gate to City Museum/ });
  await firstDirectionsLink.waitFor();
  assert((await firstDirectionsLink.getAttribute("href"))?.startsWith("https://www.google.com/maps/dir/"));
  await firstTravelLeg.press("Escape");
  await firstLegBtn.click();
  const modeMenu = providerPage.getByRole("menu", { name: "Travel mode to City Museum" });
  await modeMenu.waitFor();
  await modeMenu.getByRole("menuitemradio", { name: "Skip this leg" }).waitFor();
  await modeMenu.getByRole("menuitemradio", { name: /Cycling/i }).click();
  await providerLeft.getByRole("button", { name: /Travel from Castle Gate to City Museum: 4 min/ }).waitFor();
  await providerLeft.getByRole("button", { name: /Travel from Castle Gate to City Museum: 4 min/ }).click();
  await providerPage.getByRole("menuitemradio", { name: /Driving/i }).click();
  await providerLeft.getByRole("button", { name: /Travel from Castle Gate to City Museum: 3 min/ }).waitFor();
  await providerMap.getByRole("button", { name: "Map pin for City Museum", exact: true }).waitFor();
  await providerMap.getByRole("button", { name: "Fit pins" }).click();
  await providerPage.evaluate(() => window.scrollTo(0, 0));
  await screenshot(providerPage, "maps-desktop-routed");
  if (screenshots) await providerMap.screenshot({ path: join(screenshots, "maps-route-legs.png"), animations: "disabled" });

  const mapTools = providerMap.getByRole("button", { name: "Map tools", exact: true });
  await mapTools.click();
  await providerMap.locator("summary", { hasText: "Find nearby places" }).click();
  const explore = providerMap.getByRole("region", { name: "Explore places" });
  await explore.getByRole("button", { name: "Food & drink" }).click();
  await explore.getByRole("button", { name: "Search this area" }).click();
  await explore.getByRole("button", { name: /Riverside Bakery/ }).click();
  const exploreCard = providerMap.getByRole("region", { name: "Selected place details" });
  await exploreCard.getByRole("button", { name: "Save place", exact: true }).waitFor();
  await exploreCard.getByRole("button", { name: "Add to day", exact: true }).waitFor();
  await exploreCard.getByText(/straight-line from the nearest visible stop/).waitFor();
  await exploreCard.getByRole("button", { name: "Close details" }).click();
  await mapTools.click();
  await providerMap.getByRole("button", { name: "Clear results", exact: true }).click();
  await providerMap.getByRole("button", { name: "Show all days" }).click();
  await providerMap.getByRole("button", { name: "Map pin for Botanical Garden" }).waitFor();
  assert.equal(await providerLeft.getByText("Botanical Garden", { exact: true }).count(), 0);
  await providerMap.getByRole("button", { name: "Follow editing day" }).click();
  await providerMap.getByRole("button", { name: "Map pin for Botanical Garden" }).waitFor({ state: "detached" });
  await mapTools.press("Escape");

  withProvider.limit();
  await search.fill("Limit");
  await providerMap.getByText(/Map services are busy/).waitFor();
  const lookupCount = withProvider.lookups.length;
  await search.press("Enter");
  await providerMap.getByText(/Map services are busy/).waitFor();
  assert.equal(withProvider.lookups.length, lookupCount);
  assert.deepEqual(withProvider.errors, []);
  assert.deepEqual(withProvider.outside, []);
  await withProvider.context.close();

  const emptyTrip = await setup({ providerEnabled: true });
  const emptyPage = emptyTrip.page;
  await emptyPage.goto(`${origin}/trips`);
  await emptyPage.getByRole("button", { name: "New trip", exact: true }).click();
  dialog = emptyPage.getByRole("dialog");
  await dialog.getByLabel("Find a destination").fill("Bakery");
  await dialog.getByRole("option", { name: "Riverside Bakery 3 River Street", exact: true }).click();
  assert.equal(await dialog.getByLabel(/Trip name/).inputValue(), discovered.name);
  const selected = dialog.getByRole("group", { name: "Selected destination" });
  await selected.getByText(discovered.name, { exact: true }).waitFor();
  await selected.getByText(attribution[1]!, { exact: true }).waitFor();
  await dialog.getByLabel(/Trip name/).fill("Warsaw food weekend");
  const summary = dialog.getByRole("region", { name: "Trip creation summary" });
  await summary.getByText("Riverside Bakery", { exact: true }).waitFor();
  await selected.getByText(/Europe\/Warsaw/).waitFor();
  const useZone = selected.getByRole("button", { name: /^Use .*Europe\/Warsaw/ });
  if (await useZone.count()) await useZone.click();
  const confirmTrip = summary.getByRole("checkbox", { name: "Confirm destination and time zone" });
  const createTrip = dialog.getByRole("button", { name: "Create trip", exact: true });
  assert.equal(await createTrip.isEnabled(), false);
  await confirmTrip.check();
  await createTrip.click();
  await emptyPage.getByRole("heading", { name: "Warsaw food weekend", exact: true }).waitFor();
  assert.deepEqual(emptyTrip.created()?.trip.destination, discovered);
  assert.deepEqual(emptyTrip.created()?.days, []);
  await emptyPage.reload();
  await emptyPage.getByRole("tab", { name: "Saved", selected: true }).waitFor();
  await emptyPage.getByRole("heading", { name: "No saved places yet", exact: true }).waitFor();
  await emptyPage.getByRole("button", { name: "Set dates", exact: true }).click();
  await emptyPage.getByRole("dialog", { name: "Edit trip" }).getByRole("button", { name: /^Dates$/ }).waitFor();
  await emptyPage.getByRole("button", { name: "Close dialog" }).click();

  const emptyMap = emptyPage.getByRole("region", { name: "Saved places map" });
  await emptyMap.getByRole("button", { name: "Collapse Saved places panel" }).click();
  const savedGrip = emptyMap.getByRole("button", { name: "Expand Saved places panel" });
  await savedGrip.press("Space");
  await emptyMap.getByRole("button", { name: "Collapse Saved places panel" }).waitFor();
  const pinMapCenter = async () => {
    const viewport = emptyMap.locator("[data-map-center]");
    const [longitude, latitude] = (await viewport.getAttribute("data-map-center"))!.split(",").map(Number);
    return [latitude, longitude];
  };
  await emptyMap.getByRole("button", { name: "Fit pins" }).waitFor();
  const initialCenter = await pinMapCenter();
  assert(Math.abs(initialCenter[0]! - discovered.latitude) < 0.0001);
  assert(Math.abs(initialCenter[1]! - discovered.longitude) < 0.0001);
  await emptyMap.getByLabel("Search places").fill("Nearby");
  await emptyMap.getByRole("option", { name: "Riverside Bakery 3 River Street", exact: true }).waitFor();
  assert(emptyTrip.lookups.some((url) => url.searchParams.get("q") === "Nearby" &&
    url.searchParams.get("latitude") === String(discovered.latitude) &&
    url.searchParams.get("longitude") === String(discovered.longitude)));
  await emptyMap.getByLabel("Search places").clear();

  const canvas = emptyMap.locator(".maplibregl-canvas");
  await canvas.hover();
  const box = (await canvas.boundingBox())!;
  const x = box.x + box.width / 2;
  const y = box.y + box.height / 2;
  await emptyPage.mouse.down();
  await emptyPage.mouse.move(x + 95, y, { steps: 5 });
  await emptyPage.waitForTimeout(200); // Let drag inertia expire before releasing the pointer.
  await emptyPage.mouse.up();
  await emptyPage.waitForFunction((initialLongitude) => {
    const center = document.querySelector<HTMLElement>("[data-map-center]")?.dataset.mapCenter;
    return center && Math.abs(Number(center.split(",")[0]) - initialLongitude) > 0.001;
  }, initialCenter[1]!);

  // Right-click drag tilts and rotates the map into 3D perspective; compass & 3D controls reset it.
  await emptyPage.mouse.move(x, y);
  await emptyPage.mouse.down({ button: "right" });
  await emptyPage.mouse.move(x + 90, y - 90, { steps: 8 });
  await emptyPage.waitForTimeout(200);
  await emptyPage.mouse.up({ button: "right" });
  await emptyPage.waitForFunction(() => {
    const el = document.querySelector<HTMLElement>("[data-map-pitch]");
    return el && Number(el.dataset.mapPitch) > 10 && Math.abs(Number(el.dataset.mapBearing)) > 5;
  });
  const resetNorthBtn = emptyMap.getByRole("button", { name: "Reset map north", exact: true });
  await resetNorthBtn.waitFor();
  await resetNorthBtn.click();
  await emptyPage.waitForFunction(() => {
    const el = document.querySelector<HTMLElement>("[data-map-bearing]");
    return el && Math.abs(Number(el.dataset.mapBearing)) < 1;
  });
  await emptyMap.getByRole("button", { name: "Switch to 2D view", exact: true }).click();
  await emptyPage.waitForFunction(() => {
    const el = document.querySelector<HTMLElement>("[data-map-pitch]");
    return el && Number(el.dataset.mapPitch) < 1;
  });
  await emptyMap.getByRole("button", { name: "Switch to 3D view", exact: true }).click();
  await emptyPage.waitForFunction(() => {
    const el = document.querySelector<HTMLElement>("[data-map-pitch]");
    return el && Number(el.dataset.mapPitch) >= 45;
  });

  const openEditTrip = async () => {
    await emptyPage.getByRole("button", { name: "Warsaw food weekend", exact: true }).click();
  };
  const destination = emptyPage.getByRole("group", { name: "Destination", exact: true });
  await openEditTrip();
  await destination.getByText(discovered.name, { exact: true }).waitFor();
  await emptyPage.getByLabel("Notes & description").fill("Look for coffee nearby");
  const saveEdit = async () => {
    const save = emptyPage.getByRole("button", { name: "Save changes", exact: true });
    const [request] = await Promise.all([
      emptyPage.waitForRequest((req) => req.method() === "PATCH" && req.url().endsWith("/api/v1/trips/new-trip")),
      save.click(),
    ]);
    await emptyPage.getByText("Trip details saved.", { exact: true }).waitFor();
    await save.waitFor({ state: "hidden" });
    return request.postDataJSON() as UpdateTripRequest;
  };
  assert.equal(Object.hasOwn(await saveEdit(), "destination"), false);
  await openEditTrip();
  await destination.getByRole("button", { name: "Clear destination", exact: true }).click();
  await emptyPage.getByRole("combobox", { name: "Destination", exact: true }).fill("Royal");
  await emptyPage.getByRole("option", { name: "Royal Łazienki Warsaw", exact: true }).click();
  assert.equal(await emptyPage.getByLabel(/Trip name/).inputValue(), "Warsaw food weekend");
  assert.deepEqual((await saveEdit()).destination, replacementDestination);
  await openEditTrip();
  await destination.getByText(replacementDestination.name, { exact: true }).waitFor();
  await destination.getByRole("button", { name: "Clear destination", exact: true }).click();
  assert.equal((await saveEdit()).destination, null);
  await emptyPage.reload();
  await emptyPage.getByRole("heading", { name: "Warsaw food weekend", exact: true }).waitFor();
  await openEditTrip();
  assert.equal(await destination.count(), 0);
  assert.deepEqual(emptyTrip.errors, []);
  assert.deepEqual(emptyTrip.outside, []);
  await emptyTrip.context.close();

  const longTitle = "A long weekend exploring every corner of the city before the night train home";
  const mobile = await setup({
    basemap: "custom", phone: true, title: longTitle,
    initialDestination: { name: "Lisbon", latitude: 38.7223, longitude: -9.1393 },
  });
  const mobileMap = mobile.page.getByRole("region", { name: "Trip map planner" });
  const viewSwitch = mobile.page.getByRole("group", { name: "Switch between list and map" });
  const listView = viewSwitch.getByRole("button", { name: "List", exact: true });
  const mapView = viewSwitch.getByRole("button", { name: "Map", exact: true });
  await mapView.click();
  await mobileMap.getByRole("button", { name: "Fit pins" }).waitFor();
  await mobileMap.getByRole("button", { name: "Map pin for City Museum" }).waitFor();
  await screenshot(mobile.page, "maps-phone-dark");
  await listView.click();
  await mobileMap.getByText("Castle Gate", { exact: true }).waitFor();
  await mapView.click();
  await mobile.page.setViewportSize({ width: 320, height: 568 });
  const mobileTabs = mobile.page.getByRole("tablist", { name: "Trip sections" });
  const tabs = mobileTabs.getByRole("tab");
  assert.deepEqual(await tabs.allTextContents(), ["Plan", "Explore", "Saved", "Bookings"]);
  for (const tab of await tabs.all()) {
    const bounds = await tab.boundingBox();
    assert(bounds && bounds.x >= 0 && bounds.x + bounds.width <= 320 && bounds.height >= 48);
  }
  await mobile.page.getByRole("button", { name: longTitle, exact: true }).click();
  const mobileDetails = mobile.page.getByRole("dialog", { name: "Edit trip" });
  await mobileDetails.waitFor();
  await mobile.page.keyboard.press("Escape");
  await mobileDetails.waitFor({ state: "hidden" });
  assert(await mobile.page.getByRole("button", { name: longTitle, exact: true }).evaluate((el) => el === document.activeElement));
  await tabs.nth(0).press("ArrowRight");
  await mobile.page.getByRole("tab", { name: "Explore", selected: true }).waitFor();
  await mobile.page.goBack();
  await mobile.page.getByRole("tab", { name: "Plan", selected: true }).waitFor();
  assert.equal(await mapView.getAttribute("aria-pressed"), "true");
  await mobile.page.waitForFunction(() => {
    const pins = [...document.querySelectorAll<HTMLElement>(".map-marker")];
    const toolsElement = document.querySelector(".plan-map-tools");
    if (!toolsElement) return false;
    const tools = toolsElement.getBoundingClientRect();
    return pins.length === 4 && pins.every((pin) => {
      const box = pin.getBoundingClientRect();
      return box.left >= 0 && box.right <= tools.left && !pin.dataset.name;
    });
  });
  const mapDaysMenu = mobileMap.getByRole("button", { name: "Map tools", exact: true });
  await mapDaysMenu.click();
  const dayPanel = await mobileMap.locator(".plan-map-disclosure-content").boundingBox();
  const toolbar = await mobileMap.locator(".plan-map-tools").boundingBox();
  const switchBox = await viewSwitch.boundingBox();
  assert(dayPanel && toolbar && switchBox);
  assert(dayPanel.x >= 0 && dayPanel.x + dayPanel.width <= toolbar.x,
    `Map tools menu overlaps the screen edge or camera controls: ${JSON.stringify({ dayPanel, toolbar })}`);
  assert(toolbar.y + toolbar.height <= switchBox.y, "Map actions overlap the List / Map switch");
  const routeSummary = await mobileMap.locator(".plan-map-summary-pill").boundingBox();
  assert(routeSummary && routeSummary.y + routeSummary.height + 8 <= switchBox.y,
    "Travel estimate summary needs space above the List / Map switch");
  assert(routeSummary.x + routeSummary.width <= toolbar.x || routeSummary.y >= toolbar.y + toolbar.height,
    "Travel estimate summary overlaps the map controls");
  await screenshot(mobile.page, "maps-tools-phone-320");
  assert.equal(await mobile.page.getByRole("button", { name: "Hide map" }).count(), 0);
  await mapDaysMenu.click();
  await screenshot(mobile.page, "maps-phone-320");
  await mobile.page.setViewportSize({ width: 390, height: 844 });
  await mobile.page.emulateMedia({ colorScheme: "light" });
  await mobile.page.waitForFunction(() => document.documentElement.dataset.resolvedTheme === "light");
  await listView.click();
  await screenshot(mobile.page, "plan-phone-390-light");
  await mobile.page.setViewportSize({ width: 740, height: 360 });
  const landscapeList = mobileMap.locator("[data-stop-scroll]");
  const landscapeArea = await landscapeList.boundingBox();
  assert(landscapeArea && landscapeArea.height >= 100, "Landscape must leave room to read stops");
  await screenshot(mobile.page, "plan-phone-landscape");
  const stopMenuTrigger = mobileMap.getByRole("button", { name: "More actions for Castle Gate" });
  await stopMenuTrigger.click();
  const menu = mobileMap.getByRole("group", { name: "Actions for Castle Gate" });
  await menu.getByRole("button", { name: "Edit", exact: true }).scrollIntoViewIfNeeded();
  const menuArea = await menu.boundingBox();
  assert(menuArea && menuArea.height >= 120 && menuArea.y >= 0 && menuArea.y + menuArea.height <= 360);
  await mobile.page.keyboard.press("Escape");
  await menu.waitFor({ state: "hidden" });
  assert(await stopMenuTrigger.evaluate((trigger) => document.activeElement === trigger));
  await mapView.click();
  const landscapeSummary = await mobileMap.locator(".plan-map-summary-pill").boundingBox();
  const landscapeSwitch = await viewSwitch.boundingBox();
  assert(landscapeSummary && landscapeSwitch && landscapeSummary.x + landscapeSummary.width + 8 <= landscapeSwitch.x,
    "Keep the travel summary beside the switch on short screens");
  await listView.click();
  await mobile.page.setViewportSize({ width: 390, height: 844 });
  const scroller = mobileMap.getByRole("region", { name: "Days panel" }).locator(".plan-panel-scroll");
  await scroller.evaluate((element) => { element.scrollTop = element.scrollHeight; });
  const lastStop = await mobile.page.locator("#itinerary-stop-hotel").boundingBox();
  const dock = await viewSwitch.boundingBox();
  assert(lastStop && dock && lastStop.y + lastStop.height <= dock.y, "The dock covers the last stop");
  await scroller.evaluate((element) => { element.scrollTop = 0; });
  await mobile.page.locator("#itinerary-stop-gate").getByRole("button", { name: /Castle Gate/ }).first().click();
  const gatePin = mobileMap.getByRole("button", { name: "Map pin for Castle Gate" });
  await gatePin.waitFor();
  assert.equal(await gatePin.getAttribute("aria-pressed"), "true");
  await listView.click();
  const selectedGate = mobile.page.locator("#itinerary-stop-gate.plan-stop-row--selected");
  await selectedGate.waitFor();
  await mobile.page.locator("#itinerary-stop-museum").getByRole("button", { name: /City Museum/ }).first().click();
  const museumPin = mobileMap.getByRole("button", { name: "Map pin for City Museum" });
  await museumPin.waitFor();
  assert.equal(await museumPin.getAttribute("aria-pressed"), "true");
  await mobile.page.goBack();
  await selectedGate.waitFor();
  await mobile.page.goBack();
  await gatePin.waitFor();
  assert.equal(await gatePin.getAttribute("aria-pressed"), "true");
  assert.deepEqual(mobile.errors, []);
  assert.deepEqual(mobile.outside, []);
  await mobile.context.close();

  for (const basemap of ["disabled", "broken", "webgl"] as const) {
    const fallback = await setup({ basemap });
    if (basemap === "disabled") {
      await fallback.page.getByRole("button", { name: "Show map", exact: true }).click();
    }
    await fallback.page.getByText(basemap === "disabled" ? /Basemap disabled/ : /map could not load/i).waitFor();
    await fallback.page.getByRole("button", { name: "Enter coordinates" }).click();
    await fallback.page.getByRole("dialog").getByLabel("Place name").fill("Manual fallback");
    await fallback.page.getByRole("dialog").getByRole("button", { name: "Add to itinerary" }).click();
    await fallback.page.getByRole("dialog").getByRole("button", { name: /^Add to / }).click();
    await fallback.page.getByRole("complementary", { name: "Days" }).getByText("Manual fallback", { exact: true }).waitFor();
    assert.deepEqual(fallback.errors, []);
    assert.deepEqual(fallback.outside, []);
    await fallback.context.close();
  }
  const island = await setup({ basemap: "openfreemap", providerEnabled: true });
  const islandMap = island.page.getByRole("region", { name: "Trip map planner" });
  const islandPanel = islandMap.getByRole("complementary", { name: "Days", exact: true });
  const islandDivider = islandMap.getByRole("separator", { name: "Resize side panel and map" });
  const islandFit = islandMap.getByRole("button", { name: "Fit pins", exact: true });
  await islandFit.waitFor();
  await islandPanel.getByRole("button", { name: /Day 1,/ }).click();
  const confirmIslandLayout = async (label: string, width: number) => {
    await islandFit.click();
    assert.equal(Number(await islandDivider.getAttribute("aria-valuenow")), width);
    // Read one settled frame. Separate boundingBox calls can straddle the last
    // animation frame and compare two different widths during a keyboard resize.
    await island.page.waitForFunction((expected) => {
      const stage = document.querySelector(".plan-stage--island");
      const panel = stage?.querySelector(".plan-panel--left");
      return panel && Math.abs(panel.getBoundingClientRect().width - expected) < 1 &&
        !stage?.getAnimations().some((animation) => animation.playState === "running");
    }, width);
    const [panel, dividerBox, creditBar] = await islandMap.evaluate((stage) =>
      [".plan-panel--left", ".plan-resize-handle", ".plan-map-credits"].map((selector) => {
        const { x, y, width, height } = stage.querySelector(selector)!.getBoundingClientRect();
        return { x, y, width, height };
      }),
    );
    assert(panel && dividerBox && creditBar && Math.abs(creditBar.y - panel.y - panel.height - 16) < 1);
    assert(dividerBox.x >= panel.x + panel.width - 0.5, "The resize handle overlapped the left panel scrollbar");
    assert(
      Math.abs((dividerBox.y + dividerBox.height / 2) - (panel.y + panel.height / 2)) < 1,
      "The resize indicator was not vertically centered on the left panel",
    );
    assert.equal(creditBar.width, island.page.viewportSize()?.width);
    await screenshot(island.page, `plan-island-${label}`);
  };
  await confirmIslandLayout("default", 524);
  await islandDivider.press("ArrowRight");
  await confirmIslandLayout("half", 720);
  await islandDivider.press("Home");
  await confirmIslandLayout("default-keyboard", 524);
  await islandDivider.press("ArrowRight");
  await confirmIslandLayout("half-keyboard", 720);

  const dragDivider = async (delta: number) => {
    const box = await islandDivider.boundingBox();
    assert(box);
    const x = box.x + box.width / 2;
    const y = box.y + box.height / 2;
    await island.page.mouse.move(x, y);
    await island.page.mouse.down();
    await island.page.mouse.move(x + delta, y, { steps: 5 });
    await island.page.mouse.up();
  };
  await dragDivider(-55);
  await confirmIslandLayout("half-after-drag", 720);
  await dragDivider(550);
  const showIslandMap = islandMap.getByRole("button", { name: "Show map", exact: true });
  await showIslandMap.waitFor();
  await island.page.waitForFunction(() => {
    const panel = document.querySelector(".plan-panel--left")?.getBoundingClientRect();
    const stage = document.querySelector(".plan-stage--island")?.getBoundingClientRect();
    return panel && stage && Math.abs(stage.right - panel.right - 64) < 1;
  });
  assert.equal(await islandFit.count(), 0);
  await screenshot(island.page, "plan-island-full-width");
  await showIslandMap.click();
  await confirmIslandLayout("restored-half", 720);
  await islandDivider.press("End");
  await showIslandMap.waitFor();
  await showIslandMap.click();
  await confirmIslandLayout("restored-after-keyboard", 720);
  await islandDivider.press("Home");
  await confirmIslandLayout("before-left-collapse", 524);
  {
    const box = await islandDivider.boundingBox();
    assert(box);
    const x = box.x + box.width / 2;
    const y = box.y + box.height / 2;
    await island.page.mouse.move(x, y);
    await island.page.mouse.down();
    await island.page.mouse.move(x - 240, y, { steps: 6 });
    await island.page.waitForFunction(() => {
      const stage = document.querySelector(".plan-stage--island");
      const panel = document.querySelector(".plan-panel--left");
      const handle = document.querySelector(".plan-resize-handle");
      const topBar = document.querySelector(".plan-top-bar-slot");
      if (!stage || !panel || !handle || !topBar) return false;
      const stageRect = stage.getBoundingClientRect();
      const panelRect = panel.getBoundingClientRect();
      const handleRect = handle.getBoundingClientRect();
      const topBarRect = topBar.getBoundingClientRect();
      return (
        stage.getAttribute("data-edge-collapse") === "panel"
        && Number(getComputedStyle(panel).opacity) === 0
        && panelRect.right - stageRect.left <= 1
        && Math.abs(handleRect.left - stageRect.left) <= 1
        && Math.abs(topBarRect.left - stageRect.left - 86) <= 1
      );
    });
    await island.page.mouse.move(x, y, { steps: 6 });
    await island.page.waitForFunction(() => {
      const stage = document.querySelector(".plan-stage--island");
      const panel = document.querySelector(".plan-panel--left");
      if (!stage || !panel) return false;
      const stageRect = stage.getBoundingClientRect();
      const panelRect = panel.getBoundingClientRect();
      return (
        !stage.hasAttribute("data-edge-collapse")
        && Number(getComputedStyle(panel).opacity) === 1
        && Math.abs(panelRect.left - stageRect.left - 24) <= 1
      );
    });
    await island.page.mouse.move(x - 240, y, { steps: 6 });
    await island.page.mouse.up();
    const expandPanel = islandMap.getByRole("button", { name: "Expand Days panel" });
    await expandPanel.waitFor();
    const waitForGrip = () => island.page.waitForFunction(() => {
      const grip = document.querySelector(".plan-expand-handle");
      return grip && grip.getBoundingClientRect().left < 1 && document.activeElement === grip;
    });
    await waitForGrip();
    const grip = await expandPanel.boundingBox();
    assert(grip && grip.width >= 48 && Math.abs(grip.y + grip.height / 2 - y) < 1);
    const opposite = await islandMap.getByRole("button", { name: "Hide map", exact: true }).boundingBox();
    assert(opposite && Math.abs(opposite.y + opposite.height / 2 - y) < 1);
    const start = grip.x + grip.width / 2;
    await screenshot(island.page, "plan-grip-rest");
    await island.page.mouse.move(start, y);
    await screenshot(island.page, "plan-grip-hover");
    await island.page.mouse.down();
    await island.page.mouse.move(start + 120, y, { steps: 4 });
    await island.page.waitForFunction(() => {
      const panel = document.querySelector(".plan-panel--left");
      return panel && Math.abs(panel.getBoundingClientRect().right - 120) < 1;
    });
    await island.page.keyboard.press("Escape");
    await island.page.mouse.up();
    await waitForGrip();
    await island.page.mouse.move(start, y);
    await island.page.mouse.down();
    await island.page.mouse.move(start + 80, y, { steps: 4 });
    await island.page.mouse.up();
    await confirmIslandLayout("reopened-after-left-collapse", 524);
  }
  await island.page.emulateMedia({ colorScheme: "dark", reducedMotion: "reduce" });
  await island.page.setViewportSize({ width: 1000, height: 940 });
  await island.page.locator('html[data-resolved-theme="dark"]').waitFor({ state: "attached" });
  await island.page.waitForFunction(() => {
    const stage = document.querySelector(".plan-stage--island");
    return stage && getComputedStyle(stage).transitionDuration === "0s";
  });
  await confirmIslandLayout("narrow-dark", 524);
  await islandMap.getByRole("button", { name: "Collapse Days panel" }).click();
  await islandFit.click();
  await screenshot(island.page, "plan-island-map-only");
  await islandMap.getByRole("button", { name: "Hide map" }).click();
  await showIslandMap.waitFor();
  await screenshot(island.page, "plan-island-closed");
  await island.page.keyboard.press("Meta+k");
  const islandSearch = islandMap.getByRole("combobox", { name: "Search places" });
  await islandSearch.waitFor();
  await island.page.waitForFunction(() => document.activeElement?.getAttribute("role") === "combobox");
  assert.deepEqual(island.errors, []);
  assert.deepEqual(island.outside, []);
  await island.context.close();

  if (process.env.ILLUC_LIVE_MAP_TEST === "1") {
    // Real OpenFreeMap dark style smoke test with only the API and trip data stubbed.
    const real = await setup({ basemap: "openfreemap", realOpenFreeMap: true });
    const chooseMap = async (option: string) => {
      await real.page.goto(origin + "/settings");
      await real.page.getByRole("tab", { name: "Maps & directions" }).click();
      const appearance = real.page.getByRole("region", { name: "Map appearance" });
      if (option !== "Reset map") await appearance.getByRole("button", { name: /^Base map/ }).click();
      await appearance.getByRole("button", { name: option, exact: true }).click();
      const base = option === "Reset map" ? "Porcelain" : option;
      await appearance.getByRole("img", { name: new RegExp(base + " with Pop icons") }).waitFor();
      await screenshot(real.page, "appearance-" + base.toLowerCase());
      await real.page.goto(origin + "/trips/weekend");
    };
    await chooseMap("Graphite");
    const realMap = real.page.getByRole("region", { name: "Trip map planner" });
    await realMap.getByRole("button", { name: "Fit pins" }).waitFor();
    await real.page.waitForFunction(() => document.documentElement.dataset.resolvedTheme === "dark");
    for (const label of ["OpenFreeMap", "© OpenMapTiles", "© OpenStreetMap contributors"]) {
      await realMap.getByRole("link", { name: label, exact: true }).waitFor();
    }
    await realMap.getByRole("link", { name: /OpenFreeMap Dark design/ }).waitFor();
    await realMap.getByRole("link", { name: /OSM Liberty style license/ }).waitFor();
    await real.page.waitForTimeout(1200);
    await screenshot(real.page, "maps-openfreemap-dark-real");
    assert(real.allowedExternal.length > 0, "Real OpenFreeMap tiles were not requested");
    assert(real.allowedExternal.every((request) => new URL(request).origin === "https://tiles.openfreemap.org"));
    assert.deepEqual(real.outside, [], "Real map attempted a request to an unrelated service");
    assert.deepEqual(real.errors, []);
    const liveZoomIn = realMap.getByRole("button", { name: "Zoom in" });
    for (let i = 0; i < 3; i += 1) await liveZoomIn.click();
    await real.page.waitForTimeout(1600);
    const liveCamera = realMap.locator(".map-viewport");
    const liveInspector = realMap.getByRole("region", { name: "Selected place details" });
    const livePinBoxes = await real.page.locator(".map-marker").evaluateAll((pins) => pins.map((pin) => {
      const box = pin.getBoundingClientRect();
      return { left: box.left, right: box.right, top: box.top, bottom: box.bottom };
    }));
    let livePoiClicked = false;
    for (let y = 145; y < 855 && !livePoiClicked; y += 40) {
      for (let x = 735; x < 1330 && !livePoiClicked; x += 40) {
        if (livePinBoxes.some((box) => x >= box.left - 10 && x <= box.right + 10 && y >= box.top - 10 && y <= box.bottom + 10)) continue;
        await real.page.mouse.click(x, y);
        try {
          await liveInspector.waitFor({ timeout: 100 });
          livePoiClicked = true;
        } catch { /* Continue across visible map points until a live POI is hit. */ }
      }
    }
    assert(livePoiClicked, "Could not select a rendered POI from the real OpenFreeMap dark map");
    assert((await liveInspector.locator(".plan-inspector-title").textContent())?.trim(), "Selected real POI has no name");
    await real.page.waitForTimeout(500);
    const liveCenter = await liveCamera.getAttribute("data-map-center");
    const liveZoom = await liveCamera.getAttribute("data-map-zoom");
    await screenshot(real.page, "maps-openfreemap-dark-poi-selected");
    await liveInspector.getByRole("button", { name: "Save place", exact: true }).click();
    await liveInspector.getByRole("button", { name: "Saved", exact: true }).waitFor();
    assert.equal(await liveCamera.getAttribute("data-map-center"), liveCenter, "Saving a real POI moved the camera");
    assert.equal(await liveCamera.getAttribute("data-map-zoom"), liveZoom, "Saving a real POI changed zoom");
    await real.page.emulateMedia({ colorScheme: "light" });
    await real.page.waitForFunction(() => document.documentElement.dataset.resolvedTheme === "light");
    await chooseMap("Reset map");
    const fitLight = realMap.getByRole("button", { name: "Fit pins", exact: true });
    await fitLight.waitFor({ timeout: 20000 });
    await realMap.getByRole("link", { name: /OpenFreeMap Dark design/ }).waitFor();
    await fitLight.click();
    await real.page.waitForTimeout(1500);
    await screenshot(real.page, "maps-openfreemap-light-real");
    assert(await real.page.evaluate(() => performance.getEntriesByType("resource").some(r => r.name.includes("/map-index-light-"))), "Light style did not load");
    await real.context.close();
    console.log("Live OpenFreeMap light and dark smoke test passed.");
  }
  console.log("Playwright maps workflows passed with synthetic API fixtures.");
} finally {
  await browser.close();
  server.close();
}
