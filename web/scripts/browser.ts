import { chromium } from "playwright";
import assert from "node:assert/strict";

const url = process.env.ILLUC_TEST_URL;
const setupToken = process.env.ILLUC_SETUP_TOKEN;
const adminUsername = process.env.ILLUC_ADMIN_USERNAME ?? "admin";
const adminPassword = process.env.ILLUC_ADMIN_PASSWORD ?? process.env.ILLUC_PASSWORD;
assert(url && setupToken && adminPassword, "Run this test through scripts/smoke.sh with BROWSER_TEST=1");
const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
const page = await browser.newPage({ viewport: { width: 1360, height: 850 } });
page.setDefaultTimeout(7500);
const errors: Error[] = [];
page.on("pageerror", (error) => errors.push(error));
const externalRequests: string[] = [];
await page.route("**/*", (route) => {
  const request = new URL(route.request().url());
  if (request.href === "https://tiles.openfreemap.org/styles/liberty" || request.pathname.startsWith("/assets/map-index-light-")) {
    return route.fulfill({
      headers: { "Access-Control-Allow-Origin": "*" },
      json: {
        version: 8,
        sources: {
          openmaptiles: {
            type: "geojson",
            data: { type: "FeatureCollection", features: [] },
            attribution:
              '<a href="https://openfreemap.org">OpenFreeMap</a> ' +
              '<a href="https://www.openmaptiles.org/">© OpenMapTiles</a> ' +
              'Data from <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
          },
        },
        layers: [
          { id: "land", type: "background", paint: { "background-color": "#eeeee3" } },
          { id: "openmaptiles-layer", type: "fill", source: "openmaptiles", paint: { "fill-opacity": 0 } },
        ],
      },
    });
  }
  if (request.origin === new URL(url).origin) {
    // Match the empty map style above. Live landmarks can trigger third-party photo requests.
    if (request.pathname === "/api/v1/maps/landmarks") return route.fulfill({ json: { results: [] } });
    return route.continue();
  }
  externalRequests.push(request.href);
  return route.abort();
});

const tzListbox = page.getByRole("listbox", { name: "Time zones" });
const warsawOption = tzListbox.getByRole("option").first();

async function assertWarsawFirst(query: string) {
  const option = await warsawOption.textContent();
  assert.match(option ?? "", /Warsaw, Poland.*Europe\/Warsaw.*UTC\+2/, query);
}

async function inspect(name: string) {
  const directory = process.env.ILLUC_SCREENSHOTS;
  if (directory) await page.screenshot({path: `${directory}/${name}.png`, animations: "disabled"});
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), name);
}

