import assert from "node:assert/strict";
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
  ["OpenFreeMap", "https://openfreemap.org"],
  ["© OpenMapTiles", "https://www.openmaptiles.org/"],
  ["OpenStreetMap", "https://www.openstreetmap.org/copyright"],
] as const;
const attribution = ["Powered by Geoapify", "© OpenStreetMap contributors"];
const mime: Record<string, string> = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml" };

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

function plannedRoute(stops: ItineraryStop[], order: number[], durationSeconds: number): CalculatedRoute {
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

type Basemap = "openfreemap" | "custom" | "disabled" | "broken" | "webgl";

async function setup({ providerEnabled = false, basemap = "custom", phone = false, initialDestination }: {
  providerEnabled?: boolean; basemap?: Basemap; phone?: boolean; initialDestination?: PinnedLocation;
}) {
  const context = await browser.newContext({
    viewport: phone ? { width: 390, height: 844 } : { width: 1440, height: 940 },
    hasTouch: phone, isMobile: phone, colorScheme: phone ? "dark" : "light", serviceWorkers: "block",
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
  if (initialDestination) snapshot.trip.destination = initialDestination;
  let created: TripSnapshot | undefined;
  let simulateConflict = false;
  let limitSearch = false;
  let delayedRoute: Promise<void> | undefined;
  const routeRequests: RouteRequest[] = [];
  const lookups: URL[] = [];
  const outside: string[] = [];
  let styleLoads = 0;
  let latestRevisionRead = 0;
  const errors: Error[] = [];
  const caps: MapsConfig["capabilities"] = {
    geocoding: providerEnabled, autocomplete: providerEnabled, reverseGeocoding: providerEnabled, places: providerEnabled, placeDetails: providerEnabled,
    routing: providerEnabled, optimizationPreview: providerEnabled, manualPins: true, savedPlaces: true, savedRoutes: true,
  };
  const page = await context.newPage();
  page.setDefaultTimeout(7500);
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

    if (url.href === defaultTiles || p === "/map-fixture.json") {
      styleLoads++;
      assert.equal(request.headers().authorization, undefined);
      if (basemap === "broken") return json({ message: "Invalid style" }, 503);
      const style = url.href === defaultTiles ? {
        ...mapStyle,
        sources: {
          city: {
            ...mapStyle.sources.city,
            attribution: openFreeMapCredits.map(([label, href]) => {
              const prefix = label === "OpenStreetMap" ? "Data from " : "";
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
    if (p === "/api/v1/info") return json({ name: "Illuc", version: "0.1.0", apiVersions: ["v1"], authMode: "instance_password", singleHousehold: true });
    assert.equal(request.headers().authorization, "Bearer fixture-session");
    if (p === "/api/v1/auth/session") {
      return json({ sessionId: "fixture", deviceName: "Chromium", createdAt: timestamp, lastUsedAt: timestamp, current: true });
    }
    if (p === "/api/v1/trips") {
      if (method === "POST") {
        const { destination, ...details } = request.postDataJSON() as CreateTripRequest;
        created = {
          trip: {
            ...details, ...(destination && { destination }),
            id: "new-trip", revision: 1, createdAt: timestamp, updatedAt: timestamp,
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
    const resolveWaypoints = (payload: RouteRequest) => payload.waypoints.map((point) => allStops.find((stop) => stop.id === point.stopId)!);
    if (p === "/api/v1/routes") {
      routeRequests.push(body);
      assert(providerEnabled);
      assert.equal(body.expectedRevision, snapshot.trip.revision);
      const stops = resolveWaypoints(body);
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
        id: "new-stop", tripId: "weekend", dayDate: day.date, position: day.stops.length, title: place?.location.name ?? body.title,
        location: loc, category: "other", bookings: [], notes: place?.notes, createdAt: timestamp, updatedAt: timestamp,
      };
      day.stops.push(stop);
      return json({ stop, snapshot }, 201);
    }
    if (p.endsWith("/stops/museum") && method === "PATCH") {
      const stop = allStops.find((item) => item.id === "museum")!;
      Object.assign(stop, { location: body.location, title: body.title });
      return json({ stop, snapshot });
    }
    return json({ code: "not_found", message: `Unhandled ${method} ${p}` }, 404);
  });
  await page.goto(`${origin}/trips/weekend`);
  await page.getByRole("heading", { name: "A weekend in Warsaw" }).waitFor();
  return {
    context, page, errors, lookups, outside, routeRequests,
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
  const keyless = await setup({ basemap: "openfreemap" });
  const { page } = keyless;
  const map = page.getByRole("region", { name: "Trip map planner" });
  const leftPanel = map.getByRole("complementary", { name: "Days and routes" });
  const rightPanel = map.getByRole("complementary", { name: "Places and explore" });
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
  assert.equal(await map.locator(".plan-map-caption .map-attribution").count(), 0);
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
  await keylessCanvas.click({ position: initialPoiPos });
  const poiInspector = map.getByRole("region", { name: "Selected place details" });
  await poiInspector.getByText("Copernicus Science Centre", { exact: true }).waitFor();
  await poiInspector.getByText("Science museum", { exact: true }).waitFor();
  await poiInspector.getByText("52.23700, 21.02600", { exact: true }).waitFor();
  await poiInspector.getByRole("button", { name: "Save place", exact: true }).click();
  let poiDialog = page.getByRole("dialog", { name: "Name this pin" });
  assert.equal(await poiDialog.getByLabel("Place name").inputValue(), "Copernicus Science Centre");
  await poiDialog.getByRole("button", { name: "Save place", exact: true }).click();
  await poiDialog.waitFor({ state: "hidden" });
  await rightPanel.getByRole("button", { name: "Copernicus Science Centre", exact: true }).waitFor();
  await rightPanel.getByRole("button", { name: "Delete place" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Delete", exact: true }).click();
  await rightPanel.getByText(/Save places from a pin/).waitFor();

  // Map is now focused on the POI at zoom 16 (padded center); click again to test Add to day & background dismissal
  const focusedPoiPos = { x: Math.round(canvasBox.width / 2 + 10), y: Math.round(canvasBox.height / 2 + 14) };
  await keylessCanvas.click({ position: focusedPoiPos });
  await poiInspector.getByText("Copernicus Science Centre", { exact: true }).waitFor();
  await poiInspector.getByRole("button", { name: "Add to day", exact: true }).click();
  poiDialog = page.getByRole("dialog");
  assert.equal(await poiDialog.getByLabel(/Stop title/).inputValue(), "Copernicus Science Centre");
  await poiDialog.getByRole("button", { name: "Close dialog" }).click();
  await poiDialog.waitFor({ state: "hidden" });

  await keylessCanvas.click({ position: focusedPoiPos });
  await poiInspector.getByText("Copernicus Science Centre", { exact: true }).waitFor();
  await keylessCanvas.click({ position: { x: focusedPoiPos.x - 140, y: focusedPoiPos.y } });
  await poiInspector.waitFor({ state: "hidden" });

  // Collapsing and expanding floating side panels
  await map.getByRole("button", { name: "Collapse Days panel" }).click();
  await map.getByRole("button", { name: "Expand Days panel" }).waitFor();
  await map.getByRole("button", { name: "Collapse Places panel" }).click();
  await map.getByRole("button", { name: "Expand Places panel" }).waitFor();
  await map.getByRole("button", { name: "Expand Days panel" }).click();
  await map.getByRole("button", { name: "Expand Places panel" }).click();

  // Workspace tabs: Bookings, Transports, Details, Itinerary, back to Plan
  await page.getByRole("tab", { name: /Bookings/ }).click();
  await page.getByText("RIVER25", { exact: true }).waitFor();
  await page.getByRole("tab", { name: /Transports/ }).click();
  await page.getByText("No flights or transit stops yet").waitFor();
  await page.getByRole("tab", { name: "Details", exact: true }).click();
  await page.getByRole("button", { name: "Delete", exact: true }).waitFor();
  await page.getByRole("tab", { name: "Itinerary", exact: true }).click();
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

  await map.getByRole("button", { name: "Drop pin", exact: true }).click();
  await page.locator(".maplibregl-canvas").click({ position: { x: 720, y: 400 } });
  dialog = page.getByRole("dialog", { name: "Name this pin" });
  await dialog.getByLabel("Place name").fill("Coffee by the river");
  keyless.conflict();
  await dialog.getByRole("button", { name: "Save place", exact: true }).click();
  await dialog.getByText(/trip changed elsewhere/i).waitFor();
  await dialog.getByRole("button", { name: "Reload latest and keep draft" }).click();
  await dialog.getByText(/Latest trip loaded/).waitFor();
  assert.equal(await dialog.getByLabel("Place name").inputValue(), "Coffee by the river");
  await dialog.getByRole("button", { name: "Save place", exact: true }).click();
  await dialog.waitFor({ state: "hidden" });
  await rightPanel.getByRole("button", { name: "Coffee by the river", exact: true }).waitFor();
  assert(keyless.latestRevisionRead() > 1);
  await rightPanel.getByRole("button", { name: "Edit place" }).click();
  await page.getByRole("dialog").getByLabel("Place name").fill("Riverside coffee");
  await page.getByRole("dialog").getByLabel("Notes").fill("Outdoor tables");
  await page.getByRole("dialog").getByRole("button", { name: "Save changes" }).click();
  await rightPanel.getByRole("button", { name: "Riverside coffee", exact: true }).waitFor();
  await rightPanel.getByRole("button", { name: "Add to day" }).click();
  await page.getByRole("dialog").getByLabel("Itinerary day").selectOption(secondDay);
  await page.getByRole("dialog").getByRole("button", { name: "Add to itinerary" }).click();
  await leftPanel.getByText("Riverside coffee", { exact: true }).waitFor();
  assert.equal(keyless.snapshot().savedPlaces?.length, 1);
  await rightPanel.getByRole("button", { name: "Delete place" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Delete", exact: true }).click();
  await rightPanel.getByText(/Save places from a pin/).waitFor();
  assert.equal(keyless.snapshot().savedPlaces?.length, 0);
  assert.deepEqual(keyless.lookups, []);
  assert.deepEqual(keyless.errors, []);
  assert.deepEqual(keyless.outside, []);
  await keyless.context.close();

  const withProvider = await setup({ providerEnabled: true });
  const providerPage = withProvider.page;
  const providerMap = providerPage.getByRole("region", { name: "Trip map planner" });
  const providerLeft = providerMap.getByRole("complementary", { name: "Days and routes" });
  const providerRight = providerMap.getByRole("complementary", { name: "Places and explore" });
  await providerMap.getByRole("button", { name: "Fit pins" }).waitFor();
  await providerMap.getByText("Warsaw local style").waitFor();
  await providerMap.getByText("Local cartography fixture").waitFor();
  await providerLeft.getByRole("button", { name: /Day 1/ }).first().click();
  await providerLeft.getByRole("button", { name: "Edit City Museum" }).click();
  dialog = providerPage.getByRole("dialog");
  await dialog.getByLabel("Find a stop location").fill("Bakery");
  await dialog.getByRole("button", { name: "Riverside Bakery 3 River Street", exact: true }).click();
  assert.equal(await dialog.getByLabel("Place name", { exact: true }).inputValue(), discovered.name);
  await dialog.getByRole("button", { name: "Close dialog" }).click();
  await providerPage.getByRole("button", { name: "Edit trip", exact: true }).click();
  dialog = providerPage.getByRole("dialog");
  await dialog.getByLabel("Find a destination", { exact: true }).fill("Bakery");
  await dialog.getByRole("button", { name: "Riverside Bakery 3 River Street", exact: true }).click();
  assert.equal(await dialog.getByLabel(/Trip name/).inputValue(), "A weekend in Warsaw");
  await dialog.getByRole("button", { name: "Close dialog" }).click();
  const search = providerRight.getByLabel("Find a destination or place");
  await search.fill("Slow");
  await providerPage.waitForRequest((request) => request.url().includes("autocomplete?q=Slow"));
  await search.fill("Bakery");
  await providerRight.getByRole("button", { name: /Riverside Bakery 3 River Street/ }).click();
  await providerMap.getByText("Suggested time zone · Europe/Warsaw").waitFor();
  assert.equal(await providerRight.getByText("Stale result", { exact: true }).count(), 0);
  assert(withProvider.lookups.some((url) => url.pathname.endsWith("/autocomplete") && url.searchParams.get("latitude") === "52.249"));
  await providerMap.getByRole("region", { name: "Selected place details" }).getByRole("button", { name: "Close details" }).first().click();
  await providerRight.getByRole("button", { name: "Explore", exact: true }).click();
  await providerRight.getByRole("button", { name: "Food & drink" }).click();
  await providerRight.getByRole("button", { name: "Search this area" }).click();
  await providerRight.getByRole("button", { name: /Riverside Bakery 3 River Street/ }).waitFor();
  await providerRight.getByRole("button", { name: "Places", exact: true }).click();
  await providerMap.getByRole("button", { name: "Drop pin" }).click();
  await providerMap.getByRole("button", { name: "Pin map center" }).click();
  dialog = providerPage.getByRole("dialog");
  const originalLatitude = await dialog.getByLabel("Latitude", { exact: true }).inputValue();
  await dialog.getByRole("button", { name: "Look up address" }).click();
  await dialog.getByText("Address added. You can edit it below.").waitFor();
  assert.equal(await dialog.getByLabel("Latitude", { exact: true }).inputValue(), originalLatitude);
  await dialog.getByRole("button", { name: "Close dialog" }).click();

  await providerLeft.getByRole("button", { name: "Routes", exact: true }).click();
  await providerLeft.getByRole("button", { name: "Calculate route" }).click();
  await providerLeft.getByText("2.7 km · 21 min").waitFor();
  assert.deepEqual(withProvider.routeRequests[0]?.waypoints.map((point) => point.stopId), ["gate", "museum", "cafe", "hotel"]);
  assert.equal(withProvider.routeRequests[0]?.mode, "walking");
  await providerMap.getByRole("button", { name: "Map pin for City Museum", exact: true }).waitFor();
  await providerPage.evaluate(() => window.scrollTo(0, 0));
  await screenshot(providerPage, "maps-desktop-routed");
  if (screenshots) await providerMap.screenshot({ path: join(screenshots, "maps-route-legs.png"), animations: "disabled" });
  await providerLeft.getByRole("button", { name: "Save route", exact: true }).click();
  dialog = providerPage.getByRole("dialog", { name: "Save day route" });
  await dialog.getByLabel("Route name").fill("Old Town walk");
  await dialog.getByRole("button", { name: "Save named route" }).click();
  await providerLeft.getByText("Saved route · Old Town walk").waitFor();
  await providerLeft.getByRole("button", { name: "Cycling", exact: true }).click();
  await providerMap.getByText("Direct connections", { exact: true }).waitFor();
  const releaseRoute = withProvider.delayRoute();
  try {
    const cyclingRequest = providerPage.waitForRequest((request) => request.url().endsWith("/api/v1/routes"));
    await providerLeft.getByRole("button", { name: "Calculate route" }).click();
    await cyclingRequest;
    await providerLeft.getByText("Calculating route…", { exact: true }).waitFor();
    await providerLeft.getByRole("button", { name: /Day 2/ }).click();
    await providerLeft.getByRole("button", { name: /Day 1/ }).click();
    await providerLeft.getByRole("button", { name: "Calculate route" }).click();
    await providerLeft.getByText("2.7 km · 12 min", { exact: true }).waitFor();
  } finally {
    releaseRoute();
  }
  await providerLeft.getByRole("button", { name: "Driving", exact: true }).click();
  await providerLeft.getByRole("button", { name: "Calculate route" }).click();
  await providerLeft.getByText("2.7 km · 8 min", { exact: true }).waitFor();
  await providerLeft.getByRole("button", { name: "Walking", exact: true }).click();
  await providerLeft.getByText("Saved route · Old Town walk").waitFor();
  assert.deepEqual(withProvider.routeRequests.map(({ mode }) => mode), ["walking", "cycling", "cycling", "driving"]);
  await providerLeft.getByRole("button", { name: "Preview faster order" }).click();
  await providerLeft.getByText("Suggested order · 2.7 km · 16 min").waitFor();
  assert.equal(withProvider.snapshot().days[0]?.stops[1]?.id, "museum");
  await providerLeft.getByRole("button", { name: "Use suggested order" }).click();
  await providerPage.getByRole("dialog").getByRole("button", { name: "Apply order" }).click();
  await providerMap.getByText("Direct connections", { exact: true }).waitFor();
  assert.deepEqual(withProvider.snapshot().days[0]?.stops.map((stop) => stop.id), ["gate", "cafe", "museum", "hotel"]);

  await providerLeft.getByRole("button", { name: "View saved route" }).click();
  await providerLeft.getByText("Showing the route as saved.").waitFor();
  await providerLeft.getByRole("button", { name: "Close saved route" }).click();
  await providerLeft.getByRole("button", { name: "Delete route", exact: true }).click();
  await providerPage.getByRole("dialog").getByRole("button", { name: "Delete", exact: true }).click();
  await providerLeft.getByText("Saved day routes will appear here.").waitFor();

  withProvider.limit();
  await search.fill("Limit");
  await providerRight.getByText(/Map services are busy/).waitFor();
  const lookupCount = withProvider.lookups.length;
  await search.press("Enter");
  await providerRight.getByText(/Map services are busy/).waitFor();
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
  await dialog.getByRole("button", { name: "Riverside Bakery 3 River Street", exact: true }).click();
  assert.equal(await dialog.getByLabel(/Trip name/).inputValue(), discovered.name);
  const selected = dialog.getByRole("group", { name: "Selected destination" });
  await selected.getByText(discovered.name, { exact: true }).waitFor();
  await selected.getByText(attribution[1]!, { exact: true }).waitFor();
  await dialog.getByLabel(/Trip name/).fill("Warsaw food weekend");
  await dialog.getByRole("button", { name: "Create trip", exact: true }).click();
  await emptyPage.getByRole("heading", { name: "Warsaw food weekend", exact: true }).waitFor();
  assert.deepEqual(emptyTrip.created()?.trip.destination, discovered);
  assert.deepEqual(emptyTrip.created()?.days, []);
  await emptyPage.reload();
  await emptyPage.getByRole("heading", { name: "No stops yet", exact: true }).waitFor();

  const emptyMap = emptyPage.getByRole("region", { name: "Trip map planner" });
  const pinMapCenter = async () => {
    await emptyMap.getByRole("button", { name: "Drop pin", exact: true }).click();
    await emptyMap.getByRole("button", { name: "Pin map center", exact: true }).click();
    const pinDialog = emptyPage.getByRole("dialog");
    const center = [
      Number(await pinDialog.getByLabel("Latitude", { exact: true }).inputValue()),
      Number(await pinDialog.getByLabel("Longitude", { exact: true }).inputValue()),
    ];
    await pinDialog.getByRole("button", { name: "Close dialog" }).click();
    return center;
  };
  await emptyMap.getByRole("button", { name: "Fit pins" }).waitFor();
  const initialCenter = await pinMapCenter();
  assert(Math.abs(initialCenter[0]! - discovered.latitude) < 0.0001);
  assert(Math.abs(initialCenter[1]! - discovered.longitude) < 0.0001);
  await emptyMap.getByLabel("Find a destination or place").fill("Nearby");
  await emptyMap.getByRole("button", { name: "Riverside Bakery 3 River Street", exact: true }).waitFor();
  assert(emptyTrip.lookups.some((url) => url.searchParams.get("q") === "Nearby" &&
    url.searchParams.get("latitude") === String(discovered.latitude) &&
    url.searchParams.get("longitude") === String(discovered.longitude)));
  await emptyMap.getByLabel("Find a destination or place").clear();

  const canvas = emptyMap.locator(".maplibregl-canvas");
  await canvas.hover();
  const box = (await canvas.boundingBox())!;
  const x = box.x + box.width / 2;
  const y = box.y + box.height / 2;
  await emptyPage.mouse.down();
  await emptyPage.mouse.move(x + 95, y, { steps: 5 });
  await emptyPage.waitForTimeout(200); // Let drag inertia expire before releasing the pointer.
  await emptyPage.mouse.up();
  const pannedCenter = await pinMapCenter();
  assert(Math.abs(pannedCenter[1]! - initialCenter[1]!) > 0.001, `Map did not pan from ${initialCenter} to ${pannedCenter}`);

  const editEmptyTrip = async () => {
    await emptyPage.getByRole("button", { name: "Edit trip", exact: true }).click();
    return emptyPage.getByRole("dialog");
  };
  dialog = await editEmptyTrip();
  await selected.getByText(discovered.name, { exact: true }).waitFor();
  await dialog.getByLabel("Notes & overview").fill("Look for coffee nearby");
  const saveEdit = async () => {
    const [request] = await Promise.all([
      emptyPage.waitForRequest((req) => req.method() === "PATCH" && req.url().endsWith("/api/v1/trips/new-trip")),
      dialog.getByRole("button", { name: "Save changes", exact: true }).click(),
    ]);
    await dialog.waitFor({ state: "hidden" });
    return request.postDataJSON() as UpdateTripRequest;
  };
  assert.equal(Object.hasOwn(await saveEdit(), "destination"), false);
  assert.deepEqual(await pinMapCenter(), pannedCenter);
  dialog = await editEmptyTrip();
  await dialog.getByLabel("Change destination", { exact: true }).fill("Royal");
  await dialog.getByRole("button", { name: "Royal Łazienki Warsaw", exact: true }).click();
  assert.equal(await dialog.getByLabel(/Trip name/).inputValue(), "Warsaw food weekend");
  assert.deepEqual((await saveEdit()).destination, replacementDestination);
  assert.deepEqual(await pinMapCenter(), pannedCenter);
  dialog = await editEmptyTrip();
  await selected.getByText(replacementDestination.name, { exact: true }).waitFor();
  await dialog.getByRole("button", { name: "Clear destination", exact: true }).click();
  assert.equal((await saveEdit()).destination, null);
  await emptyPage.reload();
  await emptyPage.getByRole("heading", { name: "Warsaw food weekend", exact: true }).waitFor();
  dialog = await editEmptyTrip();
  assert.equal(await selected.count(), 0);
  assert.deepEqual(emptyTrip.errors, []);
  assert.deepEqual(emptyTrip.outside, []);
  await emptyTrip.context.close();

  const mobile = await setup({
    basemap: "custom", phone: true,
    initialDestination: { name: "Lisbon", latitude: 38.7223, longitude: -9.1393 },
  });
  const mobileMap = mobile.page.getByRole("region", { name: "Trip map planner" });
  await mobileMap.getByRole("button", { name: "Fit pins" }).waitFor();
  await mobileMap.getByRole("button", { name: "Map pin for Botanical Garden" }).waitFor();
  await screenshot(mobile.page, "maps-phone-dark");
  await mobileMap.getByRole("button", { name: "Days", exact: true }).click();
  await mobileMap.getByText("Castle Gate", { exact: true }).waitFor();
  await mobileMap.getByRole("button", { name: "Map", exact: true }).click();
  await mobile.page.setViewportSize({ width: 320, height: 568 });
  await screenshot(mobile.page, "maps-phone-320");
  await mobile.page.setViewportSize({ width: 390, height: 844 });
  await mobile.page.getByRole("tab", { name: "Itinerary", exact: true }).click();
  await mobile.page.getByRole("button", { name: "Show Castle Gate on map" }).click();
  await mobileMap.getByRole("button", { name: "View in itinerary" }).click();
  await mobile.page.waitForFunction(() => document.activeElement?.id === "itinerary-stop-gate");
  assert.deepEqual(mobile.errors, []);
  assert.deepEqual(mobile.outside, []);
  await mobile.context.close();

  for (const basemap of ["disabled", "broken", "webgl"] as const) {
    const fallback = await setup({ basemap });
    await fallback.page.getByText(basemap === "disabled" ? /Basemap disabled/ : /map could not load/i).waitFor();
    await fallback.page.getByRole("button", { name: "Enter coordinates" }).click();
    await fallback.page.getByRole("dialog").getByLabel("Place name").fill("Manual fallback");
    await fallback.page.getByRole("dialog").getByRole("button", { name: "Add to itinerary" }).click();
    await fallback.page.getByRole("dialog").getByRole("button", { name: "Add stop" }).click();
    await fallback.page.getByRole("complementary", { name: "Days and routes" }).getByText("Manual fallback", { exact: true }).waitFor();
    assert.deepEqual(fallback.errors, []);
    assert.deepEqual(fallback.outside, []);
    await fallback.context.close();
  }
  console.log("Playwright maps workflows passed with local styles and authenticated API fixtures.");
} finally {
  await browser.close();
  server.close();
}
