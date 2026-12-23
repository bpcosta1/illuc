import { chromium } from "playwright";
import assert from "node:assert/strict";

const url = process.env.ILLUC_TEST_URL;
const password = process.env.ILLUC_PASSWORD;
assert(url && password, "Run this test through scripts/smoke.sh with BROWSER_TEST=1");
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1360, height: 850 } });
page.setDefaultTimeout(7500);
const errors: Error[] = [];
page.on("pageerror", (error) => errors.push(error));

async function inspect(name: string) {
  const directory = process.env.ILLUC_SCREENSHOTS;
  if (directory) await page.screenshot({path: `${directory}/${name}.png`, animations: "disabled"});
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), name);
}

try {
  await page.goto(url);
  const input = page.getByLabel("Instance password");
  await input.waitFor();
  await inspect("login");
  await input.fill(password);
  assert.equal(await input.getAttribute("type"), "password");
  await page.getByRole("button", { name: "Show password" }).click();
  assert.equal(await input.getAttribute("type"), "text");
  await page.getByRole("button", { name: "Hide password" }).click();
  assert.equal(await input.getAttribute("type"), "password");
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  const create = page.getByRole("button", { name: "New trip" }).first();
  await create.waitFor();
  await inspect("trips");
  await create.click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/Trip name/).fill("Autumn in Kyoto");
  await dialog.getByLabel(/Start date/).fill("2027-10-10");
  await dialog.getByLabel(/End date/).fill("2027-10-14");
  const homeTz = dialog.getByRole("combobox", { name: "Home time zone" });
  await homeTz.click();
  await homeTz.fill("Pol");
  const tzListbox = page.getByRole("listbox", { name: "Time zones" });
  await tzListbox.waitFor();
  const firstTzOption = await tzListbox.getByRole("option").first().textContent();
  assert(
    firstTzOption?.includes("Warsaw, Poland") &&
      firstTzOption?.includes("Europe/Warsaw") &&
      firstTzOption?.includes("UTC+2"),
    `Expected Warsaw, Poland (Europe/Warsaw, UTC+2) first for "Pol", got: ${firstTzOption}`,
  );
  await page.keyboard.press("Escape");
  assert.equal(await tzListbox.count(), 0);
  assert.equal(await dialog.count(), 1);
  await dialog.getByRole("button", { name: "Clear time zone" }).click();
  await homeTz.fill("Pol");
  await tzListbox.waitFor();
  await page.keyboard.press("Enter");
  assert.equal(await dialog.count(), 1);
  assert.equal(await homeTz.inputValue(), "Warsaw, Poland");
  await dialog.getByRole("button", { name: "Create trip" }).click();
  await page.getByRole("heading", { name: "Autumn in Kyoto" }).waitFor();
  await page.locator('[title="Europe/Warsaw"]', { hasText: "Warsaw, Poland" }).waitFor();
  await page.getByRole("button", { name: /Add stop on .*Oct 10/ }).first().click();
  await dialog.getByLabel(/Stop title/).fill("Nishiki Market");
  await dialog.getByRole("button", { name: /Add booking/ }).click();
  await dialog.getByLabel(/Reference code/).fill("KYOTO123");
  await dialog.getByRole("button", { name: "Add stop", exact: true }).click();
  await page.getByText("KYOTO123", { exact: true }).waitFor();
  await page.reload();
  await page.getByText("KYOTO123", { exact: true }).waitFor();
  await page.locator('[title="Europe/Warsaw"]', { hasText: "Warsaw, Poland" }).waitFor();
  await inspect("itinerary");
  await page.getByRole("button", { name: "Edit trip" }).click();
  await dialog.waitFor();
  assert.equal(
    await dialog.getByRole("combobox", { name: "Home time zone" }).inputValue(),
    "Warsaw, Poland",
  );
  await dialog.getByText("Europe/Warsaw", { exact: true }).waitFor();
  await dialog.getByRole("button", { name: "Cancel" }).click();
  await dialog.waitFor({ state: "detached" });
  await page.setViewportSize({width: 375, height: 812});
  await inspect("phone");
  await page.getByRole("button", { name: /Edit Nishiki Market/ }).click();
  await dialog.getByLabel(/Stop title/).waitFor();
  await inspect("edit");
  assert.deepEqual(errors, []);
} finally {
  await browser.close();
}