try {
  await page.goto(url);
  // 1. Complete initial administrator setup using the one-time setup token
  const setupTokenInput = page.getByLabel("Setup token");
  await setupTokenInput.waitFor();
  await inspect("setup");
  await setupTokenInput.fill(setupToken);
  await page.getByLabel("Administrator username").fill(adminUsername);
  await page.getByLabel("Password", { exact: true }).fill(adminPassword);
  await page.getByLabel("Confirm password", { exact: true }).fill(adminPassword);
  await page.getByRole("button", { name: "Create administrator account", exact: true }).click();
  await page.getByRole("button", { name: "New trip" }).first().waitFor();

  // Sign out and verify regular username + password sign-in & password visibility toggle
  await page.getByRole("button", { name: "Account menu" }).click();
  await page.getByRole("button", { name: "Sign out" }).click();
  const usernameInput = page.getByLabel("Username", { exact: true });
  const input = page.getByLabel("Password", { exact: true });
  await usernameInput.waitFor();
  await inspect("login");
  await usernameInput.fill(adminUsername);
  await input.fill(adminPassword);
  assert.equal(await input.getAttribute("type"), "password");
  await page.getByRole("button", { name: "Show password" }).click();
  assert.equal(await input.getAttribute("type"), "text");
  await page.getByRole("button", { name: "Hide password" }).click();
  assert.equal(await input.getAttribute("type"), "password");
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  const create = page.getByRole("button", { name: "New trip" }).first();
  await create.waitFor();
  await inspect("trips");
  await page.locator(".user-menu .account-avatar").click();
  await page.getByRole("button", { name: "Settings" }).click();
  await page.getByRole("tab", { name: "Instance" }).click();
  await page.getByRole("button", { name: /Instance role/ }).click();
  await inspect("settings-role");
  await page.getByRole("option", { name: "Administrator" }).click();
  await page.getByRole("button", { name: /Instance role/ }).getByText("Administrator").waitFor();
  await page.getByRole("tab", { name: "Appearance" }).click();
  await inspect("settings-appearance");
  const transparency = page.getByRole("switch", { name: "Reduce transparency" });
  await transparency.click();
  await page.waitForFunction(() => document.documentElement.dataset.reduceTransparency === "true");
  await transparency.click();
  await page.getByRole("tab", { name: "Appearance" }).focus();
  await page.keyboard.press("ArrowRight");
  const mapsPanel = page.getByRole("tabpanel", { name: "Maps & directions" });
  await mapsPanel.getByRole("button", { name: /^Base map/ }).waitFor();
  const logos = mapsPanel.getByRole("group", { name: "Preferred directions app" }).locator("img");
  assert.equal(await logos.count(), 4);
  await logos.evaluateAll(images => Promise.all(images.map(image => (image as HTMLImageElement).decode())));
  await inspect("settings-maps");
  await page.getByRole("button", { name: "All trips" }).click();
  await create.click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/Trip name/).fill("Autumn in Kyoto");
  await dialog.getByRole("button", { name: /^Dates$/ }).click();
  const datePopover = page.getByRole("dialog", { name: /Choose dates/ });
  await datePopover.getByLabel(/Start date/).fill("2027-10-10");
  await datePopover.getByLabel(/End date/).fill("2027-10-14");
  await datePopover.getByRole("button", { name: "Done" }).click();
  const homeTz = dialog.getByRole("combobox", { name: "Home time zone" });
  await homeTz.click();
  for (const query of ["Pol", "Poland", "Warsaw", "Warszawa"]) {
    await homeTz.fill(query);
    await assertWarsawFirst(query);
  }
  await page.keyboard.press("Escape");
  assert.equal(await tzListbox.count(), 0);
  assert.equal(await dialog.count(), 1);
  await dialog.getByRole("button", { name: "Clear time zone" }).click();
  await homeTz.fill("Pol");
  await tzListbox.waitFor();
  await page.keyboard.press("Enter");
  assert.equal(await dialog.count(), 1);
  assert.equal(await homeTz.inputValue(), "Warsaw, Poland");
  const createTrip = dialog.getByRole("button", { name: "Create trip", exact: true });
  assert.equal(await createTrip.isEnabled(), false);
  await dialog.getByRole("checkbox", { name: "Confirm destination and time zone" }).check();
  await createTrip.click();
  await page.getByRole("heading", { name: "Autumn in Kyoto" }).waitFor();
  await page.getByRole("button", { name: /^Add to .*Oct.*10/ }).first().click();
  await page.getByRole("menuitem", { name: "Activity", exact: true }).click();
  await dialog.getByLabel(/Stop name/).fill("Nishiki Market");
  await dialog.getByLabel("Time of stop").click();
  await page.getByRole("listbox", { name: "Hour" }).getByRole("option", { name: "10" }).click();
  await page.getByRole("listbox", { name: "Minute" }).getByRole("option", { name: "30" }).click();
  await page.getByRole("button", { name: "Set 10:30" }).click();
  await dialog.getByRole("button", { name: "Add reference" }).click();
  await dialog.getByLabel(/Reference code/).fill("KYOTO123");
  await dialog.getByRole("button", { name: "Add to Sunday", exact: true }).click();
  const booked = page.locator(".plan-stop-row").filter({ hasText: "Nishiki Market" }).getByText("Booked", { exact: true });
  await booked.waitFor();
  await page.reload();
  await booked.waitFor();
  const marketActions = page.getByRole("button", { name: "More actions for Nishiki Market" });
  await marketActions.click();
  await page.getByRole("button", { name: "View booking" }).waitFor();
  await page.keyboard.press("Escape");
  await inspect("itinerary");
  await page.getByRole("button", { name: "Autumn in Kyoto", exact: true }).click();
  const detailsTimeZone = page.getByRole("combobox", { name: "Home time zone" });
  assert.equal(
    await detailsTimeZone.inputValue(),
    "Warsaw, Poland",
  );
  await page.getByText("Europe/Warsaw", { exact: true }).waitFor();
  await page.getByRole("button", { name: "Close dialog", exact: true }).click();

  const map = page.getByRole("region", { name: "Trip map planner" });
  const search = map.getByRole("combobox", { name: "Search places" });
  const placeDetails = map.getByRole("region", { name: "Selected place details" });
  await map.getByRole("link", { name: "OpenFreeMap", exact: true }).waitFor();
  await map.getByRole("button", { name: "Drop pin", exact: true }).click();
  await map.getByRole("button", { name: "Pin map center" }).click();
  await placeDetails.getByRole("button", { name: "Save place", exact: true }).click();
  await placeDetails.getByRole("button", { name: "Edit details", exact: true }).click();
  await dialog.getByLabel("Place name").fill("Kyoto riverside");
  await dialog.getByLabel("Latitude", { exact: true }).fill("35.012");
  await dialog.getByLabel("Longitude", { exact: true }).fill("135.77");
  await dialog.getByRole("button", { name: "Save changes", exact: true }).click();
  await dialog.waitFor({ state: "hidden" });
  await search.waitFor();
  await page.reload();
  await search.click();
  await map.getByRole("option", { name: /Kyoto riverside/ }).click();
  await placeDetails.getByRole("button", { name: "Add to day", exact: true }).click();
  await placeDetails.getByRole("menuitem", { name: /Day 2/ }).click();
  await map.getByRole("complementary", {name: "Days"}).getByText("Kyoto riverside", { exact: true }).waitFor();

  await inspect("keyless-saved-place");
  await page.getByRole("button", { name: "All days" }).click();

  await page.setViewportSize({width: 375, height: 812});
  await inspect("phone");
  await page.getByRole("group", { name: "Switch between list and map" }).getByRole("button", { name: "List", exact: true }).click();
  await page.getByLabel("More actions for Nishiki Market").click();
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  await dialog.getByLabel(/Stop name/).waitFor();
  assert.equal(await dialog.getByLabel("Time of stop").innerText(), "10:30");
  await inspect("edit");
  await dialog.getByRole("button", { name: "Close dialog" }).click();
  await dialog.waitFor({ state: "hidden" });
  await page.setViewportSize({ width: 1360, height: 850 });
  await page.locator('[data-preview-day="2027-10-10"]').click();
  await page.locator(".plan-stop-main").filter({ hasText: "Nishiki Market" }).hover();
  await page.mouse.down();
  await page.locator('[data-preview-day="2027-10-12"]').hover();
  await page.getByText("Drop stop here").hover();
  await page.mouse.up();
  await dialog.getByLabel(/I reviewed this booking/).check();
  const moved = page.waitForResponse(response => response.request().method() === "POST" && response.url().endsWith("/move"));
  await dialog.getByRole("button", { name: "Move stop", exact: true }).click();
  const snapshot = await (await moved).json();
  const stop = snapshot.days.find((day: { date: string }) => day.date === "2027-10-12").stops[0];
  assert.equal(stop.dayDate, "2027-10-12");
  assert.equal(stop.position, 0);
  assert.deepEqual(stop.start, { date: "2027-10-12", time: "10:30", timeZone: "Europe/Warsaw" });
  assert.equal(stop.bookings[0].referenceCode, "KYOTO123");
  await page.reload();
  await page.locator('[data-preview-day="2027-10-12"]').click();
  const market = page.locator(".plan-stop-row").filter({ hasText: "Nishiki Market" });
  await market.getByText("10:30", { exact: true }).waitFor();
  await market.getByText(/Booking starts Oct 10 10:30/).waitFor();
  // Verify a real private file round trip through the app and authenticated download.
  const bookingsTab = page.getByRole("tab", { name: "Bookings", exact: true });
  await bookingsTab.click();
  await page.getByRole("button", { name: "Add", exact: true }).click();
  await page.getByRole("menuitem", { name: /^File or link/ }).click();
  const ticketForm = page.getByRole("dialog", { name: "Add ticket", exact: true });
  await ticketForm.getByLabel("Ticket label").fill("Market admission");
  await ticketForm.getByLabel(/Choose original file/).setInputFiles({
    name: "sample.png",
    mimeType: "image/png",
    buffer: Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=", "base64"),
  });
  await ticketForm.getByRole("button", { name: "Add ticket", exact: true }).click();
  await ticketForm.waitFor({ state: "hidden" });
  const booking = page.getByRole("dialog", { name: "Booking details for Nishiki Market" });
  await booking.getByRole("button", { name: "Close booking details" }).click();
  await page.reload();
  await page.getByRole("tab", { name: "Bookings", selected: true }).waitFor();
  const bookingRow = page.getByRole("button", { name: /Nishiki Market.*pass/i });
  await bookingRow.click();
  await booking.getByRole("button", { name: /Open Market admission/ }).click();
  const viewer = page.getByRole("dialog", { name: /Market admission/ });
  const image = viewer.getByRole("img", { name: /Market admission/ });
  await image.waitFor();
  await image.evaluate((img) => (img as HTMLImageElement).decode());
  await inspect("ticket-viewer");
  await viewer.getByRole("button", { name: "Close dialog" }).click();
  await booking.getByRole("button", { name: "Close booking details" }).click();
  assert.equal(await bookingRow.evaluate((element) => element === document.activeElement), true);
  await inspect("bookings");
  assert.deepEqual(errors, []);
  assert.deepEqual(externalRequests, []);
} finally {
  await browser.close();
}
