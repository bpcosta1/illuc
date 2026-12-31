import assert from "node:assert/strict";
import type { Page } from "playwright";
import type { PlannerPreview, PlannerRow, TripSnapshot } from "../src/api/types";

export async function checkPlannerLayout(
  page: Page,
  phone: boolean,
  snapshot: TripSnapshot,
  screenshot: (page: Page, name: string) => Promise<void>,
) {
  const day = snapshot.days[0]!;
  const ordered = day.stops.map<PlannerRow>((stop, i) => ({
    stopId: stop.id, fixed: i === 0 || i === 3, startTime: ["09:00", "10:00", "11:00", "12:30"][i],
    durationMinutes: 30, travelMinutes: i === 0 ? undefined : 7, mode: "walking",
  }));
  for (const [i, stop] of day.stops.entries()) {
    stop.start = { date: day.date, time: ordered[i]!.startTime!, timeZone: "Europe/Warsaw" };
    stop.durationMinutes = 30;
  }
  const preview: PlannerPreview = {
    current: ordered, options: [{
      id: "proposal", title: "Save 6 min of travel", reason: "Visit Old Town Café before City Museum.",
      changedStopIds: ["cafe", "museum"], savedMinutes: 6,
      rows: ordered.map((row, i) => ({
        ...row, stopId: ["gate", "cafe", "museum", "hotel"][i]!, travelMinutes: i === 0 ? undefined : 5,
      })),
    }],
  };
  await page.route("**/planner/preview", (route) => {
    const body = route.request().postDataJSON();
    assert.deepEqual(body.flexibleStopIds, ["museum", "cafe"]);
    assert.equal(body.allowRouting, true);
    return route.fulfill({ json: preview });
  });
  const url = new URL(page.url());
  url.search = new URLSearchParams({ tab: "plan", day: day.date }).toString();
  await page.goto(url.href);
  const trigger = page.getByRole("button", { name: /Plan this day/ });
  await trigger.click();
  const review = page.getByRole("dialog");
  await review.getByRole("checkbox", { name: /City Museum/ }).check();
  await review.getByRole("checkbox", { name: /Old Town Café/ }).check();
  await review.getByRole("button", { name: "Preview changes" }).click();
  await review.getByText("2 stops affected", { exact: false }).waitFor();
  if (phone) {
    await review.getByRole("button", { name: "Current", exact: true }).click();
    await review.getByRole("heading", { name: "Current", exact: true }).waitFor();
    await review.getByRole("button", { name: "Suggested", exact: true }).click();
  } else {
    await page.getByText("Suggested route", { exact: true }).waitFor();
    assert.equal(await review.getByRole("heading", { name: /^(Suggested|Current)$/ }).count(), 2);
  }
  assert(await review.evaluate((node) =>
    [...node.querySelectorAll(".modal-body, section")].every((el) => el.scrollWidth <= el.clientWidth + 1)));
  await screenshot(page, phone ? "planner-phone" : "planner-web");
  await page.keyboard.press("Escape");
  await trigger.waitFor();
  assert(await trigger.evaluate((el) => el === document.activeElement));
}
