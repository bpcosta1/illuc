import assert from "node:assert/strict";
import type { Page } from "playwright";
import type { ExploreResponse } from "../src/api/explore";
import type { PinnedLocation, RouteRequest, TripSnapshot } from "../src/api/types";

export async function checkExploreLayout(
  page: Page,
  phone: boolean,
  bakery: PinnedLocation,
  garden: PinnedLocation,
  snapshot: TripSnapshot,
  screenshot: (page: Page, name: string) => Promise<void>,
) {
  const response: ExploreResponse = {
    partial: false,
    results: [
      {
        location: bakery, key: "cafe", indoor: true, category: "food", section: "local_food",
        reason: "Featured in the local food guide.", distanceMeters: 400,
        foodTip: "Order a slice of the house apple cake.", free: false, dismissed: false,
      },
      {
        location: { ...garden, name: "Library Garden" }, key: "park", category: "outdoors", section: "hidden_gems",
        reason: "Nearby garden.", distanceMeters: 330, free: true, indoor: false, dismissed: false,
      },
    ],
  };
  await page.route(/\/trips\/weekend\/explore(\?|$)/, (route) => route.fulfill({ json: response }));
  await page.setViewportSize(phone ? { width: 320, height: 568 } : { width: 1220, height: 820 });
  const tab = page.getByRole("tab", { name: "Explore", exact: true });
  await tab.click();
  const pane = page.getByRole("complementary", { name: "Explore suggestions" });
  const map = page.getByRole("region", { name: "Explore map" });
  await pane.getByText(bakery.name, { exact: true }).waitFor();
  await page.evaluate(() => document.fonts.ready);
  const title = await pane.getByRole("heading", { level: 1 }).boundingBox();
  const nav = await tab.boundingBox();
  assert.ok(nav && title && nav.y + nav.height <= title.y, "Trip tabs must clear the Explore heading");
  assert.ok(await pane.evaluate((el) => el.scrollWidth <= el.clientWidth), "Explore must fit the screen");
  assert.equal(await pane.getByRole("article").nth(1).getByText("2", { exact: true }).count(), 1);
  if (phone) {
    const dock = await page.getByRole("group", { name: "Explore view" }).boundingBox();
    const list = await pane.boundingBox();
    assert(dock && list && list.y + list.height <= dock.y, "Explore controls must clear the list");
    const actions = pane.getByRole("article").first();
    const save = await actions.getByRole("button", { name: "Save", exact: true }).boundingBox();
    const add = await actions.getByRole("button", { name: "Add to day" }).boundingBox();
    assert(save && add && Math.abs(save.y - add.y) < 1, "Save and Add to day should share a row");
  } else {
    await map.getByRole("button", { name: "Fit pins" }).waitFor();
    for (const name of [bakery.name, "Library Garden"]) {
      const pin = map.getByRole("button", { name: `Map pin for ${name}` });
      await pin.waitFor();
      const bounds = await map.boundingBox();
      const position = await pin.boundingBox();
      assert.ok(bounds && position && position.x >= bounds.x && position.y >= bounds.y &&
        position.x + position.width <= bounds.x + bounds.width && position.y + position.height <= bounds.y + bounds.height,
      `${name} must be visible in Explore`);
    }
  }
  await screenshot(page, phone ? "explore-phone" : "explore-desktop");
  await pane.getByRole("button", { name: "Free", exact: true }).click();
  assert.equal(await pane.getByRole("article").count(), 1);
  await pane.getByRole("button", { name: "Free", exact: true }).click();
  await pane.getByRole("button", { name: "Show Library Garden on map" }).click();
  const pin = map.getByRole("button", { name: "Map pin for Library Garden" });
  await pin.click();
  await pane.locator('article[data-selected="true"]').getByText("Library Garden").waitFor();
  assert.ok(await pane.getByRole("button", { name: "Add to day" }).last().isEnabled());
  await checkPlanGap(page, phone, snapshot, response, screenshot);
}

async function checkGapPins(page: Page) {
  await page.waitForFunction(() => {
    const panel = document.querySelector("[data-gap-explore-panel]")?.getBoundingClientRect();
    const tools = document.querySelector(".plan-map-tools")?.getBoundingClientRect();
    if (!panel || !tools) return false;
    const narrow = window.innerWidth < 960;
    return ["Castle Gate", "City Museum", "Riverside Bakery"].every((name) => {
      const pin = document.querySelector(`.map-marker[aria-label="Map pin for ${name}"]`);
      const box = pin?.getBoundingClientRect();
      return box && box.left >= (narrow ? 0 : panel.right) && box.right <= tools.left &&
        box.top >= 0 && box.bottom <= (narrow ? panel.top : window.innerHeight);
    });
  });
}

async function checkPlanGap(
  page: Page,
  phone: boolean,
  snapshot: TripSnapshot,
  discovery: ExploreResponse,
  screenshot: (page: Page, name: string) => Promise<void>,
) {
  const day = snapshot.days[0]!;
  const [gate, museum] = day.stops;
  assert.ok(gate?.start && museum);
  day.stops = [gate, museum];
  gate.start.time = "10:30";
  gate.durationMinutes = 76;
  museum.start = { ...gate.start, time: "15:00" };
  museum.bookings = [{ id: "ticket", referenceCode: "TIMED" }];
  const [bakery, garden] = discovery.results;
  assert.ok(bakery && garden);
  const gallery = {
    ...garden, key: "gallery", category: "sights", free: false,
    location: { name: "Print Gallery", longitude: 21.016, latitude: 52.244 },
  } as const;
  const ideas: ExploreResponse = {
    partial: false,
    results: [
      { ...bakery, openingIntervals: [{ startMinute: 540, endMinute: 1080 }] }, gallery, garden,
      { ...gallery, key: "tower", location: { ...gallery.location, name: "Clock Tower", latitude: 52.255 } },
    ],
  };
  const searches: URLSearchParams[] = [];
  const writes: string[] = [];
  page.on("request", (req) => {
    if (req.method() !== "GET" && req.url().includes("/trips/weekend/")) writes.push(new URL(req.url()).pathname);
  });
  await page.route(/\/trips\/weekend\/explore(\?|$)/, (route) => {
    searches.push(new URL(route.request().url()).searchParams);
    return route.fulfill({ json: ideas });
  });
  const previews: RouteRequest[] = [];
  await page.route("**/api/v1/routes", (route) => {
    const body = route.request().postDataJSON() as RouteRequest;
    const points = body.waypoints.map(({ longitude, latitude }) => [longitude, latitude]);
    if (points.length === 3) previews.push(body);
    const minutes = points.length === 3 ? [10, 22] : [28];
    const legs = minutes.map((value, i) => ({
      fromIndex: i, toIndex: i + 1, durationSeconds: value * 60, distanceMeters: 800,
    }));
    return route.fulfill({ json: {
      tripRevision: snapshot.trip.revision,
      route: {
        order: points.map((_, i) => i), legs, attribution: ["Synthetic walking route"],
        geometry: { type: "MultiLineString", coordinates: legs.map((_, i) => points.slice(i, i + 2)) },
        durationSeconds: legs.reduce((sum, leg) => sum + leg.durationSeconds, 0), distanceMeters: 800 * legs.length,
      },
    } });
  });

  await page.setViewportSize(phone ? { width: 390, height: 844 } : { width: 1440, height: 940 });
  const url = new URL(page.url());
  url.search = new URLSearchParams({ tab: "plan", day: day.date }).toString();
  await page.goto(url.href);
  const open = page.getByRole("button", { name: /Explore gap.*2h 46m/ });
  await open.click();
  const plan = page.getByRole("tab", { name: "Plan", selected: true });
  const extend = page.getByRole("button", { name: /Extend visit/ });
  const more = page.getByRole("button", { name: /See all ideas/ });
  const close = page.getByRole("button", { name: /Close gap/ });
  await page.getByText(/1h 42m to spare/).filter({ visible: true }).first().waitFor();
  await page.getByText(/Open 09:00 - 18:00/).filter({ visible: true }).first().waitFor();
  await plan.waitFor();
  assert.equal(searches[0]?.get("date"), day.date);
  assert.equal(searches[0]?.get("afterStopId"), gate.id);
  assert.equal(searches[0]?.get("beforeStopId"), museum.id);
  assert.equal(previews[0]?.mode, "walking");
  await page.evaluate(() => document.fonts.ready);
  if (!phone) {
    await page.getByRole("button", { name: "Add to gap" }).waitFor();
    assert.equal(await page.getByText("Clock Tower", { exact: true }).count(), 0);
    await screenshot(page, "gap-inline");
    await extend.click();
    await more.click();
  } else {
    await extend.click();
  }
  await page.getByText(/1h 27m to spare/).filter({ visible: true }).first().waitFor();
  const add = page.getByRole("button", { name: "Add Riverside Bakery" });
  await add.waitFor();
  await page.getByText("Clock Tower", { exact: true }).first().waitFor({ state: "attached" });
  const panel = page.getByRole("complementary", { name: "Explore this gap" });
  const preview = page.locator("[data-gap-preview]");
  await preview.getByText(bakery.location.name, { exact: true }).waitFor();
  await preview.getByText("Preview", { exact: true }).waitFor();
  const first = await page.locator("#itinerary-stop-gate").boundingBox();
  const last = await page.locator("#itinerary-stop-museum").boundingBox();
  const card = await preview.boundingBox();
  const sheet = await panel.boundingBox();
  assert(first && last && card && sheet);
  assert(first.y + first.height <= card.y && card.y + card.height <= last.y, "Preview belongs between its two visits");
  if (phone) {
    await panel.getByText("Synthetic walking route", { exact: true }).waitFor();
    assert(sheet.height > 300 && sheet.height < 500);
    assert(last.y + last.height <= sheet.y, "The half sheet must leave both stops visible");
  } else {
    assert(card.x + card.width < sheet.x, "More ideas should open beside the itinerary");
  }
  if (!phone) await checkGapPins(page);
  await screenshot(page, phone ? "gap-sheet" : "gap-panel");
  assert.equal(searches.length, 1, "Opening more ideas should reuse the scoped response");
  assert.equal(previews.length, 1, "Changing duration should reuse the selected route");
  const bounds = await add.boundingBox();
  assert.ok(bounds && bounds.y + bounds.height <= page.viewportSize()!.height, "Add action must stay visible");
  if (phone) {
    const handle = panel.getByRole("button", { name: "Expand ideas sheet" });
    const grip = await handle.boundingBox();
    assert(grip);
    const x = grip.x + grip.width / 2;
    await page.mouse.move(x, grip.y + 8);
    await page.mouse.down();
    await page.mouse.move(x, grip.y - 100, { steps: 6 });
    await page.mouse.up();
    await panel.getByRole("button", { name: "Shrink ideas sheet" }).click();
    await panel.getByRole("button", { name: "Show map" }).click();
    await page.getByRole("button", { name: "Map pin for Riverside Bakery" }).waitFor();
    await checkGapPins(page);
    await screenshot(page, "gap-phone-map");
    await panel.getByRole("button", { name: "Show itinerary" }).click();
    await preview.waitFor();
  } else {
    await page.getByRole("button", { name: "Map pin for Riverside Bakery" }).waitFor();
    await close.click();
    await more.waitFor();
    await page.getByText(/1h 27m to spare/).filter({ visible: true }).first().waitFor();
    await more.click();
  }
  await page.getByRole("button", { name: "Sights", exact: true }).click();
  await page.getByRole("button", { name: /Preview Print Gallery/ }).click();
  await page.getByRole("button", { name: "Add Print Gallery" }).waitFor();
  await plan.waitFor();
  await close.click();
  if (!phone) await page.getByRole("button", { name: "Dismiss gap preview" }).click();
  await open.waitFor();
  await page.getByRole("button", { name: "Map pin for Print Gallery" }).waitFor({ state: "hidden" });
  await open.click();
  await page.getByText(/1h 42m to spare/).filter({ visible: true }).first().waitFor();
  await extend.click();
  await (phone ? add : page.getByRole("button", { name: "Add to gap" })).click();
  const dialog = page.getByRole("dialog", { name: "Add stop" });
  await dialog.waitFor();
  assert.deepEqual(writes, [], "Previewing and opening the editor must not mutate the trip");
  const write = page.waitForRequest((req) => req.method() === "POST" && req.url().endsWith("/stops"));
  await dialog.getByRole("button", { name: /^Add to / }).click();
  const payload = (await write).postDataJSON();
  assert.equal(payload.position, 1);
  assert.equal(payload.dayDate, day.date);
  assert.equal(payload.durationMinutes, 75);
  assert.equal(payload.start.time, "11:56");
  assert.equal(payload.title, bakery.location.name);
  await dialog.waitFor({ state: "hidden" });
  await plan.waitFor();
  assert.deepEqual(writes, ["/api/v1/trips/weekend/stops"]);
  assert.deepEqual(day.stops.map((stop) => stop.id), [gate.id, "new-stop", museum.id]);
  assert.equal(museum.start.time, "15:00");
  assert.equal(museum.bookings[0]?.referenceCode, "TIMED");
}
